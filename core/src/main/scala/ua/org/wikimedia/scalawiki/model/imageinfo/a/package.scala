package ua.org.wikimedia.scalawiki.model.imageinfo.a

import ua.org.wikimedia.scalawiki.model.imageinfo.*

type Merge[A, B] = A match
  case None.type => B
  case _         => A

type TimestampOpt      = String | None.type
type UserOpt           = String | None.type
type UserIdOpt         = Long | None.type
type CommentOpt        = String | None.type
type ParsedCommentOpt  = String | None.type
type CanonicalTitleOpt = String | None.type
type UrlInfoOpt        = UrlInfo | None.type
type SizeInfoOpt       = SizeInfo | None.type
type Sha1Opt           = String | None.type
type MimeOpt           = String | None.type
type ThumbMimeOpt      = String | None.type
type MediaTypeOpt      = String | None.type
type MetadataOpt       = List[MetadataItem] | None.type
type CommonMetadataOpt = List[MetadataItem] | None.type
type ExtMetadataOpt    = Map[String, ExtMetadataValue] | None.type
type ArchiveNameOpt    = String | None.type
type BitDepthOpt       = Int | None.type
type UploadWarningOpt  = String | None.type
