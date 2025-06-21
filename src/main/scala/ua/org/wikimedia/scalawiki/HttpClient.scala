package ua.org.wikimedia.scalawiki

import sttp.client4._
import sttp.client4.upicklejson.default._
import sttp.model.Uri

trait HttpClient {

  def backend: SyncBackend

  def get[T: upickleApi.Reader: IsOption](url: Uri): T = {
    basicRequest
      .get(url)
      .response(asJsonOrFail[T])
      .send(backend)
      .body
  }

}

trait HasHttpClient {
  HttpClient
}

class HttpClient(override val backend: SyncBackend = DefaultSyncBackend())
