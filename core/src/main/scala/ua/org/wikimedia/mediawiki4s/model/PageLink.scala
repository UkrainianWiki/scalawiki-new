package ua.org.wikimedia.mediawiki4s.model

import upickle.default.*

/** A page a page links to, transcludes or uses as a file: its namespace and prefixed title. */
final case class PageLink(ns: Int, title: String)

object PageLink:
  given Reader[PageLink] = macroR[PageLink]
