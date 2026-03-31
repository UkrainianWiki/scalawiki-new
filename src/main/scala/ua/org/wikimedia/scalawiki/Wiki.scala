package ua.org.wikimedia.scalawiki

import sttp.client4.UriContext
import ua.org.wikimedia.scalawiki.action.{Modules, ParamInfoModule}

trait Site {

  def host: String

  def baseUrl = uri"https://$host/w/api.php"

}

case class Wiki(override val host: String) extends HttpClientDefault with Site with ParamInfoModule

object Wiki {

  def main(args: Array[String]): Unit = {
    val wiki = Wiki("test.wikipedia.org")
    println(wiki.paramInfo(Modules.Main))
    println(wiki.paramInfo(Modules.ParamInfo))
    println(wiki.paramInfo(Modules.CategoryMembers))
  }
}
