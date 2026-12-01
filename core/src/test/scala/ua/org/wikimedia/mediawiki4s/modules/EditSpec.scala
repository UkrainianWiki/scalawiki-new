package ua.org.wikimedia.mediawiki4s.modules

import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.*
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Flag, Multi, Single}
import ua.org.wikimedia.mediawiki4s.model.EditResult
import ua.org.wikimedia.mediawiki4s.testkit.*

class EditSpec extends AnyFlatSpec with Matchers:

  private val t = Instant.parse("2026-01-01T00:00:00Z")
  private val call = Edit(EditParams("Sandbox").text("new"))

  private def err(code: String) =
    Reply.json(s"""{"errors":[{"code":"$code","text":"$code","module":"main"}]}""")

  private def step(reply: Reply) =
    Step.write("action" -> "edit", "title" -> "Sandbox", "text" -> "new")(reply)

  private def run(reply: Reply) =
    TestSession.loggedIn(TestSession.csrf(), step(reply)).wiki.call(call)

  "EditParams" should "yield wire names in call order" in {
    EditParams("Sandbox")
      .text("new")
      .summary("s")
      .baserevid(10)
      .starttimestamp(t)
      .nocreate()
      .minor()
      .bot()
      .tags("a", "b")
      .toParams shouldBe Vector(
      "title" -> Single("Sandbox"),
      "text" -> Single("new"),
      "summary" -> Single("s"),
      "baserevid" -> Single("10"),
      "starttimestamp" -> Single("2026-01-01T00:00:00Z"),
      "nocreate" -> Flag,
      "minor" -> Flag,
      "bot" -> Flag,
      "tags" -> Multi(Seq("a", "b"))
    )
  }

  it should "cover the remaining parameters, replace in place and omit a flag that is off" in {
    EditParams
      .byPageId(7)
      .section("new")
      .sectiontitle("H")
      .appendtext("a")
      .prependtext("p")
      .basetimestamp(t)
      .createonly()
      .md5("00")
      .createonly(false)
      .section("0")
      .toParams shouldBe Vector(
      "pageid" -> Single("7"),
      "section" -> Single("0"),
      "sectiontitle" -> Single("H"),
      "appendtext" -> Single("a"),
      "prependtext" -> Single("p"),
      "basetimestamp" -> Single("2026-01-01T00:00:00Z"),
      "md5" -> Single("00")
    )
  }

  "Edit" should "be a write that needs a csrf token" in {
    (call.request.action, call.request.write, call.request.token) shouldBe
      ("edit", true, Some("csrf"))
  }

  it should "decode a saved edit, a created page and an unchanged page" in {
    val at = Instant.parse("2026-01-02T03:04:05Z")
    run(Reply.fixture("/edit", "saved")) shouldBe
      EditResult.Saved(7, "Sandbox", Some(10), 11, at, created = false)
    run(Reply.fixture("/edit", "created")) shouldBe
      EditResult.Saved(8, "New page", None, 12, at, created = true)
    run(Reply.fixture("/edit", "nochange")) shouldBe EditResult.Unchanged(7, "Sandbox")
  }

  it should "turn a result other than Success into EditError.Other" in {
    val e = intercept[EditError.Other](run(Reply.fixture("/edit", "failure")))
    e.error shouldBe a[ApiError]
    e.error.asInstanceOf[ApiError].code shouldBe "edit-failure"
  }

  it should "map each API code to its EditError" in {
    def failed(code: String) = intercept[EditError](run(err(code)))
    failed("editconflict") shouldBe a[EditError.Conflict]
    failed("pagedeleted") shouldBe a[EditError.Conflict]
    failed("articleexists") shouldBe a[EditError.AlreadyExists]
    failed("missingtitle") shouldBe a[EditError.Missing]
    failed("protectedpage") should matchPattern { case EditError.Protected(_, false) => }
    failed("cascadeprotected") should matchPattern { case EditError.Protected(_, true) => }
    failed("blocked") shouldBe a[EditError.Blocked]
    failed("autoblocked") shouldBe a[EditError.Blocked]
    failed("permissiondenied") should matchPattern {
      case EditError.Other(ApiError("permissiondenied", _, _, _, _)) =>
    }
    for code <- Seq("editconflict", "articleexists", "protectedpage", "permissiondenied") do
      failed(code).getCause shouldBe a[ApiError]
  }

  it should "read the matches of the spam blacklist and the filter of an abuse filter" in {
    val spam =
      """{"errors":[{"code":"spamblacklist","text":"blocked","data":{"spamblacklist":{"matches":["spam.example.org"]}},"module":"edit"}]}"""
    intercept[EditError](run(Reply.json(spam))) shouldBe
      EditError.SpamBlacklist("blocked", List("spam.example.org"))
    val filter =
      """{"errors":[{"code":"abusefilter-disallowed","text":"disallowed","data":{"abusefilter":{"id":3,"description":"Example filter","actions":["disallow"]}},"module":"edit"}]}"""
    intercept[EditError](run(Reply.json(filter))) shouldBe
      EditError.AbuseFilter("abusefilter-disallowed", "disallowed", Some("3"))
  }

  it should "report ratelimited and readonly after the retries" in {
    val config = TestWiki.config.copy(retry = RetryPolicy(maxAttempts = 2))
    def twice(code: String) =
      TestSession
        .loggedIn(config)(TestSession.csrf(), step(err(code)), step(err(code)))
        .wiki
        .call(call)
    intercept[EditError.RateLimited](twice("ratelimited")).attempts shouldBe 2
    intercept[EditError](twice("readonly")) shouldBe EditError.ReadOnly(2)
  }

  it should "leave failures that are not API errors alone" in {
    intercept[HttpError](run(Reply.status(403, "denied"))) shouldBe HttpError(403, None, "denied")
  }

  it should "decode a dry run to the would-be request" in {
    val wiki = Wiki(TestWiki.config.copy(dryRun = true), ScriptedBackend.sync())
    wiki.call(call) shouldBe EditResult.DryRun(call.request)
  }

  "ApiCall.mapError" should "default to the error itself" in {
    ApiCall(ApiRequest("query"))(_ => 1).mapError(ApiError("x", "y")) shouldBe ApiError("x", "y")
  }
