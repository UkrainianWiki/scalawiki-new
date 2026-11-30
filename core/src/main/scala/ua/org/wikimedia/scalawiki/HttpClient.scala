package ua.org.wikimedia.scalawiki

import sttp.client4._
import sttp.client4.upicklejson.default._
import sttp.model.Uri
import sttp.shared.Identity

object HttpClient {

  /** Names the project page only. A contact (a bot page or an address, as the Wikimedia
    * User-Agent policy asks) comes from SCALAWIKI_USER_AGENT, never from the code, e.g.
    * `ExampleBot/1.0 (https://example.org/ExampleBot; bot@example.org)`.
    */
  val DefaultUserAgent = "ScalaWiki/0.1 (https://github.com/UkrainianWiki/scalawiki-new)"

  def userAgentFromEnv: String =
    sys.env.get("SCALAWIKI_USER_AGENT").filter(_.trim.nonEmpty).getOrElse(DefaultUserAgent)
}

trait HttpClient[F[_]] {

  def backend: Backend[F]

  /** The User-Agent sent with every request; override it to set one in code. */
  def userAgent: String = HttpClient.userAgentFromEnv

  def get[T: {upickleApi.Reader, IsOption}](url: Uri): F[T] =
    backend.monad.map(
      basicRequest
        .header("User-Agent", userAgent)
        .get(url)
        .response(asJsonOrFail[T])
        .send(backend)
    )(_.body)

}

class HttpClientDefault(override val backend: SyncBackend = DefaultSyncBackend())
    extends HttpClient[Identity]
