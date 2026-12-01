# Terminal UI libraries for Scala 3 on the JVM: survey for a command-line tool

**Status:** background for the command-line front end described in the architecture design ("Later modules", "Explorer, snippets and reports"); nothing is scheduled. It follows [2026-12-01-cli-prototypes-report.md](2026-12-01-cli-prototypes-report.md) (argument parsing: decline; GraalVM native image first). `{WORK}` stands for a temporary work directory outside the repository; the small test programs are not part of the repository.

Date: 1 December 2026. `{WORK}` is the working directory of this survey. Versions and dates come from `maven-metadata.xml` files on repo1.maven.org, the GitHub API and the project READMEs and build files at the named tag. A number in brackets points to the source list at the end of each section.

## 1. Summary

### 1.1 What was found

Thirty-two candidates were named and checked in some depth, plus four non-JVM references. Six were built and run here, on the JVM and as GraalVM native images.

Tier legend: T1 prompts, T2 output (tables, colour, progress), T3 full screen. "Built here" means a GraalVM 25.0.5.1 `native-image` build succeeded in this survey and the program ran; "documented" means the project says so or ships metadata but nothing was built; "unknown" means neither.

| Candidate | Tiers | Platform route | Native image | Maintenance (latest, date) | Licence |
|---|---|---|---|---|---|
| cue4s 0.0.13 | T1 | JVM (JNA), Scala Native 0.5, Scala.js | built here; fails at run time without one extra reflect entry | 13 releases in 12 months, 2026-06-24 | Apache-2.0 |
| layoutz 0.8.0 | T1 (Ask), T2, small T3 (Elm runtime) | JVM, Scala Native 0.5, Scala.js; `stty` through `/dev/tty` | built here, output identical | 7 releases since 2025-09, 2026-07-19; repository pushed 2026-12-01 | Apache-2.0 |
| JLine 4.7.1 (`jline-prompt`, `jline-terminal`, `jline-reader`, `jline-builtins`) | T1, line editing, pager and editor (`Less`, `Nano`) | JVM only; FFM (JDK 22+), JNI, exec (`stty`), dumb | built here, output identical, FFM provider works | 57 releases since 2024-12, 2026-11-26 | BSD-3-Clause |
| JLine 3 (3.30.17) | as JLine 4, with the older `jline-console-ui` | JVM only | documented (metadata ships); built here indirectly through TamboUI and termflow | 3.30.17 on 2026-09-08 | BSD-3-Clause |
| Mordant 3.1.1 (Kotlin) | T1 (line prompts), T2 (tables, progress, Markdown) | JVM (JNA, FFM, Graal FFI), Kotlin/Native, JS | built here, output identical, no configuration | 3 releases since 2024-12, 2026-11-04 | Apache-2.0 |
| TamboUI 0.7.0 (Java) | T3, parts of T1/T2 | JVM; JLine 3, Panama (FFM) or Aesh backend | built here, output identical, no configuration | 7 releases 2026-02-18 to 2026-11-09 | MIT |
| termflow 0.4.0 (Scala 3) | T3 | JVM only (JLine 3) | built here; needs `-H:IncludeResources` for `reference.conf` | 13 tags, repository pushed 2026-06-15 | MIT |
| Siglyph 0.13.0 (Scala 3) | T3, T1 | JVM (`stty`), Scala Native 0.5; no Windows | unknown | 25 releases, 2026-11-22; 3 stars | MIT |
| jatatui 0.31.0 (Java), successor of tui-scala | T3 | JVM 21, JNI to Rust `crossterm` | unknown (not mentioned) | 2 releases on Central, 2026-08-22 | MIT |
| tui-scala 0.0.7 (Scala 2.13 and 3) | T3 | JVM, no input handling | documented as unsupported on Scala 3 before 3.3 | last 2023 | MIT |
| Lanterna 3.1.5 / 3.2.0-alpha1 | T1 (dialogs), T3 (GUI2 with Table) | JVM, `stty` on Unix, Swing emulator | unknown | 2026-03-15 | LGPL-3.0 |
| Casciian 1.6.0 (Java) | T3 | JVM 21; JLine 3 terminal and JNI | documented (ships metadata) | 14 releases 2025-12 to 2026-07 | Apache-2.0 |
| Jexer 1.6.0 (Java) | T3 | JVM, Swing, `stty` | unknown | 2022-02, GitLab project archived | MIT |
| Mosaic 0.18.0 (Kotlin, Compose) | T3 | JVM and Kotlin/Native | unknown | 4 releases since 2024-12, 2025-08-22 | Apache-2.0 |
| Kotter 1.4.0 (Kotlin) | T2 live blocks, T1 input | JVM (JLine 3) and Kotlin/Native | unknown | 3 releases since 2024-12, 2026-07-29 | Apache-2.0 |
| picocli-shell-jline3 4.7.7 | T1 REPL completion | JVM, JLine 3.29.0 | built elsewhere for picocli only | 2025-04-19 | Apache-2.0 |
| Aesh 3.19.2 | line editing, commands | JVM | unknown | 2026-11-18 | Apache-2.0 |
| text-io 3.4.1 | T1 | JVM; Swing and web terminals | unknown | 2020-04-17, abandoned | Apache-2.0 |
| Jansi 2.4.3 | colour, ANSI | JVM, JNI | merged into `org.jline:jansi` | 2026-03-27, README says no longer maintained | Apache-2.0 |
| fansi 0.5.1 | strings with colour (no UI) | JVM, Native, JS | not needed (pure Scala) | 2025-07-26 | MIT-style, GitHub reports none |
| glyphora (Scala 3) | T3 | JVM 25+, Mill | documented ("native-image ready") | tag 0.14.0, not on Maven Central | MIT |
| STUI (Scala 3) | T3 | JVM, Native, Node | unknown | pushed 2026-11-28, not on Maven Central | MIT |
| terminus (Scala, `io.github.kitlangton`) | T3 | JVM | unknown | 0.0.10, 2024-03-29 | none stated |
| Scurses and Onions | T3 | JVM, Scala 2.12 | unknown | 1.0.1, 2019 | MIT |
| bananatui | T2 | JVM | unknown | 2024-09 | MIT |
| TUI4J 0.3.5 (Java, Bubble Tea port) | T3 | JVM | unknown | 2026-10-23 | MIT |
| Latte, Boba (Java Bubble Tea ports) | T3 | JVM | unknown | Latte 2025-12; Boba no Central release seen | not checked |
| zio-cli 0.8.3 wizard | T1 (guided wizard) | JVM, Native, JS | documented | 2026-11-23 | Apache-2.0 |
| os-lib 0.11.10 | none (no terminal API) | JVM, Native | n/a | 2026-10-27 | MIT |
| Tyrian | web UI, not a terminal | Scala.js | n/a | n/a | n/a |
| thicket | native GUI, not a terminal | Scala Native | n/a | 0.2.0 | Apache-2.0 |

