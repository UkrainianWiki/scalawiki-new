package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.query.{Fields, Gate, PropModule, RowOf}
import ua.org.wikimedia.mediawiki4s.query.Fields.{optional, required}

import BindingSupport.{SelectedRows, propParameter, sized}

/** The parameters of `prop=langlinks`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Langlinks
  *
  * `llprop` comes from the selected fields: a `prop` set here is replaced by them.
  */
export generated.LangLinksParams

/** Rows are the interlanguage links of a page, with the selected fields, in a page's row as
  * `(langlinks: Vector[row])`, empty for a page without any. `limit` defaults to `max`. `langlinks`
  * is not a generator.
  */
object LangLinks:

  /** Always sent: the language code and the title on that wiki. */
  val link: Fields["lang" *: "title" *: EmptyTuple, String *: String *: EmptyTuple] =
    required[String]("lang", Gate.Always) ++ required[String]("title", Gate.Always)

  /** `llprop=url`: the address of the page on the other wiki; `None` when the wiki cannot build a
    * title for the link.
    */
  val url: Fields["url" *: EmptyTuple, Option[String] *: EmptyTuple] =
    optional[String]("url", Gate.anyOf("url"))

  /** `llprop=langname`: the language's name in `inlanguagecode`. */
  val langname: Fields["langname" *: EmptyTuple, String *: EmptyTuple] =
    required[String]("langname", Gate.anyOf("langname"))

  /** `llprop=autonym`: the language's name in itself. */
  val autonym: Fields["autonym" *: EmptyTuple, String *: EmptyTuple] =
    required[String]("autonym", Gate.anyOf("autonym"))

  val default: link.type = link

  def apply(): PropModule["langlinks", Vector[default.Row]] = module(default, LangLinksParams())

  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V]
  ): PropModule["langlinks", Vector[RowOf[N, V]]] = module(fields, LangLinksParams())

  def apply[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: LangLinksParams
  ): PropModule["langlinks", Vector[RowOf[N, V]]] = module(fields, params)

  /** `lllimit=max` unless `params` set a limit; `llprop` from the selection. */
  private def module[N <: Tuple, V <: Tuple](
      fields: Fields[N, V],
      params: LangLinksParams
  ): PropModule["langlinks", Vector[RowOf[N, V]]] =
    SelectedRows(
      "langlinks",
      "langlinks",
      LangLinksParams.meta,
      fields,
      () =>
        propParameter(LangLinksParams.meta, fields, sized(LangLinksParams.meta, params.toParams))
    )
