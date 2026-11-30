package ua.org.wikimedia.mediawiki4s.model
import upickle.default._

case class Revision(
    revid: Long,
    parentid: Option[Long] = None,
    user: String = "",
    userid: Long = 0,
    timestamp: String = "",
    comment: String = "",
    content: Option[String] = None
)

object Revision {
  implicit val rw: Reader[Revision] = reader[ujson.Value].map[Revision] { v =>
    val obj = v.obj
    Revision(
      revid = obj("revid").num.toLong,
      parentid = obj.get("parentid").map(_.num.toLong),
      user = obj.get("user").map(_.str).getOrElse(""),
      userid = obj.get("userid").map(_.num.toLong).getOrElse(0L),
      timestamp = obj.get("timestamp").map(_.str).getOrElse(""),
      comment = obj.get("comment").map(_.str).getOrElse(""),
      content = obj.get("slots").flatMap(_.obj.get("main")).flatMap(_.obj.get("content")).map(_.str)
    )
  }
}
