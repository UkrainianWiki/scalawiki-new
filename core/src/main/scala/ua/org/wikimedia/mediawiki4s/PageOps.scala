package ua.org.wikimedia.mediawiki4s

import java.text.Normalizer
import java.time.Instant
import scala.util.control.NonFatal
import ua.org.wikimedia.mediawiki4s.api.{Batch, Pager}
import ua.org.wikimedia.mediawiki4s.modules.Revisions
import ua.org.wikimedia.mediawiki4s.query.{GeneratorModule, PageResult}
import ua.org.wikimedia.mediawiki4s.query.PageResult.*

/** The text of a page's current revision. */
final case class PageText(
    pageId: Long,
    title: String,
    revId: Long,
    timestamp: Instant,
    content: String
)

/** A page's current revision. */
final case class PageRevision(pageId: Long, title: String, revId: Long, timestamp: Instant)

/** Common page reads, each one query of [[Wiki.query]] with its results mapped. */
final class PageOps[F[_]] private[mediawiki4s] (wiki: Wiki[F]):

  private val monad = wiki.monad

  /** The text of `title`'s current revision; `None` when the page has no local text. A title that
    * names no local page (invalid, special or on another wiki) fails with
    * `ApiError("invalidtitle")`. No `redirects` is sent: a redirect page gives its own text
    * (`#REDIRECT [[…]]`).
    */
  def text(title: String): F[Option[PageText]] =
    monad.flatMap(texts(Seq(title)).take(1)) { results =>
      results.headOption match
        case Some(Found(_, _, _, text, _)) => monad.unit(Some(text))
        // `texts` turns `Known` into `Missing`; the arm keeps the match exhaustive.
        case Some(Missing(_, _)) | Some(Known(_, _, _, _)) => monad.unit(None)
        case Some(Invalid(t, reason))                      =>
          monad.error(invalidTitle(t, badTitle(t, reason)))
        case Some(Special(t)) =>
          monad.error(invalidTitle(t, s"\"$t\" is a special page and has no text."))
        case Some(Interwiki(t, prefix)) =>
          monad.error(invalidTitle(t, s"\"$t\" is a page on another wiki (prefix $prefix)."))
        case None =>
          monad.error(
            DecodeError(s"no page for \"$title\"", new NoSuchElementException("no page"))
          )
    }

  /** The text of each page's current revision, in response order, batch after batch. A page known
    * without a local row is `Missing`; a found page without a revision, or whose current revision
    * has no readable main-slot text (hidden or missing), fails with [[DecodeError]] naming the
    * page. No `redirects` is sent: a redirect page gives its own text (`#REDIRECT [[…]]`). A page
    * is given once per chunk of `titles`: two spellings of one title in different chunks give it
    * twice.
    */
  def texts(titles: Seq[String]): Pager[F, PageResult[PageText]] =
    val fields = Revisions.ids ++ Revisions.timestamp ++ Revisions.content
    mapped(wiki.query.titles(titles).prop(Revisions(fields)).pages) {
      _.map {
        case Found(id, ns, title, props, raw) =>
          val rev = props.revisions.headOption.getOrElse(malformed(title, "it has no revision"))
          val content = rev.content.getOrElse(
            malformed(title, NoText)
          )
          Found(id, ns, title, PageText(id, title, rev.revid, rev.timestamp, content), raw)
        case Known(_, title, _, _) => Missing(Some(title), None)
        case other @ (Missing(_, _) | Invalid(_, _) | Special(_) | Interwiki(_, _)) => other
      }
    }

  /** Whether each input title names a page that exists, keyed by the input as given. Each title is
    * sent in its NFC form, which the server would use anyway, so two spellings with the same NFC
    * form are one value of the request and two keys of the answer. A redirect exists; an invalid,
    * missing, special or interwiki title does not.
    */
  def exists(titles: Seq[String]): F[Map[String, Boolean]] =
    val inputs = titles.distinct
    val sent = inputs.map(input => input -> Normalizer.normalize(input, Normalizer.Form.NFC)).toMap
    val start = inputs.map(_ -> false).toMap
    wiki.query.titles(inputs.map(sent)).batches.foldLeft(start) { (answers, batch) =>
      val existing = batch.pages.collect {
        case Found(_, _, title, _, _) => title
        case Known(_, title, _, _)    => title
      }.toSet
      inputs.foldLeft(answers) { (acc, input) =>
        if existing(batch.titles.resolve(sent(input))) then acc.updated(input, true) else acc
      }
    }

  /** The current revision of each page that `generator` lists and that exists; other results are
    * skipped.
    */
  def revisionIds(generator: GeneratorModule): Pager[F, PageRevision] =
    val fields = Revisions.ids ++ Revisions.timestamp
    mapped(wiki.query.generator(generator).prop(Revisions(fields)).pages) {
      _.collect { case Found(id, _, title, props, _) =>
        val rev = props.revisions.headOption.getOrElse(malformed(title, "it has no revision"))
        PageRevision(id, title, rev.revid, rev.timestamp)
      }
    }

  /** `source` with each batch's items replaced by `f`; a failure of `f` fails the step inside `F`.
    */
  private def mapped[A, B](source: Pager[F, A])(f: Vector[A] => Vector[B]): Pager[F, B] =
    Pager.fromStep(monad, wiki.runtime) { continuation =>
      monad.flatMap(source.step(continuation)) { batch =>
        try monad.unit(Batch(f(batch.items), batch.next, batch.warnings))
        catch case NonFatal(e) => monad.error(e)
      }
    }

  private val NoText =
    "the main slot of its current revision has no readable text (hidden or missing)"

  private def malformed(title: String, what: String): Nothing =
    throw DecodeError(
      s"page \"$title\": $what",
      new NoSuchElementException(s"$what: \"$title\"")
    )

  /** `Bad title "{title}": {reason}`, ending with one period, or `Bad title "{title}".` */
  private def badTitle(title: String, reason: Option[String]): String =
    reason.map(_.trim).filter(_.nonEmpty) match
      case Some(r) =>
        val end = if r.endsWith(".") || r.endsWith("!") || r.endsWith("?") then "" else "."
        s"Bad title \"$title\": $r$end"
      case None => s"Bad title \"$title\"."

  private def invalidTitle(title: String, info: String): ApiError =
    ApiError("invalidtitle", info, data = ujson.Obj("title" -> title))
