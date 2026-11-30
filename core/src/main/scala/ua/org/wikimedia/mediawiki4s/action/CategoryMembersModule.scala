package ua.org.wikimedia.mediawiki4s.action

import sttp.model.Uri
import ua.org.wikimedia.mediawiki4s.{HttpClient, Site}
import ua.org.wikimedia.mediawiki4s.model.{CategoryMember, CategoryMembersResponse}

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
      monad.flatMap(
        monad.flatMap(monad.eval(categoryMembersUrl(title, limit, token)))(
          get[CategoryMembersResponse]
        )
      ) { response =>
        response.continue match {
          case Some(next) => go(Some(next), acc ++ response.members)
          case None       => monad.unit(acc ++ response.members)
        }
      }

    go(None, Nil)
  }

  private[mediawiki4s] def categoryMembersUrl(
      title: String,
      limit: Int,
      cmcontinue: Option[String] = None
  ): Uri =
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
