package org.openreunion.desktop.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.desktop.scaling.DefaultScalingFilterCatalogue;
import org.openreunion.desktop.scaling.ScalingCategory;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.preferences.MusicFormat;
import org.openreunion.preferences.ScalingMode;
import org.openreunion.ui.input.PointerButtons;

class SettingsOverlayControllerTest {

    @Test
    @DisplayName(
            "F12 toggles overlay on leftmost Gameplay tab while syncing Graphics sub-tab, and Esc or Close dismisses cleanly")
    void togglesOpenSyncedToActiveSubTabAndClosesOnEscOrCloseButton() {
        var selected = new ArrayList<ScalingMode>();
        var controller = SettingsOverlayController.builder(
                        new DefaultScalingFilterCatalogue(), ScalingMode.CRT_GRILLE, selected::add)
                .build();

        assertThat(controller.isOpen()).isFalse();
        assertThat(controller.handleKeyDown(SettingsOverlayKey.TOGGLE_OVERLAY)).isTrue();
        assertThat(controller.isOpen()).isTrue();

        SettingsOverlaySnapshot snap = controller.snapshot();
        assertThat(snap.activeTab()).isEqualTo(SettingsTab.GAMEPLAY);
        assertThat(snap.focusedGameplayRowIndex()).isZero();
        assertThat(snap.activeSubTab()).isEqualTo(ScalingCategory.HIGH_END);
        assertThat(snap.activeMode()).isEqualTo(ScalingMode.CRT_GRILLE);

        assertThat(controller.handleKeyDown(SettingsOverlayKey.NEXT_TAB)).isTrue();
        SettingsOverlaySnapshot graphicsSnap = controller.snapshot();
        assertThat(graphicsSnap.activeTab()).isEqualTo(SettingsTab.GRAPHICS);
        assertThat(graphicsSnap.activeSubTab()).isEqualTo(ScalingCategory.HIGH_END);
        assertThat(graphicsSnap.visibleOptions()).hasSize(6);

        assertThat(controller.handleKeyDown(SettingsOverlayKey.CLOSE)).isTrue();
        assertThat(controller.isOpen()).isFalse();

        // Re-open, then dismiss via Close button click (press-release gated).
        assertThat(controller.handleKeyDown(SettingsOverlayKey.TOGGLE_OVERLAY)).isTrue();
        assertThat(controller.isOpen()).isTrue();
        assertThat(controller.snapshot().activeTab()).isEqualTo(SettingsTab.GAMEPLAY);
        var layout = SettingsOverlayLayout.compute(
                1000, 700, controller.snapshot().gameplayOptions().size(), GameplaySubTab.values().length);
        OverlayRect closeBtn = layout.closeButton();
        assertThat(controller.observePointer(0, true, closeBtn.centreX(), closeBtn.centreY(), 1000, 700))
                .isTrue();
        assertThat(controller.observePointer(
                        PointerButtons.LEFT_BUTTON_BIT, true, closeBtn.centreX(), closeBtn.centreY(), 1000, 700))
                .isTrue();
        assertThat(controller.isOpen()).isFalse();
        assertThat(selected).isEmpty();
    }

