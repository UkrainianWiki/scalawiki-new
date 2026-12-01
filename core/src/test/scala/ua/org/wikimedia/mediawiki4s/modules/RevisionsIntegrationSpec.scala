package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.tags.Slow
import ua.org.wikimedia.mediawiki4s.{Integration, Wiki}

@Slow
class RevisionsIntegrationSpec extends AnyFlatSpec with Matchers:

  private val host = "test.wikipedia.org"
  private val title = "Sandbox"

  "Revisions.historyByTitle" should "return revisions from the live API" taggedAs Integration in {
    val result =
      Wiki(host).pager(Revisions.historyByTitle(title, Revisions.metadata.limit(500))).all
    result should not be empty
    result.foreach(_.revid should be > 0L)
  }

  it should "return one revision with content, stopping after the first response" taggedAs
    Integration in {
      val result = Wiki(host)
        .pager(Revisions.historyByTitle(title, Revisions.withContent.limit(1)))
        .take(1)
      result should have size 1
      result.head.content shouldBe defined
    }

  "Revisions.byTitles" should "return the latest content of several pages" taggedAs Integration in {
    val pages = Revisions.merge(
      Wiki(host).pager(Revisions.byTitles(Seq(title, "Main Page"), Revisions.withContent)).all
    )
    pages should have size 2
    pages.foreach(_.revisions.head.content shouldBe defined)
  }
