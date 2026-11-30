package ua.org.wikimedia.scalawiki.action

import sttp.client4.IsOption
import sttp.client4.upicklejson.default.upickleApi
import sttp.model.Uri
import ua.org.wikimedia.scalawiki.HttpClient

/** Shared continuation loop for `prop=` queries whose pages may span several responses. */
private[scalawiki] trait PagesByTitle[F[_]] extends HttpClient[F] {

  /** Requests `url(None)`, then `url(Some(token))` while `continuation` yields a token and
    * `isComplete` is false for the pages merged so far, and merges pages that share a key (`keyOf`,
    * usually the title) with `merge(existing, later)`. Pages keep first-seen order.
    */
  private[scalawiki] def fetchPagesByTitle[R: {upickleApi.Reader, IsOption}, P](
      url: Option[String] => Uri,
      pages: R => List[P],
      continuation: R => Option[String],
      keyOf: P => String,
      merge: (P, P) => P,
      isComplete: List[P] => Boolean = (_: List[P]) => false
  ): F[List[P]] = {
    val monad = backend.monad
    // keyed by `keyOf` (unique per response after normalization); `order` is first-seen order
    def go(token: Option[String], acc: Map[String, P], order: Vector[String]): F[List[P]] =
      // the url is built inside F so that a failed `require` is an F failure, not a throw
      monad.flatMap(monad.flatMap(monad.eval(url(token)))(get[R])) { response =>
        val (updatedAcc, updatedOrder) = pages(response).foldLeft((acc, order)) {
          case ((m, o), page) =>
            val key = keyOf(page)
            m.get(key) match {
              case Some(existing) => (m.updated(key, merge(existing, page)), o)
              case None           => (m.updated(key, page), o :+ key)
            }
        }
        val merged = updatedOrder.map(updatedAcc).toList
        continuation(response) match {
          case Some(next) if !isComplete(merged) => go(Some(next), updatedAcc, updatedOrder)
          case _                                 => monad.unit(merged)
        }
      }
    go(None, Map.empty, Vector.empty)
  }
}
