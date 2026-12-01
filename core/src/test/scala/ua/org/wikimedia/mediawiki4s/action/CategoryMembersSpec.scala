package ua.org.wikimedia.mediawiki4s.action

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.testing.SyncBackendStub
import ua.org.wikimedia.mediawiki4s.{TestFixtures, LegacyWiki}

class CategoryMembersSpec extends AnyFlatSpec with Matchers {

  private def loadFixture(name: String): String =
    TestFixtures.loadFixture("/categorymembers", name)

  private val page1Json = loadFixture("page1")
  private val page2Json = loadFixture("page2")

  private val syncStub: SyncBackendStub =
    SyncBackendStub
      .whenRequestMatches(_.uri.params.get("cmcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(_.uri.params.get("cmcontinue").contains("page|TOKEN123|456"))
      .thenRespondAdjust(page2Json)

  "categoryMembers" should "auto-paginate and collect all members from both pages" in {
    val wiki = LegacyWiki("test.wikipedia.org", syncStub)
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
    val wiki = LegacyWiki("test.wikipedia.org", syncStub)
    val result = wiki.categoryMembers("Category:Test")
    result.map(_.pageid) shouldBe List(1L, 2L, 3L, 4L)
  }
}
