# Pekko Streams submodule Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a `pekko` submodule that exposes lazy, paginated `Source[A, NotUsed]` streams over the MediaWiki API, mirroring the existing `cats` and `zio` submodules, and rename ZIO methods to drop the `ZIO` suffix for consistency.

**Architecture:** A new `pekko/` sbt subproject depends on `core` and adds `syntax.scala` with `WikiPekkoSyntax` — an implicit class on `Wiki[F]` that uses `<:<` evidence to constrain `F` to `Future` and `Source.unfoldAsync` for lazy pagination. ZIO methods are renamed in the same branch.

**Tech Stack:** Apache Pekko Streams 1.1.3, sttp4 `pekko-http-backend` 4.0.22, ScalaTest 3.2.20, `scala.concurrent.Future`

---

## File map

| Action   | Path |
|----------|------|
| Modify   | `build.sbt` |
| Modify   | `zio/src/main/scala/ua/org/wikimedia/scalawiki/zio/syntax.scala` |
| Modify   | `zio/src/test/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersZIOSpec.scala` |
| Modify   | `zio/src/test/scala/ua/org/wikimedia/scalawiki/action/RevisionsZIOSpec.scala` |
| Create   | `pekko/src/main/scala/ua/org/wikimedia/scalawiki/pekko/syntax.scala` |
| Create   | `pekko/src/test/scala/ua/org/wikimedia/scalawiki/PekkoTestHelpers.scala` |
| Create   | `pekko/src/test/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersPekkoSpec.scala` |
| Create   | `pekko/src/test/scala/ua/org/wikimedia/scalawiki/action/RevisionsPekkoSpec.scala` |

---

### Task 1: Rename ZIO stream methods — drop the `ZIO` suffix

**Files:**
- Modify: `zio/src/main/scala/ua/org/wikimedia/scalawiki/zio/syntax.scala`
- Modify: `zio/src/test/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersZIOSpec.scala`
- Modify: `zio/src/test/scala/ua/org/wikimedia/scalawiki/action/RevisionsZIOSpec.scala`

- [ ] **Step 1: Rename the three methods in `zio/src/main/scala/ua/org/wikimedia/scalawiki/zio/syntax.scala`**

Replace the three public method names:

```scala
// line 29: was categoryMembersStreamZIO
def categoryMembersStreamZIO(

// line 51: was revisionsStreamByTitleZIO
def revisionsStreamByTitleZIO(

// line 62: was revisionsStreamByIdZIO
def revisionsStreamByIdZIO(
```

→

```scala
def categoryMembersStream(

def revisionsStreamByTitle(

def revisionsStreamById(
```

Also update the two internal call-sites on lines 57–58 and 66–68 where `revisionsStreamZIO` delegates — those private method names stay unchanged but the helper invocations inside `revisionsStreamByTitle`/`revisionsStreamById` already call `revisionsStreamZIO(...)` which is private and unchanged.

- [ ] **Step 2: Update `CategoryMembersZIOSpec.scala` — replace all call sites**

In `zio/src/test/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersZIOSpec.scala`, replace every occurrence of `categoryMembersStreamZIO` with `categoryMembersStream`:

```scala
// was:
val result = runZStream(wikiTask.categoryMembersStreamZIO("Category:Test"))
// becomes:
val result = runZStream(wikiTask.categoryMembersStream("Category:Test"))
```

Apply the same replacement to the two other occurrences in that file (lines 27 and 48).

- [ ] **Step 3: Update `RevisionsZIOSpec.scala` — replace all call sites**

In `zio/src/test/scala/ua/org/wikimedia/scalawiki/action/RevisionsZIOSpec.scala`:

- Replace `revisionsStreamByTitleZIO` → `revisionsStreamByTitle` (4 occurrences: lines 27, 63, 82, 102... wait, check the file — replace all occurrences of `revisionsStreamByTitleZIO` and `revisionsStreamByIdZIO`)
- Replace `revisionsStreamByIdZIO` → `revisionsStreamById` (occurrences on lines 42, 101, 120)

