# Changelog

All notable changes to Open Reunion will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [1.0.1] - 2027-01-02

### Fixed

- Defensive space-combat roster collection now executes when entering Screen 29 rather than mid-hour inside `HourSequence`, preserving same-hour arriving defenders without phantom losses on unarmed retreat (PR #10).

### Changed

- Upgraded the opt-in campaign qualification harness to v2 (`LiberationPolicy-v1.1-qual`, Schema v2 reports, settled-boundary `SessionInvariantObserver`, non-circular `ExecutionOutcome × RunAdjudication` taxonomy with offline `triage.json`, `10%` stratified live `LoadSave` round-trips, `ExposedSeedsRegistry` excluding `1,430` retired seeds, and `policySourceSha256` freeze lock).
- Added the independently generated `ProceduralSyntheticMediaFixture` (`MediaRecipe` CI proxy), parameterised Gate B (`MultiActDifferentialPersistenceTest`) across Procedural-Synthetic, English Floppy, and Official English CD editions, added two synthetic frozen `v1.0.0` golden-save regression fixtures (`FrozenV1GoldenSaveRegressionTest`), added the 3-profile headless-active Improvement matrix (`ImprovementMatrixQualificationTest`) and `EXTENDED_BUILDINGS` (`> 100` facilities) check, added the targeted alternate-branch and colony crisis suite (`AlternateBranchAndCrisisPlaythroughTest`), and added paired Floppy ↔ Official English CD bit-identical parity verification (`DualEditionCohortParityTest`).
- Verified the frozen `LiberationPolicy-v1.1-qual` policy on sealed `HELDOUT-v2` Official English CD (`n = 500` paired seeds, `1,000` runs): `CLASSIC 454/500 (90.8%, UCB95 0.60%)`, `ENHANCED 460/500 (92.0%, UCB95 0.60%)`, `0` engine defects, `0` unadjudicated anomalies, `0` infrastructure blocks, `0` skips, `100/100` stratified `LoadSave` seeds verified, and `10/10` (`20/20` profile pairs) bit-identical Floppy ↔ CD parity.
- Added concise per-release GitHub Release notes loaded from `docs/releases/v<version>.md` via `.github/scripts/release_notes.py` (validated pre-merge in CI and before packaging in `release.yml`), replacing repeated static upstream dependency links on future releases with a commit-pinned `THIRD-PARTY-NOTICES.txt` link and collapsed bundled Java 25 runtime metadata (PR #12).

## [1.0.0] - 2026-12-31

Initial `1.0` public release of Open Reunion:

### Added

- Complete playable *Reunion* (1994) campaign across Acts 1–5, including the opening and victory cutscenes, supporting user-supplied **English Floppy** and **Official English CD** DOS media.
- All 18 unconditional original-game bugfixes and deliberate quality-of-life departures (see [docs/departures.md](docs/departures.md)).
- Eight optional campaign Improvements (all enabled by default for new campaigns), live ProTracker MOD / AdLib OPL2 FM switching, optional Music DSP enhancement, 14 GPU scaling filters, `F12` Settings overlay (`Gameplay` with `General` and `UI` sub-tabs for intro/hero/toolbar/screen-fade transitions, `Graphics`, `Audio`, and live `en` / `en-classic` `Language` switching), Entry Menu version indicator, native UTF-8 JSON saves, external `preferences.json` (`schemaVersion: 1`) with corrupt/obsolete quarantine, Linux desktop integration, and headless JSON Lines runner (see [docs/features.md](docs/features.md)).
- Linux x86-64, Windows x86-64, and macOS ARM64 release packaging (see [docs/roadmap.md](docs/roadmap.md) for post-1.0 plans).

### Fixed

- Automatic campaign time progression now runs on focused live `60 Hz` screens (`101` ticks/hour) with clock holds, `H`, `T`, `Space`, and `Shift+Space` coordinated as single steps per frame, pauses cleanly on unfocused windows, `F12` Settings, Destination Picker, Advisor Dialogue, Space Local Patron Dialogue, and blocking overlays/modals/editors without ticking on modal/splash/Disk dismissal frames, preserves idle GL frame caching via `visualRevision`, and tightens native save `admittedContext` / `QuickSave` validation for paused Advisor and Space Local dialogues.

[Unreleased]: https://github.com/open-reunion/open-reunion/compare/v1.0.1...HEAD
[1.0.1]: https://github.com/open-reunion/open-reunion/compare/v1.0.0...v1.0.1
[1.0.0]: https://github.com/open-reunion/open-reunion/releases/tag/v1.0.0
