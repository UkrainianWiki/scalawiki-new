package ua.org.wikimedia.scalawiki

import sttp.client4._
import sttp.client4.upicklejson.default._
import sttp.model.Uri

case class Email(localPart: String, domain: String) {
  override def toString: String = s"$localPart@$domain"
}

object Email {
  val author = Email("intracer", "gmail.com")
}

trait HttpClient {

  def backend: SyncBackend

  def get[T: upickleApi.Reader: IsOption](url: Uri): T = {
    basicRequest
      .header("User-Agent", s"ScalaWiki/1.0 (https://github.com/intracer/scalawiki-new; ${Email.author})")
      .get(url)
      .response(asJsonOrFail[T])
      .send(backend)
      .body
  }

}

abstract class HttpClientDefault(override val backend: SyncBackend = DefaultSyncBackend())
    extends HttpClient
