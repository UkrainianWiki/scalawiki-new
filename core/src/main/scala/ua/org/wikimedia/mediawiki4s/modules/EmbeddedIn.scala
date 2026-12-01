package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.model.EmbeddedInPage
import ua.org.wikimedia.mediawiki4s.query.{GeneratorModule, ListModule}
import upickle.default.reader

/** The parameters of `list=embeddedin`. https://www.mediawiki.org/wiki/API:Embeddedin
  */
final class EmbeddedInParams private (private val entries: Vector[(String, ParamValue)]):

  private def set(name: String, value: ParamValue): EmbeddedInParams =
    val at = entries.indexWhere(_._1 == name)
    new EmbeddedInParams(
      if at >= 0 then entries.updated(at, name -> value) else entries :+ (name -> value)
    )

  def limit(n: Int): EmbeddedInParams = set("eilimit", Single(n.toString))
  def limitMax: EmbeddedInParams = set("eilimit", Single("max"))
  def namespace(values: Int*): EmbeddedInParams =
    set("einamespace", Multi(values.map(_.toString)))

  /** `all`, `redirects` or `nonredirects`. */
  def filterRedir(value: String): EmbeddedInParams = set("eifilterredir", Single(value))

  def toParams: Vector[(String, ParamValue)] = entries

object EmbeddedInParams:
  def apply(title: String): EmbeddedInParams =
    new EmbeddedInParams(Vector("eititle" -> Single(title)))

  def byPageId(pageId: Long): EmbeddedInParams =
    new EmbeddedInParams(Vector("eipageid" -> Single(pageId.toString)))

/** Response tier: fixed (`model.EmbeddedInPage`) as a list; as a generator, pages with the chosen
  * props.
  */
object EmbeddedIn:
  private val pages = reader[EmbeddedInPage]

  def apply(params: EmbeddedInParams): ListModule[EmbeddedInPage] & GeneratorModule =
    ListModule.generator("embeddedin", params.toParams)(_.transform(pages))

  def apply(title: String): ListModule[EmbeddedInPage] & GeneratorModule =
    apply(EmbeddedInParams(title).limitMax)
