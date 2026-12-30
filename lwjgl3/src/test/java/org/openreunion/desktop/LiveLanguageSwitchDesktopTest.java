package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.badlogic.gdx.Input;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.platform.DirectoryChoice;
import org.openreunion.desktop.settings.SettingsTab;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.i18n.TextCatalogueLoader;
import org.openreunion.io.preferences.PreferencesLoadReport;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.preferences.PreferencesWriter;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.model.HeroId;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.PendingNoticeView;

class LiveLanguageSwitchDesktopTest {

    @Test
    @DisplayName(
            "F12 Language tab live-switches between English (Open Reunion) and English (Classic) without restart and persists language")
    void switchesLanguageLiveAndPersistsPreference(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var saved = new ArrayList<ApplicationPreferences>();
        var persistence = new PreferencesPersistence() {
            private ApplicationPreferences current = ApplicationPreferences.defaults();

            @Override
            public ApplicationPreferences load() {
                return current;
            }

            @Override
            public void save(ApplicationPreferences preferences) {
                current = preferences;
                saved.add(preferences);
            }
        };
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                42L,
                new FileSaveStorage(tempDir));
        assertThat(session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenNewGameSetup()))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.AdvanceFromNewGameSetup()))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.SelectHero(HeroId.HERO_ONE)))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        var app = DesktopApplication.forTesting(session, ApplicationPreferences.defaults(), persistence);
        try {
            var active = (CampaignView.Active) session.projection().campaign();
            var hospitalNotice = new PendingNoticeView.CivilNotice(
                    "civ-hosp", "amnesty.p5", "HOSPITAL", LocalisedText.plain("HOSPITAL tier 1"), false);

            assertThat(app.uiState().textCatalogue().locale()).isEqualTo("en");
            assertThat(DesktopModalRenderer.formatNoticeModalLines(
                            app.mediaRoles(),
                            null,
                            catalogue,
                            active,
                            hospitalNotice,
                            app.uiState().textCatalogue()))
                    .containsExactly(
                            "Poor sanitation threatens health;",
                            "construct a hospital at",
                            "Amnesty system, planet New Earth");

            // Open F12 Settings, switch to Language tab via Tab, and press Down to pick en-classic live.
            app.processKeyDown(Input.Keys.F12, false);
            assertThat(app.settingsOverlayForTesting().isOpen()).isTrue();
            app.processKeyDown(Input.Keys.TAB, false);
            app.processKeyDown(Input.Keys.TAB, false);
            app.processKeyDown(Input.Keys.TAB, false);
            assertThat(app.settingsOverlayForTesting().snapshot().activeTab()).isEqualTo(SettingsTab.LANGUAGE);

            app.processKeyDown(Input.Keys.DOWN, false);
            assertThat(app.uiState().textCatalogue().locale()).isEqualTo("en-classic");
            assertThat(app.settingsOverlayForTesting().snapshot().activeLanguage())
                    .isEqualTo("en-classic");
            assertThat(app.settingsOverlayForTesting().snapshot().activeLanguageDisplayName())
                    .isEqualTo("English (Classic)");
            assertThat(saved).isNotEmpty();
            assertThat(saved.getLast().language()).isEqualTo("en-classic");
            assertThat(app.uiState().hireAcceptanceReply()).isEqualTo("OK, I will work for you.");
            assertThat(DesktopModalRenderer.formatNoticeModalLines(
                            app.mediaRoles(),
                            null,
                            catalogue,
                            active,
                            hospitalNotice,
                            app.uiState().textCatalogue()))
                    .containsExactly(
                            "Due to sanitary conditions you need", "a hospital on", "Amnesty system, planet New Earth");

            // Press Up to switch back to en live without restart.
            app.processKeyDown(Input.Keys.UP, false);
            assertThat(app.uiState().textCatalogue().locale()).isEqualTo("en");
            assertThat(app.settingsOverlayForTesting().snapshot().activeLanguageDisplayName())
                    .isEqualTo("English (Open Reunion)");
            assertThat(saved.getLast().language()).isEqualTo("en");
            assertThat(app.uiState().hireAcceptanceReply()).isEqualTo("Gladly. I accept the position.");
            assertThat(DesktopModalRenderer.formatNoticeModalLines(
                            app.mediaRoles(),
                            null,
                            catalogue,
                            active,
                            hospitalNotice,
                            app.uiState().textCatalogue()))
                    .containsExactly(
                            "Poor sanitation threatens health;",
                            "construct a hospital at",
                            "Amnesty system, planet New Earth");
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Live language switching updates in-memory TextCatalogue without overwriting an untrusted preferences file")
    void switchesLanguageInMemoryWithoutSavingWhenPreferencesUntrusted(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var saved = new ArrayList<ApplicationPreferences>();
        var persistence = new PreferencesPersistence() {
            @Override
            public ApplicationPreferences load() {
                return ApplicationPreferences.defaults();
            }

            @Override
            public void save(ApplicationPreferences preferences) {
                saved.add(preferences);
            }
        };
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                43L,
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.builder(session, ApplicationPreferences.defaults(), persistence)
                .preferencesWriter(PreferencesWriter.preservedReadOnly())
                .initialStatusBanner("untrusted")
                .directoryChooser((_, _) -> new DirectoryChoice.Cancelled())
                .pollSystemPointer(true)
                .autoPlayIntroOnFirstLaunch(false)
                .build();
        try {
            app.processKeyDown(Input.Keys.F12, false);
            app.processKeyDown(Input.Keys.TAB, false);
            app.processKeyDown(Input.Keys.TAB, false);
            app.processKeyDown(Input.Keys.TAB, false);
            app.processKeyDown(Input.Keys.DOWN, false);
            assertThat(app.uiState().textCatalogue().locale()).isEqualTo("en-classic");
            assertThat(saved).isEmpty();
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName("Live switch to English (Classic) persists through PreferencesStore and reloads cleanly on restart")
    void persistsClassicEnglishThroughPreferencesStoreAcrossRestart(@TempDir Path tempDir) {
        var store = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                44L,
                new FileSaveStorage(tempDir));

        PreferencesLoadReport initial = DesktopLauncher.loadBasePreferences(store);
        assertThat(initial.writer().isWritable()).isTrue();
        assertThat(initial.preferences().language()).isEqualTo("en");

        var app = DesktopApplication.launcherBuilder(session, initial)
                .textCatalogue(TextCatalogueLoader.loadForLocaleOrFallback(
                        initial.preferences().language()))
                .build();
        try {
            app.processKeyDown(Input.Keys.F12, false);
            app.processKeyDown(Input.Keys.TAB, false);
            app.processKeyDown(Input.Keys.TAB, false);
            app.processKeyDown(Input.Keys.TAB, false);
            app.processKeyDown(Input.Keys.DOWN, false);
            assertThat(app.uiState().textCatalogue().locale()).isEqualTo("en-classic");
        } finally {
            app.dispose();
        }

        PreferencesLoadReport reloaded = DesktopLauncher.loadBasePreferences(store);
        assertThat(reloaded.writer().isWritable()).isTrue();
        assertThat(reloaded.warningBannerKey()).isEmpty();
        assertThat(reloaded.preferences().language()).isEqualTo("en-classic");

        var restartedApp = DesktopApplication.launcherBuilder(session, reloaded)
                .textCatalogue(TextCatalogueLoader.loadForLocaleOrFallback(
                        reloaded.preferences().language()))
                .build();
        try {
            assertThat(restartedApp.uiState().textCatalogue().locale()).isEqualTo("en-classic");
            assertThat(restartedApp.settingsOverlayForTesting().snapshot().activeLanguage())
                    .isEqualTo("en-classic");
            assertThat(restartedApp.settingsOverlayForTesting().snapshot().activeLanguageDisplayName())
                    .isEqualTo("English (Classic)");

            restartedApp.processKeyDown(Input.Keys.F12, false);
            restartedApp.processKeyDown(Input.Keys.TAB, false);
            restartedApp.processKeyDown(Input.Keys.TAB, false);
            restartedApp.processKeyDown(Input.Keys.TAB, false);
            restartedApp.processKeyDown(Input.Keys.UP, false);
            assertThat(restartedApp.uiState().textCatalogue().locale()).isEqualTo("en");
        } finally {
            restartedApp.dispose();
        }

        PreferencesLoadReport switchedBack = DesktopLauncher.loadBasePreferences(store);
        assertThat(switchedBack.writer().isWritable()).isTrue();
        assertThat(switchedBack.preferences().language()).isEqualTo("en");
    }

    @Test
    @DisplayName(
            "Live language switch invalidates cached presented frame key, bumps slot-label store version, and changes frame key across locales")
    void liveLanguageSwitchInvalidatesPresentedFrameCache(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                45L,
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            var projection = session.gateway().readProjection();
            app.seedPresentedFrameKeyForTesting(projection, List.of());
            assertThat(app.hasCachedPresentedFrameForTesting()).isTrue();
            Object englishKey = app.presentedFrameKeyForTesting(projection, List.of());
            long versionBefore = app.slotLabelStore().version();

            app.processKeyDown(Input.Keys.F12, false);
            app.processKeyDown(Input.Keys.TAB, false);
            app.processKeyDown(Input.Keys.TAB, false);
            app.processKeyDown(Input.Keys.TAB, false);
            app.processKeyDown(Input.Keys.DOWN, false);

            assertThat(app.uiState().textCatalogue().locale()).isEqualTo("en-classic");
            assertThat(app.hasCachedPresentedFrameForTesting()).isFalse();
            assertThat(app.slotLabelStore().version()).isGreaterThan(versionBefore);
            Object classicKey = app.presentedFrameKeyForTesting(projection, List.of());
            assertThat(classicKey).isNotEqualTo(englishKey);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "DesktopApplication convenience overloads honour non-default initial language matching SettingsOverlayController")
    void convenienceOverloadHonoursConfiguredLanguage(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                46L,
                new FileSaveStorage(tempDir));
        var prefs = ApplicationPreferences.defaults().withLanguage("en-classic");
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            assertThat(app.textCatalogue().locale()).isEqualTo("en-classic");
            assertThat(app.uiState().textCatalogue().locale()).isEqualTo("en-classic");
            assertThat(app.settingsOverlayForTesting().snapshot().activeLanguage())
                    .isEqualTo("en-classic");
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "DesktopApplication builder rejects null optional inputs and resolves default text catalogue lazily before chooser creation")
    void builderRejectsNullsAndResolvesTextCatalogueLazily(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                47L,
                new FileSaveStorage(tempDir));
        var prefs = ApplicationPreferences.defaults().withLanguage("en");
        var classicCatalogue = TextCatalogueLoader.loadForLocaleOrFallback("en-classic");
        var app = DesktopApplication.builder(session, prefs, PreferencesPersistence.ephemeral())
                .textCatalogue(classicCatalogue)
                .build();
        try {
            assertThat(app.textCatalogue().locale()).isEqualTo("en-classic");
            assertThat(app.uiState().textCatalogue().locale()).isEqualTo("en-classic");
        } finally {
            app.dispose();
        }

        assertThatNullPointerException()
                .isThrownBy(() -> DesktopApplication.builder(session, prefs, PreferencesPersistence.ephemeral())
                        .audioDeviceFactory(null));
        assertThatNullPointerException()
                .isThrownBy(() -> DesktopApplication.builder(session, prefs, PreferencesPersistence.ephemeral())
                        .sessionScalingOverride(null));
        assertThatNullPointerException()
                .isThrownBy(() -> DesktopApplication.builder(session, prefs, PreferencesPersistence.ephemeral())
                        .textCatalogue(null));
    }
}
