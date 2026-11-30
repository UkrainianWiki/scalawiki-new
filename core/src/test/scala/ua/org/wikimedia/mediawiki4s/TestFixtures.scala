package ua.org.wikimedia.mediawiki4s

object TestFixtures {
  def loadFixture(directory: String, name: String): String = {
    val stream = getClass.getResourceAsStream(s"$directory/$name.json")
    require(stream != null, s"Fixture not found: $directory/$name.json")
    val source = scala.io.Source.fromInputStream(stream)
    try source.mkString
    finally source.close()
  }
}
