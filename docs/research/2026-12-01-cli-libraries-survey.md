# CLI libraries for Scala 3: survey (1 December 2026)

**Superseded in part.** A later reading of the sources settled every `?` cell and the 25 unverified claims — see [2026-12-01-cli-survey-corrections.md](2026-12-01-cli-survey-corrections.md), which corrects several cells below (Scallop has no Scala Native artifact for Scala 3; case-app's Scala 3 core has no shapeless; decline and picocli have no grouped subcommands) — and the three shortlisted libraries were built and measured, including GraalVM native images: [2026-12-01-cli-prototypes-report.md](2026-12-01-cli-prototypes-report.md).

**Status:** background for the command-line front end described in the architecture design
("Later modules", "Explorer, snippets and reports"). Nothing here is decided or scheduled. The
tool it is judged against: about 110 subcommands, one per API module, whose options, types and
enumeration values exist as data in the generated module registry, plus about ten hand-written
task commands; wanted are grouped help, shell completion including enumeration values, a native
binary (GraalVM first, possibly Scala Native later), few dependencies, environment-variable
fallbacks and a confirmation prompt. Twenty-five claims could not be verified from a primary
source and are listed in section 6; in particular no source states how any of the Scala libraries
behaves under GraalVM native-image, so a real build is needed before choosing.

Method: versions and dates come from `maven-metadata.xml` on repo1.maven.org (field `lastUpdated`) and, where noted, GitHub release lists. Feature claims come from READMEs and docs pages. A claim that no page confirmed is marked **[U#]** and listed in section 6. "Not covered on the page" means the page I read was silent, not that the feature is absent.

## 0. Versions at a glance

| Library | Latest | Date | Source |
|---|---|---|---|
| scopt | 4.2.0 | 2026-10-05 (previous: 4.1.0, 2022-07-02) | https://repo1.maven.org/maven2/com/github/scopt/scopt_3/maven-metadata.xml , https://api.github.com/repos/scopt/scopt/releases |
| decline | 2.6.2 | 2026-04-04 (previous 2.5.0, 2025-01-05) | https://repo1.maven.org/maven2/com/monovore/decline_3/maven-metadata.xml |
| mainargs | 0.7.8 | 2025-12-26 (0.7.7 2025-10-23; 0.7.6 2024-10-11) | https://api.github.com/repos/com-lihaoyi/mainargs/releases |
| case-app | 2.2.0 | 2026-11-03 (2.1.1 2026-09-30; 2.1.0 2025-08-11) | https://api.github.com/repos/alexarchambault/case-app/releases |
| zio-cli | 0.8.3 | 2026-11-23 (0.8.2 2026-08-13; 0.8.1 2026-05-11; 0.8.0 2026-02-24) | https://repo1.maven.org/maven2/dev/zio/zio-cli_3/maven-metadata.xml |
| picocli | 4.7.7 | 2025-04-19 (4.7.6 2024-05-07) | https://repo1.maven.org/maven2/info/picocli/picocli/maven-metadata.xml |
| Scallop | 6.0.1 | 2026-10-05 (6.0.0 2025-11-30; 5.3.0 2025-11-14; 5.2.0 2024-12-07) | https://repo1.maven.org/maven2/org/rogach/scallop_3/maven-metadata.xml , https://index.scala-lang.org/scallop/scallop |
| clist | 3.5.1 | 2019-06-11. **Unmaintained**, Scala 2.11-2.13 only | https://repo1.maven.org/maven2/org/backuity/clist/clist-core_2.13/maven-metadata.xml , https://scaladex.scala-lang.org/backuity/clist |
| cue4s | 0.0.13 | 2026-06-24 | https://repo1.maven.org/maven2/tech/neander/cue4s_3/maven-metadata.xml |
| layoutz (Scala) | 0.8.0 **[U1]** | 2026-07-12 | https://repo1.maven.org/maven2/xyz/matthieucourt/layoutz_3/maven-metadata.xml |
| JLine | 4.7.1 **[U2]** | 2026-11-26 | https://repo1.maven.org/maven2/org/jline/jline/maven-metadata.xml |

Maintenance signal:
- Active, with releases within the last 3 months: scopt, case-app, zio-cli, Scallop.
- Slow but alive: decline (releases roughly yearly, last April 2026), mainargs (two releases in 2025, none since December).
- Stale: picocli (no release for 19 months; I did not check whether a 5.x line is in progress).
- Unmaintained: clist (last release 2019, no Scala 3).
- scopt had a four-year gap (2022 to 2026) and then 4.2.0 with a new Scala 3.9 and JDK 17 floor.

## 1. Per-library findings

### scopt 4.2.0
- a) Model: builder API, `OParser.builder[Config]`, `OParser.sequence(opt, arg, cmd, ...)`; also a mutable `OptionParser`. No derivation. Because the parser is a plain value built from `Seq`s of `opt[A]` and `cmd`, building it from run-time data is feasible. The type parameter `A` of `Read[A]` is the catch: a registry of untyped metadata would use `opt[String]`/`Seq[String]` everywhere and keep values in a `Map[String, ...]` config. https://github.com/scopt/scopt
- b) Subcommands: `cmd("x").children(...)`, nestable. Commands must come first at their level. `.hidden()` exists on options; `note()` adds help text. There are no groups or aliases that I could confirm, and help is one flat usage text. **[U3]** https://github.com/scopt/scopt
- c) Completion: not mentioned in the README. **[U4]**
- d) Platforms: Scala 3 on JVM; the README table gives Scala.js 1.x and Native 0.4.x. Scaladex also lists Native 0.5. **4.2+ needs Scala 3.9+ and JDK 17** (this repository is on 3.9.0, so it fits). A user forum thread confirms scopt works on Native when the dependency is declared with `::` (cross-version). https://index.scala-lang.org/scopt/scopt , https://users.scala-lang.org/t/unknown-type-scopt-oparser-when-compiling-to-native-is-scopt-enabled-for-scala-native/12006 . GraalVM: not documented. **[U5]**
- e) Dependencies: none listed. **[U6]**
- f) Env vars: not mentioned. `.required()`, `.unbounded()`, `.validate`, `checkConfig`, `valueName` exist; `OParser.runParser` returns `(Option[Config], List[OEffect])` so help and error output can be intercepted. Exit codes are the caller's job (`terminate` can be overridden).
- g) Interactive: none.
- h) Notable users: not verified.

