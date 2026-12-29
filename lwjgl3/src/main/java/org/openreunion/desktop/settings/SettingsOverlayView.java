package org.openreunion.desktop.settings;

import org.openreunion.i18n.TextCatalogue;

/** Render boundary for presenting the translucent Settings overlay over the live game frame. */
public interface SettingsOverlayView {
    /** Draws {@code snapshot} over the active frame without clearing the backbuffer. */
    void render(SettingsOverlaySnapshot snapshot, int logicalW, int logicalH, int backBufferH);

    /** Updates the localised {@link TextCatalogue} used for subsequent overlay frames. */
    default void setTextCatalogue(TextCatalogue textCatalogue) {}

    /** Releases any owned graphics resources cleanly; safe to invoke multiple times. */
    void dispose();
}
