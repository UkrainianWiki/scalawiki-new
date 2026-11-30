# Deduplicate RevisionsModule Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Eliminate code duplication in `RevisionsModule` by extracting two private helpers shared by the `ByTitle`/`ById` public method pairs.

**Architecture:** The public methods `revisionsByTitle`/`revisionsById` differ only in which URL they pass to `buildUrl`. Same for the stream pair. Extract a private `revisionsFetch` that accepts a `Option[String] => Uri` URL-builder function, and a private `revisionsStream` that does the same for the streaming variant. The public methods become one-liners that pass the appropriate `buildUrl(...)` partial application.

**Tech Stack:** Scala 2.13, fs2, sttp4, scalatest FlatSpec

---

### Task 1: Extract `revisionsFetch` private helper

The two non-streaming methods share this body (only the `buildUrl` call differs):

```scala
val monad = backend.monad
def go(token: Option[String], acc: Map[Long, Page]): F[List[Page]] =
  monad.flatMap(get[RevisionsResponse](<url>)) { response =>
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
```

**Files:**
- Modify: `src/main/scala/ua/org/wikimedia/scalawiki/action/RevisionsModule.scala`

- [ ] **Step 1: Verify tests still pass before touching anything**

```bash
sbt "testOnly ua.org.wikimedia.scalawiki.action.RevisionsModuleSpec"
```
Expected: all green.

- [ ] **Step 2: Add `revisionsFetch` private method**

Insert before the existing `private def buildUrl` line:

```scala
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
```

- [ ] **Step 3: Delegate `revisionsByTitle` to the new helper**

Replace the body of `revisionsByTitle` with:

```scala
  def revisionsByTitle(
      titles: Seq[String],
      limit: Int = 10,
      fetchContent: Boolean = false
  ): F[List[Page]] =
    revisionsFetch(token => buildUrl(titles, None, limit, token, fetchContent))
```

- [ ] **Step 4: Delegate `revisionsById` to the new helper**

Replace the body of `revisionsById` with:

```scala
  def revisionsById(
      ids: Seq[Long],
      limit: Int = 10,
      fetchContent: Boolean = false
  ): F[List[Page]] =
    revisionsFetch(token => buildUrl(Nil, Some(ids), limit, token, fetchContent))
```

- [ ] **Step 5: Compile**

```bash
sbt compile
```
Expected: no errors.

- [ ] **Step 6: Run tests**

```bash
sbt "testOnly ua.org.wikimedia.scalawiki.action.RevisionsModuleSpec"
```
Expected: all green.

- [ ] **Step 7: Commit**

```bash
git add src/main/scala/ua/org/wikimedia/scalawiki/action/RevisionsModule.scala
git commit -m "refactor: extract revisionsFetch helper to remove ByTitle/ById duplication"
```

---

### Task 2: Extract `revisionsStream` private helper

The two streaming methods share this body (only the `buildUrl` call differs):

```scala
Stream.unfoldChunkEval[F, Option[Option[String]], Page](Some(None)) {
  case None => F.pure(None)
  case Some(token) =>
    F.map(get[RevisionsResponse](<url>)) { response =>
      val chunk = Chunk.from(response.pages)
      Some((chunk, response.continue.map(Some(_))))
    }
}
```

**Files:**
- Modify: `src/main/scala/ua/org/wikimedia/scalawiki/action/RevisionsModule.scala`

- [ ] **Step 1: Add `revisionsStream` private method**

Insert after the `revisionsFetch` private method (before `buildUrl`):

```scala
  private def revisionsStream(url: Option[String] => Uri)(implicit
      F: Async[F]
  ): Stream[F, Page] =
    Stream.unfoldChunkEval[F, Option[Option[String]], Page](Some(None)) {
      case None => F.pure(None)
      case Some(token) =>
        F.map(get[RevisionsResponse](url(token))) { response =>
          val chunk = Chunk.from(response.pages)
          Some((chunk, response.continue.map(Some(_))))
        }
    }
```

- [ ] **Step 2: Delegate `revisionsStreamByTitle` to the new helper**

Replace the body of `revisionsStreamByTitle` with:

```scala
  def revisionsStreamByTitle(titles: Seq[String], limit: Int = 10, fetchContent: Boolean = false)(
      implicit F: Async[F]
  ): Stream[F, Page] =
    revisionsStream(token => buildUrl(titles, None, limit, token, fetchContent))
```

- [ ] **Step 3: Delegate `revisionsStreamById` to the new helper**

Replace the body of `revisionsStreamById` with:

```scala
  def revisionsStreamById(ids: Seq[Long], limit: Int = 10, fetchContent: Boolean = false)(implicit
      F: Async[F]
  ): Stream[F, Page] =
    revisionsStream(token => buildUrl(Nil, Some(ids), limit, token, fetchContent))
```

- [ ] **Step 4: Compile**

```bash
sbt compile
```
Expected: no errors.

- [ ] **Step 5: Run tests**

```bash
sbt "testOnly ua.org.wikimedia.scalawiki.action.RevisionsModuleSpec"
```
Expected: all green.

- [ ] **Step 6: Format**

```bash
sbt scalafmtAll
```

- [ ] **Step 7: Commit**

```bash
git add src/main/scala/ua/org/wikimedia/scalawiki/action/RevisionsModule.scala
git commit -m "refactor: extract revisionsStream helper to remove stream ByTitle/ById duplication"
```
