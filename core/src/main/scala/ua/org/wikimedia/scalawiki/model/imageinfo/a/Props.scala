package ua.org.wikimedia.scalawiki.model.imageinfo.a

import ua.org.wikimedia.scalawiki.model.imageinfo.*

case class Props[
  Ts <: TimestampOpt, Us <: UserOpt, Ui <: UserIdOpt, Co <: CommentOpt,
  Pc <: ParsedCommentOpt, Ct <: CanonicalTitleOpt, Ur <: UrlInfoOpt, Si <: SizeInfoOpt,
  Sh <: Sha1Opt, Mi <: MimeOpt, Tm <: ThumbMimeOpt, Mt <: MediaTypeOpt,
  Me <: MetadataOpt, Cm <: CommonMetadataOpt, Em <: ExtMetadataOpt,
  An <: ArchiveNameOpt, Bd <: BitDepthOpt, Uw <: UploadWarningOpt
](iipropParts: Set[String]):

  def iipropStr: String = iipropParts.toList.sorted.mkString("|")

  def ++[
    Ts2 <: TimestampOpt, Us2 <: UserOpt, Ui2 <: UserIdOpt, Co2 <: CommentOpt,
    Pc2 <: ParsedCommentOpt, Ct2 <: CanonicalTitleOpt, Ur2 <: UrlInfoOpt, Si2 <: SizeInfoOpt,
    Sh2 <: Sha1Opt, Mi2 <: MimeOpt, Tm2 <: ThumbMimeOpt, Mt2 <: MediaTypeOpt,
    Me2 <: MetadataOpt, Cm2 <: CommonMetadataOpt, Em2 <: ExtMetadataOpt,
    An2 <: ArchiveNameOpt, Bd2 <: BitDepthOpt, Uw2 <: UploadWarningOpt
  ](
    other: Props[Ts2, Us2, Ui2, Co2, Pc2, Ct2, Ur2, Si2, Sh2, Mi2, Tm2, Mt2, Me2, Cm2, Em2, An2, Bd2, Uw2]
  ): Props[
    Merge[Ts, Ts2], Merge[Us, Us2], Merge[Ui, Ui2], Merge[Co, Co2],
    Merge[Pc, Pc2], Merge[Ct, Ct2], Merge[Ur, Ur2], Merge[Si, Si2],
    Merge[Sh, Sh2], Merge[Mi, Mi2], Merge[Tm, Tm2], Merge[Mt, Mt2],
    Merge[Me, Me2], Merge[Cm, Cm2], Merge[Em, Em2], Merge[An, An2],
    Merge[Bd, Bd2], Merge[Uw, Uw2]
  ] = Props(iipropParts ++ other.iipropParts)

object Props:
  private type N = None.type

  // format: off
  val empty:          Props[N,N,N,N,N,N,N,N,N,N,N,N,N,N,N,N,N,N]                              = Props(Set.empty)
  val timestamp:      Props[String,N,N,N,N,N,N,N,N,N,N,N,N,N,N,N,N,N]                         = Props(Set("timestamp"))
  val user:           Props[N,String,N,N,N,N,N,N,N,N,N,N,N,N,N,N,N,N]                         = Props(Set("user"))
  val userid:         Props[N,N,Long,N,N,N,N,N,N,N,N,N,N,N,N,N,N,N]                           = Props(Set("userid"))
  val comment:        Props[N,N,N,String,N,N,N,N,N,N,N,N,N,N,N,N,N,N]                         = Props(Set("comment"))
  val parsedcomment:  Props[N,N,N,N,String,N,N,N,N,N,N,N,N,N,N,N,N,N]                         = Props(Set("parsedcomment"))
  val canonicaltitle: Props[N,N,N,N,N,String,N,N,N,N,N,N,N,N,N,N,N,N]                         = Props(Set("canonicaltitle"))
  val url:            Props[N,N,N,N,N,N,UrlInfo,N,N,N,N,N,N,N,N,N,N,N]                        = Props(Set("url"))
  val size:           Props[N,N,N,N,N,N,N,SizeInfo,N,N,N,N,N,N,N,N,N,N]                       = Props(Set("size"))
  val sha1:           Props[N,N,N,N,N,N,N,N,String,N,N,N,N,N,N,N,N,N]                         = Props(Set("sha1"))
  val mime:           Props[N,N,N,N,N,N,N,N,N,String,N,N,N,N,N,N,N,N]                         = Props(Set("mime"))
  val thumbmime:      Props[N,N,N,N,N,N,N,N,N,N,String,N,N,N,N,N,N,N]                         = Props(Set("thumbmime"))
  val mediatype:      Props[N,N,N,N,N,N,N,N,N,N,N,String,N,N,N,N,N,N]                         = Props(Set("mediatype"))
  val metadata:       Props[N,N,N,N,N,N,N,N,N,N,N,N,List[MetadataItem],N,N,N,N,N]             = Props(Set("metadata"))
  val commonmetadata: Props[N,N,N,N,N,N,N,N,N,N,N,N,N,List[MetadataItem],N,N,N,N]             = Props(Set("commonmetadata"))
  val extmetadata:    Props[N,N,N,N,N,N,N,N,N,N,N,N,N,N,Map[String,ExtMetadataValue],N,N,N]   = Props(Set("extmetadata"))
  val archivename:    Props[N,N,N,N,N,N,N,N,N,N,N,N,N,N,N,String,N,N]                         = Props(Set("archivename"))
  val bitdepth:       Props[N,N,N,N,N,N,N,N,N,N,N,N,N,N,N,N,Int,N]                            = Props(Set("bitdepth"))
  val uploadwarning:  Props[N,N,N,N,N,N,N,N,N,N,N,N,N,N,N,N,N,String]                         = Props(Set("uploadwarning"))
  // format: on
