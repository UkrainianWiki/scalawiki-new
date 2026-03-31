package ua.org.wikimedia.scalawiki.action

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.testing.SyncBackendStub
import ua.org.wikimedia.scalawiki.Wiki
import ua.org.wikimedia.scalawiki.model.{Page, Revision}
import upickle.default._

class RevisionsSpec extends AnyFlatSpec with Matchers {

  private def loadFixture(name: String): String = {
    val stream = getClass.getResourceAsStream(s"/revisions/$name.json")
    require(stream != null, s"Fixture not found: /revisions/$name.json")
    val source = scala.io.Source.fromInputStream(stream)
    try source.mkString
    finally source.close()
  }

  private val page1Json = loadFixture("page1")
  private val page2Json = loadFixture("page2")
  private val page1NoContentJson = loadFixture("page1_no_content")
  private val page2NoContentJson = loadFixture("page2_no_content")

  "Revision" should "parse from JSON with slots/main/content" in {
    val json = """{
      "revid": 1182154321,
      "parentid": 1182154000,
      "user": "ExampleUser",
      "userid": 12345,
      "timestamp": "2023-10-27T14:55:10Z",
      "comment": "Fixed a typo",
      "slots": {
        "main": {
          "content": "This is the content of the page..."
        }
      }
    }"""
    val result = read[Revision](json)
    result.revid shouldBe 1182154321L
    result.user shouldBe "ExampleUser"
    result.content shouldBe Some("This is the content of the page...")
  }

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

  "revisionsById" should "auto-paginate and collect revisions" in {
    val stub = SyncBackendStub
      .whenRequestMatches(_.uri.params.get("rvcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(_.uri.params.get("rvcontinue").contains("20231027145510|1182154321"))
      .thenRespondAdjust(page2Json)

    val wiki = Wiki("test.wikipedia.org", stub)
    val pages = wiki.revisionsById(Seq(15580374L))

    pages should have size 1
    val page = pages.head
    page.pageid shouldBe 15580374L
    page.revisions should have size 2
    page.revisions.map(_.revid) shouldBe List(1182154321L, 1182154000L)
  }

  "revisionsStreamByTitle" should "stream pages and handle continuation" in {
    import cats.effect.IO
    import cats.effect.unsafe.implicits.global
    import sttp.client4.impl.cats.CatsMonadAsyncError

    val stub = sttp.client4.testing
      .BackendStub[IO](new CatsMonadAsyncError[IO])
      .whenRequestMatches(_.uri.params.get("rvcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(_.uri.params.get("rvcontinue").contains("20231027145510|1182154321"))
      .thenRespondAdjust(page2Json)

    val wiki = Wiki[IO]("test.wikipedia.org", stub)
    val pages = wiki.revisionsStreamByTitle(Seq("Main Page")).compile.toList.unsafeRunSync()

    pages should have size 2
    pages.map(_.title) shouldBe List("Main Page", "Main Page")
    pages.flatMap(_.revisions).map(_.revid) shouldBe List(1182154321L, 1182154000L)
  }

  "revisionsStreamById" should "stream pages and handle continuation" in {
    import cats.effect.IO
    import cats.effect.unsafe.implicits.global
    import sttp.client4.impl.cats.CatsMonadAsyncError

    val stub = sttp.client4.testing
      .BackendStub[IO](new CatsMonadAsyncError[IO])
      .whenRequestMatches(_.uri.params.get("rvcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(_.uri.params.get("rvcontinue").contains("20231027145510|1182154321"))
      .thenRespondAdjust(page2Json)

    val wiki = Wiki[IO]("test.wikipedia.org", stub)
    val pages = wiki.revisionsStreamById(Seq(15580374L)).compile.toList.unsafeRunSync()

    pages should have size 2
    pages.map(_.pageid) shouldBe List(15580374L, 15580374L)
    pages.flatMap(_.revisions).map(_.revid) shouldBe List(1182154321L, 1182154000L)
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

  "revisionsStreamByTitle" should "omit content from rvprop by default" in {
    import cats.effect.IO
    import cats.effect.unsafe.implicits.global
    import sttp.client4.impl.cats.CatsMonadAsyncError

    val stub = sttp.client4.testing
      .BackendStub[IO](new CatsMonadAsyncError[IO])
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

    val wiki = Wiki[IO]("test.wikipedia.org", stub)
    val pages = wiki.revisionsStreamByTitle(Seq("Main Page")).compile.toList.unsafeRunSync()
    pages.flatMap(_.revisions) should have size 2
    pages.flatMap(_.revisions).forall(_.content.isEmpty) shouldBe true
  }

  "revisionsStreamByTitle" should "include content in rvprop when fetchContent = true" in {
    import cats.effect.IO
    import cats.effect.unsafe.implicits.global
    import sttp.client4.impl.cats.CatsMonadAsyncError

    val stub = sttp.client4.testing
      .BackendStub[IO](new CatsMonadAsyncError[IO])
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

    val wiki = Wiki[IO]("test.wikipedia.org", stub)
    val pages = wiki
      .revisionsStreamByTitle(Seq("Main Page"), fetchContent = true)
      .compile
      .toList
      .unsafeRunSync()
    pages.flatMap(_.revisions) should have size 2
    pages.flatMap(_.revisions).forall(_.content.isDefined) shouldBe true
  }

  "revisionsById" should "omit content from rvprop by default" in {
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
    val pages = wiki.revisionsById(Seq(15580374L))
    pages should have size 1
    pages.head.revisions should have size 2
    pages.head.revisions.forall(_.content.isEmpty) shouldBe true
  }

  "revisionsById" should "include content in rvprop when fetchContent = true" in {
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
    val pages = wiki.revisionsById(Seq(15580374L), fetchContent = true)
    pages should have size 1
    pages.head.revisions should have size 2
    pages.head.revisions.forall(_.content.isDefined) shouldBe true
  }

  "revisionsStreamById" should "omit content from rvprop by default" in {
    import cats.effect.IO
    import cats.effect.unsafe.implicits.global
    import sttp.client4.impl.cats.CatsMonadAsyncError

    val stub = sttp.client4.testing
      .BackendStub[IO](new CatsMonadAsyncError[IO])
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

    val wiki = Wiki[IO]("test.wikipedia.org", stub)
    val pages = wiki.revisionsStreamById(Seq(15580374L)).compile.toList.unsafeRunSync()
    pages.flatMap(_.revisions) should have size 2
    pages.flatMap(_.revisions).forall(_.content.isEmpty) shouldBe true
  }

  "revisionsStreamById" should "include content in rvprop when fetchContent = true" in {
    import cats.effect.IO
    import cats.effect.unsafe.implicits.global
    import sttp.client4.impl.cats.CatsMonadAsyncError

    val stub = sttp.client4.testing
      .BackendStub[IO](new CatsMonadAsyncError[IO])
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

    val wiki = Wiki[IO]("test.wikipedia.org", stub)
    val pages =
      wiki.revisionsStreamById(Seq(15580374L), fetchContent = true).compile.toList.unsafeRunSync()
    pages.flatMap(_.revisions) should have size 2
    pages.flatMap(_.revisions).forall(_.content.isDefined) shouldBe true
  }
}
