package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.model.PageLink
import ua.org.wikimedia.mediawiki4s.query.{GeneratorModule, PropModule}

/** The parameters of `prop=images`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Images
  */
export generated.ImagesParams

/** Response tier: fixed ([[PageLink]]): the files a page uses. `limit` defaults to `max`. */
object Images:

  def apply(
      params: ImagesParams = ImagesParams().limitMax()
  ): PropModule["images", Vector[PageLink]] =
    Prop(params)

  /** The files the queried pages use, as a generator of a query. */
  def generator(params: ImagesParams = ImagesParams().limitMax()): GeneratorModule =
    new GeneratorModule:
      def generatorParams: Vector[(String, ParamValue)] = params.toGeneratorParams

  private final class Prop(options: ImagesParams) extends PropModule["images", Vector[PageLink]]:
    def name: "images" = "images"

    def params: Vector[(String, ParamValue)] = options.toParams

    def decode(page: ujson.Obj): Vector[PageLink] =
      page.value.get("images") match
        case None | Some(ujson.Null) => Vector.empty
        case Some(items)             => upickle.default.read[Vector[PageLink]](items)

    def merge(earlier: Vector[PageLink], later: Vector[PageLink]): Vector[PageLink] =
      earlier ++ later
