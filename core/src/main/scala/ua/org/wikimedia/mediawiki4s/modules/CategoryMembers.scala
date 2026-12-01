package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.model.CategoryMember
import ua.org.wikimedia.mediawiki4s.query.{GeneratorModule, ListModule}
import upickle.default.reader

/** The parameters of `list=categorymembers`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Categorymembers
  */
export generated.CategoryMembersParams

/** Response tier: fixed (`model.CategoryMember`).
  *
  * One value is a `list=categorymembers` call for `wiki.pager` and the page set of
  * `wiki.query.generator`.
  */
object CategoryMembers:
  private val members = reader[CategoryMember]

  def apply(params: CategoryMembersParams): ListModule[CategoryMember] & GeneratorModule =
    ListModule.generator("categorymembers", params.toParams)(_.transform(members))

  def apply(title: String): ListModule[CategoryMember] & GeneratorModule =
    apply(CategoryMembersParams().title(title).limitMax())
