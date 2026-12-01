package ua.org.wikimedia.mediawiki4s.session

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.monad.MonadError
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.ApiRuntime
import ua.org.wikimedia.mediawiki4s.model.EditResult
import ua.org.wikimedia.mediawiki4s.modules.{Edit, EditParams}
import ua.org.wikimedia.mediawiki4s.testkit.*

/** The session and a repaired write on an effect library's runtime: each effect module's spec
  * extends this and supplies the runtime, the sttp monad and how to run an effect.
  */
abstract class SessionEffectBehaviours[F[_]] extends AnyFlatSpec with Matchers:

  def runtime: ApiRuntime[F]
  def monad: MonadError[F]

  /** Runs the effect and rethrows its failure. */
  def run[A](fa: => F[A]): A

  /** The subject of the cases, naming the library. */
  def subject: String

  private def edit(reply: Reply, token: String): Step =
    Step.write("action" -> "edit", "title" -> "Sandbox", "text" -> "new", "token" -> token)(reply)

  subject should "log in, log in again once when an edit meets a lost session, and save the edit" in {
    val backend = ScriptedBackend(monad)(
      (TestSession.login() ++
        Seq(TestSession.csrf(), edit(Reply.fixture("/errors", "assertuserfailed"), "csrf-1+\\")) ++
        TestSession.login() ++
        Seq(TestSession.csrf("csrf-2+\\"), edit(Reply.fixture("/edit", "saved"), "csrf-2+\\")))*
    )
    val wiki = Wiki(TestWiki.config, backend)(using VirtualTime[F](using runtime))
    run(wiki.session.login(TestSession.credentials)) shouldBe TestSession.user
    run(wiki.call(Edit(EditParams().title("Sandbox").text("new")))) should matchPattern {
      case EditResult.Saved(7, "Sandbox", Some(10), 11, _, false) =>
    }
    backend.sent.map(r => r.params("action") + r.params.get("type").fold("")("/" + _)) shouldBe
      Vector(
        "query/login",
        "login",
        "query",
        "query/csrf",
        "edit",
        "query/login",
        "login",
        "query",
        "query/csrf",
        "edit"
      )
    backend.assertExhausted()
  }
