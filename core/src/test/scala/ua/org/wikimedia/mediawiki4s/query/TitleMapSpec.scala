package ua.org.wikimedia.mediawiki4s.query

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class TitleMapSpec extends AnyFlatSpec with Matchers:

  private val m = TitleMap.fromQuery(
    ujson
      .read(
        """{"normalized":[{"fromencoded":false,"from":"main_Page","to":"Main Page"}],"redirects":[{"from":"Main Page","to":"Example Home","tofragment":"Top"}]}"""
      )
      .obj
  )

  "resolve" should "walk normalized, then redirects" in {
    m.resolve("main_Page") shouldBe "Example Home"
    m.resolve("Other") shouldBe "Other"
    m.redirects("Main Page") shouldBe TitleMap.Redirect("Example Home", Some("Top"), None)
  }

  it should "apply converted after normalized" in {
    val c = TitleMap.fromQuery(
      ujson
        .read(
          """{"converted":[{"from":"a","to":"b"}],"redirects":[{"from":"b","to":"c","tointerwiki":"fr"}]}"""
        )
        .obj
    )
    c.resolve("a") shouldBe "c"
    c.redirects("b") shouldBe TitleMap.Redirect("c", None, Some("fr"))
  }

  it should "stop on a redirect loop" in {
    val loop = TitleMap.fromQuery(
      ujson
        .read("""{"redirects":[{"from":"A","to":"B"},{"from":"B","to":"A"}]}""")
        .obj
    )
    loop.resolve("A") shouldBe "B"
  }

  "fromQuery" should "treat absent sections as empty" in {
    TitleMap.fromQuery(ujson.Obj()) shouldBe TitleMap.empty
  }

  "++" should "join the sections" in {
    (TitleMap.empty ++ m) shouldBe m
    (m ++ TitleMap.empty) shouldBe m
  }
