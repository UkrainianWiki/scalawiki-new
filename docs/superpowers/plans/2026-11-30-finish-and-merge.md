# Finish & Merge `lazy-core` Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Get `lazy-core` green, fix the correctness bugs found in review, make the modules consistent, and merge everything into the default branch `main` (named `main-1` until 2026-11-30).

**Architecture:** No new layers. Fixes stay inside the existing `HttpClient` → action-module → model structure in `core`, and the `cats`/`zio`/`pekko` syntax modules follow the core changes. Work happens on `lazy-core`, which already holds every other branch's commits.

**Tech Stack:** Scala 3.8.3, sbt 1.10.11, sttp4 4.0.22, upickle, scalatest 3.2.20, cats-effect/fs2, ZIO 2, Pekko Streams.

**Spec:** The review findings below (no separate spec exists; this section is the spec).

---

## Review Findings (2026-11-30)

### Branch topology

All branches lie on **one linear chain**. Each is an ancestor of the next:

```
main-1 (dd46f73, default, "Initial commit"; renamed to main on 2026-11-30)
  └─ old main (6235c25, ParamInfo tests plan)        — Scala 2.13; deleted, contained in lazy-core
       └─ revisions (c80394d, "update to scala 3")   — + revisions, multi-module, zio/cats/pekko
            └─ imageinfo (ce5c896)                    — + OptionalModel experiment, ImageInfo (Approach C)
                 └─ lazy-core (b9c1d00, HEAD)         — + context-bound syntax change ("warning")
```

So no merge conflicts are possible (`main-1` now also has the privacy commit, already merged into `lazy-core`). Merging means fast-forwarding `main-1` to the finished `lazy-core` (81 files, about 8.8k lines ahead). `main`, `revisions` and `imageinfo` add nothing beyond `lazy-core` and can be deleted after the merge. The name `lazy-core` suggests planned work (a lazy core API?) that has no commits yet. That work is out of scope here.

### Build status at `b9c1d00`

| Check | Result |
|---|---|
| `sbt compile` | OK, plus 4 non-exhaustive-match warnings (`case Obj(obj)` readers, `ParameterType`) |
| `core`/`cats`/`pekko` tests | 52 pass. Some of them call live test.wikipedia.org |
| `zio` tests | **Do not compile**: `Exit.getOrThrow` must be called as `getOrThrow()` under Scala 3 (`ZioEffectTestHelpers.scala:15`). Broken since `c80394d` |
| `sbt scalafmtCheckAll` | **Fails.** scalafmt 3.8.3 cannot parse `T: {upickleApi.Reader, IsOption}` (`HttpClient.scala:20`, added in `b9c1d00`). Also 10 files are unformatted |

### Correctness bugs (each one checked against the live API)

1. **`fetchContent = true` returns no content from the live API.** `revisionsUrl` never sends `rvslots=main`, so MediaWiki returns the legacy format, with `content` at the top level of the revision. `Revision.rw` reads only `slots.main.content`, so `content` is always `None`. The test fixtures use the slots format, which hides the bug.
2. **Asking for revisions of more than one title or page id always fails.** `rvlimit` is always sent, and MediaWiki returns `invalidparammix` ("rvlimit … may only be used on a single page").
3. **A missing or invalid page breaks the whole call.** For a missing title the API returns `{"ns":0,"title":"X","missing":true}` with no `pageid`, and `Page.rw` (macroR, `pageid: Long` required) throws.
4. **API errors come out as unreadable parse errors.** MediaWiki answers errors with HTTP 200 and `{"error":{code,info}}`. The response readers then fail on `obj("query")` with `NoSuchElementException`, and the error code is lost.
5. **`ParameterType` values keep their JSON quotes.** `arr.map(_.toString)` turns `"ids"` into `"\"ids\""` (`ParamInfo.scala:58`).
6. **`revisionsUrl` with empty titles and `ids = None` throws** `NoSuchElementException` from `ids.get`.
7. **ImageInfo metadata parsing throws on non-string values.** `MetadataItem` calls `m("value").str`, but real metadata has numbers (`MEDIAWIKI_EXIF_VERSION: 2`) and nested arrays. `ExtMetadataValue.hidden` is never parsed.
8. **ImageInfo results lose their file.** `extractImageInfos` flattens all pages together, so with several titles you can't tell which info belongs to which file. There is no continuation (`iicontinue`), and missing files disappear silently.