The non-JVM references and what the JVM options lack from them are in section 3.6.

### 1.2 Recommendation per tier for this tool (decline, native image first, Scala Native possible later)

**T1 prompts: JLine 4 `jline-prompt`.**
- The fact that decides: it is the only prompt library here that built into a native image without any configuration file and gave the same result as the JVM on piped input, with the FFM terminal working under a pty (section 4).
- It offers confirm, input, password, list (pick one), checkbox (pick many), choice and editor prompts through builders.
- What it does not cover: it is JVM only, so Scala Native is closed to it. Its confirm prompt floods stderr with errors when stdin is at end of file (8 MB in 10 seconds here), so the tool must check for a terminal before prompting and must not rely on the library for the non-interactive case. Java builders are the Scala 3 cost.
- Fallback if Scala Native becomes the target: cue4s, which has Scala Native artifacts and a Scala API. Keep prompts behind one small trait of the tool so either can be used. See section 2 for why cue4s is not the first choice.

**T2 output: Mordant, behind a thin Scala facade.**
- The fact that decides: it is the only T2 library that reads `NO_COLOR` and `FORCE_COLOR` and degrades to plain text when output is not a terminal (observed `ansiLevel=NONE` when piped), and its native-image build worked with no configuration and printed the same table. It also gave a clean `null` answer at end of file.
- It aligns a table with a Japanese-and-emoji cell correctly, as layoutz does.
- What it does not cover: it is Kotlin, so default arguments need synthetic constructors and the progress-bar API has name-mangled functions (section 3.5). It has no Scala Native artifact. A progress bar was not built here. Its prompts are typed lines, not arrow-key lists (not verified; the docs were not read in full).
- Alternative: layoutz, which is Scala, has zero dependencies, has tables, progress `loader` and spinners, and a Scala Native artifact, but it has no `NO_COLOR` or terminal detection and its prompts hang when stdin is not a terminal.

**T3 full screen: TamboUI.**
- The fact that decides: it ships GraalVM reachability metadata, built into a native image with no configuration and produced a byte-identical frame under a pty, and it has the widgets this tool needs (table, select, form, text input, tree, gauge) with monthly releases since February 2026.
- What it does not cover: it is 0.x with API changes expected, JVM only (no Scala Native), a Java API with a builder DSL that is tolerable from Scala 3, and its headless `Buffer` has no text dump (`toString` prints only the area). Sort and filter of a table are application code.
- Alternative: termflow, an Elm-style Scala 3 library with a headless test driver. It built into a native image but needs one resource option, its 0.4.0 table padded a wide-character row by characters (the column shifted 12 cells), and it has one contributor-sized community (1 star, 13 tags). Choose it only if an Elm model in Scala matters more than maturity.

## 2. The cue4s question

**What its documentation calls experimental.** One thing: "cue4s includes an experimental auto-derivation for case classes (and only them, currently), allowing you to create prompt chains" [c1]. Nothing else in the README or the source tree uses the word. The prompts themselves (`text`, `confirm`, `password`, `int`, `float`, single and multi choice, multi choice) are not labelled experimental.

**What 0.0.x signals.** The version signals no stability promise rather than low quality. There are 13 releases, 0.0.1 on 2024-11-25 to 0.0.13 on 2026-06-24, with an eight-month gap between 0.0.9 (2025-04-20) and 0.0.10 (2025-12-16), then three releases in six months [c2]. There are 11 open issues, among them open Windows items: Shift+Tab fails on Windows (`_getch`), and timed reads from the Windows console are unsolved; also no terminal-resize support on Windows, no pty tests, no multi-line options, and a parallel-use race (`PromptsIO.make`) [c3]. 45 stars, Apache-2.0, the repository was pushed on 2026-06-24 [c4].

**Windows.** The code has a Windows path: the JVM build has `ChangeModeWindows.java` and the Native build `ChangeModeWindows.scala` [c5], and the README does not exclude Windows. But the CI matrix is `ubuntu-latest` and `macos-latest` only [c6], and two Windows issues are open. Windows is therefore written but not tested by the project, and not run here (no Windows host).