    @Test
    @DisplayName(
            "Left/Right sub-tab browsing keeps active filter untouched while Up/Down live-switches implemented rows and skips placeholders")
    void subTabBrowsingPreservesFilterWhileUpDownLiveSwitchesAndSkipsPlaceholders() {
        var selected = new ArrayList<ScalingMode>();
        var controller = SettingsOverlayController.builder(
                        new DefaultScalingFilterCatalogue(), ScalingMode.NEAREST, selected::add)
                .build();
        controller.handleKeyDown(SettingsOverlayKey.TOGGLE_OVERLAY);
        controller.handleKeyDown(SettingsOverlayKey.NEXT_TAB);

        // Right -> HIGH_END (no selection fired yet; active stays NEAREST).
        assertThat(controller.handleKeyDown(SettingsOverlayKey.RIGHT)).isTrue();
        assertThat(controller.snapshot().activeSubTab()).isEqualTo(ScalingCategory.HIGH_END);
        assertThat(controller.snapshot().activeMode()).isEqualTo(ScalingMode.NEAREST);
        assertThat(selected).isEmpty();

        // Down inside HIGH_END live-selects first High-End filter (JINC), then Up wraps to XBR.
        assertThat(controller.handleKeyDown(SettingsOverlayKey.DOWN)).isTrue();
        assertThat(selected).containsExactly(ScalingMode.JINC);
        assertThat(controller.snapshot().activeMode()).isEqualTo(ScalingMode.JINC);

        assertThat(controller.handleKeyDown(SettingsOverlayKey.UP)).isTrue();
        assertThat(selected).containsExactly(ScalingMode.JINC, ScalingMode.XBR);
        assertThat(controller.snapshot().activeMode()).isEqualTo(ScalingMode.XBR);

        // Right -> EXPERIMENTAL shows 3 implemented multi-pass rows followed by 5 disabled planned placeholders.
        assertThat(controller.handleKeyDown(SettingsOverlayKey.RIGHT)).isTrue();
        SettingsOverlaySnapshot expSnap = controller.snapshot();
        assertThat(expSnap.activeSubTab()).isEqualTo(ScalingCategory.EXPERIMENTAL);
        assertThat(expSnap.visibleOptions()).hasSize(8);
        assertThat(expSnap.visibleOptions().subList(0, 3))
                .allSatisfy(opt -> assertThat(opt).isInstanceOf(GraphicsFilterOption.Implemented.class));
        assertThat(expSnap.visibleOptions().subList(3, 8))
                .allSatisfy(opt -> assertThat(opt).isInstanceOf(GraphicsFilterOption.ExperimentalPlaceholder.class));

        // Down cycles strictly through implemented Experimental rows: SUPER_XBR -> CRT_HALATION -> SCALEFX -> wrap.
        assertThat(controller.handleKeyDown(SettingsOverlayKey.DOWN)).isTrue();
        assertThat(controller.snapshot().activeMode()).isEqualTo(ScalingMode.SUPER_XBR);
        assertThat(controller.handleKeyDown(SettingsOverlayKey.DOWN)).isTrue();
        assertThat(controller.snapshot().activeMode()).isEqualTo(ScalingMode.CRT_HALATION);
        assertThat(controller.handleKeyDown(SettingsOverlayKey.DOWN)).isTrue();
        assertThat(controller.snapshot().activeMode()).isEqualTo(ScalingMode.SCALEFX);
        assertThat(controller.handleKeyDown(SettingsOverlayKey.UP)).isTrue();
        assertThat(controller.snapshot().activeMode()).isEqualTo(ScalingMode.CRT_HALATION);
        assertThat(selected)
                .containsExactly(
                        ScalingMode.JINC,
                        ScalingMode.XBR,
                        ScalingMode.SUPER_XBR,
                        ScalingMode.CRT_HALATION,
                        ScalingMode.SCALEFX,
                        ScalingMode.CRT_HALATION);

        // Right wraps back to REGULAR; Confirm while activeMode is in EXPERIMENTAL picks first Regular option
        // (NEAREST).
        assertThat(controller.handleKeyDown(SettingsOverlayKey.RIGHT)).isTrue();
        assertThat(controller.snapshot().activeSubTab()).isEqualTo(ScalingCategory.REGULAR);
        assertThat(controller.handleKeyDown(SettingsOverlayKey.CONFIRM)).isTrue();
        assertThat(selected).last().isEqualTo(ScalingMode.NEAREST);
    }

    @Test
    @DisplayName(
            "Pointer clicks switch sub-tabs and live-apply implemented radio rows while ignoring planned placeholders and un-armed holds")
    void pointerClicksArePressGatedAndIgnorePlannedPlaceholders() {
        var selected = new ArrayList<ScalingMode>();
        var controller = SettingsOverlayController.builder(
                        new DefaultScalingFilterCatalogue(), ScalingMode.NEAREST, selected::add)
                .build();
        controller.handleKeyDown(SettingsOverlayKey.TOGGLE_OVERLAY);
        controller.handleKeyDown(SettingsOverlayKey.NEXT_TAB);

        var regularLayout = SettingsOverlayLayout.compute(1000, 700, 5);
        OverlayRect pixelArtRow = regularLayout.rows().get(1).rowBounds();

        // Held button before release arming must be ignored by PressGate.
        controller.observePointer(
                PointerButtons.LEFT_BUTTON_BIT, true, pixelArtRow.centreX(), pixelArtRow.centreY(), 1000, 700);
        assertThat(selected).isEmpty();

        // Release to arm, then left press -> PIXEL_ART applied live.
        controller.observePointer(0, true, pixelArtRow.centreX(), pixelArtRow.centreY(), 1000, 700);
        controller.observePointer(
                PointerButtons.LEFT_BUTTON_BIT, true, pixelArtRow.centreX(), pixelArtRow.centreY(), 1000, 700);
        assertThat(selected).containsExactly(ScalingMode.PIXEL_ART);
        assertThat(controller.snapshot().activeMode()).isEqualTo(ScalingMode.PIXEL_ART);

        // Switch to Experimental sub-tab by clicking sub-tab 2, release, then verify implemented vs planned clicks.
        OverlayRect expSubTab = regularLayout.subTabs().get(2).bounds();
        controller.observePointer(0, true, expSubTab.centreX(), expSubTab.centreY(), 1000, 700);
        controller.observePointer(
                PointerButtons.LEFT_BUTTON_BIT, true, expSubTab.centreX(), expSubTab.centreY(), 1000, 700);
        assertThat(controller.snapshot().activeSubTab()).isEqualTo(ScalingCategory.EXPERIMENTAL);

        var expLayout = SettingsOverlayLayout.compute(1000, 700, 8);
        // Clicking implemented row 2 (SCALEFX) selects live, while clicking planned row 3 (CRT-Royale) is ignored.
        OverlayRect scaleFxRow = expLayout.rows().get(2).rowBounds();
        controller.observePointer(0, true, scaleFxRow.centreX(), scaleFxRow.centreY(), 1000, 700);
        controller.observePointer(
                PointerButtons.LEFT_BUTTON_BIT, true, scaleFxRow.centreX(), scaleFxRow.centreY(), 1000, 700);
        assertThat(selected).containsExactly(ScalingMode.PIXEL_ART, ScalingMode.SCALEFX);

        OverlayRect plannedRow3 = expLayout.rows().get(3).rowBounds();
        controller.observePointer(0, true, plannedRow3.centreX(), plannedRow3.centreY(), 1000, 700);
        controller.observePointer(
                PointerButtons.LEFT_BUTTON_BIT, true, plannedRow3.centreX(), plannedRow3.centreY(), 1000, 700);
        assertThat(selected).containsExactly(ScalingMode.PIXEL_ART, ScalingMode.SCALEFX);
        assertThat(controller.isOpen()).isTrue();
        // Hovering over a planned placeholder row does not suppress Confirm's fallback selection.
        assertThat(controller.snapshot().hoveredRowIndex()).isEqualTo(-1);
        assertThat(controller.handleKeyDown(SettingsOverlayKey.CONFIRM)).isTrue();
        assertThat(selected).containsExactly(ScalingMode.PIXEL_ART, ScalingMode.SCALEFX, ScalingMode.SCALEFX);
    }

