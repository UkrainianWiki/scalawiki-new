package ua.org.wikimedia.mediawiki4s.action

import ua.org.wikimedia.mediawiki4s.{HttpClient, Site}
import ua.org.wikimedia.mediawiki4s.model.ParamInfo

/** https://www.mediawiki.org/wiki/API:Parameter_information
  */
trait ParamInfoModule[F[_]] extends Site with HttpClient[F] {

  def paramInfo(module: Module): F[ParamInfo] = {
    val url = baseUrl.withParams(
      "action" -> "paraminfo",
      "format" -> "json",
      "modules" -> module.fullName,
      "helpformat" -> "none",
      "formatversion" -> "2"
    )

    get[ParamInfo](url)
  }

}
