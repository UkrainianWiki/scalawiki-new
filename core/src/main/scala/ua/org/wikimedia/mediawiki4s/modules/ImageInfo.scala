package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.model.imageinfo.{ExtMetadataValue, MetadataItem}
import ua.org.wikimedia.mediawiki4s.query.{Fields, Gate, PropModule, RowOf}
import ua.org.wikimedia.mediawiki4s.query.Fields.{computed, flag, optional, optionalId}
import ua.org.wikimedia.mediawiki4s.record.{FileVersionRecord, Sha1, Visibility}
import ua.org.wikimedia.mediawiki4s.title.Title

import java.time.Instant

/** The parameters of `prop=imageinfo`. https://www.mediawiki.org/wiki/API:Imageinfo
  *
  * `iiprop` comes from the selected fields: a `prop` set here is replaced by them.
  */
final class ImageInfoParams private (private val entries: Vector[(String, ParamValue)]):

  private def set(name: String, value: ParamValue): ImageInfoParams =
    val at = entries.indexWhere(_._1 == name)
    new ImageInfoParams(
      if at >= 0 then entries.updated(at, name -> value) else entries :+ (name -> value)
    )

  def prop(values: String*): ImageInfoParams = set("iiprop", Multi(values))

  /** Versions per file and request, latest first. When one file's versions overflow the response
    * size, the file comes back with fewer versions and the server adds a truncation warning;
    * [[ImageInfo.history]] pages through all of them.
    */
  def limit(n: Int): ImageInfoParams = set("iilimit", Single(n.toString))

  /** The server's ceiling per request. */
  def limitMax: ImageInfoParams = set("iilimit", Single("max"))

  /** The width in pixels of the thumbnail the server addresses (`iiurlwidth`), at least 1. */
  def urlwidth(pixels: Int): ImageInfoParams =
    require(pixels >= 1, s"iiurlwidth must be at least 1: $pixels")
    set("iiurlwidth", Single(pixels.toString))

  /** The height in pixels of the thumbnail the server addresses (`iiurlheight`), at least 1. */
  def urlheight(pixels: Int): ImageInfoParams =
    require(pixels >= 1, s"iiurlheight must be at least 1: $pixels")
    set("iiurlheight", Single(pixels.toString))

  def toParams: Vector[(String, ParamValue)] = entries

  private[modules] def has(name: String): Boolean = entries.exists(_._1 == name)

object ImageInfoParams:
  def apply(): ImageInfoParams = new ImageInfoParams(Vector.empty)

/** Response tier: selected. A row holds exactly the fields that were selected, combined with `++`:
  * {{{
  * val file = ImageInfo.url ++ ImageInfo.user ++ ImageInfo.timestamp
  * wiki.query.titles(Seq("File:Example.jpg")).prop(ImageInfo(file)).pages
  * }}}
  * A page's row is `(imageinfo: Vector[row])`, the latest version first, empty for a page without
  * `imageinfo`. It holds at most `iilimit` versions (the latest only when no limit is set),
  * whatever the page set; the full history of one file is [[ImageInfo.history]]:
  * {{{
  * wiki.pager(ImageInfo.history("File:Example.jpg", file)).all   // every version, latest first
  * }}}
  */
