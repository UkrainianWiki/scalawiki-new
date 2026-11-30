package ua.org.wikimedia.mediawiki4s.pekko

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.concurrent.Future
import scala.concurrent.duration.*
import ua.org.wikimedia.mediawiki4s.{ApiError, PekkoTestHelpers, Wiki}
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, Pager}
import ua.org.wikimedia.mediawiki4s.modules.{CategoryMembers, Revisions}
import ua.org.wikimedia.mediawiki4s.pekko.syntax.*
import ua.org.wikimedia.mediawiki4s.testkit.*

class PekkoSyntaxSpec extends AnyFlatSpec with Matchers with PekkoTestHelpers:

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

  private def adapt[A](pager: Pager[Future, A]): List[A] = runSource(pager.source)

  "the adapter" should "emit every item across the continuation in order" in {
    val backend = ScriptedBackend(monad)(first(page("page1")), second(page("page2")))
    val wiki = Wiki(TestWiki.config, backend)
    adapt(wiki.pager(CategoryMembers("Category:Test"))).map(_.title) shouldBe
      List("Article One", "Article Two", "Article Three", "Category:Subcategory")
    backend.assertExhausted()

    // the next request only once the previous batch is consumed
    val again = ScriptedBackend(monad)(first(page("page1")), second(page("page2")))
    val source = Wiki(TestWiki.config, again)
      .pager(CategoryMembers("Category:Test"))
      .source
      .map(member => (member.title, again.sent.size))
    runSource(source) shouldBe List(
      ("Article One", 1),
      ("Article Two", 1),
      ("Article Three", 2),
      ("Category:Subcategory", 2)
    )
  }

  it should "not request a page that is not consumed" in {
    val backend = ScriptedBackend(monad)(first(page("page1")))
    val wiki = Wiki(TestWiki.config, backend)
    val source = wiki.pager(CategoryMembers("Category:Test")).source.take(2)
    backend.sent shouldBe empty
    runSource(source).map(_.title) shouldBe List("Article One", "Article Two")
    backend.sent should have size 1
  }

  it should "fail the stream, not its construction, when the request cannot be built" in {
    val backend = ScriptedBackend(monad)()
    val source = Wiki(TestWiki.config, backend).pager(Revisions.byTitles(Nil)).source
    an[IllegalArgumentException] should be thrownBy runSource(source)
    backend.sent shouldBe empty
  }

  it should "surface an API error as the stream's failure" in {
    val backend = ScriptedBackend(monad)(first(Reply.fixture("/errors", "invalidcategory")))
    val wiki = Wiki(TestWiki.config, backend)
    val error = intercept[ApiError](adapt(wiki.pager(CategoryMembers("Category:Test"))))
    error.code shouldBe "invalidcategory"
  }

  "Wiki" should "retry inside the effect with the module's runtime" in {
    val time = VirtualTime[Future]
    val backend = ScriptedBackend(monad)(
      Step.api("action" -> "query")(Reply.status(429)),
      Step.api("action" -> "query")(Reply.json("{}"))
    )
    val wiki = Wiki(TestWiki.config, backend)(using time)
    run(wiki.request(ApiRequest("query"))).body shouldBe ujson.Obj()
    run(time.slept) shouldBe Vector(5.seconds)
  }
