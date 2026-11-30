package ua.org.wikimedia.mediawiki4s.model
import upickle.default._

case class RevisionsResponse(pages: List[Page], continue: Option[String])

object RevisionsResponse {
  implicit val rw: Reader[RevisionsResponse] = reader[ujson.Value].map[RevisionsResponse] { v =>
    val obj = v.obj
    // tolerate a response without "query" or "pages" (no pages), like imageinfo's parseBatch
    val pages = obj
      .get("query")
      .flatMap(_.obj.get("pages"))
      .map(_.transform(reader[List[Page]]))
      .getOrElse(Nil)
    val continue = obj.get("continue").flatMap(_.obj.get("rvcontinue")).map(_.str)
    RevisionsResponse(pages, continue)
  }
}
