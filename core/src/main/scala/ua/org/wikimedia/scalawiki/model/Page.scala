package ua.org.wikimedia.scalawiki.model

import upickle.default._

case class Page(
    pageid: Long,
    ns: Int,
    title: String,
    revisions: List[Revision] = Nil
)

object Page {
  implicit val rw: Reader[Page] = macroR[Page]
}
