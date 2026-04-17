package ua.org.wikimedia.scalawiki.zio

import sttp.model.Uri
import ua.org.wikimedia.scalawiki.Wiki
import ua.org.wikimedia.scalawiki.model.{CategoryMember, CategoryMembersResponse, Page, RevisionsResponse}
import zio.{ZIO, Chunk => ZChunk}
import zio.stream.ZStream

import scala.language.implicitConversions

object syntax extends ZioSyntax

trait ZioSyntax {
  implicit final def wikiZioSyntax[F[_]](wiki: Wiki[F]): WikiZioSyntax[F] =
    new WikiZioSyntax(wiki)
}

final class WikiZioSyntax[F[_]](private val wiki: Wiki[F]) {

  /** Stream category members lazily using ZIO Streams, one API page per chunk.
    *
    * Only callable when F = Task (or any RIO). The next HTTP request is only issued when the stream
    * consumer exhausts the current chunk.
    */
  def categoryMembersStream(
      title: String,
      limit: Int = 500
  )(implicit
      ev: F[CategoryMembersResponse] <:< ZIO[Any, Throwable, CategoryMembersResponse]
  ): ZStream[Any, Throwable, CategoryMember] = {
    val getResponse: Uri => ZIO[Any, Throwable, CategoryMembersResponse] = url =>
      ev(wiki.get[CategoryMembersResponse](url))
    val startUrl = wiki.buildUrl(title, limit)

    ZStream.unfoldChunkZIO(Some(startUrl): Option[Uri]) {
      case None =>
        ZIO.succeed(Option.empty[(ZChunk[CategoryMember], Option[Uri])])
      case Some(url) =>
        getResponse(url).map { response =>
          val chunk   = ZChunk.from(response.members)
          val nextUrl = response.continue.map(token => wiki.buildUrl(title, limit, Some(token)))
          Some((chunk, nextUrl))
        }
    }
  }

  /** Stream revisions lazily by page title using ZIO Streams. */
  def revisionsStreamByTitle(
      titles: Seq[String],
      limit: Int = 10,
      fetchContent: Boolean = false
  )(implicit
      ev: F[RevisionsResponse] <:< ZIO[Any, Throwable, RevisionsResponse]
  ): ZStream[Any, Throwable, Page] =
    revisionsStreamZIO(token => wiki.buildUrl(titles, None, limit, token, fetchContent))

  /** Stream revisions lazily by page ID using ZIO Streams. */
  def revisionsStreamById(
      ids: Seq[Long],
      limit: Int = 10,
      fetchContent: Boolean = false
  )(implicit
      ev: F[RevisionsResponse] <:< ZIO[Any, Throwable, RevisionsResponse]
  ): ZStream[Any, Throwable, Page] =
    revisionsStreamZIO(token => wiki.buildUrl(Nil, Some(ids), limit, token, fetchContent))

  private def revisionsStreamZIO(
      url: Option[String] => Uri
  )(implicit
      ev: F[RevisionsResponse] <:< ZIO[Any, Throwable, RevisionsResponse]
  ): ZStream[Any, Throwable, Page] = {
    val getResponse: Uri => ZIO[Any, Throwable, RevisionsResponse] = u =>
      ev(wiki.get[RevisionsResponse](u))

    ZStream.unfoldChunkZIO(Some(None): Option[Option[String]]) {
      case None =>
        ZIO.succeed(Option.empty[(ZChunk[Page], Option[Option[String]])])
      case Some(token) =>
        getResponse(url(token)).map { response =>
          val chunk     = ZChunk.from(response.pages)
          val nextToken = response.continue.map(Some(_))
          Some((chunk, nextToken))
        }
    }
  }
}
