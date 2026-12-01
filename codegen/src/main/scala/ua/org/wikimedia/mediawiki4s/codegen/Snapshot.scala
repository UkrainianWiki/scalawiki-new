package ua.org.wikimedia.mediawiki4s.codegen

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.time.LocalDate

import scala.collection.immutable.TreeSet
import scala.jdk.CollectionConverters.*

/** The configuration of a snapshot set, read from `snapshots/{name}/set.json`. */
final case class SetConfig(
    name: String,
    source: String,
    mediawiki: Option[String],
    moduleSources: Vector[String],
    pkg: String,
    output: String,
    testOutput: String,
    registry: String
)

/** What a crawl wrote about a set, from `manifest.json`. */
final case class Manifest(
    set: String,
    mediawiki: String,
    source: String,
    date: LocalDate,
    modules: Vector[String],
    droppedKeys: Vector[String]
)

final case class SnapshotParam(
    index: Int,
    name: String,
    typeName: String,
    values: Vector[String],
    required: Boolean,
    multi: Boolean,
    default: Option[String],
    deprecated: Boolean,
    sensitive: Boolean,
    lowLimit: Option[Int],
    highLimit: Option[Int],
    min: Option[Long],
    max: Option[Long],
    highMax: Option[Long],
    maxBytes: Option[Int],
    maxChars: Option[Int],
    allSpecifier: Option[String],
    deprecatedValues: Set[String],
    internalValues: Set[String],
    subtypes: Vector[String],
    tokenType: Option[String],
    selectsSubmodules: Boolean,
    templateVars: Vector[String]
)

final case class SnapshotModule(
    path: String,
    name: String,
    prefix: String,
    group: Option[String],
    source: Option[String],
    generator: Boolean,
    mustBePosted: Boolean,
    readRights: Boolean,
    writeRights: Boolean,
    deprecated: Boolean,
    internal: Boolean,
    dynamicParameters: Boolean,
    parameters: Vector[SnapshotParam],
    templated: Vector[SnapshotParam]
)

final case class SnapshotSet(
    config: SetConfig,
    manifest: Manifest,
    modules: Vector[SnapshotModule]
)

