package ua.org.wikimedia.mediawiki4s.modules

import java.time.Instant
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.model.RevisionSlot
import ua.org.wikimedia.mediawiki4s.query.{Fields, Gate, PropModule, RowOf}
import ua.org.wikimedia.mediawiki4s.query.Fields.{computed, flag, optional, optionalId, required}
import ua.org.wikimedia.mediawiki4s.record.{Contributor, RevisionRecord, Sha1, Visibility}

/** The parameters of `prop=revisions`. https://www.mediawiki.org/wiki/API:Revisions
  *
  * `rvprop` comes from the selected fields: a `prop` set here is replaced by them.
  */
final class RevisionsParams private (private val entries: Vector[(String, ParamValue)]):

  private def set(name: String, value: ParamValue): RevisionsParams =
    val at = entries.indexWhere(_._1 == name)
    new RevisionsParams(
      if at >= 0 then entries.updated(at, name -> value) else entries :+ (name -> value)
    )

  def prop(values: String*): RevisionsParams = set("rvprop", Multi(values))
  def slots(values: String*): RevisionsParams = set("rvslots", Multi(values))

  /** Revisions per request; only for [[Revisions.history]]. */
  def limit(n: Int): RevisionsParams = set("rvlimit", Single(n.toString))

  /** The server's ceiling per request; only for [[Revisions.history]]. */
  def limitMax: RevisionsParams = set("rvlimit", Single("max"))

  /** `newer` (oldest first) or `older` (latest first, the default); only for
    * [[Revisions.history]].
    */
  def dir(value: String): RevisionsParams = set("rvdir", Single(value))

  def toParams: Vector[(String, ParamValue)] = entries

  private[modules] def has(name: String): Boolean = entries.exists(_._1 == name)

object RevisionsParams:
  def apply(): RevisionsParams = new RevisionsParams(Vector.empty)

/** Response tier: selected. A row holds exactly the fields that were selected, combined with `++`:
  * {{{
  * val meta = Revisions.ids ++ Revisions.timestamp ++ Revisions.user
  * wiki.query.titles(Seq("Main Page")).prop(Revisions(meta)).pages   // the latest revision
  * wiki.pager(Revisions.history("Main Page", meta)).take(100)        // the 100 latest revisions
  * }}}
  * A history has three limits: `take(n)` on its pager is the total cap, `RevisionsParams.limit(n)`
  * the size of one request, and `limitMax` (the default) the server's ceiling.
  */
