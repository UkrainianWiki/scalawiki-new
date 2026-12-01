# CLI prototypes for mwx: decline, picocli and case-app, built and measured (1 December 2026)

**Status:** background for the command-line front end described in the architecture design ("Later modules", "Explorer, snippets and reports"); nothing is scheduled. `{WORK}` stands for a temporary work directory outside the repository: the prototypes' sources and build scripts are not part of the repository, so section 7 describes a layout that has to be rebuilt to re-run the measurements. The desk survey this follows is [2026-12-01-cli-libraries-survey.md](2026-12-01-cli-libraries-survey.md); its corrected table and the verdict on each of its unverified claims are in [2026-12-01-cli-survey-corrections.md](2026-12-01-cli-survey-corrections.md).

Everything here was built and run on one machine (Linux x86_64, 12 cores, OpenJDK 21 for the JVM runs, GraalVM Community 25.6.5.1 (JDK 25) for native-image). Work directory: `{WORK}`. The same tool `mwx` was written three times against the registry of 112 modules (commit 9923555 of the library). No request was sent to any wiki.

**Change to the shortlist (from the separate reading of the survey's open claims, [2026-12-01-cli-survey-corrections.md](2026-12-01-cli-survey-corrections.md)):** the shortlist stays decline, picocli, case-app. Scallop is out for Scala Native (no Scala 3 native artifact); case-app does not pull shapeless; decline has no hidden or grouped subcommands; picocli has no 5.x and no released fish completion. Full table and the 25 claims are in section 5 and in that file.

## 1. Summary

### What was built

`mwx` has 112 raw subcommands built from `ModuleRegistry.modules` (904 options: 169 flags, 118 numbers, 147 enumerations with 816 values, 470 strings; 187 repeatable; 27 required; 65 deprecated; 12 templated parameters skipped; 39 sensitive parameters, such as every `token` and `lgpassword`, are NOT options and are read from the environment as `MWX_{WIRE-NAME-UPPERCASE}`), three task commands (`export`, `report run`, `ping`), `completion SHELL`, and global `--wiki`, `--format`, `--version`, `--help`. A raw command prints the parameter map as one JSON line (or a table or CSV). Command names are the module path with `+` replaced by `-` (`query-categorymembers`): all three libraries handle 112 flat names equally well, and a flat list completes and groups more simply than nesting; decline, picocli and case-app all support nesting (the `report run` task is nested in all three). Two parameters named `format` became `--format-param` to avoid the global option.

The code shared by the three prototypes (registry view, option kinds, output formats, task actions, root-help text, completion generators; 360 lines in `common/`) is counted once. Each library project holds only the parser glue.

### Measured facts

| | decline 2.6.2 (core only) | picocli 4.7.7 (programmatic) | case-app 2.2.0 (hand-built Parser) |
|---|---|---|---|
| Scala written for the CLI layer (all of `Main.scala`) | 111 lines | 122 + 12 lines | 150 lines |
| of which raw tier / task commands / globals and main | about 41 / 31 / 29 | about 50 / 30 / 25 | about 68 / 44 / 23 |
| Completion code written | 108 lines shared (spec 42, bash 22, zsh 24, fish 20) | fish only (same shared generator, 20 + spec); bash and zsh from the library | about 6 lines (a hook for enum values); shells from the library |
| Generated source | none | none | none (variant with 112 generated case classes: 1805 lines, see below) |
| Clean compile of the CLI project (core and common are 21 s, shared) | 7 s | 4 s | 5 s |
| Incremental compile (touch `Main.scala`) | 5 s | 4 s | 5 s |
| Assembled jar | 27.0 MB | 18.1 MB | 18.8 MB |
| Dependencies beyond core's (sttp, upickle, scala-library 9.8 MB) | cats-core 7.1 MB, cats-kernel 1.6 MB, decline 0.46 MB | picocli 0.42 MB | case-app 0.84 MB, case-app-annotations 0.05 MB, sourcecode 0.12 MB |
| JVM `--help` (median of 10) | 310 ms (root help is our own text, parser not built) | 525 ms | 485 ms |
| JVM `query-categorymembers --help` | 623 ms | 455 ms | 489 ms |
| JVM one raw command | 538 ms | 400 ms | 437 ms |
| JVM peak RSS (`--help` / subcommand help / raw run) | 88 / 136 / 145 MB | 98 / 96 / 99 MB | 92 / 95 / 91 MB |
| Native image built without configuration files | yes | yes, after removing one call (see section 3) | yes |
| Native build time / binary size | 64 s / 21.9 MiB | 67 s / 21.9 MiB | 61 s / 21.8 MiB |
| Native start-up (`--help`, subcommand help, raw run) | 4 / 8 / 9 ms | 12 / 12 / 11 ms | 8 / 8 / 5 ms |
| Native peak RSS | 13 to 18 MB | 20 to 22 MB | 15 to 18 MB |
| Native output identical to JVM (19 invocations, stdout, stderr, exit status) | yes | yes | yes |
| Grouped root help | own text (46 shared lines) | own text through a custom help section | built in (`Command.group`) |
| Completion | own generators, static, bash tested | built in: bash (zsh through bashcompinit), static, enumeration values automatic; fish own | built in: bash, zsh, fish, dynamic; enumeration values need a hook |
| Env fallback for `--wiki` | `Opts.env`, built in | `defaultValue = "${env:MWX_WIKI}"`, built in | none: done by hand |
| Exit status on bad input | 2 (ours, library gives a `Help` value) | 2 (library default) | 1 by default, unknown command exits 0 with the root help; both overridden (about 6 lines) |
| Scala Native (compile to NIR, 0.5.13, Scala 3.9.0) | compiles unchanged; link not possible here (no clang) | JVM only | compiles unchanged; link not possible here |

Decisive numbers: native image works for all three with no configuration file and the same size (21.8 to 21.9 MiB) and start-up (4 to 12 ms); on the JVM the cats dependency makes decline's jar 9 MB larger and its subcommand help the slowest (623 ms against 455 ms); the CLI layer is 111 (decline), 134 (picocli) and 150 (case-app) lines, but decline needs 108 lines of completion generators that picocli and case-app bring; and picocli is the only one that cannot go to Scala Native.

### Recommendation

**decline (core, not decline-effect)** for this tool, with the conditions below.

- Why: its API is documented and stable for exactly this use; the registry-driven part is the shortest and has no cast and no workaround (the raw tier is 41 lines of `Opts` values); `Opts.env` and `Command.parse(args, env)` give the environment fallback and testability; native-image needs nothing; it is published for Scala Native 0.5 and compiles unchanged there. What it lacks is the cost of 154 shared lines (completion generators 108, grouped root help 46), which are plain string building over the registry, were tested for bash, and do not depend on the library.
- **case-app wins** if completion should call back into the program (for example complete page titles or category names from a cache at TAB time; the static scripts of the other two cannot), or if the library's own grouped help is preferred over our 46 lines. Its price: the hand-built `Parser` is an undocumented, type-erased use of `ConsParser` (a cast, tuples read in reverse), globals before the command name must be parsed by hand, the default exit codes are wrong for a scripted tool and have to be overridden, and enum values need the completion hook. The alternative of generated case classes costs 1805 generated lines and 21 s of compile time (section 2.3).
- **picocli wins** if Scala Native is dropped as a goal, and if bash completion with enumeration values, `Did you mean`, exit status 2, `${env:}` defaults and the shortest JVM start (455 ms for subcommand help) should come for free. Its price: Java-style builders (`type` and `export` need backticks in Scala 3), a 191 KB bash script of 5980 lines, no fish until the open pull request is released, and one native-image trap (`mixinStandardHelpOptions`).

## 2. Per library

### 2.1 decline

What was built: each module becomes `Opts.subcommand(name, help)(options)`. Each option is an `Opts[Option[(String, List[String])]]`; the 30 options of a command are combined with `traverse`; the 112 commands are folded with `orElse`; the root is `(globals, subcommands).mapN`. Choices are an `Argument.from(...)` that rejects values not in the enumeration (comma lists are checked part by part). The root `--help` and `--version` are intercepted before parsing because decline has no grouping and no version flag.

Raw-tier glue (lines 11 to 50 of `declinecli/src/main/scala/mwx/Main.scala`):

```scala
  private def choice(values: Vector[String], multi: Boolean = false): Argument[String] =
    Argument.from(values.mkString("|"))(s =>
      val parts = if multi then s.split(',').toList else List(s)
      parts.find(!values.contains(_)) match
        case None      => Validated.validNel(s)
        case Some(bad) => Validated.invalidNel(s"invalid value '$bad'; choose one of ${values.mkString(", ")}")
    )

  private val formatArg: Argument[Format] =
    Argument.from("json|table|csv")(s => Format.parse(s).toValidatedNel)

  private def optsFor(o: Reg.Opt): Opts[Option[(String, List[String])]] =
    val help = (if o.p.deprecated then "[deprecated] " else "") + o.help
    val name = o.option
    val tagged: Opts[Option[List[String]]] = (o.kind, o.p.multi) match
      case (Reg.Kind.Flag, _) => Opts.flag(name, help).orFalse.map(b => Option.when(b)(List("1")))
      case (Reg.Kind.Num, _)  =>
        val a = Argument.readLong.map(_.toString)
        (if o.p.required then Opts.option[String](name, help)(using a).map(List(_)).map(Some(_))
         else Opts.option[String](name, help)(using a).map(List(_)).orNone)
      case (Reg.Kind.Choice(vs), true) =>
        val a = choice(vs, multi = true)
        if o.p.required then Opts.options[String](name, help)(using a).map(n => Some(n.toList))
        else Opts.options[String](name, help)(using a).orEmpty.map(l => Option.when(l.nonEmpty)(l))
      case (Reg.Kind.Choice(vs), false) =>
        val one = Opts.option[String](name, help)(using choice(vs)).map(v => Some(List(v)))
        if o.p.required then one else Opts.option[String](name, help)(using choice(vs)).map(v => List(v)).orNone
      case (_, true) =>
        if o.p.required then Opts.options[String](name, help).map(n => Some(n.toList))
        else Opts.options[String](name, help).orEmpty.map(l => Option.when(l.nonEmpty)(l))
      case _ =>
        if o.p.required then Opts.option[String](name, help).map(v => Some(List(v)))
        else Opts.option[String](name, help).map(List(_)).orNone
    tagged.map(_.map(name -> _))

  private def rawCommand(c: Reg.Cmd): Opts[Run] =
    val all: Opts[List[Option[(String, List[String])]]] = c.opts.toList.traverse(optsFor)
    Opts.subcommand(c.name, c.meta.path + (if c.meta.deprecated then " (deprecated)" else ""))(
      all.map(l => (w: Option[String], f: Format) => Actions.runRaw(w, f, c, l.flatten.toMap))
    )
```

Easy: combinators compose over data without any type trick (`traverse` over a `Vector`); the error messages come from the `Argument` we write; `Opts.env` is one line; `Command.parse(args, env)` made tests trivial. Fought back: Scala 3 wants `using` for the explicit `Argument` (context bounds), a `lazy val` for the 112-command tree is evaluated on every run; the library has no hidden or grouped subcommands (`Visibility` is for options only), so root help is our own text; errors always print the full usage line of the subcommand (30 options on one line); `--wiki` and `--format` work only before the command name; no completion at all.

Help, root (first lines; the whole file is `results/help-decline-root.txt`):

```
Usage: mwx [--wiki HOST] [--format json|table|csv] COMMAND [OPTIONS]

Global options:
  --wiki HOST          wiki host (default: $MWX_WIKI)
  --format FORMAT      json, table or csv (default json)
  --version            print the version
  --help               print this help

Tasks:
  export                     export query results to a store (duckdb or mariadb)
  report run                 run a report file
  ping                       build a request without sending it
  completion                 print a shell completion script (bash, zsh, fish)

Raw API commands: action (49)
  acquiretempusername        acquiretempusername
  ...
Raw API commands: list (35)
  query-allcategories        query+allcategories
  query-alldeletedrevisions  query+alldeletedrevisions
```

Help, one subcommand (`results/help-decline-sub.txt`):

```
Usage: mwx query-categorymembers [--title <string>] [--pageid <integer>] [--prop <ids|sortkey|sortkeyprefix|timestamp|title|type>]... [--namespace <string>]... [--type <file|page|subcat>]... [--continue <string>] [--limit <integer>] [--sort <sortkey|timestamp>] [--dir <asc|ascending|desc|descending|newer|older>] [--start <string>] [--end <string>] [--starthexsortkey <string>] [--endhexsortkey <string>] [--startsortkeyprefix <string>] [--endsortkeyprefix <string>] [--startsortkey <string>] [--endsortkey <string>]

query+categorymembers

Options and flags:
    --help
        Display this help text.
    --title <string>
        cmtitle: string
    --pageid <integer>
        cmpageid: integer
    --prop <ids|sortkey|sortkeyprefix|timestamp|title|type>
        cmprop: enum (repeatable or comma-separated)
    --namespace <string>
        cmnamespace: namespace (repeatable or comma-separated)
    --type <file|page|subcat>
        cmtype: enum (repeatable or comma-separated)
    --continue <string>
        cmcontinue: string
    --limit <integer>
        cmlimit: limit
    --sort <sortkey|timestamp>
  ...
    --startsortkey <string>
        [deprecated] cmstartsortkey: string (DEPRECATED)
```

Errors:

```
$ mwx query-categorymembers --type bogus      (exit 2; the line is followed by the usage of the command)
invalid value 'bogus'; choose one of file, page, subcat
$ mwx emailuser                               (exit 2)
Missing expected flag --target!
Missing expected flag --subject!
Missing expected flag --text!
$ mwx querry-allpages                         (exit 2; our did-you-mean, decline itself says "Unexpected argument")
mwx: unknown command 'querry-allpages'; did you mean query-allpages, query-allimages?; see 'mwx --help'
```

### 2.2 picocli (programmatic)

What was built: one `CommandSpec.wrapWithoutInspection(callable)` per module, with `OptionSpec.builder("--name")` for each option (type, `required`, `converters` for the choice check, `completionCandidates`, `splitRegex(",")` for lists). Root `--wiki` has `defaultValue("${env:MWX_WIKI}")`. Grouped root help through `usageMessage().sectionMap().put(SECTION_KEY_COMMAND_LIST, ...)`. `CommandLine.execute` returns 2 for bad input and 0 or the callable's value otherwise.

Raw-tier glue (lines 20 to 34 and 50 to 66 of `picoclicli/src/main/scala/mwx/Main.scala`):

```scala
  private def option(o: Reg.Opt): OptionSpec =
    val tags = (if o.p.deprecated then "[deprecated] " else "") + esc(o.help)
    val b = OptionSpec.builder("--" + o.option).description(tags).required(o.p.required)
    o.kind match
      case Reg.Kind.Flag => b.`type`(classOf[Boolean]).arity("0")
      case Reg.Kind.Num => b.`type`(classOf[java.lang.Long]).paramLabel("<n>")
      case Reg.Kind.Choice(vs) =>
        b.converters(choice(vs)).completionCandidates(vs.asJava).paramLabel(vs.mkString("|"))
        if o.p.multi then b.`type`(classOf[JList[?]]).auxiliaryTypes(classOf[String]).splitRegex(",")
        else b.`type`(classOf[String])
      case Reg.Kind.Str =>
        if o.p.multi then b.`type`(classOf[JList[?]]).auxiliaryTypes(classOf[String]).splitRegex(",").paramLabel("<value>")
        else b.`type`(classOf[String]).paramLabel("<value>")
    b.build()

  ...
  private def raw(c: Reg.Cmd): CommandSpec =
    val spec = task(c.name, c.meta.path + (if c.meta.deprecated then " (deprecated)" else "")) { s =>
      val typed = c.opts.flatMap { o =>
        val v = s.findOption("--" + o.option).getValue[Any]()
        o.kind match
          case Reg.Kind.Flag => Option.when(v == true)(o.option -> List("1"))
          case _ =>
            v match
              case null => None
              case l: JList[?] => Option.when(!l.isEmpty)(o.option -> l.asScala.map(_.toString).toList)
              case x => Some(o.option -> List(x.toString))
      }.toMap
      Actions.runRaw(wikiOf(s), formatOf(s), c, typed)
    }
    c.opts.foreach(o => spec.addOption(option(o)))
    spec

```

Easy: this is the most direct data-driven model of the three, with the least code per concern; completion with enumeration values, did-you-mean (`Did you mean: mwx query-allpages or ...`), exit status 2 and the environment default are all library behaviour. Fought back: `type` and `export` are Scala 3 keywords (backticks and renaming); builder methods return Java types (`java.util.List`, boxed `Long`); `description` strings are format strings (`%` must be doubled); options sort alphabetically by default (`sortOptions(false)` fixes it); `--help` is not inherited by subcommands (declared per spec); a long enumeration makes the synopsis wrap in the middle of a word; the generated bash script is 5980 lines; no grouping of subcommands without the custom renderer.

Help, root (`results/help-pico-root.txt`):

```
Usage: mwx [--wiki HOST] [--format json|table|csv] COMMAND [OPTIONS]
MediaWiki API explorer
      --format=json|table|csv
                    json, table or csv
  -h, --help        Show this help message and exit.
  -V, --version     Print version information and exit.
      --wiki=HOST   wiki host (default: $MWX_WIKI)

Commands:

Tasks:
  export                     export query results to a store (duckdb or mariadb)
  report run                 run a report file
  ping                       build a request without sending it
  completion                 print a shell completion script (bash, zsh, fish)

  ...
```

Help, one subcommand (`results/help-pico-sub.txt`, from line 14):

```
                                 [--endsortkeyprefix=<value>]
                                 [--startsortkey=<value>] [--endsortkey=<value>]
query+categorymembers
  -h, --help                 Show this help message and exit.
      --title=<value>        cmtitle: string
      --pageid=<n>           cmpageid: integer
      --prop=ids|sortkey|sortkeyprefix|timestamp|title|type[,
        ids|sortkey|sortkeyprefix|timestamp|title|type...]
                             cmprop: enum (repeatable or comma-separated)
      --namespace=<value>[,<value>...]
                             cmnamespace: namespace (repeatable or
                               comma-separated)
      --type=file|page|subcat[,file|page|subcat...]
                             cmtype: enum (repeatable or comma-separated)
      --continue=<value>     cmcontinue: string
      --limit=<n>            cmlimit: limit
  ...
```

Errors:

```
$ mwx query-categorymembers --type bogus      (exit 2; followed by the usage)
Invalid value for option '--type' (file|page|subcat): invalid value 'bogus'; choose one of file, page, subcat
$ mwx emailuser                               (exit 2)
Missing required options: '--target=<value>', '--subject=<value>', '--text=<value>'
$ mwx querry-allpages                         (exit 2)
Unmatched argument at index 0: 'querry-allpages'
Did you mean: mwx query-allpages or mwx query-allimages or mwx query-allmessages?
```

### 2.3 case-app

What was built, and which way: **a `Parser` built by hand at run time, not generated case classes.** Each option becomes an `Argument[Any]` (an `Arg` with name, value description and help message plus an `ArgParser`), the arguments are chained with `ConsParser` into a type-erased `Parser[Tuple]`, a `Help[Tuple](args = parser.args)` is built from it, and a `Command[Tuple]` subclass per module supplies name, group, completer and `run`. The 112 commands are the `commands` of a `CommandsEntryPoint`. The three task commands use ordinary derived case classes (the idiomatic form), with an enumeration `Store` given an `ArgParser`. This worked at the first compile and is not in the documentation (the docs show only derivation).

Raw-tier glue (lines 43 to 83 of `caseappcli/src/main/scala/mwx/Main.scala`):

```scala
      case Reg.Kind.Choice(vs) => vs.mkString("|")
      case Reg.Kind.Num        => "n"
      case _                   => "value"
    val arg = Arg(Name(o.option), Nil, Some(ValueDescription(desc)), Some(HelpMessage(msg)), false, o.kind == Reg.Kind.Flag)
    o.kind match
      case Reg.Kind.Flag =>
        Argument[Boolean](arg, ArgParser.boolean, () => Some(false)).asInstanceOf[Argument[Any]]
      case _ =>
        val default: () => Option[List[String]] = if o.p.required then () => None else () => Some(Nil)
        Argument[List[String]](arg, valueParser(o), default).asInstanceOf[Argument[Any]]

  private def parserOf(opts: Vector[Reg.Opt]): Parser[Tuple] =
    opts.foldLeft(Parser.nil: Parser[Tuple]) { (tail, o) =>
      ConsParser[Any, Tuple](argument(o), tail).asInstanceOf[Parser[Tuple]]
    }

  final class RawCommand(c: Reg.Cmd, p: Parser[Tuple], h: Help[Tuple]) extends Command[Tuple]()(using p, h):
    override def name = c.name
    override def group = c.group
    override def helpFormat = HelpFormat.default(false)
    override def hidden = false
    private val enums: Map[String, Vector[String]] =
      c.opts.collect { case o @ Reg.Opt(_, _, Reg.Kind.Choice(vs)) => o.option -> vs }.toMap
    override def completer: Completer[Tuple] =
      super.completer.completeOptionValue { (arg, prefix, _, _) =>
        enums.get(arg.name.name).map(_.filter(_.startsWith(prefix)).map(v => CompletionItem(v)).toList)
      }
    override def error(message: Error): Nothing = fail(message.message)
    def run(options: Tuple, remaining: RemainingArgs): Unit =
      val typed = options.productIterator.toList.reverse.zip(c.opts).collect {
        case (true, o)                          => o.option -> List("1")
        case (l: List[?], o) if l.nonEmpty => o.option -> l.map(_.toString)
      }.toMap
      sys.exit(Actions.runRaw(wiki, format, c, typed))

  private lazy val raw: Seq[Command[?]] = Reg.all.map { c =>
    val parser = parserOf(c.opts)
    val help = Help[Tuple](args = parser.args, progName = c.name, helpMessage = Some(HelpMessage(c.meta.path + (if c.meta.deprecated then " (deprecated)" else ""))))
    new RawCommand(c, parser, help)
  }

```

The generated-class variant was also built to settle the survey's claim U13: `scripts/gen-caseapp-classes.py` writes one annotated case class and one `Command` object per module (1805 lines for 112 modules, 904 fields). Compile time of that project alone is 21 s (the hand-built CLI layer: 5 s), the output is 450 class files and 5.9 MB (hand-built: 144 KB). It compiled without error, with names derived from the field names; it was not made into a full CLI. The registry-as-data design survives only as the generator's input.

Easy: grouped root help (`Command.group`, rendered as `action commands:`, `prop commands:`, ...), completion for three shells with no code, aliases and nested names (`names = List(List("report","run"))`). Fought back: no global options before the command (`--wiki` and `--format` are stripped by hand, so they do not appear in the help or in completion); no environment fallback; default exit status 1 for errors and 0 for an unknown command (both overridden); colours on by default (`HelpFormat.default(false)` in five places); required-option errors list several lines with no usage; flags need a default of `Some(false)` or they are "required"; a `Command` without `completeOptionValue` completes no values. The tuple comes out in reverse order (`productIterator.toList.reverse`).

Help, root (`results/help-caseapp-root.txt`):

```
Usage: mwx <COMMAND>
MediaWiki API explorer

action commands:
  acquiretempusername       acquiretempusername
  block                     block
  changeauthenticationdata  changeauthenticationdata
  changecontentmodel        changecontentmodel
  checktoken                checktoken
  clearhasmsg               clearhasmsg
  clientlogin               clientlogin
  compare                   compare
  ...
```

Help, one subcommand (`results/help-caseapp-sub.txt`):

```
Usage: mwx query-categorymembers [options]
query+categorymembers

Help options:
  --usage            Print usage and exit
  -h, -help, --help  Print help message and exit

Other options:
  --endsortkey value                             [deprecated] cmendsortkey: string (DEPRECATED)
  --startsortkey value                           [deprecated] cmstartsortkey: string (DEPRECATED)
  --endsortkeyprefix value                       cmendsortkeyprefix: string
  --startsortkeyprefix value                     cmstartsortkeyprefix: string
  --endhexsortkey value                          cmendhexsortkey: string
  --starthexsortkey value                        cmstarthexsortkey: string
  --end value                                    cmend: timestamp
  --start value                                  cmstart: timestamp
  ...
```

Errors:

```
$ mwx query-categorymembers --type bogus      (exit 2 after our override; library: exit 1)
mwx: Argument --type: invalid value 'bogus'; choose one of file, page, subcat
$ mwx emailuser                               (exit 2)
mwx: Required option --text not specified
Required option --subject not specified
Required option --target not specified
$ mwx querry-allpages                         (exit 2; the library would print the root help and exit 0)
mwx: unknown command 'querry-allpages'; did you mean query-allpages, query-allimages?; see 'mwx --help'
```

### 2.4 Dependency sets (managed runtime classpath; sizes in bytes)

Common to all (core): scala-library 9823422, sttp client4 core 1215241, sttp (two more `core_3` jars) 663835 and 68409, ws 60238, geny 102389, ujson 266130, upack 142832, upickle 143680 and 11721, upickle-core 354512, upickle-implicits 332386, json-common 10365, scala3-library 344.

```
decline adds:
  7123338  cats-core_3-2.13.0.jar
  1592447  cats-kernel_3-2.13.0.jar
  464180  decline_3-2.6.2.jar
picocli adds:
  417640  picocli-4.7.7.jar
case-app adds:
  838227  case-app_3-2.2.0.jar
   49097  case-app-annotations_3-2.2.0.jar
  115781  sourcecode_3-0.4.4.jar
```

cats is the only large addition (8.7 MB across two jars); shapeless is not there for case-app.

### 2.5 Shell completion, tested

Bash was tested without a terminal by sourcing the script, setting `COMP_WORDS`, `COMP_CWORD`, `COMP_LINE` and `COMP_POINT`, and calling the completion function (`scripts/test-bash-completion.sh LIB`). Results are the same for the three:

| Input | decline (own script) | picocli (own `AutoComplete`) | case-app (`complete bash-v1` protocol) |
|---|---|---|---|
| `mwx query-cate<TAB>` | query-categories, query-categoryinfo, query-categorymembers | the same three | the same three, each with ` -- {description}` appended to the candidate text |
| `mwx query-categorymembers --ty<TAB>` | `--type` | `--type` | `--type` |
| `mwx query-categorymembers --type fi<TAB>` | `file` | `file` | `file` (needs the hook) |
| `mwx query-categorymembers --dir a<TAB>` | `asc ascending` | `asc ascending` | `asc ascending` |
| `mwx --format t<TAB>` | `table` | `table` | file names (global options are not known to the protocol) |

Zsh and fish scripts were generated (`comp/`) but not executed: neither shell is installed here and nothing may be installed. Sizes: decline bash 38 KB, zsh 35 KB, fish 101 KB (static word lists, one line per option); picocli bash 192 KB (5980 lines), zsh the same script behind `bashcompinit`, fish our generator; case-app bash 153 bytes, zsh 89 bytes, fish 109 bytes (all call `mwx complete ...` at every TAB: 8 ms in a native image, 485 ms on the JVM). case-app's candidate text with the description appended is what the bash-v1 format printed for items that have a description; whether the shell inserts it was not checked.

## 3. GraalVM native-image

Distribution: GraalVM Community 25.6.5.1 (JDK 25.0.5.1), downloaded to `{WORK}/tools/graalvm`, sha256 checked against the published file; `native-image --version` prints `native-image 25.0.5.1 2026-11-17`. Fat jars come from sbt-assembly (`sbt assembly`). Command (one script, `scripts/native-build.sh LIB [extra options]`):

```
native-image --no-fallback -jar {WORK}/{LIB}/target/scala-3.9.0/mwx-{LIB}.jar -o native/mwx-{LIB} -J--sun-misc-unsafe-memory-access=allow
```

(`--no-fallback` only prints a deprecation warning in this version and has no effect.) No `reflect-config`, `resource-config`, tracing agent, `--initialize-at-build-time` or `--initialize-at-run-time` was used or needed by any of the three.

| | decline | picocli | case-app |
|---|---|---|---|
| Built without hand-written configuration | yes | yes, after one source change | yes |
| Build time (12 cores, peak build RSS about 1.9 GB) | 64 s | 67 s | 61 s |
| Binary | 21.9 MiB | 21.9 MiB | 21.8 MiB |
| Output equal to the JVM run on 19 invocations (`scripts/compare.sh`) | yes | yes | yes |

Native start-up and memory (median of 10 runs, `scripts/measure.sh`; `ping` constructs `Wiki("example.org")` and a request without sending it, so the HTTP backend classes are in the image):

| Prototype | Invocation | Median of 10 | Peak RSS |
|---|---|---|---|
| native-declinecli | `--help` | 4 ms | 13440 KB |
| native-declinecli | `query-categorymembers --help` | 8 ms | 17664 KB |
| native-declinecli | `query-categorymembers --title Category:X --prop ids,title --limit 5` | 9 ms | 17792 KB |
| native-declinecli | `ping` | 9 ms | 22272 KB |
| native-picoclicli | `--help` | 12 ms | 21504 KB |
| native-picoclicli | `query-categorymembers --help` | 12 ms | 21632 KB |
| native-picoclicli | `query-categorymembers --title Category:X --prop ids,title --limit 5` | 11 ms | 19584 KB |
| native-picoclicli | `ping` | 12 ms | 23936 KB |
| native-caseappcli | `--help` | 8 ms | 17792 KB |
| native-caseappcli | `query-categorymembers --help` | 8 ms | 17536 KB |
| native-caseappcli | `query-categorymembers --title Category:X --prop ids,title --limit 5` | 5 ms | 14976 KB |
| native-caseappcli | `ping` | 7 ms | 19840 KB |

JVM for comparison:

| Prototype | Invocation | Median of 10 | Peak RSS |
|---|---|---|---|
| jvm-decline | `--help` | 310.5 ms | 87992 KB |
| jvm-decline | `query-categorymembers --help` | 623 ms | 135712 KB |
| jvm-decline | `query-categorymembers --title Category:X --prop ids,title --limit 5` | 538 ms | 145300 KB |
| jvm-decline | `ping` | 1101 ms | 156032 KB |
| jvm-pico | `--help` | 525.5 ms | 97984 KB |
| jvm-pico | `query-categorymembers --help` | 454.5 ms | 95760 KB |
| jvm-pico | `query-categorymembers --title Category:X --prop ids,title --limit 5` | 399.5 ms | 98644 KB |
| jvm-pico | `ping` | 1147.5 ms | 141176 KB |
| jvm-caseapp | `--help` | 485.5 ms | 92300 KB |
| jvm-caseapp | `query-categorymembers --help` | 489 ms | 94772 KB |
| jvm-caseapp | `query-categorymembers --title Category:X --prop ids,title --limit 5` | 436.5 ms | 91252 KB |
| jvm-caseapp | `ping` | 1017 ms | 125180 KB |

(`ping` is slow on the JVM, 1.0 to 1.1 s for all three, because constructing the `Wiki` loads the sttp HTTP backend and upickle; native: 7 to 12 ms.)

What mattered:

- **picocli**: the first build succeeded but the binary failed at run time with `AutoHelpMixin is not a command: it has no @Command, @Option ...`. The cause is `mixinStandardHelpOptions(true)` on the programmatic root spec, which creates the annotated mixin class by reflection. Replacing it by two hand-declared options (`-h/--help` with `usageHelp(true)`, `-V/--version` with `versionHelp(true)`, as already done for subcommands) fixes it; no configuration file. The rest of the programmatic API (`OptionSpec.builder`, lambdas, `Class.forName` of constant strings in the built-in converters) needed nothing, including `AutoComplete.bash` at run time.
- **decline and case-app (and any Scala 3 program)**: the JDK 25 runtime prints four `WARNING: ... sun.misc.Unsafe::objectFieldOffset has been called by scala.runtime.LazyVals$` lines on stderr when the first `lazy val` of an object is evaluated (decline: every raw command; case-app: `ping`). It changes no output on stdout and the exit status, but it breaks scripts that read stderr. The builder option `-J--sun-misc-unsafe-memory-access=allow` removes it (tested; `--initialize-at-build-time=scala.runtime.LazyVals` did not, and a run-time `-D` property did not). The warning is Scala 3 plus JDK 25, not the CLI library.
- **`core`**: sttp's HttpClient backend, upickle, `System.Logger` and named tuples caused no native-image error, warning or missing resource in any of the three; `mwx ping` runs in the image and prints the same line as on the JVM. This is separate from the CLI libraries (all three builds contain the same core).
- Warnings that matter: none about reflection or resources. The only build warnings are the two deprecation notes for `--no-fallback`/`FallbackThreshold`.

## 4. Scala Native

`clang` is not installed (checked `clang`, `clang-14`, `clang-18`, `llvm-config`), so no Scala Native binary could be linked. What was done instead, in `native-variant/` (a separate sbt build; `prepare.sh` builds it from the same sources):

- The registry is read from `registry.json` (written by the JVM, `common/runMain mwx.Dump registry.json`; 112 modules, path of the file in `MWX_REGISTRY`) by a replacement `Reg.scala` of 52 lines, with no dependency on `core`; `ping` is a stub.
- Scala Native version: **0.5.13** (latest on Maven Central; its compiler plugin `nscplugin_3.9.0` exists for Scala 3.9.0).
- decline 2.6.2 (`decline_native0.5_3`, published 2026-04-04) and case-app 2.2.0 (`case-app_native0.5_3`, published 2026-11-03) both resolve for Native 0.5 on Scala 3.9.0. The decline `Main.scala` and the case-app `Main.scala` (including the hand-built parser) compile to NIR **unchanged**: 15 s and 5 s, no error.
- `sbt declinenative/nativeLink` stops at once with: `'clang' not found in PATH or via 'LLVM_BIN' environment variable.` So link time, binary size and start-up are not measured. picocli has no Scala Native artifact (it is a Java library); it was not tried.

Missing for the rest: a clang toolchain; with it, `sbt "declinenative/nativeLink"` in `native-variant/` should be the next step.

## 5. Claims from the survey, settled

The full tables (every `?` of the survey's section 3, and U1 to U25, 31 footnotes, each with a URL) are in [2026-12-01-cli-survey-corrections.md](2026-12-01-cli-survey-corrections.md); they were settled by reading the documentation, the source at the released tag, the POMs and Maven Central. The ones about the three libraries, with what the prototypes added:

| Claim | Verdict | Evidence |
|---|---|---|
| decline: hidden options and subcommands, help grouping (U7, U8) | Options only (`Visibility.Normal`/`Partial`); no hidden or grouped subcommands; own root help needed | https://github.com/bkirwi/decline/blob/v2.6.2/core/shared/src/main/scala/com/monovore/decline/Visibility.scala ; built here |
| decline: `Command.parse(args, env)` (U10) | Confirmed: `parse(args: Seq[String], env: Map[String,String] = Map.empty): Either[Help, A]` | https://github.com/bkirwi/decline/blob/v2.6.2/core/shared/src/main/scala/com/monovore/decline/opts.scala ; used here |
| decline: `Opts.env` | Confirmed; works with `orElse`; help gets an "Environment Variables:" section | same file ; used here |
| decline: completion support (U4) | None in the library or docs | https://github.com/bkirwi/decline ; built our own |
| decline: dependency set (U9) | `cats-core` (+ `cats-kernel`) only; `decline-effect` adds `cats-effect`; no `decline-enumeratum` | https://repo1.maven.org/maven2/com/monovore/decline_3/2.6.2/decline_3-2.6.2.pom ; classpath listing above |
| decline: GraalVM (U5) | Builds and runs with no configuration | built here |
| picocli: grouping 100+ subcommands (U17) | No built-in grouping; a custom renderer for `SECTION_KEY_COMMAND_LIST` works | https://github.com/remkop/picocli/blob/v4.7.7/docs/index.adoc ; built here |
| picocli: env fallback (U20) | `defaultValue = "${env:X}"` and `IDefaultValueProvider`; `fallbackValue` is something else; `${env:X}` worked here | same document ; built here |
| picocli: fish completion | Not released; open pull request in the 4.8 milestone | https://github.com/remkop/picocli/pull/2463 |
| picocli: GraalVM for programmatic `CommandSpec` (U19) | No statement in the docs; works without configuration except `mixinStandardHelpOptions(true)`, which fails at run time | built here |
| picocli: releases since 4.7.7, 5.x | No release since 2025-04-19; 4.7.8 milestone open; no 5.x | https://api.github.com/repos/remkop/picocli/milestones?state=open |
| case-app: options without a case class (U13) | Possible and working with a hand-built `Parser`; undocumented | https://github.com/alexarchambault/case-app/blob/v2.2.0/core/shared/src/main/scala-3/caseapp/core/parser/ParserOps.scala ; built here |
| case-app: completion per shell, enum values | bash, zsh, fish through `complete {shell}-v1`; enum values only through `completeOptionValue` | https://github.com/alexarchambault/case-app/blob/v2.2.0/core/shared/src/main/scala/caseapp/core/app/CommandsEntryPoint.scala ; bash tested here |
| case-app: env vars | None | source above |
| case-app: exit codes (U15) | Errors exit 1; unknown command prints the root help and exits 0; help exits 0 | https://github.com/alexarchambault/case-app/blob/v2.2.0/core/shared/src/main/scala/caseapp/core/app/CaseApp.scala ; seen here |
| case-app: Scala CLI uses it (U14) | Yes: Scala CLI 1.19.0 `ScalaCliCommands extends CommandsEntryPoint`, completion on, command groups | https://github.com/VirtusLab/scala-cli/blob/v1.19.0/modules/cli/src/main/scala/scala/cli/ScalaCliCommands.scala |
| case-app: compile cost of 112 derived classes (U13) | 21 s and 5.9 MB of classes for 1805 generated lines, against 5 s and 144 KB hand-built | built here |
| case-app: shapeless (survey table) | Not a dependency of the Scala 3 build | classpath listing above |

## 6. Still unverified

- Zsh and fish completion scripts were generated for all three libraries but not executed (no zsh or fish installed).
- Scala Native: no link, size or start-up (no clang). picocli on Scala Native was not tried.
- case-app bash-v1 descriptions: whether the shell inserts the " -- description" text was not tried in an interactive shell.
- Measurements are one machine and one run set (median of 10); JVM numbers include JIT warm-up variance (the decline `--help` is faster only because its root help does not build the parser).
- Behaviour on Windows and macOS, GraalVM with other versions, and with `decline-effect` were not examined.
- Sensitive and token parameters are read from `MWX_{WIRE-NAME}` and shown as `<redacted>`, but the per-command help does not list them (not implemented in any of the three).
- Unknown commands: decline's own error text is only reached through our did-you-mean wrapper.

## 7. Re-running everything

Layout of `{WORK}`: `lib/` (the library sources, from `git archive 9923555`), `build.sbt` (projects `core`, `common`, `declinecli`, `picoclicli`, `caseappcli`, `caseappgen`), `core-build/` (target dir for core), `common/src/main/scala/mwx/` (shared code), one directory per prototype with `src/main/scala/mwx/Main.scala`, `caseappgen/` (generated case classes), `native-variant/` (Scala Native check), `scripts/`, `run/{decline,pico,caseapp}/mwx` (launchers of the jars), `comp/` (completion scripts), `results/`, `native/`, `tools/graalvm/`, `registry.json`.

```
cd {WORK}
sbt assembly                                     # mwx-{declinecli,picoclicli,caseappcli}.jar under {lib}/target/scala-3.9.0/
sbt "common/runMain mwx.Dump registry.json"      # statistics and the JSON dump
for l in decline pico caseapp; do run/$l/mwx completion bash > comp/$l.bash; done   # case-app: `completions bash`
scripts/test-bash-completion.sh decline          # also pico, caseapp
scripts/measure.sh LABEL java -jar declinecli/target/scala-3.9.0/mwx-declinecli.jar
scripts/native-build.sh declinecli -J--sun-misc-unsafe-memory-access=allow   # also picoclicli, caseappcli
scripts/compare.sh declinecli                    # JVM against native, 19 invocations
scripts/measure.sh native-declinecli native/mwx-declinecli
python3 scripts/gen-caseapp-classes.py registry.json caseappgen/src/main/scala/mwxgen/Generated.scala && sbt caseappgen/clean caseappgen/compile
native-variant/prepare.sh && (cd native-variant && sbt declinenative/compile caseappnative/compile)   # needs MWX_REGISTRY at run time; nativeLink needs clang
```

The GraalVM archive comes from the project's releases page (`graal-25.6.5.1`, file `graalvm-community-jdk-25i6-25.0.5.1_linux-x64_bin.tar.gz`) and is unpacked into `tools/graalvm`. Prototype sources, scripts and results are kept in the work directory.