### Consistency and hygiene

- **Two test classes share each of four names between `core` and `cats`:** `action.CategoryMembersSpec`, `RevisionsSpec`, `CategoryMembersIntegrationSpec` and `RevisionsIntegrationSpec`. `cats` depends on `core % "test->test"`, so on the `cats` test classpath one copy of each hides the other. `zio`/`pekko` already use suffixes (`*ZIOSpec`, `*PekkoSpec`).
- **Two unrelated `private[scalawiki] buildUrl` overloads are mixed into `Wiki`:** one in CategoryMembers, one in Revisions.
- **`revisionsById` actually sends `pageids`.** The name reads like revision ids.
- **Streams and core treat revisions differently.** The revision streams emit one `Page` fragment per API response (the same page repeats across continuations). Core merges fragments, but keys them by `pageid` in a `Map`, which loses page order.
- **The cats syntax demands `Async[F]`, but only `Functor` is used.**
- **`CategoryMember.pageid: Int`, but `Page.pageid: Long`.**
- **Live integration specs run on every `sbt test`.** This makes the suite flaky and slow when offline.
- **Experiments and demos sit in library sources:** `OptionalModel.scala` (with `@main`), `Wiki.main`, and a design `README.md` under `src/main/scala`. The README also describes an `ImageInfo.reader` that no longer exists.
- **Doc drift.** `CLAUDE.md` (with `GEMINI.md` and `QWEN.md` as symlinks to it) still describes one module, Scala 2.13 and `_2.13` dep-source paths.
- **Personal data (fixed):** the User-Agent hard-coded a personal email and GitHub account, a plan doc repeated them, and the imageinfo fixture named a real Commons user. The privacy rules and the `private-strings` check (`CLAUDE.md` "Privacy rules", `CONTRIBUTING.md`, `scripts/check-private-strings.py`, `.githooks/`, `.github/workflows/private-strings.yml`) were merged into `main-1` first (branch `privacy/private-strings`), and `main-1` was then merged into `lazy-core`. On `lazy-core`, the User-Agent names only the project page (`HttpClient.DefaultUserAgent`, with `SCALAWIKI_USER_AGENT` overriding it), and the fixture uses `ExampleUploader`. The existing commits keep their personal author/committer identity (owner decision: keep the history, clean each PR before merging; see Task 11).

---

## Global Constraints

- Scala `3.8.3`; scalafmt `maxColumn = 100`, `runner.dialect = scala3` (or `scala3future` only if needed for the context-bound syntax).
- Every API call keeps `format=json` and `formatversion=2`.
- Public API renames are allowed (version is `0.1.0-SNAPSHOT`, no consumers). Rename the same method in core and in all three syntax modules in the same commit.
- `sbt test` must pass with **no network access**. Live tests run only when `SCALAWIKI_INTEGRATION=1` is set.
- `sbt scalafmtCheckAll` must pass at the end of every task.
- Use test fixtures in `core/src/test/resources/<module>/` and load them with `TestFixtures.loadFixture`.
- Privacy (`CLAUDE.md` "Privacy rules"): no names, account names, personal addresses or local paths in files, commit messages or identities. Fixtures use `ExampleUser`-style accounts with synthetic ids. The hooks must be enabled (`git config core.hooksPath .githooks`), and `--no-verify` is never used.

## Review Focus

1. **More than 50 titles or page ids in one call.** MediaWiki truncates the list with a `toomanyvalues` warning. Expect a clear `IllegalArgumentException`. Test in Task 4.
2. **A category title without the `Category:` prefix** (the API returns error `invalidcategory`). Expect an `ApiError` whose `code` is `"invalidcategory"`. Test in Task 3.
3. **An input title that MediaWiki normalizes** (`Main_Page` comes back as `Main Page`). Expect the result to carry the API's title, documented in scaladoc. Test in Task 5.
4. **Revisions with hidden fields** (`userhidden`/`commenthidden`, no `user` key). Expect parsing to succeed with the defaults. Test in Task 5.
5. **HTTP 429/5xx or `maxlag` errors.** Expect the failure to show in `F`; there is no retry yet. This is out of scope for this plan and is recorded as a follow-up in Task 10 docs. No test.

