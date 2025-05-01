package ua.org.wikimedia.scalawiki.action

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should
import ua.org.wikimedia.scalawiki.Wiki
import ua.org.wikimedia.scalawiki.action.Modules.Main

class ParamInfoSpec extends AnyFlatSpec with should.Matchers {

  "ParamInfo" should "get main module params" in {

    Wiki.paramInfo(Main)


  }

}
