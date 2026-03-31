package ua.org.wikimedia.scalawiki

import sttp.client4.{DefaultSyncBackend, SyncBackend, UriContext}
import ua.org.wikimedia.scalawiki.action.{Modules, ParamInfoModule}

trait Site {

  def host: String

  def baseUrl = uri"https://$host/w/api.php"

}

case class Wiki(host: String, override val backend: SyncBackend = DefaultSyncBackend())
    extends HttpClientDefault(backend) with Site with ParamInfoModule

object Wiki {

  def main(args: Array[String]): Unit = {
    val wiki = Wiki("test.wikipedia.org")
    println(wiki.paramInfo(Modules.Main))
    println(wiki.paramInfo(Modules.ParamInfo))
    println(wiki.paramInfo(Modules.CategoryMembers))
  }
}
