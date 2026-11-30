# ParamInfo Tests Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add unit tests (sttp stub backend) and integration tests (real test.wikipedia.org) for `wiki.paramInfo` across all four existing modules.

**Architecture:** Make `Wiki` accept an injectable `SyncBackend` so tests can pass a `SyncBackendStub`. Unit tests load pre-recorded JSON fixtures and assert on the parsed model. Integration tests hit the live API and make structural assertions only.

**Tech Stack:** Scala 2.13, sttp4 (`SyncBackendStub`), upickle, ScalaTest FlatSpec, `org.scalatest.tags.Slow`.

---

## File Map

| Action | File |
|--------|------|
| Modify | `src/main/scala/ua/org/wikimedia/scalawiki/HttpClient.scala` — drop `abstract` from `HttpClientDefault` |
| Modify | `src/main/scala/ua/org/wikimedia/scalawiki/Wiki.scala` — add `backend` param to `Wiki` |
| Create | `src/test/resources/paraminfo/query.json` — missing fixture |
| Modify | `src/test/scala/ua/org/wikimedia/scalawiki/action/ParamInfoSpec.scala` — replace empty stub with four unit tests |
| Create | `src/test/scala/ua/org/wikimedia/scalawiki/action/ParamInfoIntegrationSpec.scala` — four integration tests |

---

## Task 1: Make `Wiki` accept an injectable backend

**Files:**
- Modify: `src/main/scala/ua/org/wikimedia/scalawiki/HttpClient.scala`
- Modify: `src/main/scala/ua/org/wikimedia/scalawiki/Wiki.scala`

- [ ] **Step 1: Edit `HttpClient.scala` — drop `abstract`**

Replace:
```scala
abstract class HttpClientDefault(override val backend: SyncBackend = DefaultSyncBackend())
    extends HttpClient
```
With:
```scala
class HttpClientDefault(override val backend: SyncBackend = DefaultSyncBackend())
    extends HttpClient
```

- [ ] **Step 2: Edit `Wiki.scala` — add `backend` param**

Replace:
```scala
case class Wiki(override val host: String) extends HttpClientDefault with Site with ParamInfoModule
```
With:
```scala
case class Wiki(host: String, override val backend: SyncBackend = DefaultSyncBackend())
    extends HttpClientDefault(backend) with Site with ParamInfoModule
```

Add import at the top if not already present:
```scala
import sttp.client4.{DefaultSyncBackend, SyncBackend}
```

- [ ] **Step 3: Verify it compiles and `Wiki.main` still works**

```bash
sbt compile
```
Expected: `[success]`

- [ ] **Step 4: Commit**

```bash
git add src/main/scala/ua/org/wikimedia/scalawiki/HttpClient.scala \
        src/main/scala/ua/org/wikimedia/scalawiki/Wiki.scala
git commit -m "Make Wiki accept injectable SyncBackend for testing"
```

---

## Task 2: Fetch the missing `query.json` fixture

**Files:**
- Create: `src/test/resources/paraminfo/query.json`

- [ ] **Step 1: Fetch from test.wikipedia.org**

```bash
curl -s "https://test.wikipedia.org/w/api.php?action=paraminfo&format=json&modules=query&helpformat=none&formatversion=2" \
  | python3 -m json.tool \
  > src/test/resources/paraminfo/query.json
```

- [ ] **Step 2: Verify the file looks sane**

```bash
python3 -c "
import json
d = json.load(open('src/test/resources/paraminfo/query.json'))
mods = d['paraminfo']['modules']
print('modules:', [m['name'] for m in mods])
print('param count:', len(mods[0]['parameters']))
"
```
Expected: `modules: ['query']` and a non-zero param count.

- [ ] **Step 3: Confirm `list` parameter is present**

```bash
python3 -c "
import json
d = json.load(open('src/test/resources/paraminfo/query.json'))
params = d['paraminfo']['modules'][0]['parameters']
names = [p['name'] for p in params]
print('list present:', 'list' in names)
"
```
Expected: `list present: True`

- [ ] **Step 4: Commit**

```bash
git add src/test/resources/paraminfo/query.json
git commit -m "Add query.json paraminfo fixture"
```

---

## Task 3: Unit tests with stub backend

**Files:**
- Modify: `src/test/scala/ua/org/wikimedia/scalawiki/action/ParamInfoSpec.scala`

- [ ] **Step 1: Replace the file with four unit tests**

