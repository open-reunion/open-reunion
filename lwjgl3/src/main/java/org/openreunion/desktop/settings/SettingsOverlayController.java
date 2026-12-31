package org.openreunion.desktop.settings;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.openreunion.desktop.scaling.PlannedFilterDescriptor;
import org.openreunion.desktop.scaling.ScalingCategory;
import org.openreunion.desktop.scaling.ScalingFilterCatalogue;
import org.openreunion.desktop.scaling.ScalingFilterDescriptor;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.preferences.MusicFormat;
import org.openreunion.preferences.ScalingMode;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.input.PressGate;

/**
 * Pure-Java state and input controller for the translucent {@code F12} desktop Settings overlay.
 *
 * <p>Keeps sub-tab browsing independent of the live filter selection while enabling real-time switching via both
 * pointer selection and keyboard navigation ({@code Up/Down}, {@code Left/Right}, {@code Enter/Space}, {@code Tab},
 * {@code Esc}).
 */
public final class SettingsOverlayController {
    public static final int VOLUME_STEP = 5;

    private final ScalingFilterCatalogue catalogue;
    private final ScalingSelectionHandler selectionHandler;
    private final List<LanguageOption> languageOptions;
    private final LanguageSelectionHandler languageSelectionHandler;
    private final GameplayChangeHandler gameplayChangeHandler;
    private final AudioChangeHandler audioChangeHandler;
    private TextCatalogue textCatalogue;
    private final PressGate pressGate = new PressGate();

    private boolean open;
    private SettingsTab activeTab = SettingsTab.GAMEPLAY;
    private GameplaySubTab activeGameplaySubTab = GameplaySubTab.GENERAL;
    private ScalingCategory activeSubTab = ScalingCategory.REGULAR;
    private ScalingMode activeMode;
    private GameplaySettingsState gameplayState;
    private int focusedGameplayRowIndex;
    private AudioSettingsState audioState;
    private int focusedAudioRowIndex;
    private String activeLanguage;
    private int hoveredTopTabIndex = -1;
    private int hoveredSubTabIndex = -1;
    private int hoveredRowIndex = -1;
    private boolean closeHovered;

    /** Creates a builder configured with required graphics filter dependencies and default tab options. */
    public static Builder builder(
            ScalingFilterCatalogue catalogue, ScalingMode initialMode, ScalingSelectionHandler selectionHandler) {
        return new Builder(catalogue, initialMode, selectionHandler);
    }

    /**
     * Creates an overlay controller exposing all four top-level tabs with live selection callbacks for Graphics and
     * Language and default Gameplay/Audio state.
     */
    public SettingsOverlayController(
            ScalingFilterCatalogue catalogue,
            ScalingMode initialMode,
            ScalingSelectionHandler selectionHandler,
            List<LanguageOption> languageOptions,
            String initialLanguage,
            LanguageSelectionHandler languageSelectionHandler,
            TextCatalogue textCatalogue) {
        this(
                catalogue,
                initialMode,
                selectionHandler,
                languageOptions,
                initialLanguage,
                languageSelectionHandler,
                GameplaySettingsState.DEFAULTS,
                _ -> {},
                AudioSettingsState.DEFAULTS,
                _ -> {},
                textCatalogue);
    }

    private SettingsOverlayController(
            ScalingFilterCatalogue catalogue,
            ScalingMode initialMode,
            ScalingSelectionHandler selectionHandler,
            List<LanguageOption> languageOptions,
            String initialLanguage,
            LanguageSelectionHandler languageSelectionHandler,
            GameplaySettingsState initialGameplayState,
            GameplayChangeHandler gameplayChangeHandler,
            AudioSettingsState initialAudioState,
            AudioChangeHandler audioChangeHandler,
            TextCatalogue textCatalogue) {
        this.catalogue = Objects.requireNonNull(catalogue, "catalogue");
        this.activeMode = Objects.requireNonNull(initialMode, "initialMode");
        this.selectionHandler = Objects.requireNonNull(selectionHandler, "selectionHandler");
        this.languageOptions = List.copyOf(Objects.requireNonNull(languageOptions, "languageOptions"));
        if (this.languageOptions.isEmpty()) {
            throw new IllegalArgumentException("languageOptions must not be empty");
        }
        this.languageSelectionHandler = Objects.requireNonNull(languageSelectionHandler, "languageSelectionHandler");
        this.gameplayState = Objects.requireNonNull(initialGameplayState, "initialGameplayState");
        this.gameplayChangeHandler = Objects.requireNonNull(gameplayChangeHandler, "gameplayChangeHandler");
        this.audioState = Objects.requireNonNull(initialAudioState, "initialAudioState");
        this.audioChangeHandler = Objects.requireNonNull(audioChangeHandler, "audioChangeHandler");
        this.textCatalogue = Objects.requireNonNull(textCatalogue, "textCatalogue");
        this.activeLanguage = resolveLanguageCode(initialLanguage);
        this.activeSubTab = catalogue.descriptorFor(initialMode).category();
    }

