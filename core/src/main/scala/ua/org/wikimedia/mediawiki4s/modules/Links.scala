package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.model.PageLink
import ua.org.wikimedia.mediawiki4s.query.{GeneratorModule, PropModule}

/** The parameters of `prop=links`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Links
  */
export generated.LinksParams

/** Response tier: fixed ([[PageLink]]): the pages a page links to. `limit` defaults to `max`. */
object Links:

  def apply(params: LinksParams = LinksParams().limitMax()): PropModule["links", Vector[PageLink]] =
    Prop(params)

  /** The pages linked to by the queried pages, as a generator of a query. */
  def generator(params: LinksParams = LinksParams().limitMax()): GeneratorModule =
    new GeneratorModule:
      def generatorParams: Vector[(String, ParamValue)] = params.toGeneratorParams

  private final class Prop(options: LinksParams) extends PropModule["links", Vector[PageLink]]:
    def name: "links" = "links"

    def params: Vector[(String, ParamValue)] = options.toParams

    def decode(page: ujson.Obj): Vector[PageLink] = PageLinkRows.decode(page, "links")

    def merge(earlier: Vector[PageLink], later: Vector[PageLink]): Vector[PageLink] =
      earlier ++ later

/** Reads the rows of a link-style prop from a page object: none for an absent or `null` key, a
  * failure naming the key for a value that is not an array of rows.
  */
private[modules] object PageLinkRows:
  def decode(page: ujson.Obj, key: String): Vector[PageLink] =
    page.value.get(key) match
      case None | Some(ujson.Null) => Vector.empty
      case Some(items: ujson.Arr)  =>
        try upickle.default.read[Vector[PageLink]](items)
        catch case e: upickle.core.AbortException => throw IllegalArgumentException(s"$key: $e", e)
      case Some(other) =>
        throw IllegalArgumentException(s"$key is not an array: ${other.toString.take(200)}")
