package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.model.CategoryMember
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

/** Response tier: fixed (`model.CategoryMember`). */
object CategoryMembers:
  private val members = reader[List[CategoryMember]]

  def apply(params: CategoryMembersParams): PagedCall[CategoryMember] =
    PagedCall(ApiRequest("query", ("list" -> Single("categorymembers")) +: params.toParams)) {
      response =>
        // an absent "query" or "categorymembers" means no members
        response.body.obj
          .get("query")
          .flatMap(_.obj.get("categorymembers"))
          .fold(Vector.empty[CategoryMember])(_.transform(members).toVector)
    }

  def apply(title: String): PagedCall[CategoryMember] =
    apply(CategoryMembersParams(title).limitMax)
