package ua.org.wikimedia.scalawiki.model
import ujson.Obj
import upickle.default._

case class RevisionsResponse(pages: List[Page], continue: Option[String])

object RevisionsResponse {
  implicit val rw: Reader[RevisionsResponse] = reader[ujson.Value].map[RevisionsResponse] {
    case Obj(obj) =>
      val pages = obj("query")("pages").transform(reader[List[Page]])
      val continue = obj.get("continue").flatMap(_.obj.get("rvcontinue")).map(_.str)
      RevisionsResponse(pages, continue)
  }
}