**Native image.** The JVM artifact ships `META-INF/native-image` metadata (JNI configuration for JNA, reflection configuration for `termios`) [c7]. Built here with GraalVM 25.0.5.1 and no extra file, the image compiles (43 s, 15.9 MiB) and then fails at run time on the first prompt: `java.lang.Error: Structure.getFieldOrder() on class cue4s.ChangeModeLinux$winsize returns names ([ws_col, ws_row]) which do not match declared field names ([])`. The shipped metadata lists `termios` but not the `winsize` structure that was added for window-size queries. One extra `reflect-config.json` entry for `cue4s.ChangeModeLinux$winsize` (and `ChangeModeDarwin$winsize`) with all declared fields, constructors and methods fixes it; the image then prints the same prompt and answer as the JVM (section 4). So the answer is: it works in a native image after one added configuration entry, and it does not work with the metadata it ships. The project could fix this in one line.

**Other points that matter to this tool.**
- With `Prompts.sync`, stdin is read through JNA on the JVM; a piped `y\n` works. At immediate end of file the prompt fails with `CompletionError`, `main` dies, and the process does not exit (a non-daemon reader thread keeps it alive) until it is killed.
- ANSI escapes are always written; there is no `NO_COLOR` or terminal check.
- It has no table or progress output; it is T1 only.
- Dependencies on the JVM: `fansi` 0.5.0, `jna` 5.14.0 and `sourcecode`, 2.5 MiB with the Scala library excluded.

## 3. Per-candidate notes

Questions a to g: (a) what it is, tiers, model; (b) version, cadence, maintenance, licence; (c) platforms and terminal access; (d) GraalVM; (e) dependencies; (f) use from Scala 3; (g) behaviour when not a terminal.

### 3.1 Scala libraries

**cue4s 0.0.13.**
(a) Prompts for Scala 3, modelled on the JS library `prompts`: text, int, float, confirm, password, single and multiple choice, case-class derivation; builder style, T1 only [c1]. (b) 2026-06-24, 13 releases, Apache-2.0, 45 stars, 11 open issues [c2, c4]. (c) `cue4s_3`, `cue4s_native0.5_3` (431 `.nir` files in the jar), `cue4s_sjs1_3`, all 0.0.13 [c8]; JVM uses JNA with `ChangeMode{Linux,Darwin,Windows}`, Native uses libc and Windows calls [c5]. (d) Metadata ships but is incomplete; see section 2. (e) `fansi`, `jna`, `sourcecode` [c9]. (f) Natural: plain Scala 3, `Prompts.sync.use`. A `cue4s-cats-effect` module exists. (g) Section 2: piped stdin works; end of file hangs; always writes ANSI.

**layoutz 0.8.0.**
(a) "Simple, beautiful CLI output": immutable `Element` values (tables, trees, boxes, charts, spinners, progress `loader`), an Elm-style `LayoutzApp` runtime (T3 light), and one-shot `Ask.input/confirm/choose/chooseMany/write/filter/file/pager/spin` prompts [l1]. (b) 0.8.0 on 2026-07-12 (Central) and 2026-07-19 (GitHub), 7 GitHub releases since 2025-09, repository pushed 2026-12-01, 374 stars, 20 open issues, Apache-2.0 [l2]. (c) `layoutz_3`, `layoutz_native0.5_3` (629 `.nir`), `layoutz_sjs1_3` [l3]; raw mode is `stty` run through `sh -c "stty ... < /dev/tty"`, so POSIX only and it needs `/dev/tty` [l4]. (d) No statement; built here with no configuration (section 4). (e) None beyond the Scala library, 974 KiB. (f) Natural. The README install snippet still says 0.7.0 [l1]. (g) The table printed correctly with stdin closed or piped. Prompts do not read stdin: with `y\n` piped, `sh: cannot open /dev/tty` is printed and the process waits until killed; at end of file it waits too. No `NO_COLOR` handling (no match in the source).

**tui-scala, jatatui.**
tui-scala was a Scala 2.13 and 3 port of the Rust tui-rs (2022), with no input handling, last indexed version 0.0.7; its README says Scala 3 would not work with GraalVM native image before 3.3 [j1]. It is not a binding to Rust. Its author replaced it with jatatui, a Java port of ratatui 0.30; the repository `oyvindberg/tui-scala` now redirects to `oyvindberg/jatatui`, and the Scala code lives on branch `main-tui-scala` [j2]. jatatui 0.31.0 (2026-08-22, MIT, 291 stars, 2 open issues; Central has 0.30.0 and 0.31.0 under `com.olvind.jatatui`) has `jatatui-core`, `jatatui-widgets`, `jatatui-crossterm`, a React-like layer marked proof-of-concept, and `jatatui-tests` [j2, j3]. Terminal access is a JNI binding to the Rust `crossterm` crate with bundled libraries for Linux (x86_64, aarch64), macOS (x86_64, arm64) and Windows x86_64, JVM target Java 21 [j2]. The README says nothing on GraalVM, and a bundled JNI library is the known cost in a native image. Not built here. This is the "bindings to a Rust library" the earlier notes meant.

