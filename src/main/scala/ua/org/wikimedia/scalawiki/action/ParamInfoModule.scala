package ua.org.wikimedia.scalawiki.action

import sttp.client4.{Response, UriContext}
import sttp.model.Uri
import ua.org.wikimedia.scalawiki.HttpClient
import ua.org.wikimedia.scalawiki.model.{Paraminfo, WikiResponse}

trait Site {
  def baseUrl = uri"https://test.wikipedia.org/w/api.php"

  def get(url: Uri): Paraminfo = HttpClient.send(url).body
}

object Wiki extends Site with ParamInfo

trait ParamInfo extends Site {

  def paramInfo(module: Module): Paraminfo = {
    val url = baseUrl.withParams(
      "action" -> "paraminfo",
      "format" -> "json",
      "modules" -> module.fullName,
      "helpformat" -> "none", "formatversion" -> "2"
    )

    get(url)
  }

}


object ParamInfo extends Module("paraminfo") {

  def main(args: Array[String]): Unit = {
    println(Wiki.paramInfo(Main))
    //println(Wiki.paramInfo(ParamInfo))
  }
}