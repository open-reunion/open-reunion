package org.openreunion.desktop.settings;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.openreunion.desktop.scaling.PlannedFilterDescriptor;
import org.openreunion.desktop.scaling.ScalingCategory;
import org.openreunion.desktop.scaling.ScalingFilterCatalogue;
import org.openreunion.desktop.scaling.ScalingFilterDescriptor;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.preferences.ScalingMode;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.input.PressGate;

/**
 * Pure-Java state and input controller for the translucent {@code F12} desktop Settings overlay.
 *
 * <p>Keeps sub-tab browsing independent of the live filter selection while enabling real-time switching via both
 * pointer selection and keyboard navigation ({@code Up/Down}, {@code Left/Right}, {@code Enter/Space}, {@code Esc}).
 */
public final class SettingsOverlayController {
    private final ScalingFilterCatalogue catalogue;
    private final ScalingSelectionHandler selectionHandler;
    private final List<LanguageOption> languageOptions;
    private final LanguageSelectionHandler languageSelectionHandler;
    private final GameplayToggleHandler gameplayToggleHandler;
    private TextCatalogue textCatalogue;
    private final PressGate pressGate = new PressGate();

    private boolean open;
    private SettingsTab activeTab = SettingsTab.GRAPHICS;
    private ScalingCategory activeSubTab = ScalingCategory.REGULAR;
    private ScalingMode activeMode;
    private boolean classicHeroTransitionEnabled;
    private boolean playIntroOnLaunchEnabled;
    private int focusedGameplayRowIndex;
    private String activeLanguage;
    private int hoveredTopTabIndex = -1;
    private int hoveredSubTabIndex = -1;
    private int hoveredRowIndex = -1;
    private boolean closeHovered;

    /** Creates a builder configured with required graphics filter dependencies and default language options. */
    public static Builder builder(
            ScalingFilterCatalogue catalogue, ScalingMode initialMode, ScalingSelectionHandler selectionHandler) {
        return new Builder(catalogue, initialMode, selectionHandler);
    }

    /**
     * Creates an overlay controller exposing both {@link SettingsTab#GRAPHICS} filters and {@link SettingsTab#LANGUAGE}
     * options with live selection callbacks.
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
                false,
                false,
                (_, _) -> {},
                textCatalogue);
    }

    private SettingsOverlayController(
            ScalingFilterCatalogue catalogue,
            ScalingMode initialMode,
            ScalingSelectionHandler selectionHandler,
            List<LanguageOption> languageOptions,
            String initialLanguage,
            LanguageSelectionHandler languageSelectionHandler,
            boolean initialClassicHeroTransition,
            boolean initialPlayIntroOnLaunch,
            GameplayToggleHandler gameplayToggleHandler,
            TextCatalogue textCatalogue) {
        this.catalogue = Objects.requireNonNull(catalogue, "catalogue");
        this.activeMode = Objects.requireNonNull(initialMode, "initialMode");
        this.selectionHandler = Objects.requireNonNull(selectionHandler, "selectionHandler");
        this.languageOptions = List.copyOf(Objects.requireNonNull(languageOptions, "languageOptions"));
        if (this.languageOptions.isEmpty()) {
            throw new IllegalArgumentException("languageOptions must not be empty");
        }
        this.languageSelectionHandler = Objects.requireNonNull(languageSelectionHandler, "languageSelectionHandler");
        this.classicHeroTransitionEnabled = initialClassicHeroTransition;
        this.playIntroOnLaunchEnabled = initialPlayIntroOnLaunch;
        this.gameplayToggleHandler = Objects.requireNonNull(gameplayToggleHandler, "gameplayToggleHandler");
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
        private boolean initialClassicHeroTransition;
        private boolean initialPlayIntroOnLaunch;
        private GameplayToggleHandler gameplayToggleHandler = (_, _) -> {};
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

        public Builder initialClassicHeroTransition(boolean value) {
            this.initialClassicHeroTransition = value;
            return this;
        }

        public Builder initialPlayIntroOnLaunch(boolean value) {
            this.initialPlayIntroOnLaunch = value;
            return this;
        }

        public Builder gameplayToggleHandler(GameplayToggleHandler value) {
            this.gameplayToggleHandler = Objects.requireNonNull(value, "gameplayToggleHandler");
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
                    initialClassicHeroTransition,
                    initialPlayIntroOnLaunch,
                    gameplayToggleHandler,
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

    /** Synchronises the Gameplay checkbox states without firing {@link GameplayToggleHandler}. */
    public void syncGameplaySettings(boolean classicHeroTransition, boolean playIntroOnLaunch) {
        this.classicHeroTransitionEnabled = classicHeroTransition;
        this.playIntroOnLaunchEnabled = playIntroOnLaunch;
    }

