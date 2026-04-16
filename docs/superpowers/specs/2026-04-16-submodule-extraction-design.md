# Design: Extract cats and zio into separate sbt submodules

**Date:** 2026-04-16

## Goal

Split the single `root` sbt module into three submodules — `core`, `cats`, `zio` — so each only pulls in the dependencies it needs. Effect-specific streaming methods move out of the action module traits and into implicit class syntax enrichment in the respective submodules, following the same pattern used by sttp4 itself.

---

## sbt Module Structure

```
scalawiki-new/
├── build.sbt
├── core/     ← HttpClient[F], Wiki[F], Site, models, action modules (sync + F[_] pagination)
├── cats/     ← depends on core; fs2 streaming via implicit class syntax
└── zio/      ← depends on core; ZStream streaming via implicit class syntax
```

### Dependencies per module

| Module | Dependencies |
|--------|-------------|
| `core` | `sttp.client4:core`, `sttp.client4:upickle`, `scalatest` (test) |
| `cats` | `core`, `sttp.client4:cats`, `cats-effect`, `fs2-core`, `scalatest` (test) |
| `zio`  | `core`, `sttp.client4:zio`, `zio`, `zio-streams`, `scalatest` (test) |

### `build.sbt` outline

```scala
lazy val core = project.in(file("core"))
  .settings(
    libraryDependencies ++= Seq(
      "com.softwaremill.sttp.client4" %% "core"      % SttpVersion,
      "com.softwaremill.sttp.client4" %% "upickle"   % SttpVersion,
      "org.scalatest"                 %% "scalatest" % ScalaTestVersion % Test
    )
  )

lazy val cats = project.in(file("cats"))
  .dependsOn(core % "compile->compile;test->test")
  .settings(
    libraryDependencies ++= Seq(
      "com.softwaremill.sttp.client4" %% "cats"        % SttpVersion,
      "org.typelevel"                 %% "cats-effect" % CatsEffectVersion,
      "co.fs2"                        %% "fs2-core"    % Fs2Version,
      "org.scalatest"                 %% "scalatest"   % ScalaTestVersion % Test
    )
  )

lazy val zio = project.in(file("zio"))
  .dependsOn(core % "compile->compile;test->test")
  .settings(
    libraryDependencies ++= Seq(
      "com.softwaremill.sttp.client4" %% "zio"         % SttpVersion,
      "dev.zio"                       %% "zio"         % ZioVersion,
      "dev.zio"                       %% "zio-streams" % ZioStreamsVersion,
      "org.scalatest"                 %% "scalatest"   % ScalaTestVersion % Test
    )
  )

lazy val root = project.in(file("."))
  .aggregate(core, cats, zio)
```

---

## Source File Layout

### `core/`

```
core/src/main/scala/ua/org/wikimedia/scalawiki/
  HttpClient.scala
  Wiki.scala
  action/
    CategoryMembersModule.scala   ← sync + F[_] pagination only; remove Stream/ZStream methods
    RevisionsModule.scala         ← sync + F[_] pagination only; remove Stream/ZStream methods
    ParamInfoModule.scala         ← unchanged
  model/
    *.scala                       ← unchanged

core/src/test/scala/ua/org/wikimedia/scalawiki/
  TestFixtures.scala              ← stays here; shared by all submodule tests
  action/
    CategoryMembersSpec.scala     ← sync tests only
    RevisionsSpec.scala           ← sync tests only
    ParamInfoActionSpec.scala     ← unchanged
  model/
    *.scala                       ← unchanged
```

### `cats/`

```
cats/src/main/scala/ua/org/wikimedia/scalawiki/cats/
  syntax.scala                    ← WikiCatsSyntax implicit class

cats/src/test/scala/ua/org/wikimedia/scalawiki/
  CatsEffectTestHelpers.scala     ← moved from core test sources
  action/
    CategoryMembersSpec.scala     ← IO stream tests (extracted from current mixed spec)
    RevisionsSpec.scala           ← IO stream tests
```

### `zio/`

```
zio/src/main/scala/ua/org/wikimedia/scalawiki/zio/
  syntax.scala                    ← WikiZioSyntax implicit class

zio/src/test/scala/ua/org/wikimedia/scalawiki/
  ZioEffectTestHelpers.scala      ← moved from core test sources
  action/
    CategoryMembersZIOSpec.scala  ← moved from core
    RevisionsZIOSpec.scala        ← moved from core
```

---

## Syntax Classes

