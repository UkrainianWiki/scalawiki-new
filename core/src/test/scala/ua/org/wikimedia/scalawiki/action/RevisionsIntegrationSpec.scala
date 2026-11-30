package ua.org.wikimedia.scalawiki.action

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.tags.Slow
import ua.org.wikimedia.scalawiki.{Integration, Wiki}

@Slow
class RevisionsIntegrationSpec extends AnyFlatSpec with Matchers {

  private val host = "test.wikipedia.org"
  private val title = "Sandbox"

  "revisionsByTitle" should "return revisions for a page from the live API" taggedAs Integration in {
    val result = Wiki(host).revisionsByTitle(Seq(title), limit = 500)
    result should not be empty
    val page = result.head
    page.title should be(title)
    page.revisions should not be empty
    page.revisions.foreach { rev =>
      rev.revid should be > 0L
    }
  }

  "revisionsByTitle" should "return revision content from the live API" taggedAs Integration in {
    // Several titles: the API returns only the latest revision of each page and does not
    // paginate (a single title with limit = 1 would page through the whole history).
    val result = Wiki(host).revisionsByTitle(Seq(title, "Main Page"), fetchContent = true)
    result should have size 2
    result.foreach(_.revisions.head.content shouldBe defined)
  }
}
