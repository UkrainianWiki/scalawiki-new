package ua.org.wikimedia.mediawiki4s.codegen

/** How the API's vocabulary splits into words, for every emitter. Nothing here knows a target
  * language: no keywords, no case conventions, no quoting.
  *
  * A word is a maximal run of letters and digits (`Character.isLetterOrDigit`); every other
  * character separates words. Words keep the case the API gave them, because the API's own capitals
  * (`wgConfirmEditForceShowCaptcha`, `OAuth`) are part of its spelling; an emitter decides how to
  * join them.
  */
object Words:

  /** A parameter name with its `{var}` parts taken out: the words left, and the words of each
    * variable in order of appearance.
    */
  final case class Template(words: Vector[String], variables: Vector[Vector[String]])

  /** An enumeration value as words. */
  enum EnumValue:
    /** The empty string. */
    case Empty

    /** A value without any word; the code points of its characters. */
    case Symbols(codePoints: Vector[Int])

    /** A value with words (`*` counts as the word `all`); `negated` for a leading `!`. */
    case Named(negated: Boolean, words: Vector[String])

  private val Variable = "\\{([^}]+)\\}".r

  def split(text: String): Vector[String] =
    val words = Vector.newBuilder[String]
    val current = new java.lang.StringBuilder
    def flush(): Unit =
      if current.length > 0 then
        words += current.toString
        current.setLength(0)
    text.codePoints().forEach { cp =>
      if Character.isLetterOrDigit(cp) then current.appendCodePoint(cp) else flush()
    }
    flush()
    words.result()

  /** The words of a possibly templated name, and the words of its variables. A `-` next to a
    * variable is a separator like any other. Throws `IllegalArgumentException` for a variable
    * without a word.
    */
  def template(apiName: String): Template =
    val variables = Variable.findAllMatchIn(apiName).map(m => split(m.group(1))).toVector
    if variables.exists(_.isEmpty) then
      throw IllegalArgumentException(s"a variable without a word in parameter '$apiName'")
    Template(split(Variable.replaceAllIn(apiName, " ")), variables)

  def enumValue(wire: String): EnumValue =
    if wire.isEmpty then EnumValue.Empty
    else
      val words = starredWords(wire)
      if words.isEmpty then EnumValue.Symbols(wire.codePoints().toArray.toVector)
      else EnumValue.Named(wire.startsWith("!"), words)

  /** The words of a value, with each `*` as the word `all`. */
  private def starredWords(wire: String): Vector[String] =
    val out = Vector.newBuilder[String]
    val current = new java.lang.StringBuilder
    def flush(): Unit =
      if current.length > 0 then
        out += current.toString
        current.setLength(0)
    wire.codePoints().forEach { cp =>
      if Character.isLetterOrDigit(cp) then current.appendCodePoint(cp)
      else
        flush()
        if cp == '*' then out += "all"
    }
    flush()
    out.result()

  /** The segments of a module path (`query+categorymembers`). */
  def pathSegments(path: String): Vector[String] = path.split('+').toVector
