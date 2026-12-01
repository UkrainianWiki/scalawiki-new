package ua.org.wikimedia.mediawiki4s.model

import upickle.default.*

/** One protection of a page. `expiry` is a timestamp or `"infinity"`; `source` names the page a
  * cascading protection comes from.
  */
final case class Protection(
    `type`: String,
    level: String,
    expiry: String,
    cascade: Boolean = false,
    source: Option[String] = None
)

object Protection:
  given Reader[Protection] = reader[ujson.Value].map { value =>
    val obj = value.obj
    Protection(
      obj("type").str,
      obj("level").str,
      obj("expiry").str,
      obj.get("cascade").exists(_.boolOpt.contains(true)),
      obj.get("source").flatMap(_.strOpt)
    )
  }
