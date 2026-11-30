package ua.org.wikimedia.scalawiki.action

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.testing.SyncBackendStub
import ua.org.wikimedia.scalawiki.{TestFixtures, Wiki}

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

    val wiki = Wiki("test.wikipedia.org", stub)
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

    val wiki = Wiki("test.wikipedia.org", stub)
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

    val wiki = Wiki("test.wikipedia.org", stub)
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

    val wiki = Wiki("test.wikipedia.org", stub)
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

    val wiki = Wiki("test.wikipedia.org", stub)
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

    val wiki = Wiki("test.wikipedia.org", stub)
    val pages = wiki.revisionsByPageId(Seq(15580374L), fetchContent = true)
    pages should have size 1
    pages.head.revisions should have size 2
    pages.head.revisions.forall(_.content.isDefined) shouldBe true
  }

  "revisionsByTitle" should "keep response order and include missing and invalid pages" in {
    val stub = SyncBackendStub.whenAnyRequest.thenRespondAdjust(loadFixture("missing"))
    val wiki = Wiki("test.wikipedia.org", stub)
    val pages = wiki.revisionsByTitle(Seq("Main_Page", "NoSuchPageXyz123", "Bad<Title"))
    pages.map(_.title) shouldBe List("Main Page", "NoSuchPageXyz123", "Bad<Title")
    pages.map(_.missing) shouldBe List(false, true, false)
    pages.map(_.invalid) shouldBe List(false, false, true)
  }

  private def capturedParams(call: Wiki[sttp.shared.Identity] => Any): Map[String, String] = {
    var seen = Map.empty[String, String]
    val stub = SyncBackendStub
      .whenRequestMatches { req =>
        seen = req.uri.params.toMap
        true
      }
      .thenRespondAdjust(page2NoContentJson)
    call(Wiki("test.wikipedia.org", stub))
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
    val wiki = Wiki(
      "test.wikipedia.org",
      SyncBackendStub.whenAnyRequest.thenRespondAdjust(page2NoContentJson)
    )
    an[IllegalArgumentException] should be thrownBy wiki.revisionsByTitle(Nil)
  }

  "revisionsByTitle" should "reject more than 50 titles" in {
    val wiki = Wiki(
      "test.wikipedia.org",
      SyncBackendStub.whenAnyRequest.thenRespondAdjust(page2NoContentJson)
    )
    an[IllegalArgumentException] should be thrownBy
      wiki.revisionsByTitle((1 to 51).map(_.toString))
  }
}
