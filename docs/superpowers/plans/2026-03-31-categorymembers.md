# Categorymembers Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Implement `API:Categorymembers` support with sync auto-paginating `categoryMembers` and lazy fs2 `categoryMembersStream`, generalising `Wiki` and `HttpClient` over `F[_]` using sttp's `Identity`/`Backend[F]` pattern.

**Architecture:** `HttpClient[F[_]]` is generalised to return `F[T]` using `backend.monad` (`sttp.monad.MonadError[F]`); for `F = Identity` this is synchronous and transparent. `Wiki[F[_]]` wraps a `Backend[F]` and gains `CategoryMembersModule[F]`. `categoryMembersStream` is restricted to `F` with `cats.effect.Async[F]` and uses `fs2.Stream.unfoldChunkEval` for lazy page-by-page fetching.

**Tech Stack:** Scala 2.13, sttp4 (`Backend[F]`, `BackendStub[F]`, `MonadError[F]`), cats-effect 3 (`IO`, `Async`), fs2 3 (`Stream`, `Chunk`), upickle / ujson, ScalaTest FlatSpec.

---

## File Map

| Action   | Path |
|----------|------|
| Modify   | `build.sbt` |
| Modify   | `src/main/scala/ua/org/wikimedia/scalawiki/HttpClient.scala` |
| Modify   | `src/main/scala/ua/org/wikimedia/scalawiki/Wiki.scala` |
| Modify   | `src/main/scala/ua/org/wikimedia/scalawiki/action/ParamInfoModule.scala` |
| Create   | `src/main/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersModule.scala` |
| Create   | `src/main/scala/ua/org/wikimedia/scalawiki/model/CategoryMember.scala` |
| Create   | `src/main/scala/ua/org/wikimedia/scalawiki/model/CategoryMembersResponse.scala` |
| Create   | `src/test/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersSpec.scala` |
| Create   | `src/test/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersIntegrationSpec.scala` |
| Create   | `src/test/resources/categorymembers/page1.json` |
| Create   | `src/test/resources/categorymembers/page2.json` |

---

## Task 1: Add cats-effect, fs2, and sttp-cats dependencies

**Files:**
- Modify: `build.sbt`

- [ ] **Step 1: Add version constants and dependencies**

Replace the existing `build.sbt` content with:

```scala
ThisBuild / version := "0.1.0-SNAPSHOT"

ThisBuild / scalaVersion := "2.13.18"

val SttpVersion        = "4.0.21"
val ScalaTestVersion   = "3.2.20"
val CatsEffectVersion  = "3.5.7"
val Fs2Version         = "3.11.0"

lazy val root = (project in file("."))
  .settings(
    name := "scalawiki-new",
    libraryDependencies ++= Seq(
      "com.softwaremill.sttp.client4" %% "core"         % SttpVersion,
      "com.softwaremill.sttp.client4" %% "upickle"      % SttpVersion,
      "com.softwaremill.sttp.client4" %% "cats"         % SttpVersion,
      "org.typelevel"                 %% "cats-effect"  % CatsEffectVersion,
      "co.fs2"                        %% "fs2-core"     % Fs2Version,
      "org.scalatest"                 %% "scalatest"    % ScalaTestVersion % Test
    )
  )

// Extract dependency source jars to target/dep-sources/ as plain .scala/.java files.
// Run `sbt extractDepSources` once (or after adding new dependencies).
// Claude Code can then Grep/Read directly inside target/dep-sources/ instead of
// searching the web for library API signatures.
lazy val extractDepSources = taskKey[File]("Extract dependency source jars to target/dep-sources")

extractDepSources := {
  val report = (Test / updateClassifiers).value
  val outDir = target.value / "dep-sources"
  val log    = streams.value.log
  IO.createDirectory(outDir)
  for {
    config      <- report.configurations
    module      <- config.modules
    (art, file) <- module.artifacts
    if art.classifier.contains("sources") && file.exists()
  } {
    val m    = module.module
    val dest = outDir / m.organization / s"${m.name}-${m.revision}"
    if (!dest.exists()) {
      IO.createDirectory(dest)
      IO.unzip(file, dest)
      log.info(s"Extracted ${m.name} ${m.revision}")
    }
  }
  outDir
}
```

- [ ] **Step 2: Verify compilation with new dependencies**

```
sbt compile
```

Expected: `[success]` — new JARs are resolved and project compiles.

- [ ] **Step 3: Commit**

