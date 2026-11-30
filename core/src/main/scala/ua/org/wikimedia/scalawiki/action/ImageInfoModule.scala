package ua.org.wikimedia.scalawiki.action

import sttp.model.Uri
import ua.org.wikimedia.scalawiki.model.imageinfo.Props
import ua.org.wikimedia.scalawiki.{HttpClient, Site}
import upickle.default.*

import scala.NamedTuple.*

trait ImageInfoModule[F[_]] extends Site with HttpClient[F]:

  def imageInfo[ImageInfo <: AnyNamedTuple](
      titles: Seq[String],
      props: Props[ImageInfo],
      limit: Int = 50
  ): F[List[ImageInfo]] =
    val iiReader = reader[ujson.Value].map(v => props.build(v))
    given Reader[List[ImageInfo]] = reader[ujson.Value].map { v =>
      extractImageInfos(v).map(_.transform(iiReader))
    }
    get[List[ImageInfo]](buildImageInfoUrl(this, titles, props.iipropStr, limit))

private def buildImageInfoUrl(
    site: Site,
    titles: Seq[String],
    iipropStr: String,
    limit: Int
): Uri =
  site.baseUrl.withParams(
    "action" -> "query",
    "prop" -> "imageinfo",
    "iiprop" -> iipropStr,
    "iilimit" -> limit.toString,
    "titles" -> titles.mkString("|"),
    "format" -> "json",
    "formatversion" -> "2"
  )

private def extractImageInfos(v: ujson.Value): List[ujson.Value] =
  v("query")("pages").arr.toList.flatMap { page =>
    page.obj.get("imageinfo").map(_.arr.toList).getOrElse(Nil)
  }
