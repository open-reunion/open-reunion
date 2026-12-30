package org.openreunion.desktop;

import com.badlogic.gdx.Application;
import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Files.FileType;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Graphics;
import com.badlogic.gdx.backends.lwjgl3.audio.Lwjgl3Audio;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.glutils.HdpiMode;
import com.badlogic.gdx.utils.ScreenUtils;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWImage;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.cutscene.CutsceneArtworkOverrideSource;
import org.openreunion.diagnostics.OperationalFailure;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.i18n.TextCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.platform.UserDirectories;
import org.openreunion.io.platform.UserDirectories.DirectoryKind;
import org.openreunion.io.preferences.PreferencesException;
import org.openreunion.io.preferences.PreferencesLoadOutcome;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.preferences.PreferencesStore;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.ScalingMode;
import org.openreunion.preferences.WindowPreferences;
import org.openreunion.session.PlaySession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;

/** Opens the desktop window and closes logging when the backend stops. */
public final class DesktopLauncher {
    private static final Logger LOG = LoggerFactory.getLogger(DesktopLauncher.class);

    static MediaRecipe loadProductionRecipe() {
        return MediaManifestLoader.loadDefault();
    }

    private static final String APPLICATION_ID = "org.openreunion";
    private static final String WINDOW_ICON = "org/openreunion/desktop/icons/icon-256.png";

    private DesktopLauncher() {}

    /** Called by the desktop backend after GLFW resets hints for each new window. */
    public static void applyDesktopIdentity() {
        switch (GLFW.glfwGetPlatform()) {
            case GLFW.GLFW_PLATFORM_WAYLAND -> GLFW.glfwWindowHintString(GLFW.GLFW_WAYLAND_APP_ID, APPLICATION_ID);
            case GLFW.GLFW_PLATFORM_X11 -> {
                GLFW.glfwWindowHintString(GLFW.GLFW_X11_CLASS_NAME, APPLICATION_ID);
                GLFW.glfwWindowHintString(GLFW.GLFW_X11_INSTANCE_NAME, APPLICATION_ID);
            }
            default -> { // Windows and macOS use native launcher metadata.
            }
        }
    }

    private static void submitWaylandIcon() {
        // The initial window is hidden. Wait for the first render so the toplevel exists.
        if (!(Gdx.graphics instanceof Lwjgl3Graphics graphics)) {
            return;
        }
        // libGDX skips Wayland icons. GLFW can submit an RGBA icon on supporting compositors.
        if (GLFW.glfwGetPlatform() != GLFW.GLFW_PLATFORM_WAYLAND) {
            return;
        }
        var pixels = new Pixmap(Gdx.files.classpath(WINDOW_ICON));
        try (var images = GLFWImage.malloc(1)) {
            images.width(pixels.getWidth()).height(pixels.getHeight()).pixels(pixels.getPixels());
            GLFW.glfwSetWindowIcon(graphics.getWindow().getWindowHandle(), images);
        } finally {
            pixels.dispose();
        }
    }

    /** Runs the pre-campaign desktop entry window until closed and propagates fatal desktop failures. */
    public static void main(String[] args) {
        LaunchOptions options;
        try {
            options = parseArgs(args);
        } catch (IllegalArgumentException ex) {
            System.err.println(ex.getMessage());
            System.exit(2);
            return;
        }
        launchProduction(options);
    }

