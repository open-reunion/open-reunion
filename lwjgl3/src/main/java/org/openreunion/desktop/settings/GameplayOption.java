package org.openreunion.desktop.settings;

import java.util.Objects;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.preferences.MusicFormat;

/** Sealed snapshot row model for the {@code F12} Settings {@code Gameplay} tab. */
public sealed interface GameplayOption permits GameplayOption.Toggle, GameplayOption.Volume, GameplayOption.Format {
    GameplaySetting setting();

    /** Returns the localised label resolved from {@code textCatalogue}. */
    default String displayName(TextCatalogue textCatalogue) {
        return setting().displayName(textCatalogue);
    }

    /** Returns the localised description resolved from {@code textCatalogue}. */
    default String description(TextCatalogue textCatalogue) {
        return setting().description(textCatalogue);
    }

    /** Checkbox row representing a boolean preference. */
    record Toggle(GameplaySetting setting, boolean enabled) implements GameplayOption {
        public Toggle {
            Objects.requireNonNull(setting, "setting");
        }
    }

    /** Volume stepper/bar row in {@code 0..100} percent. */
    record Volume(GameplaySetting setting, int percent, boolean muted) implements GameplayOption {
        public Volume {
            Objects.requireNonNull(setting, "setting");
            if (percent < 0 || percent > 100) {
                throw new IllegalArgumentException("percent must be in 0..100: " + percent);
            }
        }
    }

    /** Dual-pill music format selector row ({@link MusicFormat#MOD} or {@link MusicFormat#FM}). */
    record Format(GameplaySetting setting, MusicFormat activeFormat) implements GameplayOption {
        public Format {
            Objects.requireNonNull(setting, "setting");
            Objects.requireNonNull(activeFormat, "activeFormat");
        }
    }
}
