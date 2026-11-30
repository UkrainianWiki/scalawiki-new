package ua.org.wikimedia.mediawiki4s.action

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.{TestFixtures, ZioEffectTestHelpers, LegacyWiki}
import ua.org.wikimedia.mediawiki4s.zio.syntax._
import zio.Task

class CategoryMembersZIOSpec extends AnyFlatSpec with Matchers with ZioEffectTestHelpers {

  private def loadFixture(name: String): String =
    TestFixtures.loadFixture("/categorymembers", name)

  private val page1Json = loadFixture("page1")
  private val page2Json = loadFixture("page2")

  private val taskStub = zioStub
    .whenRequestMatches(_.uri.params.get("cmcontinue").isEmpty)
    .thenRespondAdjust(page1Json)
    .whenRequestMatches(_.uri.params.get("cmcontinue").contains("page|TOKEN123|456"))
    .thenRespondAdjust(page2Json)

  private val wikiTask = LegacyWiki[Task]("test.wikipedia.org", taskStub)

  "categoryMembersStream" should "emit all members from both pages" in {
    val result = runZStream(wikiTask.categoryMembersStream("Category:Test"))
    result should have size 4
    result.map(_.title) shouldBe List(
      "Article One",
      "Article Two",
      "Article Three",
      "Category:Subcategory"
    )
  }

  it should "emit members in order across page boundaries" in {
    val result = runZStream(wikiTask.categoryMembersStream("Category:Test"))
    result.map(_.pageid) shouldBe List(1L, 2L, 3L, 4L)
  }

  it should "respect the take limit without fetching unnecessary pages" in {
    // Taking only 2 members (first page has 2) should not trigger a second HTTP request.
    // The stub would throw if an unexpected request arrived, so this verifies laziness.
    val singlePageStub = zioStub
      .whenRequestMatches(_.uri.params.get("cmcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
    val wiki2 = LegacyWiki[Task]("test.wikipedia.org", singlePageStub)
    val result = runZStream(wiki2.categoryMembersStream("Category:Test").take(2))
    result should have size 2
    result.map(_.title) shouldBe List("Article One", "Article Two")
  }
}