**termflow 0.4.0.**
(a) Elm-style Scala 3 TUI framework (`init`, `update`, `view`), a character grid with an ANSI diff renderer, widgets (Button, Table, Tree, Tabs, Select, Form, TextField, ProgressBar, Spinner, ...), a testkit with `TuiTestDriver` [t1]. (b) 0.4.0 on 2026-04-30; 13 tags; repository pushed 2026-06-15; 1 star, 9 open issues; MIT [t2]. (c) JVM only (`termflow_3`); the terminal layer is a JLine 3.30.6 backend [t3]. (d) No statement; built here, needs `-H:IncludeResources=reference\.conf` because the configuration (pureconfig, Typesafe Config) is read from `reference.conf`; without it the app prints `TermFlow startup failed: ... Key not found: 'termflow'` (section 4). (e) JLine 3.30.6, pureconfig 0.17.10, Typesafe Config 1.4.5. (f) Natural: pure Scala 3 with enums and given themes. (g) It reads `NO_COLOR` in `Capabilities.scala` [t4]. Note: the 0.4.0 `RenderCell` has no `glyph` field (the repository head has), so a wide emoji is one `Char` cell and the table padded the wide row by characters.

**Siglyph 0.13.0.**
(a) Dependency-light Scala 3 TUI library inspired by pi-tui: components, typed input, differential rendering, overlays, Markdown, images [s1]. (b) 0.13.0 on Central 2026-11-22, 0.14.0 a GitHub release only (Central quota); 25 releases; 3 stars; MIT [s1, s2]. (c) JVM through `SttyTerminal` and Scala Native (`siglyph-terminal-native`, 2946 `.nir` files in the core Native jar); "macOS and Linux are the target platforms. Windows and Scala.js/browser support are out of scope." [s1, s3] (d) Not stated, not built. (e) "Dependency-light". (f) Natural. (g) Not tested.

**Scurses and Onions.** Scala 2.12 terminal drawing API and widgets, 1.0.1 in 2019, last push 2021 [x1]. Dismissed: no Scala 3.

**fansi 0.5.1.** Immutable strings with ANSI attributes (`fansi.Str`), the colour layer under pprint and Ammonite; not a UI library; pure Scala, so no native-image issue [x2]. Useful with any library that prints strings.

**terminus (Scala, `io.github.kitlangton`).** `terminus_3` and `terminus-zio_3` 0.0.10 on 2024-03-29; the GitHub repository now describes a Rust TUI library, so the Scala artifacts are stale [x3]. Dismissed.

**glyphora.** Scala 3.9, JDK 25+, Mill, signals, 50 widgets, headless tests, "native-image ready, zero reflection"; tag 0.14.0 but not on Maven Central, 0 stars, MIT [g1]. Not run: nothing to resolve from Central.

**STUI.** Elm-style Scala library for JVM, Native and Node, pushed 2026-11-28, no Central artifact, 0 stars, MIT [g2]. Not run.

**bananatui.** Simple ANSI helpers, last push 2024-09 [x4]. Dismissed.

**zio-cli wizard.** `--wizard` interactive mode comes with every zio-cli app (0.8.3, 2026-11-23); it needs ZIO, which this tool does not use [x5].

**os-lib 0.11.10.** Sources list files, subprocesses and paths only; no terminal or prompt API (no match for `isatty` or `System.console`) [x6]. Ammonite's terminal helpers were not examined.

**Tyrian and thicket.** A web UI framework (Scala.js) and a native GUI toolkit; neither is a terminal library [x7].

### 3.2 Java libraries

**JLine 4.7.1 and 3.30.17.**
(a) Terminal, line reader, `jline-prompt` (builder prompts: input, confirm, list, choice, checkbox, editor), `jline-style`, `jline-builtins` (`Less`, `Nano`, `Tmux`, a simple curses-like set), `jline-console`; `jline-console-ui` is marked deprecated in favour of `jline-prompt` [jl1]. T1 and pager; no table widget, no progress bar. (b) 4.7.1 on 2026-11-26; 57 GitHub releases since 2024-12; BSD-3-Clause [jl2, jl3]. (c) JVM only. Providers: `jline-terminal-ffm` (JDK 22+, needs `--enable-native-access`), `jline-terminal-jni` (bundled native libraries), exec (`stty`), dumb; a `jdk11` variant excludes FFM; the Jansi provider moved to `jline-jansi-core` [jl1]. Windows through JNI or FFM. (d) The `jline` bundle jar contains `META-INF/native-image` for `jline-native`, `jline-terminal`, `jline-terminal-ffm`, `jline-terminal-jni` and `jansi-core`; a `jline-graal` module exists [jl1, jl4]. Built here with no configuration. (e) The prompt module needs `jline-terminal`, `jline-reader`, `jline-builtins`; 3.0 MiB of jars. (f) Tolerable: Java builders, `Collections.emptyList` for the header. (g) `TerminalBuilder.builder().build()` returned a `DumbTerminal` when stdin was piped, and the prompt read the line from stdin. At end of file it printed `Cannot invoke ... ConfirmOperation.ordinal() because "op" is null` in a loop (8.1 MB in 10 s) and never exited.

**TamboUI 0.7.0.**
(a) Java library that follows ratatui (immediate mode: `Buffer`, `Table`, `Constraint`, `Terminal.draw`) with a retained toolkit DSL (`panel`, `table`, `list`, `textInput`, `tabs`, `gauge`, `barChart`), CSS styling, picocli integration; a Textual-like high level [tb1, tb2]. T3, with usable T2 widgets. (b) 0.7.0 on 2026-11-09; 7 releases since 2026-02-18; 705 stars; 169 open issues; MIT [tb3]. The README still says "only snapshot builds", which is stale: Central has 0.1.0 to 0.7.0 [tb4]. (c) JVM; backends `tamboui-jline3-backend` (JLine 3.30.17), `tamboui-panama-backend` (FFM, no third-party dependency) and `tamboui-aesh-backend`; core is Java 8 compatible, Java 17+ recommended [tb1, tb5]. (d) Documented as a selling point, and the Panama backend ships `reachability-metadata`; built here with the JLine backend, no configuration [tb1, tb6]. (e) 2.3 MiB with JLine. (f) Tolerable: Java builders and lambdas; `Terminal<B>` generics worked from Scala. (g) Not run without a terminal; no `NO_COLOR` match in the source.

