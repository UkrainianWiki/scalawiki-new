package ua.org.wikimedia.scalawiki

/** An error reported by the MediaWiki API in the response body (`{"error": {...}}`). */
final case class ApiError(code: String, info: String) extends RuntimeException(s"$code: $info")
