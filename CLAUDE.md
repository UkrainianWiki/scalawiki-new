# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Privacy rules

- **No personal data or local paths in the repository:** files, commit messages and identities carry no names of people, account names, personal email addresses, home folders or local paths of a checkout or worktree. Write repository-relative paths and `{placeholder}` names. This covers docs, plans and specs too.
- **Neutral test data:** fixtures and examples use made-up accounts (`ExampleUser`, `ExampleBot`, `example.org`) with synthetic ids and dates; a response recorded from a live wiki gets its account names and ids replaced.
- **No contact in code:** the HTTP User-Agent names only the project page (`UserAgent.Default`); an operator's contact comes from `MEDIAWIKI4S_USER_AGENT`. Credentials come from the environment (`MEDIAWIKI4S_BOT_USER` with `MEDIAWIKI4S_BOT_PASSWORD`, or `MEDIAWIKI4S_OAUTH2_TOKEN`; `Credentials.fromEnv`), never from code, config or tests. No test contains credentials for a real wiki and no test writes to one; the container's passwords are generated when it starts and are never written to the repository.
- **Enforced:** the hooks (`git config core.hooksPath .githooks`) and CI's `private-strings` job run `scripts/check-private-strings.py` against a list kept outside the repository. A hit is fixed, never bypassed (no `--no-verify`), and its matched text is never printed or quoted. The list doesn't cover every name, so review for others too ([CONTRIBUTING.md](CONTRIBUTING.md#private-strings)).

## Build & Development Commands

```bash
sbt compile          # Compile all modules
sbt test             # Run all tests (offline; live-API tests are skipped)
sbt "core/testOnly ua.org.wikimedia.mediawiki4s.modules.ParamInfoSpec"  # Run a single test class
sbt clean            # Clean build artifacts
MEDIAWIKI4S_INTEGRATION=1 sbt test   # Also run the live-API tests (tagged Integration)
```

The write and session specs tagged `Container` run against a disposable MediaWiki in Docker, only with `MEDIAWIKI4S_CONTAINER=1`:
```bash
scripts/mediawiki-container.sh up                # Start the container (loopback only), print the endpoint
eval "$(scripts/mediawiki-container.sh env)"     # Set MEDIAWIKI4S_CONTAINER=1, the endpoint and the generated bot credentials
sbt test                                         # Now with the Container specs
scripts/mediawiki-container.sh down              # Remove the container and its data
```
The output of `env` contains a password: never print or save it.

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

1. **Pipeline** (`api/Pipeline.scala`): every request goes through one `Pipeline[F]`. It adds the fixed parameters (`format=json`, `formatversion=2`, `errorformat=plaintext`) and `maxlag`, chooses GET, form POST or multipart POST, decodes error and warning messages (a MediaWiki error body fails in `F` with `ApiError`, the first error with the rest in `others`), retries according to `RetryPolicy`, takes a permit from the wiki's limiter and spaces writes by `WikiConfig.writeInterval`. The pipeline holds the wiki's cookie jar and bearer token and sends them with every attempt. A request that carries a body is never redirected: a 3xx answer to it fails in `F` and the body is not sent again. `Pipeline.transport` sends a request as multipart when it has files, as a form POST when it has `post`, `write` or a `token` type set, carries any parameter that can hold a secret (`ApiRequest.isSecret`: a name that contains `token` or `password`, or is `retype`), or its encoded query is over `MaxGetBytes`, else as a GET; so a login built by hand never puts a password in a URL. The session builds its own login and logout requests with `post = true`. `ApiRequest.toString` shows the value of a parameter whose name contains `token` or `password`, or is `retype`, as `<redacted>`. Write rules: the `token` parameter goes last; a paced write waits out `writeInterval` outside the main permit, so reads are not held up; the package-private `callUnpaced` (the chunks of one upload) takes no write permit and no wait. With `WikiConfig.dryRun` a write is not sent: the pipeline gives it to `onDryRun` and answers with a marker (`ApiResponse.isDryRun`) that the typed writes turn into a dry-run result. Retry, lag and pacing state belongs to one `Wiki` instance. A write is retried only when the server refused it outright (`maxlag`, `readonly`, `ratelimited`, HTTP 429, a connect failure). The User-Agent is `UserAgent.Default`, overridden by the `MEDIAWIKI4S_USER_AGENT` environment variable (`UserAgent.fromEnv`); a Wikimedia host asked without an operator contact gives a warning, not an error.

2. **Runtime** (`api/ApiRuntime.scala`): `ApiRuntime[F]` supplies `sleep`, `monotonic`, a cell, a limiter and a stack-safe `loop`. `core` provides it for `Identity` and `Future`; `cats` and `zio` provide it through their `syntax` objects. Retry and continuation are written once over it.

3. **Session** (`session/SessionCore.scala`): the only caller of `Pipeline.run`; `Wiki.request`, `call` and `pager` go through its `execute`. While credentials are set `execute` adds `assert` (`WikiConfig.assertAs`), and while a user is stored also `assertuser` with the user's name, so a request that reaches the wiki in another account's session is refused (`assertnameduserfailed`), a write without a token too; it resolves the token of a write (`ApiRequest.token`, `csrf`) from the `TokenWallet`, which keeps a token with the generation it was fetched in and a failed fetch with its scope (the generation and whether a user was stored) and gives each only to callers of that generation or scope, so the answer to a fetch of an earlier session never reaches a request of a later one; it repairs a `badtoken` once and a failed assertion once; a write is never sent twice except by these repairs and by the pipeline's retries of an outright refusal, and a lost answer is never sent again. `wiki.session` (`login`, `userInfo`, `token`, `logout`) logs in with a bot password or an OAuth 2 bearer token (`Credentials`). `login` starts from a clean session: cookies, bearer token and wallet are cleared first, and again when the login fails. A write (`write = true`) issued while no credentials are set fails in `F` before anything is sent, unless `WikiConfig.anonymousWrites` is set, so missing credentials never turn into anonymous edits; a dry-run write is not affected. The assertion repair logs in again only for an established session; a re-login of the repair that fails in transport (anything but `LoginFailed`) keeps the session established, so a later request repairs again, and a re-login that does not cure the assertion is remembered for 10 minutes (`SessionCore.UncuredFor`) or until the next `login` or `logout`. A request is bound to the account it was issued under: a repaired or restarted attempt goes out only as that account, otherwise it fails and nothing more is sent. `multiValueLimit` is 500 for a logged-in user with `apihighlimits`, else 50.

4. **Pager** (`api/Pager.scala`): `Pager[F, A]` follows `continue` objects: `step`, `all`, `take`, `foldLeft`, `map`. It is stack-safe for every `F`. Continuation holds the whole `continue` object of a response, and the next request is the first request with those keys set (`ApiRequest.continued`); a `continue` that does not advance fails with `DecodeError`.

5. **Wiki** (`Wiki.scala`, `WikiConfig.scala`, `WikiError.scala`): `Wiki[F]` is a closed final class; its methods are `config`, `request` (raw `ApiResponse`), `call` (runs an `ApiCall[R]`), two `pager` overloads (an `ApiRequest`, or a `PagedCall[A]`), `query` (the engine), `session` (login), `site` and `pages` (conveniences). Construct it with `Wiki(host)` (a `Wiki[Identity]` on `DefaultSyncBackend`), `Wiki(host, backend)` or `Wiki(config, backend)`; constructing sends nothing. Errors are the `WikiError` hierarchy (`ApiError`, `DecodeError`, `RetriesExhausted`, ...).

6. **Bindings** (`modules/`): one file per API module, each with a `{Module}Params` class (private constructor, one fluent method per optional parameter, `toParams`) and an object named after the module. Required parameters go to the `Params` companion `apply`. `ParamInfo` and `SiteInfo` build an `ApiCall`. `CategoryMembers` and `EmbeddedIn` are `list=` modules (`ListModule`) and also generators (`GeneratorModule`), so one value serves `wiki.pager(...)` and `wiki.query.generator(...)`. `Revisions`, `ImageInfo`, `Info` and `CategoryInfo` are `prop=` modules (`PropModule`) for `.prop(...)`. `Revisions.history`, `Revisions.historyById` and `ImageInfo.history` page through the versions of one page or file; `ImageInfo.thumb` selects `thumburl`, `thumbwidth` and `thumbheight`, which the server fills when `ImageInfoParams.urlwidth` or `urlheight` is set.

7. **Query engine** (`query/`): `wiki.query` returns a `QueryBuilder`. Choose a page set (`titles`, `pageIds`, `revIds` or `generator`), append modules with `.prop(module)` (each adds `(name: R)` to the row type; the same module twice does not compile) and optionally `.redirects()`. Then read:
   - `pages`: complete pages, each emitted at `batchcomplete`, once per chunk of the page set, as `PageResult` (`Found`, `Known`, `Missing`, `Invalid`, `Special`, `Interwiki`);
   - `fragments`: what each response holds, unmerged;
   - `batches`: one `QueryBatch` per complete batch, with its `TitleMap`; `titleMap` is the map alone.

   Explicit page sets are split by the multi-value limit (50, or 500 with `apihighlimits`) and by a module's `pageLimit`. A continuation that `pages` or `batches` hands out, or that `fragments` hands out at a batch boundary, is a complete resume token for any of the three: the server keys plus the reserved key `mediawiki4s-batch` (a position in the page set, never sent), so a stored `continuation.params` resumes in a fresh pager, also on another `Wiki`. A token that `fragments` takes inside a batch is marked (`/partial`) and resumes `fragments` only; `pages` and `batches` refuse it inside `F`. A prop module may decline its own continuation (`PropModule.declinedContinuation`); `imageinfo` declines `iistart`, so a page's `imageinfo` holds at most `iilimit` versions per file, and `ImageInfo.history(title, fields)` returns one file's full upload history. The flagship call, as it compiles:

   ```scala
   wiki.query
     .generator(CategoryMembers(CategoryMembersParams("Category:Example").namespace(6).limit(20)))
     .prop(Info())
     .prop(Revisions(Revisions.ids ++ Revisions.timestamp ++ Revisions.content))
     .prop(ImageInfo(ImageInfo.timestamp ++ ImageInfo.url ++ ImageInfo.size))
     .pages
   ```

   Rows are named tuples read by field name (`props.revisions.head.content`); a field not selected does not compile. A selection is a `Fields` value: `Fields.required`, `optional`, `optionalId` (an id for which the server sends 0 to mean none reads as `None`), `flag` and `computed`, each with a `Gate` (`Gate.Always` for fields sent by default, `Gate.anyOf` for a field that either of several props brings); selections combine with `++` and a duplicate does not compile. Absent data is `Option` or `false`, never `""` or `0`.

8. **Convenience** (`SiteOps.scala`, `PageOps.scala`): `wiki.site.info` and `wiki.site.titleCodec` fetch `siteinfo` once per `Wiki` (a failed fetch is not cached). `wiki.pages` offers `text`, `texts`, `exists` and `revisionIds`, and the writes:
   - `save` (guarded by the revision it read, or `createonly`) and `edit` (reads, applies the function, saves guarded by that read; an edit conflict is read again and retried at most 3 times). An edit made since the read is never overwritten: the wiki merges the two when they touch different parts of the text (the result is `Saved` and the stored text is the merge), and refuses with `EditError.Conflict` when it cannot merge them;
   - `addSection` and `upload` (up to `UploadOptions.chunkSize` bytes (default `Upload.ChunkSize`, 1,048,576; at least 1,024) in one request, else chunks through the stash, each sent once at the offset the wiki returned, then one paced publication).

   `modules/Edit.scala` has `EditParams`, `Edit` and the sealed `EditError` under the open `ModuleError`; the binding maps its error codes in `ApiCall.mapError`. `modules/Upload.scala` has `UploadParams`, `UploadOptions` and the direct, chunk and publish calls. `model/EditResult.scala` and `model/UploadResult.scala` hold the results; `UploadResult` carries the wiki's warnings as a value. Under `dryRun` a typed write returns the dry-run result.

9. **Shared model** (`title/`, `record/`): `title` holds `Namespace`, `SiteInfo`, `Title` and `TitleCodec`; `record` holds `Sha1`, `Contributor`, `Visibility`, `PageRecord`, `RevisionRecord`, `FileVersionRecord`, `FileSummary` and `AccountRecord`. They import nothing from the API layers (`SharedModelPuritySpec` enforces it), so a dump reader or a database module can produce them too. `Revisions` and `ImageInfo` offer a `recordFields` selection and a pure `toRecord`; `Info.toRecord` converts its `default` row.

10. **Models** (`model/`): upickle readers for the response items of `ParamInfo`, `CategoryMembers`, `EmbeddedIn` and `CategoryInfo` and the small shared pieces (`Protection`, `RevisionSlot`, the file metadata types). Page-level data of the engine is read through `Fields`, not here.

### Adding a New API Action

- A `prop=` module: `modules/{Module}.scala` with a `{Module}Params` class (follow `Info.scala`) and an object with one `Fields` value per prop value. The label is the response key; an id for which the server sends 0 for none uses `optionalId`; `Gate.Always` marks fields sent by default and `Gate.anyOf` a field that several props bring. `apply` returns a `PropModule["{name}", ...]`. Its `decode` must tolerate a page without the module's keys, because the engine decodes every fragment, also of pages that end up missing; use `fields.decodeArray(page, key)` when the data is an array of rows. A module whose server-side continuation depends on how many pages a request holds declares `declinedContinuation`. Set `pageLimit` when the module caps the pages of one request whatever the multi-value limit is (`Revisions` with content: 50).
- A `list=` module: `ListModule.apply`, or `ListModule.generator` when `paraminfo` marks the module as a generator. Parameter names carry the module prefix. Do not name a continuation key; the pager follows the whole `continue` object.
- A call-style module: follow `SiteInfo.scala` for an `ApiCall` and `Revisions.history` for a plain `PagedCall`.
- Add a model in `model/` with upickle readers when the response needs one. A model that other sources can produce gets a pure `toRecord`, with a `recordFields` selection when its fields are chosen per call.
- Add fixtures under `core/src/test/resources/{module}/`, and a spec in `core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/` scripted with `ScriptedBackend` and `Step.api` (see `CategoryMembersSpec`).
- Record the module's `paraminfo` under `core/src/test/resources/paraminfo/` and add a line to `BindingsOracleSpec`, which checks every binding's parameters and enum values, generator forms included, with `ParamInfoOracle.violations` and `generatorViolations`.
- A typed write (follow `Edit.scala`): `write = true` and `token = Some("csrf")` on the request, never a `token` parameter of your own. `decode` checks `response.isDryRun` (`ApiResponse.isDryRun`) before it reads the response. Map the action's own error codes in `mapError` to a sealed error under `ModuleError`; leave `badtoken`, assertion failures and the retryable codes (`maxlag`, `readonly`, `ratelimited`) to the session and the pipeline; a typed error for exhausted retries (`RetriesExhausted`) may be mapped, as `EditError.RateLimited` is. Record the module's `paraminfo` from the container and add oracle lines.
- No change to `Wiki` or `QueryBuilder`, and no stream code.

### Testing

- `scalatest` (FlatSpec style). Offline tests load fixtures from `core/src/test/resources/{module}/` with `Fixtures.load` (the kit) or `TestFixtures.loadFixture`.
- Offline specs script the exact parameter map of each request with `ScriptedBackend` (`Step.api` adds the fixed parameters, `Step.exact` does not) and run on `ScriptedBackend.sync` or `ScriptedBackend.future`. `VirtualTime` stands in for sleeps and the clock, so retry waits are asserted without waiting. `TestWiki.config` is the neutral configuration (`example.org`, a User-Agent with a contact, no `maxlag`, warnings ignored). End a scripted spec with `assertExhausted()`.
- Compile-time tests use `scala.compiletime.testing.typeCheckErrors`; rows are read by field name. `FlagshipSpec` is the offline test of the flagship call.
- Live tests are tagged `Integration` and run only with `MEDIAWIKI4S_INTEGRATION=1` (the `*IntegrationSpec` classes). Specs that need a wiki session or a write are scripted or tagged `Container` (`MEDIAWIKI4S_CONTAINER=1`).
- A scripted session: `TestSession.loggedIn(steps*)` is a wiki that has logged in, and `fx.sent` the requests after the login. `Step.user` adds `assert=user` and `assertuser=ExampleAdmin`, `Step.write` also `token=` the fixed csrf token; `step.withoutUser` is the step as sent while no user is stored (after a failed login), `step.anonymous` as a wiki that never logged in sends it. A spec that writes without a login sets `anonymousWrites = true`. The kit's messages show a secret parameter as `<redacted>`. The edit-step helpers are shared (`EditTesting`), not copied.
- `ContainerWiki` refuses an endpoint that is not on a loopback host, builds the credentials from `MEDIAWIKI4S_CONTAINER_BOT_USER` and `MEDIAWIKI4S_CONTAINER_BOT_PASSWORD`, and checks that the sitename is `ExampleWiki` before the first login or write (`ContainerWiki.loggedIn`).
- Concurrency tests hold replies and use observable gates, never sleeps, and pass on a one-thread pool.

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

- No `clientlogin` and no OAuth 2 authorisation-code flow: a bearer token is supplied by the caller.
- Only `edit` and `upload` are typed writes. No `{{bots}}` or `{{nobots}}` exclusion check.
- An upload takes the whole file as a byte array and does not resume; a failed chunked upload leaves a partial stash that the wiki expires. Do not log out or switch accounts during an upload.
- A followed GET redirect goes out without the session (the HTTP client strips `Cookie` and `Authorization`), so an endpoint that redirects must be configured with its final URL.
- A request issued while no user is stored carries no `assertuser` (a read before any login carries no assertion at all), so if an account logs in before it is sent it may be answered in that account's session. Use one `Wiki` per account rather than switching accounts on a shared instance. `logout` during a login in progress resets locally and may not reach the server.
- An explicit `login` of the same account while an assertion repair is in progress can make the repaired requests fail with an assertion failure (`assertuserfailed`) on a healthy session: a repaired attempt that this login overtakes is not sent again, and one sent before the login has stored the user may be refused; none is sent more often than its one repair allows or without `assert`. Use one `Wiki` per account and do not call `login` while its requests are in flight.
- A paced `save` or `edit` reads the page and then waits out the write interval, so the save can be based on text up to the interval old (the guard still applies); reading after the wait is planned.
- `wiki.pages.save`, `edit` and `addSection` cannot set `bot`, `minor` or `tags` yet: use `Edit` with `EditParams` and its guard parameters.
- OAuth 2 login has never been run against a real server.
- Upload publication is synchronous (no `async` with polling), so a gateway timeout on a large file leaves the outcome unknown.
- A transport exception, an `HttpError` 5xx and a `DecodeError` on a write all mean the outcome is unknown: the write may have been saved.
- `Upload` has no typed errors (`Edit` maps its own codes to `EditError`).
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