    /** Validated builder for {@link SettingsOverlayController}. */
    public static final class Builder {
        private final ScalingFilterCatalogue catalogue;
        private final ScalingMode initialMode;
        private final ScalingSelectionHandler selectionHandler;
        private List<LanguageOption> languageOptions = LanguageOption.DEFAULTS;
        private String initialLanguage = "en";
        private LanguageSelectionHandler languageSelectionHandler = _ -> {};
        private GameplaySettingsState initialGameplayState = GameplaySettingsState.DEFAULTS;
        private GameplayChangeHandler gameplayChangeHandler = _ -> {};
        private AudioSettingsState initialAudioState = AudioSettingsState.DEFAULTS;
        private AudioChangeHandler audioChangeHandler = _ -> {};
        private TextCatalogue textCatalogue = TextCatalogue.keyEcho();

        private Builder(
                ScalingFilterCatalogue catalogue, ScalingMode initialMode, ScalingSelectionHandler selectionHandler) {
            this.catalogue = Objects.requireNonNull(catalogue, "catalogue");
            this.initialMode = Objects.requireNonNull(initialMode, "initialMode");
            this.selectionHandler = Objects.requireNonNull(selectionHandler, "selectionHandler");
        }

        public Builder languageOptions(List<LanguageOption> value) {
            this.languageOptions = Objects.requireNonNull(value, "languageOptions");
            return this;
        }

        public Builder initialLanguage(String value) {
            this.initialLanguage = Objects.requireNonNull(value, "initialLanguage");
            return this;
        }

        public Builder languageSelectionHandler(LanguageSelectionHandler value) {
            this.languageSelectionHandler = Objects.requireNonNull(value, "languageSelectionHandler");
            return this;
        }

        public Builder initialGameplayState(GameplaySettingsState value) {
            this.initialGameplayState = Objects.requireNonNull(value, "initialGameplayState");
            return this;
        }

        public Builder gameplayChangeHandler(GameplayChangeHandler value) {
            this.gameplayChangeHandler = Objects.requireNonNull(value, "gameplayChangeHandler");
            return this;
        }

        public Builder initialAudioState(AudioSettingsState value) {
            this.initialAudioState = Objects.requireNonNull(value, "initialAudioState");
            return this;
        }

        public Builder audioChangeHandler(AudioChangeHandler value) {
            this.audioChangeHandler = Objects.requireNonNull(value, "audioChangeHandler");
            return this;
        }

        public Builder textCatalogue(TextCatalogue value) {
            this.textCatalogue = Objects.requireNonNull(value, "textCatalogue");
            return this;
        }

        /** Validates options and constructs the {@link SettingsOverlayController}. */
        public SettingsOverlayController build() {
            return new SettingsOverlayController(
                    catalogue,
                    initialMode,
                    selectionHandler,
                    languageOptions,
                    initialLanguage,
                    languageSelectionHandler,
                    initialGameplayState,
                    gameplayChangeHandler,
                    initialAudioState,
                    audioChangeHandler,
                    textCatalogue);
        }
    }

    public boolean isOpen() {
        return open;
    }

    public ScalingMode activeMode() {
        return activeMode;
    }

    /** Updates the localised {@link TextCatalogue} used for display names in subsequent snapshots. */
    public void setTextCatalogue(TextCatalogue textCatalogue) {
        this.textCatalogue = Objects.requireNonNull(textCatalogue, "textCatalogue");
    }

    /** Synchronises the controller's active language code without firing {@link LanguageSelectionHandler}. */
    public void syncActiveLanguage(String localeCode) {
        this.activeLanguage = resolveLanguageCode(localeCode);
    }

