package org.openreunion.desktop.settings;

/** Receives live language selection events from {@link SettingsOverlayController}. */
@FunctionalInterface
public interface LanguageSelectionHandler {
    /** Applies and persists {@code localeCode} immediately without restarting the application. */
    void onSelect(String localeCode);
}
