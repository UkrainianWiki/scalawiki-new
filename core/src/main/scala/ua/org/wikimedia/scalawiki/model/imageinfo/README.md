Here are three approaches for the Props combinator type:

  ---
Approach A: Props mirrors ImageInfo — direct type parameters (recommended)

Props[T1, T2, ..., T18] and ImageInfo[T1, T2, ..., T18] share the same 18 type params, each bounded by a union type (String | None.type, SizeInfo | None.type, etc.). Combining uses Scala 3 match types:

type Merge[A, B] = A match
case None.type => B
case _         => A

// Props.url has type Props[None.type, ..., String /*url*/, ...]
val combined = Props.url ++ Props.size
// Props[None.type, ..., String, SizeInfo, ...]

The imageInfo method signature mirrors the props type, so fetch() / direct call returns F[List[ImageInfo[T1, ..., T18]]]. Each atomic prop is a val in the Props companion. Closely follows OptionalModel, verbose
but transparent and predictable.

  ---
Approach B: Phantom tag set on a single type parameter

Props[S <: Tuple] carries a type-level set of selected prop tags (e.g., Props[(UrlTag, SizeTag)]). ImageInfo has all fields as String | None.type at runtime, but field access is gated by an implicit evidence S
Contains UrlTag. Cleaner type signatures on the outside (Props[(UrlTag, SizeTag)]) but requires more type-level plumbing (type-level set operations, Contains typeclass), and field access looks like info.url[S]
rather than info.url.

  ---
Approach C: Named tuple as the type parameter

Use Scala 3.5+ named tuples so Props holds (url: String, size: SizeInfo) as its type, and ImageInfo is backed by a named tuple. Field access stays info.url. Cuts the boilerplate of 18 explicit type params.
However, named tuples are still relatively new and the ++ combinator requires more reflection-style plumbing.
