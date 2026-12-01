package ua.org.wikimedia.mediawiki4s.modules

import java.time.Instant
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.model.RevisionSlot
import ua.org.wikimedia.mediawiki4s.query.{Fields, Gate, PropModule, RowOf}
import ua.org.wikimedia.mediawiki4s.query.Fields.{computed, flag, optional, optionalId, required}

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

  /** `newer` (oldest first) or `older` (latest first, the default). */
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
  // edit) as None.

  val ids: Fields["revid" *: "parentid" *: EmptyTuple, Long *: Option[Long] *: EmptyTuple] =
    required[Long]("revid", Gate.anyOf("ids")) ++ optionalId("parentid", Gate.anyOf("ids"))

  val timestamp: Fields["timestamp" *: EmptyTuple, Instant *: EmptyTuple] =
    required[Instant]("timestamp")

  val user: Fields["user" *: EmptyTuple, Option[String] *: EmptyTuple] = optional[String]("user")

  val userid: Fields["userid" *: EmptyTuple, Option[Long] *: EmptyTuple] =
    optionalId("userid")

  /** The user is suppressed: `user` and `userid` are then `None`. */
  val userhidden: Fields["userhidden" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("userhidden", Gate.anyOf("user", "userid"))

  val anon: Fields["anon" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("anon", Gate.anyOf("user", "userid"))

  val comment: Fields["comment" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("comment")

  val parsedcomment: Fields["parsedcomment" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("parsedcomment")

  /** The comment is suppressed: `comment` and `parsedcomment` are then `None`. */
  val commenthidden: Fields["commenthidden" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("commenthidden", Gate.anyOf("comment", "parsedcomment"))

  val sha1: Fields["sha1" *: EmptyTuple, Option[String] *: EmptyTuple] = optional[String]("sha1")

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

  /** The latest revision of each page in a query: a page's row is `(revisions: Vector[row])`, empty
    * for a page without revisions. A limit in `params` fails inside `F` when the query runs: it
    * would page through the history of every page; use [[history]].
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

  private final class Prop[N <: Tuple, V <: Tuple](fields: Fields[N, V], options: RevisionsParams)
      extends PropModule["revisions", Vector[RowOf[N, V]]]:
    def name: "revisions" = "revisions"

    def params: Vector[(String, ParamValue)] =
      if options.has("rvlimit") then
        throw IllegalArgumentException("rvlimit pages one page's history: use Revisions.history")
      wire(fields, options)

    def decode(page: ujson.Obj): Vector[RowOf[N, V]] = revisionsOf(fields, page)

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
        .fold(Vector.empty)(_.arr.toVector.flatMap(page => revisionsOf(fields, asObj(page))))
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

  /** The page's `revisions`; absent is none, as for a missing page. */
  private def revisionsOf[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      page: ujson.Obj
  ): Vector[RowOf[N, V]] =
    page.value.get("revisions") match
      case None | Some(ujson.Null) => Vector.empty
      case Some(ujson.Arr(items)) => items.iterator.map(item => fields.decode(asObj(item))).toVector
      case Some(other)            =>
        throw IllegalArgumentException(s"revisions is not an array: ${other.toString.take(200)}")

  private def slotsOf(revision: ujson.Obj): Map[String, RevisionSlot] =
    revision.value.get("slots") match
      case None | Some(ujson.Null) => Map.empty
      case Some(slots)             =>
        slots.obj.iterator
          .map((role, slot) => role -> upickle.default.read[RevisionSlot](slot))
          .toMap

  private def asObj(value: ujson.Value): ujson.Obj = value match
    case obj: ujson.Obj => obj
    case other => throw IllegalArgumentException(s"not an object: ${other.toString.take(200)}")
