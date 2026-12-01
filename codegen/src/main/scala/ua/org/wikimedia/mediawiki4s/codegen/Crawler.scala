package ua.org.wikimedia.mediawiki4s.codegen

import scala.collection.immutable.TreeSet
import scala.collection.mutable

import sttp.client4.*
import sttp.model.Uri

/** What a crawl read: the version the wiki reports, and every module object, each path once. */
final case class Crawl(mediawiki: String, modules: Vector[ujson.Value])

/** A crawl or snapshot that cannot go on; the command prints the message alone. */
final class CrawlError(message: String) extends RuntimeException(message)

/** Reads `paraminfo` of every module of a wiki with plain GET requests. */
object Crawler:

  val BatchSize: Int = 50

  private val GeneratorPrefix = "MediaWiki "

  private val Version = raw"[0-9]+\.[0-9]+\.[0-9]+[0-9A-Za-z.+-]*".r

  /** A release (`1.43.13`) or a pre-release (`1.46.0-wmf.3`): the whole string, no whitespace. */
  def isVersion(text: String): Boolean = text.length <= 40 && Version.matches(text)

  /** At most 40 characters of `text`, control characters escaped. */
  private def shown(text: String): String =
    text
      .take(40)
      .flatMap(c =>
        if c.isControl then "\\u%04x".formatLocal(java.util.Locale.ROOT, c.toInt) else c.toString
      )

  /** The version of the wiki, then `main` and every module reachable through `submodules`. */
  def crawl(endpoint: Uri, userAgent: String, backend: SyncBackend): Crawl =
    def get(what: String, params: (String, String)*): ujson.Value =
      val uri = endpoint.addParams((params :+ ("format" -> "json") :+ ("formatversion" -> "2"))*)
      val response =
        try
          basicRequest
            .get(uri)
            .header("User-Agent", userAgent)
            .followRedirects(false)
            .response(asStringAlways)
            .send(backend)
        catch
          case e: SttpClientException =>
            val reason = Option(e.cause).fold(e.getClass.getSimpleName)(c =>
              s"${c.getClass.getSimpleName}: ${c.getMessage}"
            )
            throw CrawlError(s"$what: cannot reach $endpoint: $reason")
      if response.code.isRedirect then
        // only the host: a redirect's path or query may carry anything
        val target = response.header("Location").flatMap(Uri.parse(_).toOption).flatMap(_.host)
        throw CrawlError(
          s"$what: HTTP ${response.code.code}, a redirect" +
            target.fold("")(host => s" to host $host") + " (not followed)"
        )
      if !response.code.isSuccess then throw CrawlError(s"$what: HTTP ${response.code.code}")
      val json =
        try ujson.read(response.body)
        catch case _: Exception => throw CrawlError(s"$what: the reply is not JSON")
      errors(json).foreach(codes => throw CrawlError(s"$what: the wiki answered with $codes"))
      json

    val general = get("siteinfo", "action" -> "query", "meta" -> "siteinfo", "siprop" -> "general")
    val generator = general.objOpt
      .flatMap(_.get("query"))
      .flatMap(_.objOpt)
      .flatMap(_.get("general"))
      .flatMap(_.objOpt)
      .flatMap(_.get("generator"))
      .collect { case ujson.Str(s) => s }
    val mediawiki = generator match
      case Some(g) if g.startsWith(GeneratorPrefix) =>
        val rest = g.stripPrefix(GeneratorPrefix)
        if !isVersion(rest) then
          throw CrawlError(s"siteinfo: the generator string is not a version: ${shown(rest)}")
        rest
      case other =>
        throw CrawlError(
          s"siteinfo: no MediaWiki version in generator ${other.getOrElse("(none)")}"
        )

    val held = mutable.LinkedHashMap.empty[String, ujson.Value]

    /** Asks for `modules`; every path of `expected` must be in the reply. */
    def paraminfo(modules: Seq[String], expected: Seq[String]): Unit =
      val list = modules.mkString("|")
      val reply = get(
        s"paraminfo of $list",
        "action" -> "paraminfo",
        "modules" -> list,
        "helpformat" -> "none"
      )
      val returned = reply.objOpt
        .flatMap(_.get("paraminfo"))
        .flatMap(_.objOpt)
        .flatMap(_.get("modules"))
        .flatMap(_.arrOpt)
        .fold(Vector.empty[ujson.Value])(_.toVector)
      val paths = returned.map { module =>
        val path =
          module.objOpt.flatMap(_.get("path")).collect { case ujson.Str(p) => p }.getOrElse {
            throw CrawlError(s"paraminfo of $list: a module without a path")
          }
        if !held.contains(path) then held(path) = module
        path
      }.toSet
      val missing = expected.filterNot(paths.contains)
      if missing.nonEmpty then
        val warnings =
          reply.objOpt.flatMap(_.get("warnings")).fold("")(w => s" (warnings: ${ujson.write(w)})")
        throw CrawlError(s"paraminfo did not return ${missing.mkString(", ")}$warnings")

    paraminfo(Seq("main", "main+**"), expected = Seq("main"))
    var missing = absent(held)
    while missing.nonEmpty do
      missing.grouped(BatchSize).foreach(batch => paraminfo(batch, expected = batch))
      missing = absent(held)
    Crawl(mediawiki, held.values.toVector)

  /** The `error` code or the `errors` codes of a reply, if it has any. */
  private def errors(json: ujson.Value): Option[String] =
    def code(error: ujson.Value): String =
      error.objOpt.flatMap(_.get("code")).collect { case ujson.Str(c) => c }.getOrElse("an error")
    json.objOpt.flatMap { obj =>
      val listed = obj.get("errors").flatMap {
        case ujson.Arr(items) if items.isEmpty => None
        case ujson.Arr(items)                  => Some(items.map(code).mkString(", "))
        case _                                 => Some("an error")
      }
      listed orElse obj.get("error").map(code)
    }

  /** The submodule paths named by the held modules that are not held, sorted. */
  private def absent(held: mutable.LinkedHashMap[String, ujson.Value]): Vector[String] =
    val named = for
      module <- held.values
      key <- Seq("parameters", "templatedparameters")
      parameters <- module.obj.get(key).flatMap(_.arrOpt).toSeq
      parameter <- parameters
      submodules <- parameter.objOpt.flatMap(_.get("submodules")).flatMap(_.objOpt).toSeq
      case ujson.Str(path) <- submodules.values
    yield path
    TreeSet.from(named).filterNot(held.contains).toVector
