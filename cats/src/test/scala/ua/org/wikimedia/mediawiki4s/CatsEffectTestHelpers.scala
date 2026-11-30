package ua.org.wikimedia.mediawiki4s

import _root_.cats.effect.IO
import _root_.cats.effect.unsafe.implicits.global
import sttp.client4.impl.cats.CatsMonadAsyncError

trait CatsEffectTestHelpers {
  implicit val ioRuntime: _root_.cats.effect.unsafe.IORuntime = global

  protected def ioStub: sttp.client4.testing.BackendStub[IO] =
    sttp.client4.testing.BackendStub[IO](new CatsMonadAsyncError[IO])
}
