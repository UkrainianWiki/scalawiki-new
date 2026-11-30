# ParamInfo Tests Design

**Date:** 2026-03-31
**Scope:** Unit and integration tests for `wiki.paramInfo` covering `Modules.Main`, `Modules.ParamInfo`, `Modules.Query`, and `Modules.CategoryMembers`.

---

## Production Change: Backend Injection

`Wiki` gains an optional `backend` constructor parameter so tests can inject a stub:

```scala
case class Wiki(host: String, override val backend: SyncBackend = DefaultSyncBackend())
  extends HttpClientDefault(backend) with Site with ParamInfoModule
```

`HttpClientDefault` drops `abstract` since `Wiki` passes the backend up explicitly. Existing call sites (`Wiki("test.wikipedia.org")`) are unaffected.

---

## Unit Tests (`ParamInfoSpec`)

**File:** `src/test/scala/ua/org/wikimedia/scalawiki/action/ParamInfoSpec.scala`
Replaces the current empty stub.

**Fixtures** (already present): `src/test/resources/paraminfo/{main,paraminfo,query,categorymembers}.json`

### Per-test structure

For each of the four modules:

1. Load the fixture file as a `String` from `getClass.getResourceAsStream`.
2. Build a `SyncBackendStub` that matches requests whose URI contains `modules=<fullName>` and responds with `thenRespondAdjust(json)`.
3. Construct `Wiki("test.wikipedia.org", stub)`.
4. Call `wiki.paramInfo(module)`.
5. Assert:
   - `result.helpformat == "none"`
   - `result.modules` has exactly one entry
   - `moduleInfo.name == "<expected>"`
   - `moduleInfo.parameters` is non-empty
   - A known parameter is present by name (see table below)

| Module            | `fullName`                  | Spot-checked parameter |
|-------------------|-----------------------------|------------------------|
| `Modules.Main`    | `main`                      | `"action"`             |
| `Modules.ParamInfo` | `paraminfo`               | `"modules"`            |
| `Modules.Query`   | `query`                     | `"list"`               |
| `Modules.CategoryMembers` | `query+categorymembers` | `"title"`        |

**CategoryMembers extra assertion:** verify the request URI sent to the stub contained `modules=query%2Bcategorymembers` (confirms `SubModule.fullName` encodes `+` as `%2B` so the API receives the correct value).

---

## Integration Tests (`ParamInfoIntegrationSpec`)

**File:** `src/test/scala/ua/org/wikimedia/scalawiki/action/ParamInfoIntegrationSpec.scala`

Tagged with `org.scalatest.tags.Slow` so they can be excluded:

```
sbt "testOnly * -- -l org.scalatest.tags.Slow"
```

Uses a real `Wiki("test.wikipedia.org")` (no stub). Four tests, one per module.

### Assertions (structural only — no hardcoded parameter lists)

- `result.modules` is non-empty
- `moduleInfo.name == "<expected>"`
- `moduleInfo.parameters` is non-empty
- `moduleInfo.source == "MediaWiki"`

---

## Notes

- If deserialization of the fixtures fails (e.g. a model field type mismatch), fix the model at that point rather than pre-emptively.
- Integration tests require network access to `test.wikipedia.org`; they are excluded from normal CI by the `Slow` tag.