    @Test
    @DisplayName(
            "Explicit pointer click or Confirm on already active mode still notifies handler so session overrides persist")
    void explicitSelectOrConfirmOnAlreadyActiveModeFiresSelectionHandler() {
        var selected = new ArrayList<ScalingMode>();
        var controller = SettingsOverlayController.builder(
                        new DefaultScalingFilterCatalogue(), ScalingMode.JINC, selected::add)
                .build();
        controller.handleKeyDown(SettingsOverlayKey.TOGGLE_OVERLAY);
        controller.handleKeyDown(SettingsOverlayKey.NEXT_TAB);

        assertThat(controller.handleKeyDown(SettingsOverlayKey.CONFIRM)).isTrue();
        assertThat(selected).containsExactly(ScalingMode.JINC);

        var highEndLayout = SettingsOverlayLayout.compute(1000, 700, 6);
        OverlayRect jincRow = highEndLayout.rows().getFirst().rowBounds();
        controller.observePointer(0, true, jincRow.centreX(), jincRow.centreY(), 1000, 700);
        controller.observePointer(
                PointerButtons.LEFT_BUTTON_BIT, true, jincRow.centreX(), jincRow.centreY(), 1000, 700);
        assertThat(selected).containsExactly(ScalingMode.JINC, ScalingMode.JINC);
    }

