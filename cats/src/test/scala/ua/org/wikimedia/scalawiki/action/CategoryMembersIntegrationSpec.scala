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
class CategoryMembersIntegrationSpec extends AnyFlatSpec with Matchers {

  private val host     = "commons.wikimedia.org"
  private val category = "Category:Images from Wiki Loves Earth 2025 in Peru"

  "categoryMembers" should "return a non-empty list from the live API" in {
    val result = Wiki(host).categoryMembers(category)
    result should not be empty
    result.size should be > 1000
    result.foreach { m =>
      m.pageid should be > 0
      m.title should not be empty
    }
  }

  "categoryMembersStream" should "emit members lazily and support early termination" in {
    val result = HttpClientCatsBackend
      .resource[IO]()
      .use { backend =>
        val wiki = Wiki[IO](host, backend)
        wiki.categoryMembersStream(category).take(1000).compile.toList
      }
      .unsafeRunSync()

    result should have size 1000
    result.foreach { m =>
      m.pageid should be > 0
      m.title should not be empty
    }
  }
}
