package ua.org.wikimedia.scalawiki.action

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.testing.SyncBackendStub
import ua.org.wikimedia.scalawiki.Wiki

class ParamInfoActionSpec extends AnyFlatSpec with Matchers {

  private def loadFixture(name: String): String = {
    val stream = getClass.getResourceAsStream(s"/paraminfo/$name.json")
    require(stream != null, s"Fixture not found: /paraminfo/$name.json")
    val source = scala.io.Source.fromInputStream(stream)
    try source.mkString
    finally source.close()
  }

  private def stubFor(modulesValue: String, json: String): SyncBackendStub =
    SyncBackendStub
      .whenRequestMatches(_.uri.params.get("modules").contains(modulesValue))
      .thenRespondAdjust(json)

  "paramInfo(Modules.Main)" should "fetch and parse the main module" in {
    val wiki = Wiki("test.wikipedia.org", stubFor("main", loadFixture("main")))
    val result = wiki.paramInfo(Modules.Main)
    result.helpformat shouldBe "none"
    result.modules should have size 1
    val m = result.modules.head
    m.name shouldBe "main"
    m.parameters should not be empty
    m.parameters.map(_.name) should contain("action")
  }

  "paramInfo(Modules.ParamInfo)" should "fetch and parse the paraminfo module" in {
    val wiki = Wiki("test.wikipedia.org", stubFor("paraminfo", loadFixture("paraminfo")))
    val result = wiki.paramInfo(Modules.ParamInfo)
    result.helpformat shouldBe "none"
    result.modules should have size 1
    val m = result.modules.head
    m.name shouldBe "paraminfo"
    m.parameters should not be empty
    m.parameters.map(_.name) should contain("modules")
  }

  "paramInfo(Modules.Query)" should "fetch and parse the query module" in {
    val wiki = Wiki("test.wikipedia.org", stubFor("query", loadFixture("query")))
    val result = wiki.paramInfo(Modules.Query)
    result.helpformat shouldBe "none"
    result.modules should have size 1
    val m = result.modules.head
    m.name shouldBe "query"
    m.parameters should not be empty
    m.parameters.map(_.name) should contain("list")
  }

  "paramInfo(Modules.CategoryMembers)" should "fetch and parse the categorymembers module" in {
    // capturedUri is safe: this suite does not use ParallelTestExecution.
    // stubFor helper is bypassed here because we need to capture the request URI.
    var capturedUri = ""
    val stub = SyncBackendStub
      .whenRequestMatches { req =>
        capturedUri = req.uri.toString
        req.uri.params.get("modules").contains("query+categorymembers")
      }
      .thenRespondAdjust(loadFixture("categorymembers"))
    val wiki = Wiki("test.wikipedia.org", stub)
    val result = wiki.paramInfo(Modules.CategoryMembers)
    result.helpformat shouldBe "none"
    result.modules should have size 1
    val m = result.modules.head
    m.name shouldBe "categorymembers"
    m.parameters should not be empty
    m.parameters.map(_.name) should contain("title")
    // Verify the + in SubModule.fullName is percent-encoded in the actual URI
    capturedUri should include("modules=query%2Bcategorymembers")
  }
}
