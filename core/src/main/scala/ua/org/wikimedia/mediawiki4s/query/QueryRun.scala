package ua.org.wikimedia.mediawiki4s.query

import scala.util.control.NonFatal
import ua.org.wikimedia.mediawiki4s.{ApiMessage, DecodeError, Wiki, WikiError}
import ua.org.wikimedia.mediawiki4s.api.*

private[mediawiki4s] object QueryRun:

  /** The continuation key holding the index of the current request of an explicit page set that is
    * longer than the limit; absent means 0. It is never sent to the server. With it a continuation
    * is a complete resume token: a pager built again from an equal query resumes from it.
    */
  val ChunkKey = "mediawiki4s-batch"

  /** Where a page is merged: its id, else its title; a page with neither stands alone. */
  private enum Key:
    case Id(value: Long)
    case Title(value: String)
    case Alone(index: Int)

  /** A page so far: its merged JSON and one merged value per prop module. */
  private final case class Entry(raw: ujson.Obj, props: Vector[Any])

  /** The responses of one step so far. */
  private final case class Acc(
      order: Vector[Key],
      entries: Map[Key, Entry],
      interwiki: Vector[(String, String)],
      titles: TitleMap,
      warnings: List[ApiMessage]
  )

  private val emptyAcc = Acc(Vector.empty, Map.empty, Vector.empty, TitleMap.empty, Nil)

  /** `later`'s keys added to `earlier`'s: two arrays are concatenated, otherwise the earlier value
    * stays.
    */
  private def mergeRaw(earlier: ujson.Obj, later: ujson.Obj): ujson.Obj =
    val out = ujson.Obj.from(earlier.value)
    later.value.foreach { (key, value) =>
      (out.value.get(key), value) match
        case (None, _)                          => out(key) = value
        case (Some(ujson.Arr(a)), ujson.Arr(b)) => out(key) = ujson.Arr.from(a ++ b)
        case _                                  => ()
    }
    out

  private def asObj(what: String, value: ujson.Value): ujson.Obj = value match
    case o: ujson.Obj => o
    case other        =>
      throw new IllegalStateException(s"$what is not an object: ${other.toString.take(200)}")

  private def stuck(continuation: Continuation): DecodeError =
    DecodeError(
      "the query continuation did not advance",
      new IllegalStateException(s"continue=${continuation.params}")
    )

/** Runs the requests of one query. `requests(limit)` gives the requests of the page set in order;
  * each has its own continuation. `row` builds a row from one value per module, in module order.
  * Nothing is requested before a pager runs a step, and every failure surfaces inside `F`.
  */