```bash
git add build.sbt
git commit -m "Add cats-effect, fs2, and sttp-cats dependencies"
```

---

## Task 2: Generalise HttpClient[F[_]], Wiki[F[_]], ParamInfoModule[F[_]]

This is a pure refactor. No new logic. Existing tests must still pass unchanged.

**Files:**
- Modify: `src/main/scala/ua/org/wikimedia/scalawiki/HttpClient.scala`
- Modify: `src/main/scala/ua/org/wikimedia/scalawiki/Wiki.scala`
- Modify: `src/main/scala/ua/org/wikimedia/scalawiki/action/ParamInfoModule.scala`

- [ ] **Step 1: Generalise HttpClient.scala**

Replace the full content of `src/main/scala/ua/org/wikimedia/scalawiki/HttpClient.scala`:

```scala
package ua.org.wikimedia.scalawiki

import sttp.client4._
import sttp.client4.upicklejson.default._
import sttp.model.Uri
import sttp.shared.Identity

case class Email(localPart: String, domain: String) {
  override def toString: String = s"$localPart@$domain"
}

object Email {
  val author = Email("intracer", "gmail.com")
}

trait HttpClient[F[_]] {

  def backend: Backend[F]

  def get[T: upickleApi.Reader: IsOption](url: Uri): F[T] =
    backend.monad.map(
      basicRequest
        .header("User-Agent", s"ScalaWiki/1.0 (https://github.com/intracer/scalawiki-new; ${Email.author})")
        .get(url)
        .response(asJsonOrFail[T])
        .send(backend)
    )(_.body)

}

class HttpClientDefault(override val backend: SyncBackend = DefaultSyncBackend())
    extends HttpClient[Identity]
```

Key changes:
- `HttpClient` gains `[F[_]]`; `backend` is now `Backend[F]`
- `get` uses `backend.monad.map(...)(_.body)` instead of `.send(...).body` — `MonadError[Identity].map` is plain function application so sync callers see no difference
- `HttpClientDefault` now explicitly extends `HttpClient[Identity]`

- [ ] **Step 2: Generalise ParamInfoModule.scala**

Replace the full content of `src/main/scala/ua/org/wikimedia/scalawiki/action/ParamInfoModule.scala`:

```scala
package ua.org.wikimedia.scalawiki.action

import ua.org.wikimedia.scalawiki.{HttpClient, Site}
import ua.org.wikimedia.scalawiki.model.ParamInfo

/**
 * https://www.mediawiki.org/wiki/API:Parameter_information
 */
trait ParamInfoModule[F[_]] extends Site with HttpClient[F] {

  def paramInfo(module: Module): F[ParamInfo] = {
    val url = baseUrl.withParams(
      "action" -> "paraminfo",
      "format" -> "json",
      "modules" -> module.fullName,
      "helpformat" -> "none",
      "formatversion" -> "2"
    )

    get[ParamInfo](url)
  }

}
```

For `F = Identity`, `F[ParamInfo] = ParamInfo` — existing callers see no type change.

- [ ] **Step 3: Generalise Wiki.scala**

Replace the full content of `src/main/scala/ua/org/wikimedia/scalawiki/Wiki.scala`:

```scala
package ua.org.wikimedia.scalawiki

import sttp.client4.{Backend, DefaultSyncBackend, UriContext}
import sttp.shared.Identity
import ua.org.wikimedia.scalawiki.action.{Modules, ParamInfoModule}

trait Site {

  def host: String

  def baseUrl = uri"https://$host/w/api.php"

}

case class Wiki[F[_]](host: String, override val backend: Backend[F])
    extends HttpClient[F] with Site with ParamInfoModule[F]

object Wiki {

  /** Convenience constructor that infers F = Identity from DefaultSyncBackend. */
  def apply(host: String): Wiki[Identity] = new Wiki(host, DefaultSyncBackend())

  def main(args: Array[String]): Unit = {
    val wiki = Wiki("test.wikipedia.org")
    println(wiki.paramInfo(Modules.Main))
    println(wiki.paramInfo(Modules.ParamInfo))
    println(wiki.paramInfo(Modules.CategoryMembers))
  }
}
```

Note: `CategoryMembersModule[F]` is not yet mixed in — it will be added in Task 5 once the module exists.

- [ ] **Step 4: Run existing tests — must all pass**

```
sbt test
```

