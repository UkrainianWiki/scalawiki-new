# Session and Writes (Project 3) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give `Wiki` a session (cookies, login by bot password or OAuth 2 bearer token, tokens, `assert`, repair-once) and its first write actions (`edit`, `upload`) with conflict detection, pacing and a dry run, proven against a disposable MediaWiki container.

**Architecture:** Layer 2 is one class, `SessionCore`, which wraps the `Pipeline` of Project 1 and becomes its only caller: it resolves the token, adds `assert`, runs the request and repairs it at most once. The pipeline gains what must happen per HTTP attempt (cookies, the bearer header, token placement, the dry-run gate, unpaced writes). `Edit` and `Upload` are ordinary module bindings, and the write half of `PageOps` composes them with Project 2's `text`. A throw-away MediaWiki 1.43 container, started by a script, is the contract test for everything a scripted backend can only assume.

**Tech Stack:** Scala 3 (the version `build.sbt` has when this plan starts), sbt 1.10.11, sttp client4 4.0.22 (sttp model 1.7.17 for `CookieWithMeta`), upickle/ujson 4.4.1, scalatest 3.2.20; Docker with Compose v2, the official `mediawiki:1.43` image, bash, curl, python3.

**Spec:** `docs/superpowers/specs/2026-11-30-api-client-architecture-design.md` ("Cross-project contract", "Session shapes" and "Pins between projects 2, 3 and 4" are binding; "Project 3: session and writes" is the scope; decisions 6, 8 and 14 are settled).

## Global Constraints

