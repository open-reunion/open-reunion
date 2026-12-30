package org.openreunion.desktop.settings;

import java.util.Objects;
import org.openreunion.preferences.MusicFormat;

/** Typed mutation event emitted by the {@code F12} Settings {@code Audio} tab. */
public sealed interface AudioChange permits AudioChange.Toggle, AudioChange.Volume, AudioChange.MusicFormatSelected {

    /** Boolean checkbox toggle change ({@link AudioSetting#MUTE_AUDIO} or {@link AudioSetting#MUSIC_DSP}). */
    record Toggle(AudioSetting setting, boolean enabled) implements AudioChange {
        public Toggle {
            Objects.requireNonNull(setting, "setting");
            if (setting != AudioSetting.MUTE_AUDIO && setting != AudioSetting.MUSIC_DSP) {
                throw new IllegalArgumentException("Not a toggle audio setting: " + setting);
            }
        }
    }

    /** Volume level change clamped to {@code 0..100} percent. */
    record Volume(AudioSetting setting, int percent) implements AudioChange {
        public Volume {
            Objects.requireNonNull(setting, "setting");
            if (setting != AudioSetting.MUSIC_VOLUME && setting != AudioSetting.EFFECTS_VOLUME) {
                throw new IllegalArgumentException("Not a volume audio setting: " + setting);
            }
            if (percent < 0 || percent > 100) {
                throw new IllegalArgumentException("percent must be in 0..100: " + percent);
            }
        }
    }

    /** Music synthesis format selection ({@link MusicFormat#MOD} or {@link MusicFormat#FM}). */
    record MusicFormatSelected(MusicFormat format) implements AudioChange {
        public MusicFormatSelected {
            Objects.requireNonNull(format, "format");
        }
    }
}
