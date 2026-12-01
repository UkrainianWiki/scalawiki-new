package ua.org.wikimedia.mediawiki4s.action

import cats.effect.IO
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.testing.SyncBackendStub
import ua.org.wikimedia.mediawiki4s.{CatsEffectTestHelpers, TestFixtures, LegacyWiki}
import ua.org.wikimedia.mediawiki4s.cats.syntax._

class RevisionsCatsSpec extends AnyFlatSpec with Matchers with CatsEffectTestHelpers {

  private def loadFixture(name: String): String =
    TestFixtures.loadFixture("/revisions", name)

  private val page1Json = loadFixture("page1")
  private val page2Json = loadFixture("page2")
  private val page1NoContentJson = loadFixture("page1_no_content")
  private val page2NoContentJson = loadFixture("page2_no_content")

  "revisionsStreamByTitle" should "stream pages and handle continuation" in {
    val stub = ioStub
      .whenRequestMatches(_.uri.params.get("rvcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(_.uri.params.get("rvcontinue").contains("20231027145510|1182154321"))
      .thenRespondAdjust(page2Json)

    val wiki = LegacyWiki[IO]("test.wikipedia.org", stub)
    val pages = wiki.revisionsStreamByTitle(Seq("Main Page")).compile.toList.unsafeRunSync()

    pages should have size 2
    pages.map(_.title) shouldBe List("Main Page", "Main Page")
    pages.flatMap(_.revisions).map(_.revid) shouldBe List(1182154321L, 1182154000L)
  }

  "revisionsStreamByPageId" should "stream pages and handle continuation" in {
    val stub = ioStub
      .whenRequestMatches(_.uri.params.get("rvcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(_.uri.params.get("rvcontinue").contains("20231027145510|1182154321"))
      .thenRespondAdjust(page2Json)

    val wiki = LegacyWiki[IO]("test.wikipedia.org", stub)
    val pages = wiki.revisionsStreamByPageId(Seq(15580374L)).compile.toList.unsafeRunSync()

    pages should have size 2
    pages.map(_.pageid) shouldBe List(Some(15580374L), Some(15580374L))
    pages.flatMap(_.revisions).map(_.revid) shouldBe List(1182154321L, 1182154000L)
  }

  "revisionsStreamByTitle" should "omit content from rvprop by default" in {
    val stub = ioStub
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

    val wiki = LegacyWiki[IO]("test.wikipedia.org", stub)
    val pages = wiki.revisionsStreamByTitle(Seq("Main Page")).compile.toList.unsafeRunSync()
    pages.flatMap(_.revisions) should have size 2
    pages.flatMap(_.revisions).forall(_.content.isEmpty) shouldBe true
  }

  "revisionsStreamByTitle" should "include content in rvprop when fetchContent = true" in {
    val stub = ioStub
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

    val wiki = LegacyWiki[IO]("test.wikipedia.org", stub)
    val pages = wiki
      .revisionsStreamByTitle(Seq("Main Page"), fetchContent = true)
      .compile
      .toList
      .unsafeRunSync()
    pages.flatMap(_.revisions) should have size 2
    pages.flatMap(_.revisions).forall(_.content.isDefined) shouldBe true
  }

  "revisionsStreamByPageId" should "omit content from rvprop by default" in {
    val stub = ioStub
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

    val wiki = LegacyWiki[IO]("test.wikipedia.org", stub)
    val pages = wiki.revisionsStreamByPageId(Seq(15580374L)).compile.toList.unsafeRunSync()
    pages.flatMap(_.revisions) should have size 2
    pages.flatMap(_.revisions).forall(_.content.isEmpty) shouldBe true
  }

  "revisionsStreamByPageId" should "include content in rvprop when fetchContent = true" in {
    val stub = ioStub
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

    val wiki = LegacyWiki[IO]("test.wikipedia.org", stub)
    val pages =
      wiki
        .revisionsStreamByPageId(Seq(15580374L), fetchContent = true)
        .compile
        .toList
        .unsafeRunSync()
    pages.flatMap(_.revisions) should have size 2
    pages.flatMap(_.revisions).forall(_.content.isDefined) shouldBe true
  }

  "revisionsStreamByTitle" should "emit one fragment per response for a single page" in {
    val stub = ioStub
      .whenRequestMatches(_.uri.params.get("rvcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(_.uri.params.get("rvcontinue").contains("20231027145510|1182154321"))
      .thenRespondAdjust(page2Json)
    val coreStub = SyncBackendStub
      .whenRequestMatches(_.uri.params.get("rvcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(_.uri.params.get("rvcontinue").contains("20231027145510|1182154321"))
      .thenRespondAdjust(page2Json)

    val wiki = LegacyWiki[IO]("test.wikipedia.org", stub)
    val pages = wiki.revisionsStreamByTitle(Seq("Main Page")).compile.toList.unsafeRunSync()
    val merged = LegacyWiki("test.wikipedia.org", coreStub).revisionsByTitle(Seq("Main Page"))

    pages should have size 2
    pages.map(_.title).distinct shouldBe List("Main Page")
    pages.flatMap(_.revisions) shouldBe merged.head.revisions
  }

  "revisionsByTitle" should "fail inside IO, not when building it, for an empty target" in {
    val wiki =
      LegacyWiki[IO]("test.wikipedia.org", ioStub.whenAnyRequest.thenRespondAdjust(page2Json))
    val result = wiki.revisionsByTitle(Nil).attempt.unsafeRunSync()
    result.left.toOption.get shouldBe an[IllegalArgumentException]
  }

  "revisionsStreamByTitle" should "fail as a stream error, not at construction, for an empty target" in {
    val wiki =
      LegacyWiki[IO]("test.wikipedia.org", ioStub.whenAnyRequest.thenRespondAdjust(page2Json))
    val result = wiki.revisionsStreamByTitle(Nil).compile.toList.attempt.unsafeRunSync()
    result.left.toOption.get shouldBe an[IllegalArgumentException]
  }
}
