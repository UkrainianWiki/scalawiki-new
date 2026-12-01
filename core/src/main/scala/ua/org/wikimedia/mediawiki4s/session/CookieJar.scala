package ua.org.wikimedia.mediawiki4s.session

import java.time.Instant
import java.util.Locale
import sttp.model.Uri
import sttp.model.headers.CookieWithMeta

/** The cookies of one API endpoint. It serves exactly one URL, so it honours only what a MediaWiki
  * session needs: one cookie per name, expiry by `Max-Age` (which wins) or `Expires`, a `Domain`
  * that is the endpoint's host or a parent of it, a `Path` that covers the endpoint's path, and
  * `Secure`. `toString` names the cookies but never shows a value.
  */
private[mediawiki4s] final case class CookieJar private (
    host: String,
    path: String,
    secure: Boolean,
    cookies: Map[String, CookieJar.Stored]
):

  /** The jar after the response's `Set-Cookie` values, received at `now`. A value that does not
    * parse, has no name or does not apply to the endpoint is skipped; one that has expired removes
    * the cookie of its name.
    */
  def updated(setCookie: Seq[String], now: Instant): CookieJar =
    val live = cookies.filter((_, stored) => stored.liveAt(now))
    copy(cookies = setCookie.foldLeft(live) { (jar, value) =>
      CookieWithMeta.parse(value) match
        case Right(c) if c.name.nonEmpty && applies(c) =>
          val expires =
            c.maxAge
              .map(s => now.plusSeconds(s.max(0L).min(CookieJar.MaxAgeLimit)))
              .orElse(c.expires)
          if expires.exists(!_.isAfter(now)) then jar - c.name
          else jar.updated(c.name, CookieJar.Stored(c.value, expires))
        case _ => jar
    })

  /** The `Cookie` header value, `"a=1; b=2"` in name order; `None` when no cookie is live. */
  def header(now: Instant): Option[String] =
    val live = cookies.toVector.filter((_, stored) => stored.liveAt(now)).sortBy(_._1)
    Option.when(live.nonEmpty)(live.map((name, stored) => s"$name=${stored.value}").mkString("; "))

  def cleared: CookieJar = copy(cookies = Map.empty)

  override def toString: String =
    val names = cookies.keys.toVector.sorted.mkString(", ")
    s"CookieJar($host, $path, secure = $secure, cookies: $names)"

  private def applies(c: CookieWithMeta): Boolean =
    domainMatches(c.domain.filter(_.nonEmpty)) && pathMatches(c.path.filter(_.nonEmpty)) &&
      (secure || !c.secure)

  private def domainMatches(domain: Option[String]): Boolean = domain.forall { d =>
    val name = d.stripPrefix(".").toLowerCase(Locale.ROOT)
    name.nonEmpty && (host == name || host.endsWith("." + name))
  }

  private def pathMatches(cookiePath: Option[String]): Boolean = cookiePath.forall { p =>
    path == p || (path.startsWith(p) && (p.endsWith("/") || path.charAt(p.length) == '/'))
  }

private[mediawiki4s] object CookieJar:

  /** The longest `Max-Age` honoured, 400 days, as browsers cap it; it also keeps the arithmetic on
    * `Instant` in range.
    */
  private val MaxAgeLimit: Long = 400L * 24 * 60 * 60

  /** A cookie's value and the instant from which it is no longer sent. */
  final case class Stored(value: String, expires: Option[Instant]):
    def liveAt(now: Instant): Boolean = expires.forall(now.isBefore)
    override def toString: String = s"Stored(***, $expires)"

  /** The empty jar of the one URL it serves: that URL's host, path and scheme. */
  def forEndpoint(endpoint: Uri): CookieJar =
    CookieJar(
      endpoint.host.getOrElse("").toLowerCase(Locale.ROOT),
      endpoint.path.mkString("/", "/", ""),
      !endpoint.scheme.exists(_.equalsIgnoreCase("http")),
      Map.empty
    )
