package ua.org.wikimedia.mediawiki4s.api

import java.net.URLEncoder
import java.time.Instant
import java.nio.charset.StandardCharsets
import scala.util.Try
import ua.org.wikimedia.mediawiki4s.{
  ApiError,
  ApiMessage,
  DecodeError,
  HttpError,
  WikiConfig,
  WikiError
}
import ua.org.wikimedia.mediawiki4s.api.ParamValue.*

private[mediawiki4s] object Pipeline:

  /** Actions that never carry `maxlag`. */
  val NoMaxLagActions: Set[String] = Set("paraminfo", "login", "clientlogin", "logout")

  /** The longest URL-encoded form that is still sent as a GET. */
  val MaxGetBytes: Int = 2000

  enum Transport:
    case Get, PostForm, PostMultipart

  private val Separator = '\u001f'

  private val FixedNames: Set[String] =
    Set("action", "format", "formatversion", "errorformat", "maxlag")

  def encodeValue(value: ParamValue): String = value match
    case Single(v) => v
    case Flag      => ""
    case Multi(vs) =>
      if vs.exists(_.indexOf(Separator) >= 0) then
        throw new IllegalArgumentException("a multi-value must not contain U+001F")
      else if vs.exists(_.contains("|")) then vs.map(Separator.toString + _).mkString
      else vs.mkString("|")

  private def isMetaOnly(request: ApiRequest): Boolean =
    val names = request.params.map(_._1).toSet
    request.action == "query" && names("meta") && !Seq("prop", "list", "generator").exists(names)

  def fixedParams(request: ApiRequest, config: WikiConfig): Vector[(String, ParamValue)] =
    val base = Vector[(String, ParamValue)](
      "format" -> Single("json"),
      "formatversion" -> Single("2"),
      "errorformat" -> Single("plaintext")
    )
    config.maxLag match
      case Some(n) if !NoMaxLagActions(request.action) && !isMetaOnly(request) =>
        base :+ ("maxlag" -> Single(n.toString))
      case _ => base

  def encode(request: ApiRequest, config: WikiConfig): Vector[(String, String)] =
    request.token.foreach { t =>
      if !request.params.exists(_._1 == "token") then
        throw new IllegalArgumentException(s"token type '$t' is not resolved yet")
    }
    val caller = request.params.filterNot((name, _) => FixedNames(name))
    ("action" -> request.action) +:
      (caller ++ fixedParams(request, config)).map((name, value) => name -> encodeValue(value))

  def transport(request: ApiRequest, encoded: Vector[(String, String)]): Transport =
    if request.files.nonEmpty then Transport.PostMultipart
    else if request.post || request.write || urlEncodedLength(encoded) > MaxGetBytes then
      Transport.PostForm
    else Transport.Get

  private def urlEncodedLength(encoded: Vector[(String, String)]): Int =
    def enc(s: String) = URLEncoder.encode(s, StandardCharsets.UTF_8)
    encoded.map((k, v) => s"${enc(k)}=${enc(v)}").mkString("&").length

  private def message(value: ujson.Value): ApiMessage =
    ApiMessage(
      value.obj.get("code").flatMap(_.strOpt).getOrElse(""),
      value.obj.get("text").flatMap(_.strOpt).getOrElse(""),
      value.obj.get("module").flatMap(_.strOpt),
      value.obj.getOrElse("data", ujson.Null)
    )

  private def messages(value: Option[ujson.Value]): List[ApiMessage] = value match
    case Some(ujson.Arr(items)) => items.iterator.filter(_.objOpt.isDefined).map(message).toList
    case _                      => Nil

  /** Turns an HTTP answer into a response or the error it carries. */
  def decode(
      status: Int,
      retryAfter: Option[String],
      body: String,
      now: Instant
  ): Either[WikiError, ApiResponse] =
    if status < 200 || status > 299 then
      Left(HttpError(status, retryAfter.flatMap(HttpError.parseRetryAfter(_, now)), body))
    else
      Try(ujson.read(body)).toEither match
        case Left(cause)            => Left(DecodeError("the response is not JSON", cause))
        case Right(json: ujson.Obj) => Right(json).flatMap(fromObject)
        case Right(_)               =>
          Left(DecodeError("the response is not a JSON object", new IllegalArgumentException(body)))

  private def fromObject(json: ujson.Obj): Either[WikiError, ApiResponse] =
    val errors = messages(json.value.get("errors"))
    val legacy = json.value.get("error").flatMap(_.objOpt)
    errors match
      case first :: rest =>
        Left(ApiError(first.code, first.text, first.module, first.data, rest))
      case Nil if legacy.isDefined =>
        val e = legacy.get
        Left(
          ApiError(
            e.get("code").flatMap(_.strOpt).getOrElse(""),
            e.get("info").flatMap(_.strOpt).getOrElse("")
          )
        )
      case Nil =>
        Right(
          ApiResponse(
            json,
            messages(json.value.get("warnings")),
            json.value.get("continue").flatMap(_.objOpt).map(o => Continuation.fromJson(o)),
            json.value.get("batchcomplete").contains(ujson.True)
          )
        )
