package ua.org.wikimedia.mediawiki4s.action

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.tags.Slow
import ua.org.wikimedia.mediawiki4s.{Integration, LegacyWiki}

@Slow
class ParamInfoIntegrationSpec extends AnyFlatSpec with Matchers {

  private val wiki = LegacyWiki("test.wikipedia.org")

  "paramInfo(Modules.Main)" should "return the main module from the live API" taggedAs Integration in {
    val result = wiki.paramInfo(Modules.Main)
    result.modules should not be empty
    val m = result.modules.head
    m.name shouldBe "main"
    m.parameters should not be empty
    m.source shouldBe "MediaWiki"
  }

  "paramInfo(Modules.ParamInfo)" should "return the paraminfo module from the live API" taggedAs Integration in {
    val result = wiki.paramInfo(Modules.ParamInfo)
    result.modules should not be empty
    val m = result.modules.head
    m.name shouldBe "paraminfo"
    m.parameters should not be empty
    m.source shouldBe "MediaWiki"
  }

  "paramInfo(Modules.Query)" should "return the query module from the live API" taggedAs Integration in {
    val result = wiki.paramInfo(Modules.Query)
    result.modules should not be empty
    val m = result.modules.head
    m.name shouldBe "query"
    m.parameters should not be empty
    m.source shouldBe "MediaWiki"
  }

  "paramInfo(Modules.CategoryMembers)" should "return the categorymembers module from the live API" taggedAs Integration in {
    val result = wiki.paramInfo(Modules.CategoryMembers)
    result.modules should not be empty
    val m = result.modules.head
    m.name shouldBe "categorymembers"
    m.parameters should not be empty
    m.source shouldBe "MediaWiki"
  }
}