    /** Toggles open/closed state, syncing the visible sub-tab to the active filter when opening. */
    public void toggleOpen() {
        if (open) {
            close();
        } else {
            open();
        }
    }

    /** Opens the Settings overlay on the Graphics tab and focuses the active filter's sub-tab. */
    public void open() {
        open = true;
        activeTab = SettingsTab.GRAPHICS;
        activeSubTab = catalogue.descriptorFor(activeMode).category();
        focusedGameplayRowIndex = 0;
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
        List<GameplayToggleOption> gameplayOptions = List.of(
                new GameplayToggleOption(GameplaySetting.CLASSIC_HERO_TRANSITION, classicHeroTransitionEnabled),
                new GameplayToggleOption(GameplaySetting.PLAY_INTRO_ON_LAUNCH, playIntroOnLaunchEnabled));
        return new SettingsOverlaySnapshot(
                open,
                activeTab,
                activeSubTab,
                activeMode,
                activeName,
                visible,
                gameplayOptions,
                focusedGameplayRowIndex,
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
                    case GRAPHICS -> cycleSubTab(-1);
                    case GAMEPLAY, LANGUAGE -> cycleTopTab(-1);
                }
            }
            case RIGHT -> {
                switch (activeTab) {
                    case GRAPHICS -> cycleSubTab(1);
                    case GAMEPLAY, LANGUAGE -> cycleTopTab(1);
                }
            }
            case UP -> {
                switch (activeTab) {
                    case GRAPHICS -> stepFilterInSubTab(-1);
                    case GAMEPLAY -> stepGameplayFocus(-1);
                    case LANGUAGE -> stepLanguage(-1);
                }
            }
            case DOWN -> {
                switch (activeTab) {
                    case GRAPHICS -> stepFilterInSubTab(1);
                    case GAMEPLAY -> stepGameplayFocus(1);
                    case LANGUAGE -> stepLanguage(1);
                }
            }
            case CONFIRM -> {
                switch (activeTab) {
                    case GRAPHICS -> confirmSubTabSelection();
                    case GAMEPLAY -> confirmGameplayToggle();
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
        int rowCount = switch (activeTab) {
            case GRAPHICS -> visibleFilters.size();
            case GAMEPLAY -> GameplaySetting.values().length;
            case LANGUAGE -> languageOptions.size();
        };
        SettingsOverlayLayout.Layout layout =
                SettingsOverlayLayout.compute(viewportW, viewportH, rowCount, graphicsTab);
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
                if (activeTab != topTab.tab()) {
                    activeTab = topTab.tab();
                    if (activeTab == SettingsTab.GAMEPLAY) {
                        focusedGameplayRowIndex = 0;
                    }
                    hoveredSubTabIndex = -1;
                    hoveredRowIndex = -1;
                }
                return true;
            }
        }
        switch (activeTab) {
            case GRAPHICS -> {
                for (var subTab : layout.subTabs()) {
                    if (subTab.bounds().contains(logicalX, logicalY)) {
                        activeSubTab = subTab.category();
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
            case GAMEPLAY -> {
                GameplaySetting[] settings = GameplaySetting.values();
                for (int i = 0; i < layout.rows().size(); i++) {
                    var row = layout.rows().get(i);
                    if (row.rowBounds().contains(logicalX, logicalY)) {
                        focusedGameplayRowIndex = i;
                        toggleGameplaySetting(settings[i]);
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
        activeTab = tabs[next];
        if (activeTab == SettingsTab.GAMEPLAY) {
            focusedGameplayRowIndex = 0;
        }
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
        int count = GameplaySetting.values().length;
        focusedGameplayRowIndex = (focusedGameplayRowIndex + delta + count) % count;
    }

    private void confirmGameplayToggle() {
        GameplaySetting[] settings = GameplaySetting.values();
        int targetIndex =
                hoveredRowIndex >= 0 && hoveredRowIndex < settings.length ? hoveredRowIndex : focusedGameplayRowIndex;
        focusedGameplayRowIndex = targetIndex;
        toggleGameplaySetting(settings[targetIndex]);
    }

    private void toggleGameplaySetting(GameplaySetting setting) {
        boolean next = switch (setting) {
            case CLASSIC_HERO_TRANSITION -> {
                classicHeroTransitionEnabled = !classicHeroTransitionEnabled;
                yield classicHeroTransitionEnabled;
            }
            case PLAY_INTRO_ON_LAUNCH -> {
                playIntroOnLaunchEnabled = !playIntroOnLaunchEnabled;
                yield playIntroOnLaunchEnabled;
            }
        };
        gameplayToggleHandler.onToggle(setting, next);
    }

    private void stepLanguage(int delta) {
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
        if (graphicsTab) {
            for (int i = 0; i < layout.subTabs().size(); i++) {
                if (layout.subTabs().get(i).bounds().contains(x, y)) {
                    hoveredSubTabIndex = i;
                    break;
                }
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
