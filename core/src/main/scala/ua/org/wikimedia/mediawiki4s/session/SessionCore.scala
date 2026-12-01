package ua.org.wikimedia.mediawiki4s.session

import scala.util.control.NonFatal
import sttp.monad.MonadError
import ua.org.wikimedia.mediawiki4s.{DecodeError, LoginFailed, WikiConfig}
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}

/** The session of one wiki and the only caller of `Pipeline.run`.
  *
  * Every request of the wiki goes through [[execute]], which adds `assert` while credentials are
  * set: from the first `login` until `logout`, also after a login that failed. The requests the
  * session makes for itself (the login token, `action=login`, the identity check, `action=logout`)
  * go straight to the pipeline, so they carry no `assert` and cannot recurse.
  *
  * The state is one cell. A one-permit limiter serialises logins and the reset of `logout`; it is
  * not re-entrant. Construction only allocates.
  *
  * Secrets: the password and the login token travel only in the body of a POST (`loginRequest`),
  * the csrf token of `logout` likewise, and the access token only in the bearer header. None of
  * them reaches an error, a log line or the `toString` of the state.
  */
private[mediawiki4s] final class SessionCore[F[_]](
    config: WikiConfig,
    pipeline: Pipeline[F],
    runtime: ApiRuntime[F],
    monad: MonadError[F]
) extends Session[F]:
  import SessionCore.*

  private val state: Cell[F, State] = runtime.unsafeCell(State())
  private val loginLimiter: Limiter[F] = runtime.unsafeLimiter(1)
  private val wallet: TokenWallet[F] = new TokenWallet(fetchToken, runtime, monad)

  /** Sends the request, with `assert={config.assertAs}` added while credentials are set, unless its
    * action is a session action or it carries an `assert` of its own.
    */
  def execute(request: ApiRequest, paced: Boolean = true): F[ApiResponse] =
    monad.flatMap(state.get)(s => pipeline.run(asserted(request, s), paced))

  /** The session's generation (see [[SessionCore.State]]). */
  def generation: F[Long] = monad.map(state.get)(_.generation)

  /** 500 when the logged-in user has `apihighlimits`, else 50; sends nothing. */
  def multiValueLimit: F[Int] =
    monad.map(state.get)(s => if s.user.exists(_.highLimits) then HighLimit else Limit)

  def login(credentials: Credentials): F[UserInfo] =
    loginLimiter.withPermit(loginBody(credentials))

  def userInfo: F[UserInfo] =
    monad.flatMap(state.get) { s =>
      s.user match
        case Some(user) => monad.unit(user)
        case None       => monad.flatMap(execute(UserInfo.request))(r => read(UserInfo.decode(r)))
    }

  def token(tokenType: String): F[String] = wallet.get(tokenType)

  /** Decides from a snapshot of the state, fetching the csrf token outside the login limiter (the
    * fetch goes through `execute`). Inside the limiter it looks again: when the generation moved
    * meanwhile (a login or logout ran), the token may belong to the earlier session, so it is
    * invalidated and the decision is made again from the fresh state, outside the limiter.
    */
  def logout: F[Unit] =
    runtime.loop(()) { _ =>
      monad.flatMap(state.get) { snapshot =>
        def csrf: F[Option[String]] = snapshot.credentials match
          case Some(Credentials.BotPassword(_, _)) => monad.map(token("csrf"))(Some(_))
          case _                                   => monad.unit(None)
        val fetched: F[Either[Throwable, Option[String]]] =
          monad.handleError(monad.map(monad.suspend(csrf))(Right(_))) { case NonFatal(failure) =>
            monad.unit(Left(failure))
          }
        monad.flatMap(fetched) { got =>
          loginLimiter.withPermit {
            monad.flatMap(state.get) { current =>
              if current.generation != snapshot.generation then
                val stale = got match
                  case Right(Some(token)) => wallet.invalidate("csrf", token)
                  case _                  => monad.unit(())
                monad.map(stale)(_ => Left(()))
              else
                def sent: F[Unit] = got match
                  case Left(failure)      => monad.error(failure)
                  case Right(None)        => monad.unit(())
                  case Right(Some(token)) => monad.map(pipeline.run(logoutRequest(token)))(_ => ())
                monad.map(monad.ensure2(monad.suspend(sent), reset))(Right(_))
            }
          }
        }
      }
    }

  private def asserted(request: ApiRequest, s: State): ApiRequest =
    if s.credentials.isEmpty || Pipeline.SessionActions(request.action) ||
      request.params.exists(_._1 == "assert")
    then request
    else request.param("assert", Single(config.assertAs.value))

  /** Starts from a clean session: forgets the session (bearer token, cookies, tokens) first, then
    * installs the credentials with no user and a new generation, then the bearer token of OAuth 2;
    * logs in and stores the user. A request sent meanwhile fails closed: `assert` without the
    * earlier account's cookies. A failure keeps the credentials, so `assert` is still sent, and
    * removes the bearer token.
    */
  private def loginBody(credentials: Credentials): F[UserInfo] =
    val bearerToken = credentials match
      case Credentials.OAuth2(accessToken) => Some(accessToken)
      case Credentials.BotPassword(_, _)   => None
    def attempt: F[UserInfo] =
      val installed = state.modify { s =>
        (State(Some(credentials), None, s.generation + 1), ())
      }
      monad.flatMap(forgetSession) { _ =>
        monad.flatMap(installed) { _ =>
          monad.flatMap(pipeline.bearer.modify(_ => (bearerToken, ()))) { _ =>
            monad.flatMap(identify(credentials)) { info =>
              state.modify(s => (s.copy(user = Some(info)), info))
            }
          }
        }
      }
    monad.handleError(monad.suspend(attempt)) { case NonFatal(failure) =>
      monad.flatMap(pipeline.bearer.modify(_ => (None, ())))(_ => monad.error(failure))
    }

  /** The login requests of the credentials and the identity check after them. */
  private def identify(credentials: Credentials): F[UserInfo] = credentials match
    case Credentials.BotPassword(user, password) =>
      monad.flatMap(pipeline.run(loginTokenRequest)) { tokens =>
        monad.flatMap(read(tokenFrom(tokens, "login"))) { loginToken =>
          monad.flatMap(pipeline.run(loginRequest(user, password, loginToken))) { answer =>
            monad.flatMap(read(loggedInName(answer))) { name =>
              monad.flatMap(pipeline.run(UserInfo.request)) { r =>
                read(verified(UserInfo.decode(r), Some(name)))
              }
            }
          }
        }
      }
    case Credentials.OAuth2(_) =>
      monad.flatMap(pipeline.run(UserInfo.request))(r => read(verified(UserInfo.decode(r), None)))

  private def fetchToken(tokenType: String): F[String] =
    monad.flatMap(execute(tokenRequest(tokenType)))(r => read(tokenFrom(r, tokenType)))

  /** Forgets the bearer token, the cookies and the tokens. */
  private def forgetSession: F[Unit] =
    monad.flatMap(pipeline.bearer.modify(_ => (None, ()))) { _ =>
      monad.flatMap(pipeline.cookies.modify(jar => (jar.cleared, ())))(_ => wallet.clear)
    }

  /** Forgets the session first, then the user and the credentials, with a new generation; a request
    * sent in between carries `assert` without the session, so it fails closed.
    */
  private def reset: F[Unit] =
    monad.flatMap(forgetSession) { _ =>
      state.modify(s => (State(generation = s.generation + 1), ()))
    }

  private def read[A](value: => A): F[A] =
    try monad.unit(value)
    catch case NonFatal(e) => monad.error(e)

