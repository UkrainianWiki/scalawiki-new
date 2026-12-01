package ua.org.wikimedia.mediawiki4s.query

/** A selected row: a named tuple with one label per selected field. This file is the only one that
  * knows how a row is represented; everything else builds and reads rows through [[RowOf.build]]
  * and [[RowOf.cell]].
  */
type RowOf[N <: Tuple, V <: Tuple] = NamedTuple.NamedTuple[N, V]

private[mediawiki4s] object RowOf:

  /** A row whose cells are given in label order. */
  def build[N <: Tuple, V <: Tuple](labels: Vector[String], cells: Array[Object]): RowOf[N, V] =
    require(labels.size == cells.length, s"${cells.length} cells for ${labels.size} labels")
    Tuple.fromArray(cells).asInstanceOf[RowOf[N, V]]

  /** The cell at `index`, in label order. */
  def cell[N <: Tuple, V <: Tuple](row: RowOf[N, V], index: Int): Any =
    row.asInstanceOf[Product].productElement(index)
