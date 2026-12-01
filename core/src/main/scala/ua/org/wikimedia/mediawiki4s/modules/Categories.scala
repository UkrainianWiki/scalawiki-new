package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Multi
import ua.org.wikimedia.mediawiki4s.query.{Fields, Gate, GeneratorModule, PropModule, RowOf}
import ua.org.wikimedia.mediawiki4s.query.Fields.{flag, required}

import java.time.Instant

/** The parameters of `prop=categories`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Categories
  *
  * `clprop` comes from the selected fields: a `prop` set here is replaced by them.
  */
export generated.CategoriesParams

/** Rows are the categories of a page, with the selected fields, in a page's row as
  * `(categories: Vector[row])`, empty for a page without any. `limit` defaults to `max`.
  * {{{
  * wiki.query.titles(Seq("Example")).prop(Categories(Categories.title ++ Categories.hidden)).pages
  * }}}
  */
object Categories:

  /** Always sent: the category's namespace and prefixed title. */
  val title: Fields["ns" *: "title" *: EmptyTuple, Int *: String *: EmptyTuple] =
    required[Int]("ns", Gate.Always) ++ required[String]("title", Gate.Always)

  /** `clprop=sortkey`: the hexadecimal sort key and the prefix the page gave (possibly empty). */
  val sortkey: Fields["sortkey" *: "sortkeyprefix" *: EmptyTuple, String *: String *: EmptyTuple] =
    required[String]("sortkey", Gate.anyOf("sortkey")) ++
      required[String]("sortkeyprefix", Gate.anyOf("sortkey"))

  /** `clprop=timestamp`: when the page was added to the category. */
  val timestamp: Fields["timestamp" *: EmptyTuple, Instant *: EmptyTuple] =
    required[Instant]("timestamp", Gate.anyOf("timestamp"))

  /** `clprop=hidden`: whether the category is hidden (`false` when the server leaves it out). */
  val hidden: Fields["hidden" *: EmptyTuple, Boolean *: EmptyTuple] =
    flag("hidden", Gate.anyOf("hidden"))

  val default: title.type = title

  def apply(): PropModule["categories", Vector[default.Row]] = Prop(default, sized(None))

  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V]
  ): PropModule["categories", Vector[RowOf[N, V]]] = Prop(fields, sized(None))

  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: CategoriesParams
  ): PropModule["categories", Vector[RowOf[N, V]]] = Prop(fields, sized(Some(params)))

  /** The categories of the queried pages as a generator of a query. */
  def generator(params: CategoriesParams = CategoriesParams().limitMax()): GeneratorModule =
    new GeneratorModule:
      def generatorParams: Vector[(String, ParamValue)] = params.toGeneratorParams

  private def sized(params: Option[CategoriesParams]): CategoriesParams =
    val set = params.getOrElse(CategoriesParams())
    if set.toParams.exists(_._1 == "cllimit") then set else set.limitMax()

  private final class Prop[N <: Tuple, V <: Tuple](fields: Fields[N, V], options: CategoriesParams)
      extends PropModule["categories", Vector[RowOf[N, V]]]:
    def name: "categories" = "categories"

    def params: Vector[(String, ParamValue)] =
      val values = fields.values
      Option.when(values.nonEmpty)("clprop" -> Multi(values.toSeq.sorted)).toVector ++
        options.toParams.filterNot(_._1 == "clprop")

    def decode(page: ujson.Obj): Vector[RowOf[N, V]] = fields.decodeArray(page, "categories")

    def merge(earlier: Vector[RowOf[N, V]], later: Vector[RowOf[N, V]]): Vector[RowOf[N, V]] =
      earlier ++ later
