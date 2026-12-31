package org.openreunion.desktop;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Graphics;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Graphics;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.lwjgl.glfw.GLFW;
import org.openreunion.desktop.cutscene.CutsceneArtworkOverrideSource;
import org.openreunion.desktop.cutscene.OpeningCutscenePresentation;
import org.openreunion.desktop.cutscene.OpeningIntroController;
import org.openreunion.desktop.platform.DirectoryChooser;
import org.openreunion.desktop.platform.NativeDirectoryChooser;
import org.openreunion.desktop.settings.AudioChange;
import org.openreunion.desktop.settings.AudioSettingsState;
import org.openreunion.desktop.settings.GameplayChange;
import org.openreunion.desktop.settings.GameplaySettingsState;
import org.openreunion.desktop.settings.LanguageOption;
import org.openreunion.desktop.settings.SettingsOverlayController;
import org.openreunion.desktop.settings.SettingsOverlayKey;
import org.openreunion.desktop.settings.SettingsOverlayView;
import org.openreunion.desktop.settings.render.GlSettingsOverlayRenderer;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.io.i18n.TextCatalogueLoader;
import org.openreunion.io.preferences.PreferencesLoadReport;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.preferences.PreferencesWriter;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.MediaVerificationException;
import org.openreunion.media.asset.UiSfxAsset;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.model.HeroId;
import org.openreunion.persistence.SaveSlotSummary;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.MusicFormat;
import org.openreunion.preferences.ScalingMode;
import org.openreunion.session.CommandGateway;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.input.PointerButtons;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Production libGDX application window orchestrating pre-campaign extension panels ({@link MediaBootstrapRenderer},
 * {@link NewGameSetupRenderer}) and the canonical {@code 320x200} indexed Original compositor
 * ({@link OriginalCanvasPresenter}, {@link DesktopScreenCompositor}), delegating domain responsibilities to focused
 * coordinators and routing all gestures through {@link CommandGateway}.
 */
final class DesktopApplication extends DesktopLauncher.Window implements DesktopScreenHost {
    private static final Logger LOG = LoggerFactory.getLogger(DesktopApplication.class);

    /** Callback notified after each rendered frame with active logical and framebuffer dimensions. */
    @FunctionalInterface
    interface FrameObserver {
        void afterFrame(DesktopApplication application, int logicalW, int logicalH, int backBufferW, int backBufferH);
    }

    private static final int[] POLLED_KEYS = {
        Input.Keys.TAB,
        Input.Keys.UP,
        Input.Keys.DOWN,
        Input.Keys.LEFT,
        Input.Keys.RIGHT,
        Input.Keys.ENTER,
        Input.Keys.NUMPAD_ENTER,
        Input.Keys.SPACE,
        Input.Keys.ESCAPE,
        Input.Keys.BACKSPACE,
        Input.Keys.H,
        Input.Keys.D,
        Input.Keys.T,
        Input.Keys.NUM_1,
        Input.Keys.NUM_2,
        Input.Keys.NUM_3,
        Input.Keys.NUM_4,
        Input.Keys.NUM_5,
        Input.Keys.NUM_6,
        Input.Keys.NUM_7,
        Input.Keys.F2,
        Input.Keys.F3,
        Input.Keys.F4,
        Input.Keys.F5,
        Input.Keys.F6,
        Input.Keys.F7,
        Input.Keys.F8,
        Input.Keys.F9,
        Input.Keys.F10,
        Input.Keys.F11
    };

    private static final int[] SETTINGS_OVERLAY_KEYS = {
        Input.Keys.ESCAPE,
        Input.Keys.TAB,
        Input.Keys.UP,
        Input.Keys.DOWN,
        Input.Keys.LEFT,
        Input.Keys.RIGHT,
        Input.Keys.ENTER,
        Input.Keys.NUMPAD_ENTER,
        Input.Keys.SPACE
    };

    private final PlaySession session;
    private final boolean pollSystemPointer;
    private final boolean allowClassicHeroTransitionOnFirstPlay;
    private final boolean allowScreenTransitions;
    private final FrameObserver frameObserver;
    private final MediaRoleRepository mediaRoles = new MediaRoleRepository();
    private final DesktopAudioController audioController;
    private final OriginalCanvasPresenter canvasPresenter;
    private final PresentationClock presentationClock = new PresentationClock();
    private final VsyncFallbackMonitor vsyncFallbackMonitor = new VsyncFallbackMonitor();
    private final DesktopCursorController cursorController = new DesktopCursorController();
    private TextCatalogue textCatalogue;
    private final DesktopUiState uiState;
    private final DesktopInputRouter inputRouter = new DesktopInputRouter();
    private final SaveSlotLabelStore slotLabelStore;
    private final SettingsOverlayController settingsOverlay;
    private final DesktopPreferencesCoordinator preferences;
    private final DesktopBootstrapCoordinator bootstrap;
    private final DesktopScreenMusicCoordinator music;
    private final DesktopOpeningIntroCoordinator intro;
    private final DesktopCampaignCoordinator campaign;
    private final double[] glfwCursorX = new double[1];
    private final double[] glfwCursorY = new double[1];
    private DesktopCursorController.WindowCursorBridge windowCursorBridge = DesktopCursorController.lwjgl3Bridge();
    private double smokeCursorX = Double.NaN;
    private double smokeCursorY = Double.NaN;
    private int lastBackBufferW;
    private int lastBackBufferH;

    private MediaBootstrapRenderer mediaBootstrapRenderer;
    private NewGameSetupRenderer newGameSetupRenderer;
    private SettingsOverlayView settingsOverlayView;
    private boolean windowPaused;
    private boolean disposed;

    /** Creates a builder for launching or testing {@link DesktopApplication} with explicit external inputs. */
    static Builder builder(
            PlaySession session,
            ApplicationPreferences initialPreferences,
            PreferencesPersistence preferencesPersistence) {
        return new Builder(session, initialPreferences, preferencesPersistence);
    }

    /** Creates a builder pre-configured for production desktop launch from a {@link PreferencesLoadReport}. */
    static Builder launcherBuilder(PlaySession session, PreferencesLoadReport loadedPreferences) {
        Objects.requireNonNull(loadedPreferences, "loadedPreferences");
        Builder builder = new Builder(session, loadedPreferences.preferences(), loadedPreferences.writer())
                .autoPlayIntroOnFirstLaunch(true)
                .allowClassicHeroTransitionOnFirstPlay(true)
                .allowScreenTransitions(true)
                .deferAutoPlayUntilCreate(true)
                .pollSystemPointer(true);
        loadedPreferences.warningBannerKey().ifPresent(builder::warningBannerKey);
        return builder;
    }

    /** Concise test-harness factory using default chooser, banner, language catalogue, and observers. */
    static DesktopApplication forTesting(
            PlaySession session,
            ApplicationPreferences initialPreferences,
            PreferencesPersistence preferencesPersistence) {
        return builder(session, initialPreferences, preferencesPersistence).build();
    }

    private DesktopApplication(
            Builder builder,
            TextCatalogue effectiveCatalogue,
            DirectoryChooser effectiveChooser,
            String effectiveBanner) {
        this.session = builder.session;
        this.textCatalogue = effectiveCatalogue;
        this.uiState = new DesktopUiState(this.textCatalogue);
        this.pollSystemPointer = builder.pollSystemPointer;
        this.allowClassicHeroTransitionOnFirstPlay = builder.allowClassicHeroTransitionOnFirstPlay;
        this.allowScreenTransitions = builder.allowScreenTransitions;
        this.frameObserver = builder.frameObserver;
        ScalingMode effectiveScaling = builder.sessionScalingOverride != null
                ? builder.sessionScalingOverride
                : builder.initialPreferences.window().scalingMode();
        this.canvasPresenter = new OriginalCanvasPresenter(effectiveScaling);
        this.audioController = builder.audioDeviceFactory != null
                ? new DesktopAudioController(mediaRoles, builder.audioDeviceFactory)
                : new DesktopAudioController(mediaRoles);
        this.preferences = new DesktopPreferencesCoordinator(
                builder.initialPreferences, builder.preferencesWriter, this.audioController, this.canvasPresenter);
        this.settingsOverlay = SettingsOverlayController.builder(
                        this.canvasPresenter.filterCatalogue(),
                        effectiveScaling,
                        this.preferences::applyLiveScalingSelection)
                .languageOptions(LanguageOption.DEFAULTS)
                .initialLanguage(builder.initialPreferences.language())
                .languageSelectionHandler(this::applyLiveLanguageSelection)
                .initialGameplayState(GameplaySettingsState.from(builder.initialPreferences))
                .gameplayChangeHandler(this::applyLiveGameplayChange)
                .initialAudioState(AudioSettingsState.from(builder.initialPreferences))
                .audioChangeHandler(this::applyLiveAudioChange)
                .textCatalogue(this.textCatalogue)
                .build();
        this.bootstrap = new DesktopBootstrapCoordinator(
                this.session,
                this.preferences,
                effectiveChooser,
                this.inputRouter,
                this.textCatalogue,
                effectiveBanner);
        this.music = new DesktopScreenMusicCoordinator(
                this.session, this.mediaRoles, this.audioController, this.preferences);
        this.intro = new DesktopOpeningIntroCoordinator(
                this.session,
                this.mediaRoles,
                this.audioController,
                this.canvasPresenter,
                this.preferences,
                this.inputRouter,
                this.textCatalogue,
                builder.cutsceneArtworkOverrides,
                builder.autoPlayIntroOnFirstLaunch,
                !builder.deferAutoPlayUntilCreate,
                this::syncOverlaySettings);
        this.slotLabelStore = createSlotLabelStore(builder.preferencesWriter, this.textCatalogue);
        this.campaign = new DesktopCampaignCoordinator(
                this.session,
                this.mediaRoles,
                this.audioController,
                this.canvasPresenter,
                this.uiState,
                this.slotLabelStore,
                this.presentationClock,
                this.inputRouter,
                this.music,
                this.intro,
                this.bootstrap);
        this.audioController.applyPreferences(builder.initialPreferences.audio());
        this.uiState.setDiskAudioBackendEnabled(this.audioController.isBackendEnabled());
        syncTransitionPreferences();
        this.campaign.syncUiWithProjection(this, this.session.gateway().readProjection());
    }