---

### Task 1: Restore a green build

**Files:**
- Modify: `zio/src/test/scala/ua/org/wikimedia/scalawiki/ZioEffectTestHelpers.scala:15`
- Modify: `.scalafmt.conf`
- Modify: whatever `scalafmtAll` touches

- [ ] **Step 1:** Change `.getOrThrow` to `.getOrThrow()` in `runZStream`.
- [ ] **Step 2:** Run `sbt "zio/test"`. Expected: `CategoryMembersZIOSpec` and `RevisionsZIOSpec` compile and pass.
- [ ] **Step 3:** In `.scalafmt.conf`, bump `version` to the latest scalafmt 3.x release (it must be ≥ 3.9). Keep `runner.dialect = scala3`. If `HttpClient.scala:20` still fails to parse, switch to `scala3future`.
- [ ] **Step 4:** Run `sbt scalafmtAll` and then `sbt scalafmtCheckAll`. Expected: no errors and no "aren't formatted properly" warnings.
- [ ] **Step 5:** Run `sbt test`. Expected: every suite in all 4 modules passes.
- [ ] **Step 6:** Commit: `build: fix zio test helper for Scala 3, bump scalafmt for new context-bound syntax`.

### Task 2: Test hygiene and mechanical renames (no behavior change)

**Files:**
- Create: `core/src/test/scala/ua/org/wikimedia/scalawiki/Integration.scala`
- Modify: `build.sbt`, every `*IntegrationSpec.scala`
- Rename: `cats/src/test/.../action/{CategoryMembersSpec,RevisionsSpec,CategoryMembersIntegrationSpec,RevisionsIntegrationSpec}.scala` → `…CatsSpec` / `…CatsIntegrationSpec` (rename both the files and the classes)
- Modify: `core/.../action/CategoryMembersModule.scala`, `core/.../action/RevisionsModule.scala`, `cats|zio|pekko/.../syntax.scala`, and the matching specs

**Interfaces:**
- Produces: `object Integration extends org.scalatest.Tag("ua.org.wikimedia.scalawiki.Integration")`
- Produces: `private[scalawiki] def categoryMembersUrl(title: String, limit: Int, cmcontinue: Option[String] = None): Uri` (replaces the CategoryMembers `buildUrl`)
- Produces: `private[scalawiki] def revisionsUrl(titles: Seq[String], pageIds: Seq[Long], limit: Int, rvcontinue: Option[String], fetchContent: Boolean): Uri` (replaces the Revisions `buildUrl`; an empty `pageIds` means "not used")
- Produces: `def revisionsByPageId(pageIds: Seq[Long], limit: Int = 10, fetchContent: Boolean = false): F[List[Page]]` (replaces `revisionsById`), and `revisionsStreamByPageId` with the same parameters in all three syntax modules (replaces `revisionsStreamById`)

- [ ] **Step 1:** Tag every live test with `taggedAs Integration`.
- [ ] **Step 2:** In `build.sbt`, add to `ThisBuild` (or to each project) `Test / testOptions += Tests.Argument(TestFrameworks.ScalaTest, "-l", "ua.org.wikimedia.scalawiki.Integration")`, applied only when `sys.env.get("SCALAWIKI_INTEGRATION")` is not `Some("1")`.
- [ ] **Step 3:** Rename the four cats specs and the two methods described above. Rename the matching test descriptions, for example `"revisionsByPageId" should …`.
- [ ] **Step 4:** Run `sbt test`. Expected: all pass, and the output shows no `IntegrationSpec` test cases. Then run `SCALAWIKI_INTEGRATION=1 sbt test`. Expected: the integration specs run and pass.
- [ ] **Step 5:** Run `grep -rn "buildUrl\|revisionsById\|revisionsStreamById" */src`. Expected: no matches.
- [ ] **Step 6:** Commit: `refactor: tag integration tests, disambiguate test class names and URL builders`.

### Task 3: Surface MediaWiki API errors

