package ua.org.wikimedia.mediawiki4s

import java.util.concurrent.atomic.AtomicInteger
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.capabilities.Effect
import sttp.client4.{Backend, DefaultSyncBackend, GenericRequest, Response}
import sttp.client4.wrappers.DelegateBackend
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single

/** The `badtoken` repair against the disposable wiki: the first csrf token the wiki hands out is
  * replaced by a stale one on its way back, so the first edit is refused and the session must fetch
  * a new token and send the edit again. No assertion compares, prints or interpolates a token.
  */
class RepairContainerSpec extends AnyFlatSpec with Matchers:

  /** Counts the csrf token requests and replaces the answer to the first by a stale token. */
  private final class TamperOnce(delegate: Backend[Identity] = DefaultSyncBackend())
      extends DelegateBackend[Identity, Any](delegate)
      with Backend[Identity]:
    private val fetches = new AtomicInteger(0)

    def csrfFetches: Int = fetches.get

    def send[T](request: GenericRequest[T, Any & Effect[Identity]]): Response[T] =
      val response = delegate.send(request)
      if !request.uri.toString.contains("type=csrf") then response
      else if fetches.incrementAndGet() > 1 then response
      else
        response.body match
          case _: String => response.copy(body = TamperOnce.Stale.asInstanceOf[T])
          case _         => response

  private object TamperOnce:
    val Stale = """{"batchcomplete":true,"query":{"tokens":{"csrftoken":"stale+\\"}}}"""

  "badtoken" should "be repaired against a real wiki" taggedAs Container in {
    val tamper = TamperOnce()
    val wiki = ContainerWiki.loggedIn(tamper)
    val edit = ApiRequest(
      "edit",
      Vector("title" -> Single(ContainerWiki.uniqueTitle("Repair")), "text" -> Single("x")),
      write = true,
      token = Some("csrf")
    )
    wiki.request(edit).body("edit")("result").str shouldBe "Success"
    tamper.csrfFetches shouldBe 2
  }
