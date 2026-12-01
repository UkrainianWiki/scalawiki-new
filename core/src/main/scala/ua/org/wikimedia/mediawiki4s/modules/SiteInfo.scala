package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.title

/** The parameters of `meta=siteinfo`. https://www.mediawiki.org/wiki/API:Siteinfo
  */
final class SiteInfoParams private (private val entries: Vector[(String, ParamValue)]):

  /** `siprop`: the sections to return. */
  def prop(values: String*): SiteInfoParams =
    val at = entries.indexWhere(_._1 == "siprop")
    val entry = "siprop" -> Multi(values)
    new SiteInfoParams(if at >= 0 then entries.updated(at, entry) else entries :+ entry)

  def toParams: Vector[(String, ParamValue)] = entries

object SiteInfoParams:
  def apply(): SiteInfoParams = new SiteInfoParams(Vector.empty)

/** Response tier: fixed (`title.SiteInfo`). */
object SiteInfo:

  val DefaultProps: Seq[String] =
    Seq("general", "namespaces", "namespacealiases", "interwikimap", "extensions")

  def apply(params: SiteInfoParams): ApiCall[title.SiteInfo] =
    ApiCall(ApiRequest("query", ("meta" -> Single("siteinfo")) +: params.toParams)) { response =>
      title.SiteInfo.fromJson(response.body("query").obj)
    }

  def apply(): ApiCall[title.SiteInfo] = apply(SiteInfoParams().prop(DefaultProps*))