    /** Synchronises the controller's active filter state without firing {@link ScalingSelectionHandler}. */
    public void syncActiveMode(ScalingMode mode) {
        this.activeMode = Objects.requireNonNull(mode, "mode");
        if (!open) {
            this.activeSubTab = catalogue.descriptorFor(mode).category();
        }
    }

    /** Synchronises the Gameplay settings state without firing {@link GameplayChangeHandler}. */
    public void syncGameplaySettings(GameplaySettingsState state) {
        this.gameplayState = Objects.requireNonNull(state, "state");
    }

    /** Synchronises the Audio settings state without firing {@link AudioChangeHandler}. */
    public void syncAudioSettings(AudioSettingsState state) {
        this.audioState = Objects.requireNonNull(state, "state");
    }

    /** Toggles open/closed state, opening on {@link SettingsTab#GAMEPLAY} while syncing the Graphics sub-tab. */
    public void toggleOpen() {
        if (open) {
            close();
        } else {
            open();
        }
    }

    /** Opens the Settings overlay on the leftmost Gameplay tab while syncing the active filter's Graphics sub-tab. */
    public void open() {
        open = true;
        activeTab = SettingsTab.GAMEPLAY;
        activeGameplaySubTab = GameplaySubTab.GENERAL;
        activeSubTab = catalogue.descriptorFor(activeMode).category();
        focusedGameplayRowIndex = 0;
        focusedAudioRowIndex = 0;
        pressGate.disarm();
        clearHover();
    }

    /** Closes the Settings overlay and clears transient hover/press states. */
    public void close() {
        open = false;
        pressGate.disarm();
        clearHover();
    }

    /** Returns an immutable snapshot of the current overlay state. */
    public SettingsOverlaySnapshot snapshot() {
        List<GraphicsFilterOption> visible = optionsForSubTab(activeSubTab);
        String activeName = catalogue.descriptorFor(activeMode).displayName(textCatalogue);
        String activeLangName = findLanguageOption(activeLanguage).displayName(textCatalogue);
        List<GameplaySetting> visibleGameplaySettings = GameplaySetting.forSubTab(activeGameplaySubTab);
        var gameplayOptions = new ArrayList<GameplayOption>(visibleGameplaySettings.size());
        for (GameplaySetting setting : visibleGameplaySettings) {
            gameplayOptions.add(new GameplayOption(setting, gameplaySettingEnabled(setting)));
        }
        List<AudioOption> audioOptions = List.of(
                new AudioOption.Toggle(AudioSetting.MUTE_AUDIO, audioState.muted()),
                new AudioOption.Volume(AudioSetting.MUSIC_VOLUME, audioState.musicVolume(), audioState.muted()),
                new AudioOption.Volume(AudioSetting.EFFECTS_VOLUME, audioState.effectsVolume(), audioState.muted()),
                new AudioOption.Format(AudioSetting.MUSIC_FORMAT, audioState.musicFormat()),
                new AudioOption.Toggle(AudioSetting.MUSIC_DSP, audioState.musicDspEnabled()));
        return new SettingsOverlaySnapshot(
                open,
                activeTab,
                activeGameplaySubTab,
                activeSubTab,
                activeMode,
                activeName,
                visible,
                gameplayOptions,
                focusedGameplayRowIndex,
                audioOptions,
                focusedAudioRowIndex,
                activeLanguage,
                activeLangName,
                languageOptions,
                hoveredTopTabIndex,
                hoveredSubTabIndex,
                hoveredRowIndex,
                closeHovered);
    }

