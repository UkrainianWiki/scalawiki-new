package ua.org.wikimedia.mediawiki4s

import sttp.client4.impl.zio.RIOMonadAsyncError
import sttp.client4.testing.BackendStub
import _root_.zio.{Runtime, Task, Unsafe, ZIO}
import _root_.zio.stream.ZStream

trait ZioEffectTestHelpers {
  implicit private val zioRuntime: Runtime[Any] = Runtime.default

  protected def zioStub: BackendStub[Task] =
    BackendStub[Task](new RIOMonadAsyncError[Any])

  /** Runs an effect that cannot fail; a defect surfaces as a thrown FiberFailure. */
  protected def runZIO[A](effect: ZIO[Any, Nothing, A]): A =
    Unsafe.unsafe(implicit u => zioRuntime.unsafe.run(effect).getOrThrowFiberFailure())

  protected def runZStream[A](stream: ZStream[Any, Throwable, A]): List[A] =
    Unsafe.unsafe(implicit u => zioRuntime.unsafe.run(stream.runCollect).getOrThrow()).toList
}
