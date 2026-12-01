package ua.org.wikimedia.mediawiki4s

import ua.org.wikimedia.mediawiki4s.testkit.*

/** What the write specs share: the read of `Sandbox` that `wiki.pages` sends before a guarded edit,
  * the guarded edit itself, the two answers an edit gets most often, a count of the edits sent, and
  * the end of every scripted write case.
  */
private[mediawiki4s] object EditTesting:

  /** The timestamp of every revision the reads here answer with. */
  val T = "2026-01-01T00:00:00Z"

  /** The read of `Sandbox`, answering its revision `rev` (page id 7) with `content`. */
  def read(rev: Long, content: String): Step =
    TestSession.readText("Sandbox")(Reply.json(TestSession.pageJson("Sandbox", 7, rev, T, content)))

  /** The read of `Sandbox`, answering that the page does not exist. */
  val missing: Step =
    TestSession.readText("Sandbox")(Reply.json(TestSession.missingJson("Sandbox")))

  /** The edit of `Sandbox` that `save` and `edit` send for a page read at revision `rev`. */
  def write(rev: Long, text: String)(reply: Reply): Step =
    Step.write(
      "action" -> "edit",
      "title" -> "Sandbox",
      "text" -> text,
      "summary" -> "s",
      "baserevid" -> rev.toString,
      "starttimestamp" -> T,
      "nocreate" -> ""
    )(reply)

  /** `Sandbox` (page 7) saved as revision 11 over revision 10. */
  def saved: Reply = Reply.fixture("/edit", "saved")

  /** An `editconflict` error. */
  def conflict: Reply = Reply.fixture("/errors", "editconflict")

  /** How many of `sent` are `action=edit`. */
  def edits(sent: Seq[SentRequest]): Int = sent.count(_.params.get("action").contains("edit"))

  /** How many requests after the login are `action=edit`. */
  def edits(fx: LoggedIn): Int = edits(fx.sent)

  /** `body`, then `fx.backend.assertExhausted()`, also when `body` fails: a script mismatch the
    * code under test swallowed, or a step left unsent, fails the case.
    */
  def exhausted[A](fx: LoggedIn)(body: => A): A =
    try body
    finally fx.backend.assertExhausted()
