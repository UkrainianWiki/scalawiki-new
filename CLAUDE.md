# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Privacy rules

- **No personal data or local paths in the repository:** files, commit messages and identities carry no names of people, account names, personal email addresses, home folders or local paths of a checkout or worktree. Write repository-relative paths and `{placeholder}` names. This covers docs, plans and specs too.
- **Neutral test data:** fixtures and examples use made-up accounts (`ExampleUser`, `ExampleBot`, `example.org`) with synthetic ids and dates; a response recorded from a live wiki gets its account names and ids replaced.
- **No contact in code:** the HTTP User-Agent names only the project page (`UserAgent.Default`); an operator's contact comes from `MEDIAWIKI4S_USER_AGENT`. Credentials, if ever needed, come from the environment, never from code, config or tests.
- **Enforced:** the hooks (`git config core.hooksPath .githooks`) and CI's `private-strings` job run `scripts/check-private-strings.py` against a list kept outside the repository. A hit is fixed, never bypassed (no `--no-verify`), and its matched text is never printed or quoted. The list doesn't cover every name, so review for others too ([CONTRIBUTING.md](CONTRIBUTING.md#private-strings)).

## Build & Development Commands

```bash
sbt compile          # Compile all modules
sbt test             # Run all tests (offline; live-API tests are skipped)
sbt "core/testOnly ua.org.wikimedia.mediawiki4s.modules.ParamInfoSpec"  # Run a single test class
sbt clean            # Clean build artifacts
MEDIAWIKI4S_INTEGRATION=1 sbt test   # Also run the live-API tests (tagged Integration)
```

Code formatting uses Scalafmt 3.11.5 (max column 100, `scala3` dialect):
```bash
sbt scalafmtAll scalafmtSbt            # Format all sources and the build files
sbt scalafmtCheckAll scalafmtSbtCheck  # Check formatting (must pass; CI's build job runs it)
```

## Architecture

**mediawiki4s** is a Scala 3 (3.9.0, the long-term-support line) library for interacting with the MediaWiki API, using sttp4 for HTTP and upickle for JSON.

### Modules

- `core`: `Wiki`, `WikiConfig`, the request pipeline, the query engine, the module bindings and the models. Effect-polymorphic in `F[_]` via the sttp `Backend[F]` and an `ApiRuntime[F]`. Depends only on sttp client4 and upickle.
- `testkit`: published test support, depending only on `core`: `ScriptedBackend`, `VirtualTime`, `TestWiki`, `ParamInfoOracle` and `Fixtures`. `core`'s own tests compile its source directory (`testkit/src/main/scala`) directly, because sbt rejects `core(test) -> testkit -> core` as a cycle; `cats`, `zio` and `pekko` get the kit through `core % "test->test"`.
- `cats`: `import ua.org.wikimedia.mediawiki4s.cats.syntax.{*, given}` brings in the `ApiRuntime` for any `cats.effect.Async` and `pager.stream`, an fs2 `Stream`; the stream method needs only `cats.Functor[F]`.
- `zio`: the same for `Task` (`ua.org.wikimedia.mediawiki4s.zio.syntax.{*, given}`) with `pager.zstream`.
- `pekko`: `ua.org.wikimedia.mediawiki4s.pekko.syntax.*` adds `pager.source`, a pekko-stream `Source`, to a `Pager[Future, A]`.

Scala 3 wildcard imports skip givens, so the cats and zio imports need `{*, given}`. A new module binding adds no stream code: the adapters are written once per effect library, over `Pager`.

### Layering

1. **Pipeline** (`api/Pipeline.scala`): every request goes through one `Pipeline[F]`. It adds the fixed parameters (`format=json`, `formatversion=2`, `errorformat=plaintext`) and `maxlag`, chooses GET, form POST or multipart POST, decodes error and warning messages (a MediaWiki error body fails in `F` with `ApiError`, the first error with the rest in `others`), retries according to `RetryPolicy`, takes a permit from the wiki's limiter and spaces writes by `WikiConfig.writeInterval`. Retry, lag and pacing state belongs to one `Wiki` instance. A write is retried only when the server refused it outright (`maxlag`, `readonly`, `ratelimited`, HTTP 429, a connect failure). The User-Agent is `UserAgent.Default`, overridden by the `MEDIAWIKI4S_USER_AGENT` environment variable (`UserAgent.fromEnv`); a Wikimedia host asked without an operator contact gives a warning, not an error.

2. **Runtime** (`api/ApiRuntime.scala`): `ApiRuntime[F]` supplies `sleep`, `monotonic`, a cell, a limiter and a stack-safe `loop`. `core` provides it for `Identity` and `Future`; `cats` and `zio` provide it through their `syntax` objects. Retry and continuation are written once over it.

3. **Pager** (`api/Pager.scala`): `Pager[F, A]` follows `continue` objects: `step`, `all`, `take`, `foldLeft`, `map`. It is stack-safe for every `F`. Continuation holds the whole `continue` object of a response, and the next request is the first request with those keys set (`ApiRequest.continued`); a `continue` that does not advance fails with `DecodeError`.

4. **Wiki** (`Wiki.scala`, `WikiConfig.scala`, `WikiError.scala`): `Wiki[F]` is a closed final class; its methods are `config`, `request` (raw `ApiResponse`), `call` (runs an `ApiCall[R]`), two `pager` overloads (an `ApiRequest`, or a `PagedCall[A]`), `query` (the engine), `site` and `pages` (conveniences). Construct it with `Wiki(host)` (a `Wiki[Identity]` on `DefaultSyncBackend`), `Wiki(host, backend)` or `Wiki(config, backend)`; constructing sends nothing. Errors are the `WikiError` hierarchy (`ApiError`, `DecodeError`, `RetriesExhausted`, ...).

5. **Bindings** (`modules/`): one file per API module, each with a `{Module}Params` class (private constructor, one fluent method per optional parameter, `toParams`) and an object named after the module. Required parameters go to the `Params` companion `apply`. `ParamInfo` and `SiteInfo` build an `ApiCall`. `CategoryMembers` and `EmbeddedIn` are `list=` modules (`ListModule`) and also generators (`GeneratorModule`), so one value serves `wiki.pager(...)` and `wiki.query.generator(...)`. `Revisions`, `ImageInfo`, `Info` and `CategoryInfo` are `prop=` modules (`PropModule`) for `.prop(...)`. `Revisions.history`, `Revisions.historyById` and `ImageInfo.history` page through the versions of one page or file; `ImageInfo.thumb` selects `thumburl`, `thumbwidth` and `thumbheight`, which the server fills when `ImageInfoParams.urlwidth` or `urlheight` is set.

6. **Query engine** (`query/`): `wiki.query` returns a `QueryBuilder`. Choose a page set (`titles`, `pageIds`, `revIds` or `generator`), append modules with `.prop(module)` (each adds `(name: R)` to the row type; the same module twice does not compile) and optionally `.redirects()`. Then read:
   - `pages`: complete pages, each emitted at `batchcomplete`, once per chunk of the page set, as `PageResult` (`Found`, `Known`, `Missing`, `Invalid`, `Special`, `Interwiki`);
   - `fragments`: what each response holds, unmerged;
   - `batches`: one `QueryBatch` per complete batch, with its `TitleMap`; `titleMap` is the map alone.

   Explicit page sets are split by the multi-value limit (50) and by a module's `pageLimit`. A continuation that `pages` or `batches` hands out, or that `fragments` hands out at a batch boundary, is a complete resume token for any of the three: the server keys plus the reserved key `mediawiki4s-batch` (a position in the page set, never sent), so a stored `continuation.params` resumes in a fresh pager, also on another `Wiki`. A token that `fragments` takes inside a batch is marked (`/partial`) and resumes `fragments` only; `pages` and `batches` refuse it inside `F`. A prop module may decline its own continuation (`PropModule.declinedContinuation`); `imageinfo` declines `iistart`, so a page's `imageinfo` holds at most `iilimit` versions per file, and `ImageInfo.history(title, fields)` returns one file's full upload history. The flagship call, as it compiles:

   ```scala
   wiki.query
     .generator(CategoryMembers(CategoryMembersParams("Category:Example").namespace(6).limit(20)))
     .prop(Info())
     .prop(Revisions(Revisions.ids ++ Revisions.timestamp ++ Revisions.content))
     .prop(ImageInfo(ImageInfo.timestamp ++ ImageInfo.url ++ ImageInfo.size))
     .pages
   ```

   Rows are named tuples read by field name (`props.revisions.head.content`); a field not selected does not compile. A selection is a `Fields` value: `Fields.required`, `optional`, `optionalId` (an id for which the server sends 0 to mean none reads as `None`), `flag` and `computed`, each with a `Gate` (`Gate.Always` for fields sent by default, `Gate.anyOf` for a field that either of several props brings); selections combine with `++` and a duplicate does not compile. Absent data is `Option` or `false`, never `""` or `0`.

7. **Convenience** (`SiteOps.scala`, `PageOps.scala`): `wiki.site.info` and `wiki.site.titleCodec` fetch `siteinfo` once per `Wiki` (a failed fetch is not cached). `wiki.pages` offers `text`, `texts`, `exists` and `revisionIds`.

8. **Shared model** (`title/`, `record/`): `title` holds `Namespace`, `SiteInfo`, `Title` and `TitleCodec`; `record` holds `Sha1`, `Contributor`, `Visibility`, `PageRecord`, `RevisionRecord`, `FileVersionRecord`, `FileSummary` and `AccountRecord`. They import nothing from the API layers (`SharedModelPuritySpec` enforces it), so a dump reader or a database module can produce them too. `Revisions` and `ImageInfo` offer a `recordFields` selection and a pure `toRecord`; `Info.toRecord` converts its `default` row.

9. **Models** (`model/`): upickle readers for the response items of `ParamInfo`, `CategoryMembers`, `EmbeddedIn` and `CategoryInfo` and the small shared pieces (`Protection`, `RevisionSlot`, the file metadata types). Page-level data of the engine is read through `Fields`, not here.

### Adding a New API Action

- A `prop=` module: `modules/{Module}.scala` with a `{Module}Params` class (follow `Info.scala`) and an object with one `Fields` value per prop value. The label is the response key; an id for which the server sends 0 for none uses `optionalId`; `Gate.Always` marks fields sent by default and `Gate.anyOf` a field that several props bring. `apply` returns a `PropModule["{name}", ...]`. Its `decode` must tolerate a page without the module's keys, because the engine decodes every fragment, also of pages that end up missing; use `fields.decodeArray(page, key)` when the data is an array of rows. A module whose server-side continuation depends on how many pages a request holds declares `declinedContinuation`. Set `pageLimit` when the module caps the pages of one request whatever the multi-value limit is (`Revisions` with content: 50).
- A `list=` module: `ListModule.apply`, or `ListModule.generator` when `paraminfo` marks the module as a generator. Parameter names carry the module prefix. Do not name a continuation key; the pager follows the whole `continue` object.
- A call-style module: follow `SiteInfo.scala` for an `ApiCall` and `Revisions.history` for a plain `PagedCall`.
- Add a model in `model/` with upickle readers when the response needs one. A model that other sources can produce gets a pure `toRecord`, with a `recordFields` selection when its fields are chosen per call.
- Add fixtures under `core/src/test/resources/{module}/`, and a spec in `core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/` scripted with `ScriptedBackend` and `Step.api` (see `CategoryMembersSpec`).
- Record the module's `paraminfo` under `core/src/test/resources/paraminfo/` and add a line to `BindingsOracleSpec`, which checks every binding's parameters and enum values, generator forms included, with `ParamInfoOracle.violations` and `generatorViolations`.
- No change to `Wiki` or `QueryBuilder`, and no stream code.

### Testing

- `scalatest` (FlatSpec style). Offline tests load fixtures from `core/src/test/resources/{module}/` with `Fixtures.load` (the kit) or `TestFixtures.loadFixture`.
- Offline specs script the exact parameter map of each request with `ScriptedBackend` (`Step.api` adds the fixed parameters, `Step.exact` does not) and run on `ScriptedBackend.sync` or `ScriptedBackend.future`. `VirtualTime` stands in for sleeps and the clock, so retry waits are asserted without waiting. `TestWiki.config` is the neutral configuration (`example.org`, a User-Agent with a contact, no `maxlag`, warnings ignored). End a scripted spec with `assertExhausted()`.
- Compile-time tests use `scala.compiletime.testing.typeCheckErrors`; rows are read by field name. `FlagshipSpec` is the offline test of the flagship call.
- Live tests are tagged `Integration` and run only with `MEDIAWIKI4S_INTEGRATION=1` (the `*IntegrationSpec` classes).

### Roadmap

The library is being restructured from one trait per API module into a single request pipeline with
modules as values, generated request parameters and curated responses, following
[the architecture design](docs/superpowers/specs/2026-11-30-api-client-architecture-design.md) and
[its addendum on other sources](docs/superpowers/specs/2026-11-30-sources-and-object-layer-addendum.md).
The sections above describe the code as it is today; each project updates them as it lands. The
plans, in execution order:

- [Project 0: guard rails](docs/superpowers/plans/2026-11-30-p0-guard-rails.md): CI, the Scala baseline, the design recorded.
- [Project 1: request core](docs/superpowers/plans/2026-11-30-p1-request-core.md): one pipeline for every request, retry, the pager, generic stream adapters.
- [Project 2: query engine](docs/superpowers/plans/2026-11-30-p2-query-engine.md): composed queries, typed field selection, titles, the shared records.
- [Project 3: session and writes](docs/superpowers/plans/2026-11-30-p3-session-and-writes.md): login, tokens, guarded edits, uploads.
- [Project 4: generation](docs/superpowers/plans/2026-11-30-p4-generation.md): request parameters generated from `paraminfo` snapshots.
- [Project 5: breadth and publication](docs/superpowers/plans/2026-11-30-p5-breadth-and-publication.md): more typed modules, extension packs, published artifacts.

A change to a signature in the design's "Cross-project contract" updates the design and every later
plan in the same commit.

### Known gaps

- No session, tokens or cookies (Project 3). A request with `token = Some(_)` and no `token` parameter fails in `F`.
- `WikiConfig.dryRun` is not implemented yet (Project 3): a write on a dry-run configuration fails in `F` with `IllegalStateException` and is not sent; reads are sent.
- The multi-value limit is 50 until Project 3 reads `apihighlimits`.
- `badrevids` are not reported; the raw tier has them.
- `TitleCodec` leaves percent sequences, relative paths, bidi marks and talk-namespace rules to the server and is more lenient than it; it applies the 255-byte limit (512 for `Special:`).
- `wiki.pages.exists` compares NFC forms (it sends each title in NFC and keys the answer by the input as given) and answers `false` for a special page.
- `wiki.pages.texts` fails its step when a found page's main-slot text is hidden.
- `pages` emits a page once per chunk of the page set: the same page reached from two chunks (51 titles where the 51st is another spelling of the 1st, two redirects to one target in different chunks) is emitted in each, and `wiki.pages.texts` inherits it.
- `imageinfo` returns a file short when one file's versions overflow the response size (the declined `iistart`).
- The `prop` method of `RevisionsParams`, `InfoParams` and `ImageInfoParams` is ignored by the bindings; the selection decides.
- Enum-valued parameters are plain strings until Project 4 generates them.

## Looking Up Library Sources

**Before searching the web for any library API** (sttp, upickle, scalatest etc.), check `target/dep-sources/` first — it contains extracted `.scala`/`.java` source files for all dependencies.

```bash
# One-time setup (re-run after adding new dependencies):
sbt extractDepSources

# Then search directly — much faster than web search:
# grep -r "trait SyncBackend" target/dep-sources/
# grep -r "trait Reader" target/dep-sources/
```

Layout: `target/dep-sources/<org>/<artifact-name>-<version>/`, where the artifact name carries the `_3` Scala suffix — e.g.:
- `target/dep-sources/com.softwaremill.sttp.client4/core_3-4.0.22`
- `target/dep-sources/org.scalatest/scalatest_3-3.2.20`
- `target/dep-sources/com.lihaoyi/upickle_3-{version}` (list the folder for the exact version)

If `target/dep-sources/` is empty or missing, run `sbt extractDepSources` once.