private[mediawiki4s] final class QueryRun[F[_], R](
    wiki: Wiki[F],
    requests: Int => Vector[ApiRequest],
    modules: Vector[PropModule[?, ?]],
    row: Vector[Any] => R
):
  import QueryRun.*

  private val monad = wiki.monad
  private val props = modules.map(_.asInstanceOf[PropModule[?, Any]])

  /** One item per complete batch: the step's requests are followed until `batchcomplete`. */
  def batches: Pager[F, QueryBatch[R]] = Pager.fromStep(monad, wiki.runtime)(batchStep)

  /** Complete pages, one batch per step. */
  def pages: Pager[F, PageResult[R]] = collect { case page => page }

  /** Complete pages that `pf` is defined at, one batch per step. */
  def collect[B](pf: PartialFunction[PageResult[R], B]): Pager[F, B] =
    Pager.fromStep(monad, wiki.runtime) { continuation =>
      monad.map(batchStep(continuation)) { batch =>
        Batch(batch.items.flatMap(_.pages).collect(pf), batch.next, batch.warnings)
      }
    }

  /** The pages of each response as it holds them, one response per step. */
  def fragments: Pager[F, PageResult[R]] =
    Pager.fromStep(monad, wiki.runtime) { continuation =>
      prepared(continuation) { (all, index, server) =>
        if all.isEmpty then monad.unit(Batch(Vector.empty, None, Nil))
        else
          monad.flatMap(send(all(index), server)) { response =>
            guarded {
              response.continuation.filter(server.contains).foreach(c => throw stuck(c))
              val acc = add(emptyAcc, response)
              Batch(results(acc), next(response, index, all.size), acc.warnings)
            }
          }
      }
    }

  private def batchStep(continuation: Option[Continuation]): F[Batch[QueryBatch[R]]] =
    prepared(continuation) { (all, index, server) =>
      if all.isEmpty then
        monad.unit(Batch(Vector(QueryBatch(Vector.empty, TitleMap.empty)), None, Nil))
      else
        type State = (Option[Continuation], Acc, Set[Continuation])
        wiki.runtime.loop[State, Batch[QueryBatch[R]]]((server, emptyAcc, server.toSet)) {
          case (current, acc, seen) =>
            monad.flatMap(send(all(index), current)) { response =>
              guarded {
                val updated = add(acc, response)
                response.continuation.filter(seen).foreach(c => throw stuck(c))
                response.continuation match
                  case Some(c) if !response.batchComplete => Left((Some(c), updated, seen + c))
                  case _                                  =>
                    val batch = QueryBatch(results(updated), updated.titles)
                    Right(Batch(Vector(batch), next(response, index, all.size), updated.warnings))
              }
            }
        }
    }

  /** Reads the limit, the requests and the cursor inside `F`, then runs `body` with the requests,
    * the index of the current one and the server's part of the continuation.
    */
  private def prepared[B](continuation: Option[Continuation])(
      body: (Vector[ApiRequest], Int, Option[Continuation]) => F[B]
  ): F[B] =
    monad.flatMap(monad.suspend(wiki.multiValueLimit)) { limit =>
      val cursor =
        try
          val all = requests(limit)
          val params = continuation.fold(Map.empty[String, String])(_.params)
          val index = params.get(ChunkKey).fold(0) { value =>
            value.toIntOption.filter(_ >= 0).getOrElse {
              throw IllegalArgumentException(s"$ChunkKey is not a request index: $value")
            }
          }
          require(
            index == 0 || index < all.size,
            s"$ChunkKey=$index, but the query has ${all.size} requests"
          )
          val server = params - ChunkKey
          monad.unit((all, index, Option.when(server.nonEmpty)(Continuation(server))))
        catch case NonFatal(e) => monad.error(e)
      monad.flatMap(cursor)(body.tupled)
    }

  private def send(request: ApiRequest, server: Option[Continuation]): F[ApiResponse] =
    monad.suspend(wiki.request(server.fold(request)(request.continued)))

  /** The server's continuation and this request's index, else the next request, else the end. */
  private def next(response: ApiResponse, index: Int, size: Int): Option[Continuation] =
    response.continuation match
      case Some(c)                  => Some(Continuation(c.params + (ChunkKey -> index.toString)))
      case None if index + 1 < size => Some(Continuation(Map(ChunkKey -> (index + 1).toString)))
      case None                     => None

  /** A failure that is not a [[WikiError]] becomes a [[DecodeError]]. */
  private def guarded[B](value: => B): F[B] =
    try monad.unit(value)
    catch
      case e: WikiError => monad.error(e)
      case NonFatal(e)  => monad.error(DecodeError(Option(e.getMessage).getOrElse(e.toString), e))

  private def inModule[B](module: PropModule[?, ?], what: String)(value: => B): B =
    try value
    catch
      case e: WikiError => throw e
      case NonFatal(e)  =>
        throw DecodeError(s"prop ${module.name} could not $what a page: ${e.getMessage}", e)

  private def add(acc: Acc, response: ApiResponse): Acc =
    val query = response.body.obj.get("query").map(asObj("query", _))
    val pages = query.flatMap(_.value.get("pages")).fold(Vector.empty[ujson.Value])(_.arr.toVector)
    val interwiki = query
      .flatMap(_.value.get("interwiki"))
      .fold(Vector.empty[(String, String)])(_.arr.toVector.map(e => e("title").str -> e("iw").str))
    val withPages = pages.foldLeft(acc)((a, page) => addPage(a, asObj("page", page)))
    withPages.copy(
      interwiki = withPages.interwiki ++ interwiki,
      titles = withPages.titles ++ query.fold(TitleMap.empty)(TitleMap.fromQuery),
      warnings = withPages.warnings ++ response.warnings
    )

  private def addPage(acc: Acc, page: ujson.Obj): Acc =
    val key = page.value.get("pageid") match
      case Some(ujson.Num(id)) => Key.Id(id.toLong)
      case _                   =>
        page.value.get("title") match
          case Some(ujson.Str(title)) => Key.Title(title)
          case _                      => Key.Alone(acc.order.size)
    val decoded = props.map(m => inModule(m, "decode")(m.decode(page)))
    acc.entries.get(key) match
      case None =>
        acc.copy(order = acc.order :+ key, entries = acc.entries + (key -> Entry(page, decoded)))
      case Some(entry) =>
        val merged = props.indices.toVector.map { i =>
          inModule(props(i), "merge")(props(i).merge(entry.props(i), decoded(i)))
        }
        acc.copy(entries = acc.entries + (key -> Entry(mergeRaw(entry.raw, page), merged)))

  /** The pages in first-seen order, classified on their merged JSON, then the interwiki titles. */
  private def results(acc: Acc): Vector[PageResult[R]] =
    acc.order.map { key =>
      val entry = acc.entries(key)
      PageResult.fromPage(entry.raw)(row(entry.props))
    } ++ acc.interwiki.distinctBy(_._1).map(PageResult.Interwiki(_, _))
