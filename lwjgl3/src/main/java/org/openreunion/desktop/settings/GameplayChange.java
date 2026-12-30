package org.openreunion.desktop.settings;

import java.util.Objects;
import org.openreunion.preferences.MusicFormat;

/** Typed mutation event emitted by the {@code F12} Settings {@code Gameplay} tab. */
public sealed interface GameplayChange
        permits GameplayChange.Toggle, GameplayChange.Volume, GameplayChange.MusicFormatSelected {

    /** Boolean checkbox toggle change. */
    record Toggle(GameplaySetting setting, boolean enabled) implements GameplayChange {
        public Toggle {
            Objects.requireNonNull(setting, "setting");
        }
    }

    /** Volume level change clamped to {@code 0..100} percent. */
    record Volume(GameplaySetting setting, int percent) implements GameplayChange {
        public Volume {
            Objects.requireNonNull(setting, "setting");
            if (percent < 0 || percent > 100) {
                throw new IllegalArgumentException("percent must be in 0..100: " + percent);
            }
        }
    }

    /** Music synthesis format selection ({@link MusicFormat#MOD} or {@link MusicFormat#FM}). */
    record MusicFormatSelected(MusicFormat format) implements GameplayChange {
        public MusicFormatSelected {
            Objects.requireNonNull(format, "format");
        }
    }
}