/** The normalised, stable form of `paraminfo` module objects, on disk and in memory. */
object Snapshot:

  val ModuleKeys: Vector[String] = Vector(
    "classname",
    "deprecated",
    "dynamicparameters",
    "generator",
    "group",
    "internal",
    "mustbeposted",
    "name",
    "parameters",
    "path",
    "prefix",
    "readrights",
    "source",
    "templatedparameters",
    "writerights"
  )

  val ParameterKeys: Vector[String] = Vector(
    "allowsduplicates",
    "allspecifier",
    "default",
    "deprecated",
    "deprecatedvalues",
    "extranamespaces",
    "highlimit",
    "highmax",
    "index",
    "internalvalues",
    "lowlimit",
    "max",
    "maxbytes",
    "maxchars",
    "min",
    "multi",
    "mustExist",
    "name",
    "required",
    "sensitive",
    "submoduleparamprefix",
    "submodules",
    "subtypes",
    "templatevars",
    "tokentype",
    "type"
  )

  private val DroppedModuleKeys =
    Set(
      "description",
      "examples",
      "helpurls",
      "licenselink",
      "licensetag",
      "sourcename",
      "deprecationhelp"
    )
  private val DroppedParameterKeys = Set("description", "info", "limit")

  /** The object with every nested object's keys in sorted order; arrays keep their order. */
  private def sorted(value: ujson.Value): ujson.Value = value match
    case obj: ujson.Obj =>
      ujson.Obj.from(obj.value.toVector.sortBy(_._1).map((k, v) => k -> sorted(v)))
    case arr: ujson.Arr => ujson.Arr.from(arr.value.map(sorted))
    case other          => other

  private def normaliseParameter(
      parameter: ujson.Value,
      reported: collection.mutable.Set[String]
  ): ujson.Value =
    val kept = parameter.obj.toVector.flatMap { (key, value) =>
      if ParameterKeys.contains(key) then Some(key -> sorted(value))
      else
        if !DroppedParameterKeys.contains(key) then reported += s"parameter:$key"
        None
    }
    ujson.Obj.from(kept.sortBy(_._1))

  /** The kept object, and the reported keys (`module:{key}`, `parameter:{key}`), sorted. */
  def normalise(module: ujson.Value): (ujson.Obj, Vector[String]) =
    val reported = collection.mutable.Set.empty[String]
    val kept = module.obj.toVector.flatMap { (key, value) =>
      if ModuleKeys.contains(key) then
        key match
          case "parameters" | "templatedparameters" =>
            Some(key -> ujson.Arr.from(value.arr.map(normaliseParameter(_, reported))))
          case "dynamicparameters" =>
            Some(key -> (if value == ujson.False then ujson.False else ujson.True))
          case _ => Some(key -> sorted(value))
      else
        if !DroppedModuleKeys.contains(key) then reported += s"module:$key"
        None
    }
    (ujson.Obj.from(kept.sortBy(_._1)), TreeSet.from(reported).toVector)

  /** Sorted keys at every level, two-space indent, UTF-8 characters as they are, a final newline.
    */
  def render(value: ujson.Value): String =
    ujson.write(sorted(value), indent = 2, escapeUnicode = false) + "\n"

  def readConfig(directory: Path): SetConfig =
    val json = ujson.read(Files.readString(directory.resolve("set.json"), StandardCharsets.UTF_8))
    SetConfig(
      name = directory.getFileName.toString,
      source = json("source").str,
      mediawiki = json.obj.get("mediawiki").map(_.str),
      moduleSources = json("moduleSources").arr.map(_.str).toVector,
      pkg = json("package").str,
      output = json("output").str,
      testOutput = json("testOutput").str,
      registry = json("registry").str
    )

  private def bytes(text: String): Array[Byte] = text.getBytes(StandardCharsets.UTF_8)

  private def writeIfChanged(file: Path, text: String): Boolean =
    val content = bytes(text)
    if Files.exists(file) && java.util.Arrays.equals(Files.readAllBytes(file), content) then false
    else
      Files.write(file, content)
      true

  /** Writes modules and manifest; returns true when a file was written or removed. */
  def write(
      directory: Path,
      config: SetConfig,
      mediawiki: String,
      modules: Seq[ujson.Value],
      today: LocalDate
  ): Boolean =
    val modulesDirectory = directory.resolve("modules")
    Files.createDirectories(modulesDirectory)
    val normalised = modules
      .filter(_.obj.get("source").exists(s => config.moduleSources.contains(s.str)))
      .map(normalise)
      .sortBy((kept, _) => kept("path").str)
    val files = normalised.map((kept, _) => kept("path").str -> render(kept))
    val dropped = TreeSet.from(normalised.flatMap(_._2)).toVector
    val paths = files.map(_._1).toVector

    var changed = false
    files.foreach { (path, text) =>
      if writeIfChanged(modulesDirectory.resolve(s"$path.json"), text) then changed = true
    }
    val wanted = paths.map(path => s"$path.json").toSet
    val present = Files.list(modulesDirectory).iterator().asScala.toList
    present.filterNot(file => wanted.contains(file.getFileName.toString)).foreach { file =>
      Files.delete(file)
      changed = true
    }

    val manifestFile = directory.resolve("manifest.json")
    val stored =
      if Files.exists(manifestFile) then
        Some(ujson.read(Files.readString(manifestFile, StandardCharsets.UTF_8)))
      else None
    val unchanged = stored.exists { m =>
      m("mediawiki").str == mediawiki && m("droppedKeys").arr.map(_.str).toVector == dropped
    }
    if changed || !unchanged then
      val date = stored.filter(_ => !changed && unchanged).map(m => m("date").str)
      val manifest = ujson.Obj(
        "date" -> date.getOrElse(today.toString),
        "droppedKeys" -> ujson.Arr.from(dropped.map(ujson.Str(_))),
        "mediawiki" -> mediawiki,
        "modules" -> ujson.Arr.from(paths.map(ujson.Str(_))),
        "set" -> config.name,
        "source" -> config.source
      )
      writeIfChanged(manifestFile, render(manifest))
      changed = true
    changed

  private def flag(obj: ujson.Obj, key: String): Boolean =
    obj.value.get(key).exists(_ == ujson.True)

  private def text(value: ujson.Value): String = value match
    case ujson.Str(s) => s
    case ujson.Num(n) => if n.isWhole && math.abs(n) < 1e15 then n.toLong.toString else n.toString
    case ujson.True   => "true"
    case ujson.False  => "false"
    case other        => ujson.write(other)

  private def names(value: ujson.Value): Vector[String] =
    value.arr.toVector.map {
      case obj: ujson.Obj => obj("name").str
      case other          => text(other)
    }

  private val TemplateVariable = "\\{([^}]+)\\}".r

  private def readParameter(value: ujson.Value): SnapshotParam =
    val p = value.obj
    def opt(key: String): Option[ujson.Value] = p.value.get(key)
    val (typeName, values) = p("type") match
      case ujson.Str(s) => (s, Vector.empty[String])
      case list         => ("enum", list.arr.toVector.map(text))
    SnapshotParam(
      index = p("index").num.toInt,
      name = p("name").str,
      typeName = typeName,
      values = values,
      required = flag(p, "required"),
      multi = flag(p, "multi"),
      default = opt("default").map(text),
      deprecated = flag(p, "deprecated"),
      sensitive = flag(p, "sensitive"),
      lowLimit = opt("lowlimit").map(_.num.toInt),
      highLimit = opt("highlimit").map(_.num.toInt),
      min = opt("min").map(_.num.toLong),
      max = opt("max").map(_.num.toLong),
      highMax = opt("highmax").map(_.num.toLong),
      maxBytes = opt("maxbytes").map(_.num.toInt),
      maxChars = opt("maxchars").map(_.num.toInt),
      allSpecifier = opt("allspecifier").map(_.str),
      deprecatedValues = opt("deprecatedvalues").map(names(_).toSet).getOrElse(Set.empty),
      internalValues = opt("internalvalues").map(names(_).toSet).getOrElse(Set.empty),
      subtypes = opt("subtypes").map(names).getOrElse(Vector.empty),
      tokenType = opt("tokentype").map(_.str),
      selectsSubmodules = p.value.contains("submodules"),
      templateVars = TemplateVariable.findAllMatchIn(p("name").str).map(_.group(1)).toVector
    )

  private def readParameters(module: ujson.Obj, key: String): Vector[SnapshotParam] =
    module.value
      .get(key)
      .map(_.arr.toVector.map(readParameter).sortBy(_.index))
      .getOrElse(Vector.empty)

  private def readModule(value: ujson.Value): SnapshotModule =
    val m = value.obj
    def str(key: String): Option[String] = m.value.get(key).map(_.str)
    SnapshotModule(
      path = m("path").str,
      name = m("name").str,
      prefix = str("prefix").getOrElse(""),
      group = str("group"),
      source = str("source"),
      generator = flag(m, "generator"),
      mustBePosted = flag(m, "mustbeposted"),
      readRights = flag(m, "readrights"),
      writeRights = flag(m, "writerights"),
      deprecated = flag(m, "deprecated"),
      internal = flag(m, "internal"),
      dynamicParameters = flag(m, "dynamicparameters"),
      parameters = readParameters(m, "parameters"),
      templated = readParameters(m, "templatedparameters")
    )

  /** The set stored in a directory: modules sorted by path, their parameters by index. */
  def read(directory: Path): SnapshotSet =
    val config = readConfig(directory)
    val m = ujson.read(Files.readString(directory.resolve("manifest.json"), StandardCharsets.UTF_8))
    val manifest = Manifest(
      set = m("set").str,
      mediawiki = m("mediawiki").str,
      source = m("source").str,
      date = LocalDate.parse(m("date").str),
      modules = m("modules").arr.map(_.str).toVector,
      droppedKeys = m("droppedKeys").arr.map(_.str).toVector
    )
    val files = Files
      .list(directory.resolve("modules"))
      .iterator()
      .asScala
      .toVector
      .filter(_.getFileName.toString.endsWith(".json"))
    val modules = files
      .map(file => readModule(ujson.read(Files.readString(file, StandardCharsets.UTF_8))))
      .sortBy(_.path)
    SnapshotSet(config, manifest, modules)
