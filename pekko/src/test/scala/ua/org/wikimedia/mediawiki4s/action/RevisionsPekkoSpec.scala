package ua.org.wikimedia.mediawiki4s.action

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.testing.SyncBackendStub
import ua.org.wikimedia.mediawiki4s.{PekkoTestHelpers, TestFixtures, LegacyWiki}
import ua.org.wikimedia.mediawiki4s.pekko.syntax._

import org.apache.pekko.stream.scaladsl.Sink

import scala.concurrent.{Await, Future}
import scala.concurrent.duration._

class RevisionsPekkoSpec extends AnyFlatSpec with Matchers with PekkoTestHelpers {

  private def loadFixture(name: String): String =
    TestFixtures.loadFixture("/revisions", name)

  private val page1Json = loadFixture("page1")
  private val page2Json = loadFixture("page2")
  private val page1NoContentJson = loadFixture("page1_no_content")
  private val page2NoContentJson = loadFixture("page2_no_content")

  "revisionsStreamByTitle" should "stream pages and handle continuation" in {
    val stub = pekkoStub
      .whenRequestMatches(_.uri.params.get("rvcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(_.uri.params.get("rvcontinue").contains("20231027145510|1182154321"))
      .thenRespondAdjust(page2Json)

    val wiki = LegacyWiki[Future]("test.wikipedia.org", stub)
    val pages = runSource(wiki.revisionsStreamByTitle(Seq("Main Page")))

    pages should have size 2
    pages.map(_.title) shouldBe List("Main Page", "Main Page")
    pages.flatMap(_.revisions).map(_.revid) shouldBe List(1182154321L, 1182154000L)
  }

  "revisionsStreamByPageId" should "stream pages and handle continuation" in {
    val stub = pekkoStub
      .whenRequestMatches(_.uri.params.get("rvcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(_.uri.params.get("rvcontinue").contains("20231027145510|1182154321"))
      .thenRespondAdjust(page2Json)

    val wiki = LegacyWiki[Future]("test.wikipedia.org", stub)
    val pages = runSource(wiki.revisionsStreamByPageId(Seq(15580374L)))

    pages should have size 2
    pages.map(_.pageid) shouldBe List(Some(15580374L), Some(15580374L))
    pages.flatMap(_.revisions).map(_.revid) shouldBe List(1182154321L, 1182154000L)
  }

  "revisionsStreamByTitle" should "omit content from rvprop by default" in {
    val stub = pekkoStub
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

    val wiki = LegacyWiki[Future]("test.wikipedia.org", stub)
    val pages = runSource(wiki.revisionsStreamByTitle(Seq("Main Page")))
    pages.flatMap(_.revisions) should have size 2
    pages.flatMap(_.revisions).forall(_.content.isEmpty) shouldBe true
  }

  "revisionsStreamByTitle" should "include content in rvprop when fetchContent = true" in {
    val stub = pekkoStub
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

    val wiki = LegacyWiki[Future]("test.wikipedia.org", stub)
    val pages = runSource(wiki.revisionsStreamByTitle(Seq("Main Page"), fetchContent = true))
    pages.flatMap(_.revisions) should have size 2
    pages.flatMap(_.revisions).forall(_.content.isDefined) shouldBe true
  }

  "revisionsStreamByPageId" should "omit content from rvprop by default" in {
    val stub = pekkoStub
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

    val wiki = LegacyWiki[Future]("test.wikipedia.org", stub)
    val pages = runSource(wiki.revisionsStreamByPageId(Seq(15580374L)))
    pages.flatMap(_.revisions) should have size 2
    pages.flatMap(_.revisions).forall(_.content.isEmpty) shouldBe true
  }

  "revisionsStreamByPageId" should "include content in rvprop when fetchContent = true" in {
    val stub = pekkoStub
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

    val wiki = LegacyWiki[Future]("test.wikipedia.org", stub)
    val pages = runSource(wiki.revisionsStreamByPageId(Seq(15580374L), fetchContent = true))
    pages.flatMap(_.revisions) should have size 2
    pages.flatMap(_.revisions).forall(_.content.isDefined) shouldBe true
  }

  "revisionsStreamByTitle" should "emit one fragment per response for a single page" in {
    val stub = pekkoStub
      .whenRequestMatches(_.uri.params.get("rvcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(_.uri.params.get("rvcontinue").contains("20231027145510|1182154321"))
      .thenRespondAdjust(page2Json)
    val coreStub = SyncBackendStub
      .whenRequestMatches(_.uri.params.get("rvcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(_.uri.params.get("rvcontinue").contains("20231027145510|1182154321"))
      .thenRespondAdjust(page2Json)

    val wiki = LegacyWiki[Future]("test.wikipedia.org", stub)
    val pages = runSource(wiki.revisionsStreamByTitle(Seq("Main Page")))
    val merged = LegacyWiki("test.wikipedia.org", coreStub).revisionsByTitle(Seq("Main Page"))

    pages should have size 2
    pages.map(_.title).distinct shouldBe List("Main Page")
    pages.flatMap(_.revisions) shouldBe merged.head.revisions
  }

  "revisionsByTitle" should "return a failed Future, not throw, for an empty target" in {
    val wiki =
      LegacyWiki[Future](
        "test.wikipedia.org",
        pekkoStub.whenAnyRequest.thenRespondAdjust(page2Json)
      )
    val error = Await.result(wiki.revisionsByTitle(Nil).failed, 5.seconds)
    error shouldBe an[IllegalArgumentException]
  }

  "revisionsStreamByTitle" should "fail the Source for an empty target" in {
    val wiki =
      LegacyWiki[Future](
        "test.wikipedia.org",
        pekkoStub.whenAnyRequest.thenRespondAdjust(page2Json)
      )
    val error = Await.result(wiki.revisionsStreamByTitle(Nil).runWith(Sink.seq).failed, 5.seconds)
    error shouldBe an[IllegalArgumentException]
  }
}
