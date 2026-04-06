package ua.org.wikimedia.scalawiki

import cats.effect.IO
import cats.effect.unsafe.implicits.global
import sttp.client4.impl.cats.CatsMonadAsyncError

trait CatsEffectTestHelpers {
  implicit val ioRuntime: cats.effect.unsafe.IORuntime = global

  protected def ioStub: sttp.client4.testing.BackendStub[IO] =
    sttp.client4.testing.BackendStub[IO](new CatsMonadAsyncError[IO])
}
