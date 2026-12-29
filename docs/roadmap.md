# Roadmap and Planned Enhancements

No speculative dates. When an item ships, it is deleted here and promoted into [features.md](features.md) or [departures.md](departures.md) and recorded in [CHANGELOG.md](../CHANGELOG.md).

## Release horizon

| Horizon | Summary |
| --- | --- |
| **1.0 (Current release baseline)** | Complete playable *Reunion* (1994) campaign (Acts 1–5, Opening and Victory cutscenes), all 18 unconditional fixes, all 8 optional Improvements, MOD + AdLib FM + DSP audio, 14 GPU scaling filters, `F12` Settings overlay, English Floppy and Official English CD media support, native JSON saves, Linux/Windows/macOS releases, and headless runner. |
| **Planned / Longer-Term** | Post-1.0 gameplay, audio, rendering, localisation, and architectural initiatives. |

## Planned / Longer-Term

1. **Opt-in manual space combat control:** Encounter-local switch between Automatic and turn-stepped Manual control (`MANUAL`/`AUTO`, `STEP`, ship focus, preferred target, and movement orders), preserving Automatic defaults, save schemas, desktop/headless parity, and isolated visual RNG.
2. **General MIDI wavetable soundtrack via SoundFont (`.sf2`):** Third selectable **GM** music deck button on Disk Operations (in the pre-reserved slot between **DSP** and **FM**), driving curated per-patch General MIDI playback from original AdLib tune data via user-supplied or system `.sf2` SoundFonts, integrated with the existing audio mixer and DSP pipeline, with no proprietary Roland ROMs bundled.
3. **Additional multi-pass GPU scaling shaders:** Implement the five planned multi-pass shaders reserved as disabled slots in the `F12` Experimental tab: `CRT-Royale`, `Temporal CRT Persistence`, `Separable Lanczos3`, `xBRZ / OmniScale`, and `Chained MDAPT De-Dither`.
4. **Multilingual CD editions (German, French, Italian):** Derived directly from user-supplied European CD media and automatically available when the CD edition is provided (no original texts bundled).
5. **GPU compositing pipeline:** Migrate frame composition from the current CPU blitting pipeline to GPU-side compositing while preserving exact `320x200` pixel fidelity, palette behaviour, and scaling-shader compatibility.
6. **Info-Buy 3D rendering pipeline improvements:** Upgrade the Info-Buy 3D rendering pipeline with more refined shaders while preserving visual cohesion with the UI.
7. **2.5D ground combat engine:** Modernised 2.5D ground combat engine expanding on the classic tactical ground battle layer.
8. **Game rebalancing:** Optional, clearly separated campaign balance tuning without altering the classic corrected baseline.
9. **Non-scripted campaign:** Open-ended / sandbox-style campaign mode independent of the linear 1994 story triggers.

## Non-goals

- Bundling or redistributing original *Reunion* (1994) assets, binaries, or dialogue.
- Writing legacy DOS binary save files (`SPIDYSAV`) or restoring original bugs via toggle switches.
- Adding a built-in cheat menu.
- Porting or copying code from non-open-source implementations.