    @Test
    @DisplayName(
            "Language top tab switches via pointer or Tab, live-applies en/en-classic via keyboard or pointer, and refreshes snapshot text when catalogue updates")
    void languageTabSwitchesLiveAndUpdatesCatalogueText() {
        var selectedModes = new ArrayList<ScalingMode>();
        var selectedLanguages = new ArrayList<String>();
        TextCatalogue initialCatalogue = singleOverrideCatalogue("en", Map.of(TextKey.LANGUAGE_EN_NAME, "Open"));
        TextCatalogue classicCatalogue = singleOverrideCatalogue(
                "en-classic",
                Map.of(
                        TextKey.LANGUAGE_EN_CLASSIC_NAME, "English (Classic)",
                        TextKey.SCALING_FILTER_NEAREST_NAME, "Nearest Classic"));
        var controller = new SettingsOverlayController(
                new DefaultScalingFilterCatalogue(),
                ScalingMode.NEAREST,
                selectedModes::add,
                LanguageOption.DEFAULTS,
                "en",
                selectedLanguages::add,
                initialCatalogue);

        controller.handleKeyDown(SettingsOverlayKey.TOGGLE_OVERLAY);
        assertThat(controller.snapshot().activeTab()).isEqualTo(SettingsTab.GAMEPLAY);
        assertThat(controller.snapshot().activeLanguage()).isEqualTo("en");
        assertThat(controller.snapshot().languageOptions()).hasSize(2);

        // Press-release gated click on top-level LANGUAGE tab (index 3) switches cleanly without firing handler.
        var gameplayLayout = SettingsOverlayLayout.compute(1000, 700, 2, GameplaySubTab.values().length);
        OverlayRect languageTab = gameplayLayout.topTabs().get(3).bounds();
        controller.observePointer(0, true, languageTab.centreX(), languageTab.centreY(), 1000, 700);
        controller.observePointer(
                PointerButtons.LEFT_BUTTON_BIT, true, languageTab.centreX(), languageTab.centreY(), 1000, 700);
        assertThat(controller.snapshot().activeTab()).isEqualTo(SettingsTab.LANGUAGE);
        assertThat(controller.snapshot().hoveredRowIndex()).isEqualTo(-1);
        assertThat(controller.snapshot().hoveredSubTabIndex()).isEqualTo(-1);
        assertThat(selectedLanguages).isEmpty();

        // Down live-selects en-classic; updating catalogue refreshes snapshot display names immediately.
        controller.handleKeyDown(SettingsOverlayKey.DOWN);
        assertThat(selectedLanguages).containsExactly("en-classic");
        assertThat(controller.snapshot().activeLanguage()).isEqualTo("en-classic");
        controller.setTextCatalogue(classicCatalogue);
        assertThat(controller.snapshot().activeLanguageDisplayName()).isEqualTo("English (Classic)");
        assertThat(controller.snapshot().activeDisplayName()).isEqualTo("Nearest Classic");

        // Up wraps back to en; Confirm re-notifies; clicking row 1 selects en-classic without closing overlay.
        controller.handleKeyDown(SettingsOverlayKey.UP);
        assertThat(selectedLanguages).containsExactly("en-classic", "en");
        controller.handleKeyDown(SettingsOverlayKey.CONFIRM);
        assertThat(selectedLanguages).containsExactly("en-classic", "en", "en");
        var langLayout = SettingsOverlayLayout.compute(1000, 700, 2, false);
        OverlayRect classicRow = langLayout.rows().get(1).rowBounds();
        controller.observePointer(0, true, classicRow.centreX(), classicRow.centreY(), 1000, 700);
        controller.observePointer(
                PointerButtons.LEFT_BUTTON_BIT, true, classicRow.centreX(), classicRow.centreY(), 1000, 700);
        assertThat(selectedLanguages).containsExactly("en-classic", "en", "en", "en-classic");
        assertThat(controller.isOpen()).isTrue();

        // Left on Language tab moves to Audio; Right wraps to Gameplay; Tab cycles full 4-tab ring.
        controller.handleKeyDown(SettingsOverlayKey.LEFT);
        assertThat(controller.snapshot().activeTab()).isEqualTo(SettingsTab.AUDIO);
        controller.handleKeyDown(SettingsOverlayKey.NEXT_TAB);
        assertThat(controller.snapshot().activeTab()).isEqualTo(SettingsTab.LANGUAGE);
        controller.handleKeyDown(SettingsOverlayKey.RIGHT);
        assertThat(controller.snapshot().activeTab()).isEqualTo(SettingsTab.GAMEPLAY);
        controller.handleKeyDown(SettingsOverlayKey.NEXT_TAB);
        assertThat(controller.snapshot().activeTab()).isEqualTo(SettingsTab.GRAPHICS);
        controller.handleKeyDown(SettingsOverlayKey.NEXT_TAB);
        assertThat(controller.snapshot().activeTab()).isEqualTo(SettingsTab.AUDIO);
        controller.handleKeyDown(SettingsOverlayKey.NEXT_TAB);
        assertThat(controller.snapshot().activeTab()).isEqualTo(SettingsTab.LANGUAGE);
        controller.handleKeyDown(SettingsOverlayKey.NEXT_TAB);
        assertThat(controller.snapshot().activeTab()).isEqualTo(SettingsTab.GAMEPLAY);
        assertThat(selectedModes).isEmpty();
    }

