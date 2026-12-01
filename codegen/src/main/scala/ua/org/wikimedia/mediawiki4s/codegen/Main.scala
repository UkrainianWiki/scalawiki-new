package ua.org.wikimedia.mediawiki4s.codegen

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.time.LocalDate

import sttp.client4.{DefaultSyncBackend, SyncBackend}
import sttp.model.Uri

/** The generator's commands: `snapshot {set} [{endpoint}]`. */
object Main:

  private val Usage = "usage: snapshot {set} [{endpoint}]"

  def main(args: Array[String]): Unit =
    val (set, endpoint) = args.toList match
      case List("snapshot", set)           => (set, None)
      case List("snapshot", set, endpoint) => (set, Some(endpoint))
      case _                               =>
        System.err.println(Usage)
        sys.exit(2)
    val backend = DefaultSyncBackend()
    try snapshot(Path.of("").toAbsolutePath, set, endpoint, sys.env, backend, LocalDate.now())
    catch
      case e: CrawlError =>
        System.err.println(e.getMessage)
        sys.exit(1)
    finally backend.close()

  private val SetName = "[A-Za-z0-9_-]+".r
  private val DefaultContainerEndpoint = "http://localhost:8080/api.php"
  private val DefaultContainerAgent = "mediawiki4s-codegen"

  /** Crawls the set's source and writes `snapshots/{set}/`; true when a file changed. */
  def snapshot(
      root: Path,
      set: String,
      endpoint: Option[String],
      env: Map[String, String],
      backend: SyncBackend,
      today: LocalDate
  ): Boolean =
    if !SetName.matches(set) then throw CrawlError(s"not a set name: $set")
    val directory = root.resolve("snapshots").resolve(set)
    if !Files.isRegularFile(directory.resolve("set.json")) then
      throw CrawlError(s"no snapshots/$set/set.json")
    val config = Snapshot.readConfig(directory)

    val (target, agent) =
      if config.source == "stock-container" then
        if !env.get("MEDIAWIKI4S_CONTAINER").contains("1") then
          throw CrawlError(s"set $set reads the local container: set MEDIAWIKI4S_CONTAINER=1")
        val target = parse(
          endpoint.orElse(env.get("MEDIAWIKI4S_CONTAINER_URL")).getOrElse(DefaultContainerEndpoint)
        )
        if !target.host.exists(loopback) then
          throw CrawlError(
            s"set $set reads the local container, but $target is not on a loopback host"
          )
        (target, env.getOrElse("MEDIAWIKI4S_USER_AGENT", DefaultContainerAgent))
      else
        val target = parse(endpoint.getOrElse {
          throw CrawlError(
            s"set $set has source ${config.source}: give the endpoint as an argument"
          )
        })
        val agent = env.getOrElse(
          "MEDIAWIKI4S_USER_AGENT",
          throw CrawlError(
            s"set $set has source ${config.source}: set MEDIAWIKI4S_USER_AGENT with an operator contact"
          )
        )
        (target, agent)

    val crawl = Crawler.crawl(target, agent, backend)
    config.mediawiki.foreach { expected =>
      if !crawl.mediawiki.startsWith(s"$expected.") then
        throw CrawlError(
          s"set $set is MediaWiki $expected, but the wiki reports ${crawl.mediawiki}"
        )
    }
    val changed = Snapshot.write(directory, config, crawl.mediawiki, crawl.modules, today)

    val manifest = ujson.read(
      Files.readString(directory.resolve("manifest.json"), StandardCharsets.UTF_8)
    )
    val modules = manifest("modules").arr.size
    val dropped = manifest("droppedKeys").arr.map(_.str)
    println(
      s"snapshots/$set: $modules modules of MediaWiki ${crawl.mediawiki}; dropped keys: " +
        s"${if dropped.isEmpty then "none" else dropped.mkString(", ")}; " +
        (if changed then "changed" else "unchanged")
    )
    changed

  private def parse(endpoint: String): Uri =
    Uri.parse(endpoint) match
      case Right(uri) if uri.scheme.exists(Set("http", "https")) && uri.host.isDefined => uri
      case _ => throw CrawlError(s"not an http or https endpoint: $endpoint")

  private val Ipv4Loopback = "127\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}".r

  private def loopback(host: String): Boolean =
    host == "localhost" || host == "::1" || host == "[::1]" || Ipv4Loopback.matches(host)
