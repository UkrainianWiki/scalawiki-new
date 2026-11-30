package ua.org.wikimedia.mediawiki4s.api

sealed trait ParamValue

object ParamValue:
  final case class Single(value: String) extends ParamValue

  /** Sent pipe-joined; with the U+001F separator form when any value contains `|`. */
  final case class Multi(values: Seq[String]) extends ParamValue

  /** A boolean parameter that is on. Off, and an absent optional, are expressed by omission. */
  case object Flag extends ParamValue

final case class FilePart(name: String, fileName: String, contentType: String, bytes: Array[Byte])

final case class ApiRequest(
    action: String,
    params: Vector[(String, ParamValue)] = Vector.empty,
    files: Vector[FilePart] = Vector.empty,
    post: Boolean = false,
    write: Boolean = false,
    token: Option[String] = None
):

  /** Replaces a parameter of the same name in place, else appends it. */
  def param(name: String, value: ParamValue): ApiRequest =
    val at = params.indexWhere(_._1 == name)
    if at >= 0 then copy(params = params.updated(at, name -> value))
    else copy(params = params :+ (name -> value))

  /** `None` omits the parameter. */
  def param(name: String, value: Option[ParamValue]): ApiRequest =
    value.fold(this)(param(name, _))

  /** `false` omits the parameter. */
  def flag(name: String, on: Boolean): ApiRequest =
    if on then param(name, ParamValue.Flag) else this

  /** Sets every key of the continuation as a single-valued parameter. */
  def continued(continuation: Continuation): ApiRequest =
    continuation.params.foldLeft(this) { case (request, (key, value)) =>
      request.param(key, ParamValue.Single(value))
    }

object ApiRequest:
  def apply(action: String, params: (String, ParamValue)*): ApiRequest =
    new ApiRequest(action, params.toVector)
