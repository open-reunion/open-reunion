package org.openreunion.desktop.cutscene;

import java.util.Objects;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;

/** Identifies the chapter-skip pill label shown during opening cutscene playback. */
public enum SkipPromptKind {
    SKIP_CREDITS(TextKey.INTRO_SKIP_CREDITS, 12),
    SKIP_INTRO(TextKey.INTRO_SKIP_INTRO, 10);

    private final TextKey labelKey;
    private final int defaultLabelLength;

    SkipPromptKind(TextKey labelKey, int defaultLabelLength) {
        this.labelKey = Objects.requireNonNull(labelKey, "labelKey");
        this.defaultLabelLength = defaultLabelLength;
    }

    /** Returns the character length of the default English skip-pill label for layout sizing without a catalogue. */
    public int defaultLabelLength() {
        return defaultLabelLength;
    }

    /** Returns the bitmap text rendered inside the skip pill resolved from {@code textCatalogue}. */
    public String label(TextCatalogue textCatalogue) {
        return Objects.requireNonNull(textCatalogue, "textCatalogue").get(labelKey);
    }
}
