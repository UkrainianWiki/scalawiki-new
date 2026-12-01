# Query Engine and Flagship Read (Project 2) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make "a generator plus `info|revisions|imageinfo`" one typed call that streams complete pages with bounded memory, with the result row typed exactly by the props and fields requested.

**Architecture:** A `QueryBuilder` collects a page set and `PropModule` values; each `.prop` call appends `(name: R)` to a named-tuple row type. One engine (`QueryRun`) splits the page set by the multi-value limit, follows the continuation, merges the fragments of a page until `batchcomplete` and emits through the Project 1 `Pager`, so the stream adapters need no change. `Fields` is a selection of response fields with names checked for distinctness at compile time; module bindings (`Revisions`, `ImageInfo`, `Info`, …) define their fields in one line each. Titles get a pure `TitleCodec` built from `SiteInfo`.

**Tech Stack:** Scala 3 (the version `build.sbt` has: 3.8.3, or 3.9.x after Project 0; named tuples need 3.7 or later), sbt 1.10.11, sttp client4 4.0.22, upickle/ujson 4.4.1, scalatest 3.2.20. No new dependency.

**Spec:** `docs/superpowers/specs/2026-11-30-api-client-architecture-design.md` ("Cross-project contract", "Query engine shapes" and "Pins between projects 2, 3 and 4" are binding; "Project 2: query engine and flagship read" is the scope). This plan builds on what `docs/superpowers/plans/2026-11-30-p1-request-core.md` leaves behind.

**Status:** executed on 2026-12-01; all twenty tasks done, each reviewed, and one task (8b) added during execution; the final whole-branch review passed after one fix wave. Final run: `core` 356 tests, `cats` 10, `zio` 10, `pekko` 5, no compiler warning. Where the code differs from a task's text, the code and the spec are right; the text below is corrected where execution changed it, and the last two sections list what stays open:

- **Task 2:** the field DSL takes the label as a value (`label: String & Singleton`) and types the result by `label.type`, because a singleton type parameter failed named-tuple construction.
- **Tasks 6 and 6a:** the reserved continuation key is `mediawiki4s-batch`, and its value is an offset into the page set (`{offset}` or `{offset}:{size}`), not a chunk index, so a cursor survives a change of the multi-value limit.
- **Task 8b (added):** the prop form of `imageinfo` returns at most `iilimit` versions per file for every page set; a prop module can decline its own continuation; `ImageInfo.history` pages through one file's versions.
- **Task 12:** `SiteInfo.Extension.name` is an `Option[String]`.
- **After the final review:** `PageResult.Invalid.reason` is an `Option[String]`; a `fragments` continuation taken inside a batch is marked `/partial` and resumes `fragments` only; `Revisions` as a prop rejects every enumeration-only parameter; `wiki.pages.exists` compares NFC forms.

## Global Constraints

