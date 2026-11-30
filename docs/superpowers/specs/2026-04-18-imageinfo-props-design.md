# ImageInfo props design

`imageInfo` lets the caller declare which `iiprop` fields they want and returns a structurally
typed result. Three approaches were considered for the `Props` combinator type.

## Approach A: Props mirrors ImageInfo with direct type parameters

`Props[T1, T2, ..., T18]` and `ImageInfo[T1, T2, ..., T18]` share the same 18 type parameters, each
bounded by a union type (`String | None.type`, `SizeInfo | None.type`, and so on). Combining uses
Scala 3 match types:

```scala
type Merge[A, B] = A match
  case None.type => B
  case _         => A

// Props.url has type Props[None.type, ..., String /*url*/, ...]
val combined = Props.url ++ Props.size
// Props[None.type, ..., String, SizeInfo, ...]
```

The `imageInfo` signature mirrors the props type, so a call returns
`F[List[ImageInfo[T1, ..., T18]]]`. Each atomic prop is a val in the `Props` companion. Verbose but
transparent and predictable.

## Approach B: Phantom tag set on a single type parameter

`Props[S <: Tuple]` carries a type-level set of selected prop tags (for example
`Props[(UrlTag, SizeTag)]`). `ImageInfo` has all fields as `String | None.type` at runtime, but
field access is gated by an implicit evidence `S Contains UrlTag`. The outside type signatures are
cleaner, but it needs more type-level plumbing (type-level set operations, a `Contains`
typeclass), and field access looks like `info.url[S]` rather than `info.url`.

## Approach C: Named tuple as the type parameter (chosen)

Use Scala 3 named tuples, so `Props` holds `(url: String, size: SizeInfo)` as its type and the
result is a named tuple. Field access stays `info.url`, and the 18 explicit type parameters go
away. Named tuples are relatively new, and the `++` combinator needs some runtime plumbing.

### How Approach C works

The design uses three Scala 3 features together: named tuples, upickle custom readers, and runtime
tuple construction via `Tuple.fromArray`. The caller declares exactly which API fields they want
and gets back a structurally typed result with no wrapper class.

#### 1. Named tuples

A named tuple is a tuple whose elements have labels at the type level:

```scala
type MyFields = (timestamp: String, urlInfo: UrlInfo)
```

This is a regular `Tuple2` at runtime, just `(String, UrlInfo)`. The compiler tracks the labels and
lets you write `t.timestamp` or `t.urlInfo` instead of `t._1` or `t._2`, with no runtime overhead.

The supertype of all named tuples is `AnyNamedTuple` from `scala.NamedTuple`. Importing
`scala.NamedTuple.*` brings `Concat` into scope, the type-level concatenation:

```scala
Concat[(timestamp: String), (urlInfo: UrlInfo)]
// = (timestamp: String, urlInfo: UrlInfo)
```

References:

- <https://docs.scala-lang.org/scala3/reference/other-new-features/named-tuples.html>
- <https://docs.scala-lang.org/sips/named-tuples.html>

#### 2. `Props[Fields]` tracks the return type at compile time

`Props[Fields <: AnyNamedTuple]` carries two things:

| Field                                  | Purpose                                                 |
|----------------------------------------|---------------------------------------------------------|
| `iipropParts: Set[String]`             | The `iiprop=...` query parameter values                 |
| `builders: Vector[ujson.Value => Any]` | One function per field, each extracting its JSON value  |

Each atomic prop is a singleton:

```scala
val timestamp: Props[(timestamp: String)] =
  Props(Set("timestamp"), Vector(v => v.obj.get("timestamp").map(_.str).getOrElse("")))

val url: Props[(urlInfo: UrlInfo)] =
  Props(Set("url"), Vector(v => UrlInfo.fromValue(v)))
```

The `++` operator merges two `Props` values and the type parameter is merged via `Concat`.
Combining props with an overlapping `iiprop` part is rejected with an `IllegalArgumentException`:

