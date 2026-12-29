package org.openreunion.preferences;

import java.util.Objects;
import java.util.Optional;
import org.openreunion.i18n.TextKey;

/**
 * The eight independently selectable gameplay Improvements configured before starting a campaign.
 *
 * <p>All corrected baseline behaviours apply unconditionally and are not represented as switches.
 */
public enum Improvement {
    STATION_EXPANSION(
            "improvement.station-expansion",
            TextKey.IMPROVEMENT_STATION_EXPANSION_NAME,
            TextKey.IMPROVEMENT_STATION_EXPANSION_DESC),
    REPEAT_PLACEMENT(
            "improvement.repeat-placement",
            TextKey.IMPROVEMENT_REPEAT_PLACEMENT_NAME,
            TextKey.IMPROVEMENT_REPEAT_PLACEMENT_DESC),
    TRADE_ROUTES(
            "improvement.trade-routes", TextKey.IMPROVEMENT_TRADE_ROUTES_NAME, TextKey.IMPROVEMENT_TRADE_ROUTES_DESC),
    KEYBOARD_INPUT(
            "improvement.keyboard-input",
            TextKey.IMPROVEMENT_KEYBOARD_INPUT_NAME,
            TextKey.IMPROVEMENT_KEYBOARD_INPUT_DESC),
    EXTENDED_BUILDINGS(
            "improvement.extended-buildings",
            TextKey.IMPROVEMENT_EXTENDED_BUILDINGS_NAME,
            TextKey.IMPROVEMENT_EXTENDED_BUILDINGS_DESC),
    AUTOSAVE("improvement.autosave", TextKey.IMPROVEMENT_AUTOSAVE_NAME, TextKey.IMPROVEMENT_AUTOSAVE_DESC),
    STORAGE_ALERTS(
            "improvement.storage-alerts",
            TextKey.IMPROVEMENT_STORAGE_ALERTS_NAME,
            TextKey.IMPROVEMENT_STORAGE_ALERTS_DESC),
    UNIVERSITY_COURSES(
            "improvement.university-courses",
            TextKey.IMPROVEMENT_UNIVERSITY_COURSES_NAME,
            TextKey.IMPROVEMENT_UNIVERSITY_COURSES_DESC);

    private final String stableId;
    private final TextKey displayNameKey;
    private final TextKey descriptionKey;

    Improvement(String stableId, TextKey displayNameKey, TextKey descriptionKey) {
        this.stableId = stableId;
        this.displayNameKey = Objects.requireNonNull(displayNameKey, "displayNameKey");
        this.descriptionKey = Objects.requireNonNull(descriptionKey, "descriptionKey");
    }

    /** Returns the stable persisted identifier for this Improvement. */
    public String stableId() {
        return stableId;
    }

    /** Returns the localisation key for this Improvement's setup label. */
    public TextKey displayNameKey() {
        return displayNameKey;
    }

    /** Returns the localisation key for this Improvement's summary description. */
    public TextKey descriptionKey() {
        return descriptionKey;
    }

    /** Resolves a stable identifier to its {@link Improvement}, or empty when unrecognised. */
    public static Optional<Improvement> fromId(String stableId) {
        Objects.requireNonNull(stableId, "stableId");
        for (var value : values()) {
            if (value.stableId.equals(stableId)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