### decline 2.6.2 (+ decline-effect)
- a) Model: applicative combinators (`Opts.option`, `Opts.flag`, `Opts.subcommand`, `mapN`), inspired by optparse-applicative, built on cats. Run-time construction is possible: `Opts` values compose with `traverse`/`sequence`, and `Opts.options`, `Opts.arguments`, `Opts.flags` give repeatable inputs. An untyped registry would mean one `Opts[(String, Value)]` per option, `.orNone`, and a final merge into a `Map`. That is cheap to write but you must use cats syntax. https://ben.kirw.in/decline/ , https://raw.githubusercontent.com/bkirwi/decline/main/core/shared/src/main/scala/com/monovore/decline/opts.scala
- b) Subcommands: `Opts.subcommand(name, help)(opts)`, `Opts.subcommands(head, tail*)`, nestable (docs page "Structuring a complex CLI"). The source has `Visibility` and `Help.scala`/`HelpFormat.scala`/`Theme.scala`; whether it has hidden options or groups is not confirmed. **[U7]** Help scaling to 110 commands is not documented. **[U8]**
- c) Completion: not found in README or docs. **[U4]**
- d) Platforms: Scaladex lists Scala 3, 2.13, 2.12; Scala.js 1.x; **Native 0.5 and 0.4**. A "Scala.js and Scala Native" guide exists on the docs site. https://index.scala-lang.org/bkirwi/decline . GraalVM: pure Scala with no reflection in the core, so it should work, but I found no statement. **[U5]**
- e) Dependencies: cats (core). `decline-effect` adds cats-effect/fs2 (`CommandIOApp`), and you can avoid it by using only `decline` core with `Command.parse(args, env)`. Companion modules `decline-refined` and `decline-enumeratum` exist (I did not confirm them from a page this session). **[U9]**
- f) Env vars: `Opts.env[A: Argument](name, help, metavar)` is in the source, so a credential can be read from the environment (`Opts.option(...) orElse Opts.env(...)`). Defaults via `withDefault`, required by default, repeatable via `Opts.options`. Validation through `Argument` and `mapValidated`; error and usage text are generated. The `Command.parse(args, env)` signature lets tests pass an env map. **[U10]**
- g) Interactive: none.
- h) Cadence: 2.3.0 June 2022, 2.4.x late 2022, 2.5.0 Jan 2025, 2.6.0 to 2.6.2 by April 2026. The GitHub releases page stopped at 2.2.0 (Dec 2021), so Maven Central is the better signal. Typelevel project.