    /**
     * Handles one key-down gesture. Returns {@code true} when consumed by the overlay (always when open, and on
     * {@link SettingsOverlayKey#TOGGLE_OVERLAY} when closed).
     */
    public boolean handleKeyDown(SettingsOverlayKey key) {
        Objects.requireNonNull(key, "key");
        if (key == SettingsOverlayKey.TOGGLE_OVERLAY) {
            toggleOpen();
            return true;
        }
        if (!open) {
            return false;
        }
        switch (key) {
            case CLOSE -> close();
            case NEXT_TAB -> cycleTopTab(1);
            case LEFT -> {
                switch (activeTab) {
                    case GAMEPLAY -> cycleGameplaySubTab(-1);
                    case LANGUAGE -> cycleTopTab(-1);
                    case GRAPHICS -> cycleSubTab(-1);
                    case AUDIO -> adjustFocusedAudioRow(-1);
                }
            }
            case RIGHT -> {
                switch (activeTab) {
                    case GAMEPLAY -> cycleGameplaySubTab(1);
                    case LANGUAGE -> cycleTopTab(1);
                    case GRAPHICS -> cycleSubTab(1);
                    case AUDIO -> adjustFocusedAudioRow(1);
                }
            }
            case UP -> {
                switch (activeTab) {
                    case GAMEPLAY -> stepGameplayFocus(-1);
                    case GRAPHICS -> stepFilterInSubTab(-1);
                    case AUDIO -> stepAudioFocus(-1);
                    case LANGUAGE -> stepLanguage(-1);
                }
            }
            case DOWN -> {
                switch (activeTab) {
                    case GAMEPLAY -> stepGameplayFocus(1);
                    case GRAPHICS -> stepFilterInSubTab(1);
                    case AUDIO -> stepAudioFocus(1);
                    case LANGUAGE -> stepLanguage(1);
                }
            }
            case CONFIRM -> {
                switch (activeTab) {
                    case GAMEPLAY -> confirmGameplayToggle();
                    case GRAPHICS -> confirmSubTabSelection();
                    case AUDIO -> confirmAudioAction();
                    case LANGUAGE -> confirmLanguageSelection();
                }
            }
            case OTHER -> {
                // Swallow all remaining gameplay/shortcut keys while the overlay is open.
            }
            case TOGGLE_OVERLAY -> {
                // Already handled above.
            }
        }
        return true;
    }

    /**
     * Processes one pointer observation in top-left logical coordinates. Returns {@code true} whenever the overlay is
     * open (consuming all pointer activity while visible).
     */
    public boolean observePointer(
            int buttonMask, boolean inWindow, double logicalX, double logicalY, int viewportW, int viewportH) {
        if (!open) {
            return false;
        }
        if (!inWindow || viewportW <= 0 || viewportH <= 0 || !Double.isFinite(logicalX) || !Double.isFinite(logicalY)) {
            clearHover();
            pressGate.admit(buttonMask);
            return true;
        }
        boolean graphicsTab = activeTab == SettingsTab.GRAPHICS;
        List<GraphicsFilterOption> visibleFilters = graphicsTab ? optionsForSubTab(activeSubTab) : List.of();
        List<GameplaySetting> visibleGameplaySettings =
                activeTab == SettingsTab.GAMEPLAY ? GameplaySetting.forSubTab(activeGameplaySubTab) : List.of();
        int rowCount = switch (activeTab) {
            case GAMEPLAY -> visibleGameplaySettings.size();
            case GRAPHICS -> visibleFilters.size();
            case AUDIO -> AudioSetting.values().length;
            case LANGUAGE -> languageOptions.size();
        };
        int subTabCount = switch (activeTab) {
            case GAMEPLAY -> GameplaySubTab.values().length;
            case GRAPHICS -> ScalingCategory.values().length;
            case AUDIO, LANGUAGE -> 0;
        };
        SettingsOverlayLayout.Layout layout =
                SettingsOverlayLayout.compute(viewportW, viewportH, rowCount, subTabCount);
        updateHover(layout, graphicsTab, visibleFilters, logicalX, logicalY);

        boolean freshArm = pressGate.admit(buttonMask);
        boolean primaryPressed = (buttonMask & PointerButtons.LEFT_BUTTON_BIT) != 0;
        if (!freshArm || !primaryPressed) {
            return true;
        }

        if (layout.closeButton().contains(logicalX, logicalY)) {
            close();
            return true;
        }
        for (var topTab : layout.topTabs()) {
            if (topTab.bounds().contains(logicalX, logicalY)) {
                switchToTopTab(topTab.tab());
                return true;
            }
        }
        switch (activeTab) {
            case GAMEPLAY -> {
                GameplaySubTab[] subTabs = GameplaySubTab.values();
                for (var subTab : layout.subTabs()) {
                    if (subTab.bounds().contains(logicalX, logicalY)) {
                        GameplaySubTab next = subTabs[subTab.index()];
                        if (activeGameplaySubTab != next) {
                            activeGameplaySubTab = next;
                            focusedGameplayRowIndex = 0;
                            hoveredRowIndex = -1;
                        }
                        return true;
                    }
                }
                for (int i = 0; i < layout.rows().size(); i++) {
                    var row = layout.rows().get(i);
                    if (row.rowBounds().contains(logicalX, logicalY)) {
                        focusedGameplayRowIndex = i;
                        toggleGameplaySetting(visibleGameplaySettings.get(i));
                        return true;
                    }
                }
            }
            case GRAPHICS -> {
                ScalingCategory[] categories = ScalingCategory.values();
                for (var subTab : layout.subTabs()) {
                    if (subTab.bounds().contains(logicalX, logicalY)) {
                        activeSubTab = categories[subTab.index()];
                        hoveredRowIndex = -1;
                        return true;
                    }
                }
                for (int i = 0; i < layout.rows().size(); i++) {
                    var row = layout.rows().get(i);
                    if (row.rowBounds().contains(logicalX, logicalY)) {
                        if (visibleFilters.get(i)
                                instanceof GraphicsFilterOption.Implemented(ScalingFilterDescriptor descriptor)) {
                            selectMode(descriptor.mode());
                        }
                        return true;
                    }
                }
            }
            case AUDIO -> {
                AudioSetting[] settings = AudioSetting.values();
                for (int i = 0; i < layout.rows().size(); i++) {
                    var row = layout.rows().get(i);
                    if (row.rowBounds().contains(logicalX, logicalY)) {
                        focusedAudioRowIndex = i;
                        handleAudioRowClick(settings[i], row.rowBounds(), logicalX, logicalY);
                        return true;
                    }
                }
            }
            case LANGUAGE -> {
                for (int i = 0; i < layout.rows().size(); i++) {
                    var row = layout.rows().get(i);
                    if (row.rowBounds().contains(logicalX, logicalY)) {
                        selectLanguage(languageOptions.get(i).localeCode());
                        return true;
                    }
                }
            }
        }
        return true;
    }

