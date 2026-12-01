package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.model
import ua.org.wikimedia.mediawiki4s.query.PropModule

/** The parameters of `prop=categoryinfo`: none but its continuation, which the engine follows. */
final class CategoryInfoParams private ():
  def toParams: Vector[(String, ParamValue)] = Vector.empty

object CategoryInfoParams:
  def apply(): CategoryInfoParams = new CategoryInfoParams

/** Response tier: fixed ([[model.CategoryInfo]]). `None` for a page that is not a category with
  * members. https://www.mediawiki.org/wiki/API:Categoryinfo
  */
object CategoryInfo:

  def apply(): PropModule["categoryinfo", Option[model.CategoryInfo]] = apply(CategoryInfoParams())

  def apply(params: CategoryInfoParams): PropModule["categoryinfo", Option[model.CategoryInfo]] =
    Prop(params)

  private final class Prop(options: CategoryInfoParams)
      extends PropModule["categoryinfo", Option[model.CategoryInfo]]:
    def name: "categoryinfo" = "categoryinfo"

    def params: Vector[(String, ParamValue)] = options.toParams

    def decode(page: ujson.Obj): Option[model.CategoryInfo] =
      page.value.get("categoryinfo") match
        case None | Some(ujson.Null) => None
        case Some(value)             => Some(upickle.default.read[model.CategoryInfo](value))

    def merge(
        earlier: Option[model.CategoryInfo],
        later: Option[model.CategoryInfo]
    ): Option[model.CategoryInfo] = earlier.orElse(later)
