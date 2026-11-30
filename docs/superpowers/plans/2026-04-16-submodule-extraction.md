# Submodule Extraction Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Split the single `root` sbt module into `core`, `cats`, and `zio` submodules so each only pulls in the dependencies it needs, with effect-specific streaming methods moved to implicit class syntax enrichment.

**Architecture:** `core` contains `HttpClient[F]`, `Wiki[F]`, models, and action modules with generic `F[_]` methods only. `cats` and `zio` depend on `core` and expose streaming methods via `WikiCatsSyntax` / `WikiZioSyntax` implicit classes, following the same pattern used by sttp4 itself.

**Tech Stack:** Scala 2.13, sbt multi-project build, sttp4, cats-effect + fs2 (cats module), ZIO + zio-streams (zio module), ScalaTest FlatSpec.

---

## File Map

**Modified:**
- `build.sbt` — complete rewrite to multi-project

**Moved + modified (core main):**
- `src/main/…/action/CategoryMembersModule.scala` → `core/src/main/…/action/CategoryMembersModule.scala` — remove stream methods, change `buildUrl` to `private[scalawiki]`
- `src/main/…/action/RevisionsModule.scala` → `core/src/main/…/action/RevisionsModule.scala` — remove stream methods, change `buildUrl` to `private[scalawiki]`

**Moved verbatim (core main):**
- `src/main/…/HttpClient.scala` → `core/src/main/…/HttpClient.scala`
- `src/main/…/Wiki.scala` → `core/src/main/…/Wiki.scala`
- `src/main/…/action/Module.scala` → `core/src/main/…/action/Module.scala`
- `src/main/…/action/ParamInfoModule.scala` → `core/src/main/…/action/ParamInfoModule.scala`
- `src/main/…/model/*.scala` → `core/src/main/…/model/*.scala`

**Moved + modified (core test):**
- `src/test/…/action/CategoryMembersSpec.scala` → `core/src/test/…/action/CategoryMembersSpec.scala` — strip IO stream tests
- `src/test/…/action/RevisionsSpec.scala` → `core/src/test/…/action/RevisionsSpec.scala` — strip IO stream tests

**Moved verbatim (core test):**
- `src/test/…/TestFixtures.scala` → `core/src/test/…/TestFixtures.scala`
- `src/test/…/action/ParamInfoActionSpec.scala` → `core/src/test/…/action/ParamInfoActionSpec.scala`
- `src/test/…/action/ParamInfoIntegrationSpec.scala` → `core/src/test/…/action/ParamInfoIntegrationSpec.scala`
- `src/test/…/model/*.scala` → `core/src/test/…/model/*.scala`
- `src/test/resources/**` → `core/src/test/resources/**`

**New (cats):**
- `cats/src/main/…/cats/syntax.scala` — `WikiCatsSyntax` implicit class with `categoryMembersStream`, `revisionsStreamByTitle`, `revisionsStreamById`

**Moved + modified (cats test):**
- `src/test/…/CatsEffectTestHelpers.scala` → `cats/src/test/…/CatsEffectTestHelpers.scala`
- `src/test/…/action/CategoryMembersSpec.scala` (IO stream part) → `cats/src/test/…/action/CategoryMembersSpec.scala` — add syntax import
- `src/test/…/action/RevisionsSpec.scala` (IO stream part) → `cats/src/test/…/action/RevisionsSpec.scala` — add syntax import
- `src/test/…/action/CategoryMembersIntegrationSpec.scala` → `cats/src/test/…/action/CategoryMembersIntegrationSpec.scala` — add syntax import
- `src/test/…/action/RevisionsIntegrationSpec.scala` → `cats/src/test/…/action/RevisionsIntegrationSpec.scala` — add syntax import

**New (zio):**
- `zio/src/main/…/zio/syntax.scala` — `WikiZioSyntax` implicit class with `categoryMembersStreamZIO`, `revisionsStreamByTitleZIO`, `revisionsStreamByIdZIO`

**Moved + modified (zio test):**
- `src/test/…/ZioEffectTestHelpers.scala` → `zio/src/test/…/ZioEffectTestHelpers.scala`
- `src/test/…/action/CategoryMembersZIOSpec.scala` → `zio/src/test/…/action/CategoryMembersZIOSpec.scala` — add syntax import
- `src/test/…/action/RevisionsZIOSpec.scala` → `zio/src/test/…/action/RevisionsZIOSpec.scala` — add syntax import

**Deleted at end:**
- All of `src/` (old single-module sources, superseded by submodule layout)

---

## Task 1: Rewrite build.sbt

**Files:**
- Modify: `build.sbt`

- [ ] **Step 1: Write new build.sbt**

Replace the entire file with:

```scala
ThisBuild / version := "0.1.0-SNAPSHOT"

ThisBuild / scalaVersion := "2.13.18"

val SttpVersion       = "4.0.21"
val ScalaTestVersion  = "3.2.20"
val CatsEffectVersion = "3.7.0"
val Fs2Version        = "3.13.0"
val ZioVersion        = "2.1.17"
val ZioStreamsVersion  = "2.1.17"

lazy val core = project
  .in(file("core"))
  .settings(
    name := "scalawiki-core",
    libraryDependencies ++= Seq(
      "com.softwaremill.sttp.client4" %% "core"      % SttpVersion,
      "com.softwaremill.sttp.client4" %% "upickle"   % SttpVersion,
      "org.scalatest"                 %% "scalatest" % ScalaTestVersion % Test
    )
  )

lazy val cats = project
  .in(file("cats"))
  .dependsOn(core % "compile->compile;test->test")
  .settings(
    name := "scalawiki-cats",
    libraryDependencies ++= Seq(
      "com.softwaremill.sttp.client4" %% "cats"        % SttpVersion,
      "org.typelevel"                 %% "cats-effect" % CatsEffectVersion,
      "co.fs2"                        %% "fs2-core"    % Fs2Version,
      "org.scalatest"                 %% "scalatest"   % ScalaTestVersion % Test
    )
  )

lazy val zio = project
  .in(file("zio"))
  .dependsOn(core % "compile->compile;test->test")
  .settings(
    name := "scalawiki-zio",
    libraryDependencies ++= Seq(
      "com.softwaremill.sttp.client4" %% "zio"         % SttpVersion,
      "dev.zio"                       %% "zio"         % ZioVersion,
      "dev.zio"                       %% "zio-streams" % ZioStreamsVersion,
      "org.scalatest"                 %% "scalatest"   % ScalaTestVersion % Test
    )
  )

lazy val root = project
  .in(file("."))
  .aggregate(core, cats, zio)

// Extract dependency source jars to target/dep-sources/ as plain .scala/.java files.
lazy val extractDepSources = taskKey[File]("Extract dependency source jars to target/dep-sources")

extractDepSources := {
  val report = (Test / updateClassifiers).value
  val outDir  = target.value / "dep-sources"
  val log     = streams.value.log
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

- [ ] **Step 2: Verify sbt loads (no sources yet)**

```bash
sbt projects
```

Expected output includes: `[info] 	 * root`, `[info] 	   core`, `[info] 	   cats`, `[info] 	   zio`

---

## Task 2: Populate core main sources

**Files:**
- Create: `core/src/main/scala/ua/org/wikimedia/scalawiki/HttpClient.scala`
- Create: `core/src/main/scala/ua/org/wikimedia/scalawiki/Wiki.scala`
- Create: `core/src/main/scala/ua/org/wikimedia/scalawiki/action/Module.scala`
- Create: `core/src/main/scala/ua/org/wikimedia/scalawiki/action/ParamInfoModule.scala`
- Create: `core/src/main/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersModule.scala`
- Create: `core/src/main/scala/ua/org/wikimedia/scalawiki/action/RevisionsModule.scala`
- Create: `core/src/main/scala/ua/org/wikimedia/scalawiki/model/*.scala`

- [ ] **Step 1: Create core directory structure**

```bash
mkdir -p core/src/main/scala/ua/org/wikimedia/scalawiki/action
mkdir -p core/src/main/scala/ua/org/wikimedia/scalawiki/model
```

- [ ] **Step 2: Copy verbatim main sources**

```bash
cp src/main/scala/ua/org/wikimedia/scalawiki/HttpClient.scala \
   core/src/main/scala/ua/org/wikimedia/scalawiki/HttpClient.scala

cp src/main/scala/ua/org/wikimedia/scalawiki/Wiki.scala \
   core/src/main/scala/ua/org/wikimedia/scalawiki/Wiki.scala

cp src/main/scala/ua/org/wikimedia/scalawiki/action/Module.scala \
   core/src/main/scala/ua/org/wikimedia/scalawiki/action/Module.scala

cp src/main/scala/ua/org/wikimedia/scalawiki/action/ParamInfoModule.scala \
   core/src/main/scala/ua/org/wikimedia/scalawiki/action/ParamInfoModule.scala

cp src/main/scala/ua/org/wikimedia/scalawiki/model/*.scala \
   core/src/main/scala/ua/org/wikimedia/scalawiki/model/
```

- [ ] **Step 3: Write core/action/CategoryMembersModule.scala (stream methods removed, buildUrl visibility changed)**

```scala
package ua.org.wikimedia.scalawiki.action

import sttp.model.Uri
import ua.org.wikimedia.scalawiki.{HttpClient, Site}
import ua.org.wikimedia.scalawiki.model.{CategoryMember, CategoryMembersResponse}

/** https://www.mediawiki.org/wiki/API:Categorymembers
  */
trait CategoryMembersModule[F[_]] extends Site with HttpClient[F] {

  /** Fetch all members of a category, following cmcontinue tokens until exhausted.
    *
    * For F = Identity (SyncBackend) this runs synchronously. For F = IO the returned IO, when run,
    * performs all requests sequentially.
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

  private[scalawiki] def buildUrl(
      title: String,
      limit: Int,
      cmcontinue: Option[String] = None
  ): Uri =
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

- [ ] **Step 4: Write core/action/RevisionsModule.scala (stream methods removed, buildUrl visibility changed)**

```scala
package ua.org.wikimedia.scalawiki.action

import sttp.model.Uri
import ua.org.wikimedia.scalawiki.{HttpClient, Site}
import ua.org.wikimedia.scalawiki.model.{Page, RevisionsResponse}

/** https://www.mediawiki.org/wiki/API:Revisions
  */
trait RevisionsModule[F[_]] extends Site with HttpClient[F] {

  def revisionsByTitle(
      titles: Seq[String],
      limit: Int = 10,
      fetchContent: Boolean = false
  ): F[List[Page]] =
    revisionsFetch(token => buildUrl(titles, None, limit, token, fetchContent))

  def revisionsById(
      ids: Seq[Long],
      limit: Int = 10,
      fetchContent: Boolean = false
  ): F[List[Page]] =
    revisionsFetch(token => buildUrl(Nil, Some(ids), limit, token, fetchContent))

