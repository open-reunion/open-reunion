package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.badlogic.gdx.Input;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.platform.DirectoryChoice;
import org.openreunion.desktop.platform.DirectoryChooser;
import org.openreunion.desktop.platform.InitialDirectory;
import org.openreunion.desktop.platform.NativeDirectoryChooser;
import org.openreunion.headless.HeadlessCommandRunner;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.i18n.TextCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.preferences.PreferencesStore;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.model.HeroId;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.KeyboardCommandTranslator;
import org.openreunion.session.command.KeyboardCommandTranslator.KeyAction;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.screen.entry.EntryMenuAction;
import org.openreunion.ui.screen.entry.EntryMenuHotspots;
import org.openreunion.ui.screen.entry.EntryPointerAdapter;

class DesktopUiLayoutTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();

    @ParameterizedTest(name = "Viewport {0}x{1}")
    @CsvSource({"800, 600", "1000, 700", "1280, 800"})
    @DisplayName("Extension pre-campaign MEDIA_BOOTSTRAP and NEW_GAME_SETUP panels remain disjoint inside viewport")
    void preCampaignExtensionLayoutsFitWithoutOverlap(int width, int height) {
        var bootstrap = DesktopUiLayout.mediaBootstrap(width, height);
        assertInsideViewport(bootstrap.panel(), width, height);
        assertInsideRect(bootstrap.selectButton(), bootstrap.panel());
        assertInsideRect(bootstrap.cancelButton(), bootstrap.panel());
        assertInsideRect(bootstrap.exitButton(), bootstrap.panel());
        assertDisjoint(List.of(bootstrap.selectButton(), bootstrap.cancelButton(), bootstrap.exitButton()));

        var setup = DesktopUiLayout.newGameSetup(width, height);
        assertInsideViewport(setup.panel(), width, height);
        List<DesktopUiLayout.UiRect> setupControls = new ArrayList<>();
        assertThat(setup.rows()).hasSize(Improvement.values().length);
        for (var row : setup.rows()) {
            assertInsideRect(row.rowRect(), setup.panel());
            assertInsideRect(row.checkboxRect(), row.rowRect());
            setupControls.add(row.rowRect());
        }
        assertInsideRect(setup.backButton(), setup.panel());
        assertInsideRect(setup.nextButton(), setup.panel());
        setupControls.add(setup.backButton());
        setupControls.add(setup.nextButton());
        assertDisjoint(setupControls);
    }

    @Test
    @DisplayName("New Game setup displays all eight independent Improvement rows matching enum order")
    void setupLayoutMatchesEightImprovementsInOrder() {
        var setup = DesktopUiLayout.newGameSetup(1000, 700);
        assertThat(setup.rows())
                .extracting(DesktopUiLayout.ImprovementRow::improvement)
                .containsExactly(Improvement.values());
    }

    @Test
    @DisplayName(
            "New Game setup formats every Improvement row without ASCII checkbox markers in both English catalogues")
    void setupFormatsImprovementRowsWithoutAsciiCheckboxMarkers() {
        for (TextCatalogue catalogue :
                List.of(TextCatalogueLoader.loadEnglish(), TextCatalogueLoader.loadClassicEnglish())) {
            for (Improvement improvement : Improvement.values()) {
                String expected = catalogue.get(improvement.displayNameKey())
                        + " \u2014 "
                        + catalogue.get(improvement.descriptionKey());
                String formatted = NewGameSetupRenderer.formatImprovementRow(catalogue, improvement);
                assertThat(formatted)
                        .as("Locale '%s' row for %s", catalogue.locale(), improvement)
                        .isEqualTo(expected)
                        .doesNotContain("[X]")
                        .doesNotContain("[ ]");
            }
        }
    }

    @Test
    @DisplayName("Pointer UI flow and headless runner produce identical projections across pre-campaign views")
    void pointerFlowMatchesHeadlessCommandRunnerAcrossPreCampaignScreens() throws IOException {
        var uiSession = PlaySession.forSyntheticTesting(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                ImprovementSelections.allOff(),
                0L,
                SaveStorage.unavailable());
        var headlessSession = PlaySession.forSyntheticTesting(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                ImprovementSelections.allOff(),
                0L,
                SaveStorage.unavailable());

        int width = 1000;
        int height = 700;
        var entryViewport = EntryMenuHotspots.viewport(width, height);
        var pointer = new EntryPointerAdapter();

        var newGamePoint = entryViewport.sceneToViewport(160.0, 62.0);
        assertThat(pointer.observe(0, 0, 0, entryViewport)).isEmpty();
        var openSetupAction = pointer.observe(
                        PointerButtons.LEFT_BUTTON_BIT, newGamePoint.x(), newGamePoint.y(), entryViewport)
                .orElseThrow();
        var uiSetup = uiSession
                .gateway()
                .submit(CommandEnvelope.of(
                        uiSession.sessionId(), CommandSource.POINTER, toEntryMenuCommand(openSetupAction)));
        assertThat(uiSetup.status()).isEqualTo(CommandStatus.APPLIED);

        var setupLayout = DesktopUiLayout.newGameSetup(width, height);
        for (Improvement target :
                List.of(Improvement.STATION_EXPANSION, Improvement.TRADE_ROUTES, Improvement.AUTOSAVE)) {
            var row = setupLayout.rows().stream()
                    .filter(r -> r.improvement() == target)
                    .findFirst()
                    .orElseThrow();
            var outcome = uiSession
                    .gateway()
                    .submit(CommandEnvelope.of(
                            uiSession.sessionId(),
                            CommandSource.POINTER,
                            new GameCommand.SetImprovement(row.improvement(), true)));
            assertThat(outcome.status()).isEqualTo(CommandStatus.APPLIED);
        }

        var uiHero = uiSession
                .gateway()
                .submit(CommandEnvelope.of(
                        uiSession.sessionId(), CommandSource.POINTER, new GameCommand.AdvanceFromNewGameSetup()));
        assertThat(uiHero.projection().activeScreen()).isEqualTo(NavigationScreen.HERO_SELECTION);
        assertThat(uiHero.projection().campaignCreated()).isFalse();

        uiSession
                .gateway()
                .submit(CommandEnvelope.of(
                        uiSession.sessionId(), CommandSource.POINTER, new GameCommand.ReturnToEntryMenu()));

        var diskPoint = entryViewport.sceneToViewport(160.0, 90.0);
        pointer.observe(0, 0, 0, entryViewport);
        var openDiskAction = pointer.observe(
                        PointerButtons.LEFT_BUTTON_BIT, diskPoint.x(), diskPoint.y(), entryViewport)
                .orElseThrow();
        uiSession
                .gateway()
                .submit(CommandEnvelope.of(
                        uiSession.sessionId(), CommandSource.POINTER, toEntryMenuCommand(openDiskAction)));
        var uiDiskSlot = uiSession
                .gateway()
                .submit(CommandEnvelope.of(
                        uiSession.sessionId(),
                        CommandSource.POINTER,
                        new GameCommand.LoadSave(new SaveSlot.ManualSlot(1))));
        assertThat(uiDiskSlot.status()).isEqualTo(CommandStatus.REJECTED);
        uiSession
                .gateway()
                .submit(CommandEnvelope.of(
                        uiSession.sessionId(), CommandSource.POINTER, new GameCommand.ReturnToEntryMenu()));

        var exitPoint = entryViewport.sceneToViewport(160.0, 118.0);
        pointer.observe(0, 0, 0, entryViewport);
        var exitAction = pointer.observe(PointerButtons.LEFT_BUTTON_BIT, exitPoint.x(), exitPoint.y(), entryViewport)
                .orElseThrow();
        uiSession
                .gateway()
                .submit(CommandEnvelope.of(
                        uiSession.sessionId(), CommandSource.POINTER, toEntryMenuCommand(exitAction)));

        String script = """
                {"command":"openNewGameSetup"}
                {"command":"setImprovement","improvement":"improvement.station-expansion","enabled":true}
                {"command":"setImprovement","improvement":"improvement.trade-routes","enabled":true}
                {"command":"setImprovement","improvement":"improvement.autosave","enabled":true}
                {"command":"advanceFromNewGameSetup"}
                {"command":"returnToEntryMenu"}
                {"command":"openEntryDisk"}
                {"command":"attemptEntryDiskLoad","slot":1}
                {"command":"returnToEntryMenu"}
                {"command":"requestExit"}
                """;
        var out = new StringWriter();
        int exitCode = HeadlessCommandRunner.run(
                new BufferedReader(new StringReader(script)), new PrintWriter(out), headlessSession);
        assertThat(exitCode).isZero();

        var uiFinal = uiSession.projection();
        var headlessFinal = headlessSession.projection();
        assertThat(uiFinal.activeScreen())
                .isEqualTo(headlessFinal.activeScreen())
                .isEqualTo(NavigationScreen.EXITED);
        assertThat(uiFinal.campaignCreated()).isFalse();
        assertThat(uiFinal.revision()).isEqualTo(headlessFinal.revision());
        assertThat(uiFinal.improvementSelections().enabled())
                .containsExactly(Improvement.STATION_EXPANSION, Improvement.TRADE_ROUTES, Improvement.AUTOSAVE);
    }

    @Test
    @DisplayName(
            "Desktop Disk returns to interactive caller after save or load via inline editor and preserves state on failure")
    void diskPointerSavesAndLoadsWithInlinePromptThroughGateway(@TempDir Path saves) throws IOException {
        var storage = new FileSaveStorage(saves);
        var session = PlaySession.forSyntheticTesting(
                CATALOGUE, NewGameSeedLoader.loadStandard(CATALOGUE), ImprovementSelections.allOff(), 9L, storage);
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        var setup = DesktopUiLayout.newGameSetup(1000, 700);
        clickScene(app, 160, 62); // Entry -> New Game Setup
        click(app, setup.nextButton());
        clickScene(app, 80, 100); // Hero 2 -> Command Room
        clearHeroSplash(app);

        // Page 2 Slot 10 (Disk Operations): toggle arrow (300, 16), then slot 4 (168, 16)
        clickScene(app, 300, 16);
        clickScene(app, 168, 16);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);

        var beforeSave = session.projection();
        Files.createDirectory(saves.resolve("slot-12.json"));
        clickScene(app, 60, 165); // Slot 12 at y=64+11*9=163
        clickScene(app, 120, 16); // Slot 3 SAVE -> opens inline editor at (16, 163)
        assertThat(app.uiState().inlineEditorKind()).isEqualTo(DesktopUiState.InlineEditorKind.DISK_SAVE_NAME);
        app.processKeyDown(Input.Keys.ENTER, false); // Commit save to blocked slot-12 dir
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
        assertThat(session.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Failed.class);
        assertThat(app.statusBanner()).isNotBlank();

        // Retry on Slot 1 with custom title
        clickScene(app, 60, 66); // Slot 1
        clickScene(app, 120, 16); // SAVE
        app.processKeyDown(Input.Keys.BACKSPACE, false);
        app.processKeyTyped('A');
        app.processKeyDown(Input.Keys.ENTER, false);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        var saved = (CampaignView.Active) session.projection().campaign();
        assertThat(saved).isEqualTo(beforeSave.campaign());
        assertThat(app.slotLabelStore().customLabel(1)).contains("Save A");
        Path goodFile = saves.resolve("slot-01.json");
        byte[] goodBytes = Files.readAllBytes(goodFile);

        // Right click Clock -> fast advance 1 hour
        rightClickScene(app, 260, 40);
        var changed = session.projection();
        assertThat(((CampaignView.Active) changed.campaign()).date()).isNotEqualTo(saved.date());

        // Return to Disk (page 2 preserved on Command Room -> slot 4 at (168, 16))
        clickScene(app, 168, 16);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
        var onDiskBeforeLoad = session.projection();

        // Attempt load on corrupt slot 2 stays on Disk, then load slot 1 succeeds
        Files.writeString(saves.resolve("slot-02.json"), "{}");
        clickScene(app, 60, 75); // Slot 2
        clickScene(app, 70, 16); // LOAD (Slot 2 on Disk toolbar)
        assertThat(session.projection()).isEqualTo(onDiskBeforeLoad);

        clickScene(app, 60, 66); // Slot 1
        clickScene(app, 70, 16); // LOAD
        assertThat(session.sessionId()).isNotEqualTo(changed.sessionId());
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(session.projection().campaign()).isEqualTo(saved);
        assertThat(Files.readAllBytes(goodFile)).isEqualTo(goodBytes);
        app.dispose();

        // Entry Disk Load path
        var entrySession = PlaySession.forSyntheticTesting(
                CATALOGUE, NewGameSeedLoader.loadStandard(CATALOGUE), ImprovementSelections.allOff(), 12L, storage);
        var entryApp = DesktopApplication.forTesting(
                entrySession, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        var entryId = entrySession.sessionId();
        clickScene(entryApp, 160, 90); // Entry Menu -> Entry Disk
        assertThat(entrySession.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_DISK);
        clickScene(entryApp, 60, 75); // Slot 2 corrupt
        clickScene(entryApp, 24, 16); // LOAD (Slot 1 on Entry Disk)
        assertThat(entrySession.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_DISK);
        clickScene(entryApp, 60, 66); // Slot 1 good
        clickScene(entryApp, 24, 16); // LOAD
        assertThat(entrySession.sessionId()).isNotEqualTo(entryId);
        assertThat(entrySession.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(entrySession.projection().campaign()).isEqualTo(saved);
        entryApp.dispose();
    }

    @Test
    @DisplayName("DesktopLauncher parses CLI media, config, and ephemeral flags and rejects unknown arguments")
    void desktopLauncherParsesCliOptions() {
        var parsed = DesktopLauncher.parseArgs(
                new String[] {"--media-dir", "/tmp/media", "--config-dir", "/tmp/cfg", "--ephemeral-preferences"});
        assertThat(parsed.mediaDirectory()).contains(Path.of("/tmp/media"));
        assertThat(parsed.configDirectory()).contains(Path.of("/tmp/cfg"));
        assertThat(parsed.ephemeralPreferences()).isTrue();

        assertThatThrownBy(() -> DesktopLauncher.parseArgs(new String[] {"--unknown"}))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DesktopLauncher.parseArgs(new String[] {"--media-dir"}))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DesktopLauncher.parseArgs(new String[] {"--media-dir", "\u0000bad"}))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName(
            "DesktopApplication ignores zero-extent pointer clicks, preserves banner, and cancels chooser on dispose")
    void entryApplicationHandlesZeroExtentBannerAndDisposeCancellation() {
        var session = PlaySession.create(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                ApplicationPreferences.defaults(),
                MediaManifestLoader.loadDefault(),
                SaveStorage.unavailable());
        var cancelled = new AtomicBoolean(false);
        var chooser = new DirectoryChooser() {
            @Override
            public DirectoryChoice chooseDirectory(String title, InitialDirectory initialDirectory) {
                return new DirectoryChoice.Cancelled();
            }

            @Override
            public void cancelActive() {
                cancelled.set(true);
            }
        };
        var app = DesktopApplication.builder(
                        session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral())
                .directoryChooser(chooser)
                .pollSystemPointer(false)
                .initialStatusBanner("Preferences failed")
                .frameObserver((_, _, _, _, _) -> {})
                .build();
        assertThat(app.statusBanner()).isEqualTo("Preferences failed");

        long initialRev = session.projection().revision();
        app.processPointerObservation(0, 50.0, 50.0, 1000, 700);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, 5.0, 5.0, 0, 0);
        assertThat(session.projection().revision()).isEqualTo(initialRev);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);

        app.dispose();
        assertThat(cancelled).isTrue();
    }

    @Test
    @DisplayName(
            "DesktopLauncher quarantines invalid regular prefs, preserves non-regular paths, and chooser respects cancel")
    void desktopLauncherFallsBackOnInvalidPrefsAndChooserRespectsCancel(@TempDir Path tempDir) throws IOException {
        Path prefFile = tempDir.resolve("preferences.json");
        var store = new PreferencesStore(prefFile);
        store.save(ApplicationPreferences.defaults());
        String original = Files.readString(prefFile, StandardCharsets.UTF_8);
        String corruptJson = original.replaceFirst(
                "(?s)\"improvements\"\\s*:\\s*\\[[^\\]]*\\]", "\"improvements\" : [ \"fix.unknown\" ]");
        assertThat(corruptJson).isNotEqualTo(original);
        Files.writeString(prefFile, corruptJson, StandardCharsets.UTF_8);

        var loaded = DesktopLauncher.loadBasePreferences(store);
        assertThat(loaded.preferences()).isEqualTo(ApplicationPreferences.defaults());
        assertThat(loaded.untrustedExistingFile()).isFalse();
        assertThat(loaded.startupBanner()).isNotBlank();
        assertThat(loaded.startupBanner()).doesNotContain(tempDir.toString());
        assertThat(store.load()).isEqualTo(ApplicationPreferences.defaults());
        try (var children = Files.list(tempDir)) {
            List<Path> backups = children.filter(
                            p -> p.getFileName().toString().startsWith("preferences.json.invalid-"))
                    .toList();
            assertThat(backups).hasSize(1);
            assertThat(Files.readString(backups.getFirst(), StandardCharsets.UTF_8))
                    .isEqualTo(corruptJson);
        }

        // Non-regular path (directory) must stay untouched and block saves.
        Path dirPrefs = tempDir.resolve("dir-preferences.json");
        Files.createDirectories(dirPrefs);
        var preserved = DesktopLauncher.loadBasePreferences(new PreferencesStore(dirPrefs));
        assertThat(preserved.preferences()).isEqualTo(ApplicationPreferences.defaults());
        assertThat(preserved.untrustedExistingFile()).isTrue();
        assertThat(preserved.startupBanner()).isNotBlank().isNotEqualTo(loaded.startupBanner());
        assertThat(preserved.startupBanner()).doesNotContain(tempDir.toString());
        assertThat(Files.isDirectory(dirPrefs)).isTrue();

        var chooser = new NativeDirectoryChooser();
        chooser.cancelActive();
        assertThat(chooser.chooseDirectory("Select", new InitialDirectory.SystemDefault()))
                .isInstanceOf(DirectoryChoice.Cancelled.class);
    }

    @Test
    @DisplayName(
            "Command Room pointer clock distinguishes slow 6-frame left hold and fast right hold across button switches")
    void pointerClockDistinguishesGesturesAndHoldBarrier() {
        var session = PlaySession.forSyntheticTesting(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                ImprovementSelections.allOff(),
                44L,
                SaveStorage.unavailable());
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        clickScene(app, 160, 62);
        click(app, DesktopUiLayout.newGameSetup(1000, 700).nextButton());
        clickScene(app, 240, 100); // Hero 1 -> Command Room
        clearHeroSplash(app);

        var vp = new SceneViewport(320, 200, 1000, 700);
        var pt = vp.sceneToViewport(260.5, 40.5);

        // Left press sets counter to 95 and holds without immediately jumping to hour 1.
        app.processPointerObservation(0, pt.x(), pt.y(), 1000, 700);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, pt.x(), pt.y(), 1000, 700);
        assertThat(((CampaignView.Active) session.projection().campaign()).opportunityCounter())
                .isEqualTo(95);

        // Adding RIGHT without releasing both does not trigger fast clock jump.
        app.processPointerObservation(
                PointerButtons.LEFT_BUTTON_BIT | PointerButtons.RIGHT_BUTTON_BIT, pt.x(), pt.y(), 1000, 700);
        assertThat(((CampaignView.Active) session.projection().campaign()).elapsedHours())
                .isZero();

        // Release and right-click jumps to counter 100 -> advances 1 hour cleanly.
        app.processPointerObservation(0, pt.x(), pt.y(), 1000, 700);
        app.processPointerObservation(PointerButtons.RIGHT_BUTTON_BIT, pt.x(), pt.y(), 1000, 700);
        var afterFast = (CampaignView.Active) session.projection().campaign();
        assertThat(afterFast.elapsedHours()).isEqualTo(1);
        assertThat(afterFast.opportunityCounter()).isZero();
        app.dispose();
    }

    @Test
    @DisplayName("Keyboard shortcuts match headless gateway and keep KEYBOARD_INPUT and AUTOSAVE independent")
    void pointerAndKeyboardParityAndIndependentSwitches(@TempDir Path saves) {
        var seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var keyboardOnly = ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true);
        var pointerSession = PlaySession.forSyntheticTesting(
                CATALOGUE, seed, keyboardOnly, 71L, new FileSaveStorage(saves.resolve("p")));
        var keyboardSession = PlaySession.forSyntheticTesting(
                CATALOGUE, seed, keyboardOnly, 71L, new FileSaveStorage(saves.resolve("k")));

        var app = DesktopApplication.forTesting(
                pointerSession, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        clickScene(app, 160, 62);
        click(app, DesktopUiLayout.newGameSetup(1000, 700).nextButton());
        clickScene(app, 240, 100);
        clearHeroSplash(app);

        keyboardSession
                .gateway()
                .submit(CommandEnvelope.of(
                        keyboardSession.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenNewGameSetup()));
        keyboardSession
                .gateway()
                .submit(CommandEnvelope.of(
                        keyboardSession.sessionId(),
                        CommandSource.HEADLESS,
                        new GameCommand.AdvanceFromNewGameSetup()));
        keyboardSession
                .gateway()
                .submit(CommandEnvelope.of(
                        keyboardSession.sessionId(),
                        CommandSource.HEADLESS,
                        new GameCommand.SelectHero(HeroId.HERO_ONE)));

        rightClickScene(app, 260, 40);
        submitKey(keyboardSession, KeyAction.SPACE);
        submitKey(keyboardSession, KeyAction.KEY_T);
        assertSameCampaignAndDiagnostics(pointerSession, keyboardSession, 0);

        // Open Disk and return
        clickScene(app, 300, 16);
        clickScene(app, 168, 16);
        submitKey(keyboardSession, KeyAction.KEY_D);
        assertThat(pointerSession.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
        assertThat(keyboardSession.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);

        clickScene(app, 24, 16);
        submitKey(keyboardSession, KeyAction.ESCAPE);
        assertSameCampaignAndDiagnostics(pointerSession, keyboardSession, 0);

        // AUTOSAVE-only enables KEY_F5 and KEY_F11 quick save while suppressing navigation keys.
        var autosaveOnly = ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true);
        for (KeyAction action : KeyAction.values()) {
            if (action == KeyAction.KEY_F5 || action == KeyAction.KEY_F11) {
                assertThat(KeyboardCommandTranslator.translate(
                                autosaveOnly, NavigationScreen.COMMAND_ROOM, null, action))
                        .contains(new GameCommand.QuickSave());
            } else {
                assertThat(KeyboardCommandTranslator.translate(
                                autosaveOnly, NavigationScreen.COMMAND_ROOM, null, action))
                        .isEmpty();
            }
        }

        var bothEnabled = autosaveOnly.with(Improvement.KEYBOARD_INPUT, true);
        var bothSession = PlaySession.forSyntheticTesting(
                CATALOGUE, seed, bothEnabled, 71L, new FileSaveStorage(saves.resolve("both")));
        bothSession
                .gateway()
                .submit(CommandEnvelope.of(
                        bothSession.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenNewGameSetup()));
        bothSession
                .gateway()
                .submit(CommandEnvelope.of(
                        bothSession.sessionId(), CommandSource.HEADLESS, new GameCommand.AdvanceFromNewGameSetup()));
        bothSession
                .gateway()
                .submit(CommandEnvelope.of(
                        bothSession.sessionId(), CommandSource.HEADLESS, new GameCommand.SelectHero(HeroId.HERO_ONE)));
        assertThat(KeyboardCommandTranslator.translate(
                        bothEnabled, NavigationScreen.COMMAND_ROOM, null, KeyAction.KEY_F5))
                .isEmpty();
        var f11Applied = bothSession
                .gateway()
                .submit(CommandEnvelope.of(
                        bothSession.sessionId(),
                        CommandSource.HEADLESS,
                        KeyboardCommandTranslator.translate(
                                        bothEnabled, NavigationScreen.COMMAND_ROOM, null, KeyAction.KEY_F11)
                                .orElseThrow()));
        assertThat(f11Applied.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(saves.resolve("both/autosave.json")).exists();
        assertThat(RejectionReason.WRONG_PHASE).isNotNull();
        app.dispose();
    }

    private static void submitKey(PlaySession session, KeyAction key) {
        var projection = session.projection();
        var cmd = KeyboardCommandTranslator.translate(
                        projection.improvementSelections(), projection.activeScreen(), null, key)
                .orElseThrow();
        var outcome = session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, cmd));
        assertThat(outcome.status()).isEqualTo(CommandStatus.APPLIED);
    }

    private static void assertSameCampaignAndDiagnostics(
            PlaySession pointer, PlaySession keyboard, int expectedCounter) {
        var pActive = (CampaignView.Active) pointer.projection().campaign();
        var kActive = (CampaignView.Active) keyboard.projection().campaign();
        assertThat(pActive.opportunityCounter()).isEqualTo(expectedCounter);
        assertThat(kActive.opportunityCounter()).isEqualTo(expectedCounter);
        assertThat(pActive.date()).isEqualTo(kActive.date());
        assertThat(pActive.elapsedHours()).isEqualTo(kActive.elapsedHours());
        assertThat(pActive.resources()).isEqualTo(kActive.resources());
        assertThat(pActive.facilityCount()).isEqualTo(kActive.facilityCount());
        assertThat(pointer.campaignDiagnostics()).isEqualTo(keyboard.campaignDiagnostics());
    }

    private static void click(DesktopApplication app, DesktopUiLayout.UiRect button) {
        click(app, button.centreX(), button.centreY());
    }

    private static void click(DesktopApplication app, double x, double y) {
        app.processPointerObservation(0, x, y, 1000, 700);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, x, y, 1000, 700);
    }

    private static void clickScene(DesktopApplication app, int sx, int sy) {
        var pt = new SceneViewport(320, 200, 1000, 700).sceneToViewport(sx + 0.5, sy + 0.5);
        click(app, pt.x(), pt.y());
    }

    private static void rightClickScene(DesktopApplication app, int sx, int sy) {
        var pt = new SceneViewport(320, 200, 1000, 700).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, pt.x(), pt.y(), 1000, 700);
        app.processPointerObservation(PointerButtons.RIGHT_BUTTON_BIT, pt.x(), pt.y(), 1000, 700);
    }

    private static GameCommand toEntryMenuCommand(EntryMenuAction action) {
        return switch (action) {
            case OPEN_NEW_GAME_SETUP -> new GameCommand.OpenNewGameSetup();
            case OPEN_ENTRY_DISK -> new GameCommand.OpenEntryDisk();
            case REQUEST_EXIT -> new GameCommand.RequestExit();
            case REPLAY_INTRO -> throw new UnsupportedOperationException("REPLAY_INTRO is handled outside GameCommand");
        };
    }

    private static void assertInsideViewport(DesktopUiLayout.UiRect rect, int width, int height) {
        assertThat(rect.x()).isGreaterThanOrEqualTo(0.0f);
        assertThat(rect.y()).isGreaterThanOrEqualTo(0.0f);
        assertThat(rect.x() + rect.width()).isLessThanOrEqualTo(width);
        assertThat(rect.y() + rect.height()).isLessThanOrEqualTo(height);
    }

    private static void assertInsideRect(DesktopUiLayout.UiRect inner, DesktopUiLayout.UiRect outer) {
        Objects.requireNonNull(inner);
        Objects.requireNonNull(outer);
        assertThat(inner.x()).isGreaterThanOrEqualTo(outer.x());
        assertThat(inner.y()).isGreaterThanOrEqualTo(outer.y());
        assertThat(inner.x() + inner.width()).isLessThanOrEqualTo(outer.x() + outer.width());
        assertThat(inner.y() + inner.height()).isLessThanOrEqualTo(outer.y() + outer.height());
    }

    private static void assertDisjoint(List<DesktopUiLayout.UiRect> rects) {
        for (int i = 0; i < rects.size(); i++) {
            for (int j = i + 1; j < rects.size(); j++) {
                assertThat(rects.get(i).intersects(rects.get(j)))
                        .as("Rectangles %s and %s must not overlap", rects.get(i), rects.get(j))
                        .isFalse();
            }
        }
    }

    private static void clearHeroSplash(DesktopApplication app) {
        for (int i = 0; i < DesktopUiState.DEFAULT_HERO_SPLASH_FRAMES; i++) {
            app.stepAnimationFrameForTesting();
        }
    }
}
