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
class CategoryMembersCatsIntegrationSpec extends AnyFlatSpec with Matchers {

  private val host = "commons.wikimedia.org"
  private val category = "Category:Images from Wiki Loves Earth 2025 in Peru"

  "categoryMembersStream" should "emit members lazily and support early termination" taggedAs Integration in {
    val result = HttpClientCatsBackend
      .resource[IO]()
      .use { backend =>
        val wiki = LegacyWiki[IO](host, backend)
        wiki.categoryMembersStream(category).take(1000).compile.toList
      }
      .unsafeRunSync()

    result should have size 1000
    result.foreach { m =>
      m.pageid should be > 0L
      m.title should not be empty
    }
  }
}
