package ua.org.wikimedia.mediawiki4s.session

import java.util.concurrent.atomic.AtomicInteger
import scala.concurrent.{Await, ExecutionContext, Future, Promise}
import scala.concurrent.duration.*
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.monad.{FutureMonad, IdentityMonad}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.ApiError
import ua.org.wikimedia.mediawiki4s.api.ApiRuntime

class TokenWalletSpec extends AnyFlatSpec with Matchers:

  /** A wallet on `Identity` whose fetch records the types asked for and numbers the tokens. */
  private final class Fixture(fail: Int => Option[Throwable] = _ => None):
    var calls: Vector[String] = Vector.empty
    val wallet: TokenWallet[Identity] = new TokenWallet[Identity](
      tokenType => {
        calls :+= tokenType
        fail(calls.size).foreach(throw _)
        s"$tokenType-${calls.size}+\\"
      },
      ApiRuntime.identityRuntime,
      IdentityMonad
    )

  private def futureWallet(fetch: String => Future[String])(using
      ExecutionContext
  ): TokenWallet[Future] =
    new TokenWallet[Future](fetch, ApiRuntime.futureRuntime, new FutureMonad())

  /** Fails instead of hanging when the body deadlocks. */
  private def within[A](body: => A): A =
    Await.result(Future(body)(using ExecutionContext.global), 10.seconds)

  "get" should "fetch lazily, once per type" in {
    val fx = Fixture()
    fx.calls shouldBe empty
    fx.wallet.get("csrf") shouldBe "csrf-1+\\"
    fx.wallet.get("csrf") shouldBe "csrf-1+\\"
    fx.wallet.get("rollback") shouldBe "rollback-2+\\"
    fx.calls shouldBe Vector("csrf", "rollback")
  }

  "invalidate" should "forget a token only while it is the stale one" in {
    val fx = Fixture()
    fx.wallet.get("csrf") shouldBe "csrf-1+\\"
    fx.wallet.invalidate("csrf", "other+\\")
    fx.wallet.get("csrf") shouldBe "csrf-1+\\"
    fx.calls shouldBe Vector("csrf")
    fx.wallet.invalidate("csrf", "csrf-1+\\")
    fx.wallet.get("csrf") shouldBe "csrf-2+\\"
    fx.wallet.invalidate("csrf", "csrf-1+\\")
    fx.wallet.get("csrf") shouldBe "csrf-2+\\"
    fx.calls shouldBe Vector("csrf", "csrf")
  }

  it should "leave other token types alone" in {
    val fx = Fixture()
    fx.wallet.get("csrf")
    fx.wallet.get("rollback")
    fx.wallet.invalidate("csrf", "csrf-1+\\")
    fx.wallet.get("rollback") shouldBe "rollback-2+\\"
    fx.calls shouldBe Vector("csrf", "rollback")
  }

  "clear" should "forget every token" in {
    val fx = Fixture()
    fx.wallet.get("csrf")
    fx.wallet.get("rollback")
    fx.wallet.clear
    fx.wallet.get("csrf") shouldBe "csrf-3+\\"
    fx.wallet.get("rollback") shouldBe "rollback-4+\\"
    fx.calls shouldBe Vector("csrf", "rollback", "csrf", "rollback")
  }

  "get" should "not cache a failed fetch" in {
    val boom = ApiError("readapidenied", "x")
    val fx = Fixture(call => Option.when(call == 1)(boom))
    the[ApiError] thrownBy fx.wallet.get("csrf") shouldBe boom
    fx.wallet.get("csrf") shouldBe "csrf-2+\\"
    fx.calls shouldBe Vector("csrf", "csrf")
  }

  it should "serve concurrent callers with one fetch" in {
    given ExecutionContext = ExecutionContext.global
    val fetchCount = new AtomicInteger(0)
    val started = Promise[Unit]()
    val token = Promise[String]()
    val wallet = futureWallet { _ =>
      fetchCount.incrementAndGet()
      started.trySuccess(())
      token.future
    }
    val results = Vector.fill(8)(wallet.get("csrf"))
    Await.ready(started.future, 10.seconds)
    fetchCount.get shouldBe 1
    results.exists(_.isCompleted) shouldBe false
    token.success("csrf-1+\\")
    Await.result(Future.sequence(results), 10.seconds) shouldBe Vector.fill(8)("csrf-1+\\")
    fetchCount.get shouldBe 1
    Await.result(wallet.get("csrf"), 10.seconds) shouldBe "csrf-1+\\"
    fetchCount.get shouldBe 1
  }

  it should "give a failed fetch to every caller waiting for it, and fetch again afterwards" in {
    // `parasitic` runs every step on the calling thread, so all three callers are waiting for the
    // one fetch before it fails, whatever the scheduling.
    given ExecutionContext = ExecutionContext.parasitic
    val boom = ApiError("readapidenied", "x")
    var fetchCount = 0
    val first = Promise[String]()
    val wallet = futureWallet { _ =>
      fetchCount += 1
      if fetchCount == 1 then first.future else Future.successful(s"csrf-$fetchCount+\\")
    }
    val results = Vector.fill(3)(wallet.get("csrf"))
    fetchCount shouldBe 1
    results.exists(_.isCompleted) shouldBe false
    first.failure(boom)
    results.foreach { result =>
      the[ApiError] thrownBy Await.result(result, 10.seconds) shouldBe boom
    }
    fetchCount shouldBe 1
    Await.result(wallet.get("csrf"), 10.seconds) shouldBe "csrf-2+\\"
    fetchCount shouldBe 2
  }

  "clear and invalidate" should "return at once when called from inside a fetch" in {
    // The fetch runs inside the wallet's permit, as a re-login during a token fetch does.
    var calls = 0
    lazy val wallet: TokenWallet[Identity] = new TokenWallet[Identity](
      tokenType => {
        calls += 1
        wallet.invalidate(tokenType, "csrf-0+\\")
        wallet.clear
        s"$tokenType-$calls+\\"
      },
      ApiRuntime.identityRuntime,
      IdentityMonad
    )
    within(wallet.get("csrf")) shouldBe "csrf-1+\\"
    within(wallet.get("csrf")) shouldBe "csrf-1+\\"
    calls shouldBe 1
  }

  it should "return at once from inside a fetch on Future too" in {
    given ExecutionContext = ExecutionContext.global
    lazy val wallet: TokenWallet[Future] = futureWallet { tokenType =>
      wallet.clear.flatMap(_ => wallet.invalidate(tokenType, "csrf-0+\\")).map(_ => "csrf-1+\\")
    }
    Await.result(wallet.get("csrf"), 10.seconds) shouldBe "csrf-1+\\"
  }
