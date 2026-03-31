# Optional Revision Content Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a `fetchContent: Boolean = false` parameter to all four revision query methods so callers can opt into fetching full wikitext, eliminating the 40-second integration test caused by downloading content for ~500 revisions by default.

**Architecture:** `buildUrl` in `RevisionsModule` currently hardcodes `content` in `rvprop`. We add `fetchContent` to `buildUrl` and surface it on all four public methods (`revisionsByTitle`, `revisionsById`, `revisionsStreamByTitle`, `revisionsStreamById`). Default is `false`. No model changes needed — `Revision.content` is already `Option[String]` and returns `None` when `slots` is absent from the API response.

**Tech Stack:** Scala 2.13, sttp4 `SyncBackendStub` / `BackendStub[IO]`, ScalaTest FlatSpec, sbt

---

## File Map

- **Modify:** `src/main/scala/ua/org/wikimedia/scalawiki/action/RevisionsModule.scala` — add `fetchContent` param to `buildUrl` and all four public methods
- **Create:** `src/test/resources/revisions/page1_no_content.json` — fixture without `slots`, mirrors page1.json
- **Create:** `src/test/resources/revisions/page2_no_content.json` — fixture without `slots`, mirrors page2.json
- **Modify:** `src/test/scala/ua/org/wikimedia/scalawiki/action/RevisionsSpec.scala` — add tests verifying `rvprop` URL parameter for both cases
- **No changes needed:** `src/test/scala/ua/org/wikimedia/scalawiki/action/RevisionsIntegrationSpec.scala` — automatically benefits from new default

---

### Task 1: Create no-content fixtures

**Files:**
- Create: `src/test/resources/revisions/page1_no_content.json`
- Create: `src/test/resources/revisions/page2_no_content.json`

These are copies of the existing fixtures with `slots` removed, representing what the MediaWiki API returns when `content` is absent from `rvprop`.

- [ ] **Step 1: Create `page1_no_content.json`**

```json
{
  "continue": { "rvcontinue": "20231027145510|1182154321", "continue": "||" },
  "query": {
    "pages": [
      {
        "pageid": 15580374,
        "ns": 0,
        "title": "Main Page",
        "revisions": [
          {
            "revid": 1182154321,
            "parentid": 1182154000,
            "user": "ExampleUser",
            "userid": 12345,
            "timestamp": "2023-10-27T14:55:10Z",
            "comment": "Fixed a typo"
          }
        ]
      }
    ]
  }
}
```

- [ ] **Step 2: Create `page2_no_content.json`**

```json
{
  "query": {
    "pages": [
      {
        "pageid": 15580374,
        "ns": 0,
        "title": "Main Page",
        "revisions": [
          {
            "revid": 1182154000,
            "parentid": 1182153000,
            "user": "AnotherUser",
            "userid": 67890,
            "timestamp": "2023-10-27T14:00:00Z",
            "comment": "Previous revision"
          }
        ]
      }
    ]
  }
}
```

- [ ] **Step 3: Commit**

```bash
git add src/test/resources/revisions/page1_no_content.json src/test/resources/revisions/page2_no_content.json
git commit -m "test: add no-content revision fixtures"
```

---

### Task 2: Add failing tests for `fetchContent` parameter

**Files:**
- Modify: `src/test/scala/ua/org/wikimedia/scalawiki/action/RevisionsSpec.scala`

Add four new test cases (one per public method) that verify the `rvprop` URL parameter. Tests are written against the not-yet-implemented API, so they will fail to compile until Task 3.

- [ ] **Step 1: Add `loadFixture` calls and new test cases to `RevisionsSpec`**

Add these four test cases after the existing ones in `RevisionsSpec.scala`. The `loadFixture` helper already exists in the file.

