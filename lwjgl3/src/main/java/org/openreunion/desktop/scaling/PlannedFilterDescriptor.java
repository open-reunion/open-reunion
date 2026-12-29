package org.openreunion.desktop.scaling;

import java.util.Objects;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;

/**
 * Metadata for a planned, not-yet-implemented scaling filter displayed as a disabled row in the Settings overlay.
 *
 * <p>Catalogue entries supply {@link TextKey} pairs resolved at render time via {@link TextCatalogue}; legacy callers
 * may pass literal fallback strings.
 */
public final class PlannedFilterDescriptor {
    private final String id;
    private final ScalingCategory category;
    private final TextKey displayNameKey;
    private final TextKey descriptionKey;
    private final String displayName;
    private final String description;

    /** Creates a localised planned filter descriptor backed by {@link TextKey} entries. */
    public PlannedFilterDescriptor(
            String id, ScalingCategory category, TextKey displayNameKey, TextKey descriptionKey) {
        this.id = validateNonBlank(id, "id");
        this.category = Objects.requireNonNull(category, "category");
        this.displayNameKey = Objects.requireNonNull(displayNameKey, "displayNameKey");
        this.descriptionKey = Objects.requireNonNull(descriptionKey, "descriptionKey");
        this.displayName = displayNameKey.id();
        this.description = descriptionKey.id();
    }

    /** Creates a planned filter descriptor with literal display name and description strings. */
    public PlannedFilterDescriptor(String id, ScalingCategory category, String displayName, String description) {
        this.id = validateNonBlank(id, "id");
        this.category = Objects.requireNonNull(category, "category");
        this.displayNameKey = null;
        this.descriptionKey = null;
        this.displayName = validateNonBlank(displayName, "displayName");
        this.description = validateNonBlank(description, "description");
    }

    public String id() {
        return id;
    }

    public ScalingCategory category() {
        return category;
    }

    /** Returns the display name resolved via {@code textCatalogue}, or the literal fallback if non-keyed. */
    public String displayName(TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        if (displayNameKey != null) {
            return textCatalogue.get(displayNameKey);
        }
        return displayName;
    }

    /** Returns the description resolved via {@code textCatalogue}, or the literal fallback if non-keyed. */
    public String description(TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        if (descriptionKey != null) {
            return textCatalogue.get(descriptionKey);
        }
        return description;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof PlannedFilterDescriptor other)) {
            return false;
        }
        return id.equals(other.id)
                && category == other.category
                && Objects.equals(displayNameKey, other.displayNameKey)
                && Objects.equals(descriptionKey, other.descriptionKey)
                && displayName.equals(other.displayName)
                && description.equals(other.description);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, category, displayNameKey, descriptionKey, displayName, description);
    }

    @Override
    public String toString() {
        return "PlannedFilterDescriptor[id="
                + id
                + ", category="
                + category
                + ", displayName="
                + displayName
                + ", description="
                + description
                + ']';
    }

    private static String validateNonBlank(String value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
