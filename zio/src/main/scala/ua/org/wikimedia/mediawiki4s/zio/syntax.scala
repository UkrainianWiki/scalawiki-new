package ua.org.wikimedia.mediawiki4s.zio

import sttp.model.Uri
import ua.org.wikimedia.mediawiki4s.LegacyWiki
import ua.org.wikimedia.mediawiki4s.model.{
  CategoryMember,
  CategoryMembersResponse,
  Page,
  RevisionsResponse
}
import zio.{Task, ZIO, Chunk => ZChunk}
import zio.stream.ZStream

import scala.language.implicitConversions

object syntax extends ZioSyntax

trait ZioSyntax {
  implicit final def wikiZioSyntax(wiki: LegacyWiki[Task]): WikiZioSyntax =
    new WikiZioSyntax(wiki)
}

final class WikiZioSyntax(private val wiki: LegacyWiki[Task]) {

  def categoryMembersStream(
      title: String,
      limit: Int = 500
  ): ZStream[Any, Throwable, CategoryMember] = {
    val startUrl = wiki.categoryMembersUrl(title, limit)
    ZStream.unfoldChunkZIO(Some(startUrl): Option[Uri]) {
      case None =>
        ZIO.succeed(Option.empty[(ZChunk[CategoryMember], Option[Uri])])
      case Some(url) =>
        wiki.get[CategoryMembersResponse](url).map { response =>
          val chunk = ZChunk.from(response.members)
          val nextUrl =
            response.continue.map(token => wiki.categoryMembersUrl(title, limit, Some(token)))
          Some((chunk, nextUrl))
        }
    }
  }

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
  ): ZStream[Any, Throwable, Page] =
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
  ): ZStream[Any, Throwable, Page] =
    revisionsStream(token => wiki.revisionsUrl(Nil, pageIds, limit, token, fetchContent))

  private def revisionsStream(url: Option[String] => Uri): ZStream[Any, Throwable, Page] =
    ZStream.unfoldChunkZIO(Some(None): Option[Option[String]]) {
      case None =>
        ZIO.succeed(Option.empty[(ZChunk[Page], Option[Option[String]])])
      case Some(token) =>
        // ZIO.attempt keeps a failed `require` a typed error instead of a defect
        ZIO.attempt(url(token)).flatMap(wiki.get[RevisionsResponse]).map { response =>
          val chunk = ZChunk.from(response.pages)
          val nextToken = response.continue.map(Some(_))
          Some((chunk, nextToken))
        }
    }
}
