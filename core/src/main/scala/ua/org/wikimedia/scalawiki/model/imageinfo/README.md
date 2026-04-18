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

  ---
How Approach C Works

The design uses three Scala 3 features together — named tuples, upickle custom readers, and runtime tuple construction via Tuple.fromArray — to let the caller declare exactly which API fields they want and get
back a structurally typed result with no wrapper class.
                           
---                       
1. Named Tuples (Scala 3.3+)

A named tuple is a tuple whose elements have labels at the type level:

type MyFields = (timestamp: String, urlInfo: UrlInfo)

This is a regular Tuple2 at runtime — just (String, UrlInfo) — but the compiler tracks the labels and lets you write t.timestamp or t.urlInfo instead of t._1 or t._2. There is zero runtime overhead over a plain
tuple.

The supertype of all named tuples is AnyNamedTuple from scala.NamedTuple. Importing scala.NamedTuple.* brings Concat into scope, which is the type-level concatenation operation:

Concat[(timestamp: String), (urlInfo: UrlInfo)]
// = (timestamp: String, urlInfo: UrlInfo)

References:
- https://docs.scala-lang.org/scala3/reference/other-new-features/named-tuples.html
- https://docs.scala-lang.org/sips/named-tuples.html

  ---                                                                                                                                                                                                                  
2. Props[Fields] — Tracking the Return Type at Compile Time

Props[Fields <: AnyNamedTuple] carries two things:

┌──────────────────────────────────────┬─────────────────────────────────────────────────────────────────┐                                                                                                           
│                Field                 │                             Purpose                             │                                                                                                           
├──────────────────────────────────────┼─────────────────────────────────────────────────────────────────┤
│ iipropParts: Set[String]             │ The iiprop=... query parameter values                           │                                                                                                           
├──────────────────────────────────────┼─────────────────────────────────────────────────────────────────┤
│ builders: Vector[ujson.Value => Any] │ One function per field, each extracting its value from the JSON │                                                                                                           
└──────────────────────────────────────┴─────────────────────────────────────────────────────────────────┘

Each atomic prop is a singleton:

val timestamp: Props[(timestamp: String)] =                                      
Props(Set("timestamp"), Vector(v => v.obj("timestamp").str))

val urlInfo: Props[(urlInfo: UrlInfo)] =
Props(Set("url"), Vector(v => UrlInfo.fromValue(v)))

The ++ operator merges two Props values, and the type parameter is merged via Concat:

def ++[F2 <: AnyNamedTuple](other: Props[F2]): Props[Concat[Fields, F2]] =                                                                                                                                           
Props(iipropParts ++ other.iipropParts, builders ++ other.builders)

After Props.timestamp ++ Props.url, the type is Props[(timestamp: String, urlInfo: UrlInfo)] and the builder vector has two entries. The compiler has inferred the exact return type from what the caller asked for.
                                                                                                                                                                                                                       
---                                                                                                                                                                                                                  
3. Runtime Tuple Construction via Tuple.fromArray

At parse time, Props.build runs all the builder functions over the JSON object and assembles the named tuple:

def build(v: ujson.Value): Fields =                                                                                                                                                                                  
Tuple.fromArray(                                                                                                                                                                                                   
builders.iterator.map(_(v)).toArray.asInstanceOf[Array[Object]]
).asInstanceOf[Fields]

Tuple.fromArray is a Scala 3 stdlib method that constructs any tuple from an Array[Object]. Because the type is erased at runtime, the two asInstanceOf casts are needed:

1. Array[Object] — required by Tuple.fromArray's signature; Any is a Scala type that erases to Object on the JVM but is a distinct type in the compiler.
2. .asInstanceOf[Fields] — tells the compiler "trust me, this Tuple is actually (timestamp: String, urlInfo: UrlInfo)"; safe because the builder vector was assembled in sync with the type parameter by the Props
   combinators.

Reference: https://scala-lang.org/api/3.x/scala/Tuple$.html#fromArray-18c
                                                                                   
---                                                                                                                                                                                                                  
4. upickle Reader and .transform

upickle's Reader[T] is a typeclass that knows how to parse a JSON value into T. The library exposes:

reader[ujson.Value]  // Reader that returns the raw JSON node unchanged          
r.map(f)             // derives a new Reader that applies f after parsing                                                                                                                                            
v.transform(r)       // re-parses an already-parsed ujson.Value through reader r

ImageInfo.reader creates a Reader[Fields] for whatever named tuple the Props describes:

object ImageInfo:                                                                
def reader[Fields <: AnyNamedTuple](props: Props[Fields]): Reader[Fields] =
upickle.default.reader[ujson.Value].map(v => props.build(v))

In the module:

val iiReader = ImageInfo.reader(props)   // Reader[(timestamp: String, urlInfo: UrlInfo)]

given Reader[List[ImageInfo]] = reader[ujson.Value].map { v =>                                                                                                                                                       
extractImageInfos(v).map(_.transform(iiReader))                                                                                                                                                                    
}

extractImageInfos pulls the list of per-file imageinfo JSON nodes from the API response. Each node is re-parsed with iiReader, producing a value of the exact named tuple type. upickle's get[T: Reader] then does
the HTTP call and deserializes the body using this given.

Reference: https://com-lihaoyi.github.io/upickle/#CustomReadersandWriters
                                                                                   
---                                                                                                                                                                                                                  
5. The ImageInfo Type Parameter in the Module

def imageInfo[ImageInfo <: AnyNamedTuple](                                                                                                                                                                           
titles: Seq[String],
props: Props[ImageInfo],                                                                                                                                                                                         
limit: Int = 50                                                              
): F[List[ImageInfo]] =                                                                                                                                                                                              
val iiReader = ImageInfo.reader(props)

The type parameter is deliberately named ImageInfo to make the return type read naturally: F[List[ImageInfo]]. In Scala, type parameters live in the type namespace and objects live in the term namespace, so       
ImageInfo.reader(props) on the next line still resolves to the companion object — there is no shadowing conflict. This is a naming convention choice, not a technical requirement.
                                
---                     
Summary of the Data Flow

Props.url ++ Props.timestamp                                                                                                                                                                                         
│                                                                            
├── type param:  Props[(urlInfo: UrlInfo, timestamp: String)]
└── builders:    [UrlInfo.fromValue(_), v => v.obj("timestamp").str]
│                                                                                                                                                                                                         
▼              
ImageInfo.reader(props)                                                                                                                                                                                          
= Reader[(urlInfo: UrlInfo, timestamp: String)]                              
│               
▼                  
HTTP response JSON     
→ extractImageInfos → List[ujson.Value]                                                                                                                                                                          
→ each .transform(iiReader)
→ List[(urlInfo: UrlInfo, timestamp: String)]                                                                                                                                                                    
│                                                                                                                                                                                                         
▼                                                                                                                                                                                                         
val info = infos.head                                                                                                                                                                                            
info.urlInfo   // UrlInfo   — compile-time label lookup                      
info.timestamp // String                                                                                                                                                                                         
                             