**Files:**
- Create: `core/src/main/scala/ua/org/wikimedia/scalawiki/ApiError.scala`
- Modify: `core/.../HttpClient.scala`, `core/.../model/{CategoryMembersResponse,RevisionsResponse,ParamInfo}.scala`
- Create: `core/src/test/resources/errors/invalidcategory.json`, `core/src/test/resources/errors/invalidparammix.json`
- Create: `core/src/test/scala/ua/org/wikimedia/scalawiki/HttpClientSpec.scala`

**Interfaces:**
- Produces: `final case class ApiError(code: String, info: String) extends RuntimeException(s"$code: $info")`
- `HttpClient.get` keeps its signature. When the response body has a top-level `"error"` object, `get` fails in `F` with `ApiError`. Otherwise it decodes to `T` as before.

- [ ] **Step 1: Write the failing tests** in `HttpClientSpec`, using `SyncBackendStub.whenAnyRequest.thenRespondAdjust(fixture)` and `Wiki("test.wikipedia.org", stub)`:
  - `"categoryMembers" should "fail with ApiError on an API error response"`: `intercept[ApiError](wiki.categoryMembers("Foo")).code shouldBe "invalidcategory"`
  - `"revisionsByTitle" should "fail with ApiError(invalidparammix)"`: same pattern, with `.code shouldBe "invalidparammix"` and `.info should include ("rvlimit")`
- [ ] **Step 2:** Run `sbt "core/testOnly *HttpClientSpec"`. Expected: FAIL, with `NoSuchElementException` or `DeserializationException` instead of `ApiError`.
- [ ] **Step 3:** Implement. `get` asks for `asJsonOrFail[ujson.Value]`, then uses `backend.monad.flatMap`. If there is an `error` object, return `monad.error(ApiError(code, info))`. Otherwise return `monad.eval(v.transform(summon[Reader[T]]))`. In the three response readers, replace `{ case Obj(obj) => … }` with `v => val obj = v.obj; …` so the exhaustivity warnings go away.
- [ ] **Step 4:** Run `sbt compile test`. Expected: all pass, and none of the 3 reader warnings remain.
- [ ] **Step 5:** Commit: `feat: surface MediaWiki API errors as ApiError`.

### Task 4: Fix revisions request parameters

**Files:**
- Modify: `core/.../action/RevisionsModule.scala`
- Test: `core/src/test/scala/ua/org/wikimedia/scalawiki/action/RevisionsSpec.scala`

**Interfaces:**
- Consumes: `revisionsUrl` from Task 2.
- Produces: the same signature, now with these rules:
  - `rvslots=main` is added only when `fetchContent`.
  - `rvlimit` is added only when `titles.size + pageIds.size == 1`.
  - `require(titles.isEmpty != pageIds.isEmpty, "exactly one of titles or pageIds must be non-empty")`.
  - `require(titles.size + pageIds.size <= 50, …)`.

- [ ] **Step 1: Write the failing tests.** Inspect the URL passed to a `SyncBackendStub.whenRequestMatches` predicate, as `ImageInfoSpec` does:
  - `"revisionsByTitle" should "send rvslots=main when fetchContent = true"`: URL contains `rvslots=main`.
  - `"revisionsByTitle" should "not send rvslots when fetchContent = false"`.
  - `"revisionsByTitle" should "omit rvlimit for multiple titles"`: `Seq("A","B")` gives a URL without `rvlimit`.
  - `"revisionsByTitle" should "send rvlimit for a single title"`.
  - `"revisionsByTitle" should "reject an empty target"`: `an[IllegalArgumentException] should be thrownBy wiki.revisionsByTitle(Nil)`.
  - `"revisionsByTitle" should "reject more than 50 titles"`: `(1 to 51).map(_.toString)` throws `IllegalArgumentException`.
