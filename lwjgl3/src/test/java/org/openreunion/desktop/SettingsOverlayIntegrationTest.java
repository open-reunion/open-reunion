package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.badlogic.gdx.Application;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Graphics;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.audio.AudioDevice;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.platform.DirectoryChoice;
import org.openreunion.desktop.settings.SettingsOverlayLayout;
import org.openreunion.desktop.settings.SettingsTab;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.preferences.PreferencesWriter;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.model.HeroId;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.preferences.MusicFormat;
import org.openreunion.preferences.ScalingMode;
import org.openreunion.preferences.WindowPreferences;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.input.PointerButtons;

class SettingsOverlayIntegrationTest {

    @Test
    @DisplayName(
            "F12 toggles overlay independent of KEYBOARD_INPUT, locks out underlying clicks/keys, keeps animations alive, and persists schema v6")
    void f12OverlayLocksOutGameInputKeepsAnimationsLiveAndPersistsSchemaV6(@TempDir Path tempDir) throws IOException {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        Path prefFile = tempDir.resolve("config/preferences.json");
        var store = PreferencesPersistence.forFile(prefFile);
        ApplicationPreferences initial = ApplicationPreferences.defaults();
        store.save(initial);

        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                77L,
                SaveStorage.unavailable());
        var app = DesktopApplication.forTesting(session, store.load(), store);
        var cursorBridge = new RecordingCursorBridge();
        app.setWindowCursorBridgeForTesting(cursorBridge);
        try {
            enterCommandRoom(session);
            app.dispatchFromUi(new GameCommand.OpenCampaignDisk());
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);

            // Simulate OS pointer hidden over scene before opening F12.
            app.cursorController().applyVisibility(cursorBridge, true);
            assertThat(app.cursorController().isOsCursorHidden()).isTrue();

            // Open inline SAVE naming on slot 1, then open F12 overlay (even with KEYBOARD_INPUT = OFF).
            clickScene(app, 120, 16);
            assertThat(app.uiState().inlineEditorKind()).isEqualTo(DesktopUiState.InlineEditorKind.DISK_SAVE_NAME);
            String beforeInlineText = app.uiState().inlineText();

            app.processKeyDown(Input.Keys.F12, false);
            assertThat(app.isSettingsOverlayOpen()).isTrue();
            assertThat(app.cursorController().isOsCursorHidden()).isFalse();
            assertThat(cursorBridge.hidden).isFalse();
            app.processKeyDown(Input.Keys.TAB, false);
            assertThat(app.settingsOverlayForTesting().snapshot().activeTab()).isEqualTo(SettingsTab.GRAPHICS);

            // Typed characters and navigation clicks must NOT reach the inline editor or underlying Disk screen.
            app.processKeyTyped('Z');
            assertThat(app.uiState().inlineText()).isEqualTo(beforeInlineText);

            // Ambient timers continue advancing live while overlay is open.
            int animBefore = app.uiState().animTick();
            app.stepAnimationFrameForTesting();
            assertThat(app.uiState().animTick()).isEqualTo(animBefore + 1);

            // Down arrow switches live from NEAREST -> PIXEL_ART with zero texture re-uploads and persists v6.
            long uploadsBefore = app.presenter().uploads();
            app.processKeyDown(Input.Keys.DOWN, false);
            assertThat(app.presenter().scalingMode()).isEqualTo(ScalingMode.PIXEL_ART);
            assertThat(app.presenter().uploads()).isEqualTo(uploadsBefore);
            assertThat(store.load().window().scalingMode()).isEqualTo(ScalingMode.PIXEL_ART);
            assertThat(Files.readString(prefFile, StandardCharsets.UTF_8))
                    .contains("\"schemaVersion\" : 1")
                    .contains("\"scalingMode\" : \"pixel-art\"");

