package ua.org.wikimedia.mediawiki4s

import java.util.concurrent.atomic.{AtomicBoolean, AtomicReference}
import sttp.capabilities.Effect
import sttp.client4.{Backend, GenericRequest, Response}
import sttp.monad.MonadError
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.session.Credentials
import ua.org.wikimedia.mediawiki4s.testkit.*

/** What the write specs share: the read of `Sandbox` that `wiki.pages` sends before a guarded edit,
  * the guarded edit itself, the two answers an edit gets most often, a count of the edits sent, and
  * the end of every scripted write case.
  */
private[mediawiki4s] object EditTesting:

  /** The timestamp of every revision the reads here answer with. */
  val T = "2026-01-01T00:00:00Z"

  /** The read of `Sandbox`, answering its revision `rev` (page id 7) with `content`. */
  def read(rev: Long, content: String): Step =
    TestSession.readText("Sandbox")(Reply.json(TestSession.pageJson("Sandbox", 7, rev, T, content)))

  /** The read of `Sandbox`, answering that the page does not exist. */
  val missing: Step =
    TestSession.readText("Sandbox")(Reply.json(TestSession.missingJson("Sandbox")))

  /** The edit of `Sandbox` that `save` and `edit` send for a page read at revision `rev`. */
  def write(rev: Long, text: String)(reply: Reply): Step =
    Step.write(
      "action" -> "edit",
      "title" -> "Sandbox",
      "text" -> text,
      "summary" -> "s",
      "baserevid" -> rev.toString,
      "starttimestamp" -> T,
      "nocreate" -> ""
    )(reply)

  /** `Sandbox` (page 7) saved as revision 11 over revision 10. */
  def saved: Reply = Reply.fixture("/edit", "saved")

  /** An `editconflict` error. */
  def conflict: Reply = Reply.fixture("/errors", "editconflict")

  /** How many of `sent` are `action=edit`. */
  def edits(sent: Seq[SentRequest]): Int = sent.count(_.params.get("action").contains("edit"))

  /** How many requests after the login are `action=edit`. */
  def edits(fx: LoggedIn): Int = edits(fx.sent)

  /** `body`, then `fx.backend.assertExhausted()`, also when `body` fails: a script mismatch the
    * code under test swallowed, or a step left unsent, fails the case.
    */
  def exhausted[A](fx: LoggedIn)(body: => A): A =
    try body
    finally fx.backend.assertExhausted()

  /** A failed assertion: the session was lost on the wiki. */
  def lost: Reply = Reply.fixture("/errors", "assertuserfailed")

  /** What the repair's re-login surfaces when the wiki refuses it. */
  val refused: LoginFailed = LoginFailed("Failed", Some("x"))

  /** The two requests of a re-login the wiki refuses with [[refused]]. */
  def refusedLogin: Seq[Step] =
    val steps = TestSession.login()
    Seq(
      steps(0),
      steps(1).copy(reply = Reply.json("""{"login":{"result":"Failed","reason":"x"}}"""))
    )

  /** A wiki logged in with OAuth 2, whose session logs out right after the first csrf token request
    * is answered: the write that asked for the token then fails with the restart error
    * (`RetriesExhausted` whose cause is an `IllegalStateException`) and is not sent. `steps` follow
    * the login's identity check.
    */
  def loggedOutDuringToken(steps: Step*): (Wiki[Identity], ScriptedBackend[Identity]) =
    val identity =
      Step.api("action" -> "query", "meta" -> "userinfo", "uiprop" -> "groups|rights|ratelimits")(
        Reply.json(TestSession.userInfoJson())
      )
    val scripted = ScriptedBackend.sync((identity +: steps)*)
    val wiki = new AtomicReference[Wiki[Identity]]()
    val logout = new AtomicBoolean(true)
    val backend = new Backend[Identity]:
      val monad: MonadError[Identity] = scripted.monad
      def send[T](request: GenericRequest[T, Any & Effect[Identity]]): Response[T] =
        val response = scripted.send(request)
        if request.uri.toString.contains("type=csrf") && logout.getAndSet(false) then
          wiki.get.session.logout
        response
      def close(): Unit = ()
    wiki.set(Wiki(TestWiki.config, backend)(using VirtualTime[Identity]))
    wiki.get.session.login(Credentials.OAuth2("example-access-token"))
    (wiki.get, scripted)

  /** The failure of a write whose session changed while it was being prepared. */
  def isRestartError(failure: Throwable): Boolean = failure match
    case RetriesExhausted(_, cause: IllegalStateException) =>
      cause.getMessage == "the session changed while the request was being prepared"
    case _ => false
