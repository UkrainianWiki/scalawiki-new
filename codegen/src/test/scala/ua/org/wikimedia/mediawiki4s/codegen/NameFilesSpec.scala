package ua.org.wikimedia.mediawiki4s.codegen

import java.nio.file.Paths

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class NameFilesSpec extends AnyFlatSpec with Matchers:

  "ModuleNames" should "use the file's name and fall back to the default" in {
    val names = ModuleNames.load()
    names.classNameOf("query+categorymembers", "categorymembers") shouldBe "CategoryMembers"
    names.classNameOf("query+siteinfo", "siteinfo") shouldBe "SiteInfo"
    names.classNameOf("edit", "edit") shouldBe "Edit"
  }

  it should "reject a name that is not its module's name, a duplicate and an unsorted file" in {
    val wrong = the[IllegalArgumentException] thrownBy ModuleNames.parse("query+users\tPeople")
    wrong.getMessage should include("line 1")
    an[IllegalArgumentException] should be thrownBy ModuleNames.parse("edit\tEdit\nedit\tEdit")
    an[IllegalArgumentException] should be thrownBy ModuleNames.parse("rsd\tRsd\nedit\tEdit")
  }

  it should "accept the path's segments joined, to tell two modules apart" in {
    ModuleNames.parse("query+tokens\tQueryTokens").classNameOf("query+tokens", "tokens") shouldBe
      "QueryTokens"
    an[IllegalArgumentException] should be thrownBy ModuleNames.parse("query+tokens\tTokenz")
  }

  it should "skip comments and blank lines but count them in line numbers" in {
    val e = the[IllegalArgumentException] thrownBy
      ModuleNames.parse("# c\n\nedit\tEdit\nrsd")
    e.getMessage should include("line 4")
  }

  "OpenEnums" should "match by module and parameter glob" in {
    val open = OpenEnums.load()
    open.matches("edit", "contentmodel") shouldBe true
    open.matches("compare", "fromcontentmodel-{slot}") shouldBe true
    open.matches("move", "tags") shouldBe true
    open.matches("query+search", "sort") shouldBe true
    open.matches("compare", "fromslots") shouldBe true
    open.matches("query+categorymembers", "type") shouldBe false
    open.matches("query+tags", "prop") shouldBe false
    open.matches("query+search", "prop") shouldBe false
  }

  it should "reject a line without three fields" in {
    val e = the[IllegalArgumentException] thrownBy OpenEnums.parse("tags\t*")
    e.getMessage should include("line 1")
  }

  it should "have no line that matches nothing in the core snapshot" in {
    val dir = Paths.get(getClass.getResource("/core/set.json").toURI).getParent
    OpenEnums.load().unmatched(Seq(Snapshot.read(dir))) shouldBe empty
  }
