package ua.org.wikimedia.mediawiki4s.codegen

import java.nio.file.Paths

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import Naming.Method

class NamingSpec extends AnyFlatSpec with Matchers:

  "method" should "keep the API's spelling and camel-case only at separators" in {
    Naming.method("baserevid").name shouldBe "baserevid"
    Naming.method("offset-dir").name shouldBe "offsetDir"
    Naming.method("prev_revision").name shouldBe "prevRevision"
    Naming.method("wgConfirmEditForceShowCaptcha").name shouldBe "wgConfirmEditForceShowCaptcha"
    Naming.method("2fa").name shouldBe "p2fa"
  }

  it should "turn template variables into a suffix and arguments" in {
    Naming.method("contentformat-{slot}") shouldBe Method("contentformatSlot", Vector("slot"))
    Naming.method("data-{plugin}") shouldBe Method("dataPlugin", Vector("plugin"))
    Naming.method("title").variables shouldBe empty
  }

  it should "rename a name that is a member of the class" in {
    Naming.method("wait").name shouldBe "waitParam"
    Naming.method("toParams").name shouldBe "toParamsParam"
    Naming.method("underlying").name shouldBe "underlyingParam"
    Naming.method("continue").name shouldBe "continue"
  }

  it should "build variables and name from the words of each variable, never from raw text" in {
    Naming.method("{a b}-x") shouldBe Method("xAB", Vector("aB"))
    Naming.method("a{x\"}") shouldBe Method("aX", Vector("x"))
    Naming.method("{type}") shouldBe Method("type", Vector("type"))
    Naming.identifier(Naming.method("{type}").variables.head) shouldBe "`type`"
    Naming.method("data-{content-model}") shouldBe Method(
      "dataContentModel",
      Vector("contentModel")
    )
    Naming.method("a-{2fa}").variables shouldBe Vector("p2fa")
  }

  it should "refuse a variable without a word, a duplicate variable and a name without a word" in {
    val e = the[IllegalArgumentException] thrownBy Naming.method("a{--}")
    e.getMessage should include("a{--}")
    an[IllegalArgumentException] should be thrownBy Naming.method("a-{x}-{x}")
    an[IllegalArgumentException] should be thrownBy Naming.method("a-{a-b}-{aB}")
    an[IllegalArgumentException] should be thrownBy Naming.method("--")
  }

  it should "prefix a leading digit by code point" in {
    Naming.method("\ud835\udfce1").name shouldBe "p\ud835\udfce1"
    Naming.enumType("\ud835\udfce1") shouldBe "P\ud835\udfce1"
    Naming.enumCase("\ud835\udfce1") shouldBe "V\ud835\udfce1"
    Naming.enumCase("\ud835\udfce.\ud835\udfcf") shouldBe "V\ud835\udfce_\ud835\udfcf"
  }

  "className" should "throw where the guard finds no identifier, as the brief has no digit rule" in {
    val e = the[IllegalArgumentException] thrownBy Naming.className("2fa")
    e.getMessage should include("className")
    e.getMessage should include("\"2fa\"")
    an[IllegalArgumentException] should be thrownBy Naming.className("--")
  }

  "identifier" should "put hard keywords in backticks and leave soft ones" in {
    Naming.identifier("type") shouldBe "`type`"
    Naming.identifier("export") shouldBe "`export`"
    Naming.identifier("end") shouldBe "end"
    Naming.identifier("namespace") shouldBe "namespace"
  }

  "enumType" should "capitalise the method name and avoid names the companion uses" in {
    Naming.enumType("type") shouldBe "Type"
    Naming.enumType("offset-dir") shouldBe "OffsetDir"
    Naming.enumType("contentformat-{slot}") shouldBe "ContentformatSlot"
    Naming.enumType("vector") shouldBe "VectorValue"
    Naming.enumType("wait") shouldBe "Wait"
  }

  "enumCase" should "map every value of the worked examples" in {
    val cases = Seq(
      "!minor" -> "NotMinor",
      "" -> "Empty",
      "0.10" -> "V0_10",
      "1" -> "V1",
      "text/x-wiki" -> "TextXWiki",
      "application/vue+xml" -> "ApplicationVueXml",
      "mw-undo" -> "MwUndo",
      "create_timestamp_asc" -> "CreateTimestampAsc",
      "thanks/*" -> "ThanksAll",
      "*" -> "All",
      "w:en" -> "WEn",
      "OAuth CID: 21" -> "OAuthCID21",
      "cdxIconAdd" -> "CdxIconAdd",
      "Graph.JsonConfig" -> "GraphJsonConfig",
      "none" -> "None",
      "vector" -> "Vector",
      "other" -> "OtherValue",
      "+" -> "U002B",
      "!" -> "U0021",
      "ids" -> "Ids"
    )
    for (value, name) <- cases do
      withClue(s"value '$value': ")(Naming.enumCase(value) shouldBe name)
  }

  "className" should "capitalise each word" in {
    Naming.className("rsd") shouldBe "Rsd"
    Naming.className("cirrus-check-sanity") shouldBe "CirrusCheckSanity"
    Naming.className("import") shouldBe "Import"
  }

  "stringLiteral" should "escape quotes, backslashes and control characters" in {
    Naming.stringLiteral("a\"b\\c\u0001") shouldBe "\"a\\\"b\\\\c\\u0001\""
    Naming.stringLiteral("$x é") shouldBe "\"$x é\""
  }

  "Words.split" should "cut at every character that is not a letter or digit, keeping case" in {
    Words.split("offset-dir") shouldBe Vector("offset", "dir")
    Words.split("prev_revision") shouldBe Vector("prev", "revision")
    Words.split("wgConfirmEditForceShowCaptcha") shouldBe Vector("wgConfirmEditForceShowCaptcha")
    Words.split("0.10") shouldBe Vector("0", "10")
    Words.split("2fa") shouldBe Vector("2fa")
    Words.split("a--b  c") shouldBe Vector("a", "b", "c")
    Words.split("é-ü") shouldBe Vector("é", "ü")
    Words.split("-+/") shouldBe empty
    Words.split("") shouldBe empty
  }

  "Words.template" should "take each {var} out of the words and list the variables in order" in {
    Words.template("contentformat-{slot}") shouldBe
      Words.Template(Vector("contentformat"), Vector(Vector("slot")))
    Words.template("from{a}-to-{b}") shouldBe Words.Template(
      Vector("from", "to"),
      Vector(Vector("a"), Vector("b"))
    )
    Words.template("title") shouldBe Words.Template(Vector("title"), Vector.empty)
    Words.template("x-{a b}").variables shouldBe Vector(Vector("a", "b"))
  }

  it should "refuse a variable without a word, naming the parameter" in {
    val e = the[IllegalArgumentException] thrownBy Words.template("a{--}")
    e.getMessage should include("a{--}")
  }

  "Words.enumValue" should "classify a wire value as empty, symbols only, or words" in {
    Words.enumValue("") shouldBe Words.EnumValue.Empty
    Words.enumValue("+") shouldBe Words.EnumValue.Symbols(Vector('+'.toInt))
    Words.enumValue("!") shouldBe Words.EnumValue.Symbols(Vector('!'.toInt))
    Words.enumValue("!minor") shouldBe Words.EnumValue.Named(true, Vector("minor"))
    Words.enumValue("thanks/*") shouldBe Words.EnumValue.Named(false, Vector("thanks", "all"))
    Words.enumValue("*") shouldBe Words.EnumValue.Named(false, Vector("all"))
    Words.enumValue("OAuth CID: 21") shouldBe
      Words.EnumValue.Named(false, Vector("OAuth", "CID", "21"))
    Words.enumValue("!!x") shouldBe Words.EnumValue.Named(true, Vector("x"))
  }

  "the recorded core snapshot" should "go through every naming rule without an exception" in {
    val dir = Paths.get(getClass.getResource("/core/set.json").toURI).getParent
    val set = Snapshot.read(dir)
    val problems = scala.collection.mutable.ArrayBuffer.empty[String]
    for m <- set.modules do
      Naming.className(m.name)
      val all = m.parameters ++ m.templated
      val methods = all.groupBy(p => Naming.identifier(Naming.method(p.name).name))
      for (n, ps) <- methods if ps.size > 1 do
        problems += s"${m.path}: method $n from ${ps.map(_.name).mkString(", ")}"
      for p <- all do
        Naming.enumType(p.name)
        val cases = p.values.groupBy(Naming.enumCase)
        for (c, vs) <- cases if vs.size > 1 do
          problems += s"${m.path} ${p.name}: case $c from ${vs.map(Naming.stringLiteral).mkString(", ")}"
    withClue(problems.mkString("\n")) { problems shouldBe empty }
  }
