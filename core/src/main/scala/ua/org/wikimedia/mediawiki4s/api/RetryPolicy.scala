package ua.org.wikimedia.mediawiki4s.api

import scala.concurrent.duration.*

/** How a request is retried: `maxAttempts` in all, waits doubling from `initialDelay` up to
  * `maxDelay`, and at least `lagFloor` after a `maxlag` refusal.
  */
final case class RetryPolicy(
    maxAttempts: Int = 10,
    initialDelay: FiniteDuration = 5.seconds,
    maxDelay: FiniteDuration = 120.seconds,
    lagFloor: FiniteDuration = 5.seconds
):
  require(maxAttempts >= 1, s"maxAttempts must be at least 1: $maxAttempts")

  /** The wait after `failedAttempts` failures: `initialDelay * 2^(failedAttempts - 1)`, at most
    * `maxDelay`.
    */
  def backoff(failedAttempts: Int): FiniteDuration =
    var delay = initialDelay
    var n = failedAttempts - 1
    while n > 0 && delay < maxDelay do
      delay = if delay > maxDelay / 2 then maxDelay else delay * 2
      n -= 1
    if delay > maxDelay then maxDelay else delay
