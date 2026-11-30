package ua.org.wikimedia.scalawiki.cats

import fs2.{Chunk, Stream}
import sttp.model.Uri
import ua.org.wikimedia.scalawiki.Wiki
import ua.org.wikimedia.scalawiki.model.{
  CategoryMember,
  CategoryMembersResponse,
  Page,
  RevisionsResponse
}

import scala.language.implicitConversions

object syntax extends CatsSyntax

trait CatsSyntax {
  implicit final def wikiCatsSyntax[F[_]](wiki: Wiki[F]): WikiCatsSyntax[F] =
    new WikiCatsSyntax(wiki)
}

final class WikiCatsSyntax[F[_]](private val wiki: Wiki[F]) {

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
    * Emits one [[ua.org.wikimedia.scalawiki.model.Page]] fragment per API response, so the same
    * title can appear more than once, each time with a later slice of its revisions. This keeps the
    * stream lazy; use `revisionsByTitle` in core to get fragments merged by title.
    */
  def revisionsStreamByTitle(
      titles: Seq[String],
      limit: Int = 10,
      fetchContent: Boolean = false
  )(implicit F: cats.Functor[F]): Stream[F, Page] =
    revisionsStream(token => wiki.revisionsUrl(titles, Nil, limit, token, fetchContent))

  /** Stream revisions lazily by page ID, one API page per fs2 chunk. */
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

  /** One request per step; the next request is issued only after the chunk is consumed. */
  private def unfoldPages[O](
      step: Option[String] => F[(Chunk[O], Option[String])]
  )(implicit F: cats.Functor[F]): Stream[F, O] =
    Stream
      .unfoldLoopEval[F, Option[String], Chunk[O]](None) { token =>
        F.map(step(token)) { case (chunk, next) => (chunk, next.map(Some(_))) }
      }
      .flatMap(Stream.chunk)
}
