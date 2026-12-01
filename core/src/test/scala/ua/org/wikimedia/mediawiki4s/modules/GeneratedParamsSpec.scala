package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ParamValue, Pipeline}
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Flag, Multi, Single}
import ua.org.wikimedia.mediawiki4s.model.{ModuleInfo, ParameterInfo, ParameterType}
import ua.org.wikimedia.mediawiki4s.modules.CoreSnapshot.generatedPaths
import ua.org.wikimedia.mediawiki4s.modules.generated.{ModuleRegistry, ModuleRegistryExamples}
import ua.org.wikimedia.mediawiki4s.testkit.ParamInfoOracle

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
