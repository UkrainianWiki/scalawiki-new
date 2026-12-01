package ua.org.wikimedia.mediawiki4s.pekko

import org.apache.pekko.NotUsed
import org.apache.pekko.stream.scaladsl.Source
import scala.concurrent.{ExecutionContext, Future}
import scala.language.implicitConversions
import scala.util.Try
import sttp.model.Uri
import ua.org.wikimedia.mediawiki4s.LegacyWiki
import ua.org.wikimedia.mediawiki4s.model.{
  CategoryMember,
  CategoryMembersResponse,
  Page,
  RevisionsResponse
}

object syntax extends PekkoSyntax

trait PekkoSyntax {
  implicit final def wikiPekkoSyntax(wiki: LegacyWiki[Future]): WikiPekkoSyntax =
    new WikiPekkoSyntax(wiki)
}

final class WikiPekkoSyntax(private val wiki: LegacyWiki[Future]) {

  def categoryMembersStream(title: String, limit: Int = 500)(implicit
      ec: ExecutionContext
  ): Source[CategoryMember, NotUsed] =
    Source
      .unfoldAsync(Option(wiki.categoryMembersUrl(title, limit)): Option[Uri]) {
        case None      => Future.successful(None)
        case Some(url) =>
          wiki.get[CategoryMembersResponse](url).map { response =>
            val nextUrl = response.continue.map(t => wiki.categoryMembersUrl(title, limit, Some(t)))
            Some((nextUrl, response.members))
          }
      }
      .mapConcat(identity)

  /** Stream revisions lazily by page title, one API response per chunk.
    *
    * Emits one [[ua.org.wikimedia.mediawiki4s.model.Page]] fragment per API response, so the same
    * title can appear more than once, each time with a later slice of its revisions. This keeps the
    * stream lazy; use `revisionsByTitle` in core to get fragments merged by title.
    *
    * `limit` is the page size of each request (`rvlimit`, sent for a single target only), not a cap
    * on the total: the stream follows `rvcontinue` lazily through the whole history, so bound it
    * with `take`.
    */
  def revisionsStreamByTitle(
      titles: Seq[String],
      limit: Int = 10,
      fetchContent: Boolean = false
  )(implicit ec: ExecutionContext): Source[Page, NotUsed] =
    revisionsStream(token => wiki.revisionsUrl(titles, Nil, limit, token, fetchContent))

  /** Stream revisions lazily by page ID, one API response per chunk.
    *
    * Emits one [[ua.org.wikimedia.mediawiki4s.model.Page]] fragment per API response, so the same
    * page can appear more than once, each time with a later slice of its revisions. This keeps the
    * stream lazy; use `revisionsByPageId` in core to get fragments merged by page.
    *
    * `limit` is the page size of each request (`rvlimit`, sent for a single target only), not a cap
    * on the total: the stream follows `rvcontinue` lazily through the whole history, so bound it
    * with `take`.
    */
  def revisionsStreamByPageId(
      pageIds: Seq[Long],
      limit: Int = 10,
      fetchContent: Boolean = false
  )(implicit ec: ExecutionContext): Source[Page, NotUsed] =
    revisionsStream(token => wiki.revisionsUrl(Nil, pageIds, limit, token, fetchContent))

  private def revisionsStream(
      url: Option[String] => Uri
  )(implicit ec: ExecutionContext): Source[Page, NotUsed] =
    Source
      .unfoldAsync(Some(None): Option[Option[String]]) {
        case None        => Future.successful(None)
        case Some(token) =>
          // a failed `require` while building the url fails the Future, not the caller
          Future.fromTry(Try(url(token))).flatMap(wiki.get[RevisionsResponse]).map { response =>
            val nextToken = response.continue.map(Some(_))
            Some((nextToken, response.pages))
          }
      }
      .mapConcat(identity)
}
