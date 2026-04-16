package ua.org.wikimedia.scalawiki.action

import cats.effect.Async
import fs2.{Chunk, Stream}
import sttp.model.Uri
import ua.org.wikimedia.scalawiki.{HttpClient, Site}
import ua.org.wikimedia.scalawiki.model.{Page, RevisionsResponse}
import zio.{Chunk => ZChunk, ZIO}
import zio.stream.ZStream

/** https://www.mediawiki.org/wiki/API:Revisions
  */
trait RevisionsModule[F[_]] extends Site with HttpClient[F] {
  def revisionsByTitle(
      titles: Seq[String],
      limit: Int = 10,
      fetchContent: Boolean = false
  ): F[List[Page]] =
    revisionsFetch(token => buildUrl(titles, None, limit, token, fetchContent))

  def revisionsById(
      ids: Seq[Long],
      limit: Int = 10,
      fetchContent: Boolean = false
  ): F[List[Page]] =
    revisionsFetch(token => buildUrl(Nil, Some(ids), limit, token, fetchContent))

  def revisionsStreamByTitle(titles: Seq[String], limit: Int = 10, fetchContent: Boolean = false)(
      implicit F: Async[F]
  ): Stream[F, Page] =
    revisionsStream(token => buildUrl(titles, None, limit, token, fetchContent))

  def revisionsStreamById(ids: Seq[Long], limit: Int = 10, fetchContent: Boolean = false)(implicit
      F: Async[F]
  ): Stream[F, Page] =
    revisionsStream(token => buildUrl(Nil, Some(ids), limit, token, fetchContent))

  def revisionsStreamByTitleZIO(
      titles: Seq[String],
      limit: Int = 10,
      fetchContent: Boolean = false
  )(implicit
      ev: F[RevisionsResponse] <:< ZIO[Any, Throwable, RevisionsResponse]
  ): ZStream[Any, Throwable, Page] =
    revisionsStreamZIO(token => buildUrl(titles, None, limit, token, fetchContent))

  def revisionsStreamByIdZIO(
      ids: Seq[Long],
      limit: Int = 10,
      fetchContent: Boolean = false
  )(implicit
      ev: F[RevisionsResponse] <:< ZIO[Any, Throwable, RevisionsResponse]
  ): ZStream[Any, Throwable, Page] =
    revisionsStreamZIO(token => buildUrl(Nil, Some(ids), limit, token, fetchContent))

  private def revisionsFetch(url: Option[String] => Uri): F[List[Page]] = {
    val monad = backend.monad
    def go(token: Option[String], acc: Map[Long, Page]): F[List[Page]] =
      monad.flatMap(get[RevisionsResponse](url(token))) { response =>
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

  private def revisionsStream(url: Option[String] => Uri)(implicit
      F: Async[F]
  ): Stream[F, Page] =
    Stream.unfoldChunkEval[F, Option[Option[String]], Page](Some(None)) {
      case None => F.pure(None)
      case Some(token) =>
        F.map(get[RevisionsResponse](url(token))) { response =>
          val chunk = Chunk.from(response.pages)
          Some((chunk, response.continue.map(Some(_))))
        }
    }

  private def revisionsStreamZIO(
      url: Option[String] => Uri
  )(implicit
      ev: F[RevisionsResponse] <:< ZIO[Any, Throwable, RevisionsResponse]
  ): ZStream[Any, Throwable, Page] = {
    val getResponse: Uri => ZIO[Any, Throwable, RevisionsResponse] = u =>
      ev(get[RevisionsResponse](u))

    ZStream.unfoldChunkZIO(Some(None): Option[Option[String]]) {
      case None =>
        ZIO.succeed(Option.empty[(ZChunk[Page], Option[Option[String]])])
      case Some(token) =>
        getResponse(url(token)).map { response =>
          val chunk = ZChunk.from(response.pages)
          val nextToken: Option[Option[String]] = response.continue.map(Some(_))
          Some((chunk, nextToken))
        }
    }
  }

  private def buildUrl(
      titles: Seq[String],
      ids: Option[Seq[Long]],
      limit: Int,
      rvcontinue: Option[String],
      fetchContent: Boolean
  ): Uri = {
    val rvprop =
      if (fetchContent) "ids|timestamp|user|userid|comment|content"
      else "ids|timestamp|user|userid|comment"
    val base = baseUrl.withParams(
      "action" -> "query",
      "prop" -> "revisions",
      "rvprop" -> rvprop,
      "rvlimit" -> limit.toString,
      "format" -> "json",
      "formatversion" -> "2"
    )
    val withTargets =
      if (titles.nonEmpty) base.addParam("titles", titles.mkString("|"))
      else base.addParam("pageids", ids.get.mkString("|"))
    withTargets.addParam("rvcontinue", rvcontinue)
  }
}
