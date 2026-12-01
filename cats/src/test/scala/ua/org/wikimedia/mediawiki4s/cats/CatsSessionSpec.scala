package ua.org.wikimedia.mediawiki4s.cats

import _root_.cats.effect.IO
import ua.org.wikimedia.mediawiki4s.CatsEffectTestHelpers
import ua.org.wikimedia.mediawiki4s.api.ApiRuntime
import ua.org.wikimedia.mediawiki4s.cats.syntax.{*, given}
import ua.org.wikimedia.mediawiki4s.session.SessionEffectBehaviours

class CatsSessionSpec extends SessionEffectBehaviours[IO] with CatsEffectTestHelpers:

  val runtime: ApiRuntime[IO] = summon[ApiRuntime[IO]]

  def subject: String = "a session on cats-effect IO"