- [ ] **Step 2:** Run `sbt "core/testOnly ua.org.wikimedia.scalawiki.action.RevisionsSpec"`. Expected: the 6 new tests fail.
- [ ] **Step 3:** Implement the rules in `revisionsUrl`. Add scaladoc to `revisionsByTitle`/`revisionsByPageId`: with several pages, the API returns only the latest revision of each page and ignores `limit`.
- [ ] **Step 4:** Extend `core/.../RevisionsIntegrationSpec` with a test `taggedAs Integration`: `revisionsByTitle(Seq("Sandbox"), limit = 1, fetchContent = true).head.revisions.head.content shouldBe defined`. Run `SCALAWIKI_INTEGRATION=1 sbt "core/testOnly *RevisionsIntegrationSpec"`. Expected: PASS.
- [ ] **Step 5:** Run `sbt test`. Expected: all pass, including the cats/zio/pekko revision specs.
- [ ] **Step 6:** Commit: `fix: request rvslots=main for content, only send rvlimit for single page`.

### Task 5: Handle missing and invalid pages, and keep page order

**Files:**
- Modify: `core/.../model/Page.scala`, `core/.../action/RevisionsModule.scala`
- Create: `core/src/test/resources/revisions/missing.json` (copy the live response: `{"batchcomplete":true,"query":{"normalized":[{"fromencoded":false,"from":"Main_Page","to":"Main Page"}],"pages":[{"pageid":11791,"ns":0,"title":"Main Page","revisions":[{"revid":1,"userhidden":true,"commenthidden":true,"timestamp":"2026-01-01T00:00:00Z"}]},{"ns":0,"title":"NoSuchPageXyz123","missing":true},{"title":"Bad|Title","invalidreason":"…","invalid":true}]}}`)
- Test: `core/.../model/RevisionsSpec.scala`, `core/.../action/RevisionsSpec.scala`

**Interfaces:**
- Produces:
  ```scala
  case class Page(
      pageid: Option[Long] = None,
      ns: Option[Int] = None,
      title: String,
      revisions: List[Revision] = Nil,
      missing: Boolean = false,
      invalid: Boolean = false
  )
  ```
  The syntax modules re-emit `Page` unchanged.

- [ ] **Step 1: Write the failing tests:**
  - model: `RevisionsResponse` parses `missing.json` into 3 pages. `pages(1)` equals `Page(title = "NoSuchPageXyz123", ns = Some(0), missing = true)`, and `pages(2).invalid shouldBe true`.
  - model: the hidden-field revision parses with `user == ""` and `comment == ""`.
  - action: `revisionsByTitle(Seq("Main_Page","NoSuchPageXyz123","Bad|Title"))` returns titles in the order `List("Main Page","NoSuchPageXyz123","Bad|Title")`, which is the API's normalized title, in response order.
  - action: with fixtures `page1`/`page2`, the merged page keeps all revisions in order (the existing assertion still passes).
- [ ] **Step 2:** Run `sbt "core/testOnly *RevisionsSpec"`. Expected: FAIL (missing `pageid`).
- [ ] **Step 3:** Change `Page`. In `revisionsFetch`, key the accumulator by `title` (unique per response after normalization) and keep the order in which each title was first seen. Update the existing tests that build `Page(...)` positionally.
- [ ] **Step 4:** Run `sbt test`. Expected: all pass in all modules.
- [ ] **Step 5:** Commit: `fix: model missing/invalid pages, preserve page order in revisions`.

### Task 6: Fix ParamInfo parameter type values

**Files:**
- Modify: `core/.../model/ParamInfo.scala:56-60`
- Test: `core/.../model/ParamInfoSpec.scala`

- [ ] **Step 1: Write the failing test.** In the categorymembers fixture, the parameter named `prop` has `` `type`.values `` that `should contain ("ids")` and `should not contain ("\"ids\"")`.
- [ ] **Step 2:** Run `sbt "core/testOnly ua.org.wikimedia.scalawiki.model.ParamInfoSpec"`. Expected: FAIL.
- [ ] **Step 3:** Use `_.str` for array elements. Add a fallback case that reads any other JSON value as `ParameterType(List(v.render()))`, which removes the exhaustivity warning.
- [ ] **Step 4:** Run `sbt compile "core/test"`. Expected: PASS and no compile warnings left.
- [ ] **Step 5:** Commit: `fix: ParameterType values no longer include JSON quotes`.

### Task 7: Make ImageInfo parsing robust

**Files:**
- Modify: `core/.../model/imageinfo/package.scala`, `core/.../model/imageinfo/Props.scala`
- Modify: `core/src/test/resources/imageinfo/basic.json` (add metadata items `{"name":"MEDIAWIKI_EXIF_VERSION","value":2}` and `{"name":"Nested","value":[{"name":"a","value":"b"}]}`, plus one extmetadata entry with `"hidden": ""`)
- Test: `core/.../action/ImageInfoSpec.scala`

