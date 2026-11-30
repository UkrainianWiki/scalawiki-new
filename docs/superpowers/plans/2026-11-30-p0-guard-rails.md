# Project 0: Guard Rails Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make the rules that today hold only on a contributor's machine (compiles, tests pass offline, formatted) hold in CI, fix the Scala baseline, and record the architecture design before any restructuring starts.

**Architecture:** No library code changes. One new GitHub Actions workflow next to the existing `private-strings` one, one build setting, and documentation.

**Tech Stack:** GitHub Actions, sbt 1.10.11, Scala 3.9 LTS, scalafmt 3.11.5, JDK 21 (Temurin).

**Spec:** `docs/superpowers/specs/2026-11-30-api-client-architecture-design.md` ("Project 0: guard rails", decision 1).

**Status:** executed on 2026-11-30 and 2026-12-01; every step is done except the last, which is the owner's (landing on `main` and adding `build` to the required checks). The `build` job passed on the pull request, and a throw-away pull request showed it failing at the formatting step and at the test step.

**Before Task 1 (done 2026-11-30):** the project was renamed to `mediawiki4s` at the owner's request (design decision 23); the suite passed before and after.

## Global Constraints

- Privacy rules of `CLAUDE.md` apply: no names, account names, addresses or local paths in files or commit messages; hooks enabled (`git config core.hooksPath .githooks`); `--no-verify` is never used.
- CI runs no live-API tests: `MEDIAWIKI4S_INTEGRATION` is never set in a workflow.
- Third-party actions are pinned by full commit SHA with the tag in a trailing comment, as `.github/workflows/private-strings.yml` does.
- Workflows declare `permissions: contents: read` and use no secrets, so they also run for pull requests from forks.
- `sbt scalafmtCheckAll` and `sbt test` pass at the end of every task.
- Work happens on a branch (`p0-guard-rails`), never directly on `main`.

## Review Focus

1. **A pull request from a fork.** It gets no secrets. Expect the `build` job to run and pass anyway. Pinned in Task 1 by using no secret in the workflow.
2. **A test tagged `Integration` reaching CI.** Expect it not to run. Pinned in Task 1, Step 4 (the log shows no integration test names).
3. **A dependency that does not resolve or compile on the new Scala version.** Expect the version change to be reverted and the reason recorded, not worked around. Pinned in Task 2, Step 3.
4. **Formatting drift.** Expect CI to fail on an unformatted file. Pinned in Task 1, Step 5.
5. **Research notes committed by accident.** They cite sources whose addresses contain account names. Expect git to ignore them. Pinned in Task 3. (The report under `reports/` passed the private-strings check and is tracked.)

---

## File structure

| File | Change | Responsibility |
|---|---|---|
| `.github/workflows/build.yml` | create | compile, test and formatting check on push to `main` and on every pull request |
| `build.sbt` | modify | Scala version |
| `.gitignore` | modify | keep local research notes out of the tree |
| `CLAUDE.md` | modify | Scala version, pointer to the design and the plans, CI |
| `CONTRIBUTING.md` | modify | what CI checks |
| `docs/superpowers/specs/2026-11-30-api-client-architecture-design.md` | modify (only if Task 2 falls back) | decision 1 |

---

### Task 1: Build-and-test workflow

**Files:**
- Create: `.github/workflows/build.yml`
- Modify: `CONTRIBUTING.md` (new section "CI" after "Setup")

**Interfaces:**
- Produces: a workflow named `Build` with one job whose id and name are both `build` (stable, so a branch ruleset can require it).

- [x] **Step 1:** Look up the latest release tag and its commit SHA for `actions/setup-java` and `sbt/setup-sbt` (`gh api repos/{owner}/{repo}/releases/latest --jq .tag_name`, then `gh api repos/{owner}/{repo}/git/ref/tags/{tag} --jq .object.sha`; for an annotated tag, resolve it once more to the commit). Reuse the `actions/checkout` pin already in `private-strings.yml`.
- [x] **Step 2:** Write `.github/workflows/build.yml`:
  - `on:` `pull_request`, `push` to `main`, `workflow_dispatch`.
  - `permissions: contents: read`; `concurrency` group `build-${{ github.ref }}` with `cancel-in-progress: true`.
  - Job `build`, `runs-on: ubuntu-latest`, `timeout-minutes: 30`.
  - Steps: checkout (`persist-credentials: false`); setup-java with `distribution: temurin`, `java-version: 21`, `cache: sbt`; setup-sbt; then one step per command so the failing stage is visible: `sbt -Dsbt.color=false scalafmtCheckAll`, `sbt -Dsbt.color=false Test/compile`, `sbt -Dsbt.color=false test`.
  - A header comment in the style of `private-strings.yml` saying what the job checks and that it uses no secrets and runs no live tests.