    /** Validated builder exposing only external launch and test inputs for {@link DesktopApplication}. */
    static final class Builder {
        private final PlaySession session;
        private final ApplicationPreferences initialPreferences;
        private PreferencesWriter preferencesWriter;
        private DirectoryChooser directoryChooser;
        private boolean pollSystemPointer = true;
        private String initialStatusBanner = "";
        private TextKey warningBannerKey;
        private FrameObserver frameObserver = (_, _, _, _, _) -> {};
        private DesktopAudioController.AudioDeviceFactory audioDeviceFactory;
        private boolean autoPlayIntroOnFirstLaunch;
        private boolean allowClassicHeroTransitionOnFirstPlay;
        private boolean allowScreenTransitions;
        private boolean deferAutoPlayUntilCreate;
        private ScalingMode sessionScalingOverride;
        private TextCatalogue textCatalogue;
        private CutsceneArtworkOverrideSource cutsceneArtworkOverrides = CutsceneArtworkOverrideSource.none();

        private Builder(
                PlaySession session,
                ApplicationPreferences initialPreferences,
                PreferencesPersistence preferencesPersistence) {
            this(
                    session,
                    initialPreferences,
                    PreferencesWriter.direct(Objects.requireNonNull(preferencesPersistence, "preferencesPersistence")));
        }

        private Builder(
                PlaySession session, ApplicationPreferences initialPreferences, PreferencesWriter preferencesWriter) {
            this.session = Objects.requireNonNull(session, "session");
            this.initialPreferences = Objects.requireNonNull(initialPreferences, "initialPreferences");
            this.preferencesWriter = Objects.requireNonNull(preferencesWriter, "preferencesWriter");
        }

        Builder preferencesWriter(PreferencesWriter value) {
            this.preferencesWriter = Objects.requireNonNull(value, "preferencesWriter");
            return this;
        }

        Builder directoryChooser(DirectoryChooser value) {
            this.directoryChooser = Objects.requireNonNull(value, "directoryChooser");
            return this;
        }

        Builder pollSystemPointer(boolean value) {
            this.pollSystemPointer = value;
            return this;
        }

        Builder initialStatusBanner(String value) {
            this.initialStatusBanner = Objects.requireNonNull(value, "initialStatusBanner");
            return this;
        }

        Builder warningBannerKey(TextKey value) {
            this.warningBannerKey = Objects.requireNonNull(value, "warningBannerKey");
            return this;
        }

        Builder frameObserver(FrameObserver value) {
            this.frameObserver = Objects.requireNonNull(value, "frameObserver");
            return this;
        }

        Builder audioDeviceFactory(DesktopAudioController.AudioDeviceFactory value) {
            this.audioDeviceFactory = Objects.requireNonNull(value, "audioDeviceFactory");
            return this;
        }

        Builder autoPlayIntroOnFirstLaunch(boolean value) {
            this.autoPlayIntroOnFirstLaunch = value;
            return this;
        }

        Builder allowClassicHeroTransitionOnFirstPlay(boolean value) {
            this.allowClassicHeroTransitionOnFirstPlay = value;
            return this;
        }

        Builder allowScreenTransitions(boolean value) {
            this.allowScreenTransitions = value;
            return this;
        }

        Builder deferAutoPlayUntilCreate(boolean value) {
            this.deferAutoPlayUntilCreate = value;
            return this;
        }

        Builder sessionScalingOverride(ScalingMode value) {
            this.sessionScalingOverride = Objects.requireNonNull(value, "sessionScalingOverride");
            return this;
        }

        Builder textCatalogue(TextCatalogue value) {
            this.textCatalogue = Objects.requireNonNull(value, "textCatalogue");
            return this;
        }

        Builder cutsceneArtworkOverrides(CutsceneArtworkOverrideSource value) {
            this.cutsceneArtworkOverrides = Objects.requireNonNull(value, "cutsceneArtworkOverrides");
            return this;
        }

        /** Resolves lazy language and directory-chooser defaults and builds the {@link DesktopApplication}. */
        DesktopApplication build() {
            TextCatalogue effectiveCatalogue = textCatalogue != null
                    ? textCatalogue
                    : TextCatalogueLoader.loadForLocaleOrFallback(initialPreferences.language());
            DirectoryChooser effectiveChooser =
                    directoryChooser != null ? directoryChooser : new NativeDirectoryChooser(effectiveCatalogue);
            String effectiveBanner = !initialStatusBanner.isEmpty()
                    ? initialStatusBanner
                    : warningBannerKey != null ? effectiveCatalogue.get(warningBannerKey) : "";
            return new DesktopApplication(this, effectiveCatalogue, effectiveChooser, effectiveBanner);
        }
    }

    @Override
    public void create() {
        mediaBootstrapRenderer = new MediaBootstrapRenderer(textCatalogue);
        newGameSetupRenderer = new NewGameSetupRenderer(textCatalogue);
        intro.markAutoPlayReady();
        campaign.syncUiWithProjection(this, session.gateway().readProjection());
        inputRouter.disarmAll();
        bootstrap.disarmPointerGate();
        if (!vsyncFallbackMonitor.isDisabledForSmoke()) {
            int cap = vsyncFallbackMonitor.configureStartupCap(queryMaxConnectedMonitorHz());
            if (Gdx.graphics instanceof Lwjgl3Graphics lwjgl3) {
                lwjgl3.setForegroundFPS(cap);
            }
        }
        if (Gdx.input != null) {
            Gdx.input.setInputProcessor(new InputAdapter() {
                @Override
                public boolean keyTyped(char character) {
                    if (settingsOverlay.isOpen()) {
                        return true;
                    }
                    KeyboardFocusController.handleKeyTyped(uiState, character);
                    return true;
                }
            });
        }
    }

    @Override
    public void resize(int width, int height) {
        vsyncFallbackMonitor.notifyResize();
    }

    @Override
    public void pause() {
        windowPaused = true;
        cursorController.restoreNormal(windowCursorBridge);
    }

    @Override
    public void resume() {
        windowPaused = false;
        vsyncFallbackMonitor.notifyResize();
    }

