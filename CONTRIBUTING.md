# Contributing

## Setup

Enable the repository's git hooks once per clone (worktrees share the setting):

```bash
git config core.hooksPath .githooks
```

The hooks need `python3` (or `python`) 3.8+ on the `PATH`; see [Private strings](#private-strings).

## CI

Two jobs run on every pull request and on every push to `main`:

- `private-strings` refuses personal data and local paths; see [Private strings](#private-strings).
- `build` runs the commands a contributor runs locally, one step each, so the failing stage is
  visible: `sbt scalafmtCheckAll scalafmtSbtCheck` (sources and build files), `sbt Test/compile`,
  `sbt test`. It uses no secrets, so it also runs for a pull request from a fork. A newer push to a
  pull request replaces its run; every push to `main` is verified.

Tests that call a live wiki are tagged `Integration` and run only with `MEDIAWIKI4S_INTEGRATION=1`.
No workflow sets it, so they never run in CI.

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
