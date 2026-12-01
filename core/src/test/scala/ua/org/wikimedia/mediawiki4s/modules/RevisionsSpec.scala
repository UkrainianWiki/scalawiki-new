package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.{ApiError, Wiki}
import ua.org.wikimedia.mediawiki4s.api.{PagedCall, ParamValue}
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.model.Page
import ua.org.wikimedia.mediawiki4s.testkit.*

class RevisionsSpec extends AnyFlatSpec with Matchers:

  private val token = "20231027145510|1182154321"

  private def base(pairs: (String, String)*)(reply: Reply) =
    Step.api(
      Seq(
        "action" -> "query",
        "prop" -> "revisions",
        "rvprop" -> "ids|timestamp|user|userid|comment"
      ) ++ pairs*
    )(reply)

  private def contWith(value: String) = Seq("rvcontinue" -> value, "continue" -> "||")
  private val cont: Seq[(String, String)] = contWith(token)

  private def fixture(name: String) = Reply.fixture("/revisions", name)
  private def page1With(value: String) =
    Reply.json(Fixtures.load("/revisions", "page1").replace(token, value))

  private def wiki(backend: ScriptedBackend[sttp.shared.Identity]) =
    Wiki(TestWiki.config, backend)
  private def all(call: PagedCall[Page], backend: ScriptedBackend[sttp.shared.Identity]) =
    wiki(backend).pager(call).all

  "byTitles" should "emit one fragment per response and merge to one page" in {
    val backend = ScriptedBackend.sync(
      base("titles" -> "Main Page")(fixture("page1")),
      base(Seq("titles" -> "Main Page") ++ cont*)(fixture("page2"))
    )
    val fragments = all(Revisions.byTitles(Seq("Main Page")), backend)
    fragments.map(_.title) shouldBe Vector("Main Page", "Main Page")
    (fragments.head.pageid, fragments.head.ns) shouldBe (Some(15580374L), Some(0))
    val merged = Revisions.merge(fragments)
    merged should have size 1
    merged.head.revisions.map(_.revid) shouldBe List(1182154321L, 1182154000L)
    backend.assertExhausted()
  }

  it should "decode every field of a revision" in {
    val backend = ScriptedBackend.sync(base("titles" -> "Main Page")(fixture("page1")))
    val rev =
      wiki(backend).pager(Revisions.byTitles(Seq("Main Page"))).step(None).items.head.revisions.head
    (rev.revid, rev.parentid, rev.user, rev.userid) shouldBe
      (1182154321L, Some(1182154000L), "ExampleUser", 12345L)
    (rev.timestamp, rev.comment, rev.content) shouldBe
      ("2023-10-27T14:55:10Z", "Fixed a typo", Some("This is the content of the page..."))
  }

  "byPageIds" should "send pageids and merge by page id" in {
    val backend = ScriptedBackend.sync(
      base("pageids" -> "15580374")(fixture("page1")),
      base(Seq("pageids" -> "15580374") ++ cont*)(fixture("page2"))
    )
    Revisions
      .merge(all(Revisions.byPageIds(Seq(15580374L)), backend))
      .head
      .revisions should have size 2
  }

  "withContent" should "ask for content with rvslots=main" in {
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "query",
        "prop" -> "revisions",
        "rvprop" -> "ids|timestamp|user|userid|comment|content",
        "rvslots" -> "main",
        "titles" -> "A"
      )(fixture("page2"))
    )
    val pages = all(Revisions.byTitles(Seq("A"), Revisions.withContent), backend)
    pages.flatMap(_.revisions) should not be empty
    pages.flatMap(_.revisions).foreach(_.content shouldBe defined)
  }

  "metadata" should "send no rvslots and read no content" in {
    val backend =
      ScriptedBackend.sync(base("titles" -> "A")(fixture("page2_no_content")))
    val pages = all(Revisions.byTitles(Seq("A")), backend)
    pages.flatMap(_.revisions) should not be empty
    pages.flatMap(_.revisions).foreach(_.content shouldBe empty)
    backend.sent.head.params.keySet should not contain "rvslots"
  }

  "byTitles" should "send rvlimit for a single title and omit it for several" in {
    val backend = ScriptedBackend.sync(
      base("titles" -> "A", "rvlimit" -> "7")(fixture("page2_no_content")),
      base("titles" -> "A|B")(fixture("page2_no_content"))
    )
    all(Revisions.byTitles(Seq("A"), Revisions.metadata.limit(7)), backend)
    all(Revisions.byTitles(Seq("A", "B"), Revisions.metadata.limit(7)), backend)
    backend.assertExhausted()
    backend.sent.last.params.keySet should not contain "rvlimit"
  }

  "historyByTitle" should "ask for rvlimit=max unless the params set a limit" in {
    val backend = ScriptedBackend.sync(
      base("titles" -> "Main Page", "rvlimit" -> "max")(fixture("page2_no_content")),
      base("titles" -> "Main Page", "rvlimit" -> "3")(fixture("page2_no_content"))
    )
    wiki(backend).pager(Revisions.historyByTitle("Main Page")).all should have size 1
    wiki(backend)
      .pager(Revisions.historyByTitle("Main Page", Revisions.metadata.limit(3)))
      .all should have size 1
    backend.assertExhausted()
  }

  "historyByPageId" should "ask for rvlimit=max unless the params set a limit" in {
    val backend = ScriptedBackend.sync(
      base("pageids" -> "15580374", "rvlimit" -> "max")(fixture("page2_no_content"))
    )
    wiki(backend).pager(Revisions.historyByPageId(15580374L)).all should have size 1
    backend.assertExhausted()
  }

  "historyByTitle" should "stop after one request when limit 1 is reached" in {
    val backend =
      ScriptedBackend.sync(base("titles" -> "Main Page", "rvlimit" -> "1")(fixture("page1")))
    wiki(backend)
      .pager(Revisions.historyByTitle("Main Page", Revisions.metadata.limit(1)))
      .take(1)
      .map(_.revid) shouldBe Vector(1182154321L)
    backend.sent should have size 1
  }

  "historyByPageId" should "follow the continuation only until 3 revisions are held" in {
    val first = Seq("pageids" -> "15580374", "rvlimit" -> "3")
    val backend = ScriptedBackend.sync(
      base(first*)(fixture("page1")),
      base(first ++ cont*)(page1With("T2")),
      base(first ++ contWith("T2")*)(page1With("T3"))
    )
    wiki(backend)
      .pager(Revisions.historyByPageId(15580374L, Revisions.metadata.limit(3)))
      .take(3) should have size 3
    backend.assertExhausted()
  }

  "byTitles" should "follow the continuation to the end for several titles" in {
    val titles = Seq("titles" -> "Main Page|Other Page")
    val backend = ScriptedBackend.sync(
      base(titles*)(fixture("page1")),
      base(titles ++ cont*)(fixture("page2"))
    )
    val merged =
      Revisions.merge(all(Revisions.byTitles(Seq("Main Page", "Other Page")), backend))
    merged.head.revisions should have size 2
    backend.assertExhausted()
  }

  it should "keep response order and report missing and invalid pages" in {
    val backend = ScriptedBackend.sync(
      base("titles" -> "Main_Page|NoSuchPageXyz123|Bad<Title")(fixture("missing"))
    )
    val pages = all(Revisions.byTitles(Seq("Main_Page", "NoSuchPageXyz123", "Bad<Title")), backend)
    pages.map(_.title) shouldBe Vector("Main Page", "NoSuchPageXyz123", "Bad<Title")
    pages.map(_.missing) shouldBe Vector(false, true, false)
    pages.map(_.invalid) shouldBe Vector(false, false, true)
    pages(1) shouldBe Page(title = "NoSuchPageXyz123", ns = Some(0), missing = true)
    pages(2).pageid shouldBe None
    val hidden = pages.head.revisions.head
    (hidden.user, hidden.comment) shouldBe ("", "")
  }

  "byPageIds" should "return missing page ids without titles and keep them apart" in {
    val one = ScriptedBackend.sync(base("pageids" -> "999999999")(fixture("missing_pageid")))
    all(Revisions.byPageIds(Seq(999999999L)), one) shouldBe
      Vector(Page(pageid = Some(999999999L), missing = true))
    val two =
      ScriptedBackend.sync(base("pageids" -> "999999998|999999999")(fixture("missing_pageids")))
    Revisions
      .merge(all(Revisions.byPageIds(Seq(999999998L, 999999999L)), two))
      .map(_.pageid) shouldBe Vector(Some(999999998L), Some(999999999L))
  }

  "byTitles" should "decode a response without query as no pages" in {
    val backend = ScriptedBackend.sync(base("titles" -> "A")(fixture("no_query")))
    all(Revisions.byTitles(Seq("A")), backend) shouldBe empty
  }

  it should "fail inside the pager for no target and for more than 50, sending nothing" in {
    val backend = ScriptedBackend.sync()
    val w = wiki(backend)
    val none = w.pager(Revisions.byTitles(Nil))
    an[IllegalArgumentException] should be thrownBy none.all
    an[IllegalArgumentException] should be thrownBy
      w.pager(Revisions.byTitles((1 to 51).map(_.toString))).all
    an[IllegalArgumentException] should be thrownBy w.pager(Revisions.byPageIds(1L to 51L)).all
    backend.sent shouldBe empty
  }

  it should "fail with ApiError(invalidparammix)" in {
    val backend =
      ScriptedBackend.sync(base("titles" -> "A|B")(Reply.fixture("/errors", "invalidparammix")))
    val error = intercept[ApiError](all(Revisions.byTitles(Seq("A", "B")), backend))
    error.code shouldBe "invalidparammix"
    error.info should include("rvlimit")
  }

  "Revisions.merge" should "key by page id, else by title, in first-seen order" in {
    val merged = Revisions.merge(
      Vector(Page(title = "B"), Page(pageid = Some(1L), title = "A"), Page(title = "B"))
    )
    merged.map(_.title) shouldBe Vector("B", "A")
  }

  "RevisionsParams" should "yield prefixed wire names" in {
    Revisions.withContent.limit(5).toParams shouldBe Vector(
      "rvprop" -> Multi(Revisions.MetadataProps :+ "content"),
      "rvslots" -> Multi(Seq("main")),
      "rvlimit" -> Single("5")
    )
    Revisions.metadata.toParams shouldBe Vector("rvprop" -> Multi(Revisions.MetadataProps))
  }