    @Override
    void draw() {
        intro.markAutoPlayReady();
        bootstrap.pollPendingDirectoryChoice(this::recordOutcome);
        SessionProjection projection =
                campaign.syncUiWithProjection(this, session.gateway().readProjection());

        int logicalW = Gdx.graphics.getWidth();
        int logicalH = Gdx.graphics.getHeight();
        int backBufferW = Gdx.graphics.getBackBufferWidth();
        int backBufferH = Gdx.graphics.getBackBufferHeight();

        boolean surfaceValid = logicalW > 0 && logicalH > 0 && backBufferW > 0 && backBufferH > 0;
        if (surfaceValid) {
            lastBackBufferW = backBufferW;
            lastBackBufferH = backBufferH;
        }
        boolean pausedOrMinimised = windowPaused || !surfaceValid;
        boolean smokeCursorActive = !Double.isNaN(smokeCursorX) && !Double.isNaN(smokeCursorY);
        boolean liveWindowFocused = !pausedOrMinimised && pollSystemPointer && windowCursorBridge.isFocused();
        boolean liveWindowHovered = liveWindowFocused && windowCursorBridge.isHovered();
        boolean chooserBlocking = bootstrap.isChooserPending();
        boolean inputPointerActive = smokeCursorActive || (liveWindowHovered && !chooserBlocking);
        boolean inputKeyboardActive =
                smokeCursorActive || (!pausedOrMinimised && liveWindowFocused && !chooserBlocking);

        int buttonMask = 0;
        boolean shiftHeld = false;
        double[] cursor = null;
        boolean hContinuedHold = false;
        boolean backspaceContinuedHold = false;
        if (pollSystemPointer) {
            buttonMask = currentMouseButtonMask();
            shiftHeld = currentShiftHeld();
            if (inputPointerActive) {
                cursor = readCursorPosition();
            }
            if (inputKeyboardActive && Gdx.input != null) {
                boolean hPressed = Gdx.input.isKeyPressed(Input.Keys.H);
                if (!hPressed) {
                    uiState.clearClockHoldKeyBarrier();
                } else if (!Gdx.input.isKeyJustPressed(Input.Keys.H)) {
                    hContinuedHold = true;
                }
                boolean bsPressed = Gdx.input.isKeyPressed(Input.Keys.BACKSPACE);
                if (!bsPressed) {
                    uiState.clearBackspaceHoldBarrier();
                } else if (!Gdx.input.isKeyJustPressed(Input.Keys.BACKSPACE)
                        && !uiState.isBackspaceHoldBlockedUntilRelease()) {
                    backspaceContinuedHold = true;
                }
            } else {
                uiState.clearClockHoldKeyBarrier();
                uiState.clearBackspaceHoldBarrier();
            }
        }

        if (pausedOrMinimised) {
            cursorController.restoreNormal(windowCursorBridge);
            presentationClock.reset();
            uiState.resetBackspaceHold();
            if (pollSystemPointer) {
                processPointerOutsideWindow(buttonMask, projection);
            }
            SessionProjection pausedProjection = campaign.syncUiWithProjection(this, projection);
            if (pausedProjection.activeScreen() == NavigationScreen.EXITED) {
                Gdx.app.exit();
            }
            return;
        }

        double deltaSeconds = frameDeltaSeconds();
        observeVsyncFallback(deltaSeconds);

        final int frameButtonMask = buttonMask;
        final boolean frameShiftHeld = shiftHeld;
        final double[] frameCursor = cursor;
        boolean exitedIntroThisFrame = false;
        boolean f12ToggledThisFrame = false;
        if (intro.isActive()) {
            double introDelta =
                    presentationClock.isFixedStepMode() ? PresentationClock.FIXED_STEP_SECONDS : deltaSeconds;
            if (pollSystemPointer) {
                if (inputKeyboardActive && Gdx.input != null && Gdx.input.isKeyJustPressed(Input.Keys.F12)) {
                    f12ToggledThisFrame = toggleSettingsOverlay(projection);
                }
                if (settingsOverlay.isOpen()) {
                    routePointerToSettingsOverlay(inputPointerActive, frameButtonMask, frameCursor, logicalW, logicalH);
                    if (settingsOverlay.isOpen() && inputKeyboardActive) {
                        pollSettingsOverlayKeys();
                    }
                } else {
                    if (inputPointerActive && frameCursor != null) {
                        intro.observePointer(
                                frameButtonMask,
                                true,
                                frameCursor[0],
                                frameCursor[1],
                                logicalW,
                                logicalH,
                                backBufferW,
                                backBufferH);
                    } else {
                        intro.observePointer(
                                frameButtonMask,
                                false,
                                Double.NaN,
                                Double.NaN,
                                logicalW,
                                logicalH,
                                backBufferW,
                                backBufferH);
                    }
                    if (inputKeyboardActive && Gdx.input != null && Gdx.input.isKeyJustPressed(Input.Keys.ESCAPE)) {
                        intro.onEscapePressed();
                    }
                }
            }
            boolean introFinished = intro.updateWithRecovery(introDelta, campaign::handleRuntimeMediaFailure);
            if (!introFinished && intro.isActive()) {
                if (Gdx.gl != null) {
                    Gdx.gl.glViewport(0, 0, backBufferW, backBufferH);
                }
                intro.render(backBufferW, backBufferH);
                if (settingsOverlay.isOpen() && Gdx.gl != null) {
                    ensureSettingsOverlayView().render(settingsOverlay.snapshot(), logicalW, logicalH, backBufferH);
                }
                boolean pointerInIntroViewport = pollSystemPointer
                        && !settingsOverlay.isOpen()
                        && !smokeCursorActive
                        && liveWindowHovered
                        && !chooserBlocking
                        && frameCursor != null
                        && intro.activeLogicalViewport(logicalW, logicalH, backBufferW, backBufferH)
                                .viewportToScene(frameCursor[0], frameCursor[1])
                                .isPresent();
                cursorController.applyVisibility(windowCursorBridge, pointerInIntroViewport);
                frameObserver.afterFrame(this, logicalW, logicalH, backBufferW, backBufferH);
                return;
            }
            exitedIntroThisFrame = true;
            campaign.resetShellAfterIntroExit();
            presentationClock.reset();
            projection = campaign.syncUiWithProjection(this, session.gateway().readProjection());
            if (projection.activeScreen() == NavigationScreen.EXITED) {
                cursorController.restoreNormal(windowCursorBridge);
                Gdx.app.exit();
                return;
            }
        }
        if (!exitedIntroThisFrame
                && pollSystemPointer
                && inputKeyboardActive
                && Gdx.input != null
                && Gdx.input.isKeyJustPressed(Input.Keys.F12)) {
            f12ToggledThisFrame = toggleSettingsOverlay(projection);
        }
        int ticks = exitedIntroThisFrame ? 0 : presentationClock.consumeFrameTicks(deltaSeconds);
        boolean canAutoTickClock = !chooserBlocking && (smokeCursorActive || liveWindowFocused);
        boolean lastTickClockStepped = false;
        for (int t = 0; t < ticks; t++) {
            uiState.advanceFrameTimers();
            dispatchPendingHeroAudioCue();
            SessionProjection timerProj = campaign.syncUiWithProjection(this, projection);
            uiState.fleet()
                    .tick60Hz(
                            timerProj.activeScreen(),
                            timerProj,
                            DesktopModalRenderer.hasBlockingModal(uiState, timerProj));
            campaign.stepActiveCutsceneAndSpaceCombat(timerProj, this::dispatchFromUi);
            boolean overlayOpen = settingsOverlay.isOpen();
            boolean followMouseButtonHeld =
                    !overlayOpen && pollSystemPointer && (frameButtonMask & PointerButtons.ACTIVE_BUTTONS_MASK) != 0;
            KeyboardFocusController.stepOrbitingFocusFollow(
                    this, timerProj, uiState, inputRouter, followMouseButtonHeld);
            campaign.completePendingTransitions(textCatalogue, this::dispatchFromUi);
            boolean clockSteppedThisTick = false;
            if (pollSystemPointer && !overlayOpen) {
                if (inputPointerActive) {
                    boolean[] pointerStepped = {false};
                    runInputWithMediaRecovery(() -> {
                        SessionProjection tickProjection = session.gateway().readProjection();
                        campaign.syncUiWithProjection(this, tickProjection);
                        pointerStepped[0] = inputRouter.stepContinuousPointerHold(
                                this,
                                tickProjection,
                                uiState,
                                frameButtonMask,
                                frameCursor[0],
                                frameCursor[1],
                                logicalW,
                                logicalH);
                    });
                    clockSteppedThisTick = pointerStepped[0];
                }
                if (hContinuedHold && !clockSteppedThisTick) {
                    boolean[] keyStepped = {false};
                    runInputWithMediaRecovery(() -> keyStepped[0] = stepHeldClockKey());
                    clockSteppedThisTick = keyStepped[0];
                }
                if (backspaceContinuedHold) {
                    runInputWithMediaRecovery(this::stepHeldBackspaceKey);
                }
            }
            lastTickClockStepped = clockSteppedThisTick;
            // Defer the final tick's passive clock step until after discrete pointer/keyboard input so an initial
            // H press or clock click never shares the same frame with a passive step (avoiding double-steps or 2-hour
            // jumps on press frames).
            if (t < ticks - 1 && !clockSteppedThisTick && canAutoTickClock && !settingsOverlay.isOpen()) {
                runInputWithMediaRecovery(() -> stepPassiveCampaignClock(timerProj));
            }
            projection = session.gateway().readProjection();
            if (projection.activeScreen() == NavigationScreen.EXITED) {
                break;
            }
        }

        boolean passiveEligibleBeforeDiscreteInput = canAutoTickClock
                && !settingsOverlay.isOpen()
                && !f12ToggledThisFrame
                && DesktopInputRouter.canAutoAdvanceClock(projection, uiState);
        boolean discreteClockStepped = false;
        if (pollSystemPointer) {
            if (settingsOverlay.isOpen()) {
                if (!exitedIntroThisFrame) {
                    routePointerToSettingsOverlay(inputPointerActive, frameButtonMask, frameCursor, logicalW, logicalH);
                    if (settingsOverlay.isOpen() && inputKeyboardActive) {
                        pollSettingsOverlayKeys();
                    }
                }
            } else {
                if (inputPointerActive) {
                    boolean[] pointerClock = {false};
                    runInputWithMediaRecovery(() -> pointerClock[0] = processPointerFrame(
                            frameButtonMask, frameShiftHeld, frameCursor[0], frameCursor[1], logicalW, logicalH));
                    discreteClockStepped |= pointerClock[0];
                    projection = session.gateway().readProjection();
                } else {
                    processPointerOutsideWindow(frameButtonMask, projection);
                }
                if (inputKeyboardActive && !exitedIntroThisFrame && !f12ToggledThisFrame) {
                    SessionProjection keyboardProjection = projection;
                    boolean[] keyClock = {false};
                    runInputWithMediaRecovery(
                            () -> keyClock[0] = pollKeyboardDiscreteActions(frameShiftHeld, keyboardProjection));
                    discreteClockStepped |= keyClock[0];
                    projection = session.gateway().readProjection();
                }
            }
        }

        if (ticks > 0
                && !lastTickClockStepped
                && !discreteClockStepped
                && passiveEligibleBeforeDiscreteInput
                && !settingsOverlay.isOpen()
                && projection.activeScreen() != NavigationScreen.EXITED) {
            SessionProjection finalTickProj = campaign.syncUiWithProjection(this, projection);
            runInputWithMediaRecovery(() -> stepPassiveCampaignClock(finalTickProj));
            projection = session.gateway().readProjection();
        }

        projection = campaign.syncUiWithProjection(this, projection);
        if (pollSystemPointer && !settingsOverlay.isOpen() && !inputPointerActive) {
            clearPostKeyboardGhostPointer(projection, buttonMask);
        }
        if (projection.activeScreen() == NavigationScreen.EXITED) {
            cursorController.restoreNormal(windowCursorBridge);
            Gdx.app.exit();
            return;
        }

        if (Gdx.gl != null) {
            Gdx.gl.glViewport(0, 0, backBufferW, backBufferH);
        }
        NavigationScreen renderedScreen =
                renderCurrentView(projection, logicalW, logicalH, backBufferW, backBufferH, ticks);
        if (settingsOverlay.isOpen() && Gdx.gl != null) {
            ensureSettingsOverlayView().render(settingsOverlay.snapshot(), logicalW, logicalH, backBufferH);
        }
        boolean pointerInOriginalViewport = pollSystemPointer
                && !settingsOverlay.isOpen()
                && !smokeCursorActive
                && liveWindowHovered
                && !chooserBlocking
                && cursor != null
                && canvasPresenter
                        .activeLogicalViewport(
                                IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, logicalW, logicalH, backBufferW, backBufferH)
                        .viewportToScene(cursor[0], cursor[1])
                        .isPresent();
        boolean shouldHideOsCursor = !settingsOverlay.isOpen()
                && DesktopCursorController.isOriginalViewportScreen(renderedScreen)
                && pointerInOriginalViewport;
        cursorController.applyVisibility(windowCursorBridge, shouldHideOsCursor);
        frameObserver.afterFrame(this, logicalW, logicalH, backBufferW, backBufferH);
    }

