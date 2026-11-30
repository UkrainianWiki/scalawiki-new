package ua.org.wikimedia.mediawiki4s.model

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import upickle.default._
import ua.org.wikimedia.mediawiki4s.TestFixtures

class RevisionsSpec extends AnyFlatSpec with Matchers {

  private def loadFixture(name: String): String =
    TestFixtures.loadFixture("/revisions", name)

  "RevisionsResponse" should "parse a single page with revisions and continuation" in {
    val json = loadFixture("page1")
    val response = read[RevisionsResponse](json)

    response.continue shouldBe Some("20231027145510|1182154321")
    response.pages should have size 1

    val page = response.pages.head
    page.pageid shouldBe Some(15580374L)
    page.ns shouldBe Some(0)
    page.title shouldBe "Main Page"
    page.revisions should have size 1

    val rev = page.revisions.head
    rev.revid shouldBe 1182154321
    rev.parentid shouldBe Some(1182154000)
    rev.user shouldBe "ExampleUser"
    rev.userid shouldBe 12345
    rev.timestamp shouldBe "2023-10-27T14:55:10Z"
    rev.comment shouldBe "Fixed a typo"
    rev.content shouldBe Some("This is the content of the page...")
  }

  it should "parse missing and invalid pages" in {
    val response = read[RevisionsResponse](loadFixture("missing"))
    response.pages should have size 3
    response.pages(1) shouldBe Page(title = "NoSuchPageXyz123", ns = Some(0), missing = true)
    response.pages(2).invalid shouldBe true
    response.pages(2).pageid shouldBe None
  }

  it should "parse a revision with hidden user and comment" in {
    val rev = read[RevisionsResponse](loadFixture("missing")).pages.head.revisions.head
    rev.user shouldBe ""
    rev.comment shouldBe ""
  }

  "Revision" should "parse from a JSON object" in {
    val json = """{
      "revid": 123,
      "parentid": 122,
      "user": "User",
      "userid": 1,
      "timestamp": "2023-01-01T00:00:00Z",
      "comment": "Comment",
      "slots": {
        "main": {
          "content": "Content"
        }
      }
    }"""
    val rev = read[Revision](json)
    rev.revid shouldBe 123
    rev.parentid shouldBe Some(122)
    rev.user shouldBe "User"
    rev.userid shouldBe 1
    rev.timestamp shouldBe "2023-01-01T00:00:00Z"
    rev.comment shouldBe "Comment"
    rev.content shouldBe Some("Content")
  }

  it should "parse from JSON with slots/main/content" in {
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

  it should "parse a response without query as no pages" in {
    val response = read[RevisionsResponse](loadFixture("no_query"))
    response.pages shouldBe Nil
    response.continue shouldBe None
  }
}
