package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Multi
import ua.org.wikimedia.mediawiki4s.model.{UserBlock, UserLookup}
import ua.org.wikimedia.mediawiki4s.record.AccountRecord
import ua.org.wikimedia.mediawiki4s.query.{Fields, Gate, ListModule, RowOf}
import ua.org.wikimedia.mediawiki4s.query.Fields.{computed, flag, optional, required}

import java.time.Instant

/** The parameters of `list=users`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Users
  *
  * `usprop` comes from the selected fields: a `prop` set here is replaced by them.
  */
export generated.UsersParams

/** Looks users up by name or id. A row of the pager is a [[UserLookup]]: `Found` holds the selected
  * fields as a named tuple, `MissingName`, `MissingId` and `Invalid` the rest. MediaWiki does not
  * continue the list and it is not a generator.
  *
  * The fields are shared with [[AllUsers]], which sends the same property values as `auprop`.
  * {{{
  * wiki.pager(Users.byNames(Seq("ExampleUser"), Users.identity ++ Users.editcount)).all
  * }}}
  */
object Users:

  /** Most names one request takes for an account without `apihighlimits`. */
  val MaxNames: Int = 50

  /** Always sent for a found user: the id and the name. */
  val identity: Fields["userid" *: "name" *: EmptyTuple, Long *: String *: EmptyTuple] =
    required[Long]("userid", Gate.Always) ++ required[String]("name", Gate.Always)

  /** `prop=editcount`. */
  val editcount: Fields["editcount" *: EmptyTuple, Long *: EmptyTuple] =
    required[Long]("editcount", Gate.anyOf("editcount"))

  /** `prop=registration`: `None` for an account for which the wiki has no date: `list=users` sends
    * null, `list=allusers` the empty string.
    */
  val registration: Fields["registration" *: EmptyTuple, Option[Instant] *: EmptyTuple] =
    computed("registration", Gate.anyOf("registration"))(readRegistration)

  /** `prop=groups`. */
  val groups: Fields["groups" *: EmptyTuple, Vector[String] *: EmptyTuple] =
    required[Vector[String]]("groups", Gate.anyOf("groups"))

  /** `prop=implicitgroups`: the groups the user belongs to without being a member. */
  val implicitgroups: Fields["implicitgroups" *: EmptyTuple, Vector[String] *: EmptyTuple] =
    required[Vector[String]]("implicitgroups", Gate.anyOf("implicitgroups"))

  /** `prop=rights`. */
  val rights: Fields["rights" *: EmptyTuple, Vector[String] *: EmptyTuple] =
    required[Vector[String]]("rights", Gate.anyOf("rights"))

  /** `usprop=emailable`: whether the user can receive email. */
  val emailable: Fields["emailable" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("emailable", Gate.anyOf("emailable"))

  /** `usprop=gender`: `male`, `female` or `unknown`. */
  val gender: Fields["gender" *: EmptyTuple, String *: EmptyTuple] =
    required[String]("gender", Gate.anyOf("gender"))

  /** `prop=blockinfo`: the block the user is under, `None` for a user who is not blocked. */
  val block: Fields["block" *: EmptyTuple, Option[UserBlock] *: EmptyTuple] =
    computed("block", Gate.anyOf("blockinfo"))(readBlock)

  val default: identity.type = identity

  /** The fields an [[AccountRecord]] is made of; convert a row with [[toRecord]]. */
  val recordFields: Fields[
    "userid" *: "name" *: "registration" *: "editcount" *: EmptyTuple,
    Long *: String *: Option[Instant] *: Long *: EmptyTuple
  ] = identity ++ registration ++ editcount

  /** The local account: `localId` is this wiki's user id; the global id is not known from this
    * module.
    */
  def toRecord(row: recordFields.Row): AccountRecord =
    AccountRecord(
      row.name,
      localId = Some(row.userid),
      globalId = None,
      registered = row.registration,
      editCount = Some(row.editcount)
    )

  def apply[N <: Tuple, V <: Tuple](
      params: UsersParams,
      fields: Fields[N, V]
  ): ListModule[UserLookup[RowOf[N, V]]] =
    ListModule("users", wire(fields, params))(lookup(fields, _))

  /** The users with these names, with `identity`. For no name and for more than [[MaxNames]] the
    * call fails inside the pager, sending nothing.
    */
  def byNames(names: Seq[String]): ListModule[UserLookup[default.Row]] =
    byNames(names, default)

  def byNames[N <: Tuple, V <: Tuple](
      names: Seq[String],
      fields: Fields[N, V]
  ): ListModule[UserLookup[RowOf[N, V]]] =
    ListModule("users", wire(fields, named(names)))(lookup(fields, _))

  private def named(names: Seq[String]): UsersParams =
    if names.isEmpty then throw IllegalArgumentException("no user name given")
    if names.size > MaxNames then
      throw IllegalArgumentException(s"${names.size} names: at most $MaxNames in one request")
    UsersParams().users(names*)

  /** `usprop` from the fields; the other parameters are the params' own. */
  private def wire(fields: Fields[?, ?], params: UsersParams): Vector[(String, ParamValue)] =
    val values = fields.values
    Option.when(values.nonEmpty)("usprop" -> Multi(values.toSeq.sorted)).toVector ++
      params.toParams.filterNot(_._1 == "usprop")

  private def lookup[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      item: ujson.Value
  ): UserLookup[RowOf[N, V]] =
    val obj = objectOf(item, "users")
    if present(obj, "invalid") then UserLookup.Invalid(key(obj, "name").str)
    else if present(obj, "missing") then
      obj.value.get("name") match
        case Some(name) => UserLookup.MissingName(name.str)
        case None       => UserLookup.MissingId(key(obj, "userid").num.toLong)
    else UserLookup.Found(fields.decode(obj))

  /** The item as an object, or a failure naming the list. */
  private[modules] def objectOf(item: ujson.Value, list: String): ujson.Obj = item match
    case obj: ujson.Obj => obj
    case other          =>
      throw IllegalArgumentException(s"$list: not an object: ${other.toString.take(200)}")

  private def present(obj: ujson.Obj, key: String): Boolean =
    obj.value.get(key).exists(v => v != ujson.False && v != ujson.Null)

  private def key(obj: ujson.Obj, name: String): ujson.Value =
    obj.value.get(name).filter(_ != ujson.Null).getOrElse {
      throw IllegalArgumentException(s"users: item has no $name: ${obj.toString.take(200)}")
    }

  private def readRegistration(obj: ujson.Obj): Option[Instant] =
    obj.value.get("registration").collect {
      case ujson.Str(text) if text.nonEmpty => Instant.parse(text)
    }

  /** A block is present when the item has `blockexpiry`; `blockid` may be null, `blockedby` empty.
    */
  private def readBlock(obj: ujson.Obj): Option[UserBlock] =
    obj.value.get("blockexpiry").filter(_ != ujson.Null).map { expiry =>
      UserBlock(
        obj.value.get("blockid").collect { case ujson.Num(n) => n.toLong },
        obj.value.get("blockedby").collect { case ujson.Str(by) if by.nonEmpty => by },
        obj("blockreason").str,
        Instant.parse(obj("blockedtimestamp").str),
        expiry.str
      )
    }
