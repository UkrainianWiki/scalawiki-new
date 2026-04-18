package ua.org.wikimedia.scalawiki

import sttp.client4.{Backend, DefaultSyncBackend, UriContext}
import sttp.shared.Identity
import ua.org.wikimedia.scalawiki.action.{
  CategoryMembersModule,
  Modules,
  ParamInfoModule,
  RevisionsModule
}
import ua.org.wikimedia.scalawiki.action.imageinfo.ImageInfoModule

trait Site {

  def host: String

  def baseUrl = uri"https://$host/w/api.php"

}

case class Wiki[F[_]](host: String, override val backend: Backend[F])
    extends HttpClient[F]
    with Site
    with ParamInfoModule[F]
    with CategoryMembersModule[F]
    with RevisionsModule[F]
    with ImageInfoModule[F]

object Wiki {

  /** Convenience constructor that infers F = Identity from DefaultSyncBackend. */
  def apply(host: String): Wiki[Identity] = new Wiki(host, DefaultSyncBackend())

  def main(args: Array[String]): Unit = {
    val wiki = Wiki("test.wikipedia.org")
    println(wiki.paramInfo(Modules.Main))
    println(wiki.paramInfo(Modules.ParamInfo))
    println(wiki.paramInfo(Modules.CategoryMembers))
  }
}