    static void launchProduction(LaunchOptions options) {
        var preLaunchFailures = new DesktopFailures();
        WindowPreferences windowPreferences = WindowPreferences.DEFAULTS;
        TextCatalogue textCatalogue = TextCatalogueLoader.loadEnglish();
        DesktopApplication application;
        try {
            DesktopLogging.initialise();
            PreferencesPersistence preferencesPersistence = resolvePreferencesPersistence(options);
            LoadedPreferences loaded = loadBasePreferences(preferencesPersistence);
            ApplicationPreferences basePreferences = loaded.preferences();
            ApplicationPreferences sessionPreferences = options.mediaDirectory()
                    .map(basePreferences::withMediaDirectory)
                    .orElse(basePreferences);
            textCatalogue = TextCatalogueLoader.loadForLocaleOrFallback(sessionPreferences.language());
            windowPreferences = sessionPreferences.window();
            DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
            SaveStorage saveStorage = resolveSaveStorage(options);
            PlaySession session = PlaySession.create(
                    catalogue,
                    NewGameSeedLoader.loadStandard(catalogue),
                    sessionPreferences,
                    loadProductionRecipe(),
                    saveStorage);
            var appBuilder = DesktopApplication.launcherBuilder(session, loaded, preferencesPersistence)
                    .textCatalogue(textCatalogue)
                    .cutsceneArtworkOverrides(resolveCutsceneArtworkOverrides(options));
            options.scalingMode().ifPresent(appBuilder::sessionScalingOverride);
            application = appBuilder.build();
        } catch (RuntimeException | Error failure) {
            preLaunchFailures.fail("desktop pre-launch initialisation", failure, () -> {}, () -> {});
            try {
                DesktopLogging.shutdown();
            } catch (RuntimeException | Error shutdownFailure) {
                if (shutdownFailure != failure) {
                    failure.addSuppressed(shutdownFailure);
                }
            }
            throw failure;
        }
        runWindowAfterLoggingInit(application, windowPreferences, textCatalogue);
    }

    static void launch(Window window) {
        launch(window, WindowPreferences.DEFAULTS);
    }

    static void launch(Window window, WindowPreferences windowPreferences) {
        DesktopLogging.initialise();
        runWindowAfterLoggingInit(window, windowPreferences);
    }

    record LoadedPreferences(ApplicationPreferences preferences, String startupBanner, boolean untrustedExistingFile) {}

    private static final int MAX_FAILURE_SUMMARY_CHARS = 200;

    static LoadedPreferences loadBasePreferences(PreferencesPersistence preferencesPersistence) {
        Objects.requireNonNull(preferencesPersistence, "preferencesPersistence");
        return switch (preferencesPersistence.loadWithRecovery()) {
            case PreferencesLoadOutcome.Loaded(ApplicationPreferences prefs) -> new LoadedPreferences(prefs, "", false);
            case PreferencesLoadOutcome.QuarantinedAndReset(
                    ApplicationPreferences prefs,
                    String backupFileName,
                    PreferencesException cause) -> {
                LOG.warn(
                        "Preferences file could not be loaded ({}); backed up to {} and reset to defaults",
                        summarisePreferencesFailure(cause),
                        backupFileName);
                LOG.info("Preferences load failure details", cause);
                yield new LoadedPreferences(
                        prefs,
                        TextCatalogueLoader.loadEnglish().get(TextKey.PLATFORM_PREFS_QUARANTINED_WARNING),
                        false);
            }
            case PreferencesLoadOutcome.UnreadablePreserved(
                    ApplicationPreferences prefs,
                    PreferencesException cause) -> {
                OperationalFailure.report(LOG, Level.WARN, "Failed to load preferences; starting with defaults", cause);
                yield new LoadedPreferences(
                        prefs, TextCatalogueLoader.loadEnglish().get(TextKey.PLATFORM_PREFS_LOAD_WARNING), true);
            }
        };
    }

