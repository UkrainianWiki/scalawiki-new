# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Privacy rules

- **No personal data or local paths in the repository:** files, commit messages and identities carry no names of people, account names, personal email addresses, home folders or local paths of a checkout or worktree. Write repository-relative paths and `{placeholder}` names. This covers docs, plans and specs too.
- **Neutral test data:** fixtures and examples use made-up accounts (`ExampleUser`, `ExampleBot`, `example.org`) with synthetic ids and dates; a response recorded from a live wiki gets its account names and ids replaced.
- **No contact in code:** the HTTP User-Agent names only the project page (`HttpClient.DefaultUserAgent`); an operator's contact comes from `SCALAWIKI_USER_AGENT`. Credentials, if ever needed, come from the environment, never from code, config or tests.
- **Enforced:** the hooks (`git config core.hooksPath .githooks`) and CI's `private-strings` job run `scripts/check-private-strings.py` against a list kept outside the repository. A hit is fixed, never bypassed (no `--no-verify`), and its matched text is never printed or quoted. The list doesn't cover every name, so review for others too ([CONTRIBUTING.md](CONTRIBUTING.md#private-strings)).

## Build & Development Commands

```bash
sbt compile          # Compile all modules
sbt test             # Run all tests (offline; live-API tests are skipped)
sbt "core/testOnly ua.org.wikimedia.scalawiki.action.ParamInfoSpec"  # Run a single test class
sbt clean            # Clean build artifacts
SCALAWIKI_INTEGRATION=1 sbt test   # Also run the live-API tests (tagged Integration)
```

Code formatting uses Scalafmt 3.11.5 (max column 100, `scala3` dialect):
```bash
sbt scalafmtAll       # Format all sources
sbt scalafmtCheckAll  # Check formatting (must pass)
```

## Architecture

**ScalaWiki-New** is a Scala 3 (3.8.3) library for interacting with the MediaWiki API, using sttp4 for HTTP and upickle for JSON.

### Modules

- `core`: `Wiki`, `HttpClient`, the action modules and models. Effect-polymorphic in `F[_]` via the sttp `Backend[F]`.
- `cats`: `import ua.org.wikimedia.scalawiki.cats.syntax.*` adds fs2 stream methods to `Wiki[F]`; needs only `cats.Functor[F]`.
- `zio`: the same for `ZStream` (`ua.org.wikimedia.scalawiki.zio.syntax.*`).
- `pekko`: the same for pekko-stream `Source` (`ua.org.wikimedia.scalawiki.pekko.syntax.*`).

The syntax modules add `categoryMembersStream`, `revisionsStreamByTitle` and `revisionsStreamByPageId`. Revision streams emit one `Page` fragment per API response.

### Layering

1. **HTTP layer** (`HttpClient.scala`): `HttpClient[F]` trait holding a sttp `Backend[F]` and a generic `get[T]`, which deserializes with upickle. It fails in `F` with `ApiError(code, info)` when MediaWiki returns an error body. The User-Agent is `HttpClient.DefaultUserAgent`, overridden by the `SCALAWIKI_USER_AGENT` environment variable.

2. **Site abstraction** (`Wiki.scala`): `Site` trait holds the wiki hostname and derives the API base URL (`https://{host}/w/api.php`). `Wiki[F](host, backend)` is a case class mixing in `HttpClient[F]`, `Site` and the action modules; it is the primary entry point. `Wiki(host)` gives a `Wiki[Identity]` on `DefaultSyncBackend`.

3. **Action modules** (`action/`): Traits that add API-call methods to `Wiki` via mixin composition: `ParamInfoModule`, `CategoryMembersModule`, `RevisionsModule`, `ImageInfoModule`. `RevisionsModule` and `ImageInfoModule` share the `private[scalawiki] PagesByTitle[F]` trait, which follows continuation and merges pages by title. New API actions should follow this pattern.

4. **Models** (`model/`): upickle readers used as the deserialization target for API responses. `imageinfo/` holds the named-tuple `Props` design (see `docs/superpowers/specs/2026-04-18-imageinfo-props-design.md`): `imageInfo(titles, props, limit)` returns `F[List[ImageInfoPage[I]]]`; props combine with `++` and duplicates are rejected.

### Adding a New API Action

- Create a trait in `action/` that extends `Site with HttpClient[F]`.
- Define the API URL with sttp's `uri""` interpolator or `baseUrl.withParams(...)`, always with `format=json` and `formatversion=2`.
- Add a model in `model/` with upickle readers.
- Mix the new trait into `Wiki`. If it gains a stream variant, add it to all three syntax modules in the same change.

### Testing

- `scalatest` (FlatSpec style). Offline tests load fixtures from `core/src/test/resources/<module>/` with `TestFixtures.loadFixture`.
- Live tests are tagged `Integration` and run only with `SCALAWIKI_INTEGRATION=1`.

### Known gaps

- No retry or maxlag handling for HTTP 429/5xx.
- Core `revisionsBy*` follow continuation to the end, so `limit` is a page size, not a cap on total revisions.
- Continuation recursion is not stack-safe for the `Identity` backend on very long continuations.
- `ImageInfoPage` has no flag for invalid titles.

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
