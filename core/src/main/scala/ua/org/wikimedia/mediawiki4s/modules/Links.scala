package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.model.PageLink
import ua.org.wikimedia.mediawiki4s.query.{GeneratorModule, PropModule}

import BindingSupport.{FixedRows, hasLimit, sized}

/** The parameters of `prop=links`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Links
  */
export generated.LinksParams

/** Response tier: fixed ([[PageLink]]).
  *
  * The pages a page links to. `limit` defaults to `max`.
  */
object Links:

  def apply(params: LinksParams = LinksParams()): PropModule["links", Vector[PageLink]] =
    FixedRows("links", "links", LinksParams.meta, () => sized(LinksParams.meta, params.toParams))

  /** The pages linked to by the queried pages, as a generator of a query. */
  def generator(params: LinksParams = LinksParams()): GeneratorModule =
    new GeneratorModule:
      def generatorParams: Vector[(String, ParamValue)] =
        (if hasLimit(LinksParams.meta, params.toParams) then params
         else params.limitMax()).toGeneratorParams
