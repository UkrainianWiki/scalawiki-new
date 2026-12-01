package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.{ApiResponse, ParamValue}
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.model.PageLink
import ua.org.wikimedia.mediawiki4s.query.GeneratorModule

import java.nio.file.{Files, Path, Paths}
import scala.compiletime.testing.typeCheckErrors
import scala.jdk.CollectionConverters.*

/** What every hand-written binding file shares, so that the bindings read alike. */
class BindingStyleSpec extends AnyFlatSpec with Matchers:

  private val modulesPath = "src/main/scala/ua/org/wikimedia/mediawiki4s/modules"

  /** The bindings folder whether sbt runs from the repository root or from the `core` folder. */
  private def modulesDir: Path =
    val dir = Paths.get(sys.props("user.dir"))
    Seq(dir.resolve("core").resolve(modulesPath), dir.resolve(modulesPath))
      .find(Files.isDirectory(_))
      .getOrElse(fail(s"no folder $modulesPath under the working directory or its core folder"))

  private val Export = """^export generated\.[A-Za-z]+Params$""".r

  /** The binding files: the files directly in `modules/` that export a generated class. */
  private lazy val bindingFiles: Vector[Path] =
    val stream = Files.list(modulesDir)
    val files =
      try stream.iterator.asScala.filter(_.toString.endsWith(".scala")).toVector.sorted
      finally stream.close()
    files.filter(f => Files.readAllLines(f).asScala.exists(Export.matches))

  /** A line that states the tier and nothing else: the tier word, optionally the model in
    * parentheses, and a full stop.
    */
  private val TierLine =
    """^\s*(?:/\*\*|\*) Response tier: (fixed|selected)(?: \([^)]*\))?\.(?: \*/)?$""".r

  /** The tier each binding states: a selection of fields, or a fixed row or model. */
  private val Tiers: Map[String, String] = Map(
    "AllUsers" -> "selected",
    "Categories" -> "selected",
    "CategoryInfo" -> "fixed",
    "CategoryMembers" -> "fixed",
    "Edit" -> "fixed",
    "EmbeddedIn" -> "fixed",
    "ImageInfo" -> "selected",
    "Images" -> "fixed",
    "Info" -> "selected",
    "LangLinks" -> "selected",
    "Links" -> "fixed",
    "ParamInfo" -> "fixed",
    "Revisions" -> "selected",
    "SiteInfo" -> "fixed",
    "Templates" -> "fixed",
    "Upload" -> "fixed",
    "UserContribs" -> "selected",
    "Users" -> "selected"
  )

  "Each binding file" should "state its response tier once, on a line of its own" in {
    val stated = bindingFiles.map { file =>
      val tiers = Files.readAllLines(file).asScala.collect { case TierLine(tier) => tier }
      file.getFileName.toString.stripSuffix(".scala") -> tiers.mkString(" and ")
    }.toMap
    stated shouldBe Tiers
  }

  private type Params = Vector[(String, ParamValue)]

  /** Every binding's module, for the check that the table below misses none with a limit. */
  private val bindingMetas: Seq[ModuleMeta] = Seq(
    AllUsersParams.meta,
    CategoriesParams.meta,
    CategoryInfoParams.meta,
    CategoryMembersParams.meta,
    EditParams.meta,
    EmbeddedInParams.meta,
    ImageInfoParams.meta,
    ImagesParams.meta,
    InfoParams.meta,
    LangLinksParams.meta,
    LinksParams.meta,
    ParamInfoParams.meta,
    RevisionsParams.meta,
    SiteInfoParams.meta,
    TemplatesParams.meta,
    UploadParams.meta,
    UserContribsParams.meta,
    UsersParams.meta
  )

  /** An entry point called with params that set no limit: its label, its module, whether it is a
    * generator form (the limit then carries the prefix `g`) and the parameters it sends.
    */
  private final case class Form(
      label: String,
      meta: ModuleMeta,
      generator: Boolean,
      sent: () => Params
  )

  private def form(label: String, meta: ModuleMeta)(sent: => Params): Form =
    Form(label, meta, false, () => sent)

  private def generatorForm(label: String, meta: ModuleMeta)(sent: => Params): Form =
    Form(label, meta, true, () => sent)

  private val users = Users.identity ++ Users.editcount
  private val contribs = UserContribs.user ++ UserContribs.ids
  private val revisions = Revisions.ids ++ Revisions.timestamp
  private val files = ImageInfo.url ++ ImageInfo.size

  private val forms: Seq[Form] = Seq(
    form("AllUsers()", AllUsersParams.meta)(AllUsers().request.params),
    form("AllUsers(fields)", AllUsersParams.meta)(AllUsers(users).request.params),
    form("AllUsers(fields, params)", AllUsersParams.meta)(
      AllUsers(users, AllUsersParams().from("B")).request.params
    ),
    form("AllUsers.active()", AllUsersParams.meta)(AllUsers.active().request.params),
    form("AllUsers.active(fields)", AllUsersParams.meta)(AllUsers.active(users).request.params),
    form("AllUsers.active(fields, params)", AllUsersParams.meta)(
      AllUsers.active(users, AllUsersParams().from("B")).request.params
    ),
    form("Categories()", CategoriesParams.meta)(Categories().params),
    form("Categories(fields)", CategoriesParams.meta)(Categories(Categories.hidden).params),
    form("Categories(fields, params)", CategoriesParams.meta)(
      Categories(Categories.hidden, CategoriesParams().show(CategoriesParams.Show.Hidden)).params
    ),
    generatorForm("Categories.generator()", CategoriesParams.meta)(
      Categories.generator().generatorParams
    ),
    generatorForm("Categories.generator(params)", CategoriesParams.meta)(
      Categories.generator(CategoriesParams().show(CategoriesParams.Show.Hidden)).generatorParams
    ),
    form("CategoryMembers(title)", CategoryMembersParams.meta)(
      CategoryMembers("Category:Example").request.params
    ),
    generatorForm("CategoryMembers(title) as a generator", CategoryMembersParams.meta)(
      CategoryMembers("Category:Example").generatorParams
    ),
    form("CategoryMembers(params)", CategoryMembersParams.meta)(
      CategoryMembers(CategoryMembersParams().title("Category:Example")).request.params
    ),
    generatorForm("CategoryMembers(params) as a generator", CategoryMembersParams.meta)(
      CategoryMembers(CategoryMembersParams().title("Category:Example")).generatorParams
    ),
    form("EmbeddedIn(title)", EmbeddedInParams.meta)(EmbeddedIn("Template:Example").request.params),
    generatorForm("EmbeddedIn(title) as a generator", EmbeddedInParams.meta)(
      EmbeddedIn("Template:Example").generatorParams
    ),
    form("EmbeddedIn(params)", EmbeddedInParams.meta)(
      EmbeddedIn(EmbeddedInParams().title("Template:Example")).request.params
    ),
    generatorForm("EmbeddedIn(params) as a generator", EmbeddedInParams.meta)(
      EmbeddedIn(EmbeddedInParams().title("Template:Example")).generatorParams
    ),
    form("ImageInfo(fields)", ImageInfoParams.meta)(ImageInfo(files).params),
    form("ImageInfo(fields, params)", ImageInfoParams.meta)(
      ImageInfo(files, ImageInfoParams().urlwidth(120)).params
    ),
    form("ImageInfo.history(title, fields)", ImageInfoParams.meta)(
      ImageInfo.history("File:Example.png", files).request.params
    ),
    form("ImageInfo.history(title, fields, params)", ImageInfoParams.meta)(
      ImageInfo.history("File:Example.png", files, ImageInfoParams().urlwidth(120)).request.params
    ),
    form("Images()", ImagesParams.meta)(Images().params),
    form("Images(params)", ImagesParams.meta)(Images(ImagesParams().images("File:A.png")).params),
    generatorForm("Images.generator()", ImagesParams.meta)(Images.generator().generatorParams),
    generatorForm("Images.generator(params)", ImagesParams.meta)(
      Images.generator(ImagesParams().images("File:A.png")).generatorParams
    ),
    form("LangLinks()", LangLinksParams.meta)(LangLinks().params),
    form("LangLinks(fields)", LangLinksParams.meta)(LangLinks(LangLinks.url).params),
    form("LangLinks(fields, params)", LangLinksParams.meta)(
      LangLinks(LangLinks.url, LangLinksParams().lang("de")).params
    ),
    form("Links()", LinksParams.meta)(Links().params),
    form("Links(params)", LinksParams.meta)(Links(LinksParams().namespace(0)).params),
    generatorForm("Links.generator()", LinksParams.meta)(Links.generator().generatorParams),
    generatorForm("Links.generator(params)", LinksParams.meta)(
      Links.generator(LinksParams().namespace(0)).generatorParams
    ),
    form("Revisions(fields)", RevisionsParams.meta)(Revisions(revisions).params),
    form("Revisions(fields, params)", RevisionsParams.meta)(
      Revisions(revisions, RevisionsParams().slotsAll()).params
    ),
    form("Revisions.history(title, fields)", RevisionsParams.meta)(
      Revisions.history("Example", revisions).request.params
    ),
    form("Revisions.history(title, fields, params)", RevisionsParams.meta)(
      Revisions.history("Example", revisions, RevisionsParams().slotsAll()).request.params
    ),
    form("Revisions.historyById(id, fields)", RevisionsParams.meta)(
      Revisions.historyById(1L, revisions).request.params
    ),
    form("Revisions.historyById(id, fields, params)", RevisionsParams.meta)(
      Revisions.historyById(1L, revisions, RevisionsParams().slotsAll()).request.params
    ),
    form("Templates()", TemplatesParams.meta)(Templates().params),
    form("Templates(params)", TemplatesParams.meta)(
      Templates(TemplatesParams().namespace(10)).params
    ),
    generatorForm("Templates.generator()", TemplatesParams.meta)(
      Templates.generator().generatorParams
    ),
    generatorForm("Templates.generator(params)", TemplatesParams.meta)(
      Templates.generator(TemplatesParams().namespace(10)).generatorParams
    ),
    form("UserContribs.byUser(user)", UserContribsParams.meta)(
      UserContribs.byUser("ExampleUser").request.params
    ),
    form("UserContribs.byUser(user, fields)", UserContribsParams.meta)(
      UserContribs.byUser("ExampleUser", contribs).request.params
    ),
    form("UserContribs(fields, params)", UserContribsParams.meta)(
      UserContribs(contribs, UserContribsParams().user("ExampleUser")).request.params
    )
  )

  /** The forms that send no limit of their own, and why. */
  private val Unsized: Map[String, String] = Map(
    "ImageInfo(fields)" ->
      "iilimit counts the versions of each file, not rows: without it the latest version only",
    "ImageInfo(fields, params)" ->
      "iilimit counts the versions of each file, not rows: without it the latest version only",
    "Revisions(fields)" -> "rvlimit pages one page's history: the prop form refuses it",
    "Revisions(fields, params)" -> "rvlimit pages one page's history: the prop form refuses it"
  )

  "Every entry point of a module with a limit" should "send the limit max unless the params set one" in {
    val wrong = forms.flatMap { f =>
      val name = (if f.generator then "g" else "") + BindingSupport.wireName(f.meta, "limit")
      val limit = f.sent().collectFirst { case (`name`, value) => value }
      val expected = if Unsized.contains(f.label) then None else Some(Single("max"))
      Option.when(limit != expected)(s"${f.label}: $name is $limit, expected $expected")
    }
    wrong shouldBe empty
  }

  it should "be in the table above, each module with a limit" in {
    bindingMetas.size shouldBe bindingFiles.size
    val covered = forms.map(_.meta.path).toSet
    val withLimit = bindingMetas.filter(_.parameters.exists(_.name == "limit")).map(_.path).toSet
    withLimit -- covered shouldBe empty
    Unsized.keySet -- forms.map(_.label).toSet shouldBe empty
  }

  /** The binding objects, by the name of their file. */
  private def bindingObjects: Vector[(String, Class[?])] =
    bindingFiles.map { file =>
      val name = file.getFileName.toString.stripSuffix(".scala")
      name -> Class.forName(s"ua.org.wikimedia.mediawiki4s.modules.$name$$")
    }

  /** Methods that are not entry points and keep a default argument: `pageId` of a record. */
  private val DefaultsKept: Set[String] = Set("toRecord", "toRecordWithContent")

  "No binding entry point" should "have a default argument: overloads instead" in {
    val defaults = for
      (name, cls) <- bindingObjects
      method <- cls.getDeclaredMethods.toVector.map(_.getName).distinct.sorted
      if method.contains("$default$") && !DefaultsKept(method.takeWhile(_ != '$'))
    yield s"$name.$method"
    defaults shouldBe empty
  }

  "The entry points" should "take the selection first and the params second" in {
    typeCheckErrors("Users(Users.identity, UsersParams().users(\"A\"))") shouldBe empty
    typeCheckErrors("UserContribs(UserContribs.ids, UserContribsParams().user(\"A\"))") shouldBe
      empty
    typeCheckErrors("Users(UsersParams().users(\"A\"), Users.identity)") should not be empty
    typeCheckErrors("UserContribs(UserContribsParams().user(\"A\"), UserContribs.ids)") should
      not be empty
  }

  they should "resolve each overload and keep the row type of the selection" in {
    val page = ujson.Obj()
    val batch = ApiResponse(ujson.Obj(), Nil, None, true)
    val links: Seq[Vector[PageLink]] = Seq(
      Links().decode(page),
      Links(LinksParams().namespace(0)).decode(page),
      Templates().decode(page),
      Templates(TemplatesParams()).decode(page),
      Images().decode(page),
      Images(ImagesParams()).decode(page)
    )
    val generators: Seq[GeneratorModule] = Seq(
      Links.generator(),
      Links.generator(LinksParams()),
      Templates.generator(),
      Templates.generator(TemplatesParams()),
      Images.generator(),
      Images.generator(ImagesParams()),
      Categories.generator(),
      Categories.generator(CategoriesParams())
    )
    val ids: Seq[Vector[Long]] = Seq(
      Revisions(Revisions.ids).decode(page).map(_.revid),
      Revisions(Revisions.ids, RevisionsParams()).decode(page).map(_.revid),
      Revisions.history("A", Revisions.ids).decodeBatch(batch).map(_.revid),
      Revisions.history("A", Revisions.ids, RevisionsParams()).decodeBatch(batch).map(_.revid),
      Revisions.historyById(1L, Revisions.ids).decodeBatch(batch).map(_.revid),
      Revisions.historyById(1L, Revisions.ids, RevisionsParams()).decodeBatch(batch).map(_.revid),
      AllUsers.active().decodeBatch(batch).map(_.user.userid),
      AllUsers.active(Users.editcount).decodeBatch(batch).map(_.user.editcount),
      AllUsers.active(Users.editcount, AllUsersParams()).decodeBatch(batch).map(_.user.editcount),
      UserContribs(UserContribs.ids, UserContribsParams()).decodeBatch(batch).map(_.revid)
    )
    val urls: Seq[Vector[Option[String]]] = Seq(
      ImageInfo(ImageInfo.url).decode(page).map(_.url),
      ImageInfo(ImageInfo.url, ImageInfoParams()).decode(page).map(_.url),
      ImageInfo.history("File:A.png", ImageInfo.url).decodeBatch(batch).map(_.url),
      ImageInfo
        .history("File:A.png", ImageInfo.url, ImageInfoParams())
        .decodeBatch(batch)
        .map(_.url)
    )
    val lookups = Users(Users.editcount, UsersParams()).decodeBatch(batch)
    (links ++ ids ++ urls).foreach(_ shouldBe empty)
    lookups shouldBe empty
    generators.map(_.generatorParams.head._1).distinct shouldBe Seq("generator")
  }
