package ua.org.wikimedia.scalawiki.action

import ua.org.wikimedia.scalawiki.Site
import ua.org.wikimedia.scalawiki.model.ParamInfo

trait ParamInfoModule extends Site {

  def paramInfo(module: Module): ParamInfo = {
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