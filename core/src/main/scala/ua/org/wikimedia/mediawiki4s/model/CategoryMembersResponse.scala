package ua.org.wikimedia.mediawiki4s.model

import upickle.default._

/** Internal model for a single API response page from list=categorymembers. Not part of the public
  * API.
  */
case class CategoryMembersResponse(members: List[CategoryMember], continue: Option[String])

object CategoryMembersResponse {

  implicit val rw: Reader[CategoryMembersResponse] =
    reader[ujson.Value].map[CategoryMembersResponse] { v =>
      val obj = v.obj
      // "query.categorymembers" holds the member array; "continue.cmcontinue" is the
      // pagination token — it lives at the top level alongside "query", not inside it.
      // an absent "query" or "categorymembers" means no members
      val members = obj
        .get("query")
        .flatMap(_.obj.get("categorymembers"))
        .map(_.transform(reader[List[CategoryMember]]))
        .getOrElse(Nil)
      val continue = obj.get("continue").flatMap(_.obj.get("cmcontinue")).map(_.str)
      CategoryMembersResponse(members, continue)
    }

}
