package ua.org.wikimedia.mediawiki4s

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.concurrent.{Await, ExecutionContext}
import scala.concurrent.duration.*
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.testkit.*

class WikiSpec extends AnyFlatSpec with Matchers:

  private given ExecutionContext = ExecutionContext.global

  private val bad =
    PagedCall[Int](throw new IllegalArgumentException("no targets"))(_ => Vector.empty)

  "request" should "reach any module and return the raw response" in {
    val backend = ScriptedBackend.sync(
      Step.api("action" -> "query", "meta" -> "siteinfo")(
        Reply.json(
          """{"batchcomplete":true,"query":{"general":{"sitename":"Example"}}}"""
        )
      )
    )
    val wiki = Wiki(TestWiki.config, backend)
    wiki
      .request(ApiRequest("query", "meta" -> Single("siteinfo")))
      .body("query")("general")("sitename")
      .str shouldBe "Example"
  }

  "call" should "decode the response and wrap a decoder failure in DecodeError" in {
    val step = Step.api("action" -> "query")(Reply.json("""{"batchcomplete":true}"""))
    val wiki = Wiki(TestWiki.config, ScriptedBackend.sync(step, step))
    wiki.call(ApiCall(ApiRequest("query"))(_.batchComplete)) shouldBe true
    a[DecodeError] should be thrownBy
      wiki.call(ApiCall(ApiRequest("query"))(_.body("absent").str))
  }

  it should "describe a decoder failure without a message by the exception" in {
    val step = Step.api("action" -> "query")(Reply.json("""{"batchcomplete":true}"""))
    val wiki = Wiki(TestWiki.config, ScriptedBackend.sync(step))
    val error = intercept[DecodeError](
      wiki.call(ApiCall(ApiRequest("query"))(_ => throw new RuntimeException()))
    )
    error.detail should not be "null"
    error.detail should include("RuntimeException")
  }

  "pager(request)" should "feed every continue key back and yield one response per step" in {
    val params = Seq(
      "action" -> "query",
      "list" -> "categorymembers",
      "cmtitle" -> "Category:Example"
    )
    val backend = ScriptedBackend.sync(
      Step.api(params*)(Reply.fixture("/categorymembers", "page1")),
      Step.api(params ++ Seq("cmcontinue" -> "page|TOKEN123|456", "continue" -> "||")*)(
        Reply.fixture("/categorymembers", "page2")
      )
    )
    val wiki = Wiki(TestWiki.config, backend)
    val request = ApiRequest(
      "query",
      "list" -> Single("categorymembers"),
      "cmtitle" -> Single("Category:Example")
    )
    wiki.pager(request).all.map(_.batchComplete) shouldBe Vector(false, true)
    backend.assertExhausted()
  }

  "pager(call)" should "not read the request until a step runs" in {
    val backend = ScriptedBackend.sync()
    val wiki = Wiki(TestWiki.config, backend)
    val p = wiki.pager(bad)
    an[IllegalArgumentException] should be thrownBy p.all
    backend.sent shouldBe empty
  }

  it should "give a failed Future for the same call on a Future backend" in {
    val wiki = Wiki(TestWiki.config, ScriptedBackend.future())
    val result = wiki.pager(bad).all
    an[IllegalArgumentException] should be thrownBy Await.result(result, 5.seconds)
  }

  "Wiki(host, backend)" should "derive the endpoint from the host" in {
    Wiki("example.org", ScriptedBackend.sync()).config.endpoint.toString shouldBe
      "https://example.org/w/api.php"
  }
