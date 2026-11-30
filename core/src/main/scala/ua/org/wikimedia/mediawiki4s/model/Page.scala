package ua.org.wikimedia.mediawiki4s.model

import upickle.default._

/** A page of a `prop=revisions` query. A missing page id comes back without a title, so `title` is
  * then empty.
  */
case class Page(
    pageid: Option[Long] = None,
    ns: Option[Int] = None,
    title: String = "",
    revisions: List[Revision] = Nil,
    missing: Boolean = false,
    invalid: Boolean = false
)

object Page {
  implicit val rw: Reader[Page] = macroR[Page]
}
