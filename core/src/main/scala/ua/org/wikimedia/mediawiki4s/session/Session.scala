package ua.org.wikimedia.mediawiki4s.session

/** The login of one [[ua.org.wikimedia.mediawiki4s.Wiki Wiki]] (`wiki.session`).
  *
  * From the first `login` until `logout`, every request of the wiki carries `assert=user` (or
  * `bot`, by `WikiConfig.assertAs`), also after a login that failed, so a lost or refused session
  * makes requests fail instead of going out anonymously; while a user is logged in it also carries
  * `assertuser` with that user's name, so a request that reaches the wiki in another account's
  * session fails too.
  */
trait Session[F[_]]:

  /** Logs in and returns who the wiki says the session is; never stays anonymous. Fails with
    * [[ua.org.wikimedia.mediawiki4s.LoginFailed LoginFailed]] when the wiki refuses a bot-password
    * login or, after the login, reports an anonymous user or another account. An OAuth 2 access
    * token the wiki does not accept is more likely to fail the identity request itself, with an
    * [[ua.org.wikimedia.mediawiki4s.ApiError ApiError]] or an
    * [[ua.org.wikimedia.mediawiki4s.HttpError HttpError]]; so does any failure of the login's
    * requests. After any failure the earlier session is gone and the credentials stay set.
    */
  def login(credentials: Credentials): F[UserInfo]

  /** Name, id, groups and rights (`apihighlimits` among them): the logged-in user without a
    * request, else what the wiki reports, not kept.
    */
  def userInfo: F[UserInfo]

  /** A token of the type (`csrf`, `rollback`, ...), fetched on first use and kept. */
  def token(tokenType: String): F[String]

  /** Ends the session: a bot-password session is logged out on the wiki; then the user, the
    * credentials, the tokens, the cookies and the bearer token are forgotten, also when the logout
    * request failed.
    */
  def logout: F[Unit]
