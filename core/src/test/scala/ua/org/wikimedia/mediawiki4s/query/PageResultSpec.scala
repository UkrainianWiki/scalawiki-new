package ua.org.wikimedia.mediawiki4s.query

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.query.PageResult.*

class PageResultSpec extends AnyFlatSpec with Matchers:

  private def page(json: String): PageResult[Int] = PageResult.fromPage(ujson.read(json).obj)(7)

  "fromPage" should "classify a page object" in {
    page("""{"pageid":1,"ns":0,"title":"A"}""") should matchPattern {
      case Found(1L, 0, "A", 7, _) =>
    }
    page("""{"ns":0,"title":"A","missing":true}""") shouldBe Missing(Some("A"), None)
    page("""{"pageid":9,"missing":true}""") shouldBe Missing(None, Some(9L))
    page("""{"ns":6,"title":"File:Shared.jpg","missing":true,"known":true}""") should matchPattern {
      case Known(6, "File:Shared.jpg", 7, _) =>
    }
    page("""{"title":"Bad<Title","invalidreason":"bad","invalid":true}""") shouldBe
      Invalid("Bad<Title", "bad")
    page("""{"ns":-1,"title":"Special:Version","special":true}""") shouldBe
      Special("Special:Version")
    intercept[NoSuchElementException](page("""{"ns":0,"title":"A"}"""))
  }

  it should "give an empty reason for an invalid title without one" in {
    page("""{"title":"Bad<Title","invalid":true}""") shouldBe Invalid("Bad<Title", "")
  }

  it should "not evaluate props for a page without any" in {
    noException should be thrownBy PageResult.fromPage(
      ujson.read("""{"ns":0,"title":"A","missing":true}""").obj
    )(sys.error("no"))
  }

  "map" should "change props and keep the other cases" in {
    Found(1L, 0, "A", 7, ujson.Obj()).map(_ + 1) should matchPattern {
      case Found(1L, 0, "A", 8, _) =>
    }
    Known(6, "File:A.jpg", 7, ujson.Obj()).map(_ + 1) should matchPattern {
      case Known(6, "File:A.jpg", 8, _) =>
    }
    Missing(Some("A"), None).map((_: Int) + 1) shouldBe Missing(Some("A"), None)
    Found(1L, 0, "A", 7, ujson.Obj()).title shouldBe Some("A")
    Missing(None, Some(9L)).title shouldBe None
    Interwiki("fr:A", "fr").title shouldBe Some("fr:A")
  }
