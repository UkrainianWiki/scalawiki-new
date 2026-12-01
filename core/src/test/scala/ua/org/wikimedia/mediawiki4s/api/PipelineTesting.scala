package ua.org.wikimedia.mediawiki4s.api

import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.WikiConfig
import ua.org.wikimedia.mediawiki4s.api.ParamValue.*
import ua.org.wikimedia.mediawiki4s.testkit.*

/** What the pipeline specs share: a pipeline over a scripted backend and virtual time, and the one
  * read most of their steps script.
  */
private[api] object PipelineTesting:

  def fixture(steps: Step*)(
      config: WikiConfig = TestWiki.config
  ): (Pipeline[Identity], ScriptedBackend[Identity], VirtualTime[Identity]) =
    val backend = ScriptedBackend.sync(steps*)
    val time = VirtualTime[Identity]
    (new Pipeline(config, backend, time), backend, time)

  val q: ApiRequest = ApiRequest("query", "list" -> Single("allpages"))
  val ok: Reply = Reply.json("""{"batchcomplete":true}""")
  def qStep(reply: Reply): Step = Step.api("action" -> "query", "list" -> "allpages")(reply)
