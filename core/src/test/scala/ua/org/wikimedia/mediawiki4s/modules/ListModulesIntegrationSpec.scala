package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.tags.Slow
import ua.org.wikimedia.mediawiki4s.{Integration, Wiki}
import ua.org.wikimedia.mediawiki4s.model.UserLookup
import ua.org.wikimedia.mediawiki4s.query.PageResult

@Slow
class ListModulesIntegrationSpec extends AnyFlatSpec with Matchers:

  private val wiki = Wiki("test.wikipedia.org")

  "AllUsers" should "list users of a live wiki" taggedAs Integration in {
    val users = wiki.pager(AllUsers(Users.identity, AllUsersParams().limit(3))).take(3)
    users should have size 3
    users.foreach(_.userid should be > 0L)
  }

  "Users" should "report an unknown name as missing" taggedAs Integration in {
    wiki.pager(Users.byNames(Seq("NoSuchUserXyz12345"))).all shouldBe
      Vector(UserLookup.MissingName("NoSuchUserXyz12345"))
  }

  "Links" should "give the links of the main page" taggedAs Integration in {
    val pages = wiki.query.titles(Seq("Main Page")).prop(Links()).pages.take(1)
    pages should have size 1
    pages.head match
      case PageResult.Found(_, _, _, props, _) => props.links should not be empty
      case other                               => fail(s"not found: $other")
  }
