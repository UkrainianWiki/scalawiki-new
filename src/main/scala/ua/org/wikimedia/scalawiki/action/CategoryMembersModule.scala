package ua.org.wikimedia.scalawiki.action

import cats.effect.Async
import fs2.{Chunk, Stream}
import sttp.model.Uri
import ua.org.wikimedia.scalawiki.{HttpClient, Site}
import ua.org.wikimedia.scalawiki.model.{CategoryMember, CategoryMembersResponse}

/**
 * https://www.mediawiki.org/wiki/API:Categorymembers
 */
trait CategoryMembersModule[F[_]] extends Site with HttpClient[F] {

  /** Fetch all members of a category, following cmcontinue tokens until exhausted.
   *
   * For F = Identity (SyncBackend) this runs synchronously.
   * For F = IO the returned IO, when run, performs all requests sequentially.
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
   * Requires cats.effect.Async[F] — not available for F = Identity.
   * The next HTTP request is only issued when the stream consumer exhausts the current chunk.
   *
   * State encoding: Some(None) = fetch first page; Some(Some(token)) = fetch next page;
   * None = done (returned after the last page so the stream terminates cleanly).
   */
  def categoryMembersStream(title: String, limit: Int = 500)(
    implicit F: Async[F]
  ): Stream[F, CategoryMember] =
    Stream.unfoldChunkEval[F, Option[String], CategoryMember](None) {
      case None => F.pure(None)
      case Some(continue) =>
        F.map(get[CategoryMembersResponse](buildUrl(title, limit, Some(continue)))) { response =>
          val chunk = Chunk.from(response.members)
          val continue  = response.continue
          Some((chunk, continue))
        }
    }

  private def buildUrl(title: String, limit: Int, cmcontinue: Option[String]): Uri =
    baseUrl
      .withParams(
        "action"        -> "query",
        "list"          -> "categorymembers",
        "cmtitle"       -> title,
        "cmlimit"       -> limit.toString,
        "format"        -> "json",
        "formatversion" -> "2"
      )
      .addParam("cmcontinue", cmcontinue)

}