    private void cycleTopTab(int delta) {
        SettingsTab[] tabs = SettingsTab.values();
        int idx = activeTab.ordinal();
        int next = (idx + delta + tabs.length) % tabs.length;
        switchToTopTab(tabs[next]);
    }

    private void switchToTopTab(SettingsTab nextTab) {
        if (activeTab == nextTab) {
            return;
        }
        activeTab = nextTab;
        if (activeTab == SettingsTab.GAMEPLAY) {
            focusedGameplayRowIndex = 0;
        } else if (activeTab == SettingsTab.AUDIO) {
            focusedAudioRowIndex = 0;
        }
        hoveredSubTabIndex = -1;
        hoveredRowIndex = -1;
    }

    private void cycleGameplaySubTab(int delta) {
        GameplaySubTab[] subTabs = GameplaySubTab.values();
        int idx = activeGameplaySubTab.ordinal();
        int next = (idx + delta + subTabs.length) % subTabs.length;
        activeGameplaySubTab = subTabs[next];
        focusedGameplayRowIndex = 0;
        hoveredSubTabIndex = -1;
        hoveredRowIndex = -1;
    }

    private void cycleSubTab(int delta) {
        ScalingCategory[] categories = ScalingCategory.values();
        int idx = activeSubTab.ordinal();
        int next = (idx + delta + categories.length) % categories.length;
        activeSubTab = categories[next];
        hoveredRowIndex = -1;
    }

    private void stepFilterInSubTab(int delta) {
        List<ScalingFilterDescriptor> descriptors = catalogue.byCategory(activeSubTab);
        if (descriptors.isEmpty()) {
            return;
        }
        hoveredRowIndex = -1;
        int currentIdx = -1;
        for (int i = 0; i < descriptors.size(); i++) {
            if (descriptors.get(i).mode() == activeMode) {
                currentIdx = i;
                break;
            }
        }
        int nextIdx;
        if (currentIdx < 0) {
            nextIdx = delta >= 0 ? 0 : descriptors.size() - 1;
        } else {
            nextIdx = (currentIdx + delta + descriptors.size()) % descriptors.size();
        }
        selectMode(descriptors.get(nextIdx).mode());
    }

