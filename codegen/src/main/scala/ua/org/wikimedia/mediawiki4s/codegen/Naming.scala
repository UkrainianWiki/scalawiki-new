package ua.org.wikimedia.mediawiki4s.codegen

/** The Scala identifier rules, over the language-neutral `Words`. */
object Naming:

  /** Scala 3 hard keywords: a name that is one is written in backticks. */
  val HardKeywords: Set[String] = Set(
    "abstract",
    "case",
    "catch",
    "class",
    "def",
    "do",
    "else",
    "enum",
    "export",
    "extends",
    "false",
    "final",
    "finally",
    "for",
    "given",
    "if",
    "implicit",
    "import",
    "lazy",
    "match",
    "new",
    "null",
    "object",
    "override",
    "package",
    "private",
    "protected",
    "return",
    "sealed",
    "super",
    "then",
    "throw",
    "trait",
    "true",
    "try",
    "type",
    "val",
    "var",
    "while",
    "with",
    "yield"
  )

  /** Members of a generated params class: a parameter of this name gets the suffix `Param`. */
  val ReservedMembers: Set[String] = Set(
    "param",
    "toParams",
    "toFiles",
    "toRequest",
    "toGeneratorParams",
    "underlying",
    "fileParts",
    "withParam",
    "without",
    "toString",
    "hashCode",
    "equals",
    "getClass",
    "notify",
    "notifyAll",
    "wait",
    "clone",
    "finalize",
    "eq",
    "ne",
    "synchronized",
    "asInstanceOf",
    "isInstanceOf"
  )

  /** Names the companion of a params class uses: an enum type of this name gets `Value`. */
  val ReservedTypes: Set[String] = Set(
    "String",
    "Int",
    "Long",
    "Boolean",
    "Seq",
    "Vector",
    "Array",
    "Instant",
    "ParamValue",
    "FilePart",
    "ApiRequest",
    "ModuleMeta",
    "ParamMeta",
    "ModuleGroup",
    "WireValue",
    "ParamsSupport",
    "Option",
    "Some",
    "None"
  )

  /** A method name before backticks, and the template variables that become leading arguments. */
  final case class Method(name: String, variables: Vector[String])

  private def capitalise(word: String): String =
    if word.isEmpty then word
    else
      val first = word.codePointAt(0)
      new String(Character.toChars(Character.toUpperCase(first))) +
        word.substring(Character.charCount(first))

  private def pascal(words: Vector[String]): String = words.map(capitalise).mkString

  /** The default class name of a module: its words capitalised and joined. */
  def className(moduleName: String): String =
    val words = Words.split(moduleName)
    require(words.nonEmpty, s"module name without a word: '$moduleName'")
    pascal(words)

  /** Rules 1 to 3 of "Parameter to method": template variables, camel case, the digit prefix. */
  private def baseMethod(apiName: String): Method =
    val t = Words.template(apiName)
    val words = t.words ++ t.variables
    require(words.nonEmpty, s"parameter name without a word: '$apiName'")
    val joined = words.head + pascal(words.tail)
    Method(if joined.head.isDigit then "p" + joined else joined, t.variables)

  /** Rules 1 to 4 of "Parameter to method"; keywords are left to `identifier`. */
  def method(apiName: String): Method =
    val base = baseMethod(apiName)
    if ReservedMembers(base.name) then base.copy(name = base.name + "Param") else base

  /** Rule 5: a hard keyword in backticks. */
  def identifier(name: String): String =
    if HardKeywords(name) then s"`$name`" else name

  /** The enum type of a parameter: its method name before rules 4 and 5, capitalised. */
  def enumType(apiName: String): String =
    val name = capitalise(baseMethod(apiName).name)
    if ReservedTypes(name) then name + "Value" else name

  /** The case name of an enumeration value, rules 1 to 5 of "Enum value to case". */
  def enumCase(wireValue: String): String =
    val name = Words.enumValue(wireValue) match
      case Words.EnumValue.Empty               => "Empty"
      case Words.EnumValue.Symbols(codePoints) =>
        codePoints.map(cp => "U%04X".format(cp)).mkString
      case Words.EnumValue.Named(negated, words) =>
        val joined = words
          .map(capitalise)
          .reduceLeft((a, b) => if a.last.isDigit && b.head.isDigit then a + "_" + b else a + b)
        if negated then "Not" + joined else joined
    val prefixed = if name.head.isDigit then "V" + name else name
    if prefixed == "Other" then "OtherValue" else prefixed

  /** A Scala string literal of the text: `\`, `"` and the characters below U+0020 are escaped. */
  def stringLiteral(text: String): String =
    val out = new java.lang.StringBuilder("\"")
    text.foreach {
      case '\\'         => out.append("\\\\")
      case '"'          => out.append("\\\"")
      case c if c < ' ' => out.append("\\u%04x".format(c.toInt))
      case c            => out.append(c)
    }
    out.append('"').toString
