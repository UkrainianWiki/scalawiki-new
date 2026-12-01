package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.{Wiki, WikiConfig}
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.model
import ua.org.wikimedia.mediawiki4s.model.ModuleInfo
import ua.org.wikimedia.mediawiki4s.model.imageinfo.Props
import ua.org.wikimedia.mediawiki4s.testkit.*
import upickle.default.read

class BindingsOracleSpec extends AnyFlatSpec with Matchers:

  private def modules(names: String*): Seq[ModuleInfo] =
    names.flatMap(n => read[model.ParamInfo](Fixtures.load("/paraminfo", n)).modules)

  private def check(request: ApiRequest, names: String*): Vector[String] =
    ParamInfoOracle.violations(
      request.action,
      request.params ++ Pipeline.fixedParams(request, WikiConfig.forHost("example.org")),
      modules(("main" +: "json" +: names)*)
    )

  private val all18 =
    Props.timestamp ++ Props.user ++ Props.userid ++ Props.comment ++ Props.parsedcomment ++
      Props.canonicaltitle ++ Props.url ++ Props.size ++ Props.sha1 ++ Props.mime ++
      Props.thumbmime ++ Props.mediatype ++ Props.metadata ++ Props.commonmetadata ++
      Props.extmetadata ++ Props.archivename ++ Props.bitdepth ++ Props.uploadwarning

  private def c(key: String) = Continuation(Map(key -> "x", "continue" -> "||"))

  "every binding" should "send only parameters and enum values that paraminfo lists" in {
    val categoryMembers = Seq(
      CategoryMembers(
        CategoryMembersParams("Category:Example")
          .limit(10)
          .namespace(0, 14)
          .`type`("page", "subcat", "file")
      ).request,
      CategoryMembers("Category:Example").request.continued(c("cmcontinue")),
      CategoryMembers(CategoryMembersParams.byPageId(1L)).request
    )
    categoryMembers.foreach(r => check(r, "query", "categorymembers") shouldBe empty)

    val meta =
      Revisions.ids ++ Revisions.timestamp ++ Revisions.user ++ Revisions.userid ++ Revisions.comment
    val wiki = Wiki(TestWiki.config, ScriptedBackend.sync())
    val everyProp = meta ++ Revisions.content ++ Revisions.size ++ Revisions.sha1 ++
      Revisions.flags ++ Revisions.tags ++ Revisions.parsedcomment ++ Revisions.userhidden ++
      Revisions.anon ++ Revisions.commenthidden ++ Revisions.slots
    val revisions = Seq(
      wiki.query
        .titles(Seq("A"))
        .prop(
          Revisions(
            meta ++ Revisions.content ++ Revisions.size ++ Revisions.sha1 ++ Revisions.flags ++
              Revisions.tags ++ Revisions.parsedcomment
          )
        )
        .requests(50)
        .head
        .continued(c("rvcontinue")),
      wiki.query.pageIds(Seq(1L, 2L)).prop(Revisions(meta)).requests(50).head,
      Revisions.historyById(1L, meta).request,
      Revisions.history("A", everyProp, RevisionsParams().limit(5).dir("newer")).request,
      Revisions.history("A", meta, RevisionsParams().dir("older")).request
    )
    revisions.foreach(r => check(r, "query", "revisions") shouldBe empty)
    revisions.map(_.params.toMap.get("rvlimit")) shouldBe
      Seq(None, None, Some(Single("max")), Some(Single("5")), Some(Single("max")))
    revisions.map(_.params.toMap.get("rvslots")) shouldBe
      Seq(Some(Multi(Seq("main"))), None, None, Some(Multi(Seq("main"))), None)
    revisions(3).params.toMap.get("rvprop") shouldBe Some(
      Multi(
        Seq("comment", "content", "flags", "ids", "parsedcomment", "sha1", "size", "tags") ++
          Seq("timestamp", "user", "userid")
      )
    )

    check(
      ImageInfo(Seq("File:Example.jpg"), all18, limit = 3).request.continued(c("iicontinue")),
      "query",
      "imageinfo"
    ) shouldBe empty

    check(ParamInfo("query+revisions").request, "paraminfo") shouldBe empty
  }

  "the oracle" should "report an unknown parameter, an unknown enum value and an unknown action" in {
    val ms = modules("main", "query", "revisions")
    ParamInfoOracle.violations("query", Vector("rvbogus" -> Single("x")), ms) should have size 1
    ParamInfoOracle.violations(
      "query",
      Vector("rvprop" -> Multi(Seq("ids", "nonsense"))),
      ms
    ) should have size 1
    ParamInfoOracle.violations("nosuchaction", Vector.empty, ms) should have size 1
    ParamInfoOracle.violations(
      "query",
      Vector("errorformat" -> Single("plain")),
      ms
    ) should have size 1
  }

  it should "accept max for a limit-typed parameter" in {
    val ms = modules("main", "query", "revisions")
    ParamInfoOracle.violations("query", Vector("rvlimit" -> Single("max")), ms) shouldBe empty
  }
