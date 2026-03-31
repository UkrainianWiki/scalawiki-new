# MediaWiki Revisions Support Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Implement support for fetching page revisions using the MediaWiki `prop=revisions` API, supporting multiple titles/IDs, continuation, and streaming.

**Architecture:** New models `Revision` and `Page` in `ua.org.wikimedia.scalawiki.model` with custom upickle readers. A new `RevisionsModule` trait in `ua.org.wikimedia.scalawiki.action` that provides sequential and streaming API methods.

**Tech Stack:** Scala 2.13, sttp4, upickle, fs2, cats-effect.

---

### Task 1: Data Models & JSON Deserialization

**Files:**
- Create: `src/main/scala/ua/org/wikimedia/scalawiki/model/Revision.scala`
- Create: `src/main/scala/ua/org/wikimedia/scalawiki/model/Page.scala`
- Create: `src/main/scala/ua/org/wikimedia/scalawiki/model/RevisionsResponse.scala`
- Create: `src/test/resources/revisions/single_page.json`

- [ ] **Step 1: Create `Revision.scala`**
  ```scala
  package ua.org.wikimedia.scalawiki.model
  import upickle.default._
  case class Revision(
    revid: Long,
    parentid: Option[Long] = None,
    user: String = "",
    userid: Long = 0,
    timestamp: String = "",
    comment: String = "",
    content: Option[String] = None
  )
  object Revision {
    implicit val rw: Reader[Revision] = reader[ujson.Value].map[Revision] { v =>
      val obj = v.obj
      Revision(
        revid = obj("revid").num.toLong,
        parentid = obj.get("parentid").map(_.num.toLong),
        user = obj.get("user").map(_.str).getOrElse(""),
        userid = obj.get("userid").map(_.num.toLong).getOrElse(0L),
        timestamp = obj.get("timestamp").map(_.str).getOrElse(""),
        comment = obj.get("comment").map(_.str).getOrElse(""),
        content = obj.get("slots").flatMap(_.obj.get("main")).flatMap(_.obj.get("content")).map(_.str)
      )
    }
  }
  ```

- [ ] **Step 2: Create `Page.scala`**
  ```scala
  package ua.org.wikimedia.scalawiki.model
  import upickle.default._
  case class Page(
    pageid: Long,
    ns: Int,
    title: String,
    revisions: List[Revision] = Nil
  )
  object Page {
    implicit val rw: Reader[Page] = macroR[Page]
  }
  ```

- [ ] **Step 3: Create `RevisionsResponse.scala`**
  ```scala
  package ua.org.wikimedia.scalawiki.model
  import ujson.Obj
  import upickle.default._
  case class RevisionsResponse(pages: List[Page], continue: Option[String])
  object RevisionsResponse {
    implicit val rw: Reader[RevisionsResponse] = reader[ujson.Value].map[RevisionsResponse] {
      case Obj(obj) =>
        val pages = obj("query")("pages").transform(reader[List[Page]])
        val continue = obj.get("continue").flatMap(_.obj.get("rvcontinue")).map(_.str)
        RevisionsResponse(pages, continue)
    }
  }
  ```

