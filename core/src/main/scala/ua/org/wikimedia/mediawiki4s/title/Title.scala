package ua.org.wikimedia.mediawiki4s.title

/** A parsed page title. `text` has spaces, no namespace prefix and no fragment. */
final case class Title(
    ns: Int,
    text: String,
    fragment: Option[String] = None,
    interwiki: Option[String] = None
)

/** Why a string is no title. */
enum TitleError:
  case Empty
  case IllegalCharacter(char: Char)
  case TooLong(bytes: Int)
