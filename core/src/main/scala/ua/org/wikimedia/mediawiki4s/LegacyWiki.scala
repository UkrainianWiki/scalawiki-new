package ua.org.wikimedia.mediawiki4s

import sttp.client4.{Backend, DefaultSyncBackend, UriContext}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.action.{
  CategoryMembersModule,
  ImageInfoModule,
  ParamInfoModule,
  RevisionsModule
}

trait Site {

  def host: String

  def baseUrl = uri"https://$host/w/api.php"

}

case class LegacyWiki[F[_]](host: String, override val backend: Backend[F])
    extends HttpClient[F]
    with Site
    with ParamInfoModule[F]
    with CategoryMembersModule[F]
    with RevisionsModule[F]
    with ImageInfoModule[F]

object LegacyWiki {

  /** Convenience constructor that infers F = Identity from DefaultSyncBackend. */
  def apply(host: String): LegacyWiki[Identity] = new LegacyWiki(host, DefaultSyncBackend())
}