Also update the test description strings (the string argument to `should`) to drop the `ZIO` suffix for readability:

```scala
// was:
"revisionsStreamByTitleZIO" should "stream pages and handle continuation" in {
// becomes:
"revisionsStreamByTitle" should "stream pages and handle continuation" in {
```

Apply similarly for all `"revisionsStreamByIdZIO"` description strings.

- [ ] **Step 4: Verify ZIO tests still pass**

```
sbt "zio/test"
```

Expected: all tests pass (no compilation errors, no test failures).

- [ ] **Step 5: Commit**

```bash
git add zio/src/main/scala/ua/org/wikimedia/scalawiki/zio/syntax.scala \
        zio/src/test/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersZIOSpec.scala \
        zio/src/test/scala/ua/org/wikimedia/scalawiki/action/RevisionsZIOSpec.scala
git commit -m "refactor: drop ZIO suffix from zio stream method names"
```

---

### Task 2: Add `pekko` subproject to `build.sbt`

**Files:**
- Modify: `build.sbt`

- [ ] **Step 1: Add `PekkoVersion` val and `pekko` project to `build.sbt`**

After the `val ZioVersion` line, add:

```scala
val PekkoVersion = "1.1.3"
```

After the `lazy val zio` block (before `lazy val root`), add:

```scala
lazy val pekko = project
  .in(file("pekko"))
  .dependsOn(core % "compile->compile;test->test")
  .settings(
    name := "scalawiki-pekko",
    libraryDependencies ++= Seq(
      "com.softwaremill.sttp.client4" %% "pekko-http-backend" % SttpVersion,
      "org.apache.pekko"              %% "pekko-stream"        % PekkoVersion,
      "org.scalatest"                 %% "scalatest"           % ScalaTestVersion % Test
    )
  )
```

Update the `lazy val root` aggregate to include `pekko`:

```scala
lazy val root = project
  .in(file("."))
  .aggregate(core, cats, zio, pekko)
  .settings(publish / skip := true)
```

- [ ] **Step 2: Verify the build resolves**

```
sbt update
```

Expected: downloads resolve without errors. (No source files yet, so compilation is skipped.)

- [ ] **Step 3: Commit**

```bash
git add build.sbt
git commit -m "build: add pekko subproject with pekko-stream and pekko-http-backend deps"
```

---

### Task 3: Write failing test — `CategoryMembersPekkoSpec`

**Files:**
- Create: `pekko/src/test/scala/ua/org/wikimedia/scalawiki/PekkoTestHelpers.scala`
- Create: `pekko/src/test/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersPekkoSpec.scala`

- [ ] **Step 1: Create `PekkoTestHelpers.scala`**

```scala
package ua.org.wikimedia.scalawiki

import org.apache.pekko.actor.ActorSystem
import org.apache.pekko.stream.{Materializer, SystemMaterializer}
import org.apache.pekko.stream.scaladsl.{Sink, Source}
import org.apache.pekko.NotUsed
import scala.concurrent.{Await, ExecutionContext}
import scala.concurrent.duration._
import sttp.client4.testing.BackendStub
import sttp.client4.impl.scala.FutureMonad

import scala.concurrent.Future

trait PekkoTestHelpers {
  implicit val system: ActorSystem      = ActorSystem("scalawiki-test")
  implicit val mat: Materializer        = SystemMaterializer(system).materializer
  implicit val ec: ExecutionContext     = system.dispatcher

  protected def pekkoStub: BackendStub[Future] =
    BackendStub[Future](new FutureMonad)

  protected def runSource[A](source: Source[A, NotUsed]): List[A] =
    Await.result(source.runWith(Sink.seq), 5.seconds).toList
}
```

- [ ] **Step 2: Create `CategoryMembersPekkoSpec.scala`**