    /** Enables deterministic single-tick-per-frame presentation timing for multi-frame smoke runs. */
    void useFixedStepClockForSmoke() {
        presentationClock.useFixedStepMode();
        vsyncFallbackMonitor.disableForSmoke();
    }

    PresentationClock presentationClock() {
        return presentationClock;
    }

    VsyncFallbackMonitor vsyncFallbackMonitor() {
        return vsyncFallbackMonitor;
    }

    DesktopCursorController cursorController() {
        return cursorController;
    }

    void setWindowCursorBridgeForTesting(DesktopCursorController.WindowCursorBridge bridge) {
        this.windowCursorBridge = Objects.requireNonNull(bridge, "bridge");
    }

    void stepAnimationFrameForTesting() {
        stepAnimationFrameForTesting(false);
    }

    void stepAnimationFrameForTesting(boolean mouseButtonHeld) {
        if (intro.isActive()) {
            boolean completed =
                    intro.updateWithRecovery(PresentationClock.FIXED_STEP_SECONDS, campaign::handleRuntimeMediaFailure);
            if (completed) {
                campaign.resetShellAfterIntroExit();
            }
            campaign.syncUiWithProjection(this, session.gateway().readProjection());
            return;
        }
        uiState.advanceFrameTimers();
        dispatchPendingHeroAudioCue();
        SessionProjection timerProj = session.gateway().readProjection();
        campaign.syncUiWithProjection(this, timerProj);
        uiState.fleet()
                .tick60Hz(
                        timerProj.activeScreen(), timerProj, DesktopModalRenderer.hasBlockingModal(uiState, timerProj));
        campaign.stepActiveCutsceneAndSpaceCombat(timerProj, this::dispatchFromUi);
        if (mouseButtonHeld && uiState.activeHold() == DesktopUiState.ActiveHold.CARGO_TRANSFER) {
            inputRouter.stepContinuousPointerHold(
                    this,
                    timerProj,
                    uiState,
                    PointerButtons.LEFT_BUTTON_BIT,
                    uiState.pointerSceneX(),
                    uiState.pointerSceneY(),
                    320,
                    200);
        }
        KeyboardFocusController.stepOrbitingFocusFollow(this, timerProj, uiState, inputRouter, mouseButtonHeld);
        campaign.completePendingTransitions(textCatalogue, this::dispatchFromUi);
    }

    void renderCpuFrameForTesting() {
        if (intro.isActive()) {
            intro.render(intro.sceneWidth(), intro.sceneHeight());
            return;
        }
        SessionProjection projection = session.gateway().readProjection();
        campaign.syncUiWithProjection(this, projection);
        campaign.clearPresentedFrameKey();
        if (DesktopBootstrapCoordinator.isNonOriginalView(projection.activeScreen())) {
            return;
        }
        if (projection.activeScreen() == NavigationScreen.VICTORY_ENDING
                && !uiState.victoryEndingPresentation().rendersToIndexedCanvas()) {
            campaign.renderDirectVictoryEndingOrRecover(projection, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT);
            return;
        }
        campaign.renderOriginalFrameOrRecover(
                projection,
                true,
                DesktopCampaignCoordinator.visibleSlotSummaries(
                        session, projection.activeScreen(), uiState.survey().isCreditsSubscreenActive()));
    }

    void processPointerObservation(int buttonMask, double logicalX, double logicalY, int viewportW, int viewportH) {
        processPointerObservation(buttonMask, currentShiftHeld(), logicalX, logicalY, viewportW, viewportH);
    }

    void processPointerObservation(
            int buttonMask, boolean shiftHeld, double logicalX, double logicalY, int viewportW, int viewportH) {
        processPointerObservationInternal(buttonMask, shiftHeld, logicalX, logicalY, viewportW, viewportH, true);
    }

    void syncDiscoveryPromptForTesting(String noticeId, AdmittedMediaSet mediaSet) {
        uiState.syncDiscoveryPrompt(noticeId);
        if (uiState.markBlockingNoticeSfxPlayed(noticeId)) {
            audioController.playSfx(mediaSet, "message");
        }
    }

    boolean processKeyDown(int keyCode, boolean shiftHeld) {
        SessionProjection projection = session.gateway().readProjection();
        if (keyCode == Input.Keys.F12) {
            toggleSettingsOverlay(projection);
            return false;
        }
        if (settingsOverlay.isOpen()) {
            settingsOverlay.handleKeyDown(mapToSettingsKey(keyCode));
            if (!settingsOverlay.isOpen()) {
                onSettingsOverlayStateTransition(false);
            }
            return false;
        }
        if (intro.isActive()) {
            if (keyCode == Input.Keys.ESCAPE) {
                intro.onEscapePressed();
            }
            return false;
        }
        campaign.syncUiWithProjection(this, projection);
        if (keyCode == Input.Keys.H
                && uiState.heroConfirmationSplash() == null
                && !(projection.activeScreen() == NavigationScreen.COMMAND_ROOM && uiState.isCommandRoomDoorAnimating())
                && !(projection.activeScreen() == NavigationScreen.PERSONNEL && uiState.isHireAcceptancePending())) {
            uiState.clearClockHoldKeyBarrier();
        } else if (keyCode == Input.Keys.BACKSPACE) {
            uiState.resetBackspaceHold();
        }
        boolean[] clockStepped = {false};
        runInputWithMediaRecovery(() -> clockStepped[0] =
                KeyboardFocusController.handleKeyDown(this, projection, uiState, inputRouter, keyCode, shiftHeld));
        return clockStepped[0];
    }

