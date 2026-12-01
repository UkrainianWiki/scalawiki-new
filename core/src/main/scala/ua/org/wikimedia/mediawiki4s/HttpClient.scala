package ua.org.wikimedia.mediawiki4s

import sttp.client4._
import sttp.client4.upicklejson.default._
import sttp.model.Uri

object HttpClient {

  /** The default User-Agent: names the project page and no contact; see [[UserAgent.Default]]. */
  val DefaultUserAgent: String = UserAgent.Default.value

  def userAgentFromEnv: String = UserAgent.fromEnv.value
}

trait HttpClient[F[_]] {

  def backend: Backend[F]

  /** The User-Agent sent with every request; override it to set one in code. */
  def userAgent: String = HttpClient.userAgentFromEnv

  def get[T: upickleApi.Reader](url: Uri): F[T] = {
    val monad = backend.monad
    monad.flatMap(
      basicRequest
        .header("User-Agent", userAgent)
        .get(url)
        .response(asJsonOrFail[ujson.Value])
        .send(backend)
    ) { response =>
      val json = response.body
      json.objOpt.flatMap(_.get("error")).flatMap(_.objOpt) match {
        case Some(error) =>
          def field(name: String) = error.get(name).flatMap(_.strOpt).getOrElse("")
          monad.error(ApiError(field("code"), field("info")))
        case None =>
          monad.eval(json.transform(summon[upickleApi.Reader[T]]))
      }
    }
  }

}
