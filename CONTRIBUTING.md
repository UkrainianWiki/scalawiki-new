# Contributing

## Setup

Enable the repository's git hooks once per clone (worktrees share the setting):

```bash
git config core.hooksPath .githooks
```

The hooks need `python3` (or `python`) 3.8+ on the `PATH`; see [Private strings](#private-strings).

## CI

Three jobs run on every pull request and on every push to `main`:

- `private-strings` refuses personal data and local paths; see [Private strings](#private-strings).
- `build` runs the commands a contributor runs locally, one step each, so the failing stage is
  visible: `sbt scalafmtCheckAll scalafmtSbtCheck` (sources and build files), `sbt Test/compile`,
  `sbt test`. It uses no secrets, so it also runs for a pull request from a fork. A newer push to a
  pull request replaces its run; every push to `main` is verified.
- `generated` regenerates the request classes with `sbt generateModules` and fails on any modified,
  added or deleted file; see [Generated code](#generated-code). It needs no container and no secret.

Tests that call a live wiki are tagged `Integration` and run only with `MEDIAWIKI4S_INTEGRATION=1`.
No workflow sets it, so they never run in CI.

## Generated code

The request classes under `core/src/main/scala/ua/org/wikimedia/mediawiki4s/modules/generated` and
their examples under `core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/generated` are
generated from the snapshots in `snapshots/`. A generated file is never edited by hand: change the
snapshot or the generator, run `sbt generateModules`, and commit the generated files on their own,
apart from the hand-written change.

The `generated` job of the `Build` workflow runs `sbt generateModules` on the pull request and fails
when `git status` then shows any modified or untracked file. It uses the same Java (Temurin 21) as the
`build` job, because the generator escapes characters by the JDK's Unicode tables. The job name
`generated` is stable, so a branch ruleset can require it.

The snapshot is refreshed by the `Snapshot refresh` workflow, which a maintainer starts by hand from
the Actions page, on `main`. It starts the stock container, records `paraminfo`, regenerates, and
when anything changed pushes the branch `snapshot-refresh`, opens or updates a pull request and
starts `Build` and `Private strings` on that branch. It stages only `snapshots/` and the generated
directories named by each `snapshots/*/set.json`, and fails if anything else is modified.

The repository owner has to enable "Allow GitHub Actions to create and approve pull requests"
(Settings, Actions, General, Workflow permissions) before the workflow can open its pull request;
until then a run pushes the branch and fails at that step. To run it weekly, once the setting is on,
add this under `on:` in `.github/workflows/snapshot-refresh.yml` (it is left out so that no scheduled
run fails before the setting exists):

```yaml
  schedule:
    - cron: "17 4 * * 1"
```

## Tests that write

No test contains credentials for a real wiki, and no test logs in to or writes to a real wiki. A test that needs a session is scripted (`TestSession`) or tagged `Container`.

`Container` specs log in to and write to a disposable MediaWiki that runs in Docker on the loopback interface. They run only with `MEDIAWIKI4S_CONTAINER=1`, and CI's `build` job does not start the container, so they never run there. Locally:

```bash
scripts/mediawiki-container.sh up                # start the container and install the wiki once
eval "$(scripts/mediawiki-container.sh env)"     # export the variables below
sbt test
scripts/mediawiki-container.sh down              # remove the container and its data
```

The output of `env` contains a generated password: do not print or save it. The container's passwords are generated when it starts and are never written to the repository. With the container down, `eval "$(scripts/mediawiki-container.sh env)"` sets nothing, and `sbt test` then passes with the container specs silently excluded: check that they ran.

- `MEDIAWIKI4S_CONTAINER`: `1` runs the `Container` specs.
- `MEDIAWIKI4S_CONTAINER_URL`: the API endpoint, by default `http://localhost:8080/api.php`; a host that is not a loopback host is refused. `MEDIAWIKI4S_CONTAINER_PORT` sets the port the script uses.
- `MEDIAWIKI4S_CONTAINER_BOT_USER` and `MEDIAWIKI4S_CONTAINER_BOT_PASSWORD`: the bot password generated at install, which the container specs log in with.
- `MEDIAWIKI4S_BOT_USER`, `MEDIAWIKI4S_BOT_PASSWORD` and `MEDIAWIKI4S_OAUTH2_TOKEN`: what `Credentials.fromEnv` reads for a program that uses the library. No test reads them from the environment.

## Private strings

Commits must not carry personal data or local paths: names of people, account names, personal
email addresses, home folders, local paths of a checkout or a worktree, worktree names.
`scripts/check-private-strings.py` refuses the strings on a list kept outside the repository:

- the `pre-commit` hook checks the staged files (`--staged`), the `commit-msg` hook the message and
  the author and committer identity (`--message`); enable them as in [Setup](#setup);
- CI's `private-strings` job checks a PR's added lines, its commits' identities and messages
  (`--range`) and the whole tree (`--all`), with the list from the repository secret
  `PRIVATE_STRINGS`; without the secret the job fails;
- a PR from a fork gets no secrets, so for it the job skips the list checks with a notice. Before
  merging a fork's PR, a maintainer checks out its branch and runs
  `python3 scripts/check-private-strings.py --range origin/main..HEAD` with the list.

The list has one rule per line, `CATEGORY<TAB>REGEX`: a category of lowercase letters, digits and
`-` (`^[a-z][a-z0-9-]{0,30}$`), a tab, and a Python regex; `#` starts a comment line. Two
categories are special: `allow` rules are removed from a line before the others are tried, and
`skip-path` rules name files that aren't read. A line that isn't a valid rule is refused by its
line number, never its text. The script reads the list, in order, from `--patterns FILE`, the file
named by `SCALAWIKI_PRIVATE_STRINGS_FILE` (a missing file is an error, not "no list"), the content
of `SCALAWIKI_PRIVATE_STRINGS` (CI's secret), or the default file
`%APPDATA%\scalawiki\private-strings` (Windows), `$XDG_CONFIG_HOME/scalawiki/private-strings` or
`~/.config/scalawiki/private-strings`; files are UTF-8, a byte order mark is fine. The list has
the same format as the wlxjury project's, so one file can serve both (a symlink works). Samples for
`--self-test` sit next to it in `private-strings.samples`, one `hit<TAB>TEXT` or `pass<TAB>TEXT`
per line.

Maintainers have the list; without it, or with one that has no rule but `allow` and `skip-path`,
the hooks warn and let the commit through, and CI fails; CI also fails on a refused line. The file
may have comments, but keep them out of the `PRIVATE_STRINGS` secret: GitHub masks each line of a
secret in all logs, and a short comment line would mask ordinary words. A hit names the file and
line and the rule's category, never the matched text. The list doesn't cover every name or home
folder, so review for those too.

Write repository-relative paths, `{user}`-style placeholders and neutral sample names
(`ExampleUser`, `ExampleBot`, `example.org`) with synthetic ids and dates. Test fixtures recorded
from a live wiki get their account names and ids replaced. A contact for the HTTP User-Agent comes
from the environment (`MEDIAWIKI4S_USER_AGENT`), never from the code. A real hit is fixed, not
bypassed (no `--no-verify`).