    void processKeyHeldForTesting(int keyCode) {
        if (keyCode == Input.Keys.BACKSPACE) {
            runInputWithMediaRecovery(this::stepHeldBackspaceKey);
            return;
        }
        if (keyCode != Input.Keys.H) {
            return;
        }
        SessionProjection projection = session.gateway().readProjection();
        campaign.syncUiWithProjection(this, projection);
        if (uiState.isClockHoldKeyBlockedUntilRelease() || !uiState.isClockHoldKeyArmed()) {
            return;
        }
        if (projection.improvementSelections().isEnabled(Improvement.KEYBOARD_INPUT)
                && uiState.heroConfirmationSplash() == null
                && !(projection.activeScreen() == NavigationScreen.COMMAND_ROOM && uiState.isCommandRoomDoorAnimating())
                && !(projection.activeScreen() == NavigationScreen.PERSONNEL && uiState.isHireAcceptancePending())) {
            if (!inputRouter.stepLiveClockFromKeyboard(this, projection, uiState)) {
                uiState.disarmClockHoldKey();
            }
        }
    }

    void processKeyReleasedForTesting(int keyCode) {
        if (keyCode == Input.Keys.H) {
            uiState.clearClockHoldKeyBarrier();
        } else if (keyCode == Input.Keys.BACKSPACE) {
            uiState.resetBackspaceHold();
        }
    }

    void processKeyTyped(char character) {
        if (settingsOverlay.isOpen()) {
            return;
        }
        KeyboardFocusController.handleKeyTyped(uiState, character);
    }

    @Override
    public PlaySession session() {
        return session;
    }

    @Override
    public MediaRoleRepository mediaRoles() {
        return mediaRoles;
    }

    OriginalCanvasPresenter presenter() {
        return canvasPresenter;
    }

    @Override
    public DesktopUiState uiState() {
        return uiState;
    }

    @Override
    public TextCatalogue textCatalogue() {
        return textCatalogue;
    }

    DesktopInputRouter inputRouter() {
        return inputRouter;
    }

    @Override
    public SaveSlotLabelStore slotLabelStore() {
        return slotLabelStore;
    }

    @Override
    public DesktopAudioController audioController() {
        return audioController;
    }

    String statusBanner() {
        return bootstrap.statusBanner();
    }

    OpeningIntroController openingIntroForTesting() {
        return intro.controllerForTesting();
    }

    void setOpeningCutscenePresentationForTesting(OpeningCutscenePresentation presentation) {
        intro.setPresentationForTesting(presentation);
    }

    boolean isOpeningIntroActive() {
        return intro.isActive();
    }

    ApplicationPreferences rememberedPreferencesForTesting() {
        return preferences.current();
    }

    boolean isSettingsOverlayOpen() {
        return settingsOverlay.isOpen();
    }

    SettingsOverlayController settingsOverlayForTesting() {
        return settingsOverlay;
    }

    void setBackBufferSizeForTesting(int framebufferW, int framebufferH) {
        this.lastBackBufferW = framebufferW;
        this.lastBackBufferH = framebufferH;
    }

    @Override
    public SceneViewport activeLogicalViewportFor(int logicalW, int logicalH) {
        return canvasPresenter.activeLogicalViewport(
                IndexedCanvas.WIDTH,
                IndexedCanvas.HEIGHT,
                logicalW,
                logicalH,
                lastBackBufferWidthFor(logicalW),
                lastBackBufferHeightFor(logicalH));
    }

    SceneViewport activeIntroLogicalViewport(int logicalW, int logicalH, int fbW, int fbH) {
        return intro.activeLogicalViewport(logicalW, logicalH, fbW, fbH);
    }

    @Override
    public boolean startOpeningIntro() {
        return intro.start(
                () -> {
                    music.clearLastScreen();
                    campaign.clearPresentedFrameKey();
                },
                () -> bootstrap.reportMissingMedia(session.gateway().readProjection()),
                campaign::handleRuntimeMediaFailure);
    }

    AdmittedMediaSet resolveCutsceneMediaSet() {
        return intro.resolveCutsceneMediaSet();
    }

