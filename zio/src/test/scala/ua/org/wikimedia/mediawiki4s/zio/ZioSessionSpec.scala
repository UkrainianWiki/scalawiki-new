package ua.org.wikimedia.mediawiki4s.zio

import _root_.zio.Task
import ua.org.wikimedia.mediawiki4s.ZioEffectTestHelpers
import ua.org.wikimedia.mediawiki4s.api.ApiRuntime
import ua.org.wikimedia.mediawiki4s.session.SessionEffectBehaviours
import ua.org.wikimedia.mediawiki4s.zio.syntax.{*, given}

class ZioSessionSpec extends SessionEffectBehaviours[Task] with ZioEffectTestHelpers:

  val runtime: ApiRuntime[Task] = summon[ApiRuntime[Task]]

  def subject: String = "a session on ZIO Task"
