package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.model.CategoryMember
import ua.org.wikimedia.mediawiki4s.query.{GeneratorModule, ListModule}
import upickle.default.reader

/** The parameters of `list=categorymembers`. https://www.mediawiki.org/wiki/API:Categorymembers
  */
final class CategoryMembersParams private (private val entries: Vector[(String, ParamValue)]):

  private def set(name: String, value: ParamValue): CategoryMembersParams =
    val at = entries.indexWhere(_._1 == name)
    new CategoryMembersParams(
      if at >= 0 then entries.updated(at, name -> value) else entries :+ (name -> value)
    )

  def limit(n: Int): CategoryMembersParams = set("cmlimit", Single(n.toString))
  def limitMax: CategoryMembersParams = set("cmlimit", Single("max"))
  def namespace(values: Int*): CategoryMembersParams =
    set("cmnamespace", Multi(values.map(_.toString)))
  def `type`(values: String*): CategoryMembersParams = set("cmtype", Multi(values))

  def toParams: Vector[(String, ParamValue)] = entries

object CategoryMembersParams:
  def apply(title: String): CategoryMembersParams =
    new CategoryMembersParams(Vector("cmtitle" -> Single(title)))

  def byPageId(pageId: Long): CategoryMembersParams =
    new CategoryMembersParams(Vector("cmpageid" -> Single(pageId.toString)))

/** Response tier: fixed (`model.CategoryMember`). One value is a `list=categorymembers` call for
  * `wiki.pager` and the page set of `wiki.query.generator`.
  */
object CategoryMembers:
  private val members = reader[CategoryMember]

  def apply(params: CategoryMembersParams): ListModule[CategoryMember] & GeneratorModule =
    ListModule.generator("categorymembers", params.toParams)(_.transform(members))

  def apply(title: String): ListModule[CategoryMember] & GeneratorModule =
    apply(CategoryMembersParams(title).limitMax)
