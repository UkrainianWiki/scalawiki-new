package ua.org.wikimedia.scalawiki.action.imageinfo.a

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.Backend
import sttp.client4.testing.SyncBackendStub
import ua.org.wikimedia.scalawiki.{HttpClient, Site, TestFixtures}
import ua.org.wikimedia.scalawiki.model.imageinfo.*
import ua.org.wikimedia.scalawiki.model.imageinfo.a.Props

class ImageInfoSpec extends AnyFlatSpec with Matchers:

  private class WikiA[F[_]](override val host: String, override val backend: Backend[F])
      extends HttpClient[F]
      with Site
      with ImageInfoModule[F]

  private val basicJson = TestFixtures.loadFixture("/imageinfo", "basic")

  "imageInfo" should "parse typed url, size, user and timestamp fields" in {
    val stub = SyncBackendStub.whenAnyRequest.thenRespondAdjust(basicJson)
    val wiki = WikiA("commons.wikimedia.org", stub)

    val props = Props.url ++ Props.size ++ Props.user ++ Props.timestamp
    val infos  = wiki.imageInfo(Seq("File:Albert_Einstein_Head.jpg"), props)

    infos should have size 1
    val info = infos.head

    val ts: String = info.timestamp
    ts shouldBe "2014-06-17T00:42:23Z"

    val u: String = info.user
    u shouldBe "Dcoetzee"

    val url: UrlInfo = info.urlInfo
    url.url should include("Albert_Einstein_Head.jpg")
    url.descriptionUrl should include("commons.wikimedia.org")

    val sz: SizeInfo = info.sizeInfo
    sz.width shouldBe 255
    sz.height shouldBe 320
    sz.size shouldBe 46928L
  }

  "imageInfo" should "give None.type for unrequested props" in {
    val stub = SyncBackendStub.whenAnyRequest.thenRespondAdjust(basicJson)
    val wiki = WikiA("commons.wikimedia.org", stub)

    val props = Props.user
    val infos  = wiki.imageInfo(Seq("File:Albert_Einstein_Head.jpg"), props)
    val info   = infos.head

    val n: None.type = info.sha1
    n shouldBe None

    val u: String = info.user
    u shouldBe "Dcoetzee"
  }

  "imageInfo" should "parse numeric userid and bitdepth" in {
    val stub = SyncBackendStub.whenAnyRequest.thenRespondAdjust(basicJson)
    val wiki = WikiA("commons.wikimedia.org", stub)

    val props = Props.userid ++ Props.bitdepth
    val info  = wiki.imageInfo(Seq("File:Albert_Einstein_Head.jpg"), props).head

    val uid: Long = info.userid
    uid shouldBe 20293L

    val bd: Int = info.bitDepth
    bd shouldBe 8
  }

  "imageInfo" should "parse metadata list" in {
    val stub = SyncBackendStub.whenAnyRequest.thenRespondAdjust(basicJson)
    val wiki = WikiA("commons.wikimedia.org", stub)

    val props = Props.metadata
    val info  = wiki.imageInfo(Seq("File:Albert_Einstein_Head.jpg"), props).head

    val md: List[MetadataItem] = info.metadata
    md should have size 1
    md.head.name shouldBe "Make"
  }

  "imageInfo" should "include iiprop string in request URL" in {
    var capturedUrl = ""
    val stub = SyncBackendStub
      .whenRequestMatches { req => capturedUrl = req.uri.toString; true }
      .thenRespondAdjust(basicJson)
    val wiki = WikiA("commons.wikimedia.org", stub)

    wiki.imageInfo(Seq("File:Albert_Einstein_Head.jpg"), Props.url ++ Props.sha1)

    capturedUrl should include("iiprop=sha1%7Curl")
  }