### mainargs 0.7.8
- a) Model: derivation from `@main` methods and case classes, with `@arg` annotations. https://github.com/com-lihaoyi/mainargs . Run-time construction: `ParserForMethods(mains: MethodMains[B])` and `ParserForClass(main: MainData[T, Any], companion)` have public constructors, and `MainData` and `ArgSig` are public data classes, so a hand-built `MainData` with `invoke0` closures is plausible. The README and `Parser.scala` do not show how, so this is "partly" and would be reading source. **[U11]** https://github.com/com-lihaoyi/mainargs/blob/master/mainargs/src/Parser.scala
- b) Subcommands: several `@main` methods in one object become subcommands (one level). No nesting, grouping or aliases that I could confirm; `@arg(hidden = true)` exists. The help parameters are `totalWidth`, `docsOnNewLine` and `sorted`. A sorted flat list of 110 commands is the likely result.
- c) Completion: none found.
- d) Platforms: Scala 3 (3.3.1+), 2.13, 2.12; Scala.js 1.x; **Native 0.5 and 0.4**. https://index.scala-lang.org/com-lihaoyi/mainargs . GraalVM: README silent. **[U5]**
- e) Dependencies: none ("dependency-free").
- f) Env vars: not covered on the README page. **[U12]** `Seq[T]` options are repeatable, `allowRepeats` is a flag, and `TokensReader` supports custom types. Defaults come from method defaults. Runners: `runOrExit`, `runOrThrow`, `runEither`, `runRaw`.
- g) Interactive: none.
- h) Used by Mill (README says so; I did not re-read it). 0.7.x line; last release Dec 2025.

### case-app 2.2.0
- a) Model: derivation from case classes (`CaseApp[Options]`, `Command[T]`), with annotations `@Name`, `@HelpMessage`, `@Group`, `@Hidden`, `@Tag`, `@ValueDescription`. `Parser.derive` yields a parser that can be modified. No documented way to define options without a case class. https://github.com/alexarchambault/case-app , https://raw.githubusercontent.com/alexarchambault/case-app/main/docs/pages/help.md . Generating 110 case classes as source is the "pain" case: doable by codegen, but 110 classes with 5-60 fields each is a lot of compiled code, and derivation is slow to compile. **[U13]**
- b) Subcommands: `CommandsEntryPoint` with a `commands` list; multi-word names (`List("command","one")`) give nesting; several `names` give aliases; `def hidden` hides a command; `def group` groups commands in the help listing, ordered by `sortedCommandGroups`. Options can be grouped with `@Group`; `@Hidden` with `hasFullHelp = true` gives `--full-help`. This is the best grouping story among the Scala libraries. https://raw.githubusercontent.com/alexarchambault/case-app/main/docs/pages/commands.md
- c) Completion: built in (`completion.md`). A `complete` command and a `completions install` command; the examples use the `zsh-v1` format; README says bash, zsh and fish. Values are completed by overriding `completer.completeOptionValue` (dynamic, run-time callback into the program, not a pre-generated list). Whether enum values complete automatically is not stated. https://raw.githubusercontent.com/alexarchambault/case-app/main/docs/pages/completion.md . This is the same machinery Scala CLI offers, but I could not confirm Scala CLI uses it. **[U14]**
- d) Platforms: JVM Scala 2.12, 2.13, 3; **Scala.js and Scala Native are Scala 3 only** (Native 0.5.12 and Scala.js 1.22.0 on Scaladex). https://index.scala-lang.org/alexarchambault/case-app . GraalVM: not mentioned. **[U5]**
- e) Dependencies: Scaladex lists `data-class` 0.2.11, `sourcecode` 0.4.4, `shapeless` 2.3.13 (on the Scala 3 build too), and cats-effect 3.7.1 for the optional `case-app-cats-effect` module only. Core pulls in shapeless: small, but not "none".
- f) Env vars: not covered. **[U12]** Defaults come from the case-class defaults, `Option[T]` and `List[T]` for optional and repeated, `Either`-style error messages, exit code 1 on error (by the `CaseApp` implementation; **[U15]**).
- g) Interactive: none.
- h) Cadence: 3 releases in the last 15 months (2.1.0 Aug 2025, 2.1.1 Sep 2026, 2.2.0 Nov 2026). Used by Scala CLI **[U14]**.

