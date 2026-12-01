package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Multi
import ua.org.wikimedia.mediawiki4s.model.ActiveUser
import ua.org.wikimedia.mediawiki4s.query.{Fields, Gate, ListModule, RowOf}
import ua.org.wikimedia.mediawiki4s.query.Fields.required

/** The parameters of `list=allusers`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Allusers
  *
  * `auprop` comes from the selected fields: a `prop` set here is replaced by them.
  */
export generated.AllUsersParams

/** Lists the registered users in name order; a row is a named tuple of the selected fields. The
  * fields are those of [[Users]] that `auprop` knows (`identity`, `editcount`, `registration`,
  * `groups`, `implicitgroups`, `rights` and `block`; `emailable` and `gender` are `list=users`
  * only). MediaWiki continues the list with `aufrom`; it is not a generator.
  */
object AllUsers:

  val identity: Users.identity.type = Users.identity
  val editcount: Users.editcount.type = Users.editcount
  val registration: Users.registration.type = Users.registration
  val groups: Users.groups.type = Users.groups
  val implicitgroups: Users.implicitgroups.type = Users.implicitgroups
  val rights: Users.rights.type = Users.rights
  val block: Users.block.type = Users.block

  private val recentactions: Fields["recentactions" *: EmptyTuple, Int *: EmptyTuple] =
    required[Int]("recentactions", Gate.Always)

  /** Every user, `identity` only, `aulimit=max`. */
  def apply(): ListModule[Users.default.Row] = apply(Users.default)

  def apply[N <: Tuple, V <: Tuple](fields: Fields[N, V]): ListModule[RowOf[N, V]] =
    apply(fields, AllUsersParams())

  /** `aulimit=max` is sent unless `params` sets a limit. */
  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: AllUsersParams
  ): ListModule[RowOf[N, V]] =
    ListModule("allusers", wire(fields, sized(params)))(item =>
      fields.decode(Users.objectOf(item, "allusers"))
    )

  /** Only active users (`auactiveusers`), each with the number of its recent actions. */
  def active[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: AllUsersParams = AllUsersParams()
  ): ListModule[ActiveUser[RowOf[N, V]]] =
    ListModule("allusers", wire(fields, sized(params).activeusers())) { item =>
      val obj = Users.objectOf(item, "allusers")
      ActiveUser(fields.decode(obj), recentactions.decode(obj).recentactions)
    }

  private def wire(fields: Fields[?, ?], params: AllUsersParams): Vector[(String, ParamValue)] =
    val values = fields.values
    Option.when(values.nonEmpty)("auprop" -> Multi(values.toSeq.sorted)).toVector ++
      params.toParams.filterNot(_._1 == "auprop")

  private def sized(params: AllUsersParams): AllUsersParams =
    if params.toParams.exists(_._1 == "aulimit") then params else params.limitMax()
