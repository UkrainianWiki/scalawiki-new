package ua.org.wikimedia.scalawiki.action

import sttp.model.Uri
import ua.org.wikimedia.scalawiki.{HttpClient, Site}
import ua.org.wikimedia.scalawiki.model.{Page, RevisionsResponse}

/** https://www.mediawiki.org/wiki/API:Revisions
  */
trait RevisionsModule[F[_]] extends Site with HttpClient[F] {

  /** Revisions of the given pages (at most 50). With a single title, up to `limit` revisions are
    * returned; with several, the API returns only the latest revision of each page and ignores
    * `limit`.
    */
  def revisionsByTitle(
      titles: Seq[String],
      limit: Int = 10,
      fetchContent: Boolean = false
  ): F[List[Page]] =
    revisionsFetch(token => revisionsUrl(titles, Nil, limit, token, fetchContent))

  /** Revisions of the given pages (at most 50). With a single id, up to `limit` revisions are
    * returned; with several, the API returns only the latest revision of each page and ignores
    * `limit`.
    */
  def revisionsByPageId(
      pageIds: Seq[Long],
      limit: Int = 10,
      fetchContent: Boolean = false
  ): F[List[Page]] =
    revisionsFetch(token => revisionsUrl(Nil, pageIds, limit, token, fetchContent))

  private def revisionsFetch(url: Option[String] => Uri): F[List[Page]] = {
    val monad = backend.monad
    // keyed by title (unique per response after normalization); `order` is first-seen order
    def go(token: Option[String], acc: Map[String, Page], order: Vector[String]): F[List[Page]] =
      monad.flatMap(get[RevisionsResponse](url(token))) { response =>
        val (updatedAcc, updatedOrder) = response.pages.foldLeft((acc, order)) {
          case ((m, o), page) =>
            m.get(page.title) match {
              case Some(existing) =>
                (
                  m.updated(
                    page.title,
                    existing.copy(revisions = existing.revisions ++ page.revisions)
                  ),
                  o
                )
              case None => (m.updated(page.title, page), o :+ page.title)
            }
        }
        response.continue match {
          case Some(next) => go(Some(next), updatedAcc, updatedOrder)
          case None       => monad.unit(updatedOrder.map(updatedAcc).toList)
        }
      }
    go(None, Map.empty, Vector.empty)
  }

  private[scalawiki] def revisionsUrl(
      titles: Seq[String],
      pageIds: Seq[Long],
      limit: Int,
      rvcontinue: Option[String],
      fetchContent: Boolean
  ): Uri = {
    require(titles.isEmpty != pageIds.isEmpty, "exactly one of titles or pageIds must be non-empty")
    val targetCount = titles.size + pageIds.size
    require(targetCount <= 50, s"at most 50 pages per request, got $targetCount")
    val rvprop =
      if (fetchContent) "ids|timestamp|user|userid|comment|content"
      else "ids|timestamp|user|userid|comment"
    val base = baseUrl
      .withParams(
        "action" -> "query",
        "prop" -> "revisions",
        "rvprop" -> rvprop,
        "format" -> "json",
        "formatversion" -> "2"
      )
      .addParam("rvslots", if (fetchContent) Some("main") else None)
      .addParam("rvlimit", if (targetCount == 1) Some(limit.toString) else None)
    val withTargets =
      if (titles.nonEmpty) base.addParam("titles", titles.mkString("|"))
      else base.addParam("pageids", pageIds.mkString("|"))
    withTargets.addParam("rvcontinue", rvcontinue)
  }
}
