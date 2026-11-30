package ua.org.wikimedia.mediawiki4s.action

import sttp.model.Uri
import ua.org.wikimedia.mediawiki4s.{HttpClient, Site}
import ua.org.wikimedia.mediawiki4s.model.{Page, RevisionsResponse}

/** https://www.mediawiki.org/wiki/API:Revisions
  */
trait RevisionsModule[F[_]] extends Site with HttpClient[F] with PagesByTitle[F] {

  /** Revisions of the given pages (at most 50). With a single title, up to `limit` revisions are
    * returned, latest first, following `rvcontinue` only until `limit` is reached; with several,
    * the API returns only the latest revision of each page and ignores `limit`.
    *
    * Results carry the API's normalized title (e.g. `Main_Page` comes back as `Main Page`) and come
    * in the API's response order, not in input order.
    */
  def revisionsByTitle(
      titles: Seq[String],
      limit: Int = 10,
      fetchContent: Boolean = false
  ): F[List[Page]] =
    revisionsFetch(
      titles.size,
      limit,
      token => revisionsUrl(titles, Nil, limit, token, fetchContent)
    )

  /** Revisions of the given pages (at most 50). With a single id, up to `limit` revisions are
    * returned, latest first, following `rvcontinue` only until `limit` is reached; with several,
    * the API returns only the latest revision of each page and ignores `limit`.
    *
    * Results carry the API's normalized title (e.g. `Main_Page` comes back as `Main Page`) and come
    * in the API's response order, not in input order.
    */
  def revisionsByPageId(
      pageIds: Seq[Long],
      limit: Int = 10,
      fetchContent: Boolean = false
  ): F[List[Page]] =
    revisionsFetch(
      pageIds.size,
      limit,
      token => revisionsUrl(Nil, pageIds, limit, token, fetchContent)
    )

  /** With a single target, `rvcontinue` pages through its history: stop once it has `limit`
    * revisions and trim it to exactly `limit`. With several targets the API returns one revision
    * per page, and `rvcontinue` only splits the batch, so it is followed to the end.
    */
  private def revisionsFetch(
      targetCount: Int,
      limit: Int,
      url: Option[String] => Uri
  ): F[List[Page]] = {
    val single = targetCount == 1
    val pages = fetchPagesByTitle[RevisionsResponse, Page](
      url,
      _.pages,
      _.continue,
      // a missing page id has no title, so key by id when there is one
      page => page.pageid.fold(s"title:${page.title}")(id => s"pageid:$id"),
      (existing, later) => existing.copy(revisions = existing.revisions ++ later.revisions),
      isComplete = pages => single && pages.exists(_.revisions.size >= limit)
    )
    if (single) backend.monad.map(pages)(_.map(p => p.copy(revisions = p.revisions.take(limit))))
    else pages
  }

  private[mediawiki4s] def revisionsUrl(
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
