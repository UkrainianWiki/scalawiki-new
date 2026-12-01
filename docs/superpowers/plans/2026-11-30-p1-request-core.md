# Request Core (Project 1) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the per-action traits with one request pipeline, one pager and one stream adapter per effect library, so that any MediaWiki module is callable through `wiki.request` with errors, warnings, retry, `maxlag` and pacing handled once.

**Architecture:** A module is a value (`ApiCall`, `PagedCall`) executed by a closed set of verbs on `Wiki[F]`. A package-private `Pipeline` turns an `ApiRequest` into HTTP and back; `ApiRuntime[F]` supplies what sttp's `MonadError` lacks (sleep, a clock, a mutable cell, permits, a stack-safe loop); `Pager` is the only continuation loop, and the fs2, ZIO and Pekko modules each hold one adapter over it. New code is built beside the old layer; the old layer is deleted once every behaviour its tests pin is pinned on the new one.

**Tech Stack:** Scala 3 (the version `build.sbt` has when this plan starts: 3.8.3, or 3.9.x after Project 0), sbt 1.10.11, sttp client4 4.0.22, upickle/ujson 4.4.1, scalatest 3.2.20, cats-effect 3.7.0 with fs2 3.13.0, ZIO 2.1.25, Pekko Streams 1.1.3.

**Spec:** `docs/superpowers/specs/2026-11-30-api-client-architecture-design.md` ("Cross-project contract" is binding; "Project 1: request core" is the scope).

**Status:** executed on 2026-12-01; all 18 tasks done, each reviewed, then one whole-branch review with one fix wave. Where the code differs from a task's text, the code and the spec are right:

- **Task 7:** a write is retried on a transport failure only when the cause is a genuine failure to connect (`java.net.ConnectException`, `UnknownHostException`, `NoRouteToHostException`, `PortUnreachableException`, `HttpConnectTimeoutException`), not on every `SttpClientException.ConnectException`: sttp also uses that class for protocol errors that can follow a sent request.
- **Task 6:** `VirtualTime` records only sleeps with a positive duration; `ScriptedBackend` remembers its first mismatch (`firstMismatch`) and `assertExhausted()` rethrows it.
- **Task 11:** `Revisions.historyByTitle` and `historyByPageId` send `rvlimit=max` when the params set no limit.
- **Task 15:** the five adapter cases live once in `TEST/api/PagerAdapterBehaviours.scala`; each stream module's spec supplies only its runner and adapter.
- **After the final review:** a write on a dry-run configuration fails inside `F` until Project 3 implements dry run; each retry wait is logged at INFO; `RetryPolicy` requires `maxAttempts >= 1`.
- **Left open on purpose:** see "Known gaps" in `CLAUDE.md`.

**Deferred minor findings** (from the per-task reviews and the whole-branch review; none blocked the merge, each is a candidate for the project that next touches the code):

- *Pipeline and retry.* A write waiting for pacing holds a permit of the main limiter, so reads stall behind it (carried into the Project 3 plan). `Retry-After: 0` gives up to ten back-to-back sends. An HTTP-date `Retry-After` uses the system clock and has no test through `run`. Connect-failure detection for write retries knows only JDK exception classes. `onWarning` runs inside the permit, so a handler that calls the same wiki deadlocks on `Identity` with one permit. A non-empty `errors` array of non-objects decodes as success. A request with a token type but neither `post` nor `write` goes out as GET (Project 3 fixes it). A dry-run write with an unresolved token fails with `IllegalStateException` before encoding. `WikiError`'s scaladoc overstates what the pipeline can fail with. The INFO retry lines appear in test output.
- *Values and configuration.* `ApiRequest.continued` appends continuation keys in map order. `HttpError.parseRetryAfter` accepts non-ASCII digits. `RetryPolicy.backoff` is imperative. No test for the `User:` branch of `UserAgent.hasContact`, for `forHost`'s default `userAgent` and `onWarning`, for an upper-case Wikimedia host, or that a default `WikiConfig` reads its User-Agent from the environment.
- *Runtime.* The `Future` limiter leaks a permit if the guarded thunk throws a fatal error. `AtomicCell` uses untyped casts. `Future` sleep hangs if the execution context rejects the task. `unsafeLimiter` does not require a positive permit count. The two-permit limiter tests depend on scheduling and use real 20 ms sleeps.
- *Pager and Wiki.* The pager detects only an immediate repeat of a continuation, not a longer cycle. The non-advance `DecodeError` wraps a made-up cause. Untested: an empty batch with a new continuation, non-advance through `iterator` and `map`, `iterator.next` on an exhausted pager, `take(n)` beyond the total, `call` reading its request inside `F`, a `WikiError` passing through `guarded`, a `decodeBatch` failure.
- *Test kit.* Repeated parameter keys collapse to the last value in `SentRequest.params`. The oracle passes silently when `main` is absent from the supplied modules and has no negative test for its flag, limit, not-multi and templated-name rules. `TestFixtures.loadFixture` duplicates `Fixtures.load`.
- *Bindings.* The transport test lacks the 2,000-byte boundary and the files-over-post priority. The category-members spec no longer asserts `ns` of the fixture members. The "two missing ids" revisions case asserts only page ids. Content and no-content request rules are tested for titles only. `ImageInfoParams` is public but nothing public accepts it; `ImageInfoParams.prop()` with no values yields an empty multi-value; `ImageInfo.merge` takes `missing` from a file's first fragment; the `set` helper is copied in three `Params` classes; default page sizes differ between the three bindings; `CategoryMembers` validates nothing. The `paraminfo` readers have no test for an unknown key, a non-boolean `dynamicparameters` or a null default; `ParamInfo()` with no modules resolves to the varargs overload.

## Global Constraints

