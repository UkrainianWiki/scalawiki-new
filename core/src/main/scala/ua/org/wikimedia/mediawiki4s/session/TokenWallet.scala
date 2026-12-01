package ua.org.wikimedia.mediawiki4s.session

import scala.util.control.{NoStackTrace, NonFatal}
import sttp.monad.MonadError
import ua.org.wikimedia.mediawiki4s.api.{ApiRuntime, Cell, Limiter}

/** The tokens of one session (`csrf`, `rollback`, ...), fetched on first use and kept until they
  * are invalidated or cleared.
  *
  * Callers that need the same token at once share one fetch: a cached token is returned without the
  * permit; otherwise the caller takes the wallet's one permit, looks again, and fetches only if the
  * token is still absent. A failed fetch caches nothing; its failure is kept until a fetch of that
  * type succeeds or the wallet is cleared, and a caller whose turn comes while it is kept receives
  * it when the fetch ended after the caller found the token absent (whichever caller's fetch it
  * was, also one issued for an earlier session); a later `get` fetches again. A [[clear]] in
  * between (a login or a logout) takes the kept failure away: a caller that was waiting for the
  * failed fetch then runs its own fetch, which may decline.
  *
  * The fetch is given with each `get`, so that it can carry the caller's view of the session (its
  * `assert`); callers that share a fetch receive the token of the one that ran it. A fetch may
  * decline to run by failing with [[TokenWallet.Declined]] (the caller's view of the session is out
  * of date): that failure goes to its caller only, is not recorded, and the callers waiting behind
  * it fetch in turn.
  *
  * `invalidate` and `clear` only change the cell and never take the permit, so a fetch may call
  * them (a re-login during a token fetch clears the wallet) without a deadlock.
  */
private[mediawiki4s] final class TokenWallet[F[_]](runtime: ApiRuntime[F], monad: MonadError[F]):
  import TokenWallet.State

  private val cell: Cell[F, State] = runtime.unsafeCell(State.empty)
  private val permit: Limiter[F] = runtime.unsafeLimiter(1)

  /** The cached token, else one fetch shared by the callers that find it absent. A fetch that was
    * already running when [[clear]] was called still caches its result, which may belong to the
    * previous session; the `badtoken` repair replaces it at the cost of one round trip.
    */
  def get(tokenType: String)(fetch: => F[String]): F[String] =
    monad.flatMap(cell.get) { seen =>
      seen.tokens.get(tokenType) match
        case Some(token) => monad.unit(token)
        case None        => permit.withPermit(fetchOnce(tokenType, seen.ended(tokenType), fetch))
    }

  /** Forgets the token only while it still equals `stale`, so callers that all failed with the same
    * old token cause one new fetch, not one each.
    */
  def invalidate(tokenType: String, stale: String): F[Unit] =
    cell.modify { state =>
      if state.tokens.get(tokenType).contains(stale) then
        (state.copy(tokens = state.tokens - tokenType), ())
      else (state, ())
    }

  /** Forgets every token, and the failure of a fetch, so the next `get` of any type fetches. A
    * fetch already running is not cancelled: its token is cached, or its failure kept, when it
    * ends, also when it was issued before this call (and may belong to the previous session).
    */
  def clear: F[Unit] =
    cell.modify(state => (state.copy(tokens = Map.empty, failures = Map.empty), ()))

  /** Runs inside the permit. `seenRound` is the number of fetches of this type that had ended when
    * the caller found the token absent: a failure recorded after that ended a fetch the caller
    * waited behind (not necessarily of the caller's session), and the caller receives it.
    */
  private def fetchOnce(tokenType: String, seenRound: Long, fetch: => F[String]): F[String] =
    monad.flatMap(cell.get) { state =>
      state.tokens.get(tokenType) match
        case Some(token) => monad.unit(token)
        case None        =>
          state.failures.get(tokenType) match
            case Some((round, failure)) if round > seenRound => monad.error(failure)
            case _                                           =>
              // By name, so that a fetch failing at once (as on `Identity`) is handled too.
              def fetched = monad.flatMap(monad.suspend(fetch)) { token =>
                cell.modify(s => (s.succeeded(tokenType, token), token))
              }
              monad.handleError(fetched) {
                case declined: TokenWallet.Declined => monad.error(declined)
                case NonFatal(failure)              =>
                  monad.flatMap(cell.modify(s => (s.failed(tokenType, failure), ()))) { _ =>
                    monad.error(failure)
                  }
              }
    }

private[mediawiki4s] object TokenWallet:

  /** The failure of a fetch that declined to run; never recorded or shared. */
  final class Declined extends Exception("the token fetch declined to run") with NoStackTrace

  /** `rounds` counts the ended fetches per type; `failures` holds the last failed fetch of a type
    * with its round, until a fetch of that type succeeds or the wallet is cleared.
    */
  private final case class State(
      tokens: Map[String, String],
      rounds: Map[String, Long],
      failures: Map[String, (Long, Throwable)]
  ):
    def ended(tokenType: String): Long = rounds.getOrElse(tokenType, 0L)

    def succeeded(tokenType: String, token: String): State =
      State(
        tokens.updated(tokenType, token),
        rounds.updated(tokenType, ended(tokenType) + 1),
        failures - tokenType
      )

    def failed(tokenType: String, failure: Throwable): State =
      val round = ended(tokenType) + 1
      copy(
        rounds = rounds.updated(tokenType, round),
        failures = failures.updated(tokenType, round -> failure)
      )

    /** Names the cached types only; a token never reaches a log line. */
    override def toString: String =
      tokens.keys.toSeq.sorted.mkString("TokenWallet.State(", ", ", ")")

  private object State:
    val empty: State = State(Map.empty, Map.empty, Map.empty)
