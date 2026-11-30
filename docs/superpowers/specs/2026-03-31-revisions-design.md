# Design Spec: MediaWiki Revisions Support

Support for fetching page revisions using the MediaWiki `prop=revisions` API.

## Goals

- Fetch revisions for multiple titles or page IDs in a single request.
- Support both simple (sequential) and streaming (lazy) execution.
- Include standard revision properties: ID, parent ID, user, timestamp, comment, and content.
- Handle API continuation automatically.

## Data Models (`ua.org.wikimedia.scalawiki.model`)

### `Revision`
Represents a single revision of a page.

```scala
case class Revision(
  revid: Long,
  parentid: Option[Long] = None,
  user: String = "",
  userid: Long = 0,
  timestamp: String = "",
  comment: String = "",
  content: Option[String] = None
)

object Revision {
  implicit val rw: RW[Revision] = macroRW
}
```

### `Page`
Represents a wiki page containing its revisions.

```scala
case class Page(
  pageid: Long,
  ns: Int,
  title: String,
  revisions: List[Revision] = Nil
)

object Page {
  implicit val rw: RW[Page] = macroRW
}
```

### `RevisionsResponse` (Internal)
Used for deserializing the API response.

```scala
case class RevisionsResponse(pages: List[Page], continue: Option[String])

object RevisionsResponse {
  implicit val rw: Reader[RevisionsResponse] = ... // custom reader for nesting logic
}
```

## Revisions Module (`ua.org.wikimedia.scalawiki.action.RevisionsModule`)

### Core API

```scala
trait RevisionsModule[F[_]] extends Site with HttpClient[F] {
  def revisionsByTitle(titles: Seq[String], limit: Int = 10): F[List[Page]]
  def revisionsById(ids: Seq[Long], limit: Int = 10): F[List[Page]]

  def revisionsStreamByTitle(titles: Seq[String], limit: Int = 10)(implicit F: Async[F]): Stream[F, Page]
  def revisionsStreamById(ids: Seq[Long], limit: Int = 10)(implicit F: Async[F]): Stream[F, Page]
}
```

### Implementation Details

1.  **URL Parameters**:
    - `action=query`
    - `prop=revisions`
    - `titles` or `pageids` (piped separated)
    - `rvprop=ids|timestamp|user|userid|comment|content`
    - `rvlimit=limit`
    - `format=json`, `formatversion=2`
2.  **Continuation**: Uses `rvcontinue` from the `continue` object in the response.
3.  **Merging**: For `F[List[Page]]`, revisions from different API pages for the same `pageid` are merged into a single `Page` object in the final list.
4.  **Streaming**: `Stream[F, Page]` uses `fs2.Stream.unfoldChunkEval`. Each chunk emitted corresponds to one API response, maintaining the `Page -> List[Revision]` hierarchy.

## Testing Strategy

- **Unit Tests**: Mock `HttpClient` to return JSON fixtures for single and multiple pages, including cases with and without continuation.
- **Integration Tests**: Perform live API calls against `test.wikipedia.org` to verify end-to-end functionality.
- **Verification**: Ensure `content` is correctly fetched and `rvcontinue` works as expected.
