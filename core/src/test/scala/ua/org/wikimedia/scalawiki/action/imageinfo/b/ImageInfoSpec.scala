package ua.org.wikimedia.scalawiki.action.imageinfo.b

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.Backend
import sttp.client4.testing.SyncBackendStub
import ua.org.wikimedia.scalawiki.{HttpClient, Site, TestFixtures}
import ua.org.wikimedia.scalawiki.model.imageinfo.*
import ua.org.wikimedia.scalawiki.model.imageinfo.b.{Props, HasProp, UserTag, UrlTag, SizeTag, TimestampTag, Sha1Tag, UserIdTag, BitDepthTag, MetadataTag}

class ImageInfoSpec extends AnyFlatSpec with Matchers:

  private class WikiB[F[_]](override val host: String, override val backend: Backend[F])
      extends HttpClient[F]
      with Site
      with ImageInfoModule[F]

  private val basicJson = TestFixtures.loadFixture("/imageinfo", "basic")

  "imageInfo" should "give evidence-gated access to requested props" in {
    val stub = SyncBackendStub.whenAnyRequest.thenRespondAdjust(basicJson)
    val wiki = WikiB("commons.wikimedia.org", stub)

    val props = Props.url ++ Props.user ++ Props.timestamp ++ Props.size
    val info  = wiki.imageInfo(Seq("File:Albert_Einstein_Head.jpg"), props).head

    info.user shouldBe "Dcoetzee"
    info.timestamp shouldBe "2014-06-17T00:42:23Z"
    info.urlInfo.url should include("Albert_Einstein_Head.jpg")
    info.sizeInfo.width shouldBe 255
  }

  "imageInfo" should "parse userid (Long) and bitdepth (Int)" in {
    val stub = SyncBackendStub.whenAnyRequest.thenRespondAdjust(basicJson)
    val wiki = WikiB("commons.wikimedia.org", stub)

    val props = Props.userid ++ Props.bitdepth
    val info  = wiki.imageInfo(Seq("File:Albert_Einstein_Head.jpg"), props).head

    info.userid shouldBe 20293L
    info.bitDepth shouldBe 8
  }

  "imageInfo" should "parse metadata list" in {
    val stub = SyncBackendStub.whenAnyRequest.thenRespondAdjust(basicJson)
    val wiki = WikiB("commons.wikimedia.org", stub)

    val info = wiki.imageInfo(Seq("File:Albert_Einstein_Head.jpg"), Props.metadata).head
    info.metadata should have size 1
    info.metadata.head.name shouldBe "Make"
  }

  "imageInfo" should "include iiprop string in request URL" in {
    var capturedUrl = ""
    val stub = SyncBackendStub
      .whenRequestMatches { req => capturedUrl = req.uri.toString; true }
      .thenRespondAdjust(basicJson)
    val wiki = WikiB("commons.wikimedia.org", stub)

    wiki.imageInfo(Seq("File:Albert_Einstein_Head.jpg"), Props.url ++ Props.sha1)
    capturedUrl should include("iiprop=")
    capturedUrl should include("url")
    capturedUrl should include("sha1")
  }
