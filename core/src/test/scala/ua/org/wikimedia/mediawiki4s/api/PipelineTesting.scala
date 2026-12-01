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
    * can wait until callers have queued up instead of relying on scheduling. A caller counts from
    * its call of `withPermit` until it is given the permit. Everything else is `underlying`'s;
    * `awaitWaiting` only bounds how long a broken spec hangs.
    */
  final class CountingLimiters[F[_]](underlying: ApiRuntime[F]) extends ApiRuntime[F]:
    private val lock = new Object
    private var waiting = 0

    def sleep(duration: FiniteDuration): F[Unit] = underlying.sleep(duration)
    def monotonic: F[FiniteDuration] = underlying.monotonic
    def unsafeCell[A](initial: A): Cell[F, A] = underlying.unsafeCell(initial)
    def loop[S, B](initial: S)(step: S => F[Either[S, B]]): F[B] = underlying.loop(initial)(step)

    def unsafeLimiter(permits: Int): Limiter[F] =
      val limiter = underlying.unsafeLimiter(permits)
      new Limiter[F]:
        def withPermit[A](fa: => F[A]): F[A] =
          change(1)
          limiter.withPermit {
            change(-1)
            fa
          }

    private def change(by: Int): Unit = lock.synchronized {
      waiting += by
      lock.notifyAll()
    }

    /** Returns once at least `n` callers wait for a permit. */
    def awaitWaiting(n: Int): Unit = lock.synchronized {
      val deadline = System.nanoTime + 5.seconds.toNanos
      while waiting < n do
        val left = deadline - System.nanoTime
        if left <= 0 then throw new AssertionError(s"$waiting callers wait for a permit, not $n")
        lock.wait((left / 1000000).max(1))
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
