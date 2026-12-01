package ua.org.wikimedia.mediawiki4s.query

import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, Pager, ParamValue}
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

  /** Complete pages, one batch per step: the fragments of a page are merged by each module's
    * `merge` until `batchcomplete`, and each page is emitted once. A continuation it hands out is a
    * complete resume token for an equal query.
    */
  def pages: Pager[F, PageResult[RowOf[N, V]]] = run.pages

  /** What each response holds, one response per step, without merging. */
  def fragments: Pager[F, PageResult[RowOf[N, V]]] = run.fragments

  /** One item per complete batch, with the title map of the same responses. */
  def batches: Pager[F, QueryBatch[RowOf[N, V]]] = run.batches

  /** The title map of the page set: the same requests without props, every continuation followed.
    */
  def titleMap: F[TitleMap] =
    new QueryBuilder[F, EmptyTuple, EmptyTuple](
      wiki,
      pageSet,
      Vector.empty,
      resolveRedirects
    ).batches
      .foldLeft(TitleMap.empty)(_ ++ _.titles)

  /** Complete pages that `pf` is defined at. */
  private[mediawiki4s] def collect[B](
      pf: PartialFunction[PageResult[RowOf[N, V]], B]
  ): Pager[F, B] =
    run.collect(pf)

  private def run: QueryRun[F, RowOf[N, V]] =
    val labels = modules.map(_.name: String)
    new QueryRun(
      wiki,
      requests(_),
      modules,
      cells => RowOf.build[N, V](labels, cells.map(_.asInstanceOf[AnyRef]).toArray)
    )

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
