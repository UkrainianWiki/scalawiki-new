package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.model.PageLink
import ua.org.wikimedia.mediawiki4s.query.{GeneratorModule, PropModule}

import BindingSupport.FixedRows

/** The parameters of `prop=templates`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Templates
  */
export generated.TemplatesParams

/** Response tier: fixed ([[PageLink]]): the templates a page transcludes. `limit` defaults to
  * `max`.
  */
object Templates:

  def apply(
      params: TemplatesParams = TemplatesParams().limitMax()
  ): PropModule["templates", Vector[PageLink]] =
    FixedRows("templates", "templates", TemplatesParams.meta, () => params.toParams)

  /** The templates the queried pages transclude, as a generator of a query. */
  def generator(params: TemplatesParams = TemplatesParams().limitMax()): GeneratorModule =
    new GeneratorModule:
      def generatorParams: Vector[(String, ParamValue)] = params.toGeneratorParams
