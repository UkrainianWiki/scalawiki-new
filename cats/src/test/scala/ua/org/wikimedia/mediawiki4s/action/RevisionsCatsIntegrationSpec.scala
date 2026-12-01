package ua.org.wikimedia.mediawiki4s.action

import _root_.cats.effect.IO
import _root_.cats.effect.unsafe.implicits.global
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.tags.Slow
import sttp.client4.httpclient.cats.HttpClientCatsBackend
import ua.org.wikimedia.mediawiki4s.{Integration, LegacyWiki}
import ua.org.wikimedia.mediawiki4s.cats.syntax._

@Slow
class RevisionsCatsIntegrationSpec extends AnyFlatSpec with Matchers {

  private val host = "test.wikipedia.org"
  private val title = "Sandbox"

  "revisionsStreamByTitle" should "emit revisions lazily" taggedAs Integration in {
    val pages = HttpClientCatsBackend
      .resource[IO]()
      .use { backend =>
        val wiki = LegacyWiki[IO](host, backend)
        wiki.revisionsStreamByTitle(Seq(title), limit = 2).take(1).compile.toList
      }
      .unsafeRunSync()

    pages should not be empty
    val page = pages.head
    page.title should be(title)
    page.revisions should not be empty
  }
}
