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

    def decode(page: ujson.Obj): Vector[PageLink] =
      page.value.get("links") match
        case None | Some(ujson.Null) => Vector.empty
        case Some(items)             => upickle.default.read[Vector[PageLink]](items)

    def merge(earlier: Vector[PageLink], later: Vector[PageLink]): Vector[PageLink] =
      earlier ++ later
