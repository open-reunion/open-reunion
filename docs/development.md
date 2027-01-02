# Development and Verification

## Modules and architecture

| Module | Responsibility |
| --- | --- |
| `core` | Pure domain, simulation, media decoding, and UI geometry |
| `io` | Strict JSON serialisation, closed-schema definition and locale loading, preferences persistence, and native save I/O |
| `headless` | Finite JSON Lines command runner for scripted simulation and automated verification |
| `lwjgl3` | libGDX desktop application, audio, GPU scaling shaders, and release packaging |

```mermaid
flowchart TD
    lwjgl3["lwjgl3 (desktop app, libGDX, LWJGL, audio, shaders, Logback)"]
    headless["headless (JSON Lines CLI runner, Logback)"]
    io["io (Jackson strict JSON, saves, definitions, i18n, manifests, prefs)"]
    core["core (domain, simulation, session, media decoding, UI geometry, SLF4J API)"]

    lwjgl3 --> io
    lwjgl3 --> core
    headless --> io
    headless --> core
    io --> core
```

Isolation constraints:

- **Jackson 3.3.1** is confined to `io` (`org.openreunion.io.json`) and excluded from `core`, `headless`, and `lwjgl3`.
- **`lwjgl-jemalloc` is excluded** across all configurations so LWJGL resolves the OS standard allocator (`StdlibAllocator`) directly: neither Open Reunion nor libGDX calls jemalloc APIs, keeping the native surface and third-party notices smaller and ensuring invalid native frees fail fast.
- **SLF4J 2.0.20 / Logback 1.6.10:** Logging facade dependencies stay separate from the concrete Logback backend; `core` does not depend on Logback.
- **Package boundaries:** Checkstyle enforces control-flow braces (`config/checkstyle/checkstyle.xml`) and package dependency isolation (`config/checkstyle/import-control.xml`) across `definitions.*`, `diplomacy.*`, `entity`, `forces.*`, `i18n`, `media.*`, `session.*`, `ui.*`, `desktop.*`, and outer modules without suppression filters.

## Game systems overview

```mermaid
flowchart LR
    front["Front-ends (lwjgl3 desktop, headless CLI)"]
    ui["UI primitives (ui.geometry, ui.hit, ui.input, ui.screen.*)"]
    cmd["session.command (GameCommand, CommandGateway)"]
    sess["session & session.workflow (PlaySession)"]
    proj["session.projection (immutable SessionProjection)"]
    sim["Simulation domains (colonies, facilities, stores, treasury, manufacturing, technology, personnel, forces, spacelocal, politics, diplomacy, time, random)"]
    kernel["Shared kernel (model, entity, collections, definitions.*)"]
    media["Media pipeline (media.asset, media.admission, media.format.*, media.presentation)"]
    ioLayer["I/O boundary (io.*, Jackson in io.json, persistence)"]

    front -->|"dispatches commands"| cmd
    cmd --> sess
    sess -->|"orchestrates"| sim
    sim --> kernel
    sess -->|"publishes read models"| proj
    proj --> front
    front --> ui
    ui -->|"i18n keys & asset handles"| media
    ioLayer -->|"definitions, i18n, manifests, prefs, saves"| sess
    ioLayer -->|"reads/writes files"| media
    media -->|"verified assets, pixels, audio"| front
```

- **Command/projection boundary:** Front-ends never mutate simulation state directly; they send typed `GameCommand`s through `CommandGateway` to `PlaySession` and render immutable `SessionProjection` snapshots.
- **Domain isolation:** `session.workflow` coordinates simulation packages (`colonies`, `facilities`, `stores`, `treasury`, `manufacturing`, `technology`, `personnel`, `forces`, `spacelocal`, `politics`, `diplomacy`, `time`, `random`). Tactical `forces.space` and `forces.ground` stay mutually isolated; `diplomacy` conversation tables are isolated per faction.
- **Shared kernel:** `model`, `entity`, `collections`, and `definitions.*` carry cross-domain vocabulary, runtime identity, immutable enum collections, and authored definitions without depending on outer layers or `i18n`.
- **UI primitives:** `ui.geometry`, `ui.hit`, `ui.input`, and sibling-isolated `ui.screen.*` packages handle layout, hit-testing, and toolbar/hotspot tables without depending on `session` or `definitions`.
- **Media pipeline:** `media.asset` defines typed asset handles, `media.admission` verifies external read-only DOS files, `media.format.*` decodes formats in sibling-isolated packages, and `media.presentation` prepares pixels and audio strictly for `lwjgl3`.
- **I/O boundary:** `io.*` isolates strict JSON parsing (`io.json`), definition/locale loading, media manifests, `preferences.json`, and atomic native saves (`persistence`) outside the core simulation.

