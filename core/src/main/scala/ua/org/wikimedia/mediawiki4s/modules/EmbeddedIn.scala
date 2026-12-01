package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.model.EmbeddedInPage
import ua.org.wikimedia.mediawiki4s.query.{GeneratorModule, ListModule}
import upickle.default.reader

/** The parameters of `list=embeddedin`, generated from the snapshot.
  * https://www.mediawiki.org/wiki/API:Embeddedin
  */
export generated.EmbeddedInParams

/** Response tier: fixed (`model.EmbeddedInPage`).
  *
  * The rows of the list; as a generator, the pages with the chosen props.
  */
object EmbeddedIn:
  private val pages = reader[EmbeddedInPage]

  def apply(params: EmbeddedInParams): ListModule[EmbeddedInPage] & GeneratorModule =
    ListModule.generator("embeddedin", params.toParams)(_.transform(pages))

  def apply(title: String): ListModule[EmbeddedInPage] & GeneratorModule =
    apply(EmbeddedInParams().title(title).limitMax())
