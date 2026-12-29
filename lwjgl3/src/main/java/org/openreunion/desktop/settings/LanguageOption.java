package org.openreunion.desktop.settings;

import java.util.List;
import java.util.Objects;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;

/** Describes one selectable bundled language pack exposed inside the {@code F12} Settings {@code Language} tab. */
public record LanguageOption(String localeCode, TextKey displayNameKey, TextKey descriptionKey) {
    /** Default bundled English language profiles selectable live from the Settings overlay. */
    public static final List<LanguageOption> DEFAULTS = List.of(
            new LanguageOption("en", TextKey.LANGUAGE_EN_NAME, TextKey.LANGUAGE_EN_DESC),
            new LanguageOption("en-classic", TextKey.LANGUAGE_EN_CLASSIC_NAME, TextKey.LANGUAGE_EN_CLASSIC_DESC));

    public LanguageOption {
        Objects.requireNonNull(localeCode, "localeCode");
        if (localeCode.isBlank()) {
            throw new IllegalArgumentException("localeCode must not be blank");
        }
        Objects.requireNonNull(displayNameKey, "displayNameKey");
        Objects.requireNonNull(descriptionKey, "descriptionKey");
    }

    /** Returns the localised display name for this language option resolved from {@code textCatalogue}. */
    public String displayName(TextCatalogue textCatalogue) {
        return Objects.requireNonNull(textCatalogue, "textCatalogue").get(displayNameKey);
    }

    /** Returns the localised summary description for this language option resolved from {@code textCatalogue}. */
    public String description(TextCatalogue textCatalogue) {
        return Objects.requireNonNull(textCatalogue, "textCatalogue").get(descriptionKey);
    }
}
