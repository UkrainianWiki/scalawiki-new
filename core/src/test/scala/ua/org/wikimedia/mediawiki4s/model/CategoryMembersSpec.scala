package ua.org.wikimedia.mediawiki4s.model

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import upickle.default._
import ua.org.wikimedia.mediawiki4s.TestFixtures

class CategoryMembersSpec extends AnyFlatSpec with Matchers {

  private def loadFixture(name: String): String =
    TestFixtures.loadFixture("/categorymembers", name)

  private val page1Json = loadFixture("page1")
  private val page2Json = loadFixture("page2")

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

  it should "parse a query without categorymembers as no members" in {
    val result = read[CategoryMembersResponse](loadFixture("no_members"))
    result.members shouldBe Nil
    result.continue shouldBe None
  }
}
