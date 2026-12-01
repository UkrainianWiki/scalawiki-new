package ua.org.wikimedia.mediawiki4s.record

import java.nio.file.{Files, Path, Paths}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.jdk.CollectionConverters.*

/** The packages `title` and `record` move to an artifact of their own (Project 5), so their sources
  * import nothing from sttp and, of the library, only `title` and `record`.
  */
class SharedModelPuritySpec extends AnyFlatSpec with Matchers:

  private val Import = """^\s*import\s+(.*)$""".r
  private val LibraryRoot = "ua.org.wikimedia.mediawiki4s"
  private val SharedPackage = """^ua\.org\.wikimedia\.mediawiki4s\.(title|record)(\..*)?$""".r

  /** The clauses of an `import` line that break the rule; empty for any other line. */
  private def forbiddenClauses(line: String): Seq[String] =
    line match
      case Import(rest) =>
        clauses(rest).filter { clause =>
          val path = clause.stripPrefix("_root_.")
          path.contains("sttp.") ||
          (path.startsWith(LibraryRoot) && SharedPackage.findFirstIn(path).isEmpty)
        }
      case _ => Seq.empty

  /** The comma-separated clauses of an import, without splitting inside `{...}`. */
  private def clauses(text: String): Seq[String] =
    val parts = Vector.newBuilder[String]
    val current = StringBuilder()
    var depth = 0
    text.foreach {
      case ',' if depth == 0 =>
        parts += current.toString.trim
        current.clear()
      case c =>
        if c == '{' then depth += 1
        else if c == '}' then depth -= 1
        current.append(c)
    }
    parts += current.toString.trim
    parts.result().filter(_.nonEmpty)

  private val packagePath = "src/main/scala/ua/org/wikimedia/mediawiki4s"

  /** The package folder whether sbt runs from the repository root or from the `core` folder. */
  private def sourceRoot: Path =
    val dir = Paths.get(sys.props("user.dir"))
    Seq(dir.resolve("core").resolve(packagePath), dir.resolve(packagePath))
      .find(Files.isDirectory(_))
      .getOrElse(fail(s"no folder $packagePath under the working directory or its core folder"))

  private def scalaFiles(dir: Path): Vector[Path] =
    if !Files.isDirectory(dir) then fail(s"no folder $dir")
    val stream = Files.walk(dir)
    val files =
      try stream.iterator.asScala.filter(_.toString.endsWith(".scala")).toVector
      finally stream.close()
    if files.isEmpty then fail(s"no .scala file under $dir")
    files

  "The shared model" should "import nothing from HTTP, the API layers or the API models" in {
    val root = sourceRoot
    val files = Seq("title", "record").flatMap(p => scalaFiles(root.resolve(p)))
    val violations = for
      file <- files
      (line, index) <- Files.readAllLines(file).asScala.zipWithIndex
      if forbiddenClauses(line).nonEmpty
    yield s"${root.relativize(file)}:${index + 1}: ${line.trim}"
    violations shouldBe empty
  }

  "The import check" should "allow only the JDK, the standard library, ujson, title and record" in {
    val violating = Seq(
      "import ua.org.wikimedia.mediawiki4s.{api, model}",
      "import java.time.Instant, sttp.client4.*",
      "import ua.org.wikimedia.mediawiki4s.*",
      "import ua.org.wikimedia.mediawiki4s.api.Pager",
      "  import sttp.shared.Identity",
      "import _root_.ua.org.wikimedia.mediawiki4s.query.Fields",
      "import ua.org.wikimedia.mediawiki4s.titles.Other",
      "import ua.org.wikimedia.mediawiki4s.title.Title, ua.org.wikimedia.mediawiki4s.modules.Info"
    )
    violating.foreach(line => withClue(line)(forbiddenClauses(line) should not be empty))
    val allowed = Seq(
      "import java.time.Instant",
      "import ua.org.wikimedia.mediawiki4s.title.Title",
      "import ua.org.wikimedia.mediawiki4s.title.{Title, TitleCodec}",
      "import ua.org.wikimedia.mediawiki4s.record.*",
      "import scala.jdk.CollectionConverters.*, java.util.Locale",
      "val important = 1"
    )
    allowed.foreach(line => withClue(line)(forbiddenClauses(line) shouldBe empty))
  }