```scala
package ua.org.wikimedia.scalawiki.action

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.testing.SyncBackendStub
import ua.org.wikimedia.scalawiki.Wiki

class ParamInfoSpec extends AnyFlatSpec with Matchers {

  private def loadFixture(name: String): String =
    scala.io.Source
      .fromInputStream(getClass.getResourceAsStream(s"/paraminfo/$name.json"))
      .mkString

  private def stubFor(modulesValue: String, json: String): SyncBackendStub =
    SyncBackendStub
      .whenRequestMatches(_.uri.params.get("modules").contains(modulesValue))
      .thenRespondAdjust(json)

  "paramInfo(Modules.Main)" should "parse the main module" in {
    val wiki = Wiki("test.wikipedia.org", stubFor("main", loadFixture("main")))
    val result = wiki.paramInfo(Modules.Main)
    result.helpformat shouldBe "none"
    result.modules should have size 1
    val m = result.modules.head
    m.name shouldBe "main"
    m.parameters should not be empty
    m.parameters.map(_.name) should contain("action")
  }

  "paramInfo(Modules.ParamInfo)" should "parse the paraminfo module" in {
    val wiki = Wiki("test.wikipedia.org", stubFor("paraminfo", loadFixture("paraminfo")))
    val result = wiki.paramInfo(Modules.ParamInfo)
    result.helpformat shouldBe "none"
    result.modules should have size 1
    val m = result.modules.head
    m.name shouldBe "paraminfo"
    m.parameters should not be empty
    m.parameters.map(_.name) should contain("modules")
  }

  "paramInfo(Modules.Query)" should "parse the query module" in {
    val wiki = Wiki("test.wikipedia.org", stubFor("query", loadFixture("query")))
    val result = wiki.paramInfo(Modules.Query)
    result.helpformat shouldBe "none"
    result.modules should have size 1
    val m = result.modules.head
    m.name shouldBe "query"
    m.parameters should not be empty
    m.parameters.map(_.name) should contain("list")
  }

  "paramInfo(Modules.CategoryMembers)" should "parse the categorymembers module" in {
    var capturedUri = ""
    val stub = SyncBackendStub
      .whenRequestMatches { req =>
        capturedUri = req.uri.toString
        req.uri.params.get("modules").contains("query+categorymembers")
      }
      .thenRespondAdjust(loadFixture("categorymembers"))
    val wiki = Wiki("test.wikipedia.org", stub)
    val result = wiki.paramInfo(Modules.CategoryMembers)
    result.helpformat shouldBe "none"
    result.modules should have size 1
    val m = result.modules.head
    m.name shouldBe "categorymembers"
    m.parameters should not be empty
    m.parameters.map(_.name) should contain("title")
    // Verify the + in SubModule.fullName is percent-encoded in the actual URI
    capturedUri should include("modules=query%2Bcategorymembers")
  }
}
```

- [ ] **Step 2: Run the tests**

```bash
sbt "testOnly ua.org.wikimedia.scalawiki.action.ParamInfoSpec"
```
Expected: all 4 tests pass. If any fail due to a model deserialization error, follow the note in the spec: fix only the failing field and re-run.

- [ ] **Step 3: Commit**

```bash
git add src/test/scala/ua/org/wikimedia/scalawiki/action/ParamInfoSpec.scala
git commit -m "Add unit tests for paramInfo using SyncBackendStub"
```

---

## Task 4: Integration tests against test.wikipedia.org

**Files:**
- Create: `src/test/scala/ua/org/wikimedia/scalawiki/action/ParamInfoIntegrationSpec.scala`

- [ ] **Step 1: Create the integration test file**

```scala
package ua.org.wikimedia.scalawiki.action

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.tags.Slow
import ua.org.wikimedia.scalawiki.Wiki

@Slow
class ParamInfoIntegrationSpec extends AnyFlatSpec with Matchers {

  private val wiki = Wiki("test.wikipedia.org")

  "paramInfo(Modules.Main)" should "return the main module from the live API" in {
    val result = wiki.paramInfo(Modules.Main)
    result.modules should not be empty
    val m = result.modules.head
    m.name shouldBe "main"
    m.parameters should not be empty
    m.source shouldBe "MediaWiki"
  }

  "paramInfo(Modules.ParamInfo)" should "return the paraminfo module from the live API" in {
    val result = wiki.paramInfo(Modules.ParamInfo)
    result.modules should not be empty
    val m = result.modules.head
    m.name shouldBe "paraminfo"
    m.parameters should not be empty
    m.source shouldBe "MediaWiki"
  }

  "paramInfo(Modules.Query)" should "return the query module from the live API" in {
    val result = wiki.paramInfo(Modules.Query)
    result.modules should not be empty
    val m = result.modules.head
    m.name shouldBe "query"
    m.parameters should not be empty
    m.source shouldBe "MediaWiki"
  }

  "paramInfo(Modules.CategoryMembers)" should "return the categorymembers module from the live API" in {
    val result = wiki.paramInfo(Modules.CategoryMembers)
    result.modules should not be empty
    val m = result.modules.head
    m.name shouldBe "categorymembers"
    m.parameters should not be empty
    m.source shouldBe "MediaWiki"
  }
}
```

- [ ] **Step 2: Run the integration tests (requires network)**

```bash
sbt "testOnly ua.org.wikimedia.scalawiki.action.ParamInfoIntegrationSpec"
```
Expected: all 4 tests pass. These hit `test.wikipedia.org` directly.

- [ ] **Step 3: Verify slow tests are excluded from normal run**

```bash
sbt "testOnly * -- -l org.scalatest.tags.Slow"
```
Expected: `ParamInfoIntegrationSpec` does not appear in the output; only `ParamInfoSpec` runs.

- [ ] **Step 4: Commit**

```bash
git add src/test/scala/ua/org/wikimedia/scalawiki/action/ParamInfoIntegrationSpec.scala
git commit -m "Add integration tests for paramInfo against test.wikipedia.org"
```
