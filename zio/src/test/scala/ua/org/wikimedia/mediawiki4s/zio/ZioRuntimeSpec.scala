package ua.org.wikimedia.mediawiki4s.zio

import _root_.zio.{Task, ZIO}
import java.util.concurrent.atomic.AtomicInteger
import scala.concurrent.duration.*
import ua.org.wikimedia.mediawiki4s.ZioEffectTestHelpers
import ua.org.wikimedia.mediawiki4s.api.{ApiRuntime, ApiRuntimeBehaviours}
import ua.org.wikimedia.mediawiki4s.zio.syntax.given

class ZioRuntimeSpec extends ApiRuntimeBehaviours[Task] with ZioEffectTestHelpers:

  val runtime: ApiRuntime[Task] = summon[ApiRuntime[Task]]

  "unsafeLimiter" should "never run more than its permits at once" in {
    val limiter = runtime.unsafeLimiter(2)
    val inFlight = new AtomicInteger(0)
    val maxInFlight = new AtomicInteger(0)
    val tasks = List.fill(8) {
      limiter.withPermit {
        val now = inFlight.incrementAndGet()
        maxInFlight.accumulateAndGet(now, math.max)
        runtime.sleep(20.millis).map { _ =>
          inFlight.decrementAndGet()
          ()
        }
      }
    }
    run(ZIO.collectAllParDiscard(tasks))
    maxInFlight.get shouldBe 2
  }
