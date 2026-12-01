package ua.org.wikimedia.mediawiki4s.session

/** How a session logs in. Credentials come from the environment ([[Credentials.fromEnv]]), never
  * from code, configuration or a file. `toString` shows the kind and the user name, never the
  * password or the access token.
  */
enum Credentials:

  /** A bot password made on `Special:BotPasswords`; `user` is `{account}@{bot name}`. */
  case BotPassword(user: String, password: String)

  /** An OAuth 2 access token, sent as a bearer header. */
  case OAuth2(accessToken: String)

  override def toString: String = this match
    case BotPassword(user, _) => s"BotPassword($user, ***)"
    case OAuth2(_)            => "OAuth2(***)"

object Credentials:

  private[mediawiki4s] val BotUserVariable = "MEDIAWIKI4S_BOT_USER"
  private[mediawiki4s] val BotPasswordVariable = "MEDIAWIKI4S_BOT_PASSWORD"
  private[mediawiki4s] val OAuth2TokenVariable = "MEDIAWIKI4S_OAUTH2_TOKEN"

  /** `MEDIAWIKI4S_BOT_USER` with `MEDIAWIKI4S_BOT_PASSWORD`, else `MEDIAWIKI4S_OAUTH2_TOKEN`, else
    * `None`. Each value is trimmed (a trailing newline would otherwise cost a failed login against
    * the wiki's throttle); a variable that is absent or blank is unset, so a bot user without a
    * password falls through to the token.
    */
  def from(env: Map[String, String]): Option[Credentials] =
    def set(name: String): Option[String] = env.get(name).map(_.trim).filterNot(_.isEmpty)
    val botPassword =
      for
        user <- set(BotUserVariable)
        password <- set(BotPasswordVariable)
      yield BotPassword(user, password)
    botPassword.orElse(set(OAuth2TokenVariable).map(OAuth2(_)))

  /** [[from]] the process environment. */
  def fromEnv: Option[Credentials] = from(sys.env)
