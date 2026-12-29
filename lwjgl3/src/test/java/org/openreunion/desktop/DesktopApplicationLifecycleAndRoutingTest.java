package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.badlogic.gdx.Application;
import com.badlogic.gdx.ApplicationListener;
import com.badlogic.gdx.ApplicationLogger;
import com.badlogic.gdx.Audio;
import com.badlogic.gdx.Files;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Graphics;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.LifecycleListener;
import com.badlogic.gdx.Net;
import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.audio.AudioDevice;
import com.badlogic.gdx.utils.Clipboard;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.cutscene.OpeningCutscenePresentation;
import org.openreunion.desktop.cutscene.SkipPromptKind;
import org.openreunion.desktop.platform.DirectoryChoice;
import org.openreunion.desktop.platform.DirectoryChooser;
import org.openreunion.desktop.platform.InitialDirectory;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.i18n.TextCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.AudioPreferences;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.preferences.MusicFormat;
import org.openreunion.preferences.ScalingMode;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.testing.bundled.BundledCampaignFixtures;
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;

/**
 * Discriminating lifecycle, async chooser, preferences, music routing, and host-seam tests covering the V12 desktop
 * coordinator and input splits.
 */
class DesktopApplicationLifecycleAndRoutingTest {
    private static final DefinitionCatalogue DEFAULT_CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final NewGameSeed DEFAULT_SEED = NewGameSeedLoader.loadStandard(DEFAULT_CATALOGUE);

