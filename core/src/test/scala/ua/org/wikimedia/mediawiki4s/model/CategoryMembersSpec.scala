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
}
