package ua.org.wikimedia.scalawiki

import org.scalatest.Tag

/** Marks tests that call a live MediaWiki API. Excluded unless SCALAWIKI_INTEGRATION=1. */
object Integration extends Tag("ua.org.wikimedia.scalawiki.Integration")