object ImageInfo:

  // The fields; a label is the response key. `size` is labelled `bytes` (a reserved name) and
  // reads the key `size`. Every field is optional: the server omits what it does not know, and
  // `userid` is 0 for an anonymous uploader, which reads as None; `unregistered` tells it apart.

  val timestamp: Fields["timestamp" *: EmptyTuple, Option[Instant] *: EmptyTuple] =
    optional[Instant]("timestamp")

  val user: Fields["user" *: EmptyTuple, Option[String] *: EmptyTuple] = optional[String]("user")

  val userid: Fields["userid" *: EmptyTuple, Option[Long] *: EmptyTuple] = optionalId("userid")

  /** true when the server reports user id 0: an IP address or a name without a local account. */
  val unregistered: Fields["unregistered" *: EmptyTuple, Boolean *: EmptyTuple] =
    computed("unregistered", Gate.anyOf("userid"))(Revisions.reportsUserIdZero)

  val comment: Fields["comment" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("comment")

  val parsedcomment: Fields["parsedcomment" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("parsedcomment")

  val canonicaltitle: Fields["canonicaltitle" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("canonicaltitle")

  /** The file's address and the addresses of its description page. */
  val url: Fields[
    "url" *: "descriptionurl" *: "descriptionshorturl" *: EmptyTuple,
    Option[String] *: Option[String] *: Option[String] *: EmptyTuple
  ] =
    optional[String]("url") ++ optional[String]("descriptionurl", Gate.anyOf("url")) ++
      optional[String]("descriptionshorturl", Gate.anyOf("url"))

  /** The thumbnail's address and size. The server fills them only when `urlwidth` or `urlheight`
    * was asked for, otherwise they are `None`. Not part of [[all]]. A thumbnail the server could
    * not make reads as `None` (its `thumberror` is not read).
    */
  val thumb: Fields[
    "thumburl" *: "thumbwidth" *: "thumbheight" *: EmptyTuple,
    Option[String] *: Option[Int] *: Option[Int] *: EmptyTuple
  ] =
    optional[String]("thumburl", Gate.anyOf("url")) ++
      optional[Int]("thumbwidth", Gate.anyOf("url")) ++
      optional[Int]("thumbheight", Gate.anyOf("url"))

  /** The size in bytes, the width and the height. */
  val size: Fields[
    "bytes" *: "width" *: "height" *: EmptyTuple,
    Option[Long] *: Option[Int] *: Option[Int] *: EmptyTuple
  ] =
    optional[Long]("bytes", Gate.anyOf("size"), "size") ++
      optional[Int]("width", Gate.anyOf("size")) ++ optional[Int]("height", Gate.anyOf("size"))

  val sha1: Fields["sha1" *: EmptyTuple, Option[String] *: EmptyTuple] = optional[String]("sha1")

  val mime: Fields["mime" *: EmptyTuple, Option[String] *: EmptyTuple] = optional[String]("mime")

  val thumbmime: Fields["thumbmime" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("thumbmime")

  val mediatype: Fields["mediatype" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("mediatype")

  val metadata: Fields["metadata" *: EmptyTuple, Option[Vector[MetadataItem]] *: EmptyTuple] =
    optional[Vector[MetadataItem]]("metadata")

  val commonmetadata
      : Fields["commonmetadata" *: EmptyTuple, Option[Vector[MetadataItem]] *: EmptyTuple] =
    optional[Vector[MetadataItem]]("commonmetadata")

  val extmetadata
      : Fields["extmetadata" *: EmptyTuple, Option[Map[String, ExtMetadataValue]] *: EmptyTuple] =
    optional[Map[String, ExtMetadataValue]]("extmetadata")

  val archivename: Fields["archivename" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("archivename")

  val bitdepth: Fields["bitdepth" *: EmptyTuple, Option[Int] *: EmptyTuple] =
    optional[Int]("bitdepth")

  val uploadwarning: Fields["uploadwarning" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("uploadwarning")

  /** The uploader is suppressed: `user` and `userid` are then `None`. */
  val userhidden: Fields["userhidden" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("userhidden", Gate.anyOf("user", "userid"))

  /** The uploader was not logged in: `user` is an IP address. Not part of [[all]]. */
  val anon: Fields["anon" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("anon", Gate.anyOf("user", "userid"))

  /** The uploader is a temporary account. Not part of [[all]]. */
  val temp: Fields["temp" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("temp", Gate.anyOf("user", "userid"))

  /** The comment is suppressed: `comment` and `parsedcomment` are then `None`. */
  val commenthidden: Fields["commenthidden" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("commenthidden", Gate.anyOf("comment", "parsedcomment"))

  /** The file's content is suppressed: `url`, `sha1` and the other content fields are then `None`.
    * Not part of [[all]].
    */
  val filehidden: Fields["filehidden" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("filehidden", Gate.Always)

  /** The eighteen props, without the flags. */
  val all = timestamp ++ user ++ userid ++ comment ++ parsedcomment ++ canonicaltitle ++ url ++
    size ++ sha1 ++ mime ++ thumbmime ++ mediatype ++ metadata ++ commonmetadata ++ extmetadata ++
    archivename ++ bitdepth ++ uploadwarning

  /** What a [[FileVersionRecord]] needs; convert a row with [[toRecord]]. */
  val recordFields: Fields[
    "timestamp" *: "user" *: "userid" *: "unregistered" *: "userhidden" *: "anon" *: "temp" *:
      "comment" *: "commenthidden" *: "bytes" *: "width" *: "height" *: "sha1" *: "mime" *: "url" *:
      "descriptionurl" *: "descriptionshorturl" *: "archivename" *: "filehidden" *: EmptyTuple,
    Option[Instant] *: Option[String] *: Option[Long] *: Boolean *: Boolean *: Boolean *: Boolean *:
      Option[String] *: Boolean *: Option[Long] *: Option[Int] *: Option[Int] *: Option[String] *:
      Option[String] *: Option[String] *: Option[String] *: Option[String] *: Option[String] *:
      Boolean *: EmptyTuple
  ] =
    timestamp ++ user ++ userid ++ unregistered ++ userhidden ++ anon ++ temp ++ comment ++
      commenthidden ++ size ++ sha1 ++ mime ++ url ++ archivename ++ filehidden

  /** The record of one version of `file`. */
  def toRecord(file: Title, row: recordFields.Row): FileVersionRecord =
    FileVersionRecord(
      file = file,
      timestamp = row.timestamp,
      contributor = Revisions.contributorOf(
        row.user,
        row.userid,
        row.unregistered,
        row.userhidden,
        row.anon,
        row.temp
      ),
      comment = row.comment,
      bytes = row.bytes,
      width = row.width,
      height = row.height,
      sha1 = row.sha1.flatMap(Sha1.fromHex),
      mime = row.mime,
      url = row.url,
      archiveName = row.archivename,
      visibility = Visibility(
        contentHidden = row.filehidden,
        commentHidden = row.commenthidden,
        contributorHidden = row.userhidden
      )
    )

  /** The versions of each file in a query: a page's row is `(imageinfo: Vector[row])`. */
  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: ImageInfoParams = ImageInfoParams()
  ): PropModule["imageinfo", Vector[RowOf[N, V]]] =
    Prop(fields, params)

  /** The versions of one file, latest first; a missing file, or a page without `imageinfo`, gives
    * no items. Without a limit in `params`, `iilimit=max` is sent.
    */
  def history[N <: Tuple, V <: Tuple](
      title: String,
      fields: Fields[N, V],
      params: ImageInfoParams = ImageInfoParams()
  ): PagedCall[RowOf[N, V]] =
    val sized = if params.has("iilimit") then params else params.limitMax
    val target = "titles" -> Multi(Seq(title))
    PagedCall(
      ApiRequest("query", Vector("prop" -> Single("imageinfo"), target) ++ wire(fields, sized))
    ) { response =>
      // an absent "query" or "pages" means no pages
      response.body.obj
        .get("query")
        .flatMap(_.obj.get("pages"))
        .fold(Vector.empty)(_.arr.toVector.flatMap(page => fields.decodeArray(page, "imageinfo")))
    }

  private final class Prop[N <: Tuple, V <: Tuple](fields: Fields[N, V], options: ImageInfoParams)
      extends PropModule["imageinfo", Vector[RowOf[N, V]]]:
    def name: "imageinfo" = "imageinfo"

    def params: Vector[(String, ParamValue)] = wire(fields, options)

    /** The page's `imageinfo`; absent is none, as for a missing page. */
    def decode(page: ujson.Obj): Vector[RowOf[N, V]] = fields.decodeArray(page, "imageinfo")

    def merge(earlier: Vector[RowOf[N, V]], later: Vector[RowOf[N, V]]): Vector[RowOf[N, V]] =
      earlier ++ later

    /** `iistart` continues one file's versions, and the server sets it only when the request holds
      * exactly one file; following it would make the result depend on how the page set is chunked.
      * `iicontinue`, between the files of a request, is followed.
      */
    override def declinedContinuation: Set[String] = Set("iistart")

  /** `iiprop` from the fields; the other parameters are the params' own. */
  private def wire(fields: Fields[?, ?], params: ImageInfoParams): Vector[(String, ParamValue)] =
    val values = fields.values
    Option.when(values.nonEmpty)("iiprop" -> Multi(values.toSeq.sorted)).toVector ++
      params.toParams.filterNot(_._1 == "iiprop")
