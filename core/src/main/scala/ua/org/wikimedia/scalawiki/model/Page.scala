package ua.org.wikimedia.scalawiki.model

import upickle.default._

case class Page(
    pageid: Option[Long] = None,
    ns: Option[Int] = None,
    title: String,
    revisions: List[Revision] = Nil,
    missing: Boolean = false,
    invalid: Boolean = false
)

object Page {
  implicit val rw: Reader[Page] = macroR[Page]
}
