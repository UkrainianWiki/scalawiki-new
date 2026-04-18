package ua.org.wikimedia.scalawiki.action.imageinfo.c

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.Backend
import sttp.client4.testing.SyncBackendStub
import ua.org.wikimedia.scalawiki.{HttpClient, Site, TestFixtures}
import ua.org.wikimedia.scalawiki.model.imageinfo.*
import ua.org.wikimedia.scalawiki.model.imageinfo.c.Props

class ImageInfoSpec extends AnyFlatSpec with Matchers:

  private class WikiC[F[_]](override val host: String, override val backend: Backend[F])
      extends HttpClient[F]
      with Site
      with ImageInfoModule[F]

  private val basicJson = TestFixtures.loadFixture("/imageinfo", "basic")

  "imageInfo" should "expose requested fields via named tuple data field" in {
    val stub = SyncBackendStub.whenAnyRequest.thenRespondAdjust(basicJson)
    val wiki = WikiC("commons.wikimedia.org", stub)

    val props = Props.url ++ Props.user ++ Props.timestamp
    val info  = wiki.imageInfo(Seq("File:Albert_Einstein_Head.jpg"), props).head

    val u: String  = info.data.user
    u shouldBe "Dcoetzee"

    val ts: String = info.data.timestamp
    ts shouldBe "2014-06-17T00:42:23Z"

    val url: UrlInfo = info.data.urlInfo
    url.url should include("Albert_Einstein_Head.jpg")
  }

  "imageInfo" should "support combined props with numeric types" in {
    val stub = SyncBackendStub.whenAnyRequest.thenRespondAdjust(basicJson)
    val wiki = WikiC("commons.wikimedia.org", stub)

    val props = Props.userid ++ Props.bitdepth ++ Props.size
    val info  = wiki.imageInfo(Seq("File:Albert_Einstein_Head.jpg"), props).head

    val uid: Long    = info.data.userid
    uid shouldBe 20293L

    val bd: Int      = info.data.bitDepth
    bd shouldBe 8

    val sz: SizeInfo = info.data.sizeInfo
    sz.width shouldBe 255
  }

  "imageInfo" should "parse metadata list" in {
    val stub = SyncBackendStub.whenAnyRequest.thenRespondAdjust(basicJson)
    val wiki = WikiC("commons.wikimedia.org", stub)

    val info = wiki.imageInfo(Seq("File:Albert_Einstein_Head.jpg"), Props.metadata).head
    val md: List[MetadataItem] = info.data.metadata
    md should have size 1
    md.head.name shouldBe "Make"
  }

  "imageInfo" should "include iiprop string in request URL" in {
    var capturedUrl = ""
    val stub = SyncBackendStub
      .whenRequestMatches { req => capturedUrl = req.uri.toString; true }
      .thenRespondAdjust(basicJson)
    val wiki = WikiC("commons.wikimedia.org", stub)

    wiki.imageInfo(Seq("File:Albert_Einstein_Head.jpg"), Props.url ++ Props.sha1)
    capturedUrl should include("iiprop=")
  }
