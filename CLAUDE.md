# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Privacy rules

- **No personal data or local paths in the repository:** files, commit messages and identities carry no names of people, account names, personal email addresses, home folders or local paths of a checkout or worktree. Write repository-relative paths and `{placeholder}` names. This covers docs, plans and specs too.
- **Neutral test data:** fixtures and examples use made-up accounts (`ExampleUser`, `ExampleBot`, `example.org`) with synthetic ids and dates; a response recorded from a live wiki gets its account names and ids replaced.
- **No contact in code:** the HTTP User-Agent names only the project page (`HttpClient.DefaultUserAgent`); an operator's contact comes from `SCALAWIKI_USER_AGENT`. Credentials, if ever needed, come from the environment, never from code, config or tests.
- **Enforced:** the hooks (`git config core.hooksPath .githooks`) and CI's `private-strings` job run `scripts/check-private-strings.py` against a list kept outside the repository. A hit is fixed, never bypassed (no `--no-verify`), and its matched text is never printed or quoted. The list doesn't cover every name, so review for others too ([CONTRIBUTING.md](CONTRIBUTING.md#private-strings)).

## Build & Development Commands

```bash
sbt compile          # Compile the project
sbt test             # Run all tests
sbt "testOnly ua.org.wikimedia.scalawiki.action.ParamInfoSpec"  # Run a single test class
sbt clean            # Clean build artifacts
```

Code formatting uses Scalafmt (max column 100, Scala 2.13 dialect):
```bash
sbt scalafmtAll      # Format all sources
```

## Architecture

**ScalaWiki-New** is a Scala 3 library for interacting with the MediaWiki API, using sttp4 for HTTP and upickle for JSON.

### Layering

1. **HTTP layer** (`HttpClient.scala`): `HttpClient` trait with a generic `get[T]` method; `HttpClientDefault` implements it using sttp's `SyncBackend` with upickle deserialization.

2. **Site abstraction** (`Wiki.scala`): `Site` trait holds the wiki hostname and derives the API base URL (`https://{host}/w/api.php`). `Wiki` is a case class that mixes in `HttpClientDefault`, `Site`, and action modules — this is the primary entry point for callers.

3. **Action modules** (`action/`): Traits that add API-call methods to the `Wiki` class via mixin composition. `ParamInfoModule` is the first example. New API actions should follow this pattern.

4. **Models** (`model/`): upickle case class hierarchies with `implicit val rw` readers, used as the deserialization target for API responses.

### Adding a New API Action

- Create a trait in `action/` that depends on `HttpClient with Site`.
- Define the API URL using sttp's `uri""` interpolator.
- Add a model in `model/` with upickle `ReadWriter` macros.
- Mix the new trait into `Wiki`.

### Dependencies

- **sttp.client4** + **sttp.client4.upickle** for HTTP and JSON
- **scalatest** (FlatSpec style) for tests

## Looking Up Library Sources

**Before searching the web for any library API** (sttp, upickle, scalatest etc.), check `target/dep-sources/` first — it contains extracted `.scala`/`.java` source files for all dependencies.

```bash
# One-time setup (re-run after adding new dependencies):
sbt extractDepSources

# Then search directly — much faster than web search:
# grep -r "trait SyncBackend" target/dep-sources/
# grep -r "trait Reader" target/dep-sources/
```

Layout: `target/dep-sources/<org>/<artifact-name>-<version>/` — e.g.:
- `target/dep-sources/com.softwaremill.sttp.client4/core_2.13-4.0.21`
- `target/dep-sources/com.lihaoyi/upickle_2.13-4.4.1`
- `target/dep-sources/org.scalatest/scalatest_2.13-3.2.20`

If `target/dep-sources/` is empty or missing, run `sbt extractDepSources` once.


