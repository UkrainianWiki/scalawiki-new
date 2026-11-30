package ua.org.wikimedia.scalawiki.action

import sttp.client4.IsOption
import sttp.client4.upicklejson.default.upickleApi
import sttp.model.Uri
import ua.org.wikimedia.scalawiki.HttpClient

/** Shared continuation loop for `prop=` queries whose pages may span several responses. */
private[scalawiki] trait PagesByTitle[F[_]] extends HttpClient[F] {

  /** Requests `url(None)`, then `url(Some(token))` while `continuation` yields a token, and merges
    * pages that share a title with `merge(existing, later)`. Pages keep first-seen order.
    */
  private[scalawiki] def fetchPagesByTitle[R: {upickleApi.Reader, IsOption}, P](
      url: Option[String] => Uri,
      pages: R => List[P],
      continuation: R => Option[String],
      titleOf: P => String,
      merge: (P, P) => P
  ): F[List[P]] = {
    val monad = backend.monad
    // keyed by title (unique per response after normalization); `order` is first-seen order
    def go(token: Option[String], acc: Map[String, P], order: Vector[String]): F[List[P]] =
      monad.flatMap(get[R](url(token))) { response =>
        val (updatedAcc, updatedOrder) = pages(response).foldLeft((acc, order)) {
          case ((m, o), page) =>
            val title = titleOf(page)
            m.get(title) match {
              case Some(existing) => (m.updated(title, merge(existing, page)), o)
              case None           => (m.updated(title, page), o :+ title)
            }
        }
        continuation(response) match {
          case Some(next) => go(Some(next), updatedAcc, updatedOrder)
          case None       => monad.unit(updatedOrder.map(updatedAcc).toList)
        }
      }
    go(None, Map.empty, Vector.empty)
  }
}
