package ua.org.wikimedia.scalawiki.action

import _root_.cats.effect.IO
import _root_.cats.effect.unsafe.implicits.global
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.tags.Slow
import sttp.client4.httpclient.cats.HttpClientCatsBackend
import ua.org.wikimedia.scalawiki.Wiki
import ua.org.wikimedia.scalawiki.cats.syntax._

@Slow
class RevisionsIntegrationSpec extends AnyFlatSpec with Matchers {

  private val host  = "test.wikipedia.org"
  private val title = "Sandbox"

  "revisionsByTitle" should "return revisions for a page from the live API" in {
    val result = Wiki(host).revisionsByTitle(Seq(title), limit = 500)
    result should not be empty
    val page = result.head
    page.title should be(title)
    page.revisions should not be empty
    page.revisions.foreach { rev =>
      rev.revid should be > 0L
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
