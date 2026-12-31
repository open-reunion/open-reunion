# Contributing to Open Reunion

Contributions are accepted under the project licence,
[GPL-3.0-or-later](LICENSE). You keep the copyright to your work; no
contributor licence agreement is required.

## Developer Certificate of Origin

Every commit must be signed off to certify the
[Developer Certificate of Origin 1.1](https://developercertificate.org/): that
you wrote the change, or otherwise have the right to submit it under the project
licence. Add the sign-off with `git commit -s`, which appends:

```text
Signed-off-by: Your Name <you@example.com>
```

Use your real name or an established public identity, matching the commit
author.

## Independent implementation boundary

Open Reunion is an independent reimplementation. Do not submit code, data
tables, comments or text copied or translated from the original game, from
disassembly of it, or from other implementations whose licences do not permit
it, including Reunion Remastered. Never commit original game files or media,
including extracted or converted assets.

Third-party code under a compatible licence is welcome when its origin is
clear. Keep the upstream copyright and licence notice in the file and add an
entry to [NOTICE](NOTICE).

## Before submitting

Follow the build and verification steps in [docs/development.md](docs/development.md). Follow
[AGENTS.md](AGENTS.md) for Java 25, British English, package-boundary, and
anti-drift engineering rules (including unnamed `_` variables, complete
migrations, test-only scaffolding placement, and zero Checkstyle suppression
filters). Run `./gradlew spotlessApply` after Java edits, and make sure
`./gradlew spotlessCheck check` passes.

All changes land on `main` through up-to-date pull requests merged with merge
commits so every DCO 1.1 sign-off is preserved intact. You are free to rebase,
amend, and force-push your pull request branch during review; see
[CI and release workflow](docs/development.md#ci-and-release-workflow) for the
required checks and release process.