    @Override
    public CommandOutcome dispatchFromUi(GameCommand command) {
        SessionProjection before = command instanceof GameCommand.AdvanceOpportunity
                ? session.gateway().readProjection()
                : null;
        long beforeVisual = before != null ? session.visualRevisionFor(before) : -1L;
        CommandOutcome outcome =
                session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.POINTER, command));
        applyCommandPostEffects(command, outcome);
        boolean skipSync = before != null
                && outcome.status() == CommandStatus.APPLIED
                && outcome.projection() != null
                && session.visualRevisionFor(outcome.projection()) == beforeVisual;
        recordOutcome(outcome, skipSync);
        return outcome;
    }

    @Override
    public int preferredMusicTrack() {
        return preferences.preferredMusicTrack();
    }

    @Override
    public void persistPreferredMusicTrack(int trackNumber) {
        preferences.persistPreferredMusicTrack(trackNumber);
    }

    @Override
    public MusicFormat preferredMusicFormat() {
        return preferences.preferredMusicFormat();
    }

    @Override
    public void persistPreferredMusicFormat(MusicFormat format) {
        preferences.persistPreferredMusicFormat(format);
        syncOverlaySettings();
    }

    @Override
    public void setInMemoryMusicFormatForNoMedia(MusicFormat format) {
        preferences.setInMemoryMusicFormatForNoMedia(format);
        syncOverlaySettings();
    }

    @Override
    public boolean preferredMusicDspEnabled() {
        return preferences.preferredMusicDspEnabled();
    }

    @Override
    public void persistPreferredMusicDspEnabled(boolean enabled) {
        preferences.persistPreferredMusicDspEnabled(enabled);
        syncOverlaySettings();
    }

    @Override
    public void setInMemoryMusicDspForNoMedia(boolean enabled) {
        preferences.setInMemoryMusicDspForNoMedia(enabled);
        syncOverlaySettings();
    }

    void handleRuntimeMediaFailure(AdmittedMediaSet mediaSet, MediaVerificationException ex) {
        campaign.handleRuntimeMediaFailure(mediaSet, ex);
    }

    void seedPresentedFrameKeyForTesting(SessionProjection projection, List<SaveSlotSummary> summaries) {
        campaign.seedPresentedFrameKey(projection, summaries, textCatalogue.locale());
    }

    boolean hasCachedPresentedFrameForTesting() {
        return campaign.hasCachedPresentedFrame();
    }

    Object presentedFrameKeyForTesting(SessionProjection projection, List<SaveSlotSummary> summaries) {
        return campaign.presentedFrameKey(projection, summaries, textCatalogue.locale());
    }

    boolean syncScreenMusicForTesting(NavigationScreen screen) {
        return campaign.syncScreenMusic(screen);
    }

    boolean renderDirectVictoryEndingOrRecover(SessionProjection projection, int width, int height) {
        return campaign.renderDirectVictoryEndingOrRecover(projection, width, height);
    }

    void handleMediaBindingChangeForTesting(AdmittedMediaSet mediaSet) {
        campaign.handleMediaBindingChange(mediaSet);
    }

    boolean verifyVictoryEndingMediaIfNeededForTesting(SessionProjection projection) {
        return campaign.verifyVictoryEndingMediaIfNeeded(projection);
    }

    void setSmokeCursorPosition(double logicalX, double logicalY) {
        smokeCursorX = logicalX;
        smokeCursorY = logicalY;
    }

    void clearSmokeCursorPosition() {
        smokeCursorX = Double.NaN;
        smokeCursorY = Double.NaN;
    }

    @Override
    public void dispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        Throwable failure = runCleanupStep(null, intro::dispose);
        failure = runCleanupStep(failure, () -> cursorController.restoreNormal(windowCursorBridge));
        failure = runCleanupStep(failure, bootstrap::cancelChooser);
        failure = runCleanupStep(failure, audioController::dispose);
        SettingsOverlayView overlayView = settingsOverlayView;
        settingsOverlayView = null;
        failure = runCleanupStep(
                failure,
                () -> DesktopResources.dispose(
                        canvasPresenter,
                        mediaBootstrapRenderer,
                        newGameSetupRenderer,
                        overlayView != null ? overlayView::dispose : null,
                        uiState.groundCombatPresentation()::dispose,
                        uiState.victoryEndingPresentation()::dispose));
        mediaBootstrapRenderer = null;
        newGameSetupRenderer = null;
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
        if (failure instanceof Error error) {
            throw error;
        }
    }

    private void observeVsyncFallback(double deltaSeconds) {
        int priorCap = vsyncFallbackMonitor.activeSafetyCapFps();
        vsyncFallbackMonitor
                .observeFrame(deltaSeconds, this::queryMaxConnectedMonitorHz)
                .ifPresent(adjustment -> {
                    if (Gdx.graphics instanceof Lwjgl3Graphics lwjgl3) {
                        lwjgl3.setForegroundFPS(adjustment.foregroundFps());
                    }
                    if (adjustment.fallbackTriggered()) {
                        int observedHz = vsyncFallbackMonitor.lastObservedMonitorHz();
                        if (observedHz >= VsyncFallbackMonitor.MIN_VALID_MONITOR_HZ) {
                            LOG.warn(
                                    "Measured {} FPS above strict threshold for {} Hz display; enabling {} FPS safety cap",
                                    String.format(Locale.ROOT, "%.1f", vsyncFallbackMonitor.lastMeasuredFps()),
                                    observedHz,
                                    adjustment.foregroundFps());
                        } else {
                            LOG.warn(
                                    "Measured {} FPS above {} FPS ceiling for unreported-Hz display; enabling {} FPS safety cap",
                                    String.format(Locale.ROOT, "%.1f", vsyncFallbackMonitor.lastMeasuredFps()),
                                    priorCap,
                                    adjustment.foregroundFps());
                        }
                    } else {
                        LOG.info(
                                "Raised foreground safety ceiling to {} FPS for {} Hz display",
                                adjustment.foregroundFps(),
                                vsyncFallbackMonitor.lastObservedMonitorHz());
                    }
                });
    }

    private boolean processPointerFrame(
            int buttonMask, boolean shiftHeld, double logicalX, double logicalY, int viewportW, int viewportH) {
        return processPointerObservationInternal(
                buttonMask, shiftHeld, logicalX, logicalY, viewportW, viewportH, false);
    }

    private void processPointerOutsideWindow(int buttonMask, SessionProjection projection) {
        if (intro.isActive()) {
            intro.observePointerOutside(buttonMask);
            return;
        }
        campaign.syncUiWithProjection(this, projection);
        NavigationScreen screen = projection.activeScreen();
        if (screen == NavigationScreen.EXITED) {
            return;
        }
        if (DesktopBootstrapCoordinator.isNonOriginalView(screen)) {
            boolean physicalButtonDown = (buttonMask & PointerButtons.ACTIVE_BUTTONS_MASK) != 0;
            bootstrap.admitPointer(buttonMask);
            uiState.clearPhysicalPointerOutsideWindow(physicalButtonDown);
            uiState.setHoverCaption("");
            uiState.setCursorId(0);
            return;
        }
        inputRouter.handlePointerOutsideWindow(uiState, buttonMask);
    }

    private void clearPostKeyboardGhostPointer(SessionProjection projection, int buttonMask) {
        NavigationScreen screen = projection.activeScreen();
        if (screen == NavigationScreen.EXITED || DesktopBootstrapCoordinator.isNonOriginalView(screen)) {
            return;
        }
        boolean physicalButtonDown = (buttonMask & PointerButtons.ACTIVE_BUTTONS_MASK) != 0;
        boolean keepKeyboardFocus = uiState.clearPhysicalPointerOutsideWindow(physicalButtonDown);
        if (!keepKeyboardFocus) {
            uiState.setHoverCaption("");
            uiState.setCursorId(0);
        }
    }

    private boolean processPointerObservationInternal(
            int buttonMask,
            boolean shiftHeld,
            double logicalX,
            double logicalY,
            int viewportW,
            int viewportH,
            boolean stepRateBasedHolds) {
        if (settingsOverlay.isOpen()) {
            settingsOverlay.observePointer(buttonMask, true, logicalX, logicalY, viewportW, viewportH);
            if (!settingsOverlay.isOpen()) {
                onSettingsOverlayStateTransition(false);
            }
            return false;
        }
        if (intro.isActive()) {
            int fbw = lastBackBufferWidthFor(viewportW);
            int fbh = lastBackBufferHeightFor(viewportH);
            intro.observePointer(buttonMask, true, logicalX, logicalY, viewportW, viewportH, fbw, fbh);
            return false;
        }
        SessionProjection projection = session.gateway().readProjection();
        campaign.syncUiWithProjection(this, projection);
        NavigationScreen screen = projection.activeScreen();
        if (screen == NavigationScreen.EXITED) {
            return false;
        }
        if (DesktopBootstrapCoordinator.isNonOriginalView(screen)) {
            if (!bootstrap.admitPointer(buttonMask)) {
                return false;
            }
            if (screen == NavigationScreen.MEDIA_BOOTSTRAP) {
                bootstrap.handleMediaBootstrapClick(
                        projection, logicalX, logicalY, viewportW, viewportH, this::recordOutcome);
            } else {
                bootstrap.handleNewGameSetupClick(
                        projection, logicalX, logicalY, viewportW, viewportH, this::recordOutcome);
            }
            return false;
        }
        if (stepRateBasedHolds) {
            runInputWithMediaRecovery(() -> inputRouter.processPointer(
                    this, projection, uiState, buttonMask, shiftHeld, logicalX, logicalY, viewportW, viewportH));
            return false;
        }
        boolean[] clockStepped = {false};
        runInputWithMediaRecovery(() -> clockStepped[0] = inputRouter.processPointerFrame(
                this, projection, uiState, buttonMask, shiftHeld, logicalX, logicalY, viewportW, viewportH));
        return clockStepped[0];
    }

    private void applyLiveLanguageSelection(String localeCode) {
        TextCatalogue updated = preferences.updateLanguage(localeCode);
        this.textCatalogue = updated;
        this.uiState.setTextCatalogue(updated);
        this.settingsOverlay.setTextCatalogue(updated);
        this.settingsOverlay.syncActiveLanguage(updated.locale());
        if (this.settingsOverlayView != null) {
            this.settingsOverlayView.setTextCatalogue(updated);
        }
        if (this.mediaBootstrapRenderer != null) {
            this.mediaBootstrapRenderer.setTextCatalogue(updated);
        }
        if (this.newGameSetupRenderer != null) {
            this.newGameSetupRenderer.setTextCatalogue(updated);
        }
        this.slotLabelStore.setTextCatalogue(updated);
        this.intro.setTextCatalogue(updated);
        this.bootstrap.setTextCatalogue(updated);
        campaign.clearPresentedFrameKey();
    }

    private boolean toggleSettingsOverlay(SessionProjection projection) {
        if (bootstrap.isChooserPending() || projection.activeScreen() == NavigationScreen.EXITED) {
            return false;
        }
        settingsOverlay.toggleOpen();
        onSettingsOverlayStateTransition(settingsOverlay.isOpen());
        return true;
    }

    private void onSettingsOverlayStateTransition(boolean nowOpen) {
        uiState.blockClockHoldKeyUntilRelease();
        uiState.blockBackspaceHoldUntilRelease();
        if (nowOpen) {
            uiState.setActiveHold(DesktopUiState.ActiveHold.NONE);
            cursorController.restoreNormal(windowCursorBridge);
        }
        inputRouter.disarmAll();
        bootstrap.disarmPointerGate();
        intro.disarmPointerForSettingsOverlay();
    }

    private void routePointerToSettingsOverlay(
            boolean inputPointerActive, int buttonMask, double[] frameCursor, int logicalW, int logicalH) {
        boolean wasOpen = settingsOverlay.isOpen();
        boolean inWindow = inputPointerActive && frameCursor != null;
        double lx = inWindow ? frameCursor[0] : Double.NaN;
        double ly = inWindow ? frameCursor[1] : Double.NaN;
        settingsOverlay.observePointer(buttonMask, inWindow, lx, ly, logicalW, logicalH);
        if (wasOpen && !settingsOverlay.isOpen()) {
            onSettingsOverlayStateTransition(false);
        }
    }

    private void pollSettingsOverlayKeys() {
        if (Gdx.input == null) {
            return;
        }
        for (int key : SETTINGS_OVERLAY_KEYS) {
            if (!settingsOverlay.isOpen()) {
                return;
            }
            if (Gdx.input.isKeyJustPressed(key)) {
                boolean wasOpen = settingsOverlay.isOpen();
                settingsOverlay.handleKeyDown(mapToSettingsKey(key));
                if (wasOpen && !settingsOverlay.isOpen()) {
                    onSettingsOverlayStateTransition(false);
                }
            }
        }
    }

    private static SettingsOverlayKey mapToSettingsKey(int keyCode) {
        return switch (keyCode) {
            case Input.Keys.F12 -> SettingsOverlayKey.TOGGLE_OVERLAY;
            case Input.Keys.ESCAPE -> SettingsOverlayKey.CLOSE;
            case Input.Keys.TAB -> SettingsOverlayKey.NEXT_TAB;
            case Input.Keys.UP -> SettingsOverlayKey.UP;
            case Input.Keys.DOWN -> SettingsOverlayKey.DOWN;
            case Input.Keys.LEFT -> SettingsOverlayKey.LEFT;
            case Input.Keys.RIGHT -> SettingsOverlayKey.RIGHT;
            case Input.Keys.ENTER, Input.Keys.NUMPAD_ENTER, Input.Keys.SPACE -> SettingsOverlayKey.CONFIRM;
            default -> SettingsOverlayKey.OTHER;
        };
    }

    private SettingsOverlayView ensureSettingsOverlayView() {
        if (settingsOverlayView == null) {
            settingsOverlayView = new GlSettingsOverlayRenderer(textCatalogue);
        }
        return settingsOverlayView;
    }

    private void applyCommandPostEffects(GameCommand command, CommandOutcome outcome) {
        if (outcome.status() != CommandStatus.APPLIED) {
            return;
        }
        // Register the launch before recordOutcome synchronises the new blocking notice.
        if (command instanceof GameCommand.DeployCarriedSatellite deployment
                && session.gateway().readProjection().campaign() instanceof CampaignView.Active active
                && active.pendingNotice() instanceof PendingNoticeView.CampaignAlert loss
                && "SATELLITE_LOST".equals(loss.kind())
                && deployment.bodyId().equals(loss.targetId())) {
            uiState.survey().deferSatelliteLoss(loss);
        }
        if (command instanceof GameCommand.OpenPersonnel) {
            uiState.enterCommandersFromRoom();
        }
        if (command instanceof GameCommand.SelectHero selectHero) {
            startHeroConfirmationSplash(selectHero.hero());
        }
        if (command instanceof GameCommand.LoadSave) {
            uiState.resetMessagesReadHistory();
        }
    }

    private void startHeroConfirmationSplash(HeroId hero) {
        ApplicationPreferences current = preferences.current();
        if (current.shouldPlayClassicHeroTransition(allowClassicHeroTransitionOnFirstPlay)) {
            if (!current.gameplay().classicHeroTransitionSeen()) {
                preferences.persistClassicHeroTransitionSeen();
                syncOverlaySettings();
            }
            boolean fmMode = preferences.preferredMusicFormat() == MusicFormat.FM;
            uiState.showClassicHeroConfirmationSplash(hero, fmMode);
            if (fmMode) {
                audioController.stopMusic();
                audioController.playHeroSelectSfx(session.admittedMediaSet().orElse(null), UiSfxAsset.SELECT1);
            }
            return;
        }
        uiState.showHeroConfirmationSplash(hero, DesktopUiState.DEFAULT_HERO_SPLASH_FRAMES);
    }

    private void dispatchPendingHeroAudioCue() {
        HeroConfirmationSequence.AudioCue cue = uiState.consumePendingHeroAudioCue();
        if (cue == HeroConfirmationSequence.AudioCue.NONE) {
            return;
        }
        AdmittedMediaSet mediaSet = session.admittedMediaSet().orElse(null);
        switch (cue) {
            case PLAY_SELECT_TWO -> audioController.playHeroSelectSfx(mediaSet, UiSfxAsset.SELECT2);
            case PLAY_SELECT_THREE -> audioController.playHeroSelectSfx(mediaSet, UiSfxAsset.SELECT3);
            case STOP_SELECT_SFX -> audioController.stopHeroSelectSfx();
            case NONE -> {}
        }
    }

    private void applyLiveGameplayChange(GameplayChange change) {
        try {
            switch (change.setting()) {
                case PLAY_INTRO_ON_LAUNCH -> preferences.persistPlayIntroOnLaunch(change.enabled());
                case CLASSIC_HERO_TRANSITION -> preferences.persistClassicHeroTransition(change.enabled());
                case TOOLBAR_INTERLACE -> {
                    preferences.persistClassicToolbarInterlace(change.enabled());
                    uiState.setToolbarInterlaceEnabled(
                            allowScreenTransitions && preferences.current().isClassicToolbarInterlaceEnabled());
                    campaign.clearPresentedFrameKey();
                }
                case TOOLBAR_PAGE_SCROLL -> {
                    preferences.persistClassicToolbarPageScroll(change.enabled());
                    uiState.setToolbarPageScrollEnabled(
                            allowScreenTransitions && preferences.current().isClassicToolbarPageScrollEnabled());
                    campaign.clearPresentedFrameKey();
                }
                case SCREEN_FADES -> {
                    preferences.persistClassicScreenFades(change.enabled());
                    uiState.setScreenFadesEnabled(
                            allowScreenTransitions && preferences.current().isClassicScreenFadesEnabled());
                    campaign.clearPresentedFrameKey();
                }
            }
        } finally {
            syncOverlaySettings();
        }
    }

    private void syncTransitionPreferences() {
        ApplicationPreferences current = preferences.current();
        uiState.setToolbarInterlaceEnabled(allowScreenTransitions && current.isClassicToolbarInterlaceEnabled());
        uiState.setToolbarPageScrollEnabled(allowScreenTransitions && current.isClassicToolbarPageScrollEnabled());
        uiState.setScreenFadesEnabled(allowScreenTransitions && current.isClassicScreenFadesEnabled());
    }

    private void applyLiveAudioChange(AudioChange change) {
        runInputWithMediaRecovery(() -> {
            try {
                switch (change) {
                    case AudioChange.Toggle toggle -> {
                        switch (toggle.setting()) {
                            case MUTE_AUDIO -> preferences.persistAudioMuted(toggle.enabled());
                            case MUSIC_DSP -> applyLiveMusicDspFromOverlay(toggle.enabled());
                            case MUSIC_VOLUME, EFFECTS_VOLUME, MUSIC_FORMAT ->
                                throw new IllegalArgumentException("Not a toggle audio setting: " + toggle.setting());
                        }
                    }
                    case AudioChange.Volume volume -> {
                        switch (volume.setting()) {
                            case MUSIC_VOLUME -> preferences.persistMusicVolume(volume.percent());
                            case EFFECTS_VOLUME -> preferences.persistEffectsVolume(volume.percent());
                            default ->
                                throw new IllegalArgumentException("Not a volume audio setting: " + volume.setting());
                        }
                    }
                    case AudioChange.MusicFormatSelected selected -> applyLiveMusicFormatFromOverlay(selected.format());
                }
            } finally {
                syncOverlaySettings();
            }
        });
    }

    private void applyLiveMusicFormatFromOverlay(MusicFormat targetFormat) {
        AdmittedMediaSet mediaSet = session.admittedMediaSet().orElse(null);
        if (mediaSet == null) {
            audioController.switchMusicFormat(null, targetFormat);
            preferences.setInMemoryMusicFormatForNoMedia(targetFormat);
            uiState.setDiskMusicFormat(targetFormat);
            campaign.clearPresentedFrameKey();
        } else if (audioController.isBackendEnabled() && audioController.switchMusicFormat(mediaSet, targetFormat)) {
            preferences.persistPreferredMusicFormat(targetFormat);
            uiState.setDiskMusicFormat(targetFormat);
            campaign.clearPresentedFrameKey();
        }
    }

    private void applyLiveMusicDspFromOverlay(boolean enabled) {
        AdmittedMediaSet mediaSet = session.admittedMediaSet().orElse(null);
        if (mediaSet == null) {
            audioController.setMusicDspEnabled(enabled);
            preferences.setInMemoryMusicDspForNoMedia(enabled);
            uiState.setDiskMusicDspEnabled(enabled);
            campaign.clearPresentedFrameKey();
        } else if (audioController.isBackendEnabled() && audioController.setMusicDspEnabled(enabled)) {
            preferences.persistPreferredMusicDspEnabled(enabled);
            uiState.setDiskMusicDspEnabled(enabled);
            campaign.clearPresentedFrameKey();
        }
    }

    private void syncOverlaySettings() {
        ApplicationPreferences current = preferences.current();
        settingsOverlay.syncGameplaySettings(GameplaySettingsState.from(current));
        settingsOverlay.syncAudioSettings(AudioSettingsState.from(current));
    }

    private void recordOutcome(CommandOutcome outcome) {
        recordOutcome(outcome, false);
    }

    private void recordOutcome(CommandOutcome outcome, boolean skipSync) {
        if (outcome.status() == CommandStatus.REJECTED || outcome.status() == CommandStatus.SESSION_FAULTED) {
            bootstrap.setStatusBanner(DesktopInputSupport.formatOutcomeDetail(outcome, textCatalogue));
        } else {
            bootstrap.clearStatusBanner();
        }
        if (!skipSync) {
            campaign.syncUiWithProjection(this, session.gateway().readProjection());
        }
    }

    private void runInputWithMediaRecovery(Runnable action) {
        try {
            action.run();
        } catch (MediaVerificationException ex) {
            AdmittedMediaSet mediaSet = session.admittedMediaSet().orElse(null);
            if (mediaSet != null) {
                campaign.handleRuntimeMediaFailure(mediaSet, ex);
            } else {
                throw ex;
            }
        }
    }

    private NavigationScreen renderCurrentView(
            SessionProjection projection, int logicalW, int logicalH, int backBufferW, int backBufferH, int ticks) {
        NavigationScreen screen = projection.activeScreen();
        if (screen == NavigationScreen.MEDIA_BOOTSTRAP) {
            campaign.clearPresentedFrameKey();
            if (Gdx.gl == null) {
                return screen;
            }
            ensurePreCampaignRenderers();
            mediaBootstrapRenderer.render(
                    projection,
                    bootstrap.statusBanner(),
                    bootstrap.isChooserPending(),
                    DesktopBootstrapCoordinator.canRetryMedia(projection),
                    logicalW,
                    logicalH,
                    backBufferH);
            return screen;
        }
        if (screen == NavigationScreen.NEW_GAME_SETUP) {
            campaign.clearPresentedFrameKey();
            if (Gdx.gl == null) {
                return screen;
            }
            ensurePreCampaignRenderers();
            newGameSetupRenderer.render(projection, logicalW, logicalH, backBufferH);
            return screen;
        }
        if (screen == NavigationScreen.VICTORY_ENDING
                && !uiState.victoryEndingPresentation().rendersToIndexedCanvas()) {
            campaign.clearPresentedFrameKey();
            if (!campaign.renderDirectVictoryEndingOrRecover(projection, backBufferW, backBufferH)) {
                return renderMediaBootstrapAfterRecovery(logicalW, logicalH, backBufferH);
            }
            return screen;
        }
        if (campaign.presentCachedOrRenderOriginal(
                projection, textCatalogue.locale(), backBufferW, backBufferH, ticks)) {
            return screen;
        }
        return renderMediaBootstrapAfterRecovery(logicalW, logicalH, backBufferH);
    }

    private NavigationScreen renderMediaBootstrapAfterRecovery(int logicalW, int logicalH, int backBufferH) {
        SessionProjection updated =
                campaign.syncUiWithProjection(this, session.gateway().readProjection());
        NavigationScreen screen = updated.activeScreen();
        if (screen == NavigationScreen.MEDIA_BOOTSTRAP && Gdx.gl != null) {
            ensurePreCampaignRenderers();
            mediaBootstrapRenderer.render(
                    updated,
                    bootstrap.statusBanner(),
                    bootstrap.isChooserPending(),
                    DesktopBootstrapCoordinator.canRetryMedia(updated),
                    logicalW,
                    logicalH,
                    backBufferH);
        }
        return screen;
    }

    private void ensurePreCampaignRenderers() {
        if (mediaBootstrapRenderer == null) {
            mediaBootstrapRenderer = new MediaBootstrapRenderer(textCatalogue);
        }
        if (newGameSetupRenderer == null) {
            newGameSetupRenderer = new NewGameSetupRenderer(textCatalogue);
        }
    }

    private int lastBackBufferWidthFor(int fallbackW) {
        return lastBackBufferW > 0 ? lastBackBufferW : Math.max(1, fallbackW);
    }

    private int lastBackBufferHeightFor(int fallbackH) {
        return lastBackBufferH > 0 ? lastBackBufferH : Math.max(1, fallbackH);
    }

    private int queryMaxConnectedMonitorHz() {
        if (Gdx.graphics == null) {
            return 0;
        }
        try {
            int maxHz = 0;
            Graphics.Monitor[] monitors = Gdx.graphics.getMonitors();
            if (monitors != null) {
                if (monitors.length == 0) {
                    return 0;
                }
                for (Graphics.Monitor monitor : monitors) {
                    if (monitor == null) {
                        continue;
                    }
                    Graphics.DisplayMode mode = Gdx.graphics.getDisplayMode(monitor);
                    if (mode != null && mode.refreshRate > maxHz) {
                        maxHz = mode.refreshRate;
                    }
                }
            } else {
                Graphics.DisplayMode mode = Gdx.graphics.getDisplayMode();
                if (mode != null && mode.refreshRate > 0) {
                    maxHz = mode.refreshRate;
                }
            }
            return maxHz;
        } catch (RuntimeException ex) {
            LOG.debug("Unable to query connected display refresh rate", ex);
            return 0;
        }
    }

    private double[] readCursorPosition() {
        if (!Double.isNaN(smokeCursorX) && !Double.isNaN(smokeCursorY)) {
            return new double[] {smokeCursorX, smokeCursorY};
        }
        if (Gdx.graphics instanceof Lwjgl3Graphics lwjgl3) {
            long handle = lwjgl3.getWindow().getWindowHandle();
            GLFW.glfwGetCursorPos(handle, glfwCursorX, glfwCursorY);
            return new double[] {glfwCursorX[0], glfwCursorY[0]};
        }
        if (Gdx.input == null) {
            return new double[] {Double.NaN, Double.NaN};
        }
        return new double[] {Gdx.input.getX(), Gdx.input.getY()};
    }

    private static double frameDeltaSeconds() {
        return Gdx.graphics != null ? Gdx.graphics.getRawDeltaTime() : PresentationClock.FIXED_STEP_SECONDS;
    }

    private static boolean currentShiftHeld() {
        return Gdx.input != null
                && (Gdx.input.isKeyPressed(Input.Keys.SHIFT_LEFT) || Gdx.input.isKeyPressed(Input.Keys.SHIFT_RIGHT));
    }

    private boolean pollKeyboardDiscreteActions(boolean shift, SessionProjection projection) {
        if (Gdx.input == null) {
            return false;
        }
        NavigationScreen screen = projection.activeScreen();
        if (screen == NavigationScreen.ALIEN_SCENE
                || (screen == NavigationScreen.ALIEN_TALK && uiState.isPrisonerIntroActive())
                || (screen == NavigationScreen.COMMAND_ROOM
                        && uiState.commandRoomHologram().isActive())) {
            if (Gdx.input.isKeyJustPressed(Input.Keys.ANY_KEY)) {
                return processKeyDown(Input.Keys.SPACE, shift);
            }
        }
        boolean clockStepped = false;
        for (int key : POLLED_KEYS) {
            if (Gdx.input.isKeyJustPressed(key)) {
                clockStepped |= processKeyDown(key, shift);
            }
        }
        return clockStepped;
    }

    private boolean stepHeldClockKey() {
        if (uiState.isClockHoldKeyBlockedUntilRelease() || !uiState.isClockHoldKeyArmed()) {
            return false;
        }
        SessionProjection projection = session.gateway().readProjection();
        campaign.syncUiWithProjection(this, projection);
        if (projection.improvementSelections().isEnabled(Improvement.KEYBOARD_INPUT)
                && uiState.heroConfirmationSplash() == null
                && !(projection.activeScreen() == NavigationScreen.COMMAND_ROOM && uiState.isCommandRoomDoorAnimating())
                && !(projection.activeScreen() == NavigationScreen.PERSONNEL && uiState.isHireAcceptancePending())) {
            if (!inputRouter.stepLiveClockFromKeyboard(this, projection, uiState)) {
                uiState.disarmClockHoldKey();
                return false;
            }
            return true;
        }
        return false;
    }

    private void stepPassiveCampaignClock(SessionProjection projection) {
        inputRouter.stepPassiveClock(this, projection, uiState);
    }

    private void stepHeldBackspaceKey() {
        SessionProjection projection = session.gateway().readProjection();
        campaign.syncUiWithProjection(this, projection);
        boolean anyInlineActive = uiState.inlineEditorKind() != DesktopUiState.InlineEditorKind.NONE
                || uiState.fleet().isInlineTextActive(projection.activeScreen());
        if (!anyInlineActive) {
            uiState.resetBackspaceHold();
            return;
        }
        if (uiState.stepBackspaceHoldTick()) {
            KeyboardFocusController.handleKeyDown(this, projection, uiState, inputRouter, Input.Keys.BACKSPACE, false);
        }
    }

    private static int currentMouseButtonMask() {
        if (Gdx.input == null) {
            return 0;
        }
        int mask = 0;
        if (Gdx.input.isButtonPressed(Input.Buttons.LEFT)) {
            mask |= PointerButtons.LEFT_BUTTON_BIT;
        }
        if (Gdx.input.isButtonPressed(Input.Buttons.RIGHT)) {
            mask |= PointerButtons.RIGHT_BUTTON_BIT;
        }
        return mask;
    }

    private static SaveSlotLabelStore createSlotLabelStore(PreferencesWriter writer, TextCatalogue textCatalogue) {
        return writer.configDirectory()
                .map(dir -> SaveSlotLabelStore.forDirectory(dir, textCatalogue))
                .orElseGet(() -> SaveSlotLabelStore.inMemory(textCatalogue));
    }

    private static Throwable runCleanupStep(Throwable prior, Runnable step) {
        try {
            step.run();
            return prior;
        } catch (Throwable ex) {
            if (prior == null) {
                return ex;
            }
            prior.addSuppressed(ex);
            return prior;
        }
    }
}