Expected output (abridged):
```
[info] ParamInfoSpec:
[info] - paramInfo(Modules.Main) should parse the main module
[info] - paramInfo(Modules.ParamInfo) should parse the paraminfo module
[info] - paramInfo(Modules.Query) should parse the query module
[info] - paramInfo(Modules.CategoryMembers) should parse the categorymembers module
[info] Run completed in ...
[info] All tests passed.
```

- [ ] **Step 5: Commit**

```bash
git add src/main/scala/ua/org/wikimedia/scalawiki/HttpClient.scala \
        src/main/scala/ua/org/wikimedia/scalawiki/Wiki.scala \
        src/main/scala/ua/org/wikimedia/scalawiki/action/ParamInfoModule.scala
git commit -m "Generalise HttpClient, Wiki, ParamInfoModule over F[_]"
```

---

## Task 3: CategoryMember model (TDD)

**Files:**
- Create: `src/main/scala/ua/org/wikimedia/scalawiki/model/CategoryMember.scala`
- Modify: `src/test/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersSpec.scala` (create file)

- [ ] **Step 1: Write the failing test**

Create `src/test/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersSpec.scala`:

```scala
package ua.org.wikimedia.scalawiki.action

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.scalawiki.model.CategoryMember
import upickle.default._

class CategoryMembersSpec extends AnyFlatSpec with Matchers {

  "CategoryMember" should "parse from a JSON object" in {
    val json   = """{"pageid": 42, "ns": 0, "title": "TestPage"}"""
    val result = read[CategoryMember](json)
    result shouldBe CategoryMember(42, 0, "TestPage")
  }

}
```

- [ ] **Step 2: Run test to confirm it fails**

```
sbt "testOnly ua.org.wikimedia.scalawiki.action.CategoryMembersSpec"
```

Expected: compilation failure — `CategoryMember` not found.

- [ ] **Step 3: Implement CategoryMember**

Create `src/main/scala/ua/org/wikimedia/scalawiki/model/CategoryMember.scala`:

```scala
package ua.org.wikimedia.scalawiki.model

import upickle.default._

case class CategoryMember(pageid: Int, ns: Int, title: String)

object CategoryMember {
  implicit val rw: Reader[CategoryMember] = macroR[CategoryMember]
}
```

- [ ] **Step 4: Run test to confirm it passes**

```
sbt "testOnly ua.org.wikimedia.scalawiki.action.CategoryMembersSpec"
```

Expected:
```
[info] CategoryMembersSpec:
[info] CategoryMember
[info] - should parse from a JSON object
[info] All tests passed.
```

- [ ] **Step 5: Commit**

```bash
git add src/main/scala/ua/org/wikimedia/scalawiki/model/CategoryMember.scala \
        src/test/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersSpec.scala
git commit -m "Add CategoryMember model with upickle reader"
```

---

## Task 4: Fixture JSON files + CategoryMembersResponse model (TDD)

**Files:**
- Create: `src/test/resources/categorymembers/page1.json`
- Create: `src/test/resources/categorymembers/page2.json`
- Create: `src/main/scala/ua/org/wikimedia/scalawiki/model/CategoryMembersResponse.scala`
- Modify: `src/test/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersSpec.scala`

- [ ] **Step 1: Create fixture files**

Create `src/test/resources/categorymembers/page1.json` (has `continue` token):

```json
{
  "batchcomplete": false,
  "continue": {
    "cmcontinue": "page|TOKEN123|456",
    "continue": "||"
  },
  "query": {
    "categorymembers": [
      {"pageid": 1, "ns": 0, "title": "Article One"},
      {"pageid": 2, "ns": 0, "title": "Article Two"}
    ]
  }
}
```

Create `src/test/resources/categorymembers/page2.json` (final page, no `continue`):

```json
{
  "batchcomplete": true,
  "query": {
    "categorymembers": [
      {"pageid": 3, "ns": 0, "title": "Article Three"},
      {"pageid": 4, "ns": 14, "title": "Category:Subcategory"}
    ]
  }
}
```

- [ ] **Step 2: Add failing tests for CategoryMembersResponse**

Append to `src/test/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersSpec.scala`:

```scala
  // --- Fixture loading helper (add at the top of the class) ---
  // Place this method inside the class, above the existing test:
  private def loadFixture(name: String): String = {
    val stream = getClass.getResourceAsStream(s"/categorymembers/$name.json")
    require(stream != null, s"Fixture not found: /categorymembers/$name.json")
    val source = scala.io.Source.fromInputStream(stream)
    try source.mkString finally source.close()
  }
```

After the `CategoryMember` test block, add:

```scala
  "CategoryMembersResponse" should "parse a page with a continuation token" in {
    val result = read[CategoryMembersResponse](loadFixture("page1"))
    result.members should have size 2
    result.members.head shouldBe CategoryMember(1, 0, "Article One")
    result.members.last shouldBe CategoryMember(2, 0, "Article Two")
    result.continue shouldBe Some("page|TOKEN123|456")
  }

  it should "parse a final page without a continuation token" in {
    val result = read[CategoryMembersResponse](loadFixture("page2"))
    result.members should have size 2
    result.members.head shouldBe CategoryMember(3, 0, "Article Three")
    result.members.last shouldBe CategoryMember(4, 14, "Category:Subcategory")
    result.continue shouldBe None
  }
```

Also add the import at the top of the file:

```scala
import ua.org.wikimedia.scalawiki.model.CategoryMembersResponse
```

The full file at this point:

```scala
package ua.org.wikimedia.scalawiki.action

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.scalawiki.model.{CategoryMember, CategoryMembersResponse}
import upickle.default._

class CategoryMembersSpec extends AnyFlatSpec with Matchers {

  private def loadFixture(name: String): String = {
    val stream = getClass.getResourceAsStream(s"/categorymembers/$name.json")
    require(stream != null, s"Fixture not found: /categorymembers/$name.json")
    val source = scala.io.Source.fromInputStream(stream)
    try source.mkString finally source.close()
  }

  "CategoryMember" should "parse from a JSON object" in {
    val json   = """{"pageid": 42, "ns": 0, "title": "TestPage"}"""
    val result = read[CategoryMember](json)
    result shouldBe CategoryMember(42, 0, "TestPage")
  }

  "CategoryMembersResponse" should "parse a page with a continuation token" in {
    val result = read[CategoryMembersResponse](loadFixture("page1"))
    result.members should have size 2
    result.members.head shouldBe CategoryMember(1, 0, "Article One")
    result.members.last shouldBe CategoryMember(2, 0, "Article Two")
    result.continue shouldBe Some("page|TOKEN123|456")
  }

  it should "parse a final page without a continuation token" in {
    val result = read[CategoryMembersResponse](loadFixture("page2"))
    result.members should have size 2
    result.members.head shouldBe CategoryMember(3, 0, "Article Three")
    result.members.last shouldBe CategoryMember(4, 14, "Category:Subcategory")
    result.continue shouldBe None
  }

}
```

- [ ] **Step 3: Run tests to confirm they fail**

```
sbt "testOnly ua.org.wikimedia.scalawiki.action.CategoryMembersSpec"
```

Expected: compilation failure — `CategoryMembersResponse` not found.

- [ ] **Step 4: Implement CategoryMembersResponse**

Create `src/main/scala/ua/org/wikimedia/scalawiki/model/CategoryMembersResponse.scala`:

```scala
package ua.org.wikimedia.scalawiki.model

import ujson.Obj
import upickle.default._

/** Internal model for a single API response page from list=categorymembers.
  * Not part of the public API.
  */
case class CategoryMembersResponse(members: List[CategoryMember], continue: Option[String])

object CategoryMembersResponse {

  implicit val rw: Reader[CategoryMembersResponse] =
    reader[ujson.Value].map[CategoryMembersResponse] {
      case Obj(obj) =>
        // "query.categorymembers" holds the member array; "continue.cmcontinue" is the
        // pagination token — it lives at the top level alongside "query", not inside it.
        val members  = obj("query")("categorymembers").transform(reader[List[CategoryMember]])
        val continue = obj.get("continue").flatMap(_.obj.get("cmcontinue")).map(_.str)
        CategoryMembersResponse(members, continue)
    }

}
```

- [ ] **Step 5: Run tests to confirm they pass**

```
sbt "testOnly ua.org.wikimedia.scalawiki.action.CategoryMembersSpec"
```

Expected:
```
[info] CategoryMembersSpec:
[info] CategoryMember
[info] - should parse from a JSON object
[info] CategoryMembersResponse
[info] - should parse a page with a continuation token
[info] - should parse a final page without a continuation token
[info] All tests passed.
```

- [ ] **Step 6: Commit**

```bash
git add src/test/resources/categorymembers/ \
        src/main/scala/ua/org/wikimedia/scalawiki/model/CategoryMembersResponse.scala \
        src/test/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersSpec.scala
git commit -m "Add CategoryMembersResponse model and fixture JSON files"
```

---