- Names and signatures of the spec's "Query engine shapes" and "Pins between projects 2, 3 and 4" are used verbatim. Additions are listed under "Decisions this plan adds to the spec".
- `multiValueLimit` is `50` (Project 3 raises it to 500). A request carries at most that many titles, page ids or revision ids; at most `50` (`Revisions.ContentPageLimit`) when revision content is requested.
- Every request carries `format=json` and `formatversion=2` (the pipeline adds them). Minimum MediaWiki 1.43.
- No sentinel values: a field the server may omit is `Option`, a presence flag is `Boolean`. A field is `required` only inside a list item that the server never splits (a revision's `revid` and `timestamp`).
- A field label is the response key as MediaWiki spells it (`parentid`, `descriptionurl`), except where that name is in `Fields.Reserved` (`size` becomes `bytes`) or is a Scala keyword (`new` becomes `newpage`).
- Identifiers are `Long`, timestamps are `java.time.Instant`. There are no opaque `PageId`/`RevId` types: the spec pins `Long` in `PageResult`, `PageText`, `PageRevision` and the page-set methods.
- `core` depends only on sttp client4 and upickle. `ujson.Value` is public only in the raw tier, in `raw` fields of typed results, in `MetadataItem.value` and in the descriptor-author API (`Fields`, `FieldReader`, `PropModule.decode`, `ListModule` item readers).
- The set of methods on `Wiki` grows by exactly `query`, `site`, `pages` and the package-private `multiValueLimit`, `monad`, `runtime`. `session` is Project 3.
- `{Module}Params` classes follow Project 1's shape (private constructor, companion `apply` with the required parameters, one fluent method per optional parameter, `toParams` with prefixed wire names), so Project 4 can replace them.
- Compile-time gate threshold: the 30-field gate source adds at most **5 s** to a warm clean compile of `core`'s tests (measured in a scratch build on Scala 3.8.3: 0.5 s for 30 fields, 1 s for 60, 0.25 s for each further 30-field selection).
- `sbt test` passes offline after every task; live tests are tagged `Integration`. `sbt scalafmtCheckAll` passes after every task (scalafmt 3.11.5, `maxColumn = 100`, `runner.dialect = scala3`).
- Privacy rules of `CLAUDE.md`: fixtures use `ExampleUser`, `ExampleUploader`, `ExampleBot`, `example.org` with synthetic ids and dates; a recorded response is sanitised before it is saved; commit messages and files carry no names, accounts, addresses or local paths. Hooks stay enabled; `--no-verify` is never used. Stage by path, never the whole tree.

## Review Focus

1. **The same page arriving in three fragments with a prop missing from the middle one.** Expect one complete page, emitted once, with the list prop concatenated in arrival order and nothing failing on the fragment that lacks the key. Test in Task 6.
2. **A title that normalises onto another input title** (`Main_Page` and `Main Page`). Expect one page, once; `exists` answers for both input spellings. Tests in Task 6 and Task 14.
3. **A generator batch where every page is missing.** Expect one `Missing` per title, no decoder failure, and the next generator batch still requested. Test in Task 6.
4. **More titles than the limit with one invalid title** (51 titles). Expect two requests, 50 found pages and exactly one `Invalid`; the invalid title does not fail its batch. Test in Task 6.
5. **A selected field the server omits because it is suppressed** (a revision with `userhidden`). Expect `None` for the field and `true` for the flag, not a `DecodeError` and not `""`. Test in Task 7.

## Decisions this plan adds to the spec

- **Row carrier.** `type RowOf[N <: Tuple, V <: Tuple] = NamedTuple.NamedTuple[N, V]` in `query/Row.scala`; `Fields.Row` and `QueryBuilder.Row` are `RowOf[N, V]`. Rows are built and read only through `RowOf.build` and `RowOf.cell`, so the fallback of spec decision 3 changes that one file (Task 3).
- **`Fields.Distinct` is an `inline given`** that fails with `selected twice: {name}. A field or prop may be selected once.` The same evidence guards `QueryBuilder.prop`.
- **`Fields` gains `labels` and `merge`; `PropModule` gains `pageLimit`** (`None` by default; `Some(50)` for revisions with content).
- **`PageResult` gains `Known`** (a page with no row in this wiki that is still readable: a file from a shared repository, a default interface message) **and `map`**. Without it a shared file's `imageinfo` has no place, because `Found` needs a page id.
- **`QueryBuilder` gains `batches`**, one `QueryBatch(pages, titles)` per complete batch; `pages` is its flattening. `exists` needs the title map of the same responses.
- **A list binding returns `ListModule[A] & GeneratorModule`** when the module can generate, so one value serves `wiki.pager(...)` and `wiki.query.generator(...)`.
- **Page-level fields are never `required`.** A continuation fragment may hold only `pageid`, `ns` and `title`, so every field read from the page object is `optional` or a flag and merges across fragments.
- **Three limits of a history.** Total cap: the `n` of `Pager.take(n)` on `Revisions.history`. Per-request size: `RevisionsParams.limit(n)` (`rvlimit`). Server ceiling: `limitMax` (`rvlimit=max`: 500, or 50 with content, ten times that with `apihighlimits`). `Revisions(fields)` as a prop sends no `rvlimit`, which is the latest revision only; a limit on a prop, and any other parameter that only enumerates (`rvdir`, `rvstart`, …), fails inside `F`, because inside `.pages` it would page through the whole history or depend on how a chunk is cut (changed during execution: the first version rejected `rvlimit` only).
- **An empty explicit page set is an empty result with no request, and no batch; no page set at all fails inside `F`.** More than 50 values are batched. (The Project 1 interim bindings failed for both; batching makes the first case a normal input.) (Changed during execution: `batches` on an empty set gave one empty batch at first.)
- **`ImageInfo(fields)` sends no `iilimit`** (the server default is the latest version). The prop form returns at most `iilimit` versions per file for every page set (changed during execution: the first version let `.pages` return every version when the set held one file). MediaWiki continues a file's versions (`iistart`) only when a request holds exactly one file, so the result would depend on how the page set is chunked. A prop module can therefore decline its own continuation (`PropModule.declinedContinuation`): the engine drops the declined keys and marks the module finished for the batch. `imageinfo` declines `iistart`; `ImageInfo.history(title, fields, params)` pages through one file's versions (Task 8b).
- **`badrevids` are not reported as results**; the raw tier has them.
- **Field DSL (Task 2, changed during execution).** The entry points take the label as a value, `label: String & Singleton`, and type the result by `label.type`: with a type parameter `L` the named-tuple construction failed ("Malformed NamedTuple") also on 3.8.3. Literal labels give the same types.
- **`Fields.optionalId`** reads an id for which the server sends 0 to mean none (absent, `null` and 0) as `None`; it is used for `parentid`, `userid`, `lastrevid` and `talkid`. **`Fields.decodeArray(holder, key)`** is the shared reader of an array of rows, used by `Revisions` and `ImageInfo`.
- **`unregistered`.** `Revisions` and `ImageInfo` have a Boolean field `unregistered`, true exactly when the server sends `userid: 0`; the record conversions use it to restore user id 0, which `optionalId` erases (Task 14a).
- **Resume token.** The reserved key is `mediawiki4s-batch`. Its value is `{offset}` (the offset of the current chunk in the deduplicated page-set values) or `{offset}:{size}` while a server continuation is pending in that chunk. A continuation that `fragments` hands out inside a batch carries the suffix `/partial`; `fragments` resumes it, `pages` and `batches` reject it.
- **Smaller shapes.** `PageResult.Invalid.reason` is an `Option[String]` (the server may send no `invalidreason`); `SiteInfo.Extension.name` is an `Option[String]`.
- **`TitleCodec` rules fixed in review.** A `Special:` title may have 512 bytes, any other 255; a text that still begins with `:` after the namespace split is `IllegalCharacter(':')`; a namespace name resolves canonical first, then alias, then local name; lower-casing uses `Locale.ROOT`.
- **`wiki.pages.exists`** compares NFC forms and answers `false` for a special page, also an existing one (the server reports no existence for it); `TitleMap` decodes `fromencoded` entries.
- **"Each page once" holds per chunk of an explicit page set.** The same page reached from two chunks (a title repeated in another spelling, two redirects to one target) is emitted in each.
- **What Project 1's final review already did (2026-12-01):** the interim `Revisions.historyByTitle`/`historyByPageId` send `rvlimit=max` when the params set no limit, so Task 7's rule for `history` continues existing behaviour; `ScriptedBackend.assertExhausted()` rethrows a mismatch that the code under test swallowed (`firstMismatch`); retry waits are logged; a write on a dry-run configuration fails inside `F`.
- **Source-independent records (Task 14a).** Selected rows stay the result type of the API. Beside them the package `record` holds `PageRecord`, `RevisionRecord`, `FileVersionRecord` and `Contributor`, which a dump reader or a database module can also produce; `Revisions`, `Info` and `ImageInfo` each offer a record selection and a conversion. The record shapes come from the field mapping in `docs/superpowers/specs/2026-11-30-sources-and-object-layer-addendum.md`. Two small tasks from the same addendum: a stored continuation resumes in a fresh pager (Task 6a), and thumbnail addresses come from the server (Task 8a). `title` and `record` form the shared model and import nothing from sttp, `api`, `query`, `session`, `modules` or `model`.

## File structure

Roots: `MAIN` = `core/src/main/scala/ua/org/wikimedia/mediawiki4s`, `TEST` = `core/src/test/scala/ua/org/wikimedia/mediawiki4s`, `RES` = `core/src/test/resources`, `KIT` = `testkit/src/main/scala/ua/org/wikimedia/mediawiki4s/testkit`.

| Path | Change | Responsibility |
|---|---|---|
| `MAIN/query/Row.scala` | create | `RowOf`, the row carrier and its two accessors |
| `MAIN/query/Fields.scala` | create | `Fields`, `Fields.Distinct`, `Gate`, `FieldReader`, the field DSL |
| `MAIN/query/PageResult.scala` | create | `PageResult` and its six cases, `QueryBatch`, page classification |
| `MAIN/query/TitleMap.scala` | create | `normalized`, `converted`, `redirects` and `resolve` |
| `MAIN/query/PropModule.scala` | create | `PropModule` |
| `MAIN/query/ListModule.scala` | create | `ListModule`, `GeneratorModule` and their builders |
| `MAIN/query/PageSet.scala` | create | `PageSet` |
| `MAIN/query/QueryBuilder.scala` | create | page set, props, row type, request construction, the four result verbs |
| `MAIN/query/QueryRun.scala` | create | chunk cursor, continuation loop, fragment merge, non-advancing guard (package-private) |
| `MAIN/title/Namespace.scala`, `SiteInfo.scala` | create | `Namespace`; `SiteInfo` and its decoder |
| `MAIN/title/Title.scala`, `TitleCodec.scala` | create | `Title`, `TitleError`; the pure codec |
| `MAIN/modules/Revisions.scala`, `ImageInfo.scala` | rewrite | selected-tier bindings on `Fields`, replacing the interim ones |
| `MAIN/modules/CategoryMembers.scala` | modify | returns `ListModule[CategoryMember] & GeneratorModule` |
| `MAIN/modules/Info.scala`, `CategoryInfo.scala`, `EmbeddedIn.scala`, `SiteInfo.scala` | create | one binding each |
| `MAIN/model/RevisionSlot.scala`, `Protection.scala`, `CategoryInfo.scala`, `EmbeddedInPage.scala` | create | fixed-tier parts with upickle readers |
| `MAIN/model/imageinfo/package.scala` | modify | keeps `MetadataItem`, `ExtMetadataValue` (with `Option`); loses `UrlInfo`, `SizeInfo`, `ImageInfoPage` |
| `MAIN/model/imageinfo/Props.scala`, `MAIN/model/Page.scala`, `MAIN/model/Revision.scala` | delete | replaced by `Fields` rows and `PageResult` |
| `MAIN/record/Sha1.scala`, `Contributor.scala`, `Visibility.scala`, `PageRecord.scala`, `RevisionRecord.scala`, `FileVersionRecord.scala`, `FileSummary.scala`, `AccountRecord.scala` | create (Task 14a) | the source-independent records of the shared model |
| `MAIN/PageOps.scala`, `MAIN/SiteOps.scala` | create | `PageOps` (read half), `PageText`, `PageRevision`; `SiteOps` |
| `MAIN/Wiki.scala` | modify | `query`, `site`, `pages`, `multiValueLimit`, `monad`, `runtime` |
| `KIT/ParamInfoOracle.scala` | modify | `generatorViolations` |
| `RES/query/*.json`, `RES/embeddedin/*.json` | create (hand-made) | conditions that cannot be recorded on demand |
| `RES/flagship/*.json`, `RES/info/pages.json`, `RES/siteinfo/site.json`, `RES/paraminfo/{info,categoryinfo,embeddedin,siteinfo}.json` | create (recorded, sanitised) | flagship sequence, info shapes, site info, oracle input |
| `TEST/query/*Spec.scala`, `TEST/query/QueryTestKit.scala`, `TEST/title/*Spec.scala`, `TEST/modules/*Spec.scala`, `TEST/{PageOps,SiteOps}Spec.scala` | create or rewrite | the tests named in the tasks |
| `TEST/model/RevisionsSpec.scala` | delete | its cases move to `TEST/modules/RevisionsSpec.scala` (Task 7) |
| `cats\|zio\|pekko/src/test/…/{Cats,Zio,Pekko}SyntaxSpec.scala`, `cats/src/test/…/CatsIntegrationSpec.scala` | modify | their one use of the interim `Revisions` |
| `CLAUDE.md` | modify (Task 16) | architecture, "Adding a New API Action", known gaps |

Test steps give each test as its name, then the assertions it makes. `fx(dir, name)` is `Fixtures.load`; a fixture named alone (`page1`) is `Reply.fixture` of the directory the task names. Unless a task says otherwise, `backend = ScriptedBackend.sync(steps*)` and `wiki = Wiki(TestWiki.config, backend)`. Rows are read by field name only, never by position or tuple equality, so the tests hold under the fallback of Task 3.

---

### Task 1: Confirm the starting point

**Status:** done as checks with no commits; the baseline was green (core 149, cats 10, zio 10, pekko 5).


No file changes. Project 1 must have left everything below; if a check fails, stop and finish Project 1 first.

- [x] **Step 1:** Run:
  ```bash
  ls core/src/main/scala/ua/org/wikimedia/mediawiki4s/api/Pager.scala \
     core/src/main/scala/ua/org/wikimedia/mediawiki4s/modules/{CategoryMembers,Revisions,ImageInfo,ParamInfo}.scala \
     testkit/src/main/scala/ua/org/wikimedia/mediawiki4s/testkit/{Fixtures,ScriptedBackend,VirtualTime,TestWiki,ParamInfoOracle}.scala \
     core/src/test/resources/paraminfo/{main,query,json,categorymembers,revisions,imageinfo}.json
  ```
  Expected: 16 paths printed, no `No such file`.
- [x] **Step 2:** Run `git grep -nE "LegacyWiki|PagesByTitle|HttpClient\b" -- "*.scala"`. Expected: no output.
- [x] **Step 3:** Run `git grep -nE "def fromStep|def continued|def violations" -- core/src/main testkit/src/main`. Expected: three hits, in `api/Pager.scala`, `api/ApiRequest.scala` and `testkit/ParamInfoOracle.scala`.
- [x] **Step 4:** Run `git grep -nE "def (query|site|pages|multiValueLimit)\b" -- core/src/main/scala/ua/org/wikimedia/mediawiki4s/Wiki.scala`. Expected: no output (Project 1 does not stub them).
- [x] **Step 5:** Run `grep -n scalaVersion build.sbt`. Expected: `3.8.3` or a `3.9.x`.
- [x] **Step 6:** Run `sbt test scalafmtCheckAll`. Expected: every suite passes offline, no formatting error.
- [x] **Step 7:** Read `MAIN/Wiki.scala` and note the names under which its private constructor holds the sttp `MonadError[F]` and the `ApiRuntime[F]`; Task 5 exposes them.

### Task 2: Row carrier, `Fields` and the field DSL

**Status:** done; reviewed, one fix round (decode failures name the field and key, nested duplicates and empty gates tested); the DSL takes the label as a value (see Interfaces).


**Files:**
- Create: `MAIN/query/Row.scala`, `MAIN/query/Fields.scala`
- Test: `TEST/query/FieldsSpec.scala`

**Interfaces:**
- Consumes: nothing from Project 1 but `ujson`.
- Produces (package `ua.org.wikimedia.mediawiki4s.query`; every signature below compiled in a scratch build on 3.8.3):
  ```scala
  // Row.scala: the only file that knows how a selected row is represented
  type RowOf[N <: Tuple, V <: Tuple] = NamedTuple.NamedTuple[N, V]
  private[mediawiki4s] object RowOf:
    def build[N <: Tuple, V <: Tuple](labels: Vector[String], cells: Array[Object]): RowOf[N, V]
    def cell[N <: Tuple, V <: Tuple](row: RowOf[N, V], index: Int): Any

  // Fields.scala
  /** Which prop values make the server send a field. */
  enum Gate:
    case Always                        // sent whatever is requested; adds no prop value
    case AnyOf(props: Seq[String])     // sent when any of these is requested; never empty
  object Gate:
    def anyOf(prop: String, alternatives: String*): Gate

  trait FieldReader[A]:
    def read(value: ujson.Value): A
  object FieldReader:
    given instant: FieldReader[java.time.Instant]                        // Instant.parse
    given json: FieldReader[ujson.Value]
    given vector[A](using FieldReader[A]): FieldReader[Vector[A]]
    given map[A](using FieldReader[A]): FieldReader[Map[String, A]]
    // lower priority, in a parent trait:
    given fromUpickle[A](using upickle.default.Reader[A]): FieldReader[A]

  final class Fields[N <: Tuple, V <: Tuple] private[mediawiki4s] (/* one spec per field */):
    type Row = RowOf[N, V]
    def labels: Vector[String]
    def values: Set[String]
    def decode(obj: ujson.Obj): Row
    def decodeArray(holder: ujson.Value, key: String): Vector[Row]   // the array under `key`; absent or null is empty
    def merge(earlier: Row, later: Row): Row
    def ++[N2 <: Tuple, V2 <: Tuple](that: Fields[N2, V2])(using
        Fields.Distinct[N, N2]
    ): Fields[Tuple.Concat[N, N2], Tuple.Concat[V, V2]]

  object Fields:
    sealed trait Distinct[A <: Tuple, B <: Tuple]
    val Reserved: Set[String]
    val empty: Fields[EmptyTuple, EmptyTuple]
    def required[A]: Define[A, A]
    def optional[A]: Define[A, Option[A]]
    def optionalId: Define[Long, Option[Long]]      // absent, null and 0 read as None
    def flag(label: String & Singleton, gate: Gate)
        : Fields[label.type *: EmptyTuple, Boolean *: EmptyTuple]
    def flag(label: String & Singleton, gate: Gate, key: String)
        : Fields[label.type *: EmptyTuple, Boolean *: EmptyTuple]
    def computed[T](label: String & Singleton, gate: Gate)(read: ujson.Obj => T)
        : Fields[label.type *: EmptyTuple, T *: EmptyTuple]
    final class Define[A, T] private[Fields] (/* reader and merge of the kind */):
      // gate and key are the label
      def apply(label: String & Singleton)(using FieldReader[A])
          : Fields[label.type *: EmptyTuple, T *: EmptyTuple]
      // key is the label
      def apply(label: String & Singleton, gate: Gate)(using FieldReader[A])
          : Fields[label.type *: EmptyTuple, T *: EmptyTuple]
      def apply(label: String & Singleton, gate: Gate, key: String)(using FieldReader[A])
          : Fields[label.type *: EmptyTuple, T *: EmptyTuple]
  ```
- Changed during execution: the label is a value of type `String & Singleton` and the result is typed by `label.type`; the signatures above are those of the code (a type parameter `L` made the tests' named-tuple construction fail). `optionalId` and `decodeArray` were added in Tasks 7 and 8. A label in `Reserved` also includes `toSeqMap`. A decode failure names the field and the key.
- How this answers the five weaknesses of `Props`: the constructor is `private[mediawiki4s]` and every value comes from the DSL; duplicates are a compile error; the field's type is the reader's result type; label, prop value and key are written once; absence is `Option`.
- Rules:
  - `required`: an absent or `null` key throws `NoSuchElementException` naming label and key (the engine turns it into `DecodeError`); merge keeps the earlier value.
  - `optional`: `None` for an absent or `null` key; merge is `earlier.orElse(later)`.
  - `optionalId`: as `optional`, and a value of 0 is `None`.
  - `flag`: `true` when the key is present and neither `false` nor `null`; merge is `||`.
  - `computed`: the given function; merge keeps the earlier value.
  - A label in `Reserved` is an `IllegalArgumentException` when the field is defined. `Reserved` is exactly `toTuple, size, apply, head, tail, last, init, take, drop, splitAt, map, reverse, zip, toList, toArray, toIArray, toSeqMap`: members every named tuple has, which would compile on a row that lacks the field.
  - `decode` and `merge` produce cells in label order through `RowOf.build`; `RowOf.build` is `Tuple.fromArray(cells)` cast, `RowOf.cell` is `productElement`.
  - `values` covers "a field present if either of two props is requested":
    ```scala
    def values: Set[String] =
      val definite = gates.collect { case Gate.AnyOf(Seq(one)) => one }.toSet
      gates.foldLeft(definite) {
        case (acc, Gate.AnyOf(props)) if !props.exists(acc) => acc + props.head
        case (acc, _)                                       => acc
      }
    ```
  - `Distinct`, exact code (an `@implicitNotFound` variant also compiles but appends the compiler's search trace):
    ```scala
    object Distinct:
      private val instance = new Distinct[EmptyTuple, EmptyTuple] {}
      type Common[A <: Tuple, B <: Tuple] = Tuple.Filter[A, [x] =>> Tuple.Contains[B, x]]
      type FirstCommon[A <: Tuple, B <: Tuple] = Common[A, B] match
        case h *: t => h
      inline given distinct[A <: Tuple, B <: Tuple]: Distinct[A, B] =
        compiletime.summonFrom {
          case _: (Tuple.Disjoint[A, B] =:= true) => instance.asInstanceOf[Distinct[A, B]]
          case _ =>
            compiletime.error(
              "selected twice: " + compiletime.constValue[FirstCommon[A, B]] +
                ". A field or prop may be selected once."
            )
        }
    ```

- [x] **Step 1: Write the failing tests** (`import scala.compiletime.testing.{typeCheckErrors, typeChecks}`; `o(pairs*)` = `ujson.Obj(pairs*)`; `t` = `Instant.parse("2026-01-01T00:00:00Z")`):
  - `"a field" should "take its gate and key from its label"`: for `user = Fields.optional[String]("user")`: `(user.labels, user.values) shouldBe (Vector("user"), Set("user"))`; `user.decode(o("user" -> "ExampleUser")).user shouldBe Some("ExampleUser")`.
  - `"optional" should "be None for an absent and for a null key"`: `user.decode(o()).user` and `user.decode(o("user" -> ujson.Null)).user` are `None`.
  - `"required" should "fail naming the label when the key is absent"`: `intercept[NoSuchElementException](Fields.required[Long]("revid", Gate.anyOf("ids")).decode(o())).getMessage should include("revid")`.
  - `"flag" should "be true only for a present key that is not false"`: for `f = Fields.flag("minor", Gate.anyOf("flags"))`: `o("minor" -> true)` gives `true`; `o()` and `o("minor" -> false)` give `false`.
  - `"a renamed field" should "read its key and keep its label"`: for `b = Fields.optional[Long]("bytes", Gate.anyOf("size"), "size")`: `b.decode(o("size" -> 7)).bytes shouldBe Some(7L)`; `b.values shouldBe Set("size")`.
  - `"++" should "join several fields of one prop"`: for `ids = Fields.required[Long]("revid", Gate.anyOf("ids")) ++ Fields.optional[Long]("parentid", Gate.anyOf("ids"))`: `(ids.values, ids.labels) shouldBe (Set("ids"), Vector("revid", "parentid"))`; for `r = ids.decode(o("revid" -> 5))`: `(r.revid, r.parentid) shouldBe (5L, None)`.
  - `"a field gated by either of two props" should "add the first only when neither is selected"`: for `hidden = Fields.flag("userhidden", Gate.anyOf("user", "userid"))` and `uid = Fields.optional[Long]("userid")`: `hidden.values shouldBe Set("user")`; `(uid ++ hidden).values shouldBe Set("userid")`; `(hidden ++ uid).values shouldBe Set("userid")`.
  - `"an always-present field" should "add no prop value"`: `Fields.optional[String]("contentmodel", Gate.Always).values shouldBe empty`.
  - `"computed" should "take its type from the reader"`: `val c: Fields["content" *: EmptyTuple, Option[String] *: EmptyTuple] = Fields.computed("content", Gate.anyOf("content"))(r => r.value.get("slots").map(_("main")("content").str))` compiles; `c.decode(o("slots" -> o("main" -> o("content" -> "x")))).content shouldBe Some("x")`.
  - `"FieldReader" should "read instants, vectors, maps and upickle types"`: `Fields.required[Instant]("timestamp").decode(o("timestamp" -> "2026-01-01T00:00:00Z")).timestamp shouldBe t`; `Fields.optional[Vector[String]]("tags").decode(o("tags" -> ujson.Arr("a", "b"))).tags shouldBe Some(Vector("a", "b"))`; `Fields.optional[Map[String, Int]]("counts").decode(o("counts" -> o("a" -> 1))).counts shouldBe Some(Map("a" -> 1))`.
  - `"merge" should "fill optionals, or flags and keep the earlier required value"`: for `f = Fields.optional[String]("a") ++ Fields.flag("b", Gate.Always) ++ Fields.required[Long]("c")` and `m = f.merge(f.decode(o("c" -> 1)), f.decode(o("a" -> "x", "b" -> true, "c" -> 2)))`: `(m.a, m.b, m.c) shouldBe (Some("x"), true, 1L)`.
  - `"selecting a field twice" should "not compile and name the field"`: `typeCheckErrors("""Fields.optional[String]("user") ++ Fields.optional[Long]("userid") ++ Fields.optional[String]("user")""").map(_.message) shouldBe List("selected twice: user. A field or prop may be selected once.")`.
  - `"reading a field that was not selected" should "not compile"`: `typeCheckErrors("""Fields.optional[String]("user").decode(ujson.Obj()).comment""").head.message should include("value comment is not a member of")`.
  - `"a reserved label" should "be rejected when the field is defined"`: `Fields.optional[Long]("size")` throws `IllegalArgumentException`; `Fields.Reserved should contain allOf ("size", "head", "map")`; and why: `typeChecks("""Fields.optional[String]("user").decode(ujson.Obj()).size""") shouldBe true`.
- [x] **Step 2:** Run `sbt "core/testOnly *FieldsSpec"`. Expected: does not compile (`Fields` not found).
- [x] **Step 3:** Implement `Row.scala` and `Fields.scala` as listed under Interfaces.
- [x] **Step 4:** Run `sbt "core/test" scalafmtCheckAll`. Expected: PASS (14 new cases).
- [x] **Step 5:** Commit: `git add -A core && git commit -m "feat: Fields, a compile-time-distinct selection of response fields"`.

### Task 3: The compile-time gate

**Status:** done; the gate passed (30-field selection: 18 s, 9 s without it, 8 s again; the difference stays under the 5 s threshold), so named tuples stay and the fallback was not applied.


Decides spec decision 3 before any binding is written on the representation.

**Files:**
- Test: `TEST/query/FieldsGateSpec.scala`

**Interfaces:**
- Consumes: `Fields`, `Gate` (Task 2).
- Produces: a pass or fail verdict; on fail, the fallback below.

- [x] **Step 1: Write the gate source.** In `TEST/query/FieldsGateSpec.scala`, `object Wide` holds thirty one-field definitions `f01` … `f30`, each `Fields.{kind}("f{nn}")` with the kind chosen by `nn % 4`: `0` `optional[String]`, `1` `optional[Long]`, `2` `required[Long]`, `3` `optional[Instant]`; then `val all = f01 ++ f02 ++ … ++ f30` and
  ```scala
  val page = Fields.required[String]("title", Gate.Always) ++
    Fields.computed("revisions", Gate.Always)(p =>
      p("revisions").arr.iterator.map(r => all.decode(r.obj)).toVector)
  ```
  Tests (`json` = a page object titled `"Example"` with one revision in which `f02 = 2`, `f04 = "four"`, `f30 = 30` and every other `required` field is `1`):
  - `"a 30-field selection in a list inside a page row" should "decode with every field typed"`: for `r = Wide.page.decode(json).revisions.head`: `val a: Long = r.f02`, `val b: Option[String] = r.f04`, `val c: Option[Instant] = r.f03`, `val d: Long = r.f30` compile; `(a, b, c, d) shouldBe (2L, Some("four"), None, 30L)`.
  - `it should "reject a field outside the selection in at most 12 lines"`: for `e = typeCheckErrors("Wide.page.decode(ujson.Obj()).revisions.head.f31")`: `e should have size 1`; `e.head.message should startWith("value f31 is not a member of")`; `e.head.message.linesIterator.size should be <= 12`.
  - `it should "name a field selected twice"`: `typeCheckErrors("Wide.all ++ Wide.f07").map(_.message) shouldBe List("selected twice: f07. A field or prop may be selected once.")`.
- [x] **Step 2:** Run `sbt "core/testOnly *FieldsGateSpec"`. Expected: 3 tests pass.
- [x] **Step 3: Measure.** Run:
  ```bash
  sbt -batch "core/Test/compile" \
    "core/clean" "core/Test/compile" \
    'set core / Test / unmanagedSources / excludeFilter := HiddenFileFilter || "FieldsGateSpec.scala"' \
    "core/clean" "core/Test/compile" \
    'set core / Test / unmanagedSources / excludeFilter := HiddenFileFilter' \
    "core/clean" "core/Test/compile"
  ```
  The first compile only warms the compiler. Read sbt's `Total time` of the other three: `with1`, `without`, `with2` (measuring the gate source before and after the run without it cancels the warm-up drift). **Pass:** `min(with1, with2) - without` is at most 5 s, and Step 2 passed. Record the three numbers in the commit message body.
- [x] **Step 4: On pass,** commit: `git add -A core && git commit -m "test: compile-time gate for a 30-field selection passes"`. Skip Step 5.
- [x] **Step 5: On fail, apply the fallback** (verified to compile in the same scratch build, with unchanged field-access syntax):
  - Replace the alias in `MAIN/query/Row.scala` with
    ```scala
    final class SelectedRow[N <: Tuple, V <: Tuple] private[mediawiki4s] (
        labels: Vector[String], cells: Array[Object]) extends Selectable:
      type Fields = NamedTuple.NamedTuple[N, V]
      def selectDynamic(name: String): Any      // cells(labels.indexOf(name))
      // equals, hashCode and toString over labels and cells
    type RowOf[N <: Tuple, V <: Tuple] = SelectedRow[N, V]
    ```
    `RowOf.build` constructs it; `RowOf.cell` indexes `cells`.
  - `Fields.Reserved` becomes `Set.empty` and the labels `bytes` and `newpage` stay as they are; in `FieldsSpec` the reserved-label case keeps only `typeChecks(…) shouldBe false`.
  - In the spec, decision 3 records the fallback and `Fields.Row` reads `type Row = SelectedRow[N, V]`.
  - Later tasks do not change: main code reaches rows only through `RowOf.build`, `RowOf.cell` and `fields.Row`, and tests read rows by field name. Task 11's row-type assertion is written with `Row` members, not tuple literals.
  - Re-run Steps 2 and 3, then commit: `git commit -m "feat: Selectable row, the compile-time gate failed for named tuples"`.

### Task 4: Query value types

**Status:** done; reviewed, one fix round (`resolve` stays local at an interwiki redirect; `ns` is required; malformed pages fail with their JSON).


**Files:**
- Create: `MAIN/query/PageResult.scala`, `MAIN/query/TitleMap.scala`, `MAIN/query/PropModule.scala`, `MAIN/query/ListModule.scala`
- Test: `TEST/query/PageResultSpec.scala`, `TEST/query/TitleMapSpec.scala`, `TEST/query/ListModuleSpec.scala`

**Interfaces:**
- Consumes: `ApiRequest`, `ParamValue`, `PagedCall`, `ApiResponse` (Project 1).
- Produces, verbatim from the spec, with the additions marked:
  ```scala
  sealed trait PageResult[+R]:
    def title: Option[String]
    def map[B](f: R => B): PageResult[B]                                    // added
  object PageResult:
    final case class Found[+R](pageId: Long, ns: Int, title0: String, props: R, raw: ujson.Obj)
        extends PageResult[R]
    final case class Known[+R](ns: Int, title0: String, props: R, raw: ujson.Obj)   // added
        extends PageResult[R]
    final case class Missing(title0: Option[String], pageId: Option[Long]) extends PageResult[Nothing]
    final case class Invalid(title0: String, reason: Option[String]) extends PageResult[Nothing]
    final case class Special(title0: String) extends PageResult[Nothing]
    final case class Interwiki(title0: String, prefix: String) extends PageResult[Nothing]
    private[mediawiki4s] def fromPage[R](page: ujson.Obj)(props: => R): PageResult[R]

  final case class QueryBatch[+R](pages: Vector[PageResult[R]], titles: TitleMap)   // added

  final case class TitleMap(
      normalized: Map[String, String],
      converted: Map[String, String],
      redirects: Map[String, TitleMap.Redirect]):
    def resolve(title: String): String
    def ++(that: TitleMap): TitleMap
  object TitleMap:
    final case class Redirect(to: String, fragment: Option[String], interwiki: Option[String])
    val empty: TitleMap
    private[mediawiki4s] def fromQuery(query: ujson.Obj): TitleMap

  trait PropModule[Name <: String & Singleton, R]:
    def name: Name
    def params: Vector[(String, ParamValue)]
    def decode(page: ujson.Obj): R
    def merge(earlier: R, later: R): R
    /** Most pages one request should carry for this module; None leaves it to the multi-value limit. */
    def pageLimit: Option[Int] = None                                       // added

  trait ListModule[A] extends PagedCall[A]:
    def name: String
    def params: Vector[(String, ParamValue)]
  trait GeneratorModule:
    def generatorParams: Vector[(String, ParamValue)]
  object ListModule:
    def apply[A](name: String, params: => Vector[(String, ParamValue)])(item: ujson.Value => A)
        : ListModule[A]
    def generator[A](name: String, params: => Vector[(String, ParamValue)])(item: ujson.Value => A)
        : ListModule[A] & GeneratorModule
  ```
- Rules:
  - `fromPage`, in this order: `invalid` gives `Invalid(title, invalidreason)` (`None` when the server sends none); `special` gives `Special(title)`; `missing` without `known` gives `Missing(title, pageid)`; `missing` with `known` gives `Known`; otherwise `Found`, and a `Found` without `pageid` is a `NoSuchElementException`, and so is a page without `ns`. `props` is evaluated only for `Found` and `Known`.
  - `resolve`: apply `normalized`, then `converted`, then `redirects` repeatedly, stopping at a title already visited; a title in no map is returned unchanged; a redirect with `tointerwiki` is not followed as a local page.
  - `fromQuery` reads the arrays `normalized` and `converted` (`from`, `to`) and `redirects` (`from`, `to`, `tofragment`, `tointerwiki`); absent sections are empty; `from` of an entry with `fromencoded: true` is percent-decoded (UTF-8).
  - `ListModule`: `request` is `ApiRequest("query", ("list" -> Single(name)) +: params)`; `decodeBatch` maps the array `query.{name}` with `item`, an absent `query` or array is no items, and a `query.{name}` that is not an array fails with a `DecodeError` naming the key (changed during execution: it read as no items). `generatorParams` is `("generator" -> Single(name))` followed by every parameter with `g` prepended to its name.

- [x] **Step 1: Write the failing tests.** `page(json)` = `PageResult.fromPage(ujson.read(json).obj)(7)`.
  - `PageResultSpec`, `"fromPage" should "classify a page object"`:
    - `page("""{"pageid":1,"ns":0,"title":"A"}""")` matches `Found(1L, 0, "A", 7, _)`;
    - `page("""{"ns":0,"title":"A","missing":true}""") shouldBe Missing(Some("A"), None)`;
    - `page("""{"pageid":9,"missing":true}""") shouldBe Missing(None, Some(9L))`;
    - `page("""{"ns":6,"title":"File:Shared.jpg","missing":true,"known":true}""")` matches `Known(6, "File:Shared.jpg", 7, _)`;
    - `page("""{"title":"Bad<Title","invalidreason":"bad","invalid":true}""") shouldBe Invalid("Bad<Title", Some("bad"))`;
    - `page("""{"ns":-1,"title":"Special:Version","special":true}""") shouldBe Special("Special:Version")`;
    - `page("""{"ns":0,"title":"A"}""")` throws `NoSuchElementException`.
  - `it should "not evaluate props for a page without any"`: `PageResult.fromPage(ujson.read("""{"ns":0,"title":"A","missing":true}""").obj)(sys.error("no"))` does not throw.
  - `"map" should "change props and keep the other cases"`: `Found(1L, 0, "A", 7, ujson.Obj()).map(_ + 1)` matches `Found(1L, 0, "A", 8, _)`; `Missing(Some("A"), None).map((_: Int) + 1) shouldBe Missing(Some("A"), None)`; `Found(1L, 0, "A", 7, ujson.Obj()).title shouldBe Some("A")`.
  - `TitleMapSpec`, `"resolve" should "walk normalized, then redirects"`: for `m = TitleMap.fromQuery(ujson.read("""{"normalized":[{"fromencoded":false,"from":"main_Page","to":"Main Page"}],"redirects":[{"from":"Main Page","to":"Example Home","tofragment":"Top"}]}""").obj)`: `m.resolve("main_Page") shouldBe "Example Home"`; `m.resolve("Other") shouldBe "Other"`; `m.redirects("Main Page") shouldBe TitleMap.Redirect("Example Home", Some("Top"), None)`.
  - `it should "stop on a redirect loop"`: with redirects `A` to `B` and `B` to `A`: `resolve("A") shouldBe "B"`.
  - `"++" should "join the sections"`: `(TitleMap.empty ++ m) shouldBe m`.
  - `ListModuleSpec`, `"ListModule.generator" should "serve as a list and as a generator"`: for `m = ListModule.generator("embeddedin", Vector("eititle" -> Single("Template:Example")))(_("title").str)`: `m.request shouldBe ApiRequest("query", "list" -> Single("embeddedin"), "eititle" -> Single("Template:Example"))`; `m.generatorParams shouldBe Vector("generator" -> Single("embeddedin"), "geititle" -> Single("Template:Example"))`.
  - `"decodeBatch" should "read the module's array and treat its absence as no items"`: with `ApiResponse(ujson.read("""{"query":{"embeddedin":[{"title":"A"}]}}"""), Nil, None, true)` gives `Vector("A")`; with body `{"batchcomplete":true}` gives `Vector.empty`.
  - `"params" should "be read on access"`: `ListModule[Int]("x", throw new IllegalArgumentException("no"))(_ => 1)` does not throw; its `.request` does.
- [x] **Step 2:** Run `sbt "core/testOnly *PageResultSpec *TitleMapSpec *ListModuleSpec"`. Expected: does not compile.
- [x] **Step 3:** Implement the four files.
- [x] **Step 4:** Run `sbt "core/test" scalafmtCheckAll`. Expected: PASS.
- [x] **Step 5:** Commit: `git add -A core && git commit -m "feat: PageResult, TitleMap and the module shapes of the query engine"`.

### Task 5: `QueryBuilder`: page set, props and requests

**Status:** done; review clean; `QueryBuilder` gained a package-private `plan(limit)` that `requests(limit)` is built on (Task 6).


**Files:**
- Create: `MAIN/query/PageSet.scala`, `MAIN/query/QueryBuilder.scala`, `TEST/query/QueryTestKit.scala`
- Modify: `MAIN/Wiki.scala`
- Test: `TEST/query/QueryBuilderSpec.scala`

**Interfaces:**
- Consumes: `Fields.Distinct`, `RowOf` (Task 2), `PropModule`, `GeneratorModule` (Task 4), `Wiki` (Project 1).
- Produces:
  ```scala
  enum PageSet:
    case Unset
    case Titles(values: Seq[String])
    case PageIds(values: Seq[Long])
    case RevIds(values: Seq[Long])
    case Generated(module: GeneratorModule)

  final class QueryBuilder[F[_], N <: Tuple, V <: Tuple] private[mediawiki4s] (/* wiki, page set, modules, redirects */):
    type Row = RowOf[N, V]
    def titles(titles: Seq[String]): QueryBuilder[F, N, V]
    def pageIds(ids: Seq[Long]): QueryBuilder[F, N, V]
    def revIds(ids: Seq[Long]): QueryBuilder[F, N, V]
    def generator(module: GeneratorModule): QueryBuilder[F, N, V]
    def prop[Name <: String & Singleton, R](module: PropModule[Name, R])(using
        Fields.Distinct[N, Name *: EmptyTuple]
    ): QueryBuilder[F, Tuple.Append[N, Name], Tuple.Append[V, R]]
    def redirects(): QueryBuilder[F, N, V]
    private[mediawiki4s] def requests(limit: Int): Vector[ApiRequest]     // one per chunk
  object QueryBuilder:
    private[mediawiki4s] def start[F[_]](wiki: Wiki[F]): QueryBuilder[F, EmptyTuple, EmptyTuple]

  // on Wiki[F]
  def query: QueryBuilder[F, EmptyTuple, EmptyTuple]                     // QueryBuilder.start(this)
  private[mediawiki4s] def multiValueLimit: F[Int]                         // 50
  private[mediawiki4s] def monad: sttp.monad.MonadError[F]
  private[mediawiki4s] def runtime: ApiRuntime[F]
  ```
- Produces for tests (`TEST/query/QueryTestKit.scala`):
  ```scala
  object QueryTestKit:
    /** A prop module named `name`: sends `{name}x=1`, reads the page's array `name`, merges with `++`. */
    def counter[Name <: String & Singleton](name: Name, pageLimit: Option[Int] = None)
        : PropModule[Name, Vector[Int]]
    val links: GeneratorModule          // generator=links, gpllimit=max
    def pagesJson(found: Seq[String], invalid: Option[String] = None): String
  ```
  `pagesJson` yields `{"batchcomplete":true,"query":{"pages":[…]}}` with one `{"pageid":i,"ns":0,"title":t}` per found title (`i` counting from 1) and, for `invalid`, `{"title":t,"invalidreason":"bad title","invalid":true}`.
- Rules for `requests(limit)`:
  - Parameters in this order: `prop` (`Multi` of the module names in call order; omitted without a module), then `titles`, `pageids` or `revids` (`Multi` of one chunk) or the generator's `generatorParams`, then `redirects` (`Flag`) when asked, then every module's `params` in call order.
  - Values are deduplicated keeping the first occurrence, then grouped by `min(limit, the smallest pageLimit of the modules)`. A generator is one request. An empty explicit set is no request.
  - `PageSet.Unset` throws `IllegalArgumentException("no page set: call titles, pageIds, revIds or generator")`.
  - A second page-set call replaces the first.

- [x] **Step 1: Write the failing tests** (`import QueryTestKit.*`; `wiki = Wiki(TestWiki.config, ScriptedBackend.sync())`; `sizes(rs, key)` = the number of values of the `Multi` parameter `key` in each request):
  - `"requests" should "name props in call order and carry their parameters"`: `wiki.query.titles(Seq("A", "B")).prop(counter("alpha")).prop(counter("beta")).redirects().requests(50) shouldBe Vector(ApiRequest("query", "prop" -> Multi(Seq("alpha", "beta")), "titles" -> Multi(Seq("A", "B")), "redirects" -> Flag, "alphax" -> Single("1"), "betax" -> Single("1")))`.
  - `it should "split titles, page ids and revision ids by the limit"`: `sizes(wiki.query.titles((1 to 120).map(i => s"T$i")).requests(50), "titles") shouldBe Vector(50, 50, 20)`; `wiki.query.pageIds(1L to 51L).requests(50).map(_.params.head._1) shouldBe Vector("pageids", "pageids")`; `wiki.query.revIds(Seq(7L)).requests(50).head.params shouldBe Vector("revids" -> Multi(Seq("7")))`.
  - `it should "send a repeated value once"`: `wiki.query.titles(Seq("A", "B", "A")).requests(50).head.params shouldBe Vector("titles" -> Multi(Seq("A", "B")))`.
  - `it should "take the smallest page limit of the modules"`: `sizes(wiki.query.titles((1 to 45).map(_.toString)).prop(counter("alpha", Some(20))).requests(500), "titles") shouldBe Vector(20, 20, 5)`.
  - `it should "send a generator's parameters in one request"`: `wiki.query.generator(links).requests(50).map(_.params) shouldBe Vector(links.generatorParams)`.
  - `it should "keep only the last page set"`: `wiki.query.titles(Seq("A")).pageIds(Seq(1L)).requests(50).head.params.map(_._1) shouldBe Vector("pageids")`.
  - `it should "fail without a page set and send nothing for an empty one"`: `wiki.query.requests(50)` throws `IllegalArgumentException`; `wiki.query.titles(Nil).requests(50) shouldBe empty`.
  - `"prop" should "append the module's name and result to the row type"`: `val b = wiki.query.prop(counter("alpha")).prop(counter("beta"))`; `summon[b.Row =:= (alpha: Vector[Int], beta: Vector[Int])]` compiles.
  - `it should "not compile for the same prop twice"`: `typeCheckErrors("""wiki.query.prop(counter("alpha")).prop(counter("alpha"))""").map(_.message) shouldBe List("selected twice: alpha. A field or prop may be selected once.")`.
  - `"multiValueLimit" should "be 50"`: `wiki.multiValueLimit shouldBe 50`.
- [x] **Step 2:** Run `sbt "core/testOnly *QueryBuilderSpec"`. Expected: does not compile.
- [x] **Step 3:** Implement `PageSet`, `QueryBuilder` (without the result verbs of Task 6), `QueryTestKit`, and the four members on `Wiki`.
- [x] **Step 4:** Run `sbt test scalafmtCheckAll`. Expected: PASS in all modules.
- [x] **Step 5:** Commit: `git add -A core && git commit -m "feat: QueryBuilder with a typed row, page sets and batching by the multi-value limit"`.

### Task 6: Query execution: `fragments`, `batches`, `pages`, `titleMap`

**Status:** done; reviewed, one fix round (offset-based resume token, module failures name the page, fragment decoding documented); the reserved key is `mediawiki4s-batch`.


**Files:**
- Create: `MAIN/query/QueryRun.scala`
- Modify: `MAIN/query/QueryBuilder.scala`
- Create (hand-made): `RES/query/three_part1.json`, `three_part2.json`, `three_part3.json`, `normalized.json`, `all_missing1.json`, `all_missing2.json`, `mixed.json`
- Test: `TEST/query/QueryRunSpec.scala`

**Interfaces:**
- Consumes: `QueryBuilder.requests`, `Wiki.request`, `Wiki.monad`, `Wiki.runtime`, `Wiki.multiValueLimit` (Task 5), `Pager.fromStep`, `Batch`, `Continuation`, `DecodeError` (Project 1), `PageResult.fromPage`, `TitleMap.fromQuery` (Task 4).
- Produces, on `QueryBuilder[F, N, V]`:
  ```scala
  def pages: Pager[F, PageResult[RowOf[N, V]]]       // complete pages, one batch per step
  def fragments: Pager[F, PageResult[RowOf[N, V]]]   // what each response holds, one response per step
  def batches: Pager[F, QueryBatch[RowOf[N, V]]]     // one item per complete batch
  def titleMap: F[TitleMap]
  // `collect` was removed after the final review: it had no caller (`PageOps` maps results itself)
  ```
  and `private[mediawiki4s] object QueryRun { val ChunkKey = "mediawiki4s-batch" }` with the engine class beside it.
- Rules (the algorithm the signatures do not determine):
  1. **Cursor.** A step's `Continuation` holds the server's keys plus `ChunkKey` (`mediawiki4s-batch`), the resume position, which is removed before `request.continued(…)` and never sent. Its value is the offset of the current chunk's first value in the deduplicated page-set values (`{offset}`; absent means 0), followed by `:{size}` (the chunk's size) while a server continuation is pending in that chunk; a generator's token carries offset 0. A token that is malformed, runs past the page set or has size 0 fails inside `F` with `IllegalArgumentException`, sending nothing. A `fragments` continuation taken inside a batch carries the suffix `/partial` (`{offset}:{size}/partial`): `fragments` resumes it, `pages` and `batches` reject it with `IllegalArgumentException`, because they would return partial pages. (Changed during execution: the first version stored the index of the current chunk, which would skip titles when a cursor saved at one multi-value limit is resumed at another.)
  2. **One `batches` step** for chunk `i`:
     ```
     acc = empty; cont = server keys of the cursor; seen = {}
     loop:
       response = wiki.request(requests(i).continued(cont))
       acc += pages, interwiki entries and title map of response
       if response.batchComplete or response.continuation is empty:
         next = response.continuation + (ChunkKey -> "{offset}:{size}")   when the server continues
              | Continuation(ChunkKey -> "{offset of chunk i + 1}")           when chunk i + 1 exists
              | None
         return Batch(Vector(QueryBatch(acc.pages, acc.titles)), next, all warnings of the step)
       if response.continuation is in seen (seeded with the cursor's own keys): fail with DecodeError("continuation did not advance")
       seen += response.continuation; cont = response.continuation
     ```
     The loop runs on `runtime.loop`. The limit and the requests are read inside `F`, so `.pages` itself never throws. Zero chunks give no batch and no request (changed during execution: `batches` gave one empty batch at first).
  3. **Accumulator.** A page's key is its `pageid` when present, else its `title`; pages keep first-seen order. Each fragment is decoded on arrival by every module and joined with `module.merge(earlier, later)`. `raw` is merged key by key: a key only in the later fragment is added, two arrays are concatenated, anything else keeps the earlier value. `query.interwiki` entries (`title`, `iw`) become `Interwiki` after the pages. Title maps are joined with `++`. Classification (`PageResult.fromPage`) runs on the merged `raw`.
  4. **`fragments`.** One response per step, pages as that response holds them, no merging; `next` as in rule 2. Its item count is the sum over responses.
  5. **`pages`** flattens `batches`. (`collect`, which flattened and applied a partial function, was removed after the final review: it had no caller.)
  6. **`titleMap`** sends the same requests without `prop` and without module parameters, follows every continuation and joins the maps.
  7. A module's `decode` or `merge` throwing anything but a `WikiError` becomes `DecodeError`; the failure names the page.
  8. Every fragment is decoded on arrival, also for pages that end up missing, so a prop module reads an absent key as empty. Interwiki entries arrive in `query.interwiki`, not in `query.pages`.

- [x] **Step 1: Create the fixtures.**

```json
// RES/query/three_part1.json
{"continue":{"betacontinue":"b1","continue":"||alpha"},"query":{"pages":[{"pageid":1,"ns":0,"title":"Example A","alpha":[1],"beta":[10]},{"pageid":2,"ns":0,"title":"Example B","alpha":[2]}]}}
// RES/query/three_part2.json
{"continue":{"betacontinue":"b2","continue":"||alpha"},"query":{"pages":[{"pageid":1,"ns":0,"title":"Example A"},{"pageid":2,"ns":0,"title":"Example B","beta":[20]}]}}
// RES/query/three_part3.json
{"batchcomplete":true,"query":{"pages":[{"pageid":1,"ns":0,"title":"Example A","beta":[11]},{"pageid":2,"ns":0,"title":"Example B"}]}}
// RES/query/normalized.json
{"batchcomplete":true,"query":{"normalized":[{"fromencoded":false,"from":"Main_Page","to":"Main Page"}],"redirects":[{"from":"Main Page","to":"Example Home"}],"pages":[{"pageid":1,"ns":0,"title":"Example Home","alpha":[1]}]}}
// RES/query/all_missing1.json
{"batchcomplete":true,"continue":{"gplcontinue":"1|0|Example_C","continue":"gplcontinue||"},"query":{"pages":[{"ns":0,"title":"Example A","missing":true},{"ns":0,"title":"Example B","missing":true}]}}
// RES/query/all_missing2.json
{"batchcomplete":true,"query":{"pages":[{"ns":0,"title":"Example C","missing":true}]}}
// RES/query/mixed.json
{"batchcomplete":true,"query":{"interwiki":[{"title":"w:Example","iw":"w"}],"pages":[{"ns":-1,"title":"Special:Version","special":true},{"ns":6,"title":"File:Shared.jpg","missing":true,"known":true,"alpha":[5]}]}}
```

- [x] **Step 2: Write the failing tests** (`import QueryTestKit.*`; `q(pairs*)` = `Step.api` of `"action" -> "query"` plus `pairs`; `ab` = `"prop" -> "alpha|beta", "alphax" -> "1", "betax" -> "1"`; `two(w)` = `w.query.titles(Seq("Example A", "Example B")).prop(counter("alpha")).prop(counter("beta"))`; `three` = the steps `q(ab*, "titles" -> "Example A|Example B")(three_part1)`, the same plus `"betacontinue" -> "b1", "continue" -> "||alpha"` (`three_part2`), the same plus `"betacontinue" -> "b2", "continue" -> "||alpha"` (`three_part3`)):
  - `"pages" should "merge a page that arrives in three fragments, one of them without the prop"` (Review Focus 1): script `three`; for `result = two(wiki).pages.all`: `result.map(_.title) shouldBe Vector(Some("Example A"), Some("Example B"))`; the first matches `Found(1L, 0, "Example A", p, raw)` with `(p.alpha, p.beta) shouldBe (Vector(1), Vector(10, 11))` and `raw("beta").arr.map(_.num.toInt) shouldBe Seq(10, 11)`; the second has `(p.alpha, p.beta) shouldBe (Vector(2), Vector(20))`; `backend.assertExhausted()`.
  - `"fragments" should "emit what each response holds"`: script `three`: for `f = two(wiki).fragments.all`: `f should have size 6`; `f(2)` (page A of the second response) has `props.beta shouldBe empty`.
  - `"batches" should "answer once for two spellings of one title"` (Review Focus 2): `q("prop" -> "alpha", "alphax" -> "1", "titles" -> "Main_Page|Main Page", "redirects" -> "")(normalized)`: for `b = wiki.query.titles(Seq("Main_Page", "Main Page")).redirects().prop(counter("alpha")).batches.all`: `b should have size 1`; `b.head.pages.map(_.title) shouldBe Vector(Some("Example Home"))`; `b.head.titles.resolve("Main_Page") shouldBe "Example Home"`; `b.head.titles.resolve("Main Page") shouldBe "Example Home"`.
  - `"pages" should "report every page of an all-missing generator batch and go on"` (Review Focus 3): `q("generator" -> "links", "gpllimit" -> "max", "prop" -> "alpha", "alphax" -> "1")(all_missing1)`, the same plus `"gplcontinue" -> "1|0|Example_C", "continue" -> "gplcontinue||"` (`all_missing2`): `wiki.query.generator(links).prop(counter("alpha")).pages.all shouldBe Vector(Missing(Some("Example A"), None), Missing(Some("Example B"), None), Missing(Some("Example C"), None))`; `backend.assertExhausted()`.
  - `it should "batch 51 titles and report the one invalid title once"` (Review Focus 4): `input = (1 to 9).map(i => s"T$i") ++ Seq("Bad<Title") ++ (10 to 50).map(i => s"T$i")`; steps `q("titles" -> input.take(50).mkString("|"))(Reply.json(pagesJson(input.take(50).filterNot(_ == "Bad<Title"), Some("Bad<Title"))))` and `q("titles" -> "T50")(Reply.json(pagesJson(Seq("T50"))))`: for `r = wiki.query.titles(input).pages.all`: `r should have size 51`; `r.count(_.isInstanceOf[Found[?]]) shouldBe 50`; `r.collect { case i: Invalid => i } shouldBe Vector(Invalid("Bad<Title", Some("bad title")))`; `backend.assertExhausted()`.
  - `it should "request the next generator batch only when the first is used up"`: the script of Review Focus 3: `wiki.query.generator(links).prop(counter("alpha")).pages.take(2) should have size 2`; `backend.sent should have size 1`.
  - `it should "fail with DecodeError when a continuation repeats inside a batch"`: the first two steps of `three`, then the third step of `three` replying `three_part2` again, so the server answers the `b2` request with `b2`: `intercept[DecodeError](two(wiki).pages.all).getMessage should include("did not advance")`; `backend.sent should have size 3`.
  - `it should "classify special, shared and interwiki results"`: `q("prop" -> "alpha", "alphax" -> "1", "titles" -> "Special:Version|File:Shared.jpg|w:Example")(mixed)`: the result is `Special("Special:Version")`, then `Known(6, "File:Shared.jpg", p, _)` with `p.alpha shouldBe Vector(5)`, then `Interwiki("w:Example", "w")`.
  - `it should "keep missing page ids apart and treat a response without query as no pages"`: `q("pageids" -> "999999998|999999999")(Reply.fixture("/revisions", "missing_pageids"))`: `wiki.query.pageIds(Seq(999999998L, 999999999L)).pages.all shouldBe Vector(Missing(None, Some(999999998L)), Missing(None, Some(999999999L)))`. `q("titles" -> "A")(Reply.fixture("/revisions", "no_query"))`: `wiki.query.titles(Seq("A")).pages.all shouldBe empty`.
  - `it should "fail inside F without a page set, and send nothing for an empty one"`: `val p = wiki.query.prop(counter("alpha")).pages` does not throw; `p.all` throws `IllegalArgumentException`; `wiki.query.titles(Nil).pages.all shouldBe empty`; `backend.sent shouldBe empty`. With `Wiki(TestWiki.config, ScriptedBackend.future())`, `query.pages.all` is a `Future` failed with `IllegalArgumentException`.
  - `it should "turn a decoder failure into DecodeError and pass an API error through"`: a module whose `decode` throws `IllegalStateException`, script `q("prop" -> "boom", "titles" -> "A")(Reply.json(pagesJson(Seq("A"))))`: `.pages.all` throws `DecodeError`. `q("titles" -> "A|B")(Reply.fixture("/errors", "invalidparammix"))`: `intercept[ApiError](wiki.query.titles(Seq("A", "B")).pages.all).code shouldBe "invalidparammix"`.
  - `it should "carry the warnings of its responses"`: `q("titles" -> "A")(Reply.fixture("/warnings", "unrecognizedvalues"))`: `wiki.query.titles(Seq("A")).batches.step(None).warnings.map(_.code) shouldBe List("unrecognizedvalues")`.
  - `"titleMap" should "send the page set without props"`: `q("titles" -> "Main_Page|Main Page", "redirects" -> "")(normalized)`: `wiki.query.titles(Seq("Main_Page", "Main Page")).redirects().prop(counter("alpha")).titleMap.resolve("Main_Page") shouldBe "Example Home"`; `backend.assertExhausted()`.
- [x] **Step 3:** Run `sbt "core/testOnly *QueryRunSpec"`. Expected: does not compile (`pages` missing).
- [x] **Step 4:** Implement `QueryRun` and the five members on `QueryBuilder`.
- [x] **Step 5:** Run `sbt test scalafmtCheckAll`. Expected: PASS.
- [x] **Step 6:** Commit: `git add -A core && git commit -m "feat: merge page fragments until batchcomplete, with a guard against a stuck continuation"`.

### Task 6a: A stored continuation resumes in a fresh pager

**Status:** done; review clean; the resume cases pass on a second `Wiki` over a second backend; an overflowing size and a chunk size of 0 are rejected.


**Files:**
- Modify: `MAIN/query/QueryRun.scala` (only if the tests fail)
- Test: `TEST/query/QueryResumeSpec.scala`

**Interfaces:**
- Consumes: `QueryBuilder.batches`, `fragments`, `pages` (Task 6); `Continuation(params)` and `continuation.params` (Project 1).
- Produces: no new member. Rule: a continuation handed out by `pages`, `fragments` or `batches` is a complete resume token. Besides the API's `continue` keys it carries the position in the batch sequence of an explicit page set under the reserved key `mediawiki4s-batch`, which is never sent to the server; its value is the offset form of Task 6, not the index of a chunk (changed during execution). A pager built again from an equal query, on another `Wiki` instance, resumes from it. A consumer that runs one step per job stores `continuation.params` as text and needs nothing else.

- [x] **Step 1: Write the failing tests**
  - `"A stored continuation" should "resume a batched title query in a fresh pager"`: 120 titles `T1` to `T120`, `multiValueLimit` 50. The first backend is scripted with the request for `T1` to `T50` only; `val first = wiki.query.titles(titles).prop(Info()).batches.step(None)`; `val saved: Map[String, String] = first.next.get.params`. A second `Wiki` over a backend scripted with the requests for `T51` to `T100` and `T101` to `T120`: `val second = wiki2.query.titles(titles).prop(Info()).batches.step(Some(Continuation(saved)))`; the pages of `second.items` are titled `T51` to `T100`; one more step returns `T101` to `T120` with `next shouldBe None`; `backend2.assertExhausted()`.
  - `it should "resume a generator query"`: a `categorymembers` generator whose first reply carries `"continue":{"gcmcontinue":"page|4142|7","continue":"gcmcontinue||"}` and `batchcomplete`; `saved` contains `"gcmcontinue" -> "page|4142|7"`; the first request of a fresh pager given `Continuation(saved)` carries `gcmcontinue=page|4142|7` and `continue=gcmcontinue||`.
  - `it should "never send the reserved key"`: in both cases no `SentRequest.params` has the key `mediawiki4s-batch`.
- [x] **Step 2:** Run `sbt "core/testOnly *QueryResumeSpec"`. Expected: FAIL if the batch position lives only inside the pager object; PASS if Task 6 already encoded it in the continuation.
- [x] **Step 3:** If failing, move the batch position into the continuation under `mediawiki4s-batch` and strip that key before a request is built.
- [x] **Step 4:** Run `sbt "core/testOnly *QueryResumeSpec *QueryRunSpec"`. Expected: all pass.
- [x] **Step 5:** Commit: `git add -A core && git commit -m "test: a stored continuation resumes a query in a fresh pager"`.

### Task 7: `Revisions` binding

**Status:** done; reviewed, one fix round (`optionalId` for `parentid` and `userid`, a hidden-slot case); 20 interim cases were replaced by 16 and the interim `Revisions`, `Page` and `Revision` were deleted.


**Files:**
- Rewrite: `MAIN/modules/Revisions.scala`, `TEST/modules/RevisionsSpec.scala`, `TEST/modules/RevisionsIntegrationSpec.scala`
- Create: `MAIN/model/RevisionSlot.scala`
- Delete: `MAIN/model/Page.scala`, `MAIN/model/Revision.scala`, `TEST/model/RevisionsSpec.scala`
- Modify: `TEST/modules/BindingsOracleSpec.scala` (the revisions line), the `{Cats,Zio,Pekko}SyntaxSpec.scala` case that built `Revisions.byTitles(Nil)`, `cats/src/test/…/CatsIntegrationSpec.scala`

**Interfaces:**
- Consumes: `Fields`, `Gate` (Task 2), `PropModule` (Task 4), `QueryBuilder` (Tasks 5 and 6), `PagedCall` (Project 1).
- Produces:
  ```scala
  // model
  final case class RevisionSlot(contentmodel: Option[String], contentformat: Option[String],
      content: Option[String], texthidden: Boolean = false, textmissing: Boolean = false)

  final class RevisionsParams /* private constructor; Project 1's prop, slots, limit, toParams, plus: */:
    def limitMax: RevisionsParams              // rvlimit=max
    def dir(value: String): RevisionsParams    // rvdir: "newer" or "older"

  /** Response tier: selected. */
  object Revisions:
    val ContentPageLimit: Int = 50
    // one val per row of the table below
    def apply[N <: Tuple, V <: Tuple](fields: Fields[N, V], params: RevisionsParams = RevisionsParams())
        : PropModule["revisions", Vector[RowOf[N, V]]]
    def history[N <: Tuple, V <: Tuple](title: String, fields: Fields[N, V],
        params: RevisionsParams = RevisionsParams()): PagedCall[RowOf[N, V]]
    def historyById[N <: Tuple, V <: Tuple](pageId: Long, fields: Fields[N, V],
        params: RevisionsParams = RevisionsParams()): PagedCall[RowOf[N, V]]
  ```
  | `val` | Definition (`import Fields.*`) |
  |---|---|
  | `ids` | `required[Long]("revid", Gate.anyOf("ids")) ++ optionalId("parentid", Gate.anyOf("ids"))` |
  | `timestamp` | `required[Instant]("timestamp")` |
  | `user`, `comment`, `parsedcomment`, `sha1` | `optional[String]("{name}")` |
  | `userid` | `optionalId("userid")` |
  | `userhidden`, `anon` | `flag("{name}", Gate.anyOf("user", "userid"))` |
| `unregistered` | `computed("unregistered", Gate.anyOf("userid"))(…)`: true exactly when the server sends `userid: 0` (added in Task 14a) |
  | `commenthidden` | `flag("commenthidden", Gate.anyOf("comment", "parsedcomment"))` |
  | `size` | `optional[Long]("bytes", Gate.anyOf("size"), "size")` |
  | `flags` | `flag("minor", Gate.anyOf("flags"))` |
  | `tags` | `optional[Vector[String]]("tags")` |
  | `content` | `computed("content", Gate.anyOf("content"))(…)`: `slots.main.content` as `Option[String]` |
  | `slots` | `computed("slots", Gate.anyOf("content"))(…)`: every slot as `Map[String, RevisionSlot]`, empty when absent |
- Rules:
  - `rvprop` is `Multi` of `fields.values` sorted, replacing any `prop` the params carry, omitted when empty. `rvslots` is added as `Multi(Seq("main"))` when `content` is among the values and the params set no `rvslots`. The other parameters are the params' own.
  - As a prop: `decode` reads the page's `revisions` array (absent is empty); `merge` is `++`; `pageLimit` is `Some(ContentPageLimit)` when `content` is among the values, else `None`. `params` throws `IllegalArgumentException("rvlimit pages one page's history: use Revisions.history")` when the params carry a limit; the engine reads it inside `F`. The same holds for `rvdir` and every other enumeration-only parameter the params class can set (`rvstart`, `rvend`, `rvstartid`, `rvendid`, `rvuser`, `rvexcludeuser`, `rvtag`), and each such method says "only for `Revisions.history`" (changed during execution: only `rvlimit` was rejected at first).
  - `history`/`historyById`: `ApiRequest("query", "prop" -> Single("revisions"), "titles" -> Multi(Seq(title)), …)` (or `pageids`), with `rvlimit=max` when the params set none. Items are that page's revisions; no page, or a missing one, is no items. `Pager.take(n)` is the total cap.

- [x] **Step 1: Write the failing tests.** `meta` = `Revisions.ids ++ Revisions.timestamp ++ Revisions.user ++ Revisions.userid ++ Revisions.comment`; `base(pairs*)` = `Step.api` of `"action" -> "query", "prop" -> "revisions", "rvprop" -> "comment|ids|timestamp|user|userid"` plus `pairs`; `withContent(pairs*)` = the same with `"rvprop" -> "comment|content|ids|timestamp|user|userid", "rvslots" -> "main"`; `cont(token)` = `"rvcontinue" -> token, "continue" -> "||"`, `cont` = `cont("20231027145510|1182154321")`; `page1With(token)` as in Project 1; fixtures are those of `RES/revisions/`; `revs(w)` = `w.query.titles(Seq("Main Page")).prop(Revisions(meta))`.
  - `"Revisions" should "merge a page's revisions across the continuation"`: `base("titles" -> "Main Page")(page1)`, the same plus `cont` (`page2`): `revs(wiki).pages.all` is one `Found(15580374L, 0, "Main Page", p, _)` with `p.revisions.map(_.revid) shouldBe Vector(1182154321L, 1182154000L)`, `p.revisions.head.timestamp shouldBe Instant.parse("2023-10-27T14:55:10Z")`, `(p.revisions.head.user, p.revisions.head.parentid) shouldBe (Some("ExampleUser"), Some(1182154000L))`. With the same script, `revs(wiki).fragments.all should have size 2`.
  - `it should "select pages by id"`: `base("pageids" -> "15580374")(page1)`, the same plus `cont` (`page2`): `wiki.query.pageIds(Seq(15580374L)).prop(Revisions(meta)).pages.all.head` has 2 revisions.
  - `it should "ask for content with rvslots=main and read the main slot"`: `withContent("titles" -> "A")(page2)`: `p.revisions.head.content shouldBe Some("This is the previous content...")`.
  - `it should "send no rvslots without content, and give the row no content field"`: `base("titles" -> "A")(page2_no_content)` runs to `backend.assertExhausted()`; `typeCheckErrors("revs(wiki).pages.all.collect { case Found(_, _, _, p, _) => p.revisions.head.content }") should not be empty`.
  - `it should "read every slot when slots are selected and keep the caller's rvslots"`: `Step.api("action" -> "query", "prop" -> "revisions", "rvprop" -> "content|ids", "rvslots" -> "*", "titles" -> "A")(page2)` for `Revisions(Revisions.ids ++ Revisions.slots, RevisionsParams().slots("*"))`: `p.revisions.head.slots("main").content shouldBe Some("This is the previous content...")`.
  - `it should "give None and a true flag for a suppressed user and comment"` (Review Focus 5): `base("titles" -> "Main_Page|NoSuchPageXyz123|Bad<Title")(missing)` for `Revisions(meta ++ Revisions.userhidden ++ Revisions.commenthidden)`: the result is `Found(11791L, 0, "Main Page", p, _)`, `Missing(Some("NoSuchPageXyz123"), None)` and an `Invalid` with `title0 shouldBe "Bad<Title"` and `reason.get should include("invalid characters")`; for `r = p.revisions.head`: `(r.revid, r.user, r.comment, r.userhidden, r.commenthidden) shouldBe (1L, None, None, true, true)`.
  - `it should "refuse a limit on a prop inside F"`: `val pager = wiki.query.titles(Seq("A")).prop(Revisions(meta, RevisionsParams().limit(5))).pages` does not throw; `intercept[IllegalArgumentException](pager.all).getMessage should include("Revisions.history")`; `backend.sent shouldBe empty`; the same with `RevisionsParams().dir("newer")`.
  - `it should "lower the page batch to 50 when content is selected"`: `Revisions(meta).pageLimit shouldBe None`; `Revisions(meta ++ Revisions.content).pageLimit shouldBe Some(50)`; for `titles = (1 to 120).map(_.toString)`: `wiki.query.titles(titles).prop(Revisions(meta ++ Revisions.content)).requests(500) should have size 3`; `wiki.query.titles(titles).prop(Revisions(meta)).requests(500) should have size 1`.
  - `it should "surface invalidparammix as ApiError"`: `base("titles" -> "A|B")(Reply.fixture("/errors", "invalidparammix"))`: `intercept[ApiError](…pages.all).info should include("rvlimit")`.
  - `"history" should "stop after one request when one revision is taken"`: `base("titles" -> "Main Page", "rvlimit" -> "1")(page1)`: `wiki.pager(Revisions.history("Main Page", meta, RevisionsParams().limit(1))).take(1).map(_.revid) shouldBe Vector(1182154321L)`; `backend.sent should have size 1`.
  - `it should "follow the continuation only until 3 revisions are held"`: `base("pageids" -> "15580374", "rvlimit" -> "3")(page1)`, the same plus `cont` (`page1With("T2")`), the same plus `cont("T2")` (`page1With("T3")`): `wiki.pager(Revisions.historyById(15580374L, meta, RevisionsParams().limit(3))).take(3) should have size 3`; `backend.assertExhausted()`.
  - `it should "ask for the server ceiling when no size is given"`: `base("titles" -> "Main Page", "rvlimit" -> "max")(page2)`: `wiki.pager(Revisions.history("Main Page", meta)).all should have size 1`.

  `RevisionsIntegrationSpec`, `taggedAs Integration`, on the host and title of the spec it replaces: `wiki.pager(Revisions.history(title, meta, RevisionsParams().limit(500))).take(500)` is not empty; `Revisions.history(title, meta ++ Revisions.content, RevisionsParams().limit(1))` taken 1 has `content.isDefined`; `wiki.query.titles(Seq(title, "Main Page")).prop(Revisions(meta ++ Revisions.content)).pages.all` is two `Found` whose first revision has content.
- [x] **Step 2:** Run `sbt "core/testOnly ua.org.wikimedia.mediawiki4s.modules.RevisionsSpec"`. Expected: does not compile.
- [x] **Step 3:** Rewrite the binding, add `RevisionSlot` with its upickle `Reader`, delete `Page.scala`, `Revision.scala` and `TEST/model/RevisionsSpec.scala`.
- [x] **Step 4:** Update the other users of the interim binding:
  - `BindingsOracleSpec` (with `meta` as above and `wiki = Wiki(TestWiki.config, ScriptedBackend.sync())`): the three revisions requests become `wiki.query.titles(Seq("A")).prop(Revisions(meta ++ Revisions.content ++ Revisions.size ++ Revisions.sha1 ++ Revisions.flags ++ Revisions.tags ++ Revisions.parsedcomment)).requests(50).head.continued(c("rvcontinue"))`, `wiki.query.pageIds(Seq(1L, 2L)).prop(Revisions(meta)).requests(50).head` and `Revisions.historyById(1L, meta).request`.
  - `{Cats,Zio,Pekko}SyntaxSpec`, case "fail the stream, not its construction": the pager is `wiki.query.prop(Revisions(Revisions.ids)).pages`.
  - `CatsIntegrationSpec`, second case: `wiki.query.titles(Seq(title)).prop(Revisions(Revisions.ids ++ Revisions.timestamp)).pages.stream.take(1)` is one `Found` with that title and one revision.
- [x] **Step 5:** Run `sbt test scalafmtCheckAll`. Expected: PASS in all modules.
- [x] **Step 6:** Commit: `git add -A core cats zio pekko && git commit -m "feat: Revisions as a selected-tier prop module and a history call"`.

Where the interim cases went: "one fragment per response and merge", "merge by page id", "follow to the end for several titles" are the first two cases; "withContent" and "metadata" are cases 3 and 4; "rvlimit for a single title, omitted for several" is "refuse a limit on a prop" plus the `history` cases; "missing and invalid pages" and the hidden revision are Review Focus 5; "missing page ids", "no query", "no target" and "more than 50" are pinned in Task 6; the `Revision` model cases are cases 1 and 3.

### Task 8: `ImageInfo` binding

**Status:** done; reviewed, one fix round (`Fields.decodeArray` shared with `Revisions`, `first()` asserts exhaustion); the single-file case was superseded in Task 8b.


**Files:**
- Rewrite: `MAIN/modules/ImageInfo.scala`, `TEST/modules/ImageInfoSpec.scala`
- Modify: `MAIN/model/imageinfo/package.scala`, `TEST/modules/BindingsOracleSpec.scala` (the imageinfo line)
- Delete: `MAIN/model/imageinfo/Props.scala`

**Interfaces:**
- Consumes: `Fields`, `PropModule`, `QueryBuilder`.
- Produces:
  ```scala
  // model.imageinfo: UrlInfo, SizeInfo and ImageInfoPage are deleted
  case class MetadataItem(name: String, value: ujson.Value)                  // gains a upickle Reader
  case class ExtMetadataValue(value: Option[String], source: Option[String], hidden: Boolean = false)  // gains a upickle Reader

  final class ImageInfoParams /* Project 1's prop, limit, toParams, plus: */:
    def limitMax: ImageInfoParams              // iilimit=max

  /** Response tier: selected. */
  object ImageInfo:
    // one val per row of the table below
    val all                                    // the eighteen prop vals joined with ++
    def apply[N <: Tuple, V <: Tuple](fields: Fields[N, V], params: ImageInfoParams = ImageInfoParams())
        : PropModule["imageinfo", Vector[RowOf[N, V]]]
  ```
  | `val` (the eighteen props) | Definition |
  |---|---|
  | `timestamp` | `optional[Instant]("timestamp")` |
  | `user`, `comment`, `parsedcomment`, `canonicaltitle`, `sha1`, `mime`, `thumbmime`, `mediatype`, `archivename`, `uploadwarning` | `optional[String]("{name}")` |
  | `userid` | `optionalId("userid")` |
  | `bitdepth` | `optional[Int]("bitdepth")` |
  | `url` | `optional[String]("url") ++ optional[String]("descriptionurl", Gate.anyOf("url")) ++ optional[String]("descriptionshorturl", Gate.anyOf("url"))` |
  | `size` | `optional[Long]("bytes", Gate.anyOf("size"), "size") ++ optional[Int]("width", Gate.anyOf("size")) ++ optional[Int]("height", Gate.anyOf("size"))` |
  | `metadata`, `commonmetadata` | `optional[Vector[MetadataItem]]("{name}")` |
  | `extmetadata` | `optional[Map[String, ExtMetadataValue]]("extmetadata")` |

  Beside them: `userhidden` = `flag("userhidden", Gate.anyOf("user", "userid"))` and `commenthidden` = `flag("commenthidden", Gate.anyOf("comment", "parsedcomment"))`.
- Rules: `iiprop` is `Multi` of `fields.values` sorted, replacing any `prop` of the params; `iilimit` is sent only when the params set it; `decode` reads the page's `imageinfo` array (absent is empty); `merge` is `++`. `ExtMetadataValue.value` is the string, the JSON text of a non-string, or `None` for `null` or absent; `hidden` is true when the key is present.

- [x] **Step 1: Write the failing tests.** `ii(titles, pairs*)` = `Step.api` of `"action" -> "query", "prop" -> "imageinfo", "titles" -> titles` plus `pairs`; `cont` = `"iicontinue" -> "A.jpg|20240101000000", "continue" -> "||"`; fixtures are those of `RES/imageinfo/`; `first(fields)` = the first `imageinfo` entry of the first page of `wiki.query.titles(Seq("File:Albert_Einstein_Head.jpg")).prop(ImageInfo(fields)).pages.all`, scripted with `ii("File:Albert_Einstein_Head.jpg", "iiprop" -> {sorted values})(basic)`; `at(s)` = `Some(Instant.parse(s))`.
  - `"ImageInfo" should "merge a file's versions across iicontinue and report a missing file"`: `ii("File:A.jpg|File:Missing.jpg", "iiprop" -> "timestamp", "iilimit" -> "3")(multi_page1)`, the same plus `cont` (`multi_page2`), for `ImageInfo(ImageInfo.timestamp, ImageInfoParams().limit(3))`: the result is `Found(1001L, 6, "File:A.jpg", p, _)` with `p.imageinfo.map(_.timestamp) shouldBe Vector(at("2024-03-01T00:00:00Z"), at("2024-02-01T00:00:00Z"), at("2024-01-01T00:00:00Z"))`, then `Missing(Some("File:Missing.jpg"), None)`; `backend.assertExhausted()`.
  - `it should "place a file first seen in a later response after earlier files"`: three titles, second reply `late_page2`: titles are `File:A.jpg`, `File:Missing.jpg`, `File:B.jpg`; the two `Found` hold 3 and 1 entries.
  - `it should "report a file from a shared repository as Known with its info"`: `ii("File:Shared.jpg", "iiprop" -> "user")(shared)`: the result is `Vector(Known(6, "File:Shared.jpg", p, _))` with `p.imageinfo.map(_.user) shouldBe Vector(Some("ExampleUploader"))`.
  - `it should "send sorted iiprop and no iilimit by default"`: `first(ImageInfo.url ++ ImageInfo.sha1)` scripted with `"iiprop" -> "sha1|url"`; `backend.assertExhausted()`.
  - `it should "type the selected fields"`: for `i = first(ImageInfo.url ++ ImageInfo.user ++ ImageInfo.timestamp)`: `val u: Option[String] = i.user`; `(u, i.timestamp) shouldBe (Some("ExampleUploader"), at("2014-06-17T00:42:23Z"))`; `i.url.get should include("Albert_Einstein_Head.jpg")`; `i.descriptionshorturl.get should endWith("curid=289")`.
  - `it should "read numeric fields"`: for `i = first(ImageInfo.userid ++ ImageInfo.bitdepth ++ ImageInfo.size)`: `(i.userid, i.bitdepth, i.bytes, i.width, i.height) shouldBe (Some(54321L), Some(8), Some(46928L), Some(255), Some(320))`.
  - `it should "read metadata with numeric and nested values"`: for `md = first(ImageInfo.metadata).metadata.get`: `md should have size 3`; `md.head.name shouldBe "Make"`; `md.find(_.name == "MEDIAWIKI_EXIF_VERSION").get.value shouldBe ujson.Num(2)`; `md.find(_.name == "Nested").get.value(0)("value") shouldBe ujson.Str("b")`.
  - `it should "read extmetadata and its hidden flag"`: for `em = first(ImageInfo.extmetadata).extmetadata.get`: `(em("Artist").hidden, em("DateTime").hidden) shouldBe (true, false)`; `em("DateTime").value shouldBe Some("2014-06-17 00:42:23")`.
  - `it should "give None, never a sentinel, for what the server leaves out"`: `first(ImageInfo.archivename ++ ImageInfo.uploadwarning)` has `archivename shouldBe None` (the fixture holds `null`) and `uploadwarning shouldBe Some("")`; for `r = ImageInfo.all.decode(ujson.Obj("timestamp" -> "2024-03-01T00:00:00Z"))`: `(r.sha1, r.bitdepth, r.metadata, r.bytes) shouldBe (None, None, None, None)`.
  - `it should "cover the eighteen props"`: `ImageInfo.all.values should have size 18`; `ImageInfo.all.labels should have size 22`.
  - `it should "not compile for a prop selected twice"`: `typeCheckErrors("ImageInfo.url ++ ImageInfo.url").map(_.message) shouldBe List("selected twice: url. A field or prop may be selected once.")`.
  - `it should "return at most iilimit versions of a single file"` (changed during execution: the first version of this case, "return every version of a single file, because the server pages its history", was replaced in Task 8b): `ii("File:A.jpg", "iiprop" -> "timestamp")(…)` with the reply that holds `iistart`; one request, one version in the one `Found`, `assertExhausted()`.
- [x] **Step 2:** Run `sbt "core/testOnly ua.org.wikimedia.mediawiki4s.modules.ImageInfoSpec"`. Expected: does not compile.
- [x] **Step 3:** Rewrite the binding and the model package; delete `Props.scala`. In `BindingsOracleSpec` the imageinfo request becomes `wiki.query.titles(Seq("File:Example.jpg")).prop(ImageInfo(ImageInfo.all ++ ImageInfo.userhidden ++ ImageInfo.commenthidden, ImageInfoParams().limit(3))).requests(50).head.continued(c("iicontinue"))`.
- [x] **Step 4:** Run `sbt test scalafmtCheckAll`, then `git grep -nE "Props\b|ImageInfoPage|UrlInfo|SizeInfo" -- "*.scala"`. Expected: PASS; the grep prints nothing.
- [x] **Step 5:** Commit: `git add -A core && git commit -m "feat: ImageInfo on Fields, with Option in place of sentinel values"`.

Where the interim cases went: "no title" and "more than 50" are pinned in Task 6; "`Props.++` should reject duplicate props" at run time is the compile-time case; every other case keeps its name above.

### Task 8b: File versions are per file; a prop module can decline its continuation

**Status:** added during execution; review clean; the live check confirmed the `continue` shapes (see Step 1); the design document was updated in the same commit.


(added during execution)

**Why.** `prop=imageinfo` returns at most `iilimit` versions per file (1 by default). MediaWiki sets a continuation for older versions (`iistart`) only when the request holds exactly one file; with two or more files there is none. The query engine follows every continuation, so without this task the result and the number of requests depend on how a page set happens to be chunked: the 51st of 51 titles, a generator batch that holds one file, or a one-file query each fetch that file's whole upload history, one request per `iilimit` versions, while every other file gets `iilimit` versions. This task makes the prop form mean "at most `iilimit` versions per file" for every page set and moves the full history of one file to its own call.

**Files:**
- Modify: `MAIN/query/PropModule.scala`, `MAIN/query/QueryRun.scala`, `MAIN/modules/ImageInfo.scala`
- Modify: `TEST/query/QueryRunSpec.scala`, `TEST/query/QueryTestKit.scala`, `TEST/modules/ImageInfoSpec.scala`, `TEST/modules/BindingsOracleSpec.scala`
- Modify: `docs/superpowers/specs/2026-11-30-api-client-architecture-design.md` (the `PropModule` block of "Query engine shapes" and the continuation rule next to it)
- Create: fixtures under `RES/imageinfo/` and `RES/query/` as the tests need

**Interfaces:**
- Consumes: `PropModule`, `QueryRun`, `Fields.decodeArray`, `PagedCall`, `Revisions.history` (as the pattern for a history call).
- Produces:
  ```scala
  // query.PropModule
  /** Continuation keys of this module that the engine does not follow: when a response's
    * `continue` holds one, the engine drops these keys and marks the module finished for the
    * rest of the batch. Empty for a module whose continuation completes its pages.
    */
  def declinedContinuation: Set[String] = Set.empty

  // modules.ImageInfo
  // the prop module returned by ImageInfo(fields, params): declinedContinuation = Set("iistart")
  def history[N <: Tuple, V <: Tuple](
      title: String,
      fields: Fields[N, V],
      params: ImageInfoParams = ImageInfoParams()
  ): PagedCall[RowOf[N, V]]
  ```

**Background: the `continue` value.** MediaWiki's `continue` parameter has the form `{generator part}||{finished modules}`. The generator part is the `|`-joined names of the generator's continuation keys present in the object (empty when there are none, `-` when the generator is done); after `||` come the `|`-joined names of the modules that are finished for the current batch, which the server skips when the value is sent back. Examples: `||`, `||info`, `gcmcontinue||`, `gcmcontinue||info|revisions`, `-||`. While any prop module of a batch is unfinished the response has no `batchcomplete`, and the generator keys it carries are the current position, not the next one. Step 1 confirms this against the live API.

**Engine rule** (one place in `QueryRun`, applied to every response before anything else looks at its continuation, for `pages`, `batches` and `fragments` alike):
1. Let `declining` be the query's prop modules whose `declinedContinuation` shares a key with the response's `continue` object. If there is none, nothing changes.
2. Otherwise build the rewritten continuation: remove every key of `declinedContinuation` of the declining modules, and in the `continue` value append the declining modules' names to the list after `||` (joined by `|`, in the query's prop order, no name twice). A `continue` key that is missing or has no `||` fails with `DecodeError` (message: the module name and the `continue` value).
3. If the page set is explicit (titles, page ids, revision ids) and the rewritten object has no key other than `continue`: the response ends its batch and the chunk has no server continuation, exactly as if the server had sent `batchcomplete` and no `continue`. No extra request.
4. In every other case the rewritten object is the response's continuation, and the response keeps its own `batchcomplete` flag: the same batch goes on (another prop module still has keys), or, for a generator, one more request is sent whose reply completes the batch and carries the generator's next position.
5. The guard against a continuation that does not advance, the resume token and the reserved key work on the rewritten continuation; a declined key is never sent.

**`ImageInfo` rules:**
- The prop module declares `declinedContinuation = Set("iistart")`. `iicontinue` (the server's continuation between files of one response) is still followed. Scaladoc of the object: a page's `imageinfo` holds at most `iilimit` versions (the latest only when no limit is set), whatever the page set; the full history of one file is `ImageInfo.history`.
- `ImageInfo.history(title, fields, params)`: a `PagedCall` over a plain `action=query` request with `titles` = the one title (a `Multi` of one value), `prop=imageinfo`, `iiprop` as in the prop form, `iilimit` from the params or `max` when they set none; each item is one version, latest first; the pager follows `iistart`; a missing file or a page without `imageinfo` gives no items; an empty `query` gives no items. It follows `Revisions.history` for shape and naming.

**Steps:**
- [x] **Step 1: Confirm the server's behaviour (live, at most 6 GET requests in total, at least 6 s apart, default User-Agent of the library, `UserAgent.Default`, never a contact address).** On one Wikimedia wiki: (a) find a file with at least two versions (`list=logevents&letype=upload&leaction=upload/overwrite&lelimit=1`); (b) `titles={that file}&prop=imageinfo&iiprop=timestamp`: expect one version and `continue` with `iistart` and `"continue":"||"`, no `batchcomplete`; (c) the same request with `generator=allimages&gaifrom={its name without the namespace}&gailimit=1` instead of `titles`: expect `iistart`, no `batchcomplete`; (d) request (c) again with `continue={generator part}||imageinfo` and the generator keys of (c), without `iistart`: expect `batchcomplete`, the generator's next position and no `imageinfo` on the page. Observed during execution (4 requests): (d) behaves as the background says, and on a first request the generator part is empty.
- [x] **Step 2: Write the failing tests.**
  - `QueryTestKit`: a `counter`-like module that declines a key (for example `decliner("alpha", Set("alphastart"))`).
  - `QueryRunSpec`:
    - `"A declined continuation" should "end an explicit one-title chunk without another request"`: reply `{"continue":{"alphastart":"x","continue":"||"},"query":{"pages":[one page]}}`; `pages.all` gives that page once; `assertExhausted()`.
    - `it should "not fetch more for the last title of 51"`: the second chunk's reply carries the declined key; two requests in total; 51 pages.
    - `it should "mark the module finished and ask once more for a generator batch"`: first reply `{"continue":{"alphastart":"x","continue":"||"},"query":{"pages":[P1]}}`; the second request is scripted with exactly `"continue" -> "||alpha"` and no `alphastart`; its reply has `batchcomplete`, `"continue":{"gcmcontinue":"page|4142|7","continue":"gcmcontinue||"}` and P1 again without the prop; the third request carries `gcmcontinue` and replies with `batchcomplete`, P2 and no `continue`. Result: P1 then P2, each once, P1 with the value of the first reply.
    - `it should "keep the generator's current keys and the finished list"`: reply `{"continue":{"alphastart":"x","gcmcontinue":"page|1|1","continue":"gcmcontinue||info"}, …}` leads to a request with `"gcmcontinue" -> "page|1|1", "continue" -> "gcmcontinue||info|alpha"`.
    - `it should "go on while another prop module continues"`: explicit title, modules `decliner("alpha", …)` and `counter("beta")`, reply `{"continue":{"alphastart":"x","betacontinue":"2","continue":"||"}, …}`; the next request has `"betacontinue" -> "2", "continue" -> "||alpha"`; the page comes out once with beta's values of both replies merged and alpha's of the first.
    - `it should "fail with DecodeError when continue has no finished list"`: `{"continue":{"alphastart":"x","continue":"odd"}, …}` and `{"continue":{"alphastart":"x"}, …}`.
    - `it should "hand fragments the rewritten continuation"`: `fragments.step(None)` on the generator case returns a continuation whose params have `continue -> "||alpha"` and no `alphastart` (besides the reserved key).
    - `it should "still fail when the rewritten continuation does not advance"`: a generator reply that, asked with `||alpha`, answers again with `{"continue":{"continue":"||alpha"}}` and no `batchcomplete`.
  - `ImageInfoSpec`:
    - replace `"return every version of a single file, because the server pages its history"` by `it should "return at most iilimit versions of a single file"`: the same first reply (with `iistart`), one request, one version, `assertExhausted()`.
    - `"ImageInfo.history" should "page through a file's versions"`: two replies joined by `iistart`; the first request is exactly `titles=File:A.jpg`, `prop=imageinfo`, `iiprop=timestamp`, `iilimit=max`; items are the versions in order.
    - `it should "send the limit the params set"` (`iilimit=2`), `it should "give no items for a missing file"`.
  - `BindingsOracleSpec`: a line for `ImageInfo.history` (with `iistart` continued), checked against `RES/paraminfo/imageinfo.json`.
- [x] **Step 3:** Run `sbt -Dsbt.color=false "core/testOnly *QueryRunSpec *ImageInfoSpec *BindingsOracleSpec"`. Expected: the new cases fail (compile errors for `declinedContinuation`, `decliner`, `ImageInfo.history`; then, with stubs, the single-file case fails with an unexpected second request).
- [x] **Step 4:** Implement the engine rule, the `PropModule` member and the `ImageInfo` changes.
- [x] **Step 5:** Update the design document: add `declinedContinuation` to the `PropModule` block of "Query engine shapes", and next to the rule that the `continue` object is fed back unchanged add the exception in two sentences (a prop module may decline its own continuation; the engine then drops its keys and adds it to the finished list of `continue`; `imageinfo` uses it because the server continues a file's versions only when a request holds one file).
- [x] **Step 6:** Run `sbt -Dsbt.color=false test scalafmtCheckAll scalafmtSbtCheck`. Expected: all pass; the core count grows from 233.
- [x] **Step 7:** Commit: `feat: file versions are per file; a prop module can decline its continuation`.

### Task 8a: Thumbnail addresses from the server

**Status:** done; review clean; `thumb` is gated on `url` and is not part of `all`.


**Files:**
- Modify: `MAIN/modules/ImageInfo.scala`, `TEST/modules/ImageInfoSpec.scala`, `TEST/modules/BindingsOracleSpec.scala` (the imageinfo line)

**Interfaces:**
- Consumes: `ImageInfo`, `ImageInfoParams` (Task 8).
- Produces:
  ```scala
  final class ImageInfoParams /* plus */:
    def urlwidth(pixels: Int): ImageInfoParams     // iiurlwidth
    def urlheight(pixels: Int): ImageInfoParams    // iiurlheight
  object ImageInfo:
    /** optional[String]("thumburl", Gate.anyOf("url")) ++ optional[Int]("thumbwidth", Gate.anyOf("url"))
      * ++ optional[Int]("thumbheight", Gate.anyOf("url")); the server fills them only when a width or height was asked for. */
    val thumb
  ```
- Why: a consumer builds thumbnail addresses from the original address by hand today, with special cases per file type; the server already returns the address for any type. `thumb` is not part of `ImageInfo.all` or of the record selection.

- [x] **Step 1: Write the failing tests** (in `ImageInfoSpec`)
  - `"ImageInfo.thumb" should "ask for a width and read the thumbnail"`: `ImageInfo(ImageInfo.url ++ ImageInfo.thumb, ImageInfoParams().urlwidth(320)).params` contains `"iiurlwidth" -> Single("320")` and `"iiprop" -> Multi(Seq("url"))`; decoding `{"url":"https://example.org/Example.png","thumburl":"https://example.org/thumb/Example.png/320px-Example.png","thumbwidth":320,"thumbheight":240}` gives a row with `thumburl == Some("https://example.org/thumb/Example.png/320px-Example.png")`, `thumbwidth == Some(320)`, `thumbheight == Some(240)`.
  - `it should "leave the thumbnail empty when none was asked for"`: decoding `{"url":"https://example.org/Example.png"}` gives `thumburl == None`.
- [x] **Step 2:** Run `sbt "core/testOnly *ImageInfoSpec"`. Expected: the two new cases do not compile.
- [x] **Step 3:** Implement. The oracle line gains `iiurlwidth`.
- [x] **Step 4:** Run `sbt "core/testOnly *ImageInfoSpec *BindingsOracleSpec"`. Expected: all pass.
- [x] **Step 5:** Commit: `git add -A core && git commit -m "feat: thumbnail addresses from imageinfo"`.

### Task 9: `Info` and `CategoryInfo` bindings

**Status:** done; review clean; the recorded fixture was read in full (synthetic ids, `example.org`); paraminfo snapshots recorded for `info` and `categoryinfo`.


**Files:**
- Create: `MAIN/modules/Info.scala`, `MAIN/modules/CategoryInfo.scala`, `MAIN/model/Protection.scala`, `MAIN/model/CategoryInfo.scala`
- Create (recorded, sanitised): `RES/info/pages.json`
- Test: `TEST/modules/InfoSpec.scala`, `TEST/modules/CategoryInfoSpec.scala`

**Interfaces:**
- Produces:
  ```scala
  // model
  final case class Protection(`type`: String, level: String, expiry: String,     // expiry: a timestamp or "infinity"
      cascade: Boolean = false, source: Option[String] = None)
  final case class CategoryInfo(size: Int, pages: Int, files: Int, subcats: Int, hidden: Boolean = false)

  final class InfoParams /* private constructor */:
    def prop(values: String*): InfoParams      // inprop
    def toParams: Vector[(String, ParamValue)]
  object InfoParams:
    def apply(): InfoParams
  /** Response tier: selected. */
  object Info:
    val default        // always present, Gate.Always: contentmodel, pagelanguage: Option[String]; touched: Option[Instant];
                       // lastrevid: Option[Long] (optionalId); length: Option[Int]; redirect: Boolean; newpage: Boolean (key "new")
    val url            // fullurl, editurl, canonicalurl: Option[String], each Gate.anyOf("url")
    val protection     // optional[Vector[Protection]]("protection") ++ optional[Vector[String]]("restrictiontypes", Gate.anyOf("protection"))
    val talkid         // optionalId("talkid")
    val displaytitle   // optional[String]("displaytitle")
    def apply(): PropModule["info", default.Row]
    def apply[N <: Tuple, V <: Tuple](fields: Fields[N, V]): PropModule["info", RowOf[N, V]]
    def apply[N <: Tuple, V <: Tuple](fields: Fields[N, V], params: InfoParams): PropModule["info", RowOf[N, V]]

  final class CategoryInfoParams /* private constructor */:
    def toParams: Vector[(String, ParamValue)]  // empty: the module has no parameter but its continuation
  object CategoryInfoParams:
    def apply(): CategoryInfoParams
  /** Response tier: fixed (`model.CategoryInfo`); None for a page that is not a category with members. */
  object CategoryInfo:
    def apply(): PropModule["categoryinfo", Option[model.CategoryInfo]]
  ```
- Rules: `inprop` is `Multi` of `fields.values` sorted, omitted when empty; `Info.decode` is `fields.decode(page)` and `Info.merge` is `fields.merge`, so a fragment without info keys neither fails nor erases. `CategoryInfo.decode` reads the page's `categoryinfo` object; `merge` is `orElse`.

- [x] **Step 1: Record and sanitise the fixture.** Needs the network once, with `MEDIAWIKI4S_USER_AGENT` set to the operator's agent:
  ```bash
  curl -sS --get -A "${MEDIAWIKI4S_USER_AGENT:?set an operator User-Agent}" https://test.wikipedia.org/w/api.php \
    --data-urlencode action=query --data-urlencode "prop=info|categoryinfo" \
    --data-urlencode "inprop=protection|talkid|url" \
    --data-urlencode "titles=Main Page|Category:Test|NoSuchPageXyz123" \
    --data-urlencode format=json --data-urlencode formatversion=2 | python3 -m json.tool --indent 2
  ```
  Save to `RES/info/pages.json` after replacing: the category's title with `Category:Example`; for `Main Page`, `pageid` with 101, `talkid` with 102, `lastrevid` with 201, `length` with 1234 and `protection` with `[{"type":"edit","level":"sysop","expiry":"infinity"}]`; for the category, `pageid` with 103, `lastrevid` with 203, `length` with 56 and `categoryinfo` with `{"size":3,"pages":1,"files":1,"subcats":1,"hidden":false}`; every `touched` with `2026-01-01T00:00:00Z`; every URL host with `example.org`. If the recorded category has no `categoryinfo`, record another category.
- [x] **Step 2: Write the failing tests.** `info(pairs*)` = `Step.api` of `"action" -> "query", "titles" -> "Main Page|Category:Example|NoSuchPageXyz123"` plus `pairs`; results are picked by title, because the server does not keep input order: `byTitle(t)` = the result whose `title` is `Some(t)`. The first four cases are `InfoSpec`, the last is `CategoryInfoSpec`.
  - `"Info" should "send no inprop by default and read the always-present fields"`: `info("prop" -> "info")(pages)`: `byTitle("Main Page")` is `Found(101L, 0, "Main Page", p, _)` with `(p.info.contentmodel, p.info.touched, p.info.lastrevid, p.info.length, p.info.redirect) shouldBe (Some("wikitext"), Some(Instant.parse("2026-01-01T00:00:00Z")), Some(201L), Some(1234), false)`; `byTitle("NoSuchPageXyz123") shouldBe Missing(Some("NoSuchPageXyz123"), None)`.
  - `it should "send the selection as sorted inprop and read its fields"`: `info("prop" -> "info", "inprop" -> "protection|talkid|url")(pages)` for `Info(Info.default ++ Info.url ++ Info.protection ++ Info.talkid)`: for the props `p` of `Main Page`: `p.info.fullurl shouldBe Some("https://example.org/wiki/Main_Page")`; `p.info.protection.get.head shouldBe Protection("edit", "sysop", "infinity")`; `p.info.talkid shouldBe Some(102L)`.
  - `it should "keep its values when a later or an earlier fragment has no info keys"`: for `full = Info.default.decode(…the page object of Main Page…)` and `bare = Info.default.decode(ujson.Obj("pageid" -> 101))`: `Info.default.merge(full, bare).touched` and `Info.default.merge(bare, full).touched` are both defined; `bare.redirect shouldBe false`.
  - `"the row" should "hold exactly the props requested"`: `typeCheckErrors("wiki.query.titles(Seq(\"A\")).prop(Info()).pages.all.collect { case Found(_, _, _, p, _) => p.revisions }").head.message should include("value revisions is not a member of")`.
  - `"CategoryInfo" should "read a category's counts and be None elsewhere"`: `info("prop" -> "info|categoryinfo")(pages)` for `.prop(Info()).prop(CategoryInfo())`: `Category:Example` has `p.categoryinfo shouldBe Some(model.CategoryInfo(3, 1, 1, 1))`; `Main Page` has `None`.
- [x] **Step 3:** Run `sbt "core/testOnly ua.org.wikimedia.mediawiki4s.modules.InfoSpec ua.org.wikimedia.mediawiki4s.modules.CategoryInfoSpec"`. Expected: does not compile.
- [x] **Step 4:** Implement the two bindings and the two models (each with a upickle `Reader`).
- [x] **Step 5:** Run `sbt test scalafmtCheckAll`. Expected: PASS.
- [x] **Step 6:** Commit: `git add -A core && git commit -m "feat: Info and CategoryInfo prop modules"`.

### Task 10: `CategoryMembers` and `EmbeddedIn` as list and as generator

**Status:** done; review clean; `ListModule` extends `PagedCall`, so `wiki.pager(CategoryMembers(…))` is unchanged; the generator form is checked by the oracle.


**Files:**
- Modify: `MAIN/modules/CategoryMembers.scala`, `TEST/modules/CategoryMembersSpec.scala`
- Create: `MAIN/modules/EmbeddedIn.scala`, `MAIN/model/EmbeddedInPage.scala`, `RES/embeddedin/page1.json`, `RES/embeddedin/page2.json` (hand-made)
- Test: `TEST/modules/EmbeddedInSpec.scala`

**Interfaces:**
- Consumes: `ListModule.generator` (Task 4), `CategoryMembersParams` (Project 1).
- Produces:
  ```scala
  object CategoryMembers:
    def apply(params: CategoryMembersParams): ListModule[CategoryMember] & GeneratorModule
    def apply(title: String): ListModule[CategoryMember] & GeneratorModule   // .limitMax

  final case class EmbeddedInPage(pageid: Long, ns: Int, title: String, redirect: Boolean = false)

  final class EmbeddedInParams /* private constructor */:
    def limit(n: Int): EmbeddedInParams               // eilimit
    def limitMax: EmbeddedInParams                    // eilimit=max
    def namespace(values: Int*): EmbeddedInParams     // einamespace
    def filterRedir(value: String): EmbeddedInParams  // eifilterredir: all, redirects, nonredirects
    def toParams: Vector[(String, ParamValue)]
  object EmbeddedInParams:
    def apply(title: String): EmbeddedInParams        // eititle
    def byPageId(pageId: Long): EmbeddedInParams      // eipageid
  /** Response tier: fixed (`model.EmbeddedInPage`) as a list; as a generator, pages with the chosen props. */
  object EmbeddedIn:
    def apply(params: EmbeddedInParams): ListModule[EmbeddedInPage] & GeneratorModule
    def apply(title: String): ListModule[EmbeddedInPage] & GeneratorModule   // .limitMax
  ```

- [x] **Step 1: Create the fixtures.**

```json
// RES/embeddedin/page1.json
{"continue":{"eicontinue":"0|3","continue":"-||"},"query":{"embeddedin":[{"pageid":1,"ns":0,"title":"Article One"},{"pageid":2,"ns":0,"title":"Article Two","redirect":true}]}}
// RES/embeddedin/page2.json
{"batchcomplete":true,"query":{"embeddedin":[{"pageid":3,"ns":10,"title":"Template:Example/doc"}]}}
```

- [x] **Step 2: Write the failing tests.** Every existing case of `CategoryMembersSpec` stays unchanged and must keep passing. Added there:
  - `"CategoryMembers" should "give its parameters a g prefix as a generator"`: `CategoryMembers(CategoryMembersParams("Category:Example").namespace(6).limitMax).generatorParams.toMap shouldBe Map("generator" -> Single("categorymembers"), "gcmtitle" -> Single("Category:Example"), "gcmnamespace" -> Multi(Seq("6")), "gcmlimit" -> Single("max"))`.
  - `it should "generate the page set of a query"`: `Step.api("action" -> "query", "generator" -> "categorymembers", "gcmtitle" -> "Category:Example", "gcmlimit" -> "max")(Reply.json(QueryTestKit.pagesJson(Seq("Article One"))))`: `wiki.query.generator(CategoryMembers("Category:Example")).pages.all.map(_.title) shouldBe Vector(Some("Article One"))`.

  `EmbeddedInSpec` (`first` = `Step.api("action" -> "query", "list" -> "embeddedin", "eititle" -> "Template:Example", "eilimit" -> "max")`):
  - `"EmbeddedIn" should "follow the continuation and read the redirect flag"`: `first(page1)`, the same plus `"eicontinue" -> "0|3", "continue" -> "-||"` (`page2`): for `r = wiki.pager(EmbeddedIn("Template:Example")).all`: `r.map(_.title) shouldBe Vector("Article One", "Article Two", "Template:Example/doc")`; `r.map(_.redirect) shouldBe Vector(false, true, false)`.
  - `"EmbeddedInParams" should "yield prefixed wire names"`: `EmbeddedInParams("Template:Example").namespace(0, 6).limit(10).filterRedir("nonredirects").toParams.toMap shouldBe Map("eititle" -> Single("Template:Example"), "einamespace" -> Multi(Seq("0", "6")), "eilimit" -> Single("10"), "eifilterredir" -> Single("nonredirects"))`; `EmbeddedInParams.byPageId(7L).toParams shouldBe Vector("eipageid" -> Single("7"))`.
  - `"EmbeddedIn" should "serve as a generator"`: `EmbeddedIn("Template:Example").generatorParams.toMap shouldBe Map("generator" -> Single("embeddedin"), "geititle" -> Single("Template:Example"), "geilimit" -> Single("max"))`.
- [x] **Step 3:** Run `sbt "core/testOnly *EmbeddedInSpec ua.org.wikimedia.mediawiki4s.modules.CategoryMembersSpec"`. Expected: does not compile.
- [x] **Step 4:** Implement `EmbeddedIn`; rebuild `CategoryMembers` on `ListModule.generator`.
- [x] **Step 5:** Run `sbt test scalafmtCheckAll`. Expected: PASS, including the stream specs that page `CategoryMembers`.
- [x] **Step 6:** Commit: `git add -A core && git commit -m "feat: CategoryMembers and EmbeddedIn as list modules and as generators"`.

### Task 11: The flagship acceptance test

**Status:** done; reviewed, one fix round: the first fixtures had a hand-built continuation, so the structure was re-recorded with a 55-page generator (response 1 `{rvcontinue, continue: "||info|imageinfo"}` with no generator key; response 2 `batchcomplete`) and mirrored with synthetic values.


**Files:**
- Create (recorded, sanitised): `RES/flagship/batch1_part1.json`, `RES/flagship/batch1_part2.json`, `RES/flagship/batch2.json`
- Test: `TEST/query/FlagshipSpec.scala`

**Interfaces:**
- Consumes: `CategoryMembers` as generator (Task 10), `Info` (Task 9), `Revisions` (Task 7), `ImageInfo` (Task 8), the engine (Task 6).
- Produces: the three fixtures, which Projects 3 to 5 may reuse.

- [x] **Step 1: Record.** Needs the network once. `CATEGORY` is a category of a public wiki holding 56 to 500 files; with `gcmlimit=55` the server returns content for 50 revisions per response, so the first batch takes two responses. Write the responses outside the repository:
  ```bash
  MEDIAWIKI4S_RECORD_CATEGORY="${CATEGORY:?}" python3 - <<'EOF'
  import json, os, tempfile, urllib.parse, urllib.request
  api = "https://commons.wikimedia.org/w/api.php"
  base = {"action": "query", "generator": "categorymembers",
          "gcmtitle": os.environ["MEDIAWIKI4S_RECORD_CATEGORY"], "gcmnamespace": "6", "gcmlimit": "55",
          "prop": "info|revisions|imageinfo", "rvprop": "content|ids|timestamp|user", "rvslots": "main",
          "iiprop": "size|timestamp|url|user", "format": "json", "formatversion": "2"}
  out, cont = tempfile.mkdtemp(), {}
  for i in (1, 2, 3):
      url = api + "?" + urllib.parse.urlencode({**base, **cont})
      request = urllib.request.Request(url, headers={"User-Agent": os.environ["MEDIAWIKI4S_USER_AGENT"]})
      body = json.load(urllib.request.urlopen(request))
      json.dump(body, open(f"{out}/{i}.json", "w"), indent=2, ensure_ascii=False)
      cont = body.get("continue", {})
  print(out)
  EOF
  ```
  Expected: response 1 has no `batchcomplete` and a `continue` with `rvcontinue`; response 2 has `batchcomplete` and a `continue` with `gcmcontinue`; response 3 is the second generator batch. If response 1 already has `batchcomplete`, the category is too small: choose another.
- [x] **Step 2: Trim and sanitise** into the three fixtures (1 into `batch1_part1`, 2 into `batch1_part2`, 3 into `batch2`):
  - Keep three pages in both parts of batch 1, in the order A, B, C in both files: two whose `revisions` arrive in response 1 (A, B) and one whose `revisions` arrive only in response 2 (C). Keep one page in `batch2` (D) and delete that file's `continue`, keeping `batchcomplete`.
  - Replace, per page n = 1 to 4 with letter A to D: `title` with `File:Example {letter}.jpg`; `pageid` with `100{n}`; `revid` and `lastrevid` with `200{n}`; `parentid` with `0`; revision `user` with `ExampleUser`; revision `timestamp` with `2026-01-0{n}T00:00:00Z`; `touched` with `2026-01-0{n}T12:00:00Z`; slot `content` with `Example description {letter}`; `length` with `21`; imageinfo `user` with `ExampleUploader`; imageinfo `timestamp` with `2025-12-0{n}T00:00:00Z`; `size` with `100{n}`, `width` with `640`, `height` with `480`; `url` with `https://example.org/files/Example_{letter}.jpg`; `descriptionurl` with `https://example.org/wiki/File:Example_{letter}.jpg`; `descriptionshorturl` with `https://example.org/w/index.php?curid=100{n}`.
  - Replace `rvcontinue` with `1003|2003` and `gcmcontinue` with `file|EXAMPLE-D|1004`; keep each `continue.continue` value as recorded.
  - Read the result once more: any other value naming a person, an account or a host is replaced with `ExampleUser` or `example.org`.
- [x] **Step 3: Write the failing test.** In `FlagshipSpec`:
  ```scala
  val rev = Revisions.ids ++ Revisions.timestamp ++ Revisions.user ++ Revisions.content
  val ii = ImageInfo.timestamp ++ ImageInfo.user ++ ImageInfo.url ++ ImageInfo.size
  def files(wiki: Wiki[Identity]) = wiki.query
    .generator(CategoryMembers(CategoryMembersParams("Category:Example files").namespace(6).limit(55)))
    .prop(Info())
    .prop(Revisions(rev))
    .prop(ImageInfo(ii))
  ```
  `base` = `"action" -> "query", "generator" -> "categorymembers", "gcmtitle" -> "Category:Example files", "gcmnamespace" -> "6", "gcmlimit" -> "55", "prop" -> "info|revisions|imageinfo", "rvprop" -> "content|ids|timestamp|user", "rvslots" -> "main", "iiprop" -> "size|timestamp|url|user"`; `continueOf(name)` = the pairs of that fixture's `continue` object; `script` = `Step.api(base*)(batch1_part1)`, `Step.api((base ++ continueOf("batch1_part1"))*)(batch1_part2)`, `Step.api((base ++ continueOf("batch1_part2"))*)(batch2)`; each case builds its own `backend` and `wiki` from `script`.
  - `"a generator with info, revisions and imageinfo" should "be one call whose row has exactly those three props"`: `val call = files(wiki)`; `summon[call.Row =:= (info: Info.default.Row, revisions: Vector[rev.Row], imageinfo: Vector[ii.Row])]` and `val pager: Pager[Identity, PageResult[(info: Info.default.Row, revisions: Vector[rev.Row], imageinfo: Vector[ii.Row])]] = call.pages` compile.
  - `it should "emit every page complete and once, across a continuation that repeats the pages"`: for `all = files(wiki).pages.all` and `found = all.collect { case Found(id, _, title, props, _) => (id, title, props) }`: `all should have size 4`; `found.map(_._2) shouldBe Vector("File:Example A.jpg", "File:Example B.jpg", "File:Example C.jpg", "File:Example D.jpg")`; `found.map(_._1) shouldBe Vector(1001L, 1002L, 1003L, 1004L)`; every `props.revisions` has size 1 and every `props.info.touched` is defined; page C has `props.revisions.head.revid shouldBe 2003L` and `props.revisions.head.content shouldBe Some("Example description C")`; page A has `props.imageinfo.head.url shouldBe Some("https://example.org/files/Example_A.jpg")`, `(props.imageinfo.head.width, props.imageinfo.head.bytes) shouldBe (Some(640), Some(1001L))` and `props.revisions.head.user shouldBe Some("ExampleUser")`; `backend.assertExhausted()`.
  - `it should "hold one generator batch at a time"`: `files(wiki).batches.all.map(_.pages.size) shouldBe Vector(3, 1)`; with a fresh script, `files(wiki).pages.take(3) should have size 3` and `backend.remaining shouldBe 1`.
  - `it should "show the unmerged fragments on request"`: for `f = files(wiki).fragments.all`: `f should have size 7`; the third fragment (page C of the first response) has `props.revisions shouldBe empty`.
  - `it should "not compile when a field or prop that was not requested is read"`: each of `typeCheckErrors("files(wiki).pages.all.collect { case Found(_, _, _, p, _) => p.revisions.head.comment }")`, `… p.imageinfo.head.sha1 }` and `… p.categoryinfo }` has a first message that includes `is not a member of`.
- [x] **Step 4:** Run `sbt "core/testOnly *FlagshipSpec"`. Expected: PASS with no change to main code. A failure here is a defect of Tasks 6 to 10: fix it there, with a test in that task's spec.
- [x] **Step 5:** Commit: `git add -A core && git commit -m "test: flagship read, a generator with info, revisions and imageinfo as one typed call"`.

### Task 12: `Namespace`, `SiteInfo` and the `siteinfo` binding

**Status:** done; review clean; `Extension.name` is an `Option[String]`; the recorded fixture comes from a wiki in another language with case-sensitive namespaces, so the recorded-site assertions differ from the English examples in the tests below.


**Files:**
- Create: `MAIN/title/Namespace.scala`, `MAIN/title/SiteInfo.scala`, `MAIN/modules/SiteInfo.scala`
- Create (recorded, sanitised): `RES/siteinfo/site.json`
- Test: `TEST/title/SiteInfoSpec.scala`

**Interfaces:**
- Produces (package `ua.org.wikimedia.mediawiki4s.title`):
  ```scala
  final case class Namespace(id: Int, name: String, canonical: Option[String],
      caseRule: Namespace.Case, subpages: Boolean = false, content: Boolean = false)
  object Namespace:
    enum Case:
      case FirstLetter, CaseSensitive          // wire: "first-letter", "case-sensitive"
    val Media = -2; val Special = -1; val Main = 0; val Talk = 1; val User = 2; val Project = 4
    val File = 6; val MediaWiki = 8; val Template = 10; val Category = 14

  final case class SiteInfo(
      general: SiteInfo.General,
      namespaces: Vector[Namespace],            // ordered by id
      namespaceAliases: Vector[SiteInfo.NamespaceAlias],
      interwikiMap: Vector[SiteInfo.Interwiki],
      extensions: Vector[SiteInfo.Extension])
  object SiteInfo:
    final case class General(sitename: String, mainpage: String, base: String, generator: String,
        caseRule: Namespace.Case, lang: String, server: Option[String], articlepath: Option[String],
        scriptpath: Option[String], wikiid: Option[String], maxuploadsize: Option[Long],
        minuploadchunksize: Option[Long], raw: ujson.Obj):
      def mediaWikiVersion: Option[(Int, Int)]  // "MediaWiki 1.43.0" gives (1, 43)
    final case class NamespaceAlias(id: Int, alias: String)
    final case class Interwiki(prefix: String, url: String, local: Boolean, language: Option[String])
    final case class Extension(name: Option[String], `type`: Option[String], version: Option[String], url: Option[String])
    def fromJson(query: ujson.Obj): SiteInfo    // the `query` object of a meta=siteinfo response
  ```
  and the binding (package `modules`; a file that needs both refers to the model as `title.SiteInfo`):
  ```scala
  final class SiteInfoParams /* private constructor */:
    def prop(values: String*): SiteInfoParams   // siprop
    def toParams: Vector[(String, ParamValue)]
  object SiteInfoParams:
    def apply(): SiteInfoParams
  /** Response tier: fixed (`title.SiteInfo`). */
  object SiteInfo:
    val DefaultProps: Seq[String]               // general, namespaces, namespacealiases, interwikimap, extensions
    def apply(params: SiteInfoParams): ApiCall[title.SiteInfo]
    def apply(): ApiCall[title.SiteInfo]        // SiteInfoParams().prop(DefaultProps*)
  ```
- Rules: the request is `ApiRequest("query", ("meta" -> Single("siteinfo")) +: params.toParams)`. `fromJson`: `general` is required (its absence is a `NoSuchElementException`, which `Wiki.call` reports as `DecodeError`); `namespaces` is an object keyed by id whose entries hold `id`, `name`, `canonical`, `case`, and the flags `subpages` and `content`; `namespacealiases`, `interwikimap` and `extensions` are arrays; a section that was not requested is empty; an unknown `case` value is read as `FirstLetter`. `Extension` deliberately has no author field.

- [x] **Step 1: Record and sanitise the fixture.** Needs the network once:
  ```bash
  curl -sS --get -A "${MEDIAWIKI4S_USER_AGENT:?set an operator User-Agent}" https://test.wikipedia.org/w/api.php \
    --data-urlencode action=query --data-urlencode meta=siteinfo \
    --data-urlencode "siprop=general|namespaces|namespacealiases|interwikimap|extensions" \
    --data-urlencode format=json --data-urlencode formatversion=2 | python3 -m json.tool --indent 2
  ```
  Save to `RES/siteinfo/site.json` after: setting in `general` `sitename` to `Example Wiki`, `server` to `https://example.org`, `servername` to `example.org`, `base` to `https://example.org/wiki/Main_Page`, `wikiid` to `examplewiki`, and every other URL host in `general` to `example.org`; trimming `interwikimap` and `extensions` to their first five entries (changed during execution: the first version kept three prefixes and two extensions); replacing every `author` value with `ExampleUser` and dropping `credits` keys. Keep `namespaces` and `namespacealiases` whole. Read the result once more for any name of a person.
- [x] **Step 2: Write the failing tests** (`site` = `title.SiteInfo.fromJson(ujson.read(fx("/siteinfo", "site"))("query").obj)`):
  - `"SiteInfo.fromJson" should "read the general section"`: `(site.general.sitename, site.general.server, site.general.wikiid) shouldBe ("Example Wiki", Some("https://example.org"), Some("examplewiki"))`; `site.general.caseRule shouldBe Namespace.Case.FirstLetter`; `site.general.mediaWikiVersion.get should be >= ((1, 43))`; `site.general.raw("sitename").str shouldBe "Example Wiki"`.
  - `it should "read namespaces, aliases, the interwiki map and extensions"`: for `ns = site.namespaces.map(n => n.id -> n).toMap`: `(ns(0).name, ns(1).name, ns(6).canonical, ns(-1).canonical) shouldBe ("", "Talk", Some("File"), Some("Special"))`; `ns(0).content shouldBe true`; `site.namespaces.map(_.id) shouldBe sorted`; `site.namespaceAliases should contain(SiteInfo.NamespaceAlias(6, "Image"))`; `site.interwikiMap should have size 5`; `site.interwikiMap.forall(_.url.contains("$1")) shouldBe true`; `site.extensions should have size 5`.
  - `it should "leave a section that was not requested empty, and need general"`: for `g = ujson.Obj("general" -> ujson.read(fx("/siteinfo", "site"))("query")("general"))`: `title.SiteInfo.fromJson(g).namespaces shouldBe empty`; `title.SiteInfo.fromJson(ujson.Obj())` throws `NoSuchElementException`.
  - `"mediaWikiVersion" should "parse the generator text"`: with `generator` `"MediaWiki 1.43.0"` gives `Some((1, 43))`; `"MediaWiki 1.46.0-wmf.5"` gives `Some((1, 46))`; `"Other"` gives `None`.
  - `"modules.SiteInfo" should "ask for the five sections and decode them"`: `Step.api("action" -> "query", "meta" -> "siteinfo", "siprop" -> "general|namespaces|namespacealiases|interwikimap|extensions")(Reply.fixture("/siteinfo", "site"))`: `wiki.call(modules.SiteInfo()).general.sitename shouldBe "Example Wiki"`; `backend.assertExhausted()`.
- [x] **Step 3:** Run `sbt "core/testOnly *SiteInfoSpec"`. Expected: does not compile.
- [x] **Step 4:** Implement the three files.
- [x] **Step 5:** Run `sbt test scalafmtCheckAll`. Expected: PASS.
- [x] **Step 6:** Commit: `git add -A core && git commit -m "feat: SiteInfo, Namespace and the siteinfo binding"`.

### Task 13: `Title` and `TitleCodec`

**Status:** done; reviewed, one fix round (512 bytes for `Special:`, a leading `:` after the split, canonical then alias then local name, `Locale.ROOT` also in `WikiConfig`'s host lower-casing); the recorded-site case was re-derived from the fixture, so it differs from the English examples below.


**Files:**
- Create: `MAIN/title/Title.scala`, `MAIN/title/TitleCodec.scala`
- Test: `TEST/title/TitleCodecSpec.scala`

**Interfaces:**
- Consumes: `SiteInfo`, `Namespace` (Task 12). No HTTP type: the codec is a pure value.
- Produces:
  ```scala
  /** `text` has spaces, no namespace prefix and no fragment. */
  final case class Title(ns: Int, text: String, fragment: Option[String] = None, interwiki: Option[String] = None)
  enum TitleError:
    case Empty
    case IllegalCharacter(char: Char)
    case TooLong(bytes: Int)

  final class TitleCodec private (/* lookup tables built from SiteInfo */):
    def parse(text: String): Either[TitleError, Title]
    def format(title: Title): String                          // "{interwiki:}{Namespace:}{text}", no fragment
    def normalize(text: String): Either[TitleError, String]   // parse, then format
    def same(a: String, b: String): Boolean                   // both parse, to titles equal but for the fragment
    def namespace(id: Int): Option[Namespace]
    def namespaceId(name: String): Option[Int]                // local, canonical or alias; case and `_` ignored
  object TitleCodec:
    val MaxBytes: Int = 255
    def apply(site: SiteInfo): TitleCodec
  ```
- `parse`, in this order:
  1. Replace `_` and the characters U+00A0, U+1680, U+180E, U+2000 to U+200A, U+2028, U+2029, U+202F, U+205F, U+3000 with a space; collapse runs of spaces; trim.
  2. Drop one leading `:` and trim.
  3. Split at the first `#`: what follows is the fragment (`None` when empty); trim what precedes.
  4. Take the text before the first `:`, trimmed. If it names a namespace (local name, canonical name or alias, compared after `toLowerCase(Locale.ROOT)`; a name several kinds share resolves canonical first, then alias, then local name; namespace 0 has no name and is never matched), that is the namespace and the trimmed remainder is the text. Else, if its lower-case form is an interwiki prefix, `interwiki` is that prefix, the namespace is 0 and the remainder is kept as written. Else the namespace is 0 and the text is whole. Only the first prefix is examined.
  5. An empty text without an interwiki prefix is `Empty`.
  6. The first of `< > [ ] | { }`, U+0000 to U+001F or U+007F in the text is `IllegalCharacter`; so is a `:` at the start of the text, which would otherwise make `normalize` not idempotent (`::Talk:Foo`).
  7. Without an interwiki prefix and when the namespace's rule is `FirstLetter`, the first code point is replaced by `Character.toUpperCase(codePoint)`.
  8. A text longer than `MaxBytes` bytes in UTF-8 (512 for namespace -1, `Special:`) is `TooLong(bytes)`.
- `format` uses the namespace's local name; namespace 0 has no prefix. The server stays the authority on normalisation: relative paths, percent sequences and tilde runs are left to it, and the codec is more lenient than the server in places (`Talk:File:X` is accepted). The 512-byte allowance of `Special:` is applied (changed during execution: the first version applied 255 bytes to every namespace and rejected `Special:` titles the server accepts).

- [x] **Step 1: Write the failing tests.** `codec = TitleCodec(site)` where `site` is built in the spec, with `General` of `caseRule = FirstLetter` and:
  - namespaces `(id, name, canonical, rule)`: `(-1, "Спеціальна", "Special", FirstLetter)`, `(0, "", none, FirstLetter)`, `(1, "Talk", "Talk", FirstLetter)`, `(4, "Example Wiki", "Project", FirstLetter)`, `(6, "Файл", "File", FirstLetter)`, `(10, "Шаблон", "Template", FirstLetter)`, `(14, "Категорія", "Category", FirstLetter)`, `(100, "Lexeme", none, CaseSensitive)`;
  - aliases `(6, "Image")`, `(4, "EW")`; interwiki prefixes `w`, `commons`.

  `"parse" should "normalise each vector"`, one assertion per row (`parse(input) shouldBe Right(title)` and `normalize(input) shouldBe Right(formatted)`):

  | Input | `Title` | Formatted |
  |---|---|---|
  | `main_Page` | `Title(0, "Main Page")` | `Main Page` |
  | `"  talk :  main   page "` | `Title(1, "Main page")` | `Talk:Main page` |
  | `файл:приклад.jpg` | `Title(6, "Приклад.jpg")` | `Файл:Приклад.jpg` |
  | `FILE:example.jpg` | `Title(6, "Example.jpg")` | `Файл:Example.jpg` |
  | `Image:Example.jpg` | `Title(6, "Example.jpg")` | `Файл:Example.jpg` |
  | `ew:about` | `Title(4, "About")` | `Example Wiki:About` |
  | `project:About` | `Title(4, "About")` | `Example Wiki:About` |
  | `Lexeme:lowercase` | `Title(100, "lowercase")` | `Lexeme:lowercase` |
  | `Шаблон:Foo#Section_1` | `Title(10, "Foo", Some("Section 1"))` | `Шаблон:Foo` |
  | `:Категорія:Foo` | `Title(14, "Foo")` | `Категорія:Foo` |
  | `w:foo bar` | `Title(0, "foo bar", None, Some("w"))` | `w:foo bar` |
  | `W:Foo` | `Title(0, "Foo", None, Some("w"))` | `w:Foo` |
  | `Foo:Bar` | `Title(0, "Foo:Bar")` | `Foo:Bar` |
  | `Talk:File:X` | `Title(1, "File:X")` | `Talk:File:X` |
  | `éclair` | `Title(0, "Éclair")` | `Éclair` |
  | `ßtest` | `Title(0, "ßtest")` | `ßtest` |
  | `"Main Page"` | `Title(0, "Main Page")` | `Main Page` |
  | `"A" * 255` | `Title(0, "A" * 255)` | the same |

  - `it should "reject what is no title"`: `parse("")`, `parse("   ")`, `parse("Talk:")` and `parse("#top")` are `Left(TitleError.Empty)`; `parse("Bad<Title") shouldBe Left(TitleError.IllegalCharacter('<'))`; `parse("A|B") shouldBe Left(TitleError.IllegalCharacter('|'))`; `parse("A" * 256) shouldBe Left(TitleError.TooLong(256))`.
  - `"same" should "compare normalised titles and ignore the fragment"`: `same("main_Page", "Main Page#x")` and `same("File:A.jpg", "image:a.jpg")` are `true`; `same("Lexeme:a", "Lexeme:A")` and `same("Bad<Title", "Bad<Title")` are `false`.
  - `"namespaceId" should "know local names, canonical names and aliases whatever their case"`: `namespaceId("файл")`, `namespaceId("FILE")` and `namespaceId("image")` are `Some(6)`; `namespaceId("example_wiki")` is `Some(4)`; `namespaceId("")` and `namespaceId("Nope")` are `None`; `codec.namespace(100).map(_.caseRule) shouldBe Some(Namespace.Case.CaseSensitive)`.
  - `"TitleCodec" should "be built from a recorded site"`: for `c = TitleCodec(…the SiteInfo of RES/siteinfo/site.json…)`: `c.normalize("image:example.jpg") shouldBe Right("File:Example.jpg")`; `c.parse("project:about").map(_.ns) shouldBe Right(4)`; `c.parse("w:Example").map(_.interwiki) shouldBe Right(Some("w"))`.
- [x] **Step 2:** Run `sbt "core/testOnly *TitleCodecSpec"`. Expected: does not compile.
- [x] **Step 3:** Implement `Title`, `TitleError` and `TitleCodec`.
- [x] **Step 4:** Run `sbt "core/test" scalafmtCheckAll`, then `grep -nE "sttp|Wiki\b|ApiRequest" core/src/main/scala/ua/org/wikimedia/mediawiki4s/title/{Title,TitleCodec,Namespace}.scala`. Expected: PASS; the grep prints nothing.
- [x] **Step 5:** Commit: `git add -A core && git commit -m "feat: TitleCodec, title normalisation as a pure value built from SiteInfo"`.

### Task 14: `SiteOps`, the read half of `PageOps`, `wiki.site` and `wiki.pages`

**Status:** done; reviewed, one fix round (a stable `Future` case, redirect text documented, five coverage cases); `exists` answers `false` for a special page.


**Files:**
- Create: `MAIN/SiteOps.scala`, `MAIN/PageOps.scala`
- Modify: `MAIN/Wiki.scala`
- Test: `TEST/SiteOpsSpec.scala`, `TEST/PageOpsSpec.scala`

**Interfaces:**
- Consumes: `QueryBuilder.pages`, `batches` (Task 6), `Revisions` (Task 7), `modules.SiteInfo` (Task 12), `TitleCodec` (Task 13), `ApiRuntime.unsafeCell` (Project 1).
- Produces, verbatim from the spec's pins:
  ```scala
  final case class PageText(pageId: Long, title: String, revId: Long, timestamp: Instant, content: String)
  final case class PageRevision(pageId: Long, title: String, revId: Long, timestamp: Instant)

  final class PageOps[F[_]] private[mediawiki4s] (wiki: Wiki[F]):
    def text(title: String): F[Option[PageText]]
    def texts(titles: Seq[String]): Pager[F, PageResult[PageText]]
    def exists(titles: Seq[String]): F[Map[String, Boolean]]
    def revisionIds(generator: GeneratorModule): Pager[F, PageRevision]

  final class SiteOps[F[_]] private[mediawiki4s] (wiki: Wiki[F]):
    def info: F[SiteInfo]
    def titleCodec: F[TitleCodec]

  // on Wiki[F]: one instance of each per Wiki
  def site: SiteOps[F]
  def pages: PageOps[F]
  ```
- Rules:
  - `text`/`texts` run `wiki.query.titles(…).prop(Revisions(Revisions.ids ++ Revisions.timestamp ++ Revisions.content))`. A `Found` page becomes `Found(…, PageText(pageId, title, revid, timestamp, content), raw)`; a `Found` page without a revision or without readable main-slot content is a `DecodeError`; a `Known` page becomes `Missing(Some(title), None)` (it has no local text); the other cases pass through. Results come in response order, batch after batch.
  - `text` returns the first result: `Found` gives `Some`, `Missing` gives `None`; `Invalid`, `Special` and `Interwiki` fail with `ApiError("invalidtitle", …)` naming the title.
  - `exists` runs `wiki.query.titles(titles).batches` with no prop. For each input title of a batch, the answer is whether the page titled `batch.titles.resolve(input)` is `Found` or `Known`; anything else, and no such page, is `false`. No `redirects` is sent: a redirect page exists. Each input is sent in NFC form and the answer map is keyed by the input as given, so two spellings with one NFC form are one request value and two keys; a special page answers `false`, because the server reports no existence for it (changed during execution).
  - `revisionIds` runs `wiki.query.generator(g).prop(Revisions(Revisions.ids ++ Revisions.timestamp))` and collects one `PageRevision` per `Found` page; other results are skipped.
  - `SiteOps` keeps `Option[(SiteInfo, TitleCodec)]` in a `Cell` allocated when the `Wiki` is built (allocation only). `info` and `titleCodec` send `modules.SiteInfo()` only while the cell is empty; two first calls racing may both fetch, and the later one wins.

- [x] **Step 1: Write the failing tests.** `text(titles)` = `Step.api("action" -> "query", "prop" -> "revisions", "rvprop" -> "content|ids|timestamp", "rvslots" -> "main", "titles" -> titles)`; `at` = `Instant.parse("2026-01-01T00:00:00Z")`; `one` = `{"batchcomplete":true,"query":{"pages":[{"pageid":101,"ns":0,"title":"Example","revisions":[{"revid":201,"parentid":200,"timestamp":"2026-01-01T00:00:00Z","slots":{"main":{"contentmodel":"wikitext","contentformat":"text/x-wiki","content":"Example text"}}}]}]}}`; `gone(titles)` = a reply whose pages are `{"ns":0,"title":t,"missing":true}`.

  `PageOpsSpec`:
  - `"text" should "return the current revision's text"`: `text("Example")(Reply.json(one))`: `wiki.pages.text("Example") shouldBe Some(PageText(101L, "Example", 201L, at, "Example text"))`.
  - `it should "be None for a missing page and fail for a title that is none"`: `text("NoSuchPageXyz123")(gone(Seq("NoSuchPageXyz123")))` gives `None`; `text("Bad<Title")(Reply.json(QueryTestKit.pagesJson(Nil, Some("Bad<Title"))))`: `intercept[ApiError](wiki.pages.text("Bad<Title")).code shouldBe "invalidtitle"`.
  - `it should "fail with DecodeError when a found page has no readable text"`: the reply `one` with the `content` key removed: `wiki.pages.text("Example")` throws `DecodeError`.
  - `"texts" should "batch by the multi-value limit"`: for `titles = (1 to 51).map(i => s"T$i")`: `text(titles.take(50).mkString("|"))(gone(titles.take(50)))`, `text("T51")(Reply.json(one))`: for `r = wiki.pages.texts(titles).all`: `r should have size 51`; `r.last.map(_.content)` matches `Found(101L, 0, "Example", "Example text", _)`; `backend.assertExhausted()`.
  - `"exists" should "answer for every input spelling"` (Review Focus 2): `Step.api("action" -> "query", "titles" -> "Main_Page|Main Page|NoSuchPageXyz123|Bad<Title")(Reply.json("""{"batchcomplete":true,"query":{"normalized":[{"fromencoded":false,"from":"Main_Page","to":"Main Page"}],"pages":[{"pageid":101,"ns":0,"title":"Main Page"},{"ns":0,"title":"NoSuchPageXyz123","missing":true},{"title":"Bad<Title","invalidreason":"bad title","invalid":true}]}}"""))`: `wiki.pages.exists(Seq("Main_Page", "Main Page", "NoSuchPageXyz123", "Bad<Title")) shouldBe Map("Main_Page" -> true, "Main Page" -> true, "NoSuchPageXyz123" -> false, "Bad<Title" -> false)`.
  - `it should "be empty without a request for no titles"`: `wiki.pages.exists(Nil) shouldBe empty`; `backend.sent shouldBe empty`.
  - `"revisionIds" should "list the latest revision of each generated page"`: `Step.api("action" -> "query", "generator" -> "embeddedin", "geititle" -> "Template:Example", "geilimit" -> "max", "prop" -> "revisions", "rvprop" -> "ids|timestamp")(Reply.json(…the page of `one` without `slots`, and {"ns":0,"title":"Gone","missing":true}…))`: `wiki.pages.revisionIds(EmbeddedIn("Template:Example")).all shouldBe Vector(PageRevision(101L, "Example", 201L, at))`.

  `SiteOpsSpec`:
  - `"site.info" should "be fetched once per Wiki"`: one step `Step.api("action" -> "query", "meta" -> "siteinfo", "siprop" -> "general|namespaces|namespacealiases|interwikimap|extensions")(Reply.fixture("/siteinfo", "site"))`: `wiki.site.info.general.sitename shouldBe "Example Wiki"`; `wiki.site.info` again and `wiki.site.titleCodec.normalize("image:example.jpg") shouldBe Right("File:Example.jpg")`; `backend.sent should have size 1`; `(wiki.site eq wiki.site) shouldBe true`.
  - `it should "not fetch when the Wiki is built, and fail inside F"`: `Wiki(TestWiki.config, ScriptedBackend.sync())` sends nothing; on `ScriptedBackend.future()` (no step), `wiki.site.info` is a failed `Future`.
- [x] **Step 2:** Run `sbt "core/testOnly *PageOpsSpec *SiteOpsSpec"`. Expected: does not compile.
- [x] **Step 3:** Implement `SiteOps`, `PageOps` and the two members on `Wiki`.
- [x] **Step 4:** Run `sbt test scalafmtCheckAll`. Expected: PASS.
- [x] **Step 5:** Commit: `git add -A core && git commit -m "feat: wiki.site and the read half of wiki.pages"`.

### Task 14a: Source-independent records

**Status:** done; reviewed, one fix round (a tested purity allow-list, a tie rule in `FileSummary.fromVersions`, `fromPrefixed` without a colon, one record selection run through the engine); the Boolean `unregistered` field was added to tell an imported name from an unknown id.


**Files:**
- Create: `MAIN/record/Sha1.scala`, `MAIN/record/Contributor.scala`, `MAIN/record/Visibility.scala`, `MAIN/record/PageRecord.scala`, `MAIN/record/RevisionRecord.scala`, `MAIN/record/FileVersionRecord.scala`, `MAIN/record/FileSummary.scala`, `MAIN/record/AccountRecord.scala`
- Modify: `MAIN/modules/Revisions.scala`, `MAIN/modules/Info.scala`, `MAIN/modules/ImageInfo.scala`, `MAIN/title/Title.scala`, `MAIN/title/TitleCodec.scala`
- Test: `TEST/record/Sha1Spec.scala`, `TEST/record/RecordsSpec.scala`, `TEST/record/SharedModelPuritySpec.scala`; cases added to `TEST/title/TitleCodecSpec.scala`

**Interfaces:**
- Consumes: the field vals of `Revisions` (Task 7), `ImageInfo` (Task 8) and `Info.default` (Task 9); `Title`, `TitleCodec(site)` and `Namespace` (Tasks 12 and 13).
- Produces, in package `ua.org.wikimedia.mediawiki4s.record`, verbatim from the spec's "Shared model": `Sha1`, `Contributor` (with `Contributor.from`), `Visibility`, `PageRecord`, `RevisionRecord`, `FileVersionRecord`, `FileSummary` (with `FileSummary.fromVersions`) and `AccountRecord`. `AccountRecord` gets its conversions in Projects 4 and 5; here it is only defined. And:
  ```scala
  object Title:
    /** For an API or XML title: when ns != 0 the text after the first ':'; underscores become spaces. */
    def fromPrefixed(ns: Int, prefixed: String): Title
  object TitleCodec:
    def apply(namespaces: Vector[Namespace], aliases: Vector[SiteInfo.NamespaceAlias] = Vector.empty,
        interwiki: Vector[SiteInfo.Interwiki] = Vector.empty): TitleCodec    // `TitleCodec(site)` delegates to it
  object Revisions:
    val temp          // flag("temp", Gate.anyOf("user", "userid"))
    val sha1hidden    // flag("sha1hidden", Gate.anyOf("sha1"))
    /** ids ++ timestamp ++ user ++ userid ++ unregistered ++ userhidden ++ anon ++ temp ++ comment ++ commenthidden ++ size ++ sha1 ++ sha1hidden ++ flags */
    val recordFields
    /** recordFields ++ content ++ slots */
    val recordFieldsWithContent
    def toRecord(row: recordFields.Row, pageId: Option[Long] = None): RevisionRecord
    def toRecordWithContent(row: recordFieldsWithContent.Row, pageId: Option[Long] = None): RevisionRecord
  object Info:
    def toRecord(pageId: Long, ns: Int, title: String, info: default.Row): PageRecord   // `title` as the API gives it, prefixed
  object ImageInfo:
    val anon, temp    // flag("{name}", Gate.anyOf("user", "userid"))
    val filehidden    // flag("filehidden", Gate.Always)
    /** timestamp ++ user ++ userid ++ unregistered ++ userhidden ++ anon ++ temp ++ comment ++ commenthidden ++ size ++ sha1 ++ mime ++ url ++ archivename ++ filehidden */
    val recordFields
    def toRecord(file: Title, row: recordFields.Row): FileVersionRecord
  ```
- Rules:
  - `Sha1.fromHex` accepts exactly 40 hexadecimal characters in either case and stores lower case. `Sha1.fromBase36` accepts 1 to 31 characters of `0-9a-z`, converts through `BigInt` and left-pads the hexadecimal form to 40. Anything else is `None`. `base36` left-pads to 31.
  - `Contributor.from`: `hidden` gives `Some(Hidden)`; no user name gives `None`; `temporary` gives `Temporary(id, name)` (`None` without an id); `anonymous` gives `Ip(name)`; no user id gives `None`; user id 0 gives `Unregistered(name)`; otherwise `Named(id, name)`.
  - `Revisions` and `ImageInfo` have a Boolean field `unregistered` (true exactly when the server sends `userid: 0`), part of both `recordFields`; the conversions restore `Some(0)` from it, because `userid` is an `optionalId` and reads 0 as `None` (changed during execution: the cases need to tell an imported name from an unknown id).
  - A revision's contributor is `Contributor.from(user, userid, hidden = userhidden, anonymous = anon, temporary = temp)`; an upload's is the same from the image row.
  - A revision's `visibility` is `Visibility(contentHidden = sha1hidden || the main slot's texthidden, commentHidden = commenthidden, contributorHidden = userhidden)`; from `toRecord`, which has no slots, `contentHidden = sha1hidden`. A file version's is `Visibility(contentHidden = filehidden, commentHidden = commenthidden, contributorHidden = userhidden)`.
  - `RevisionRecord.sha1` is `Sha1.fromHex` of the API's value. `contentModel` is the main slot's `contentmodel` and `content` its text; both are `None` from `toRecord`.
  - `PageRecord.title` is `Title.fromPrefixed(ns, title)`; `redirect` is `Some` of the info row's flag; `redirectTarget` is `None` from the API; `length` widens to `Long`.
  - `FileSummary.fromVersions(file, versions, pageId)`: `None` for an empty list; otherwise `first` is the version with the earliest timestamp and `latest` the one with the newest, chosen among the versions that have a timestamp (both `None` when none has); `versions` is `Some(versions.size)`; `fileId` is `None`.
  - The two conversions of `Revisions` have different names because both row types erase to tuples and cannot be overloads.
  - The shared model is the packages `title` and `record`. Their sources import nothing whose path starts with `sttp.` or with `ua.org.wikimedia.mediawiki4s.` followed by `api`, `query`, `session`, `modules` or `model`.

- [x] **Step 1: Write the failing tests**
  `Sha1Spec` (the pair is the hash of empty text, as MediaWiki stores it):
  - `"Sha1" should "hold one form for both encodings"`: `Sha1.fromBase36("phoiac9h4m842xq45sp7s6u21eteeq1").map(_.hex) shouldBe Some("da39a3ee5e6b4b0d3255bfef95601890afd80709")`; `Sha1.fromHex("DA39A3EE5E6B4B0D3255BFEF95601890AFD80709").map(_.base36) shouldBe Some("phoiac9h4m842xq45sp7s6u21eteeq1")`; `Sha1.fromHex("da39a3ee5e6b4b0d3255bfef95601890afd80709") shouldBe Sha1.fromBase36("phoiac9h4m842xq45sp7s6u21eteeq1")`. If the base 36 constant does not convert, compute it with `BigInt(hex, 16).toString(36)`, correct the constant here and say so in the commit message.
  - `it should "pad short values"`: `Sha1.fromBase36("1").map(_.hex) shouldBe Some("0" * 39 + "1")`; `Sha1.fromHex("0" * 39 + "1").map(_.base36) shouldBe Some("0" * 30 + "1")`.
  - `it should "refuse what is not a hash"`: `Sha1.fromHex("da39") shouldBe None`; `Sha1.fromHex("z" * 40) shouldBe None`; `Sha1.fromBase36("") shouldBe None`; `Sha1.fromBase36("a" * 32) shouldBe None`; `Sha1.fromBase36("ABC") shouldBe None`.

  `RecordsSpec` (rows are built with `fields.decode(ujson.read(…).obj)`; `ts` is `Instant.parse("2026-01-02T03:04:05Z")`, `hex` is the 40-character constant above):
  - `"Contributor.from" should "tell the five kinds apart"`: `from(Some("ExampleUser"), Some(1001L), false, false, false) shouldBe Some(Contributor.Named(1001L, "ExampleUser"))`; `from(Some("~2026-12345-6"), Some(2002L), false, false, true) shouldBe Some(Contributor.Temporary(2002L, "~2026-12345-6"))`; `from(Some("192.0.2.1"), Some(0L), false, true, false) shouldBe Some(Contributor.Ip("192.0.2.1"))`; `from(Some("ImportedName"), Some(0L), false, false, false) shouldBe Some(Contributor.Unregistered("ImportedName"))`; `from(Some("ExampleUser"), Some(1001L), true, false, false) shouldBe Some(Contributor.Hidden)`; `from(Some("ExampleUser"), None, false, false, false) shouldBe None`; `from(None, None, false, false, false) shouldBe None`.
  - `"Revisions.toRecord" should "convert a metadata row"`: from `{"revid":501,"parentid":500,"timestamp":"2026-01-02T03:04:05Z","user":"ExampleUser","userid":1001,"comment":"fix","size":42,"sha1":"{hex}","minor":true}` the result is `RevisionRecord(501L, None, Some(500L), ts, Some(Contributor.Named(1001L, "ExampleUser")), Some("fix"), Some(true), Some(42L), Sha1.fromHex(hex), None, None, Visibility())`; with `pageId = Some(7L)` the record's `pageId` is `Some(7L)`.
  - `it should "report what is hidden"`: from `{"revid":502,"timestamp":"2026-01-02T03:04:05Z","userhidden":true,"commenthidden":true,"sha1hidden":true}`: `contributor shouldBe Some(Contributor.Hidden)`, `comment shouldBe None`, `sha1 shouldBe None`, `minor shouldBe Some(false)`, `visibility shouldBe Visibility(contentHidden = true, commentHidden = true, contributorHidden = true)`.
  - `it should "tell an IP edit, a temporary account and an unregistered name apart"`: `{"revid":503,"timestamp":"…","user":"192.0.2.1","userid":0,"anon":true}` gives `Contributor.Ip("192.0.2.1")`; `{"revid":504,"timestamp":"…","user":"~2026-12345-6","userid":2002,"temp":true}` gives `Contributor.Temporary(2002L, "~2026-12345-6")`; `{"revid":505,"timestamp":"…","user":"ImportedName","userid":0}` gives `Contributor.Unregistered("ImportedName")`.
  - `"Revisions.toRecordWithContent" should "carry the main slot's text and content model"`: from the first object plus `"slots":{"main":{"contentmodel":"wikitext","contentformat":"text/x-wiki","content":"Hello"}}`: `content shouldBe Some("Hello")`, `contentModel shouldBe Some("wikitext")`; with `"slots":{"main":{"contentmodel":"wikitext","texthidden":true}}` and no `sha1hidden`: `content shouldBe None`, `visibility.contentHidden shouldBe true`.
  - `"Info.toRecord" should "convert an info row"`: `Info.toRecord(7L, 4, "Project:Example page", Info.default.decode(ujson.read("""{"contentmodel":"wikitext","touched":"2026-01-02T03:04:05Z","lastrevid":501,"length":42}""").obj)) shouldBe PageRecord(7L, Title(4, "Example page"), Some(false), None, Some(501L), Some(42L), Some("wikitext"), Some(ts))`.
  - `"ImageInfo.toRecord" should "convert a file version"`: from `{"timestamp":"2026-01-02T03:04:05Z","user":"ExampleUploader","userid":1002,"comment":"upload","size":2048,"width":640,"height":480,"sha1":"{hex}","mime":"image/png","url":"https://example.org/Example.png"}` and `Title(6, "Example.png")` the result is `FileVersionRecord(Title(6, "Example.png"), Some(ts), Some(Contributor.Named(1002L, "ExampleUploader")), Some("upload"), Some(2048L), Some(640), Some(480), Sha1.fromHex(hex), Some("image/png"), Some("https://example.org/Example.png"), None, Visibility())`.
  - `it should "report a hidden file version"`: from `{"timestamp":"2026-01-02T03:04:05Z","user":"ExampleUploader","userid":1002,"size":2048,"width":640,"height":480,"filehidden":true}`: `url shouldBe None`, `sha1 shouldBe None`, `visibility.contentHidden shouldBe true`.
  - `"FileSummary.fromVersions" should "find the first and the latest upload"`: with `v(t, archive)` standing for `FileVersionRecord(Title(6, "Example.png"), Some(Instant.parse(t)), None, None, None, None, None, None, None, None, archive)`: `FileSummary.fromVersions(Title(6, "Example.png"), Seq(v("2026-03-01T00:00:00Z", None), v("2026-01-01T00:00:00Z", Some("20260201000000!Example.png")), v("2026-02-01T00:00:00Z", Some("20260301000000!Example.png"))), pageId = Some(9L))` is `Some` of a summary whose `first.get.timestamp` is `Some(Instant.parse("2026-01-01T00:00:00Z"))`, whose `latest.get.timestamp` is `Some(Instant.parse("2026-03-01T00:00:00Z"))`, with `versions == Some(3)`, `pageId == Some(9L)` and `fileId == None`; a single version is both `first` and `latest`; `fromVersions(Title(6, "Example.png"), Nil) shouldBe None`.
  - `"A record selection" should "request exactly what its record needs"`: `Revisions.recordFields.values shouldBe Set("ids", "timestamp", "user", "userid", "comment", "size", "sha1", "flags")`; `Revisions.recordFieldsWithContent.values shouldBe Revisions.recordFields.values + "content"`; `ImageInfo.recordFields.values shouldBe Set("timestamp", "user", "userid", "comment", "size", "sha1", "mime", "url", "archivename")`.

  `TitleCodecSpec`, two more cases:
  - `"Title.fromPrefixed" should "cut the namespace prefix of an API title"`: `Title.fromPrefixed(4, "Project:Example page") shouldBe Title(4, "Example page")`; `Title.fromPrefixed(0, "Example: with a colon") shouldBe Title(0, "Example: with a colon")`; `Title.fromPrefixed(6, "File:Example_image.png") shouldBe Title(6, "Example image.png")`.
  - `"TitleCodec" should "be buildable from namespaces alone"`: `TitleCodec(Vector(Namespace(0, "", None, Namespace.Case.FirstLetter), Namespace(6, "File", Some("File"), Namespace.Case.FirstLetter))).normalize("file:example_image.png") shouldBe Right("File:Example image.png")`.

  `SharedModelPuritySpec`:
  - `"The shared model" should "import nothing from HTTP, the API layers or the API models"`: locate `core/src/main/scala/ua/org/wikimedia/mediawiki4s` under `sys.props("user.dir")`, falling back to `src/main/scala/ua/org/wikimedia/mediawiki4s`; for every `.scala` file under its `title` and `record` folders, no line matches `^\s*import\s+(sttp\.|ua\.org\.wikimedia\.mediawiki4s\.(api|query|session|modules|model)\b)`; the test fails naming the file and line number, and fails if it finds no source file at all.
- [x] **Step 2:** Run `sbt "core/testOnly *Sha1Spec *RecordsSpec *SharedModelPuritySpec *TitleCodecSpec"`. Expected: `Sha1Spec`, `RecordsSpec` and the new `TitleCodecSpec` cases do not compile (`record` does not exist).
- [x] **Step 3:** Implement the eight record files, the flags added to `Revisions` and `ImageInfo`, the record selections and conversions, `Title.fromPrefixed` and the `TitleCodec` constructor from parts. If `SiteInfo.scala` or `TitleCodec.scala` from Tasks 12 and 13 trip the purity test, move the offending decoder into `MAIN/modules/SiteInfo.scala`.
- [x] **Step 4:** Run the command of Step 2, then `sbt -Dsbt.color=false test`. Expected: all pass.
- [x] **Step 5:** Commit: `git add -A core && git commit -m "feat: source-independent records and record selections for revisions, info and imageinfo"`.

### Task 15: The paraminfo oracle over the new bindings

**Status:** done; review clean; `ParamInfoOracle.generatorViolations` added, `embeddedin` paraminfo recorded, no binding needed fixing; `Wiki.guarded` turns a non-`WikiError` thrown by a decoder into a `DecodeError` inside `F`.


**Files:**
- Modify: `KIT/ParamInfoOracle.scala`, `TEST/modules/BindingsOracleSpec.scala`
- Create (recorded): `RES/paraminfo/info.json`, `RES/paraminfo/categoryinfo.json`, `RES/paraminfo/embeddedin.json`, `RES/paraminfo/siteinfo.json`

**Interfaces:**
- Consumes: `ParamInfoOracle.violations`, `ModuleInfo` (Project 1), every binding of this plan.
- Produces:
  ```scala
  // in object ParamInfoOracle
  /** Checks `generator=` and the g-prefixed parameters of a generator against its module. */
  def generatorViolations(params: Vector[(String, ParamValue)], generator: ModuleInfo, query: ModuleInfo)
      : Vector[String]
  ```
- Rules: the `generator` value must be the module's name, the module must have `generator = true`, and the name must be an option of the `generator` parameter of `query`; every other parameter must start with `g` and, without it, pass `violations` against the generator module alone.

- [x] **Step 1: Record the fixtures** with Project 1's command (its Task 14, Step 1), for the modules `query+info query+categoryinfo query+embeddedin query+siteinfo`, and sanitise the same way.
- [x] **Step 2: Write the failing tests** in `BindingsOracleSpec` (`check`, `modules` and `c` as Project 1 defined them; `wiki = Wiki(TestWiki.config, ScriptedBackend.sync())`; `split(request)` = the request's parameters partitioned into those named `generator` or starting with `gcm` or `gei`, and the rest):
  - `"every binding" should "send only parameters and enum values that paraminfo lists"` gains, each `shouldBe empty`:
    - for `flagship = wiki.query.generator(CategoryMembers(CategoryMembersParams("Category:Example").namespace(6).limitMax)).prop(Info(Info.default ++ Info.url ++ Info.protection ++ Info.talkid ++ Info.displaytitle)).prop(Revisions(Revisions.ids ++ Revisions.timestamp ++ Revisions.content)).prop(ImageInfo(ImageInfo.all)).prop(CategoryInfo()).redirects().requests(50).head`: `generatorViolations(split(flagship)._1, modules("categorymembers").head, modules("query").head)` and `check(flagship.copy(params = split(flagship)._2), "query", "info", "revisions", "imageinfo", "categoryinfo")`;
    - `check(EmbeddedIn(EmbeddedInParams("Template:Example").namespace(0, 6).limit(10).filterRedir("nonredirects")).request.continued(c("eicontinue")), "query", "embeddedin")` and `generatorViolations(EmbeddedIn("Template:Example").generatorParams, modules("embeddedin").head, modules("query").head)`;
    - `check(SiteInfo().request, "query", "siteinfo")`;
    - `check(wiki.query.revIds(Seq(1L, 2L)).prop(Revisions(Revisions.ids)).requests(50).head, "query", "revisions")`.
  - `"the oracle" should "report a generator parameter the module lacks and a module that cannot generate"`: `generatorViolations(Vector("generator" -> Single("categorymembers"), "gcmbogus" -> Single("x")), modules("categorymembers").head, modules("query").head) should have size 1`; `generatorViolations(Vector("generator" -> Single("info")), modules("info").head, modules("query").head) should not be empty`.
- [x] **Step 3:** Run `sbt "core/testOnly *BindingsOracleSpec"`. Expected: does not compile (`generatorViolations` missing).
- [x] **Step 4:** Implement `generatorViolations`. If the first test reports a violation, the binding is wrong, not the fixture: fix the binding and add the case to its spec.
- [x] **Step 5:** Run `sbt test testkit/compile scalafmtCheckAll`. Expected: PASS.
- [x] **Step 6:** Commit: `git add -A core testkit && git commit -m "test: check the query bindings and generator parameters against recorded paraminfo"`.

### Task 16: Live flagship test and `CLAUDE.md`

**Status:** done; the live `FlagshipIntegrationSpec` passed once; `CLAUDE.md` was rewritten and, after review, two statements about `Info` and `thumb` were corrected; the single-file `imageinfo` history gap was not written (Task 8b).


**Files:**
- Test: `TEST/query/FlagshipIntegrationSpec.scala`
- Modify: `CLAUDE.md` (`GEMINI.md` and `QWEN.md` are symlinks and follow it)

- [x] **Step 1: Write the live test,** `taggedAs Integration`, on the host and category of `TEST/modules/CategoryMembersIntegrationSpec.scala`:
  - `"the flagship read" should "stream complete file pages from a live wiki"`: for `result = Wiki(host).query.generator(CategoryMembers(CategoryMembersParams(category).namespace(6).limit(20))).prop(Info()).prop(Revisions(Revisions.ids ++ Revisions.timestamp ++ Revisions.content)).prop(ImageInfo(ImageInfo.timestamp ++ ImageInfo.url ++ ImageInfo.size)).pages.take(30)`: `result should have size 30`; every item is a `Found` with `ns shouldBe 6`; the page ids are distinct; every `props.revisions` has size 1 with `content` defined; every `props.imageinfo.head.url` and `props.info.touched` is defined. (A limit of 20 and 30 items taken cross a generator batch.)
- [x] **Step 2:** Run `sbt "core/testOnly *FlagshipIntegrationSpec"`. Expected: 0 tests run (the tag is excluded). Run `MEDIAWIKI4S_INTEGRATION=1 sbt "core/testOnly *FlagshipIntegrationSpec"` with `MEDIAWIKI4S_USER_AGENT` set. Expected: PASS.
- [x] **Step 3: Rewrite these sections of `CLAUDE.md`,** keeping "Privacy rules", "Build & Development Commands" and "Looking Up Library Sources":
  - **Architecture / Layering:** add the query engine (`query/`: `QueryBuilder`, `QueryRun`, `Fields`, `PropModule`, `ListModule`, `PageResult`, `TitleMap`), `title/` (`SiteInfo`, `Namespace`, `Title`, `TitleCodec`), `wiki.query`, `wiki.site`, `wiki.pages`; the flagship call as the one example; `pages` emits complete pages at `batchcomplete`, `fragments` what each response holds. Remove the paragraph on imageinfo `Props` and its link to `docs/superpowers/specs/2026-04-18-imageinfo-props-design.md`.
  - **Adding a New API Action:** a `prop=` module is a `{Module}Params` class plus an object with one `Fields` value per prop value (`required`, `optional`, `flag`, `computed`; label is the response key; `Gate.Always` for fields sent by default, `Gate.anyOf` for a field that either of several props brings) and an `apply` returning `PropModule["{name}", …]` whose `decode` tolerates a fragment without its keys. A `list=` module is `ListModule.apply`, or `ListModule.generator` when paraminfo marks it as a generator. Then: fixtures under `core/src/test/resources/{module}/`, a scripted spec, a recorded paraminfo fixture and a line in `BindingsOracleSpec`. No change to `Wiki`, `QueryBuilder` or the stream modules.
  - **Testing:** compile-time tests use `scala.compiletime.testing.typeCheckErrors`; rows are read by field name.
  - **Known gaps:** drop "`ImageInfoPage` has no flag for invalid titles", the sentinel line and "no batching beyond 50 targets". Add: the multi-value limit is 50 until Project 3 reads `apihighlimits`; `badrevids` are not reported; `TitleCodec` leaves percent sequences and relative paths to the server. (Changed during execution: the single-file `imageinfo` history gap was not written, because Task 8b ended that behaviour; the codec applies the `Special:` allowance.)
- [x] **Step 4:** Run `grep -nE "Props\b|imageInfo\(|revisionsByTitle|ImageInfoPage" CLAUDE.md`. Expected: no output.
- [x] **Step 5:** Commit: `git add -A core CLAUDE.md && git commit -m "docs: describe the query engine and how to write a prop or list module"`.

### Task 17: Full verification

**Status:** done; the full offline run was green with no warning, the private-strings range check passed, and the one sentinel hit (`Invalid.reason`) was resolved after the final review by making it an `Option`; the live specs were run one at a time during their tasks, not as one run (see the open questions).


- [x] **Step 1:** Run `sbt clean compile test scalafmtCheckAll`. Expected: every suite in `core`, `cats`, `zio`, `pekko` passes offline; `testkit` compiles; `core` compiles with no warning; no formatting error.
- [ ] **Step 2:** Run `MEDIAWIKI4S_INTEGRATION=1 sbt test` with `MEDIAWIKI4S_USER_AGENT` set to an operator agent. Expected: the `Integration` cases pass. (Not done as one run: no operator contact was configured. `FlagshipIntegrationSpec` and `RevisionsIntegrationSpec` each passed once on their own with the default User-Agent; see "Open questions for the owner".)
- [x] **Step 3:** Run `git grep -nE "getOrElse\(\"\"\)|getOrElse\(0L?\)" -- core/src/main/scala/ua/org/wikimedia/mediawiki4s/modules core/src/main/scala/ua/org/wikimedia/mediawiki4s/query`. Expected: no output (no sentinel default in a binding or in the engine).
- [x] **Step 4:** Run `git status --short build.sbt core testkit cats zio pekko CLAUDE.md`. Expected: empty, or formatting fixes from Step 1. Stage those paths with `git add -A build.sbt core testkit cats zio pekko CLAUDE.md` and run `python3 scripts/check-private-strings.py --staged`. Expected: no hit. A hit is fixed in the file, never bypassed and never quoted.
- [x] **Step 5:** Run `python3 scripts/check-private-strings.py --range origin/main..HEAD`. Expected: no file or message hit from this plan's commits. The recorded fixtures of Tasks 9, 11, 12 and 15 are the likeliest place for one: re-read them if it reports any.
- [x] **Step 6:** Commit what Step 4 staged, if anything: `git commit -m "chore: query engine verification fixes"`.

## Deferred minor findings

Do early in Project 3: `Fields.Distinct` with an abstract row type prints a long match-type reduction instead of saying which evidence to declare. Decide before Project 5 extracts `title`: the names `modules.SiteInfo` and `title.SiteInfo`, and `modules.CategoryInfo` and `model.CategoryInfo`, clash.

From the per-task reviews and the whole-branch review; none blocked the merge, each is a candidate for the project that next touches the code:

- *Task 2.* `Fields.values` for alternative gates depends on field order (correct, not minimal).
- *Task 3.* The warm-up compiled nothing, so only the second measured run supports the timing (a reversed-order run would be stricter); the 30-term `++` chain is one very long line.
- *Task 4.* `ListModule.decodeBatch` throws a `ujson` exception when `query` is not an object; `TitleMap.resolve`'s start expression is hard to read; the truncation test checks only an upper bound on the message length.
- *Task 5.* No test of the parameter order for a generator combined with a prop and redirects; `grouped(0)` gives an unhelpful message for a non-positive limit or page limit; the test kit's `counter.decode` reads a non-array as empty.
- *Task 6.* Requests are re-chunked on every step (O(n) per step); merging a page's fragments copies the earlier object each time; a cycle across batch boundaries (G1, G2, G1) is not detected because the pager holds no position.
- *Task 6a.* A non-positive chunk size with an empty explicit page set fails instead of giving an empty result (unpinned); only one malformed value is tested for the overflow rule.
- *Task 7.* `RevisionSlot.flag` duplicates `Fields.readFlag`; `rvslots=*` is not oracle-checked; history on an invalid title is untested; a slot answered with `missing: true` reads as all-`None` with no flag; no test of a negative or non-integer id for `optionalId`.
- *Task 8.* `ImageInfoParams.prop` is public but ignored by the binding (remove it when parameters are generated in Project 4); `val all` has no type annotation; in `Revisions.history` a page that is not an object fails with `ujson.Value.InvalidData` instead of `IllegalArgumentException` (untested either way); `filehidden`/`suppressed` and `duration` are not bound.
- *Task 8b.* The rewrite edge cases are untested (several declining modules, a name already finished, a generator part of `-`, more than one `||`); the generator tests mix `gcmcontinue` keys with the kit's `links` generator; a `*/` is misplaced in the design document.
- *Task 8a.* No test that a second `urlwidth` replaces the first.
- *Task 9.* The flag merge (`||`) is untested for `Info`; `Protection` edge cases (cascade, source, a missing required key) are untested; `CategoryInfo` decode errors do not name the key; one test name says "decode without failing" and decodes nothing; there is an unrequested `CategoryInfo.apply(params)` overload.
- *Task 10.* `filterRedir` takes any string (generated enums come with Project 4); the generator-form oracle check covers `type` only.
- *Task 11.* The emit-once case does not assert that `imageinfo` has size 1; `pager should not be null` is near-vacuous.
- *Task 12.* No `wiki.call` test of a malformed siteinfo body (the generic wrapping is tested in `WikiSpec`); an unknown `case` value maps to `FirstLetter` silently (as specified).
- *Task 13.* `format` of a namespace id the site does not list gives no prefix (documented; an explicit contract needs a signature change); `Talk:File:X` and `Talk:w:x` are accepted although MediaWiki rejects a talk title that names another namespace, so the docs must not claim parity; a leading byte-order mark and bidi marks are kept; `ǆ` upper-cases to U+01C4; two aliases that collide resolve by list order, not by lowest id.
- *Task 14a.* `contributorOf` and `reportsUserIdZero` live in `Revisions` and serve `ImageInfo` too; a malformed `sha1` reads as `None` silently; `toRecord` and `toRecordWithContent` repeat a 12-argument call; the purity check inspects only the first line of a multi-line brace import.
- *Task 15.* The `ListModule` failure on a non-array list key is asserted on `decodeBatch`, not through `wiki.pager`.
- *Whole branch.* `Info.toRecord` and `Revisions.toRecord` accept only the exact record row, not a wider selection; `limit(n)` of the params classes validates nothing while `urlwidth` throws eagerly; `SharedModelPuritySpec` checks import lines only; `TestFixtures.loadFixture` duplicates `Fixtures.load`; `model/CategoryMember.scala` is in Scala 2 style; a generator token given to a titles query is sent with stray keys.

## Open questions for the owner

- Should the historical documents that describe removed code be deleted or marked as historical? They are `docs/superpowers/specs/2026-03-31-revisions-design.md`, `docs/superpowers/specs/2026-04-18-imageinfo-props-design.md`, `docs/superpowers/plans/2026-03-31-revisions.md`, `docs/superpowers/plans/2026-03-31-deduplicate-revisions-module.md`, `docs/superpowers/plans/2026-03-31-optional-revision-content.md` and `reports/MediaWiki API client design.md`.
- All live specs were run one at a time during execution with the default User-Agent, not as one `MEDIAWIKI4S_INTEGRATION=1 sbt test` run with an operator contact. Task 17's step 2 asks for that run; should it be done before landing?
- The multi-value limit stays 50 until Project 3 reads `apihighlimits`. Is that still the intended order?
