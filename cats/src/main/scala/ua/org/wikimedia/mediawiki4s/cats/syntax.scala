package ua.org.wikimedia.mediawiki4s.cats

import fs2.{Chunk, Stream}
import sttp.model.Uri
import ua.org.wikimedia.mediawiki4s.LegacyWiki
import ua.org.wikimedia.mediawiki4s.model.{
  CategoryMember,
  CategoryMembersResponse,
  Page,
  RevisionsResponse
}

import scala.language.implicitConversions

object syntax extends CatsSyntax

trait CatsSyntax {
  implicit final def wikiCatsSyntax[F[_]](wiki: LegacyWiki[F]): WikiCatsSyntax[F] =
    new WikiCatsSyntax(wiki)
}

final class WikiCatsSyntax[F[_]](private val wiki: LegacyWiki[F]) {

  /** Stream category members lazily, one API page per fs2 chunk.
    *
    * Requires only cats.Functor[F]. The next HTTP request is only issued when the stream consumer
    * exhausts the current chunk.
    */
  def categoryMembersStream(title: String, limit: Int = 500)(implicit
      F: cats.Functor[F]
  ): Stream[F, CategoryMember] = {
    unfoldPages[CategoryMember] { token =>
      F.map(wiki.get[CategoryMembersResponse](wiki.categoryMembersUrl(title, limit, token))) {
        response => (Chunk.from(response.members), response.continue)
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
  )(implicit F: cats.Functor[F]): Stream[F, Page] =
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
  )(implicit F: cats.Functor[F]): Stream[F, Page] =
    revisionsStream(token => wiki.revisionsUrl(Nil, pageIds, limit, token, fetchContent))

  private def revisionsStream(
      url: Option[String] => Uri
  )(implicit F: cats.Functor[F]): Stream[F, Page] =
    unfoldPages[Page] { token =>
      F.map(wiki.get[RevisionsResponse](url(token))) { response =>
        (Chunk.from(response.pages), response.continue)
      }
    }

  /** One request per step; the next request is issued only after the chunk is consumed.
    *
    * `unfoldLoopEval` calls `step(None)` when the stream is built, so construction is suspended: a
    * throw while building a request (such as a failed `require`) becomes a stream error.
    */
  private def unfoldPages[O](
      step: Option[String] => F[(Chunk[O], Option[String])]
  )(implicit F: cats.Functor[F]): Stream[F, O] =
    Stream.suspend {
      Stream
        .unfoldLoopEval[F, Option[String], Chunk[O]](None) { token =>
          F.map(step(token)) { case (chunk, next) => (chunk, next.map(Some(_))) }
        }
        .flatMap(Stream.chunk)
    }
}