    private void confirmSubTabSelection() {
        List<GraphicsFilterOption> visible = optionsForSubTab(activeSubTab);
        if (hoveredRowIndex >= 0 && hoveredRowIndex < visible.size()) {
            if (visible.get(hoveredRowIndex)
                    instanceof GraphicsFilterOption.Implemented(ScalingFilterDescriptor descriptor)) {
                selectMode(descriptor.mode());
            }
            return;
        }
        List<ScalingFilterDescriptor> descriptors = catalogue.byCategory(activeSubTab);
        if (descriptors.isEmpty()) {
            return;
        }
        for (ScalingFilterDescriptor descriptor : descriptors) {
            if (descriptor.mode() == activeMode) {
                selectMode(descriptor.mode());
                return;
            }
        }
        selectMode(descriptors.getFirst().mode());
    }

    private void selectMode(ScalingMode mode) {
        activeMode = mode;
        selectionHandler.onSelect(mode);
    }

    private void stepGameplayFocus(int delta) {
        int count = GameplaySetting.forSubTab(activeGameplaySubTab).size();
        focusedGameplayRowIndex = (focusedGameplayRowIndex + delta + count) % count;
        hoveredRowIndex = -1;
    }

    private void confirmGameplayToggle() {
        List<GameplaySetting> settings = GameplaySetting.forSubTab(activeGameplaySubTab);
        int targetIndex =
                hoveredRowIndex >= 0 && hoveredRowIndex < settings.size() ? hoveredRowIndex : focusedGameplayRowIndex;
        focusedGameplayRowIndex = targetIndex;
        toggleGameplaySetting(settings.get(targetIndex));
    }

    private boolean gameplaySettingEnabled(GameplaySetting setting) {
        return switch (setting) {
            case PLAY_INTRO_ON_LAUNCH -> gameplayState.playIntroOnLaunch();
            case CLASSIC_HERO_TRANSITION -> gameplayState.classicHeroTransition();
            case TOOLBAR_INTERLACE -> gameplayState.toolbarInterlace();
            case TOOLBAR_PAGE_SCROLL -> gameplayState.toolbarPageScroll();
            case SCREEN_FADES -> gameplayState.screenFades();
        };
    }

    private void toggleGameplaySetting(GameplaySetting setting) {
        setGameplayToggle(setting, !gameplaySettingEnabled(setting));
    }

    private void setGameplayToggle(GameplaySetting setting, boolean next) {
        boolean changed = switch (setting) {
            case PLAY_INTRO_ON_LAUNCH -> {
                boolean diff = gameplayState.playIntroOnLaunch() != next;
                gameplayState = gameplayState.withPlayIntroOnLaunch(next);
                yield diff;
            }
            case CLASSIC_HERO_TRANSITION -> {
                boolean diff = gameplayState.classicHeroTransition() != next;
                gameplayState = gameplayState.withClassicHeroTransition(next);
                yield diff;
            }
            case TOOLBAR_INTERLACE -> {
                boolean diff = gameplayState.toolbarInterlace() != next;
                gameplayState = gameplayState.withToolbarInterlace(next);
                yield diff;
            }
            case TOOLBAR_PAGE_SCROLL -> {
                boolean diff = gameplayState.toolbarPageScroll() != next;
                gameplayState = gameplayState.withToolbarPageScroll(next);
                yield diff;
            }
            case SCREEN_FADES -> {
                boolean diff = gameplayState.screenFades() != next;
                gameplayState = gameplayState.withScreenFades(next);
                yield diff;
            }
        };
        if (changed) {
            gameplayChangeHandler.onChange(new GameplayChange(setting, next));
        }
    }

    private void stepAudioFocus(int delta) {
        int count = AudioSetting.values().length;
        focusedAudioRowIndex = (focusedAudioRowIndex + delta + count) % count;
        hoveredRowIndex = -1;
    }

    private void adjustFocusedAudioRow(int direction) {
        AudioSetting setting = AudioSetting.values()[focusedAudioRowIndex];
        switch (setting) {
            case MUTE_AUDIO, MUSIC_DSP -> setAudioToggle(setting, direction > 0);
            case MUSIC_VOLUME ->
                setAudioVolume(setting, Math.clamp(audioState.musicVolume() + (direction * VOLUME_STEP), 0, 100));
            case EFFECTS_VOLUME ->
                setAudioVolume(setting, Math.clamp(audioState.effectsVolume() + (direction * VOLUME_STEP), 0, 100));
            case MUSIC_FORMAT -> setAudioFormat(direction < 0 ? MusicFormat.MOD : MusicFormat.FM);
        }
    }

