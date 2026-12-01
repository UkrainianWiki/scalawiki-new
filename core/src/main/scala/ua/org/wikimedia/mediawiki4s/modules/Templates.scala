package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.model.PageLink
import ua.org.wikimedia.mediawiki4s.query.{GeneratorModule, PropModule}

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
    Prop(params)

  /** The templates the queried pages transclude, as a generator of a query. */
  def generator(params: TemplatesParams = TemplatesParams().limitMax()): GeneratorModule =
    new GeneratorModule:
      def generatorParams: Vector[(String, ParamValue)] = params.toGeneratorParams

  private final class Prop(options: TemplatesParams)
      extends PropModule["templates", Vector[PageLink]]:
    def name: "templates" = "templates"

    def params: Vector[(String, ParamValue)] = options.toParams

    def decode(page: ujson.Obj): Vector[PageLink] =
      page.value.get("templates") match
        case None | Some(ujson.Null) => Vector.empty
        case Some(items)             => upickle.default.read[Vector[PageLink]](items)

    def merge(earlier: Vector[PageLink], later: Vector[PageLink]): Vector[PageLink] =
      earlier ++ later
