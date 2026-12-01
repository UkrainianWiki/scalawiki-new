package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.model
import upickle.default.reader

/** The parameters of `action=paraminfo`. https://www.mediawiki.org/wiki/API:Paraminfo
  */
final class ParamInfoParams private (private val entries: Vector[(String, ParamValue)]):

  def helpformat(value: String): ParamInfoParams =
    val at = entries.indexWhere(_._1 == "helpformat")
    val entry = "helpformat" -> Single(value)
    new ParamInfoParams(if at >= 0 then entries.updated(at, entry) else entries :+ entry)

  def toParams: Vector[(String, ParamValue)] = entries

object ParamInfoParams:
  /** Module paths such as `main` or `query+categorymembers`. */
  def apply(modules: String*): ParamInfoParams =
    new ParamInfoParams(Vector("modules" -> Multi(modules)))

/** Response tier: fixed (`model.ParamInfo`). */
object ParamInfo:
  private val decoder = reader[model.ParamInfo]

  def apply(params: ParamInfoParams): ApiCall[model.ParamInfo] =
    ApiCall(ApiRequest("paraminfo", params.toParams))(response => response.body.transform(decoder))

  def apply(modules: String*): ApiCall[model.ParamInfo] =
    apply(ParamInfoParams(modules*).helpformat("none"))
