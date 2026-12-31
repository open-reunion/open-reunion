# Open Reunion

[![Latest Release](https://img.shields.io/github/v/release/open-reunion/open-reunion?label=Release&logo=github&logoColor=white&style=flat)](https://github.com/open-reunion/open-reunion/releases/latest)
[![CI](https://img.shields.io/github/actions/workflow/status/open-reunion/open-reunion/ci.yml?branch=main&label=CI&logo=githubactions&logoColor=white&style=flat)](https://github.com/open-reunion/open-reunion/actions/workflows/ci.yml)
[![Java 25+](https://img.shields.io/badge/Java-25%2B-ED8B00?logo=openjdk&logoColor=white&style=flat)](docs/development.md)
[![Platforms](https://img.shields.io/badge/Platforms-Linux%20%C2%B7%20Windows%20%C2%B7%20macOS-4c566a?style=flat)](#getting-started)
[![Licence](https://img.shields.io/badge/Licence-GPL--3.0--or--later-blue?logo=gnu&logoColor=white&style=flat)](LICENSE)

Open Reunion (`org.openreunion`) is an independent, open-source Java engine reimplementation of *Reunion* (1994). It ships with no original game files or media; playing requires your own read-only copy of the DOS release (**English Floppy** or **Official English CD**).

## Getting started

Download a release from [GitHub Releases](https://github.com/open-reunion/open-reunion/releases):

| Platform | Package | First launch |
| --- | --- | --- |
| Linux x86-64 | `.tar.xz` | Extract and run `./open-reunion`. Optionally run `./desktop-integration install` (or `remove`) to manage the application menu entry and icons. |
| Windows x86-64 | Installer / portable `.7z` | Run from the Start Menu (SmartScreen may show a one-time prompt for unsigned releases: **More info** → **Run anyway**). Portable `-no-jre` builds launch via `open-reunion.cmd`. |
| macOS ARM64 | `.dmg` | Drag **Open Reunion.app** into **Applications**. Before first launch of unsigned releases, run `xattr -cr "/Applications/Open Reunion.app"` in Terminal. |

Bundled-JRE archives require no separate Java installation; `-no-jre` editions require Java 25+ (ARM64 on macOS). On first launch, click **Select Media Directory** and select your original DOS *Reunion* folder (read-only).

## Essential controls

| Key | Action |
| --- | --- |
| `F12` | Toggle the Settings overlay (gameplay, GPU scaling filters, audio, and language, live without restart) |
| `F11` (or `F5` when **Keyboard input** is off) | Quick-save (when the **Autosave** Improvement is enabled) |
| `Esc` | Skip opening credits/intro, close `F12` Settings, or navigate back (when **Keyboard input** is enabled) |

See [Keyboard controls](docs/features.md#keyboard-controls) for the full binding table.

## Command-line options

| Flag | Purpose |
| --- | --- |
| `--media-dir <dir>` | Select original media directory at startup |
| `--config-dir <dir>` | Override preferences directory |
| `--save-dir <dir>` | Override campaign save directory |
| `--scaling <mode>` | Override display scaling filter for this session without overwriting saved preference unless changed in `F12` |
| `--ephemeral-preferences` | Do not read or write `preferences.json` |

## User directories

| OS | Config | Saves | Logs |
| --- | --- | --- | --- |
| Linux | `$XDG_CONFIG_HOME/open-reunion` (fallback `~/.config/open-reunion`) | `$XDG_STATE_HOME/open-reunion/saves` (fallback `~/.local/state/open-reunion/saves`) | `$XDG_STATE_HOME/open-reunion/logs` (fallback `~/.open-reunion/logs`) |
| Windows | `%APPDATA%\Open Reunion` | `%LOCALAPPDATA%\Open Reunion\saves` | `%LOCALAPPDATA%\Open Reunion\logs` |
| macOS | `~/Library/Application Support/Open Reunion` | `~/Library/Application Support/Open Reunion/saves` | `~/Library/Logs/Open Reunion` |

## Documentation

- [docs/departures.md](docs/departures.md) — 18 unconditional original-game bugfixes and deliberate departures from 1994 DOS
- [docs/features.md](docs/features.md) — 8 optional campaign Improvements, audio (MOD/FM + DSP), GPU scaling filters, preferences, and headless runner
- [docs/roadmap.md](docs/roadmap.md) — Post-1.0 planned enhancements and non-goals
- [docs/development.md](docs/development.md) — Building from source, modules, checks, desktop smokes, CI, and releases
- [CHANGELOG.md](CHANGELOG.md) — Release history

## Build from source

Requires stable JDK 25 (preview features and incubator APIs disabled); the Gradle wrapper is included.

```sh
./gradlew check
./gradlew :lwjgl3:run
./gradlew :headless:runCommandRunner
```

See [docs/development.md](docs/development.md) for full build, packaging, smoke, and qualification instructions, and [CONTRIBUTING.md](CONTRIBUTING.md) for contribution rules.

## Acknowledgements

Open Reunion's gameplay behaviour, including its bug fixes and optional
improvements, was documented using
[Reunion Remastered](https://github.com/axle-h/reunion-remastered) by Alex
Haslehurst as a behavioural reference. Open Reunion was implemented
independently in Java from those specifications and contains no Reunion
Remastered source code. The two projects are separate, and Reunion Remastered
does not endorse Open Reunion.

Original resource format analysis (`PIC`, `ANI`, `SMP`, `SPD`, and `TEXT`) also
consulted
[Reunion Tools v1.1](https://www.ctpax-x.org/index.php?goto=files&lang=en&show=29)
by the CTPAX-X Team as a secondary reference; Open Reunion contains no code
from Reunion Tools.

Reunion (1994) was developed by Amnesty Design and published by Grandslam Video.
Open Reunion is unofficial and unaffiliated, and contains no original game code
or media; play requires your own copy of the DOS release.

## Licence

Open Reunion is free software, licensed under the
[GNU General Public License v3.0 or later](LICENSE) (`GPL-3.0-or-later`).
Included third-party source ports remain independently available under their
respective licences: `Opl2Synthesizer.java` (Nuked OPL3 v1.8) under
`LGPL-2.1-or-later` (combined distribution conveyed under `GPL-3.0-or-later`
per LGPL-2.1 Section 3), and `FsrEasuFilter.java` (AMD FidelityFX FSR 1.0) and
`XbrLevel3Filter.java` (Hyllian xBR-lv3) under `MIT`. See
[NOTICE](NOTICE) for copyright, third-party and trademark notices,
[THIRD-PARTY-NOTICES.txt](THIRD-PARTY-NOTICES.txt) for binary distribution
dependency notices, and [CONTRIBUTING](CONTRIBUTING.md) for how contributions
are accepted.