    @Test
    @DisplayName(
            "Gameplay tab splits General (2 rows) and UI (3 rows) sub-tabs, cycles Left/Right with focus reset, supports pointer sub-tab clicks and hover, toggles independently, and syncs silently")
    void gameplayTabOrderingTogglesAndTabSwitching() {
        var events = new ArrayList<GameplayChange>();
        var initial = new GameplaySettingsState(false, true, true, true, true);
        var controller = SettingsOverlayController.builder(
                        new DefaultScalingFilterCatalogue(), ScalingMode.NEAREST, _ -> {})
                .initialGameplayState(initial)
                .gameplayChangeHandler(events::add)
                .build();

        controller.handleKeyDown(SettingsOverlayKey.TOGGLE_OVERLAY);
        assertThat(controller.snapshot().activeTab()).isEqualTo(SettingsTab.GAMEPLAY);
        assertThat(controller.snapshot().activeGameplaySubTab()).isEqualTo(GameplaySubTab.GENERAL);
        assertThat(controller.snapshot().focusedGameplayRowIndex()).isZero();
        assertThat(controller.snapshot().gameplayOptions())
                .containsExactly(
                        new GameplayOption(GameplaySetting.PLAY_INTRO_ON_LAUNCH, false),
                        new GameplayOption(GameplaySetting.CLASSIC_HERO_TRANSITION, true));

        // Up/Down wraps across both General rows without emitting changes.
        controller.handleKeyDown(SettingsOverlayKey.DOWN);
        assertThat(controller.snapshot().focusedGameplayRowIndex()).isEqualTo(1);
        controller.handleKeyDown(SettingsOverlayKey.DOWN);
        assertThat(controller.snapshot().focusedGameplayRowIndex()).isZero();
        controller.handleKeyDown(SettingsOverlayKey.UP);
        assertThat(controller.snapshot().focusedGameplayRowIndex()).isEqualTo(1);
        assertThat(events).isEmpty();

        // Confirm toggles focused row (CLASSIC_HERO_TRANSITION: true -> false).
        controller.handleKeyDown(SettingsOverlayKey.CONFIRM);
        assertThat(events).containsExactly(new GameplayChange(GameplaySetting.CLASSIC_HERO_TRANSITION, false));

        // Pointer click on row 0 toggles PLAY_INTRO_ON_LAUNCH (false -> true).
        var generalLayout = SettingsOverlayLayout.compute(1000, 700, 2, GameplaySubTab.values().length);
        click(
                controller,
                generalLayout.rows().getFirst().rowBounds().centreX(),
                generalLayout.rows().getFirst().rowBounds().centreY());
        assertThat(controller.snapshot().focusedGameplayRowIndex()).isZero();
        assertThat(events.getLast()).isEqualTo(new GameplayChange(GameplaySetting.PLAY_INTRO_ON_LAUNCH, true));

        // Move focus down before switching sub-tab -> Right switches to UI and resets focus/hover to 0/-1.
        controller.handleKeyDown(SettingsOverlayKey.DOWN);
        assertThat(controller.snapshot().focusedGameplayRowIndex()).isEqualTo(1);
        controller.handleKeyDown(SettingsOverlayKey.RIGHT);
        assertThat(controller.snapshot().activeTab()).isEqualTo(SettingsTab.GAMEPLAY);
        assertThat(controller.snapshot().activeGameplaySubTab()).isEqualTo(GameplaySubTab.UI);
        assertThat(controller.snapshot().focusedGameplayRowIndex()).isZero();
        assertThat(controller.snapshot().hoveredRowIndex()).isEqualTo(-1);
        assertThat(controller.snapshot().hoveredSubTabIndex()).isEqualTo(-1);
        assertThat(controller.snapshot().gameplayOptions())
                .containsExactly(
                        new GameplayOption(GameplaySetting.TOOLBAR_INTERLACE, true),
                        new GameplayOption(GameplaySetting.TOOLBAR_PAGE_SCROLL, true),
                        new GameplayOption(GameplaySetting.SCREEN_FADES, true));

        // Toggle each UI row independently via keyboard and pointer.
        controller.handleKeyDown(SettingsOverlayKey.CONFIRM);
        assertThat(events.getLast()).isEqualTo(new GameplayChange(GameplaySetting.TOOLBAR_INTERLACE, false));
        assertThat(controller.snapshot().gameplayOptions())
                .containsExactly(
                        new GameplayOption(GameplaySetting.TOOLBAR_INTERLACE, false),
                        new GameplayOption(GameplaySetting.TOOLBAR_PAGE_SCROLL, true),
                        new GameplayOption(GameplaySetting.SCREEN_FADES, true));

        var uiLayout = SettingsOverlayLayout.compute(1000, 700, 3, GameplaySubTab.values().length);
        click(
                controller,
                uiLayout.rows().get(1).rowBounds().centreX(),
                uiLayout.rows().get(1).rowBounds().centreY());
        assertThat(controller.snapshot().focusedGameplayRowIndex()).isEqualTo(1);
        assertThat(events.getLast()).isEqualTo(new GameplayChange(GameplaySetting.TOOLBAR_PAGE_SCROLL, false));

        click(
                controller,
                uiLayout.rows().get(2).rowBounds().centreX(),
                uiLayout.rows().get(2).rowBounds().centreY());
        assertThat(controller.snapshot().focusedGameplayRowIndex()).isEqualTo(2);
        assertThat(events.getLast()).isEqualTo(new GameplayChange(GameplaySetting.SCREEN_FADES, false));
        assertThat(controller.snapshot().gameplayOptions())
                .containsExactly(
                        new GameplayOption(GameplaySetting.TOOLBAR_INTERLACE, false),
                        new GameplayOption(GameplaySetting.TOOLBAR_PAGE_SCROLL, false),
                        new GameplayOption(GameplaySetting.SCREEN_FADES, false));

        // Clicking the already-active UI sub-tab preserves the current keyboard row focus.
        OverlayRect uiSubTab = uiLayout.subTabs().get(1).bounds();
        click(controller, uiSubTab.centreX(), uiSubTab.centreY());
        assertThat(controller.snapshot().activeGameplaySubTab()).isEqualTo(GameplaySubTab.UI);
        assertThat(controller.snapshot().focusedGameplayRowIndex()).isEqualTo(2);

        // Pointer hover and click on General sub-tab switches back cleanly and resets focus/hover.
        OverlayRect generalSubTab = uiLayout.subTabs().getFirst().bounds();
        controller.observePointer(0, true, generalSubTab.centreX(), generalSubTab.centreY(), 1000, 700);
        assertThat(controller.snapshot().hoveredSubTabIndex()).isZero();
        click(controller, generalSubTab.centreX(), generalSubTab.centreY());
        assertThat(controller.snapshot().activeGameplaySubTab()).isEqualTo(GameplaySubTab.GENERAL);
        assertThat(controller.snapshot().focusedGameplayRowIndex()).isZero();
        assertThat(controller.snapshot().hoveredRowIndex()).isEqualTo(-1);

        // Tab cycles top tabs (Gameplay -> Graphics -> Audio -> Language -> Gameplay), and Left wraps General -> UI.
        controller.handleKeyDown(SettingsOverlayKey.NEXT_TAB);
        assertThat(controller.snapshot().activeTab()).isEqualTo(SettingsTab.GRAPHICS);
        controller.handleKeyDown(SettingsOverlayKey.NEXT_TAB);
        assertThat(controller.snapshot().activeTab()).isEqualTo(SettingsTab.AUDIO);
        controller.handleKeyDown(SettingsOverlayKey.NEXT_TAB);
        assertThat(controller.snapshot().activeTab()).isEqualTo(SettingsTab.LANGUAGE);
        controller.handleKeyDown(SettingsOverlayKey.NEXT_TAB);
        assertThat(controller.snapshot().activeTab()).isEqualTo(SettingsTab.GAMEPLAY);
        controller.handleKeyDown(SettingsOverlayKey.LEFT);
        assertThat(controller.snapshot().activeGameplaySubTab()).isEqualTo(GameplaySubTab.UI);

        // Silent sync updates all 5 flags without firing callback.
        int count = events.size();
        controller.syncGameplaySettings(new GameplaySettingsState(false, true, false, true, false));
        assertThat(events).hasSize(count);
        assertThat(controller.snapshot().gameplayOptions())
                .containsExactly(
                        new GameplayOption(GameplaySetting.TOOLBAR_INTERLACE, false),
                        new GameplayOption(GameplaySetting.TOOLBAR_PAGE_SCROLL, true),
                        new GameplayOption(GameplaySetting.SCREEN_FADES, false));
        controller.handleKeyDown(SettingsOverlayKey.LEFT);
        assertThat(controller.snapshot().gameplayOptions())
                .containsExactly(
                        new GameplayOption(GameplaySetting.PLAY_INTRO_ON_LAUNCH, false),
                        new GameplayOption(GameplaySetting.CLASSIC_HERO_TRANSITION, true));
    }

