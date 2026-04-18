package ua.org.wikimedia.scalawiki.action.imageinfo

import sttp.model.Uri
import ua.org.wikimedia.scalawiki.Site

private[imageinfo] def buildImageInfoUrl(
    site: Site,
    titles: Seq[String],
    iipropStr: String,
    limit: Int
): Uri =
  site.baseUrl.withParams(
    "action"        -> "query",
    "prop"          -> "imageinfo",
    "iiprop"        -> iipropStr,
    "iilimit"       -> limit.toString,
    "titles"        -> titles.mkString("|"),
    "format"        -> "json",
    "formatversion" -> "2"
  )

private[imageinfo] def extractImageInfos(v: ujson.Value): List[ujson.Value] =
  v("query")("pages").arr.toList.flatMap { page =>
    page.obj.get("imageinfo").map(_.arr.toList).getOrElse(Nil)
  }
