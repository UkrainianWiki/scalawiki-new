package ua.org.wikimedia.mediawiki4s

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.testing.SyncBackendStub
import ua.org.wikimedia.mediawiki4s.action.Modules

class HttpClientUserAgentSpec extends AnyFlatSpec with Matchers {

  private val paramInfoJson = TestFixtures.loadFixture("/paraminfo", "main")

  private def sentUserAgent(wiki: SyncBackendStub => LegacyWiki[sttp.shared.Identity]): String = {
    var agent = ""
    val stub = SyncBackendStub
      .whenRequestMatches { req =>
        agent = req.header("User-Agent").getOrElse("")
        true
      }
      .thenRespondAdjust(paramInfoJson)
    wiki(stub).paramInfo(Modules.Main)
    agent
  }

  "HttpClient.DefaultUserAgent" should "name the project page and no contact" in {
    HttpClient.DefaultUserAgent should startWith("mediawiki4s/")
    HttpClient.DefaultUserAgent should include("https://github.com/UkrainianWiki/scalawiki-new")
    HttpClient.DefaultUserAgent should not include "@"
  }

  "get" should "send the User-Agent from the environment or the default" in {
    sentUserAgent(stub =>
      LegacyWiki("test.wikipedia.org", stub)
    ) shouldBe HttpClient.userAgentFromEnv
  }

  it should "send an overridden User-Agent" in {
    val agent = "ExampleBot/1.0 (https://example.org/ExampleBot)"
    sentUserAgent { stub =>
      new LegacyWiki("test.wikipedia.org", stub) { override def userAgent: String = agent }
    } shouldBe agent
  }
}