    @Test
    @DisplayName(
            "Audio tab handles all 5 rows: Up/Down focus, Left/Right adjustment, Confirm toggle/step, pointer steppers/pills, silent sync, and invalid variant guards")
    void audioTabHandlesTogglesVolumesFormatAndSync() {
        var events = new ArrayList<AudioChange>();
        var initial = new AudioSettingsState(false, 80, 63, MusicFormat.MOD, true);
        var controller = SettingsOverlayController.builder(
                        new DefaultScalingFilterCatalogue(), ScalingMode.NEAREST, _ -> {})
                .initialAudioState(initial)
                .audioChangeHandler(events::add)
                .build();

        controller.handleKeyDown(SettingsOverlayKey.TOGGLE_OVERLAY);
        controller.handleKeyDown(SettingsOverlayKey.NEXT_TAB);
        controller.handleKeyDown(SettingsOverlayKey.NEXT_TAB);
        assertThat(controller.snapshot().activeTab()).isEqualTo(SettingsTab.AUDIO);
        assertThat(controller.snapshot().focusedAudioRowIndex()).isZero();
        assertThat(controller.snapshot().audioOptions())
                .containsExactly(
                        new AudioOption.Toggle(AudioSetting.MUTE_AUDIO, false),
                        new AudioOption.Volume(AudioSetting.MUSIC_VOLUME, 80, false),
                        new AudioOption.Volume(AudioSetting.EFFECTS_VOLUME, 63, false),
                        new AudioOption.Format(AudioSetting.MUSIC_FORMAT, MusicFormat.MOD),
                        new AudioOption.Toggle(AudioSetting.MUSIC_DSP, true));

        // Up/Down moves focus across all 5 rows without emitting changes.
        controller.handleKeyDown(SettingsOverlayKey.DOWN);
        assertThat(controller.snapshot().focusedAudioRowIndex()).isEqualTo(1);
        controller.handleKeyDown(SettingsOverlayKey.UP);
        controller.handleKeyDown(SettingsOverlayKey.UP);
        assertThat(controller.snapshot().focusedAudioRowIndex()).isEqualTo(4);
        controller.handleKeyDown(SettingsOverlayKey.DOWN);
        assertThat(controller.snapshot().focusedAudioRowIndex()).isZero();
        assertThat(events).isEmpty();

        // Confirm toggles checkbox row 0 (MUTE_AUDIO); Left/Right sets checkbox explicitly without redundant events.
        controller.handleKeyDown(SettingsOverlayKey.CONFIRM);
        assertThat(events).containsExactly(new AudioChange.Toggle(AudioSetting.MUTE_AUDIO, true));
        controller.handleKeyDown(SettingsOverlayKey.RIGHT);
        assertThat(events).hasSize(1);
        controller.handleKeyDown(SettingsOverlayKey.LEFT);
        assertThat(events).hasSize(2);
        assertThat(events.getLast()).isEqualTo(new AudioChange.Toggle(AudioSetting.MUTE_AUDIO, false));

        // Move to EFFECTS_VOLUME (row 2, starts at 63%): Left -> 58%, Right -> 63%.
        controller.handleKeyDown(SettingsOverlayKey.DOWN);
        controller.handleKeyDown(SettingsOverlayKey.DOWN);
        assertThat(controller.snapshot().focusedAudioRowIndex()).isEqualTo(2);
        controller.handleKeyDown(SettingsOverlayKey.LEFT);
        assertThat(events.getLast()).isEqualTo(new AudioChange.Volume(AudioSetting.EFFECTS_VOLUME, 58));
        controller.handleKeyDown(SettingsOverlayKey.RIGHT);
        assertThat(events.getLast()).isEqualTo(new AudioChange.Volume(AudioSetting.EFFECTS_VOLUME, 63));

        // Confirm on MUSIC_VOLUME (row 1) at 100% wraps to 0%.
        controller.handleKeyDown(SettingsOverlayKey.UP);
        var layout = SettingsOverlayLayout.compute(1000, 700, 5, false);
        OverlayRect musicRow = layout.rows().get(1).rowBounds();
        var stepper = SettingsOverlayLayout.stepperControls(musicRow);
        click(
                controller,
                stepper.barTrack().x() + stepper.barTrack().width() - 1.0,
                stepper.barTrack().centreY());
        assertThat(events.getLast()).isEqualTo(new AudioChange.Volume(AudioSetting.MUSIC_VOLUME, 100));
        controller.handleKeyDown(SettingsOverlayKey.CONFIRM);
        assertThat(events.getLast()).isEqualTo(new AudioChange.Volume(AudioSetting.MUSIC_VOLUME, 0));

        // Pointer minus/plus buttons clamp at 0 and 100.
        int sizeBeforeClamp = events.size();
        click(controller, stepper.minusButton().centreX(), stepper.minusButton().centreY());
        assertThat(events).hasSize(sizeBeforeClamp);
        click(controller, stepper.plusButton().centreX(), stepper.plusButton().centreY());
        assertThat(events.getLast()).isEqualTo(new AudioChange.Volume(AudioSetting.MUSIC_VOLUME, 5));

        // Bar track click near 50% snaps to nearest 5% (50).
        click(controller, stepper.barTrack().centreX(), stepper.barTrack().centreY());
        assertThat(events.getLast()).isEqualTo(new AudioChange.Volume(AudioSetting.MUSIC_VOLUME, 50));

        // Music format pill buttons (row 3) switch MOD -> FM and ignore redundant clicks.
        OverlayRect formatRow = layout.rows().get(3).rowBounds();
        var formatCtrl = SettingsOverlayLayout.formatControls(formatRow);
        int sizeBeforeFormat = events.size();
        click(
                controller,
                formatCtrl.modButton().centreX(),
                formatCtrl.modButton().centreY());
        assertThat(events).hasSize(sizeBeforeFormat);
        click(controller, formatCtrl.fmButton().centreX(), formatCtrl.fmButton().centreY());
        assertThat(events.getLast()).isEqualTo(new AudioChange.MusicFormatSelected(MusicFormat.FM));

        // Left/Right on MUSIC_FORMAT selects MOD/FM explicitly.
        controller.handleKeyDown(SettingsOverlayKey.LEFT);
        assertThat(events.getLast()).isEqualTo(new AudioChange.MusicFormatSelected(MusicFormat.MOD));
        controller.handleKeyDown(SettingsOverlayKey.RIGHT);
        assertThat(events.getLast()).isEqualTo(new AudioChange.MusicFormatSelected(MusicFormat.FM));

        // Switching from hovered Audio row 4 to Gameplay (2 rows) clears hover so Confirm toggles row 0 safely.
        OverlayRect dspRow = layout.rows().get(4).rowBounds();
        controller.observePointer(0, true, dspRow.centreX(), dspRow.centreY(), 1000, 700);
        assertThat(controller.snapshot().hoveredRowIndex()).isEqualTo(4);
        // Keyboard Up on Audio clears stale hover so Confirm adjusts focused row 2 (EFFECTS_VOLUME) instead of DSP.
        controller.handleKeyDown(SettingsOverlayKey.UP);
        assertThat(controller.snapshot().hoveredRowIndex()).isEqualTo(-1);
        assertThat(controller.snapshot().focusedAudioRowIndex()).isEqualTo(2);
        controller.handleKeyDown(SettingsOverlayKey.CONFIRM);
        assertThat(events.getLast()).isEqualTo(new AudioChange.Volume(AudioSetting.EFFECTS_VOLUME, 68));
        // Re-hover Audio row 4 and switch to Gameplay (2 rows) -> hover clears cleanly before Confirm.
        controller.observePointer(0, true, dspRow.centreX(), dspRow.centreY(), 1000, 700);
        assertThat(controller.snapshot().hoveredRowIndex()).isEqualTo(4);
        controller.handleKeyDown(SettingsOverlayKey.NEXT_TAB);
        controller.handleKeyDown(SettingsOverlayKey.NEXT_TAB);
        assertThat(controller.snapshot().activeTab()).isEqualTo(SettingsTab.GAMEPLAY);
        assertThat(controller.snapshot().hoveredRowIndex()).isEqualTo(-1);
        assertThat(controller.snapshot().focusedGameplayRowIndex()).isZero();
        controller.handleKeyDown(SettingsOverlayKey.CONFIRM);
        assertThat(controller.snapshot().gameplayOptions().getFirst().enabled()).isTrue();

        // Sync updates all 5 audio rows without firing callback.
        int eventCount = events.size();
        var synced = new AudioSettingsState(true, 25, 90, MusicFormat.MOD, false);
        controller.syncAudioSettings(synced);
        assertThat(events).hasSize(eventCount);
        assertThat(controller.snapshot().audioOptions())
                .containsExactly(
                        new AudioOption.Toggle(AudioSetting.MUTE_AUDIO, true),
                        new AudioOption.Volume(AudioSetting.MUSIC_VOLUME, 25, true),
                        new AudioOption.Volume(AudioSetting.EFFECTS_VOLUME, 90, true),
                        new AudioOption.Format(AudioSetting.MUSIC_FORMAT, MusicFormat.MOD),
                        new AudioOption.Toggle(AudioSetting.MUSIC_DSP, false));

        // Mismatched AudioOption / AudioChange variants are rejected at construction time.
        assertThatIllegalArgumentException().isThrownBy(() -> new AudioOption.Toggle(AudioSetting.MUSIC_VOLUME, true));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new AudioOption.Volume(AudioSetting.MUTE_AUDIO, 50, false));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new AudioOption.Format(AudioSetting.MUSIC_DSP, MusicFormat.MOD));
        assertThatIllegalArgumentException().isThrownBy(() -> new AudioChange.Toggle(AudioSetting.MUSIC_FORMAT, true));
        assertThatIllegalArgumentException().isThrownBy(() -> new AudioChange.Volume(AudioSetting.MUSIC_DSP, 50));
    }

    private static void click(SettingsOverlayController controller, double x, double y) {
        controller.observePointer(0, true, x, y, 1000, 700);
        controller.observePointer(PointerButtons.LEFT_BUTTON_BIT, true, x, y, 1000, 700);
        controller.observePointer(0, true, x, y, 1000, 700);
    }

    @Test
    @DisplayName("SettingsOverlayController builder applies defaults and rejects null required or optional inputs")
    void builderAppliesDefaultsAndRejectsNullInputs() {
        var catalogue = new DefaultScalingFilterCatalogue();
        var controller = SettingsOverlayController.builder(catalogue, ScalingMode.NEAREST, _ -> {})
                .build();
        assertThat(controller.activeMode()).isEqualTo(ScalingMode.NEAREST);
        assertThat(controller.snapshot().activeLanguage()).isEqualTo("en");
        assertThat(controller.snapshot().languageOptions()).hasSize(LanguageOption.DEFAULTS.size());

        assertThatNullPointerException()
                .isThrownBy(() -> SettingsOverlayController.builder(null, ScalingMode.NEAREST, _ -> {}));
        assertThatNullPointerException()
                .isThrownBy(() -> SettingsOverlayController.builder(catalogue, ScalingMode.NEAREST, _ -> {})
                        .textCatalogue(null));
    }

    private static TextCatalogue singleOverrideCatalogue(String locale, Map<TextKey, String> overrides) {
        TextCatalogue fallback = TextCatalogue.keyEcho();
        return new TextCatalogue() {
            @Override
            public String locale() {
                return locale;
            }

            @Override
            public String get(TextKey key) {
                return overrides.getOrDefault(key, fallback.get(key));
            }

            @Override
            public List<String> getLines(TextKey key) {
                return List.of(get(key));
            }

            @Override
            public String format(TextKey key, Map<String, ?> arguments) {
                return fallback.format(key, arguments);
            }

            @Override
            public List<String> formatLines(TextKey key, Map<String, ?> arguments) {
                return fallback.formatLines(key, arguments);
            }

            @Override
            public String formatPlural(
                    TextKey singularKey, TextKey pluralKey, long count, Map<String, ?> extraArguments) {
                return fallback.formatPlural(singularKey, pluralKey, count, extraArguments);
            }

            @Override
            public String format(LocalisedText text) {
                return fallback.format(text);
            }

            @Override
            public List<String> formatLines(LocalisedText text) {
                return fallback.formatLines(text);
            }

            @Override
            public String uniqueCharacters() {
                return fallback.uniqueCharacters();
            }
        };
    }
}
