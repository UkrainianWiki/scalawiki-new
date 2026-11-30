package ua.org.wikimedia.mediawiki4s.model

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import upickle.default._

class RevisionsSpec extends AnyFlatSpec with Matchers {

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
}