    private void confirmAudioAction() {
        AudioSetting[] settings = AudioSetting.values();
        int targetIndex =
                hoveredRowIndex >= 0 && hoveredRowIndex < settings.length ? hoveredRowIndex : focusedAudioRowIndex;
        focusedAudioRowIndex = targetIndex;
        AudioSetting setting = settings[targetIndex];
        switch (setting) {
            case MUTE_AUDIO -> setAudioToggle(setting, !audioState.muted());
            case MUSIC_DSP -> setAudioToggle(setting, !audioState.musicDspEnabled());
            case MUSIC_VOLUME -> {
                int next = audioState.musicVolume() >= 100 ? 0 : Math.min(100, audioState.musicVolume() + VOLUME_STEP);
                setAudioVolume(setting, next);
            }
            case EFFECTS_VOLUME -> {
                int next =
                        audioState.effectsVolume() >= 100 ? 0 : Math.min(100, audioState.effectsVolume() + VOLUME_STEP);
                setAudioVolume(setting, next);
            }
            case MUSIC_FORMAT ->
                setAudioFormat(audioState.musicFormat() == MusicFormat.MOD ? MusicFormat.FM : MusicFormat.MOD);
        }
    }

    private void handleAudioRowClick(AudioSetting setting, OverlayRect rowBounds, double x, double y) {
        switch (setting) {
            case MUTE_AUDIO -> setAudioToggle(setting, !audioState.muted());
            case MUSIC_DSP -> setAudioToggle(setting, !audioState.musicDspEnabled());
            case MUSIC_VOLUME, EFFECTS_VOLUME -> {
                int current =
                        setting == AudioSetting.MUSIC_VOLUME ? audioState.musicVolume() : audioState.effectsVolume();
                var controls = SettingsOverlayLayout.stepperControls(rowBounds);
                if (controls.minusButton().contains(x, y)) {
                    setAudioVolume(setting, Math.clamp(current - VOLUME_STEP, 0, 100));
                } else if (controls.plusButton().contains(x, y)) {
                    setAudioVolume(setting, Math.clamp(current + VOLUME_STEP, 0, 100));
                } else if (controls.barTrack().contains(x, y)) {
                    double ratio = (x - controls.barTrack().x())
                            / Math.max(1.0, controls.barTrack().width());
                    int snapped = (int) Math.clamp(Math.round(ratio * 20.0) * 5L, 0L, 100L);
                    setAudioVolume(setting, snapped);
                }
            }
            case MUSIC_FORMAT -> {
                var controls = SettingsOverlayLayout.formatControls(rowBounds);
                if (controls.modButton().contains(x, y)) {
                    setAudioFormat(MusicFormat.MOD);
                } else if (controls.fmButton().contains(x, y)) {
                    setAudioFormat(MusicFormat.FM);
                } else {
                    setAudioFormat(audioState.musicFormat() == MusicFormat.MOD ? MusicFormat.FM : MusicFormat.MOD);
                }
            }
        }
    }

    private void setAudioToggle(AudioSetting setting, boolean next) {
        boolean changed = switch (setting) {
            case MUTE_AUDIO -> {
                boolean diff = audioState.muted() != next;
                audioState = audioState.withMuted(next);
                yield diff;
            }
            case MUSIC_DSP -> {
                boolean diff = audioState.musicDspEnabled() != next;
                audioState = audioState.withMusicDspEnabled(next);
                yield diff;
            }
            case MUSIC_VOLUME, EFFECTS_VOLUME, MUSIC_FORMAT ->
                throw new IllegalArgumentException("Not a toggle audio setting: " + setting);
        };
        if (changed) {
            audioChangeHandler.onChange(new AudioChange.Toggle(setting, next));
        }
    }