    private static String summarisePreferencesFailure(PreferencesException cause) {
        String message = cause.getMessage();
        if (message == null || message.isBlank()) {
            return cause.getClass().getSimpleName();
        }
        String firstLine = "";
        int start = 0;
        int len = message.length();
        while (start < len) {
            int end = start;
            while (end < len && message.charAt(end) != '\n' && message.charAt(end) != '\r') {
                end++;
            }
            String candidate = message.substring(start, end).trim();
            if (!candidate.isEmpty()) {
                firstLine = candidate;
                break;
            }
            start = end + 1;
        }
        if (firstLine.isEmpty()) {
            return cause.getClass().getSimpleName();
        }
        int jacksonClassIdx = firstLine.indexOf(" (class ");
        if (jacksonClassIdx > 0) {
            firstLine = firstLine.substring(0, jacksonClassIdx).trim();
        }
        int jacksonLocIdx = firstLine.indexOf(" at [");
        if (jacksonLocIdx > 0) {
            firstLine = firstLine.substring(0, jacksonLocIdx).trim();
        }
        String sanitised = sanitiseLogLine(firstLine);
        if (sanitised.length() > MAX_FAILURE_SUMMARY_CHARS) {
            return sanitised.substring(0, MAX_FAILURE_SUMMARY_CHARS - 3) + "...";
        }
        return sanitised;
    }