```scala
  private val page1NoContentJson = loadFixture("page1_no_content")
  private val page2NoContentJson = loadFixture("page2_no_content")

  "revisionsByTitle" should "omit content from rvprop by default" in {
    val stub = SyncBackendStub
      .whenRequestMatches(req =>
        req.uri.params.get("rvprop").forall(!_.contains("content")) &&
          req.uri.params.get("rvcontinue").isEmpty
      )
      .thenRespondAdjust(page1NoContentJson)
      .whenRequestMatches(req =>
        req.uri.params.get("rvprop").forall(!_.contains("content")) &&
          req.uri.params.get("rvcontinue").contains("20231027145510|1182154321")
      )
      .thenRespondAdjust(page2NoContentJson)

    val wiki = Wiki("test.wikipedia.org", stub)
    val pages = wiki.revisionsByTitle(Seq("Main Page"))
    pages should have size 1
    pages.head.revisions should have size 2
    pages.head.revisions.forall(_.content.isEmpty) shouldBe true
  }

  "revisionsByTitle" should "include content in rvprop when fetchContent = true" in {
    val stub = SyncBackendStub
      .whenRequestMatches(req =>
        req.uri.params.get("rvprop").exists(_.contains("content")) &&
          req.uri.params.get("rvcontinue").isEmpty
      )
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(req =>
        req.uri.params.get("rvprop").exists(_.contains("content")) &&
          req.uri.params.get("rvcontinue").contains("20231027145510|1182154321")
      )
      .thenRespondAdjust(page2Json)

    val wiki = Wiki("test.wikipedia.org", stub)
    val pages = wiki.revisionsByTitle(Seq("Main Page"), fetchContent = true)
    pages should have size 1
    pages.head.revisions should have size 2
    pages.head.revisions.forall(_.content.isDefined) shouldBe true
  }

  "revisionsStreamByTitle" should "omit content from rvprop by default" in {
    import cats.effect.IO
    import cats.effect.unsafe.implicits.global
    import sttp.client4.impl.cats.CatsMonadAsyncError

    val stub = sttp.client4.testing.BackendStub[IO](new CatsMonadAsyncError[IO])
      .whenRequestMatches(req =>
        req.uri.params.get("rvprop").forall(!_.contains("content")) &&
          req.uri.params.get("rvcontinue").isEmpty
      )
      .thenRespondAdjust(page1NoContentJson)
      .whenRequestMatches(req =>
        req.uri.params.get("rvprop").forall(!_.contains("content")) &&
          req.uri.params.get("rvcontinue").contains("20231027145510|1182154321")
      )
      .thenRespondAdjust(page2NoContentJson)

    val wiki = Wiki[IO]("test.wikipedia.org", stub)
    val pages = wiki.revisionsStreamByTitle(Seq("Main Page")).compile.toList.unsafeRunSync()
    pages should not be empty
    pages.flatMap(_.revisions).forall(_.content.isEmpty) shouldBe true
  }

  "revisionsStreamByTitle" should "include content in rvprop when fetchContent = true" in {
    import cats.effect.IO
    import cats.effect.unsafe.implicits.global
    import sttp.client4.impl.cats.CatsMonadAsyncError

    val stub = sttp.client4.testing.BackendStub[IO](new CatsMonadAsyncError[IO])
      .whenRequestMatches(req =>
        req.uri.params.get("rvprop").exists(_.contains("content")) &&
          req.uri.params.get("rvcontinue").isEmpty
      )
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(req =>
        req.uri.params.get("rvprop").exists(_.contains("content")) &&
          req.uri.params.get("rvcontinue").contains("20231027145510|1182154321")
      )
      .thenRespondAdjust(page2Json)

    val wiki = Wiki[IO]("test.wikipedia.org", stub)
    val pages = wiki.revisionsStreamByTitle(Seq("Main Page"), fetchContent = true).compile.toList.unsafeRunSync()
    pages should not be empty
    pages.flatMap(_.revisions).forall(_.content.isDefined) shouldBe true
  }
```

- [ ] **Step 2: Run the tests to confirm compile failure**

```bash
sbt "testOnly ua.org.wikimedia.scalawiki.action.RevisionsSpec"
```

Expected: compile error — `fetchContent` is not a parameter on `revisionsByTitle` / `revisionsStreamByTitle`.

---

### Task 3: Implement `fetchContent` in `RevisionsModule`

**Files:**
- Modify: `src/main/scala/ua/org/wikimedia/scalawiki/action/RevisionsModule.scala`

- [ ] **Step 1: Add `fetchContent` parameter to all four public methods and `buildUrl`**

Replace the entire content of `RevisionsModule.scala` with:

