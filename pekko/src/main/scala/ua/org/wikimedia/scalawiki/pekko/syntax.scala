package ua.org.wikimedia.scalawiki.pekko

import org.apache.pekko.NotUsed
import org.apache.pekko.stream.scaladsl.Source
import scala.concurrent.{ExecutionContext, Future}
import scala.language.implicitConversions
import sttp.model.Uri
import ua.org.wikimedia.scalawiki.Wiki
import ua.org.wikimedia.scalawiki.model.{
  CategoryMember,
  CategoryMembersResponse,
  Page,
  RevisionsResponse
}

object syntax extends PekkoSyntax

trait PekkoSyntax {
  implicit final def wikiPekkoSyntax[F[_]](wiki: Wiki[F]): WikiPekkoSyntax[F] =
    new WikiPekkoSyntax(wiki)
}

final class WikiPekkoSyntax[F[_]](private val wiki: Wiki[F]) {

  def categoryMembersStream(title: String, limit: Int = 500)(implicit
      ev: F[CategoryMembersResponse] <:< Future[CategoryMembersResponse],
      ec: ExecutionContext
  ): Source[CategoryMember, NotUsed] =
    Source
      .unfoldAsync(Option(wiki.buildUrl(title, limit)): Option[Uri]) {
        case None => Future.successful(None)
        case Some(url) =>
          ev(wiki.get[CategoryMembersResponse](url)).map { response =>
            val nextUrl = response.continue.map(t => wiki.buildUrl(title, limit, Some(t)))
            Some((nextUrl, response.members))
          }
      }
      .mapConcat(identity)

  def revisionsStreamByTitle(
      titles: Seq[String],
      limit: Int = 10,
      fetchContent: Boolean = false
  )(implicit
      ev: F[RevisionsResponse] <:< Future[RevisionsResponse],
      ec: ExecutionContext
  ): Source[Page, NotUsed] =
    revisionsStream(token => wiki.buildUrl(titles, None, limit, token, fetchContent))

  def revisionsStreamById(
      ids: Seq[Long],
      limit: Int = 10,
      fetchContent: Boolean = false
  )(implicit
      ev: F[RevisionsResponse] <:< Future[RevisionsResponse],
      ec: ExecutionContext
  ): Source[Page, NotUsed] =
    revisionsStream(token => wiki.buildUrl(Nil, Some(ids), limit, token, fetchContent))

  private def revisionsStream(
      url: Option[String] => Uri
  )(implicit
      ev: F[RevisionsResponse] <:< Future[RevisionsResponse],
      ec: ExecutionContext
  ): Source[Page, NotUsed] =
    Source
      .unfoldAsync(Some(None): Option[Option[String]]) {
        case None => Future.successful(None)
        case Some(token) =>
          ev(wiki.get[RevisionsResponse](url(token))).map { response =>
            val nextToken = response.continue.map(Some(_))
            Some((nextToken, response.pages))
          }
      }
      .mapConcat(identity)
}
