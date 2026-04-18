package ua.org.wikimedia.scalawiki.model.imageinfo.b

import scala.annotation.implicitNotFound
import ua.org.wikimedia.scalawiki.model.imageinfo.*

// Tags — one per iiprop value
sealed trait TimestampTag
sealed trait UserTag
sealed trait UserIdTag
sealed trait CommentTag
sealed trait ParsedCommentTag
sealed trait CanonicalTitleTag
sealed trait UrlTag
sealed trait SizeTag
sealed trait Sha1Tag
sealed trait MimeTag
sealed trait ThumbMimeTag
sealed trait MediaTypeTag
sealed trait MetadataTag
sealed trait CommonMetadataTag
sealed trait ExtMetadataTag
sealed trait ArchiveNameTag
sealed trait BitDepthTag
sealed trait UploadWarningTag

@implicitNotFound("Prop ${T} was not requested. Add it to your Props with ++.")
sealed trait HasProp[S <: Tuple, T]

object HasProp extends HasPropLow:
  given head[T, Rest <: Tuple]: HasProp[T *: Rest, T] with {}

trait HasPropLow:
  given tail[T, H, Rest <: Tuple](using HasProp[Rest, T]): HasProp[H *: Rest, T] with {}
