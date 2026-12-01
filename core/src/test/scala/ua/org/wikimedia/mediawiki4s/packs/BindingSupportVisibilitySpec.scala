package ua.org.wikimedia.mediawiki4s.packs

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.compiletime.testing.typeCheckErrors

/** The extension packs bind their modules in packages of their own under `mediawiki4s`, as this
  * spec's package is, with the helpers of the core bindings.
  */
class BindingSupportVisibilitySpec extends AnyFlatSpec with Matchers:

  "BindingSupport" should "be visible to a package of the library outside modules" in {
    typeCheckErrors(
      """ua.org.wikimedia.mediawiki4s.modules.BindingSupport.sized(
        |  ua.org.wikimedia.mediawiki4s.modules.LinksParams.meta,
        |  Vector.empty
        |)""".stripMargin
    ) shouldBe empty
  }