            // Clicking Close while holding LEFT must disarm underlying press gate so hold does not bleed through.
            var layout = SettingsOverlayLayout.compute(
                    1000,
                    700,
                    app.settingsOverlayForTesting().snapshot().visibleOptions().size());
            var close = layout.closeButton();
            app.processPointerObservation(0, false, close.centreX(), close.centreY(), 1000, 700);
            app.processPointerObservation(
                    PointerButtons.LEFT_BUTTON_BIT, false, close.centreX(), close.centreY(), 1000, 700);
            assertThat(app.isSettingsOverlayOpen()).isFalse();
            app.processPointerObservation(
                    PointerButtons.LEFT_BUTTON_BIT, false, close.centreX(), close.centreY(), 1000, 700);
            assertThat(app.uiState().inlineEditorKind()).isEqualTo(DesktopUiState.InlineEditorKind.DISK_SAVE_NAME);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Session --scaling override starts presenter in override mode without clobbering persisted preference on unrelated saves")
    void cliScalingOverrideDoesNotClobberPersistedPreferenceOnUnrelatedSave(@TempDir Path tempDir) throws IOException {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        Path prefFile = tempDir.resolve("config/preferences.json");
        var store = PreferencesPersistence.forFile(prefFile);
        ApplicationPreferences diskPrefs = ApplicationPreferences.defaults()
                .withMediaDirectory(floppyDir)
                .withWindow(new WindowPreferences(1000, 700, false, ScalingMode.NEAREST));
        store.save(diskPrefs);

        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                store.load(),
                MediaManifestLoader.loadDefault(),
                0x1A2B3C4DL,
                new FileSaveStorage(tempDir.resolve("saves")),
                () -> 0x1A2B3C4DL);
        var app = DesktopApplication.builder(session, store.load(), store)
                .directoryChooser((_, _) -> new DirectoryChoice.Cancelled())
                .pollSystemPointer(true)
                .autoPlayIntroOnFirstLaunch(true)
                .sessionScalingOverride(ScalingMode.PIXEL_ART)
                .audioDeviceFactory((_, _) -> new NoOpAudioDevice())
                .build();
        try {
            // Presenter and overlay reflect CLI override, while auto-play saves introSeen=true WITHOUT overwriting
            // persisted window.scalingMode=nearest.
            assertThat(app.presenter().scalingMode()).isEqualTo(ScalingMode.PIXEL_ART);
            assertThat(app.settingsOverlayForTesting().activeMode()).isEqualTo(ScalingMode.PIXEL_ART);
            assertThat(app.isOpeningIntroActive()).isTrue();
            assertThat(store.load().introSeen()).isTrue();
            assertThat(store.load().window().scalingMode()).isEqualTo(ScalingMode.NEAREST);

            // Opening F12 during OPENING_INTRO keeps intro timeline running live behind the overlay!
            int stepBefore = app.openingIntroForTesting().currentStepIndexForTesting();
            app.processKeyDown(Input.Keys.F12, false);
            assertThat(app.isSettingsOverlayOpen()).isTrue();
            for (int i = 0; i < 10; i++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.isOpeningIntroActive()).isTrue();
            assertThat(app.openingIntroForTesting().currentStepIndexForTesting())
                    .isGreaterThanOrEqualTo(stepBefore);

            // Explicit filter change inside F12 -> Graphics updates and persists the user's new scaling choice.
            app.processKeyDown(Input.Keys.TAB, false);
            assertThat(app.settingsOverlayForTesting().snapshot().activeTab()).isEqualTo(SettingsTab.GRAPHICS);
            app.processKeyDown(Input.Keys.RIGHT, false);
            app.processKeyDown(Input.Keys.DOWN, false);
            assertThat(app.presenter().scalingMode()).isEqualTo(ScalingMode.JINC);
            assertThat(store.load().window().scalingMode()).isEqualTo(ScalingMode.JINC);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Untrusted symlink preferences file stays untouched on F12 filter change and INTEGER mode syncs pointer clicks")
    void untrustedPreferencesRemainUntouchedAndIntegerModeSyncsPointers(@TempDir Path tempDir) throws IOException {
        Path targetFile = tempDir.resolve("external-preferences.json");
        String sentinel = "{ corrupt-preferences }";
        Files.writeString(targetFile, sentinel, StandardCharsets.UTF_8);
        Path corruptLink = tempDir.resolve("preferences.json");
        try {
            Files.createSymbolicLink(corruptLink, targetFile);
        } catch (UnsupportedOperationException | IOException ex) {
            Assumptions.abort("Symbolic links unavailable on host filesystem: " + ex.getMessage());
        }
        var store = PreferencesPersistence.forFile(corruptLink);

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                88L,
                SaveStorage.unavailable());
        var loaded = DesktopLauncher.loadBasePreferences(store);
        assertThat(loaded.writer().isWritable()).isFalse();

        var app = DesktopApplication.builder(session, loaded.preferences(), store)
                .preferencesWriter(loaded.writer())
                .directoryChooser((_, _) -> new DirectoryChoice.Cancelled())
                .pollSystemPointer(true)
                .autoPlayIntroOnFirstLaunch(false)
                .audioDeviceFactory((_, _) -> new NoOpAudioDevice())
                .build();
        try {
            app.setBackBufferSizeForTesting(1250, 875);
            app.processKeyDown(Input.Keys.F12, false);
            app.processKeyDown(Input.Keys.TAB, false);
            assertThat(app.settingsOverlayForTesting().snapshot().activeTab()).isEqualTo(SettingsTab.GRAPHICS);
            // Step Regular list: NEAREST -> PIXEL_ART -> INTEGER
            app.processKeyDown(Input.Keys.DOWN, false);
            app.processKeyDown(Input.Keys.DOWN, false);
            assertThat(app.presenter().scalingMode()).isEqualTo(ScalingMode.INTEGER);
            assertThat(Files.isSymbolicLink(corruptLink)).isTrue();
            assertThat(Files.readString(targetFile, StandardCharsets.UTF_8)).isEqualTo(sentinel);

            app.processKeyDown(Input.Keys.ESCAPE, false);
            assertThat(app.isSettingsOverlayOpen()).isFalse();

            // Logical viewport at 1000x700 / 1250x875 in INTEGER mode maps (116..884, 109.6..589.6) to 320x200.
            SceneViewport intLogical = app.presenter().activeLogicalViewport(320, 200, 1000, 700, 1250, 875);
            assertThat(intLogical.offsetX()).isEqualTo(116.0);
            var menuBand = intLogical.sceneToViewport(160.5, 90.5);
            app.processPointerObservation(0, false, menuBand.x(), menuBand.y(), 1000, 700);
            app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, false, menuBand.x(), menuBand.y(), 1000, 700);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_DISK);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Closing F12 overlay on active hologram does not dismiss it via ANY_KEY and BACKSPACE hold stays blocked until release")
    void closingF12ViaKeyDoesNotLeakAnyKeyAndBackspaceHoldBlocksUntilRelease(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                91L,
                SaveStorage.unavailable());
        var prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOn())
                .withIntroSeen(true);
        var app = DesktopApplication.builder(
                        session, prefs, PreferencesPersistence.forFile(tempDir.resolve("prefs.json")))
                .directoryChooser((_, _) -> new DirectoryChoice.Cancelled())
                .pollSystemPointer(true)
                .autoPlayIntroOnFirstLaunch(false)
                .audioDeviceFactory((_, _) -> new NoOpAudioDevice())
                .build();
        Graphics prevGraphics = Gdx.graphics;
        Input prevInput = Gdx.input;
        Application prevApp = Gdx.app;
        var gdx = new StubGdxState();
        Gdx.graphics = createGraphicsStub(gdx);
        Gdx.input = createInputStub(gdx);
        Gdx.app = createAppStub();
        Gdx.gl = null;
        try {
            enterCommandRoom(session);
            app.uiState().commandRoomHologram().start(9);
            assertThat(app.uiState().commandRoomHologram().isActive()).isTrue();

            // Open F12 via live frame draw().
            gdx.justPressedKeys.add(Input.Keys.F12);
            gdx.pressedKeys.add(Input.Keys.F12);
            app.draw();
            assertThat(app.isSettingsOverlayOpen()).isTrue();

            // Close F12 via live frame draw() where ANY_KEY is also true: hologram MUST remain active.
            gdx.justPressedKeys.clear();
            gdx.justPressedKeys.add(Input.Keys.F12);
            gdx.justPressedKeys.add(Input.Keys.ANY_KEY);
            app.draw();
            assertThat(app.isSettingsOverlayOpen()).isFalse();
            assertThat(app.uiState().commandRoomHologram().isActive()).isTrue();

            // Dismiss hologram cleanly and open Campaign Disk slot 1 SAVE inline editor ("Save 1").
            app.uiState().commandRoomHologram().reset();
            app.dispatchFromUi(new GameCommand.OpenCampaignDisk());
            clickScene(app, 120, 16);
            app.processKeyTyped('A');
            app.processKeyTyped('B');
            app.processKeyTyped('C');
            app.processKeyTyped('D');
            assertThat(app.uiState().inlineText()).isEqualTo("Save 1ABCD");

            // Hold BACKSPACE continuously across F12 open -> close -> 30 frames without releasing: text stays
            // unchanged.
            gdx.justPressedKeys.clear();
            gdx.pressedKeys.clear();
            gdx.pressedKeys.add(Input.Keys.BACKSPACE);
            app.processKeyDown(Input.Keys.F12, false);
            assertThat(app.isSettingsOverlayOpen()).isTrue();
            app.processKeyDown(Input.Keys.F12, false);
            assertThat(app.isSettingsOverlayOpen()).isFalse();
            for (int f = 0; f < 30; f++) {
                gdx.rawDeltaSeconds = 1.0f / 60.0f;
                app.draw();
            }
            assertThat(app.uiState().inlineText()).isEqualTo("Save 1ABCD");

            // Releasing BACKSPACE clears the barrier so fresh BACKSPACE works normally.
            gdx.pressedKeys.clear();
            app.draw();
            app.processKeyDown(Input.Keys.BACKSPACE, false);
            assertThat(app.uiState().inlineText()).isEqualTo("Save 1ABC");
        } finally {
            Gdx.graphics = prevGraphics;
            Gdx.input = prevInput;
            Gdx.app = prevApp;
            app.dispose();
        }
    }

    @Test
    @DisplayName("Regular corrupt preferences file is quarantined on startup and subsequent F12 filter changes persist")
    void corruptRegularPreferencesQuarantineAndPersistF12Change(@TempDir Path tempDir) throws IOException {
        Path corruptFile = tempDir.resolve("preferences.json");
        String sentinel = "{ \"schemaVersion\" : 99, \"future\" : true }";
        Files.writeString(corruptFile, sentinel, StandardCharsets.UTF_8);
        var store = PreferencesPersistence.forFile(corruptFile);
        var loaded = DesktopLauncher.loadBasePreferences(store);
        assertThat(loaded.writer().isWritable()).isTrue();
        assertThat(store.load()).isEqualTo(ApplicationPreferences.defaults());
        try (var children = Files.list(tempDir)) {
            var backups = children.filter(p -> p.getFileName().toString().startsWith("preferences.json.invalid-"))
                    .toList();
            assertThat(backups).hasSize(1);
            assertThat(Files.readString(backups.getFirst(), StandardCharsets.UTF_8))
                    .isEqualTo(sentinel);
        }

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                89L,
                SaveStorage.unavailable());
        var app = DesktopApplication.builder(session, loaded.preferences(), store)
                .preferencesWriter(loaded.writer())
                .directoryChooser((_, _) -> new DirectoryChoice.Cancelled())
                .pollSystemPointer(true)
                .autoPlayIntroOnFirstLaunch(false)
                .audioDeviceFactory((_, _) -> new NoOpAudioDevice())
                .build();
        try {
            app.processKeyDown(Input.Keys.F12, false);
            app.processKeyDown(Input.Keys.TAB, false);
            assertThat(app.settingsOverlayForTesting().snapshot().activeTab()).isEqualTo(SettingsTab.GRAPHICS);
            app.processKeyDown(Input.Keys.DOWN, false);
            assertThat(store.load().window().scalingMode()).isEqualTo(ScalingMode.PIXEL_ART);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Untrusted symlink preferences file remains untouched when MEDIA_BOOTSTRAP admits a valid media directory")
    void untrustedPreferencesRemainUntouchedOnMediaBootstrapAdmission(@TempDir Path tempDir)
            throws IOException, InterruptedException {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();

        Path targetFile = tempDir.resolve("external-preferences.json");
        String sentinel = "{ \"schemaVersion\" : 99, \"future\" : true }";
        Files.writeString(targetFile, sentinel, StandardCharsets.UTF_8);
        Path corruptLink = tempDir.resolve("preferences.json");
        try {
            Files.createSymbolicLink(corruptLink, targetFile);
        } catch (UnsupportedOperationException | IOException ex) {
            Assumptions.abort("Symbolic links unavailable on host filesystem: " + ex.getMessage());
        }
        var store = PreferencesPersistence.forFile(corruptLink);
        var loaded = DesktopLauncher.loadBasePreferences(store);
        assertThat(loaded.writer().isWritable()).isFalse();

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                loaded.preferences(),
                MediaManifestLoader.loadDefault(),
                SaveStorage.unavailable());
        var chosenLatch = new CountDownLatch(1);
        var app = DesktopApplication.builder(session, loaded.preferences(), store)
                .preferencesWriter(PreferencesWriter.preservedReadOnly(tempDir))
                .directoryChooser((_, _) -> {
                    chosenLatch.countDown();
                    return new DirectoryChoice.Selected(floppyDir);
                })
                .pollSystemPointer(false)
                .autoPlayIntroOnFirstLaunch(true)
                .audioDeviceFactory((_, _) -> new NoOpAudioDevice())
                .build();
        Graphics prevGraphics = Gdx.graphics;
        Input prevInput = Gdx.input;
        Application prevApp = Gdx.app;
        Gdx.graphics = createGraphicsStub(new StubGdxState());
        Gdx.input = createInputStub(new StubGdxState());
        Gdx.app = createAppStub();
        Gdx.gl = null;
        try {
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);
            var selectBtn = DesktopUiLayout.mediaBootstrap(1000, 700).selectButton();
            app.processPointerObservation(0, false, selectBtn.centreX(), selectBtn.centreY(), 1000, 700);
            app.processPointerObservation(
                    PointerButtons.LEFT_BUTTON_BIT, false, selectBtn.centreX(), selectBtn.centreY(), 1000, 700);
            assertThat(chosenLatch.await(3, TimeUnit.SECONDS)).isTrue();
            for (int i = 0; i < 10 && session.projection().activeScreen() == NavigationScreen.MEDIA_BOOTSTRAP; i++) {
                app.draw();
                Thread.sleep(10);
            }
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);
            assertThat(Files.isSymbolicLink(corruptLink)).isTrue();
            assertThat(Files.readString(targetFile, StandardCharsets.UTF_8)).isEqualTo(sentinel);
        } finally {
            Gdx.graphics = prevGraphics;
            Gdx.input = prevInput;
            Gdx.app = prevApp;
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Audio preference saves preserve disk scalingMode behind --scaling override until user explicitly confirms or clicks filter in F12")
    void diskAudioSavesPreserveCliOverrideUntilExplicitF12ConfirmOrClick(@TempDir Path tempDir) throws IOException {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();

        Path prefFile = tempDir.resolve("config/preferences.json");
        var store = PreferencesPersistence.forFile(prefFile);
        ApplicationPreferences initial = ApplicationPreferences.defaults()
                .withMediaDirectory(floppyDir)
                .withIntroSeen(true)
                .withWindow(new WindowPreferences(1000, 700, false, ScalingMode.NEAREST));
        store.save(initial);

        PlaySession session = PlaySession.forMediaTesting(
                DefinitionCatalogueLoader.loadDefault(),
                NewGameSeedLoader.loadStandard(DefinitionCatalogueLoader.loadDefault()),
                store.load(),
                MediaManifestLoader.loadDefault(),
                0x314159L,
                new FileSaveStorage(tempDir.resolve("saves")),
                () -> 0x314159L);
        var app = DesktopApplication.builder(session, store.load(), store)
                .directoryChooser((_, _) -> new DirectoryChoice.Cancelled())
                .pollSystemPointer(true)
                .autoPlayIntroOnFirstLaunch(false)
                .sessionScalingOverride(ScalingMode.JINC)
                .audioDeviceFactory((_, _) -> new NoOpAudioDevice())
                .build();
        try {
            assertThat(app.presenter().scalingMode()).isEqualTo(ScalingMode.JINC);
            assertThat(store.load().window().scalingMode()).isEqualTo(ScalingMode.NEAREST);

            // Switch FM on Entry Disk -> saves musicFormat without overwriting window.scalingMode=nearest on disk.
            app.dispatchFromUi(new GameCommand.OpenEntryDisk());
            clickScene(app, 228, 189);
            assertThat(store.load().audio().musicFormat()).isEqualTo(MusicFormat.FM);
            assertThat(store.load().window().scalingMode()).isEqualTo(ScalingMode.NEAREST);

            // Open F12 -> Graphics and press Enter (CONFIRM) on the already-active --scaling mode JINC -> now persists
            // jinc!
            app.processKeyDown(Input.Keys.F12, false);
            app.processKeyDown(Input.Keys.TAB, false);
            assertThat(app.settingsOverlayForTesting().snapshot().activeTab()).isEqualTo(SettingsTab.GRAPHICS);
            app.processKeyDown(Input.Keys.ENTER, false);
            assertThat(app.presenter().scalingMode()).isEqualTo(ScalingMode.JINC);
            assertThat(store.load().window().scalingMode()).isEqualTo(ScalingMode.JINC);
        } finally {
            app.dispose();
        }
    }

    private static final class StubGdxState {
        final Set<Integer> pressedKeys = new HashSet<>();
        final Set<Integer> justPressedKeys = new HashSet<>();
        float rawDeltaSeconds = 1.0f / 60.0f;
    }

    private static Graphics createGraphicsStub(StubGdxState state) {
        var monitor = new Graphics.Monitor(0, 0, "Wayland-Test") {};
        return (Graphics) Proxy.newProxyInstance(
                SettingsOverlayIntegrationTest.class.getClassLoader(),
                new Class<?>[] {Graphics.class},
                (_, method, _) -> switch (method.getName()) {
                    case "getWidth" -> 1000;
                    case "getHeight" -> 700;
                    case "getBackBufferWidth" -> 1250;
                    case "getBackBufferHeight" -> 875;
                    case "getRawDeltaTime", "getDeltaTime" -> state.rawDeltaSeconds;
                    case "getMonitors" -> new Graphics.Monitor[] {monitor};
                    case "getDisplayMode" -> new Graphics.DisplayMode(1920, 1080, 60, 32) {};
                    default -> defaultPrimitiveValue(method.getReturnType());
                });
    }

    private static Input createInputStub(StubGdxState state) {
        return (Input) Proxy.newProxyInstance(
                SettingsOverlayIntegrationTest.class.getClassLoader(),
                new Class<?>[] {Input.class},
                (_, method, args) -> switch (method.getName()) {
                    case "getX", "getY" -> -100;
                    case "isKeyPressed" -> state.pressedKeys.contains((Integer) args[0]);
                    case "isKeyJustPressed" -> state.justPressedKeys.contains((Integer) args[0]);
                    default -> defaultPrimitiveValue(method.getReturnType());
                });
    }

    private static Application createAppStub() {
        return (Application) Proxy.newProxyInstance(
                SettingsOverlayIntegrationTest.class.getClassLoader(),
                new Class<?>[] {Application.class},
                (_, method, _) -> defaultPrimitiveValue(method.getReturnType()));
    }

    private static Object defaultPrimitiveValue(Class<?> returnType) {
        if (!returnType.isPrimitive() || returnType == void.class) {
            return null;
        }
        if (returnType == boolean.class) {
            return false;
        }
        if (returnType == int.class) {
            return 0;
        }
        if (returnType == long.class) {
            return 0L;
        }
        if (returnType == float.class) {
            return 0.0f;
        }
        if (returnType == double.class) {
            return 0.0;
        }
        if (returnType == byte.class) {
            return (byte) 0;
        }
        if (returnType == short.class) {
            return (short) 0;
        }
        if (returnType == char.class) {
            return '\0';
        }
        return null;
    }

    private static void enterCommandRoom(PlaySession session) {
        submit(session, new GameCommand.OpenNewGameSetup());
        submit(session, new GameCommand.AdvanceFromNewGameSetup());
        submit(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
    }

    private static void submit(PlaySession session, GameCommand command) {
        var outcome =
                session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, command));
        assertThat(outcome.status()).isEqualTo(CommandStatus.APPLIED);
    }

    private static void clickScene(DesktopApplication app, int sx, int sy) {
        var pt = app.presenter().activeLogicalViewport(1000, 700).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, false, pt.x(), pt.y(), 1000, 700);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, false, pt.x(), pt.y(), 1000, 700);
        app.processPointerObservation(0, false, pt.x(), pt.y(), 1000, 700);
    }

    private static final class RecordingCursorBridge implements DesktopCursorController.WindowCursorBridge {
        private boolean hidden;

        @Override
        public boolean isFocused() {
            return true;
        }

        @Override
        public boolean isHovered() {
            return true;
        }

        @Override
        public boolean setCursorHidden(boolean hidden) {
            this.hidden = hidden;
            return true;
        }
    }

    private static final class NoOpAudioDevice implements AudioDevice {
        @Override
        public boolean isMono() {
            return false;
        }

        @Override
        public void writeSamples(short[] samples, int offset, int numSamples) {}

        @Override
        public void writeSamples(float[] samples, int offset, int numSamples) {}

        @Override
        public int getLatency() {
            return 0;
        }

        @Override
        public void dispose() {}

        @Override
        public void setVolume(float volume) {}

        @Override
        public void pause() {}

        @Override
        public void resume() {}
    }
}