The design mirrors sttp4's own pattern: a `trait XxxSyntax` containing the implicit conversion, an `object syntax extends XxxSyntax` for importing, and an `AnyVal` wrapper class carrying the methods.

### `cats/syntax.scala`

```scala
package ua.org.wikimedia.scalawiki.cats

import cats.effect.Async
import fs2.Stream
import ua.org.wikimedia.scalawiki.Wiki
import ua.org.wikimedia.scalawiki.model.{CategoryMember, Page}

object syntax extends CatsSyntax

trait CatsSyntax {
  implicit final def wikiCatsSyntax[F[_]](wiki: Wiki[F]): WikiCatsSyntax[F] =
    new WikiCatsSyntax(wiki)
}

final class WikiCatsSyntax[F[_]](private val wiki: Wiki[F]) extends AnyVal {
  def categoryMembersStream(title: String, limit: Int = 500)(implicit
      F: Async[F]
  ): Stream[F, CategoryMember] = ???   // logic moved from CategoryMembersModule

  def revisionsStreamByTitle(titles: Seq[String], limit: Int = 10, fetchContent: Boolean = false)(implicit
      F: Async[F]
  ): Stream[F, Page] = ???             // logic moved from RevisionsModule

  def revisionsStreamById(ids: Seq[Long], limit: Int = 10, fetchContent: Boolean = false)(implicit
      F: Async[F]
  ): Stream[F, Page] = ???
}
```

### `zio/syntax.scala`

```scala
package ua.org.wikimedia.scalawiki.zio

import ua.org.wikimedia.scalawiki.Wiki
import ua.org.wikimedia.scalawiki.model.{CategoryMember, CategoryMembersResponse, Page, RevisionsResponse}
import zio.{ZIO, Task}
import zio.stream.ZStream

object syntax extends ZioSyntax

trait ZioSyntax {
  implicit final def wikiZioSyntax[F[_]](wiki: Wiki[F]): WikiZioSyntax[F] =
    new WikiZioSyntax(wiki)
}

final class WikiZioSyntax[F[_]](private val wiki: Wiki[F]) extends AnyVal {
  def categoryMembersStreamZIO(title: String, limit: Int = 500)(implicit
      ev: F[CategoryMembersResponse] <:< ZIO[Any, Throwable, CategoryMembersResponse]
  ): ZStream[Any, Throwable, CategoryMember] = ???   // logic moved from CategoryMembersModule

  def revisionsStreamByTitleZIO(titles: Seq[String], limit: Int = 10, fetchContent: Boolean = false)(implicit
      ev: F[RevisionsResponse] <:< ZIO[Any, Throwable, RevisionsResponse]
  ): ZStream[Any, Throwable, Page] = ???

  def revisionsStreamByIdZIO(ids: Seq[Long], limit: Int = 10, fetchContent: Boolean = false)(implicit
      ev: F[RevisionsResponse] <:< ZIO[Any, Throwable, RevisionsResponse]
  ): ZStream[Any, Throwable, Page] = ???
}
```

**User activation:**

```scala
import ua.org.wikimedia.scalawiki.cats.syntax._   // fs2 streaming methods on Wiki[F]
import ua.org.wikimedia.scalawiki.zio.syntax._    // ZStream methods on Wiki[F]
```

---

## What Changes in `core` Action Modules

- `CategoryMembersModule`: remove `categoryMembersStream` and `categoryMembersStreamZIO` methods and their imports (`cats.effect.Async`, `fs2`, `zio`, `zio.stream`).
- `RevisionsModule`: remove all four `*Stream*` methods and their imports.
- The private helper methods (`revisionsStream`, `revisionsStreamZIO`, `buildUrl`) that serve only the removed methods are deleted; `buildUrl` for pagination stays as it is also used by the sync methods.

The logic bodies of removed methods move verbatim into the syntax classes. `this.get(...)` and `this.backend` become `wiki.get(...)` and `wiki.backend`.

---

## Testing

- `core` tests cover sync (`Identity`) and generic `F[_]` pagination — no cats/zio imports.
- `cats` tests cover `categoryMembersStream`, `revisionsStreamByTitle/ById` with `Wiki[IO]`.
- `zio` tests cover `categoryMembersStreamZIO`, `revisionsStreamByTitle/IdZIO` with `Wiki[Task]`.
- `TestFixtures` stays in `core/src/test`. The `cats` and `zio` modules use `dependsOn(core % "compile->compile;test->test")` so their test classpaths include `core`'s test sources.
