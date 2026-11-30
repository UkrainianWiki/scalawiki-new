package ua.org.wikimedia.scalawiki.model.imageinfo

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

case class MetadataItem(name: String, value: String)
object MetadataItem:
  def listFromValue(v: ujson.Value): List[MetadataItem] =
    v.arr.toList.map(m => MetadataItem(m("name").str, m("value").str))

case class ExtMetadataValue(value: String, source: String, hidden: Option[String] = None)
object ExtMetadataValue:
  def mapFromValue(v: ujson.Value): Map[String, ExtMetadataValue] =
    v.obj.toMap.view
      .mapValues(ev =>
        ExtMetadataValue(
          ev.obj.get("value").map(_.str).getOrElse(""),
          ev.obj.get("source").map(_.str).getOrElse("")
        )
      )
      .toMap
