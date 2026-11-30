package ua.org.wikimedia.mediawiki4s.action

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.Backend
import sttp.client4.testing.SyncBackendStub
import ua.org.wikimedia.mediawiki4s.model.imageinfo.*
import ua.org.wikimedia.mediawiki4s.{HttpClient, Site, TestFixtures}

class ImageInfoSpec extends AnyFlatSpec with Matchers:

  private class TestWiki[F[_]](override val host: String, override val backend: Backend[F])
      extends HttpClient[F]
      with Site
      with ImageInfoModule[F]

  private val basicJson = TestFixtures.loadFixture("/imageinfo", "basic")
  private val multiPage1Json = TestFixtures.loadFixture("/imageinfo", "multi_page1")
  private val multiPage2Json = TestFixtures.loadFixture("/imageinfo", "multi_page2")

  private def multiPageStub(seenUrls: collection.mutable.Buffer[String]) =
    SyncBackendStub
      .whenRequestMatches { req =>
        seenUrls += req.uri.toString
        req.uri.params.get("iicontinue").isEmpty
      }
      .thenRespondAdjust(multiPage1Json)
      .whenRequestMatches(_.uri.params.get("iicontinue").contains("A.jpg|20240101000000"))
      .thenRespondAdjust(multiPage2Json)

  "imageInfo" should "group infos per file, follow iicontinue and mark missing files" in {
    val urls = collection.mutable.Buffer.empty[String]
    val wiki = TestWiki("commons.wikimedia.org", multiPageStub(urls))

    val result = wiki.imageInfo(Seq("File:A.jpg", "File:Missing.jpg"), Props.timestamp, limit = 3)

    result.map(_.title) shouldBe List("File:A.jpg", "File:Missing.jpg")
    result(0).missing shouldBe false
    result(0).infos should have size 3
    result(0).infos.map(_.timestamp) shouldBe List(
      "2024-03-01T00:00:00Z",
      "2024-02-01T00:00:00Z",
      "2024-01-01T00:00:00Z"
    )
    result(1).missing shouldBe true
    result(1).infos shouldBe empty
    urls should have size 2
    urls(1) should include("iicontinue=")
  }

  "imageInfo" should "place a file first seen in a later response after earlier files" in {
    val stub = SyncBackendStub
      .whenRequestMatches(_.uri.params.get("iicontinue").isEmpty)
      .thenRespondAdjust(multiPage1Json)
      .whenRequestMatches(_.uri.params.get("iicontinue").contains("A.jpg|20240101000000"))
      .thenRespondAdjust(TestFixtures.loadFixture("/imageinfo", "late_page2"))
    val wiki = TestWiki("commons.wikimedia.org", stub)

    val result =
      wiki.imageInfo(
        Seq("File:A.jpg", "File:Missing.jpg", "File:B.jpg"),
        Props.timestamp,
        limit = 3
      )

    result.map(_.title) shouldBe List("File:A.jpg", "File:Missing.jpg", "File:B.jpg")
    result.map(_.infos.size) shouldBe List(3, 0, 1)
  }

  "imageInfo" should "not mark a file from a shared repository as missing" in {
    val stub =
      SyncBackendStub.whenAnyRequest.thenRespondAdjust(
        TestFixtures.loadFixture("/imageinfo", "shared")
      )
    val wiki = TestWiki("test.wikipedia.org", stub)

    val result = wiki.imageInfo(Seq("File:Shared.jpg"), Props.user)

    result.map(_.title) shouldBe List("File:Shared.jpg")
    result.head.missing shouldBe false
    result.head.infos.map(_.user) shouldBe List("ExampleUploader")
  }

  "imageInfo" should "request only the latest version by default" in {
    var params = Map.empty[String, String]
    val stub = SyncBackendStub
      .whenRequestMatches { req => params = req.uri.params.toMap; true }
      .thenRespondAdjust(basicJson)
    TestWiki("commons.wikimedia.org", stub).imageInfo(Seq("File:A.jpg"), Props.timestamp)
    params.get("iilimit") shouldBe Some("1")
  }

  "imageInfo" should "reject an empty title list" in {
    val wiki =
      TestWiki("commons.wikimedia.org", SyncBackendStub.whenAnyRequest.thenRespondAdjust(basicJson))
    an[IllegalArgumentException] should be thrownBy wiki.imageInfo(Nil, Props.timestamp)
  }

  "imageInfo" should "reject more than 50 titles" in {
    val wiki =
      TestWiki("commons.wikimedia.org", SyncBackendStub.whenAnyRequest.thenRespondAdjust(basicJson))
    an[IllegalArgumentException] should be thrownBy
      wiki.imageInfo((1 to 51).map(i => s"File:$i.jpg"), Props.timestamp)
  }

  "imageInfo" should "expose requested fields via named tuple" in {
    val stub = SyncBackendStub.whenAnyRequest.thenRespondAdjust(basicJson)
    val wiki = TestWiki("commons.wikimedia.org", stub)

    val props = Props.url ++ Props.user ++ Props.timestamp
    val info = wiki.imageInfo(Seq("File:Albert_Einstein_Head.jpg"), props).head.infos.head

    val u: String = info.user
    u shouldBe "ExampleUploader"

    val ts: String = info.timestamp
    ts shouldBe "2014-06-17T00:42:23Z"

    val url: UrlInfo = info.urlInfo
    url.url should include("Albert_Einstein_Head.jpg")
  }

  "imageInfo" should "support combined props with numeric types" in {
    val stub = SyncBackendStub.whenAnyRequest.thenRespondAdjust(basicJson)
    val wiki = TestWiki("commons.wikimedia.org", stub)

    val props = Props.userid ++ Props.bitdepth ++ Props.size
    val info = wiki.imageInfo(Seq("File:Albert_Einstein_Head.jpg"), props).head.infos.head

    val uid: Long = info.userid
    uid shouldBe 54321L

    val bd: Int = info.bitDepth
    bd shouldBe 8

    val sz: SizeInfo = info.sizeInfo
    sz.width shouldBe 255
  }

  "imageInfo" should "parse metadata list" in {
    val stub = SyncBackendStub.whenAnyRequest.thenRespondAdjust(basicJson)
    val wiki = TestWiki("commons.wikimedia.org", stub)

    val info = wiki.imageInfo(Seq("File:Albert_Einstein_Head.jpg"), Props.metadata).head.infos.head
    val md: List[MetadataItem] = info.metadata
    md should have size 3
    md.head.name shouldBe "Make"
  }

  "imageInfo" should "include iiprop string in request URL" in {
    var capturedUrl = ""
    val stub = SyncBackendStub
      .whenRequestMatches { req => capturedUrl = req.uri.toString; true }
      .thenRespondAdjust(basicJson)
    val wiki = TestWiki("commons.wikimedia.org", stub)

    wiki.imageInfo(Seq("File:Albert_Einstein_Head.jpg"), Props.url ++ Props.sha1)
    capturedUrl should include("iiprop=sha1%7Curl")
  }

  "imageInfo" should "parse numeric and nested metadata values" in {
    val stub = SyncBackendStub.whenAnyRequest.thenRespondAdjust(basicJson)
    val wiki = TestWiki("commons.wikimedia.org", stub)

    val info = wiki.imageInfo(Seq("File:Albert_Einstein_Head.jpg"), Props.metadata).head.infos.head
    val md: List[MetadataItem] = info.metadata
    md should have size 3
    md.find(_.name == "MEDIAWIKI_EXIF_VERSION").get.value shouldBe ujson.Num(2)
    md.find(_.name == "Nested").get.value(0)("value") shouldBe ujson.Str("b")
  }

  "imageInfo" should "parse extmetadata hidden flag" in {
    val stub = SyncBackendStub.whenAnyRequest.thenRespondAdjust(basicJson)
    val wiki = TestWiki("commons.wikimedia.org", stub)

    val info =
      wiki.imageInfo(Seq("File:Albert_Einstein_Head.jpg"), Props.extmetadata).head.infos.head
    val em = info.extMetadata
    em("Artist").hidden shouldBe true
    em("DateTime").hidden shouldBe false
  }

  "Props.++" should "reject duplicate props" in {
    an[IllegalArgumentException] should be thrownBy (Props.url ++ Props.url)
  }
