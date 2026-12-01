package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.{ApiError, Wiki}
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.testkit.*

class CategoryMembersSpec extends AnyFlatSpec with Matchers:

  private val firstParams = Seq(
    "action" -> "query",
    "list" -> "categorymembers",
    "cmtitle" -> "Category:Test",
    "cmlimit" -> "max"
  )
  private def first(reply: Reply) = Step.api(firstParams*)(reply)
  private def second(reply: Reply) =
    Step.api(firstParams ++ Seq("cmcontinue" -> "page|TOKEN123|456", "continue" -> "||")*)(reply)

  private def page(name: String) = Reply.fixture("/categorymembers", name)

  "CategoryMembers" should "follow the whole continuation and keep member order" in {
    val backend = ScriptedBackend.sync(first(page("page1")), second(page("page2")))
    val members = Wiki(TestWiki.config, backend).pager(CategoryMembers("Category:Test")).all
    members.map(_.title) shouldBe
      Vector("Article One", "Article Two", "Article Three", "Category:Subcategory")
    members.map(_.pageid) shouldBe Vector(1L, 2L, 3L, 4L)
    backend.assertExhausted()
  }

  it should "stop after the first response when two members are taken" in {
    val backend = ScriptedBackend.sync(first(page("page1")))
    val wiki = Wiki(TestWiki.config, backend)
    wiki.pager(CategoryMembers("Category:Test")).take(2).map(_.title) shouldBe
      Vector("Article One", "Article Two")
    backend.assertExhausted()
  }

  it should "decode a query without categorymembers as no members" in {
    val backend = ScriptedBackend.sync(first(page("no_members")))
    Wiki(TestWiki.config, backend).pager(CategoryMembers("Category:Test")).all shouldBe empty
  }

  it should "fail with ApiError on an API error response" in {
    val backend = ScriptedBackend.sync(first(Reply.fixture("/errors", "invalidcategory")))
    val error = intercept[ApiError](
      Wiki(TestWiki.config, backend).pager(CategoryMembers("Category:Test")).all
    )
    error.code shouldBe "invalidcategory"
    error.info should include("not valid")
  }

  "CategoryMembersParams" should "yield prefixed wire names" in {
    CategoryMembersParams("Category:Test")
      .limit(10)
      .namespace(0, 14)
      .`type`("page", "subcat")
      .toParams shouldBe Vector(
      "cmtitle" -> Single("Category:Test"),
      "cmlimit" -> Single("10"),
      "cmnamespace" -> Multi(Seq("0", "14")),
      "cmtype" -> Multi(Seq("page", "subcat"))
    )
    CategoryMembersParams.byPageId(7L).toParams shouldBe Vector("cmpageid" -> Single("7"))
  }
