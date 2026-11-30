package ua.org.wikimedia.mediawiki4s.model.imageinfo

import scala.NamedTuple.*
import scala.collection.immutable.Map as IMap

case class Props[Fields <: AnyNamedTuple](
    iipropParts: Set[String],
    private val builders: Vector[ujson.Value => Any]
):
  def iipropStr: String = iipropParts.toList.sorted.mkString("|")

  def build(v: ujson.Value): Fields =
    Tuple
      .fromArray(builders.iterator.map(_(v)).toArray.asInstanceOf[Array[Object]])
      .asInstanceOf[Fields]

  def ++[F2 <: AnyNamedTuple](other: Props[F2]): Props[Concat[Fields, F2]] =
    val dup = iipropParts.intersect(other.iipropParts)
    require(dup.isEmpty, s"Duplicate iiprop parts: ${dup.toList.sorted.mkString(", ")}")
    Props(iipropParts ++ other.iipropParts, builders ++ other.builders)

object Props:
  private type ExtMetaMap = IMap[String, ExtMetadataValue]

  val timestamp: Props[(timestamp: String)] =
    Props(Set("timestamp"), Vector(v => v.obj.get("timestamp").map(_.str).getOrElse("")))

  val user: Props[(user: String)] =
    Props(Set("user"), Vector(v => v.obj.get("user").map(_.str).getOrElse("")))

  val userid: Props[(userid: Long)] =
    Props(Set("userid"), Vector(v => v.obj.get("userid").map(_.num.toLong).getOrElse(0L)))

  val comment: Props[(comment: String)] =
    Props(Set("comment"), Vector(v => v.obj.get("comment").map(_.str).getOrElse("")))

  val parsedcomment: Props[(parsedComment: String)] =
    Props(Set("parsedcomment"), Vector(v => v.obj.get("parsedcomment").map(_.str).getOrElse("")))

  val canonicaltitle: Props[(canonicalTitle: String)] =
    Props(Set("canonicaltitle"), Vector(v => v.obj.get("canonicaltitle").map(_.str).getOrElse("")))

  val url: Props[(urlInfo: UrlInfo)] =
    Props(Set("url"), Vector(v => UrlInfo.fromValue(v)))

  val size: Props[(sizeInfo: SizeInfo)] =
    Props(Set("size"), Vector(v => SizeInfo.fromValue(v)))

  val sha1: Props[(sha1: String)] =
    Props(Set("sha1"), Vector(v => v.obj.get("sha1").map(_.str).getOrElse("")))

  val mime: Props[(mime: String)] =
    Props(Set("mime"), Vector(v => v.obj.get("mime").map(_.str).getOrElse("")))

  val thumbmime: Props[(thumbMime: String)] =
    Props(Set("thumbmime"), Vector(v => v.obj.get("thumbmime").map(_.str).getOrElse("")))

  val mediatype: Props[(mediaType: String)] =
    Props(Set("mediatype"), Vector(v => v.obj.get("mediatype").map(_.str).getOrElse("")))

  val metadata: Props[(metadata: List[MetadataItem])] =
    Props(
      Set("metadata"),
      Vector(v => v.obj.get("metadata").map(MetadataItem.listFromValue).getOrElse(Nil))
    )

  val commonmetadata: Props[(commonMetadata: List[MetadataItem])] =
    Props(
      Set("commonmetadata"),
      Vector(v => v.obj.get("commonmetadata").map(MetadataItem.listFromValue).getOrElse(Nil))
    )

  val extmetadata: Props[(extMetadata: ExtMetaMap)] =
    Props(
      Set("extmetadata"),
      Vector(v =>
        v.obj
          .get("extmetadata")
          .map(ExtMetadataValue.mapFromValue)
          .getOrElse(IMap.empty[String, ExtMetadataValue])
      )
    )

  val archivename: Props[(archiveName: String)] =
    Props(
      Set("archivename"),
      Vector(v => v.obj.get("archivename").filter(_ != ujson.Null).map(_.str).getOrElse(""))
    )

  val bitdepth: Props[(bitDepth: Int)] =
    Props(Set("bitdepth"), Vector(v => v.obj.get("bitdepth").map(_.num.toInt).getOrElse(0)))

  val uploadwarning: Props[(uploadWarning: String)] =
    Props(Set("uploadwarning"), Vector(v => v.obj.get("uploadwarning").map(_.str).getOrElse("")))
