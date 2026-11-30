package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.model.imageinfo.{ImageInfoPage, Props}

import scala.NamedTuple.AnyNamedTuple

/** The parameters of `prop=imageinfo`. https://www.mediawiki.org/wiki/API:Imageinfo */
final class ImageInfoParams private (private val entries: Vector[(String, ParamValue)]):

  private def set(name: String, value: ParamValue): ImageInfoParams =
    val at = entries.indexWhere(_._1 == name)
    new ImageInfoParams(
      if at >= 0 then entries.updated(at, name -> value) else entries :+ (name -> value)
    )

  def prop(values: String*): ImageInfoParams = set("iiprop", Multi(values))
  def limit(n: Int): ImageInfoParams = set("iilimit", Single(n.toString))

  def toParams: Vector[(String, ParamValue)] = entries

object ImageInfoParams:
  def apply(): ImageInfoParams = new ImageInfoParams(Vector.empty)

/** Response tier: selected, by the existing `Props`. Replaced by `Fields` in Project 2. */
object ImageInfo:
  private val MaxTitles = 50

  /** One `ImageInfoPage` fragment per page per response; `merge` joins them. Each file gets up to
    * `limit` versions, latest first. A file from a shared repository is not missing.
    */
  def apply[I <: AnyNamedTuple](
      titles: Seq[String],
      props: Props[I],
      limit: Int = 1
  ): PagedCall[ImageInfoPage[I]] =
    PagedCall(request(titles, props, limit))(response => decode(response.body, props))

  /** Joins fragments by title in first-seen order, concatenating `infos`. */
  def merge[I <: AnyNamedTuple](fragments: Vector[ImageInfoPage[I]]): Vector[ImageInfoPage[I]] =
    val order = fragments.map(_.title).distinct
    val joined = fragments.groupBy(_.title).view.mapValues { group =>
      (
        title = group.head.title,
        missing = group.head.missing,
        infos = group.flatMap(_.infos).toList
      )
    }
    order.map(joined)

  private def request[I <: AnyNamedTuple](
      titles: Seq[String],
      props: Props[I],
      limit: Int
  ): ApiRequest =
    require(titles.nonEmpty, "at least one title is required")
    require(titles.size <= MaxTitles, s"at most $MaxTitles titles per request, got ${titles.size}")
    val params = ImageInfoParams().prop(props.iipropParts.toSeq.sorted*).limit(limit)
    ApiRequest(
      "query",
      Seq("prop" -> Single("imageinfo")) ++ params.toParams ++ Seq("titles" -> Multi(titles))*
    )

  private def decode[I <: AnyNamedTuple](
      body: ujson.Value,
      props: Props[I]
  ): Vector[ImageInfoPage[I]] =
    // an absent "query" or "pages" means no pages
    body.obj
      .get("query")
      .flatMap(_.obj.get("pages"))
      .fold(Vector.empty[ImageInfoPage[I]]) {
        _.arr.toVector.map { page =>
          (
            title = page("title").str,
            // a file from a shared repository (Commons) is "missing" locally but "known"
            missing = flag(page, "missing") && !flag(page, "known"),
            infos = page.obj.get("imageinfo").map(_.arr.toList.map(props.build)).getOrElse(Nil)
          )
        }
      }

  private def flag(page: ujson.Value, name: String): Boolean = page.obj.get(name).exists(_.bool)
