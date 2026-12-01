package ua.org.wikimedia.mediawiki4s.query

import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.compiletime.testing.{typeCheckErrors, typeChecks}

class FieldsSpec extends AnyFlatSpec with Matchers:

  private def o(pairs: (String, ujson.Value)*): ujson.Obj = ujson.Obj.from(pairs)
  private val t = Instant.parse("2026-01-01T00:00:00Z")

  private val user = Fields.optional[String]("user")

  "a field" should "take its gate and key from its label" in {
    (user.labels, user.values) shouldBe (Vector("user"), Set("user"))
    user.decode(o("user" -> "ExampleUser")).user shouldBe Some("ExampleUser")
  }

  "optional" should "be None for an absent and for a null key" in {
    user.decode(o()).user shouldBe None
    user.decode(o("user" -> ujson.Null)).user shouldBe None
  }

  "required" should "fail naming the label when the key is absent" in {
    intercept[NoSuchElementException](
      Fields.required[Long]("revid", Gate.anyOf("ids")).decode(o())
    ).getMessage should include("revid")
  }

  "flag" should "be true only for a present key that is not false" in {
    val f = Fields.flag("minor", Gate.anyOf("flags"))
    f.decode(o("minor" -> true)).minor shouldBe true
    f.decode(o()).minor shouldBe false
    f.decode(o("minor" -> false)).minor shouldBe false
  }

  "a renamed field" should "read its key and keep its label" in {
    val b = Fields.optional[Long]("bytes", Gate.anyOf("size"), "size")
    b.decode(o("size" -> 7)).bytes shouldBe Some(7L)
    b.values shouldBe Set("size")
  }

  "++" should "join several fields of one prop" in {
    val ids = Fields.required[Long]("revid", Gate.anyOf("ids")) ++
      Fields.optional[Long]("parentid", Gate.anyOf("ids"))
    (ids.values, ids.labels) shouldBe (Set("ids"), Vector("revid", "parentid"))
    val r = ids.decode(o("revid" -> 5))
    (r.revid, r.parentid) shouldBe (5L, None)
  }

  "a field gated by either of two props" should "add the first only when neither is selected" in {
    val hidden = Fields.flag("userhidden", Gate.anyOf("user", "userid"))
    val uid = Fields.optional[Long]("userid")
    hidden.values shouldBe Set("user")
    (uid ++ hidden).values shouldBe Set("userid")
    (hidden ++ uid).values shouldBe Set("userid")
  }

  "an always-present field" should "add no prop value" in {
    Fields.optional[String]("contentmodel", Gate.Always).values shouldBe empty
  }

  "computed" should "take its type from the reader" in {
    val c: Fields["content" *: EmptyTuple, Option[String] *: EmptyTuple] =
      Fields.computed("content", Gate.anyOf("content"))(r =>
        r.value.get("slots").map(_("main")("content").str)
      )
    c.decode(o("slots" -> o("main" -> o("content" -> "x")))).content shouldBe Some("x")
  }

  "FieldReader" should "read instants, vectors, maps and upickle types" in {
    Fields
      .required[Instant]("timestamp")
      .decode(o("timestamp" -> "2026-01-01T00:00:00Z"))
      .timestamp shouldBe t
    Fields
      .optional[Vector[String]]("tags")
      .decode(o("tags" -> ujson.Arr("a", "b")))
      .tags shouldBe Some(Vector("a", "b"))
    Fields
      .optional[Map[String, Int]]("counts")
      .decode(o("counts" -> o("a" -> 1)))
      .counts shouldBe Some(Map("a" -> 1))
  }

  "merge" should "fill optionals, or flags and keep the earlier required value" in {
    val f = Fields.optional[String]("a") ++ Fields.flag("b", Gate.Always) ++
      Fields.required[Long]("c")
    val m = f.merge(f.decode(o("c" -> 1)), f.decode(o("a" -> "x", "b" -> true, "c" -> 2)))
    (m.a, m.b, m.c) shouldBe (Some("x"), true, 1L)
  }

  "selecting a field twice" should "not compile and name the field" in {
    typeCheckErrors(
      """Fields.optional[String]("user") ++ Fields.optional[Long]("userid") ++ Fields.optional[String]("user")"""
    ).map(_.message) shouldBe List("selected twice: user. A field or prop may be selected once.")
  }

  "reading a field that was not selected" should "not compile" in {
    typeCheckErrors(
      """Fields.optional[String]("user").decode(ujson.Obj()).comment"""
    ).head.message should include("value comment is not a member of")
  }

  "a reserved label" should "be rejected when the field is defined" in {
    an[IllegalArgumentException] should be thrownBy Fields.optional[Long]("size")
    Fields.Reserved should contain allOf ("size", "head", "map")
    typeChecks("""Fields.optional[String]("user").decode(ujson.Obj()).size""") shouldBe true
  }