**Interfaces:**
- Produces: `case class MetadataItem(name: String, value: ujson.Value)`
- Produces: `case class ExtMetadataValue(value: String, source: String, hidden: Boolean = false)`. A non-string `value` is stored as `render()`.
- Produces: `Props.++` throws `IllegalArgumentException` when the two sides share an `iiprop` part.
- Produces: `Props.timestamp` defaults to `""` like the other props.

- [ ] **Step 1: Write the failing tests:**
  - `"imageInfo" should "parse numeric and nested metadata values"`: `md.find(_.name == "MEDIAWIKI_EXIF_VERSION").get.value shouldBe ujson.Num(2)`, and `md should have size 3`.
  - `"imageInfo" should "parse extmetadata hidden flag"`.
  - `"Props.++" should "reject duplicate props"`: `an[IllegalArgumentException] should be thrownBy (Props.url ++ Props.url)`.
- [ ] **Step 2:** Run `sbt "core/testOnly *ImageInfoSpec"`. Expected: FAIL.
- [ ] **Step 3:** Implement the changes listed under Interfaces.
- [ ] **Step 4:** Run `sbt "core/test" scalafmtCheckAll`. Expected: PASS.
- [ ] **Step 5:** Commit: `fix: robust imageinfo metadata parsing, reject duplicate props`.

### Task 8: Return ImageInfo per file, with continuation

**Files:**
- Modify: `core/.../action/ImageInfoModule.scala`, `core/.../model/imageinfo/package.scala`
- Create: `core/src/test/resources/imageinfo/multi_page1.json` (two files, one with `"missing":true`, `continue.iicontinue` set), `core/src/test/resources/imageinfo/multi_page2.json` (the remaining infos for the first file, no `continue`)
- Test: `core/.../action/ImageInfoSpec.scala`

**Interfaces:**
- Produces: `type ImageInfoPage[I <: AnyNamedTuple] = (title: String, missing: Boolean, infos: List[I])` in `model/imageinfo/package.scala`
- Produces: `def imageInfo[I <: AnyNamedTuple](titles: Seq[String], props: Props[I], limit: Int = 1): F[List[ImageInfoPage[I]]]`. The default `limit` changes to `1` (latest version only). Callers that want file history raise it.
- Same rules as Task 4: `require` 1–50 titles; follow `continue.iicontinue` and merge infos by title, keeping first-seen order (the same accumulation as `RevisionsModule.revisionsFetch`).

- [ ] **Step 1: Write the failing tests.** Use a stub that returns `multi_page1` and then `multi_page2`, sequenced like `RevisionsSpec`'s two-page stub:
  - result titles are `List("File:A.jpg", "File:Missing.jpg")`
  - `result(1).missing shouldBe true` and `result(1).infos shouldBe empty`
  - `result(0).infos should have size 3` (2 infos from page 1 plus 1 from page 2)
  - the second request URL contains `iicontinue=`
  - Update the 4 existing tests to use `.head.infos.head`.
- [ ] **Step 2:** Run `sbt "core/testOnly *ImageInfoSpec"`. Expected: FAIL.
- [ ] **Step 3:** Implement. Split the URL builder into `private[scalawiki] def imageInfoUrl(titles: Seq[String], iiprop: String, limit: Int, iicontinue: Option[String]): Uri`.
- [ ] **Step 4:** Run `sbt test`. Expected: PASS.
- [ ] **Step 5:** Commit: `feat: imageInfo returns results per file and follows iicontinue`.

### Task 9: Streaming consistency

**Files:**
- Modify: `cats|zio|pekko/src/main/.../syntax.scala`
- Test: `cats/.../RevisionsCatsSpec.scala`, `zio/.../RevisionsZIOSpec.scala`, `pekko/.../RevisionsPekkoSpec.scala`

