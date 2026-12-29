# Changelog

All notable changes to Open Reunion will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

Initial `1.0` public release baseline of Open Reunion:

### Added

- Complete playable *Reunion* (1994) campaign across Acts 1–5, including the opening and victory cutscenes, supporting user-supplied **English Floppy** and **Official English CD** DOS media.
- All 18 unconditional original-game bugfixes and deliberate quality-of-life departures (see [docs/departures.md](docs/departures.md)).
- Eight optional campaign Improvements, live ProTracker MOD / AdLib OPL2 FM switching, optional Music DSP enhancement, 14 GPU scaling filters, `F12` Settings overlay with live `en` / `en-classic` switching, native UTF-8 JSON saves, external `preferences.json` (`schemaVersion: 1`), Linux desktop integration, and headless JSON Lines runner (see [docs/features.md](docs/features.md)).
- Linux x86-64, Windows x86-64, and macOS ARM64 release packaging (see [docs/roadmap.md](docs/roadmap.md) for post-1.0 plans).

### Fixed

- Automatic campaign time progression now runs on focused live `60 Hz` screens (`101` ticks/hour) with clock/`H` holds accelerating the same single opportunity step, pauses cleanly on unfocused windows, `F12` Settings, Destination Picker, Advisor Dialogue, Space Local Patron Dialogue, and blocking overlays/editors, preserves idle GL frame caching via `visualRevision`, and tightens native save `admittedContext` / `QuickSave` validation for paused Advisor and Space Local dialogues.

[Unreleased]: https://github.com/open-reunion/open-reunion/commits/main
