ThisBuild / version := "0.1.0-SNAPSHOT"

ThisBuild / scalaVersion := "2.13.18"

val SttpVersion        = "4.0.21"
val ScalaTestVersion   = "3.2.20"
val CatsEffectVersion  = "3.7.0"
val Fs2Version         = "3.13.0"
val ZioVersion         = "2.1.17"
val ZioStreamsVersion  = "2.1.17"

lazy val root = (project in file("."))
  .settings(
    name := "scalawiki-new",
    libraryDependencies ++= Seq(
      "com.softwaremill.sttp.client4" %% "core"         % SttpVersion,
      "com.softwaremill.sttp.client4" %% "upickle"      % SttpVersion,
      "com.softwaremill.sttp.client4" %% "cats"         % SttpVersion,
      "com.softwaremill.sttp.client4" %% "zio"          % SttpVersion,
      "org.typelevel"                 %% "cats-effect"  % CatsEffectVersion,
      "co.fs2"                        %% "fs2-core"     % Fs2Version,
      "dev.zio"                       %% "zio"          % ZioVersion,
      "dev.zio"                       %% "zio-streams"  % ZioStreamsVersion,
      "org.scalatest"                 %% "scalatest"    % ScalaTestVersion % Test
    )
  )

// Extract dependency source jars to target/dep-sources/ as plain .scala/.java files.
// Run `sbt extractDepSources` once (or after adding new dependencies).
// Claude Code can then Grep/Read directly inside target/dep-sources/ instead of
// searching the web for library API signatures.
lazy val extractDepSources = taskKey[File]("Extract dependency source jars to target/dep-sources")

extractDepSources := {
  val report = (Test / updateClassifiers).value
  val outDir = target.value / "dep-sources"
  val log    = streams.value.log
  IO.createDirectory(outDir)
  for {
    config      <- report.configurations
    module      <- config.modules
    (art, file) <- module.artifacts
    if art.classifier.contains("sources") && file.exists()
  } {
    val m    = module.module
    val dest = outDir / m.organization / s"${m.name}-${m.revision}"
    if (!dest.exists()) {
      IO.createDirectory(dest)
      IO.unzip(file, dest)
      log.info(s"Extracted ${m.name} ${m.revision}")
    }
  }
  outDir
}
