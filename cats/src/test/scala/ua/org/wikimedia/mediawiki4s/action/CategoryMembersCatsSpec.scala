package ua.org.wikimedia.mediawiki4s.action

import cats.effect.IO
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.{ApiError, CatsEffectTestHelpers, TestFixtures, LegacyWiki}
import ua.org.wikimedia.mediawiki4s.cats.syntax._

class CategoryMembersCatsSpec extends AnyFlatSpec with Matchers with CatsEffectTestHelpers {

  private def loadFixture(name: String): String =
    TestFixtures.loadFixture("/categorymembers", name)

  private val page1Json = loadFixture("page1")
  private val page2Json = loadFixture("page2")

  private val ioStubInstance = ioStub
    .whenRequestMatches(_.uri.params.get("cmcontinue").isEmpty)
    .thenRespondAdjust(page1Json)
    .whenRequestMatches(_.uri.params.get("cmcontinue").contains("page|TOKEN123|456"))
    .thenRespondAdjust(page2Json)

  private val wikiIO = LegacyWiki[IO]("test.wikipedia.org", ioStubInstance)

  "categoryMembersStream" should "emit all members from both pages" in {
    val result = wikiIO.categoryMembersStream("Category:Test").compile.toList.unsafeRunSync()
    result should have size 4
    result.map(_.title) shouldBe List(
      "Article One",
      "Article Two",
      "Article Three",
      "Category:Subcategory"
    )
  }

  it should "emit members in order across page boundaries" in {
    val result = wikiIO.categoryMembersStream("Category:Test").compile.toList.unsafeRunSync()
    result.map(_.pageid) shouldBe List(1L, 2L, 3L, 4L)
  }

  it should "respect the take limit without fetching unnecessary pages" in {
    val singlePageStub = ioStub
      .whenRequestMatches(_.uri.params.get("cmcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
    val wiki2 = LegacyWiki[IO]("test.wikipedia.org", singlePageStub)
    val result = wiki2.categoryMembersStream("Category:Test").take(2).compile.toList.unsafeRunSync()
    result should have size 2
    result.map(_.title) shouldBe List("Article One", "Article Two")
  }

  "categoryMembers" should "fail the IO with ApiError on an API error response" in {
    val stub = ioStub.whenAnyRequest.thenRespondAdjust(
      TestFixtures.loadFixture("/errors", "invalidcategory")
    )
    val result =
      LegacyWiki[IO]("test.wikipedia.org", stub).categoryMembers("Foo").attempt.unsafeRunSync()
    result.left.toOption.get match {
      case error: ApiError => error.code shouldBe "invalidcategory"
      case other           => fail(s"expected ApiError, got $other")
    }
  }
}