    @Test
    @DisplayName("DesktopApplication dispose is idempotent and suppresses subsequent cleanup failures")
    void disposeIsIdempotentAndAggregatesSuppressedFailures() {
        PlaySession session = PlaySession.forSyntheticTesting(
                DEFAULT_CATALOGUE, DEFAULT_SEED, ImprovementSelections.allOff(), 0L, SaveStorage.unavailable());
        var prefs = new CountingPersistence(ApplicationPreferences.defaults());
        var cutsceneDisposes = new AtomicInteger();
        var chooserCancels = new AtomicInteger();

        DesktopApplication app = DesktopApplication.builder(session, ApplicationPreferences.defaults(), prefs)
                .pollSystemPointer(false)
                .directoryChooser(new DirectoryChooser() {
                    @Override
                    public DirectoryChoice chooseDirectory(String title, InitialDirectory initialDirectory) {
                        return new DirectoryChoice.Cancelled();
                    }

                    @Override
                    public void cancelActive() {
                        chooserCancels.incrementAndGet();
                        throw new IllegalStateException("chooser cancel boom");
                    }

                    @Override
                    public void setTextCatalogue(TextCatalogue textCatalogue) {}
                })
                .audioDeviceFactory((_, _) -> new NoOpAudioDevice())
                .build();

        app.setOpeningCutscenePresentationForTesting(new FailingDisposeCutscene(cutsceneDisposes));
        app.setWindowCursorBridgeForTesting(new DesktopCursorController.WindowCursorBridge() {
            @Override
            public boolean isFocused() {
                return false;
            }

            @Override
            public boolean isHovered() {
                return false;
            }

            @Override
            public boolean setCursorHidden(boolean hidden) {
                throw new IllegalStateException("cursor restore boom");
            }
        });
        // Prime cursor controller so restoreNormal actually invokes setCursorHidden(false).
        app.cursorController().applyVisibility(new NoOpCursorBridge(), true);

        assertThatThrownBy(app::dispose)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("cutscene dispose boom")
                .satisfies(ex -> assertThat(ex.getSuppressed())
                        .extracting(Throwable::getMessage)
                        .contains("cursor restore boom", "chooser cancel boom"));

        assertThat(cutsceneDisposes.get()).isEqualTo(1);
        assertThat(chooserCancels.get()).isEqualTo(1);
        app.dispose();
        assertThat(cutsceneDisposes.get()).isEqualTo(1);
        assertThat(chooserCancels.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("DesktopBootstrapCoordinator debounces concurrent chooser launches and drops stale revisions")
    void bootstrapCoordinatorDebouncesAndDropsStaleChoice(@TempDir Path tempDir) throws InterruptedException {
        PlaySession session = PlaySession.create(
                DEFAULT_CATALOGUE,
                BundledCampaignFixtures.standardSeed(),
                ApplicationPreferences.defaults(),
                MediaManifestLoader.loadDefault(),
                SaveStorage.unavailable());
        var prefs = new DesktopPreferencesCoordinator(
                ApplicationPreferences.defaults(),
                new CountingPersistence(ApplicationPreferences.defaults()),
                false,
                new DesktopAudioController(new MediaRoleRepository(), (_, _) -> new NoOpAudioDevice()),
                new OriginalCanvasPresenter(ScalingMode.PIXEL_ART));
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var launches = new AtomicInteger();

        var chooser = new DirectoryChooser() {
            @Override
            public DirectoryChoice chooseDirectory(String title, InitialDirectory initialDirectory) {
                launches.incrementAndGet();
                started.countDown();
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException _) {
                    Thread.currentThread().interrupt();
                }
                return new DirectoryChoice.Selected(tempDir);
            }

            @Override
            public void cancelActive() {}

            @Override
            public void setTextCatalogue(TextCatalogue textCatalogue) {}
        };
        var text = TextCatalogueLoader.loadEnglish();
        var bootstrap = new DesktopBootstrapCoordinator(session, prefs, chooser, new DesktopInputRouter(), text, "");
        long initialRev = session.gateway().readProjection().revision();

        bootstrap.startAsyncDirectoryChooser(initialRev);
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(bootstrap.isChooserPending()).isTrue();

        // Second concurrent start is debounced.
        bootstrap.startAsyncDirectoryChooser(initialRev);
        assertThat(launches.get()).isEqualTo(1);

        // Advance session revision before picker finishes -> completion must be dropped cleanly.
        session.gateway()
                .submit(CommandEnvelope.of(session.sessionId(), CommandSource.POINTER, new GameCommand.RequestExit()));
        assertThat(session.gateway().readProjection().revision()).isGreaterThan(initialRev);

        release.countDown();
        waitUntilChooserCompletes(bootstrap);
        assertThat(bootstrap.isChooserPending()).isFalse();
        assertThat(prefs.current().mediaDirectory())
                .isEqualTo(ApplicationPreferences.defaults().mediaDirectory());
    }

    @Test
    @DisplayName("DesktopBootstrapCoordinator surfaces PLATFORM_CHOOSER_FAILED when directory chooser throws")
    void bootstrapCoordinatorHandlesChooserException() throws InterruptedException {
        PlaySession session = PlaySession.create(
                DEFAULT_CATALOGUE,
                BundledCampaignFixtures.standardSeed(),
                ApplicationPreferences.defaults(),
                MediaManifestLoader.loadDefault(),
                SaveStorage.unavailable());
        var text = TextCatalogueLoader.loadEnglish();
        var prefs = new DesktopPreferencesCoordinator(
                ApplicationPreferences.defaults(),
                new CountingPersistence(ApplicationPreferences.defaults()),
                false,
                new DesktopAudioController(new MediaRoleRepository(), (_, _) -> new NoOpAudioDevice()),
                new OriginalCanvasPresenter(ScalingMode.PIXEL_ART));
        var bootstrap = new DesktopBootstrapCoordinator(
                session,
                prefs,
                new DirectoryChooser() {
                    @Override
                    public DirectoryChoice chooseDirectory(String title, InitialDirectory initialDirectory) {
                        throw new IllegalStateException("dialog crashed");
                    }

                    @Override
                    public void cancelActive() {}

                    @Override
                    public void setTextCatalogue(TextCatalogue textCatalogue) {}
                },
                new DesktopInputRouter(),
                text,
                "");

        bootstrap.startAsyncDirectoryChooser(session.gateway().readProjection().revision());
        waitUntilChooserCompletes(bootstrap);
        assertThat(bootstrap.statusBanner()).isEqualTo(text.get(TextKey.PLATFORM_CHOOSER_FAILED));
    }

    @Test
    @DisplayName("DesktopPreferencesCoordinator blocks disk writes when loaded preferences file is untrusted")
    void preferencesCoordinatorBlocksDiskWritesWhenUntrusted(@TempDir Path tempDir) {
        var persistence = new CountingPersistence(ApplicationPreferences.defaults());
        var prefs = new DesktopPreferencesCoordinator(
                ApplicationPreferences.defaults(),
                persistence,
                true,
                new DesktopAudioController(new MediaRoleRepository(), (_, _) -> new NoOpAudioDevice()),
                new OriginalCanvasPresenter(ScalingMode.PIXEL_ART));

        prefs.persistIntroSeen();
        prefs.persistMediaDirectory(tempDir);
        prefs.applyLiveScalingSelection(ScalingMode.BILINEAR);
        prefs.updateLanguage("en-classic");
        prefs.persistPreferredMusicTrack(2);
        prefs.persistPreferredMusicFormat(MusicFormat.FM);
        prefs.persistPreferredMusicDspEnabled(false);

        assertThat(persistence.saveCount.get()).isZero();
        assertThat(prefs.current().introSeen()).isTrue();
        assertThat(prefs.current().audio().musicTrack()).isEqualTo(2);
        assertThat(prefs.current().audio().musicFormat()).isEqualTo(MusicFormat.FM);
        assertThat(prefs.current().audio().musicDspEnabled()).isFalse();
        assertThat(prefs.current().window().scalingMode()).isEqualTo(ScalingMode.BILINEAR);
    }

    @Test
    @DisplayName(
            "DesktopScreenMusicCoordinator returns cleanly across all NavigationScreen values with no admitted media or TRACK_STOPPED")
    void screenMusicCoordinatorHandlesNullMediaAcrossAllScreens() {
        PlaySession session = PlaySession.forSyntheticTesting(
                DEFAULT_CATALOGUE, DEFAULT_SEED, ImprovementSelections.allOff(), 0L, SaveStorage.unavailable());
        var audio = new DesktopAudioController(new MediaRoleRepository(), (_, _) -> new NoOpAudioDevice());
        audio.applyPreferences(ApplicationPreferences.defaults().audio());
        var prefs = new DesktopPreferencesCoordinator(
                ApplicationPreferences.defaults(),
                new CountingPersistence(ApplicationPreferences.defaults()),
                false,
                audio,
                new OriginalCanvasPresenter(ScalingMode.PIXEL_ART));
        var music = new DesktopScreenMusicCoordinator(session, new MediaRoleRepository(), audio, prefs);

        for (NavigationScreen screen : NavigationScreen.values()) {
            assertThat(music.syncScreenMusic(screen, null, false)).isFalse();
        }
        assertThat(music.syncScreenMusic(NavigationScreen.COMMAND_ROOM, null, true))
                .isFalse();

        // TRACK_STOPPED leaves music stopped cleanly even when called with every screen.
        prefs.persistPreferredMusicTrack(AudioPreferences.TRACK_STOPPED);
        for (NavigationScreen screen : NavigationScreen.values()) {
            assertThat(music.syncScreenMusic(screen, null, false)).isFalse();
        }
    }

    @Test
    @DisplayName("DesktopLauncher.Window.render latches fatal draw failure and triggers Gdx.app.exit")
    void desktopLauncherWindowRenderLatchesFatalDrawFailureAndExits() {
        var exitCalls = new AtomicInteger();
        var drawCalls = new AtomicInteger();
        Application previousApp = Gdx.app;
        Gdx.app = stubApplication(exitCalls);
        try {
            var failing = new DesktopLauncher.Window() {
                @Override
                void draw() {
                    drawCalls.incrementAndGet();
                    throw new IllegalStateException("fatal draw boom");
                }
            };
            failing.render();
            failing.render();
            assertThat(drawCalls.get()).isEqualTo(1);
            assertThat(exitCalls.get()).isEqualTo(2);
        } finally {
            Gdx.app = previousApp;
        }
    }

    @Test
    @DisplayName("DesktopInputRouter dispatches commands through a stub DesktopScreenHost without DesktopApplication")
    void inputRouterWorksAgainstStubDesktopScreenHost() {
        PlaySession session = PlaySession.forSyntheticTesting(
                DEFAULT_CATALOGUE, DEFAULT_SEED, ImprovementSelections.allOff(), 0L, SaveStorage.unavailable());
        var text = TextCatalogueLoader.loadEnglish();
        var dispatched = new ArrayList<GameCommand>();
        var stubHost = new DesktopScreenHost() {
            private final DesktopUiState ui = new DesktopUiState(text);
            private final MediaRoleRepository roles = new MediaRoleRepository();
            private final DesktopAudioController audio =
                    new DesktopAudioController(roles, (_, _) -> new NoOpAudioDevice());
            private final SaveSlotLabelStore labels = SaveSlotLabelStore.inMemory(text);

            @Override
            public PlaySession session() {
                return session;
            }

            @Override
            public MediaRoleRepository mediaRoles() {
                return roles;
            }

            @Override
            public DesktopUiState uiState() {
                return ui;
            }

            @Override
            public TextCatalogue textCatalogue() {
                return text;
            }

            @Override
            public DesktopAudioController audioController() {
                return audio;
            }

            @Override
            public SaveSlotLabelStore slotLabelStore() {
                return labels;
            }

            @Override
            public CommandOutcome dispatchFromUi(GameCommand command) {
                dispatched.add(command);
                return session.gateway()
                        .submit(CommandEnvelope.of(session.sessionId(), CommandSource.POINTER, command));
            }

            @Override
            public SceneViewport activeLogicalViewportFor(int logicalW, int logicalH) {
                return OriginalCanvasPresenter.logicalViewport(logicalW, logicalH);
            }

            @Override
            public boolean startOpeningIntro() {
                return false;
            }

            @Override
            public int preferredMusicTrack() {
                return 1;
            }

            @Override
            public void persistPreferredMusicTrack(int trackNumber) {}

            @Override
            public MusicFormat preferredMusicFormat() {
                return MusicFormat.MOD;
            }

            @Override
            public void persistPreferredMusicFormat(MusicFormat format) {}

            @Override
            public void setInMemoryMusicFormatForNoMedia(MusicFormat format) {}

            @Override
            public boolean preferredMusicDspEnabled() {
                return false;
            }

            @Override
            public void persistPreferredMusicDspEnabled(boolean enabled) {}

            @Override
            public void setInMemoryMusicDspForNoMedia(boolean enabled) {}
        };

        var router = new DesktopInputRouter();
        SessionProjection proj = session.gateway().readProjection();
        assertThat(DesktopToolbarResolver.activeToolbar(session.catalogue(), proj, stubHost.uiState()))
                .isNotNull();
        router.executeToolbarCommand(stubHost, proj, stubHost.uiState(), ToolbarCommand.EXIT_TO_DOS);
        assertThat(dispatched).containsExactly(new GameCommand.RequestExit());
    }

    private static void waitUntilChooserCompletes(DesktopBootstrapCoordinator bootstrap) throws InterruptedException {
        var recorder = new AtomicReference<CommandOutcome>();
        for (int i = 0; i < 200; i++) {
            bootstrap.pollPendingDirectoryChoice(recorder::set);
            if (!bootstrap.isChooserPending()) {
                return;
            }
            Thread.sleep(10);
        }
    }

    private static Application stubApplication(AtomicInteger exitCalls) {
        return new Application() {
            @Override
            public ApplicationListener getApplicationListener() {
                return null;
            }

            @Override
            public Graphics getGraphics() {
                return null;
            }

            @Override
            public Audio getAudio() {
                return null;
            }

            @Override
            public Input getInput() {
                return null;
            }

            @Override
            public Files getFiles() {
                return null;
            }

            @Override
            public Net getNet() {
                return null;
            }

            @Override
            public void log(String tag, String message) {}

            @Override
            public void log(String tag, String message, Throwable exception) {}

            @Override
            public void error(String tag, String message) {}

            @Override
            public void error(String tag, String message, Throwable exception) {}

            @Override
            public void debug(String tag, String message) {}

            @Override
            public void debug(String tag, String message, Throwable exception) {}

            @Override
            public void setLogLevel(int logLevel) {}

            @Override
            public int getLogLevel() {
                return 0;
            }

            @Override
            public void setApplicationLogger(ApplicationLogger applicationLogger) {}

            @Override
            public ApplicationLogger getApplicationLogger() {
                return null;
            }

            @Override
            public ApplicationType getType() {
                return ApplicationType.Desktop;
            }

            @Override
            public int getVersion() {
                return 0;
            }

            @Override
            public long getJavaHeap() {
                return 0;
            }

            @Override
            public long getNativeHeap() {
                return 0;
            }

            @Override
            public Preferences getPreferences(String name) {
                return null;
            }

            @Override
            public Clipboard getClipboard() {
                return null;
            }

            @Override
            public void postRunnable(Runnable runnable) {}

            @Override
            public void exit() {
                exitCalls.incrementAndGet();
            }

            @Override
            public void addLifecycleListener(LifecycleListener listener) {}

            @Override
            public void removeLifecycleListener(LifecycleListener listener) {}
        };
    }

    private static final class CountingPersistence implements PreferencesPersistence {
        private final ApplicationPreferences initial;
        final AtomicInteger saveCount = new AtomicInteger();

        CountingPersistence(ApplicationPreferences initial) {
            this.initial = initial;
        }

        @Override
        public ApplicationPreferences load() {
            return initial;
        }

        @Override
        public void save(ApplicationPreferences preferences) {
            saveCount.incrementAndGet();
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

    private static final class NoOpCursorBridge implements DesktopCursorController.WindowCursorBridge {
        private final AtomicBoolean hidden = new AtomicBoolean();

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
            this.hidden.set(hidden);
            return true;
        }
    }

    private static final class FailingDisposeCutscene implements OpeningCutscenePresentation {
        private final AtomicInteger calls;

        FailingDisposeCutscene(AtomicInteger calls) {
            this.calls = calls;
        }

        @Override
        public boolean isActive() {
            return false;
        }

        @Override
        public void start(AdmittedMediaSet mediaSet) {}

        @Override
        public void stop() {}

        @Override
        public boolean update(double deltaSeconds) {
            return true;
        }

        @Override
        public void render(int framebufferWidth, int framebufferHeight) {}

        @Override
        public int sceneWidth() {
            return 320;
        }

        @Override
        public int sceneHeight() {
            return 200;
        }

        @Override
        public SceneViewport activeLogicalViewport(
                int logicalWidth, int logicalHeight, int framebufferWidth, int framebufferHeight) {
            return OriginalCanvasPresenter.logicalViewport(logicalWidth, logicalHeight);
        }

        @Override
        public void observePointer(
                int buttonMask,
                boolean insideWindow,
                double logicalX,
                double logicalY,
                int viewportWidth,
                int viewportHeight) {}

        @Override
        public void observePointer(
                int buttonMask,
                boolean insideWindow,
                double logicalX,
                double logicalY,
                int viewportWidth,
                int viewportHeight,
                int framebufferWidth,
                int framebufferHeight) {}

        @Override
        public void onEscapePressed() {}

        @Override
        public void disarmPointerForSettingsOverlay() {}

        @Override
        public SkipPromptKind activePromptKind() {
            return SkipPromptKind.SKIP_INTRO;
        }

        @Override
        public void setTextCatalogue(TextCatalogue textCatalogue) {}

        @Override
        public void dispose() {
            calls.incrementAndGet();
            throw new IllegalStateException("cutscene dispose boom");
        }
    }

    @Test
    @DisplayName(
            "DesktopWorldTextCatalogue and StarMapOrbitalTabs require non-null catalogue and resolve authored faction ordinals")
    void desktopHelpersRequireNonNullCatalogueAndResolveFactionOrdinals() {
        assertThatThrownBy(() -> DesktopWorldTextCatalogue.factionOrdinal(null, "jaanosian"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> DesktopWorldTextCatalogue.resolveFactionPluralByOrdinal(
                        null, 2, "", TextCatalogueLoader.loadEnglish()))
                .isInstanceOf(NullPointerException.class);
        assertThat(DesktopWorldTextCatalogue.factionOrdinal(DEFAULT_CATALOGUE, "jaanosian"))
                .isEqualTo(2);
        assertThat(DesktopWorldTextCatalogue.factionOrdinal(DEFAULT_CATALOGUE, "earthling"))
                .isEqualTo(12);
        assertThatThrownBy(() -> StarMapOrbitalTabs.hasZoomedBase(null, null, "amnesty.p5"))
                .isInstanceOf(NullPointerException.class);
    }
}
