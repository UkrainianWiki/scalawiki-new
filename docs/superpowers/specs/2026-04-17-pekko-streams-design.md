# Pekko Streams submodule design

**Date:** 2026-04-17

## Overview

Add Apache Pekko Streams support to scalawiki-new as a new `pekko` submodule, mirroring the existing `cats` (fs2) and `zio` (ZIO Streams) submodules. The same lazy, paginated streaming approach is used across all three modules. ZIO method names are updated to drop the `ZIO` suffix for consistency.

## Module structure

```
pekko/
  src/main/scala/ua/org/wikimedia/scalawiki/pekko/syntax.scala
  src/test/scala/ua/org/wikimedia/scalawiki/PekkoTestHelpers.scala
  src/test/scala/ua/org/wikimedia/scalawiki/action/CategoryMembersPekkoSpec.scala
  src/test/scala/ua/org/wikimedia/scalawiki/action/RevisionsPekkoSpec.scala
```

## Dependencies

Added to `build.sbt`:

```scala
val PekkoVersion = "1.1.3"

lazy val pekko = project
  .in(file("pekko"))
  .dependsOn(core % "compile->compile;test->test")
  .settings(
    name := "scalawiki-pekko",
    libraryDependencies ++= Seq(
      "com.softwaremill.sttp.client4" %% "pekko-http-backend" % SttpVersion,
      "org.apache.pekko"              %% "pekko-stream"        % PekkoVersion,
      "org.scalatest"                 %% "scalatest"           % ScalaTestVersion % Test
    )
  )
```

`pekko` is added to the `root` aggregate.

## `syntax.scala`

`WikiPekkoSyntax` is an implicit class on `Wiki[F]`. It uses `<:<` to constrain `F` to `Future`, matching the ZIO module's pattern with `<:<` to `ZIO`.

```scala
package ua.org.wikimedia.scalawiki.pekko

import org.apache.pekko.NotUsed
import org.apache.pekko.stream.scaladsl.Source
import scala.concurrent.{ExecutionContext, Future}
import ua.org.wikimedia.scalawiki.Wiki
import ua.org.wikimedia.scalawiki.model._

object syntax extends PekkoSyntax

trait PekkoSyntax {
  implicit final def wikiPekkoSyntax[F[_]](wiki: Wiki[F]): WikiPekkoSyntax[F] =
    new WikiPekkoSyntax(wiki)
}

final class WikiPekkoSyntax[F[_]](private val wiki: Wiki[F]) {

  def categoryMembersStream(title: String, limit: Int = 500)(implicit
      ev: F[CategoryMembersResponse] <:< Future[CategoryMembersResponse],
      ec: ExecutionContext
  ): Source[CategoryMember, NotUsed] =
    Source.unfoldAsync(Option(wiki.buildUrl(title, limit))) {
      case None => Future.successful(None)
      case Some(url) =>
        ev(wiki.get[CategoryMembersResponse](url)).map { response =>
          val nextUrl = response.continue.map(t => wiki.buildUrl(title, limit, Some(t)))
          Some((nextUrl, response.members))
        }
    }.mapConcat(identity)

  def revisionsStreamByTitle(titles: Seq[String], limit: Int = 10, fetchContent: Boolean = false)(
      implicit ev: F[RevisionsResponse] <:< Future[RevisionsResponse],
      ec: ExecutionContext
  ): Source[Page, NotUsed] =
    revisionsStream(token => wiki.buildUrl(titles, None, limit, token, fetchContent))

  def revisionsStreamById(ids: Seq[Long], limit: Int = 10, fetchContent: Boolean = false)(
      implicit ev: F[RevisionsResponse] <:< Future[RevisionsResponse],
      ec: ExecutionContext
  ): Source[Page, NotUsed] =
    revisionsStream(token => wiki.buildUrl(Nil, Some(ids), limit, token, fetchContent))

  private def revisionsStream(url: Option[String] => sttp.model.Uri)(implicit
      ev: F[RevisionsResponse] <:< Future[RevisionsResponse],
      ec: ExecutionContext
  ): Source[Page, NotUsed] =
    Source.unfoldAsync(Option(None): Option[Option[String]]) {
      case None => Future.successful(None)
      case Some(token) =>
        ev(wiki.get[RevisionsResponse](url(token))).map { response =>
          val nextToken = response.continue.map(Some(_))
          Some((nextToken, response.pages))
        }
    }.mapConcat(identity)
}
```

Laziness is preserved: `Source.unfoldAsync` only fires the next `Future` when the stream consumer pulls past the current page's elements.

## Test helpers

```scala
trait PekkoTestHelpers {
  implicit val system: ActorSystem = ActorSystem("scalawiki-test")
  implicit val ec: ExecutionContext = system.dispatcher

  protected def pekkoStub: BackendStub[Future] =
    BackendStub[Future](new FutureMonad)

  protected def runSource[A](source: Source[A, NotUsed]): List[A] =
    Await.result(source.runWith(Sink.seq), 5.seconds).toList
}
```

## Test specs

Two specs — `CategoryMembersPekkoSpec` and `RevisionsPekkoSpec` — mirror the ZIO specs exactly: same fixture JSON reused from core, same stub setup, same assertions (size, ordering, laziness via single-page stub).

## ZIO method renames

All three ZIO stream methods drop the `ZIO` suffix:

| Old name | New name |
|---|---|
| `categoryMembersStreamZIO` | `categoryMembersStream` |
| `revisionsStreamByTitleZIO` | `revisionsStreamByTitle` |
| `revisionsStreamByIdZIO` | `revisionsStreamById` |

The ZIO test files are updated to use the new names.

## Error handling

No special error handling is added beyond what the underlying `Future` already propagates. A failed HTTP call surfaces as a failed `Future`, which causes the `Source` to fail — consistent with how fs2 and ZIO streams behave.
