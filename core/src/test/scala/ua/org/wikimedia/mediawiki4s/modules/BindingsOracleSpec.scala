package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.{Wiki, WikiConfig}
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.model
import ua.org.wikimedia.mediawiki4s.model.ModuleInfo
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

    val imageInfo = Seq(
      wiki.query
        .titles(Seq("File:Example.jpg"))
        .prop(
          ImageInfo(
            ImageInfo.all ++ ImageInfo.userhidden ++ ImageInfo.commenthidden,
            ImageInfoParams().limit(3)
          )
        )
        .requests(50)
        .head
        .continued(c("iicontinue")),
      wiki.query
        .titles(Seq("File:Example.jpg"))
        .prop(ImageInfo(ImageInfo.url, ImageInfoParams().limitMax))
        .requests(50)
        .head,
      ImageInfo
        .history(
          "File:Example.jpg",
          ImageInfo.all ++ ImageInfo.userhidden ++ ImageInfo.commenthidden,
          ImageInfoParams().limit(3)
        )
        .request
        .continued(c("iistart")),
      ImageInfo.history("File:Example.jpg", ImageInfo.url).request,
      ImageInfo
        .history(
          "File:Example.jpg",
          ImageInfo.url ++ ImageInfo.thumb,
          ImageInfoParams().urlwidth(320).urlheight(200)
        )
        .request,
      wiki.query
        .titles(Seq("File:Example.jpg"))
        .prop(ImageInfo(ImageInfo.thumb, ImageInfoParams().urlwidth(320).urlheight(200)))
        .requests(50)
        .head
    )
    imageInfo.foreach(r => check(r, "query", "imageinfo") shouldBe empty)
    imageInfo.map(_.params.toMap.get("iilimit")) shouldBe Seq(
      Some(Single("3")),
      Some(Single("max")),
      Some(Single("3")),
      Some(Single("max")),
      Some(Single("max")),
      None
    )
    imageInfo.takeRight(2).foreach { r =>
      r.params.toMap.get("iiurlwidth") shouldBe Some(Single("320"))
      r.params.toMap.get("iiurlheight") shouldBe Some(Single("200"))
    }
    for i <- Seq(0, 2) do
      imageInfo(i).params.toMap.get("iiprop").collect { case Multi(v) => v.size } shouldBe Some(18)
    imageInfo(2).params.toMap.get("titles") shouldBe Some(Multi(Seq("File:Example.jpg")))

    val records = Seq(
      wiki.query.titles(Seq("A")).prop(Revisions(Revisions.recordFields)).requests(50).head,
      Revisions.history("A", Revisions.recordFields).request,
      Revisions.history("A", Revisions.recordFieldsWithContent).request
    )
    records.foreach(r => check(r, "query", "revisions") shouldBe empty)
    check(
      ImageInfo.history("File:Example.jpg", ImageInfo.recordFields).request,
      "query",
      "imageinfo"
    ) shouldBe empty

    val infoCalls = Seq(
      wiki.query.titles(Seq("A")).prop(Info()).requests(50).head,
      wiki.query
        .titles(Seq("A"))
        .prop(
          Info(Info.default ++ Info.url ++ Info.protection ++ Info.talkid ++ Info.displaytitle)
        )
        .requests(50)
        .head
        .continued(c("incontinue"))
    )
    infoCalls.foreach(r => check(r, "query", "info") shouldBe empty)
    infoCalls(1).params.toMap.get("inprop") shouldBe Some(
      Multi(Seq("displaytitle", "protection", "talkid", "url"))
    )
    val categoryInfoCall = wiki.query
      .titles(Seq("Category:A"))
      .prop(CategoryInfo())
      .requests(50)
      .head
      .continued(c("cicontinue"))
    check(categoryInfoCall, "query", "categoryinfo") shouldBe empty

    check(ParamInfo("query+revisions").request, "paraminfo") shouldBe empty

    val siteInfoRequests = Seq(
      SiteInfo().request,
      SiteInfo(SiteInfoParams().prop("general", "statistics")).request
    )
    siteInfoRequests.foreach(r => check(r, "query", "siteinfo") shouldBe empty)
    siteInfoRequests.head.params.toMap.get("siprop") shouldBe Some(Multi(SiteInfo.DefaultProps))

    val generator = CategoryMembers(
      CategoryMembersParams("Category:Example").limit(10).namespace(0, 14).`type`("page")
    ).generatorParams
    ParamInfoOracle.generatorViolations(
      generator,
      modules("categorymembers").head,
      modules("query").head
    ) shouldBe empty

    val flagship = wiki.query
      .generator(CategoryMembers(CategoryMembersParams("Category:Example").namespace(6).limitMax))
      .prop(Info(Info.default ++ Info.url ++ Info.protection ++ Info.talkid ++ Info.displaytitle))
      .prop(Revisions(Revisions.ids ++ Revisions.timestamp ++ Revisions.content))
      .prop(ImageInfo(ImageInfo.all))
      .prop(CategoryInfo())
      .redirects()
      .requests(50)
      .head
    val (generatorPart, rest) = flagship.params.partition((k, _) =>
      k == "generator" || k.startsWith("gcm") || k.startsWith("gei")
    )
    generatorPart.map(_._1) should contain("generator")
    ParamInfoOracle.generatorViolations(
      generatorPart,
      modules("categorymembers").head,
      modules("query").head
    ) shouldBe empty
    check(
      flagship.copy(params = rest),
      "query",
      "info",
      "revisions",
      "imageinfo",
      "categoryinfo"
    ) shouldBe empty

    check(
      EmbeddedIn(
        EmbeddedInParams("Template:Example").namespace(0, 6).limit(10).filterRedir("nonredirects")
      ).request.continued(c("eicontinue")),
      "query",
      "embeddedin"
    ) shouldBe empty
    ParamInfoOracle.generatorViolations(
      EmbeddedIn("Template:Example").generatorParams,
      modules("embeddedin").head,
      modules("query").head
    ) shouldBe empty
    check(
      wiki.query.revIds(Seq(1L, 2L)).prop(Revisions(Revisions.ids)).requests(50).head,
      "query",
      "revisions"
    ) shouldBe empty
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

  it should "report a generator parameter the module lacks and a module that cannot generate" in {
    ParamInfoOracle.generatorViolations(
      Vector("generator" -> Single("categorymembers"), "gcmbogus" -> Single("x")),
      modules("categorymembers").head,
      modules("query").head
    ) should have size 1
    ParamInfoOracle.generatorViolations(
      Vector("generator" -> Single("info")),
      modules("info").head,
      modules("query").head
    ) should not be empty
  }

  it should "report a parameter without the generator prefix and a generator value of another module" in {
    ParamInfoOracle.generatorViolations(
      Vector("generator" -> Single("categorymembers"), "cmlimit" -> Single("5")),
      modules("categorymembers").head,
      modules("query").head
    ) should not be empty
    ParamInfoOracle.generatorViolations(
      Vector("generator" -> Single("embeddedin")),
      modules("categorymembers").head,
      modules("query").head
    ) should not be empty
  }

  it should "check the three values of eifilterredir" in {
    Seq("all", "nonredirects", "redirects").foreach { v =>
      check(
        EmbeddedIn(EmbeddedInParams("Template:Example").filterRedir(v)).request,
        "query",
        "embeddedin"
      ) shouldBe empty
    }
    check(
      EmbeddedIn(EmbeddedInParams("Template:Example").filterRedir("bogus")).request,
      "query",
      "embeddedin"
    ) should have size 1
  }