## Task 5: CategoryMembersModule — sync auto-paginating categoryMembers (TDD)

**Files:**
- Create: `src/main/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersModule.scala`
- Modify: `src/main/scala/ua/org/wikimedia/scalawiki/Wiki.scala`
- Modify: `src/test/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersSpec.scala`

- [ ] **Step 1: Add failing tests for sync categoryMembers**

Append the following to `CategoryMembersSpec` (inside the class, after the `CategoryMembersResponse` tests). Also add the missing imports at the top of the file.

Full updated file:

```scala
package ua.org.wikimedia.scalawiki.action

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.testing.SyncBackendStub
import ua.org.wikimedia.scalawiki.Wiki
import ua.org.wikimedia.scalawiki.model.{CategoryMember, CategoryMembersResponse}
import upickle.default._

class CategoryMembersSpec extends AnyFlatSpec with Matchers {

  private def loadFixture(name: String): String = {
    val stream = getClass.getResourceAsStream(s"/categorymembers/$name.json")
    require(stream != null, s"Fixture not found: /categorymembers/$name.json")
    val source = scala.io.Source.fromInputStream(stream)
    try source.mkString finally source.close()
  }

  private val page1Json = loadFixture("page1")
  private val page2Json = loadFixture("page2")

  "CategoryMember" should "parse from a JSON object" in {
    val json   = """{"pageid": 42, "ns": 0, "title": "TestPage"}"""
    val result = read[CategoryMember](json)
    result shouldBe CategoryMember(42, 0, "TestPage")
  }

  "CategoryMembersResponse" should "parse a page with a continuation token" in {
    val result = read[CategoryMembersResponse](page1Json)
    result.members should have size 2
    result.members.head shouldBe CategoryMember(1, 0, "Article One")
    result.members.last shouldBe CategoryMember(2, 0, "Article Two")
    result.continue shouldBe Some("page|TOKEN123|456")
  }

  it should "parse a final page without a continuation token" in {
    val result = read[CategoryMembersResponse](page2Json)
    result.members should have size 2
    result.members.head shouldBe CategoryMember(3, 0, "Article Three")
    result.members.last shouldBe CategoryMember(4, 14, "Category:Subcategory")
    result.continue shouldBe None
  }

  // Stub serves page1 for any request without cmcontinue, page2 when cmcontinue matches.
  // If categoryMembers forgets to pass the token, the stub throws "no behaviour stubbed"
  // — the test would fail with an exception rather than a wrong result.
  private val syncStub: SyncBackendStub =
    SyncBackendStub
      .whenRequestMatches(_.uri.params.get("cmcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(_.uri.params.get("cmcontinue").contains("page|TOKEN123|456"))
      .thenRespondAdjust(page2Json)

  "categoryMembers" should "auto-paginate and collect all members from both pages" in {
    val wiki   = Wiki("test.wikipedia.org", syncStub)
    val result = wiki.categoryMembers("Category:Test")
    result should have size 4
    result.map(_.title) shouldBe List(
      "Article One", "Article Two", "Article Three", "Category:Subcategory"
    )
  }

  it should "preserve member order across page boundaries" in {
    val wiki   = Wiki("test.wikipedia.org", syncStub)
    val result = wiki.categoryMembers("Category:Test")
    result.map(_.pageid) shouldBe List(1, 2, 3, 4)
  }

}
```

- [ ] **Step 2: Run tests to confirm the new ones fail**

```
sbt "testOnly ua.org.wikimedia.scalawiki.action.CategoryMembersSpec"
```

Expected: compilation failure — `wiki.categoryMembers` not found.

- [ ] **Step 3: Create CategoryMembersModule.scala**

Create `src/main/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersModule.scala`:

```scala
package ua.org.wikimedia.scalawiki.action

import cats.effect.Async
import fs2.{Chunk, Stream}
import sttp.model.Uri
import ua.org.wikimedia.scalawiki.{HttpClient, Site}
import ua.org.wikimedia.scalawiki.model.{CategoryMember, CategoryMembersResponse}

/**
 * https://www.mediawiki.org/wiki/API:Categorymembers
 */
trait CategoryMembersModule[F[_]] extends Site with HttpClient[F] {

  /** Fetch all members of a category, following cmcontinue tokens until exhausted.
    *
    * For F = Identity (SyncBackend) this runs synchronously.
    * For F = IO the returned IO, when run, performs all requests sequentially.
    */
  def categoryMembers(title: String, limit: Int = 500): F[List[CategoryMember]] = {
    val monad = backend.monad

    def go(token: Option[String], acc: List[CategoryMember]): F[List[CategoryMember]] =
      monad.flatMap(get[CategoryMembersResponse](buildUrl(title, limit, token))) { response =>
        response.continue match {
          case Some(next) => go(Some(next), acc ++ response.members)
          case None       => monad.unit(acc ++ response.members)
        }
      }

    go(None, Nil)
  }

  /** Stream category members lazily, one API page per fs2 chunk.
    *
    * Requires cats.effect.Async[F] — not available for F = Identity.
    * The next HTTP request is only issued when the stream consumer exhausts the current chunk.
    *
    * State encoding: Some(None) = fetch first page; Some(Some(token)) = fetch next page;
    * None = done (returned after the last page so the stream terminates cleanly).
    */
  def categoryMembersStream(title: String, limit: Int = 500)(
      implicit F: Async[F]
  ): Stream[F, CategoryMember] =
    Stream.unfoldChunkEval[F, Option[Option[String]], CategoryMember](Some(None)) {
      case None => F.pure(None)
      case Some(token) =>
        F.map(get[CategoryMembersResponse](buildUrl(title, limit, token))) { response =>
          val chunk = Chunk.seq(response.members)
          val next  = response.continue.map(t => Some(Some(t)))
          Some((chunk, next))
        }
    }

  private def buildUrl(title: String, limit: Int, cmcontinue: Option[String]): Uri =
    baseUrl
      .withParams(
        "action"        -> "query",
        "list"          -> "categorymembers",
        "cmtitle"       -> title,
        "cmlimit"       -> limit.toString,
        "format"        -> "json",
        "formatversion" -> "2"
      )
      .addParam("cmcontinue", cmcontinue)

}
```

- [ ] **Step 4: Mix CategoryMembersModule into Wiki**

Update `src/main/scala/ua/org/wikimedia/scalawiki/Wiki.scala` — add `CategoryMembersModule[F]` to the `Wiki` class and its import:

```scala
package ua.org.wikimedia.scalawiki

import sttp.client4.{Backend, DefaultSyncBackend, UriContext}
import sttp.shared.Identity
import ua.org.wikimedia.scalawiki.action.{Modules, ParamInfoModule, CategoryMembersModule}

trait Site {

  def host: String

  def baseUrl = uri"https://$host/w/api.php"

}

case class Wiki[F[_]](host: String, override val backend: Backend[F])
    extends HttpClient[F] with Site with ParamInfoModule[F] with CategoryMembersModule[F]

object Wiki {

  /** Convenience constructor that infers F = Identity from DefaultSyncBackend. */
  def apply(host: String): Wiki[Identity] = new Wiki(host, DefaultSyncBackend())

  def main(args: Array[String]): Unit = {
    val wiki = Wiki("test.wikipedia.org")
    println(wiki.paramInfo(Modules.Main))
    println(wiki.paramInfo(Modules.ParamInfo))
    println(wiki.paramInfo(Modules.CategoryMembers))
  }
}
```

- [ ] **Step 5: Run all tests — all must pass**

```
sbt test
```

Expected:
```
[info] CategoryMembersSpec:
[info] CategoryMember
[info] - should parse from a JSON object
[info] CategoryMembersResponse
[info] - should parse a page with a continuation token
[info] - should parse a final page without a continuation token
[info] categoryMembers
[info] - should auto-paginate and collect all members from both pages
[info] - should preserve member order across page boundaries
[info] ParamInfoSpec:
[info] ...all 4 paramInfo tests...
[info] All tests passed.
```

- [ ] **Step 6: Commit**

```bash
git add src/main/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersModule.scala \
        src/main/scala/ua/org/wikimedia/scalawiki/Wiki.scala \
        src/test/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersSpec.scala
git commit -m "Implement CategoryMembersModule with sync auto-paginating categoryMembers"
```

---

## Task 6: categoryMembersStream — fs2 lazy streaming (TDD)

The `categoryMembersStream` method already exists in `CategoryMembersModule` from Task 5. This task adds the unit tests and verifies the implementation.

**Files:**
- Modify: `src/test/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersSpec.scala`

- [ ] **Step 1: Add failing stream tests**

`categoryMembersStream` needs `Wiki[IO]`. The `BackendStub[IO]` from sttp requires a `sttp.monad.MonadError[IO]` instance, provided by `sttp.client4.impl.cats.CatsMonadAsyncError` (from the `"com.softwaremill.sttp.client4" %% "cats"` artifact added in Task 1).

