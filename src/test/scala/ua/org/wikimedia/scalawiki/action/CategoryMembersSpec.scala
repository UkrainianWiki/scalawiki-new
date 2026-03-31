package ua.org.wikimedia.scalawiki.action

import cats.effect.IO
import cats.effect.unsafe.implicits.global
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.impl.cats.CatsMonadAsyncError
import sttp.client4.testing.{BackendStub, SyncBackendStub}
import ua.org.wikimedia.scalawiki.Wiki
import ua.org.wikimedia.scalawiki.model.{CategoryMember, CategoryMembersResponse}
import upickle.default._

class CategoryMembersSpec extends AnyFlatSpec with Matchers {

  private def loadFixture(name: String): String = {
    val stream = getClass.getResourceAsStream(s"/categorymembers/$name.json")
    require(stream != null, s"Fixture not found: /categorymembers/$name.json")
    val source = scala.io.Source.fromInputStream(stream)
    try source.mkString
    finally source.close()
  }

  private val page1Json = loadFixture("page1")
  private val page2Json = loadFixture("page2")

  // ---------------------------------------------------------------------------
  // Model tests
  // ---------------------------------------------------------------------------

  "CategoryMember" should "parse from a JSON object" in {
    val json = """{"pageid": 42, "ns": 0, "title": "TestPage"}"""
    val result = read[CategoryMember](json)
    result shouldBe CategoryMember(42, 0, "TestPage")
  }

  "CategoryMembersResponse" should "parse a page with a continuation token" in {
    val result = read[CategoryMembersResponse](page1Json)
    result.members should have size 2
    result.members.head shouldBe CategoryMember(1, 0, "Article One")
    result.members.last shouldBe CategoryMember(2, 0, "Article Two")
    result.continue shouldBe Some("page|TOKEN123|456")
  }

  it should "parse a final page without a continuation token" in {
    val result = read[CategoryMembersResponse](page2Json)
    result.members should have size 2
    result.members.head shouldBe CategoryMember(3, 0, "Article Three")
    result.members.last shouldBe CategoryMember(4, 14, "Category:Subcategory")
    result.continue shouldBe None
  }

  // ---------------------------------------------------------------------------
  // Sync categoryMembers
  // ---------------------------------------------------------------------------

  private val syncStub: SyncBackendStub =
    SyncBackendStub
      .whenRequestMatches(_.uri.params.get("cmcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(_.uri.params.get("cmcontinue").contains("page|TOKEN123|456"))
      .thenRespondAdjust(page2Json)

  "categoryMembers" should "auto-paginate and collect all members from both pages" in {
    val wiki = Wiki("test.wikipedia.org", syncStub)
    val result = wiki.categoryMembers("Category:Test")
    result should have size 4
    result.map(_.title) shouldBe List(
      "Article One",
      "Article Two",
      "Article Three",
      "Category:Subcategory"
    )
  }

  it should "preserve member order across page boundaries" in {
    val wiki = Wiki("test.wikipedia.org", syncStub)
    val result = wiki.categoryMembers("Category:Test")
    result.map(_.pageid) shouldBe List(1, 2, 3, 4)
  }

  // ---------------------------------------------------------------------------
  // Stream categoryMembersStream (Wiki[IO])
  // ---------------------------------------------------------------------------

  // BackendStub[IO] needs a sttp.monad.MonadError[IO] — CatsMonadAsyncError bridges
  // cats-effect's Async[IO] to sttp's MonadError interface.
  private val ioStub =
    BackendStub[IO](new CatsMonadAsyncError[IO]())
      .whenRequestMatches(_.uri.params.get("cmcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(_.uri.params.get("cmcontinue").contains("page|TOKEN123|456"))
      .thenRespondAdjust(page2Json)

  private val wikiIO = Wiki[IO]("test.wikipedia.org", ioStub)

  "categoryMembersStream" should "emit all members from both pages" in {
    val result = wikiIO.categoryMembersStream("Category:Test").compile.toList.unsafeRunSync()
    result should have size 4
    result.map(_.title) shouldBe List(
      "Article One",
      "Article Two",
      "Article Three",
      "Category:Subcategory"
    )
  }

  it should "emit members in order across page boundaries" in {
    val result = wikiIO.categoryMembersStream("Category:Test").compile.toList.unsafeRunSync()
    result.map(_.pageid) shouldBe List(1, 2, 3, 4)
  }

  it should "respect the take limit without fetching unnecessary pages" in {
    // Taking only 2 members (first page has 2) should not trigger a second HTTP request.
    // The stub would throw if an unexpected request arrived, so this verifies laziness.
    val singlePageStub =
      BackendStub[IO](new CatsMonadAsyncError[IO]())
        .whenRequestMatches(_.uri.params.get("cmcontinue").isEmpty)
        .thenRespondAdjust(page1Json)
    val wiki2 = Wiki[IO]("test.wikipedia.org", singlePageStub)
    val result = wiki2.categoryMembersStream("Category:Test").take(2).compile.toList.unsafeRunSync()
    result should have size 2
    result.map(_.title) shouldBe List("Article One", "Article Two")
  }

}