### zio-cli 0.8.3
- a) Model: combinators (`Command("clone", options, args)`, `Options.boolean("local").alias("l")`), run through `CliApp.make`. Built from values, so run-time construction is possible, but all `Options` are typed and ZIO is mandatory. https://github.com/zio/zio-cli
- b) Subcommands: nestable (`git remote add` style), `withSubcommands`. Help is generated from the description. Grouping or hiding not confirmed. **[U7]**
- c) Completion: bash built in; zsh and fish not mentioned. `--wizard` mode is built in: an interactive questionnaire that assembles the command line.
- d) Platforms: JVM, Scala.js and **Native 0.5** (Scaladex), Scala 3, 2.13, 2.12. https://index.scala-lang.org/zio/zio-cli . GraalVM: not covered on the page. **[U5]**
- e) Dependencies: ZIO (the tool does not otherwise need an effect system).
- f) Env vars: not covered. **[U12]** Enum choices: `Options.enumeration` is believed to exist but I did not confirm it. **[U16]**
- g) Interactive: `--wizard` (a real strength for the "wizard" wish).
- h) Cadence: four releases between Feb and Nov 2026. ZIO ecosystem.

### picocli 4.7.7 (Java)
- a) Model: both annotations and a **programmatic API**: `CommandSpec.create()`, `OptionSpec.builder(names...)`, `addSubcommand(name, spec)`, nestable to any depth. This is exactly the "build the tree from data" model. https://picocli.info/picocli-programmatic-api.html . Option types are `Class<?>`/`ITypeConverter`; setters are `ISetter`/`IGetter` lambdas.
- b) Subcommands: nested, aliases (picocli.info section 17.8), hidden options and subcommands (14.17, 17.15), section headings (14.14), custom usage help sections. A grouped listing of 110 subcommands would need `usageMessage().sectionKeys()`-style customisation, which I did not verify. **[U17]** https://picocli.info/
- c) Completion: **bash and zsh only, static script** generated by `AutoComplete` or a `GenerateCompletion` subcommand. Java enum types complete their values; `completionCandidates` is evaluated when the script is generated, so it is static too. No fish. https://picocli.info/autocomplete.html . There is a `picocli-shell-jline3` module for an interactive shell (not confirmed on a page this session). **[U18]**
- d) Platforms: JVM only (Java library, usable from Scala 3 as ordinary Java). No Scala.js or Scala Native artifacts. GraalVM: the docs describe the `picocli-codegen` annotation processor, which writes `reflect-config`, resources and proxy config under `META-INF/native-image/picocli-generated/` for `@Command` classes. https://picocli.info/ . The picocli-on-graalvm article I fetched is old (GraalVM rc6) and says no processor existed then. For a purely programmatic `CommandSpec` there are no annotated classes, so I expect no reflection config is needed, but no page says so. **[U19]**
- e) Dependencies: none (a single jar, or even a single source file).
- f) Env vars: only through `${env:NAME}`-style variables in default values (section 5.3); there is no first-class "option falls back to env var" attribute that I could confirm. **[U20]** Required, arity, repeatable (`arity` / collection types), validation exceptions, and exit codes via `ExitCodeGenerator` (not re-verified here).
- g) Interactive: `picocli-shell-jline3` for a REPL; password options `interactive = true` prompt (from memory, **[U21]**).
- h) Last release 2025-04-19, 19 months ago. Very widely used in Java (Quarkus, Micronaut and others per picocli.info, not re-checked). The fact that the last release is old is a mild flag, not a death sign.

