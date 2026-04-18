package ua.org.wikimedia.scalawiki.model.imageinfo.b

import ua.org.wikimedia.scalawiki.model.imageinfo.*

case class Props[S <: Tuple](iipropParts: Set[String]):
  def iipropStr: String = iipropParts.toList.sorted.mkString("|")
  def ++[S2 <: Tuple](other: Props[S2]): Props[Tuple.Concat[S, S2]] =
    Props(iipropParts ++ other.iipropParts)

object Props:
  val empty:          Props[EmptyTuple]                  = Props(Set.empty)
  val timestamp:      Props[TimestampTag *: EmptyTuple]      = Props(Set("timestamp"))
  val user:           Props[UserTag *: EmptyTuple]           = Props(Set("user"))
  val userid:         Props[UserIdTag *: EmptyTuple]         = Props(Set("userid"))
  val comment:        Props[CommentTag *: EmptyTuple]        = Props(Set("comment"))
  val parsedcomment:  Props[ParsedCommentTag *: EmptyTuple]  = Props(Set("parsedcomment"))
  val canonicaltitle: Props[CanonicalTitleTag *: EmptyTuple] = Props(Set("canonicaltitle"))
  val url:            Props[UrlTag *: EmptyTuple]            = Props(Set("url"))
  val size:           Props[SizeTag *: EmptyTuple]           = Props(Set("size"))
  val sha1:           Props[Sha1Tag *: EmptyTuple]           = Props(Set("sha1"))
  val mime:           Props[MimeTag *: EmptyTuple]           = Props(Set("mime"))
  val thumbmime:      Props[ThumbMimeTag *: EmptyTuple]      = Props(Set("thumbmime"))
  val mediatype:      Props[MediaTypeTag *: EmptyTuple]      = Props(Set("mediatype"))
  val metadata:       Props[MetadataTag *: EmptyTuple]       = Props(Set("metadata"))
  val commonmetadata: Props[CommonMetadataTag *: EmptyTuple] = Props(Set("commonmetadata"))
  val extmetadata:    Props[ExtMetadataTag *: EmptyTuple]    = Props(Set("extmetadata"))
  val archivename:    Props[ArchiveNameTag *: EmptyTuple]    = Props(Set("archivename"))
  val bitdepth:       Props[BitDepthTag *: EmptyTuple]       = Props(Set("bitdepth"))
  val uploadwarning:  Props[UploadWarningTag *: EmptyTuple]  = Props(Set("uploadwarning"))
