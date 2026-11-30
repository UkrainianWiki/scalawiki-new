package ua.org.wikimedia.mediawiki4s.action

import sttp.model.Uri
import ua.org.wikimedia.mediawiki4s.model.imageinfo.{ImageInfoPage, Props}
import ua.org.wikimedia.mediawiki4s.{HttpClient, Site}
import upickle.default.*

import scala.NamedTuple.AnyNamedTuple

/** https://www.mediawiki.org/wiki/API:Imageinfo
  */
trait ImageInfoModule[F[_]] extends Site with HttpClient[F] with PagesByTitle[F]:

  /** Image info of the given files (at most 50), one entry per file. Each file gets up to `limit`
    * versions, latest first; the default `1` returns only the latest version. Missing files come
    * back with `missing = true` and no infos; a file from a shared repository (such as Commons,
    * queried from another wiki) is not missing and carries its infos.
    *
    * Results carry the API's normalized title (e.g. `File:Example_image.jpg` comes back as
    * `File:Example image.jpg`) and come in the API's response order, not in input order.
    */
  def imageInfo[I <: AnyNamedTuple](
      titles: Seq[String],
      props: Props[I],
      limit: Int = 1
  ): F[List[ImageInfoPage[I]]] =
    given Reader[ImageInfoBatch[I]] = reader[ujson.Value].map(v => parseBatch(v, props))
    fetchPagesByTitle[ImageInfoBatch[I], ImageInfoPage[I]](
      token => imageInfoUrl(titles, props.iipropStr, limit, token),
      _.pages,
      _.iicontinue,
      _.title,
      (existing, later) =>
        (title = existing.title, missing = existing.missing, infos = existing.infos ++ later.infos)
    )

  private[mediawiki4s] def imageInfoUrl(
      titles: Seq[String],
      iiprop: String,
      limit: Int,
      iicontinue: Option[String]
  ): Uri =
    require(titles.nonEmpty, "titles must be non-empty")
    require(titles.size <= 50, s"at most 50 pages per request, got ${titles.size}")
    baseUrl
      .withParams(
        "action" -> "query",
        "prop" -> "imageinfo",
        "iiprop" -> iiprop,
        "iilimit" -> limit.toString,
        "titles" -> titles.mkString("|"),
        "format" -> "json",
        "formatversion" -> "2"
      )
      .addParam("iicontinue", iicontinue)

private type ImageInfoBatch[I <: AnyNamedTuple] =
  (pages: List[ImageInfoPage[I]], iicontinue: Option[String])

private def parseBatch[I <: AnyNamedTuple](v: ujson.Value, props: Props[I]): ImageInfoBatch[I] =
  val pages = v.obj
    .get("query")
    .flatMap(_.obj.get("pages"))
    .map(_.arr.toList)
    .getOrElse(Nil)
    .map { page =>
      (
        title = page("title").str,
        // a file from a shared repository (Commons) is "missing" locally but "known"
        missing = flag(page, "missing") && !flag(page, "known"),
        infos = page.obj.get("imageinfo").map(_.arr.toList.map(props.build)).getOrElse(Nil)
      )
    }
  val iicontinue = v.obj.get("continue").flatMap(_.obj.get("iicontinue")).map(_.str)
  (pages = pages, iicontinue = iicontinue)

private def flag(page: ujson.Value, name: String): Boolean = page.obj.get(name).exists(_.bool)