### Scallop 6.0.1
- a) Model: class-based builder: `class Conf(args) extends ScallopConf(args) { val x = opt[Int](...) ; verify() }`; subcommands as nested `Subcommand` objects. Run-time construction is possible since `opt[T]` calls just register an option, but the `val`-per-option style is awkward for data; use a loop and keep handles in a `Map`. https://github.com/scallop/scallop
- b) Subcommands: nested `Subcommand` via `addSubcommand`. Help and grouping: not described on the page. **[U22]**
- c) Completion: not mentioned. **[U4]**
- d) Platforms: Scala 3.7+, 2.13, 2.12; JS 1.x; **Native 0.5**. https://index.scala-lang.org/scallop/scallop . GraalVM: not mentioned. **[U5]**
- e) Dependencies: none listed.
- f) Env vars: not mentioned (Scallop has `sys.env` hooks? not verified). **[U12]**
- g) Interactive: none.
- h) Releases: 5.1.0 Mar 2024, 5.2.0 Dec 2024, 5.3.0 Nov 2025, 6.0.0 Nov 2025, 6.0.1 Oct 2026.

### clist 3.5.1: unmaintained, Scala 2 only
Last release 2019; Scaladex lists Scala 2.11-2.13, JVM only. It cannot be used from Scala 3 (macros). Excluded. https://scaladex.scala-lang.org/backuity/clist

### Others
- **scala-argparse**: "Works with Scala 2 and 3, Native and JVM", **bash completion** (a standalone fast-start option, plus an interactive one). Subcommands, env vars and release version were not shown on the page; the Releases section is empty. https://github.com/jodersky/scala-argparse **[U23]**
- **JLine** (JVM): line editing, history and completion for interactive/REPL sessions; 4.7.1 on Maven Central. JVM-only and it needs native-image configuration (JLine ships it for its terminal providers; I did not verify). **[U2]**
- **sopt**: minimal-dependency parser, no Native mention. https://github.com/fulcrumgenomics/sopt (not examined further).
- Rust-style derive newcomers: nothing current found; I did not find a derive-based Scala library that is new in 2026 beyond case-app and mainargs.

## 2. Reference tools (only to name what the Scala options lack)

- **clap** (Rust): derive and builder APIs; the builder takes run-time data. Completion: `clap_complete` generates scripts ahead of time (`aot`) and has an **unstable dynamic engine** (`ArgValueCompleter`, `ArgValueCandidates`, `CompleteEnv` via `COMPLETE=$SHELL <bin>`) that calls back into the program. https://docs.rs/clap_complete/latest/clap_complete/ . Env fallbacks are an attribute on each arg (`env` feature, from memory **[U24]**). Scala options lacking: dynamic completion across shells (only case-app approaches it), first-class env fallback (only decline has `Opts.env`), enum value lists in help and completion.
- **cobra** (Go): bash, zsh, fish and PowerShell completion; per-flag completion functions (`RegisterFlagCompletionFunc`); command groups. https://cobra.dev/docs/how-to-guides/shell-completion/ . Scala options lacking: fish and PowerShell output (nothing supports both), and command groups in help (picocli and case-app only).

## 3. Comparison table

Legend: Y = yes, P = partly, N = no, ? = unverified.

| Library | Model | Run-time tree from data | Subcommand nesting / grouping | Completion | Scala 3 | Native 0.5 | GraalVM | Deps | Env fallback | Interactive | Last release |
|---|---|---|---|---|---|---|---|---|---|---|---|
| scopt 4.2.0 | builder | Y (typed `opt[A]`, untyped use) | nested; no groups ? | none ? | Y (3.9+, JDK 17) | P (README 0.4; Scaladex 0.5) | ? (pure Scala) | none ? | none ? | none | 2026-10 |
| decline 2.6.2 | combinators (cats) | Y | nested; groups ? | none ? | Y | Y (0.5 and 0.4) | ? | cats | Y (`Opts.env`) | none | 2026-04 |
| mainargs 0.7.8 | derive (`@main`) | P (public `MainData`, undocumented) | one level, flat | none ? | Y | Y (0.5) | ? | none | ? | none | 2025-12 |
| case-app 2.2.0 | derive (case classes) | N (derivation only) | multi-word names, groups, aliases, hidden | built in (bash, zsh, fish ?), dynamic hook | Y | Y (Scala 3 only) | ? | shapeless, sourcecode, data-class | ? | none | 2026-11 |
| zio-cli 0.8.3 | combinators | P (typed; ZIO) | nested | bash; wizard | Y | Y (0.5) | ? | ZIO | ? | `--wizard` | 2026-11 |
| picocli 4.7.7 | annotations and builder | **Y** (`CommandSpec`) | nested, aliases, hidden, sections | bash and zsh, static, enum yes | Y (Java) | **N** | P (annotation processor for annotated classes) | none | P (`${env:}` defaults) | JLine add-on | 2025-04 |
| Scallop 6.0.1 | class builder | P | nested | none ? | Y (3.7+) | Y (0.5) | ? | none | ? | none | 2026-10 |
| clist 3.5.1 | macros | n/a | n/a | n/a | **N** | N | N | n/a | n/a | n/a | 2019 (dead) |
| scala-argparse | builder | ? | ? | bash | Y | Y (Native, version ?) | ? | ? | ? | none | ? |