  private def revisionsFetch(url: Option[String] => Uri): F[List[Page]] = {
    val monad = backend.monad
    def go(token: Option[String], acc: Map[Long, Page]): F[List[Page]] =
      monad.flatMap(get[RevisionsResponse](url(token))) { response =>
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

  private[scalawiki] def buildUrl(
      titles: Seq[String],
      ids: Option[Seq[Long]],
      limit: Int,
      rvcontinue: Option[String],
      fetchContent: Boolean
  ): Uri = {
    val rvprop =
      if (fetchContent) "ids|timestamp|user|userid|comment|content"
      else "ids|timestamp|user|userid|comment"
    val base = baseUrl.withParams(
      "action"        -> "query",
      "prop"          -> "revisions",
      "rvprop"        -> rvprop,
      "rvlimit"       -> limit.toString,
      "format"        -> "json",
      "formatversion" -> "2"
    )
    val withTargets =
      if (titles.nonEmpty) base.addParam("titles", titles.mkString("|"))
      else base.addParam("pageids", ids.get.mkString("|"))
    withTargets.addParam("rvcontinue", rvcontinue)
  }
}
```

- [ ] **Step 5: Verify core compiles**

```bash
sbt "core/compile"
```

Expected: `[success]`

---

## Task 3: Populate core test sources and resources

**Files:**
- Create: `core/src/test/scala/ua/org/wikimedia/scalawiki/TestFixtures.scala`
- Create: `core/src/test/scala/ua/org/wikimedia/scalawiki/action/ParamInfoActionSpec.scala`
- Create: `core/src/test/scala/ua/org/wikimedia/scalawiki/action/ParamInfoIntegrationSpec.scala`
- Create: `core/src/test/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersSpec.scala`
- Create: `core/src/test/scala/ua/org/wikimedia/scalawiki/action/RevisionsSpec.scala`
- Create: `core/src/test/scala/ua/org/wikimedia/scalawiki/model/*.scala`
- Create: `core/src/test/resources/**`

- [ ] **Step 1: Create core test directory structure**

```bash
mkdir -p core/src/test/scala/ua/org/wikimedia/scalawiki/action
mkdir -p core/src/test/scala/ua/org/wikimedia/scalawiki/model
mkdir -p core/src/test/resources/categorymembers
mkdir -p core/src/test/resources/paraminfo
mkdir -p core/src/test/resources/revisions
```

- [ ] **Step 2: Copy verbatim test sources**

```bash
cp src/test/scala/ua/org/wikimedia/scalawiki/TestFixtures.scala \
   core/src/test/scala/ua/org/wikimedia/scalawiki/TestFixtures.scala

cp src/test/scala/ua/org/wikimedia/scalawiki/action/ParamInfoActionSpec.scala \
   core/src/test/scala/ua/org/wikimedia/scalawiki/action/ParamInfoActionSpec.scala

cp src/test/scala/ua/org/wikimedia/scalawiki/action/ParamInfoIntegrationSpec.scala \
   core/src/test/scala/ua/org/wikimedia/scalawiki/action/ParamInfoIntegrationSpec.scala

cp src/test/scala/ua/org/wikimedia/scalawiki/model/*.scala \
   core/src/test/scala/ua/org/wikimedia/scalawiki/model/

cp src/test/resources/categorymembers/*.json core/src/test/resources/categorymembers/
cp src/test/resources/paraminfo/*.json       core/src/test/resources/paraminfo/
cp src/test/resources/revisions/*.json       core/src/test/resources/revisions/
```

- [ ] **Step 3: Write core/test/action/CategoryMembersSpec.scala (sync tests only)**

```scala
package ua.org.wikimedia.scalawiki.action

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.testing.SyncBackendStub
import ua.org.wikimedia.scalawiki.{TestFixtures, Wiki}

class CategoryMembersSpec extends AnyFlatSpec with Matchers {

  private def loadFixture(name: String): String =
    TestFixtures.loadFixture("/categorymembers", name)

  private val page1Json = loadFixture("page1")
  private val page2Json = loadFixture("page2")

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
      "Article One",
      "Article Two",
      "Article Three",
      "Category:Subcategory"
    )
  }

  it should "preserve member order across page boundaries" in {
    val wiki   = Wiki("test.wikipedia.org", syncStub)
    val result = wiki.categoryMembers("Category:Test")
    result.map(_.pageid) shouldBe List(1, 2, 3, 4)
  }
}
```

- [ ] **Step 4: Write core/test/action/RevisionsSpec.scala (sync tests only)**

```scala
package ua.org.wikimedia.scalawiki.action

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.testing.SyncBackendStub
import ua.org.wikimedia.scalawiki.{TestFixtures, Wiki}

class RevisionsSpec extends AnyFlatSpec with Matchers {

  private def loadFixture(name: String): String =
    TestFixtures.loadFixture("/revisions", name)

  private val page1Json           = loadFixture("page1")
  private val page2Json           = loadFixture("page2")
  private val page1NoContentJson  = loadFixture("page1_no_content")
  private val page2NoContentJson  = loadFixture("page2_no_content")

  "revisionsByTitle" should "auto-paginate and collect revisions" in {
    val stub = SyncBackendStub
      .whenRequestMatches(_.uri.params.get("rvcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(_.uri.params.get("rvcontinue").contains("20231027145510|1182154321"))
      .thenRespondAdjust(page2Json)

    val wiki  = Wiki("test.wikipedia.org", stub)
    val pages = wiki.revisionsByTitle(Seq("Main Page"))

    pages should have size 1
    val page = pages.head
    page.title shouldBe "Main Page"
    page.revisions should have size 2
    page.revisions.map(_.revid) shouldBe List(1182154321L, 1182154000L)
  }

  "revisionsById" should "auto-paginate and collect revisions" in {
    val stub = SyncBackendStub
      .whenRequestMatches(_.uri.params.get("rvcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(_.uri.params.get("rvcontinue").contains("20231027145510|1182154321"))
      .thenRespondAdjust(page2Json)

    val wiki  = Wiki("test.wikipedia.org", stub)
    val pages = wiki.revisionsById(Seq(15580374L))

    pages should have size 1
    val page = pages.head
    page.pageid shouldBe 15580374L
    page.revisions should have size 2
    page.revisions.map(_.revid) shouldBe List(1182154321L, 1182154000L)
  }

  "revisionsByTitle" should "omit content from rvprop by default" in {
    val stub = SyncBackendStub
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

    val wiki  = Wiki("test.wikipedia.org", stub)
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

    val wiki  = Wiki("test.wikipedia.org", stub)
    val pages = wiki.revisionsByTitle(Seq("Main Page"), fetchContent = true)
    pages should have size 1
    pages.head.revisions should have size 2
    pages.head.revisions.forall(_.content.isDefined) shouldBe true
  }

  "revisionsById" should "omit content from rvprop by default" in {
    val stub = SyncBackendStub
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

    val wiki  = Wiki("test.wikipedia.org", stub)
    val pages = wiki.revisionsById(Seq(15580374L))
    pages should have size 1
    pages.head.revisions should have size 2
    pages.head.revisions.forall(_.content.isEmpty) shouldBe true
  }

  "revisionsById" should "include content in rvprop when fetchContent = true" in {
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

    val wiki  = Wiki("test.wikipedia.org", stub)
    val pages = wiki.revisionsById(Seq(15580374L), fetchContent = true)
    pages should have size 1
    pages.head.revisions should have size 2
    pages.head.revisions.forall(_.content.isDefined) shouldBe true
  }
}
```

- [ ] **Step 5: Run core tests**

```bash
sbt "core/test"
```

Expected: all tests pass. You should see passing tests for `CategoryMembersSpec`, `RevisionsSpec`, `ParamInfoActionSpec`, and all model specs. No cats/zio imports in any output.

- [ ] **Step 6: Commit**

```bash
git add core/
git commit -m "feat: populate core submodule with main sources and sync tests"
```

---

## Task 4: Create cats/syntax.scala

**Files:**
- Create: `cats/src/main/scala/ua/org/wikimedia/scalawiki/cats/syntax.scala`

- [ ] **Step 1: Create cats main directory**

```bash
mkdir -p cats/src/main/scala/ua/org/wikimedia/scalawiki/cats
```

- [ ] **Step 2: Write cats/syntax.scala**

```scala
package ua.org.wikimedia.scalawiki.cats

import cats.effect.Async
import fs2.{Chunk, Stream}
import sttp.client4.upicklejson.default._
import sttp.model.Uri
import ua.org.wikimedia.scalawiki.Wiki
import ua.org.wikimedia.scalawiki.model.{CategoryMember, CategoryMembersResponse, Page, RevisionsResponse}

object syntax extends CatsSyntax

trait CatsSyntax {
  implicit final def wikiCatsSyntax[F[_]](wiki: Wiki[F]): WikiCatsSyntax[F] =
    new WikiCatsSyntax(wiki)
}

final class WikiCatsSyntax[F[_]](private val wiki: Wiki[F]) {

  /** Stream category members lazily, one API page per fs2 chunk.
    *
    * Requires cats.effect.Async[F]. The next HTTP request is only issued when the stream consumer
    * exhausts the current chunk.
    */
  def categoryMembersStream(title: String, limit: Int = 500)(implicit
      F: Async[F]
  ): Stream[F, CategoryMember] = {
    val startUrl = wiki.buildUrl(title, limit)
    Stream.unfoldChunkEval[F, Option[Uri], CategoryMember](Some(startUrl)) {
      case None => F.pure(None)
      case Some(url) =>
        F.map(wiki.get[CategoryMembersResponse](url)) { response =>
          val chunk   = Chunk.from(response.members)
          val nextUrl = response.continue.map(_ => wiki.buildUrl(title, limit, response.continue))
          Some((chunk, nextUrl))
        }
    }
  }

  /** Stream revisions lazily by page title, one API page per fs2 chunk. */
  def revisionsStreamByTitle(
      titles: Seq[String],
      limit: Int = 10,
      fetchContent: Boolean = false
  )(implicit F: Async[F]): Stream[F, Page] =
    revisionsStream(token => wiki.buildUrl(titles, None, limit, token, fetchContent))

  /** Stream revisions lazily by page ID, one API page per fs2 chunk. */
  def revisionsStreamById(
      ids: Seq[Long],
      limit: Int = 10,
      fetchContent: Boolean = false
  )(implicit F: Async[F]): Stream[F, Page] =
    revisionsStream(token => wiki.buildUrl(Nil, Some(ids), limit, token, fetchContent))

  private def revisionsStream(
      url: Option[String] => Uri
  )(implicit F: Async[F]): Stream[F, Page] =
    Stream.unfoldChunkEval[F, Option[Option[String]], Page](Some(None)) {
      case None => F.pure(None)
      case Some(token) =>
        F.map(wiki.get[RevisionsResponse](url(token))) { response =>
          val chunk = Chunk.from(response.pages)
          Some((chunk, response.continue.map(Some(_))))
        }
    }
}
```

- [ ] **Step 3: Verify cats main compiles**

```bash
sbt "cats/compile"
```

Expected: `[success]`

---

## Task 5: Populate cats test sources

**Files:**
- Create: `cats/src/test/scala/ua/org/wikimedia/scalawiki/CatsEffectTestHelpers.scala`
- Create: `cats/src/test/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersSpec.scala`
- Create: `cats/src/test/scala/ua/org/wikimedia/scalawiki/action/RevisionsSpec.scala`
- Create: `cats/src/test/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersIntegrationSpec.scala`
- Create: `cats/src/test/scala/ua/org/wikimedia/scalawiki/action/RevisionsIntegrationSpec.scala`

- [ ] **Step 1: Create cats test directory**

```bash
mkdir -p cats/src/test/scala/ua/org/wikimedia/scalawiki/action
```

- [ ] **Step 2: Copy CatsEffectTestHelpers verbatim**

```bash
cp src/test/scala/ua/org/wikimedia/scalawiki/CatsEffectTestHelpers.scala \
   cats/src/test/scala/ua/org/wikimedia/scalawiki/CatsEffectTestHelpers.scala
```

- [ ] **Step 3: Write cats/test/action/CategoryMembersSpec.scala (IO stream tests)**

```scala
package ua.org.wikimedia.scalawiki.action

import cats.effect.IO
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.scalawiki.{CatsEffectTestHelpers, TestFixtures, Wiki}
import ua.org.wikimedia.scalawiki.cats.syntax._

class CategoryMembersSpec extends AnyFlatSpec with Matchers with CatsEffectTestHelpers {