object Revisions:

  /** Most pages one request carries when revision content is selected. */
  val ContentPageLimit: Int = 50

  // The fields. A label is the response key; `size` is labelled `bytes` (a reserved name), and
  // `flags` reads the key `minor`. `parentid` and `userid` read 0 (a page creation, an anonymous
  // edit) as None; `unregistered` tells an id 0 from an absent one.

  val ids: Fields["revid" *: "parentid" *: EmptyTuple, Long *: Option[Long] *: EmptyTuple] =
    required[Long]("revid", Gate.anyOf("ids")) ++ optionalId("parentid", Gate.anyOf("ids"))

  val timestamp: Fields["timestamp" *: EmptyTuple, Instant *: EmptyTuple] =
    required[Instant]("timestamp")

  val user: Fields["user" *: EmptyTuple, Option[String] *: EmptyTuple] = optional[String]("user")

  val userid: Fields["userid" *: EmptyTuple, Option[Long] *: EmptyTuple] =
    optionalId("userid")

  /** true when the server reports user id 0: an IP address or a name without a local account. */
  val unregistered: Fields["unregistered" *: EmptyTuple, Boolean *: EmptyTuple] =
    computed("unregistered", Gate.anyOf("userid"))(reportsUserIdZero)

  /** The user is suppressed: `user` and `userid` are then `None`. */
  val userhidden: Fields["userhidden" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("userhidden", Gate.anyOf("user", "userid"))

  val anon: Fields["anon" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("anon", Gate.anyOf("user", "userid"))

  /** The edit was made by a temporary account. */
  val temp: Fields["temp" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("temp", Gate.anyOf("user", "userid"))

  val comment: Fields["comment" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("comment")

  val parsedcomment: Fields["parsedcomment" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("parsedcomment")

  /** The comment is suppressed: `comment` and `parsedcomment` are then `None`. */
  val commenthidden: Fields["commenthidden" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("commenthidden", Gate.anyOf("comment", "parsedcomment"))

  val sha1: Fields["sha1" *: EmptyTuple, Option[String] *: EmptyTuple] = optional[String]("sha1")

  /** The content is suppressed: `sha1` is then `None`. */
  val sha1hidden: Fields["sha1hidden" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("sha1hidden", Gate.anyOf("sha1"))

  /** The size in bytes. */
  val size: Fields["bytes" *: EmptyTuple, Option[Long] *: EmptyTuple] =
    optional[Long]("bytes", Gate.anyOf("size"), "size")

  /** Whether the edit is marked minor. */
  val flags: Fields["minor" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("minor", Gate.anyOf("flags"))

  val tags: Fields["tags" *: EmptyTuple, Option[Vector[String]] *: EmptyTuple] =
    optional[Vector[String]]("tags")

  /** The content of the main slot; `None` when it is hidden or missing. */
  val content: Fields["content" *: EmptyTuple, Option[String] *: EmptyTuple] =
    computed("content", Gate.anyOf("content"))(slotsOf(_).get("main").flatMap(_.content))

  /** Every slot that was sent, by role; empty when there are none. All roles need
    * `RevisionsParams().slots("*")`; without `rvslots` only `main` is sent.
    */
  val slots: Fields["slots" *: EmptyTuple, Map[String, RevisionSlot] *: EmptyTuple] =
    computed("slots", Gate.anyOf("content"))(slotsOf)

  /** What a [[RevisionRecord]] needs, without the content; convert a row with [[toRecord]]. */
  val recordFields: Fields[
    "revid" *: "parentid" *: "timestamp" *: "user" *: "userid" *: "unregistered" *: "userhidden" *:
      "anon" *: "temp" *: "comment" *: "commenthidden" *: "bytes" *: "sha1" *: "sha1hidden" *:
      "minor" *: EmptyTuple,
    Long *: Option[Long] *: Instant *: Option[String] *: Option[Long] *: Boolean *: Boolean *:
      Boolean *: Boolean *: Option[String] *: Boolean *: Option[Long] *: Option[String] *:
      Boolean *: Boolean *: EmptyTuple
  ] =
    ids ++ timestamp ++ user ++ userid ++ unregistered ++ userhidden ++ anon ++ temp ++ comment ++
      commenthidden ++ size ++ sha1 ++ sha1hidden ++ flags

  /** [[recordFields]] with the main slot's content; convert a row with [[toRecordWithContent]]. */
  val recordFieldsWithContent: Fields[
    "revid" *: "parentid" *: "timestamp" *: "user" *: "userid" *: "unregistered" *: "userhidden" *:
      "anon" *: "temp" *: "comment" *: "commenthidden" *: "bytes" *: "sha1" *: "sha1hidden" *:
      "minor" *: "content" *: "slots" *: EmptyTuple,
    Long *: Option[Long] *: Instant *: Option[String] *: Option[Long] *: Boolean *: Boolean *:
      Boolean *: Boolean *: Option[String] *: Boolean *: Option[Long] *: Option[String] *:
      Boolean *: Boolean *: Option[String] *: Map[String, RevisionSlot] *: EmptyTuple
  ] =
    recordFields ++ content ++ slots

  /** The record of a revision without its content: `content` and `contentModel` are `None`, and the
    * content counts as hidden when the server hid its `sha1`.
    */
  def toRecord(row: recordFields.Row, pageId: Option[Long] = None): RevisionRecord =
    revisionRecord(
      pageId,
      row.revid,
      row.parentid,
      row.timestamp,
      contributorOf(row.user, row.userid, row.unregistered, row.userhidden, row.anon, row.temp),
      row.userhidden,
      row.comment,
      row.commenthidden,
      row.bytes,
      row.sha1,
      row.sha1hidden,
      row.minor,
      None
    )

  /** The record of a revision with the main slot's text and content model; the content counts as
    * hidden when the server hid its `sha1` or the main slot's text.
    */
  def toRecordWithContent(
      row: recordFieldsWithContent.Row,
      pageId: Option[Long] = None
  ): RevisionRecord =
    revisionRecord(
      pageId,
      row.revid,
      row.parentid,
      row.timestamp,
      contributorOf(row.user, row.userid, row.unregistered, row.userhidden, row.anon, row.temp),
      row.userhidden,
      row.comment,
      row.commenthidden,
      row.bytes,
      row.sha1,
      row.sha1hidden,
      row.minor,
      Some(row.slots.get("main"))
    )

  /** The latest revision of each page in a query: a page's row is `(revisions: Vector[row])`, empty
    * for a page without revisions. A limit or a direction in `params` fails inside `F` when the
    * query runs: it would page through the history of every page; use [[history]].
    */
  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: RevisionsParams = RevisionsParams()
  ): PropModule["revisions", Vector[RowOf[N, V]]] =
    Prop(fields, params)

  /** The revisions of one page, latest first unless `params` set `dir("newer")`; no page, or a
    * missing one, gives no items. Without a limit in `params`, `rvlimit=max` is sent.
    */
  def history[N <: Tuple, V <: Tuple](
      title: String,
      fields: Fields[N, V],
      params: RevisionsParams = RevisionsParams()
  ): PagedCall[RowOf[N, V]] =
    historyOf("titles" -> Multi(Seq(title)), fields, params)

  def historyById[N <: Tuple, V <: Tuple](
      pageId: Long,
      fields: Fields[N, V],
      params: RevisionsParams = RevisionsParams()
  ): PagedCall[RowOf[N, V]] =
    historyOf("pageids" -> Multi(Seq(pageId.toString)), fields, params)

  /** The parameters `RevisionsParams` can set that put the module in enumeration mode, where it
    * pages through one page's history; the prop form refuses them.
    */
  private val EnumerationOnly: Seq[String] = Seq("rvlimit", "rvdir")

  private final class Prop[N <: Tuple, V <: Tuple](fields: Fields[N, V], options: RevisionsParams)
      extends PropModule["revisions", Vector[RowOf[N, V]]]:
    def name: "revisions" = "revisions"

    def params: Vector[(String, ParamValue)] =
      EnumerationOnly.find(options.has).foreach { name =>
        throw IllegalArgumentException(s"$name pages one page's history: use Revisions.history")
      }
      wire(fields, options)

    def decode(page: ujson.Obj): Vector[RowOf[N, V]] = fields.decodeArray(page, "revisions")

    def merge(earlier: Vector[RowOf[N, V]], later: Vector[RowOf[N, V]]): Vector[RowOf[N, V]] =
      earlier ++ later

    override def pageLimit: Option[Int] = Option.when(fields.values("content"))(ContentPageLimit)

  private def historyOf[N <: Tuple, V <: Tuple](
      target: (String, ParamValue),
      fields: Fields[N, V],
      params: RevisionsParams
  ): PagedCall[RowOf[N, V]] =
    val sized = if params.has("rvlimit") then params else params.limitMax
    PagedCall(
      ApiRequest("query", Vector("prop" -> Single("revisions"), target) ++ wire(fields, sized))
    ) { response =>
      // an absent "query" or "pages" means no pages
      response.body.obj
        .get("query")
        .flatMap(_.obj.get("pages"))
        .fold(Vector.empty)(_.arr.toVector.flatMap(page => fields.decodeArray(page, "revisions")))
    }

  /** `rvprop` from the fields, and `rvslots=main` for content unless the params name the slots; the
    * other parameters are the params' own.
    */
  private def wire(fields: Fields[?, ?], params: RevisionsParams): Vector[(String, ParamValue)] =
    val values = fields.values
    val prop = Option.when(values.nonEmpty)("rvprop" -> Multi(values.toSeq.sorted))
    val slots =
      Option.when(values("content") && !params.has("rvslots"))("rvslots" -> Multi(Seq("main")))
    prop.toVector ++ params.toParams.filterNot(_._1 == "rvprop") ++ slots

  /** `mainSlot` is `None` when no content was selected, `Some(None)` when no main slot was sent. */
  private def revisionRecord(
      pageId: Option[Long],
      revid: Long,
      parentid: Option[Long],
      timestamp: Instant,
      contributor: Option[Contributor],
      userhidden: Boolean,
      comment: Option[String],
      commenthidden: Boolean,
      bytes: Option[Long],
      sha1: Option[String],
      sha1hidden: Boolean,
      minor: Boolean,
      mainSlot: Option[Option[RevisionSlot]]
  ): RevisionRecord =
    val slot = mainSlot.flatten
    RevisionRecord(
      revId = revid,
      pageId = pageId,
      parentId = parentid,
      timestamp = timestamp,
      contributor = contributor,
      comment = comment,
      minor = Some(minor),
      bytes = bytes,
      sha1 = sha1.flatMap(Sha1.fromHex),
      content = slot.flatMap(_.content),
      contentModel = slot.flatMap(_.contentmodel),
      visibility = Visibility(
        contentHidden = sha1hidden || slot.exists(_.texthidden),
        commentHidden = commenthidden,
        contributorHidden = userhidden
      )
    )

  /** The contributor of a revision or an upload (`ImageInfo` uses it too); `unregistered` restores
    * the id 0 that `userid` reads as `None`.
    */
  private[modules] def contributorOf(
      user: Option[String],
      userid: Option[Long],
      unregistered: Boolean,
      userhidden: Boolean,
      anon: Boolean,
      temp: Boolean
  ): Option[Contributor] =
    Contributor.from(
      user,
      userid.orElse(if unregistered then Some(0L) else None),
      hidden = userhidden,
      anonymous = anon,
      temporary = temp
    )

  /** The object holds `"userid": 0`. */
  private[modules] def reportsUserIdZero(obj: ujson.Obj): Boolean =
    obj.value.get("userid") match
      case Some(ujson.Num(id)) => id == 0
      case _                   => false

  private def slotsOf(revision: ujson.Obj): Map[String, RevisionSlot] =
    revision.value.get("slots") match
      case None | Some(ujson.Null) => Map.empty
      case Some(slots)             =>
        slots.obj.iterator
          .map((role, slot) => role -> upickle.default.read[RevisionSlot](slot))
          .toMap