## Toolchain and pinned dependencies

| Component | Version |
| --- | --- |
| Java | Stable JDK 25 (preview features and incubator APIs disabled) |
| Gradle wrapper | `9.9.4` (distribution checksum verified) |
| libGDX | `1.14.2` |
| LWJGL | `3.4.3` |
| Jackson | `3.3.1` |
| SLF4J / Logback | `2.0.20` / `1.6.10` |
| JUnit / AssertJ | `6.1.3` / `3.27.7` |
| Spotless / Palantir Java Format | `8.12.0` / `2.103.0` |
| Checkstyle | `14.6.0` |

## Build, format, and test commands

```sh
./gradlew spotlessApply
./gradlew clean spotlessCheck check build
./gradlew :lwjgl3:run
./gradlew :headless:runCommandRunner
```

The root `check` task includes formatting, toolchain verification, Checkstyle, and JUnit tests. Run `./gradlew resolveDependencyDocs` to cache source and Javadoc JARs for external Java modules selected by the compile, runtime, test, and smoke classpaths (use `--offline` after an online run). The task reports missing optional JARs and fails on resolution errors; Gradle plugins and the Gradle distribution sit outside these classpaths.

## Packaging and release staging

Project version resolves automatically without external plugins: `-PreleaseVersion=<version>` overrides, otherwise Gradle invokes `git describe --tags --match 'v*' --abbrev=7` (exact tag `v1.0.0-rc5` becomes `1.0.0-rc5`; commits ahead of a tag become `<lastTag>-dev+<shortSha>`; untagged repositories fall back to `0.0.0-dev+<shortSha>` or `0.0.0-dev`). `:core:generateBuildInfo` writes a deterministic `org/openreunion/diagnostics/build-info.properties` resource (and JAR manifests record `Implementation-Version`) exposed via `BuildVersion` for the desktop startup log and Entry Menu label. Pushing a `v*` Git tag on a verified merge commit on `main` triggers `.github/workflows/release.yml` automatically; see [CI and release workflow](#ci-and-release-workflow).

Build an unpacked application distribution in `lwjgl3/build/install/lwjgl3`:

```sh
./gradlew :lwjgl3:installDist
```

Stage a single-platform release tree with:

```sh
./gradlew -PreleaseVersion=<version> -PtargetPlatform=<platform> :lwjgl3:stageReleaseApp
```

Supported `-PtargetPlatform` values: `linux-x86_64`, `windows-x86_64`, `macos-arm64`.

## CI and release workflow

All changes land on `main` through pull requests verified by `.github/workflows/ci.yml` and merged with merge commits (preserving DCO 1.1 sign-offs). Packaging is factored into `.github/workflows/package.yml` and shared by PR dry-runs and tagged releases via `.github/actions/setup-java-gradle/action.yml`, while `.github/workflows/release.yml` performs zero duplicate test runs and gates publishing on a verified green CI run.

```mermaid
flowchart LR
    pr["Pull Request to main"] --> ci["ci.yml (DCO + Linux/Win/macOS + Dry-Run Gate)"]
    ci -->|"merge commit M"| main["main branch"]
    main -->|"push tag vX.Y.Z"| val["release.yml: Validate & Verify CI"]
    val --> pkg["package.yml (Linux, Windows, macOS)"]
    pkg --> pub["release.yml: Draft Release + SHA256SUMS.txt"]
```

### Pull request verification (`ci.yml`)

`Detect Change Scope` runs `.github/scripts/ci_scope.py`, the built-in self-tests for `ci_scope.py`, `verify_release_ci.py`, and `release_notes.py`, and pre-merge `release_notes.py validate-pr` checks to route each pull request into either the docs-only fast path or full 3-OS verification while preserving five stable cancellation-safe Ruleset check names:

| Check | Runner | Scope |
| --- | --- | --- |
| `DCO Sign-off` | `ubuntu-24.04` | Requires DCO 1.1 `Signed-off-by` trailers on all PR commits |
| `Build & Check (linux-x86_64)` | `ubuntu-24.04` | Gate for `Full Build & Check (linux-x86_64)` (`./gradlew --no-daemon --stacktrace check`) or, on docs-only PRs, `Docs & Guardrail Check (linux-x86_64)` (`spotlessMiscCheck`, `RepositoryGuardrailTest`, and `ReleaseNoticesAndAssetsTest`) |
| `Test (windows-x86_64)` | `windows-2025` (gate on `ubuntu-24.04`) | Gate for `Full Test (windows-x86_64)` (`.\gradlew.bat --no-daemon --stacktrace test -x :headless:test`); skipped on docs-only PRs |
| `Test (macos-arm64)` | `macos-15` (gate on `ubuntu-24.04`) | Gate for `Full Test (macos-arm64)` (`./gradlew --no-daemon --stacktrace test -x :headless:test`); skipped on docs-only PRs |
| `Packaging Dry-Run` | `ubuntu-24.04` + matrix | Calls `package.yml` (`1.0.0-ci`, no uploads) whenever build, packaging, icon, notice, `.gitattributes`, workflow, or CI script files change; skipped otherwise |

- **Docs-only fast path (strict allowlist):** Regular non-executable files (`100644` or deleted `000000`) restricted strictly to `README.md`, `CHANGELOG.md`, `CONTRIBUTING.md`, `AGENTS.md`, `.gitignore`, `.github/PULL_REQUEST_TEMPLATE.md`, `.github/SECURITY.md`, `docs/**/*.md`, and `.github/ISSUE_TEMPLATE/*.{yml,yaml,md}` run `DCO Sign-off` plus `Docs & Guardrail Check (linux-x86_64)` on Linux only.
- **Fail-closed full verification:** Any code, resource, symlink, executable mode change, unknown file, empty diff, `.gitattributes`, `LICENSE`, `NOTICE`, `THIRD-PARTY-NOTICES.txt`, Gradle script, workflow, or `.github/scripts/` change — as well as all weekly Monday `schedule` and manual `workflow_dispatch` runs (with optional `run_packaging: true`) — runs full 3-OS verification.
- **Cancellation-safe Ruleset gates:** The four gate jobs (`Build & Check (linux-x86_64)`, `Test (windows-x86_64)`, `Test (macos-arm64)`, and `Packaging Dry-Run`) always evaluate on pull requests without skipping on cancellation, so cancelling a worker job fails the corresponding gate.

### Tag-only release flow (`release.yml` + `package.yml`)

1. Merge the up-to-date PR into `main` using a merge commit (`M`, whose tree matches `M^2`).
2. Tag `M` as `v<SemVer>` (for example `v1.0.0-rc7` or `v1.0.0`) and push the tag.
3. `release.yml:validate` verifies the tag format, confirms `M` is on `main`, runs `.github/scripts/verify_release_ci.py` to confirm `M` is a strict 2-parent up-to-date merge commit (`M^{tree} == M^2^{tree}`) backed by a green full 3-OS `ci.yml` pass — either directly on `M^2` / `M`, or by walking a strictly verified first-parent chain of docs-only merge commits (such as a pre-release `CHANGELOG.md` and `docs/releases/v<version>.md` update) back to a full 3-OS `ci.yml` pass — runs `.github/scripts/release_notes.py validate` to verify concise release notes and the matching `CHANGELOG.md` entry before packaging begins, and refuses to overwrite any published release.
4. `package.yml` builds and smoke-probes all six Linux, Windows, and macOS distributions using tracked `ReleaseSmokeProbe.java`, then uploads distribution and runtime-metadata artefacts.
5. `release.yml:publish-draft` verifies checksums, generates `SHA256SUMS.txt`, renders the concise GitHub Release body via `.github/scripts/release_notes.py render` (with `docs/releases/v<version>.md`, download links, a pinned `THIRD-PARTY-NOTICES.txt` link, and collapsed Temurin 25 runtime metadata), and creates or updates the GitHub draft release.

### Day-to-day example (PR, merge, and tag)

`.github/workflows/package.yml` (`Package`) is a reusable `workflow_call` helper; it never runs directly, so its own Actions tab stays empty and its jobs appear inside whichever `CI` or `Release` run called it.

1. **Open a PR and push commits:** `CI` runs automatically on every push to the PR branch (cancelling superseded runs). Docs-only PRs run `DCO Sign-off` and `Docs & Guardrail Check (linux-x86_64)` on Linux only and pass all five Ruleset checks rapidly; ordinary game or UI PRs run full 3-OS verification while skipping `Package`; PRs touching build, Gradle, launcher, icon, notice, `.gitattributes`, workflow, or CI script files also run the full 3-OS `1.0.0-ci` dry-run without uploading artefacts.
2. **Merge into `main`:** Click **Create a merge commit** once all five checks are green and the branch is up to date. No duplicate CI run fires on `main`; ordinary PRs stop here. A docs-only PR (such as updating `CHANGELOG.md` and adding concise player-facing notes in `docs/releases/v<version>.md` right before tagging) runs the fast path and can be tagged directly for release because `verify_release_ci.py` verifies the docs-only chain back to the preceding full green 3-OS CI pass.
3. **Tag `main` when ready to release:** Pull `main`, create an annotated `v*` tag on the merge commit, and push it:

   ```sh
   git checkout main
   git pull
   git tag -a v1.0.0 -m "Open Reunion 1.0.0"
   git push origin v1.0.0
   ```

4. **`Release` drafts the release (~3–4 minutes):** `Validate & Verify CI` verifies the merge commit and green CI (~9 seconds), calls `Package` (zero JUnit re-runs), checks SHA-256 hashes, and puts all six distributions plus `SHA256SUMS.txt` into a draft release for manual publication.

Release tags must always be pushed onto merged `main` commits, never inside a PR branch; `Validate & Verify CI` rejects unmerged PR commits immediately in ~9 seconds.

## Desktop smoke tests

Run separately from `./gradlew check` on a desktop with OpenGL. All smoke tests share a single sequential JVM via JUnit 6 (`:lwjgl3:verifyDesktopSmokes`). Media-free checks (`DesktopSmokeTest`, `DesktopFailureSmokeTest`, `EntryDesktopSmokeTest.bootstrapRecoveryFlow`, and `SmokeTestHarnessTest`) run without media; media-backed campaign and cutscene smokes skip cleanly via JUnit `Assumptions` unless `-Dopenreunion.mediaDir` and/or `-Dopenreunion.cdMediaDir` are supplied.

```sh
./gradlew :lwjgl3:verifyDesktopSmokes
./gradlew --offline :lwjgl3:verifyDesktopSmokes -Dopenreunion.mediaDir=/path/to/original/media
./gradlew --offline :lwjgl3:verifyDesktopSmokes -Dopenreunion.mediaDir=/path/to/floppy -Dopenreunion.cdMediaDir=/path/to/cd
```

Filter to an individual smoke suite with JUnit `--tests`:

```sh
./gradlew :lwjgl3:verifyDesktopSmokes --tests 'org.openreunion.desktop.DesktopSmokeTest'
./gradlew --offline :lwjgl3:verifyDesktopSmokes --tests 'org.openreunion.desktop.ColonyDesktopSmokeTest' -Dopenreunion.mediaDir=/path/to/original/media
```

Pass `-Dopenreunion.captureDir=/path/to/output` to write canonical `320x200` and native framebuffer PNG captures alongside nearest-neighbour pixel verification.

## Campaign qualification cohort

An opt-in paired-seed qualification harness (`qualification-harness-v2`, policy `LiberationPolicy-v1.1-qual`) runs canonical `CLASSIC` (all Improvements off) and `ENHANCED` (all Improvements on) campaigns across available CPU cores. It is tagged `qualification-cohort` and excluded from routine `:headless:test` and `./gradlew check`:

- **Schema v2 artefacts:** `cohort-manifest.json` (`UNIFORM_WITHOUT_REPLACEMENT_UINT32_MINUS_EXPOSED`, `policySourceSha256` freeze lock against `ExposedSeedsRegistry`), `cohort-report.json`, `cohort-report.md`, `cohort-summary.md`, profile-scoped `failures/{classic,enhanced}/`, and offline human-reviewed `triage.json`.
- **Non-circular adjudication:** separates `ExecutionOutcome` from `RunAdjudication` (`VERIFIED_VICTORY`, `INVARIANT_CLEAN_DEFEAT`, `ENGINE_DEFECT`, `UNADJUDICATED_ANOMALY`, `INFRASTRUCTURE_BLOCKED`) under the settled-boundary `SessionInvariantObserver`, failing closed on unexpected `CommandStatus.REJECTED` outcomes.
- **Stratified live `LoadSave`:** exercises live save/reload round-trips on `10%` of paired seeds (`entryIndex % 10 == 0`; Act 2 and Act 4 manual saves on `CLASSIC`, `QuickSave` and midnight-committed rolling `AUTOSAVE` on `ENHANCED`).
- **Media modes:** supports synthetic `ProceduralSyntheticMediaFixture` (`procedural`, deterministic CI proxy with zero original game assets) alongside user-supplied English Floppy (`floppy`) and Official English CD (`cd`) directories; media-backed tests skip cleanly via JUnit `Assumptions` when unset.

```sh
./gradlew :headless:qualifyCampaignCohort --tests 'org.openreunion.headless.playthrough.CampaignCohortQualificationTest' -Dopenreunion.cohort.mediaMode=procedural -Dopenreunion.cohort.seeds=10 -Dopenreunion.cohort.generatorSeed=random -Dopenreunion.cohort.profile=both
./gradlew :headless:qualifyCampaignCohort --tests 'org.openreunion.headless.playthrough.CampaignCohortQualificationTest' -Dopenreunion.cohort.mediaMode=cd -Dopenreunion.cdMediaDir=/path/to/cd -Dopenreunion.cohort.seeds=50 -Dopenreunion.cohort.generatorSeed=random -Dopenreunion.cohort.profile=both -Dopenreunion.cohort.reportDir=build/reports/release-cohort
./gradlew :headless:qualifyCampaignCohort --tests 'org.openreunion.headless.playthrough.ImprovementMatrixQualificationTest' -Dopenreunion.cohort.mediaMode=procedural
./gradlew :headless:qualifyCampaignCohort --tests 'org.openreunion.headless.playthrough.DualEditionCohortParityTest' -Dopenreunion.mediaDir=/path/to/floppy -Dopenreunion.cdMediaDir=/path/to/cd -Dopenreunion.cohort.manifest=build/reports/release-cohort/cohort-manifest.json -Dopenreunion.cohort.seeds=10
```

Routine media-free `:headless:test` also runs the deterministic Gate A/B checks (`CanonicalProfilesPlaythroughTest`, `MultiActDifferentialPersistenceTest`, parameterised across Procedural-Synthetic, Floppy, and Official English CD), synthetic frozen `v1.0.0` golden-save regression checks (`FrozenV1GoldenSaveRegressionTest`), `EXTENDED_BUILDINGS` (`> 100` facilities, `ExtendedBuildingsIntegrationTest`), and the targeted alternate-branch and colony crisis suite (`AlternateBranchAndCrisisPlaythroughTest`). A standalone nightly workflow (`.github/workflows/nightly-cohort.yml`) runs `10` fresh paired procedural-synthetic seeds daily at `03:00 UTC` on GitHub Actions `ubuntu-24.04` (`4` vCPUs) and uploads the manifest, reports, and any failure bundles as artefacts; point/minor releases (`1.0.x` / `1.1.0`) run `50` paired Official English CD seeds locally alongside Gate A/B, targeted suites, and `:lwjgl3:verifyDesktopSmokes` (reserving `100+` seeds for major core-simulation rewrites and `10`-seed Floppy ↔ CD parity for media/init changes).

Supported system properties:

- `-Dopenreunion.cohort.mediaMode=cd|floppy|procedural|synthetic` — media source selection
- `-Dopenreunion.cohort.manifest=<path>` — frozen Schema v2 manifest path (enforces `policySourceSha256` lock and held-out disjointness against `ExposedSeedsRegistry`)
- `-Dopenreunion.cohort.seeds=<N>` — number of paired seeds (default `50` when generating inline, or subset size for `DualEditionCohortParityTest`)
- `-Dopenreunion.cohort.generatorSeed=<hex|random>` — optional 64-bit hexadecimal generator seed or `random` (draws via `SecureRandom` and records the exact `generatorSeedHex` in `cohort-manifest.json` for reproduction; ignored when `-Dopenreunion.cohort.manifest` is supplied)
- `-Dopenreunion.cohort.devPrefix=<N>` — optional leading `DEVELOPMENT` prefix size when generating inline (defaults to `0` when `-Dopenreunion.cohort.generatorSeed` is supplied, otherwise `min(5, seeds)`)
- `-Dopenreunion.cohort.profile=both|classic|enhanced` — profile selection
- `-Dopenreunion.cohort.reportDir=<dir>` — output directory for manifest and Schema v2 reports (default `headless/build/reports/qualification`)
- `-Dopenreunion.playthrough.maxConcurrency=<N>` — worker thread override
- `-Dopenreunion.mediaDir=<dir>` and `-Dopenreunion.cdMediaDir=<dir>` — optional real-media directories for edition-backed runs

Statistical and scope limits: `CLASSIC` and `ENHANCED` share identical seeds and are never pooled into a single binomial confidence bound. One-sided 95% upper confidence bounds (`1 - 0.05^(1/n)`) apply strictly to fixed single-profile held-out splits with zero defects, anomalies, infrastructure blocks, or skips. Observing zero `ENGINE_DEFECT` verdicts under the single automated policy `LiberationPolicy-v1.1-qual` does **not** prove a defect-free engine, does **not** bound human-play failure rates, and does **not** cover the full 256-combination Improvement matrix; it complements—rather than replaces—unit/integration tests and `:lwjgl3:verifyDesktopSmokes` for desktop UI, rendering, and input behaviour.

## Diagnostics and logging

Desktop diagnostics use rotating files in the OS user log directory:

- **Linux:** `$XDG_STATE_HOME/open-reunion/logs` (when `$XDG_STATE_HOME` names an absolute directory), otherwise `~/.open-reunion/logs`
- **Windows:** `%LOCALAPPDATA%\Open Reunion\logs`
- **macOS:** `~/Library/Logs/Open Reunion`

Logs roll daily and at 2 MB, retain seven days, and cap archives at 20 MB. `WARN` and `ERROR` also go to stderr; file initialisation failure falls back to stderr. Diagnostics retain exception causes and suppressed failures.

Useful overrides:

- `-Dopenreunion.logDir=<dir>` — override the log directory
- `-Dopenreunion.logLevel=DEBUG|TRACE` — enable verbose diagnostics
- `OPEN_REUNION_OPTS` — pass custom JVM options on portable / `-no-jre` launchers (for example `-Dopenreunion.logLevel=DEBUG` or `-Dopenreunion.scaling=pixel-art`)

## Documentation and contribution standards

- Engineering conventions, British English, and package-boundary rules: [AGENTS.md](../AGENTS.md)
- Contribution workflow and DCO 1.1 sign-off (`git commit -s`): [CONTRIBUTING.md](../CONTRIBUTING.md)
- Documentation ownership:
  - Timeless original-game bugfixes and deliberate departures → [docs/departures.md](departures.md)
  - Shipped player-facing additions → [docs/features.md](features.md)
  - Unshipped planned work (delete when shipped and promote) → [docs/roadmap.md](roadmap.md)
  - Per-release engine deltas starting at `1.0` → [CHANGELOG.md](../CHANGELOG.md)
  - Concise player-facing GitHub Release notes → `docs/releases/v<version>.md` (plain paragraphs, bullet lists, or `###` subheadings only; file-relative links pinned to the tagged commit on render; paired with a matching `CHANGELOG.md` `## [<version>]` section and compare/tag reference link; validated pre-merge by `release_notes.py validate-pr` and previewable locally via `python3 -B .github/scripts/release_notes.py render --version <version> --commit "$(git rev-parse HEAD)" --placeholder-runtime-meta --output -`)
