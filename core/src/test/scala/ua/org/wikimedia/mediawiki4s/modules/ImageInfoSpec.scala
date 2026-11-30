package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.model.imageinfo.*
import ua.org.wikimedia.mediawiki4s.testkit.*

import scala.NamedTuple.AnyNamedTuple

class ImageInfoSpec extends AnyFlatSpec with Matchers:

  private def ii(titles: String, pairs: (String, String)*)(reply: Reply) =
    Step.api(Seq("action" -> "query", "prop" -> "imageinfo", "titles" -> titles) ++ pairs*)(reply)

  private val cont = Seq("iicontinue" -> "A.jpg|20240101000000", "continue" -> "||")

  private def fixture(name: String) = Reply.fixture("/imageinfo", name)

  private def wiki(backend: ScriptedBackend[sttp.shared.Identity]) =
    Wiki(TestWiki.config, backend)

  private def firstInfo[I <: AnyNamedTuple](props: Props[I]): I =
    val backend = ScriptedBackend.sync(
      ii("File:Albert_Einstein_Head.jpg", "iiprop" -> props.iipropStr, "iilimit" -> "1")(
        fixture("basic")
      )
    )
    wiki(backend)
      .pager(ImageInfo(Seq("File:Albert_Einstein_Head.jpg"), props))
      .all
      .head
      .infos
      .head

  "ImageInfo" should "give results per file, merge across iicontinue and mark missing files" in {
    val titles = "File:A.jpg|File:Missing.jpg"
    val first = Seq("iiprop" -> "timestamp", "iilimit" -> "3")
    val backend = ScriptedBackend.sync(
      ii(titles, first*)(fixture("multi_page1")),
      ii(titles, first ++ cont*)(fixture("multi_page2"))
    )
    val result = ImageInfo.merge(
      wiki(backend)
        .pager(ImageInfo(Seq("File:A.jpg", "File:Missing.jpg"), Props.timestamp, limit = 3))
        .all
    )
    result.map(_.title) shouldBe Vector("File:A.jpg", "File:Missing.jpg")
    result(0).infos.map(_.timestamp) shouldBe
      List("2024-03-01T00:00:00Z", "2024-02-01T00:00:00Z", "2024-01-01T00:00:00Z")
    (result(0).missing, result(1).missing, result(1).infos) shouldBe (false, true, Nil)
    backend.assertExhausted()
  }

  it should "place a file first seen in a later response after earlier files" in {
    val titles = "File:A.jpg|File:Missing.jpg|File:B.jpg"
    val first = Seq("iiprop" -> "timestamp", "iilimit" -> "3")
    val backend = ScriptedBackend.sync(
      ii(titles, first*)(fixture("multi_page1")),
      ii(titles, first ++ cont*)(fixture("late_page2"))
    )
    val result = ImageInfo.merge(
      wiki(backend)
        .pager(
          ImageInfo(Seq("File:A.jpg", "File:Missing.jpg", "File:B.jpg"), Props.timestamp, 3)
        )
        .all
    )
    result.map(_.title) shouldBe Vector("File:A.jpg", "File:Missing.jpg", "File:B.jpg")
    result.map(_.infos.size) shouldBe Vector(3, 0, 1)
    backend.assertExhausted()
  }

  it should "not mark a file from a shared repository as missing" in {
    val backend = ScriptedBackend.sync(
      ii("File:Shared.jpg", "iiprop" -> "user", "iilimit" -> "1")(fixture("shared"))
    )
    val result = wiki(backend).pager(ImageInfo(Seq("File:Shared.jpg"), Props.user)).all
    result.map(_.title) shouldBe Vector("File:Shared.jpg")
    result.head.missing shouldBe false
    result.head.infos.map(_.user) shouldBe List("ExampleUploader")
  }

  it should "send sorted iiprop and iilimit=1 by default" in {
    val backend = ScriptedBackend.sync(
      ii("File:Albert_Einstein_Head.jpg", "iiprop" -> "sha1|url", "iilimit" -> "1")(
        fixture("basic")
      )
    )
    wiki(backend)
      .pager(ImageInfo(Seq("File:Albert_Einstein_Head.jpg"), Props.url ++ Props.sha1))
      .all
    backend.assertExhausted()
  }

  it should "fail inside the pager for no title and for more than 50" in {
    val backend = ScriptedBackend.sync()
    val w = wiki(backend)
    val none = w.pager(ImageInfo(Nil, Props.timestamp))
    an[IllegalArgumentException] should be thrownBy none.all
    an[IllegalArgumentException] should be thrownBy
      w.pager(ImageInfo((1 to 51).map(i => s"File:$i.jpg"), Props.timestamp)).all
    backend.sent shouldBe empty
  }

  it should "expose requested fields via named tuple" in {
    val info = firstInfo(Props.url ++ Props.user ++ Props.timestamp)
    val u: String = info.user
    u shouldBe "ExampleUploader"
    val ts: String = info.timestamp
    ts shouldBe "2014-06-17T00:42:23Z"
    val url: UrlInfo = info.urlInfo
    url.url should include("Albert_Einstein_Head.jpg")
  }

  it should "support combined props with numeric types" in {
    val info = firstInfo(Props.userid ++ Props.bitdepth ++ Props.size)
    val uid: Long = info.userid
    uid shouldBe 54321L
    val bd: Int = info.bitDepth
    bd shouldBe 8
    val sz: SizeInfo = info.sizeInfo
    sz.width shouldBe 255
  }

  it should "parse metadata list" in {
    val md: List[MetadataItem] = firstInfo(Props.metadata).metadata
    md should have size 3
    md.head.name shouldBe "Make"
  }

  it should "parse numeric and nested metadata values" in {
    val md: List[MetadataItem] = firstInfo(Props.metadata).metadata
    md should have size 3
    md.find(_.name == "MEDIAWIKI_EXIF_VERSION").get.value shouldBe ujson.Num(2)
    md.find(_.name == "Nested").get.value(0)("value") shouldBe ujson.Str("b")
  }

  it should "parse extmetadata hidden flag" in {
    val em = firstInfo(Props.extmetadata).extMetadata
    em("Artist").hidden shouldBe true
    em("DateTime").hidden shouldBe false
  }

  "Props.++" should "reject duplicate props" in {
    an[IllegalArgumentException] should be thrownBy (Props.url ++ Props.url)
  }

  "ImageInfoParams" should "yield prefixed wire names" in {
    ImageInfoParams().prop("url", "sha1").limit(3).toParams shouldBe Vector(
      "iiprop" -> Multi(Seq("url", "sha1")),
      "iilimit" -> Single("3")
    )
  }
