package org.openreunion.desktop.settings;

import java.util.List;
import java.util.Objects;
import org.openreunion.desktop.scaling.ScalingCategory;
import org.openreunion.preferences.ScalingMode;

/** Immutable view snapshot consumed by {@link SettingsOverlayView}. */
public record SettingsOverlaySnapshot(
        boolean open,
        SettingsTab activeTab,
        GameplaySubTab activeGameplaySubTab,
        ScalingCategory activeSubTab,
        ScalingMode activeMode,
        String activeDisplayName,
        List<GraphicsFilterOption> visibleOptions,
        List<GameplayOption> gameplayOptions,
        int focusedGameplayRowIndex,
        List<AudioOption> audioOptions,
        int focusedAudioRowIndex,
        String activeLanguage,
        String activeLanguageDisplayName,
        List<LanguageOption> languageOptions,
        int hoveredTopTabIndex,
        int hoveredSubTabIndex,
        int hoveredRowIndex,
        boolean closeHovered) {

    public SettingsOverlaySnapshot {
        Objects.requireNonNull(activeTab, "activeTab");
        Objects.requireNonNull(activeGameplaySubTab, "activeGameplaySubTab");
        Objects.requireNonNull(activeSubTab, "activeSubTab");
        Objects.requireNonNull(activeMode, "activeMode");
        Objects.requireNonNull(activeDisplayName, "activeDisplayName");
        visibleOptions = List.copyOf(Objects.requireNonNull(visibleOptions, "visibleOptions"));
        gameplayOptions = List.copyOf(Objects.requireNonNull(gameplayOptions, "gameplayOptions"));
        audioOptions = List.copyOf(Objects.requireNonNull(audioOptions, "audioOptions"));
        Objects.requireNonNull(activeLanguage, "activeLanguage");
        Objects.requireNonNull(activeLanguageDisplayName, "activeLanguageDisplayName");
        languageOptions = List.copyOf(Objects.requireNonNull(languageOptions, "languageOptions"));
    }
}