- Names and signatures of the spec's "Cross-project contract", "Session shapes" and "Pins" are used verbatim. This plan only adds members; each addition is listed under "Decisions this plan adds to the spec".
- **Credentials come only from the environment:** `MEDIAWIKI4S_BOT_USER` with `MEDIAWIKI4S_BOT_PASSWORD`, else `MEDIAWIKI4S_OAUTH2_TOKEN`. No file of the repository (code, configuration, fixture, test, script, document) holds a password or an access token, not even the container's: its passwords are generated when it starts and reach the tests through `MEDIAWIKI4S_CONTAINER_BOT_USER` and `MEDIAWIKI4S_CONTAINER_BOT_PASSWORD`.
- **Made-up names only:** wiki `ExampleWiki`, admin `ExampleAdmin`, bot password `ExampleAdmin@ExampleBot`, address `192.0.2.1`, host `example.org`. Scripted tests use the obviously fake `not-a-real-password`, `example-access-token`, `login-1+\`, `csrf-1+\` and the cookie `examplewiki_session=s1`.
- **No test writes to a real wiki.** A spec that logs in or sends a write is either offline (scripted backend) or tagged `Container`. `ContainerWiki` refuses an endpoint whose host is not `localhost`, `127.0.0.1` or `::1`. No `Integration` spec logs in or sends a request with `write = true`.
- `sbt test` passes offline after every task. `Container` specs run only with `MEDIAWIKI4S_CONTAINER=1`, `Integration` specs only with `MEDIAWIKI4S_INTEGRATION=1`.
- Defaults: `assert=user`; 10 s between writes (`config.writeInterval`); an edit conflict is retried 3 times; uploads above 1,048,576 bytes are chunked, in chunks of 1,048,576 bytes; `multiValueLimit` is 50, or 500 with `apihighlimits`.
- No `maxlag` on `action=login`, `action=logout`, the token query and the `userinfo` query.
- A write is never sent twice unless the wiki refused it outright: the retry rules of Project 1 (HTTP 429, `maxlag`, `readonly`, `ratelimited`, failure to connect) plus this plan's two repairs (`badtoken`, a failed assertion). A write whose response was lost is not resent by any layer.
- No process-wide mutable state, no I/O in a constructor: cookies, credentials, tokens and the user belong to one `Wiki`. `core` depends only on sttp client4 and upickle.
- Minimum MediaWiki 1.43. Every request carries `format=json`, `formatversion=2`, `errorformat=plaintext`.
- `sbt scalafmtCheckAll` passes after every task. Privacy rules of `CLAUDE.md` apply to every file and commit message; hooks are enabled (`git config core.hooksPath .githooks`); `--no-verify` is never used. Stage by path, never the whole tree.

## Carried from Project 2

Project 2 landed on 2026-12-01; its plan lists what changed during execution and what stays open. What this plan meets:

- `PageResult.Invalid.reason` is `Option[String]`. `wiki.pages.exists` sends titles in NFC and answers `false` for a special page; `wiki.pages.texts` emits a page once per chunk of the page set.
- A continuation of the query engine carries the reserved key `mediawiki4s-batch` (an offset into the page set, never sent), so raising `multiValueLimit` from 50 to 500 in the middle of a stored pagination is safe. The task that makes `multiValueLimit` read `apihighlimits` needs no change to the engine.
- Id-valued fields read the server's `0` as `None` (`Fields.optionalId`); `Revisions` and `ImageInfo` have the Boolean field `unregistered` for a user id of 0.
- `Revisions` as a prop refuses `rvlimit` and `rvdir`; `ImageInfo` as a prop returns at most `iilimit` versions per file, and `ImageInfo.history` pages through one file's versions (an upload that needs the previous versions uses it).
- Do early in this project, with the first task that touches `core/src/main/scala/ua/org/wikimedia/mediawiki4s/query/Fields.scala`: when `Fields.Distinct` is asked for an abstract row type, the compiler prints a long match-type reduction; add a case whose message says to declare `(using Fields.Distinct[N, …])` on the generic method.

## Review Focus

1. **The session is lost in the middle of a run** (the cookie expired on the server). Expect one new login, a fresh token and the request sent again, once. If the new login fails, expect `LoginFailed`, and every later request still carrying `assert`, never an anonymous edit. Tests in Task 7.
2. **Two concurrent writers need a token at once.** Expect one `meta=tokens` request serving both. Tests in Tasks 5 and 7.
3. **A write whose response is lost to a timeout.** Expect the failure to surface and the write not to be sent again: not by the pipeline, not by the repair, not by the conflict loop, not for an upload chunk. Tests in Tasks 7, 9 and 10.
4. **An edit conflict on every retry.** Expect `EditError.Conflict` after 4 attempts (1 plus 3), each on freshly read text, never an endless loop. Test in Task 9.
5. **An upload that answers with warnings instead of success**, including on the first chunk of a chunked upload. Expect `UploadResult.Warnings` as a value, no `ignorewarnings` unless asked for, and no file key offered for a chunk that is only a fragment. Tests in Task 10.

## Decisions this plan adds to the spec

- **`SessionCore` is the only caller of `Pipeline.run`.** Token resolution, `assert` and the two repairs live in it, once. Requests the session makes for itself (login token, `action=login`, the identity check, `action=logout`) go straight to the pipeline, so they carry no `assert`, are never repaired and cannot recurse.
- **`assert` follows the credentials, not the login result.** From the first `login` call until `logout`, every request carries `assert`, also after a login that failed. A failed login therefore cannot turn into anonymous edits.
- **`action=login`, `clientlogin` and `logout` never carry `Promise-Non-Write-API-Action`** (a pipeline rule of the spec that Project 1 leaves to this project). On MediaWiki 1.43 they are write-mode modules and would be refused with `promised-nonwrite-api`.
- **A request with a token is a POST, and `token` is its last parameter** (also a spec rule left to this project), after the fixed ones, so a truncated body cannot carry a valid token.
- **`save` sends `baserevid` and no `basetimestamp`.** With `basetimestamp` MediaWiki suppresses a conflict with the same account's own intervening edit; with `baserevid` alone it refuses it, which is what a bot running in two places needs. `starttimestamp` is the base revision's timestamp, the only server-side time `PageText` carries. `md5` is never sent by `PageOps`: the server hashes the text after its own normalisation, so text that is not NFC would be refused.
- **Chunks of one upload are not spaced by `writeInterval`;** the request that publishes the file is. An upload is one write.
- **Dry run is decided in the pipeline:** with `config.dryRun`, a request with `write = true` is not sent, no token is fetched for it, `config.onDryRun` receives the request and the response is a marker that `Edit` and `Upload` decode to `DryRun(request)`. Reads, login included, still go out.
- **Additions to contract types** (all additive, defaults keep existing code compiling): `WikiConfig.assertAs`, `WikiConfig.onDryRun`; `ApiCall.mapError`; `LoginFailed` and the open `ModuleError` in `WikiError.scala`; `Credentials.from`; an `upload` overload on `PageOps` taking `UploadOptions`; the subcommand `env` of `scripts/mediawiki-container.sh`.
- **`Credentials` never prints a secret:** `toString` shows `***` for the password and the access token.

## File structure

Roots: `MAIN` = `core/src/main/scala/ua/org/wikimedia/mediawiki4s`, `TEST` = `core/src/test/scala/ua/org/wikimedia/mediawiki4s`, `RES` = `core/src/test/resources`, `KIT` = `testkit/src/main/scala/ua/org/wikimedia/mediawiki4s/testkit`.

| Path | Change | Responsibility |
|---|---|---|
| `docker/mediawiki/compose.yml` | create | one service: stock `mediawiki:1.43`, published on the loopback interface |
| `docker/mediawiki/setup.sh` | create | runs inside the container: install on SQLite, enable uploads, create the admin and the bot password, write the test environment |
| `scripts/mediawiki-container.sh` | create | `up`, `down`, `url`, `env` |
| `build.sbt` | modify | exclude the `Container` tag unless `MEDIAWIKI4S_CONTAINER=1` |
| `MAIN/session/CookieJar.scala` | create | cookies of one endpoint as a pure value |
| `MAIN/session/Credentials.scala` | create | `Credentials`, `fromEnv` |
| `MAIN/session/UserInfo.scala` | create | `UserInfo`, `RateLimit`, the `userinfo` request and its decoder |
| `MAIN/session/TokenWallet.scala` | create | tokens by type, fetched lazily, one fetch for concurrent callers |
| `MAIN/session/Session.scala` | create | the public `Session[F]` trait |
| `MAIN/session/SessionCore.scala` | create | login, logout, `assert`, token resolution, repair-once, `multiValueLimit` |
| `MAIN/api/Pipeline.scala` | modify | cookies and bearer header per attempt, token last, session actions, unpaced writes, dry run |
| `MAIN/api/ApiCall.scala` | modify | `ApiCall.mapError` |
| `MAIN/WikiConfig.scala` | modify | `assertAs`, `onDryRun`, `AssertAs`, `logDryRun` |
| `MAIN/WikiError.scala` | modify | `LoginFailed`, `ModuleError` |
| `MAIN/Wiki.scala` | modify | `session`, every request through `SessionCore`, `multiValueLimit`, `callUnpaced` |
| `MAIN/PageOps.scala` | modify | `save`, `edit`, `addSection`, two `upload`s |
| `MAIN/modules/Edit.scala` | create | `EditParams`, `Edit`, `EditError` |
| `MAIN/modules/Upload.scala` | create | `UploadParams`, `Upload`, `UploadOptions` |
| `MAIN/model/EditResult.scala`, `MAIN/model/UploadResult.scala` | create | `EditResult`; `UploadResult`, `UploadWarning` |
| `KIT/ScriptedBackend.scala` | modify | `Reply.jsonWithCookies`, `Step.user`, `Step.write` |
| `KIT/TestSession.scala` | create | scripted login, token and page-read steps; a logged-in test wiki |
| `RES/session/*.json`, `RES/edit/*.json`, `RES/upload/*.json`, `RES/errors/{badtoken,assertuserfailed,editconflict}.json` | create | hand-made shapes (session loss, conflicts and warnings cannot be recorded on demand); each shape is also checked against the container |
| `RES/paraminfo/{edit,upload,login,logout,tokens,userinfo}.json` | create (recorded from the container) | oracle input |
| `TEST/Container.scala`, `TEST/ContainerWiki.scala` | create | the tag; endpoint, loopback guard, credentials and a wiki for container specs |
| `TEST/session/*Spec.scala`, `TEST/api/PipelineSessionSpec.scala`, `TEST/modules/{Edit,Upload}Spec.scala`, `TEST/PageOpsWriteSpec.scala`, `TEST/PageOpsUploadSpec.scala`, `TEST/*ContainerSpec.scala` | create | the tests named in the tasks |
| `TEST/api/PipelineEncodingSpec.scala`, `TEST/api/PipelineSpec.scala`, `TEST/modules/BindingsOracleSpec.scala` | modify | new pipeline rules; oracle lines for the new requests |
| `CLAUDE.md`, `CONTRIBUTING.md` | modify | environment variables, the container, the rule on credentials and writes |

Shorthand used in the test steps: `ok` = `Reply.json("""{"batchcomplete":true}""")`; `err(code)` = `Reply.json(s"""{"errors":[{"code":"$code","text":"$code","module":"main"}]}""")`; `fx` = the value `TestSession.loggedIn(steps*)` returns (Task 6), with `fx.wiki`, `fx.backend`, `fx.time` and `fx.sent` (what was sent after the login). A step list in a test is the complete script: every test ends with `backend.assertExhausted()`.

---

### Task 1: Confirm the starting point

**Files:** none changed.

**Interfaces:**
- Consumes from Project 1: `Pipeline` (`run`, `encode`, `transport`, `fixedParams`, `NoMaxLagActions`), `ApiRuntime` (`unsafeCell`, `unsafeLimiter`, `monotonic`, `sleep`, `loop`), `WikiConfig.dryRun` and `writeInterval`, the closed `Wiki`, the `{Module}Params` convention under `modules/`, and the kit (`ScriptedBackend`, `Step`, `Reply`, `SentRequest`, `SentFile`, `VirtualTime`, `TestWiki`, `ParamInfoOracle`).
- Consumes from Project 2: `PageOps` with `text(title: String): F[Option[PageText]]`, `PageText(pageId, title, revId, timestamp, content)`, `PageResult`, and `private[mediawiki4s] def multiValueLimit: F[Int]` on `Wiki`.

- [ ] **Step 1:** Run each command; each must print at least one line.

```bash
M=core/src/main/scala/ua/org/wikimedia/mediawiki4s
git grep -n "def run(request: ApiRequest)" -- $M/api/Pipeline.scala
git grep -n "val NoMaxLagActions" -- $M/api/Pipeline.scala
git grep -n "def monotonic" -- $M/api/ApiRuntime.scala
git grep -nE "dryRun: Boolean|writeInterval: FiniteDuration" -- $M/WikiConfig.scala
git grep -n "final class PageOps" -- $M/PageOps.scala
git grep -n "def text(title: String): F\[Option\[PageText\]\]" -- $M/PageOps.scala
git grep -n -A6 "case class PageText" -- $M
git grep -n "sealed trait PageResult" -- $M/query
git grep -n "private\[mediawiki4s\] def multiValueLimit: F\[Int\]" -- $M/Wiki.scala
git grep -n "def pages: PageOps\[F\]" -- $M/Wiki.scala
ls testkit/src/main/scala/ua/org/wikimedia/mediawiki4s/testkit/{ScriptedBackend,VirtualTime,TestWiki,ParamInfoOracle}.scala
```

Expected: every `git grep` prints one or two matching lines (the `PageText` one also shows its five fields `pageId: Long`, `title: String`, `revId: Long`, `timestamp: Instant`, `content: String`); `ls` prints four paths. An empty result means Project 1 or 2 is not finished: stop and report which line is missing; do not create the missing piece here.

- [ ] **Step 2:** Run `git grep -n "pipeline\.run(" -- core/src/main/scala` and note every caller (expected: `Wiki.scala`, possibly files Project 2 added). Task 6 moves each of them to `SessionCore.execute`.
- [ ] **Step 3:** Run `git grep -n -B2 -A6 "pages.text(" -- core/src/test` and note the `Step.api(...)` parameter map and the reply Project 2's spec uses for `pages.text`. Task 9 wraps exactly that map as `TestSession.readText`. This plan assumes `action=query`, `prop=revisions`, `rvprop=content|ids|timestamp` (Project 2 sends prop values sorted), `rvslots=main`, `titles={title}`; if Project 2 scripts another map, Project 2's is used, and it is the only place of this plan that depends on it.
- [ ] **Step 4:** Run `sbt test scalafmtCheckAll`. Expected: all pass. Note the number of tests; no later task may lower it.
- [ ] **Step 5:** Run `docker compose version`. Expected: a version 2 line. Without Docker, Tasks 2 and 11 and every "container case" step cannot run: report it before starting.

### Task 2: The disposable MediaWiki container and the `Container` tag

**Files:**
- Create: `docker/mediawiki/compose.yml`, `docker/mediawiki/setup.sh`, `scripts/mediawiki-container.sh` (mode 755)
- Create: `TEST/Container.scala`, `TEST/ContainerWiki.scala`
- Modify: `build.sbt`
- Test: `TEST/ContainerWikiSpec.scala` (offline), `TEST/ContainerSmokeSpec.scala` (tagged)

**Interfaces:**
- Produces, for this plan and for Project 4:
  - `scripts/mediawiki-container.sh up` starts the container, installs the wiki once, and prints the endpoint; `down` removes container and data; `url` prints `http://localhost:${MEDIAWIKI4S_CONTAINER_PORT:-8080}/api.php`; `env` prints four `export` lines for `eval`: `MEDIAWIKI4S_CONTAINER=1`, `MEDIAWIKI4S_CONTAINER_URL`, `MEDIAWIKI4S_CONTAINER_BOT_USER=ExampleAdmin@ExampleBot`, `MEDIAWIKI4S_CONTAINER_BOT_PASSWORD`.
  - The wiki: MediaWiki 1.43, SQLite, site name `ExampleWiki`, script path empty (so the API is `/api.php`), uploads enabled, no login throttle; admin `ExampleAdmin` (sysop, bureaucrat); bot password `ExampleAdmin@ExampleBot` with the grants `basic,highvolume,editpage,createeditmovepage,uploadfile,uploadeditmovefile`. Anonymous reads work, so Project 4 needs no credentials for `paraminfo`.
  - `object Container extends Tag("ua.org.wikimedia.mediawiki4s.Container")`, excluded unless `MEDIAWIKI4S_CONTAINER=1`.
  ```scala
  object ContainerWiki:   // TEST, package ua.org.wikimedia.mediawiki4s
    val LoopbackHosts: Set[String] = Set("localhost", "127.0.0.1", "::1")
    def requireLoopback(endpoint: Uri): Uri        // IllegalStateException for any other host
    def endpoint: Uri                              // MEDIAWIKI4S_CONTAINER_URL, default http://localhost:8080/api.php, through requireLoopback
    def config: WikiConfig                         // endpoint, TestWiki.userAgent, maxLag = None, writeInterval = Duration.Zero
    def wiki(backend: Backend[Identity] = DefaultSyncBackend()): Wiki[Identity]
    def uniqueTitle(prefix: String): String        // s"$prefix ${System.nanoTime}"
  ```

- [ ] **Step 1: Write `docker/mediawiki/compose.yml`.**

```yaml
# A throw-away MediaWiki for the Container tests. All state lives in the container.
name: mediawiki4s-mediawiki
services:
  mediawiki:
    image: mediawiki:1.43
    ports:
      - "127.0.0.1:${MEDIAWIKI4S_CONTAINER_PORT:-8080}:80"
    volumes:
      - ./setup.sh:/setup.sh:ro
```

- [ ] **Step 2: Write `docker/mediawiki/setup.sh`** (runs as root inside the container; the image keeps MediaWiki in `/var/www/html` and gives `/var/www/data` to `www-data` for SQLite).

```bash
#!/usr/bin/env bash
# Installs the throw-away wiki. Run by scripts/mediawiki-container.sh up; does nothing the second time.
set -euo pipefail
cd /var/www/html
ENV_FILE=/var/www/data/mediawiki4s.env
[ -f "$ENV_FILE" ] && exit 0
secret() { php -r 'echo bin2hex(random_bytes(16));'; }   # 32 characters, the length a bot password needs
ADMIN_PASSWORD="$(secret)"
BOT_PASSWORD="$(secret)"
php maintenance/run.php install --dbtype=sqlite --dbpath=/var/www/data \
  --server="${MEDIAWIKI4S_SERVER:?}" --scriptpath="" --lang=en --pass="$ADMIN_PASSWORD" \
  ExampleWiki ExampleAdmin
cat >> LocalSettings.php <<'PHP'
$wgEnableUploads = true;
$wgPasswordAttemptThrottle = [];
PHP
php maintenance/run.php createBotPassword --appid ExampleBot \
  --grants basic,highvolume,editpage,createeditmovepage,uploadfile,uploadeditmovefile \
  ExampleAdmin "$BOT_PASSWORD"
chown -R www-data:www-data /var/www/data images cache
umask 077
cat > "$ENV_FILE" <<EOF
export MEDIAWIKI4S_CONTAINER=1
export MEDIAWIKI4S_CONTAINER_URL=${MEDIAWIKI4S_SERVER}/api.php
export MEDIAWIKI4S_CONTAINER_BOT_USER=ExampleAdmin@ExampleBot
export MEDIAWIKI4S_CONTAINER_BOT_PASSWORD=${BOT_PASSWORD}
EOF
```

- [ ] **Step 3: Write `scripts/mediawiki-container.sh`** (`set -euo pipefail`; `cd` to the repository root from `$0`; `PORT="${MEDIAWIKI4S_CONTAINER_PORT:-8080}"`; `compose() { docker compose -f docker/mediawiki/compose.yml "$@"; }`):
  - `up`: `compose up -d`; wait up to 60 s until `compose exec -T mediawiki curl -sS -o /dev/null http://localhost/` succeeds; `compose exec -T -e "MEDIAWIKI4S_SERVER=http://localhost:${PORT}" mediawiki bash /setup.sh`; fail unless `curl -fsS "${URL}?action=query&meta=siteinfo&format=json"` contains `"sitename"`; print the URL.
  - `down`: `compose down --volumes`. `url`: print the URL. `env`: `compose exec -T mediawiki cat /var/www/data/mediawiki4s.env`.
  - anything else: `usage: scripts/mediawiki-container.sh up|down|url|env` on stderr, exit status 2.
- [ ] **Step 4: Run it.**

```bash
scripts/mediawiki-container.sh up
curl -fsS "$(scripts/mediawiki-container.sh url)?action=query&meta=siteinfo&format=json&formatversion=2" \
  | python3 -c 'import json,sys; g=json.load(sys.stdin)["query"]["general"]; print(g["sitename"], g["generator"], g["scriptpath"] == "")'
scripts/mediawiki-container.sh env | cut -d= -f1
scripts/mediawiki-container.sh up        # a second run must not reinstall
```

Expected: the URL `http://localhost:8080/api.php`; `ExampleWiki MediaWiki 1.43.{n} True`; the four `export MEDIAWIKI4S_CONTAINER…` names; the second `up` prints the URL within seconds. If `install` or `createBotPassword` rejects an option, fix the script against the script's own `--help` inside the container, not by weakening a check.

- [ ] **Step 5: Write the failing tests.** `ContainerWikiSpec` (offline):
  - `"requireLoopback" should "accept only a loopback host"`: returns its argument for `uri"http://localhost:8080/api.php"`, `uri"http://127.0.0.1:8080/api.php"` and `uri"http://[::1]:8080/api.php"`; throws `IllegalStateException` for `uri"https://test.wikipedia.org/w/api.php"` and `uri"http://localhost.example.org/api.php"`.

  `ContainerSmokeSpec` (`taggedAs Container`):
  - `"the container" should "answer as a stock MediaWiki 1.43 named ExampleWiki"`: for `g = ContainerWiki.wiki().request(ApiRequest("query", "meta" -> Multi(Seq("siteinfo")))).body("query")("general")`: `g("sitename").str shouldBe "ExampleWiki"`; `g("generator").str should startWith("MediaWiki 1.43")`.
- [ ] **Step 6:** Run `sbt "core/testOnly *ContainerWikiSpec"`. Expected: does not compile (`ContainerWiki` not found).
- [ ] **Step 7:** Add the tag and `ContainerWiki`, and replace the body of `integrationSettings` in `build.sbt`:

```scala
// Live-API tests (Integration) and disposable-container tests (Container) run only on request.
lazy val integrationSettings = Seq(
  Test / testOptions ++= Seq(
    "MEDIAWIKI4S_INTEGRATION" -> "ua.org.wikimedia.mediawiki4s.Integration",
    "MEDIAWIKI4S_CONTAINER" -> "ua.org.wikimedia.mediawiki4s.Container"
  ).collect {
    case (variable, tag) if !sys.env.get(variable).contains("1") =>
      Tests.Argument(TestFrameworks.ScalaTest, "-l", tag)
  }
)
```

- [ ] **Step 8:** Run `sbt test scalafmtCheckAll`, then `eval "$(scripts/mediawiki-container.sh env)" && sbt "core/testOnly *ContainerSmokeSpec"`. Expected: offline, all pass and the smoke test is not run; with the environment, the smoke test runs and passes.
- [ ] **Step 9:** Run `git grep -nE "PASSWORD=[A-Za-z0-9]" -- docker scripts`. Expected: no output (no literal password).
- [ ] **Step 10:** Commit: `git add docker scripts build.sbt core/src/test && git commit -m "test: disposable MediaWiki 1.43 container and the Container tag"`.

### Task 3: `CookieJar`; cookies and the bearer header in the pipeline

**Files:**
- Create: `MAIN/session/CookieJar.scala`
- Modify: `MAIN/api/Pipeline.scala`, `KIT/ScriptedBackend.scala`
- Test: `TEST/session/CookieJarSpec.scala`, `TEST/api/PipelineSessionSpec.scala`

**Interfaces:**
- Produces:
  ```scala
  // package ua.org.wikimedia.mediawiki4s.session
  private[mediawiki4s] final case class CookieJar private (
      host: String, path: String, secure: Boolean, cookies: Map[String, CookieJar.Stored]):
    def updated(setCookie: Seq[String], now: Instant): CookieJar
    def header(now: Instant): Option[String]     // "a=1; b=2" in name order; None when no cookie is live
    def cleared: CookieJar
  private[mediawiki4s] object CookieJar:
    final case class Stored(value: String, expires: Option[Instant])
    def forEndpoint(endpoint: Uri): CookieJar    // host, path and scheme of the one URL this jar serves

  // class Pipeline, added (constructor unchanged)
  val cookies: Cell[F, CookieJar]                // starts as CookieJar.forEndpoint(config.endpoint)
  val bearer: Cell[F, Option[String]]            // starts as None

  // object Reply, added
  def jsonWithCookies(body: String, setCookie: String*): Reply   // HTTP 200, one Set-Cookie header per value
  ```
- What the jar honours. Each `Set-Cookie` value is parsed with sttp's `CookieWithMeta.parse`; a value it rejects, or one with an empty name, is skipped.
  - **Name and value:** one cookie per name; a later one replaces the earlier.
  - **Expiry:** `Max-Age` wins over `Expires`; the expiry is absolute from `now`. A `Max-Age` of zero or less, or an `Expires` not after `now`, removes the cookie of that name. A cookie is not sent once `now` has reached its expiry.
  - **`Domain`:** accepted when the endpoint host equals it or ends with `.` plus it (a leading dot is dropped, case is ignored); otherwise the cookie is ignored.
  - **`Path`:** accepted when it equals the endpoint path or is a prefix of it that ends at a `/`; otherwise ignored.
  - **`Secure`:** a secure cookie is ignored when the endpoint scheme is `http`.
  - **Not honoured:** `HttpOnly`, `SameSite`, `Partitioned`, name prefixes (`__Host-`), the public-suffix list, and two cookies of one name that differ by path or domain. None of these matters for one client talking to one URL.
- Pipeline: before every HTTP attempt it reads both cells and adds `Cookie: {header}` when the jar has one and `Authorization: Bearer {token}` when set; after every HTTP response, whatever its status, it stores the response's `Set-Cookie` headers with `Instant.now()`. Cookies are always on, with OAuth 2 as well.

- [ ] **Step 1: Write the failing tests.** `CookieJarSpec` (`jar` = `CookieJar.forEndpoint(uri"https://example.org/w/api.php")`, `t0` = `Instant.parse("2026-01-01T00:00:00Z")`, `set(values*)` = `jar.updated(values, t0)`):
  - `"CookieJar" should "return stored cookies in name order"`: `jar.header(t0) shouldBe None`; `set("b=2; path=/; HttpOnly", "a=1").header(t0) shouldBe Some("a=1; b=2")`.
  - `it should "replace a cookie of the same name"`: `set("a=1").updated(Seq("a=2"), t0).header(t0) shouldBe Some("a=2")`.
  - `it should "expire by Max-Age, which wins over Expires"`: for `j = set("s=1; Max-Age=60; Expires=Thu, 01 Jan 2026 01:00:00 GMT")`: `j.header(t0.plusSeconds(59)) shouldBe Some("s=1")`; `j.header(t0.plusSeconds(60)) shouldBe None`.
  - `it should "read the dashed Expires form MediaWiki sends"`: `set("s=1; expires=Thu, 01-Jan-2026 00:00:30 GMT").header(t0.plusSeconds(29)) shouldBe Some("s=1")`; at `plusSeconds(30)` it is `None`.
  - `it should "delete on Max-Age=0 and on an Expires in the past"`: `set("a=1", "b=2").updated(Seq("a=; Max-Age=0", "b=; Expires=Wed, 31 Dec 2025 23:59:00 GMT"), t0).header(t0) shouldBe None`.
  - `it should "accept its own domain and parent domains only"`: on `CookieJar.forEndpoint(uri"https://uk.example.org/w/api.php")`, the values `"a=1; Domain=.example.org"`, `"b=2; Domain=uk.example.org"`, `"c=3; Domain=other.org"`, `"d=4; Domain=ample.org"` give `Some("a=1; b=2")`.
  - `it should "accept a path that covers the endpoint"`: `set("a=1; Path=/w", "b=2; Path=/w/", "c=3; Path=/wiki", "d=4; Path=/w/api.php", "e=5; Path=/").header(t0) shouldBe Some("a=1; b=2; d=4; e=5")`.
  - `it should "ignore a secure cookie on a plain http endpoint"`: `CookieJar.forEndpoint(uri"http://localhost:8080/api.php").updated(Seq("s=1; Secure", "t=2"), t0).header(t0) shouldBe Some("t=2")`; `set("s=1; Secure").header(t0) shouldBe Some("s=1")`.
  - `it should "skip what cannot be parsed and what has no name"`: `set("", "=x", "a=1; Max-Age=abc", "b=2").header(t0) shouldBe Some("b=2")`.
  - `"cleared" should "drop every cookie and keep the endpoint"`: `set("a=1").cleared.updated(Seq("b=2"), t0).header(t0) shouldBe Some("b=2")`.

  `PipelineSessionSpec` (with its own copies of the `fixture`, `q` and `qStep` helpers that Project 1 defines inside `PipelineSpec`):
  - `"run" should "send back the cookies the wiki set"`: `qStep(Reply.jsonWithCookies("{}", "examplewiki_session=s1; path=/; HttpOnly"))`, `qStep(ok)`: `backend.sent(0).headers.get("cookie") shouldBe None`; `backend.sent(1).headers("cookie") shouldBe "examplewiki_session=s1"`.
  - `it should "keep a cookie that came with a 429 and send it on the retry"`: `qStep(Reply.status(429, "", Seq("Retry-After" -> "1", "Set-Cookie" -> "example-uniq=u1; Path=/")))`, `qStep(ok)`: `backend.sent(1).headers("cookie") shouldBe "example-uniq=u1"`.
  - `it should "send the bearer header on every request once set, together with cookies"`: after `pipeline.bearer.modify(_ => (Some("example-access-token"), ()))`, with `qStep(Reply.jsonWithCookies("{}", "example-uniq=u1"))`, `qStep(ok)`: `backend.sent.map(_.headers("authorization")) shouldBe Vector.fill(2)("Bearer example-access-token")`; `backend.sent(1).headers("cookie") shouldBe "example-uniq=u1"`.
  - `it should "keep the cookies of two pipelines apart"`: a second pipeline over its own backend sends no `cookie` header after the first one received a cookie.
- [ ] **Step 2:** Run `sbt "core/testOnly *CookieJarSpec *PipelineSessionSpec"`. Expected: does not compile (`CookieJar` not found).
- [ ] **Step 3:** Implement `CookieJar`, `Reply.jsonWithCookies`, the two cells and the two header rules.
- [ ] **Step 4:** Run `sbt test testkit/compile scalafmtCheckAll`. Expected: PASS (14 new tests).
- [ ] **Step 5:** Commit: `git add core testkit && git commit -m "feat: cookie jar and bearer header in the pipeline"`.

### Task 4: Pipeline rules for writes: token last, session actions, unpaced writes, dry run

**What Project 1 left here (added after its final review, 2026-12-01):**
- **An interim dry-run gate.** `Pipeline.run` fails a write inside `F` with an `IllegalStateException` while `config.dryRun` is set, before a permit is taken and before anything is sent; `PipelineSpec` pins it. This task replaces the gate and that test with the dry-run interpreter below; no write may be sent in between.
- **Retry waits are logged**, one INFO line per wait built by `Pipeline.retryNotice`; keep it for the repair-once retries this project adds, and never pass a token or a parameter value to it.
- **`ScriptedBackend.firstMismatch`** exists and `assertExhausted()` rethrows it, so a repair or conflict loop that swallows a mismatch is caught; end every new spec with `assertExhausted()`.
- **Permit order of a paced write (decide here).** Today a write that waits for `writeInterval` holds a permit of the main limiter while it sleeps, so with the default single permit every read of the same wiki stalls behind a paced write. Take the write permit and do the pacing wait first, and the main permit only around the send and its retry waits; reads never take the write permit, so the lock order stays single. Add a spec: with `maxConcurrent = 1`, a read issued while a write is waiting for pacing is sent before that write.

**Files:**
- Modify: `MAIN/api/Pipeline.scala`, `MAIN/WikiConfig.scala`
- Test: `TEST/api/PipelineEncodingSpec.scala`, `TEST/api/PipelineSpec.scala` (extend both)

**Interfaces:**
- Produces:
  ```scala
  // object Pipeline, added
  val SessionActions: Set[String] = Set("login", "clientlogin", "logout")
  val DryRunKey: String = "mediawiki4s-dryrun"
  def dryRunResponse(request: ApiRequest): ApiResponse   // body {"mediawiki4s-dryrun":{"action":"…"}}, no warnings, no continuation, batchComplete = true
  def isDryRun(response: ApiResponse): Boolean
  // class Pipeline, changed
  def run(request: ApiRequest, paced: Boolean = true): F[ApiResponse]
  // WikiConfig, one field added after onWarning
  onDryRun: ApiRequest => Unit = WikiConfig.logDryRun
  // object WikiConfig, added
  val logDryRun: ApiRequest => Unit   // System.Logger "ua.org.wikimedia.mediawiki4s", level INFO: the action and the parameter names, never a value
  ```
- Rules:
  - `encode`: a parameter named `token` is emitted last, after the fixed parameters. The failure for a `token = Some(t)` without a `token` parameter stays.
  - `transport`: `PostForm` also when `request.token` is defined or a parameter is named `token`.
  - `Promise-Non-Write-API-Action: true` is sent on a POST with `write = false` unless the action is in `SessionActions`.
  - `run(request, paced = false)` takes no permit of the write limiter, does not wait for `writeInterval` and does not move the time of the last write. It still holds a permit of the main limiter. For a request with `write = false`, `paced` changes nothing.
  - Dry run: when `config.dryRun` and `request.write`, `run` calls `config.onDryRun(request)` and returns `dryRunResponse(request)`. Nothing is encoded or sent, no permit is taken and no time passes.

- [ ] **Step 1: Write the failing tests.** In `PipelineEncodingSpec`:
  - `"encode" should "place the token after every other parameter"`: `encode(ApiRequest("edit", Vector("token" -> Single("t+\\"), "title" -> Single("A")), write = true, token = Some("csrf")), WikiConfig.forHost("example.org")).map(_._1) shouldBe Vector("action", "title", "format", "formatversion", "errorformat", "maxlag", "token")`.
  - `"transport" should "POST a request that carries a token"`: `t(ApiRequest("logout", Vector("token" -> Single("t+\\")), token = Some("csrf"))) shouldBe Transport.PostForm`.

  In `PipelineSpec` (`w` = `ApiRequest("purge", Vector("titles" -> Multi(Seq("A"))), write = true)`, `wStep` = `Step.api("action" -> "purge", "titles" -> "A")(ok)`):
  - `"run" should "not promise a non-write for login, clientlogin and logout"`: for each `a` in `Pipeline.SessionActions`, script `Step.api("action" -> a)(ok)`; after `run(ApiRequest(a, post = true))`: `sent.method shouldBe "POST"`; `sent.headers.get("promise-non-write-api-action") shouldBe None`.
  - `it should "not space unpaced writes, and space the next paced one from the last paced one"`: four `wStep`; `run(w)`, `run(w, paced = false)`, `run(w, paced = false)`, `run(w)`: `time.slept shouldBe Vector(10.seconds)`.
  - `it should "not send a write in a dry run, report it and let reads through"`: `config.copy(dryRun = true, onDryRun = seen += _)`, script `qStep(ok)` only; `val r = run(ApiRequest("edit", Vector("title" -> Single("A")), write = true, token = Some("csrf")))`: `Pipeline.isDryRun(r) shouldBe true`; `r.body(Pipeline.DryRunKey)("action").str shouldBe "edit"`; `seen.map(_.action) shouldBe List("edit")`; `backend.sent shouldBe empty`; `time.slept shouldBe empty`. Then `Pipeline.isDryRun(run(q)) shouldBe false` and `backend.sent should have size 1`.
  - `"logDryRun" should "be the default and not throw"`: `WikiConfig.forHost("example.org").onDryRun(w)` returns.
- [ ] **Step 2:** Run `sbt "core/testOnly *PipelineEncodingSpec *PipelineSpec"`. Expected: does not compile (`paced`, `onDryRun`, `SessionActions` missing).
- [ ] **Step 3:** Implement the rules.
- [ ] **Step 4:** Run `sbt test scalafmtCheckAll`. Expected: PASS, including Project 1's `"POST a non-write with the promise header and a write without it"` unchanged.
- [ ] **Step 5:** Commit: `git add core && git commit -m "feat: token placement, session actions, unpaced writes and the dry-run gate"`.

### Task 5: `Credentials`, `UserInfo`, `LoginFailed`, `TokenWallet`

**Files:**
- Create: `MAIN/session/Credentials.scala`, `MAIN/session/UserInfo.scala`, `MAIN/session/TokenWallet.scala`, `RES/session/userinfo.json`, `RES/session/userinfo_anon.json`
- Modify: `MAIN/WikiError.scala`
- Test: `TEST/session/CredentialsSpec.scala`, `TEST/session/UserInfoSpec.scala`, `TEST/session/TokenWalletSpec.scala`

**Interfaces:**
- Produces:
  ```scala
  // package ua.org.wikimedia.mediawiki4s.session
  enum Credentials:                                   // verbatim from the spec
    case BotPassword(user: String, password: String)
    case OAuth2(accessToken: String)
    override def toString: String                     // "BotPassword(ExampleAdmin@ExampleBot, ***)", "OAuth2(***)"
  object Credentials:
    def from(env: Map[String, String]): Option[Credentials]
    def fromEnv: Option[Credentials]                  // from(sys.env)

  final case class RateLimit(hits: Int, seconds: Int)
  final case class UserInfo(
      id: Long, name: String, anonymous: Boolean,
      groups: Set[String], rights: Set[String],
      rateLimits: Map[String, Map[String, RateLimit]]):   // action -> limit group -> limit
    def hasRight(right: String): Boolean
    def highLimits: Boolean                           // hasRight("apihighlimits")
  object UserInfo:
    private[mediawiki4s] val request: ApiRequest        // query, meta=userinfo, uiprop=groups|rights|ratelimits
    private[mediawiki4s] def decode(response: ApiResponse): UserInfo

  private[mediawiki4s] final class TokenWallet[F[_]](
      fetch: String => F[String], runtime: ApiRuntime[F], monad: MonadError[F]):
    def get(tokenType: String): F[String]
    def invalidate(tokenType: String, stale: String): F[Unit]   // forgets the token only while it still equals `stale`
    def clear: F[Unit]

  // package ua.org.wikimedia.mediawiki4s, in WikiError.scala
  final case class LoginFailed(result: String, reason: Option[String])
      extends WikiError(s"login failed: $result${reason.fold("")(": " + _)}")
  ```
- `Credentials.from`: a value that is absent or blank is unset. Both `MEDIAWIKI4S_BOT_USER` and `MEDIAWIKI4S_BOT_PASSWORD` set gives `BotPassword`; otherwise `MEDIAWIKI4S_OAUTH2_TOKEN` set gives `OAuth2`; otherwise `None`.
- `UserInfo.decode` reads `query.userinfo`: `anonymous` is true when `anon` is true; `groups` and `rights` absent give empty sets; `ratelimits` that is not an object gives an empty map.
- `TokenWallet`: a `Cell[F, Map[String, String]]` plus a one-permit `Limiter`. `get` returns the cached token without the permit; otherwise, inside the permit, it looks again and fetches only if the token is still absent. A failed fetch caches nothing.

- [ ] **Step 1: Create the fixtures.**

```json
// RES/session/userinfo.json
{"batchcomplete":true,"query":{"userinfo":{"id":1,"name":"ExampleAdmin","groups":["*","user","sysop"],"rights":["read","edit","upload","writeapi","apihighlimits"],"ratelimits":{"edit":{"user":{"hits":90,"seconds":60}}}}}}
// RES/session/userinfo_anon.json
{"batchcomplete":true,"query":{"userinfo":{"id":0,"name":"192.0.2.1","anon":true,"groups":["*"],"rights":["read","edit"],"ratelimits":{}}}}
```

- [ ] **Step 2: Write the failing tests.** `CredentialsSpec`:
  - `"Credentials.from" should "prefer a complete bot password, then the OAuth 2 token"`: with all three variables set, `Some(BotPassword("ExampleAdmin@ExampleBot", "not-a-real-password"))`; with only `MEDIAWIKI4S_OAUTH2_TOKEN -> "example-access-token"`, `Some(OAuth2("example-access-token"))`; with `MEDIAWIKI4S_BOT_USER` alone plus the token, the `OAuth2`; with `MEDIAWIKI4S_BOT_USER -> "x", MEDIAWIKI4S_BOT_PASSWORD -> "  "` and with `Map.empty`, `None`.
  - `"Credentials" should "never print a secret"`: `BotPassword("ExampleAdmin@ExampleBot", "not-a-real-password").toString shouldBe "BotPassword(ExampleAdmin@ExampleBot, ***)"`; `OAuth2("example-access-token").toString shouldBe "OAuth2(***)"`; `s"${Option(OAuth2("example-access-token"))}" should not include "example-access-token"`.

  `UserInfoSpec`:
  - `"UserInfo.decode" should "read identity, groups, rights and rate limits"`: the `userinfo` fixture gives `UserInfo(1, "ExampleAdmin", false, Set("*", "user", "sysop"), Set("read", "edit", "upload", "writeapi", "apihighlimits"), Map("edit" -> Map("user" -> RateLimit(90, 60))))`, and `highLimits shouldBe true`.
  - `it should "mark an anonymous user"`: the `userinfo_anon` fixture gives `(id, name, anonymous, highLimits, rateLimits) shouldBe (0, "192.0.2.1", true, false, Map.empty)`.
  - `it should "tolerate absent groups, rights and rate limits"`: `{"query":{"userinfo":{"id":2,"name":"ExampleUser"}}}` gives empty sets and an empty map.
  - `"UserInfo.request" should "be a meta-only query"`: `UserInfo.request shouldBe ApiRequest("query", "meta" -> Multi(Seq("userinfo")), "uiprop" -> Multi(Seq("groups", "rights", "ratelimits")))`.
  - `"LoginFailed" should "say why"`: `LoginFailed("Failed", Some("Incorrect password")).getMessage shouldBe "login failed: Failed: Incorrect password"`; `LoginFailed("NeedToken", None).getMessage shouldBe "login failed: NeedToken"`.

  `TokenWalletSpec` (`wallet(fetch)` on `Identity` with `ApiRuntime.identityRuntime`; `calls` records the types fetched; the fetch returns `s"$tokenType-${calls.size}+\\"`):
  - `"get" should "fetch lazily, once per type"`: nothing is fetched at construction; `get("csrf")` twice gives `"csrf-1+\\"` both times; `get("rollback") shouldBe "rollback-2+\\"`; `calls shouldBe Vector("csrf", "rollback")`.
  - `"invalidate" should "forget a token only while it is the stale one"`: after `get("csrf")`, `invalidate("csrf", "other+\\")` then `get("csrf")` fetches nothing; `invalidate("csrf", "csrf-1+\\")` then `get("csrf") shouldBe "csrf-2+\\"`.
  - `"clear" should "forget every token"`: after two types and `clear`, both are fetched again.
  - `"get" should "not cache a failed fetch"`: a fetch that fails once with `ApiError("readapidenied", "x")` and then succeeds: the first `get` throws it, the second returns the token.
  - `it should "serve concurrent callers with one fetch"` (on `Future`, `ApiRuntime.futureRuntime`): the fetch counts its calls and completes from a `Promise` the test completes after 8 `get("csrf")` calls have been started: all 8 results are equal and `fetchCount shouldBe 1`.
- [ ] **Step 3:** Run `sbt "core/testOnly *CredentialsSpec *UserInfoSpec *TokenWalletSpec"`. Expected: does not compile.
- [ ] **Step 4:** Implement the three files and `LoginFailed`.
- [ ] **Step 5:** Run `sbt test scalafmtCheckAll`. Expected: PASS (12 new tests).
- [ ] **Step 6:** Commit: `git add core && git commit -m "feat: credentials from the environment, UserInfo and the token wallet"`.

### Task 6: `Session`: login, identity, `assert`, OAuth 2, logout, `multiValueLimit`

**Files:**
- Create: `MAIN/session/Session.scala`, `MAIN/session/SessionCore.scala`, `KIT/TestSession.scala`
- Modify: `MAIN/Wiki.scala`, `MAIN/WikiConfig.scala`, `KIT/ScriptedBackend.scala`, `TEST/ContainerWiki.scala`, and every file Task 1, Step 2 listed
- Test: `TEST/session/SessionSpec.scala`, `TEST/SessionContainerSpec.scala`

**Interfaces:**
- Consumes: `Pipeline.run`, `cookies`, `bearer`, `SessionActions` (Tasks 3, 4); `Credentials`, `UserInfo`, `TokenWallet`, `LoginFailed` (Task 5).
- Produces:
  ```scala
  // session/Session.scala, verbatim from the spec
  trait Session[F[_]]:
    def login(credentials: Credentials): F[UserInfo]
    def userInfo: F[UserInfo]
    def token(tokenType: String): F[String]
    def logout: F[Unit]

  // session/SessionCore.scala
  private[mediawiki4s] final class SessionCore[F[_]](
      config: WikiConfig, pipeline: Pipeline[F], runtime: ApiRuntime[F], monad: MonadError[F])
      extends Session[F]:
    def execute(request: ApiRequest, paced: Boolean = true): F[ApiResponse]
    def multiValueLimit: F[Int]                  // 500 when the logged-in user has apihighlimits, else 50; no request
  private[mediawiki4s] object SessionCore:
    final case class State(
        credentials: Option[Credentials] = None, user: Option[UserInfo] = None, generation: Long = 0)
    val loginTokenRequest: ApiRequest            // query, meta=tokens, type=login
    def loginRequest(user: String, password: String, token: String): ApiRequest   // login, lgname, lgpassword, lgtoken; post = true
    def tokenRequest(tokenType: String): ApiRequest                               // query, meta=tokens, type={tokenType}
    def logoutRequest(token: String): ApiRequest                                  // logout, token; post = true

  // WikiConfig.scala
  enum AssertAs(val value: String):
    case User extends AssertAs("user")
    case Bot extends AssertAs("bot")
  // WikiConfig, one field added after onDryRun
  assertAs: AssertAs = AssertAs.User

  // Wiki, added or changed
  def session: Session[F]
  private[mediawiki4s] def core: SessionCore[F]
  private[mediawiki4s] def multiValueLimit: F[Int]   // now core.multiValueLimit

  // testkit
  object Step:                                     // added; a pair given by the caller replaces a default of the same name
    def user(params: (String, String)*)(reply: Reply): Step     // Step.api plus assert=user
    def write(params: (String, String)*)(reply: Reply): Step    // Step.user plus token=TestSession.CsrfToken
  object TestSession:
    val BotUser = "ExampleAdmin@ExampleBot"
    val Password = "not-a-real-password"
    val credentials: Credentials.BotPassword
    val LoginToken = "login-1+\\"
    val CsrfToken = "csrf-1+\\"
    val SessionCookie = "examplewiki_session=s1"
    val user: UserInfo                             // the value the userinfo fixture of Task 5 decodes to
    def userInfoJson(user: UserInfo = user): String
    def login(user: UserInfo = user): Seq[Step]    // the three steps below
    def csrf(token: String = CsrfToken): Step      // Step.user(action=query, meta=tokens, type=csrf) answering that token as query.tokens.csrftoken
    def loggedIn(steps: Step*): LoggedIn           // TestWiki.config
    def loggedIn(config: WikiConfig)(steps: Step*): LoggedIn
  final case class LoggedIn(
      wiki: Wiki[Identity], backend: ScriptedBackend[Identity], time: VirtualTime[Identity]):
    def sent: Vector[SentRequest]                  // backend.sent without the three login requests
  ```
- `TestSession.login` is exactly:
  1. `Step.api("action" -> "query", "meta" -> "tokens", "type" -> "login")` answering `Reply.jsonWithCookies("""{"batchcomplete":true,"query":{"tokens":{"logintoken":"login-1+\\"}}}""", "examplewiki_session=s1; path=/; HttpOnly")`;
  2. `Step.api("action" -> "login", "lgname" -> BotUser, "lgpassword" -> Password, "lgtoken" -> LoginToken)` answering `{"login":{"result":"Success","lguserid":1,"lgusername":"ExampleAdmin"}}`;
  3. `Step.api("action" -> "query", "meta" -> "userinfo", "uiprop" -> "groups|rights|ratelimits")` answering `userInfoJson(user)`.

  `loggedIn` builds `ScriptedBackend.sync((login() ++ steps)*)`, a `VirtualTime[Identity]` and `Wiki(config, backend)(using time)`, and calls `wiki.session.login(credentials)`. `csrf` and `userInfoJson` build their JSON with ujson, so the backslash of a token is escaped.
- Rules of `SessionCore` in this task (Task 7 adds token resolution and repair to `execute`):
  - **State** is one `Cell[F, State]`; a one-permit `Limiter` (the login limiter) serialises logins and the reset of `logout`. It is not re-entrant: the public `login` takes it and runs an inner login body. Nothing is requested at construction.
  - **`execute`** adds `assert={config.assertAs.value}` when `state.credentials` is defined, the action is not in `Pipeline.SessionActions` and the request has no `assert` parameter of its own; then `pipeline.run(request, paced)`.
  - **`login(BotPassword(user, password))`:** set `credentials = Some(…)`, `user = None`, `bearer = None`, clear the wallet; `pipeline.run(loginTokenRequest)` and read `query.tokens.logintoken`; `pipeline.run(loginRequest(user, password, token))` and read `login.result`. Any result but `Success` fails with `LoginFailed(result, reason)`, where `reason` is `login.reason` when it is a string, else its `text` member. Then `pipeline.run(UserInfo.request)`: an anonymous user, or a name other than `login.lgusername`, fails with `LoginFailed("NoSession", Some(s"the wiki reports ${info.name}"))`. On success set `user = Some(info)` and add 1 to `generation`. Cookies are kept across a login.
  - **`login(OAuth2(token))`:** set `credentials`, `user = None`, `bearer = Some(token)`, clear the wallet; `pipeline.run(UserInfo.request)`; an anonymous user fails with `LoginFailed("NoSession", …)`; otherwise as above. No `action=login` is sent.
  - **A failed login leaves `credentials` set**, so later requests still carry `assert`.
  - **`userInfo`:** the stored user when there is one; otherwise `execute(UserInfo.request)` decoded, not stored.
  - **`token(tokenType)`:** `wallet.get(tokenType)`; the wallet's fetch is `execute(tokenRequest(tokenType))` reading `query.tokens.{tokenType}token`, and fails with `DecodeError` when that member is absent.
  - **`logout`:** with `BotPassword` credentials, `token("csrf")` first, outside the login limiter, then inside it `pipeline.run(logoutRequest(token))`; with `OAuth2` or none, no request. Afterwards, also when a request failed (its failure is then the result): `State(generation = generation + 1)`, `bearer = None`, cookies cleared, wallet cleared.
  - **`Wiki`:** `request`, `call`, both `pager`s and the callers found in Task 1 send through `core.execute`.

- [ ] **Step 1: Write the failing tests.** `SessionSpec` (`q` = `ApiRequest("query", "list" -> Single("allpages"))`; `qUser` = `Step.user("action" -> "query", "list" -> "allpages")(ok)`; `qAnon` = `Step.api("action" -> "query", "list" -> "allpages")(ok)`; `wiki(steps*)` = an anonymous `Wiki(TestWiki.config, ScriptedBackend.sync(steps*))(using VirtualTime[Identity])`):
  - `"login" should "fetch a login token, post the bot password with the session cookie and verify the identity"`: `wiki((TestSession.login())*)`: `wiki.session.login(TestSession.credentials) shouldBe TestSession.user`; `backend.sent.map(_.method) shouldBe Vector("GET", "POST", "GET")`; `backend.sent(1).headers("cookie") shouldBe TestSession.SessionCookie`; `backend.sent(1).uri should not include "lgpassword"`; `backend.sent(1).headers.get("promise-non-write-api-action") shouldBe None`.
  - `it should "send no maxlag on any of its three requests"`: the same script on `TestWiki.config.copy(maxLag = Some(5))` passes (a `maxlag` parameter would break the exact maps).
  - `it should "fail with LoginFailed on a result other than Success, in both shapes of reason"`: the login step answering `{"login":{"result":"Failed","reason":{"code":"wrongpassword","text":"Incorrect username or password entered."}}}` gives `intercept[LoginFailed]` with `(result, reason) shouldBe ("Failed", Some("Incorrect username or password entered."))`; answering `{"login":{"result":"Aborted","reason":"Not allowed"}}` gives `("Aborted", Some("Not allowed"))`; answering `{"login":{"result":"NeedToken","token":"x"}}` gives `("NeedToken", None)`. In each case only two requests were sent.
  - `it should "fail when the wiki still reports an anonymous user"`: the third step answering the `userinfo_anon` fixture: `intercept[LoginFailed](…).result shouldBe "NoSession"`.
  - `it should "keep asserting after a failed login"`: the failed script above followed by `qUser`: after the `LoginFailed`, `wiki.request(q)` succeeds.
  - `"a logged-in wiki" should "add assert=user to its requests"`: `fx = TestSession.loggedIn(qUser)`; `fx.wiki.request(q)` succeeds.
  - `it should "send assert=bot when configured"`: `TestSession.loggedIn(TestWiki.config.copy(assertAs = AssertAs.Bot))(Step.api("action" -> "query", "list" -> "allpages", "assert" -> "bot")(ok))`.
  - `it should "leave a caller's own assert alone"`: `TestSession.loggedIn(Step.api("action" -> "query", "assert" -> "anon")(ok))`; `fx.wiki.request(ApiRequest("query", "assert" -> Single("anon")))` succeeds.
  - `"an anonymous wiki" should "add no assert"`: `wiki(qAnon)`; the request succeeds; `wiki.multiValueLimit shouldBe 50`.
  - `"login with OAuth 2" should "send the bearer header on every request, return cookies and verify the identity"`: `wiki(Step.api("action" -> "query", "meta" -> "userinfo", "uiprop" -> "groups|rights|ratelimits")(Reply.jsonWithCookies(TestSession.userInfoJson(), "example-uniq=u1")), qUser)`: `wiki.session.login(Credentials.OAuth2("example-access-token")) shouldBe TestSession.user`; after `wiki.request(q)`: `backend.sent.map(_.headers("authorization")) shouldBe Vector.fill(2)("Bearer example-access-token")`; `backend.sent(1).headers("cookie") shouldBe "example-uniq=u1"`.
  - `it should "fail with LoginFailed when the token gives an anonymous user"`: the step answering `userinfo_anon`: `result shouldBe "NoSession"`.
  - `"userInfo" should "return the stored identity without a request when logged in"`: `TestSession.loggedIn()`: `fx.wiki.session.userInfo shouldBe TestSession.user`; `fx.sent shouldBe empty`.
  - `it should "ask the wiki when anonymous"`: `wiki(Step.api("action" -> "query", "meta" -> "userinfo", "uiprop" -> "groups|rights|ratelimits")(Reply.fixture("/session", "userinfo_anon")))`: `wiki.session.userInfo.anonymous shouldBe true`.
  - `"multiValueLimit" should "be 500 with apihighlimits and 50 without"`: `TestSession.loggedIn().wiki.multiValueLimit shouldBe 500`; a `wiki(…)` scripted with `TestSession.login(TestSession.user.copy(rights = Set("read", "edit")))` and logged in gives `50`.
  - `"token" should "fetch once and return the cached token"`: `TestSession.loggedIn(TestSession.csrf())`: `token("csrf")` twice gives `TestSession.CsrfToken`; `fx.sent should have size 1`; `fx.sent.head.method shouldBe "GET"`.
  - `it should "fail with DecodeError when the wiki returns no token of that type"`: `Step.user("action" -> "query", "meta" -> "tokens", "type" -> "nosuch")(ok)`: `a[DecodeError] should be thrownBy fx.wiki.session.token("nosuch")`.
  - `"logout" should "post the csrf token without assert, then forget the user, the token and the cookies"`: `TestSession.loggedIn(TestSession.csrf(), Step.api("action" -> "logout", "token" -> TestSession.CsrfToken)(Reply.json("{}")), qAnon)`: after `logout` and `request(q)`: `fx.sent(1).method shouldBe "POST"`; `fx.sent(2).headers.get("cookie") shouldBe None`; `fx.wiki.multiValueLimit shouldBe 50`.
  - `it should "send nothing with OAuth 2 and when not logged in, and drop the bearer header"`: after the OAuth login above and `logout`, a `qAnon` request has no `authorization` header; on a fresh `wiki()` `logout` sends nothing.
  - `it should "forget the session even when the logout request fails"`: the logout step answering `err("permissiondenied")`: `logout` throws `ApiError`; the following `qAnon` request succeeds.

  `SessionContainerSpec` (`taggedAs Container`; add to `ContainerWiki`: `def credentials: Credentials.BotPassword`, built from `MEDIAWIKI4S_CONTAINER_BOT_USER` and `MEDIAWIKI4S_CONTAINER_BOT_PASSWORD`, `IllegalStateException` naming the variable that is unset; and `def loggedIn(backend: Backend[Identity] = DefaultSyncBackend()): Wiki[Identity]`):
  - `"login" should "succeed with the bot password and report rights"`: `info = wiki.session.login(ContainerWiki.credentials)`: `(info.name, info.anonymous, info.highLimits) shouldBe ("ExampleAdmin", false, true)`; `wiki.multiValueLimit shouldBe 500`; `wiki.request(ApiRequest("query", "meta" -> Multi(Seq("siteinfo"))))` succeeds (the wiki accepts `assert=user`).
  - `it should "fail with LoginFailed on a wrong password"`: `intercept[LoginFailed](wiki.session.login(Credentials.BotPassword(ContainerWiki.credentials.user, "0" * 32)))` has `result shouldBe "Failed"` and `reason` defined.
  - `"logout" should "leave an anonymous session"`: after login and `logout`, `wiki.session.userInfo.anonymous shouldBe true`.
- [ ] **Step 2:** Run `sbt "core/testOnly *SessionSpec"`. Expected: does not compile (`Session`, `TestSession` not found).
- [ ] **Step 3:** Implement `Session`, `SessionCore`, `AssertAs` and `assertAs`, the `Wiki` changes and the kit additions.
- [ ] **Step 4:** Run `git grep -n "pipeline\.run(" -- core/src/main/scala`. Expected: only lines in `session/SessionCore.scala`.
- [ ] **Step 5:** Run `sbt test testkit/compile scalafmtCheckAll`. Expected: PASS (19 new offline tests), no test of Projects 1 and 2 changed.
- [ ] **Step 6:** Run `eval "$(scripts/mediawiki-container.sh env)" && sbt "core/testOnly *SessionContainerSpec"`. Expected: 3 tests pass. If the wrong-password case reports another `result` or a `reason` of another shape, correct the decoder and the offline case to what the wiki sends.
- [ ] **Step 7:** Commit: `git add core testkit && git commit -m "feat: session with bot-password and OAuth 2 login, assert and logout"`.

### Task 7: Token resolution and repair-once

**Files:**
- Modify: `MAIN/session/SessionCore.scala`
- Create: `RES/errors/badtoken.json`, `RES/errors/assertuserfailed.json`
- Test: `TEST/session/SessionRepairSpec.scala`, `TEST/RepairContainerSpec.scala`

**Interfaces:**
- Consumes: Task 6.
- Produces: `val AssertFailures: Set[String] = Set("assertuserfailed", "assertbotfailed", "assertnameduserfailed")` in `object SessionCore`, and the complete `execute`:

  ```
  execute(request, paced):
    if config.dryRun and request.write: return pipeline.run(request, paced)     # no token, no assert, nothing sent
    attempt(request, paced, tokenRepaired = false, loginRepaired = false)

  attempt(request, paced, tokenRepaired, loginRepaired):
    state  <- cell.get
    token  <- for a request.token = Some(type): wallet.get(type)                # outside any pipeline permit
    result <- pipeline.run(request with assert (Task 6) and with param("token", Single(token)), paced)
    on ApiError(code = "badtoken") when request.token is defined and not tokenRepaired:
        wallet.invalidate(type, token); attempt(request, paced, true, loginRepaired)
    on ApiError(code in AssertFailures) when not loginRepaired and state.credentials is a BotPassword:
        relogin(state.generation); attempt(request, paced, tokenRepaired, true)
    on anything else: the failure, unchanged

  relogin(generation): inside the login limiter:
    if the state's generation is no longer `generation`: nothing (another caller logged in meanwhile)
    else the inner login body of Task 6 with the stored BotPassword (not the public `login`: the limiter is held)
  ```
- Invariants: no code holds a pipeline permit while it asks for a token or logs in (the order is always wallet permit, login permit, pipeline permit); a login clears the wallet, so the request sent after a new login carries a fresh token; with `OAuth2` credentials a failed assertion is not repaired.

- [ ] **Step 1: Create the fixtures.**

```json
// RES/errors/badtoken.json
{"errors":[{"code":"badtoken","text":"Invalid CSRF token.","module":"edit"}],"servedby":"mw-api-example"}
// RES/errors/assertuserfailed.json
{"errors":[{"code":"assertuserfailed","text":"You are no longer logged in, so the action could not be completed.","module":"main"}],"servedby":"mw-api-example"}
```

- [ ] **Step 2: Write the failing tests** (`e` = `ApiRequest("edit", Vector("title" -> Single("A"), "appendtext" -> Single("x")), write = true, token = Some("csrf"))`; `eStep(reply, token = TestSession.CsrfToken)` = `Step.write("action" -> "edit", "title" -> "A", "appendtext" -> "x", "token" -> token)(reply)`; `badtoken`, `lost` = `Reply.fixture("/errors", "badtoken" | "assertuserfailed")`; `edits(fx)` = `fx.sent.count(_.params.get("action").contains("edit"))`):
  - `"a request with a token type" should "fetch the token once, send it in the POST body and reuse it"`: `TestSession.loggedIn(TestSession.csrf(), eStep(ok), eStep(ok))`, two `request(e)`: `fx.sent.map(_.method) shouldBe Vector("GET", "POST", "POST")`; `fx.sent(1).uri should not include "token"`; `fx.time.slept shouldBe Vector(10.seconds)`.
  - `it should "send no maxlag with the token query"`: on `TestWiki.config.copy(maxLag = Some(5))`: `TestSession.csrf()` unchanged, then `Step.write("action" -> "edit", "title" -> "A", "appendtext" -> "x", "maxlag" -> "5")(ok)`.
  - `"badtoken" should "refresh the token and send the request again, once"`: `csrf("stale+\\")`, `eStep(badtoken, "stale+\\")`, `csrf("csrf-2+\\")`, `eStep(ok, "csrf-2+\\")`: `request(e)` succeeds; a later `token("csrf") shouldBe "csrf-2+\\"`.
  - `it should "fail with the second badtoken in a row and stop"`: `csrf("t1+\\")`, `eStep(badtoken, "t1+\\")`, `csrf("t2+\\")`, `eStep(badtoken, "t2+\\")`: `intercept[ApiError](request(e)).code shouldBe "badtoken"`; `fx.sent should have size 4`.
  - `"a lost session" should "log in again once, fetch a fresh token and send the request again"`: `TestSession.csrf()`, `eStep(lost)`, the three `TestSession.login()` steps, `csrf("csrf-2+\\")`, `eStep(ok, "csrf-2+\\")`: `request(e)` succeeds; `edits(fx) shouldBe 2`.
  - `it should "fail with LoginFailed when the new login fails, and never go on anonymously"`: `TestSession.csrf()`, `eStep(lost)`, the login-token step, the login step answering `{"login":{"result":"Failed","reason":"x"}}`, then `Step.user("action" -> "query", "list" -> "allpages")(lost)`, the login-token step and the same failing login step: `request(e)` throws `LoginFailed`; then `request(q)` throws `LoginFailed` as well, having been sent with `assert=user`.
  - `it should "fail a second lost session in a row with the ApiError"`: `TestSession.csrf()`, `eStep(lost)`, the three login steps, `csrf("csrf-2+\\")`, `eStep(lost, "csrf-2+\\")`: `intercept[ApiError](request(e)).code shouldBe "assertuserfailed"`; `edits(fx) shouldBe 2`.
  - `it should "be repaired for assertbotfailed and assertnameduserfailed too"`: the "log in again once" script with `err("assertbotfailed")`, then with `err("assertnameduserfailed")`, in place of `lost`.
  - `it should "not be repaired with OAuth 2"`: after the OAuth login of Task 6: `TestSession.csrf()`, `eStep(lost)`: `intercept[ApiError](request(e)).code shouldBe "assertuserfailed"`; one edit was sent.
  - `it should "repair a read as well"`: `Step.user("action" -> "query", "list" -> "allpages")(lost)`, the three login steps, `Step.user("action" -> "query", "list" -> "allpages")(ok)`.
  - `"a write whose response is lost" should "surface the failure and not be sent again"`: `TestSession.csrf()`, `eStep(Reply.fail(new java.io.IOException("read timed out")))`: `request(e)` throws `sttp.client4.SttpClientException`; `edits(fx) shouldBe 1`.
  - `"two concurrent writers" should "share one token fetch"`: `backend = ScriptedBackend.future((TestSession.login() ++ Seq(TestSession.csrf(), eStep(ok), eStep(ok)))*)`, `wiki = Wiki(TestWiki.config, backend)(using VirtualTime[Future])`; after `login`, `Await.result(Future.sequence(Seq(wiki.request(e), wiki.request(e))), 5.seconds)` succeeds; `backend.assertExhausted()`.
  - `"a dry-run write" should "fetch no token and send nothing"`: `TestSession.loggedIn(TestWiki.config.copy(dryRun = true))()`: `Pipeline.isDryRun(fx.wiki.request(e)) shouldBe true`; `fx.sent shouldBe empty`.

  `RepairContainerSpec` (`taggedAs Container`). `TamperOnce`, private to the spec, extends `sttp.client4.wrappers.DelegateBackend` over `DefaultSyncBackend()`: it counts the requests whose URI contains `type=csrf` and replaces the body of the first such response by `{"batchcomplete":true,"query":{"tokens":{"csrftoken":"stale+\\"}}}`.
  - `"badtoken" should "be repaired against a real wiki"`: `wiki = ContainerWiki.loggedIn(tamper)`; `wiki.request(ApiRequest("edit", Vector("title" -> Single(ContainerWiki.uniqueTitle("Repair")), "text" -> Single("x")), write = true, token = Some("csrf"))).body("edit")("result").str shouldBe "Success"`; `tamper.csrfFetches shouldBe 2`.
- [ ] **Step 3:** Run `sbt "core/testOnly *SessionRepairSpec"`. Expected: FAIL (the first case fails inside the pipeline with `IllegalArgumentException`: the token is not resolved).
- [ ] **Step 4:** Implement `execute` as specified.
- [ ] **Step 5:** Run `sbt test scalafmtCheckAll`, then `eval "$(scripts/mediawiki-container.sh env)" && sbt "core/testOnly *RepairContainerSpec"`. Expected: 13 new offline tests and the container test pass.
- [ ] **Step 6:** Commit: `git add core && git commit -m "feat: token resolution with one repair on badtoken and on a lost session"`.

### Task 8: `Edit` binding, `EditResult`, `EditError`

**Files:**
- Create: `MAIN/modules/Edit.scala`, `MAIN/model/EditResult.scala`, `RES/edit/{saved,created,nochange,failure}.json`, `RES/errors/editconflict.json`
- Modify: `MAIN/api/ApiCall.scala`, `MAIN/WikiError.scala`, `MAIN/Wiki.scala`
- Test: `TEST/modules/EditSpec.scala`

**Interfaces:**
- Produces:
  ```scala
  // WikiError.scala: the one open case, for per-action errors that live with their binding
  abstract class ModuleError(message: String) extends WikiError(message)

  // api/ApiCall.scala, on trait ApiCall[+R]
  def mapError(error: WikiError): WikiError = error      // Wiki.call applies it to a WikiError the request failed with

  // model/EditResult.scala
  enum EditResult:
    case Saved(pageId: Long, title: String, oldRevId: Option[Long], newRevId: Long, timestamp: Instant, created: Boolean)
    case Unchanged(pageId: Long, title: String)          // the wiki reported nochange, or a transform returned its input
    case DryRun(request: ApiRequest)                     // config.dryRun: what would have been sent, token unresolved

  // modules/Edit.scala
  final class EditParams /* private constructor */:
    def text(value: String): EditParams
    def summary(value: String): EditParams
    def baserevid(id: Long): EditParams
    def basetimestamp(time: Instant): EditParams
    def starttimestamp(time: Instant): EditParams
    def createonly(on: Boolean = true): EditParams
    def nocreate(on: Boolean = true): EditParams
    def section(value: String): EditParams               // "0", "3", "new"
    def sectiontitle(value: String): EditParams
    def appendtext(value: String): EditParams
    def prependtext(value: String): EditParams
    def minor(on: Boolean = true): EditParams
    def bot(on: Boolean = true): EditParams
    def tags(values: String*): EditParams
    def md5(value: String): EditParams
    def toParams: Vector[(String, ParamValue)]
  object EditParams:
    def apply(title: String): EditParams                 // title
    def byPageId(pageId: Long): EditParams               // pageid

  /** Response tier: fixed (`model.EditResult`). Failures: `EditError`. */
  object Edit:
    def apply(params: EditParams): ApiCall[EditResult]

  sealed abstract class EditError(message: String) extends ModuleError(message)
  object EditError:
    final case class Conflict(info: String) extends EditError(s"edit conflict: $info")
    final case class AlreadyExists(info: String) extends EditError(s"page exists: $info")
    final case class Missing(info: String) extends EditError(s"page missing: $info")
    final case class Protected(info: String, cascade: Boolean) extends EditError(s"protected: $info")
    final case class SpamBlacklist(info: String, matches: List[String]) extends EditError(s"spam blacklist: $info")
    final case class AbuseFilter(code: String, info: String, filter: Option[String]) extends EditError(s"$code: $info")
    final case class Blocked(info: String) extends EditError(s"blocked: $info")
    final case class RateLimited(attempts: Int) extends EditError(s"rate limited after $attempts attempts")
    final case class ReadOnly(attempts: Int) extends EditError(s"read-only after $attempts attempts")
    final case class Other(error: WikiError) extends EditError(error.getMessage)
    private[mediawiki4s] def from(error: WikiError): WikiError
  ```
- Rules:
  - The request is `ApiRequest("edit", params.toParams, write = true, token = Some("csrf"))`. `toParams` yields the parameters in the order the methods were called, `title` or `pageid` first; calling a method again replaces its value in place; a flag set to `false` is omitted; times are ISO 8601 in UTC to the second (`2026-01-01T00:00:00Z`); `tags` is a `Multi`.
  - `decode` reads `edit`: a dry-run marker gives `DryRun(request)`; `result == "Success"` with `nochange` gives `Unchanged(pageid, title)`, otherwise `Saved`, where `oldRevId` is `None` for an `oldrevid` of 0 or absent and `created` is the `new` flag. Any other `result` throws `EditError.Other(ApiError("edit-failure", s"action=edit answered result=$result", Some("edit"), data = the edit object))`.
  - `EditError.from`, which is `Edit`'s `mapError`:

    | Failure | Result |
    |---|---|
    | `ApiError` `editconflict`, `pagedeleted` | `Conflict(info)` |
    | `ApiError` `articleexists` | `AlreadyExists(info)` |
    | `ApiError` `missingtitle` | `Missing(info)` |
    | `ApiError` `protectedpage`, `cascadeprotected`, `protectedtitle`, `protectednamespace`, `protectednamespace-interface` | `Protected(info, cascade = code == "cascadeprotected")` |
    | `ApiError` `spamblacklist` | `SpamBlacklist(info, matches)`, `matches` from `data.spamblacklist.matches`, else `Nil` |
    | `ApiError` whose code starts with `abusefilter-` | `AbuseFilter(code, info, filter)`, `filter` from `data.abusefilter.id` as text |
    | `ApiError` `blocked`, `autoblocked` | `Blocked(info)` |
    | `RetriesExhausted(n, ApiError("ratelimited"))` | `RateLimited(n)` |
    | `RetriesExhausted(n, ApiError("readonly"))` | `ReadOnly(n)` |
    | any other `ApiError` | `Other(error)` |
    | anything else (`HttpError`, `DecodeError`, `LoginFailed`, another `RetriesExhausted`) | unchanged |

    Every mapped case keeps the original as its cause (`initCause`).
  - `Wiki.call`: a `WikiError` the request failed with becomes `call.mapError(error)`; other failures pass unchanged.

- [ ] **Step 1: Create the fixtures.**

```json
// RES/edit/saved.json
{"edit":{"result":"Success","pageid":7,"title":"Sandbox","contentmodel":"wikitext","oldrevid":10,"newrevid":11,"newtimestamp":"2026-01-02T03:04:05Z"}}
// RES/edit/created.json
{"edit":{"new":true,"result":"Success","pageid":8,"title":"New page","contentmodel":"wikitext","oldrevid":0,"newrevid":12,"newtimestamp":"2026-01-02T03:04:05Z"}}
// RES/edit/nochange.json
{"edit":{"result":"Success","pageid":7,"title":"Sandbox","contentmodel":"wikitext","nochange":true}}
// RES/edit/failure.json
{"edit":{"result":"Failure","captcha":{"type":"simple","id":"1"}}}
// RES/errors/editconflict.json
{"errors":[{"code":"editconflict","text":"Edit conflict: Sandbox.","module":"edit"}],"servedby":"mw-api-example"}
```

- [ ] **Step 2: Write the failing tests** (`t` = `Instant.parse("2026-01-01T00:00:00Z")`; `call` = `Edit(EditParams("Sandbox").text("new"))`; `step(reply)` = `Step.write("action" -> "edit", "title" -> "Sandbox", "text" -> "new")(reply)`; `run(reply)` = `TestSession.loggedIn(TestSession.csrf(), step(reply)).wiki.call(call)`):
  - `"EditParams" should "yield wire names in call order"`: `EditParams("Sandbox").text("new").summary("s").baserevid(10).starttimestamp(t).nocreate().minor().bot().tags("a", "b").toParams shouldBe Vector("title" -> Single("Sandbox"), "text" -> Single("new"), "summary" -> Single("s"), "baserevid" -> Single("10"), "starttimestamp" -> Single("2026-01-01T00:00:00Z"), "nocreate" -> Flag, "minor" -> Flag, "bot" -> Flag, "tags" -> Multi(Seq("a", "b")))`.
  - `it should "cover the remaining parameters, replace in place and omit a flag that is off"`: `EditParams.byPageId(7).section("new").sectiontitle("H").appendtext("a").prependtext("p").basetimestamp(t).createonly().md5("00").createonly(false).section("0").toParams shouldBe Vector("pageid" -> Single("7"), "section" -> Single("0"), "sectiontitle" -> Single("H"), "appendtext" -> Single("a"), "prependtext" -> Single("p"), "basetimestamp" -> Single("2026-01-01T00:00:00Z"), "md5" -> Single("00"))`.
  - `"Edit" should "be a write that needs a csrf token"`: `(call.request.action, call.request.write, call.request.token) shouldBe ("edit", true, Some("csrf"))`.
  - `it should "decode a saved edit, a created page and an unchanged page"`: `run(Reply.fixture("/edit", "saved")) shouldBe EditResult.Saved(7, "Sandbox", Some(10), 11, Instant.parse("2026-01-02T03:04:05Z"), created = false)`; `created` gives `Saved(8, "New page", None, 12, Instant.parse("2026-01-02T03:04:05Z"), created = true)`; `nochange` gives `Unchanged(7, "Sandbox")`.
  - `it should "turn a result other than Success into EditError.Other"`: `intercept[EditError.Other](run(Reply.fixture("/edit", "failure"))).error` is an `ApiError` with `code shouldBe "edit-failure"`.
  - `it should "map each API code to its EditError"`: for every row, `intercept[EditError](run(err(code)))` is the case named: `editconflict` and `pagedeleted` give `Conflict`; `articleexists` gives `AlreadyExists`; `missingtitle` gives `Missing`; `protectedpage` gives `Protected(_, false)`; `cascadeprotected` gives `Protected(_, true)`; `blocked` and `autoblocked` give `Blocked`; `permissiondenied` gives `Other(ApiError("permissiondenied", …))`. Each has an `ApiError` as `getCause`.
  - `it should "read the matches of the spam blacklist and the filter of an abuse filter"`: `{"errors":[{"code":"spamblacklist","text":"blocked","data":{"spamblacklist":{"matches":["spam.example.org"]}},"module":"edit"}]}` gives `SpamBlacklist("blocked", List("spam.example.org"))`; `{"errors":[{"code":"abusefilter-disallowed","text":"disallowed","data":{"abusefilter":{"id":3,"description":"Example filter","actions":["disallow"]}},"module":"edit"}]}` gives `AbuseFilter("abusefilter-disallowed", "disallowed", Some("3"))`.
  - `it should "report ratelimited and readonly after the retries"`: on `TestWiki.config.copy(retry = RetryPolicy(maxAttempts = 2))`, two `step(err("ratelimited"))`: `intercept[EditError.RateLimited](…).attempts shouldBe 2`; with `err("readonly")`: `EditError.ReadOnly(2)`.
  - `it should "leave failures that are not API errors alone"`: `step(Reply.status(403, "denied"))` gives `HttpError(403, None, "denied")`.
  - `it should "decode a dry run to the would-be request"`: on `TestWiki.config.copy(dryRun = true)` with no step: `wiki.call(call) shouldBe EditResult.DryRun(call.request)`.
  - `"ApiCall.mapError" should "default to the error itself"`: `ApiCall(ApiRequest("query"))(_ => 1).mapError(ApiError("x", "y")) shouldBe ApiError("x", "y")`.
- [ ] **Step 3:** Run `sbt "core/testOnly ua.org.wikimedia.mediawiki4s.modules.EditSpec"`. Expected: does not compile.
- [ ] **Step 4:** Implement `ModuleError`, `ApiCall.mapError`, the `Wiki.call` change, `EditResult` and the binding.
- [ ] **Step 5:** Run `sbt test scalafmtCheckAll`. Expected: PASS (11 new tests).
- [ ] **Step 6:** Commit: `git add core && git commit -m "feat: Edit binding with EditResult and a sealed EditError"`.

### Task 9: `PageOps` writes: `save`, `edit`, `addSection`

**Files:**
- Modify: `MAIN/PageOps.scala`, `KIT/TestSession.scala`
- Test: `TEST/PageOpsWriteSpec.scala`, `TEST/EditContainerSpec.scala`

**Interfaces:**
- Consumes: `PageOps.text` (Project 2), `Edit`, `EditParams`, `EditResult`, `EditError` (Task 8), `Wiki.call`.
- Produces, verbatim from the spec's pins:
  ```scala
  // class PageOps
  def save(title: String, text: String, summary: String): F[EditResult]
  def edit(title: String, summary: String)(transform: String => String): F[EditResult]
  def addSection(title: String, heading: String, text: String, summary: String): F[EditResult]
  // object PageOps
  val ConflictRetries: Int = 3
  // TestSession, added
  def readText(title: String)(reply: Reply): Step     // Step.user with the map noted in Task 1, Step 3
  def pageJson(title: String, pageId: Long, revId: Long, timestamp: String, content: String): String
  def missingJson(title: String): String
  ```
- Rules:
  - `save`: `text(title)`, then one edit. Page found: `EditParams(title).text(text).summary(summary).baserevid(page.revId).starttimestamp(page.timestamp).nocreate()`. Page missing: `EditParams(title).text(text).summary(summary).createonly()`. A conflict is not retried: replacing a whole page blindly is the caller's decision.
  - `edit`: `text(title)`; a missing page fails with `EditError.Missing(title)` and sends no edit; `transform` runs inside `F`; when it returns the content unchanged the result is `EditResult.Unchanged(page.pageId, page.title)` and no edit is sent; otherwise the edit of `save`'s "page found" form with the new text. On `EditError.Conflict` it reads the page again and applies `transform` to the fresh content, up to `ConflictRetries` times; the conflict of the last attempt is the failure. No other failure is retried.
  - `addSection`: one request, no read: `EditParams(title).section("new").sectiontitle(heading).text(text).summary(summary)`. A missing page is created.
  - Neither `basetimestamp` nor `md5` is sent. `PageOps` reaches the wiki's `MonadError[F]` the way its Project 2 methods do; if `Wiki` does not expose it, add `private[mediawiki4s] def monad: MonadError[F]`.
  - `pageJson` is `{"batchcomplete":true,"query":{"pages":[{"pageid":…,"ns":0,"title":"…","revisions":[{"revid":…,"parentid":0,"timestamp":"…","slots":{"main":{"contentmodel":"wikitext","contentformat":"text/x-wiki","content":"…"}}}]}]}}`; `missingJson` is `{"batchcomplete":true,"query":{"pages":[{"ns":0,"title":"…","missing":true}]}}`. If Project 2's decoder needs another member, add it here.

- [ ] **Step 1: Write the failing tests** (`T` = `"2026-01-01T00:00:00Z"`; `read(rev, content)` = `TestSession.readText("Sandbox")(Reply.json(TestSession.pageJson("Sandbox", 7, rev, T, content)))`; `missing` = `TestSession.readText("Sandbox")(Reply.json(TestSession.missingJson("Sandbox")))`; `write(rev, text)(reply)` = `Step.write("action" -> "edit", "title" -> "Sandbox", "text" -> text, "summary" -> "s", "baserevid" -> rev.toString, "starttimestamp" -> T, "nocreate" -> "")(reply)`; `saved` = `Reply.fixture("/edit", "saved")`; `conflict` = `Reply.fixture("/errors", "editconflict")`; `csrf` = `TestSession.csrf()`; `edits(fx)` as in Task 7):
  - `"save" should "guard an existing page with baserevid, starttimestamp and nocreate"`: `read(10, "old")`, `csrf`, `write(10, "new")(saved)`: `pages.save("Sandbox", "new", "s") shouldBe EditResult.Saved(7, "Sandbox", Some(10), 11, Instant.parse("2026-01-02T03:04:05Z"), created = false)`. The exact map pins that no `basetimestamp` and no `md5` is sent.
  - `it should "create a missing page with createonly"`: `missing`, `csrf`, `Step.write("action" -> "edit", "title" -> "Sandbox", "text" -> "new", "summary" -> "s", "createonly" -> "")(Reply.fixture("/edit", "created"))`: the result has `created shouldBe true`.
  - `it should "fail with EditError.Conflict and not try again"`: `read(10, "old")`, `csrf`, `write(10, "new")(conflict)`: `an[EditError.Conflict] should be thrownBy …`; `edits(fx) shouldBe 1`.
  - `"edit" should "read, transform and save"`: `read(10, "old")`, `csrf`, `write(10, "old!")(saved)`: `pages.edit("Sandbox", "s")(_ + "!")` is a `Saved`.
  - `it should "send nothing and say so when the transform returns the same text"`: `read(10, "old")` only: `pages.edit("Sandbox", "s")(identity) shouldBe EditResult.Unchanged(7, "Sandbox")`; `fx.sent should have size 1`.
  - `it should "fail with EditError.Missing for a page that does not exist"`: `missing` only: `an[EditError.Missing] should be thrownBy …`; `edits(fx) shouldBe 0`.
  - `it should "read again and apply the transform to the fresh text after a conflict"`: `read(10, "old")`, `csrf`, `write(10, "old!")(conflict)`, `read(11, "other")`, `write(11, "other!")(saved)`: the result is a `Saved`; the transform saw `List("old", "other")`.
  - `it should "give up with EditError.Conflict after 3 retries"`: `csrf` after the first read, and four pairs `read(9 + i, s"v$i")`, `write(9 + i, s"v$i!")(conflict)` for `i` = 1 to 4: `an[EditError.Conflict] should be thrownBy pages.edit("Sandbox", "s")(_ + "!")`; `edits(fx) shouldBe 4`; `fx.time.slept shouldBe Vector.fill(3)(10.seconds)`.
  - `it should "not send the edit again, nor read again, when the response is lost"`: `read(10, "old")`, `csrf`, `write(10, "old!")(Reply.fail(new java.io.IOException("read timed out")))`: throws `sttp.client4.SttpClientException`; `edits(fx) shouldBe 1`; `fx.sent should have size 3`.
  - `it should "fail inside F when the transform throws, sending no edit"`: `read(10, "old")` only: `pages.edit("Sandbox", "s")(_ => throw new IllegalStateException("x"))` throws `IllegalStateException`; `edits(fx) shouldBe 0`.
  - `"addSection" should "send one request with section=new and no read"`: `csrf`, `Step.write("action" -> "edit", "title" -> "Talk:Sandbox", "section" -> "new", "sectiontitle" -> "Heading", "text" -> "body", "summary" -> "s")(saved)`: `pages.addSection("Talk:Sandbox", "Heading", "body", "s")` is a `Saved`; `fx.sent should have size 2`.
  - `"two saves" should "be spaced by writeInterval while reads are not"`: `read(10, "old")`, `csrf`, `write(10, "a")(saved)`, `read(11, "a")`, `write(11, "b")(saved)`: `fx.time.slept shouldBe Vector(10.seconds)`.
  - `"a dry run" should "read, send no edit, fetch no token and return the would-be request"`: on `TestWiki.config.copy(dryRun = true, onDryRun = seen += _)`, `read(10, "old")` only: `pages.save("Sandbox", "new", "s")` is `EditResult.DryRun(r)` with `r.params should contain("baserevid" -> Single("10"))` and `r.params.map(_._1) should not contain "token"`; `seen shouldBe List(r)`; `fx.time.slept shouldBe empty`.

  `EditContainerSpec` (`taggedAs Container`; `wiki` and `other` are two `ContainerWiki.loggedIn()` instances, `title` a fresh `ContainerWiki.uniqueTitle("Edit")` per test):
  - `"save" should "create a page, replace it, and report an unchanged text"`: the first `save(title, "line A", "s")` is `Saved` with `created = true` and `oldRevId = None`; `save(title, "line B", "s")` is `Saved` with `created = false` and `oldRevId` defined; a second `save(title, "line B", "s")` is `Unchanged`; `wiki.pages.text(title).map(_.content) shouldBe Some("line B")`.
  - `"an edit based on an old revision" should "fail with EditError.Conflict, also against the same account"`: after `save(title, "line A", "s")` and `base = wiki.pages.text(title).get`, `other.pages.save(title, "line B", "s")`; then `wiki.call(Edit(EditParams(title).text("line C").baserevid(base.revId).nocreate()))` throws `EditError.Conflict`.
  - `"edit" should "retry on a conflict and build on the other edit"`: after `save(title, "line A", "s")`: a transform that, on its first call only, runs `other.pages.save(title, "line B", "s")`, and always returns `text.replace("line", "row")`: the result is a `Saved`; the final text is `"row B"`; the transform ran twice.
  - `"addSection" should "append a section with its heading"`: after `save(title, "intro", "s")` and `addSection(title, "Heading", "body", "s")`: the text contains `"== Heading =="` and `"body"`.
- [ ] **Step 2:** Run `sbt "core/testOnly *PageOpsWriteSpec"`. Expected: does not compile (`save` is not a member of `PageOps`).
- [ ] **Step 3:** Implement the three methods and the kit helpers.
- [ ] **Step 4:** Run `sbt test testkit/compile scalafmtCheckAll`, then `eval "$(scripts/mediawiki-container.sh env)" && sbt "core/testOnly *EditContainerSpec"`. Expected: 13 offline and 4 container tests pass. If the same-account conflict case does not conflict, the request is carrying `basetimestamp`: remove it; do not change the test.
- [ ] **Step 5:** Commit: `git add core testkit && git commit -m "feat: wiki.pages save, edit with conflict retry, and addSection"`.

### Task 10: `Upload` binding and `PageOps.upload`

**Files:**
- Create: `MAIN/modules/Upload.scala`, `MAIN/model/UploadResult.scala`, `RES/upload/{success,warning}.json`
- Modify: `MAIN/PageOps.scala`, `MAIN/Wiki.scala`, `TEST/ContainerWiki.scala`
- Test: `TEST/modules/UploadSpec.scala`, `TEST/PageOpsUploadSpec.scala`, `TEST/UploadContainerSpec.scala`

**Interfaces:**
- Consumes: `Pipeline.run(request, paced = false)` through `SessionCore.execute` (Tasks 4, 7), `ApiRuntime.loop`.
- Produces:
  ```scala
  // model/UploadResult.scala
  enum UploadWarning:
    case Exists(fileName: String)
    case Duplicate(fileNames: List[String])
    case DuplicateArchive(fileName: String)
    case WasDeleted(fileName: String)
    case BadFilename(normalized: String)
    case NoChange
    case Other(code: String, detail: String)             // detail: the warning's value as JSON text
  enum UploadResult:
    case Uploaded(fileName: String, url: Option[String], descriptionUrl: Option[String],
        sha1: Option[String], warnings: List[UploadWarning])   // warnings: those that were ignored on request
    case Warnings(warnings: List[UploadWarning], fileKey: Option[String])   // nothing was published
    case DryRun(request: ApiRequest)

  // modules/Upload.scala
  final class UploadParams /* private constructor */:
    def comment(value: String): UploadParams
    def text(value: String): UploadParams
    def tags(values: String*): UploadParams
    def ignorewarnings(on: Boolean = true): UploadParams
    def filekey(value: String): UploadParams
    def stash(on: Boolean = true): UploadParams
    def filesize(bytes: Long): UploadParams
    def offset(bytes: Long): UploadParams
    def toParams: Vector[(String, ParamValue)]
  object UploadParams:
    def apply(filename: String): UploadParams            // filename

  final case class UploadOptions(
      contentType: Option[String] = None,                // None: by file extension
      ignoreWarnings: Boolean = false,
      chunkSize: Int = Upload.ChunkSize)                 // IllegalArgumentException below Upload.MinChunkSize

  /** Response tier: fixed (`model.UploadResult`). */
  object Upload:
    val ChunkSize: Int = 1048576                         // also the size above which an upload is chunked
    val MinChunkSize: Int = 1024                         // MediaWiki's default minimum for a chunk that is not the last
    val ContentTypes: Map[String, String]
    def contentType(fileName: String): String
    def file(params: UploadParams, bytes: Array[Byte], contentType: String): ApiCall[UploadResult]
    def chunk(params: UploadParams, bytes: Array[Byte]): ApiCall[ChunkResult]
    def publish(params: UploadParams): ApiCall[UploadResult]     // params carry filekey
    enum ChunkResult:
      case Continue(offset: Long, fileKey: String)
      case Stashed(fileKey: String)
      case Warnings(warnings: List[UploadWarning])
      case DryRun(request: ApiRequest)

  // class PageOps
  def upload(fileName: String, bytes: Array[Byte], text: String, comment: String): F[UploadResult]   // UploadOptions()
  def upload(fileName: String, bytes: Array[Byte], text: String, comment: String,
      options: UploadOptions): F[UploadResult]
  // class Wiki
  private[mediawiki4s] def callUnpaced[R](call: ApiCall[R]): F[R]    // as call, through core.execute(request, paced = false)
  ```
- Rules:
  - Every request is `ApiRequest("upload", params.toParams, files, write = true, token = Some("csrf"))`. `file` attaches `FilePart("file", filename, contentType, bytes)`; `chunk` attaches `FilePart("chunk", filename, "application/octet-stream", bytes)`; `publish` attaches nothing.
  - `ContentTypes` is exactly: `png` `image/png`, `jpg` and `jpeg` `image/jpeg`, `gif` `image/gif`, `webp` `image/webp`, `svg` `image/svg+xml`, `tif` and `tiff` `image/tiff`, `pdf` `application/pdf`, `djvu` `image/vnd.djvu`, `ogg` `application/ogg`, `oga` and `opus` `audio/ogg`, `ogv` `video/ogg`, `webm` `video/webm`, `mp3` `audio/mpeg`, `wav` `audio/wav`, `flac` `audio/flac`. `contentType` looks up the text after the last `.` in lower case and gives `application/octet-stream` for anything else.
  - Decoding `upload`: `result == "Success"` with a `filename` gives `Uploaded` (`url`, `descriptionurl`, `sha1` from `imageinfo`, each optional; `warnings` when present); `result == "Warning"` gives `Warnings(parsed, filekey when present)`; a dry-run marker gives `DryRun(request)`; anything else is a `DecodeError`. For a chunk: `Continue` with `offset` and `filekey`; `Success` with `filekey` gives `Stashed`; `Warning` gives `ChunkResult.Warnings` and its file key is dropped, because what that request stashed is a fragment.
  - Warnings are read from the `warnings` object in its order: `exists`, `duplicate-archive`, `was-deleted` and `badfilename` with a string value, `duplicate` with an array of strings, `nochange`; every other key, and a listed key with a value of another shape, is `Other(code, the value as JSON text)`.
  - `PageOps.upload`, with `base` = `UploadParams(fileName)` plus `ignorewarnings()` only when `options.ignoreWarnings`, and `described` = `base` plus `comment` and `text`, each omitted when empty:
    - `bytes.length <= options.chunkSize`: `wiki.call(Upload.file(described, bytes, options.contentType.getOrElse(Upload.contentType(fileName))))`.
    - otherwise, on `runtime.loop`: chunk by chunk with `wiki.callUnpaced(Upload.chunk(base.stash().filesize(bytes.length).offset(offset) [.filekey(key) after the first], slice))`. `Continue(next, key)` moves to `next`; a `next` that is not beyond the offset just sent is a `DecodeError`. `ChunkResult.Warnings(ws)` ends with `UploadResult.Warnings(ws, None)`; `ChunkResult.DryRun(r)` ends with `UploadResult.DryRun(r)`. `Stashed(key)` is followed by `wiki.call(Upload.publish(described.filekey(key)))`.
  - Nothing sets `ignorewarnings` unless `options.ignoreWarnings` is true. After a `Warnings(_, Some(key))` the caller may publish the stashed file with `wiki.call(Upload.publish(UploadParams(name).filekey(key).ignorewarnings()))`.

- [ ] **Step 1: Create the fixtures.**

```json
// RES/upload/success.json
{"upload":{"result":"Success","filename":"Example.png","imageinfo":{"timestamp":"2026-01-02T03:04:05Z","user":"ExampleAdmin","size":2500,"width":64,"height":64,"url":"https://example.org/images/a/a9/Example.png","descriptionurl":"https://example.org/wiki/File:Example.png","sha1":"0000000000000000000000000000000000000001","mime":"image/png"}}}
// RES/upload/warning.json
{"upload":{"result":"Warning","warnings":{"exists":"Example.png","duplicate":["Other.png","Third.png"],"was-deleted":"Example.png","badfilename":"Example_file.png","nochange":{"timestamp":"2026-01-01T00:00:00Z"},"large-file":[100,200]},"filekey":"1example.abc.42.png","sessionkey":"1example.abc.42.png"}}
```

- [ ] **Step 2: Write the failing tests.** `UploadSpec`:
  - `"contentType" should "come from the extension, whatever its case, and fall back to octet-stream"`: `Example.png`, `photo.JPG`, `a.b.svg`, `scan.djvu`, `clip.webm` give `image/png`, `image/jpeg`, `image/svg+xml`, `image/vnd.djvu`, `video/webm`; `README` and `data.bin` give `application/octet-stream`.
  - `"UploadParams" should "yield wire names in call order"`: `UploadParams("Example.png").comment("c").text("t").tags("a").ignorewarnings().filekey("k").stash().filesize(2500).offset(1024).toParams shouldBe Vector("filename" -> Single("Example.png"), "comment" -> Single("c"), "text" -> Single("t"), "tags" -> Multi(Seq("a")), "ignorewarnings" -> Flag, "filekey" -> Single("k"), "stash" -> Flag, "filesize" -> Single("2500"), "offset" -> Single("1024"))`.
  - `"Upload" should "build three kinds of request, all writes with a csrf token"`: `Upload.file(p, bytes, "image/png").request.files.map(f => (f.name, f.fileName, f.contentType)) shouldBe Vector(("file", "Example.png", "image/png"))`; for `Upload.chunk(p, bytes)` it is `Vector(("chunk", "Example.png", "application/octet-stream"))`; `Upload.publish(p).request.files shouldBe empty`; each has `(write, token) shouldBe (true, Some("csrf"))`.
  - `it should "decode success, with the file's addresses"`: decoding the `success` fixture gives `Uploaded("Example.png", Some("https://example.org/images/a/a9/Example.png"), Some("https://example.org/wiki/File:Example.png"), Some("0000000000000000000000000000000000000001"), Nil)`.
  - `it should "decode warnings as values, in order, keeping the file key"`: the `warning` fixture gives `Warnings(List(Exists("Example.png"), Duplicate(List("Other.png", "Third.png")), WasDeleted("Example.png"), BadFilename("Example_file.png"), NoChange, Other("large-file", "[100,200]")), Some("1example.abc.42.png"))`.
  - `it should "decode the three chunk answers and drop the file key of a chunk warning"`: `{"upload":{"result":"Continue","offset":1024,"filekey":"1chunk.abc.42.png"}}` gives `Continue(1024, "1chunk.abc.42.png")`; `{"upload":{"result":"Success","filekey":"1chunk.abc.42.png"}}` gives `Stashed("1chunk.abc.42.png")`; the `warning` fixture gives `ChunkResult.Warnings` of the same six warnings.
  - `it should "fail with DecodeError on an unknown result"`: `{"upload":{"result":"Poll","stage":"queued"}}`.
  - `"UploadOptions" should "reject a chunk size below 1024"`: `UploadOptions(chunkSize = 1023)` throws `IllegalArgumentException`; `UploadOptions().chunkSize shouldBe 1048576`.

  `PageOpsUploadSpec` (`bytes(n)` = `Array.tabulate[Byte](n)(_.toByte)`; `small` = `UploadOptions(chunkSize = 1024)`; `up(pairs*)` = `Step.write(("action" -> "upload") +: ("filename" -> "Example.png") +: pairs*)`; `cont(offset)` = `Reply.json(s"""{"upload":{"result":"Continue","offset":$offset,"filekey":"k1"}}""")`; `stashed` = `Reply.json("""{"upload":{"result":"Success","filekey":"k1"}}""")`; `chunkStep(offset, pairs*)` = `up((Seq("stash" -> "", "filesize" -> "2500", "offset" -> offset.toString) ++ pairs)*)`; `success`, `warning` = the fixtures; `csrf` = `TestSession.csrf()`; `uploads(fx)` = the sent requests whose `action` is `upload`; a script with `"text" -> "t"` belongs to the call `pages.upload("Example.png", data, "t", "c", options)`, one without it to the same call with `""` as the text):
  - `"upload" should "send a small file as one multipart request with the type of its extension"`: `csrf`, `up("comment" -> "c", "text" -> "t")(success)`: `pages.upload("Example.png", bytes(600), "t", "c")` is an `Uploaded`; `uploads(fx).head.files shouldBe Vector(SentFile("file", "Example.png", "image/png", 600))`.
  - `it should "omit an empty text and take the caller's content type"`: `csrf`, `up("comment" -> "c")(success)`, with `UploadOptions(contentType = Some("image/x-example"))`: the sent file has that content type.
  - `it should "return warnings as a value and not ignore them"`: `csrf`, `up("comment" -> "c")(warning)`: the result is the `Warnings` of `UploadSpec` with `Some("1example.abc.42.png")`; one upload request was sent.
  - `it should "send ignorewarnings only when asked"`: `csrf`, `up("comment" -> "c", "ignorewarnings" -> "")(success)` with `UploadOptions(ignoreWarnings = true)`.
  - `it should "send a file of exactly the chunk size in one request"`: `bytes(1024)` with `small`: one `up("comment" -> "c")(success)`.
  - `it should "upload a larger file in chunks through the stash and then publish it"`: `bytes(2500)` with `small`: `csrf`, `chunkStep(0)(cont(1024))`, `chunkStep(1024, "filekey" -> "k1")(cont(2048))`, `chunkStep(2048, "filekey" -> "k1")(stashed)`, `up("filekey" -> "k1", "comment" -> "c", "text" -> "t")(success)`: the result is an `Uploaded`; `uploads(fx).map(_.files.map(f => (f.name, f.contentType, f.size))) shouldBe Vector(Vector(("chunk", "application/octet-stream", 1024)), Vector(("chunk", "application/octet-stream", 1024)), Vector(("chunk", "application/octet-stream", 452)), Vector())`.
  - `it should "count as one write for pacing"`: `read(10, "old")`, `csrf` and `write(10, "new")(saved)` of Task 9, then the chunked script above without its `csrf`; after `pages.save("Sandbox", "new", "s")` and the upload: `fx.time.slept shouldBe Vector(10.seconds)` (one wait, before the publishing request).
  - `it should "return the warnings of the first chunk, offer no file key and stop"`: `csrf`, `chunkStep(0)(warning)`: the result is `Warnings(six, None)`; `uploads(fx) should have size 1`.
  - `it should "send ignorewarnings with every chunk and with the publication when asked"`: the chunked script with `"ignorewarnings" -> ""` in each step and `UploadOptions(ignoreWarnings = true, chunkSize = 1024)`.
  - `it should "fail with DecodeError when the wiki's offset does not advance"`: `csrf`, `chunkStep(0)(cont(0))`: a `DecodeError`; `uploads(fx) should have size 1`.
  - `it should "not send a chunk again when its response is lost"`: `csrf`, `chunkStep(0)(cont(1024))`, `chunkStep(1024, "filekey" -> "k1")(Reply.fail(new java.io.IOException("read timed out")))`: throws `SttpClientException`; `uploads(fx) should have size 2`.
  - `"a dry-run upload" should "send nothing and return the would-be first request"`: on `TestWiki.config.copy(dryRun = true)`: for `bytes(600)` the result is `UploadResult.DryRun(r)` with `r.files.map(_.name) shouldBe Vector("file")`; for `bytes(2500)` with `small`, `r.files.map(_.name) shouldBe Vector("chunk")`; `fx.sent shouldBe empty`.

  `UploadContainerSpec` (`taggedAs Container`; add to `ContainerWiki`: `def randomPng(side: Int = 64): Array[Byte]`, a `BufferedImage` of random RGB pixels written with `ImageIO.write(_, "png", _)`, about 12 kB and different on every call; `name()` = `s"Example${System.nanoTime}.png"`, a name MediaWiki does not normalise; `sha1(bytes)` = the lower-case hex SHA-1):
  - `"upload" should "publish a small file"`: `wiki.pages.upload(name(), png, "text", "comment")` is an `Uploaded` with `sha1 shouldBe Some(sha1(png))` and `url` defined.
  - `it should "report an existing name and a duplicate as warnings"`: after uploading `png` as `n1`: uploading other bytes as `n1` gives `Warnings` whose list contains `UploadWarning.Exists(n1)`; uploading `png` as `n2` gives `Warnings` containing a `Duplicate` that lists `n1`.
  - `it should "replace a file when warnings are ignored"`: after uploading `png` as `n`, uploading other bytes as `n` with `UploadOptions(ignoreWarnings = true)` is an `Uploaded` whose `sha1` is that of the other bytes.
  - `it should "upload in chunks through the stash"`: `wiki.pages.upload(name(), png, "text", "comment", UploadOptions(chunkSize = 4096))` is an `Uploaded` with `sha1 shouldBe Some(sha1(png))`.
- [ ] **Step 3:** Run `sbt "core/testOnly *UploadSpec *PageOpsUploadSpec"`. Expected: does not compile.
- [ ] **Step 4:** Implement the model, the binding, `Wiki.callUnpaced` and the two `upload` methods.
- [ ] **Step 5:** Run `sbt test scalafmtCheckAll`, then `eval "$(scripts/mediawiki-container.sh env)" && sbt "core/testOnly *UploadContainerSpec"`. Expected: 20 offline and 4 container tests pass. If the container reports a warning value in another shape than the `warning` fixture has, correct the fixture and the decoder to what the wiki sends.
- [ ] **Step 6:** Commit: `git add core && git commit -m "feat: Upload binding with chunked upload and typed warnings, wiki.pages.upload"`.

### Task 11: Paraminfo oracle for the write and session requests

**Files:**
- Create (recorded from the container): `RES/paraminfo/{edit,upload,login,logout,tokens,userinfo}.json`
- Modify: `TEST/modules/BindingsOracleSpec.scala`

**Interfaces:**
- Consumes: `ParamInfoOracle.violations` and the `check` helper of Project 1; `Edit`, `Upload`, `UserInfo.request`, the request builders of `SessionCore`.

- [ ] **Step 1: Record the fixtures** from the running container (a stock wiki with made-up names: nothing to sanitise, but read each file once and confirm it names no account).

```bash
for m in edit upload login logout query+tokens query+userinfo; do
  curl -sS --get "$(scripts/mediawiki-container.sh url)" \
    --data-urlencode action=paraminfo --data-urlencode "modules=$m" --data-urlencode helpformat=none \
    --data-urlencode format=json --data-urlencode formatversion=2 \
    | python3 -m json.tool --indent 2 > "core/src/test/resources/paraminfo/${m#query+}.json"