private[mediawiki4s] object SessionCore:

  /** `generation` changes whenever the session's identity may have changed: when a login starts
    * (after the earlier session is forgotten) and on logout. A request that read it before it was
    * sent can tell whether a login or logout happened since. The `toString` of the credentials
    * hides the secret, so this one does too.
    */
  final case class State(
      credentials: Option[Credentials] = None,
      user: Option[UserInfo] = None,
      generation: Long = 0
  )

  /** The multi-value limits with and without `apihighlimits`. */
  val Limit: Int = 50
  val HighLimit: Int = 500

  def tokenRequest(tokenType: String): ApiRequest =
    ApiRequest("query", "meta" -> Multi(Seq("tokens")), "type" -> Multi(Seq(tokenType)))

  val loginTokenRequest: ApiRequest = tokenRequest("login")

  /** A POST, so the password and the login token travel in the body. */
  def loginRequest(user: String, password: String, token: String): ApiRequest =
    ApiRequest(
      "login",
      Vector(
        "lgname" -> Single(user),
        "lgpassword" -> Single(password),
        "lgtoken" -> Single(token)
      ),
      post = true
    )

  /** A POST, so the token travels in the body. */
  def logoutRequest(token: String): ApiRequest =
    ApiRequest("logout", Vector("token" -> Single(token)), post = true)

  /** `query.tokens.{tokenType}token`, else `DecodeError`. */
  private def tokenFrom(response: ApiResponse, tokenType: String): String =
    val key = s"${tokenType}token"
    member(response.body, "query", "tokens", key)
      .flatMap(_.strOpt)
      .getOrElse(missing(s"query.tokens.$key"))

  /** The `lgusername` of a successful `action=login`; any other result fails with `LoginFailed`,
    * whose reason is `login.reason` when it is a string, else its `text`.
    */
  private def loggedInName(response: ApiResponse): String =
    val login = member(response.body, "login").flatMap(_.objOpt).getOrElse(missing("login"))
    val result = login.get("result").flatMap(_.strOpt).getOrElse(missing("login.result"))
    if result != "Success" then
      val reason = login.get("reason").flatMap { r =>
        r.strOpt.orElse(r.objOpt.flatMap(_.get("text")).flatMap(_.strOpt))
      }
      throw LoginFailed(result, reason)
    login.get("lgusername").flatMap(_.strOpt).getOrElse(missing("login.lgusername"))

  /** The user, unless the wiki reports an anonymous one or another name than `expected`. */
  private def verified(info: UserInfo, expected: Option[String]): UserInfo =
    if info.anonymous || expected.exists(_ != info.name) then
      throw LoginFailed("NoSession", Some(s"the wiki reports ${info.name}"))
    info

  private def member(json: ujson.Value, path: String*): Option[ujson.Value] =
    path.foldLeft(Option(json))((value, key) => value.flatMap(_.objOpt).flatMap(_.get(key)))

  private def missing(what: String): Nothing =
    throw DecodeError(s"no $what in the response", new NoSuchElementException(what))
