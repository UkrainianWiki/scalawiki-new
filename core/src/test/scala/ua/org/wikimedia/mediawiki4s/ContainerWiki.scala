package ua.org.wikimedia.mediawiki4s

import scala.concurrent.duration.Duration
import sttp.client4.{Backend, DefaultSyncBackend}
import sttp.model.Uri
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.testkit.TestWiki

/** The disposable MediaWiki that `scripts/mediawiki-container.sh up` runs on the loopback
  * interface. Every endpoint passes through [[requireLoopback]], so a Container test cannot reach
  * any other wiki.
  */
object ContainerWiki:
  val LoopbackHosts: Set[String] = Set("localhost", "127.0.0.1", "::1")

  /** The endpoint itself, or an `IllegalStateException` when its host is not a loopback host. */
  def requireLoopback(endpoint: Uri): Uri =
    endpoint.host match
      case Some(host) if LoopbackHosts.contains(host) => endpoint
      case host                                       =>
        throw IllegalStateException(
          s"the container endpoint must be on a loopback host, not ${host.getOrElse("(none)")}"
        )

  /** MEDIAWIKI4S_CONTAINER_URL, by default `http://localhost:8080/api.php`. */
  def endpoint: Uri =
    requireLoopback(
      Uri.unsafeParse(
        sys.env.getOrElse("MEDIAWIKI4S_CONTAINER_URL", "http://localhost:8080/api.php")
      )
    )

  /** No `maxlag` and no pause between writes: the container serves one test run. */
  def config: WikiConfig =
    WikiConfig(endpoint, TestWiki.userAgent, maxLag = None, writeInterval = Duration.Zero)

  def wiki(backend: Backend[Identity] = DefaultSyncBackend()): Wiki[Identity] =
    Wiki(config, backend)

  /** A page title no earlier run has used. */
  def uniqueTitle(prefix: String): String = s"$prefix ${System.nanoTime}"
