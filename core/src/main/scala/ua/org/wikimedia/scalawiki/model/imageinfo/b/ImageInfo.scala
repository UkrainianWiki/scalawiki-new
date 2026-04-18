package ua.org.wikimedia.scalawiki.model.imageinfo.b

import ua.org.wikimedia.scalawiki.model.imageinfo.*
import upickle.default.*

class ImageInfo[S <: Tuple](
  private val _timestamp:      String | None.type,
  private val _user:           String | None.type,
  private val _userid:         Long | None.type,
  private val _comment:        String | None.type,
  private val _parsedComment:  String | None.type,
  private val _canonicalTitle: String | None.type,
  private val _urlInfo:        UrlInfo | None.type,
  private val _sizeInfo:       SizeInfo | None.type,
  private val _sha1:           String | None.type,
  private val _mime:           String | None.type,
  private val _thumbMime:      String | None.type,
  private val _mediaType:      String | None.type,
  private val _metadata:       List[MetadataItem] | None.type,
  private val _commonMetadata: List[MetadataItem] | None.type,
  private val _extMetadata:    Map[String, ExtMetadataValue] | None.type,
  private val _archiveName:    String | None.type,
  private val _bitDepth:       Int | None.type,
  private val _uploadWarning:  String | None.type
):
  def timestamp(using HasProp[S, TimestampTag]):           String                        = _timestamp.asInstanceOf[String]
  def user(using HasProp[S, UserTag]):                     String                        = _user.asInstanceOf[String]
  def userid(using HasProp[S, UserIdTag]):                 Long                          = _userid.asInstanceOf[Long]
  def comment(using HasProp[S, CommentTag]):               String                        = _comment.asInstanceOf[String]
  def parsedComment(using HasProp[S, ParsedCommentTag]):   String                        = _parsedComment.asInstanceOf[String]
  def canonicalTitle(using HasProp[S, CanonicalTitleTag]): String                        = _canonicalTitle.asInstanceOf[String]
  def urlInfo(using HasProp[S, UrlTag]):                   UrlInfo                       = _urlInfo.asInstanceOf[UrlInfo]
  def sizeInfo(using HasProp[S, SizeTag]):                 SizeInfo                      = _sizeInfo.asInstanceOf[SizeInfo]
  def sha1(using HasProp[S, Sha1Tag]):                     String                        = _sha1.asInstanceOf[String]
  def mime(using HasProp[S, MimeTag]):                     String                        = _mime.asInstanceOf[String]
  def thumbMime(using HasProp[S, ThumbMimeTag]):           String                        = _thumbMime.asInstanceOf[String]
  def mediaType(using HasProp[S, MediaTypeTag]):           String                        = _mediaType.asInstanceOf[String]
  def metadata(using HasProp[S, MetadataTag]):             List[MetadataItem]            = _metadata.asInstanceOf[List[MetadataItem]]
  def commonMetadata(using HasProp[S, CommonMetadataTag]): List[MetadataItem]            = _commonMetadata.asInstanceOf[List[MetadataItem]]
  def extMetadata(using HasProp[S, ExtMetadataTag]):       Map[String, ExtMetadataValue] = _extMetadata.asInstanceOf[Map[String, ExtMetadataValue]]
  def archiveName(using HasProp[S, ArchiveNameTag]):       String                        = _archiveName.asInstanceOf[String]
  def bitDepth(using HasProp[S, BitDepthTag]):             Int                           = _bitDepth.asInstanceOf[Int]
  def uploadWarning(using HasProp[S, UploadWarningTag]):   String                        = _uploadWarning.asInstanceOf[String]

object ImageInfo:
  def reader[S <: Tuple](props: Props[S]): Reader[ImageInfo[S]] =
    upickle.default.reader[ujson.Value].map { v =>
      val obj = v.obj
      val iip = props.iipropParts

      def str(k: String): String | None.type =
        if iip(k) then obj.get(k).filter(_ != ujson.Null).map(_.str).getOrElse("") else None

      def lng(k: String): Long | None.type =
        if iip(k) then obj.get(k).filter(_ != ujson.Null).map(_.num.toLong).getOrElse(0L) else None

      def int(k: String): Int | None.type =
        if iip(k) then obj.get(k).filter(_ != ujson.Null).map(_.num.toInt).getOrElse(0) else None

      new ImageInfo[S](
        _timestamp      = str("timestamp"),
        _user           = str("user"),
        _userid         = lng("userid"),
        _comment        = str("comment"),
        _parsedComment  = str("parsedcomment"),
        _canonicalTitle = str("canonicaltitle"),
        _urlInfo        = if iip("url") then UrlInfo.fromValue(v) else None,
        _sizeInfo       = if iip("size") then SizeInfo.fromValue(v) else None,
        _sha1           = str("sha1"),
        _mime           = str("mime"),
        _thumbMime      = str("thumbmime"),
        _mediaType      = str("mediatype"),
        _metadata       = if iip("metadata") then
          obj.get("metadata").map(MetadataItem.listFromValue).getOrElse(Nil) else None,
        _commonMetadata = if iip("commonmetadata") then
          obj.get("commonmetadata").map(MetadataItem.listFromValue).getOrElse(Nil) else None,
        _extMetadata    = if iip("extmetadata") then
          obj.get("extmetadata").map(ExtMetadataValue.mapFromValue).getOrElse(Map.empty) else None,
        _archiveName    = str("archivename"),
        _bitDepth       = int("bitdepth"),
        _uploadWarning  = str("uploadwarning")
      )
    }