**Lanterna 3.1.5 / 3.2.0-alpha1.**
(a) Pure-Java terminal library with three levels: raw terminal, a screen buffer, and a GUI toolkit (windows, buttons, `Table`) [la1]. (b) 3.1.5 and 3.2.0-alpha1 both on 2026-03-15; 2,637 stars; 98 open issues; LGPL-3.0 (a licence issue for static linking in a native image) [la2]. (c) JVM; "100% pure Java, not dependent on any native library"; Unix raw mode runs `stty` [la1, la3]; a Swing emulator is used when a graphical environment exists; JNA is an optional dependency in 3.2.0-alpha1 [la4]. (d) Not stated. (f) Tolerable. Not run.

**Casciian 1.6.0.**
(a) Text windowing system in the style of Turbo Vision, a hard fork of Jexer without `java.desktop`; widgets include `TTable`, `TTreeView`, `TField`, `TProgressBar`; SSH-accessible apps [ca1]. (b) 1.6.0 on 2026-07-14; 14 releases from 2025-12; 58 stars; Apache-2.0 [ca2]. (c) JVM; JLine 3.30.6 `jline-terminal` and `jline-terminal-jni`; Windows needs `--enable-native-access=ALL-UNNAMED` [ca1, ca3]. (d) "Deliberately avoids" `java.desktop` so it compiles under `native-image`; the jar has `META-INF/native-image` with reachability, reflection and resource files [ca1]. Not built. (f) Tolerable (Java, class-per-widget). Not run.

**Jexer 1.6.0.** The original; Swing, `stty`, MIT; 2022-02 on Central, the GitLab project is archived [je1]. Dismissed in favour of Casciian.

**text-io 3.4.1.** Console prompts with Swing and web terminals; last release 2020-04-17 [te1]. Dismissed.

**Jansi 2.4.3.** The README says "no longer maintained", merged into `org.jline:jansi` (4.7.1 on Central) [ja1]. Use JLine's.

**picocli-shell-jline3 4.7.7.** Tab completion of a picocli command hierarchy in a JLine 3.29.0 shell; irrelevant while decline parses arguments [pc1].

**Aesh 3.19.2.** Console framework with its own readline; TamboUI uses it as one backend; not examined further [ae1].

**TUI4J 0.3.5, Latte, Boba.** Java ports of Go's Bubble Tea. TUI4J (`com.williamcallahan`) 0.3.5 on 2026-10-23 is a fork of Latte; Boba has no Central release in the results; all are third-party aggregator facts and none was run [bt1].

### 3.3 Kotlin libraries

**Mordant 3.1.1.**
(a) Multiplatform styled output: `Terminal`, tables, panels, lists, Markdown, progress bars and animations, prompts (`YesNoPrompt`, string prompts); builder and DSL [m1]. T2 plus T1 line prompts. (b) 3.1.1 on 2026-11-04; 1,254 stars; 36 open issues; Apache-2.0; 32 releases on Central in total, 3 since 2024-12 [m2]. (c) JVM with three terminal interfaces picked at run time: JNA, FFM (JVM 22+), and a GraalVM native-image FFI module (`mordant-jvm-graal-ffi`); also Kotlin/Native and JS [m3, m4]. (d) Each of the three provider jars ships `META-INF/native-image` reflection and resource files, and the code has a native-image provider; built here with no configuration [m3]. (e) `kotlin-stdlib` 2.4.10 (1.8 MiB), `colormath`, `jna` 5.19.1; 5.0 MiB in total with the Scala library excluded. (f) Awkward. Kotlin default arguments become a constructor with a bit mask and a marker: `new Terminal(null, null, null, null, null, null, null, 0, null, null, 1023, null)`; lambdas with receiver become `kotlin.jvm.functions.Function1` returning `kotlin.Unit`; `Unit` in scope must be renamed; functions taking `Duration` get mangled names such as `animateOnThread-u4uj9nY`. The table and the prompt were written in Scala this way (20 lines); the progress bar was not (section 5). (g) Best of the six: `NO_COLOR` and `FORCE_COLOR` are read [m5]; piped, `ansiLevel=NONE`, `inputInteractive=false`; the prompt read `y` from stdin and at end of file returned `null`, with exit 0.

**Mosaic 0.18.0.** Compose-runtime terminal UI by the Compose compiler plugin; "experimental" in its own README; 2,785 stars; releases 0.16 to 0.18 until 2025-08-22; Apache-2.0; JVM and Kotlin/Native [mo1, mo2]. Awkward from Scala: it needs the Kotlin Compose compiler plugin, which scalac cannot run. Dismissed for this tool.

**Kotter 1.4.0.** Declarative console sections with live updating, input handling; JVM and Kotlin/Native (`mingwX64`, Linux, macOS); JLine 3 is "a major dependency"; JVM 24+ needs `--enable-native-access` [k1]. 699 stars, 1.4.0 on 2026-07-29, Apache-2.0. Kotlin DSL with lambdas with receivers, so it has the same Scala friction as Mordant (not tried). Not run.

### 3.4 Sources