**Interfaces:**
- Produces: in the cats syntax, every `(implicit F: Async[F])` becomes `(implicit F: cats.Functor[F])`.
- Decision: revision streams keep emitting **one `Page` fragment per API response**, so the same title can appear more than once, each time with a later slice of revisions. This keeps them lazy. Merging is what core `revisionsBy*` is for. Write this down in scaladoc on all three `revisionsStreamByTitle` methods.

- [ ] **Step 1: Write the test** in each of the 3 specs: `"revisionsStreamByTitle" should "emit one fragment per response for a single page"`. Using the existing `page1`/`page2` fixtures: emitted pages have size 2, both have the same title, and `flatMap(_.revisions)` equals core `revisionsByTitle(...).head.revisions`.
- [ ] **Step 2:** Run `sbt test`. Expected: the new tests pass already (they pin current behavior). If one fails, the streams disagree with each other: fix that stream.
- [ ] **Step 3:** Relax the cats bound and add the scaladoc.
- [ ] **Step 4:** Run `sbt test scalafmtCheckAll`. Expected: PASS.
- [ ] **Step 5:** Commit: `refactor: relax cats stream bounds to Functor, document fragment semantics`.

### Task 10: Remove experiments, fix docs

**Files:**
- Delete: `core/src/main/scala/ua/org/wikimedia/scalawiki/model/OptionalModel.scala`
- Move: `core/src/main/scala/.../model/imageinfo/README.md` → `docs/superpowers/specs/2026-04-18-imageinfo-props-design.md`. Update its code samples to the real API: `reader[ujson.Value].map(props.build)` inline in the module, plus the `ImageInfoPage` return type from Task 8.
- Modify: `core/.../Wiki.scala` (remove `main` and the unused imports), `core/.../model/CategoryMember.scala` (`pageid: Long`)
- Modify: `CLAUDE.md` (`GEMINI.md`/`QWEN.md` are symlinks and follow it). Keep the "Privacy rules" section.

- [ ] **Step 1:** Delete the file and move the README as listed. Remove `Wiki.main`. Change `CategoryMember.pageid` to `Long` and fix the specs that compare against `Int` literals.
- [ ] **Step 2:** Update `CLAUDE.md`:
  - describe the multi-module layout (`core`, `cats`, `zio`, `pekko`) and Scala 3 / scalafmt `scala3`
  - say that `Wiki[F](host, backend)` is the entry point and that `Wiki(host)` gives you `Identity`
  - give the `SCALAWIKI_INTEGRATION=1` flag
  - change dep-source examples to `_3` artifact names
  - add a "Known gaps" line: no retry or maxlag handling for HTTP 429/5xx
- [ ] **Step 3:** Run `sbt clean compile test scalafmtCheckAll`. Expected: all pass, no warnings.
- [ ] **Step 4:** Commit: `chore: remove experiments from main sources, refresh docs`.

### Task 11: Merge

- [ ] **Step 1:** Run the full verification: `sbt clean compile test scalafmtCheckAll`, then `SCALAWIKI_INTEGRATION=1 sbt test`. Expected: all green.
- [ ] **Step 2:** Run `python3 scripts/check-private-strings.py --all` and `--range origin/main..HEAD`. Expected: no file or message hits. Identity hits on the older commits remain: the history is kept. Add the repository secret `PRIVATE_STRINGS` (the list without its comment lines) so CI's `private-strings` job can run. Then run `git push origin lazy-core`.
- [ ] **Step 3:** Open a PR `lazy-core` → `main`. The PR body should list Tasks 1–10 and the branch topology above. Merge with **squash**, as the organization identity, and give the squash commit a message with no private strings. The PR is clean before it merges: the old personal identities stay only on `lazy-core`, never on `main`. CI's PR range check reports those identities, so the maintainer runs `python3 scripts/check-private-strings.py --range <squash>^..<squash>` on the squash commit and checks that it passes before pushing.
- [ ] **Step 4:** After the squash, `git diff origin/main lazy-core` is empty. Keep `lazy-core`: after a squash it holds the commit history. Confirm `git merge-base --is-ancestor origin/<b> origin/lazy-core` for `b` in `revisions imageinfo`, then delete those remote branches (each deletion confirmed with the owner).
- [x] **Step 5:** Default branch: the old `main` was deleted (contained in `lazy-core`) and `main-1` was renamed to `main` on GitHub, before the merge.
