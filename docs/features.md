# Open Reunion Features

## Optional campaign Improvements

> Selected on the New Game setup screen and frozen into each campaign save (all eight enabled by default; toggle any off before starting for a classic corrected campaign). These eight optional gameplay features follow concepts documented in [Reunion Remastered](https://github.com/axle-h/reunion-remastered) by Alex Haslehurst and are designed and implemented independently in Open Reunion.

| Improvement | Behaviour |
| --- | --- |
| **Station expansion** | Up to four Miner Stations per non-colony body, extracting every hour with additive storage and carrying over as initial droids if colonised. |
| **Repeat placement** | Hold `Shift` while placing a building on a planet surface to stay in build mode while admissible and affordable. |
| **Trade routes** | Automated 2–5 stop ore pickup loops bound 1:1 to mobile Trade fleets. |
| **Keyboard input** | Full keyboard focus navigation, pointer emulation, room jumps, and shortcuts across screens. |
| **Extended buildings** | Removes the standard 1,000-building campaign cap (unbounded in gameplay; protected only by save-file safety budgets). |
| **Autosave** | One rolling autosave outside the 12 manual slots, captured at the start of the hour before battles/alien talks, weekly, and via quick-save at eligible boundaries (load-only in Disk Operations). |
| **Storage alerts** | Logs a one-shot message and pulses the screen edge red when local mining pauses at full ore storage; re-arms once that ore drops below capacity (state persists across saves). |
| **University courses** | Scales concurrent advisor training slots with the number of finished, powered Universities across your colonies (up to all four advisors). |

### Automated trade routes

- **Frozen per save:** Disabled routes hide creation, deletion, and inspector UI, reject route commands, and keep any pre-existing routes inactive.
- **Stops and reachability:** Accepts 2–5 distinct player-owned, non-gaseous colonies or mining outposts — **Stop 1** is the unload hub, **Stops 2–5** are ordered pickup stops. Requires a hired pilot, flight-capable hulls, usable cargo room, no jump in progress, and valid system reachability.
- **Loading, dwell, and shortcutting:** Arriving at an eligible stop starts a 5-hour docking dwell; hour 5 loads available ores in equal shares (integer water-filling) against stock and hold room. A full hold returns immediately to Stop 1, then resumes the interrupted stop if ore remained or advances to the next stop. Empty pickups are skipped.
- **Partial unload and circling alerts:** Stop 1 unloads each carried ore independently up to hub capacity. If nothing can unload while cargo remains, a one-shot warning fires (re-armed after the next positive unload) and the fleet keeps circling.
- **Inspection and live cues:** Staying on the fleet's **Control Panel** shows and plays automated landings and launches. The read-only **Trade Route Inspector** (accessible from **Ship Info** and **Fleet Control**) browses mobile Trade groups with stop roles, depot fill bars, and live status/countdowns.
- **Automatic cleanup:** Manual **Launch/Dock**, **Move**, valid **Interstellar Move**, disbandment, non-home battle defeat, or lost ownership/reachability ends the route cleanly. Active routes and inspector context persist across native saves and quick-saves.

### Keyboard controls

Always active regardless of the **Keyboard input** Improvement:

| Key | Action |
| --- | --- |
| `F12` | Toggle Settings overlay (`Gameplay` [`General` / `UI`], `Graphics`, `Audio`, and `Language` tabs) |
| `Esc` | Skip opening cutscene or close `F12` Settings overlay |
| `F11` (or `F5` when **Keyboard input** is off) | Quick-save on eligible waiting campaign screens (requires **Autosave**) |

Additional bindings when **Keyboard input** is enabled:

| Key | Action |
| --- | --- |
| `Tab` / `Shift+Tab` | Cycle focus through screen controls and toolbar |
| `Up` / `Down` / `Left` / `Right` | Move focus directionally (`Shift+Arrows` nudges the pointer) |
| `Enter` | Primary click on focused control; confirm inline text input; acknowledge notices |
| `Space` / `Shift+Space` | Secondary (right) click on focused control; clock boost / sustained boost in Command Room; acknowledge notices |
| `1`–`6` | Activate toolbar slots 1–6 |
| `7` | Toggle toolbar page (when page 2 is available) |
| `H` | Accelerate / hold the game clock (`6` ticks/hour) |
| `T` | Advance the game clock one step (Command Room) |
| `D` | Open Disk Operations |
| `Esc` | Back / cancel / return to Command Room (exit prompt from Command Room) |
| `F2` | Return to Command Room |
| `F3` | Star Map |
| `F4` | Planet Main |
| `F5` | Ship Info |
| `F6` | Space Local |
| `F7` | Research-Design |
| `F8` | Commanders |
| `F9` | Info-Buy |
| `F10` | Messages |
| `F11` | Quick-save (requires **Autosave**) |

## Gameplay clock

- Strategic time starts running automatically on live campaign screens at `60 Hz` (`101` ticks per game hour, ~`1.68` s/hour), matching the original game's progression model.
- Left-holding the top-bar clock (or holding `H` when **Keyboard input** is enabled) accelerates to `1` hour every `6` ticks (`10` hours/second); right-holding accelerates to `1` hour per tick (`60` hours/second).
- Time pauses automatically on Disk Operations, Credits, Info-Buy quantity editing, Destination Picker, New Unit, Colonisation, Advisor Dialogue, Space Local Patron Dialogue, Alien scenes and diplomacy, combat screens, blocking notices and inline editors, `F12` Settings, directory dialogs, minimised windows, and whenever the desktop window loses focus. Non-blocking fleet-group renaming on Group Composition keeps time running.

## Audio

### ProTracker MOD and AdLib OPL2 FM switching

- Built-in ProTracker MOD playback and pure-Java YM3812 (OPL2) 9-channel 2-operator FM synthesis across all 12 campaign/screen cues, loudness-matched to MOD RMS levels.
- Switched live via latched **FM** and **MOD** buttons on Disk Operations without animating the disc tray, preserving track selection and stopped state.
- Default is `mod`; persisted externally in `preferences.json` as `audio.musicFormat`.
- Opening and Victory cutscenes always play their original ProTracker MOD scores.

### Music DSP enhancement

- Independent latched **DSP** toggle on Disk Operations (default on; 100% bit-identical raw playback when turned off; ~10 ms click-free crossfade on live toggles; no tray animation).
- Sound effects always bypass DSP and remain dry (zero reverb tail when music volume is `0`).
- **MOD pipeline:** 4-point Catmull-Rom cubic resampling with loop-preamble awareness, 11.5 kHz warmth low-pass filter, and subtle stereo room ambience.
- **FM pipeline:** Native-rate anti-aliasing low-pass filter, 4-point Catmull-Rom cubic resampling, 13.0 kHz warmth low-pass filter, subtle mono-compatible early stereo spread, and stereo room ambience.
- **Peak limiter:** Soft-knee peak limiter prevents clipping when ambience sums with loud peaks.
- Persisted externally in `preferences.json` as `audio.musicDspEnabled`.

## Display, GPU scaling, and Settings overlay

- Press `F12` on any active screen (including cutscenes and inline prompts) to open the translucent Settings overlay (`Gameplay` [`General` / `UI`], `Graphics`, `Audio`, and `Language` tabs) without pausing ambient animation.
- **Gameplay** splits startup options under **`General`** (`Play Intro on Launch`, `Hero Transition`, applied on the next launch or new game) from live transition toggles under **`UI`** (`Interlaced Toolbar`, `Toolbar Page Scroll`, `Screen Fades`, applied live).
- **Language** switches live without restarting between `English (Open Reunion)` (`en`, default) and `English (Classic)` (`en-classic`).
- Pass `--scaling <mode>` (or `-Dopenreunion.scaling=<mode>`) to override the scaling filter for one session without overwriting `window.scalingMode` unless changed inside `F12`.

Shipped GPU scaling filters (14):

| Tier | ID | Description |
| --- | --- | --- |
| Regular | `nearest` | Nearest-Neighbour (Original, default) |
| Regular | `pixel-art` | Sharp-Bilinear (Pixel Art) |
| Regular | `integer` | Integer Scale (Pixel-Perfect) |
| Regular | `bilinear` | Bilinear Smooth |
| Regular | `bicubic` | Bicubic (Catmull-Rom) |
| High-End | `jinc` | Lanczos / Jinc2 (Anti-Ringing) |
| High-End | `easu` | FSR EASU (Edge-Adaptive) |
| High-End | `dedither` | De-Dither + Sharp-Bilinear |
| High-End | `crt-grille` | CRT Aperture Grille |
| High-End | `crt-shadow` | CRT Shadow Mask |
| High-End | `xbr` | xBR Level 3 (Edge-Smoothing) |
| Experimental (multi-pass FBO) | `super-xbr` | Super-xBR (2-Pass FBO) |
| Experimental (multi-pass FBO) | `crt-halation` | VGA CRT + Halation Bloom (2-Pass FBO) |
| Experimental (multi-pass FBO) | `scalefx` | ScaleFX (Multi-Pass FBO) |

Planned multi-pass shaders are listed in [docs/roadmap.md](roadmap.md).

## Desktop integration, preferences, and headless runner

- **Linux desktop integration:** Run `./desktop-integration install` from the extracted Linux archive to register the menu entry and icons (repeat after moving), or `./desktop-integration remove` to unregister. Wayland and X11 windows identify as `org.openreunion`.
- **Headless command runner (`:headless`):** Finite JSON Lines stdin/stdout runner for deterministic simulation, scripting, and automated verification without a display or GPU (see [docs/development.md](development.md)).

### `preferences.json` (`schemaVersion: 1`)

| Key | Default | Values / Notes |
| --- | --- | --- |
| `schemaVersion` | `1` | Fixed schema version integer |
| `mediaDirectory` | `null` | Path string or `null` when unset |
| `language` | `"en"` | `"en"` (`English (Open Reunion)`) or `"en-classic"` (`English (Classic)`) |
| `introSeen` | `false` | Flips to `true` after first admitted launch auto-plays the opening cutscene |
| `improvements` | All 8 IDs | Array of default New Game Improvement IDs (all enabled by default) |
| `window.width` | `1000` | Minimum `320` |
| `window.height` | `700` | Minimum `200` |
| `window.maximized` | `false` | Boolean |
| `window.scalingMode` | `"nearest"` | One of the 14 scaling filter IDs above |
| `audio.musicVolume` | `80` | Integer `0`–`100` |
| `audio.effectsVolume` | `80` | Integer `0`–`100` |
| `audio.muted` | `false` | Boolean |
| `audio.musicTrack` | `1` | `0` (stopped), `1`, or `2` |
| `audio.musicFormat` | `"mod"` | `"mod"` or `"fm"` |
| `audio.musicDspEnabled` | `true` | Boolean |
| `gameplay.playIntroOnLaunch` | `false` | Boolean (auto-plays once on first launch via `introSeen`) |
| `gameplay.classicHeroTransition` | `false` | Boolean (auto-plays once on fresh profile via `classicHeroTransitionSeen`) |
| `gameplay.classicHeroTransitionSeen` | `false` | Boolean |
| `gameplay.classicToolbarInterlace` | `true` | Boolean (live two-pass interlaced toolbar reveal) |
| `gameplay.classicToolbarPageScroll` | `true` | Boolean (live 21-step vertical toolbar page scroll) |
| `gameplay.classicScreenFades` | `true` | Boolean (live brief dark fade between screens and sub-panels) |

`preferences.json` uses a strict closed `schemaVersion: 1` schema. Before formal `1.0.0` release, schema fields may evolve in place without transitional fallback readers (retiring obsolete keys rather than preserving pre-1.0.0 aliases). If a regular `preferences.json` file fails content or schema validation (for example malformed JSON, retired keys such as `keyBindings` or `classicScreenTransitions`, unsupported `schemaVersion`, or an oversized file), startup (desktop and non-ephemeral headless) backs it up verbatim to `preferences.json.invalid-<UTC>` in the same directory (keeping at most the 3 most recent backups) and immediately writes fresh v1 defaults atomically so subsequent changes persist. Symlinks, non-regular files, read/I/O failures, and failed quarantine are left untouched with preference saving disabled for that session.
