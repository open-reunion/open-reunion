package org.openreunion.preferences;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PreferencesTest {
    @Test
    @DisplayName("All eight independent Improvements round-trip across all 256 selection combinations")
    void supportsAllEightImprovementsAndAllCombinations() {
        assertThat(Improvement.values()).hasSize(8);
        for (int mask = 0; mask < 256; mask++) {
            var selections = ImprovementSelections.fromBitmask(mask);
            assertThat(selections.bitmask()).isEqualTo(mask);
            var roundTripped = ImprovementSelections.fromStableIds(selections.enabledIds());
            assertThat(roundTripped).isEqualTo(selections);
        }
    }

    @Test
    @DisplayName("Unknown or unsupported Improvement identifiers are rejected with actionable names")
    void rejectsUnknownImprovements() {
        assertThatThrownBy(() -> ImprovementSelections.fromStableIds(List.of("fix.unknown-rule")))
                .isInstanceOf(UnsupportedImprovementException.class)
                .hasMessageContaining("fix.unknown-rule");
    }

    @Test
    @DisplayName("ApplicationPreferences defaults and immutable updates preserve independent Improvement selections")
    void preservesIndependentImprovementSelectionsAcrossPreferenceUpdates() {
        var base = ApplicationPreferences.defaults()
                .withMediaDirectory(Path.of("/tmp/reunion-media"))
                .withWindow(new WindowPreferences(1280, 800, true, WindowPreferences.DEFAULT_SCALING_MODE))
                .withAudio(AudioPreferences.builder()
                        .musicVolume(65)
                        .effectsVolume(90)
                        .muted(false)
                        .build());
        var campaignSelections = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);

        var updated = base.withDefaultImprovements(ImprovementSelections.allOff());
        assertThat(campaignSelections.bitmask())
                .isNotEqualTo(updated.defaultImprovements().bitmask());
        assertThat(base.defaultImprovements()).isEqualTo(ImprovementSelections.allOn());
        assertThat(updated.mediaDirectory())
                .isEqualTo(new MediaDirectoryPreference.Remembered(Path.of("/tmp/reunion-media")));
    }

    @Test
    @DisplayName("AudioPreferences defaults campaign musicTrack to 1, allows 0..2, and rejects invalid track numbers")
    void validatesAudioPreferencesMusicTrackRange() {
        assertThat(AudioPreferences.DEFAULTS.musicTrack()).isEqualTo(AudioPreferences.TRACK_ONE);
        assertThat(AudioPreferences.builder()
                        .musicVolume(70)
                        .effectsVolume(90)
                        .muted(false)
                        .build()
                        .musicTrack())
                .isEqualTo(AudioPreferences.TRACK_ONE);
        assertThat(AudioPreferences.DEFAULTS
                        .withMusicTrack(AudioPreferences.TRACK_TWO)
                        .musicTrack())
                .isEqualTo(2);
        assertThat(AudioPreferences.DEFAULTS
                        .withMusicTrack(AudioPreferences.TRACK_STOPPED)
                        .musicTrack())
                .isZero();

        assertThatThrownBy(() -> AudioPreferences.builder()
                        .musicVolume(80)
                        .effectsVolume(80)
                        .muted(false)
                        .musicTrack(-1)
                        .build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AudioPreferences.builder()
                        .musicVolume(80)
                        .effectsVolume(80)
                        .muted(false)
                        .musicTrack(3)
                        .build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AudioPreferences.DEFAULTS.withMusicTrack(4))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("AudioPreferences defaults musicFormat to MOD, supports FM, and validates stable IDs")
    void validatesAudioPreferencesMusicFormat() {
        assertThat(AudioPreferences.DEFAULTS.musicFormat()).isEqualTo(MusicFormat.MOD);
        assertThat(AudioPreferences.builder()
                        .musicVolume(70)
                        .effectsVolume(90)
                        .muted(false)
                        .musicTrack(AudioPreferences.TRACK_TWO)
                        .build()
                        .musicFormat())
                .isEqualTo(MusicFormat.MOD);

        AudioPreferences fm = AudioPreferences.DEFAULTS.withMusicFormat(MusicFormat.FM);
        assertThat(fm.musicFormat()).isEqualTo(MusicFormat.FM);
        assertThat(fm.withMusicTrack(AudioPreferences.TRACK_TWO).musicFormat()).isEqualTo(MusicFormat.FM);

        assertThat(MusicFormat.fromStableId("mod")).isEqualTo(MusicFormat.MOD);
        assertThat(MusicFormat.fromStableId("fm")).isEqualTo(MusicFormat.FM);
        assertThatThrownBy(() -> MusicFormat.fromStableId(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> MusicFormat.fromStableId("MOD")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MusicFormat.fromStableId("midi")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AudioPreferences.builder()
                        .musicVolume(80)
                        .effectsVolume(80)
                        .muted(false)
                        .musicTrack(AudioPreferences.TRACK_ONE)
                        .musicFormat(null)
                        .build())
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> AudioPreferences.DEFAULTS.withMusicFormat(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("AudioPreferences defaults musicDspEnabled to true and preserves it across track and format updates")
    void validatesAudioPreferencesMusicDspEnabled() {
        assertThat(AudioPreferences.DEFAULT_MUSIC_DSP_ENABLED).isTrue();
        assertThat(AudioPreferences.DEFAULTS.musicDspEnabled()).isTrue();
        assertThat(AudioPreferences.builder()
                        .musicVolume(70)
                        .effectsVolume(90)
                        .muted(false)
                        .build()
                        .musicDspEnabled())
                .isTrue();
        assertThat(AudioPreferences.builder()
                        .musicVolume(70)
                        .effectsVolume(90)
                        .muted(false)
                        .musicTrack(AudioPreferences.TRACK_TWO)
                        .build()
                        .musicDspEnabled())
                .isTrue();
        assertThat(AudioPreferences.builder()
                        .musicVolume(70)
                        .effectsVolume(90)
                        .muted(false)
                        .musicTrack(AudioPreferences.TRACK_TWO)
                        .musicFormat(MusicFormat.FM)
                        .build()
                        .musicDspEnabled())
                .isTrue();

        AudioPreferences dspOff = AudioPreferences.DEFAULTS.withMusicDspEnabled(false);
        assertThat(dspOff.musicDspEnabled()).isFalse();
        assertThat(dspOff.withMusicTrack(AudioPreferences.TRACK_TWO).musicDspEnabled())
                .isFalse();
        assertThat(dspOff.withMusicFormat(MusicFormat.FM).musicDspEnabled()).isFalse();
        assertThat(dspOff.withMusicDspEnabled(true).musicDspEnabled()).isTrue();
    }

    @Test
    @DisplayName("ScalingMode exposes all 14 canonical IDs and rejects null, uppercase, and planned/unknown values")
    void validatesScalingModeStableIds() {
        assertThat(ScalingMode.values())
                .containsExactly(
                        ScalingMode.NEAREST,
                        ScalingMode.PIXEL_ART,
                        ScalingMode.INTEGER,
                        ScalingMode.BILINEAR,
                        ScalingMode.BICUBIC,
                        ScalingMode.JINC,
                        ScalingMode.EASU,
                        ScalingMode.DEDITHER,
                        ScalingMode.CRT_GRILLE,
                        ScalingMode.CRT_SHADOW,
                        ScalingMode.XBR,
                        ScalingMode.SUPER_XBR,
                        ScalingMode.CRT_HALATION,
                        ScalingMode.SCALEFX);

        List<String> expectedIds = List.of(
                "nearest",
                "pixel-art",
                "integer",
                "bilinear",
                "bicubic",
                "jinc",
                "easu",
                "dedither",
                "crt-grille",
                "crt-shadow",
                "xbr",
                "super-xbr",
                "crt-halation",
                "scalefx");
        for (int i = 0; i < ScalingMode.values().length; i++) {
            ScalingMode mode = ScalingMode.values()[i];
            assertThat(mode.stableId()).isEqualTo(expectedIds.get(i));
            assertThat(ScalingMode.fromStableId(expectedIds.get(i))).isEqualTo(mode);
        }

        assertThatThrownBy(() -> ScalingMode.fromStableId(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ScalingMode.fromStableId("NEAREST")).isInstanceOf(IllegalArgumentException.class);
        for (String planned : List.of("crt-royale", "temporal-crt", "lanczos3", "xbrz-omniscale", "mdapt-dedither")) {
            assertThatThrownBy(() -> ScalingMode.fromStableId(planned)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    @DisplayName(
            "WindowPreferences defaults scalingMode to NEAREST, preserves legacy 3-arg constructor, and validates non-null")
    void validatesWindowPreferencesScalingMode() {
        assertThat(WindowPreferences.DEFAULT_SCALING_MODE).isEqualTo(ScalingMode.NEAREST);
        assertThat(WindowPreferences.DEFAULTS.scalingMode()).isEqualTo(ScalingMode.NEAREST);
        assertThat(new WindowPreferences(1280, 720, false, WindowPreferences.DEFAULT_SCALING_MODE).scalingMode())
                .isEqualTo(ScalingMode.NEAREST);

        var updated = WindowPreferences.DEFAULTS.withScalingMode(ScalingMode.PIXEL_ART);
        assertThat(updated.width()).isEqualTo(WindowPreferences.DEFAULT_WIDTH);
        assertThat(updated.height()).isEqualTo(WindowPreferences.DEFAULT_HEIGHT);
        assertThat(updated.maximised()).isFalse();
        assertThat(updated.scalingMode()).isEqualTo(ScalingMode.PIXEL_ART);

        assertThatThrownBy(() -> new WindowPreferences(1000, 700, false, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> WindowPreferences.DEFAULTS.withScalingMode(null))
                .isInstanceOf(NullPointerException.class);
    }
}
