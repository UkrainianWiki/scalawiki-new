package ua.org.wikimedia.mediawiki4s

/** An error reported by the MediaWiki API in the response body (`{"error": {...}}`). */
final case class ApiError(code: String, info: String) extends RuntimeException(s"$code: $info")
  
