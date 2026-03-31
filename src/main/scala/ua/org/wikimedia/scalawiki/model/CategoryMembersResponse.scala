package ua.org.wikimedia.scalawiki.model

import ujson.Obj
import upickle.default._

/** Internal model for a single API response page from list=categorymembers.
 * Not part of the public API.
 */
case class CategoryMembersResponse(members: List[CategoryMember], continue: Option[String])

object CategoryMembersResponse {

  implicit val rw: Reader[CategoryMembersResponse] =
    reader[ujson.Value].map[CategoryMembersResponse] {
      case Obj(obj) =>
        // "query.categorymembers" holds the member array; "continue.cmcontinue" is the
        // pagination token — it lives at the top level alongside "query", not inside it.
        val members  = obj("query")("categorymembers").transform(reader[List[CategoryMember]])
        val continue = obj.get("continue").flatMap(_.obj.get("cmcontinue")).map(_.str)
        CategoryMembersResponse(members, continue)
    }

}