package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.query.{Fields, ListModule, PropModule, RowOf}
import upickle.default.Reader

import scala.util.control.NonFatal

/** What the hand-written bindings share: the limit default, the prop parameter of a selection, the
  * prop modules of array rows and the list module of a selection. Parameter names come from the
  * module's generated metadata (`{Module}Params.meta`), never from a literal.
  */
private[modules] object BindingSupport:

  type Params = Vector[(String, ParamValue)]

  /** The wire name of the module's parameter `name` (unprefixed); `IllegalStateException` naming
    * the module when its snapshot has no such parameter.
    */
  def wireName(meta: ModuleMeta, name: String): String =
    meta.parameters
      .find(_.name == name)
      .getOrElse(throw IllegalStateException(s"${meta.path} has no parameter $name"))
      .wireName

  /** `params` with the module's limit at `max` appended, unless they set a limit. */
  def sized(meta: ModuleMeta, params: Params): Params =
    val limit = wireName(meta, "limit")
    if params.exists(_._1 == limit) then params else params :+ (limit -> Single("max"))

  /** The module's prop parameter from the selection (its values sorted; none when every selected
    * field is sent by default), then `params` without a prop of their own: the selection decides.
    */
  def propParameter(meta: ModuleMeta, fields: Fields[?, ?], params: Params): Params =
    val prop = wireName(meta, "prop")
    val values = fields.values
    Option.when(values.nonEmpty)(prop -> Multi(values.toSeq.sorted)).toVector ++
      params.filterNot(_._1 == prop)

  /** A prop module whose rows are the array under `key` of each page, read through `fields`; an
    * absent or `null` key is no rows, and a later fragment's rows are appended. `params` is built
    * on every access, inside `F` when the engine reads it.
    */
  class SelectedRows[Name <: String & Singleton, N <: Tuple, V <: Tuple](
      val name: Name,
      key: String,
      fields: Fields[N, V],
      build: () => Params
  ) extends PropModule[Name, Vector[RowOf[N, V]]]:
    def params: Params = build()
    def decode(page: ujson.Obj): Vector[RowOf[N, V]] = fields.decodeArray(page, key)
    def merge(earlier: Vector[RowOf[N, V]], later: Vector[RowOf[N, V]]): Vector[RowOf[N, V]] =
      earlier ++ later

  /** A prop module whose rows are the array under `key` of each page, each read as an `A`; an
    * absent or `null` key is no rows, a later fragment's rows are appended, and every malformed
    * shape fails naming the key ([[readRows]]). `params` is built on every access.
    */
  class FixedRows[Name <: String & Singleton, A: Reader](
      val name: Name,
      key: String,
      build: () => Params
  ) extends PropModule[Name, Vector[A]]:
    def params: Params = build()
    def decode(page: ujson.Obj): Vector[A] = readRows[A](page, key)
    def merge(earlier: Vector[A], later: Vector[A]): Vector[A] = earlier ++ later

  /** The rows under `key` of `page`, each read as an `A`: none for an absent or `null` key; an
    * `IllegalArgumentException` that names the key for a value that is not an array, a row that is
    * not an object and a row the reader refuses (a missing or mistyped key).
    */
  def readRows[A: Reader](page: ujson.Obj, key: String): Vector[A] =
    page.value.get(key) match
      case None | Some(ujson.Null) => Vector.empty
      case Some(ujson.Arr(items))  =>
        items.iterator.map {
          case row: ujson.Obj =>
            try upickle.default.read[A](row)
            catch
              case NonFatal(e) =>
                // upickle wraps the reader's own failure in one whose message is only the path
                val detail = Option(e.getCause).fold(e.toString)(c => s"${e.getMessage}: $c")
                throw IllegalArgumentException(s"$key: $detail in ${show(row)}", e)
          case other => throw IllegalArgumentException(s"$key: not an object: ${show(other)}")
        }.toVector
      case Some(other) => throw IllegalArgumentException(s"$key is not an array: ${show(other)}")

  /** A list module of the selection: the module's prop from `fields`, then `params` without their
    * own prop, built on every access; each item is read through `fields`.
    */
  def selectedList[N <: Tuple, V <: Tuple](
      meta: ModuleMeta,
      fields: Fields[N, V],
      params: => Params
  ): ListModule[RowOf[N, V]] =
    ListModule(meta.name, propParameter(meta, fields, params))(item =>
      fields.decode(objectOf(item, meta.name))
    )

  /** The item of a list as an object, or an `IllegalArgumentException` naming the list. */
  def objectOf(item: ujson.Value, list: String): ujson.Obj = item match
    case obj: ujson.Obj => obj
    case other          => throw IllegalArgumentException(s"$list: not an object: ${show(other)}")

  private def show(value: ujson.Value): String = value.toString.take(200)