## 4. Shortlist for this tool

The three discriminating requirements: (R1) 110 commands from run-time data, (R2) GraalVM native-image with no hand-kept reflection config, (R3) published for Scala Native.

| Library | R1 data-driven tree | R2 GraalVM, no hand config | R3 Scala Native |
|---|---|---|---|
| decline | **Yes** | Partly (unverified; the core is reflection-free by design) | **Yes** (0.5) |
| picocli (programmatic) | **Yes** | Partly (annotation processor covers annotated classes; programmatic use probably needs none, unverified) | **No** |
| case-app | **No** (derivation only) | Partly (unverified) | Yes (Scala 3 only) |
| scopt | Yes (typed `opt[A]`; untyped use) | Partly (unverified) | Partly (0.4 in README, 0.5 on Scaladex) |
| mainargs | Partly (needs hand-built `MainData`) | Partly (unverified) | Yes |
| zio-cli | Partly (ZIO required) | Partly (unverified) | Yes |
| Scallop | Partly | Partly | Yes |

### Recommended: decline (core, not decline-effect)
- What it meets: a fully value-based tree, so the 110 commands are built from the registry with `Opts.subcommand` and `traverse`/`mapN`. It has the only first-class env fallback (`Opts.env`), is published for Native 0.5 and Scala 3, and shows generated help and errors.
- What it does not meet, and the workaround cost:
  1. No shell completion. Write a small generator in the tool that walks the same registry and prints bash, zsh and fish scripts, with enum values as static word lists, plus a hidden `__complete` subcommand for dynamic values. About 300 lines, and the registry gives all the data.
  2. Pulls in cats (core, kernel). That is a few MB in a native image and slows compilation, but not a runtime problem. It also means writing `Opts` combinator code (a `traverse` over the registry) rather than plain loops.
  3. Grouped help for 110 commands: not confirmed. If unsupported, print your own top-level listing (a custom `--help` for the root, which is easy because you hold the registry) and let decline render per-command help.
  4. No prompts or wizard: pair with cue4s (below).

### Second: picocli (programmatic `CommandSpec`)
- Meets R1 directly (the most mature data-driven model of the lot) and has hidden, aliases, section headings, enum completion and the largest feature set; zero dependencies.
- Does not meet R3 (JVM only; no Scala Native, ever). If Scala Native is a firm later goal, picocli is a dead end for the CLI layer. Completion is bash and zsh only, static, no fish; fish would need a custom generator (same cost as for decline).
- GraalVM: probably the best-trodden path, but unconfirmed for programmatic specs. Option setters are lambdas, so no reflection should be needed; test with a real native-image build.
- Java-style API (mutable builders, `Class<?>` type tokens) in Scala 3: tolerable, a thin wrapper hides it.

### Third: case-app, only if you generate source
- Meets R3, has the best help grouping, hidden commands and aliases, and a completion protocol that calls back into the program, so dynamic completion is real. It is the only Scala library with bash, zsh and fish completion built in (README claim).
- Does not meet R1: it needs 110 generated case classes with annotations. Generated source is a legitimate design (the repo is already generating request sides), but compile time and derivation cost grow with 110 classes of up to 60 fields, and shapeless remains a dependency. The registry-as-data approach stays only for generation, and the CLI no longer follows run-time metadata. **[U13]**
- Choose it if completion quality and grouped help outrank R1.

