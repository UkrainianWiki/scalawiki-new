package ua.org.wikimedia.mediawiki4s.api

import java.util.concurrent.{LinkedBlockingQueue, TimeUnit}
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}
import scala.collection.immutable.Queue
import scala.collection.mutable.ListBuffer
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.concurrent.duration.*
import sttp.capabilities.Effect
import sttp.client4.{Backend, GenericRequest, Response}
import sttp.monad.MonadError
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.WikiConfig
import ua.org.wikimedia.mediawiki4s.api.ParamValue.*
import ua.org.wikimedia.mediawiki4s.testkit.*

/** What the pipeline specs share: a pipeline over a scripted backend and virtual time, and the one
  * read most of their steps script.
  */
private[mediawiki4s] object PipelineTesting:

  def fixture(steps: Step*)(
      config: WikiConfig = TestWiki.config
  ): (Pipeline[Identity], ScriptedBackend[Identity], VirtualTime[Identity]) =
    val backend = ScriptedBackend.sync(steps*)
    val time = VirtualTime[Identity]
    (new Pipeline(config, backend, time), backend, time)

  val q: ApiRequest = ApiRequest("query", "list" -> Single("allpages"))
  val ok: Reply = Reply.json("""{"batchcomplete":true}""")
  def qStep(reply: Reply): Step = Step.api("action" -> "query", "list" -> "allpages")(reply)

  /** A synchronous backend that keeps every request as the pipeline built it, so that a spec can
    * read the order of a form body or of multipart parts, and then answers from `scripted`.
    */
  final class Capturing(scripted: ScriptedBackend[Identity]) extends Backend[Identity]:
    val requests: ListBuffer[GenericRequest[?, ?]] = ListBuffer.empty
    val monad: MonadError[Identity] = scripted.monad
    def send[T](request: GenericRequest[T, Any & Effect[Identity]]): Response[T] =
      requests += request
      scripted.send(request)
    def close(): Unit = ()

  /** A `Future` runtime whose sleeps wait until the spec wakes them, one at a time and in the order
    * they were asked for. Its clock starts at zero and advances by a sleep's duration when the spec
    * wakes it. Cells, limiters and `loop` are those of the real `Future` runtime. Nothing in it
    * depends on wall-clock time; `nextSleep` only bounds how long a broken spec hangs.
    */
  final class GatedTime(using ExecutionContext) extends ApiRuntime[Future]:
    private val underlying = ApiRuntime.futureRuntime
    private val pending = new AtomicReference(Queue.empty[(FiniteDuration, Promise[Unit])])
    private val asked = new LinkedBlockingQueue[FiniteDuration]()
    private val clock = new AtomicReference[FiniteDuration](Duration.Zero)

    def sleep(duration: FiniteDuration): Future[Unit] =
      if duration <= Duration.Zero then Future.unit
      else
        val promise = Promise[Unit]()
        pending.updateAndGet(_.enqueue(duration -> promise))
        asked.put(duration)
        promise.future

    def monotonic: Future[FiniteDuration] = Future.successful(clock.get)
    def unsafeCell[A](initial: A): Cell[Future, A] = underlying.unsafeCell(initial)
    def unsafeLimiter(permits: Int): Limiter[Future] = underlying.unsafeLimiter(permits)
    def loop[S, B](initial: S)(step: S => Future[Either[S, B]]): Future[B] =
      underlying.loop(initial)(step)

    /** The duration of the next sleep asked for, once some request has asked for it. */
    def nextSleep(): FiniteDuration =
      Option(asked.poll(5, TimeUnit.SECONDS)).getOrElse(
        throw new AssertionError("no sleep was asked for")
      )

    /** The sleeps asked for and not yet woken or failed. */
    def sleeping: Vector[FiniteDuration] = pending.get.map(_._1).toVector

    /** Ends the oldest sleep: the clock advances by its duration and it completes. */
    def wake(): Unit =
      val (duration, promise) = oldest()
      clock.updateAndGet(_ + duration)
      promise.success(())

    /** Fails the oldest sleep with `error`, as a cancelled or interrupted wait would. */
    def failSleep(error: Throwable): Unit = oldest()._2.failure(error)

    private def oldest(): (FiniteDuration, Promise[Unit]) =
      val before = pending.getAndUpdate(_.drop(1))
      before.headOption.getOrElse(throw new AssertionError("nothing is sleeping"))

  /** A runtime that counts the callers waiting for a permit, over all its limiters, so that a spec
    * can wait until callers have queued up instead of relying on scheduling. A caller counts once
    * the limiter has queued it, that is once its call of the underlying `withPermit` has returned
    * without the permit (the `Future` limiter queues a caller inside that call), until it is given
    * the permit. Counting it from its call instead would let a spec go on while the caller is still
    * on its way into the queue, and a caller that comes later could overtake it. A limiter that
    * blocks in `withPermit` (the `Identity` runtime's) never shows a caller as waiting. Limiters
    * are numbered from 1 in the order they are created, so that a spec can also wait at one
    * limiter. Everything else is `underlying`'s; the waits only bound how long a broken spec hangs.
    */
  final class CountingLimiters[F[_]](underlying: ApiRuntime[F]) extends ApiRuntime[F]:
    private val lock = new Object
    private var waiting = Map.empty[Int, Int].withDefaultValue(0)
    private var limiters = 0

    def sleep(duration: FiniteDuration): F[Unit] = underlying.sleep(duration)
    def monotonic: F[FiniteDuration] = underlying.monotonic
    def unsafeCell[A](initial: A): Cell[F, A] = underlying.unsafeCell(initial)
    def loop[S, B](initial: S)(step: S => F[Either[S, B]]): F[B] = underlying.loop(initial)(step)

    def unsafeLimiter(permits: Int): Limiter[F] =
      val index = lock.synchronized {
        limiters += 1
        limiters
      }
      val limiter = underlying.unsafeLimiter(permits)
      new Limiter[F]:
        def withPermit[A](fa: => F[A]): F[A] =
          val call = new Call(index)
          val result = limiter.withPermit {
            granted(call)
            fa
          }
          queued(call)
          result

    /** One call of `withPermit` at the limiter numbered `limiter`; its fields are guarded by
      * `lock`.
      */
    private final class Call(val limiter: Int):
      var queued = false
      var granted = false

    /** The limiter has queued the call, or already given it the permit. */
    private def queued(call: Call): Unit = lock.synchronized {
      call.queued = true
      if !call.granted then
        waiting = waiting.updated(call.limiter, waiting(call.limiter) + 1)
        lock.notifyAll()
    }

    private def granted(call: Call): Unit = lock.synchronized {
      call.granted = true
      if call.queued then waiting = waiting.updated(call.limiter, waiting(call.limiter) - 1)
    }

    /** Returns once at least `n` callers wait for a permit, over all limiters. */
    def awaitWaiting(n: Int): Unit = awaitCount(n, "")(waiting.values.sum)

    /** Returns once at least `n` callers wait for a permit of the limiter numbered `limiter`. */
    def awaitWaitingAt(limiter: Int, n: Int): Unit =
      awaitCount(n, s" of limiter $limiter")(waiting(limiter))

    private def awaitCount(n: Int, where: String)(count: => Int): Unit = lock.synchronized {
      val deadline = System.nanoTime + 5.seconds.toNanos
      while count < n do
        val left = deadline - System.nanoTime
        if left <= 0 then
          throw new AssertionError(s"$count callers wait for a permit$where, not $n")
        lock.wait((left / 1000000).max(1))
    }

  /** A `Future` runtime that can hold a permit once it is given: the effect run under the
    * `grant`-th permit (from 1) that the limiter numbered `limiter` gives starts only once the
    * promise returned by `hold(limiter, grant)` is completed, so that the caller keeps the permit
    * meanwhile and does nothing. Limiters are numbered from 1 in the order they are created, as
    * [[CountingLimiters]] numbers them when it is the underlying runtime (a caller held here is
    * then not counted as waiting). `granted` lists the number of the limiter of each permit given
    * so far, in order, so that a spec can tell which limiter a session action used. Nothing waits
    * on wall-clock time. Everything else is `underlying`'s.
    */
  final class HeldGrants(underlying: ApiRuntime[Future])(using ExecutionContext)
      extends ApiRuntime[Future]:
    private val created = new AtomicInteger(0)
    private val holds = new AtomicReference(Map.empty[(Int, Int), Promise[Unit]])
    private val log = new AtomicReference(Vector.empty[Int])

    def sleep(duration: FiniteDuration): Future[Unit] = underlying.sleep(duration)
    def monotonic: Future[FiniteDuration] = underlying.monotonic
    def unsafeCell[A](initial: A): Cell[Future, A] = underlying.unsafeCell(initial)
    def loop[S, B](initial: S)(step: S => Future[Either[S, B]]): Future[B] =
      underlying.loop(initial)(step)

    /** The gate of the `grant`-th permit of the limiter numbered `limiter`. */
    def hold(limiter: Int, grant: Int): Promise[Unit] =
      val gate = Promise[Unit]()
      holds.updateAndGet(_ + ((limiter, grant) -> gate))
      gate

    /** The number of the limiter of each permit given so far, in order. */
    def granted: Vector[Int] = log.get

    def unsafeLimiter(permits: Int): Limiter[Future] =
      val index = created.incrementAndGet()
      val grants = new AtomicInteger(0)
      val limiter = underlying.unsafeLimiter(permits)
      new Limiter[Future]:
        def withPermit[A](fa: => Future[A]): Future[A] =
          limiter.withPermit {
            val grant = grants.incrementAndGet()
            log.updateAndGet(_ :+ index)
            holds.get.get((index, grant)).fold(fa)(gate => gate.future.flatMap(_ => fa))
          }

  /** A `Future` backend that passes each request to `scripted` at once, so that it is recorded as
    * sent, and can hold back the answer to the n-th request until the spec completes a promise.
    * `nextSend` reports a request once `scripted` has recorded and answered it (the scripted
    * backend records inside `F`, after `send` returns), so that a request the spec issues after
    * `nextSend` returned is recorded after it.
    */
  final class Held(scripted: ScriptedBackend[Future])(using ExecutionContext)
      extends Backend[Future]:
    private val sends = new AtomicInteger(0)
    private val gates = new AtomicReference(Map.empty[Int, Promise[Unit]])
    private val entered = new LinkedBlockingQueue[Int]()
    val monad: MonadError[Future] = scripted.monad

    /** The answer to the n-th request (from 1) arrives once the returned promise is completed. */
    def hold(n: Int): Promise[Unit] =
      val gate = Promise[Unit]()
      gates.updateAndGet(_ + (n -> gate))
      gate

    /** The number of the next request handed to this backend, once `scripted` has recorded it. */
    def nextSend(): Int =
      Option(entered.poll(5, TimeUnit.SECONDS)).fold(throw new AssertionError("nothing was sent"))(
        _.intValue
      )

    def send[T](request: GenericRequest[T, Any & Effect[Future]]): Future[Response[T]] =
      val n = sends.incrementAndGet()
      val answer = scripted.send(request)
      answer.onComplete(_ => entered.put(n))
      gates.get.get(n).fold(answer)(gate => answer.flatMap(r => gate.future.map(_ => r)))

    def close(): Future[Unit] = Future.unit
