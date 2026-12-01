package ua.org.wikimedia.mediawiki4s.model

import java.time.Instant

/** A block as `blockinfo` reports it. `expiry` is a timestamp or `infinite`.
  *
  * @param id
  *   `None` for a block without an id of its own (a composite or system block)
  * @param by
  *   `None` for a block without a blocker
  */
final case class UserBlock(
    id: Option[Long],
    by: Option[String],
    reason: String,
    timestamp: Instant,
    expiry: String
)

/** One item of `list=users`, in the order the wiki answers: a user it found, with the selected
  * fields as `R`, or the name or id it does not know, or a name it refuses.
  */
enum UserLookup[+R]:
  case Found(user: R)

  /** The name was asked for by name and no such user exists. */
  case MissingName(name: String)

  /** The id was asked for by id and no such user exists. */
  case MissingId(userId: Long)

  /** The name is not a valid user name. */
  case Invalid(name: String)

/** A row of `list=allusers` with `auactiveusers`: the user, and the number of actions in the recent
  * period the wiki counts.
  */
final case class ActiveUser[+R](user: R, recentActions: Int)