done
```

- [ ] **Step 2: Write the failing test.** In `BindingsOracleSpec`, with `asSent(request)` = `request.param("assert", Single("user"))`, and also `.param("token", Single("t+\\"))` when it has a token type; `t` = `Instant.parse("2026-01-01T00:00:00Z")` and `p` = `UploadParams("Example.png")`:
  - `"the write and session requests" should "send only parameters and values that paraminfo lists"`: `check(asSent(request), names*) shouldBe empty` for each of:
    - `Edit(EditParams("A").text("x").summary("s").baserevid(1).basetimestamp(t).starttimestamp(t).createonly().nocreate().section("new").sectiontitle("H").appendtext("a").prependtext("p").minor().bot().tags("example").md5("00")).request` and `Edit(EditParams.byPageId(1).text("x")).request`, with `"edit"`;
    - `Upload.file(p.comment("c").text("t").tags("example").ignorewarnings(), Array[Byte](1), "image/png").request`, `Upload.chunk(p.stash().filesize(10).offset(0).filekey("k"), Array[Byte](1)).request` and `Upload.publish(p.filekey("k").comment("c")).request`, with `"upload"`;
    - `SessionCore.loginTokenRequest`, `SessionCore.tokenRequest("csrf")` and `UserInfo.request`, with `"query", "tokens", "userinfo"`;
    - `SessionCore.loginRequest("ExampleAdmin@ExampleBot", "not-a-real-password", "t+\\")`, with `"login"`; `SessionCore.logoutRequest("t+\\")`, with `"logout"`.

    If `tags` is an enumerated type in the recorded file, use a tag the file lists, or leave `tags` out of this check when the list is empty (a stock wiki defines none).
- [ ] **Step 3:** Run `sbt "core/testOnly *BindingsOracleSpec"`. Expected: PASS at once if every binding is right. A violation means the binding is wrong, not the fixture: fix the binding and the task that defined it.
- [ ] **Step 4:** Run `sbt test scalafmtCheckAll`. Expected: PASS.
- [ ] **Step 5:** Commit: `git add core && git commit -m "test: check the edit, upload and session requests against recorded paraminfo"`.

### Task 12: `CLAUDE.md` and `CONTRIBUTING.md`

**Files:**
- Modify: `CLAUDE.md` (`GEMINI.md` and `QWEN.md` are symlinks and follow it), `CONTRIBUTING.md`

- [ ] **Step 1:** In `CLAUDE.md`:
  - **Privacy rules**, "No contact in code": credentials come from `MEDIAWIKI4S_BOT_USER` with `MEDIAWIKI4S_BOT_PASSWORD`, or `MEDIAWIKI4S_OAUTH2_TOKEN` (`Credentials.fromEnv`); no test contains credentials for a real wiki and no test writes to one; the container's passwords are generated when it starts and are never written to the repository.
  - **Build & Development Commands:** add `scripts/mediawiki-container.sh up`, `eval "$(scripts/mediawiki-container.sh env)"`, `sbt test` (now with the `Container` specs), `scripts/mediawiki-container.sh down`.
  - **Layering:** the session layer (`session/SessionCore.scala`, the only caller of `Pipeline.run`: cookies, login, tokens, `assert`, repair-once); `wiki.session`; the write half of `wiki.pages`; `modules/Edit.scala` and `modules/Upload.scala`; dry run and write pacing.
  - **Testing:** `TestSession.loggedIn`, `Step.user`, `Step.write`; the tag `Container` beside `Integration`; `ContainerWiki` and its loopback guard.
  - **Known gaps:** remove the line about no session, tokens or cookies, the line that `dryRun` is not acted on, and Project 2's line that the multi-value limit is 50 until Project 3 reads `apihighlimits`. Add: no `clientlogin` and no OAuth 2 authorisation-code flow; an upload holds the whole file in memory and does not resume; no `{{bots}}` exclusion check; only `edit` and `upload` are typed writes.
- [ ] **Step 2:** In `CONTRIBUTING.md`, add a section "Tests that write" after "CI": the four `MEDIAWIKI4S_CONTAINER…` variables and the three credential variables with what each is for; the container commands; that CI's `build` job does not start the container; and the rule, verbatim: "No test contains credentials for a real wiki, and no test logs in to or writes to a real wiki. A test that needs a session is scripted (`TestSession`) or tagged `Container`."
- [ ] **Step 3:** Run `grep -nE "MEDIAWIKI4S_(BOT_USER|BOT_PASSWORD|OAUTH2_TOKEN|CONTAINER|CONTAINER_URL)" CLAUDE.md CONTRIBUTING.md | wc -l`. Expected: at least 8. Run `grep -n "No session, tokens or cookies" CLAUDE.md`. Expected: no output.
- [ ] **Step 4:** Commit: `git add CLAUDE.md CONTRIBUTING.md && git commit -m "docs: session, writes, the container and the rule on credentials"`.

### Task 13: Full verification

- [ ] **Step 1:** Run `sbt clean compile test scalafmtCheckAll`. Expected: every suite in `core`, `cats`, `zio` and `pekko` passes offline; `testkit` compiles; no `Container` or `Integration` test ran; no real wait (the suite's own time is under 10 s, because pacing runs on `VirtualTime`).
- [ ] **Step 2:** Run the container suite on a fresh wiki:

```bash
scripts/mediawiki-container.sh down; scripts/mediawiki-container.sh up
eval "$(scripts/mediawiki-container.sh env)"
sbt "core/testOnly *ContainerSmokeSpec *SessionContainerSpec *RepairContainerSpec *EditContainerSpec *UploadContainerSpec"
sbt "core/testOnly *ContainerSmokeSpec *SessionContainerSpec *RepairContainerSpec *EditContainerSpec *UploadContainerSpec"
scripts/mediawiki-container.sh down
```

Expected: 13 tests pass, both times (the second run proves the specs do not depend on a clean wiki); after `down`, `docker compose -f docker/mediawiki/compose.yml ps -q` prints nothing.

- [ ] **Step 3:** Run `git grep -nE "wikipedia\.org|wikimedia\.org" -- "core/src/test/scala/**/*ContainerSpec.scala" core/src/test/scala/ua/org/wikimedia/mediawiki4s/session`. Expected: no output (no session or container spec names a real wiki). Run `git grep -n "write = true" -- "core/src/test/scala/**/*IntegrationSpec.scala"`. Expected: no output.
- [ ] **Step 4:** Run `git grep -n "pipeline\.run(" -- core/src/main/scala` and `git grep -n "ignorewarnings()" -- core/src/main/scala`. Expected: the first prints only lines of `session/SessionCore.scala`; the second prints one line, inside `PageOps.upload`, guarded by `options.ignoreWarnings`.
- [ ] **Step 5:** Run `git status --short build.sbt core testkit docker scripts CLAUDE.md CONTRIBUTING.md`. Expected: empty, or formatting fixes from Step 1. Stage those paths with `git add -A build.sbt core testkit docker scripts CLAUDE.md CONTRIBUTING.md` and run `python3 scripts/check-private-strings.py --staged`. Expected: no hit. A hit is fixed in the file, never bypassed and never quoted.
- [ ] **Step 6:** Run `python3 scripts/check-private-strings.py --range origin/main..HEAD`. Expected: no file or message hit from this plan's commits.
- [ ] **Step 7:** Commit what Step 5 staged, if anything: `git commit -m "chore: session and writes verification fixes"`.
