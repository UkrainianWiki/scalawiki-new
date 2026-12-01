package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.ApiResponse
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Flag, Multi, Single}
import ua.org.wikimedia.mediawiki4s.model.PageLink
import ua.org.wikimedia.mediawiki4s.query.PropModule

import BindingSupport.{FixedRows, SelectedRows, propParameter, selectedList, sized}

class BindingSupportSpec extends AnyFlatSpec with Matchers:

  private val meta = CategoriesParams.meta

  private def obj(json: String): ujson.Obj = ujson.read(json).obj

  "sized" should "append the module's limit at max unless the params set one" in {
    sized(meta, Vector.empty) shouldBe Vector("cllimit" -> Single("max"))
    sized(meta, CategoriesParams().show(CategoriesParams.Show.Hidden).toParams) shouldBe
      Vector("clshow" -> Multi(Seq("hidden")), "cllimit" -> Single("max"))
    sized(meta, CategoriesParams().limit(5).toParams) shouldBe Vector("cllimit" -> Single("5"))
    sized(meta, CategoriesParams().limitMax().show(CategoriesParams.Show.Hidden).toParams) shouldBe
      Vector("cllimit" -> Single("max"), "clshow" -> Multi(Seq("hidden")))
  }

  it should "name the module when it has no limit" in {
    val e = the[IllegalStateException] thrownBy sized(CategoryInfoParams.meta, Vector.empty)
    e.getMessage should (include("query+categoryinfo") and include("limit"))
  }

  "propParameter" should "leave the prop out for a selection of fields that are always sent" in {
    propParameter(meta, Categories.title, Vector.empty) shouldBe empty
    propParameter(meta, Categories.title, CategoriesParams().limit(2).toParams) shouldBe
      Vector("cllimit" -> Single("2"))
  }

  it should "send one value, and many sorted, before the caller's parameters" in {
    propParameter(meta, Categories.title ++ Categories.timestamp, Vector.empty) shouldBe
      Vector("clprop" -> Multi(Seq("timestamp")))
    val many = Categories.timestamp ++ Categories.sortkey ++ Categories.hidden
    propParameter(meta, many, CategoriesParams().limit(2).toParams) shouldBe Vector(
      "clprop" -> Multi(Seq("hidden", "sortkey", "timestamp")),
      "cllimit" -> Single("2")
    )
  }

  it should "drop the caller's own prop, whatever the selection" in {
    val own = CategoriesParams().limit(2).prop(CategoriesParams.Prop.Hidden).toParams
    propParameter(meta, Categories.timestamp, own) shouldBe
      Vector("clprop" -> Multi(Seq("timestamp")), "cllimit" -> Single("2"))
    propParameter(meta, Categories.title, own) shouldBe Vector("cllimit" -> Single("2"))
  }

  "SelectedRows" should "decode the rows under its key through the fields and append on merge" in {
    val module: PropModule["categories", Vector[Categories.title.Row]] =
      SelectedRows("categories", "categories", Categories.title, () => Vector("a" -> Flag))
    module.name shouldBe "categories"
    module.params shouldBe Vector("a" -> Flag)
    val rows = module.decode(obj("""{"categories":[{"ns":14,"title":"Category:A"}]}"""))
    rows.map(r => (r.ns, r.title)) shouldBe Vector((14, "Category:A"))
    module.decode(obj("""{"title":"Example"}""")) shouldBe empty
    module.merge(rows, rows) shouldBe rows ++ rows
  }

  it should "build its parameters on every access" in {
    var built = 0
    val module = SelectedRows(
      "categories",
      "categories",
      Categories.title,
      () =>
        built += 1
        Vector.empty
    )
    built shouldBe 0
    module.params
    module.params
    built shouldBe 2
  }

  "FixedRows" should "read the rows under its key and append on merge" in {
    val module: PropModule["links", Vector[PageLink]] =
      FixedRows("links", "links", () => Vector("pllimit" -> Single("max")))
    module.params shouldBe Vector("pllimit" -> Single("max"))
    val rows = module.decode(obj("""{"links":[{"ns":0,"title":"A"},{"ns":12,"title":"Help:B"}]}"""))
    rows shouldBe Vector(PageLink(0, "A"), PageLink(12, "Help:B"))
    module.merge(rows.take(1), rows.drop(1)) shouldBe rows
  }

  it should "read no rows for an absent or null key" in {
    val module: PropModule["links", Vector[PageLink]] =
      FixedRows("links", "links", () => Vector.empty)
    module.decode(obj("""{"title":"Example"}""")) shouldBe empty
    module.decode(obj("""{"links":null}""")) shouldBe empty
  }

  it should "name the key for every malformed shape" in {
    val module: PropModule["links", Vector[PageLink]] =
      FixedRows("links", "links", () => Vector.empty)
    def failure(json: String): String =
      (the[IllegalArgumentException] thrownBy module.decode(obj(json))).getMessage
    failure("""{"links":5}""") shouldBe "links is not an array: 5"
    failure("""{"links":{"ns":0}}""") should startWith("links is not an array: ")
    failure("""{"links":[{"ns":0,"title":"A"},7]}""") shouldBe "links: not an object: 7"
    failure("""{"links":[{"ns":0}]}""") shouldBe
      "links: $: upickle.core.Abort: missing keys in dictionary: title in {\"ns\":0}"
    val mistyped = failure("""{"links":[{"ns":"zero","title":"A"}]}""")
    mistyped should startWith("links: $['ns']: ")
    mistyped should endWith("""in {"ns":"zero","title":"A"}""")
  }

  "selectedList" should "send the selection's prop and decode each item through the fields" in {
    val list = selectedList(
      AllUsersParams.meta,
      Users.identity ++ Users.editcount,
      AllUsersParams().limit(2).prop(AllUsersParams.Prop.Groups).toParams
    )
    list.name shouldBe "allusers"
    list.params shouldBe Vector("auprop" -> Multi(Seq("editcount")), "aulimit" -> Single("2"))
    val response = ApiResponse(
      ujson.read(
        """{"query":{"allusers":[{"userid":7,"name":"ExampleUser","editcount":3}]}}"""
      ),
      Nil,
      None,
      true
    )
    list.decodeBatch(response).map(r => (r.userid, r.name, r.editcount)) shouldBe
      Vector((7L, "ExampleUser", 3L))
  }

  it should "fail naming the list for an item that is not an object" in {
    val list = selectedList(AllUsersParams.meta, Users.identity, Vector.empty)
    val response = ApiResponse(ujson.read("""{"query":{"allusers":[5]}}"""), Nil, None, true)
    (the[IllegalArgumentException] thrownBy list.decodeBatch(response)).getMessage shouldBe
      "allusers: not an object: 5"
  }

  it should "build its parameters on every access" in {
    var built = 0
    val list = selectedList(
      AllUsersParams.meta,
      Users.identity, {
        built += 1
        Vector.empty
      }
    )
    built shouldBe 0
    list.params
    list.request
    built shouldBe 2
  }