Replace the full content of `CategoryMembersSpec.scala`:

```scala
package ua.org.wikimedia.scalawiki.action

import cats.effect.IO
import cats.effect.unsafe.implicits.global
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.impl.cats.CatsMonadAsyncError
import sttp.client4.testing.{BackendStub, SyncBackendStub}
import ua.org.wikimedia.scalawiki.Wiki
import ua.org.wikimedia.scalawiki.model.{CategoryMember, CategoryMembersResponse}
import upickle.default._

class CategoryMembersSpec extends AnyFlatSpec with Matchers {

  private def loadFixture(name: String): String = {
    val stream = getClass.getResourceAsStream(s"/categorymembers/$name.json")
    require(stream != null, s"Fixture not found: /categorymembers/$name.json")
    val source = scala.io.Source.fromInputStream(stream)
    try source.mkString finally source.close()
  }

  private val page1Json = loadFixture("page1")
  private val page2Json = loadFixture("page2")

  // ---------------------------------------------------------------------------
  // Model tests
  // ---------------------------------------------------------------------------

  "CategoryMember" should "parse from a JSON object" in {
    val json   = """{"pageid": 42, "ns": 0, "title": "TestPage"}"""
    val result = read[CategoryMember](json)
    result shouldBe CategoryMember(42, 0, "TestPage")
  }

  "CategoryMembersResponse" should "parse a page with a continuation token" in {
    val result = read[CategoryMembersResponse](page1Json)
    result.members should have size 2
    result.members.head shouldBe CategoryMember(1, 0, "Article One")
    result.members.last shouldBe CategoryMember(2, 0, "Article Two")
    result.continue shouldBe Some("page|TOKEN123|456")
  }

  it should "parse a final page without a continuation token" in {
    val result = read[CategoryMembersResponse](page2Json)
    result.members should have size 2
    result.members.head shouldBe CategoryMember(3, 0, "Article Three")
    result.members.last shouldBe CategoryMember(4, 14, "Category:Subcategory")
    result.continue shouldBe None
  }

  // ---------------------------------------------------------------------------
  // Sync categoryMembers
  // ---------------------------------------------------------------------------

  private val syncStub: SyncBackendStub =
    SyncBackendStub
      .whenRequestMatches(_.uri.params.get("cmcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(_.uri.params.get("cmcontinue").contains("page|TOKEN123|456"))
      .thenRespondAdjust(page2Json)

  "categoryMembers" should "auto-paginate and collect all members from both pages" in {
    val wiki   = Wiki("test.wikipedia.org", syncStub)
    val result = wiki.categoryMembers("Category:Test")
    result should have size 4
    result.map(_.title) shouldBe List(
      "Article One", "Article Two", "Article Three", "Category:Subcategory"
    )
  }

  it should "preserve member order across page boundaries" in {
    val wiki   = Wiki("test.wikipedia.org", syncStub)
    val result = wiki.categoryMembers("Category:Test")
    result.map(_.pageid) shouldBe List(1, 2, 3, 4)
  }

  // ---------------------------------------------------------------------------
  // Stream categoryMembersStream (Wiki[IO])
  // ---------------------------------------------------------------------------

  // BackendStub[IO] needs a sttp.monad.MonadError[IO] — CatsMonadAsyncError bridges
  // cats-effect's Async[IO] to sttp's MonadError interface.
  private val ioStub =
    BackendStub[IO](new CatsMonadAsyncError[IO]())
      .whenRequestMatches(_.uri.params.get("cmcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(_.uri.params.get("cmcontinue").contains("page|TOKEN123|456"))
      .thenRespondAdjust(page2Json)

  private val wikiIO = Wiki[IO]("test.wikipedia.org", ioStub)

  "categoryMembersStream" should "emit all members from both pages" in {
    val result = wikiIO.categoryMembersStream("Category:Test").compile.toList.unsafeRunSync()
    result should have size 4
    result.map(_.title) shouldBe List(
      "Article One", "Article Two", "Article Three", "Category:Subcategory"
    )
  }

  it should "emit members in order across page boundaries" in {
    val result = wikiIO.categoryMembersStream("Category:Test").compile.toList.unsafeRunSync()
    result.map(_.pageid) shouldBe List(1, 2, 3, 4)
  }

  it should "respect the take limit without fetching unnecessary pages" in {
    // Taking only 2 members (first page has 2) should not trigger a second HTTP request.
    // The stub would throw if an unexpected request arrived, so this verifies laziness.
    val singlePageStub =
      BackendStub[IO](new CatsMonadAsyncError[IO]())
        .whenRequestMatches(_.uri.params.get("cmcontinue").isEmpty)
        .thenRespondAdjust(page1Json)
    val wiki2  = Wiki[IO]("test.wikipedia.org", singlePageStub)
    val result = wiki2.categoryMembersStream("Category:Test").take(2).compile.toList.unsafeRunSync()
    result should have size 2
    result.map(_.title) shouldBe List("Article One", "Article Two")
  }

}
```