[c1] https://github.com/neandertech/cue4s/blob/v0.0.13/README.md
[c2] https://api.github.com/repos/neandertech/cue4s/releases
[c3] https://github.com/neandertech/cue4s/issues (open issues 21, 43, 44, 45, 46, 48, 49, 52, 53, 57, 61 read through the API)
[c4] https://api.github.com/repos/neandertech/cue4s
[c5] https://github.com/neandertech/cue4s/tree/v0.0.13/modules/core/src/main/scalajvm/cue4s and https://github.com/neandertech/cue4s/tree/v0.0.13/modules/core/src/main/scalanative
[c6] https://github.com/neandertech/cue4s/blob/v0.0.13/.github/workflows/ci.yml
[c7] https://github.com/neandertech/cue4s/tree/v0.0.13/modules/core/src/main/resources/META-INF/native-image/tech.neander/cue4s_3
[c8] https://repo1.maven.org/maven2/tech/neander/cue4s_native0.5_3/maven-metadata.xml
[c9] https://repo1.maven.org/maven2/tech/neander/cue4s_3/0.0.13/cue4s_3-0.0.13.pom and https://github.com/neandertech/cue4s/blob/v0.0.13/build.sbt
[l1] https://github.com/mattlianje/layoutz/blob/v0.8.0/README.md
[l2] https://api.github.com/repos/mattlianje/layoutz/releases
[l3] https://repo1.maven.org/maven2/xyz/matthieucourt/layoutz_native0.5_3/maven-metadata.xml
[l4] https://github.com/mattlianje/layoutz/blob/v0.8.0/layoutz/src-jvm-native/Runtime.scala
[j1] https://github.com/oyvindberg/tui-scala/blob/master/readme.md
[j2] https://github.com/oyvindberg/jatatui
[j3] https://repo1.maven.org/maven2/com/olvind/jatatui/jatatui-core/maven-metadata.xml
[t1] https://github.com/llm4s/termflow/blob/main/README.md and https://llm4s.github.io/termflow/guide/testing.html
[t2] https://repo1.maven.org/maven2/org/llm4s/termflow_3/maven-metadata.xml
[t3] https://github.com/llm4s/termflow/blob/main/project/Dependencies.scala
[t4] https://github.com/llm4s/termflow/blob/main/modules/termflow-terminal/src/main/scala/termflow/tui/Capabilities.scala
[s1] https://github.com/zikolach/siglyph/blob/v0.13.0/README.md
[s2] https://repo1.maven.org/maven2/io/github/zikolach/siglyph-core_3/maven-metadata.xml
[s3] https://repo1.maven.org/maven2/io/github/zikolach/siglyph-core_native0.5_3/maven-metadata.xml
[x1] https://github.com/Tenchi2xh/Scurses
[x2] https://github.com/com-lihaoyi/fansi and https://repo1.maven.org/maven2/com/lihaoyi/fansi_3/maven-metadata.xml
[x3] https://repo1.maven.org/maven2/io/github/kitlangton/terminus_3/maven-metadata.xml and https://github.com/kitlangton/terminus
[x4] https://github.com/spacebanana420/bananatui
[x5] https://github.com/zio/zio-cli/blob/master/docs/index.md and https://repo1.maven.org/maven2/dev/zio/zio-cli_3/maven-metadata.xml
[x6] https://repo1.maven.org/maven2/com/lihaoyi/os-lib_3/0.11.10/os-lib_3-0.11.10-sources.jar
[x7] https://github.com/purplekingdomgames/tyrian and https://github.com/rleibman/thicket
[g1] https://github.com/worxbend/glyphora
[g2] https://github.com/kevin-lee/stui
[jl1] https://github.com/jline/jline3/blob/4.7.1/README.md
[jl2] https://repo1.maven.org/maven2/org/jline/jline/maven-metadata.xml and https://api.github.com/repos/jline/jline3/releases
[jl3] https://github.com/jline/jline3/blob/master/LICENSE.txt
[jl4] https://repo1.maven.org/maven2/org/jline/jline/4.7.1/jline-4.7.1.jar (listing of `META-INF/native-image`) and https://repo1.maven.org/maven2/org/jline/jline-prompt/4.7.1/jline-prompt-4.7.1-sources.jar
[tb1] https://github.com/tamboui/tamboui/blob/v0.7.0/README.md
[tb2] https://melix.github.io/blog/2026/02/17-announcing-tamboui.html
[tb3] https://api.github.com/repos/tamboui/tamboui/releases
[tb4] https://repo1.maven.org/maven2/dev/tamboui/tamboui-core/maven-metadata.xml
[tb5] https://github.com/tamboui/tamboui/blob/v0.7.0/docs/src/docs/asciidoc/backends.adoc
[tb6] https://github.com/tamboui/tamboui/tree/v0.7.0/tamboui-panama-backend/src/main/resources/META-INF/native-image
[la1] https://github.com/mabe02/lanterna/blob/master/README.md
[la2] https://api.github.com/repos/mabe02/lanterna
[la3] https://github.com/mabe02/lanterna/blob/master/src/main/java/com/googlecode/lanterna/terminal/ansi/UnixLikeTTYTerminal.java
[la4] https://repo1.maven.org/maven2/com/googlecode/lanterna/lanterna/3.2.0-alpha1/lanterna-3.2.0-alpha1.pom
[ca1] https://github.com/crramirez/casciian/blob/v1.6.0/README.md
[ca2] https://api.github.com/repos/crramirez/casciian/releases
[ca3] https://repo1.maven.org/maven2/io/github/crramirez/casciian/1.6.0/casciian-1.6.0.pom
[je1] https://jexer.sourceforge.io/about.html and https://repo1.maven.org/maven2/com/gitlab/klamonte/jexer/maven-metadata.xml
[te1] https://github.com/beryx/text-io and https://repo1.maven.org/maven2/org/beryx/text-io/maven-metadata.xml
[ja1] https://github.com/fusesource/jansi/blob/master/readme.md
[pc1] https://repo1.maven.org/maven2/info/picocli/picocli-shell-jline3/4.7.7/picocli-shell-jline3-4.7.7.pom
[ae1] https://repo1.maven.org/maven2/org/aesh/aesh/maven-metadata.xml
[bt1] https://github.com/WilliamAGH/tui4j and https://repo1.maven.org/maven2/com/williamcallahan/tui4j/maven-metadata.xml
[m1] https://github.com/ajalt/mordant/blob/3.1.1/README.md
[m2] https://api.github.com/repos/ajalt/mordant/releases
[m3] https://github.com/ajalt/mordant/tree/3.1.1/mordant-jvm-graal-ffi and https://github.com/ajalt/mordant/blob/3.1.1/docs/guide.md
[m4] https://github.com/ajalt/mordant/blob/3.1.1/mordant/src/jvmMain/kotlin/com/github/ajalt/mordant/internal/MppInternal.jvm.kt
[m5] https://github.com/ajalt/mordant/blob/3.1.1/mordant/src/commonMain/kotlin/com/github/ajalt/mordant/terminal/TerminalDetection.kt
[mo1] https://github.com/JakeWharton/mosaic/blob/0.18.0/README.md
[mo2] https://repo1.maven.org/maven2/com/jakewharton/mosaic/mosaic-runtime/maven-metadata.xml
[k1] https://github.com/varabyte/kotter/blob/v1.4.0/README.md

