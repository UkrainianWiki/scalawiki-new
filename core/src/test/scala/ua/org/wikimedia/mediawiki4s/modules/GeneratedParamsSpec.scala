package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ParamValue, Pipeline}
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Flag, Multi, Single}
import ua.org.wikimedia.mediawiki4s.model.{ModuleInfo, ParameterInfo, ParameterType}
import ua.org.wikimedia.mediawiki4s.modules.CoreSnapshot.generatedPaths
import ua.org.wikimedia.mediawiki4s.modules.generated.{ModuleRegistry, ModuleRegistryExamples}
import ua.org.wikimedia.mediawiki4s.testkit.ParamInfoOracle

import scala.jdk.CollectionConverters.*

/** Every generated class, checked against the snapshot it was generated from. */
class GeneratedParamsSpec extends AnyFlatSpec with Matchers:

  private def all(i: ModuleInfo): List[ParameterInfo] = i.parameters ++ i.templatedparameters

  /** The wire name of a parameter; a template variable takes the value `main`. */
  private def wireName(i: ModuleInfo, p: ParameterInfo): String =
    i.prefix + p.name.replaceAll("\\{[^}]*\\}", "main")

  private def uploads(i: ModuleInfo): List[ParameterInfo] =
    all(i).filter(_.`type` == ParameterType.Named("upload"))

  /** An enumeration with no option outside `internalvalues` is never sent. */
  private def silent(p: ParameterInfo): Boolean = p.`type` match
    case ParameterType.OneOf(options) => options.forall(p.internalvalues.contains)
    case _                            => false

  private def options(p: ParameterInfo): List[String] = p.`type` match
    case ParameterType.OneOf(os) => os.filterNot(p.internalvalues.contains)
    case _                       => Nil

  private def expected(p: ParameterInfo): ParamValue =
    val one = p.`type` match
      case ParameterType.Named("boolean")           => None
      case ParameterType.Named("integer" | "limit") => Some("7")
      case ParameterType.Named("namespace")         => Some("0")
      case ParameterType.Named("timestamp")         => Some("2026-01-02T03:04:05Z")
      case _                                        => Some("x")
    one match
      case None    => Flag
      case Some(v) => if p.multi then Multi(Seq(v)) else Single(v)

  private val sessionActions = Pipeline.SessionActions

  /** The token type the metadata keeps: that of the parameter named `token`, else the first by
    * index that has one.
    */
  private def tokenType(i: ModuleInfo): Option[String] =
    i.parameters
      .find(p => p.name == "token" && p.tokentype.isDefined)
      .orElse(i.parameters.sortBy(_.index).find(_.tokentype.isDefined))
      .flatMap(_.tokentype)

  "ModuleRegistry" should "list exactly the snapshot's generated modules" in {
    ModuleRegistry.modules.map(_.path) shouldBe generatedPaths.sorted
    ModuleRegistryExamples.all.map(_.path) shouldBe generatedPaths.sorted
  }

  it should "agree with the snapshot on every flag" in {
    generatedPaths.foreach { path =>
      val m = ModuleRegistry.get(path).get
      val i = CoreSnapshot.info(path)
      withClue(path) {
        (
          m.name,
          m.prefix,
          m.generator,
          m.mustBePosted,
          m.readRights,
          m.writeRights,
          m.deprecated
        ) shouldBe
          (i.name, i.prefix, i.generator, i.mustbeposted, i.readrights, i.writerights, i.deprecated)
        m.tokenType shouldBe tokenType(i)
        m.parameters.map(_.wireName) shouldBe all(i).map(p => i.prefix + p.name)
        m.sensitiveNames shouldBe i.parameters.filter(_.sensitive).map(p => i.prefix + p.name).toSet
      }
    }
  }

  it should "list a hundred modules or more" in {
    generatedPaths.size should be > 100
  }

  it should "keep the type name, values and openness of every parameter" in {
    generatedPaths.foreach { path =>
      val m = ModuleRegistry.get(path).get
      val i = CoreSnapshot.info(path)
      all(i).foreach { p =>
        val meta = m.parameters.find(_.wireName == i.prefix + p.name).get
        withClue(s"$path ${meta.wireName}") {
          meta.typeName shouldBe (p.`type` match
            case ParameterType.OneOf(_) => "enum"
            case ParameterType.Named(n) => n)
          meta.values shouldBe options(p).toVector
          p.`type` match
            case ParameterType.OneOf(_) =>
              // the generator's list of open families is not copied here: only what follows from
              // the snapshot itself is asserted
              if p.submodules.nonEmpty || options(p).isEmpty then meta.open shouldBe true
            case _ => meta.open shouldBe false
        }
      }
    }
    val metas = ModuleRegistry.modules.flatMap(_.parameters).filter(_.typeName == "enum")
    metas.exists(_.open) shouldBe true
    metas.exists(!_.open) shouldBe true
  }

  it should "derive write and token of an action's request from the snapshot, never for a session action" in {
    val actions = generatedPaths.filter(p => ModuleRegistry.get(p).get.group == ModuleGroup.Action)
    actions should not be empty
    actions.foreach { path =>
      val m = ModuleRegistry.get(path).get
      val i = CoreSnapshot.info(path)
      val session = sessionActions(m.name)
      val request = m.request(Vector.empty)
      withClue(path) {
        request.write shouldBe (i.writerights && !session)
        request.token.isDefined shouldBe
          (!session && i.parameters.exists(p => i.prefix + p.name == "token") &&
            tokenType(i).isDefined)
      }
    }
    // paraminfo says login and logout need write rights; the pipeline treats them as session actions
    CoreSnapshot.info("login").writerights shouldBe true
    CoreSnapshot.info("logout").writerights shouldBe true
    generated.LoginParams().toRequest.write shouldBe false
    generated.LoginParams().toRequest.token shouldBe None
    val logout = generated.LogoutParams.meta.request(Vector("token" -> Single("x")))
    logout.write shouldBe false
    logout.token shouldBe None
  }

  /** Every action whose request is a write, with the token type its `toRequest` carries. Kept by
    * hand on purpose: a write is paced, skipped under dry run and needs a login, and the session
    * fills the token, so a snapshot refresh that flips `writerights` or drops a token type changes
    * what the library does without changing a line of hand-written code. Such a refresh must edit
    * this list in a reviewed commit. The session actions (`login`, `clientlogin`, `logout`), which
    * paraminfo also marks as needing write rights, are not writes to the pipeline.
    */
  private val WriteActions: Map[String, Option[String]] = Map(
    "acquiretempusername" -> None,
    "block" -> Some("csrf"),
    "changeauthenticationdata" -> None,
    "changecontentmodel" -> Some("csrf"),
    "clearhasmsg" -> None,
    "createaccount" -> None,
    "delete" -> Some("csrf"),
    "edit" -> Some("csrf"),
    "emailuser" -> Some("csrf"),
    "filerevert" -> Some("csrf"),
    "imagerotate" -> Some("csrf"),
    "import" -> Some("csrf"),
    "linkaccount" -> None,
    "managetags" -> Some("csrf"),
    "mergehistory" -> Some("csrf"),
    "move" -> Some("csrf"),
    "options" -> Some("csrf"),
    "patrol" -> Some("patrol"),
    "protect" -> Some("csrf"),
    "purge" -> None,
    "removeauthenticationdata" -> Some("csrf"),
    "resetpassword" -> Some("csrf"),
    "revisiondelete" -> Some("csrf"),
    "rollback" -> Some("rollback"),
    "setnotificationtimestamp" -> Some("csrf"),
    "setpagelanguage" -> Some("csrf"),
    "tag" -> Some("csrf"),
    "unblock" -> Some("csrf"),
    "undelete" -> Some("csrf"),
    "unlinkaccount" -> Some("csrf"),
    "upload" -> Some("csrf"),
    "userrights" -> Some("userrights"),
    "watch" -> Some("watch")
  )

  it should "make exactly the hand-kept actions writes, each with its token type" in {
    val writes = ModuleRegistryExamples.all.flatMap { example =>
      example.request().filter(_.write).map(r => example.path -> r.token)
    }
    writes.toMap shouldBe WriteActions
    writes.size shouldBe WriteActions.size
  }

  /** The generated companions of the core set, read from the class files of the generated package,
    * with their metadata and the number of arguments their widest `apply` takes.
    */
  private lazy val companions: Vector[(ModuleMeta, Int)] =
    val pkg = "ua.org.wikimedia.mediawiki4s.modules.generated"
    val dir = java.nio.file.Path
      .of(classOf[generated.LogoutParams].getResource("LogoutParams.class").toURI)
      .getParent
    val stream = java.nio.file.Files.list(dir)
    val names =
      try stream.iterator().asScala.map(_.getFileName.toString).toVector
      finally stream.close()
    names.filter(_.matches("[A-Za-z0-9]+Params\\$\\.class")).sorted.map { file =>
      val cls = Class.forName(s"$pkg.${file.stripSuffix(".class")}")
      val companion = cls.getField("MODULE$").get(null)
      val meta = cls.getMethod("meta").invoke(companion).asInstanceOf[ModuleMeta]
      meta -> cls.getMethods.filter(_.getName == "apply").map(_.getParameterCount).max
    }

  /** A required parameter that is an argument of `apply` unless the session fills it. */
  private def argumentKind(p: ParamMeta): Boolean =
    p.required && !p.templated && !Set("boolean", "limit", "upload")(p.typeName)

  "a session action" should "take its token as the caller gives it, never from the session" in {
    val logout = generated.LogoutParams("x")
    logout.toParams shouldBe Vector("token" -> Single("x"))
    logout.toRequest.token shouldBe None
    logout.toRequest.write shouldBe false
    CoreSnapshot.info("logout").parameters.find(_.name == "token").map(_.required) shouldBe
      Some(true)
    generated.LogoutParams.meta.parameters.map(p => (p.wireName, p.required)) shouldBe
      Vector("token" -> true)
  }

  /** The generator keeps its own copy of `Pipeline.SessionActions` (`ApiModel.SessionActions` in
    * `codegen`, which does not depend on `core`): it gives the token of a session action no
    * session-filled role, so a required one is an argument of `apply`, while the required token of
    * any other action is left out of `apply` for the session to fill. A name the two sets do not
    * share shows here as an `apply` of the wrong width.
    */
  it should "be exactly the actions whose required token parameter apply takes" in {
    companions.size shouldBe ModuleRegistry.modules.size
    val tokened = companions.filter { (m, _) =>
      m.group == ModuleGroup.Action &&
      CoreSnapshot
        .info(m.path)
        .parameters
        .exists(p => m.prefix + p.name == "token" && p.tokentype.isDefined)
    }
    tokened.map(_._1.name) should contain allOf ("logout", "edit", "upload")
    tokened.foreach { (m, width) =>
      val token = m.parameters.find(_.wireName == "token").get
      withClue(m.path) {
        // an optional token is a setter either way: only a required one shows the role
        token.required shouldBe true
        val arguments = m.parameters.count(argumentKind)
        width shouldBe (if sessionActions(m.name) then arguments else arguments - 1)
      }
    }
  }

  /** Redaction and the forced POST of the pipeline go by parameter name (`ApiRequest.isSecret`),
    * the snapshot marks secrets with `sensitive`. This test fails the build on a snapshot refresh
    * after which MediaWiki marks a parameter sensitive under a name the pipeline's rule does not
    * cover: the rule is widened before the refresh lands.
    */
  "a sensitive parameter" should "be a secret to the pipeline, also under the generator prefix" in {
    val sensitive = ModuleRegistry.modules.flatMap { m =>
      m.parameters.filter(_.sensitive).map { p =>
        withClue(s"${m.path} ${p.wireName}") {
          ApiRequest.isSecret(p.wireName) shouldBe true
          if m.generator then ApiRequest.isSecret("g" + p.wireName) shouldBe true
        }
        p.wireName
      }
    }
    sensitive should not be empty
    CoreSnapshot
      .info("login")
      .parameters
      .filter(_.sensitive)
      .map(p => "lg" + p.name) should contain("lgpassword")
  }

  it should "make the request of an action module a POST, as must a module that must be posted" in {
    val examples = ModuleRegistryExamples.all.map(e => e.path -> e).toMap
    val actions = ModuleRegistry.modules.filter(_.group == ModuleGroup.Action)
    actions.foreach { m =>
      val request = examples(m.path).request().get
      if m.mustBePosted || m.parameters.exists(_.sensitive) then
        withClue(m.path)(request.post shouldBe true)
    }
    actions.exists(_.parameters.exists(_.sensitive)) shouldBe true
  }

  "every generated Params class" should "send each parameter under its wire name with the sample's value" in {
    ModuleRegistryExamples.all.foreach { example =>
      val i = CoreSnapshot.info(example.path)
      val ps = all(i)
      val up = uploads(i)
      val quiet = ps.filter(silent)
      val sent = example.params()
      withClue(example.path) {
        sent.map(_._1).toSet shouldBe (ps.toSet -- up -- quiet).map(wireName(i, _))
        sent.map(_._1).distinct shouldBe sent.map(_._1)
        example.files().toSet shouldBe up.map(wireName(i, _)).toSet
        val byName = (ps.toSet -- up -- quiet).map(p => wireName(i, p) -> p).toMap
        sent.foreach { (name, value) =>
          val p = byName(name)
          withClue(name) {
            p.`type` match
              case ParameterType.OneOf(_) =>
                val picked = value match
                  case Single(v) if !p.multi    => Seq(v)
                  case Multi(Seq(v)) if p.multi => Seq(v)
                  case other                    => fail(s"unexpected $other")
                options(p) should contain allElementsOf picked
              case _ => value shouldBe expected(p)
          }
        }
      }
    }
  }

  it should "report, per enumeration, exactly the values the metadata has" in {
    ModuleRegistryExamples.all.foreach { example =>
      val m = ModuleRegistry.get(example.path).get
      withClue(example.path) {
        example.enums() shouldBe m.parameters
          .filter(_.typeName == "enum")
          .map(p => p.wireName -> p.values)
      }
    }
    ModuleRegistryExamples.all.flatMap(_.enums()).exists(_._2.nonEmpty) shouldBe true
  }

  it should "build the request of an action module, and none for another group" in {
    ModuleRegistryExamples.all.foreach { example =>
      val m = ModuleRegistry.get(example.path).get
      withClue(example.path) {
        if m.group == ModuleGroup.Action then
          val sent = example.request().get
          val expectedRequest = m.request(example.params())
          (sent.action, sent.params, sent.post, sent.write, sent.token) shouldBe
            (
              expectedRequest.action,
              expectedRequest.params,
              expectedRequest.post,
              expectedRequest.write,
              expectedRequest.token
            )
          sent.files.map(_.name) shouldBe example.files()
        else example.request() shouldBe None
      }
    }
    ModuleRegistryExamples.all.count(_.request().isDefined) should be > 30
  }

  it should "pass the oracle against the snapshot" in {
    ModuleRegistryExamples.all.foreach { example =>
      val action = if example.path == "main" then "query" else example.path.takeWhile(_ != '+')
      withClue(example.path) {
        ParamInfoOracle.violations(
          action,
          example.params(),
          Seq(CoreSnapshot.info("main"), CoreSnapshot.info(example.path))
        ) shouldBe empty
      }
    }
  }
