package ua.org.wikimedia.mediawiki4s.query

/** How one page of a `query` response is classified. */
sealed trait PageResult[+R]:
  def title: Option[String]
  def map[B](f: R => B): PageResult[B]

object PageResult:

  /** A page with a row on this wiki. */
  final case class Found[+R](pageId: Long, ns: Int, title0: String, props: R, raw: ujson.Obj)
      extends PageResult[R]:
    def title: Option[String] = Some(title0)
    def map[B](f: R => B): PageResult[B] = copy(props = f(props))

  /** A page with no row on this wiki that is still readable (a file from a shared repository). */
  final case class Known[+R](ns: Int, title0: String, props: R, raw: ujson.Obj)
      extends PageResult[R]:
    def title: Option[String] = Some(title0)
    def map[B](f: R => B): PageResult[B] = copy(props = f(props))

  final case class Missing(title0: Option[String], pageId: Option[Long])
      extends PageResult[Nothing]:
    def title: Option[String] = title0
    def map[B](f: Nothing => B): PageResult[B] = this

  final case class Invalid(title0: String, reason: String) extends PageResult[Nothing]:
    def title: Option[String] = Some(title0)
    def map[B](f: Nothing => B): PageResult[B] = this

  final case class Special(title0: String) extends PageResult[Nothing]:
    def title: Option[String] = Some(title0)
    def map[B](f: Nothing => B): PageResult[B] = this

  final case class Interwiki(title0: String, prefix: String) extends PageResult[Nothing]:
    def title: Option[String] = Some(title0)
    def map[B](f: Nothing => B): PageResult[B] = this

  private def flag(page: ujson.Obj, key: String): Boolean =
    page.value.get(key).exists {
      case ujson.Bool(b) => b
      case ujson.Null    => false
      case _             => true
    }

  private def str(page: ujson.Obj, key: String): Option[String] =
    page.value.get(key).collect { case ujson.Str(s) => s }

  /** `props` is evaluated only for `Found` and `Known`. */
  private[mediawiki4s] def fromPage[R](page: ujson.Obj)(props: => R): PageResult[R] =
    def title = str(page, "title")
    def required(key: String) =
      title.getOrElse(throw new NoSuchElementException(s"page without $key"))
    def ns = page.value.get("ns").collect { case ujson.Num(n) => n.toInt }.getOrElse(0)
    if flag(page, "invalid") then
      Invalid(required("title"), str(page, "invalidreason").getOrElse(""))
    else if flag(page, "special") then Special(required("title"))
    else if flag(page, "missing") && !flag(page, "known") then
      Missing(title, page.value.get("pageid").collect { case ujson.Num(n) => n.toLong })
    else if flag(page, "missing") then Known(ns, required("title"), props, page)
    else
      val id = page.value
        .get("pageid")
        .collect { case ujson.Num(n) => n.toLong }
        .getOrElse(throw new NoSuchElementException(s"page without pageid: ${title.getOrElse("")}"))
      Found(id, ns, required("title"), props, page)

/** One complete batch of a query: its pages and the title mapping of the same responses. */
final case class QueryBatch[+R](pages: Vector[PageResult[R]], titles: TitleMap)
