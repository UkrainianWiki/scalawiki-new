package ua.org.wikimedia.mediawiki4s.testkit

import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.{Wiki, WikiConfig}
import ua.org.wikimedia.mediawiki4s.session.{Credentials, RateLimit, UserInfo}

/** Scripted logins for offline tests: the steps of a bot-password login, a csrf token, and a test
  * wiki that has logged in. Every value is an obvious fake.
  */
object TestSession:

  /** The bot-password user name, `{account}@{bot name}`. */
  val BotUser = "ExampleAdmin@ExampleBot"

  /** The bot password of `BotUser`: an obvious fake. */
  val Password = "not-a-real-password"

  /** `BotUser` with `Password`, as the login steps of [[login]] expect them. */
  val credentials: Credentials.BotPassword = Credentials.BotPassword(BotUser, Password)

  /** The login token of the login steps, with the `+\` suffix MediaWiki gives every token. */
  val LoginToken = "login-1+\\"

  /** The csrf token [[csrf]] answers by default and [[Step.write]] expects, with the `+\` suffix
    * MediaWiki gives every token.
    */
  val CsrfToken = "csrf-1+\\"

  /** The session cookie the login token step sets, as the wiki's requests send it back. */
  val SessionCookie = "examplewiki_session=s1"

  /** The logged-in user: an administrator with `apihighlimits`. */
  val user: UserInfo = UserInfo(
    id = 1,
    name = "ExampleAdmin",
    anonymous = false,
    groups = Set("*", "user", "sysop"),
    rights = Set("read", "edit", "upload", "writeapi", "apihighlimits"),
    rateLimits = Map("edit" -> Map("user" -> RateLimit(90, 60)))
  )

  /** A `meta=userinfo` answer that reads back as `user`. */
  def userInfoJson(user: UserInfo = user): String =
    val info = ujson.Obj(
      "id" -> ujson.Num(user.id.toDouble),
      "name" -> user.name,
      "groups" -> ujson.Arr.from(user.groups.toSeq.sorted.map(ujson.Str(_))),
      "rights" -> ujson.Arr.from(user.rights.toSeq.sorted.map(ujson.Str(_))),
      "ratelimits" -> ujson.Obj.from(user.rateLimits.toSeq.sortBy(_._1).map { (action, groups) =>
        action -> ujson.Obj.from(groups.toSeq.sortBy(_._1).map { (group, limit) =>
          group -> ujson.Obj("hits" -> limit.hits, "seconds" -> limit.seconds)
        })
      })
    )
    if user.anonymous then info("anon") = true
    ujson.write(ujson.Obj("batchcomplete" -> true, "query" -> ujson.Obj("userinfo" -> info)))

  /** The three requests of a bot-password login with `credentials`: the login token (which sets
    * `SessionCookie`), `action=login`, and the identity check answering `user`.
    */
  def login(user: UserInfo = user): Seq[Step] =
    val loginToken = ujson.Obj(
      "batchcomplete" -> true,
      "query" -> ujson.Obj("tokens" -> ujson.Obj("logintoken" -> LoginToken))
    )
    val success = ujson.Obj(
      "login" -> ujson.Obj(
        "result" -> "Success",
        "lguserid" -> ujson.Num(user.id.toDouble),
        "lgusername" -> user.name
      )
    )
    Seq(
      Step.api("action" -> "query", "meta" -> "tokens", "type" -> "login")(
        Reply.jsonWithCookies(ujson.write(loginToken), s"$SessionCookie; path=/; HttpOnly")
      ),
      Step.api(
        "action" -> "login",
        "lgname" -> BotUser,
        "lgpassword" -> Password,
        "lgtoken" -> LoginToken
      )(Reply.json(ujson.write(success))),
      Step.api("action" -> "query", "meta" -> "userinfo", "uiprop" -> "groups|rights|ratelimits")(
        Reply.json(userInfoJson(user))
      )
    )

  /** A logged-in request for a csrf token, answering `token`. */
  def csrf(token: String = CsrfToken): Step =
    val answer = ujson.Obj(
      "batchcomplete" -> true,
      "query" -> ujson.Obj("tokens" -> ujson.Obj("csrftoken" -> token))
    )
    Step.user("action" -> "query", "meta" -> "tokens", "type" -> "csrf")(
      Reply.json(ujson.write(answer))
    )

  /** A wiki on `TestWiki.config` that has logged in with `credentials`; `steps` follow the login.
    */
  def loggedIn(steps: Step*): LoggedIn = loggedIn(TestWiki.config)(steps*)

  /** A wiki on `config` that has logged in with `credentials`; `steps` follow the login. */
  def loggedIn(config: WikiConfig)(steps: Step*): LoggedIn =
    val backend = ScriptedBackend.sync((login() ++ steps)*)
    val time = VirtualTime[Identity]
    val wiki = Wiki(config, backend)(using time)
    wiki.session.login(credentials)
    LoggedIn(wiki, backend, time)

/** A test wiki that has logged in, its backend and its virtual time. */
final case class LoggedIn(
    wiki: Wiki[Identity],
    backend: ScriptedBackend[Identity],
    time: VirtualTime[Identity]
):

  /** The requests sent after the three of the login. */
  def sent: Vector[SentRequest] = backend.sent.drop(TestSession.login().size)
