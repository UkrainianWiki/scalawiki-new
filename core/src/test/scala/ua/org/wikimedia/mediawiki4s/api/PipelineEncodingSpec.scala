package ua.org.wikimedia.mediawiki4s.api

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.WikiConfig
import ua.org.wikimedia.mediawiki4s.api.ParamValue.*
import ua.org.wikimedia.mediawiki4s.api.Pipeline.*

class PipelineEncodingSpec extends AnyFlatSpec with Matchers:

  private val config = WikiConfig.forHost("example.org")

  private def keys(r: ApiRequest, c: WikiConfig = config): Vector[String] =
    encode(r, c).map(_._1)

  private def t(r: ApiRequest): Transport = transport(r, encode(r, config))

  "encodeValue" should "join values with a pipe" in {
    encodeValue(Multi(Seq("a", "b"))) shouldBe "a|b"
    encodeValue(Single("a|b")) shouldBe "a|b"
    encodeValue(Flag) shouldBe ""
    encodeValue(Multi(Nil)) shouldBe ""
  }

  it should "switch to the U+001F form when a value contains a pipe" in {
    encodeValue(Multi(Seq("A|B", "C"))) shouldBe "\u001fA|B\u001fC"
    encodeValue(Multi(Seq("A|B"))) shouldBe "\u001fA|B"
  }

  it should "reject a value that contains U+001F" in {
    an[IllegalArgumentException] should be thrownBy encodeValue(Multi(Seq("a\u001fb")))
  }

  "encode" should "put action first and the fixed parameters last, over the caller's" in {
    encode(
      ApiRequest("query", "format" -> Single("xml"), "titles" -> Multi(Seq("A", "B"))),
      config
    ) shouldBe Vector(
      "action" -> "query",
      "titles" -> "A|B",
      "format" -> "json",
      "formatversion" -> "2",
      "errorformat" -> "plaintext",
      "maxlag" -> "5"
    )
  }

  it should "omit maxlag when unset, for exempt actions and for a meta-only query" in {
    keys(ApiRequest("query"), config.copy(maxLag = None)) should not contain "maxlag"
    NoMaxLagActions.foreach(a => keys(ApiRequest(a)) should not contain "maxlag")
    keys(ApiRequest("query", "meta" -> Multi(Seq("siteinfo")))) should not contain "maxlag"
    keys(
      ApiRequest("query", "meta" -> Multi(Seq("siteinfo")), "list" -> Multi(Seq("allpages")))
    ) should contain("maxlag")
  }

  it should "refuse a token type it cannot resolve" in {
    an[IllegalArgumentException] should be thrownBy encode(
      ApiRequest("edit", token = Some("csrf")),
      config
    )
  }

  it should "refuse two parameters named token, naming no value" in {
    val e = intercept[IllegalArgumentException](
      encode(
        ApiRequest("edit", "token" -> Single("first-secret"), "token" -> Single("second-secret")),
        config
      )
    )
    e.getMessage should include("token")
    e.getMessage should not include "secret"
  }

  it should "place the token after every other parameter" in {
    encode(
      ApiRequest(
        "edit",
        Vector("token" -> Single("t+\\"), "title" -> Single("A")),
        write = true,
        token = Some("csrf")
      ),
      WikiConfig.forHost("example.org")
    ).map(_._1) shouldBe Vector(
      "action",
      "title",
      "format",
      "formatversion",
      "errorformat",
      "maxlag",
      "token"
    )
  }

  "transport" should "POST a request that carries a token" in {
    t(ApiRequest("logout", Vector("token" -> Single("t+\\")), token = Some("csrf"))) shouldBe
      Transport.PostForm
    t(ApiRequest("query", "token" -> Single("t"))) shouldBe Transport.PostForm
  }

  it should "choose GET, a form POST or multipart" in {
    t(ApiRequest("query")) shouldBe Transport.Get
    t(ApiRequest("parse", post = true)) shouldBe Transport.PostForm
    t(ApiRequest("purge", write = true)) shouldBe Transport.PostForm
    t(
      ApiRequest(
        "query",
        "titles" -> Multi((1 to 60).map(i => s"Title number $i with a long name"))
      )
    ) shouldBe Transport.PostForm
    t(
      ApiRequest(
        "upload",
        files = Vector(FilePart("file", "Example.png", "image/png", Array[Byte](1, 2)))
      )
    ) shouldBe Transport.PostMultipart
  }

  "dryRunResponse" should "carry the action only, as a complete answer without warnings" in {
    val r = dryRunResponse(ApiRequest("edit", Vector("text" -> Single("x")), write = true))
    r shouldBe ApiResponse(ujson.Obj(DryRunKey -> ujson.Obj("action" -> "edit")), Nil, None, true)
    isDryRun(r) shouldBe true
    isDryRun(ApiResponse(ujson.Obj("edit" -> ujson.Obj()), Nil, None, true)) shouldBe false
  }
