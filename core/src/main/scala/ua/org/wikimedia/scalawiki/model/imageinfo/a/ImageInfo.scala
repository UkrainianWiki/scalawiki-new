package ua.org.wikimedia.scalawiki.model.imageinfo.a

import ua.org.wikimedia.scalawiki.model.imageinfo.*
import upickle.default.*

case class ImageInfo[
  Ts <: TimestampOpt, Us <: UserOpt, Ui <: UserIdOpt, Co <: CommentOpt,
  Pc <: ParsedCommentOpt, Ct <: CanonicalTitleOpt, Ur <: UrlInfoOpt, Si <: SizeInfoOpt,
  Sh <: Sha1Opt, Mi <: MimeOpt, Tm <: ThumbMimeOpt, Mt <: MediaTypeOpt,
  Me <: MetadataOpt, Cm <: CommonMetadataOpt, Em <: ExtMetadataOpt,
  An <: ArchiveNameOpt, Bd <: BitDepthOpt, Uw <: UploadWarningOpt
](
  timestamp:      Ts,
  user:           Us,
  userid:         Ui,
  comment:        Co,
  parsedComment:  Pc,
  canonicalTitle: Ct,
  urlInfo:        Ur,
  sizeInfo:       Si,
  sha1:           Sh,
  mime:           Mi,
  thumbMime:      Tm,
  mediaType:      Mt,
  metadata:       Me,
  commonMetadata: Cm,
  extMetadata:    Em,
  archiveName:    An,
  bitDepth:       Bd,
  uploadWarning:  Uw
)

object ImageInfo:
  def reader[
    Ts <: TimestampOpt, Us <: UserOpt, Ui <: UserIdOpt, Co <: CommentOpt,
    Pc <: ParsedCommentOpt, Ct <: CanonicalTitleOpt, Ur <: UrlInfoOpt, Si <: SizeInfoOpt,
    Sh <: Sha1Opt, Mi <: MimeOpt, Tm <: ThumbMimeOpt, Mt <: MediaTypeOpt,
    Me <: MetadataOpt, Cm <: CommonMetadataOpt, Em <: ExtMetadataOpt,
    An <: ArchiveNameOpt, Bd <: BitDepthOpt, Uw <: UploadWarningOpt
  ](
    props: Props[Ts, Us, Ui, Co, Pc, Ct, Ur, Si, Sh, Mi, Tm, Mt, Me, Cm, Em, An, Bd, Uw]
  ): Reader[ImageInfo[Ts, Us, Ui, Co, Pc, Ct, Ur, Si, Sh, Mi, Tm, Mt, Me, Cm, Em, An, Bd, Uw]] =
    upickle.default.reader[ujson.Value].map { v =>
      val obj = v.obj
      val iip = props.iipropParts

      def str(k: String): String | None.type =
        if iip(k) then obj.get(k).filter(_ != ujson.Null).map(_.str).getOrElse("") else None

      def lng(k: String): Long | None.type =
        if iip(k) then obj.get(k).filter(_ != ujson.Null).map(_.num.toLong).getOrElse(0L) else None

      def int(k: String): Int | None.type =
        if iip(k) then obj.get(k).filter(_ != ujson.Null).map(_.num.toInt).getOrElse(0) else None

      ImageInfo(
        timestamp      = str("timestamp").asInstanceOf[Ts],
        user           = str("user").asInstanceOf[Us],
        userid         = lng("userid").asInstanceOf[Ui],
        comment        = str("comment").asInstanceOf[Co],
        parsedComment  = str("parsedcomment").asInstanceOf[Pc],
        canonicalTitle = str("canonicaltitle").asInstanceOf[Ct],
        urlInfo        = (if iip("url") then UrlInfo.fromValue(v) else None).asInstanceOf[Ur],
        sizeInfo       = (if iip("size") then SizeInfo.fromValue(v) else None).asInstanceOf[Si],
        sha1           = str("sha1").asInstanceOf[Sh],
        mime           = str("mime").asInstanceOf[Mi],
        thumbMime      = str("thumbmime").asInstanceOf[Tm],
        mediaType      = str("mediatype").asInstanceOf[Mt],
        metadata       = (if iip("metadata") then
          obj.get("metadata").map(MetadataItem.listFromValue).getOrElse(Nil)
        else None).asInstanceOf[Me],
        commonMetadata = (if iip("commonmetadata") then
          obj.get("commonmetadata").map(MetadataItem.listFromValue).getOrElse(Nil)
        else None).asInstanceOf[Cm],
        extMetadata    = (if iip("extmetadata") then
          obj.get("extmetadata").map(ExtMetadataValue.mapFromValue).getOrElse(Map.empty)
        else None).asInstanceOf[Em],
        archiveName    = str("archivename").asInstanceOf[An],
        bitDepth       = int("bitdepth").asInstanceOf[Bd],
        uploadWarning  = str("uploadwarning").asInstanceOf[Uw]
      )
    }
