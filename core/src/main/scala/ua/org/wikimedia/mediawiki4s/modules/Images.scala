package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.model.PageLink
import ua.org.wikimedia.mediawiki4s.query.{GeneratorModule, PropModule}

import BindingSupport.{FixedRows, hasLimit, sized}

/** The parameters of `prop=images`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Images
  */
export generated.ImagesParams

/** Response tier: fixed ([[PageLink]]).
  *
  * The files a page uses. `limit` defaults to `max`.
  */
object Images:

  def apply(
      params: ImagesParams = ImagesParams()
  ): PropModule["images", Vector[PageLink]] =
    FixedRows(
      "images",
      "images",
      ImagesParams.meta,
      () => sized(ImagesParams.meta, params.toParams)
    )

  /** The files the queried pages use, as a generator of a query. */
  def generator(params: ImagesParams = ImagesParams()): GeneratorModule =
    new GeneratorModule:
      def generatorParams: Vector[(String, ParamValue)] =
        (if hasLimit(ImagesParams.meta, params.toParams) then params
         else params.limitMax()).toGeneratorParams
