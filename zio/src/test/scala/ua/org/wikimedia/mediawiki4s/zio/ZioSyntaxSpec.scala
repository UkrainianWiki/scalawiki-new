package ua.org.wikimedia.mediawiki4s.zio

import _root_.zio.{Task, ZIO}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.concurrent.duration.*
import ua.org.wikimedia.mediawiki4s.{ApiError, Wiki, ZioEffectTestHelpers}
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, Pager}
import ua.org.wikimedia.mediawiki4s.modules.{CategoryMembers, Revisions}
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.zio.syntax.{*, given}

class ZioSyntaxSpec extends AnyFlatSpec with Matchers with ZioEffectTestHelpers:

  private val firstParams = Seq(
    "action" -> "query",
    "list" -> "categorymembers",
    "cmtitle" -> "Category:Test",
    "cmlimit" -> "max"
  )
  private def first(reply: Reply) = Step.api(firstParams*)(reply)
  private def second(reply: Reply) =
    Step.api(firstParams ++ Seq("cmcontinue" -> "page|TOKEN123|456", "continue" -> "||")*)(reply)

  private def page(name: String) = Reply.fixture("/categorymembers", name)

  private def adapt[A](pager: Pager[Task, A]): List[A] = runZStream(pager.zstream)

  "the adapter" should "emit every item across the continuation in order" in {
    val backend = ScriptedBackend(monad)(first(page("page1")), second(page("page2")))
    val wiki = Wiki(TestWiki.config, backend)
    adapt(wiki.pager(CategoryMembers("Category:Test"))).map(_.title) shouldBe
      List("Article One", "Article Two", "Article Three", "Category:Subcategory")
    backend.assertExhausted()

    // one batch per chunk, and the next request only once the previous chunk is consumed
    val again = ScriptedBackend(monad)(first(page("page1")), second(page("page2")))
    val chunks = Wiki(TestWiki.config, again)
      .pager(CategoryMembers("Category:Test"))
      .zstream
      .chunks
      .mapZIO(chunk => ZIO.succeed((chunk.toList.map(_.title), again.sent.size)))
    runZStream(chunks) shouldBe List(
      (List("Article One", "Article Two"), 1),
      (List("Article Three", "Category:Subcategory"), 2)
    )
  }

  it should "not request a page that is not consumed" in {
    val backend = ScriptedBackend(monad)(first(page("page1")))
    val wiki = Wiki(TestWiki.config, backend)
    val stream = wiki.pager(CategoryMembers("Category:Test")).zstream.take(2)
    backend.sent shouldBe empty
    runZStream(stream).map(_.title) shouldBe List("Article One", "Article Two")
    backend.sent should have size 1
  }

  it should "fail the stream, not its construction, when the request cannot be built" in {
    val backend = ScriptedBackend(monad)()
    val stream = Wiki(TestWiki.config, backend).pager(Revisions.byTitles(Nil)).zstream
    // a typed failure, not a defect: `either` would not catch a defect
    runZIO(stream.runCollect.either).left.toOption.get shouldBe an[IllegalArgumentException]
    backend.sent shouldBe empty
  }

  it should "surface an API error as the stream's failure" in {
    val backend = ScriptedBackend(monad)(first(Reply.fixture("/errors", "invalidcategory")))
    val wiki = Wiki(TestWiki.config, backend)
    val error = intercept[ApiError](adapt(wiki.pager(CategoryMembers("Category:Test"))))
    error.code shouldBe "invalidcategory"
  }

  "Wiki" should "retry inside the effect with the module's runtime" in {
    val time = VirtualTime[Task]
    val backend = ScriptedBackend(monad)(
      Step.api("action" -> "query")(Reply.status(429)),
      Step.api("action" -> "query")(Reply.json("{}"))
    )
    val wiki = Wiki(TestWiki.config, backend)(using time)
    run(wiki.request(ApiRequest("query"))).body shouldBe ujson.Obj()
    run(time.slept) shouldBe Vector(5.seconds)
  }