  private def loadFixture(name: String): String =
    TestFixtures.loadFixture("/categorymembers", name)

  private val page1Json = loadFixture("page1")
  private val page2Json = loadFixture("page2")

  private val ioStubInstance = ioStub
    .whenRequestMatches(_.uri.params.get("cmcontinue").isEmpty)
    .thenRespondAdjust(page1Json)
    .whenRequestMatches(_.uri.params.get("cmcontinue").contains("page|TOKEN123|456"))
    .thenRespondAdjust(page2Json)

  private val wikiIO = Wiki[IO]("test.wikipedia.org", ioStubInstance)

  "categoryMembersStream" should "emit all members from both pages" in {
    val result = wikiIO.categoryMembersStream("Category:Test").compile.toList.unsafeRunSync()
    result should have size 4
    result.map(_.title) shouldBe List(
      "Article One",
      "Article Two",
      "Article Three",
      "Category:Subcategory"
    )
  }

  it should "emit members in order across page boundaries" in {
    val result = wikiIO.categoryMembersStream("Category:Test").compile.toList.unsafeRunSync()
    result.map(_.pageid) shouldBe List(1, 2, 3, 4)
  }

  it should "respect the take limit without fetching unnecessary pages" in {
    val singlePageStub = ioStub
      .whenRequestMatches(_.uri.params.get("cmcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
    val wiki2  = Wiki[IO]("test.wikipedia.org", singlePageStub)
    val result = wiki2.categoryMembersStream("Category:Test").take(2).compile.toList.unsafeRunSync()
    result should have size 2
    result.map(_.title) shouldBe List("Article One", "Article Two")
  }
}
```

- [ ] **Step 4: Write cats/test/action/RevisionsSpec.scala (IO stream tests)**

```scala
package ua.org.wikimedia.scalawiki.action

import cats.effect.IO
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.scalawiki.{CatsEffectTestHelpers, TestFixtures, Wiki}
import ua.org.wikimedia.scalawiki.cats.syntax._

class RevisionsSpec extends AnyFlatSpec with Matchers with CatsEffectTestHelpers {

  private def loadFixture(name: String): String =
    TestFixtures.loadFixture("/revisions", name)

  private val page1Json          = loadFixture("page1")
  private val page2Json          = loadFixture("page2")
  private val page1NoContentJson = loadFixture("page1_no_content")
  private val page2NoContentJson = loadFixture("page2_no_content")

  "revisionsStreamByTitle" should "stream pages and handle continuation" in {
    val stub = ioStub
      .whenRequestMatches(_.uri.params.get("rvcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(_.uri.params.get("rvcontinue").contains("20231027145510|1182154321"))
      .thenRespondAdjust(page2Json)

    val wiki  = Wiki[IO]("test.wikipedia.org", stub)
    val pages = wiki.revisionsStreamByTitle(Seq("Main Page")).compile.toList.unsafeRunSync()

    pages should have size 2
    pages.map(_.title) shouldBe List("Main Page", "Main Page")
    pages.flatMap(_.revisions).map(_.revid) shouldBe List(1182154321L, 1182154000L)
  }

  "revisionsStreamById" should "stream pages and handle continuation" in {
    val stub = ioStub
      .whenRequestMatches(_.uri.params.get("rvcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(_.uri.params.get("rvcontinue").contains("20231027145510|1182154321"))
      .thenRespondAdjust(page2Json)

    val wiki  = Wiki[IO]("test.wikipedia.org", stub)
    val pages = wiki.revisionsStreamById(Seq(15580374L)).compile.toList.unsafeRunSync()

    pages should have size 2
    pages.map(_.pageid) shouldBe List(15580374L, 15580374L)
    pages.flatMap(_.revisions).map(_.revid) shouldBe List(1182154321L, 1182154000L)
  }

  "revisionsStreamByTitle" should "omit content from rvprop by default" in {
    val stub = ioStub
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

    val wiki  = Wiki[IO]("test.wikipedia.org", stub)
    val pages = wiki.revisionsStreamByTitle(Seq("Main Page")).compile.toList.unsafeRunSync()
    pages.flatMap(_.revisions) should have size 2
    pages.flatMap(_.revisions).forall(_.content.isEmpty) shouldBe true
  }

  "revisionsStreamByTitle" should "include content in rvprop when fetchContent = true" in {
    val stub = ioStub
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

    val wiki  = Wiki[IO]("test.wikipedia.org", stub)
    val pages = wiki
      .revisionsStreamByTitle(Seq("Main Page"), fetchContent = true)
      .compile
      .toList
      .unsafeRunSync()
    pages.flatMap(_.revisions) should have size 2
    pages.flatMap(_.revisions).forall(_.content.isDefined) shouldBe true
  }

  "revisionsStreamById" should "omit content from rvprop by default" in {
    val stub = ioStub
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

    val wiki  = Wiki[IO]("test.wikipedia.org", stub)
    val pages = wiki.revisionsStreamById(Seq(15580374L)).compile.toList.unsafeRunSync()
    pages.flatMap(_.revisions) should have size 2
    pages.flatMap(_.revisions).forall(_.content.isEmpty) shouldBe true
  }

  "revisionsStreamById" should "include content in rvprop when fetchContent = true" in {
    val stub = ioStub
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

    val wiki  = Wiki[IO]("test.wikipedia.org", stub)
    val pages =
      wiki.revisionsStreamById(Seq(15580374L), fetchContent = true).compile.toList.unsafeRunSync()
    pages.flatMap(_.revisions) should have size 2
    pages.flatMap(_.revisions).forall(_.content.isDefined) shouldBe true
  }
}
```

- [ ] **Step 5: Write cats/test/action/CategoryMembersIntegrationSpec.scala**

```scala
package ua.org.wikimedia.scalawiki.action

import cats.effect.IO
import cats.effect.unsafe.implicits.global
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.tags.Slow
import sttp.client4.httpclient.cats.HttpClientCatsBackend
import ua.org.wikimedia.scalawiki.Wiki
import ua.org.wikimedia.scalawiki.cats.syntax._

@Slow
class CategoryMembersIntegrationSpec extends AnyFlatSpec with Matchers {

  private val host     = "commons.wikimedia.org"
  private val category = "Category:Images from Wiki Loves Earth 2025 in Peru"

  "categoryMembers" should "return a non-empty list from the live API" in {
    val result = Wiki(host).categoryMembers(category)
    result should not be empty
    result.size should be > 1000
    result.foreach { m =>
      m.pageid should be > 0
      m.title should not be empty
    }
  }

  "categoryMembersStream" should "emit members lazily and support early termination" in {
    val result = HttpClientCatsBackend
      .resource[IO]()
      .use { backend =>
        val wiki = Wiki[IO](host, backend)
        wiki.categoryMembersStream(category).take(1000).compile.toList
      }
      .unsafeRunSync()

    result should have size 1000
    result.foreach { m =>
      m.pageid should be > 0
      m.title should not be empty
    }
  }
}
```

- [ ] **Step 6: Write cats/test/action/RevisionsIntegrationSpec.scala**

```scala
package ua.org.wikimedia.scalawiki.action

import cats.effect.IO
import cats.effect.unsafe.implicits.global
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.tags.Slow
import sttp.client4.httpclient.cats.HttpClientCatsBackend
import ua.org.wikimedia.scalawiki.Wiki
import ua.org.wikimedia.scalawiki.cats.syntax._

@Slow
class RevisionsIntegrationSpec extends AnyFlatSpec with Matchers {

  private val host  = "test.wikipedia.org"
  private val title = "Sandbox"

  "revisionsByTitle" should "return revisions for a page from the live API" in {
    val result = Wiki(host).revisionsByTitle(Seq(title), limit = 500)
    result should not be empty
    val page = result.head
    page.title should be(title)
    page.revisions should not be empty
    page.revisions.foreach { rev =>
      rev.revid should be > 0L
    }
  }

  "revisionsStreamByTitle" should "emit revisions lazily" in {
    val pages = HttpClientCatsBackend
      .resource[IO]()
      .use { backend =>
        val wiki = Wiki[IO](host, backend)
        wiki.revisionsStreamByTitle(Seq(title), limit = 2).take(1).compile.toList
      }
      .unsafeRunSync()

    pages should not be empty
    val page = pages.head
    page.title should be(title)
    page.revisions should not be empty
  }
}
```

- [ ] **Step 7: Run cats tests**

```bash
sbt "cats/test"
```

Expected: all tests pass (`CategoryMembersSpec`, `RevisionsSpec`). Integration specs are tagged `@Slow` and excluded by default.

- [ ] **Step 8: Commit**

```bash
git add cats/
git commit -m "feat: add cats submodule with WikiCatsSyntax and fs2 stream tests"
```

---

## Task 6: Create zio/syntax.scala

**Files:**
- Create: `zio/src/main/scala/ua/org/wikimedia/scalawiki/zio/syntax.scala`

- [ ] **Step 1: Create zio main directory**

```bash
mkdir -p zio/src/main/scala/ua/org/wikimedia/scalawiki/zio
```

- [ ] **Step 2: Write zio/syntax.scala**

```scala
package ua.org.wikimedia.scalawiki.zio

import sttp.client4.upicklejson.default._
import sttp.model.Uri
import ua.org.wikimedia.scalawiki.Wiki
import ua.org.wikimedia.scalawiki.model.{
  CategoryMember,
  CategoryMembersResponse,
  Page,
  RevisionsResponse
}
import zio.{Chunk => ZChunk, ZIO}
import zio.stream.ZStream

object syntax extends ZioSyntax

trait ZioSyntax {
  implicit final def wikiZioSyntax[F[_]](wiki: Wiki[F]): WikiZioSyntax[F] =
    new WikiZioSyntax(wiki)
}

final class WikiZioSyntax[F[_]](private val wiki: Wiki[F]) {

  /** Stream category members lazily using ZIO Streams, one API page per chunk.
    *
    * Only callable when F = Task (or any RIO). The next HTTP request is only issued when the stream
    * consumer exhausts the current chunk.
    */
  def categoryMembersStreamZIO(
      title: String,
      limit: Int = 500
  )(implicit
      ev: F[CategoryMembersResponse] <:< ZIO[Any, Throwable, CategoryMembersResponse]
  ): ZStream[Any, Throwable, CategoryMember] = {
    val getResponse: Uri => ZIO[Any, Throwable, CategoryMembersResponse] = url =>
      ev(wiki.get[CategoryMembersResponse](url))
    val startUrl = wiki.buildUrl(title, limit)

    ZStream.unfoldChunkZIO(Some(startUrl): Option[Uri]) {
      case None =>
        ZIO.succeed(Option.empty[(ZChunk[CategoryMember], Option[Uri])])
      case Some(url) =>
        getResponse(url).map { response =>
          val chunk   = ZChunk.from(response.members)
          val nextUrl = response.continue.map(_ => wiki.buildUrl(title, limit, response.continue))
          Some((chunk, nextUrl))
        }
    }
  }

  /** Stream revisions lazily by page title using ZIO Streams. */
  def revisionsStreamByTitleZIO(
      titles: Seq[String],
      limit: Int = 10,
      fetchContent: Boolean = false
  )(implicit
      ev: F[RevisionsResponse] <:< ZIO[Any, Throwable, RevisionsResponse]
  ): ZStream[Any, Throwable, Page] =
    revisionsStreamZIO(token => wiki.buildUrl(titles, None, limit, token, fetchContent))

  /** Stream revisions lazily by page ID using ZIO Streams. */
  def revisionsStreamByIdZIO(
      ids: Seq[Long],
      limit: Int = 10,
      fetchContent: Boolean = false
  )(implicit
      ev: F[RevisionsResponse] <:< ZIO[Any, Throwable, RevisionsResponse]
  ): ZStream[Any, Throwable, Page] =
    revisionsStreamZIO(token => wiki.buildUrl(Nil, Some(ids), limit, token, fetchContent))

  private def revisionsStreamZIO(
      url: Option[String] => Uri
  )(implicit
      ev: F[RevisionsResponse] <:< ZIO[Any, Throwable, RevisionsResponse]
  ): ZStream[Any, Throwable, Page] = {
    val getResponse: Uri => ZIO[Any, Throwable, RevisionsResponse] = u =>
      ev(wiki.get[RevisionsResponse](u))

    ZStream.unfoldChunkZIO(Some(None): Option[Option[String]]) {
      case None =>
        ZIO.succeed(Option.empty[(ZChunk[Page], Option[Option[String]])])
      case Some(token) =>
        getResponse(url(token)).map { response =>
          val chunk     = ZChunk.from(response.pages)
          val nextToken = response.continue.map(Some(_))
          Some((chunk, nextToken))
        }
    }
  }
}
```

- [ ] **Step 3: Verify zio main compiles**

```bash
sbt "zio/compile"
```

Expected: `[success]`

---

## Task 7: Populate zio test sources

**Files:**
- Create: `zio/src/test/scala/ua/org/wikimedia/scalawiki/ZioEffectTestHelpers.scala`
- Create: `zio/src/test/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersZIOSpec.scala`
- Create: `zio/src/test/scala/ua/org/wikimedia/scalawiki/action/RevisionsZIOSpec.scala`

- [ ] **Step 1: Create zio test directory**

```bash
mkdir -p zio/src/test/scala/ua/org/wikimedia/scalawiki/action
```

- [ ] **Step 2: Copy ZioEffectTestHelpers verbatim**

```bash
cp src/test/scala/ua/org/wikimedia/scalawiki/ZioEffectTestHelpers.scala \
   zio/src/test/scala/ua/org/wikimedia/scalawiki/ZioEffectTestHelpers.scala
```

- [ ] **Step 3: Write zio/test/action/CategoryMembersZIOSpec.scala**

```scala
package ua.org.wikimedia.scalawiki.action

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.scalawiki.{TestFixtures, ZioEffectTestHelpers, Wiki}
import ua.org.wikimedia.scalawiki.zio.syntax._
import zio.Task

class CategoryMembersZIOSpec extends AnyFlatSpec with Matchers with ZioEffectTestHelpers {

  private def loadFixture(name: String): String =
    TestFixtures.loadFixture("/categorymembers", name)

  private val page1Json = loadFixture("page1")
  private val page2Json = loadFixture("page2")

  private val taskStub = zioStub
    .whenRequestMatches(_.uri.params.get("cmcontinue").isEmpty)
    .thenRespondAdjust(page1Json)
    .whenRequestMatches(_.uri.params.get("cmcontinue").contains("page|TOKEN123|456"))
    .thenRespondAdjust(page2Json)

  private val wikiTask = Wiki[Task]("test.wikipedia.org", taskStub)

  "categoryMembersStreamZIO" should "emit all members from both pages" in {
    val result = runZStream(wikiTask.categoryMembersStreamZIO("Category:Test"))
    result should have size 4
    result.map(_.title) shouldBe List(
      "Article One",
      "Article Two",
      "Article Three",
      "Category:Subcategory"
    )
  }

  it should "emit members in order across page boundaries" in {
    val result = runZStream(wikiTask.categoryMembersStreamZIO("Category:Test"))
    result.map(_.pageid) shouldBe List(1, 2, 3, 4)
  }

  it should "respect the take limit without fetching unnecessary pages" in {
    val singlePageStub = zioStub
      .whenRequestMatches(_.uri.params.get("cmcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
    val wiki2  = Wiki[Task]("test.wikipedia.org", singlePageStub)
    val result = runZStream(wiki2.categoryMembersStreamZIO("Category:Test").take(2))
    result should have size 2
    result.map(_.title) shouldBe List("Article One", "Article Two")
  }
}
```

- [ ] **Step 4: Write zio/test/action/RevisionsZIOSpec.scala**

```scala
package ua.org.wikimedia.scalawiki.action

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.scalawiki.{TestFixtures, ZioEffectTestHelpers, Wiki}
import ua.org.wikimedia.scalawiki.zio.syntax._
import zio.Task

class RevisionsZIOSpec extends AnyFlatSpec with Matchers with ZioEffectTestHelpers {

  private def loadFixture(name: String): String =
    TestFixtures.loadFixture("/revisions", name)

  private val page1Json          = loadFixture("page1")
  private val page2Json          = loadFixture("page2")
  private val page1NoContentJson = loadFixture("page1_no_content")
  private val page2NoContentJson = loadFixture("page2_no_content")

  "revisionsStreamByTitleZIO" should "stream pages and handle continuation" in {
    val stub = zioStub
      .whenRequestMatches(_.uri.params.get("rvcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(_.uri.params.get("rvcontinue").contains("20231027145510|1182154321"))
      .thenRespondAdjust(page2Json)

    val wiki  = Wiki[Task]("test.wikipedia.org", stub)
    val pages = runZStream(wiki.revisionsStreamByTitleZIO(Seq("Main Page")))

    pages should have size 2
    pages.map(_.title) shouldBe List("Main Page", "Main Page")
    pages.flatMap(_.revisions).map(_.revid) shouldBe List(1182154321L, 1182154000L)
  }

  "revisionsStreamByIdZIO" should "stream pages and handle continuation" in {
    val stub = zioStub
      .whenRequestMatches(_.uri.params.get("rvcontinue").isEmpty)
      .thenRespondAdjust(page1Json)
      .whenRequestMatches(_.uri.params.get("rvcontinue").contains("20231027145510|1182154321"))
      .thenRespondAdjust(page2Json)

    val wiki  = Wiki[Task]("test.wikipedia.org", stub)
    val pages = runZStream(wiki.revisionsStreamByIdZIO(Seq(15580374L)))

    pages should have size 2
    pages.map(_.pageid) shouldBe List(15580374L, 15580374L)
    pages.flatMap(_.revisions).map(_.revid) shouldBe List(1182154321L, 1182154000L)
  }

  "revisionsStreamByTitleZIO" should "omit content from rvprop by default" in {
    val stub = zioStub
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

    val wiki  = Wiki[Task]("test.wikipedia.org", stub)
    val pages = runZStream(wiki.revisionsStreamByTitleZIO(Seq("Main Page")))
    pages.flatMap(_.revisions) should have size 2
    pages.flatMap(_.revisions).forall(_.content.isEmpty) shouldBe true
  }

  "revisionsStreamByTitleZIO" should "include content in rvprop when fetchContent = true" in {
    val stub = zioStub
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

    val wiki  = Wiki[Task]("test.wikipedia.org", stub)
    val pages = runZStream(wiki.revisionsStreamByTitleZIO(Seq("Main Page"), fetchContent = true))
    pages.flatMap(_.revisions) should have size 2
    pages.flatMap(_.revisions).forall(_.content.isDefined) shouldBe true
  }

  "revisionsStreamByIdZIO" should "omit content from rvprop by default" in {
    val stub = zioStub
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

    val wiki  = Wiki[Task]("test.wikipedia.org", stub)
    val pages = runZStream(wiki.revisionsStreamByIdZIO(Seq(15580374L)))
    pages.flatMap(_.revisions) should have size 2
    pages.flatMap(_.revisions).forall(_.content.isEmpty) shouldBe true
  }

  "revisionsStreamByIdZIO" should "include content in rvprop when fetchContent = true" in {
    val stub = zioStub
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

    val wiki  = Wiki[Task]("test.wikipedia.org", stub)
    val pages = runZStream(wiki.revisionsStreamByIdZIO(Seq(15580374L), fetchContent = true))
    pages.flatMap(_.revisions) should have size 2
    pages.flatMap(_.revisions).forall(_.content.isDefined) shouldBe true
  }
}
```

- [ ] **Step 5: Run zio tests**

```bash
sbt "zio/test"
```

Expected: all tests pass (`CategoryMembersZIOSpec`, `RevisionsZIOSpec`).

- [ ] **Step 6: Commit**

```bash
git add zio/
git commit -m "feat: add zio submodule with WikiZioSyntax and ZStream tests"
```

---

## Task 8: Full verification and cleanup

**Files:**
- Delete: `src/` (entire directory)

- [ ] **Step 1: Run all tests across all submodules**

```bash
sbt test
```

Expected: all tests in `core`, `cats`, `zio` pass. No compilation errors.

- [ ] **Step 2: Delete old src/ directory**

```bash
rm -rf src/
```

- [ ] **Step 3: Verify everything still compiles and tests pass**

```bash
sbt test
```

Expected: same results as Step 1. If anything breaks, the old `src/` is gone from git tracking but still exists in git history — check `git diff HEAD` to see what changed.

- [ ] **Step 4: Final commit**

```bash
git add -A
git commit -m "refactor: remove old single-module src/ after submodule extraction"
```
