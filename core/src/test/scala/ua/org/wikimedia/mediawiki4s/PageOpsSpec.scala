package ua.org.wikimedia.mediawiki4s

import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.concurrent.{Await, ExecutionContext, Future}
import scala.concurrent.duration.*
import ua.org.wikimedia.mediawiki4s.modules.EmbeddedIn
import ua.org.wikimedia.mediawiki4s.query.PageResult.*
import ua.org.wikimedia.mediawiki4s.query.QueryTestKit
import ua.org.wikimedia.mediawiki4s.testkit.*

class PageOpsSpec extends AnyFlatSpec with Matchers:

  private given ExecutionContext = ExecutionContext.global

  private def text(titles: String)(reply: Reply): Step =
    Step.api(
      "action" -> "query",
      "prop" -> "revisions",
      "rvprop" -> "content|ids|timestamp",
      "rvslots" -> "main",
      "titles" -> titles
    )(reply)

  private def exists(titles: String)(reply: Reply): Step =
    Step.api("action" -> "query", "titles" -> titles)(reply)

  private val at = Instant.parse("2026-01-01T00:00:00Z")

  private val one =
    """{"batchcomplete":true,"query":{"pages":[{"pageid":101,"ns":0,"title":"Example","revisions":[{"revid":201,"parentid":200,"timestamp":"2026-01-01T00:00:00Z","slots":{"main":{"contentmodel":"wikitext","contentformat":"text/x-wiki","content":"Example text"}}}]}]}}"""

  private def pages(items: String*): Reply =
    Reply.json(s"""{"batchcomplete":true,"query":{"pages":[${items.mkString(",")}]}}""")

  private def gone(titles: Seq[String]): Reply =
    pages(titles.map(t => s"""{"ns":0,"title":"$t","missing":true}""")*)

  private def sync(steps: Step*) =
    val backend = ScriptedBackend.sync(steps*)
    (backend, Wiki(TestWiki.config, backend))

  private def await[A](f: Future[A]): A = Await.result(f, 10.seconds)

  "text" should "return the current revision's text" in {
    val (backend, wiki) = sync(text("Example")(Reply.json(one)))
    wiki.pages.text("Example") shouldBe Some(PageText(101L, "Example", 201L, at, "Example text"))
    backend.assertExhausted()
  }

  it should "be None for a missing page and fail for a title that is none" in {
    val (backend, wiki) = sync(
      text("NoSuchPageXyz123")(gone(Seq("NoSuchPageXyz123"))),
      text("Bad<Title")(Reply.json(QueryTestKit.pagesJson(Nil, Some("Bad<Title"))))
    )
    wiki.pages.text("NoSuchPageXyz123") shouldBe None
    val error = intercept[ApiError](wiki.pages.text("Bad<Title"))
    error.code shouldBe "invalidtitle"
    error.info should include("Bad<Title")
    backend.assertExhausted()
  }

  it should "be None for a known page without a local row" in {
    val (backend, wiki) = sync(
      text("File:Shared.jpg")(
        pages("""{"ns":6,"title":"File:Shared.jpg","missing":true,"known":true}""")
      )
    )
    wiki.pages.text("File:Shared.jpg") shouldBe None
    backend.assertExhausted()
  }

  it should "fail with invalidtitle for a special page and an interwiki title" in {
    val (backend, wiki) = sync(
      text("Special:RecentChanges")(
        pages("""{"ns":-1,"title":"Special:RecentChanges","special":true}""")
      ),
      text("w:Foo")(
        Reply.json("""{"batchcomplete":true,"query":{"interwiki":[{"title":"w:Foo","iw":"w"}]}}""")
      )
    )
    val special = intercept[ApiError](wiki.pages.text("Special:RecentChanges"))
    special.code shouldBe "invalidtitle"
    special.info should include("Special:RecentChanges")
    val interwiki = intercept[ApiError](wiki.pages.text("w:Foo"))
    interwiki.code shouldBe "invalidtitle"
    interwiki.info should include("w:Foo")
    backend.assertExhausted()
  }

  it should "fail with DecodeError when a found page has no readable text" in {
    val noContent = one.replace(""","content":"Example text"""", "")
    noContent should not include "content\""
    val (backend, wiki) = sync(text("Example")(Reply.json(noContent)))
    val error = intercept[DecodeError](wiki.pages.text("Example"))
    error.detail should include("Example")
    backend.assertExhausted()
  }

  it should "fail with DecodeError when a found page has no revision or a revision without revid" in {
    val (backend, wiki) = sync(
      text("Example")(pages("""{"pageid":101,"ns":0,"title":"Example","revisions":[]}""")),
      text("Example")(Reply.json(one.replace(""""revid":201,""", "")))
    )
    intercept[DecodeError](wiki.pages.text("Example")).detail should include("Example")
    intercept[DecodeError](wiki.pages.text("Example")).detail should include("Example")
    backend.assertExhausted()
  }

  it should "fail inside a Future" in {
    val backend = ScriptedBackend.future(
      text("Bad<Title")(Reply.json(QueryTestKit.pagesJson(Nil, Some("Bad<Title"))))
    )
    val wiki = Wiki(TestWiki.config, backend)
    val result = wiki.pages.text("Bad<Title")
    intercept[ApiError](await(result)).code shouldBe "invalidtitle"
    backend.assertExhausted()
  }

  "texts" should "batch by the multi-value limit" in {
    val titles = (1 to 51).map(i => s"T$i")
    val (backend, wiki) = sync(
      text(titles.take(50).mkString("|"))(gone(titles.take(50))),
      text("T51")(Reply.json(one))
    )
    val r = wiki.pages.texts(titles).all
    r should have size 51
    r.last.map(_.content) should matchPattern { case Found(101L, 0, "Example", "Example text", _) =>
    }
    backend.assertExhausted()
  }

  it should "turn a known page into a missing one and pass the other cases through" in {
    val (backend, wiki) = sync(
      text("File:Shared.jpg|Special:RecentChanges|Bad<Title|w:Foo")(
        Reply.json(
          """{"batchcomplete":true,"query":{"interwiki":[{"title":"w:Foo","iw":"w"}],"pages":[{"ns":6,"title":"File:Shared.jpg","missing":true,"known":true},{"ns":-1,"title":"Special:RecentChanges","special":true},{"title":"Bad<Title","invalidreason":"bad title","invalid":true}]}}"""
        )
      )
    )
    wiki.pages
      .texts(Seq("File:Shared.jpg", "Special:RecentChanges", "Bad<Title", "w:Foo"))
      .all shouldBe Vector(
      Missing(Some("File:Shared.jpg"), None),
      Special("Special:RecentChanges"),
      Invalid("Bad<Title", "bad title"),
      Interwiki("w:Foo", "w")
    )
    backend.assertExhausted()
  }

  "exists" should "answer for every input spelling" in {
    val (backend, wiki) = sync(
      exists("Main_Page|Main Page|NoSuchPageXyz123|Bad<Title")(
        Reply.json(
          """{"batchcomplete":true,"query":{"normalized":[{"fromencoded":false,"from":"Main_Page","to":"Main Page"}],"pages":[{"pageid":101,"ns":0,"title":"Main Page"},{"ns":0,"title":"NoSuchPageXyz123","missing":true},{"title":"Bad<Title","invalidreason":"bad title","invalid":true}]}}"""
        )
      )
    )
    wiki.pages.exists(Seq("Main_Page", "Main Page", "NoSuchPageXyz123", "Bad<Title")) shouldBe
      Map(
        "Main_Page" -> true,
        "Main Page" -> true,
        "NoSuchPageXyz123" -> false,
        "Bad<Title" -> false
      )
    backend.assertExhausted()
  }

  it should "be empty without a request for no titles" in {
    val (backend, wiki) = sync()
    wiki.pages.exists(Nil) shouldBe empty
    backend.sent shouldBe empty
    backend.assertExhausted()
  }

  it should "answer once for a title given twice" in {
    val (backend, wiki) = sync(
      exists("Example")(pages("""{"pageid":101,"ns":0,"title":"Example"}"""))
    )
    wiki.pages.exists(Seq("Example", "Example")) shouldBe Map("Example" -> true)
    backend.assertExhausted()
  }

  it should "count a known page, but not an interwiki title or a special page" in {
    val (backend, wiki) = sync(
      exists("File:Shared.jpg|w:Foo|Special:RecentChanges")(
        Reply.json(
          """{"batchcomplete":true,"query":{"interwiki":[{"title":"w:Foo","iw":"w"}],"pages":[{"ns":6,"title":"File:Shared.jpg","missing":true,"known":true},{"ns":-1,"title":"Special:RecentChanges","special":true}]}}"""
        )
      )
    )
    wiki.pages.exists(Seq("File:Shared.jpg", "w:Foo", "Special:RecentChanges")) shouldBe
      Map("File:Shared.jpg" -> true, "w:Foo" -> false, "Special:RecentChanges" -> false)
    backend.assertExhausted()
  }

  it should "answer for the titles of every batch" in {
    val titles = (1 to 51).map(i => s"T$i")
    val (backend, wiki) = sync(
      exists(titles.take(50).mkString("|"))(gone(titles.take(50))),
      exists("t51")(
        Reply.json(
          """{"batchcomplete":true,"query":{"normalized":[{"fromencoded":false,"from":"t51","to":"T51"}],"pages":[{"pageid":151,"ns":0,"title":"T51"}]}}"""
        )
      )
    )
    val input = titles.take(50) :+ "t51"
    wiki.pages.exists(input) shouldBe (titles.take(50).map(_ -> false) :+ ("t51" -> true)).toMap
    backend.assertExhausted()
  }

  "revisionIds" should "list the latest revision of each generated page" in {
    val (backend, wiki) = sync(
      Step.api(
        "action" -> "query",
        "generator" -> "embeddedin",
        "geititle" -> "Template:Example",
        "geilimit" -> "max",
        "prop" -> "revisions",
        "rvprop" -> "ids|timestamp"
      )(
        pages(
          """{"pageid":101,"ns":0,"title":"Example","revisions":[{"revid":201,"parentid":200,"timestamp":"2026-01-01T00:00:00Z"}]}""",
          """{"ns":0,"title":"Gone","missing":true}"""
        )
      )
    )
    wiki.pages.revisionIds(EmbeddedIn("Template:Example")).all shouldBe
      Vector(PageRevision(101L, "Example", 201L, at))
    backend.assertExhausted()
  }
