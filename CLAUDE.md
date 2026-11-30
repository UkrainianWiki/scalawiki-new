# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Privacy rules

- **No personal data or local paths in the repository:** files, commit messages and identities carry no names of people, account names, personal email addresses, home folders or local paths of a checkout or worktree. Write repository-relative paths and `{placeholder}` names. This covers docs, plans and specs too.
- **Neutral test data:** fixtures and examples use made-up accounts (`ExampleUser`, `ExampleBot`, `example.org`) with synthetic ids and dates; a response recorded from a live wiki gets its account names and ids replaced.
- **No contact in code:** the HTTP User-Agent names only the project page (`HttpClient.DefaultUserAgent`); an operator's contact comes from `SCALAWIKI_USER_AGENT`. Credentials, if ever needed, come from the environment, never from code, config or tests.
- **Enforced:** the hooks (`git config core.hooksPath .githooks`) and CI's `private-strings` job run `scripts/check-private-strings.py` against a list kept outside the repository. A hit is fixed, never bypassed (no `--no-verify`), and its matched text is never printed or quoted. The list doesn't cover every name, so review for others too ([CONTRIBUTING.md](CONTRIBUTING.md#private-strings)).

