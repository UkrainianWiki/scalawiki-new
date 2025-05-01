package ua.org.wikimedia.scalawiki

import sttp.client4.{IsOption, UriContext}
import sttp.client4.upicklejson.default.upickleApi
import sttp.model.Uri
import ua.org.wikimedia.scalawiki.action.{Modules, ParamInfoModule}

trait Site extends HttpClient {

  def host: String = "test.wikipedia.org"

  def baseUrl = uri"https://$host/w/api.php"

  def get[T: upickleApi.Reader: IsOption](url: Uri): T = send(url).body
}

object Wiki extends Site with ParamInfoModule {

  def main(args: Array[String]): Unit = {
    println(Wiki.paramInfo(Modules.Main))
    println(Wiki.paramInfo(Modules.ParamInfo))
    println(Wiki.paramInfo(Modules.CategoryMembers))
  }
}