- Names and signatures of the spec's "Cross-project contract" are used verbatim, with one correction: the fixed parameter is `errorformat=plaintext` (the recorded `main` paraminfo lists `bc, html, none, plaintext, raw, wikitext`; `plain` is not a value).
- Every request carries `format=json` and `formatversion=2`. No `formatversion=1`, no `rawcontinue`. Minimum MediaWiki 1.43.
- Defaults: `maxlag=5`; 1 concurrent request per wiki, configurable up to 3; 10 s between writes; `RetryPolicy(maxAttempts = 10, initialDelay = 5.seconds, maxDelay = 120.seconds, lagFloor = 5.seconds)`; a missing operator contact on a Wikimedia host is a warning, not an error.
- `core` depends only on sttp client4 and upickle. `testkit` depends only on `core`.
- No process-wide mutable state, no I/O in a constructor. Retry, lag and pacing state belongs to one `Wiki`.
- The set of methods on `Wiki` is closed: `config`, `request`, `call`, two `pager` overloads. `query`, `site`, `pages` and `session` belong to later projects and are not stubbed.
- `ujson.Value` is public only in the raw tier (`ApiResponse.body`, `ApiMessage.data`, `ApiError.data`) and in the existing `MetadataItem.value`.
- Public API breaks are allowed (version `0.1.0-SNAPSHOT`, no consumers). The four old public methods and the per-action stream methods are replaced, not aliased.
- `sbt test` passes offline after every task. Live tests are tagged `Integration` and run only with `MEDIAWIKI4S_INTEGRATION=1`.
- `sbt scalafmtCheckAll` passes after every task (scalafmt 3.11.5, `maxColumn = 100`, `runner.dialect = scala3`).
- Privacy rules of `CLAUDE.md`: fixtures use `ExampleUser`, `ExampleBot`, `example.org` with synthetic ids and dates; a recorded response is sanitised before it is saved; no contact in code (the operator's comes from `MEDIAWIKI4S_USER_AGENT`); commit messages and files carry no names, accounts, addresses or local paths. Hooks are enabled (`git config core.hooksPath .githooks`); `--no-verify` is never used.
- Stage by path (`git add core …`), never the whole tree: the working tree may hold untracked material that is not part of this work. Commits stay on the feature branch; landing on `main` is a separate, grouped step.

## Review Focus

1. **A multi-value that contains `|`** (a title such as `A|B`). Expect one value, sent in the U+001F form, never split by the server. Test in Task 3.
2. **HTTP 429 without `Retry-After`.** Expect waits of 5, 10, 20, 40, 80, 120, 120, 120, 120 s and then `RetriesExhausted(10, _)`, never a tight loop. Test in Task 7.
3. **A `continue` object that does not advance.** Expect `DecodeError`, not an endless loop. Test in Task 8.
4. **An error body with HTTP 200 and several errors.** Expect one `ApiError` for the first with the rest in `others`. Test in Task 4.
5. **A very long continuation on `Identity`** (20,000 responses). Expect a result, not a `StackOverflowError`. Test in Task 8.

## Decisions this plan adds to the spec

- **Whole-`continue` continuation.** `Continuation` holds every key of the response's `continue` object as text. The next request is the first request with each of those keys set (`ApiRequest.continued`). No module names a continuation key any more; `CategoryMembersResponse.continue` and `RevisionsResponse.continue` disappear with their classes. Tests that matched one key (`rvcontinue == …`) now script the whole parameter map, including `continue=||`.
- **`ApiRuntime` gains `monotonic: F[FiniteDuration]`** (write pacing needs a clock that tests can control).
- **A legacy `error` object is still decoded** (MediaWiki answers in that shape when it fails before `errorformat` is read).
- **Writes are retried only when the server refused them outright:** `maxlag`, `readonly`, `ratelimited`, HTTP 429 and a connect failure. A read is retried on everything the spec lists.
- **`Retry-After` is honoured up to `maxDelay`.** The permit is held across the waits, so a 429 pauses the wiki's other requests.
- **`token = Some(_)` without a `token` parameter fails inside `F`** until Project 3 resolves tokens. `dryRun` is carried by `WikiConfig` and not acted on.
- **Two pipeline rules of the spec are left to Project 3,** which is the first to send such requests: `action=login`, `clientlogin` and `logout` carry no `Promise-Non-Write-API-Action` header, and a request with a token type is always a POST with `token` as its last parameter.
- **Build layout of the test kit.** sbt rejects `core(test) → testkit → core` as a cycle, so `core`'s test configuration compiles the kit's source directory directly; `cats`, `zio` and `pekko` get the kit through `core % "test->test"`; the `testkit` project publishes the same sources.
- **Interim response sides.** `Revisions` and `ImageInfo` emit one fragment per page per response through `Pager` and offer a pure `merge`; Project 2 replaces both with `PropModule` and `Fields`. `Revision` and imageinfo `Props` keep their sentinel defaults until then.
- **Imports.** Scala 3 wildcard imports skip givens: `import ua.org.wikimedia.mediawiki4s.cats.syntax.{*, given}` (same for `zio`).

## File structure

Roots: `MAIN` = `core/src/main/scala/ua/org/wikimedia/mediawiki4s`, `TEST` = `core/src/test/scala/ua/org/wikimedia/mediawiki4s`, `RES` = `core/src/test/resources`, `KIT` = `testkit/src/main/scala/ua/org/wikimedia/mediawiki4s/testkit`.

| Path | Change | Responsibility |
|---|---|---|
| `MAIN/WikiError.scala` | create (replaces `MAIN/ApiError.scala`, deleted in Task 1) | `ApiMessage`, `WikiError` and its four cases |
| `MAIN/WikiConfig.scala` | create | `WikiConfig`, `UserAgent` |
| `MAIN/api/ApiRequest.scala`, `ApiResponse.scala`, `ApiCall.scala` | create | `ApiRequest`, `ParamValue`, `FilePart`; `ApiResponse`, `Continuation`; `ApiCall`, `PagedCall` |
| `MAIN/api/RetryPolicy.scala` | create | `RetryPolicy` and its back-off |
| `MAIN/api/Pipeline.scala` | create | encoding, transport choice, decoding, retry, pacing (package-private) |
| `MAIN/api/ApiRuntime.scala` | create | `ApiRuntime`, `Cell`, `Limiter`, `Identity` and `Future` instances |
| `MAIN/api/Pager.scala` | create | `Pager`, `Batch`, the one continuation loop, the `Identity` iterator |
| `MAIN/Wiki.scala` | rewrite (Task 9) | the closed `Wiki[F]` and its constructors |
| `MAIN/LegacyWiki.scala` | create in Task 9, delete in Task 16 | the old `Wiki`, parked while tests migrate |
| `MAIN/modules/{CategoryMembers,Revisions,ImageInfo,ParamInfo}.scala` | create | one binding each: `{Module}Params` and the response-side object |
| `MAIN/model/ParamInfo.scala` | modify | the complete paraminfo model |
| `MAIN/model/{CategoryMember,Page,Revision}.scala`, `MAIN/model/imageinfo/*` | keep | fixed-tier results |
| `MAIN/HttpClient.scala`, `MAIN/action/*.scala`, `MAIN/model/{CategoryMembersResponse,RevisionsResponse}.scala` | delete (Task 16) | the old layer and its one-key continuation wrappers |
| `KIT/Fixtures.scala`, `ScriptedBackend.scala`, `VirtualTime.scala`, `TestWiki.scala`, `ParamInfoOracle.scala` | create | fixture loader; scripted backend with `Step`, `Reply`, `SentRequest`; instant recorded sleeps; neutral config; request-against-paraminfo check |
| `cats/…/cats/syntax.scala`, `zio/…/zio/syntax.scala`, `pekko/…/pekko/syntax.scala` | rewrite | one adapter (and one runtime instance for cats and zio) each |
| `build.sbt` | modify | `testkit` project, kit sources on `core`'s test path |
| `RES/errors/{several,maxlag}.json`, `RES/warnings/unrecognizedvalues.json` | create | `errorformat=plaintext` shapes |
| `RES/paraminfo/{json,revisions,imageinfo}.json` | create (recorded) | oracle input |
| `TEST/api/*Spec.scala`, `TEST/{Wiki,WikiConfig,WikiError}Spec.scala`, `TEST/testkit/ScriptedBackendSpec.scala`, `TEST/modules/*Spec.scala` | create | the tests named in the tasks |
| `TEST/HttpClientSpec.scala`, `TEST/HttpClientUserAgentSpec.scala`, `TEST/action/*`, the specs under `cats\|zio\|pekko/src/test/…/action/` | delete after migration | each task says where their cases went |
| `CLAUDE.md` | modify (Task 17) | architecture, "Adding a New API Action", known gaps |

Test steps below give each test as its name, then the assertions it makes. Fixtures are named by file (`page1` is `RES/{module}/page1.json`); `fx(dir, name)` is `TestFixtures.loadFixture`.

---

### Task 1: Request, response and error values

**Files:**
- Create: `MAIN/api/ApiRequest.scala`, `MAIN/api/ApiResponse.scala`, `MAIN/api/ApiCall.scala`, `MAIN/WikiError.scala`
- Delete: `MAIN/ApiError.scala`
- Test: `TEST/api/ApiRequestSpec.scala`, `TEST/WikiErrorSpec.scala`

**Interfaces:**
- Produces, verbatim from the spec: `ParamValue` (`Single`, `Multi`, `Flag`), `FilePart`, `ApiRequest` with `param`, `param(Option)`, `flag` and the varargs `ApiRequest.apply`, `opaque type Continuation`, `ApiResponse`, `ApiCall[+R]`, `PagedCall[+A]`, `ApiMessage`, `WikiError`, `ApiError`, `HttpError`, `DecodeError`, `RetriesExhausted`.
- Produces, added:
  ```scala
  // on ApiRequest: `param` replaces a parameter of the same name in place, else appends
  def continued(continuation: Continuation): ApiRequest      // param(key, Single(value)) for every key
  object Continuation:
    def apply(params: Map[String, String]): Continuation
    private[mediawiki4s] def fromJson(value: ujson.Value): Continuation   // strings as they are, anything else as ujson writes it
  extension (c: Continuation) def params: Map[String, String]
  object ApiCall:
    def apply[R](request: => ApiRequest)(decode: ApiResponse => R): ApiCall[R]
  object PagedCall:
    def apply[A](request: => ApiRequest)(decodeBatch: ApiResponse => Vector[A]): PagedCall[A]
  object HttpError:
    def parseRetryAfter(value: String, now: java.time.Instant): Option[FiniteDuration]
  ```
  `request` is by-name and evaluated on every access. `DecodeError` and `RetriesExhausted` pass `cause` / `last` to `initCause`.
- `ApiError("code", "info")` keeps compiling, so `HttpClient` is untouched.

- [x] **Step 1: Write the failing tests.** `ApiRequestSpec`:
  - `"ApiRequest.apply" should "accept parameters as varargs"`: `ApiRequest("query", "list" -> Single("categorymembers")).params shouldBe Vector("list" -> Single("categorymembers"))`; `ApiRequest("query").params shouldBe empty`.
  - `"param" should "replace a parameter of the same name in place and append a new one"`: `ApiRequest("query", "a" -> Single("1"), "b" -> Single("2")).param("a", Single("3")).param("c", Flag).params shouldBe Vector("a" -> Single("3"), "b" -> Single("2"), "c" -> Flag)`.
  - `it should "omit None and a flag that is off"`: `ApiRequest("query").param("a", None).flag("b", on = false).params shouldBe empty`; `ApiRequest("query").param("a", Some(Flag)).flag("b", on = true).params.map(_._1) shouldBe Vector("a", "b")`.
  - `"continued" should "set every key of the continuation"`: `ApiRequest("query", "continue" -> Single("old")).continued(Continuation(Map("cmcontinue" -> "page|X|1", "continue" -> "-||"))).params.toMap shouldBe Map("continue" -> Single("-||"), "cmcontinue" -> Single("page|X|1"))`.
  - `"Continuation.fromJson" should "keep every key and render a number without a fraction"`: `Continuation.fromJson(ujson.read("""{"sroffset":10,"continue":"-||"}""")).params shouldBe Map("sroffset" -> "10", "continue" -> "-||")`.
  - `"PagedCall.apply" should "evaluate the request on access, not at construction"`: `val call = PagedCall[Int](throw new IllegalArgumentException("no targets"))(_ => Vector.empty)` does not throw; `an[IllegalArgumentException] should be thrownBy call.request`.

  `WikiErrorSpec`:
  - `"ApiError" should "keep the two-argument form and its message"`: `ApiError("badtoken", "Invalid CSRF token.").getMessage shouldBe "badtoken: Invalid CSRF token."`; `ApiError("x", "y") shouldBe ApiError("x", "y", None, ujson.Null, Nil)`.
  - `"RetriesExhausted" should "carry the last failure as its cause"`: with `last = HttpError(429, None, "")`, `RetriesExhausted(10, last).getCause shouldBe last` and `.getMessage shouldBe "gave up after 10 attempts"`.
  - `"HttpError.parseRetryAfter" should "read seconds and an HTTP date, and reject anything else"`: with `now = Instant.parse("2026-01-01T00:00:00Z")`: `"7"` gives `Some(7.seconds)`; `"Thu, 01 Jan 2026 00:00:30 GMT"` gives `Some(30.seconds)`; `"Wed, 31 Dec 2025 23:59:00 GMT"` gives `Some(0.seconds)`; `"soon"` gives `None`.
- [x] **Step 2:** Run `sbt "core/testOnly *ApiRequestSpec *WikiErrorSpec"`. Expected: does not compile (`ApiRequest` not found).
- [x] **Step 3:** Implement the four files as listed under Interfaces and delete `MAIN/ApiError.scala`.
- [x] **Step 4:** Run `sbt test scalafmtCheckAll`. Expected: the 9 new tests and every existing test pass.
- [x] **Step 5:** Commit: `git add -A core && git commit -m "feat: request, response and error values of the request core"`.

### Task 2: `WikiConfig`, `UserAgent`, `RetryPolicy`

**Files:**
- Create: `MAIN/WikiConfig.scala`, `MAIN/api/RetryPolicy.scala`
- Modify: `MAIN/HttpClient.scala` (`DefaultUserAgent` and `userAgentFromEnv` delegate to `UserAgent`)
- Test: `TEST/WikiConfigSpec.scala`, `TEST/api/RetryPolicySpec.scala`

**Interfaces:**
- Produces, verbatim: `WikiConfig` (all eight fields and defaults), `RetryPolicy`.
- Produces, added:
  ```scala
  final case class UserAgent(value: String):
    def hasContact: Boolean   // not Default, and contains "@", "://" or "User:"
  object UserAgent:
    val Default: UserAgent                          // the text of HttpClient.DefaultUserAgent, moved unchanged
    def from(env: Map[String, String]): UserAgent   // MEDIAWIKI4S_USER_AGENT when not blank, else Default
    def fromEnv: UserAgent                          // from(sys.env)
  object WikiConfig:
    def forHost(host: String): WikiConfig           // https://{host}/w/api.php
    val logWarning: ApiMessage => Unit              // System.Logger "ua.org.wikimedia.mediawiki4s", level WARNING
    val WikimediaDomains: Set[String]
    def isWikimediaHost(host: String): Boolean      // a listed domain or a subdomain of one
  // on RetryPolicy:
  def backoff(failedAttempts: Int): FiniteDuration  // initialDelay * 2^(failedAttempts - 1), at most maxDelay
  ```
- `WikimediaDomains` is exactly `wikipedia.org, wikimedia.org, wiktionary.org, wikibooks.org, wikinews.org, wikiquote.org, wikisource.org, wikiversity.org, wikivoyage.org, wikidata.org, wikifunctions.org, mediawiki.org`.
- `WikiConfig` requires `1 <= maxConcurrent <= 3`.

- [x] **Step 1: Write the failing tests.** `WikiConfigSpec` (`agent` = `"ExampleBot/1.0 (https://example.org/ExampleBot)"`):
  - `"UserAgent.Default" should "name the project page and no contact"`: `.value should startWith("mediawiki4s/")`; `.value should include("/scalawiki-new")`; `.value should not include "@"`; `.hasContact shouldBe false`; `HttpClient.DefaultUserAgent shouldBe UserAgent.Default.value`.
  - `"UserAgent.from" should "prefer a MEDIAWIKI4S_USER_AGENT that is not blank"`: `from(Map("MEDIAWIKI4S_USER_AGENT" -> agent)) shouldBe UserAgent(agent)`; with value `"  "` and with `Map.empty` it is `UserAgent.Default`.
  - `"hasContact" should "need a contact, not just another name"`: `UserAgent(agent).hasContact shouldBe true`; `UserAgent("ExampleBot/1.0 (bot@example.org)").hasContact shouldBe true`; `UserAgent("ExampleBot/1.0").hasContact shouldBe false`.
  - `"WikiConfig.forHost" should "derive the endpoint and carry the spec's defaults"`: for `c = WikiConfig.forHost("example.org")`: `c.endpoint.toString shouldBe "https://example.org/w/api.php"`; `(c.maxLag, c.maxConcurrent, c.writeInterval, c.dryRun) shouldBe (Some(5), 1, 10.seconds, false)`; `c.retry shouldBe RetryPolicy(10, 5.seconds, 120.seconds, 5.seconds)`.
  - `"WikiConfig" should "reject maxConcurrent outside 1 to 3"`: `c.copy(maxConcurrent = 0)` and `c.copy(maxConcurrent = 4)` throw `IllegalArgumentException`.
  - `"isWikimediaHost" should "match the listed domains and their subdomains only"`: true for `uk.wikipedia.org`, `commons.wikimedia.org`, `www.wikidata.org`, `mediawiki.org`; false for `example.org`, `notwikipedia.org`, `wikipedia.org.example.org`.

  `RetryPolicySpec`:
  - `"backoff" should "double from initialDelay and stop at maxDelay"`: `(1 to 7).map(RetryPolicy().backoff) shouldBe Seq(5, 10, 20, 40, 80, 120, 120).map(_.seconds)`; `RetryPolicy().backoff(1000) shouldBe 120.seconds`.
- [x] **Step 2:** Run `sbt "core/testOnly *WikiConfigSpec *RetryPolicySpec"`. Expected: does not compile.
- [x] **Step 3:** Implement. `backoff` must not overflow for a large attempt count (compare before multiplying).
- [x] **Step 4:** Run `sbt test scalafmtCheckAll`. Expected: all pass, including the old `HttpClientUserAgentSpec`.
- [x] **Step 5:** Commit: `git add -A core && git commit -m "feat: WikiConfig, UserAgent and RetryPolicy"`.

### Task 3: Parameter encoding and transport choice

**Files:**
- Create: `MAIN/api/Pipeline.scala` (the `Pipeline` object only)
- Test: `TEST/api/PipelineEncodingSpec.scala`

**Interfaces:**
- Consumes: `ApiRequest`, `ParamValue`, `FilePart` (Task 1), `WikiConfig` (Task 2).
- Produces:
  ```scala
  private[mediawiki4s] object Pipeline:
    val NoMaxLagActions: Set[String] = Set("paraminfo", "login", "clientlogin", "logout")
    val MaxGetBytes: Int = 2000
    enum Transport { case Get, PostForm, PostMultipart }
    def encodeValue(value: ParamValue): String
    def fixedParams(request: ApiRequest, config: WikiConfig): Vector[(String, ParamValue)]
    def encode(request: ApiRequest, config: WikiConfig): Vector[(String, String)]
    def transport(request: ApiRequest, encoded: Vector[(String, String)]): Transport
  ```
- Rules:
  - `encodeValue`: `Single` as is; `Flag` as `""`; `Multi` joined with `|`, or, when any value contains `|`, each value prefixed with U+001F; a `Multi` value that contains U+001F is an `IllegalArgumentException`.
  - `fixedParams`: `format=json`, `formatversion=2`, `errorformat=plaintext`, then `maxlag={n}` when `config.maxLag` is set, the action is not in `NoMaxLagActions`, and the request is not a meta-only query (`action=query` with `meta` and none of `prop`, `list`, `generator`).
  - `encode`: `action` first, then the request's parameters in order without any whose name is a fixed one, then `fixedParams`. A request with `token = Some(t)` and no `token` parameter is an `IllegalArgumentException` naming `t`.
  - `transport`: `PostMultipart` when `files` is not empty; `PostForm` when `post` or `write` is set or the URL-encoded form of `encoded` (`k=v` joined with `&`, UTF-8) is longer than `MaxGetBytes`; else `Get`.

- [x] **Step 1: Write the failing tests** (`import Pipeline.*`; `config = WikiConfig.forHost("example.org")`; `keys(r, c = config)` = `encode(r, c).map(_._1)`; `t(r)` = `transport(r, encode(r, config))`):
  - `"encodeValue" should "join values with a pipe"`: `Multi(Seq("a", "b"))` gives `"a|b"`; `Single("a|b")` gives `"a|b"`; `Flag` and `Multi(Nil)` give `""`.
  - `it should "switch to the U+001F form when a value contains a pipe"`: `encodeValue(Multi(Seq("A|B", "C"))) shouldBe "\u001fA|B\u001fC"`.
  - `it should "reject a value that contains U+001F"`: `encodeValue(Multi(Seq("a\u001fb")))` throws `IllegalArgumentException`.
  - `"encode" should "put action first and the fixed parameters last, over the caller's"`: `encode(ApiRequest("query", "format" -> Single("xml"), "titles" -> Multi(Seq("A", "B"))), config) shouldBe Vector("action" -> "query", "titles" -> "A|B", "format" -> "json", "formatversion" -> "2", "errorformat" -> "plaintext", "maxlag" -> "5")`.
  - `it should "omit maxlag when unset, for exempt actions and for a meta-only query"`: no `maxlag` key in `keys(ApiRequest("query"), config.copy(maxLag = None))`, in `keys(ApiRequest(a))` for every `a` in `NoMaxLagActions`, and in `keys(ApiRequest("query", "meta" -> Multi(Seq("siteinfo"))))`; `keys(ApiRequest("query", "meta" -> Multi(Seq("siteinfo")), "list" -> Multi(Seq("allpages")))) should contain("maxlag")`.
  - `it should "refuse a token type it cannot resolve"`: `encode(ApiRequest("edit", token = Some("csrf")), config)` throws `IllegalArgumentException`.
  - `"transport" should "choose GET, a form POST or multipart"`: `t(ApiRequest("query")) shouldBe Transport.Get`; `ApiRequest("parse", post = true)` and `ApiRequest("purge", write = true)` give `PostForm`; `ApiRequest("query", "titles" -> Multi((1 to 60).map(i => s"Title number $i with a long name")))` gives `PostForm`; `ApiRequest("upload", files = Vector(FilePart("file", "Example.png", "image/png", Array[Byte](1, 2))))` gives `PostMultipart`.
- [x] **Step 2:** Run `sbt "core/testOnly *PipelineEncodingSpec"`. Expected: does not compile.
- [x] **Step 3:** Implement the four functions.
- [x] **Step 4:** Run `sbt "core/test" scalafmtCheckAll`. Expected: PASS.
- [x] **Step 5:** Commit: `git add -A core && git commit -m "feat: parameter encoding, fixed parameters and GET/POST choice"`.

### Task 4: Response decoding

**Files:**
- Modify: `MAIN/api/Pipeline.scala`
- Create: `RES/errors/several.json`, `RES/errors/maxlag.json`, `RES/warnings/unrecognizedvalues.json`
- Test: `TEST/api/PipelineDecodingSpec.scala`

**Interfaces:**
- Produces: `Pipeline.decode(status: Int, retryAfter: Option[String], body: String, now: java.time.Instant): Either[WikiError, ApiResponse]`, in this order:
  1. status outside 200 to 299: `HttpError(status, retryAfter parsed, body)`;
  2. body not a JSON object: `DecodeError`;
  3. a non-empty `errors` array: `ApiError(code, text, module, data, others)` from the first entry, the rest as `ApiMessage` in `others`; a legacy `error` object: `ApiError(code, info)`;
  4. otherwise `ApiResponse(body, warnings, continuation, batchComplete)`: `warnings` from a `warnings` array (any other shape gives none), `continuation` from `continue`, `batchComplete` when `batchcomplete` is `true`. An absent `data` is `ujson.Null`.

- [x] **Step 1: Create the fixtures** (hand-made: these conditions cannot be produced on demand).

```json
// RES/errors/several.json
{"errors":[{"code":"badvalue","text":"Unrecognized value for parameter \"prop\": bogus.","data":{"values":["bogus"]},"module":"query"},{"code":"missingparam","text":"The \"titles\" parameter must be set.","module":"query+info"}],"docref":"See https://example.org/w/api.php for API usage.","servedby":"mw-api-example"}
// RES/errors/maxlag.json
{"errors":[{"code":"maxlag","text":"Waiting for db.example.org: 6 seconds lagged.","data":{"host":"db.example.org","lag":6,"type":"db"},"module":"main"}],"servedby":"mw-api-example"}
// RES/warnings/unrecognizedvalues.json
{"batchcomplete":true,"warnings":[{"code":"unrecognizedvalues","text":"Unrecognized value for parameter \"list\": foo","data":{"values":["foo"]},"module":"query"}],"query":{}}
```

- [x] **Step 2: Write the failing tests** (`decode(body, status = 200, retryAfter = None)` = `Pipeline.decode(status, retryAfter, body, Instant.parse("2026-01-01T00:00:00Z"))`):
  - `"decode" should "return body, continuation and batchcomplete of a success"`: for `r = decode(fx("/categorymembers", "page1")).toOption.get`: `r.continuation.map(_.params) shouldBe Some(Map("cmcontinue" -> "page|TOKEN123|456", "continue" -> "||"))`; `r.batchComplete shouldBe false`; `r.body("query")("categorymembers").arr should have size 2`. For `page2`: `(continuation, batchComplete) shouldBe (None, true)`.
  - `it should "turn several errors with HTTP 200 into one ApiError that carries the rest"`: for `e = decode(fx("/errors", "several")).left.toOption.get.asInstanceOf[ApiError]`: `(e.code, e.module) shouldBe ("badvalue", Some("query"))`; `e.info should include("bogus")`; `e.data("values")(0).str shouldBe "bogus"`; `e.others.map(m => (m.code, m.module, m.data)) shouldBe List(("missingparam", Some("query+info"), ujson.Null))`.
  - `it should "read a legacy single error object"`: `decode(fx("/errors", "invalidcategory")) shouldBe Left(ApiError("invalidcategory", "The category name you entered is not valid."))`.
  - `it should "collect warnings without failing"`: `decode(fx("/warnings", "unrecognizedvalues")).toOption.get.warnings.map(w => (w.code, w.module)) shouldBe List(("unrecognizedvalues", Some("query")))`.
  - `it should "report a status outside 2xx as HttpError with Retry-After parsed"`: `decode("<html>busy</html>", 429, Some("7")) shouldBe Left(HttpError(429, Some(7.seconds), "<html>busy</html>"))`; `decode("", 503) shouldBe Left(HttpError(503, None, ""))`.
  - `it should "report a body that is not a JSON object as DecodeError"`: `decode("<html>")` and `decode("[1]")` are `Left` of a `DecodeError`.
  - `it should "treat an empty errors array as success"`: `decode("""{"errors":[],"batchcomplete":true}""").isRight shouldBe true`.
- [x] **Step 3:** Run `sbt "core/testOnly *PipelineDecodingSpec"`. Expected: does not compile (`decode` missing).
- [x] **Step 4:** Implement `decode`.
- [x] **Step 5:** Run `sbt "core/test" scalafmtCheckAll`. Expected: PASS.
- [x] **Step 6:** Commit: `git add -A core && git commit -m "feat: decode errors, warnings and continuation of errorformat=plaintext"`.

### Task 5: `ApiRuntime` for `Identity` and `Future`

**Files:**
- Create: `MAIN/api/ApiRuntime.scala`
- Test: `TEST/api/ApiRuntimeBehaviours.scala`, `TEST/api/IdentityRuntimeSpec.scala`, `TEST/api/FutureRuntimeSpec.scala`

**Interfaces:**
- Produces, verbatim: `ApiRuntime[F]` (`sleep`, `unsafeCell`, `unsafeLimiter`, `loop`), `Cell[F, A]`, `Limiter[F]`.
- Produces, added: `def monotonic: F[FiniteDuration]` on `ApiRuntime`; in `object ApiRuntime`: `given identityRuntime: ApiRuntime[Identity]` and `given futureRuntime(using ExecutionContext): ApiRuntime[Future]`.
- `Identity`: `Thread.sleep`, `System.nanoTime`, `AtomicReference`, a fair `java.util.concurrent.Semaphore` released in `finally`, a `while` loop.
- `Future`: never blocks a thread. `sleep` completes a `Promise` from `CompletableFuture.delayedExecutor(nanos, NANOSECONDS, r => ec.execute(r))`; the limiter is a queue of `Promise[Unit]` behind an `AtomicReference`; `loop` recurses through `flatMap`.
- Produces for the other modules' tests (shared through `test->test`):
  ```scala
  abstract class ApiRuntimeBehaviours[F[_]] extends AnyFlatSpec with Matchers:
    def runtime: ApiRuntime[F]
    def monad: sttp.monad.MonadError[F]
    def run[A](fa: => F[A]): A          // runs the effect and rethrows its failure
  ```

- [x] **Step 1: Write the failing tests.** In `ApiRuntimeBehaviours`, inherited by every instance's spec:
  - `"loop" should "run 100000 steps without growing the stack"`: `run(runtime.loop(0)(i => monad.unit(if i < 100000 then Left(i + 1) else Right(i)))) shouldBe 100000`.
  - `"unsafeCell" should "apply modify and return its result"`: for `cell = runtime.unsafeCell(1)`: `run(cell.modify(a => (a + 1, a))) shouldBe 1`; `run(cell.get) shouldBe 2`.
  - `"unsafeLimiter" should "release its permit after a failure"`: for `limiter = runtime.unsafeLimiter(1)`: `run(limiter.withPermit(monad.error[Int](new IllegalStateException("x"))))` and `run(limiter.withPermit[Int](throw new IllegalStateException("y")))` both throw `IllegalStateException`; then `run(limiter.withPermit(monad.unit(7))) shouldBe 7`.
  - `"sleep" should "wait at least the duration by the monotonic clock"`: `monotonic` read before and after `run(runtime.sleep(30.millis))` differs by `>= 30.millis`.

  In `IdentityRuntimeSpec` (8 threads) and `FutureRuntimeSpec` (8 futures on `ExecutionContext.global`), one more each:
  - `"unsafeLimiter" should "never run more than its permits at once"`: each task, inside `withPermit` of a 2-permit limiter, increments an `AtomicInteger`, records the maximum seen, waits 20 ms and decrements; `maxInFlight shouldBe 2`.
- [x] **Step 2:** Run `sbt "core/testOnly *RuntimeSpec"`. Expected: does not compile.
- [x] **Step 3:** Implement the trait, the two instances and `ApiRuntimeBehaviours`.
- [x] **Step 4:** Run `sbt "core/testOnly *RuntimeSpec" scalafmtCheckAll`. Expected: 10 tests pass.
- [x] **Step 5:** Commit: `git add -A core && git commit -m "feat: ApiRuntime with Identity and Future instances"`.

### Task 6: The `testkit` project

**Files:**
- Create: `KIT/Fixtures.scala`, `KIT/ScriptedBackend.scala`, `KIT/VirtualTime.scala`, `KIT/TestWiki.scala`
- Modify: `build.sbt`, `TEST/TestFixtures.scala` (delegates to `Fixtures.load`)
- Test: `TEST/testkit/ScriptedBackendSpec.scala`

**Interfaces:**
- Consumes: `ApiRuntime`, `Cell` (Task 5), `WikiConfig`, `UserAgent` (Task 2).
- Produces (package `ua.org.wikimedia.mediawiki4s.testkit`):
  ```scala
  object Fixtures:
    def load(directory: String, name: String): String        // classpath {directory}/{name}.json

  final case class SentFile(name: String, fileName: String, contentType: String, size: Int)
  final case class SentRequest(
      method: String,                    // "GET" or "POST"
      uri: String,                       // as sent, percent-encoded
      params: Map[String, String],       // query string, form body or multipart text parts, decoded
      headers: Map[String, String],      // names in lower case
      files: Vector[SentFile])

  sealed trait Reply
  object Reply:
    def json(body: String): Reply                                              // HTTP 200
    def fixture(directory: String, name: String): Reply                        // Fixtures.load, HTTP 200
    def status(code: Int, body: String = "", headers: Seq[(String, String)] = Nil): Reply
    def fail(error: Throwable): Reply                                          // the send fails in F

  final case class Step(expected: Map[String, String], reply: Reply)
  object Step:
    def api(params: (String, String)*)(reply: Reply): Step     // params + format=json, formatversion=2, errorformat=plaintext
    def exact(params: (String, String)*)(reply: Reply): Step

  final class ScriptMismatch(message: String) extends AssertionError(message)

  final class ScriptedBackend[F[_]] /* private constructor */ extends sttp.client4.Backend[F]:
    def sent: Vector[SentRequest]
    def remaining: Int
    def assertExhausted(): Unit          // ScriptMismatch when steps remain
  object ScriptedBackend:
    def apply[F[_]](monad: sttp.monad.MonadError[F])(steps: Step*): ScriptedBackend[F]
    def sync(steps: Step*): ScriptedBackend[Identity]
    def future(steps: Step*)(using ExecutionContext): ScriptedBackend[Future]

  final class VirtualTime[F[_]] /* private constructor */ extends ApiRuntime[F]:
    def slept: F[Vector[FiniteDuration]]
  object VirtualTime:
    def apply[F[_]](using underlying: ApiRuntime[F]): VirtualTime[F]

  object TestWiki:
    val userAgent: UserAgent   // "ExampleBot/1.0 (https://example.org/ExampleBot)"
    val config: WikiConfig     // https://example.org/w/api.php, userAgent, maxLag = None, onWarning ignores
  ```
- `ScriptedBackend`: request *n* is compared with step *n*'s `expected` map for equality; a difference, or a request past the end, fails the send in `F` with `ScriptMismatch` naming the step and the keys that differ. It delegates to `BackendStub[F](monad).whenAnyRequest.thenRespondF(...)`, so sttp adapts the body to the request and turns a `java.net.ConnectException` into `SttpClientException.ConnectException`.
- `VirtualTime`: `sleep` returns at once, adds the duration to `slept` and to `monotonic` (which starts at zero); cells, limiters and `loop` come from `underlying`.
- `build.sbt`:
  ```scala
  // in core's settings: sbt forbids core(test) -> testkit -> core, so core's tests compile the kit's sources
  Test / unmanagedSourceDirectories +=
    (ThisBuild / baseDirectory).value / "testkit" / "src" / "main" / "scala",

  lazy val testkit = project.in(file("testkit")).dependsOn(core).settings(name := "mediawiki4s-testkit")
  // root: .aggregate(core, testkit, cats, zio, pekko)
  ```

- [x] **Step 1: Write the failing tests.** Requests are sent with sttp directly, for example `basicRequest.get(uri"https://example.org/w/api.php?a=1&b=x%2By").response(asStringAlways).send(backend)`; `one` = `ScriptedBackend.sync(Step.exact("a" -> "1")(Reply.json("{}")))`.
  - `"ScriptedBackend" should "answer a matching GET and record it"`: script `Step.exact("a" -> "1", "b" -> "x+y")(Reply.json("{}"))`, the GET above with `User-Agent: ExampleBot/1.0`: `response.body shouldBe "{}"`; `(sent.method, sent.params, sent.headers("user-agent")) shouldBe ("GET", Map("a" -> "1", "b" -> "x+y"), "ExampleBot/1.0")`; `sent.uri should include("b=x%2By")`; `backend.assertExhausted()` passes.
  - `it should "read parameters from a form body and from multipart text parts"`: after `.post(uri).body(Seq("a" -> "1"), "utf-8")`: `(sent.method, sent.params) shouldBe ("POST", Map("a" -> "1"))`. After `.multipartBody(multipart("a", "1"), multipart("file", Array[Byte](1, 2, 3)).fileName("Example.png").contentType("image/png"))`: `sent.params shouldBe Map("a" -> "1")`; `sent.files shouldBe Vector(SentFile("file", "Example.png", "image/png", 3))`.
  - `it should "fail with ScriptMismatch on a different parameter map, naming the step and the key"`: sending `?a=2` to `one` throws `ScriptMismatch` whose message includes `"step 1"` and `"a"`.
  - `it should "fail on a request past the end of the script and on unused steps"`: `one.assertExhausted()` throws `ScriptMismatch`; after sending `?a=1`, `one.remaining shouldBe 0`; sending `?a=1` again throws `ScriptMismatch`.
  - `it should "reply with a status and headers, and fail like a transport"`: for `Reply.status(429, "slow down", Seq("Retry-After" -> "7"))`: `response.code.code shouldBe 429` and `response.header("Retry-After") shouldBe Some("7")`. For `Reply.fail(new java.net.ConnectException("refused"))` the send throws `SttpClientException.ConnectException`.
  - `"Step.api" should "add the three fixed parameters"`: `Step.api("action" -> "query")(Reply.json("{}")).expected shouldBe Map("action" -> "query", "format" -> "json", "formatversion" -> "2", "errorformat" -> "plaintext")`.
  - `"ScriptedBackend.future" should "fail the Future on a mismatch"`: `ScriptedBackend.future(Step.exact("a" -> "1")(Reply.json("{}")))`, send `?a=2`: the `Future` fails with `ScriptMismatch`.
  - `"VirtualTime" should "record sleeps and advance its clock without waiting"`: for `time = VirtualTime[Identity]`, after `time.sleep(5.seconds)` and `time.sleep(10.seconds)`: `time.slept shouldBe Vector(5.seconds, 10.seconds)`; `time.monotonic shouldBe 15.seconds`.
  - `"TestWiki.config" should "be neutral and send no maxlag"`: `endpoint.toString shouldBe "https://example.org/w/api.php"`; `(maxLag, userAgent.hasContact) shouldBe (None, true)`.
- [x] **Step 2:** Run `sbt "core/testOnly *ScriptedBackendSpec"`. Expected: does not compile.
- [x] **Step 3:** Change `build.sbt` as above and implement the four kit files; `TestFixtures.loadFixture` becomes `Fixtures.load`.
- [x] **Step 4:** Run `sbt test testkit/compile scalafmtCheckAll`. Expected: all pass; `testkit` compiles on its own.
- [x] **Step 5:** Commit: `git add -A build.sbt core testkit && git commit -m "feat: testkit project with a scripted backend and virtual time"`.

### Task 7: Pipeline execution: transport, retry, `maxlag`, limiter, write pacing

**Files:**
- Modify: `MAIN/api/Pipeline.scala`
- Test: `TEST/api/PipelineSpec.scala`

**Interfaces:**
- Consumes: Tasks 1 to 6.
- Produces:
  ```scala
  private[mediawiki4s] final class Pipeline[F[_]](config: WikiConfig, backend: Backend[F], runtime: ApiRuntime[F]):
    def run(request: ApiRequest): F[ApiResponse]
  // in object Pipeline:
  def retryDelay(policy: RetryPolicy, write: Boolean, failure: Throwable,
      retryAfter: Option[FiniteDuration], failedAttempts: Int): Option[FiniteDuration]   // None: fail now
  ```
- Rules for `run`:
  - The request is encoded inside `F` (`backend.monad.suspend`), so an encoding failure is a failed `F`.
  - Transport per Task 3. GET puts the parameters in the query string; a form POST puts all of them in the body; multipart sends each parameter as a text part and each `FilePart` as a file part with its `fileName` and `contentType`. Every request has `User-Agent: {config.userAgent.value}`; a POST with `write = false` has `Promise-Non-Write-API-Action: true`. The response is read with `asStringAlways` and passed to `decode`.
  - `retryDelay` returns a wait for: `HttpError` 429; `ApiError` `maxlag`, `readonly`, `ratelimited`; for reads only, `HttpError` 5xx, any `sttp.client4.SttpClientException`, `DecodeError`, and `ApiError` whose code starts with `internal_api_error_DB`; for writes, also `SttpClientException.ConnectException`. The wait is `min(retryAfter, maxDelay)` when `Retry-After` was sent, else `backoff(failedAttempts)`; for `maxlag` at least `lagFloor`. Everything else is `None`.
  - Attempts run through `runtime.loop`. After `maxAttempts` failed attempts the result is `RetriesExhausted(maxAttempts, last)`.
  - The whole of `run`, waits included, holds a permit of one limiter built with `runtime.unsafeLimiter(config.maxConcurrent)`. A write also holds the permit of a second, one-permit limiter and first sleeps until `writeInterval` has passed on `runtime.monotonic` since the previous write finished.
  - Warnings of a response are passed to `config.onWarning` in order. Before the first request of a pipeline, once, `onWarning(ApiMessage("mediawiki4s-user-agent-contact", …, None, ujson.Null))` when `isWikimediaHost(endpoint host)` and not `userAgent.hasContact`.

- [x] **Step 1: Write the failing tests.** `fixture(steps*)(config = TestWiki.config)` gives `(pipeline, backend, time)` with `backend = ScriptedBackend.sync(steps*)`, `time = VirtualTime[Identity]`, `pipeline = new Pipeline(config, backend, time)`. `q` = `ApiRequest("query", "list" -> Single("allpages"))`; `ok` = `Reply.json("""{"batchcomplete":true}""")`; `qStep(reply)` = `Step.api("action" -> "query", "list" -> "allpages")(reply)`; `seen` is a buffer filled by `onWarning`.
  - `"run" should "send a read as GET with the User-Agent and the fixed parameters"`: script `Step.api("action" -> "paraminfo", "modules" -> "query+categorymembers")(ok)`: `sent.method shouldBe "GET"`; `sent.headers("user-agent") shouldBe TestWiki.userAgent.value`; `sent.uri should include("modules=query%2Bcategorymembers")`.
  - `it should "send maxlag when configured, and never for paraminfo"`: `config.copy(maxLag = Some(5))`, script `Step.exact("action" -> "query", "list" -> "allpages", "format" -> "json", "formatversion" -> "2", "errorformat" -> "plaintext", "maxlag" -> "5")(ok)` then `Step.api("action" -> "paraminfo")(ok)`; both run; `backend.assertExhausted()`.
  - `it should "POST a non-write with the promise header and a write without it"`: run `ApiRequest("parse", post = true)` then `ApiRequest("purge", write = true)`: `backend.sent.map(_.method) shouldBe Vector("POST", "POST")`; `backend.sent(0).headers.get("promise-non-write-api-action") shouldBe Some("true")`; `backend.sent(1).headers.get("promise-non-write-api-action") shouldBe None`.
  - `it should "POST a query longer than 2000 bytes and send files as multipart"`: 60 long titles (Task 3): `sent.method shouldBe "POST"` and `sent.params("titles").split('|') should have size 60`. `ApiRequest("upload", Vector("filename" -> Single("Example.png")), files = Vector(FilePart("file", "Example.png", "image/png", bytes)))`: `sent.files shouldBe Vector(SentFile("file", "Example.png", "image/png", bytes.length))`; `sent.params("filename") shouldBe "Example.png"`.
  - `it should "wait for Retry-After on a 429 and then succeed"`: `qStep(Reply.status(429, "", Seq("Retry-After" -> "7")))`, `qStep(ok)`: `time.slept shouldBe Vector(7.seconds)`.
  - `it should "back off 5 s doubling to 120 s on a 429 without Retry-After, then give up"`: ten `qStep(Reply.status(429))`: `intercept[RetriesExhausted](pipeline.run(q))` has `(attempts, last) shouldBe (10, HttpError(429, None, ""))`; `time.slept shouldBe Seq(5, 10, 20, 40, 80, 120, 120, 120, 120).map(_.seconds)`; `backend.sent should have size 10`.
  - `it should "wait at least lagFloor on maxlag"`: `qStep(Reply.status(200, fx("/errors", "maxlag"), Seq("Retry-After" -> "2")))`, `qStep(ok)`: `time.slept shouldBe Vector(5.seconds)`.
  - `it should "retry a read after a 503, a transport failure and a body that is not JSON"`: three cases, the first reply being `Reply.status(503)`, `Reply.fail(new java.io.IOException("reset"))`, `Reply.json("<html>")`, then `ok`: each succeeds with `time.slept shouldBe Vector(5.seconds)`.
  - `it should "fail at once on any other API error"`: `qStep(Reply.fixture("/errors", "several"))`: `intercept[ApiError](pipeline.run(q)).code shouldBe "badvalue"`; `(backend.sent.size, time.slept) shouldBe (1, Vector.empty)`.
  - `it should "not resend a write after a read failure, but retry one the server refused"`: a write answered by `Reply.fail(new java.io.IOException("reset"))` throws an `SttpClientException` and `backend.sent should have size 1`. A write answered by `Reply.json("""{"errors":[{"code":"ratelimited","text":"slow","module":"main"}]}""")` then `ok` succeeds with `time.slept shouldBe Vector(5.seconds)`.
  - `it should "space writes by writeInterval and leave reads alone"`: write, read, write against three `ok` steps: `time.slept shouldBe Vector(10.seconds)`.
  - `it should "pass warnings to onWarning and return them"`: `qStep(Reply.fixture("/warnings", "unrecognizedvalues"))`: `seen.map(_.code) shouldBe List("unrecognizedvalues")`; `response.warnings shouldBe seen.toList`.
  - `it should "warn once about a missing contact on a Wikimedia host"`: `WikiConfig.forHost("test.wikipedia.org").copy(userAgent = UserAgent.Default, maxLag = None, onWarning = seen += _)`, two requests: `seen.map(_.code) shouldBe List("mediawiki4s-user-agent-contact")`. With `TestWiki.userAgent` on that host, and with `UserAgent.Default` on `example.org`: `seen shouldBe empty`.
  - `it should "run every request inside a permit of a limiter with maxConcurrent permits"`: a counting `ApiRuntime[Identity]` wrapper, private to this spec, records `unsafeLimiter` arguments and `withPermit` calls; with `config.copy(maxConcurrent = 3)` and two reads: `limiterPermits should contain(3)`; `permitsTaken shouldBe 2`.
  - `it should "fail inside Future, not when called, and retry there too"`: with `ScriptedBackend.future` and `VirtualTime[Future]`: `run(ApiRequest("edit", token = Some("csrf")))` returns a `Future` failed with `IllegalArgumentException`; a 429 then `ok` succeeds and `Await.result(time.slept, 5.seconds) shouldBe Vector(5.seconds)`.
- [x] **Step 2:** Run `sbt "core/testOnly *PipelineSpec"`. Expected: does not compile (`class Pipeline` missing).
- [x] **Step 3:** Implement `retryDelay` and `class Pipeline`.
- [x] **Step 4:** Run `sbt "core/test" scalafmtCheckAll`. Expected: PASS; the suite takes no real waits (under 5 s).
- [x] **Step 5:** Commit: `git add -A core && git commit -m "feat: pipeline execution with retry, maxlag, limiter and write pacing"`.

### Task 8: `Pager`

**Files:**
- Create: `MAIN/api/Pager.scala`
- Test: `TEST/api/PagerSpec.scala`

**Interfaces:**
- Produces, verbatim: `Batch[+A]`, `Pager[F, A]` (`step`, `all`, `take`, `foldLeft`, `map`).
- Produces, added:
  ```scala
  object Pager:
    private[mediawiki4s] def fromStep[F[_], A](monad: MonadError[F], runtime: ApiRuntime[F])(
        step: Option[Continuation] => F[Batch[A]]): Pager[F, A]
    extension [A](pager: Pager[Identity, A]) def iterator: Iterator[A]
  ```
- Rules: `step` runs the given function inside `monad.suspend`, and fails with `DecodeError` when the batch's `next` equals the continuation it was called with. `all`, `take` and `foldLeft` run on `runtime.loop`. `take(n)` returns the first `n` items held and makes no request for `n <= 0`. `iterator` requests a batch only when the previous one is used up.

- [x] **Step 1: Write the failing tests.** `pager(pages, perPage)` builds a `Pager[Identity, Int]` with `fromStep(IdentityMonad, ApiRuntime.identityRuntime)`: call *k* (0-based, read from the `continue` key) returns items `k*perPage until (k+1)*perPage` and `next = Some(Continuation(Map("continue" -> (k+1).toString)))` unless it is the last page; `calls` counts invocations.
  - `"all" should "collect every batch in order"`: `pager(3, 2).all shouldBe Vector(0, 1, 2, 3, 4, 5)`; `calls shouldBe 3`.
  - `it should "survive a continuation of 20000 responses on Identity"`: `pager(20000, 1).all should have size 20000`.
  - `"take" should "stop requesting once n items are held"`: `pager(10, 2).take(3) shouldBe Vector(0, 1, 2)`; `calls shouldBe 2`.
  - `it should "make no request for n = 0"`: `pager(10, 2).take(0) shouldBe empty`; `calls shouldBe 0`.
  - `"foldLeft" should "see every item"`: `pager(20000, 1).foldLeft(0L)(_ + _) shouldBe 199990000L`.
  - `"map" should "transform items and keep the continuation"`: `pager(3, 2).map(_ * 10).all shouldBe Vector(0, 10, 20, 30, 40, 50)`.
  - `"iterator" should "request batches lazily"`: `val it = pager(10, 2).iterator`; `calls shouldBe 0`; `it.take(3).toList shouldBe List(0, 1, 2)`; `calls shouldBe 2`.
  - `"step" should "fail with DecodeError when the continuation does not advance"`: a pager whose step always returns `Batch(Vector(1), Some(Continuation(Map("continue" -> "x"))), Nil)`: `.all` throws `DecodeError`.
  - `it should "not run the step function until asked"`: `fromStep(…)(_ => throw new IllegalArgumentException("x"))` does not throw; its `.all` throws `IllegalArgumentException`.
- [x] **Step 2:** Run `sbt "core/testOnly *PagerSpec"`. Expected: does not compile.
- [x] **Step 3:** Implement `Batch`, `Pager` and `object Pager`.
- [x] **Step 4:** Run `sbt "core/test" scalafmtCheckAll`. Expected: PASS, no `StackOverflowError`.
- [x] **Step 5:** Commit: `git add -A core && git commit -m "feat: Pager, the one continuation loop"`.

### Task 9: The closed `Wiki`

**Files:**
- Move: `MAIN/Wiki.scala` → `MAIN/LegacyWiki.scala` (class and companion renamed `LegacyWiki`; `Site` stays in it)
- Modify: every file that names the old class: the three `syntax.scala` files and every spec under `core|cats|zio|pekko/src/test` that builds one
- Create: `MAIN/Wiki.scala`
- Test: `TEST/WikiSpec.scala`

**Interfaces:**
- Consumes: `Pipeline` (Task 7), `Pager.fromStep` (Task 8).
- Produces, verbatim, without `query`, `site`, `pages`, `session`:
  ```scala
  final class Wiki[F[_]] /* private constructor */:
    def config: WikiConfig
    def request(request: ApiRequest): F[ApiResponse]
    def call[R](call: ApiCall[R]): F[R]
    def pager(request: ApiRequest): Pager[F, ApiResponse]
    def pager[A](call: PagedCall[A]): Pager[F, A]
  object Wiki:
    def apply(host: String): Wiki[Identity]                                   // DefaultSyncBackend
    def apply[F[_]: ApiRuntime](host: String, backend: Backend[F]): Wiki[F]
    def apply[F[_]: ApiRuntime](config: WikiConfig, backend: Backend[F]): Wiki[F]
  ```
- Rules: `call` and both `pager`s read `call.request` inside `F`; an exception thrown by `decode` or `decodeBatch` that is not a `WikiError` becomes `DecodeError`. A pager step sends `request.continued(c)`; its `Batch` carries the response's continuation and warnings; `pager(request)` yields one `ApiResponse` per step.

- [x] **Step 1:** Rename the old class to `LegacyWiki` everywhere it is used. Run `sbt test`. Expected: every existing test passes, unchanged in number.
- [x] **Step 2: Write the failing tests** (`backend = ScriptedBackend.sync(steps*)`, `wiki = Wiki(TestWiki.config, backend)`; `bad` = `PagedCall[Int](throw new IllegalArgumentException("no targets"))(_ => Vector.empty)`):
  - `"request" should "reach any module and return the raw response"`: script `Step.api("action" -> "query", "meta" -> "siteinfo")(Reply.json("""{"batchcomplete":true,"query":{"general":{"sitename":"Example"}}}"""))`: `wiki.request(ApiRequest("query", "meta" -> Single("siteinfo"))).body("query")("general")("sitename").str shouldBe "Example"`.
  - `"call" should "decode the response and wrap a decoder failure in DecodeError"`: two steps `Step.api("action" -> "query")(Reply.json("""{"batchcomplete":true}"""))`: `wiki.call(ApiCall(ApiRequest("query"))(_.batchComplete)) shouldBe true`; `wiki.call(ApiCall(ApiRequest("query"))(_.body("absent").str))` throws `DecodeError`.
  - `"pager(request)" should "feed every continue key back and yield one response per step"`: `Step.api("action" -> "query", "list" -> "categorymembers", "cmtitle" -> "Category:Example")(Reply.fixture("/categorymembers", "page1"))`, then the same parameters plus `"cmcontinue" -> "page|TOKEN123|456", "continue" -> "||"` replying `page2`: `wiki.pager(request).all.map(_.batchComplete) shouldBe Vector(false, true)`; `backend.assertExhausted()`.
  - `"pager(call)" should "not read the request until a step runs"`: `val p = wiki.pager(bad)` does not throw; `p.all` throws `IllegalArgumentException`; `backend.sent shouldBe empty`.
  - `it should "give a failed Future for the same call on a Future backend"`: `Wiki(TestWiki.config, ScriptedBackend.future()).pager(bad).all` is a `Future` failed with `IllegalArgumentException`.
  - `"Wiki(host, backend)" should "derive the endpoint from the host"`: `Wiki("example.org", ScriptedBackend.sync()).config.endpoint.toString shouldBe "https://example.org/w/api.php"`.
- [x] **Step 3:** Run `sbt "core/testOnly *WikiSpec"`. Expected: does not compile (`Wiki` not found).
- [x] **Step 4:** Implement `MAIN/Wiki.scala`.
- [x] **Step 5:** Run `sbt test scalafmtCheckAll`. Expected: all pass in all modules.
- [x] **Step 6:** Commit: `git add -A core cats zio pekko && git commit -m "feat: closed Wiki with request, call and pager; park the old one as LegacyWiki"`.

### Task 10: `CategoryMembers` binding

**Files:**
- Create: `MAIN/modules/CategoryMembers.scala`
- Test: `TEST/modules/CategoryMembersSpec.scala`, `TEST/modules/CategoryMembersIntegrationSpec.scala`
- Delete: `TEST/action/CategoryMembersSpec.scala`, `TEST/action/CategoryMembersIntegrationSpec.scala`; in `TEST/model/CategoryMembersSpec.scala` the three `CategoryMembersResponse` cases (the `CategoryMember` case stays)

**Interfaces:**
- Produces (package `ua.org.wikimedia.mediawiki4s.modules`):
  ```scala
  final class CategoryMembersParams /* private constructor */:
    def limit(n: Int): CategoryMembersParams             // cmlimit
    def limitMax: CategoryMembersParams                  // cmlimit=max
    def namespace(values: Int*): CategoryMembersParams   // cmnamespace
    def `type`(values: String*): CategoryMembersParams   // cmtype
    def toParams: Vector[(String, ParamValue)]
  object CategoryMembersParams:
    def apply(title: String): CategoryMembersParams      // cmtitle
    def byPageId(pageId: Long): CategoryMembersParams    // cmpageid
  /** Response tier: fixed (`model.CategoryMember`). */
  object CategoryMembers:
    def apply(params: CategoryMembersParams): PagedCall[CategoryMember]
    def apply(title: String): PagedCall[CategoryMember]  // CategoryMembersParams(title).limitMax
  ```
- The request is `ApiRequest("query", ("list" -> Single("categorymembers")) +: params.toParams)`; multi-valued parameters are `Multi`. An absent `query` or `categorymembers` decodes to no members.

- [x] **Step 1: Write the failing tests.** `first` = `Step.api("action" -> "query", "list" -> "categorymembers", "cmtitle" -> "Category:Test", "cmlimit" -> "max")`; `second` = `first` plus `"cmcontinue" -> "page|TOKEN123|456", "continue" -> "||"`; `members` = `wiki.pager(CategoryMembers("Category:Test"))`.
  - `"CategoryMembers" should "follow the whole continuation and keep member order"`: `first(page1)`, `second(page2)`: `members.all.map(_.title) shouldBe Vector("Article One", "Article Two", "Article Three", "Category:Subcategory")`; `.map(_.pageid) shouldBe Vector(1L, 2L, 3L, 4L)`; `backend.assertExhausted()`.
  - `it should "stop after the first response when two members are taken"`: `first(page1)` only: `members.take(2).map(_.title) shouldBe Vector("Article One", "Article Two")`.
  - `it should "decode a query without categorymembers as no members"`: `first(no_members)`: `members.all shouldBe empty`.
  - `it should "fail with ApiError on an API error response"`: `first(Reply.fixture("/errors", "invalidcategory"))`: `intercept[ApiError](members.all)` has `code shouldBe "invalidcategory"` and `info should include("not valid")`.
  - `"CategoryMembersParams" should "yield prefixed wire names"`: ``CategoryMembersParams("Category:Test").limit(10).namespace(0, 14).`type`("page", "subcat").toParams shouldBe Vector("cmtitle" -> Single("Category:Test"), "cmlimit" -> Single("10"), "cmnamespace" -> Multi(Seq("0", "14")), "cmtype" -> Multi(Seq("page", "subcat")))``; `CategoryMembersParams.byPageId(7L).toParams shouldBe Vector("cmpageid" -> Single("7"))`.

  The integration spec keeps the host and category of the deleted one, `taggedAs Integration`: `Wiki(host).pager(CategoryMembers(category)).all` has more than 1000 members, each with `pageid > 0` and a title.
- [x] **Step 2:** Run `sbt "core/testOnly ua.org.wikimedia.mediawiki4s.modules.CategoryMembersSpec"`. Expected: does not compile.
- [x] **Step 3:** Implement the binding; delete the old specs listed above.
- [x] **Step 4:** Run `sbt test scalafmtCheckAll`. Expected: PASS.
- [x] **Step 5:** Commit: `git add -A core && git commit -m "feat: CategoryMembers as a module binding"`.

### Task 11: `Revisions` binding

**Files:**
- Create: `MAIN/modules/Revisions.scala`
- Test: `TEST/modules/RevisionsSpec.scala`, `TEST/modules/RevisionsIntegrationSpec.scala`
- Delete: `TEST/action/RevisionsSpec.scala`, `TEST/action/RevisionsIntegrationSpec.scala`, `TEST/HttpClientSpec.scala`; in `TEST/model/RevisionsSpec.scala` the four `RevisionsResponse` cases, rewritten below (the `Revision` cases stay)

**Interfaces:**
- Produces:
  ```scala
  final class RevisionsParams /* private constructor */:
    def prop(values: String*): RevisionsParams     // rvprop
    def slots(values: String*): RevisionsParams    // rvslots
    def limit(n: Int): RevisionsParams             // rvlimit
    def toParams: Vector[(String, ParamValue)]
  object RevisionsParams:
    def apply(): RevisionsParams
  /** Response tier: fixed (`model.Page`, `model.Revision`). Replaced by a `PropModule` in Project 2. */
  object Revisions:
    val MetadataProps: Seq[String]                 // ids, timestamp, user, userid, comment
    def metadata: RevisionsParams                  // prop(MetadataProps*)
    def withContent: RevisionsParams               // prop(MetadataProps* :+ "content").slots("main")
    def byTitles(titles: Seq[String], params: RevisionsParams = metadata): PagedCall[Page]
    def byPageIds(pageIds: Seq[Long], params: RevisionsParams = metadata): PagedCall[Page]
    def historyByTitle(title: String, params: RevisionsParams = metadata): PagedCall[Revision]
    def historyByPageId(pageId: Long, params: RevisionsParams = metadata): PagedCall[Revision]
    def merge(fragments: Vector[Page]): Vector[Page]
  ```
- Rules:
  - `byTitles` / `byPageIds` emit one `Page` fragment per page per response. Their `request` throws `IllegalArgumentException` for an empty list and for more than 50 targets (so the failure is inside `F`), and drops `rvlimit` unless there is exactly one target.
  - `history*` is the single-target request whose items are that page's revisions, so `pager.take(n)` stops at `n` revisions.
  - `merge` joins fragments keyed by page id, else by title, in first-seen order, concatenating `revisions`.

- [x] **Step 1: Write the failing tests.** `base(pairs*)` = `Step.api` of `"action" -> "query", "prop" -> "revisions", "rvprop" -> "ids|timestamp|user|userid|comment"` plus `pairs`; `cont(token)` = the pairs `"rvcontinue" -> token, "continue" -> "||"`, and `cont` = `cont("20231027145510|1182154321")`; `page1With(token)` = the `page1` fixture text with its `rvcontinue` value replaced by `token` (a reply that repeats the continuation it was sent would trip the guard of Task 8); `all(call)` = `wiki.pager(call).all`.
  - `"byTitles" should "emit one fragment per response and merge to one page"`: `base("titles" -> "Main Page")(page1)`, the same plus `cont` replying `page2`: for `fragments = all(Revisions.byTitles(Seq("Main Page")))`: `fragments.map(_.title) shouldBe Vector("Main Page", "Main Page")`; `(fragments.head.pageid, fragments.head.ns) shouldBe (Some(15580374L), Some(0))`; `Revisions.merge(fragments)` has size 1 and `.head.revisions.map(_.revid) shouldBe List(1182154321L, 1182154000L)`.
  - `"byPageIds" should "send pageids and merge by page id"`: `base("pageids" -> "15580374")(page1)`, the same plus `cont` (`page2`): `Revisions.merge(all(Revisions.byPageIds(Seq(15580374L)))).head.revisions should have size 2`.
  - `"withContent" should "ask for content with rvslots=main"`: `Step.api("action" -> "query", "prop" -> "revisions", "rvprop" -> "ids|timestamp|user|userid|comment|content", "rvslots" -> "main", "titles" -> "A")(page2)`: every revision of `all(Revisions.byTitles(Seq("A"), Revisions.withContent))` has `content.isDefined`.
  - `"metadata" should "send no rvslots and read no content"`: `base("titles" -> "A")(page2_no_content)`: every revision has `content.isEmpty`.
  - `"byTitles" should "send rvlimit for a single title and omit it for several"`: `base("titles" -> "A", "rvlimit" -> "7")(page2_no_content)` for `byTitles(Seq("A"), Revisions.metadata.limit(7))`; `base("titles" -> "A|B")(page2_no_content)` for `byTitles(Seq("A", "B"), Revisions.metadata.limit(7))`; `backend.assertExhausted()`.
  - `"historyByTitle" should "stop after one request when limit 1 is reached"`: `base("titles" -> "Main Page", "rvlimit" -> "1")(page1)` only: `wiki.pager(Revisions.historyByTitle("Main Page", Revisions.metadata.limit(1))).take(1).map(_.revid) shouldBe Vector(1182154321L)`; `backend.sent should have size 1`.
  - `"historyByPageId" should "follow the continuation only until 3 revisions are held"`: every reply continues, so only the limit can end it: `base("pageids" -> "15580374", "rvlimit" -> "3")(page1)`, the same plus `cont` (`page1With("T2")`), the same plus `cont("T2")` (`page1With("T3")`): `wiki.pager(Revisions.historyByPageId(15580374L, Revisions.metadata.limit(3))).take(3) should have size 3`; `backend.assertExhausted()`.
  - `"byTitles" should "follow the continuation to the end for several titles"`: `base("titles" -> "Main Page|Other Page")(page1)`, the same plus `cont` (`page2`): the merged head has 2 revisions.
  - `it should "keep response order and report missing and invalid pages"`: `base("titles" -> "Main_Page|NoSuchPageXyz123|Bad<Title")(missing)`: `pages.map(_.title) shouldBe Vector("Main Page", "NoSuchPageXyz123", "Bad<Title")`; `pages.map(_.missing) shouldBe Vector(false, true, false)`; `pages.map(_.invalid) shouldBe Vector(false, false, true)`; `pages(1) shouldBe Page(title = "NoSuchPageXyz123", ns = Some(0), missing = true)`; `pages(2).pageid shouldBe None`; the hidden revision has `(user, comment) shouldBe ("", "")`.
  - `"byPageIds" should "return missing page ids without titles and keep them apart"`: `base("pageids" -> "999999999")(missing_pageid)`: `all(…) shouldBe Vector(Page(pageid = Some(999999999L), missing = true))`. `base("pageids" -> "999999998|999999999")(missing_pageids)`: `Revisions.merge(all(…)).map(_.pageid) shouldBe Vector(Some(999999998L), Some(999999999L))`.
  - `"byTitles" should "decode a response without query as no pages"`: `base("titles" -> "A")(no_query)`: `all(…) shouldBe empty`.
  - `it should "fail inside the pager for no target and for more than 50, sending nothing"`: `wiki.pager(Revisions.byTitles(Nil))` does not throw; its `.all`, and `.all` for `byTitles((1 to 51).map(_.toString))` and `byPageIds(1L to 51L)`, throw `IllegalArgumentException`; `backend.sent shouldBe empty`.
  - `it should "fail with ApiError(invalidparammix)"`: `base("titles" -> "A|B")(Reply.fixture("/errors", "invalidparammix"))`: `code shouldBe "invalidparammix"`; `info should include("rvlimit")`.

  The integration spec keeps the three live cases of the deleted one on the same host and title: `historyByTitle(title, metadata.limit(500))` is not empty; `historyByTitle(title, withContent.limit(1))` taken 1 has content; `byTitles(Seq(title, "Main Page"), withContent)` merged has 2 pages with content.
- [x] **Step 2:** Run `sbt "core/testOnly ua.org.wikimedia.mediawiki4s.modules.RevisionsSpec"`. Expected: does not compile.
- [x] **Step 3:** Implement the binding; delete the old specs listed above.
- [x] **Step 4:** Run `sbt test scalafmtCheckAll`. Expected: PASS.
- [x] **Step 5:** Commit: `git add -A core && git commit -m "feat: Revisions as a module binding with whole-continue continuation"`.

### Task 12: `ImageInfo` binding

**Files:**
- Create: `MAIN/modules/ImageInfo.scala`
- Test: `TEST/modules/ImageInfoSpec.scala`
- Delete: `TEST/action/ImageInfoSpec.scala`

**Interfaces:**
- Consumes: `model.imageinfo.Props`, `ImageInfoPage` (unchanged).
- Produces:
  ```scala
  final class ImageInfoParams /* private constructor */:
    def prop(values: String*): ImageInfoParams     // iiprop
    def limit(n: Int): ImageInfoParams             // iilimit
    def toParams: Vector[(String, ParamValue)]
  object ImageInfoParams:
    def apply(): ImageInfoParams
  /** Response tier: selected, by the existing `Props` (replaced by `Fields` in Project 2). */
  object ImageInfo:
    def apply[I <: AnyNamedTuple](titles: Seq[String], props: Props[I], limit: Int = 1): PagedCall[ImageInfoPage[I]]
    def merge[I <: AnyNamedTuple](fragments: Vector[ImageInfoPage[I]]): Vector[ImageInfoPage[I]]
  ```
- Rules: `iiprop` is the props' parts sorted; `iilimit` is always sent; 1 to 50 titles, checked when `request` is read; a page is `missing` only when it is `missing` and not `known`; `merge` joins by title in first-seen order, concatenating `infos`.

- [x] **Step 1: Write the failing tests.** `ii(titles, pairs*)` = `Step.api` of `"action" -> "query", "prop" -> "imageinfo", "titles" -> titles` plus `pairs`; `cont` = `"iicontinue" -> "A.jpg|20240101000000", "continue" -> "||"`.
  - `"ImageInfo" should "give results per file, merge across iicontinue and mark missing files"`: `ii("File:A.jpg|File:Missing.jpg", "iiprop" -> "timestamp", "iilimit" -> "3")(multi_page1)`, the same plus `cont` (`multi_page2`): for `result = ImageInfo.merge(wiki.pager(ImageInfo(Seq("File:A.jpg", "File:Missing.jpg"), Props.timestamp, limit = 3)).all)`: `result.map(_.title) shouldBe Vector("File:A.jpg", "File:Missing.jpg")`; `result(0).infos.map(_.timestamp) shouldBe List("2024-03-01T00:00:00Z", "2024-02-01T00:00:00Z", "2024-01-01T00:00:00Z")`; `(result(0).missing, result(1).missing, result(1).infos) shouldBe (false, true, Nil)`; `backend.assertExhausted()`.
  - `it should "place a file first seen in a later response after earlier files"`: three titles, second reply `late_page2`: merged titles are `Vector("File:A.jpg", "File:Missing.jpg", "File:B.jpg")` with `infos` sizes `Vector(3, 0, 1)`.
  - `it should "not mark a file from a shared repository as missing"`: `ii("File:Shared.jpg", "iiprop" -> "user", "iilimit" -> "1")(shared)`: `head.missing shouldBe false`; `head.infos.map(_.user) shouldBe List("ExampleUploader")`.
  - `it should "send sorted iiprop and iilimit=1 by default"`: `ii("File:Albert_Einstein_Head.jpg", "iiprop" -> "sha1|url", "iilimit" -> "1")(basic)` for `Props.url ++ Props.sha1`; `backend.assertExhausted()`.
  - `it should "fail inside the pager for no title and for more than 50"`: `.all` of `ImageInfo(Nil, Props.timestamp)` and of `ImageInfo((1 to 51).map(i => s"File:$i.jpg"), Props.timestamp)` throws `IllegalArgumentException`; `backend.sent shouldBe empty`.
  - Carried over with their assertions unchanged, each against `basic` through `wiki.pager(ImageInfo(…)).all.head.infos.head`: `"expose requested fields via named tuple"`, `"support combined props with numeric types"`, `"parse metadata list"`, `"parse numeric and nested metadata values"`, `"parse extmetadata hidden flag"`, and `"Props.++" should "reject duplicate props"`.
- [x] **Step 2:** Run `sbt "core/testOnly ua.org.wikimedia.mediawiki4s.modules.ImageInfoSpec"`. Expected: does not compile.
- [x] **Step 3:** Implement the binding; delete `TEST/action/ImageInfoSpec.scala`.
- [x] **Step 4:** Run `sbt test scalafmtCheckAll`. Expected: PASS (11 cases in the new spec).
- [x] **Step 5:** Commit: `git add -A core && git commit -m "feat: ImageInfo as a module binding"`.

### Task 13: Complete `ParamInfo` model and binding

**Files:**
- Modify: `MAIN/model/ParamInfo.scala`
- Create: `MAIN/modules/ParamInfo.scala`
- Test: `TEST/model/ParamInfoSpec.scala` (extend), `TEST/modules/ParamInfoSpec.scala`, `TEST/modules/ParamInfoIntegrationSpec.scala`
- Delete: `TEST/action/ParamInfoActionSpec.scala`, `TEST/action/ParamInfoIntegrationSpec.scala`

**Interfaces:**
- Produces (model; every key absent from a response takes the default shown):
  ```scala
  case class ParamInfo(helpformat: String, modules: List[ModuleInfo])
  case class ModuleInfo(
      name: String, classname: String, path: String, prefix: String,
      group: Option[String] = None,
      source: Option[String] = None, sourcename: Option[String] = None,
      licensetag: Option[String] = None, licenselink: Option[String] = None,
      readrights: Boolean = false, writerights: Boolean = false, mustbeposted: Boolean = false,
      generator: Boolean = false, deprecated: Boolean = false, internal: Boolean = false,
      dynamicparameters: Boolean = false,          // true for any value other than false
      helpurls: List[String] = Nil,
      parameters: List[ParameterInfo] = Nil,
      templatedparameters: List[ParameterInfo] = Nil)
  case class ParameterInfo(
      index: Int, name: String, `type`: ParameterType,
      required: Boolean = false, multi: Boolean = false,
      default: Option[String] = None,              // read as text whatever its JSON type
      deprecated: Boolean = false, sensitive: Boolean = false,
      lowlimit: Option[Int] = None, highlimit: Option[Int] = None, limit: Option[Int] = None,
      allowsduplicates: Boolean = false, allspecifier: Option[String] = None,
      min: Option[Long] = None, max: Option[Long] = None, highmax: Option[Long] = None,
      maxbytes: Option[Int] = None, maxchars: Option[Int] = None,
      deprecatedvalues: List[String] = Nil, internalvalues: List[String] = Nil,
      subtypes: List[String] = Nil, mustExist: Boolean = false,
      tokentype: Option[String] = None,
      submodules: Map[String, String] = Map.empty, submoduleparamprefix: Option[String] = None,
      templatevars: Map[String, String] = Map.empty)
  enum ParameterType:
    case Named(name: String)            // "string", "integer", "limit", "namespace", …
    case OneOf(options: List[String])   // non-string elements stay rendered as JSON text
    def values: List[String]            // List(name), or options
  ```
  Help-text keys (`description`, `examples`, `info`, `deprecationhelp`) are not modelled; the raw tier has them. The top-level reader of `{"paraminfo": …}` stays.
- Produces (binding):
  ```scala
  final class ParamInfoParams /* private constructor */:
    def helpformat(value: String): ParamInfoParams
    def toParams: Vector[(String, ParamValue)]
  object ParamInfoParams:
    def apply(modules: String*): ParamInfoParams     // module paths: "main", "query+categorymembers"
  /** Response tier: fixed (`model.ParamInfo`). */
  object ParamInfo:
    def apply(params: ParamInfoParams): ApiCall[model.ParamInfo]
    def apply(modules: String*): ApiCall[model.ParamInfo]   // helpformat("none")
  ```
- A file that needs both imports the binding and refers to the model as `model.ParamInfo`.

- [x] **Step 1: Write the failing tests.** `TEST/model/ParamInfoSpec.scala` keeps its six cases and adds (`params(fixture)` = the first module's parameters keyed by name):
  - `it should "read module-level keys"`: for `cm` = the `categorymembers` module: `(cm.group, cm.generator, cm.readrights, cm.mustbeposted) shouldBe (Some("list"), true, true, false)`; `(cm.source, cm.templatedparameters) shouldBe (Some("MediaWiki"), Nil)`; the `main` module has `group shouldBe None`.
  - `it should "read limits, defaults, deprecation and the all specifier"`: for `ps = params("categorymembers")`: `(ps("limit").min, ps("limit").max, ps("limit").highmax, ps("limit").default) shouldBe (Some(1L), Some(500L), Some(5000L), Some("10"))`; ``ps("limit").`type` shouldBe ParameterType.Named("limit")``; `ps("namespace").allspecifier shouldBe Some("*")`; `ps("startsortkey").deprecated shouldBe true`; ``ps("prop").`type` shouldBe ParameterType.OneOf(List("ids", "sortkey", "sortkeyprefix", "timestamp", "title", "type"))``.
  - `it should "read submodules, internal and deprecated values, and sensitivity"`: for `q = params("query")`: `q("prop").submodules("revisions") shouldBe "query+revisions"`; `q("generator").submoduleparamprefix shouldBe Some("g")`; `q("prop").internalvalues` and `q("list").deprecatedvalues` are not empty. For `m = params("main")`: `m("centralauthtoken").sensitive shouldBe true`; `m("assertuser").subtypes shouldBe List("name", "temp")`.
  - `it should "read token type, mustbeposted and templated parameters"`: from the inline JSON below: `(edit.mustbeposted, edit.writerights, edit.dynamicparameters, edit.source) shouldBe (true, true, true, None)`; `edit.parameters.head.tokentype shouldBe Some("csrf")`; `edit.templatedparameters.head.templatevars shouldBe Map("slot" -> "slots")`.
    ```json
    {"paraminfo":{"helpformat":"none","modules":[{"name":"edit","classname":"X","path":"edit","prefix":"","group":"action","writerights":true,"mustbeposted":true,"dynamicparameters":true,"helpurls":[],"parameters":[{"index":1,"name":"token","type":"string","required":true,"sensitive":true,"multi":false,"tokentype":"csrf"}],"templatedparameters":[{"index":2,"name":"contentformat-{slot}","templatevars":{"slot":"slots"},"type":["text/x-wiki"],"required":false,"multi":false}]}]}}
    ```

  `TEST/modules/ParamInfoSpec.scala`:
  - `"ParamInfo" should "fetch one module by path with helpformat=none"`: for each `(path, fixture, param)` of `("main", "main", "action")`, `("paraminfo", "paraminfo", "modules")`, `("query", "query", "list")`, `("query+categorymembers", "categorymembers", "title")`, script `Step.api("action" -> "paraminfo", "modules" -> path, "helpformat" -> "none")(Reply.fixture("/paraminfo", fixture))`: `result = wiki.call(ParamInfo(path))` has `helpformat shouldBe "none"`, one module, and `modules.head.parameters.map(_.name) should contain(param)`.
  - `it should "send several module paths as one multi-value"`: `ParamInfoParams("main", "query+revisions").toParams shouldBe Vector("modules" -> Multi(Seq("main", "query+revisions")))`.
  - `it should "percent-encode the plus of a submodule path"`: after the `query+categorymembers` call, `backend.sent.head.uri should include("modules=query%2Bcategorymembers")`.

  The integration spec keeps the four live cases on the same host: `Wiki(host).call(ParamInfo(path)).modules.head` has the expected `name`, parameters, and `source shouldBe Some("MediaWiki")`.
- [x] **Step 2:** Run `sbt "core/testOnly *ParamInfoSpec"`. Expected: does not compile.
- [x] **Step 3:** Complete the model (tolerant readers for `default` and `dynamicparameters`) and add the binding; delete the two old specs.
- [x] **Step 4:** Run `sbt test scalafmtCheckAll`. Expected: PASS.
- [x] **Step 5:** Commit: `git add -A core && git commit -m "feat: complete ParamInfo model and ParamInfo binding"`.

### Task 14: Paraminfo oracle

**Files:**
- Create: `KIT/ParamInfoOracle.scala`
- Create (recorded): `RES/paraminfo/json.json`, `RES/paraminfo/revisions.json`, `RES/paraminfo/imageinfo.json`
- Test: `TEST/modules/BindingsOracleSpec.scala`

**Interfaces:**
- Consumes: the four bindings, `Pipeline.fixedParams`, the complete model.
- Produces:
  ```scala
  object ParamInfoOracle:
    /** Empty when every parameter and enum value exists in `modules`; else one line per violation. */
    def violations(action: String, params: Vector[(String, ParamValue)], modules: Seq[ModuleInfo]): Vector[String]
  ```
- Rules: `action` must be a value of the `action` parameter of the module named `main`, when one is given. Each parameter name must equal `prefix + name` of a parameter of one of `modules`. For a `ParameterType.OneOf`, every value sent must be one of its options. `Multi` needs `multi`, with at most `lowlimit` values; `Flag` needs type `boolean`.

- [x] **Step 1: Record the fixtures.** This step needs the network once; `MEDIAWIKI4S_USER_AGENT` holds the operator's agent.

```bash
for m in json query+revisions query+imageinfo; do
  curl -sS --get -A "${MEDIAWIKI4S_USER_AGENT:?set an operator User-Agent}" https://test.wikipedia.org/w/api.php \
    --data-urlencode action=paraminfo --data-urlencode "modules=$m" --data-urlencode helpformat=none \
    --data-urlencode format=json --data-urlencode formatversion=2 \
    | python3 -m json.tool --indent 2 > "core/src/test/resources/paraminfo/${m#query+}.json"
done
```

Sanitise: read each file; a paraminfo response names no account, so the only expected host is the wiki's own in `licenselink`. Replace anything else that names a person or account.

- [x] **Step 2: Write the failing tests.** `modules(names*)` reads the named fixtures from `/paraminfo` and returns their `ModuleInfo`s; `check(request, names*)` = `ParamInfoOracle.violations(request.action, request.params ++ Pipeline.fixedParams(request, WikiConfig.forHost("example.org")), modules(("main" +: "json" +: names)*))`; `all18` = the eighteen members of `Props` joined with `++`; `c(key)` = `Continuation(Map(key -> "x", "continue" -> "||"))`.
  - `"every binding" should "send only parameters and enum values that paraminfo lists"`: `check(…) shouldBe empty` for each of:
    - ``CategoryMembers(CategoryMembersParams("Category:Example").limit(10).namespace(0, 14).`type`("page", "subcat", "file")).request``, `CategoryMembers("Category:Example").request.continued(c("cmcontinue"))` and `CategoryMembers(CategoryMembersParams.byPageId(1L)).request`, with `"query", "categorymembers"`;
    - `Revisions.byTitles(Seq("A"), Revisions.withContent.limit(5)).request.continued(c("rvcontinue"))`, `Revisions.byPageIds(Seq(1L, 2L)).request` and `Revisions.historyByPageId(1L).request`, with `"query", "revisions"`;
    - `ImageInfo(Seq("File:Example.jpg"), all18, limit = 3).request.continued(c("iicontinue"))`, with `"query", "imageinfo"`;
    - `ParamInfo("query+revisions").request`, with `"paraminfo"`.
  - `"the oracle" should "report an unknown parameter, an unknown enum value and an unknown action"`: with `ms = modules("main", "query", "revisions")`, each of these has size 1: `violations("query", Vector("rvbogus" -> Single("x")), ms)`; `violations("query", Vector("rvprop" -> Multi(Seq("ids", "nonsense"))), ms)`; `violations("nosuchaction", Vector.empty, ms)`; `violations("query", Vector("errorformat" -> Single("plain")), ms)`.
- [x] **Step 3:** Run `sbt "core/testOnly *BindingsOracleSpec"`. Expected: does not compile (`ParamInfoOracle` missing).
- [x] **Step 4:** Implement `ParamInfoOracle`. If the first test reports a violation, the binding is wrong, not the fixture: fix the binding.
- [x] **Step 5:** Run `sbt test testkit/compile scalafmtCheckAll`. Expected: PASS.
- [x] **Step 6:** Commit: `git add -A core testkit && git commit -m "test: check every binding against recorded paraminfo"`.

### Task 15: Effect runtimes and stream adapters (`cats`, `zio`, `pekko`)

**Files:**
- Rewrite: `cats/src/main/scala/ua/org/wikimedia/mediawiki4s/cats/syntax.scala`, `zio/src/main/scala/ua/org/wikimedia/mediawiki4s/zio/syntax.scala`, `pekko/src/main/scala/ua/org/wikimedia/mediawiki4s/pekko/syntax.scala`
- Modify: `cats/src/test/…/CatsEffectTestHelpers.scala`, `zio/src/test/…/ZioEffectTestHelpers.scala`, `pekko/src/test/…/PekkoTestHelpers.scala` (each exposes its sttp monad: `CatsMonadAsyncError[IO]`, `RIOMonadAsyncError[Any]`, `FutureMonad`, and a `run`)
- Test: `cats/src/test/scala/ua/org/wikimedia/mediawiki4s/cats/{CatsRuntimeSpec,CatsSyntaxSpec,CatsIntegrationSpec}.scala`, `zio/src/test/scala/ua/org/wikimedia/mediawiki4s/zio/{ZioRuntimeSpec,ZioSyntaxSpec}.scala`, `pekko/src/test/scala/ua/org/wikimedia/mediawiki4s/pekko/PekkoSyntaxSpec.scala`
- Delete: every spec under `cats/src/test/…/action/`, `zio/src/test/…/action/`, `pekko/src/test/…/action/`

**Interfaces:**
- Consumes: `Pager.step`, `ApiRuntime`, `ApiRuntimeBehaviours`, the test kit.
- Produces:
  ```scala
  // ua.org.wikimedia.mediawiki4s.cats.syntax        import …cats.syntax.{*, given}
  given catsApiRuntime[F[_]](using cats.effect.Async[F]): ApiRuntime[F]
  extension [F[_], A](pager: Pager[F, A]) def stream(using cats.Functor[F]): fs2.Stream[F, A]
  // ua.org.wikimedia.mediawiki4s.zio.syntax         import …zio.syntax.{*, given}
  given zioApiRuntime: ApiRuntime[zio.Task]
  extension [A](pager: Pager[zio.Task, A]) def zstream: zio.stream.ZStream[Any, Throwable, A]
  // ua.org.wikimedia.mediawiki4s.pekko.syntax       import …pekko.syntax.*   (runtime: core's futureRuntime)
  extension [A](pager: Pager[Future, A]) def source: Source[A, NotUsed]
  ```
- Library calls (looked up in `target/dep-sources/`):
  - cats: `Temporal.sleep`, `Clock.monotonic`, `Ref.unsafe[F, A]`, `Semaphore.in[SyncIO, F](permits).unsafeRunSync()` with `permit.surround(F.defer(fa))`, `tailRecM` for `loop`; the stream is `Stream.unfoldChunkLoopEval[F, Option[Continuation], A](None)(c => step(c).map(b => (Chunk.from(b.items), b.next.map(Some(_)))))`.
  - zio: `ZIO.sleep`, `Clock.nanoTime`, `Ref.unsafe.make`, `Semaphore.unsafe.make` (both under `Unsafe.unsafe`), `withPermit(ZIO.suspend(fa))`; the stream is `ZStream.paginateChunkZIO(Option.empty[Continuation])(…)` with the same step mapping.
  - pekko: `Source.unfoldAsync[Option[Option[Continuation]], Vector[A]](Some(None))(…).mapConcat(identity)`; the `Future` is mapped on `ExecutionContext.parasitic`, so `source` takes no implicit parameter.
- No file under `cats`, `zio` or `pekko` names a module, an action or a continuation key.

- [x] **Step 1: Write the failing tests.** `CatsRuntimeSpec extends ApiRuntimeBehaviours[IO]` and `ZioRuntimeSpec extends ApiRuntimeBehaviours[Task]` inherit the four cases of Task 5 and each add `"unsafeLimiter" should "never run more than its permits at once"` (8 tasks in parallel through a 2-permit limiter; `maxInFlight shouldBe 2`). The three syntax specs hold the same five cases, with `adapt(pager)` = `.stream.compile.toList.unsafeRunSync()` / `runZStream(pager.zstream)` / `runSource(pager.source)`, `backend = ScriptedBackend(monad)(steps*)`, `wiki = Wiki(TestWiki.config, backend)`, and `first`, `second` the two steps of Task 10:
  - `"the adapter" should "emit every item across the continuation in order"`: `first(page1)`, `second(page2)`: `adapt(wiki.pager(CategoryMembers("Category:Test"))).map(_.title) shouldBe List("Article One", "Article Two", "Article Three", "Category:Subcategory")`.
  - `it should "not request a page that is not consumed"`: `first(page1)` only, the adapter's own `take(2)`: titles are `List("Article One", "Article Two")`; `backend.sent should have size 1`.
  - `it should "fail the stream, not its construction, when the request cannot be built"`: building the stream of `wiki.pager(Revisions.byTitles(Nil))` does not throw; running it fails with `IllegalArgumentException`.
  - `it should "surface an API error as the stream's failure"`: `first(Reply.fixture("/errors", "invalidcategory"))`: the failure is an `ApiError` with `code shouldBe "invalidcategory"`.
  - `"Wiki" should "retry inside the effect with the module's runtime"`: `time = VirtualTime[F]` over the module's runtime, `Wiki(TestWiki.config, backend)(using time)`, script `Step.api("action" -> "query")(Reply.status(429))` then `Step.api("action" -> "query")(Reply.json("{}"))`: `run(wiki.request(ApiRequest("query"))).body shouldBe ujson.Obj()`; `run(time.slept) shouldBe Vector(5.seconds)`.

  `CatsIntegrationSpec` keeps the two live cases of the deleted cats integration specs, `taggedAs Integration`, on the same hosts: `wiki.pager(CategoryMembers(category)).stream.take(1000)` has 1000 members; `wiki.pager(Revisions.byTitles(Seq(title), Revisions.metadata.limit(2))).stream.take(1)` is one page with that title and revisions.
- [x] **Step 2:** Run `sbt cats/test zio/test pekko/test`. Expected: the new specs do not compile.
- [x] **Step 3:** Rewrite `cats/…/syntax.scala` and its helper; delete `cats/src/test/…/action/`.
- [x] **Step 4:** Rewrite `zio/…/syntax.scala` and its helper; delete `zio/src/test/…/action/`.
- [x] **Step 5:** Rewrite `pekko/…/syntax.scala` and its helper; delete `pekko/src/test/…/action/`.
- [x] **Step 6:** Run `sbt test scalafmtCheckAll`, then `grep -rnE "categorymembers|revisions|rvcontinue|cmcontinue|LegacyWiki" cats/src/main zio/src/main pekko/src/main`. Expected: all pass (cats 10, zio 10, pekko 5 offline cases); the grep prints nothing.
- [x] **Step 7:** Commit: `git add -A cats zio pekko && git commit -m "feat: one generic stream adapter per effect library, runtimes for cats-effect and ZIO"`.

Where the deleted stream cases went: "emit all members", "in order across page boundaries" and "respect the take limit" are cases 1 and 2; "stream pages and handle continuation", "omit / include content" and "one fragment per response" are pinned on `Pager` in Task 11; the three "empty target" cases are case 3 and Task 9; "fail the IO with ApiError" is case 4.

### Task 16: Remove the old layer

**Files:**
- Delete: `MAIN/LegacyWiki.scala`, `MAIN/HttpClient.scala`, `MAIN/action/` (all six files), `MAIN/model/CategoryMembersResponse.scala`, `MAIN/model/RevisionsResponse.scala`, `TEST/HttpClientUserAgentSpec.scala`
- Modify: `TEST/WikiConfigSpec.scala` (drop the `HttpClient.DefaultUserAgent` line)

- [x] **Step 1:** Delete the files. `HttpClientUserAgentSpec`'s cases are already pinned: the default's shape and the environment override in Task 2, the header sent in Task 7.
- [x] **Step 2:** Run `git grep -nE "LegacyWiki|HttpClient\b|PagesByTitle|extends Site|CategoryMembersResponse|RevisionsResponse|action\.Modules" -- "*.scala"`. Expected: no output.
- [x] **Step 3:** Run `sbt clean test scalafmtCheckAll`. Expected: all pass; `core` compiles with no warning.
- [x] **Step 4:** Commit: `git add -A core && git commit -m "refactor: remove HttpClient, Site, the module traits and PagesByTitle"`.

### Task 17: `CLAUDE.md`

**Files:**
- Modify: `CLAUDE.md` (`GEMINI.md` and `QWEN.md` are symlinks and follow it)

- [x] **Step 1:** Rewrite these sections, keeping "Build & Development Commands" and "Looking Up Library Sources":
  - **Privacy rules:** `HttpClient.DefaultUserAgent` becomes `UserAgent.Default`; nothing else changes.
  - **Modules:** add `testkit` (published; `ScriptedBackend`, `VirtualTime`, `TestWiki`, `ParamInfoOracle`; compiled into `core`'s tests from `testkit/src/main/scala`). The stream modules add `pager.stream`, `pager.zstream`, `pager.source`, with the `{*, given}` import for cats and zio.
  - **Layering:** the pipeline (`api/Pipeline.scala`: fixed parameters, GET/POST/multipart, errors and warnings, retry, `maxlag`, limiter, write pacing), `ApiRuntime`, `Pager`, the closed `Wiki` (`config`, `request`, `call`, `pager`), bindings under `modules/`, models under `model/`.
  - **Adding a New API Action:** a `{Module}Params` class and a response object in `modules/{Module}.scala`; fixtures under `core/src/test/resources/{module}/`; a spec scripted with `ScriptedBackend` and `Step.api`; a recorded paraminfo fixture and a line in `BindingsOracleSpec`. No change to `Wiki`, no stream code.
  - **Testing:** offline specs script the exact parameter map of each request; `TestWiki.config` sends no `maxlag`.
  - **Known gaps:** drop the retry and stack-safety lines. Keep "`ImageInfoPage` has no flag for invalid titles". Add: no session, tokens or cookies (Project 3); `dryRun` is not acted on; `Revision` and imageinfo `Props` use `""` and `0` for absent data until Project 2; no batching beyond 50 targets.
- [x] **Step 2:** Run `grep -n "HttpClient\|PagesByTitle\|categoryMembersStream\|revisionsStreamBy" CLAUDE.md`. Expected: no output.
- [x] **Step 3:** Commit: `git add CLAUDE.md && git commit -m "docs: describe the request core, bindings and test kit"`.

### Task 18: Full verification

- [x] **Step 1:** Run `sbt clean compile test scalafmtCheckAll`. Expected: every suite in `core`, `cats`, `zio`, `pekko` passes offline; `testkit` compiles; no formatting error.
- [x] **Step 2:** Run `MEDIAWIKI4S_INTEGRATION=1 sbt test` with `MEDIAWIKI4S_USER_AGENT` set to an operator agent. Expected: the `Integration` cases pass.
- [x] **Step 3:** Run `git status --short build.sbt core testkit cats zio pekko CLAUDE.md`. Expected: empty, or formatting fixes from Step 1. Stage those paths with `git add -A build.sbt core testkit cats zio pekko CLAUDE.md` and run `python3 scripts/check-private-strings.py --staged`. Expected: no hit. A hit is fixed in the file, never bypassed and never quoted.
- [x] **Step 4:** Run `python3 scripts/check-private-strings.py --range origin/main..HEAD`. Expected: no file or message hit from this plan's commits.
- [x] **Step 5:** Commit what Step 3 staged, if anything: `git commit -m "chore: request core verification fixes"`.
