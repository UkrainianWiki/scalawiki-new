package ua.org.wikimedia.scalawiki.cats

import cats.effect.Async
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
    * Requires cats.effect.Async[F]. The next HTTP request is only issued when the stream consumer
    * exhausts the current chunk.
    */
  def categoryMembersStream(title: String, limit: Int = 500)(implicit
      F: Async[F]
  ): Stream[F, CategoryMember] = {
    val startUrl = wiki.categoryMembersUrl(title, limit)
    Stream.unfoldChunkEval[F, Option[Uri], CategoryMember](Some(startUrl)) {
      case None      => F.pure(None)
      case Some(url) =>
        F.map(wiki.get[CategoryMembersResponse](url)) { response =>
          val chunk = Chunk.from(response.members)
          val nextUrl =
            response.continue.map(token => wiki.categoryMembersUrl(title, limit, Some(token)))
          Some((chunk, nextUrl))
        }
    }
  }

  /** Stream revisions lazily by page title, one API page per fs2 chunk. */
  def revisionsStreamByTitle(
      titles: Seq[String],
      limit: Int = 10,
      fetchContent: Boolean = false
  )(implicit F: Async[F]): Stream[F, Page] =
    revisionsStream(token => wiki.revisionsUrl(titles, Nil, limit, token, fetchContent))

  /** Stream revisions lazily by page ID, one API page per fs2 chunk. */
  def revisionsStreamByPageId(
      pageIds: Seq[Long],
      limit: Int = 10,
      fetchContent: Boolean = false
  )(implicit F: Async[F]): Stream[F, Page] =
    revisionsStream(token => wiki.revisionsUrl(Nil, pageIds, limit, token, fetchContent))

  private def revisionsStream(
      url: Option[String] => Uri
  )(implicit F: Async[F]): Stream[F, Page] =
    Stream.unfoldChunkEval[F, Option[Option[String]], Page](Some(None)) {
      case None        => F.pure(None)
      case Some(token) =>
        F.map(wiki.get[RevisionsResponse](url(token))) { response =>
          val chunk = Chunk.from(response.pages)
          Some((chunk, response.continue.map(Some(_))))
        }
    }
}