```scala
def ++[F2 <: AnyNamedTuple](other: Props[F2]): Props[Concat[Fields, F2]] =
  val dup = iipropParts.intersect(other.iipropParts)
  require(dup.isEmpty, s"Duplicate iiprop parts: ${dup.toList.sorted.mkString(", ")}")
  Props(iipropParts ++ other.iipropParts, builders ++ other.builders)
```

After `Props.timestamp ++ Props.url`, the type is `Props[(timestamp: String, urlInfo: UrlInfo)]`
and the builder vector has two entries. The compiler has inferred the exact return type from what
the caller asked for.

#### 3. Runtime tuple construction via `Tuple.fromArray`

At parse time, `Props.build` runs all the builder functions over the JSON object and assembles the
named tuple:

```scala
def build(v: ujson.Value): Fields =
  Tuple
    .fromArray(builders.iterator.map(_(v)).toArray.asInstanceOf[Array[Object]])
    .asInstanceOf[Fields]
```

The type is erased at runtime, so two casts are needed:

1. `Array[Object]` is required by the signature of `Tuple.fromArray`.
2. `.asInstanceOf[Fields]` tells the compiler the tuple really is the declared named tuple. This is
   safe because the builder vector is assembled in sync with the type parameter by the `Props`
   combinators.

Reference: <https://scala-lang.org/api/3.x/scala/Tuple$.html#fromArray-18c>

#### 4. upickle `Reader` and `.map`

upickle's `Reader[T]` is a typeclass that parses a JSON value into `T`. The module uses:

```scala
reader[ujson.Value]  // Reader that returns the raw JSON node unchanged
r.map(f)             // derives a new Reader that applies f after parsing
```

The reader for a whole response is built inline in `ImageInfoModule` from the props, and maps the
raw JSON to a batch of pages with `props.build` applied to each `imageinfo` node:

```scala
given Reader[ImageInfoBatch[I]] = reader[ujson.Value].map(v => parseBatch(v, props))

private def parseBatch[I <: AnyNamedTuple](v: ujson.Value, props: Props[I]): ImageInfoBatch[I] =
  val pages = v.obj
    .get("query")
    .flatMap(_.obj.get("pages"))
    .map(_.arr.toList)
    .getOrElse(Nil)
    .map { page =>
      (
        title = page("title").str,
        missing = page.obj.get("missing").exists(_.bool),
        infos = page.obj.get("imageinfo").map(_.arr.toList.map(props.build)).getOrElse(Nil)
      )
    }
  val iicontinue = v.obj.get("continue").flatMap(_.obj.get("iicontinue")).map(_.str)
  (pages = pages, iicontinue = iicontinue)
```

Reference: <https://com-lihaoyi.github.io/upickle/#CustomReadersandWriters>

#### 5. The module signature

```scala
type ImageInfoPage[I] = (title: String, missing: Boolean, infos: List[I])

def imageInfo[I <: AnyNamedTuple](
    titles: Seq[String],
    props: Props[I],
    limit: Int = 1
): F[List[ImageInfoPage[I]]]
```

The result has one entry per requested file, in first-seen order. `infos` holds up to `limit`
versions of the file, latest first (the default `1` returns only the latest version), and a
missing file has `missing = true` and no infos (a file from a shared repository such as Commons is
not missing). The method follows `iicontinue`, merging pages by
title through the `PagesByTitle` helper shared with `RevisionsModule`.

### Summary of the data flow

```text
Props.url ++ Props.timestamp
  |- type parameter: Props[(urlInfo: UrlInfo, timestamp: String)]
  `- builders:       [UrlInfo.fromValue(_), v => v.obj.get("timestamp").map(_.str).getOrElse("")]
        |
        v
imageInfo(titles, props)
  HTTP response JSON
  -> parseBatch: per page, each imageinfo node through props.build
  -> follow iicontinue, merge pages by title
  -> List[(title: String, missing: Boolean,
           infos: List[(urlInfo: UrlInfo, timestamp: String)])]
        |
        v
val page = pages.head
val info = page.infos.head
info.urlInfo    // UrlInfo, compile-time label lookup
info.timestamp  // String
```
