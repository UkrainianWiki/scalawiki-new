package ua.org.wikimedia.mediawiki4s.session

import scala.concurrent.{Await, ExecutionContext, Future}
import scala.concurrent.duration.*
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.capabilities.Effect
import sttp.client4.{Backend, GenericRequest, Response, StringBody, SttpClientException}
import sttp.monad.MonadError
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.*
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, Pipeline, PipelineTesting}
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.testkit.*

/** Token resolution and the two repairs of `SessionCore.execute`: a new token after `badtoken`, a
  * new login after a failed assertion, each at most once per request. Every case counts what was
  * sent and ends with `assertExhausted()`; the concurrent ones run on `Future` with held answers,
  * never on timing.
  */
class SessionRepairSpec extends AnyFlatSpec with Matchers:

  private val ok = Reply.json("""{"batchcomplete":true}""")
  private def err(code: String) =
    Reply.json(s"""{"errors":[{"code":"$code","text":"$code","module":"main"}]}""")
  private val badtoken = Reply.fixture("/errors", "badtoken")
  private val lost = Reply.fixture("/errors", "assertuserfailed")

  private val e = ApiRequest(
    "edit",
    Vector("title" -> Single("A"), "appendtext" -> Single("x")),
    write = true,
    token = Some("csrf")
  )
  private def eStep(reply: Reply, token: String = TestSession.CsrfToken): Step =
    Step.write("action" -> "edit", "title" -> "A", "appendtext" -> "x", "token" -> token)(reply)

  private val q = ApiRequest("query", "list" -> Single("allpages"))
  private def qStep(reply: Reply): Step =
    Step.user("action" -> "query", "list" -> "allpages")(reply)

  private def csrfLost: Step =
    Step.user("action" -> "query", "meta" -> "tokens", "type" -> "csrf")(lost)

  private def edits(sent: Seq[SentRequest]): Int =
    sent.count(_.params.get("action").contains("edit"))
  private def edits(fx: LoggedIn): Int = edits(fx.sent)
  private def logins(sent: Seq[SentRequest]): Int =
    sent.count(_.params.get("action").contains("login"))
  private def csrfFetches(sent: Seq[SentRequest]): Int =
    sent.count(_.params.get("type").contains("csrf"))

  private val failedLogin = TestSession
    .login()(1)
    .copy(
      reply = Reply.json("""{"login":{"result":"Failed","reason":"x"}}""")
    )

  private val userInfoStep =
    Step.api("action" -> "query", "meta" -> "userinfo", "uiprop" -> "groups|rights|ratelimits")(
      Reply.json(TestSession.userInfoJson())
    )

  "a request with a token type" should "fetch the token once, send it in the POST body and reuse it" in {
    val fx = TestSession.loggedIn(TestSession.csrf(), eStep(ok), eStep(ok))
    fx.wiki.request(e).batchComplete shouldBe true
    fx.wiki.request(e).batchComplete shouldBe true
    fx.sent.map(_.method) shouldBe Vector("GET", "POST", "POST")
    fx.sent(1).uri should not include "token"
    fx.time.slept shouldBe Vector(10.seconds)
    fx.backend.assertExhausted()
  }

  it should "send no maxlag with the token query" in {
    val fx = TestSession.loggedIn(TestWiki.config.copy(maxLag = Some(5)))(
      TestSession.csrf(),
      Step.write("action" -> "edit", "title" -> "A", "appendtext" -> "x", "maxlag" -> "5")(ok)
    )
    fx.wiki.request(e).batchComplete shouldBe true
    fx.backend.assertExhausted()
  }

  it should "send a token parameter of its own as it is, fetching none" in {
    val own = e.param("token", Single("own+\\"))
    val fx = TestSession.loggedIn(eStep(ok, "own+\\"))
    fx.wiki.request(own).batchComplete shouldBe true
    fx.backend.assertExhausted()
  }

  "badtoken" should "refresh the token and send the request again, once" in {
    val fx = TestSession.loggedIn(
      TestSession.csrf("stale+\\"),
      eStep(badtoken, "stale+\\"),
      TestSession.csrf("csrf-2+\\"),
      eStep(ok, "csrf-2+\\")
    )
    fx.wiki.request(e).batchComplete shouldBe true
    fx.wiki.session.token("csrf") shouldBe "csrf-2+\\"
    edits(fx) shouldBe 2
    fx.backend.assertExhausted()
  }

  it should "fail with the second badtoken in a row and stop" in {
    val fx = TestSession.loggedIn(
      TestSession.csrf("t1+\\"),
      eStep(badtoken, "t1+\\"),
      TestSession.csrf("t2+\\"),
      eStep(badtoken, "t2+\\")
    )
    val failure = intercept[ApiError](fx.wiki.request(e))
    failure shouldBe ApiError("badtoken", "Invalid CSRF token.", Some("edit"))
    for text <- Seq(failure.getMessage, failure.toString) do
      text should not include "t1+"
      text should not include "t2+"
    fx.sent should have size 4
    fx.backend.assertExhausted()
  }

  it should "be repaired with OAuth 2 as well" in {
    val fx = TestSession.loggedIn(
      userInfoStep,
      TestSession.csrf("stale+\\"),
      eStep(badtoken, "stale+\\"),
      TestSession.csrf("csrf-2+\\"),
      eStep(ok, "csrf-2+\\")
    )
    fx.wiki.session.login(Credentials.OAuth2("example-access-token"))
    fx.wiki.request(e).batchComplete shouldBe true
    edits(fx) shouldBe 2
    fx.backend.assertExhausted()
  }

  it should "leave a request with a token of its own unrepaired" in {
    val fx = TestSession.loggedIn(eStep(badtoken, "own+\\"))
    intercept[ApiError](fx.wiki.request(e.param("token", Single("own+\\")))).code shouldBe
      "badtoken"
    fx.backend.assertExhausted()
  }

  "a lost session" should "log in again once, fetch a fresh token and send the request again" in {
    val fx = TestSession.loggedIn(
      (Seq(TestSession.csrf(), eStep(lost)) ++ TestSession.login() ++
        Seq(TestSession.csrf("csrf-2+\\"), eStep(ok, "csrf-2+\\")))*
    )
    fx.wiki.request(e).batchComplete shouldBe true
    edits(fx) shouldBe 2
    fx.backend.assertExhausted()
  }

  it should "fail with LoginFailed when the new login fails, and never go on anonymously" in {
    val fx = TestSession.loggedIn(
      TestSession.csrf(),
      eStep(lost),
      TestSession.login().head,
      failedLogin,
      qStep(lost)
    )
    intercept[LoginFailed](fx.wiki.request(e))
    // The last login failed: no user is stored, so no further login is tried (R19), and the
    // request still carries assert=user.
    intercept[ApiError](fx.wiki.request(q)).code shouldBe "assertuserfailed"
    fx.sent.last.params.get("assert") shouldBe Some("user")
    edits(fx) shouldBe 1
    fx.backend.assertExhausted()
  }

  it should "fail a second lost session in a row with the ApiError" in {
    val fx = TestSession.loggedIn(
      (Seq(TestSession.csrf(), eStep(lost)) ++ TestSession.login() ++
        Seq(TestSession.csrf("csrf-2+\\"), eStep(lost, "csrf-2+\\")))*
    )
    intercept[ApiError](fx.wiki.request(e)).code shouldBe "assertuserfailed"
    edits(fx) shouldBe 2
    fx.backend.assertExhausted()
  }

  it should "be repaired for assertbotfailed and assertnameduserfailed too" in {
    for code <- Seq("assertbotfailed", "assertnameduserfailed") do
      val fx = TestSession.loggedIn(
        (Seq(TestSession.csrf(), eStep(err(code))) ++ TestSession.login() ++
          Seq(TestSession.csrf("csrf-2+\\"), eStep(ok, "csrf-2+\\")))*
      )
      withClue(code)(fx.wiki.request(e).batchComplete shouldBe true)
      edits(fx) shouldBe 2
      fx.backend.assertExhausted()
  }

  it should "not be repaired with OAuth 2" in {
    val fx = TestSession.loggedIn(userInfoStep, TestSession.csrf(), eStep(lost))
    fx.wiki.session.login(Credentials.OAuth2("example-access-token"))
    intercept[ApiError](fx.wiki.request(e)).code shouldBe "assertuserfailed"
    edits(fx) shouldBe 1
    fx.backend.assertExhausted()
  }

  it should "repair a read as well" in {
    val fx = TestSession.loggedIn((qStep(lost) +: TestSession.login() :+ qStep(ok))*)
    fx.wiki.request(q).batchComplete shouldBe true
    fx.backend.assertExhausted()
  }

  it should "be repaired when the token fetch itself meets it, then fetch a fresh token" in {
    val fx = TestSession.loggedIn(
      (csrfLost +: TestSession.login()) ++ Seq(
        TestSession.csrf("csrf-2+\\"),
        eStep(ok, "csrf-2+\\")
      )*
    )
    fx.wiki.request(e).batchComplete shouldBe true
    edits(fx) shouldBe 1
    fx.backend.assertExhausted()
  }

  it should "be repaired when the token is asked for directly" in {
    val fx =
      TestSession.loggedIn((csrfLost +: TestSession.login() :+ TestSession.csrf("csrf-2+\\"))*)
    fx.wiki.session.token("csrf") shouldBe "csrf-2+\\"
    fx.backend.assertExhausted()
  }

  it should "not log in again after a login that failed" in {
    val backend = ScriptedBackend.sync(
      TestSession.login().head,
      failedLogin,
      csrfLost,
      qStep(lost)
    )
    val wiki = Wiki(TestWiki.config, backend)(using VirtualTime[Identity])
    intercept[LoginFailed](wiki.session.login(TestSession.credentials))
    intercept[ApiError](wiki.request(e)).code shouldBe "assertuserfailed"
    intercept[ApiError](wiki.request(q)).code shouldBe "assertuserfailed"
    logins(backend.sent) shouldBe 1
    backend.assertExhausted()
  }

  it should "repair badtoken and a lost session once each for one request" in {
    val fx = TestSession.loggedIn(
      (Seq(
        TestSession.csrf("stale+\\"),
        eStep(badtoken, "stale+\\"),
        TestSession.csrf("csrf-2+\\"),
        eStep(lost, "csrf-2+\\")
      ) ++ TestSession.login() ++ Seq(TestSession.csrf("csrf-3+\\"), eStep(badtoken, "csrf-3+\\")))*
    )
    intercept[ApiError](fx.wiki.request(e)).code shouldBe "badtoken"
    edits(fx) shouldBe 3
    fx.backend.assertExhausted()
  }

  "a write whose response is lost" should "surface the failure and not be sent again" in {
    val fx = TestSession.loggedIn(
      TestSession.csrf(),
      eStep(Reply.fail(new java.io.IOException("read timed out")))
    )
    a[SttpClientException] should be thrownBy fx.wiki.request(e)
    edits(fx) shouldBe 1
    fx.backend.assertExhausted()
  }

  it should "surface an HTTP 5xx answer and not be sent again" in {
    val fx = TestSession.loggedIn(TestSession.csrf(), eStep(Reply.status(503, "unavailable")))
    intercept[HttpError](fx.wiki.request(e)).status shouldBe 503
    edits(fx) shouldBe 1
    fx.backend.assertExhausted()
  }

  "a dry-run write" should "fetch no token and send nothing" in {
    var seen = Vector.empty[ApiRequest]
    val fx = TestSession.loggedIn(TestWiki.config.copy(dryRun = true, onDryRun = seen :+= _))()
    Pipeline.isDryRun(fx.wiki.request(e)) shouldBe true
    fx.sent shouldBe empty
    seen shouldBe Vector(e) // as given: no assert, no token
    fx.backend.assertExhausted()
  }

  "a dry-run read" should "be sent with assert" in {
    val fx = TestSession.loggedIn(TestWiki.config.copy(dryRun = true))(qStep(ok))
    fx.wiki.request(q).batchComplete shouldBe true
    fx.backend.assertExhausted()
  }

  private val botConfig = TestWiki.config.copy(assertAs = AssertAs.Bot)
  private def qBot(reply: Reply): Step =
    Step.api("action" -> "query", "list" -> "allpages", "assert" -> "bot")(reply)

  "a re-login that does not cure the assertion" should "be remembered, so that later failures surface without a login" in {
    val fx = TestSession.loggedIn(botConfig)(
      (qBot(err("assertbotfailed")) +: TestSession.login()) ++
        Seq.fill(3)(qBot(err("assertbotfailed")))*
    )
    for _ <- 1 to 3 do intercept[ApiError](fx.wiki.request(q)).code shouldBe "assertbotfailed"
    logins(fx.sent) shouldBe 1
    fx.backend.assertExhausted()
  }

  it should "be forgotten by an explicit login" in {
    val fx = TestSession.loggedIn(botConfig)(
      (qBot(err("assertbotfailed")) +: TestSession.login()) ++
        (qBot(err("assertbotfailed")) +: TestSession.login()) ++
        (qBot(err("assertbotfailed")) +: TestSession.login()) :+ qBot(ok)*
    )
    intercept[ApiError](fx.wiki.request(q)).code shouldBe "assertbotfailed"
    fx.wiki.session.login(TestSession.credentials) shouldBe TestSession.user
    fx.wiki.request(q).batchComplete shouldBe true
    logins(fx.sent) shouldBe 3
    fx.backend.assertExhausted()
  }

  "a request with an assert of its own" should "not be repaired by a login, nor be remembered" in {
    val own = q.param("assert", Single("user"))
    val fx = TestSession.loggedIn((qStep(lost) +: qStep(lost) +: TestSession.login()) :+ qStep(ok)*)
    intercept[ApiError](fx.wiki.request(own)).code shouldBe "assertuserfailed"
    logins(fx.sent) shouldBe 0
    fx.wiki.request(q).batchComplete shouldBe true
    logins(fx.sent) shouldBe 1
    fx.backend.assertExhausted()
  }

  "the repair notice" should "name the action, the code and the repair, and no value" in {
    SessionCore.repairNotice("edit", "badtoken", "sending it again with a new csrf token") shouldBe
      "edit: refused with badtoken; sending it again with a new csrf token"
  }

  // Concurrent cases, on Future with held answers.

  private def await[A](f: Future[A]): A = Await.result(f, 5.seconds)

  /** A `Future` wiki on `config` over `backend`, with virtual time and a count of the callers
    * waiting for a permit.
    */
  private def counted(backend: Backend[Future], config: WikiConfig = TestWiki.config)(using
      ExecutionContext
  ): (Wiki[Future], PipelineTesting.CountingLimiters[Future]) =
    val runtime = PipelineTesting.CountingLimiters(VirtualTime[Future])
    (Wiki(config, backend)(using runtime), runtime)

  "two concurrent writers" should "share one token fetch" in {
    given ExecutionContext = ExecutionContext.global
    val scripted = ScriptedBackend.future(
      (TestSession.login() ++ Seq(TestSession.csrf(), eStep(ok), eStep(ok)))*
    )
    val held = PipelineTesting.Held(scripted)
    val tokenSent = TestSession.login().size + 1
    val token = held.hold(tokenSent)
    val (wiki, runtime) = counted(held)
    await(wiki.session.login(TestSession.credentials))
    val writes = Seq(wiki.request(e), wiki.request(e))
    while held.nextSend() != tokenSent do ()
    // The second writer waits for the wallet's permit while the first one's fetch is in flight.
    runtime.awaitWaiting(1)
    token.success(())
    await(Future.sequence(writes)).map(_.batchComplete) shouldBe Seq(true, true)
    csrfFetches(scripted.sent) shouldBe 1
    scripted.assertExhausted()
  }

  /** Sends the edits to `edits` and every other request to `others`, so that each script has an
    * order of its own while the edits and the token requests interleave.
    */
  private final class Routed(edits: Backend[Future], others: Backend[Future])
      extends Backend[Future]:
    val monad: MonadError[Future] = others.monad
    def send[T](request: GenericRequest[T, Any & Effect[Future]]): Future[Response[T]] =
      val edit = request.body match
        case StringBody(body, _, _) => body.split('&').contains("action=edit")
        case _                      => false
      if edit then edits.send(request) else others.send(request)
    def close(): Future[Unit] = Future.unit

  "ten concurrent writers that meet badtoken with the same token" should "cause one new token request" in {
    given ExecutionContext = ExecutionContext.global
    val n = 10
    val editScript = ScriptedBackend.future(
      (Seq.fill(n)(eStep(badtoken, "stale+\\")) ++ Seq.fill(n)(eStep(ok, "csrf-2+\\")))*
    )
    val otherScript = ScriptedBackend.future(
      (TestSession.login() ++ Seq(TestSession.csrf("stale+\\"), TestSession.csrf("csrf-2+\\")))*
    )
    val editsHeld = PipelineTesting.Held(editScript)
    val firstAnswer = editsHeld.hold(1)
    val (wiki, runtime) =
      counted(Routed(editsHeld, otherScript), TestWiki.config.copy(maxConcurrent = 3))
    await(wiki.session.login(TestSession.credentials))
    await(wiki.session.token("csrf")) shouldBe "stale+\\"
    val writes = Seq.fill(n)(wiki.request(e))
    editsHeld.nextSend() shouldBe 1
    // The other nine have taken the stale token and queue for the write permit; only then is the
    // first write refused.
    runtime.awaitWaiting(n - 1)
    firstAnswer.success(())
    await(Future.sequence(writes)).map(_.batchComplete) shouldBe Seq.fill(n)(true)
    csrfFetches(otherScript.sent) shouldBe 2
    edits(editScript.sent) shouldBe 2 * n
    editScript.assertExhausted()
    otherScript.assertExhausted()
  }

  "writers that share a token fetch failing its assertion" should "cause one new login" in {
    given ExecutionContext = ExecutionContext.global
    val n = 3
    val scripted = ScriptedBackend.future(
      (TestSession.login() ++ (csrfLost +: TestSession.login()) ++
        (TestSession.csrf("csrf-2+\\") +: Seq.fill(n)(eStep(ok, "csrf-2+\\"))))*
    )
    val held = PipelineTesting.Held(scripted)
    val tokenSent = TestSession.login().size + 1
    val token = held.hold(tokenSent)
    val (wiki, runtime) = counted(held)
    await(wiki.session.login(TestSession.credentials))
    val writes = Seq.fill(n)(wiki.request(e))
    while held.nextSend() != tokenSent do ()
    runtime.awaitWaiting(n - 1)
    token.success(())
    await(Future.sequence(writes)).map(_.batchComplete) shouldBe Seq.fill(n)(true)
    logins(scripted.sent) shouldBe 2
    csrfFetches(scripted.sent) shouldBe 2
    scripted.assertExhausted()
  }

  /** Another account's bot password and the three steps of its successful login. */
  private val other: Credentials.BotPassword =
    Credentials.BotPassword("ExampleUser@ExampleBot", "another-fake-password")
  private val otherLogin: Seq[Step] = Seq(
    Step.api("action" -> "query", "meta" -> "tokens", "type" -> "login")(
      Reply.json("""{"batchcomplete":true,"query":{"tokens":{"logintoken":"login-2+\\"}}}""")
    ),
    Step.api(
      "action" -> "login",
      "lgname" -> other.user,
      "lgpassword" -> other.password,
      "lgtoken" -> "login-2+\\"
    )(Reply.json("""{"login":{"result":"Success","lguserid":2,"lgusername":"ExampleUser"}}""")),
    Step.api("action" -> "query", "meta" -> "userinfo", "uiprop" -> "groups|rights|ratelimits")(
      Reply.json(TestSession.userInfoJson(TestSession.user.copy(id = 2, name = "ExampleUser")))
    )
  )
  private val logoutStep =
    Step.api("action" -> "logout", "token" -> TestSession.CsrfToken)(Reply.json("{}"))

  /** A logged-in `Future` wiki with a cached csrf token sends `e`, whose answer `reply` is held
    * while `meanwhile` runs (scripted by `meanwhileSteps`); then the answer is released. The
    * original failure must surface and nothing more be sent.
    */
  private def boundToIdentity(reply: Reply, meanwhileSteps: Seq[Step])(
      meanwhile: Wiki[Future] => Future[?]
  )(using ExecutionContext): ApiError =
    val scripted = ScriptedBackend.future(
      (TestSession.login() ++ Seq(TestSession.csrf(), eStep(reply)) ++ meanwhileSteps)*
    )
    val held = PipelineTesting.Held(scripted)
    val writeSent = TestSession.login().size + 2
    val answer = held.hold(writeSent)
    val wiki = Wiki(TestWiki.config.copy(maxConcurrent = 2), held)(using VirtualTime[Future])
    await(wiki.session.login(TestSession.credentials))
    await(wiki.session.token("csrf")) shouldBe TestSession.CsrfToken
    val write = wiki.request(e)
    while held.nextSend() != writeSent do ()
    await(meanwhile(wiki))
    answer.success(())
    val failure = intercept[ApiError](await(write))
    scripted.sent should have size (writeSent + meanwhileSteps.size)
    scripted.assertExhausted()
    failure

  "a request refused after a concurrent logout" should "surface the badtoken, sending nothing more" in {
    given ExecutionContext = ExecutionContext.global
    boundToIdentity(badtoken, Seq(logoutStep))(_.session.logout).code shouldBe "badtoken"
  }

  it should "surface the failed assertion, sending nothing more" in {
    given ExecutionContext = ExecutionContext.global
    boundToIdentity(lost, Seq(logoutStep))(_.session.logout).code shouldBe "assertuserfailed"
  }

  "a request refused after a concurrent login as another account" should "surface the badtoken, sending nothing more" in {
    given ExecutionContext = ExecutionContext.global
    boundToIdentity(badtoken, otherLogin)(_.session.login(other)).code shouldBe "badtoken"
  }

  it should "surface the failed assertion, sending nothing more" in {
    given ExecutionContext = ExecutionContext.global
    boundToIdentity(lost, otherLogin)(_.session.login(other)).code shouldBe "assertuserfailed"
  }

  "an anonymous request refused with badtoken after a concurrent login" should "surface it, sending nothing more" in {
    given ExecutionContext = ExecutionContext.global
    val anonymousToken =
      Step.api("action" -> "query", "meta" -> "tokens", "type" -> "csrf")(
        Reply.json("""{"batchcomplete":true,"query":{"tokens":{"csrftoken":"+\\"}}}""")
      )
    val anonymousEdit = Step.api(
      "action" -> "edit",
      "title" -> "A",
      "appendtext" -> "x",
      "token" -> "+\\"
    )(badtoken)
    val scripted =
      ScriptedBackend.future((Seq(anonymousToken, anonymousEdit) ++ TestSession.login())*)
    val held = PipelineTesting.Held(scripted)
    val answer = held.hold(2)
    val wiki = Wiki(TestWiki.config.copy(maxConcurrent = 2), held)(using VirtualTime[Future])
    val write = wiki.request(e)
    while held.nextSend() != 2 do ()
    await(wiki.session.login(TestSession.credentials))
    answer.success(())
    intercept[ApiError](await(write)).code shouldBe "badtoken"
    scripted.sent should have size 5
    scripted.assertExhausted()
  }

  "several requests that meet a failed assertion for the same lost session" should "cause one new login" in {
    given ExecutionContext = ExecutionContext.global
    val n = 3
    val scripted = ScriptedBackend.future(
      (TestSession.login() ++ Seq.fill(n)(qStep(lost)) ++ TestSession.login() ++
        Seq.fill(n)(qStep(ok)))*
    )
    val held = PipelineTesting.Held(scripted)
    val first = TestSession.login().size + 1
    val gates = (first until first + n).map(held.hold)
    val wiki = Wiki(TestWiki.config.copy(maxConcurrent = n), held)(using VirtualTime[Future])
    await(wiki.session.login(TestSession.credentials))
    val reads = Seq.fill(n)(wiki.request(q))
    while held.nextSend() != first + n - 1 do ()
    gates.foreach(_.success(()))
    await(Future.sequence(reads)).map(_.batchComplete) shouldBe Seq.fill(n)(true)
    logins(scripted.sent) shouldBe 2
    scripted.assertExhausted()
  }

  "a request that fails its assertion after another caller logged in" should "be sent again without a login" in {
    given ExecutionContext = ExecutionContext.global
    val scripted = ScriptedBackend.future(
      (TestSession.login() ++ Seq(qStep(lost)) ++ TestSession.login() ++ Seq(qStep(ok)))*
    )
    val held = PipelineTesting.Held(scripted)
    val sent = TestSession.login().size + 1
    val gate = held.hold(sent)
    val wiki = Wiki(TestWiki.config.copy(maxConcurrent = 2), held)(using VirtualTime[Future])
    await(wiki.session.login(TestSession.credentials))
    val read = wiki.request(q)
    while held.nextSend() != sent do ()
    await(wiki.session.login(TestSession.credentials))
    gate.success(())
    await(read).batchComplete shouldBe true
    logins(scripted.sent) shouldBe 2
    scripted.assertExhausted()
  }

  it should "be sent again without a login when it was sent while that login ran" in {
    given ExecutionContext = ExecutionContext.global
    val again = TestSession.login()
    val scripted = ScriptedBackend.future(
      (TestSession.login() ++ Seq(again(0), qStep(lost), again(1), again(2), qStep(ok)))*
    )
    val held = PipelineTesting.Held(scripted)
    val tokenSent = TestSession.login().size + 1
    val loginGate = held.hold(tokenSent)
    val readGate = held.hold(tokenSent + 1)
    val wiki = Wiki(TestWiki.config.copy(maxConcurrent = 2), held)(using VirtualTime[Future])
    await(wiki.session.login(TestSession.credentials))
    val loggingIn = wiki.session.login(TestSession.credentials)
    while held.nextSend() != tokenSent do ()
    val read = wiki.request(q)
    while held.nextSend() != tokenSent + 1 do ()
    loginGate.success(())
    await(loggingIn) shouldBe TestSession.user
    readGate.success(())
    await(read).batchComplete shouldBe true
    logins(scripted.sent) shouldBe 2
    scripted.assertExhausted()
  }
