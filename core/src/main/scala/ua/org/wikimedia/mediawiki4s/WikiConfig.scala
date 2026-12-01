package ua.org.wikimedia.mediawiki4s

import sttp.client4.*
import sttp.model.Uri
import ua.org.wikimedia.mediawiki4s.api.RetryPolicy
import scala.concurrent.duration.*

/** The User-Agent of a wiki's requests. */
final case class UserAgent(value: String):

  /** Whether the text names an operator: not the default, with an address, a URL or a user page. */
  def hasContact: Boolean =
    this != UserAgent.Default && Seq("@", "://", "User:").exists(value.contains)

object UserAgent:

  /** Names the project page only. A contact (a bot page or an address, as the Wikimedia User-Agent
    * policy asks) comes from MEDIAWIKI4S_USER_AGENT, never from the code, e.g.
    * `ExampleBot/1.0 (https://example.org/ExampleBot; bot@example.org)`.
    */
  val Default: UserAgent =
    UserAgent("mediawiki4s/0.1 (https://github.com/UkrainianWiki/scalawiki-new)")

  def from(env: Map[String, String]): UserAgent =
    env.get("MEDIAWIKI4S_USER_AGENT").filter(_.trim.nonEmpty).fold(Default)(UserAgent(_))

  def fromEnv: UserAgent = from(sys.env)

/** The configuration of one wiki.
  *
  * @param dryRun
  *   until Project 3 implements dry run, a write on such a configuration fails with
  *   `IllegalStateException` and is not sent; reads are sent as usual.
  */
final case class WikiConfig(
    endpoint: Uri,
    userAgent: UserAgent = UserAgent.fromEnv,
    maxLag: Option[Int] = Some(5),
    retry: RetryPolicy = RetryPolicy(),
    maxConcurrent: Int = 1,
    writeInterval: FiniteDuration = 10.seconds,
    dryRun: Boolean = false,
    onWarning: ApiMessage => Unit = WikiConfig.logWarning
):
  require(maxConcurrent >= 1 && maxConcurrent <= 3, s"maxConcurrent must be 1 to 3: $maxConcurrent")

object WikiConfig:

  /** The configuration of a wiki whose API is at `https://{host}/w/api.php`. */
  def forHost(host: String): WikiConfig = WikiConfig(uri"https://$host/w/api.php")

  /** The name of the library's `System.Logger`. */
  private[mediawiki4s] val LoggerName = "ua.org.wikimedia.mediawiki4s"

  /** Logs a warning of the API through `System.Logger`. */
  val logWarning: ApiMessage => Unit = message =>
    System
      .getLogger(LoggerName)
      .log(System.Logger.Level.WARNING, s"${message.code}: ${message.text}")

  val WikimediaDomains: Set[String] = Set(
    "wikipedia.org",
    "wikimedia.org",
    "wiktionary.org",
    "wikibooks.org",
    "wikinews.org",
    "wikiquote.org",
    "wikisource.org",
    "wikiversity.org",
    "wikivoyage.org",
    "wikidata.org",
    "wikifunctions.org",
    "mediawiki.org"
  )

  /** Whether the host is a Wikimedia domain or a subdomain of one. */
  def isWikimediaHost(host: String): Boolean =
    val h = host.toLowerCase(java.util.Locale.ROOT)
    WikimediaDomains.exists(d => h == d || h.endsWith("." + d))
