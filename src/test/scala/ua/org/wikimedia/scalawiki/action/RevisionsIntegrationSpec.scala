package ua.org.wikimedia.scalawiki.action

import cats.effect.IO
import cats.effect.unsafe.implicits.global
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.tags.Slow
import sttp.client4.httpclient.cats.HttpClientCatsBackend
import ua.org.wikimedia.scalawiki.Wiki

@Slow
class RevisionsIntegrationSpec extends AnyFlatSpec with Matchers {

  private val host = "test.wikipedia.org"
  private val title = "Sandbox"

  "revisionsByTitle" should "return revisions for a page from the live API" in {
    // Use a larger limit to be faster, and we don't expect it to be <= limit because it auto-paginates
    val result = Wiki(host).revisionsByTitle(Seq(title), limit = 500)
    result should not be empty
    val page = result.head
    page.title should be(title)
    page.revisions should not be empty
    page.revisions.foreach { rev =>
      rev.revid should be > 0L
      // User can be empty if hidden/suppressed or other reasons
    }
  }

  "revisionsStreamByTitle" should "emit revisions lazily" in {
    val pages = HttpClientCatsBackend
      .resource[IO]()
      .use { backend =>
        val wiki = Wiki[IO](host, backend)
        wiki.revisionsStreamByTitle(Seq(title), limit = 2).take(1).compile.toList
      }
      .unsafeRunSync()

    pages should not be empty
    val page = pages.head
    page.title should be(title)
    page.revisions should not be empty
  }

}
