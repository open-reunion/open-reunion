# Bugfixes and Departures from Original Reunion

## Unconditional original-game bugfixes

> All 18 original-game bugs below are fixed unconditionally in Open Reunion; there are no toggles to restore defective original behaviour. These bugs and their intended corrections were documented using [Reunion Remastered](https://github.com/axle-h/reunion-remastered) by Alex Haslehurst as a behavioural reference and implemented independently in Java. Four of them (marked **CD**) were also fixed in the 1995 Official CD release.

| Fix | Original DOS bug | Open Reunion behaviour |
| --- | --- | --- |
| **Jade discovery deadline** | Hidden Jade could remain undiscovered indefinitely, blocking campaign completion | From 1 April 2928, hidden Jade takes discovery priority in Amnesty without requiring an Observatory or random roll (unless another discovery succeeded that day). |
| **All-system mining (CD)** | Only colonies and droids in the currently viewed system mined ore | Every system's colonies and mining stations extract ore on their actual bodies regardless of the displayed system. |
| **Meteorite droid loss** | A meteorite could remove a droid from the currently viewed body instead of the colony hit | Decrements a droid from the actual body struck. |
| **Moon construction speed** | Buildings on a moon built using another displayed body's output | Construction always reads its own body's builder output, including moons. |
| **Moon derrick storage** | Derricks on a moon credited Detoxin to the parent planet's store | Derricks extract from and credit their actual body's store, including moons. |
| **Drifting ship arrival** | The drifting Morgrul ship encounter could mis-trigger from the displayed body rather than an arriving fleet | Requires an eligible travelling group's actual arrival at Phoenix 1 (regardless of which body is currently viewed). |
| **Disbanding fleet groups** | Disbanding a group could corrupt or duplicate other fleet lists when another list was displayed | Shifts and decrements only the affected fleet list through its own active count. |
| **Antares supernova evacuation** | Annihilation could leave operational screens pointing at destroyed targets | Evacuates affected screens to the Command Room before purging destroyed Antares holdings and forces. |
| **New-colony starter buildings on full surfaces** | Starter facilities could be lost when a new colony's surface was displayed and full | Retains admitted starter buildings unplaced without charging or re-rolling on later placement. |
| **Absent staff in Command Room** | Staff away at university could reappear during room door/window animations | Staff on a course stay hidden across Command Room redraws. |
| **Cargo loading capacity (CD)** | Loading ore onto a ship was additionally capped by the colony's storage limit | Ships load up to available ore and remaining hold space without an artificial colony-cap ceiling. |
| **Miner-station-only storage (CD)** | Bodies with only a Miner Station could lose ore capacity after unrelated conquests or force changes | A Miner-station-only body without a local force retains its 10,000 t per-ore capacity independently. |
| **Space-battle garrison losses** | Surviving garrison ships and loss reports could be attributed to the wrong body or side | Survivors return to their actual source body and losses report strictly to that body's owner. |
| **Simultaneous colony set-ups** | Completing two new-colony starter tasks in the same hour skipped the shifted-down entry | Processes every starter task that becomes due in that hour. |
| **Demolishing mines returns droids** | Demolishing a mine lost its active mining droid instead of returning it to stock | Counts remaining finished mines/stations (including unpowered ones) and returns surplus active droids to home or local force stock. |
| **Building-limit refusal before payment** | Reaching the 1,000-building cap could still charge credits or mutate state before refusing | Refuses construction before debiting credits or changing colony state (testing the active limit, or unbounded when **Extended buildings** is enabled). |
| **Spy report subjects** | Spy reports on armies, garrisons, and weapons omitted or truncated the subject faction name | Preserves the subject faction name and full report line capacity. |
| **League tip window (CD)** | The Bartender stopped selling the League tip after the first League attack launch | Keeps the League tip available after the first League attack (while the later pirate topic still takes priority when active). |

## Deliberate departures and quality-of-life corrections

### Persistence and configuration

- **Native JSON saves:** Closed-schema UTF-8 JSON saves replace binary DOS `SPIDYSAV` files; strict integrity validation flags corrupt slots in red (`ERROR`) on Disk Operations.
- **External preferences:** `preferences.json` (`schemaVersion: 1`) lives in OS-standard user directories, keeping display, audio, language, and media-folder settings outside campaign saves.
- **Expanded save names:** Manual save names accept `A–Z`, `a–z`, digits, spaces, `-`, `_`, `.`, `'`, and `()` within the 19-character limit (planet and fleet naming rules are unchanged).

### Presentation, UI, and audio polish

- **Shaded Info-Buy 3D models:** Solid flat-blue shaded rotating models in Info-Buy (the Command Room hologram retains its green wireframe).
- **Ship Info locations:** Full system, planet, and moon names displayed on separate lines.
- **Disk Operations previews and tray polish:** Selecting a save (including the rolling autosave) previews its credits and game date in the header columns; empty slots clear both fields; corrupt saves show red `ERROR`; editing shows live campaign values. **DSP**, **FM**, and **MOD** buttons hide while the disc tray is in motion.
- **Notification edge pulses:** Fleet arrivals, storage alerts, and trade-route warnings pulse a 1-native-pixel red border four times inside the game viewport with message sound (without blocking play).
- **Research selection and disc motion:** Marks the selected invention with two blinking pixels and slides project discs smoothly in and out; completed inventions rest with closed drawers and inspecting them leaves active work undisturbed.
- **Prompts, hover, and alert ordering:** **Select Destination** and **Add Trade Route** prompts blink even while paused; Advisor, Space Local, and Alien Talk choices highlight crimson across wrapped lines on hover; leaving an unpaid university offer returns to advisor selection with the quoted fee retained; satellite-loss launches play before their warning alert.
- **Automatic clock pacing and focus pause:** Live campaign screens advance strategic time automatically at Open Reunion's `60 Hz` presentation clock (`101` ticks/hour, ~`1.68` s/hour vs ~`1.44` s/hour at `70` Hz DOS) while keeping `95`/`100` hold acceleration single-stepped (`10` and `60` hours/second). Unlike original DOS, time also pauses automatically whenever the desktop window loses focus or the `F12` Settings overlay is open; non-blocking group renaming on Group Composition keeps time running.
- **Hold-to-repeat ship counts:** Holding left click (add) or right click (remove) on editable counts in Group Composition ramps adjustment speed while still enforcing stock and capacity limits:

  | Time held | Adjustments per second |
  | --- | ---: |
  | From 0.4 seconds | 6 |
  | From 1.2 seconds | 15 |
  | From 2.5 seconds | 60 |

- **Opening cutscene controls and timing:** Auto-plays on first launch only (`introSeen` in `preferences.json`); adds an Entry Menu `REPLAY INTRO` control; adds a hover/activity-aware `SKIP CREDITS` / `SKIP INTRO` overlay and `Esc` fast fadeout; decouples fades and animations to continuous elapsed time; synchronises asteroid-narration fade-in and title-reveal crash cymbal.
- **Text and spelling:** Uniform British English default (`English (Open Reunion)`), live switchable to `English (Classic)` in `F12` Settings; corrects minor typos such as **Physics** in the Developer's training menu and standardises Planet Info colonisation phrasing (**Empty planet, ready for colonisation** / **under colonisation**).

## Intentional exclusions

- No copy-protection prompts.
- No built-in cheat menu.
- No per-fix switches or "original bugs" profile.
