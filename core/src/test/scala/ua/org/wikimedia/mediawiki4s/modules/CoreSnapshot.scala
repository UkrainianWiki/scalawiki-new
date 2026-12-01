package ua.org.wikimedia.mediawiki4s.modules

import ua.org.wikimedia.mediawiki4s.model.ModuleInfo
import ua.org.wikimedia.mediawiki4s.testkit.Fixtures
import upickle.default.read

/** The recorded core snapshot (`snapshots/core/`), read from the test classpath. */
object CoreSnapshot:

  /** The paths the manifest lists. */
  lazy val paths: Vector[String] =
    ujson.read(Fixtures.load("/core", "manifest"))("modules").arr.map(_.str).toVector

  /** The module with this path, as the snapshot records it. */
  def info(path: String): ModuleInfo = read[ModuleInfo](Fixtures.load("/core/modules", path))

  /** The paths a generator writes a class for: neither internal nor a format. */
  lazy val generatedPaths: Vector[String] =
    paths.filter { p =>
      val i = info(p)
      !i.internal && !i.group.contains("format")
    }