```scala
package ua.org.wikimedia.scalawiki.action
import cats.effect.Async
import fs2.{Chunk, Stream}
import sttp.model.Uri
import ua.org.wikimedia.scalawiki.{HttpClient, Site}
import ua.org.wikimedia.scalawiki.model.{Page, RevisionsResponse}
trait RevisionsModule[F[_]] extends Site with HttpClient[F] {
  def revisionsByTitle(titles: Seq[String], limit: Int = 10, fetchContent: Boolean = false): F[List[Page]] = {
    val monad = backend.monad
    def go(token: Option[String], acc: Map[Long, Page]): F[List[Page]] =
      monad.flatMap(get[RevisionsResponse](buildUrl(titles, None, limit, token, fetchContent))) { response =>
        val updatedAcc = response.pages.foldLeft(acc) { (m, page) =>
          val existing = m.getOrElse(page.pageid, page.copy(revisions = Nil))
          m.updated(page.pageid, existing.copy(revisions = existing.revisions ++ page.revisions))
        }
        response.continue match {
          case Some(next) => go(Some(next), updatedAcc)
          case None       => monad.unit(updatedAcc.values.toList)
        }
      }
    go(None, Map.empty)
  }

  def revisionsById(ids: Seq[Long], limit: Int = 10, fetchContent: Boolean = false): F[List[Page]] = {
    val monad = backend.monad
    def go(token: Option[String], acc: Map[Long, Page]): F[List[Page]] =
      monad.flatMap(get[RevisionsResponse](buildUrl(Nil, Some(ids), limit, token, fetchContent))) { response =>
        val updatedAcc = response.pages.foldLeft(acc) { (m, page) =>
          val existing = m.getOrElse(page.pageid, page.copy(revisions = Nil))
          m.updated(page.pageid, existing.copy(revisions = existing.revisions ++ page.revisions))
        }
        response.continue match {
          case Some(next) => go(Some(next), updatedAcc)
          case None       => monad.unit(updatedAcc.values.toList)
        }
      }
    go(None, Map.empty)
  }

  def revisionsStreamByTitle(titles: Seq[String], limit: Int = 10, fetchContent: Boolean = false)(implicit F: Async[F]): Stream[F, Page] = {
    Stream.unfoldChunkEval[F, Option[Option[String]], Page](Some(None)) {
      case None => F.pure(None)
      case Some(token) =>
        F.map(get[RevisionsResponse](buildUrl(titles, None, limit, token, fetchContent))) { response =>
          val chunk = Chunk.from(response.pages)
          Some((chunk, response.continue.map(Some(_))))
        }
    }
  }

  def revisionsStreamById(ids: Seq[Long], limit: Int = 10, fetchContent: Boolean = false)(implicit F: Async[F]): Stream[F, Page] = {
    Stream.unfoldChunkEval[F, Option[Option[String]], Page](Some(None)) {
      case None => F.pure(None)
      case Some(token) =>
        F.map(get[RevisionsResponse](buildUrl(Nil, Some(ids), limit, token, fetchContent))) { response =>
          val chunk = Chunk.from(response.pages)
          Some((chunk, response.continue.map(Some(_))))
        }
    }
  }

  private def buildUrl(titles: Seq[String], ids: Option[Seq[Long]], limit: Int, rvcontinue: Option[String], fetchContent: Boolean): Uri = {
    val rvprop = if (fetchContent) "ids|timestamp|user|userid|comment|content"
                 else "ids|timestamp|user|userid|comment"
    val base = baseUrl.withParams(
      "action" -> "query",
      "prop" -> "revisions",
      "rvprop" -> rvprop,
      "rvlimit" -> limit.toString,
      "format" -> "json",
      "formatversion" -> "2"
    )
    val withTargets = if (titles.nonEmpty) base.addParam("titles", titles.mkString("|"))
                      else base.addParam("pageids", ids.get.mkString("|"))
    withTargets.addParam("rvcontinue", rvcontinue)
  }
}
```

- [ ] **Step 2: Run all unit tests**

```bash
sbt "testOnly ua.org.wikimedia.scalawiki.action.RevisionsSpec"
```

Expected: all tests pass including the four new ones.

- [ ] **Step 3: Run the full test suite (excluding slow integration tests)**

```bash
sbt "testOnly ua.org.wikimedia.scalawiki.action.RevisionsSpec ua.org.wikimedia.scalawiki.model.RevisionsSpec"
```

Expected: all pass.

- [ ] **Step 4: Commit**

```bash
git add src/main/scala/ua/org/wikimedia/scalawiki/action/RevisionsModule.scala \
        src/test/scala/ua/org/wikimedia/scalawiki/action/RevisionsSpec.scala
git commit -m "feat: make content optional in revision query methods (default: false)"
```
