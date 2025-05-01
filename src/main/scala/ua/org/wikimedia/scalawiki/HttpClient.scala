package ua.org.wikimedia.scalawiki

import sttp.client4._
import sttp.client4.upicklejson.default._
import sttp.model.Uri

trait HttpClient {

  def backend: SyncBackend = DefaultSyncBackend()

  def send[T: upickleApi.Reader: IsOption](url: Uri): Response[T] = {
    basicRequest
      .get(url)
      .response(asJsonOrFail[T])
      .send(backend)
  }

}