    private static String sanitiseLogLine(String text) {
        StringBuilder out = null;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (Character.isISOControl(ch)) {
                if (out == null) {
                    out = new StringBuilder(text.length()).append(text, 0, i);
                }
                out.append(' ');
            } else if (out != null) {
                out.append(ch);
            }
        }
        return out != null ? out.toString() : text;
    }

    private static void runWindowAfterLoggingInit(Window window, WindowPreferences windowPreferences) {
        runWindowAfterLoggingInit(window, windowPreferences, TextCatalogueLoader.loadEnglish());
    }

    private static void runWindowAfterLoggingInit(
            Window window, WindowPreferences windowPreferences, TextCatalogue textCatalogue) {
        Thread.UncaughtExceptionHandler previousHandler = Thread.getDefaultUncaughtExceptionHandler();
        try {
            Thread.setDefaultUncaughtExceptionHandler((_, failure) -> {
                window.recordFailure("uncaught desktop thread", failure);
                Application application = Gdx.app;
                if (application != null) {
                    application.postRunnable(application::exit);
                }
            });
            var configuration = new Lwjgl3ApplicationConfiguration();
            configuration.setTitle(textCatalogue.get(TextKey.PLATFORM_WINDOW_TITLE));

            configuration.setWindowIcon(
                    FileType.Classpath,
                    WINDOW_ICON,
                    "org/openreunion/desktop/icons/icon-128.png",
                    "org/openreunion/desktop/icons/icon-48.png",
                    "org/openreunion/desktop/icons/icon-32.png",
                    "org/openreunion/desktop/icons/icon-16.png");
            if (windowPreferences.maximised()) {
                configuration.setMaximized(true);
            }
            configuration.setWindowedMode(windowPreferences.width(), windowPreferences.height());
            configuration.setHdpiMode(HdpiMode.Logical);
            configuration.useVsync(true);
            configuration.setIdleFPS(VsyncFallbackMonitor.FALLBACK_FPS);
            configuration.setForegroundFPS(VsyncFallbackMonitor.STARTUP_SAFETY_CAP_FPS);
            configuration.disableAudio(Boolean.getBoolean("openreunion.disableAudio"));
            // Override libGDX's createAudio(...) to install DesktopOpenAlAudio. In libGDX 1.14.2,
            // OpenALLwjgl3Audio's background observer calls switchOutputDevice(null) (alcReopenDeviceSOFT) whenever any
            // unrelated enumerated output sink appears or disappears (for example AirPlay/RAOP, Bluetooth, USB, or
            // HDMI sinks), causing brief playback break-ups even when the active OS default device has not changed.
            // DesktopOpenAlAudio skips redundant default-device reopens while preserving disconnect recovery, genuine
            // OS default-device changes, and explicit named switches.
            new Lwjgl3Application(window, configuration) {
                @Override
                public Lwjgl3Audio createAudio(Lwjgl3ApplicationConfiguration config) {
                    return new DesktopOpenAlAudio();
                }
            };
        } catch (RuntimeException | Error failure) {
            window.recordFailure("desktop launch or lifecycle", failure);
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previousHandler);
            try {
                DesktopLogging.shutdown();
            } catch (RuntimeException | Error failure) {
                window.recordFailure("logging shutdown", failure);
            }
        }
        window.rethrowFailure();
    }

    static final class LaunchOptions {
        private final Path mediaDirectory;
        private final Path configDirectory;
        private final Path saveDirectory;
        private final boolean ephemeralPreferences;
        private final ScalingMode scalingMode;
        private final Path cutsceneOverrideDirectory;

        LaunchOptions(
                Path mediaDirectory,
                Path configDirectory,
                Path saveDirectory,
                boolean ephemeralPreferences,
                ScalingMode scalingMode,
                Path cutsceneOverrideDirectory) {
            this.mediaDirectory = mediaDirectory;
            this.configDirectory = configDirectory;
            this.saveDirectory = saveDirectory;
            this.ephemeralPreferences = ephemeralPreferences;
            this.scalingMode = scalingMode;
            this.cutsceneOverrideDirectory = cutsceneOverrideDirectory;
        }

        Optional<Path> mediaDirectory() {
            return Optional.ofNullable(mediaDirectory);
        }

        Optional<Path> configDirectory() {
            return Optional.ofNullable(configDirectory);
        }

        Optional<Path> saveDirectory() {
            return Optional.ofNullable(saveDirectory);
        }

        boolean ephemeralPreferences() {
            return ephemeralPreferences;
        }

        Optional<ScalingMode> scalingMode() {
            return Optional.ofNullable(scalingMode);
        }

        Optional<Path> cutsceneOverrideDirectory() {
            return Optional.ofNullable(cutsceneOverrideDirectory);
        }

        @Override
        public boolean equals(Object obj) {
            return obj instanceof LaunchOptions other
                    && ephemeralPreferences == other.ephemeralPreferences
                    && Objects.equals(mediaDirectory, other.mediaDirectory)
                    && Objects.equals(configDirectory, other.configDirectory)
                    && Objects.equals(saveDirectory, other.saveDirectory)
                    && scalingMode == other.scalingMode
                    && Objects.equals(cutsceneOverrideDirectory, other.cutsceneOverrideDirectory);
        }

        @Override
        public int hashCode() {
            return Objects.hash(
                    mediaDirectory,
                    configDirectory,
                    saveDirectory,
                    ephemeralPreferences,
                    scalingMode,
                    cutsceneOverrideDirectory);
        }

        @Override
        public String toString() {
            return "LaunchOptions[mediaDirectory="
                    + mediaDirectory
                    + ", configDirectory="
                    + configDirectory
                    + ", saveDirectory="
                    + saveDirectory
                    + ", ephemeralPreferences="
                    + ephemeralPreferences
                    + ", scalingMode="
                    + scalingMode
                    + ", cutsceneOverrideDirectory="
                    + cutsceneOverrideDirectory
                    + "]";
        }
    }

    static LaunchOptions parseArgs(String[] args) {
        Path mediaDir = readPropertyPath("openreunion.mediaDir");
        Path configDir = readPropertyPath(DirectoryKind.CONFIG.propertyName());
        Path saveDir = readPropertyPath(DirectoryKind.SAVE.propertyName());
        Path cutsceneOverrideDir = readPropertyPath("openreunion.cutsceneOverrideDir");
        ScalingMode scalingMode = null;
        boolean ephemeralPreferences = false;

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            switch (arg) {
                case "--media-dir" -> mediaDir = requireDirectoryArg(args, ++i, "--media-dir");
                case "--config-dir" -> configDir = requireDirectoryArg(args, ++i, "--config-dir");
                case "--save-dir" -> saveDir = requireDirectoryArg(args, ++i, "--save-dir");
                case "--cutscene-override-dir" ->
                    cutsceneOverrideDir = requireDirectoryArg(args, ++i, "--cutscene-override-dir");
                case "--scaling" -> scalingMode = requireScalingModeArg(args, ++i, "--scaling");
                case "--ephemeral-preferences" -> ephemeralPreferences = true;
                default -> throw new IllegalArgumentException("Unknown desktop launcher argument: " + arg);
            }
        }
        if (scalingMode == null) {
            scalingMode = readPropertyScalingMode("openreunion.scaling");
        }
        return new LaunchOptions(mediaDir, configDir, saveDir, ephemeralPreferences, scalingMode, cutsceneOverrideDir);
    }

    static CutsceneArtworkOverrideSource resolveCutsceneArtworkOverrides(LaunchOptions options) {
        Objects.requireNonNull(options, "options");
        Optional<Path> explicit = options.cutsceneOverrideDirectory();
        if (explicit.isPresent()) {
            return new DirectoryCutsceneArtworkOverrideSource(explicit.get());
        }
        if (options.ephemeralPreferences()) {
            return CutsceneArtworkOverrideSource.none();
        }
        Path configDir = options.configDirectory().orElseGet(UserDirectories::configDirectory);
        return new DirectoryCutsceneArtworkOverrideSource(
                configDir.resolve("overrides").resolve("cutscene"));
    }

    private static ScalingMode requireScalingModeArg(String[] args, int index, String flag) {
        if (index >= args.length) {
            throw new IllegalArgumentException("Missing scaling mode argument after " + flag);
        }
        String value = args[index];
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Scaling mode argument after " + flag + " must not be blank");
        }
        try {
            return ScalingMode.fromStableId(value);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(
                    "Invalid scaling mode argument after " + flag + ": " + ex.getMessage(), ex);
        }
    }

    private static Path requireDirectoryArg(String[] args, int index, String flag) {
        if (index >= args.length) {
            throw new IllegalArgumentException("Missing directory argument after " + flag);
        }
        String value = args[index];
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Directory argument after " + flag + " must not be blank");
        }
        return Path.of(value);
    }

    private static PreferencesPersistence resolvePreferencesPersistence(LaunchOptions options) {
        if (options.ephemeralPreferences()) {
            return PreferencesPersistence.ephemeral();
        }
        return options.configDirectory()
                .<PreferencesPersistence>map(dir -> new PreferencesStore(dir.resolve("preferences.json")))
                .orElseGet(PreferencesStore::defaultStore);
    }

    private static SaveStorage resolveSaveStorage(LaunchOptions options) {
        Path saveDir = options.saveDirectory().orElseGet(UserDirectories::saveDirectory);
        return new FileSaveStorage(saveDir);
    }

    private static Path readPropertyPath(String propertyName) {
        String value = System.getProperty(propertyName);
        if (value == null || value.isBlank()) {
            return null;
        }
        return Path.of(value);
    }

    private static ScalingMode readPropertyScalingMode(String propertyName) {
        String value = System.getProperty(propertyName);
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return ScalingMode.fromStableId(value);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(
                    "Invalid JVM property -D" + propertyName + " value '" + value + "': " + ex.getMessage(), ex);
        }
    }

    static class Window extends ApplicationAdapter {
        private final DesktopFailures failures = new DesktopFailures();
        private boolean iconSubmitted;

        @Override
        public final void render() {
            if (failures.failure() == null) {
                try {
                    if (!iconSubmitted) {
                        submitWaylandIcon();
                        iconSubmitted = true;
                    }
                    draw();
                    return;
                } catch (RuntimeException | Error failure) {
                    recordFailure("render", failure);
                }
            }
            // Let libGDX dispose the window on its own thread before propagating the failure.
            Gdx.app.exit();
        }

        void draw() {
            ScreenUtils.clear(Color.BLACK);
        }

        private void recordFailure(String boundary, Throwable failure) {
            failures.fail(boundary, failure, () -> {}, () -> {});
            Throwable primary = failures.failure();
            if (primary != failure) {
                primary.addSuppressed(failure);
                failures.report(boundary, primary);
            }
        }

        private void rethrowFailure() {
            Throwable failure = failures.failure();
            if (failure instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (failure instanceof Error error) {
                throw error;
            }
            if (failure != null) {
                throw new IllegalStateException("Uncaught desktop thread failure", failure);
            }
        }
    }
}
