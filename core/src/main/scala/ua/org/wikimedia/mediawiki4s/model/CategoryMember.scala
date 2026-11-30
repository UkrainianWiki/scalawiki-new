package ua.org.wikimedia.mediawiki4s.model

import upickle.default._

case class CategoryMember(pageid: Long, ns: Int, title: String)

object CategoryMember {
  implicit val rw: Reader[CategoryMember] = macroR[CategoryMember]
}
