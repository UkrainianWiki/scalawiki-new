package ua.org.wikimedia.scalawiki.action

import sttp.model.Uri
import ua.org.wikimedia.scalawiki.model.imageinfo.{ImageInfoPage, Props}
import ua.org.wikimedia.scalawiki.{HttpClient, Site}
import upickle.default.*

import scala.NamedTuple.AnyNamedTuple

/** https://www.mediawiki.org/wiki/API:Imageinfo
  */
trait ImageInfoModule[F[_]] extends Site with HttpClient[F]:

  /** Image info of the given files (at most 50), one entry per file in first-seen order. Each file
    * gets up to `limit` versions, latest first; the default `1` returns only the latest version.
    * Missing files come back with `missing = true` and no infos.
    */
  def imageInfo[I <: AnyNamedTuple](
      titles: Seq[String],
      props: Props[I],
      limit: Int = 1
  ): F[List[ImageInfoPage[I]]] =
    val monad = backend.monad
    given Reader[ImageInfoBatch[I]] = reader[ujson.Value].map(v => parseBatch(v, props))
    // keyed by title (unique per response after normalization); `order` is first-seen order
    def go(
        token: Option[String],
        acc: Map[String, ImageInfoPage[I]],
        order: Vector[String]
    ): F[List[ImageInfoPage[I]]] =
      monad.flatMap(get[ImageInfoBatch[I]](imageInfoUrl(titles, props.iipropStr, limit, token))) {
        batch =>
          val (updatedAcc, updatedOrder) = batch.pages.foldLeft((acc, order)) {
            case ((m, o), page) =>
              m.get(page.title) match
                case Some(existing) =>
                  val merged =
                    (
                      title = existing.title,
                      missing = existing.missing,
                      infos = existing.infos ++ page.infos
                    )
                  (m.updated(page.title, merged), o)
                case None => (m.updated(page.title, page), o :+ page.title)
          }
          batch.iicontinue match
            case Some(next) => go(Some(next), updatedAcc, updatedOrder)
            case None       => monad.unit(updatedOrder.map(updatedAcc).toList)
      }
    go(None, Map.empty, Vector.empty)

  private[scalawiki] def imageInfoUrl(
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
        missing = page.obj.get("missing").exists(_.bool),
        infos = page.obj.get("imageinfo").map(_.arr.toList.map(props.build)).getOrElse(Nil)
      )
    }
  val iicontinue = v.obj.get("continue").flatMap(_.obj.get("iicontinue")).map(_.str)
  (pages = pages, iicontinue = iicontinue)
