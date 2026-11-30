package ua.org.wikimedia.mediawiki4s.model

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import upickle.default._
import ua.org.wikimedia.mediawiki4s.TestFixtures

class ParamInfoSpec extends AnyFlatSpec with Matchers {

  private def loadFixture(name: String): String =
    TestFixtures.loadFixture("/paraminfo", name)

  "ParamInfo" should "parse the main module" in {
    val json = loadFixture("main")
    val result = read[ParamInfo](json)
    result.helpformat shouldBe "none"
    result.modules should have size 1
    val m = result.modules.head
    m.name shouldBe "main"
    m.parameters should not be empty
    m.parameters.map(_.name) should contain("action")
  }

  it should "parse the paraminfo module" in {
    val json = loadFixture("paraminfo")
    val result = read[ParamInfo](json)
    result.helpformat shouldBe "none"
    result.modules should have size 1
    val m = result.modules.head
    m.name shouldBe "paraminfo"
    m.parameters should not be empty
    m.parameters.map(_.name) should contain("modules")
  }

  it should "parse the query module" in {
    val json = loadFixture("query")
    val result = read[ParamInfo](json)
    result.helpformat shouldBe "none"
    result.modules should have size 1
    val m = result.modules.head
    m.name shouldBe "query"
    m.parameters should not be empty
    m.parameters.map(_.name) should contain("list")
  }

  it should "parse the categorymembers module" in {
    val json = loadFixture("categorymembers")
    val result = read[ParamInfo](json)
    result.helpformat shouldBe "none"
    result.modules should have size 1
    val m = result.modules.head
    m.name shouldBe "categorymembers"
    m.parameters should not be empty
    m.parameters.map(_.name) should contain("title")
  }

  it should "read array parameter type values without JSON quotes" in {
    val json = loadFixture("categorymembers")
    val result = read[ParamInfo](json)
    val prop = result.modules.head.parameters.find(_.name == "prop").get
    prop.`type`.values should contain("ids")
    prop.`type`.values should not contain ("\"ids\"")
  }

  "ParameterType" should "keep non-string array elements as rendered JSON" in {
    read[ParameterType](loadFixture("type_mixed")).values shouldBe List("first", "2", "null")
  }
}
