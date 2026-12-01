package ua.org.wikimedia.mediawiki4s

import scala.util.control.NonFatal
import sttp.client4.{Backend, DefaultSyncBackend}
import sttp.monad.MonadError
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.query.QueryBuilder
import ua.org.wikimedia.mediawiki4s.session.{Session, SessionCore}

/** One wiki: a configuration, its session and the pipeline that sends its requests. The set of
  * methods is closed; the modules of the library are values that `request`, `call` and `pager` run.
  * Every request goes through the session, which adds `assert` once someone has logged in.
  *
  * Constructing a `Wiki` sends nothing; the retry, lag, pacing and session state belongs to this
  * instance.
  */
final class Wiki[F[_]] private (
    val config: WikiConfig,
    private[mediawiki4s] val core: SessionCore[F],
    private[mediawiki4s] val monad: MonadError[F],
    private[mediawiki4s] val runtime: ApiRuntime[F]
):

  /** Sends the request through the session and the pipeline and returns the raw response. */
  def request(request: ApiRequest): F[ApiResponse] = core.execute(request)

  /** Sends `call.request`, read inside `F`, and decodes the response. A decoder that throws
    * anything but a [[WikiError]] fails with [[DecodeError]].
    */
  def call[R](call: ApiCall[R]): F[R] = decoded(call, paced = true)

  /** As [[call]], but a write takes no pacing wait and does not count as the last write: for the
    * chunks of one upload, whose publication is the paced write.
    */
  private[mediawiki4s] def callUnpaced[R](call: ApiCall[R]): F[R] = decoded(call, paced = false)

  /** Every response of the request, following its continuation. */
  def pager(request: ApiRequest): Pager[F, ApiResponse] =
    Pager.fromStep(monad, runtime) { continuation =>
      monad.map(monad.suspend(core.execute(withContinuation(request, continuation)))) { response =>
        Batch(Vector(response), response.continuation, response.warnings)
      }
    }

  /** The items of every response of `call.request`, which is read when a step runs. */
  def pager[A](call: PagedCall[A]): Pager[F, A] =
    Pager.fromStep(monad, runtime) { continuation =>
      monad.flatMap(monad.suspend(core.execute(withContinuation(call.request, continuation)))) {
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

  /** Common page reads and writes. */
  val pages: PageOps[F] = new PageOps(this)

  /** Login, identity, tokens and logout. */
  def session: Session[F] = core

  /** How many values one multi-value parameter may carry: 500 when the logged-in user has
    * `apihighlimits`, else 50.
    */
  private[mediawiki4s] def multiValueLimit: F[Int] = core.multiValueLimit

  /** Sends `call.request`, read inside `F`, and decodes the response. */
  private def decoded[R](call: ApiCall[R], paced: Boolean): F[R] =
    val sent = monad.handleError(monad.suspend(core.execute(call.request, paced))) {
      case e: WikiError => monad.error(call.mapError(e))
    }
    monad.flatMap(sent) { response => guarded(call.decode(response)) }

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
    val pipeline = new Pipeline(config, backend, runtime)
    new Wiki(
      config,
      new SessionCore(config, pipeline, runtime, backend.monad),
      backend.monad,
      runtime
    )