### 3.5 Kotlin from Scala 3: what was met

The six problems that cost time with Mordant: the 12-argument synthetic constructor; `kotlin.Unit` shadowing `Unit`; the Kotlin lambda type needing an explicit `Function1[...]` val (a function-typed val does not convert); the `table` function sitting in `TableDslKt`, not `TableKt`; `row` taking an `Array[Object]` plus an init lambda; and `-` in compiled names. Kotlin `suspend` functions and Compose plugins (Mosaic) would be worse.

### 3.6 Non-JVM references and what the JVM options lack

- ratatui (Rust): widget set, layout engine, test backend and snapshot tests, an ecosystem of widgets. jatatui and TamboUI port its model; Casciian and Lanterna do not.
- bubbletea and lipgloss (Go): Elm architecture and style objects together, plus `bubbles` (ready-made table, list, text input, progress, spinner, file picker). termflow comes closest on the JVM; TamboUI's toolkit has the widgets.
- Textual and Rich (Python): CSS styling, a pilot test API, a browser mode, markdown and syntax-highlight widgets. TamboUI has CSS styling (`tamboui-css`); none has a browser mode.
- Ink (JavaScript): React components for the terminal. Mosaic (Compose) and `jatatui-react` are the JVM equivalents, both experimental.

## 4. Hands-on results

Setup: GraalVM Community 25.0.5.1 (`native-image 25.0.5.1 2026-11-17`) from the earlier prototype work, JDK 21 for the JVM runs, sbt 1.10.11, Scala 3.9.0. `scala-cli` is not installed, so one sbt build with six subprojects was used. `clang` is absent, so no Scala Native build was possible. Each program is a `Main` object. All commands are run from `{WORK}/proj` (sources) or `{WORK}/native` (images).

Build and run:
- `sbt "cue/compile" "cue/cpFile"` (the same for `lay`, `jl`, `mor`, `tam`, `flow`); `cpFile` writes the runtime classpath to `{WORK}/proj/{id}/cp.txt`.
- JVM: `java -cp "$(cat {id}/cp.txt)" Main`.
- Native: `{WORK}/nibuild.sh {id}` runs `native-image --no-fallback -cp "$(cat {WORK}/proj/{id}/cp.txt)" Main -o {WORK}/native/{id}` (the `--no-fallback` flag gives a deprecation warning and has no effect).
- Pseudo-terminal: `python3 -I {WORK}/ptyexe.py {exe} '{keys}' {args}` (forks with `pty.fork`, window 24 by 80, sends the keys after 2.5 s) and `{WORK}/proj/pty_drive.py` for the JVM.
- Dependencies: cue4s 0.0.13, layoutz 0.8.0, `org.jline:jline` and `jline-prompt` 4.7.1, `mordant-jvm` 3.1.1, `tamboui-widgets`, `tamboui-tui` and `tamboui-jline3-backend` 0.7.0, `termflow` and `termflow-testkit` 0.4.0.

The T1 and T2 programs print a 5-row table whose second row holds `日本語のとても長いページ名 🌍`, show a progress bar over 40 steps of 50 ms (layoutz only), and ask "Apply the write?".

### 4.1 JVM runs: table, progress bar, prompt, and non-terminal input

| Library | Table with the wide cell | Progress bar | Prompt with `printf 'y\n' \|` | Prompt at end of file (`true \|`, or `</dev/null`) | Colour when piped |
|---|---|---|---|---|---|
| cue4s | not provided | not provided | answered, `result = true` | exception, process still alive after 10 s | ANSI always |
| layoutz | aligned (box columns line up) | `loader` bar drawn with cursor controls | does not read stdin: `sh: cannot open /dev/tty`, waits until killed (8 s timeout) | waits until killed | ANSI always |
| JLine 4 | not provided (the width of the cell is 29 columns for 16 characters through `AttributedString.columnLength`) | not provided | answered, `result = true` (dumb terminal) | error loop, 8.1 MB of output in 10 s, no exit | the prompt writes ANSI |
| Mordant | aligned | not built (section 5) | answered, `result = true` | `result = null`, exit 0 | none (`ansiLevel=NONE`) |

