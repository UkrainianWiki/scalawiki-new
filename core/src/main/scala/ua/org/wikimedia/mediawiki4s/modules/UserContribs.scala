package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Multi
import ua.org.wikimedia.mediawiki4s.query.{Fields, Gate, ListModule, RowOf}
import ua.org.wikimedia.mediawiki4s.query.Fields.{flag, optional, optionalId, required}

import java.time.Instant

/** The parameters of `list=usercontribs`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Usercontribs
  *
  * `ucprop` comes from the selected fields: a `prop` set here is replaced by them.
  */
export generated.UserContribsParams

/** The edits of one or more users, newest first unless the params say otherwise; a row is a named
  * tuple of the selected fields. MediaWiki continues the list with `uccontinue`; it is not a
  * generator.
  *
  * `size` is labelled `bytes` (`size` is a member of every named tuple).
  * {{{
  * wiki.pager(UserContribs.byUser("ExampleUser", UserContribs.user ++ UserContribs.title)).take(10)
  * }}}
  */
object UserContribs:

  /** Always sent: the user's id and name. */
  val user: Fields["userid" *: "user" *: EmptyTuple, Long *: String *: EmptyTuple] =
    required[Long]("userid", Gate.Always) ++ required[String]("user", Gate.Always)

  /** `ucprop=ids`: the page and revision ids; `parentid` is `None` for a page creation (0). */
  val ids: Fields[
    "pageid" *: "revid" *: "parentid" *: EmptyTuple,
    Long *: Long *: Option[Long] *: EmptyTuple
  ] =
    required[Long]("pageid", Gate.anyOf("ids")) ++ required[Long]("revid", Gate.anyOf("ids")) ++
      optionalId("parentid", Gate.anyOf("ids"))

  /** `ucprop=title`: the page's namespace and prefixed title. */
  val title: Fields["ns" *: "title" *: EmptyTuple, Int *: String *: EmptyTuple] =
    required[Int]("ns", Gate.anyOf("title")) ++ required[String]("title", Gate.anyOf("title"))

  /** `ucprop=timestamp`. */
  val timestamp: Fields["timestamp" *: EmptyTuple, Instant *: EmptyTuple] =
    required[Instant]("timestamp", Gate.anyOf("timestamp"))

  /** `ucprop=flags`: the edit created the page (`newpage`, the key `new`), is minor, or is the
    * page's latest revision.
    */
  val flags: Fields[
    "newpage" *: "minor" *: "top" *: EmptyTuple,
    Boolean *: Boolean *: Boolean *: EmptyTuple
  ] =
    flag("newpage", Gate.anyOf("flags"), "new") ++ flag("minor", Gate.anyOf("flags")) ++
      flag("top", Gate.anyOf("flags"))

  /** `ucprop=comment`: `comment` is `None` when the comment is hidden (`commenthidden`). */
  val comment: Fields["comment" *: "commenthidden" *: EmptyTuple, Option[
    String
  ] *: Boolean *: EmptyTuple] =
    optional[String]("comment", Gate.anyOf("comment")) ++
      flag("commenthidden", Gate.anyOf("comment"))

  /** `ucprop=size`, labelled `bytes`: `None` for a revision whose length the wiki does not have. */
  val size: Fields["bytes" *: EmptyTuple, Option[Long] *: EmptyTuple] =
    optional[Long]("bytes", Gate.anyOf("size"), "size")

  /** `ucprop=sizediff`: the change in bytes, `None` where the wiki cannot compute it. */
  val sizediff: Fields["sizediff" *: EmptyTuple, Option[Long] *: EmptyTuple] =
    optional[Long]("sizediff", Gate.anyOf("sizediff"))

  /** `ucprop=tags`. */
  val tags: Fields["tags" *: EmptyTuple, Vector[String] *: EmptyTuple] =
    required[Vector[String]]("tags", Gate.anyOf("tags"))

  /** What MediaWiki sends without `ucprop`. */
  val default = user ++ ids ++ title ++ timestamp ++ comment ++ size ++ flags

  def apply[N <: Tuple, V <: Tuple](
      params: UserContribsParams,
      fields: Fields[N, V]
  ): ListModule[RowOf[N, V]] =
    ListModule("usercontribs", wire(fields, params))(item =>
      fields.decode(Users.objectOf(item, "usercontribs"))
    )

  /** The user's contributions with the [[default]] selection, `uclimit=max`. */
  def byUser(user: String): ListModule[default.Row] = byUser(user, default)

  def byUser[N <: Tuple, V <: Tuple](user: String, fields: Fields[N, V]): ListModule[RowOf[N, V]] =
    apply(UserContribsParams().user(user).limitMax(), fields)

  private def wire(fields: Fields[?, ?], params: UserContribsParams): Vector[(String, ParamValue)] =
    val values = fields.values
    Option.when(values.nonEmpty)("ucprop" -> Multi(values.toSeq.sorted)).toVector ++
      params.toParams.filterNot(_._1 == "ucprop")
