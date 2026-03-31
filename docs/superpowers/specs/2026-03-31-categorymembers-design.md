# API:Categorymembers Support — Design Spec

**Date:** 2026-03-31  
**Reference:** https://www.mediawiki.org/wiki/API:Categorymembers  
**Continuation:** https://www.mediawiki.org/wiki/API:Continue

---

## Overview

Add `categoryMembers` support to ScalaWiki-New. The implementation has two tracks:

1. **Sync (auto-paginating):** follows the existing `SyncBackend` / `Identity` effect, collects all pages transparently and returns `F[List[CategoryMember]]` which resolves to `List[CategoryMember]` when `F = Identity`.
2. **Streaming (cats-effect / fs2):** uses `HttpClientCatsBackend` and emits one `CategoryMember` at a time as an `fs2.Stream[F, CategoryMember]`, fetching the next page only when the stream is consumed.

Both tracks share the same `Wiki[F[_]]` class, generalised over the effect type using sttp's `sttp.shared.Identity` / `Backend[F]` pattern — the same approach sttp uses internally for sync vs async.

---

## 1. Generalise `HttpClient` and `Wiki` over `F[_]`

### 1.1 `HttpClient[F[_]]`

```scala
trait HttpClient[F[_]] {
  def backend: Backend[F]
  def get[T: upickleApi.Reader: IsOption](url: Uri): F[T] =
    backend.monad.map(
      basicRequest
        .header("User-Agent", s"ScalaWiki/1.0 (...)")
        .get(url)
        .response(asJsonOrFail[T])
        .send(backend)
    )(_.body)
}
```

`backend.monad` is `sttp.monad.MonadError[F]`. For `Identity` this is `IdentityMonad` (synchronous, no wrapping). For `IO` this is the cats-effect monad. The same `get` implementation works for both.

`HttpClientDefault` is unchanged — it still implements `HttpClient[Identity]` via `SyncBackend`. No existing code is modified.

### 1.2 `Wiki[F[_]]`

```scala
case class Wiki[F[_]](host: String, override val backend: Backend[F])
    extends HttpClient[F]
    with Site
    with ParamInfoModule[F]
    with CategoryMembersModule[F]
```

Existing callers (`Wiki("host", DefaultSyncBackend())`) continue to compile: the compiler infers `F = Identity` from `DefaultSyncBackend: SyncBackend = Backend[Identity]`. The return type of `paramInfo` stays `ParamInfo` (= `Identity[ParamInfo]`). No call-site changes are needed.

### 1.3 `ParamInfoModule[F[_]]`

The only change: the trait gains `[F[_]]` and `get` returns `F[ParamInfo]`. For `F = Identity` this is `ParamInfo`. No logic changes.

---

## 2. Model

### 2.1 `CategoryMember`

```scala
case class CategoryMember(pageid: Int, ns: Int, title: String)

object CategoryMember {
  implicit val rw: Reader[CategoryMember] = macroR[CategoryMember]
}
```

Default `cmprop=ids|title` is always present. Additional properties (`sortkey`, `type`, `timestamp`) are out of scope.

### 2.2 `CategoryMembersResponse` (internal)

Used to deserialise a single API response page. Not part of the public API.

```scala
case class CategoryMembersResponse(
  members:  List[CategoryMember],
  continue: Option[String]         // value of "cmcontinue" from the top-level "continue" object
)
```

JSON shape from the API:

```json
{
  "query": { "categorymembers": [ { "pageid": 1, "ns": 14, "title": "..." } ] },
  "continue": { "cmcontinue": "subcat|...", "continue": "||" }
}
```

`members` and `continue` come from different top-level keys, so `macroR` cannot be used. A custom `reader[ujson.Value].map` is required — the same pattern used by `ParamInfo.paraminfoR`. The reader extracts `obj("query")("categorymembers")` for members and `obj.get("continue").flatMap(_.obj.get("cmcontinue"))` for the continuation token.

---

## 3. `CategoryMembersModule[F[_]]`

```scala
trait CategoryMembersModule[F[_]] extends Site with HttpClient[F] {

  def categoryMembers(
      title: String,
      limit: Int = 500
  ): F[List[CategoryMember]]

  def categoryMembersStream(
      title: String,
      limit: Int = 500
  )(implicit F: cats.effect.Async[F]): fs2.Stream[F, CategoryMember]
}
```

### 3.1 `categoryMembers` — sync auto-pagination