A test with stdin closed (`<&-`) was dropped: on the JVM the first file the process opens takes file descriptor 0, so both cue4s and JLine read bytes of the class path and answered "yes" by accident. Only an empty pipe and `/dev/null` are valid.

On a pseudo-terminal: cue4s answered `n` correctly (`result = false`); layoutz moved the selection with the right arrow and Enter (`result = false`); JLine, run only as a native image under a pty, selected `FfmUnixSysTerminal` and `y` plus Enter gave `result = true`; Mordant took `y` plus Enter (`result = true`).

T3 (one frame, no key input needed):
- TamboUI: `table().render(area, buffer, state)` into a `Buffer` works headless, but `Buffer.toString` prints only `Buffer[area=...]`, so there is no text dump to compare. With `BackendFactory.create()`, raw mode and the alternate screen under a pty it drew the frame (419 bytes of escapes: header `Title`, `Ns`, `Touched`, five rows, the selected row in reverse video `> 日本語…`), with each column placed by an absolute cursor move (`\e[3;36H`), so the wide cell cannot shift later columns.
- termflow: `TuiTestDriver(App, 50, 8)` rendered the frame headless (table header, divider, five rows); under a pty `TuiRuntime.run` drew it and `q` exited. In the wide row the emitted spaces after the cell number 17 against 24 in an ASCII row, so with 26 + 2 cells of text the `Ns` column lands about 12 cells to the right on a real terminal (computed from the byte stream, not seen on a screen). The emoji is a lone `Char`, shown as `?`.

### 4.2 GraalVM native image

| Program | Build | Time | Size | Configuration needed | JVM and native output |
|---|---|---|---|---|---|
| cue4s | succeeds | 43 s | 15.9 MiB | none to build; the first prompt fails at run time with a JNA `Structure.getFieldOrder()` error. One extra reflect entry for `cue4s.ChangeModeLinux$winsize` (and `$Darwin`) fixes it (second build 82 s while another build ran) | identical after the fix |
| layoutz | succeeds | 37 s | 12.2 MiB | none | table identical; the prompt waits as on the JVM |
| JLine 4 + prompt | succeeds | 42 s | 17.8 MiB | none (a warning that the FFM provider calls a restricted method; `FfmUnixSysTerminal` was selected under a pty) | identical on piped input apart from one blank line from the warning |
| Mordant | succeeds | 35 s | 12.8 MiB | none | identical (table and prompt) |
| TamboUI | succeeds | 51 s | 16.1 MiB | none | identical frame under a pty |
| termflow | succeeds | 80 s | 17.9 MiB (with the testkit's ScalaTest on the class path, so larger than needed) | `-H:IncludeResources='reference\.conf'`; without it: `TermFlow startup failed: at the root: (system properties) Key not found: 'termflow'` | identical headless frame; with the option the pty run matches the JVM, including an `InterruptedIOException` trace from the key reader at exit, which the JVM prints too |

Start-up (median of 5 runs, piped input or headless, machine not idle): cue4s JVM 365 ms, native 65 ms; JLine 315 ms, 33 ms; Mordant 315 ms, 3 ms; TamboUI 214 ms, 8 ms; termflow 214 ms, 4 ms. cue4s is slower than the others in the image because the JNA setup runs.

Each native binary prints `WARNING:` lines about `sun.misc.Unsafe` or restricted native access on stderr in this GraalVM version.

### 4.3 Scala Native

`clang` is absent (only `gcc`), so nothing was compiled for Scala Native. Published Scala Native 0.5 artifacts (the jars hold `.nir` files, so they are Scala Native libraries and not JVM jars): cue4s (431 `.nir` files), layoutz (629), Siglyph core (2,946). termflow, JLine, TamboUI, Mordant, Casciian, Lanterna have none; Mordant has a Kotlin/Native target, which Scala Native cannot use.

## 5. What could not be verified, and why

- Windows behaviour of every library: there is no Windows host here. Only repository facts are given (cue4s has Windows code and no Windows CI; Siglyph excludes Windows; Casciian documents a flag; layoutz needs `/dev/tty`).
- Scala Native builds: `clang` is absent, so the claim is limited to artifact names and `.nir` presence.
- A Mordant progress bar: its Scala-visible API takes a value-class `Duration` with mangled names and many default parameters; after the table and prompt took the time budget it was not written. Mordant's own T2 claim for progress rests on its README.
- Mordant arrow-key list prompts: the docs were not read beyond the guide's module list, so only line prompts are claimed.
- Siglyph, Casciian, Lanterna, Jexer, Kotter, Mosaic, jatatui, glyphora, STUI, Aesh, TUI4J were read (README, build file, metadata) but not compiled or run, to keep the hands-on to six libraries.
- The `jline-graal` module was not used: the metadata in the `jline` bundle was enough for the build, so what the module adds is unknown.
- layoutz progress bar: it ran without error in a pty (5 KB of output) but its look was not inspected.
- Two-year cadence of projects created in 2026 (TamboUI, Casciian, Siglyph, glyphora, STUI) is shorter than two years by construction.
- Third-party facts about TUI4J, Latte and Boba come from search-result summaries and Maven metadata, not from their repositories.
- GraalVM start-up figures are medians of five runs on a machine that had other work running; they show the order of magnitude, not exact values.
- Why a closed stdin test is missing: section 4.1.
