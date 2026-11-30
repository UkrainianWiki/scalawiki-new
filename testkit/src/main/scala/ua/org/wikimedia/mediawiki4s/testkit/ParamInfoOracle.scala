package ua.org.wikimedia.mediawiki4s.testkit

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Flag, Multi, Single}
import ua.org.wikimedia.mediawiki4s.model.{ModuleInfo, ParameterInfo, ParameterType}

import java.util.regex.Pattern

/** Checks a request's parameters against the module descriptions of `action=paraminfo`. */
object ParamInfoOracle:

  /** Empty when every parameter and enum value exists in `modules`; else one line per violation. */
  def violations(
      action: String,
      params: Vector[(String, ParamValue)],
      modules: Seq[ModuleInfo]
  ): Vector[String] =
    actionViolations(action, modules) ++ params.flatMap((name, value) =>
      paramViolations(name, value, modules)
    )

  private def actionViolations(action: String, modules: Seq[ModuleInfo]): Vector[String] =
    modules.find(_.name == "main").flatMap(_.parameters.find(_.name == "action")) match
      case Some(p) if !p.`type`.values.contains(action) =>
        Vector(s"action '$action' is not one of the actions of the main module")
      case _ => Vector.empty

  private def paramViolations(
      name: String,
      value: ParamValue,
      modules: Seq[ModuleInfo]
  ): Vector[String] =
    val candidates = modules.flatMap(m => matching(name, m))
    if candidates.isEmpty then Vector(s"parameter '$name' is not known to any of the modules")
    else
      val each = candidates.map(valueViolations(name, value, _))
      if each.exists(_.isEmpty) then Vector.empty else each.head

  private def matching(name: String, module: ModuleInfo): Seq[ParameterInfo] =
    module.parameters.filter(p => module.prefix + p.name == name) ++
      module.templatedparameters.filter(p => template(module.prefix + p.name).matcher(name).matches)

  /** `contentformat-{slot}` becomes a pattern with `{slot}` matching any text. */
  private def template(name: String): Pattern =
    Pattern.compile(name.split("\\{[^}]*\\}", -1).map(Pattern.quote).mkString(".+"))

  private def valueViolations(name: String, value: ParamValue, p: ParameterInfo): Vector[String] =
    val sent = value match
      case Single(v) => Vector(v)
      case Multi(vs) => vs.toVector
      case Flag      => Vector.empty
    val shape = value match
      case Multi(vs) if !p.multi =>
        Vector(s"parameter '$name' is not multi-valued but got ${vs.size} values")
      case Multi(vs) if p.lowlimit.exists(vs.size > _) =>
        Vector(s"parameter '$name' takes at most ${p.lowlimit.get} values but got ${vs.size}")
      case Flag if p.`type` != ParameterType.Named("boolean") =>
        Vector(s"parameter '$name' is sent as a flag but its type is ${p.`type`.values.mkString}")
      case _ => Vector.empty
    val enumerated = p.`type` match
      case ParameterType.OneOf(options) =>
        sent.filterNot(options.contains).map(v => s"value '$v' is not an option of '$name'")
      case _ => Vector.empty
    shape ++ enumerated
