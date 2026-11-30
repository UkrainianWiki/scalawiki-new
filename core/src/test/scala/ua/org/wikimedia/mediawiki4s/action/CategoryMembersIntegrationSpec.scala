package ua.org.wikimedia.mediawiki4s.action

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.tags.Slow
import ua.org.wikimedia.mediawiki4s.{Integration, LegacyWiki}

@Slow
class CategoryMembersIntegrationSpec extends AnyFlatSpec with Matchers {

  private val host = "commons.wikimedia.org"
  private val category = "Category:Images from Wiki Loves Earth 2025 in Peru"

  "categoryMembers" should "return a non-empty list from the live API" taggedAs Integration in {
    val result = LegacyWiki(host).categoryMembers(category)
    result should not be empty
    result.size should be > 1000
    result.foreach { m =>
      m.pageid should be > 0L
      m.title should not be empty
    }
  }
}
