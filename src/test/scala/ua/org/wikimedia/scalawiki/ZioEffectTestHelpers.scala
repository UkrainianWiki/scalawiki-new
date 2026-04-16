package ua.org.wikimedia.scalawiki

import sttp.client4.impl.zio.RIOMonadAsyncError
import sttp.client4.testing.BackendStub
import zio.{Runtime, Task, Unsafe, ZEnvironment}
import zio.stream.ZStream

trait ZioEffectTestHelpers {
  implicit private val zioRuntime: Runtime[Any] = Runtime.default

  protected def zioStub: BackendStub[Task] =
    BackendStub[Task](new RIOMonadAsyncError[Any])

  protected def runZStream[A](stream: ZStream[Any, Throwable, A]): List[A] =
    Unsafe.unsafe(implicit u => zioRuntime.unsafe.run(stream.runCollect).getOrThrow).toList
}
