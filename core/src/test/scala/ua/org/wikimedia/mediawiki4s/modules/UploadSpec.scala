package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.*
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Flag, Multi, Single}
import ua.org.wikimedia.mediawiki4s.model.{UploadResult, UploadWarning}
import ua.org.wikimedia.mediawiki4s.model.UploadWarning.*
import ua.org.wikimedia.mediawiki4s.testkit.Fixtures

class UploadSpec extends AnyFlatSpec with Matchers:

  private val p = UploadParams().filename("Example.png")
  private val bytes = Array.tabulate[Byte](600)(_.toByte)

  private def response(body: String) = ApiResponse(ujson.read(body), Nil, None, false)
  private def fixture(name: String) = response(Fixtures.load("upload", name))

  private val six: List[UploadWarning] = List(
    Exists("Example.png"),
    Duplicate(List("Other.png", "Third.png")),
    WasDeleted("Example.png"),
    BadFilename("Example_file.png"),
    NoChange,
    Other("large-file", "[100,200]")
  )

  "contentType" should "come from the extension, whatever its case, and fall back to octet-stream" in {
    Seq("Example.png", "photo.JPG", "a.b.svg", "scan.djvu", "clip.webm")
      .map(Upload.contentType) shouldBe
      Seq("image/png", "image/jpeg", "image/svg+xml", "image/vnd.djvu", "video/webm")
    Seq("README", "data.bin").map(Upload.contentType) shouldBe
      Seq("application/octet-stream", "application/octet-stream")
  }

  "UploadParams" should "yield wire names in call order" in {
    UploadParams()
      .filename("Example.png")
      .comment("c")
      .text("t")
      .tags("a")
      .ignorewarnings()
      .filekey("k")
      .stash()
      .filesize(2500)
      .offset(1024)
      .toParams shouldBe Vector(
      "filename" -> Single("Example.png"),
      "comment" -> Single("c"),
      "text" -> Single("t"),
      "tags" -> Multi(Seq("a")),
      "ignorewarnings" -> Flag,
      "filekey" -> Single("k"),
      "stash" -> Flag,
      "filesize" -> Single("2500"),
      "offset" -> Single("1024")
    )
  }

  it should "replace a parameter in place and remove a flag that is turned off" in {
    UploadParams()
      .filename("Example.png")
      .ignorewarnings()
      .offset(0)
      .stash()
      .offset(1024)
      .ignorewarnings(false)
      .stash(false)
      .toParams shouldBe Vector("filename" -> Single("Example.png"), "offset" -> Single("1024"))
  }

  "Upload" should "build three kinds of request, all posted writes with a csrf token" in {
    val file = Upload.file(p, bytes, "image/png").request
    val chunk = Upload.chunk(p, bytes).request
    val publish = Upload.publish(p).request
    file.files.map(f => (f.name, f.fileName, f.contentType)) shouldBe
      Vector(("file", "Example.png", "image/png"))
    chunk.files.map(f => (f.name, f.fileName, f.contentType)) shouldBe
      Vector(("chunk", "Example.png", "application/octet-stream"))
    publish.files shouldBe empty
    Seq(file, chunk, publish).map(r => (r.action, r.post, r.write, r.token)) shouldBe
      Seq.fill(3)(("upload", true, true, Some("csrf")))
  }

  it should "send only its own file part, whatever file parts the params carry" in {
    val carrying = p.file("Other.png", "image/png", bytes).chunk("Other.png", "image/png", bytes)
    Upload
      .file(carrying, bytes, "image/gif")
      .request
      .files
      .map(f => (f.name, f.contentType)) shouldBe
      Vector(("file", "image/gif"))
    Upload.chunk(carrying, bytes).request.files.map(_.name) shouldBe Vector("chunk")
    Upload.publish(carrying).request.files shouldBe empty
  }

  it should "show a file part's name and size, never its bytes" in {
    val secret = "not-a-real-secret".getBytes("UTF-8")
    val shown = Upload.file(p, secret, "text/plain").request.toString
    shown should include("FilePart(file, Example.png, text/plain, 17 bytes)")
    shown should not include "not-a-real-secret"
  }

  it should "decode success, with the file's addresses" in {
    Upload.file(p, bytes, "image/png").decode(fixture("success")) shouldBe UploadResult.Uploaded(
      "Example.png",
      Some("https://example.org/images/a/a9/Example.png"),
      Some("https://example.org/wiki/File:Example.png"),
      Some("0000000000000000000000000000000000000001"),
      Nil
    )
  }

  it should "decode success without imageinfo, and the warnings that were ignored" in {
    val body =
      """{"upload":{"result":"Success","filename":"Example.png","warnings":{"exists":"Example.png"}}}"""
    Upload.publish(p).decode(response(body)) shouldBe
      UploadResult.Uploaded("Example.png", None, None, None, List(Exists("Example.png")))
  }

  it should "decode warnings as values, in order, keeping the file key" in {
    Upload.file(p, bytes, "image/png").decode(fixture("warning")) shouldBe
      UploadResult.Warnings(six, Some("1example.abc.42.png"))
  }

  it should "read a listed warning of another shape as Other" in {
    val body =
      """{"upload":{"result":"Warning","warnings":{"exists":7,"duplicate":["A.png",3],"badfilename":null}}}"""
    Upload.publish(p).decode(response(body)) shouldBe UploadResult.Warnings(
      List(Other("exists", "7"), Other("duplicate", "[\"A.png\",3]"), Other("badfilename", "null")),
      None
    )
  }

  it should "decode the three chunk answers and drop the file key of a chunk warning" in {
    val chunk = Upload.chunk(p, bytes)
    chunk.decode(
      response("""{"upload":{"result":"Continue","offset":1024,"filekey":"1chunk.abc.42.png"}}""")
    ) shouldBe Upload.ChunkResult.Continue(1024, "1chunk.abc.42.png")
    chunk.decode(
      response("""{"upload":{"result":"Success","filekey":"1chunk.abc.42.png"}}""")
    ) shouldBe Upload.ChunkResult.Stashed("1chunk.abc.42.png")
    chunk.decode(fixture("warning")) shouldBe Upload.ChunkResult.Warnings(six)
  }

  it should "fail with DecodeError on an unknown result" in {
    val poll = response("""{"upload":{"result":"Poll","stage":"queued"}}""")
    a[DecodeError] should be thrownBy Upload.file(p, bytes, "image/png").decode(poll)
    a[DecodeError] should be thrownBy Upload.publish(p).decode(poll)
    a[DecodeError] should be thrownBy Upload.chunk(p, bytes).decode(poll)
  }

  it should "decode the dry-run marker as DryRun, never as an answer" in {
    val call = Upload.file(p, bytes, "image/png")
    val marker = Pipeline.dryRunResponse(call.request)
    call.decode(marker) shouldBe UploadResult.DryRun(call.request)
    val chunk = Upload.chunk(p, bytes)
    chunk.decode(Pipeline.dryRunResponse(chunk.request)) shouldBe
      Upload.ChunkResult.DryRun(chunk.request)
  }

  "UploadOptions" should "reject a chunk size below 1024" in {
    an[IllegalArgumentException] should be thrownBy UploadOptions(chunkSize = 1023)
    UploadOptions().chunkSize shouldBe 1048576
    UploadOptions(chunkSize = 1024).chunkSize shouldBe 1024
  }