- [ ] **Step 2: Run tests to confirm stream tests compile and pass**

```
sbt "testOnly ua.org.wikimedia.scalawiki.action.CategoryMembersSpec"
```

Expected: all tests pass, including the three `categoryMembersStream` tests.

If you see a `ClassNotFoundException` for `CatsMonadAsyncError`, run `sbt extractDepSources` to confirm the class path, then verify the import. In sttp 4.x the class lives in `sttp.client4.impl.cats.CatsMonadAsyncError`.

- [ ] **Step 3: Run the full test suite**

```
sbt test
```

Expected: all tests pass.

- [ ] **Step 4: Commit**

```bash
git add src/test/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersSpec.scala
git commit -m "Add unit tests for categoryMembersStream with BackendStub[IO]"
```

---

## Task 7: Integration tests

**Files:**
- Create: `src/test/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersIntegrationSpec.scala`

- [ ] **Step 1: Create integration test file**

Create `src/test/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersIntegrationSpec.scala`:

```scala
package ua.org.wikimedia.scalawiki.action

import cats.effect.IO
import cats.effect.unsafe.implicits.global
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.tags.Slow
import sttp.client4.httpclient.cats.HttpClientCatsBackend
import ua.org.wikimedia.scalawiki.Wiki

@Slow
class CategoryMembersIntegrationSpec extends AnyFlatSpec with Matchers {

  private val syncWiki = Wiki("test.wikipedia.org")

  "categoryMembers" should "return a non-empty list from the live API" in {
    val result = syncWiki.categoryMembers("Category:MediaWiki")
    result should not be empty
    result.foreach { m =>
      m.pageid should be > 0
      m.title should not be empty
    }
  }

  "categoryMembersStream" should "emit members lazily and support early termination" in {
    val result = HttpClientCatsBackend.resource[IO]().use { backend =>
      val wiki = Wiki[IO]("test.wikipedia.org", backend)
      wiki.categoryMembersStream("Category:MediaWiki").take(5).compile.toList
    }.unsafeRunSync()

    result should have size 5
    result.foreach { m =>
      m.pageid should be > 0
      m.title should not be empty
    }
  }

}
```

- [ ] **Step 2: Run integration tests to confirm they pass against live API**

```
sbt "testOnly ua.org.wikimedia.scalawiki.action.CategoryMembersIntegrationSpec"
```

Expected: both tests pass. These make real HTTP requests to `test.wikipedia.org`; ensure network access is available.

- [ ] **Step 3: Run the full test suite (excludes @Slow by default)**

```
sbt test
```

Expected: all non-integration tests pass. `@Slow` tests are excluded from the default run.

- [ ] **Step 4: Commit**

```bash
git add src/test/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersIntegrationSpec.scala
git commit -m "Add integration tests for categoryMembers and categoryMembersStream"
```

---

## Self-Review Checklist

- [x] **Spec coverage:** All spec sections mapped — `HttpClient[F]` generalisation (§1), `CategoryMember` model (§2.1), `CategoryMembersResponse` with custom reader (§2.2), `categoryMembers` auto-pagination via `MonadError[F]` (§3.1), `categoryMembersStream` via `unfoldChunkEval` (§3.2), request parameters incl. optional `cmcontinue` (§4), dependencies (§5), both unit and integration tests (§6).
- [x] **Placeholder scan:** No TBD/TODO. All code is complete. Import paths given for `CatsMonadAsyncError` with a fallback note for verification.
- [x] **Type consistency:** `CategoryMembersResponse` / `CategoryMember` used consistently across all tasks. `Wiki[F[_]]` / `HttpClient[F[_]]` / `ParamInfoModule[F[_]]` / `CategoryMembersModule[F[_]]` parameterisation is consistent. `buildUrl` private method signature matches usages in both `categoryMembers` and `categoryMembersStream`.
