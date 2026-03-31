package ua.org.wikimedia.scalawiki.action
import cats.effect.Async
import fs2.{Chunk, Stream}
import sttp.model.Uri
import ua.org.wikimedia.scalawiki.{HttpClient, Site}
import ua.org.wikimedia.scalawiki.model.{Page, RevisionsResponse}
trait RevisionsModule[F[_]] extends Site with HttpClient[F] {
  def revisionsByTitle(titles: Seq[String], limit: Int = 10, fetchContent: Boolean = false): F[List[Page]] = {
    val monad = backend.monad
    def go(token: Option[String], acc: Map[Long, Page]): F[List[Page]] =
      monad.flatMap(get[RevisionsResponse](buildUrl(titles, None, limit, token, fetchContent))) { response =>
        val updatedAcc = response.pages.foldLeft(acc) { (m, page) =>
          val existing = m.getOrElse(page.pageid, page.copy(revisions = Nil))
          m.updated(page.pageid, existing.copy(revisions = existing.revisions ++ page.revisions))
        }
        response.continue match {
          case Some(next) => go(Some(next), updatedAcc)
          case None       => monad.unit(updatedAcc.values.toList)
        }
      }
    go(None, Map.empty)
  }

  def revisionsById(ids: Seq[Long], limit: Int = 10, fetchContent: Boolean = false): F[List[Page]] = {
    val monad = backend.monad
    def go(token: Option[String], acc: Map[Long, Page]): F[List[Page]] =
      monad.flatMap(get[RevisionsResponse](buildUrl(Nil, Some(ids), limit, token, fetchContent))) { response =>
        val updatedAcc = response.pages.foldLeft(acc) { (m, page) =>
          val existing = m.getOrElse(page.pageid, page.copy(revisions = Nil))
          m.updated(page.pageid, existing.copy(revisions = existing.revisions ++ page.revisions))
        }
        response.continue match {
          case Some(next) => go(Some(next), updatedAcc)
          case None       => monad.unit(updatedAcc.values.toList)
        }
      }
    go(None, Map.empty)
  }

  def revisionsStreamByTitle(titles: Seq[String], limit: Int = 10, fetchContent: Boolean = false)(implicit F: Async[F]): Stream[F, Page] = {
    Stream.unfoldChunkEval[F, Option[Option[String]], Page](Some(None)) {
      case None => F.pure(None)
      case Some(token) =>
        F.map(get[RevisionsResponse](buildUrl(titles, None, limit, token, fetchContent))) { response =>
          val chunk = Chunk.from(response.pages)
          Some((chunk, response.continue.map(Some(_))))
        }
    }
  }

  def revisionsStreamById(ids: Seq[Long], limit: Int = 10, fetchContent: Boolean = false)(implicit F: Async[F]): Stream[F, Page] = {
    Stream.unfoldChunkEval[F, Option[Option[String]], Page](Some(None)) {
      case None => F.pure(None)
      case Some(token) =>
        F.map(get[RevisionsResponse](buildUrl(Nil, Some(ids), limit, token, fetchContent))) { response =>
          val chunk = Chunk.from(response.pages)
          Some((chunk, response.continue.map(Some(_))))
        }
    }
  }

  private def buildUrl(titles: Seq[String], ids: Option[Seq[Long]], limit: Int, rvcontinue: Option[String], fetchContent: Boolean): Uri = {
    val rvprop = if (fetchContent) "ids|timestamp|user|userid|comment|content"
                 else "ids|timestamp|user|userid|comment"
    val base = baseUrl.withParams(
      "action" -> "query",
      "prop" -> "revisions",
      "rvprop" -> rvprop,
      "rvlimit" -> limit.toString,
      "format" -> "json",
      "formatversion" -> "2"
    )
    val withTargets = if (titles.nonEmpty) base.addParam("titles", titles.mkString("|"))
                      else base.addParam("pageids", ids.get.mkString("|"))
    withTargets.addParam("rvcontinue", rvcontinue)
  }
}
