package ua.org.wikimedia.mediawiki4s

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.testing.SyncBackendStub

class HttpClientSpec extends AnyFlatSpec with Matchers {

  private def wikiFor(fixture: String): LegacyWiki[sttp.shared.Identity] =
    LegacyWiki(
      "test.wikipedia.org",
      SyncBackendStub.whenAnyRequest.thenRespondAdjust(TestFixtures.loadFixture("/errors", fixture))
    )

  "categoryMembers" should "fail with ApiError on an API error response" in {
    val error = intercept[ApiError](wikiFor("invalidcategory").categoryMembers("Foo"))
    error.code shouldBe "invalidcategory"
    error.info should include("not valid")
  }

  "revisionsByTitle" should "fail with ApiError(invalidparammix)" in {
    val error = intercept[ApiError](wikiFor("invalidparammix").revisionsByTitle(Seq("A", "B")))
    error.code shouldBe "invalidparammix"
    error.info should include("rvlimit")
  }
}
