package ua.org.wikimedia.mediawiki4s.query

import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ParamValue}
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Flag, Multi}

/** One composed `action=query` request: a page set, the prop modules in call order and whether
  * redirects are resolved. `N` and `V` are the labels and types of a page's row, one per prop
  * module; [[prop]] rejects a module selected twice at compile time.
  *
  * A value is immutable and sends nothing; every method returns a new builder.
  */
final class QueryBuilder[F[_], N <: Tuple, V <: Tuple] private[mediawiki4s] (
    wiki: Wiki[F],
    pageSet: PageSet,
    modules: Vector[PropModule[?, ?]],
    resolveRedirects: Boolean
):
  type Row = RowOf[N, V]

  /** Replaces the page set. */
  def titles(titles: Seq[String]): QueryBuilder[F, N, V] = withPageSet(PageSet.Titles(titles))

  /** Replaces the page set. */
  def pageIds(ids: Seq[Long]): QueryBuilder[F, N, V] = withPageSet(PageSet.PageIds(ids))

  /** Replaces the page set. */
  def revIds(ids: Seq[Long]): QueryBuilder[F, N, V] = withPageSet(PageSet.RevIds(ids))

  /** Replaces the page set. */
  def generator(module: GeneratorModule): QueryBuilder[F, N, V] =
    withPageSet(PageSet.Generated(module))

  /** Appends `(module.name: R)` to the row. */
  def prop[Name <: String & Singleton, R](module: PropModule[Name, R])(using
      Fields.Distinct[N, Name *: EmptyTuple]
  ): QueryBuilder[F, Tuple.Append[N, Name], Tuple.Append[V, R]] =
    new QueryBuilder(wiki, pageSet, modules :+ module, resolveRedirects)

  def redirects(): QueryBuilder[F, N, V] = new QueryBuilder(wiki, pageSet, modules, true)

  /** One request per chunk of the page set. Values are deduplicated keeping the first occurrence
    * and grouped by `limit`, or by the smallest `pageLimit` of the modules when that is smaller. A
    * generator is one request; an empty explicit page set is none.
    */
  private[mediawiki4s] def requests(limit: Int): Vector[ApiRequest] =
    val props =
      if modules.isEmpty then Vector.empty else Vector("prop" -> Multi(modules.map(_.name)))
    val rest =
      (if resolveRedirects then Vector("redirects" -> Flag) else Vector.empty) ++
        modules.flatMap(_.params)
    def request(set: Vector[(String, ParamValue)]) = ApiRequest("query", props ++ set ++ rest)
    def chunked(key: String, values: Seq[String]) =
      val size = modules.flatMap(_.pageLimit).foldLeft(limit)(_ min _)
      values.distinct.grouped(size).map(chunk => request(Vector(key -> Multi(chunk)))).toVector
    pageSet match
      case PageSet.Unset =>
        throw IllegalArgumentException("no page set: call titles, pageIds, revIds or generator")
      case PageSet.Titles(values)    => chunked("titles", values)
      case PageSet.PageIds(values)   => chunked("pageids", values.map(_.toString))
      case PageSet.RevIds(values)    => chunked("revids", values.map(_.toString))
      case PageSet.Generated(module) => Vector(request(module.generatorParams))

  private def withPageSet(set: PageSet): QueryBuilder[F, N, V] =
    new QueryBuilder(wiki, set, modules, resolveRedirects)

object QueryBuilder:

  /** A builder with no page set and no prop module. */
  private[mediawiki4s] def start[F[_]](wiki: Wiki[F]): QueryBuilder[F, EmptyTuple, EmptyTuple] =
    new QueryBuilder(wiki, PageSet.Unset, Vector.empty, false)