    private void setAudioVolume(AudioSetting setting, int percent) {
        int clamped = Math.clamp(percent, 0, 100);
        boolean changed = switch (setting) {
            case MUSIC_VOLUME -> {
                boolean diff = audioState.musicVolume() != clamped;
                audioState = audioState.withMusicVolume(clamped);
                yield diff;
            }
            case EFFECTS_VOLUME -> {
                boolean diff = audioState.effectsVolume() != clamped;
                audioState = audioState.withEffectsVolume(clamped);
                yield diff;
            }
            default -> throw new IllegalArgumentException("Not a volume audio setting: " + setting);
        };
        if (changed) {
            audioChangeHandler.onChange(new AudioChange.Volume(setting, clamped));
        }
    }

    private void setAudioFormat(MusicFormat format) {
        if (audioState.musicFormat() == format) {
            return;
        }
        audioState = audioState.withMusicFormat(format);
        audioChangeHandler.onChange(new AudioChange.MusicFormatSelected(format));
    }

    private void stepLanguage(int delta) {
        hoveredRowIndex = -1;
        int currentIdx = 0;
        for (int i = 0; i < languageOptions.size(); i++) {
            if (languageOptions.get(i).localeCode().equals(activeLanguage)) {
                currentIdx = i;
                break;
            }
        }
        int nextIdx = (currentIdx + delta + languageOptions.size()) % languageOptions.size();
        selectLanguage(languageOptions.get(nextIdx).localeCode());
    }

    private void confirmLanguageSelection() {
        if (hoveredRowIndex >= 0 && hoveredRowIndex < languageOptions.size()) {
            selectLanguage(languageOptions.get(hoveredRowIndex).localeCode());
            return;
        }
        selectLanguage(activeLanguage);
    }

    private void selectLanguage(String localeCode) {
        activeLanguage = resolveLanguageCode(localeCode);
        languageSelectionHandler.onSelect(activeLanguage);
    }

    private String resolveLanguageCode(String candidate) {
        if (candidate != null) {
            for (LanguageOption option : languageOptions) {
                if (option.localeCode().equalsIgnoreCase(candidate.trim())) {
                    return option.localeCode();
                }
            }
        }
        return languageOptions.getFirst().localeCode();
    }

    private LanguageOption findLanguageOption(String localeCode) {
        for (LanguageOption option : languageOptions) {
            if (option.localeCode().equals(localeCode)) {
                return option;
            }
        }
        return languageOptions.getFirst();
    }

    private List<GraphicsFilterOption> optionsForSubTab(ScalingCategory category) {
        List<ScalingFilterDescriptor> implemented = catalogue.byCategory(category);
        List<PlannedFilterDescriptor> planned = catalogue.plannedByCategory(category);
        var options = new ArrayList<GraphicsFilterOption>(implemented.size() + planned.size());
        for (ScalingFilterDescriptor descriptor : implemented) {
            options.add(new GraphicsFilterOption.Implemented(descriptor));
        }
        for (PlannedFilterDescriptor placeholder : planned) {
            options.add(new GraphicsFilterOption.ExperimentalPlaceholder(
                    placeholder.displayName(textCatalogue), placeholder.description(textCatalogue)));
        }
        return List.copyOf(options);
    }

    private void updateHover(
            SettingsOverlayLayout.Layout layout,
            boolean graphicsTab,
            List<GraphicsFilterOption> visibleFilters,
            double x,
            double y) {
        closeHovered = layout.closeButton().contains(x, y);
        hoveredTopTabIndex = -1;
        for (int i = 0; i < layout.topTabs().size(); i++) {
            if (layout.topTabs().get(i).bounds().contains(x, y)) {
                hoveredTopTabIndex = i;
                break;
            }
        }
        hoveredSubTabIndex = -1;
        for (int i = 0; i < layout.subTabs().size(); i++) {
            if (layout.subTabs().get(i).bounds().contains(x, y)) {
                hoveredSubTabIndex = i;
                break;
            }
        }
        hoveredRowIndex = -1;
        for (int i = 0; i < layout.rows().size(); i++) {
            if (layout.rows().get(i).rowBounds().contains(x, y)) {
                if (!graphicsTab || visibleFilters.get(i).selectable()) {
                    hoveredRowIndex = i;
                }
                break;
            }
        }
    }

    private void clearHover() {
        hoveredTopTabIndex = -1;
        hoveredSubTabIndex = -1;
        hoveredRowIndex = -1;
        closeHovered = false;
    }
}
