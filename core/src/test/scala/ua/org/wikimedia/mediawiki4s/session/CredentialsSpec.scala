package ua.org.wikimedia.mediawiki4s.session

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.session.Credentials.{BotPassword, OAuth2}

class CredentialsSpec extends AnyFlatSpec with Matchers:

  private val user = "MEDIAWIKI4S_BOT_USER" -> "ExampleAdmin@ExampleBot"
  private val password = "MEDIAWIKI4S_BOT_PASSWORD" -> "not-a-real-password"
  private val token = "MEDIAWIKI4S_OAUTH2_TOKEN" -> "example-access-token"

  "Credentials.from" should "prefer a complete bot password, then the OAuth 2 token" in {
    Credentials.from(Map(user, password, token)) shouldBe
      Some(BotPassword("ExampleAdmin@ExampleBot", "not-a-real-password"))
    Credentials.from(Map(token)) shouldBe Some(OAuth2("example-access-token"))
    Credentials.from(Map(user, token)) shouldBe Some(OAuth2("example-access-token"))
    Credentials.from(
      Map("MEDIAWIKI4S_BOT_USER" -> "x", "MEDIAWIKI4S_BOT_PASSWORD" -> "  ")
    ) shouldBe None
    Credentials.from(Map.empty) shouldBe None
  }

  it should "treat a blank value as unset" in {
    Credentials.from(Map(user, "MEDIAWIKI4S_BOT_PASSWORD" -> "", token)) shouldBe
      Some(OAuth2("example-access-token"))
    Credentials.from(Map("MEDIAWIKI4S_BOT_USER" -> " ", password)) shouldBe None
    Credentials.from(Map("MEDIAWIKI4S_OAUTH2_TOKEN" -> "\t")) shouldBe None
  }

  it should "trim the user, the password and the token" in {
    Credentials.from(
      Map(
        "MEDIAWIKI4S_BOT_USER" -> " ExampleAdmin@ExampleBot\n",
        "MEDIAWIKI4S_BOT_PASSWORD" -> "not-a-real-password\n"
      )
    ) shouldBe Some(BotPassword("ExampleAdmin@ExampleBot", "not-a-real-password"))
    Credentials.from(Map("MEDIAWIKI4S_OAUTH2_TOKEN" -> "\texample-access-token\r\n")) shouldBe
      Some(OAuth2("example-access-token"))
  }

  "Credentials" should "never print a secret" in {
    BotPassword("ExampleAdmin@ExampleBot", "not-a-real-password").toString shouldBe
      "BotPassword(ExampleAdmin@ExampleBot, ***)"
    OAuth2("example-access-token").toString shouldBe "OAuth2(***)"
    s"${Option(OAuth2("example-access-token"))}" should not include "example-access-token"
    s"${List(BotPassword("ExampleAdmin@ExampleBot", "not-a-real-password"))}" should
      not include "not-a-real-password"
  }
