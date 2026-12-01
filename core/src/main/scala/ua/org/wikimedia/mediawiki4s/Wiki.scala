package ua.org.wikimedia.mediawiki4s

import scala.util.control.NonFatal
import sttp.client4.{Backend, DefaultSyncBackend}
import sttp.monad.MonadError
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.query.QueryBuilder

/** One wiki: a configuration and the pipeline that sends its requests. The set of methods is
  * closed; the modules of the library are values that `request`, `call` and `pager` run.
  *
  * Constructing a `Wiki` sends nothing; the retry, lag and pacing state belongs to this instance.
  */
final class Wiki[F[_]] private (
    val config: WikiConfig,
    pipeline: Pipeline[F],
    private[mediawiki4s] val monad: MonadError[F],
    private[mediawiki4s] val runtime: ApiRuntime[F]
):

  /** Sends the request through the pipeline and returns the raw response. */
  def request(request: ApiRequest): F[ApiResponse] = pipeline.run(request)

  /** Sends `call.request`, read inside `F`, and decodes the response. A decoder that throws
    * anything but a [[WikiError]] fails with [[DecodeError]].
    */
  def call[R](call: ApiCall[R]): F[R] =
    monad.flatMap(monad.suspend(pipeline.run(call.request))) { response =>
      guarded(call.decode(response))
    }

  /** Every response of the request, following its continuation. */
  def pager(request: ApiRequest): Pager[F, ApiResponse] =
    Pager.fromStep(monad, runtime) { continuation =>
      monad.map(monad.suspend(pipeline.run(withContinuation(request, continuation)))) { response =>
        Batch(Vector(response), response.continuation, response.warnings)
      }
    }

  /** The items of every response of `call.request`, which is read when a step runs. */
  def pager[A](call: PagedCall[A]): Pager[F, A] =
    Pager.fromStep(monad, runtime) { continuation =>
      monad.flatMap(monad.suspend(pipeline.run(withContinuation(call.request, continuation)))) {
        response =>
          monad.map(guarded(call.decodeBatch(response))) { items =>
            Batch(items, response.continuation, response.warnings)
          }
      }
    }

  /** A query with no page set and no prop module. */
  def query: QueryBuilder[F, EmptyTuple, EmptyTuple] = QueryBuilder.start(this)

  /** What this wiki says about itself, fetched on first use and kept. */
  val site: SiteOps[F] = new SiteOps(this)

  /** Common page reads. */
  val pages: PageOps[F] = new PageOps(this)

  /** How many values one multi-value parameter may carry. */
  private[mediawiki4s] def multiValueLimit: F[Int] = monad.unit(50)

  private def withContinuation(
      request: ApiRequest,
      continuation: Option[Continuation]
  ): ApiRequest =
    continuation.fold(request)(request.continued)

  private def guarded[R](decode: => R): F[R] =
    try monad.unit(decode)
    catch
      case e: WikiError => monad.error(e)
      case NonFatal(e)  => monad.error(DecodeError(Option(e.getMessage).getOrElse(e.toString), e))

object Wiki:

  /** A wiki on the synchronous backend, at `https://{host}/w/api.php`. */
  def apply(host: String): Wiki[Identity] = apply(host, DefaultSyncBackend())

  def apply[F[_]: ApiRuntime](host: String, backend: Backend[F]): Wiki[F] =
    apply(WikiConfig.forHost(host), backend)

  def apply[F[_]: ApiRuntime](config: WikiConfig, backend: Backend[F]): Wiki[F] =
    val runtime = summon[ApiRuntime[F]]
    new Wiki(config, new Pipeline(config, backend, runtime), backend.monad, runtime)
