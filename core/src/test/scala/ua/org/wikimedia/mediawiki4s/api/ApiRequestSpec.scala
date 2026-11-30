package ua.org.wikimedia.mediawiki4s.api

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.ParamValue.*

class ApiRequestSpec extends AnyFlatSpec with Matchers:

  "ApiRequest.apply" should "accept parameters as varargs" in {
    ApiRequest("query", "list" -> Single("categorymembers")).params shouldBe Vector(
      "list" -> Single("categorymembers")
    )
    ApiRequest("query").params shouldBe empty
  }

  "param" should "replace a parameter of the same name in place and append a new one" in {
    ApiRequest("query", "a" -> Single("1"), "b" -> Single("2"))
      .param("a", Single("3"))
      .param("c", Flag)
      .params shouldBe Vector("a" -> Single("3"), "b" -> Single("2"), "c" -> Flag)
  }

  it should "omit None and a flag that is off" in {
    ApiRequest("query").param("a", None).flag("b", on = false).params shouldBe empty
    ApiRequest("query")
      .param("a", Some(Flag))
      .flag("b", on = true)
      .params
      .map(_._1) shouldBe Vector("a", "b")
  }

  "continued" should "set every key of the continuation" in {
    ApiRequest("query", "continue" -> Single("old"))
      .continued(Continuation(Map("cmcontinue" -> "page|X|1", "continue" -> "-||")))
      .params
      .toMap shouldBe Map("continue" -> Single("-||"), "cmcontinue" -> Single("page|X|1"))
  }

  "Continuation.fromJson" should "keep every key and render a number without a fraction" in {
    Continuation
      .fromJson(ujson.read("""{"sroffset":10,"continue":"-||"}"""))
      .params shouldBe Map("sroffset" -> "10", "continue" -> "-||")
  }

  "PagedCall.apply" should "evaluate the request on access, not at construction" in {
    val call = PagedCall[Int](throw new IllegalArgumentException("no targets"))(_ => Vector.empty)
    an[IllegalArgumentException] should be thrownBy call.request
  }
