package ua.org.wikimedia.mediawiki4s.modules

import java.time.Instant
import java.time.temporal.ChronoUnit
import ua.org.wikimedia.mediawiki4s.*
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Flag, Multi, Single}
import ua.org.wikimedia.mediawiki4s.model.EditResult

/** The parameters of `action=edit`, in the order they were set. The token is the session's.
  * https://www.mediawiki.org/wiki/API:Edit
  */
final class EditParams private (private val entries: Vector[(String, ParamValue)]):

  private def set(name: String, value: ParamValue): EditParams =
    val at = entries.indexWhere(_._1 == name)
    new EditParams(
      if at >= 0 then entries.updated(at, name -> value) else entries :+ (name -> value)
    )

  private def flag(name: String, on: Boolean): EditParams =
    if on then set(name, Flag) else new EditParams(entries.filterNot(_._1 == name))

  private def time(name: String, at: Instant): EditParams =
    set(name, Single(at.truncatedTo(ChronoUnit.SECONDS).toString))

  def text(value: String): EditParams = set("text", Single(value))
  def summary(value: String): EditParams = set("summary", Single(value))
  def baserevid(id: Long): EditParams = set("baserevid", Single(id.toString))
  def basetimestamp(at: Instant): EditParams = time("basetimestamp", at)
  def starttimestamp(at: Instant): EditParams = time("starttimestamp", at)
  def createonly(on: Boolean = true): EditParams = flag("createonly", on)
  def nocreate(on: Boolean = true): EditParams = flag("nocreate", on)

  /** `"0"`, `"3"` or `"new"`. */
  def section(value: String): EditParams = set("section", Single(value))
  def sectiontitle(value: String): EditParams = set("sectiontitle", Single(value))
  def appendtext(value: String): EditParams = set("appendtext", Single(value))
  def prependtext(value: String): EditParams = set("prependtext", Single(value))
  def minor(on: Boolean = true): EditParams = flag("minor", on)
  def bot(on: Boolean = true): EditParams = flag("bot", on)
  def tags(values: String*): EditParams = set("tags", Multi(values))
  def md5(value: String): EditParams = set("md5", Single(value))

  def toParams: Vector[(String, ParamValue)] = entries

object EditParams:
  def apply(title: String): EditParams = new EditParams(Vector("title" -> Single(title)))

  def byPageId(pageId: Long): EditParams =
    new EditParams(Vector("pageid" -> Single(pageId.toString)))

/** Response tier: fixed (`model.EditResult`). Failures: `EditError`. */
object Edit:

  def apply(params: EditParams): ApiCall[EditResult] =
    new ApiCall[EditResult]:
      def request: ApiRequest =
        ApiRequest("edit", params.toParams, write = true, token = Some("csrf"))

      def decode(response: ApiResponse): EditResult =
        if Pipeline.isDryRun(response) then EditResult.DryRun(request)
        else read(response.body("edit"))

      override def mapError(error: WikiError): WikiError = EditError.from(error, title)

      /** The page's title when the edit is addressed by title; `None` for a page id. */
      private def title: Option[String] =
        params.toParams.collectFirst { case ("title", Single(t)) => t }

  private def read(edit: ujson.Value): EditResult =
    edit("result").str match
      case "Success" =>
        val pageId = edit("pageid").num.toLong
        val title = edit("title").str
        if edit.obj.get("nochange").exists(_.boolOpt.contains(true)) then
          EditResult.Unchanged(pageId, title)
        else
          EditResult.Saved(
            pageId,
            title,
            edit.obj.get("oldrevid").map(_.num.toLong).filter(_ != 0L),
            edit("newrevid").num.toLong,
            Instant.parse(edit("newtimestamp").str),
            edit.obj.get("new").exists(_.boolOpt.contains(true))
          )
      case other =>
        throw EditError.Other(
          ApiError(
            "edit-failure",
            s"action=edit answered result=$other",
            Some("edit"),
            data = edit
          )
        )

/** What `action=edit` can fail with, beyond the errors every request has. */
sealed abstract class EditError(message: String) extends ModuleError(message)

object EditError:
  final case class Conflict(info: String) extends EditError(s"edit conflict: $info")
  final case class AlreadyExists(info: String) extends EditError(s"page exists: $info")

  /** An edit by title of a page that must exist (`nocreate`). `title` is the page's title, both
    * when the wiki answers `missingtitle` (its own text stays reachable through `getCause`) and
    * when `wiki.pages.edit` finds no page to read. An edit by page id of a page that does not exist
    * answers `nosuchpageid`, and any `missingtitle` answer to it stays [[Other]] too, since there
    * is no title to give: do not rely on `Missing` for a page id.
    */
  final case class Missing(title: String) extends EditError(s"page missing: $title")
  final case class Protected(info: String, cascade: Boolean) extends EditError(s"protected: $info")
  final case class SpamBlacklist(info: String, matches: List[String])
      extends EditError(s"spam blacklist: $info")
  final case class AbuseFilter(code: String, info: String, filter: Option[String])
      extends EditError(s"$code: $info")
  final case class Blocked(info: String) extends EditError(s"blocked: $info")
  final case class RateLimited(attempts: Int)
      extends EditError(s"rate limited after $attempts attempts")
  final case class ReadOnly(attempts: Int) extends EditError(s"read-only after $attempts attempts")
  final case class Other(error: WikiError) extends EditError(error.getMessage):
    initCause(error)

  private val protections = Set(
    "protectedpage",
    "cascadeprotected",
    "protectedtitle",
    "protectednamespace",
    "protectednamespace-interface"
  )

  /** `Edit`'s `mapError`: the typed error for an API failure of `action=edit`; other failures stay
    * as they are. A mapped error keeps the original as its cause. `title` is the edited page's
    * title, `None` for an edit by page id.
    */
  private[mediawiki4s] def from(error: WikiError, title: Option[String]): WikiError =
    val mapped: Option[EditError] = error match
      case api: ApiError                                            => Some(fromApi(api, title))
      case RetriesExhausted(n, ApiError("ratelimited", _, _, _, _)) => Some(RateLimited(n))
      case RetriesExhausted(n, ApiError("readonly", _, _, _, _))    => Some(ReadOnly(n))
      case _                                                        => None
    mapped.fold(error) { typed =>
      if typed.getCause == null then typed.initCause(error)
      typed
    }

  private def fromApi(error: ApiError, title: Option[String]): EditError =
    val info = error.info
    error.code match
      case "editconflict" | "pagedeleted" => Conflict(info)
      case "articleexists"                => AlreadyExists(info)
      case "missingtitle"                 => title.fold(Other(error))(Missing(_))
      case code if protections(code)      => Protected(info, cascade = code == "cascadeprotected")
      case "spamblacklist"                =>
        val matches = error.data.objOpt
          .flatMap(_.get("spamblacklist"))
          .flatMap(_.objOpt)
          .flatMap(_.get("matches"))
          .flatMap(_.arrOpt)
          .fold(List.empty[String])(_.toList.flatMap(_.strOpt))
        SpamBlacklist(info, matches)
      case code if code.startsWith("abusefilter-") =>
        val filter = error.data.objOpt
          .flatMap(_.get("abusefilter"))
          .flatMap(_.objOpt)
          .flatMap(_.get("id"))
          .map {
            case ujson.Str(s)              => s
            case ujson.Num(n) if n.isWhole => n.toLong.toString
            case other                     => ujson.write(other)
          }
        AbuseFilter(code, info, filter)
      case "blocked" | "autoblocked" => Blocked(info)
      case _                         => Other(error)
