package ua.org.wikimedia.mediawiki4s.api

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.collection.mutable.ListBuffer
import scala.concurrent.{Await, ExecutionContext, Future}
import scala.concurrent.duration.*
import sttp.capabilities.Effect
import sttp.client4.{Backend, GenericRequest, Response, SttpClientException}
import sttp.monad.MonadError
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.*
import ua.org.wikimedia.mediawiki4s.api.ParamValue.*
import ua.org.wikimedia.mediawiki4s.testkit.*

class PipelineSpec extends AnyFlatSpec with Matchers:

  private def fixture(steps: Step*)(
      config: WikiConfig = TestWiki.config
  ): (Pipeline[Identity], ScriptedBackend[Identity], VirtualTime[Identity]) =
    val backend = ScriptedBackend.sync(steps*)
    val time = VirtualTime[Identity]
    (new Pipeline(config, backend, time), backend, time)

  private val q = ApiRequest("query", "list" -> Single("allpages"))
  private val ok = Reply.json("""{"batchcomplete":true}""")
  private def qStep(reply: Reply): Step = Step.api("action" -> "query", "list" -> "allpages")(reply)
  private def fx(directory: String, name: String) = TestFixtures.loadFixture(directory, name)

  /** Records the permits of each limiter built and every permit taken; `events` records each
    * permit's enter and exit and each sleep, in order.
    */
  private final class CountingRuntime(underlying: ApiRuntime[Identity])
      extends ApiRuntime[Identity]:
    val limiterPermits: ListBuffer[Int] = ListBuffer.empty
    var permitsTaken: Int = 0
    val events: ListBuffer[String] = ListBuffer.empty
    def sleep(duration: FiniteDuration): Identity[Unit] =
      events += "sleep"
      underlying.sleep(duration)
    def monotonic: Identity[FiniteDuration] = underlying.monotonic
    def unsafeCell[A](initial: A): Cell[Identity, A] = underlying.unsafeCell(initial)
    def unsafeLimiter(permits: Int): Limiter[Identity] =
      limiterPermits += permits
      val limiter = underlying.unsafeLimiter(permits)
      new Limiter[Identity]:
        def withPermit[A](fa: => Identity[A]): Identity[A] =
          permitsTaken += 1
          limiter.withPermit {
            events += "enter"
            val result = fa
            events += "exit"
            result
          }
    def loop[S, B](initial: S)(step: S => Identity[Either[S, B]]): Identity[B] =
      underlying.loop(initial)(step)

  "run" should "send a read as GET with the User-Agent and the fixed parameters" in {
    val (pipeline, backend, _) =
      fixture(Step.api("action" -> "paraminfo", "modules" -> "query+categorymembers")(ok))()
    pipeline.run(ApiRequest("paraminfo", "modules" -> Multi(Seq("query+categorymembers"))))
    val sent = backend.sent.head
    sent.method shouldBe "GET"
    sent.headers("user-agent") shouldBe TestWiki.userAgent.value
    sent.uri should include("modules=query%2Bcategorymembers")
    backend.assertExhausted()
  }

  it should "send maxlag when configured, and never for paraminfo" in {
    val (pipeline, backend, _) = fixture(
      Step.exact(
        "action" -> "query",
        "list" -> "allpages",
        "format" -> "json",
        "formatversion" -> "2",
        "errorformat" -> "plaintext",
        "maxlag" -> "5"
      )(ok),
      Step.api("action" -> "paraminfo")(ok)
    )(TestWiki.config.copy(maxLag = Some(5)))
    pipeline.run(q)
    pipeline.run(ApiRequest("paraminfo"))
    backend.assertExhausted()
  }

  it should "POST a non-write with the promise header and a write without it" in {
    val (pipeline, backend, _) =
      fixture(Step.api("action" -> "parse")(ok), Step.api("action" -> "purge")(ok))()
    pipeline.run(ApiRequest("parse", post = true))
    pipeline.run(ApiRequest("purge", write = true))
    backend.sent.map(_.method) shouldBe Vector("POST", "POST")
    backend.sent(0).headers.get("promise-non-write-api-action") shouldBe Some("true")
    backend.sent(1).headers.get("promise-non-write-api-action") shouldBe None
    backend.sent(1).headers("user-agent") shouldBe TestWiki.userAgent.value
  }

  it should "POST a query longer than 2000 bytes and send files as multipart" in {
    val titles = (1 to 60).map(i => s"Title number $i with a long name")
    val (long, longBackend, _) =
      fixture(Step.api("action" -> "query", "titles" -> titles.mkString("|"))(ok))()
    long.run(ApiRequest("query", "titles" -> Multi(titles)))
    longBackend.sent.head.method shouldBe "POST"
    longBackend.sent.head.params("titles").split('|') should have size 60

    val bytes = Array[Byte](1, 2, 3, 4)
    val (upload, uploadBackend, _) =
      fixture(Step.api("action" -> "upload", "filename" -> "Example.png")(ok))()
    upload.run(
      ApiRequest(
        "upload",
        Vector("filename" -> Single("Example.png")),
        files = Vector(FilePart("file", "Example.png", "image/png", bytes))
      )
    )
    val sent = uploadBackend.sent.head
    sent.method shouldBe "POST"
    sent.files shouldBe Vector(SentFile("file", "Example.png", "image/png", bytes.length))
    sent.params("filename") shouldBe "Example.png"
  }

  it should "wait for Retry-After on a 429 and then succeed" in {
    val (pipeline, _, time) =
      fixture(qStep(Reply.status(429, "", Seq("Retry-After" -> "7"))), qStep(ok))()
    pipeline.run(q).batchComplete shouldBe true
    time.slept shouldBe Vector(7.seconds)
  }

  it should "back off 5 s doubling to 120 s on a 429 without Retry-After, then give up" in {
    val (pipeline, backend, time) = fixture(Vector.fill(10)(qStep(Reply.status(429)))*)()
    val e = intercept[RetriesExhausted](pipeline.run(q))
    (e.attempts, e.last) shouldBe (10, HttpError(429, None, ""))
    time.slept shouldBe Seq(5, 10, 20, 40, 80, 120, 120, 120, 120).map(_.seconds)
    backend.sent should have size 10
  }

  it should "wait at least lagFloor on maxlag" in {
    val (pipeline, _, time) = fixture(
      qStep(Reply.status(200, fx("/errors", "maxlag"), Seq("Retry-After" -> "2"))),
      qStep(ok)
    )()
    pipeline.run(q).batchComplete shouldBe true
    time.slept shouldBe Vector(5.seconds)
  }

  it should "retry a read after a 503, a transport failure and a body that is not JSON" in {
    Seq(Reply.status(503), Reply.fail(new java.io.IOException("reset")), Reply.json("<html>"))
      .foreach { first =>
        val (pipeline, backend, time) = fixture(qStep(first), qStep(ok))()
        pipeline.run(q).batchComplete shouldBe true
        time.slept shouldBe Vector(5.seconds)
        backend.assertExhausted()
      }
  }

  it should "fail at once on any other API error" in {
    val (pipeline, backend, time) = fixture(qStep(Reply.fixture("/errors", "several")))()
    intercept[ApiError](pipeline.run(q)).code shouldBe "badvalue"
    (backend.sent.size, time.slept) shouldBe (1, Vector.empty)
  }

  it should "not resend a write after a read failure, but retry one the server refused" in {
    val purge = ApiRequest("purge", write = true)
    val (broken, brokenBackend, _) =
      fixture(Step.api("action" -> "purge")(Reply.fail(new java.io.IOException("reset"))))()
    intercept[SttpClientException](broken.run(purge))
    brokenBackend.sent should have size 1

    val (refused, _, time) = fixture(
      Step.api("action" -> "purge")(
        Reply.json("""{"errors":[{"code":"ratelimited","text":"slow","module":"main"}]}""")
      ),
      Step.api("action" -> "purge")(ok)
    )()
    refused.run(purge).batchComplete shouldBe true
    time.slept shouldBe Vector(5.seconds)
  }

  it should "space writes by writeInterval and leave reads alone" in {
    val (pipeline, backend, time) = fixture(
      Step.api("action" -> "purge")(ok),
      qStep(ok),
      Step.api("action" -> "purge")(ok)
    )()
    pipeline.run(ApiRequest("purge", write = true))
    pipeline.run(q)
    pipeline.run(ApiRequest("purge", write = true))
    time.slept shouldBe Vector(10.seconds)
    backend.assertExhausted()
  }

  it should "pass warnings to onWarning and return them" in {
    val seen = ListBuffer.empty[ApiMessage]
    val (pipeline, _, _) = fixture(qStep(Reply.fixture("/warnings", "unrecognizedvalues")))(
      TestWiki.config.copy(onWarning = seen += _)
    )
    val response = pipeline.run(q)
    seen.map(_.code) shouldBe List("unrecognizedvalues")
    response.warnings shouldBe seen.toList
  }

  it should "warn once about a missing contact on a Wikimedia host" in {
    def warnings(config: WikiConfig): List[ApiMessage] =
      val seen = ListBuffer.empty[ApiMessage]
      val (pipeline, _, _) = fixture(qStep(ok), qStep(ok))(config.copy(onWarning = seen += _))
      pipeline.run(q)
      pipeline.run(q)
      seen.toList

    val wikimedia = WikiConfig.forHost("test.wikipedia.org").copy(maxLag = None)
    warnings(wikimedia.copy(userAgent = UserAgent.Default)).map(_.code) shouldBe
      List("mediawiki4s-user-agent-contact")
    warnings(wikimedia.copy(userAgent = TestWiki.userAgent)) shouldBe empty
    warnings(TestWiki.config.copy(userAgent = UserAgent.Default)) shouldBe empty
  }

  it should "run every request inside a permit of a limiter with maxConcurrent permits" in {
    val backend = ScriptedBackend.sync(qStep(ok), qStep(ok))
    val runtime = new CountingRuntime(VirtualTime[Identity])
    val pipeline = new Pipeline(TestWiki.config.copy(maxConcurrent = 3), backend, runtime)
    pipeline.run(q)
    pipeline.run(q)
    runtime.limiterPermits should contain(3)
    runtime.permitsTaken shouldBe 2
  }

  it should "fail inside Future, not when called, and retry there too" in {
    given ExecutionContext = ExecutionContext.global
    val backend = ScriptedBackend.future(qStep(Reply.status(429)), qStep(ok))
    val time = VirtualTime[Future]
    val pipeline = new Pipeline(TestWiki.config, backend, time)
    val unresolved = pipeline.run(ApiRequest("edit", token = Some("csrf")))
    intercept[IllegalArgumentException](Await.result(unresolved, 5.seconds))
    Await.result(pipeline.run(q), 5.seconds).batchComplete shouldBe true
    Await.result(time.slept, 5.seconds) shouldBe Vector(5.seconds)
    backend.assertExhausted()
  }

  it should "refuse a write on a dry-run configuration before a permit, sending nothing" in {
    val backend = ScriptedBackend.sync(qStep(ok))
    val time = VirtualTime[Identity]
    val runtime = new CountingRuntime(time)
    val pipeline = new Pipeline(TestWiki.config.copy(dryRun = true), backend, runtime)
    val e = intercept[IllegalStateException](pipeline.run(ApiRequest("purge", write = true)))
    e.getMessage should include("not sent")
    (backend.sent, time.slept, runtime.permitsTaken) shouldBe (Vector.empty, Vector.empty, 0)
    pipeline.run(q).batchComplete shouldBe true
    backend.assertExhausted()
  }

  it should "fail a dry-run write inside Future, not when called" in {
    given ExecutionContext = ExecutionContext.global
    val backend = ScriptedBackend.future()
    val pipeline = new Pipeline(TestWiki.config.copy(dryRun = true), backend, VirtualTime[Future])
    val result = pipeline.run(ApiRequest("purge", write = true))
    intercept[IllegalStateException](Await.result(result, 5.seconds))
    backend.sent shouldBe empty
  }

  it should "send and wait for a retry inside the permit" in {
    val scripted = ScriptedBackend.sync(qStep(Reply.status(429)), qStep(ok))
    val runtime = new CountingRuntime(VirtualTime[Identity])
    val backend = new Backend[Identity]:
      val monad: MonadError[Identity] = scripted.monad
      def send[T](request: GenericRequest[T, Any & Effect[Identity]]): Response[T] =
        runtime.events += "send"
        scripted.send(request)
      def close(): Unit = ()
    new Pipeline(TestWiki.config, backend, runtime).run(q).batchComplete shouldBe true
    runtime.events.toList shouldBe List("enter", "send", "sleep", "send", "exit")
  }

  it should "wait only for the remainder of writeInterval since the previous write" in {
    val (pipeline, backend, time) = fixture(
      Step.api("action" -> "purge")(ok),
      qStep(Reply.status(429, "", Seq("Retry-After" -> "7"))),
      qStep(ok),
      Step.api("action" -> "purge")(ok),
      Step.api("action" -> "purge")(ok)
    )()
    val purge = ApiRequest("purge", write = true)
    pipeline.run(purge)
    pipeline.run(q)
    pipeline.run(purge)
    pipeline.run(purge)
    time.slept shouldBe Vector(7.seconds, 3.seconds, 10.seconds)
    backend.assertExhausted()
  }

  it should "fail a write answered with a body that is not JSON at once" in {
    val (pipeline, backend, time) = fixture(Step.api("action" -> "purge")(Reply.json("<html>")))()
    intercept[DecodeError](pipeline.run(ApiRequest("purge", write = true)))
    (backend.sent.size, time.slept) shouldBe (1, Vector.empty)
  }

  it should "send a single title with a pipe as one U+001F value, by GET and by form POST" in {
    val request = ua.org.wikimedia.mediawiki4s.modules.Revisions
      .history("A|B", ua.org.wikimedia.mediawiki4s.modules.Revisions.ids)
      .request
    val step = Step.api(
      "action" -> "query",
      "prop" -> "revisions",
      "rvprop" -> "ids",
      "rvlimit" -> "max",
      "titles" -> "\u001fA|B"
    )(ok)
    val (pipeline, backend, _) = fixture(step, step)()
    pipeline.run(request)
    pipeline.run(request.copy(post = true))
    backend.sent.map(_.method) shouldBe Vector("GET", "POST")
    backend.sent.map(_.params("titles")) shouldBe Vector("\u001fA|B", "\u001fA|B")
    backend.assertExhausted()
  }

  "retryDelay" should "retry only what the rules name, and never an Error such as a mismatch" in {
    val policy = RetryPolicy()
    val dbError = ApiError("internal_api_error_DBQueryError", "")
    val connect = new SttpClientException.ConnectException(
      sttp.client4.basicRequest.get(TestWiki.config.endpoint),
      new java.net.ConnectException("refused")
    )
    Pipeline.retryDelay(policy, false, dbError, None, 1) shouldBe Some(5.seconds)
    Pipeline.retryDelay(policy, true, dbError, None, 1) shouldBe None
    Pipeline.retryDelay(policy, true, HttpError(503, None, ""), None, 1) shouldBe None
    Pipeline.retryDelay(policy, true, connect, None, 2) shouldBe Some(10.seconds)
    Pipeline.retryDelay(policy, false, HttpError(429, None, ""), Some(600.seconds), 1) shouldBe
      Some(120.seconds)
    Pipeline.retryDelay(policy, false, new ScriptMismatch("x"), None, 1) shouldBe None

    val (pipeline, backend, time) = fixture(Step.api("action" -> "other")(ok))()
    intercept[ScriptMismatch](pipeline.run(q))
    (backend.sent.size, time.slept) shouldBe (1, Vector.empty)
  }

  it should "retry a write only after a genuine failure to connect, judged by the cause" in {
    val policy = RetryPolicy()
    val request = sttp.client4.basicRequest.get(TestWiki.config.endpoint)
    def connect(cause: Exception) = new SttpClientException.ConnectException(request, cause)
    Pipeline.retryDelay(
      policy,
      true,
      connect(new java.net.ProtocolException("bad")),
      None,
      1
    ) shouldBe
      None
    Pipeline.retryDelay(policy, true, connect(new java.net.ConnectException("x")), None, 1) shouldBe
      Some(5.seconds)
    Seq(
      new java.net.UnknownHostException("x"),
      new java.net.NoRouteToHostException("x"),
      new java.net.PortUnreachableException("x")
    ).foreach(cause =>
      Pipeline.retryDelay(policy, true, connect(cause), None, 1) shouldBe Some(5.seconds)
    )
    val connectTimeout = new SttpClientException.TimeoutException(
      request,
      new java.net.http.HttpConnectTimeoutException("x")
    )
    Pipeline.retryDelay(policy, true, connectTimeout, None, 1) shouldBe Some(5.seconds)
    val readTimeout =
      new SttpClientException.TimeoutException(request, new java.net.http.HttpTimeoutException("x"))
    Pipeline.retryDelay(policy, true, readTimeout, None, 1) shouldBe None
  }

  it should "not retry a read whose request cannot be built" in {
    val policy = RetryPolicy()
    val request = sttp.client4.basicRequest.get(TestWiki.config.endpoint)
    Seq(new java.net.URISyntaxException("x", "bad"), new java.net.MalformedURLException("x"))
      .foreach { cause =>
        val e = new SttpClientException.ConnectException(request, cause)
        Pipeline.retryDelay(policy, false, e, None, 1) shouldBe None
      }
  }

  "retryNotice" should "name the action, the reason, the wait and the attempt, and no value" in {
    val secret = "Secret_Title_42"
    val request = sttp.client4.basicRequest.get(
      sttp.model.Uri.unsafeParse(s"https://example.org/w/api.php?titles=$secret&token=$secret")
    )
    val connect =
      new SttpClientException.ConnectException(request, new java.net.ConnectException(secret))
    val http = Pipeline.retryNotice("query", HttpError(429, None, secret), 5.seconds, 1, 10)
    val api =
      Pipeline.retryNotice(
        "edit",
        ApiError("ratelimited", s"slow down $secret"),
        120.seconds,
        7,
        10
      )
    val transport = Pipeline.retryNotice("query", connect, 10.seconds, 2, 10)
    http should (include("query") and include("429") and include("5 s") and include("1 of 10"))
    api should (include("edit") and include("ratelimited") and include("120 s") and include(
      "7 of 10"
    ))
    transport should (include("ConnectException") and include("10 s") and include("2 of 10"))
    Seq(http, api, transport).foreach(_ should not include secret)
  }

  "run" should "fail a write at once on a 503" in {
    val (pipeline, backend, time) = fixture(Step.api("action" -> "purge")(Reply.status(503)))()
    intercept[HttpError](pipeline.run(ApiRequest("purge", write = true))).status shouldBe 503
    (backend.sent.size, time.slept) shouldBe (1, Vector.empty)
  }

  it should "resend a write after a failure to connect" in {
    val refused = new SttpClientException.ConnectException(
      sttp.client4.basicRequest.get(TestWiki.config.endpoint),
      new java.net.ConnectException("refused")
    )
    val (pipeline, backend, time) = fixture(
      Step.api("action" -> "purge")(Reply.fail(refused)),
      Step.api("action" -> "purge")(ok)
    )()
    pipeline.run(ApiRequest("purge", write = true)).batchComplete shouldBe true
    backend.sent should have size 2
    time.slept shouldBe Vector(5.seconds)
  }
