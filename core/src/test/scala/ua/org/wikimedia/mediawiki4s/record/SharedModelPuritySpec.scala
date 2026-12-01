package ua.org.wikimedia.mediawiki4s.record

import java.nio.file.{Files, Path, Paths}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.jdk.CollectionConverters.*

/** The packages `title` and `record` move to an artifact of their own (Project 5), so their sources
  * read only from the JDK, the standard library and ujson.
  */
class SharedModelPuritySpec extends AnyFlatSpec with Matchers:

  private val Forbidden =
    """^\s*import\s+(sttp\.|ua\.org\.wikimedia\.mediawiki4s\.(api|query|session|modules|model)\b)""".r

  private val packagePath = "src/main/scala/ua/org/wikimedia/mediawiki4s"

  /** The package folder whether sbt runs from the repository root or from the `core` folder. */
  private def sourceRoot: Path =
    val dir = Paths.get(sys.props("user.dir"))
    Seq(dir.resolve("core").resolve(packagePath), dir.resolve(packagePath))
      .find(Files.isDirectory(_))
      .getOrElse(fail(s"no folder $packagePath under the working directory or its core folder"))

  private def scalaFiles(dir: Path): Vector[Path] =
    if !Files.isDirectory(dir) then Vector.empty
    else
      val stream = Files.walk(dir)
      try stream.iterator.asScala.filter(_.toString.endsWith(".scala")).toVector
      finally stream.close()

  "The shared model" should "import nothing from HTTP, the API layers or the API models" in {
    val root = sourceRoot
    val files = Seq("title", "record").flatMap(p => scalaFiles(root.resolve(p)))
    if files.isEmpty then fail(s"no source file under $root/title or $root/record")
    val violations = for
      file <- files
      (line, index) <- Files.readAllLines(file).asScala.zipWithIndex
      if Forbidden.findFirstIn(line).isDefined
    yield s"${root.relativize(file)}:${index + 1}: ${line.trim}"
    violations shouldBe empty
  }
