package ua.org.wikimedia.mediawiki4s.testkit

import java.util.concurrent.ExecutionException
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.concurrent.{Await, ExecutionContext}
import scala.concurrent.duration.*
import sttp.client4.*
import sttp.shared.Identity

class ScriptedBackendSpec extends AnyFlatSpec with Matchers:

  private val endpoint = uri"https://example.org/w/api.php"
  private val a1 = uri"https://example.org/w/api.php?a=1"
  private val a2 = uri"https://example.org/w/api.php?a=2"

  private def one: ScriptedBackend[Identity] =
    ScriptedBackend.sync(Step.exact("a" -> "1")(Reply.json("{}")))

  "ScriptedBackend" should "answer a matching GET and record it" in {
    val backend = ScriptedBackend.sync(Step.exact("a" -> "1", "b" -> "x+y")(Reply.json("{}")))
    val response = basicRequest
      .get(uri"https://example.org/w/api.php?a=1&b=x%2By")
      .header("User-Agent", "ExampleBot/1.0")
      .response(asStringAlways)
      .send(backend)
    response.body shouldBe "{}"
    backend.sent should have size 1
    val sent = backend.sent.head
    (sent.method, sent.params, sent.headers("user-agent")) shouldBe
      ("GET", Map("a" -> "1", "b" -> "x+y"), "ExampleBot/1.0")
    sent.uri should include("b=x%2By")
    backend.assertExhausted()
  }

  it should "read parameters from a form body and from multipart text parts" in {
    val form = one
    basicRequest.post(endpoint).body(Seq("a" -> "1"), "utf-8").send(form)
    (form.sent.head.method, form.sent.head.params) shouldBe ("POST", Map("a" -> "1"))

    val upload = one
    basicRequest
      .post(endpoint)
      .multipartBody(
        multipart("a", "1"),
        multipart("file", Array[Byte](1, 2, 3)).fileName("Example.png").contentType("image/png")
      )
      .send(upload)
    upload.sent.head.params shouldBe Map("a" -> "1")
    upload.sent.head.files shouldBe Vector(SentFile("file", "Example.png", "image/png", 3))
  }

  it should "fail with ScriptMismatch on a different parameter map, naming the step and the key" in {
    val error = intercept[ScriptMismatch](basicRequest.get(a2).send(one))
    error.getMessage should include("step 1")
    error.getMessage should include("a")
  }

  it should "fail on a request past the end of the script and on unused steps" in {
    val backend = one
    intercept[ScriptMismatch](backend.assertExhausted())
    basicRequest.get(a1).send(backend)
    backend.remaining shouldBe 0
    intercept[ScriptMismatch](basicRequest.get(a1).send(backend))
  }

  it should "rethrow a mismatch that the caller swallowed from assertExhausted" in {
    val backend = one
    val error = intercept[ScriptMismatch](basicRequest.get(a2).send(backend))
    backend.remaining shouldBe 0
    backend.firstMismatch shouldBe Some(error)
    intercept[ScriptMismatch](backend.assertExhausted()) should be theSameInstanceAs error
    intercept[ScriptMismatch](basicRequest.get(a1).send(backend))
    backend.firstMismatch shouldBe Some(error)
    one.firstMismatch shouldBe None
  }

  it should "reply with a status and headers, and fail like a transport" in {
    val slow = ScriptedBackend.sync(
      Step.exact("a" -> "1")(Reply.status(429, "slow down", Seq("Retry-After" -> "7")))
    )
    val response = basicRequest.get(a1).response(asStringAlways).send(slow)
    response.code.code shouldBe 429
    response.header("Retry-After") shouldBe Some("7")
    response.body shouldBe "slow down"

    val down = ScriptedBackend.sync(
      Step.exact("a" -> "1")(Reply.fail(new java.net.ConnectException("refused")))
    )
    intercept[SttpClientException.ConnectException](basicRequest.get(a1).send(down))
  }

  "Step.api" should "add the three fixed parameters" in {
    Step.api("action" -> "query")(Reply.json("{}")).expected shouldBe Map(
      "action" -> "query",
      "format" -> "json",
      "formatversion" -> "2",
      "errorformat" -> "plaintext"
    )
  }

  "ScriptedBackend.future" should "fail the Future on a mismatch" in {
    given ExecutionContext = ExecutionContext.global
    val backend = ScriptedBackend.future(Step.exact("a" -> "1")(Reply.json("{}")))
    val result = basicRequest.get(a2).send(backend)
    // a Future boxes an Error, and ScriptMismatch is an AssertionError
    val failure = intercept[ExecutionException](Await.result(result, 5.seconds))
    failure.getCause shouldBe a[ScriptMismatch]
  }

  "VirtualTime" should "record sleeps and advance its clock without waiting" in {
    val time = VirtualTime[Identity]
    time.monotonic shouldBe Duration.Zero
    time.sleep(5.seconds)
    time.sleep(Duration.Zero)
    time.sleep(10.seconds)
    time.slept shouldBe Vector(5.seconds, 10.seconds)
    time.monotonic shouldBe 15.seconds
  }

  "TestWiki.config" should "be neutral and send no maxlag" in {
    TestWiki.config.endpoint.toString shouldBe "https://example.org/w/api.php"
    (TestWiki.config.maxLag, TestWiki.config.userAgent.hasContact) shouldBe (None, true)
  }