```scala
package ua.org.wikimedia.scalawiki.action

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.scalawiki.{PekkoTestHelpers, TestFixtures, Wiki}
import ua.org.wikimedia.scalawiki.pekko.syntax._

import scala.concurrent.Future

class CategoryMembersPekkoSpec extends AnyFlatSpec with Matchers with PekkoTestHelpers {

  private def loadFixture(name: String): String =
    TestFixtures.loadFixture("/categorymembers", name)

  private val page1Json = loadFixture("page1")
  private val page2Json = loadFixture("page2")

  private val stub = pekkoStub
    .whenRequestMatches(_.uri.params.get("cmcontinue").isEmpty)
    .thenRespondAdjust(page1Json)
    .whenRequestMatches(_.uri.params.get("cmcontinue").contains("page|TOKEN123|456"))
    .thenRespondAdjust(page2Json)

  private val wiki = Wiki[Future]("test.wikipedia.org", stub)

  "categoryMembersStream" should "emit all members from both pages" in {
    val result = runSource(wiki.categoryMembersStream("Category:Test"))
    result should have size 4
    result.map(_.title) shouldBe List(
      "Article One",
      "Article Two",
      "Article Three",
      "Category:Subcategory"
    )
  }

  it should "emit members in order across page boundaries" in {
    val result = runSource(wiki.categoryMembersStream("Category:Test"))
    result.map(_.pageid) shouldBe List(1, 2, 3, 4)
  }

  it should "respect the take limit without fetching unnecessary pages" in {
    val singlePageStub = pekkoStub
      .whenRequestMatches(_.uri.params.get("cmcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
    val wiki2  = Wiki[Future]("test.wikipedia.org", singlePageStub)
    val result = runSource(wiki2.categoryMembersStream("Category:Test").take(2))
    result should have size 2
    result.map(_.title) shouldBe List("Article One", "Article Two")
  }
}
```

- [ ] **Step 3: Run the test — verify it fails to compile (syntax object not yet defined)**

```
sbt "pekko/test"
```

Expected: compilation error — `object pekko` or `WikiPekkoSyntax` not found.

---

### Task 4: Implement `pekko/syntax.scala` — make CategoryMembers test pass

**Files:**
- Create: `pekko/src/main/scala/ua/org/wikimedia/scalawiki/pekko/syntax.scala`

- [ ] **Step 1: Create `syntax.scala`**

```scala
package ua.org.wikimedia.scalawiki.pekko

import org.apache.pekko.NotUsed
import org.apache.pekko.stream.scaladsl.Source
import scala.concurrent.{ExecutionContext, Future}
import sttp.model.Uri
import ua.org.wikimedia.scalawiki.Wiki
import ua.org.wikimedia.scalawiki.model.{
  CategoryMember,
  CategoryMembersResponse,
  Page,
  RevisionsResponse
}

object syntax extends PekkoSyntax

trait PekkoSyntax {
  implicit final def wikiPekkoSyntax[F[_]](wiki: Wiki[F]): WikiPekkoSyntax[F] =
    new WikiPekkoSyntax(wiki)
}

final class WikiPekkoSyntax[F[_]](private val wiki: Wiki[F]) {

  def categoryMembersStream(title: String, limit: Int = 500)(implicit
      ev: F[CategoryMembersResponse] <:< Future[CategoryMembersResponse],
      ec: ExecutionContext
  ): Source[CategoryMember, NotUsed] =
    Source
      .unfoldAsync(Option(wiki.buildUrl(title, limit)): Option[Uri]) {
        case None => Future.successful(None)
        case Some(url) =>
          ev(wiki.get[CategoryMembersResponse](url)).map { response =>
            val nextUrl = response.continue.map(t => wiki.buildUrl(title, limit, Some(t)))
            Some((nextUrl, response.members))
          }
      }
      .mapConcat(identity)

  def revisionsStreamByTitle(
      titles: Seq[String],
      limit: Int = 10,
      fetchContent: Boolean = false
  )(implicit
      ev: F[RevisionsResponse] <:< Future[RevisionsResponse],
      ec: ExecutionContext
  ): Source[Page, NotUsed] =
    revisionsStream(token => wiki.buildUrl(titles, None, limit, token, fetchContent))

  def revisionsStreamById(
      ids: Seq[Long],
      limit: Int = 10,
      fetchContent: Boolean = false
  )(implicit
      ev: F[RevisionsResponse] <:< Future[RevisionsResponse],
      ec: ExecutionContext
  ): Source[Page, NotUsed] =
    revisionsStream(token => wiki.buildUrl(Nil, Some(ids), limit, token, fetchContent))

  private def revisionsStream(
      url: Option[String] => Uri
  )(implicit
      ev: F[RevisionsResponse] <:< Future[RevisionsResponse],
      ec: ExecutionContext
  ): Source[Page, NotUsed] =
    Source
      .unfoldAsync(Some(None): Option[Option[String]]) {
        case None => Future.successful(None)
        case Some(token) =>
          ev(wiki.get[RevisionsResponse](url(token))).map { response =>
            val nextToken = response.continue.map(Some(_))
            Some((nextToken, response.pages))
          }
      }
      .mapConcat(identity)
}
```