- [ ] **Step 4: Create JSON fixture for testing**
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
              "comment": "Fixed a typo",
              "slots": {
                "main": {
                  "content": "This is the content of the page..."
                }
              }
            }
          ]
        }
      ]
    }
  }
  ```
  File: `src/test/resources/revisions/single_page.json`

- [ ] **Step 5: Run a quick deserialization test (optional but recommended)**

- [ ] **Step 6: Commit**
  ```bash
  git add src/main/scala/ua/org/wikimedia/scalawiki/model/ src/test/resources/revisions/
  git commit -m "feat: add Revision and Page models with custom upickle readers"
  ```

---

### Task 2: RevisionsModule Implementation (Sequential)

**Files:**
- Create: `src/main/scala/ua/org/wikimedia/scalawiki/action/RevisionsModule.scala`
- Create: `src/test/scala/ua/org/wikimedia/scalawiki/action/RevisionsSpec.scala`

- [ ] **Step 1: Create `RevisionsModule` base trait**
  ```scala
  package ua.org.wikimedia.scalawiki.action
  import sttp.model.Uri
  import ua.org.wikimedia.scalawiki.{HttpClient, Site}
  import ua.org.wikimedia.scalawiki.model.{Page, RevisionsResponse}
  trait RevisionsModule[F[_]] extends Site with HttpClient[F] {
    def revisionsByTitle(titles: Seq[String], limit: Int = 10): F[List[Page]] = {
      val monad = backend.monad
      def go(token: Option[String], acc: Map[Long, Page]): F[List[Page]] =
        monad.flatMap(get[RevisionsResponse](buildUrl(titles, None, limit, token))) { response =>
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

    def revisionsById(ids: Seq[Long], limit: Int = 10): F[List[Page]] = ??? // Similar logic

    private def buildUrl(titles: Seq[String], ids: Option[Seq[Long]], limit: Int, rvcontinue: Option[String]): Uri = {
      val base = baseUrl.withParams(
        "action" -> "query",
        "prop" -> "revisions",
        "rvprop" -> "ids|timestamp|user|userid|comment|content",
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

- [ ] **Step 2: Implement `revisionsById`** (Complete the `???` from Step 1)

- [ ] **Step 3: Create `RevisionsSpec` and test with mock HttpClient**
  Check `src/test/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersSpec.scala` for inspiration on mocking.

- [ ] **Step 4: Run tests**
  ```bash
  sbt "testOnly ua.org.wikimedia.scalawiki.action.RevisionsSpec"
  ```

- [ ] **Step 5: Commit**
  ```bash
  git add src/main/scala/ua/org/wikimedia/scalawiki/action/RevisionsModule.scala src/test/scala/ua/org/wikimedia/scalawiki/action/RevisionsSpec.scala
  git commit -m "feat: implement sequential revisionsByTitle and revisionsById in RevisionsModule"
  ```

---

### Task 3: Streaming Support

**Files:**
- Modify: `src/main/scala/ua/org/wikimedia/scalawiki/action/RevisionsModule.scala`

- [ ] **Step 1: Add streaming methods to `RevisionsModule`**
  ```scala
  import cats.effect.Async
  import fs2.{Chunk, Stream}
  // ... inside RevisionsModule ...
  def revisionsStreamByTitle(titles: Seq[String], limit: Int = 10)(implicit F: Async[F]): Stream[F, Page] = {
    Stream.unfoldChunkEval[F, Option[String], Page](None) { token =>
      F.map(get[RevisionsResponse](buildUrl(titles, None, limit, token))) { response =>
        val chunk = Chunk.from(response.pages)
        Some((chunk, response.continue))
      }
    }.takeThrough(_.revisions.nonEmpty) // Or handle termination via continue token
  }
  ```

- [ ] **Step 2: Implement `revisionsStreamById`**

- [ ] **Step 3: Add streaming tests to `RevisionsSpec`**

- [ ] **Step 4: Run tests**
  ```bash
  sbt "testOnly ua.org.wikimedia.scalawiki.action.RevisionsSpec"
  ```

- [ ] **Step 5: Commit**
  ```bash
  git add src/main/scala/ua/org/wikimedia/scalawiki/action/RevisionsModule.scala
  git commit -m "feat: add streaming support to RevisionsModule"
  ```

---

### Task 4: Integration into Wiki & Live Tests

**Files:**
- Modify: `src/main/scala/ua/org/wikimedia/scalawiki/Wiki.scala`
- Create: `src/test/scala/ua/org/wikimedia/scalawiki/action/RevisionsIntegrationSpec.scala`

- [ ] **Step 1: Mixin `RevisionsModule` into `Wiki`**
  ```scala
  case class Wiki[F[_]](host: String, override val backend: Backend[F])
    extends HttpClient[F] with Site with ParamInfoModule[F] with CategoryMembersModule[F] with RevisionsModule[F]
  ```

- [ ] **Step 2: Create Integration Test**
  Fetch revisions for "Main Page" from `test.wikipedia.org`.

- [ ] **Step 3: Run integration tests**
  ```bash
  sbt "testOnly ua.org.wikimedia.scalawiki.action.RevisionsIntegrationSpec"
  ```

- [ ] **Step 4: Commit**
  ```bash
  git add src/main/scala/ua/org/wikimedia/scalawiki/Wiki.scala src/test/scala/ua/org/wikimedia/scalawiki/action/RevisionsIntegrationSpec.scala
  git commit -m "feat: integrate RevisionsModule into Wiki and add integration tests"
  ```