- [x] **Step 3:** Run the same three sbt commands locally. Expected: all three exit 0.
- [x] **Step 4:** Push the branch and open a draft pull request (ask the owner before pushing). Expected: the `build` job passes; its `test` step log contains no test name from an `*IntegrationSpec`.
- [x] **Step 5:** Prove the job can fail. On a throw-away branch off this one, add a blank line with trailing spaces to one Scala file and a `fail("ci check")` to one test, push, and confirm that the formatting step fails; remove the formatting change, push, and confirm that the test step fails. Delete the throw-away branch. Nothing from it is merged.
- [x] **Step 6:** Add the "CI" section to `CONTRIBUTING.md`: the two jobs (`private-strings`, `build`), the three commands `build` runs, and that live tests never run in CI.
- [x] **Step 7:** Commit: `ci: compile, test and check formatting on every push and pull request`.

### Task 2: Scala 3.9 LTS baseline

**Files:**
- Modify: `build.sbt:3`
- Modify: `CLAUDE.md` (the "Scala 3 (3.8.3)" mention in "Architecture")

**Interfaces:**
- Produces: `ThisBuild / scalaVersion` set to the latest `3.9.x` release.

- [x] **Step 1:** Find the latest `3.9.x` version on the official Scala releases page and set `ThisBuild / scalaVersion` to it.
- [x] **Step 2:** Run `sbt clean Test/compile test scalafmtCheckAll`. Expected: exit 0 with no new compiler warnings compared with the run in Task 1, Step 3.
- [x] **Step 3:** If a dependency fails to resolve or compile: revert `build.sbt`, change decision 1 in the design document to "stays on 3.8.3" with the name of the failing artifact and the error's first line, and skip Step 4.
- [x] **Step 4:** Update the version in `CLAUDE.md`. If the sbt launcher warns that `sbt.version` is too old for this Scala version, bump `project/build.properties` to the version the warning names and rerun Step 2.
- [x] **Step 5:** Commit: `build: Scala 3.9 LTS` (or `docs: record why the build stays on Scala 3.8.3`).

### Task 3: Keep research notes out of the tree

**Files:**
- Modify: `.gitignore`

- [x] **Step 1:** Append a section `### Local research ###` with the line `research_notes/`.
- [x] **Step 2:** Run `git status --short`. Expected: the folder is not listed.
- [x] **Step 3:** Run `git check-ignore -v research_notes`. Expected: it is reported with the new rule.
- [x] **Step 4:** Commit: `chore: ignore local research notes`.

### Task 4: Record the design and point the docs at it

**Files:**
- Modify: `CLAUDE.md` (new section "Roadmap" before "Known gaps")
- Already tracked (committed on branch `docs/api-client-design`): `docs/superpowers/specs/2026-11-30-api-client-architecture-design.md`, the six `docs/superpowers/plans/2026-11-30-p{0..5}-*.md` and `reports/MediaWiki API client design.md`. If that branch has not landed on `main`, this branch starts from it.

- [x] **Step 1:** Add "Roadmap" to `CLAUDE.md`: one sentence saying the library is being restructured per the design document, the six plans as a list of links with one line each, and the rule that a change to a signature in the design's "Cross-project contract" updates the design and every later plan in the same commit.
- [x] **Step 2:** In "Known gaps", add after each gap the project that closes it (retry and maxlag: project 1; stack safety on `Identity`: project 1; invalid flag on `ImageInfoPage`: project 2).
- [x] **Step 3:** Run `python3 scripts/check-private-strings.py --staged` after `git add CLAUDE.md`. Expected: exit 0.
- [x] **Step 4:** Commit: `docs: roadmap section pointing at the design and the six plans`.
- [x] **Step 5:** Run `sbt scalafmtCheckAll test`, then `python3 scripts/check-private-strings.py --range origin/main..HEAD`. Expected: both exit 0.
- [ ] **Step 6:** Hand the branch to the owner for landing on `main` as grouped commits. Ask the owner to add `build` to the branch ruleset's required checks; that setting is not changed from here.
