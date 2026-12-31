# Changelog

All notable changes to Open Reunion will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [1.0.0] - 2026-12-31

Initial `1.0` public release of Open Reunion, verified across English Floppy and Official English CD media with the automated test suite (`2,394` executed tests), full desktop visual smoke verification (`26` suites / `36` tests via `:lwjgl3:verifyDesktopSmokes`), and a 500-seed paired `CLASSIC`/`ENHANCED` headless qualification cohort (`1,000` runs, `10.5M` simulated game hours, `32.2M` commands, zero engine defects):

### Added

- Complete playable *Reunion* (1994) campaign across Acts 1–5, including the opening and victory cutscenes, supporting user-supplied **English Floppy** and **Official English CD** DOS media.
- All 18 unconditional original-game bugfixes and deliberate quality-of-life departures (see [docs/departures.md](docs/departures.md)).
- Eight optional campaign Improvements (all enabled by default for new campaigns), live ProTracker MOD / AdLib OPL2 FM switching, optional Music DSP enhancement, 14 GPU scaling filters, `F12` Settings overlay (`Gameplay` with `General` and `UI` sub-tabs for intro/hero/toolbar/screen-fade transitions, `Graphics`, `Audio`, and live `en` / `en-classic` `Language` switching), Entry Menu version indicator, native UTF-8 JSON saves, external `preferences.json` (`schemaVersion: 1`) with corrupt/obsolete quarantine, Linux desktop integration, and headless JSON Lines runner (see [docs/features.md](docs/features.md)).
- Linux x86-64, Windows x86-64, and macOS ARM64 release packaging (see [docs/roadmap.md](docs/roadmap.md) for post-1.0 plans).

### Fixed

- Automatic campaign time progression now runs on focused live `60 Hz` screens (`101` ticks/hour) with clock holds, `H`, `T`, `Space`, and `Shift+Space` coordinated as single steps per frame, pauses cleanly on unfocused windows, `F12` Settings, Destination Picker, Advisor Dialogue, Space Local Patron Dialogue, and blocking overlays/modals/editors without ticking on modal/splash/Disk dismissal frames, preserves idle GL frame caching via `visualRevision`, and tightens native save `admittedContext` / `QuickSave` validation for paused Advisor and Space Local dialogues.

[Unreleased]: https://github.com/open-reunion/open-reunion/compare/v1.0.0...HEAD
[1.0.0]: https://github.com/open-reunion/open-reunion/releases/tag/v1.0.0
