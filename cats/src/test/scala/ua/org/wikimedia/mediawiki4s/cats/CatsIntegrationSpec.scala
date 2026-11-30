package ua.org.wikimedia.mediawiki4s.cats

import _root_.cats.effect.IO
import _root_.cats.effect.unsafe.implicits.global
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.tags.Slow
import sttp.client4.httpclient.cats.HttpClientCatsBackend
import ua.org.wikimedia.mediawiki4s.{Integration, Wiki}
import ua.org.wikimedia.mediawiki4s.cats.syntax.{*, given}
import ua.org.wikimedia.mediawiki4s.modules.{CategoryMembers, Revisions}

@Slow
class CatsIntegrationSpec extends AnyFlatSpec with Matchers:

  "stream" should "emit category members lazily and stop at take" taggedAs Integration in {
    val category = "Category:Images from Wiki Loves Earth 2025 in Peru"
    val members = HttpClientCatsBackend
      .resource[IO]()
      .use { backend =>
        val wiki = Wiki("commons.wikimedia.org", backend)
        wiki.pager(CategoryMembers(category)).stream.take(1000).compile.toList
      }
      .unsafeRunSync()

    members should have size 1000
    members.foreach { m =>
      m.pageid should be > 0L
      m.title should not be empty
    }
  }

  it should "emit revisions lazily" taggedAs Integration in {
    val title = "Sandbox"
    val pages = HttpClientCatsBackend
      .resource[IO]()
      .use { backend =>
        val wiki = Wiki("test.wikipedia.org", backend)
        wiki
          .pager(Revisions.byTitles(Seq(title), Revisions.metadata.limit(2)))
          .stream
          .take(1)
          .compile
          .toList
      }
      .unsafeRunSync()

    pages should have size 1
    pages.head.title shouldBe title
    pages.head.revisions should not be empty
  }
