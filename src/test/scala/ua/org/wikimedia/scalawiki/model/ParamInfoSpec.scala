package ua.org.wikimedia.scalawiki.model

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import upickle.default._

class ParamInfoSpec extends AnyFlatSpec with Matchers {

  private def loadFixture(name: String): String = {
    val stream = getClass.getResourceAsStream(s"/paraminfo/$name.json")
    require(stream != null, s"Fixture not found: /paraminfo/$name.json")
    val source = scala.io.Source.fromInputStream(stream)
    try source.mkString
    finally source.close()
  }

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
}
