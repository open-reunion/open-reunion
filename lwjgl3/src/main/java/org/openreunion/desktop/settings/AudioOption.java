package org.openreunion.desktop.settings;

import java.util.Objects;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.preferences.MusicFormat;

/** Sealed snapshot row model for the {@code F12} Settings {@code Audio} tab. */
public sealed interface AudioOption permits AudioOption.Toggle, AudioOption.Volume, AudioOption.Format {
    AudioSetting setting();

    /** Returns the localised label resolved from {@code textCatalogue}. */
    default String displayName(TextCatalogue textCatalogue) {
        return setting().displayName(textCatalogue);
    }

    /** Returns the localised description resolved from {@code textCatalogue}. */
    default String description(TextCatalogue textCatalogue) {
        return setting().description(textCatalogue);
    }

    /** Checkbox row representing a boolean audio preference. */
    record Toggle(AudioSetting setting, boolean enabled) implements AudioOption {
        public Toggle {
            Objects.requireNonNull(setting, "setting");
            if (setting != AudioSetting.MUTE_AUDIO && setting != AudioSetting.MUSIC_DSP) {
                throw new IllegalArgumentException("Not a toggle audio setting: " + setting);
            }
        }
    }

    /** Volume stepper/bar row in {@code 0..100} percent. */
    record Volume(AudioSetting setting, int percent, boolean muted) implements AudioOption {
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

    /** Dual-pill music format selector row ({@link MusicFormat#MOD} or {@link MusicFormat#FM}). */
    record Format(AudioSetting setting, MusicFormat activeFormat) implements AudioOption {
        public Format {
            Objects.requireNonNull(setting, "setting");
            if (setting != AudioSetting.MUSIC_FORMAT) {
                throw new IllegalArgumentException("Not a format audio setting: " + setting);
            }
            Objects.requireNonNull(activeFormat, "activeFormat");
        }
    }
}
