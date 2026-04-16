package ua.org.wikimedia.scalawiki.action

import cats.effect.Async
import fs2.{Chunk, Stream}
import sttp.model.Uri
import ua.org.wikimedia.scalawiki.{HttpClient, Site}
import ua.org.wikimedia.scalawiki.model.{CategoryMember, CategoryMembersResponse}
import zio.{Chunk => ZChunk, ZIO}
import zio.stream.ZStream

/** https://www.mediawiki.org/wiki/API:Categorymembers
  */
trait CategoryMembersModule[F[_]] extends Site with HttpClient[F] {

  /** Fetch all members of a category, following cmcontinue tokens until exhausted.
    *
    * For F = Identity (SyncBackend) this runs synchronously. For F = IO the returned IO, when run,
    * performs all requests sequentially.
    */
  def categoryMembers(title: String, limit: Int = 500): F[List[CategoryMember]] = {
    val monad = backend.monad

    def go(token: Option[String], acc: List[CategoryMember]): F[List[CategoryMember]] =
      monad.flatMap(get[CategoryMembersResponse](buildUrl(title, limit, token))) { response =>
        response.continue match {
          case Some(next) => go(Some(next), acc ++ response.members)
          case None       => monad.unit(acc ++ response.members)
        }
      }

    go(None, Nil)
  }

  /** Stream category members lazily, one API page per fs2 chunk.
    *
    * Requires cats.effect.Async[F] — not available for F = Identity. The next HTTP request is only
    * issued when the stream consumer exhausts the current chunk.
    */
  def categoryMembersStream(title: String, limit: Int = 500)(implicit
      F: Async[F]
  ): Stream[F, CategoryMember] = {
    val startUrl = buildUrl(title, limit)
    Stream.unfoldChunkEval[F, Option[Uri], CategoryMember](Some(startUrl)) {
      case None => F.pure(None)
      case Some(url) =>
        F.map(get[CategoryMembersResponse](url)) { response =>
          val chunk = Chunk.from(response.members)
          val nextUrl = response.continue.map(_ => buildUrl(title, limit, response.continue))
          Some((chunk, nextUrl))
        }
    }
  }

  /** Stream category members lazily using ZIO Streams, one API page per chunk.
    *
    * Returns a ZStream that lazily fetches pages as needed. The next HTTP request is only issued
    * when the stream consumer exhausts the current chunk.
    *
    * Note: This method is only available when F = Task (ZIO backend).
    */
  def categoryMembersStreamZIO(
      title: String,
      limit: Int = 500
  )(implicit
      ev: F[CategoryMembersResponse] <:< ZIO[Any, Throwable, CategoryMembersResponse]
  ): ZStream[Any, Throwable, CategoryMember] = {
    val getResponse: Uri => ZIO[Any, Throwable, CategoryMembersResponse] = url =>
      ev(get[CategoryMembersResponse](url))
    val startUrl = buildUrl(title, limit)

    ZStream.unfoldChunkZIO(Some(startUrl): Option[Uri]) {
      case None =>
        ZIO.succeed(Option.empty[(ZChunk[CategoryMember], Option[Uri])])
      case Some(url) =>
        getResponse(url).map { response =>
          val chunk = ZChunk.from(response.members)
          val nextUrl: Option[Uri] =
            response.continue.map(_ => buildUrl(title, limit, response.continue))
          Some((chunk, nextUrl))
        }
    }
  }

  private def buildUrl(title: String, limit: Int, cmcontinue: Option[String] = None): Uri =
    baseUrl
      .withParams(
        "action" -> "query",
        "list" -> "categorymembers",
        "cmtitle" -> title,
        "cmlimit" -> limit.toString,
        "format" -> "json",
        "formatversion" -> "2"
      )
      .addParam("cmcontinue", cmcontinue)

}
