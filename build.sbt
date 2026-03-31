ThisBuild / version := "0.1.0-SNAPSHOT"

ThisBuild / scalaVersion := "2.13.16"

val SttpVersion = "4.0.21"
val ScalaTestVersion = "3.2.20"

lazy val root = (project in file("."))
  .settings(
    name := "scalawiki-new",
    libraryDependencies ++= Seq(
      "com.softwaremill.sttp.client4" %% "core" % SttpVersion,
      "com.softwaremill.sttp.client4" %% "upickle" % SttpVersion,
      "org.scalatest" %% "scalatest" % ScalaTestVersion % Test
    )
  )
