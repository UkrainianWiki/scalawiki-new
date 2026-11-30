package ua.org.wikimedia.scalawiki.model

import ujson.{Arr, Str}
import upickle.default._

case class ParamInfo(
    helpformat: String,
    modules: List[ModuleInfo]
)

object ParamInfo {
  val paraminfoFieldR: Reader[ParamInfo] = macroR[ParamInfo]

  implicit val paraminfoR: Reader[ParamInfo] =
    reader[ujson.Value].map[ParamInfo] { v =>
      val obj = v.obj
      obj("paraminfo").transform(paraminfoFieldR)
    }
}

case class ModuleInfo(
    name: String,
    classname: String,
    path: String,
    prefix: String,
    source: String,
    sourcename: String,
    licensetag: String,
    licenselink: String,
    helpurls: List[String],
    parameters: List[ParameterInfo]
)

object ModuleInfo {
  implicit val moduleInfoR: Reader[ModuleInfo] = macroR[ModuleInfo]
}

case class ParameterInfo(
    index: Int,
    name: String,
    `type`: ParameterType, // or String
    required: Boolean,
    default: Option[String] = None,
    multi: Boolean,
    lowlimit: Option[Int] = None,
    highlimit: Option[Int] = None,
    limit: Option[Int] = None
)

object ParameterInfo {
  implicit val parameterInfoR: Reader[ParameterInfo] = macroR[ParameterInfo]
}

case class ParameterType(values: List[String])

object ParameterType {
  implicit val parameterTypeReader: Reader[ParameterType] =
    reader[ujson.Value].map[ParameterType] {
      case Arr(arr) => ParameterType(arr.map(_.toString).toList)
      case Str(str) => ParameterType(List(str))
      case other    => throw new IllegalArgumentException(s"Unexpected parameter type: $other")
    }
}
