package ua.org.wikimedia.mediawiki4s.action

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.testing.SyncBackendStub
import ua.org.wikimedia.mediawiki4s.{TestFixtures, LegacyWiki}
import ua.org.wikimedia.mediawiki4s.model.Page

class RevisionsSpec extends AnyFlatSpec with Matchers {

  private def loadFixture(name: String): String =
    TestFixtures.loadFixture("/revisions", name)

  private val page1Json = loadFixture("page1")
  private val page2Json = loadFixture("page2")
  private val page1NoContentJson = loadFixture("page1_no_content")
  private val page2NoContentJson = loadFixture("page2_no_content")

  "revisionsByTitle" should "auto-paginate and collect revisions" in {
    val stub = SyncBackendStub
      .whenRequestMatches(_.uri.params.get("rvcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(_.uri.params.get("rvcontinue").contains("20231027145510|1182154321"))
      .thenRespondAdjust(page2Json)

    val wiki = LegacyWiki("test.wikipedia.org", stub)
    val pages = wiki.revisionsByTitle(Seq("Main Page"))

    pages should have size 1
    val page = pages.head
    page.title shouldBe "Main Page"
    page.revisions should have size 2
    page.revisions.map(_.revid) shouldBe List(1182154321L, 1182154000L)
  }

  "revisionsByPageId" should "auto-paginate and collect revisions" in {
    val stub = SyncBackendStub
      .whenRequestMatches(_.uri.params.get("rvcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(_.uri.params.get("rvcontinue").contains("20231027145510|1182154321"))
      .thenRespondAdjust(page2Json)

    val wiki = LegacyWiki("test.wikipedia.org", stub)
    val pages = wiki.revisionsByPageId(Seq(15580374L))

    pages should have size 1
    val page = pages.head
    page.pageid shouldBe Some(15580374L)
    page.revisions should have size 2
    page.revisions.map(_.revid) shouldBe List(1182154321L, 1182154000L)
  }

  "revisionsByTitle" should "omit content from rvprop by default" in {
    val stub = SyncBackendStub
      .whenRequestMatches(req =>
        req.uri.params.get("rvprop").exists(!_.contains("content")) &&
          req.uri.params.get("rvcontinue").isEmpty
      )
      .thenRespondAdjust(page1NoContentJson)
      .whenRequestMatches(req =>
        req.uri.params.get("rvprop").exists(!_.contains("content")) &&
          req.uri.params.get("rvcontinue").contains("20231027145510|1182154321")
      )
      .thenRespondAdjust(page2NoContentJson)

    val wiki = LegacyWiki("test.wikipedia.org", stub)
    val pages = wiki.revisionsByTitle(Seq("Main Page"))
    pages should have size 1
    pages.head.revisions should have size 2
    pages.head.revisions.forall(_.content.isEmpty) shouldBe true
  }

  "revisionsByTitle" should "include content in rvprop when fetchContent = true" in {
    val stub = SyncBackendStub
      .whenRequestMatches(req =>
        req.uri.params.get("rvprop").exists(_.contains("content")) &&
          req.uri.params.get("rvcontinue").isEmpty
      )
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(req =>
        req.uri.params.get("rvprop").exists(_.contains("content")) &&
          req.uri.params.get("rvcontinue").contains("20231027145510|1182154321")
      )
      .thenRespondAdjust(page2Json)

    val wiki = LegacyWiki("test.wikipedia.org", stub)
    val pages = wiki.revisionsByTitle(Seq("Main Page"), fetchContent = true)
    pages should have size 1
    pages.head.revisions should have size 2
    pages.head.revisions.forall(_.content.isDefined) shouldBe true
  }

  "revisionsByPageId" should "omit content from rvprop by default" in {
    val stub = SyncBackendStub
      .whenRequestMatches(req =>
        req.uri.params.get("rvprop").exists(!_.contains("content")) &&
          req.uri.params.get("rvcontinue").isEmpty
      )
      .thenRespondAdjust(page1NoContentJson)
      .whenRequestMatches(req =>
        req.uri.params.get("rvprop").exists(!_.contains("content")) &&
          req.uri.params.get("rvcontinue").contains("20231027145510|1182154321")
      )
      .thenRespondAdjust(page2NoContentJson)

    val wiki = LegacyWiki("test.wikipedia.org", stub)
    val pages = wiki.revisionsByPageId(Seq(15580374L))
    pages should have size 1
    pages.head.revisions should have size 2
    pages.head.revisions.forall(_.content.isEmpty) shouldBe true
  }

  "revisionsByPageId" should "include content in rvprop when fetchContent = true" in {
    val stub = SyncBackendStub
      .whenRequestMatches(req =>
        req.uri.params.get("rvprop").exists(_.contains("content")) &&
          req.uri.params.get("rvcontinue").isEmpty
      )
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(req =>
        req.uri.params.get("rvprop").exists(_.contains("content")) &&
          req.uri.params.get("rvcontinue").contains("20231027145510|1182154321")
      )
      .thenRespondAdjust(page2Json)

    val wiki = LegacyWiki("test.wikipedia.org", stub)
    val pages = wiki.revisionsByPageId(Seq(15580374L), fetchContent = true)
    pages should have size 1
    pages.head.revisions should have size 2
    pages.head.revisions.forall(_.content.isDefined) shouldBe true
  }

  "revisionsByTitle" should "stop after one request when a single title reaches limit = 1" in {
    var requests = 0
    val stub = SyncBackendStub
      .whenRequestMatches { _ => requests += 1; true }
      .thenRespondAdjust(page1Json)
    val wiki = LegacyWiki("test.wikipedia.org", stub)

    val pages = wiki.revisionsByTitle(Seq("Main Page"), limit = 1)

    requests shouldBe 1
    pages should have size 1
    pages.head.revisions.map(_.revid) shouldBe List(1182154321L)
  }

  "revisionsByPageId" should "follow rvcontinue only until a single id has limit revisions" in {
    var requests = 0
    // every response carries a `continue`, so only the limit can end the loop
    val stub = SyncBackendStub
      .whenRequestMatches { _ => requests += 1; true }
      .thenRespondAdjust(page1Json)
    val wiki = LegacyWiki("test.wikipedia.org", stub)

    val pages = wiki.revisionsByPageId(Seq(15580374L), limit = 3)

    requests shouldBe 3
    pages.head.revisions should have size 3
  }

  "revisionsByTitle" should "follow rvcontinue to the end for several titles" in {
    var requests = 0
    val stub = SyncBackendStub
      .whenRequestMatches { req =>
        requests += 1
        req.uri.params.get("rvcontinue").isEmpty
      }
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(_.uri.params.get("rvcontinue").contains("20231027145510|1182154321"))
      .thenRespondAdjust(page2Json)
    val wiki = LegacyWiki("test.wikipedia.org", stub)

    val pages = wiki.revisionsByTitle(Seq("Main Page", "Other Page"), limit = 1)

    requests shouldBe 2
    pages.head.revisions should have size 2
  }

  "revisionsByTitle" should "keep response order and include missing and invalid pages" in {
    val stub = SyncBackendStub.whenAnyRequest.thenRespondAdjust(loadFixture("missing"))
    val wiki = LegacyWiki("test.wikipedia.org", stub)
    val pages = wiki.revisionsByTitle(Seq("Main_Page", "NoSuchPageXyz123", "Bad<Title"))
    pages.map(_.title) shouldBe List("Main Page", "NoSuchPageXyz123", "Bad<Title")
    pages.map(_.missing) shouldBe List(false, true, false)
    pages.map(_.invalid) shouldBe List(false, false, true)
  }

  "revisionsByPageId" should "return a missing page id without a title" in {
    val stub = SyncBackendStub.whenAnyRequest.thenRespondAdjust(loadFixture("missing_pageid"))
    val wiki = LegacyWiki("test.wikipedia.org", stub)

    wiki.revisionsByPageId(Seq(999999999L)) shouldBe
      List(Page(pageid = Some(999999999L), missing = true))
  }

  "revisionsByPageId" should "keep two missing page ids apart" in {
    val stub = SyncBackendStub.whenAnyRequest.thenRespondAdjust(loadFixture("missing_pageids"))
    val wiki = LegacyWiki("test.wikipedia.org", stub)

    val pages = wiki.revisionsByPageId(Seq(999999998L, 999999999L))

    pages.map(_.pageid) shouldBe List(Some(999999998L), Some(999999999L))
    pages.map(_.title) shouldBe List("", "")
    pages.forall(_.missing) shouldBe true
  }

  private def capturedParams(call: LegacyWiki[sttp.shared.Identity] => Any): Map[String, String] = {
    var seen = Map.empty[String, String]
    val stub = SyncBackendStub
      .whenRequestMatches { req =>
        seen = req.uri.params.toMap
        true
      }
      .thenRespondAdjust(page2NoContentJson)
    call(LegacyWiki("test.wikipedia.org", stub))
    seen
  }

  "revisionsByTitle" should "send rvslots=main when fetchContent = true" in {
    val params = capturedParams(_.revisionsByTitle(Seq("A"), fetchContent = true))
    params.get("rvslots") shouldBe Some("main")
  }

  "revisionsByTitle" should "not send rvslots when fetchContent = false" in {
    val params = capturedParams(_.revisionsByTitle(Seq("A")))
    params should not contain key("rvslots")
  }

  "revisionsByTitle" should "omit rvlimit for multiple titles" in {
    val params = capturedParams(_.revisionsByTitle(Seq("A", "B")))
    params should not contain key("rvlimit")
  }

  "revisionsByTitle" should "send rvlimit for a single title" in {
    val params = capturedParams(_.revisionsByTitle(Seq("A"), limit = 7))
    params.get("rvlimit") shouldBe Some("7")
  }

  "revisionsByTitle" should "reject an empty target" in {
    val wiki = LegacyWiki(
      "test.wikipedia.org",
      SyncBackendStub.whenAnyRequest.thenRespondAdjust(page2NoContentJson)
    )
    an[IllegalArgumentException] should be thrownBy wiki.revisionsByTitle(Nil)
  }

  "revisionsByTitle" should "reject more than 50 titles" in {
    val wiki = LegacyWiki(
      "test.wikipedia.org",
      SyncBackendStub.whenAnyRequest.thenRespondAdjust(page2NoContentJson)
    )
    an[IllegalArgumentException] should be thrownBy
      wiki.revisionsByTitle((1 to 51).map(_.toString))
  }
}
