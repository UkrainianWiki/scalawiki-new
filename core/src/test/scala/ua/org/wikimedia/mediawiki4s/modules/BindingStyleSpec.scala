package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import java.nio.file.{Files, Path, Paths}
import scala.jdk.CollectionConverters.*

/** What every hand-written binding file shares, so that the bindings read alike. */
class BindingStyleSpec extends AnyFlatSpec with Matchers:

  private val modulesPath = "src/main/scala/ua/org/wikimedia/mediawiki4s/modules"

  /** The bindings folder whether sbt runs from the repository root or from the `core` folder. */
  private def modulesDir: Path =
    val dir = Paths.get(sys.props("user.dir"))
    Seq(dir.resolve("core").resolve(modulesPath), dir.resolve(modulesPath))
      .find(Files.isDirectory(_))
      .getOrElse(fail(s"no folder $modulesPath under the working directory or its core folder"))

  private val Export = """^export generated\.[A-Za-z]+Params$""".r

  /** The binding files: the files directly in `modules/` that export a generated class. */
  private lazy val bindingFiles: Vector[Path] =
    val stream = Files.list(modulesDir)
    val files =
      try stream.iterator.asScala.filter(_.toString.endsWith(".scala")).toVector.sorted
      finally stream.close()
    files.filter(f => Files.readAllLines(f).asScala.exists(Export.matches))

  /** A line that states the tier and nothing else: the tier word, optionally the model in
    * parentheses, and a full stop.
    */
  private val TierLine =
    """^\s*(?:/\*\*|\*) Response tier: (fixed|selected)(?: \([^)]*\))?\.(?: \*/)?$""".r

  /** The tier each binding states: a selection of fields, or a fixed row or model. */
  private val Tiers: Map[String, String] = Map(
    "AllUsers" -> "selected",
    "Categories" -> "selected",
    "CategoryInfo" -> "fixed",
    "CategoryMembers" -> "fixed",
    "Edit" -> "fixed",
    "EmbeddedIn" -> "fixed",
    "ImageInfo" -> "selected",
    "Images" -> "fixed",
    "Info" -> "selected",
    "LangLinks" -> "selected",
    "Links" -> "fixed",
    "ParamInfo" -> "fixed",
    "Revisions" -> "selected",
    "SiteInfo" -> "fixed",
    "Templates" -> "fixed",
    "Upload" -> "fixed",
    "UserContribs" -> "selected",
    "Users" -> "selected"
  )

  "Each binding file" should "state its response tier once, on a line of its own" in {
    val stated = bindingFiles.map { file =>
      val tiers = Files.readAllLines(file).asScala.collect { case TierLine(tier) => tier }
      file.getFileName.toString.stripSuffix(".scala") -> tiers.mkString(" and ")
    }.toMap
    stated shouldBe Tiers
  }
