package ua.org.wikimedia.mediawiki4s

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.model.EditResult
import ua.org.wikimedia.mediawiki4s.modules.{Edit, EditError, EditParams}

/** `wiki.pages` writes against the disposable wiki. `wiki` and `other` are two sessions of the same
  * account; each case writes to a page of its own that no earlier run has used.
  */
class EditContainerSpec extends AnyFlatSpec with Matchers:

  "save" should "create a page, replace it, and report an unchanged text" taggedAs Container in {
    val wiki = ContainerWiki.loggedIn()
    val title = ContainerWiki.uniqueTitle("Edit")
    wiki.pages.save(title, "line A", "s") should matchPattern {
      case EditResult.Saved(_, _, None, _, _, true) =>
    }
    wiki.pages.save(title, "line B", "s") should matchPattern {
      case EditResult.Saved(_, _, Some(_), _, _, false) =>
    }
    wiki.pages.save(title, "line B", "s") should matchPattern { case EditResult.Unchanged(_, _) => }
    wiki.pages.text(title).map(_.content) shouldBe Some("line B")
  }

  "an edit based on an old revision" should "fail with EditError.Conflict, also against the same account" taggedAs Container in {
    val wiki = ContainerWiki.loggedIn()
    val other = ContainerWiki.loggedIn()
    val title = ContainerWiki.uniqueTitle("Edit")
    wiki.pages.save(title, "line A", "s")
    val base = wiki.pages.text(title).get
    other.pages.save(title, "line B", "s")
    an[EditError.Conflict] should be thrownBy
      wiki.call(Edit(EditParams(title).text("line C").baserevid(base.revId).nocreate()))
  }

  "edit" should "retry on a conflict and build on the other edit" taggedAs Container in {
    val wiki = ContainerWiki.loggedIn()
    val other = ContainerWiki.loggedIn()
    val title = ContainerWiki.uniqueTitle("Edit")
    wiki.pages.save(title, "line A", "s")
    var calls = 0
    val result = wiki.pages.edit(title, "s") { text =>
      calls += 1
      if calls == 1 then other.pages.save(title, "line B", "s")
      text.replace("line", "row")
    }
    result shouldBe a[EditResult.Saved]
    wiki.pages.text(title).map(_.content) shouldBe Some("row B")
    calls shouldBe 2
  }

  "addSection" should "append a section with its heading" taggedAs Container in {
    val wiki = ContainerWiki.loggedIn()
    val title = ContainerWiki.uniqueTitle("Edit")
    wiki.pages.save(title, "intro", "s")
    wiki.pages.addSection(title, "Heading", "body", "s")
    val content = wiki.pages.text(title).map(_.content).getOrElse("")
    content should include("== Heading ==")
    content should include("body")
  }