- [ ] **Step 2: Run CategoryMembers test — verify it passes**

```
sbt "pekko/testOnly ua.org.wikimedia.scalawiki.action.CategoryMembersPekkoSpec"
```

Expected: all 3 tests pass.

- [ ] **Step 3: Commit**

```bash
git add pekko/src/main/scala/ua/org/wikimedia/scalawiki/pekko/syntax.scala \
        pekko/src/test/scala/ua/org/wikimedia/scalawiki/PekkoTestHelpers.scala \
        pekko/src/test/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersPekkoSpec.scala
git commit -m "feat: add pekko submodule with categoryMembersStream"
```

---

### Task 5: Write and pass `RevisionsPekkoSpec`

**Files:**
- Create: `pekko/src/test/scala/ua/org/wikimedia/scalawiki/action/RevisionsPekkoSpec.scala`

- [ ] **Step 1: Create `RevisionsPekkoSpec.scala`**

```scala
package ua.org.wikimedia.scalawiki.action

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.scalawiki.{PekkoTestHelpers, TestFixtures, Wiki}
import ua.org.wikimedia.scalawiki.pekko.syntax._

import scala.concurrent.Future

class RevisionsPekkoSpec extends AnyFlatSpec with Matchers with PekkoTestHelpers {

  private def loadFixture(name: String): String =
    TestFixtures.loadFixture("/revisions", name)

  private val page1Json          = loadFixture("page1")
  private val page2Json          = loadFixture("page2")
  private val page1NoContentJson = loadFixture("page1_no_content")
  private val page2NoContentJson = loadFixture("page2_no_content")

  "revisionsStreamByTitle" should "stream pages and handle continuation" in {
    val stub = pekkoStub
      .whenRequestMatches(_.uri.params.get("rvcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(_.uri.params.get("rvcontinue").contains("20231027145510|1182154321"))
      .thenRespondAdjust(page2Json)

    val wiki  = Wiki[Future]("test.wikipedia.org", stub)
    val pages = runSource(wiki.revisionsStreamByTitle(Seq("Main Page")))

    pages should have size 2
    pages.map(_.title) shouldBe List("Main Page", "Main Page")
    pages.flatMap(_.revisions).map(_.revid) shouldBe List(1182154321L, 1182154000L)
  }

  "revisionsStreamById" should "stream pages and handle continuation" in {
    val stub = pekkoStub
      .whenRequestMatches(_.uri.params.get("rvcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(_.uri.params.get("rvcontinue").contains("20231027145510|1182154321"))
      .thenRespondAdjust(page2Json)

    val wiki  = Wiki[Future]("test.wikipedia.org", stub)
    val pages = runSource(wiki.revisionsStreamById(Seq(15580374L)))

    pages should have size 2
    pages.map(_.pageid) shouldBe List(15580374L, 15580374L)
    pages.flatMap(_.revisions).map(_.revid) shouldBe List(1182154321L, 1182154000L)
  }

  "revisionsStreamByTitle" should "omit content from rvprop by default" in {
    val stub = pekkoStub
      .whenRequestMatches(req =>
        req.uri.params.get("rvprop").exists(!_.contains("content")) &&
          req.uri.params.get("rvcontinue").isEmpty
      )
      .thenRespondAdjust(page1NoContentJson)
      .whenRequestMatches(req =>
        req.uri.params.get("rvprop").exists(!_.contains("content")) &&
          req.uri.params.get("rvcontinue").contains("20231027145510|1182154321")
      )
      .thenRespondAdjust(page2NoContentJson)

    val wiki  = Wiki[Future]("test.wikipedia.org", stub)
    val pages = runSource(wiki.revisionsStreamByTitle(Seq("Main Page")))
    pages.flatMap(_.revisions) should have size 2
    pages.flatMap(_.revisions).forall(_.content.isEmpty) shouldBe true
  }

  "revisionsStreamByTitle" should "include content in rvprop when fetchContent = true" in {
    val stub = pekkoStub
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

    val wiki  = Wiki[Future]("test.wikipedia.org", stub)
    val pages = runSource(wiki.revisionsStreamByTitle(Seq("Main Page"), fetchContent = true))
    pages.flatMap(_.revisions) should have size 2
    pages.flatMap(_.revisions).forall(_.content.isDefined) shouldBe true
  }

  "revisionsStreamById" should "omit content from rvprop by default" in {
    val stub = pekkoStub
      .whenRequestMatches(req =>
        req.uri.params.get("rvprop").exists(!_.contains("content")) &&
          req.uri.params.get("rvcontinue").isEmpty
      )
      .thenRespondAdjust(page1NoContentJson)
      .whenRequestMatches(req =>
        req.uri.params.get("rvprop").exists(!_.contains("content")) &&
          req.uri.params.get("rvcontinue").contains("20231027145510|1182154321")
      )
      .thenRespondAdjust(page2NoContentJson)

    val wiki  = Wiki[Future]("test.wikipedia.org", stub)
    val pages = runSource(wiki.revisionsStreamById(Seq(15580374L)))
    pages.flatMap(_.revisions) should have size 2
    pages.flatMap(_.revisions).forall(_.content.isEmpty) shouldBe true
  }

  "revisionsStreamById" should "include content in rvprop when fetchContent = true" in {
    val stub = pekkoStub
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

    val wiki  = Wiki[Future]("test.wikipedia.org", stub)
    val pages = runSource(wiki.revisionsStreamById(Seq(15580374L), fetchContent = true))
    pages.flatMap(_.revisions) should have size 2
    pages.flatMap(_.revisions).forall(_.content.isDefined) shouldBe true
  }
}
```

- [ ] **Step 2: Run revisions test — verify it passes**

```
sbt "pekko/testOnly ua.org.wikimedia.scalawiki.action.RevisionsPekkoSpec"
```

Expected: all 6 tests pass. The `revisionsStreamByTitle` and `revisionsStreamById` methods are already implemented in `syntax.scala` from Task 4.

- [ ] **Step 3: Run full test suite to confirm no regressions**

```
sbt test
```

Expected: all tests across `core`, `cats`, `zio`, `pekko` pass.

- [ ] **Step 4: Commit**

```bash
git add pekko/src/test/scala/ua/org/wikimedia/scalawiki/action/RevisionsPekkoSpec.scala
git commit -m "test: add RevisionsPekkoSpec"
```