Uses `backend.monad` (`MonadError[F]`) to chain pages without requiring cats type classes:

```
fetchPage(title, limit, cmcontinue = None)
  → if response.continue.isDefined: monad.flatMap → fetchPage(..., cmcontinue)
  → else: monad.unit(accumulatedMembers)
```

For `F = Identity`, `monad.flatMap` is plain function application — the loop is synchronous and blocking. For `F = IO`, it becomes a recursive `IO` chain (stack-safe via IO's trampoline).

### 3.2 `categoryMembersStream` — fs2 streaming

Requires `cats.effect.Async[F]` (provided implicitly; unavailable when `F = Identity`).

Uses `fs2.Stream.unfoldChunkEval` (emits a `Chunk` of members per page, not one member at a time):

```
state = Option[String]  // current cmcontinue token (None = first page)
step(state):
  fetch one page → yield Chunk(members) and next state = response.continue
  if response.continue.isEmpty → yield Chunk(members) and return None (stream ends)
```

Pages are fetched lazily: the next HTTP request is not made until the stream consumer requests more elements beyond the current chunk.

---

## 4. Request Parameters

The initial implementation supports:

| Parameter  | Type            | Default | Notes                                      |
|------------|-----------------|---------|--------------------------------------------|
| `cmtitle`  | String          | —       | Must include `Category:` prefix            |
| `cmlimit`  | Int             | 500     | Max per page; capped at 500 for anon users |
| `cmcontinue` | Option[String] | None   | Internal; passed between pages             |

`cmnamespace`, `cmtype`, `cmsort`, `cmdir`, `cmstart`, `cmend` are out of scope for this iteration.

The API URL is built as:

```
action=query & list=categorymembers & cmtitle={title} & cmlimit={limit}
& format=json & formatversion=2 [& cmcontinue={token}]
```

---

## 5. New Dependencies

```scala
"com.softwaremill.sttp.client4" %% "cats"       % SttpVersion,  // HttpClientCatsBackend
"org.typelevel"                 %% "cats-effect" % "3.5.7",
"co.fs2"                        %% "fs2-core"    % "3.11.0"
```

Exact versions chosen for Scala 2.13 compatibility. fs2 3.x requires cats-effect 3.x.

---

## 6. Tests

### 6.1 Unit tests (`CategoryMembersSpec`)

Fixture JSON with two pages (first response has `continue.cmcontinue`, second does not).

**Sync track** (`Wiki[Identity]` + `SyncBackendStub`):
- Stub serves page 1 on first call, page 2 on second.
- `categoryMembers("Category:Foo")` returns all members from both pages in order.
- The second HTTP request includes `cmcontinue=<token from page 1>`.

**Stream track** (`Wiki[IO]` + a cats-effect-compatible backend stub):
- `categoryMembersStream("Category:Foo").compile.toList.unsafeRunSync()` returns the same full list.
- Stream terminates after the page with no continuation token.

The two stubs are independent; the test class uses two separate `Wiki` instances.

### 6.2 Integration tests (`CategoryMembersIntegrationSpec`)

- `@Slow`-tagged, hits `test.wikipedia.org` live.
- Calls `categoryMembers("Category:MediaWiki")` and asserts non-empty result.
- Calls `categoryMembersStream("Category:MediaWiki").take(5).compile.toList` and asserts 5 results.

---

## 7. File Map

```
src/main/scala/.../
  HttpClient.scala                         ← add F[_] type param; HttpClientDefault stays in same file
  Wiki.scala                               ← Wiki[F[_]], add CategoryMembersModule[F]
  action/
    ParamInfoModule.scala                  ← add F[_] type param (trivial)
    CategoryMembersModule.scala            ← new
  model/
    CategoryMember.scala                   ← new
    CategoryMembersResponse.scala          ← new (internal deserialization model)

src/test/scala/.../
  action/
    CategoryMembersSpec.scala              ← new unit tests
    CategoryMembersIntegrationSpec.scala   ← new integration tests

src/test/resources/
  categorymembers/
    page1.json                             ← fixture with continue token
    page2.json                             ← fixture without continue token
```

---

## 8. Out of Scope

- Additional `cmprop` fields (`sortkey`, `type`, `timestamp`).
- Additional filter parameters (`cmnamespace`, `cmtype`, `cmsort`, etc.).
- WebSocket or streaming HTTP backends.
- Error handling beyond what sttp's `asJsonOrFail` already provides.
