package ua.org.wikimedia.mediawiki4s.model.imageinfo

case class UrlInfo(url: String, descriptionUrl: String, descriptionShortUrl: String)
object UrlInfo:
  def fromValue(v: ujson.Value): UrlInfo =
    UrlInfo(
      url = v.obj.get("url").map(_.str).getOrElse(""),
      descriptionUrl = v.obj.get("descriptionurl").map(_.str).getOrElse(""),
      descriptionShortUrl = v.obj.get("descriptionshorturl").map(_.str).getOrElse("")
    )

case class SizeInfo(size: Long, width: Int, height: Int)
object SizeInfo:
  def fromValue(v: ujson.Value): SizeInfo =
    SizeInfo(
      size = v.obj.get("size").map(_.num.toLong).getOrElse(0L),
      width = v.obj.get("width").map(_.num.toInt).getOrElse(0),
      height = v.obj.get("height").map(_.num.toInt).getOrElse(0)
    )

case class MetadataItem(name: String, value: ujson.Value)
object MetadataItem:
  def listFromValue(v: ujson.Value): List[MetadataItem] =
    v.arr.toList.map(m => MetadataItem(m("name").str, m.obj.getOrElse("value", ujson.Null)))

case class ExtMetadataValue(value: String, source: String, hidden: Boolean = false)
object ExtMetadataValue:
  def mapFromValue(v: ujson.Value): Map[String, ExtMetadataValue] =
    v.obj.toMap.view
      .mapValues(ev =>
        ExtMetadataValue(
          ev.obj.get("value") match
            case Some(ujson.Str(s))      => s
            case Some(ujson.Null) | None => ""
            case Some(other)             => ujson.write(other),
          ev.obj.get("source").collect { case ujson.Str(s) => s }.getOrElse(""),
          ev.obj.contains("hidden")
        )
      )
      .toMap

/** One file's image info: `infos` holds its versions, latest first; empty when `missing`. A file
  * served from a shared repository (such as Commons) is not `missing`.
  */
type ImageInfoPage[I <: scala.NamedTuple.AnyNamedTuple] =
  (title: String, missing: Boolean, infos: List[I])
