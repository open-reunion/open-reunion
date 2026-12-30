package org.openreunion.desktop.settings;

import static org.assertj.core.api.Assertions.assertThat;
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
import org.openreunion.preferences.ScalingMode;
import org.openreunion.ui.input.PointerButtons;

class SettingsOverlayControllerTest {

    @Test
    @DisplayName("F12 toggles overlay on Graphics tab synced to active sub-tab, and Esc or Close dismisses cleanly")
    void togglesOpenSyncedToActiveSubTabAndClosesOnEscOrCloseButton() {
        var selected = new ArrayList<ScalingMode>();
        var controller = SettingsOverlayController.builder(
                        new DefaultScalingFilterCatalogue(), ScalingMode.CRT_GRILLE, selected::add)
                .build();

        assertThat(controller.isOpen()).isFalse();
        assertThat(controller.handleKeyDown(SettingsOverlayKey.TOGGLE_OVERLAY)).isTrue();
        assertThat(controller.isOpen()).isTrue();

        SettingsOverlaySnapshot snap = controller.snapshot();
        assertThat(snap.activeTab()).isEqualTo(SettingsTab.GRAPHICS);
        assertThat(snap.activeSubTab()).isEqualTo(ScalingCategory.HIGH_END);
        assertThat(snap.activeMode()).isEqualTo(ScalingMode.CRT_GRILLE);
        assertThat(snap.visibleOptions()).hasSize(6);

        assertThat(controller.handleKeyDown(SettingsOverlayKey.CLOSE)).isTrue();
        assertThat(controller.isOpen()).isFalse();

        // Re-open, then dismiss via Close button click (press-release gated).
        assertThat(controller.handleKeyDown(SettingsOverlayKey.TOGGLE_OVERLAY)).isTrue();
        assertThat(controller.isOpen()).isTrue();
        var layout = SettingsOverlayLayout.compute(
                1000, 700, controller.snapshot().visibleOptions().size());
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
        assertThat(controller.snapshot().activeTab()).isEqualTo(SettingsTab.GRAPHICS);
        assertThat(controller.snapshot().activeLanguage()).isEqualTo("en");
        assertThat(controller.snapshot().languageOptions()).hasSize(2);

        // Press-release gated click on top-level LANGUAGE tab switches cleanly without firing language handler.
        var graphicsLayout = SettingsOverlayLayout.compute(1000, 700, 5, true);
        OverlayRect languageTab = graphicsLayout.topTabs().get(2).bounds();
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

        // Left on Language tab moves to Gameplay, Left again moves back to Graphics; Tab cycles forward across all 3.
        controller.handleKeyDown(SettingsOverlayKey.LEFT);
        assertThat(controller.snapshot().activeTab()).isEqualTo(SettingsTab.GAMEPLAY);
        controller.handleKeyDown(SettingsOverlayKey.LEFT);
        assertThat(controller.snapshot().activeTab()).isEqualTo(SettingsTab.GRAPHICS);
        controller.handleKeyDown(SettingsOverlayKey.NEXT_TAB);
        assertThat(controller.snapshot().activeTab()).isEqualTo(SettingsTab.GAMEPLAY);
        controller.handleKeyDown(SettingsOverlayKey.NEXT_TAB);
        assertThat(controller.snapshot().activeTab()).isEqualTo(SettingsTab.LANGUAGE);
        controller.handleKeyDown(SettingsOverlayKey.NEXT_TAB);
        assertThat(controller.snapshot().activeTab()).isEqualTo(SettingsTab.GRAPHICS);
        assertThat(selectedModes).isEmpty();
    }

    @Test
    @DisplayName(
            "Gameplay tab moves checkbox focus with Up/Down without toggling and toggles via Enter or pointer click")
    void gameplayTabFocusesWithArrowsAndTogglesOnConfirmOrClick() {
        var events = new ArrayList<String>();
        var controller = SettingsOverlayController.builder(
                        new DefaultScalingFilterCatalogue(), ScalingMode.NEAREST, _ -> {})
                .initialClassicHeroTransition(true)
                .initialPlayIntroOnLaunch(false)
                .gameplayToggleHandler((setting, enabled) -> events.add(setting.name() + "=" + enabled))
                .build();

        controller.handleKeyDown(SettingsOverlayKey.TOGGLE_OVERLAY);
        controller.handleKeyDown(SettingsOverlayKey.NEXT_TAB);
        assertThat(controller.snapshot().activeTab()).isEqualTo(SettingsTab.GAMEPLAY);
        assertThat(controller.snapshot().focusedGameplayRowIndex()).isZero();
        assertThat(controller.snapshot().gameplayOptions())
                .containsExactly(
                        new GameplayToggleOption(GameplaySetting.CLASSIC_HERO_TRANSITION, true),
                        new GameplayToggleOption(GameplaySetting.PLAY_INTRO_ON_LAUNCH, false));

        // Up/Down moves focus cleanly without firing toggle callback.
        controller.handleKeyDown(SettingsOverlayKey.DOWN);
        assertThat(controller.snapshot().focusedGameplayRowIndex()).isEqualTo(1);
        assertThat(events).isEmpty();
        controller.handleKeyDown(SettingsOverlayKey.DOWN);
        assertThat(controller.snapshot().focusedGameplayRowIndex()).isZero();
        controller.handleKeyDown(SettingsOverlayKey.UP);
        assertThat(controller.snapshot().focusedGameplayRowIndex()).isEqualTo(1);
        assertThat(events).isEmpty();

        // Confirm toggles focused row (PLAY_INTRO_ON_LAUNCH -> true).
        controller.handleKeyDown(SettingsOverlayKey.CONFIRM);
        assertThat(events).containsExactly("PLAY_INTRO_ON_LAUNCH=true");
        assertThat(controller.snapshot().gameplayOptions().get(1).enabled()).isTrue();

        // Pointer click toggles CLASSIC_HERO_TRANSITION -> false.
        var gameplayLayout = SettingsOverlayLayout.compute(1000, 700, 2, false);
        OverlayRect classicRow = gameplayLayout.rows().getFirst().rowBounds();
        controller.observePointer(0, true, classicRow.centreX(), classicRow.centreY(), 1000, 700);
        controller.observePointer(
                PointerButtons.LEFT_BUTTON_BIT, true, classicRow.centreX(), classicRow.centreY(), 1000, 700);
        assertThat(events).containsExactly("PLAY_INTRO_ON_LAUNCH=true", "CLASSIC_HERO_TRANSITION=false");
        assertThat(controller.snapshot().gameplayOptions())
                .containsExactly(
                        new GameplayToggleOption(GameplaySetting.CLASSIC_HERO_TRANSITION, false),
                        new GameplayToggleOption(GameplaySetting.PLAY_INTRO_ON_LAUNCH, true));

        // Sync updates checkboxes without firing callback.
        controller.syncGameplaySettings(true, false);
        assertThat(events).hasSize(2);
        assertThat(controller.snapshot().gameplayOptions())
                .containsExactly(
                        new GameplayToggleOption(GameplaySetting.CLASSIC_HERO_TRANSITION, true),
                        new GameplayToggleOption(GameplaySetting.PLAY_INTRO_ON_LAUNCH, false));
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