### Not shortlisted
mainargs (flat, no completion, hand-built `MainData` is undocumented), zio-cli (ZIO is not wanted, though `--wizard` is attractive), Scallop and scopt (typed builders, no completion, no grouping), clist (dead).

## 5. Companion libraries

| Need | Library | Platforms | Notes |
|---|---|---|---|
| Prompts (text, single and multi choice, numeric) | **cue4s** 0.0.13 (2026-06-24) | Scala 3; JVM, Scala.js 1.16+, **Native 0.5**; the cats-effect module is JVM and JS only | Pre-1.0 and described as experimental; no password prompt found; a yes/no appears via case-class derivation of a Boolean (a dedicated confirm prompt is not shown on the README). For "dry run unless confirmed", a plain `readLine` on stdin is enough, and cue4s only pays off for the wizard. https://github.com/neandertech/cue4s |
| Tables and boxes, plus an Elm-style TUI | **layoutz** (Scala build, 0.8.0 **[U1]**) | Scala 2.12/2.13/3; JVM, JS, Native for the elements; `LayoutzApp` runtime JVM and Native only; zero dependencies | https://raw.githubusercontent.com/mattlianje/layoutz/master/layoutz-scala/README.md . Version mismatch with an earlier "0.1.0" snippet, so check the coordinate before use. |
| Interactive line input, history, completion in a REPL | **JLine** 4.7.1 **[U2]** | JVM only | Not for Native; needs native-image metadata. |
| Full-screen TUI | tui-scala / jatatui | JVM and GraalVM, via JNI into Rust | Not a Scala Native option. https://github.com/oyvindberg/tui-scala/blob/master/readme.md |
| Full-screen TUI, Scala 3 | termflow | Scala 3; Elm architecture | Platforms not checked. **[U25]** https://llm4s.github.io/termflow |
| Scala Native TUI | Siglyph, p752 (Native 0.4), Scurses | Native | Existence reported by a search summary only. **[U25]** |
| Colour, tables | none verified | n/a | Use raw ANSI codes (a few lines) with `NO_COLOR` and `isatty` checks. |

## 6. Claims I could not verify from a primary source

- **U1**: the layoutz Scala coordinate and version (0.8.0 matches the Maven metadata under `xyz.matthieucourt`, but the project page I fetched for the repo root covered only the Haskell version, and the README's version could be the Haskell one).
- **U2**: JLine 4.7.1 as the latest and its native-image metadata; the Maven metadata file is the only source.
- **U3**: scopt help grouping, aliases (no evidence either way).
- **U4**: absence of completion in scopt, decline, mainargs and Scallop (only the README or docs index were read, not exhaustive searches).
- **U5**: GraalVM native-image behaviour for scopt, decline, mainargs, case-app, zio-cli and Scallop (no page mentions it; I did not build anything).
- **U6**: scopt and Scallop having no transitive dependencies (the README just shows one coordinate).
- **U7**: decline and zio-cli hidden options and grouping in help.
- **U8**: how any library's help scales to 100+ subcommands (no page measures it).
- **U9**: decline-refined and decline-enumeratum modules, and decline-effect's dependency set.
- **U10**: decline's `Command.parse(args, env)` signature (from memory) and the error-message format.
- **U11**: that a hand-built `MainData` can drive mainargs (the constructors are public; usage is undocumented).
- **U12**: environment-variable fallback in mainargs, case-app, zio-cli and Scallop.
- **U13**: compile-time and size cost of 110 derived case classes (an inference, not measured).
- **U14**: that Scala CLI uses case-app, and that case-app completions cover bash, zsh and fish with enum values (README says bash, zsh, fish; the completion page shows only `zsh-v1` examples).
- **U15**: case-app exit codes.
- **U16**: zio-cli enumeration options.
- **U17**: picocli's way to group 100+ subcommands in the help.
- **U18**: picocli-shell-jline3 contents.
- **U19**: picocli programmatic specs under native-image without reflection config.
- **U20**: picocli env-var option fallback.
- **U21**: picocli password-style interactive options.
- **U22**: Scallop help formatting and subcommand grouping.
- **U23**: scala-argparse version, subcommands, env vars.
- **U24**: clap's per-argument `env` attribute (the page I read described only the dynamic-completion `env` module).
- **U25**: platform and release status of termflow, Siglyph, p752 and Scurses (search summaries only).

That is 25 items.
