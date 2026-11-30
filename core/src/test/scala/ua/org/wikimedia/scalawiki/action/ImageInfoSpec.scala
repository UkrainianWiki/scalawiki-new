package ua.org.wikimedia.scalawiki.action

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.Backend
import sttp.client4.testing.SyncBackendStub
import ua.org.wikimedia.scalawiki.model.imageinfo.*
import ua.org.wikimedia.scalawiki.{HttpClient, Site, TestFixtures}

class ImageInfoSpec extends AnyFlatSpec with Matchers:

  private class TestWiki[F[_]](override val host: String, override val backend: Backend[F])
      extends HttpClient[F]
      with Site
      with ImageInfoModule[F]

  private val basicJson = TestFixtures.loadFixture("/imageinfo", "basic")

  "imageInfo" should "expose requested fields via named tuple" in {
    val stub = SyncBackendStub.whenAnyRequest.thenRespondAdjust(basicJson)
    val wiki = TestWiki("commons.wikimedia.org", stub)

    val props = Props.url ++ Props.user ++ Props.timestamp
    val info = wiki.imageInfo(Seq("File:Albert_Einstein_Head.jpg"), props).head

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
    val info = wiki.imageInfo(Seq("File:Albert_Einstein_Head.jpg"), props).head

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

    val info = wiki.imageInfo(Seq("File:Albert_Einstein_Head.jpg"), Props.metadata).head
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

    val info = wiki.imageInfo(Seq("File:Albert_Einstein_Head.jpg"), Props.metadata).head
    val md: List[MetadataItem] = info.metadata
    md should have size 3
    md.find(_.name == "MEDIAWIKI_EXIF_VERSION").get.value shouldBe ujson.Num(2)
    md.find(_.name == "Nested").get.value(0)("value") shouldBe ujson.Str("b")
  }

  "imageInfo" should "parse extmetadata hidden flag" in {
    val stub = SyncBackendStub.whenAnyRequest.thenRespondAdjust(basicJson)
    val wiki = TestWiki("commons.wikimedia.org", stub)

    val info = wiki.imageInfo(Seq("File:Albert_Einstein_Head.jpg"), Props.extmetadata).head
    val em = info.extMetadata
    em("Artist").hidden shouldBe true
    em("DateTime").hidden shouldBe false
  }

  "Props.++" should "reject duplicate props" in {
    an[IllegalArgumentException] should be thrownBy (Props.url ++ Props.url)
  }
