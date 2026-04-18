package ua.org.wikimedia.scalawiki.action.imageinfo.a

import upickle.default.*
import ua.org.wikimedia.scalawiki.{HttpClient, Site}
import ua.org.wikimedia.scalawiki.model.imageinfo.a.*
import ua.org.wikimedia.scalawiki.action.imageinfo.{buildImageInfoUrl, extractImageInfos}

trait ImageInfoModule[F[_]] extends Site with HttpClient[F]:

  def imageInfo[
    Ts <: TimestampOpt, Us <: UserOpt, Ui <: UserIdOpt, Co <: CommentOpt,
    Pc <: ParsedCommentOpt, Ct <: CanonicalTitleOpt, Ur <: UrlInfoOpt, Si <: SizeInfoOpt,
    Sh <: Sha1Opt, Mi <: MimeOpt, Tm <: ThumbMimeOpt, Mt <: MediaTypeOpt,
    Me <: MetadataOpt, Cm <: CommonMetadataOpt, Em <: ExtMetadataOpt,
    An <: ArchiveNameOpt, Bd <: BitDepthOpt, Uw <: UploadWarningOpt
  ](
    titles: Seq[String],
    props:  Props[Ts, Us, Ui, Co, Pc, Ct, Ur, Si, Sh, Mi, Tm, Mt, Me, Cm, Em, An, Bd, Uw],
    limit:  Int = 50
  ): F[List[ImageInfo[Ts, Us, Ui, Co, Pc, Ct, Ur, Si, Sh, Mi, Tm, Mt, Me, Cm, Em, An, Bd, Uw]]] =
    type II = ImageInfo[Ts, Us, Ui, Co, Pc, Ct, Ur, Si, Sh, Mi, Tm, Mt, Me, Cm, Em, An, Bd, Uw]
    val iiReader = ImageInfo.reader(props)
    given Reader[List[II]] = reader[ujson.Value].map { v =>
      extractImageInfos(v).map(_.transform(iiReader))
    }
    get[List[II]](buildImageInfoUrl(this, titles, props.iipropStr, limit))
