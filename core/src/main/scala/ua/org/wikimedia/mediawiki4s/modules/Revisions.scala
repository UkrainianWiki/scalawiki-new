package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.model.{Page, Revision}
import upickle.default.reader

/** The parameters of `prop=revisions`. https://www.mediawiki.org/wiki/API:Revisions */
final class RevisionsParams private (private val entries: Vector[(String, ParamValue)]):

  private def set(name: String, value: ParamValue): RevisionsParams =
    val at = entries.indexWhere(_._1 == name)
    new RevisionsParams(
      if at >= 0 then entries.updated(at, name -> value) else entries :+ (name -> value)
    )

  def prop(values: String*): RevisionsParams = set("rvprop", Multi(values))
  def slots(values: String*): RevisionsParams = set("rvslots", Multi(values))
  def limit(n: Int): RevisionsParams = set("rvlimit", Single(n.toString))

  private[modules] def limitMax: RevisionsParams = set("rvlimit", Single("max"))

  def toParams: Vector[(String, ParamValue)] = entries

object RevisionsParams:
  def apply(): RevisionsParams = new RevisionsParams(Vector.empty)

/** Response tier: fixed (`model.Page`, `model.Revision`). Replaced by a `PropModule` in Project 2.
  */
object Revisions:
  private val MaxTargets = 50
  private val pages = reader[List[Page]]

  val MetadataProps: Seq[String] = Seq("ids", "timestamp", "user", "userid", "comment")

  def metadata: RevisionsParams = RevisionsParams().prop(MetadataProps*)

  def withContent: RevisionsParams =
    RevisionsParams().prop(MetadataProps :+ "content"*).slots("main")

  /** One `Page` fragment per page per response; `merge` joins them. With a single title `limit`
    * applies to its history; with several, the API returns the latest revision of each page and
    * `rvlimit` is not sent.
    */
  def byTitles(titles: Seq[String], params: RevisionsParams = metadata): PagedCall[Page] =
    fragments("titles", titles, params)

  def byPageIds(pageIds: Seq[Long], params: RevisionsParams = metadata): PagedCall[Page] =
    fragments("pageids", pageIds.map(_.toString), params)

  /** The revisions of one page, latest first; `pager.take(n)` stops at `n` revisions. Without a
    * `limit` in the params, `rvlimit=max` is sent: MediaWiki would otherwise return only the latest
    * revision.
    */
  def historyByTitle(title: String, params: RevisionsParams = metadata): PagedCall[Revision] =
    revisionsOf(byTitles(Seq(title), wholeHistory(params)))

  def historyByPageId(pageId: Long, params: RevisionsParams = metadata): PagedCall[Revision] =
    revisionsOf(byPageIds(Seq(pageId), wholeHistory(params)))

  /** Joins fragments keyed by page id, else by title, in first-seen order, concatenating
    * `revisions`.
    */
  def merge(fragments: Vector[Page]): Vector[Page] =
    val key = (page: Page) => page.pageid.fold(s"title:${page.title}")(id => s"pageid:$id")
    val order = fragments.map(key).distinct
    val joined = fragments.groupBy(key).view.mapValues { group =>
      group.head.copy(revisions = group.flatMap(_.revisions).toList)
    }
    order.map(joined)

  private def wholeHistory(params: RevisionsParams): RevisionsParams =
    if params.toParams.exists(_._1 == "rvlimit") then params else params.limitMax

  private def revisionsOf(call: PagedCall[Page]): PagedCall[Revision] =
    PagedCall(call.request)(response => call.decodeBatch(response).flatMap(_.revisions))

  private def fragments(
      target: String,
      values: Seq[String],
      params: RevisionsParams
  ): PagedCall[Page] =
    PagedCall(request(target, values, params)) { response =>
      // an absent "query" or "pages" means no pages
      response.body.obj
        .get("query")
        .flatMap(_.obj.get("pages"))
        .fold(Vector.empty[Page])(_.transform(pages).toVector)
    }

  private def request(target: String, values: Seq[String], params: RevisionsParams): ApiRequest =
    require(values.nonEmpty, s"at least one of $target is required")
    require(
      values.size <= MaxTargets,
      s"at most $MaxTargets $target per request, got ${values.size}"
    )
    val kept =
      if values.size == 1 then params.toParams else params.toParams.filterNot(_._1 == "rvlimit")
    ApiRequest(
      "query",
      Seq("prop" -> Single("revisions")) ++ kept ++ Seq(target -> Multi(values))*
    )
