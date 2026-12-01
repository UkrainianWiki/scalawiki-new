package ua.org.wikimedia.mediawiki4s.action

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.tags.Slow
import ua.org.wikimedia.mediawiki4s.{Integration, LegacyWiki}

@Slow
class RevisionsIntegrationSpec extends AnyFlatSpec with Matchers {

  private val host = "test.wikipedia.org"
  private val title = "Sandbox"

  "revisionsByTitle" should "return revisions for a page from the live API" taggedAs Integration in {
    val result = LegacyWiki(host).revisionsByTitle(Seq(title), limit = 500)
    result should not be empty
    val page = result.head
    page.title should be(title)
    page.revisions should not be empty
    page.revisions.foreach { rev =>
      rev.revid should be > 0L
    }
  }

  "revisionsByTitle" should "return one revision with content for one title" taggedAs Integration in {
    // limit = 1 must stop after the first response instead of paging through the history
    val result = LegacyWiki(host).revisionsByTitle(Seq(title), limit = 1, fetchContent = true)
    result should have size 1
    result.head.revisions should have size 1
    result.head.revisions.head.content shouldBe defined
  }

  "revisionsByTitle" should "return the latest content of several pages" taggedAs Integration in {
    // Several titles: the API returns only the latest revision of each page.
    val result = LegacyWiki(host).revisionsByTitle(Seq(title, "Main Page"), fetchContent = true)
    result should have size 2
    result.foreach(_.revisions.head.content shouldBe defined)
  }
}
