package org.openreunion.io.platform;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * Resolves OS-appropriate configuration, save, and log directories while honouring explicit system property overrides.
 *
 * <p>On Windows, configuration uses {@code APPDATA} and saves/logs use {@code LOCALAPPDATA}. On macOS, configuration
 * and saves use {@code ~/Library/Application Support/Open Reunion} and logs use {@code ~/Library/Logs/Open Reunion}. On
 * Linux and other Unix platforms, XDG Base Directory variables and existing home fallbacks are preserved.
 */
public final class UserDirectories {
    /** Identifies each persisted desktop directory kind and its corresponding JVM override property. */
    public enum DirectoryKind {
        CONFIG("openreunion.configDir"),
        SAVE("openreunion.saveDir"),
        LOG("openreunion.logDir");

        private final String propertyName;

        DirectoryKind(String propertyName) {
            this.propertyName = propertyName;
        }

        /** Returns the JVM system property key that explicitly overrides this directory. */
        public String propertyName() {
            return propertyName;
        }
    }

    private enum EnvVar {
        APPDATA("APPDATA"),
        LOCALAPPDATA("LOCALAPPDATA"),
        XDG_CONFIG_HOME("XDG_CONFIG_HOME"),
        XDG_STATE_HOME("XDG_STATE_HOME");

        private final String variableName;

        EnvVar(String variableName) {
            this.variableName = variableName;
        }

        private Optional<Path> readAbsolutePath(UnaryOperator<String> env) {
            return Optional.ofNullable(env.apply(variableName))
                    .filter(value -> !value.isBlank())
                    .flatMap(UserDirectories::tryParsePath)
                    .filter(Path::isAbsolute);
        }
    }

    private static final String USER_HOME_PROPERTY = "user.home";
    private static final String UNIX_APP_DIR = "open-reunion";
    private static final String NATIVE_APP_DIR = "Open Reunion";

    private UserDirectories() {}

    /** Resolves the application configuration directory for the active OS. */
    public static Path configDirectory() {
        return configDirectory(OperatingSystem.current(), System::getenv, System::getProperty);
    }

    /** Resolves the campaign save-slot directory for the active OS. */
    public static Path saveDirectory() {
        return saveDirectory(OperatingSystem.current(), System::getenv, System::getProperty);
    }

    /** Resolves the application log directory for the active OS. */
    public static Path logDirectory() {
        return logDirectory(OperatingSystem.current(), System::getenv, System::getProperty);
    }

    /** Resolves {@code user.home} when present and syntactically valid for the active filesystem. */
    public static Optional<Path> homeDirectory() {
        return homeDirectory(System::getProperty);
    }

    static Optional<Path> homeDirectory(UnaryOperator<String> properties) {
        Objects.requireNonNull(properties, "properties");
        return Optional.ofNullable(properties.apply(USER_HOME_PROPERTY))
                .filter(value -> !value.isBlank())
                .flatMap(UserDirectories::tryParsePath);
    }

    static Path configDirectory(OperatingSystem os, UnaryOperator<String> env, UnaryOperator<String> properties) {
        Objects.requireNonNull(os, "os");
        Objects.requireNonNull(env, "env");
        Objects.requireNonNull(properties, "properties");

        return readOverride(properties, DirectoryKind.CONFIG).orElseGet(() -> switch (os) {
            case WINDOWS ->
                EnvVar.APPDATA
                        .readAbsolutePath(env)
                        .orElseGet(() ->
                                fallbackHome(properties).resolve("AppData").resolve("Roaming"))
                        .resolve(NATIVE_APP_DIR);
            case MACOS -> macApplicationSupportDir(properties);
            case UNIX ->
                EnvVar.XDG_CONFIG_HOME
                        .readAbsolutePath(env)
                        .orElseGet(() -> fallbackHome(properties).resolve(".config"))
                        .resolve(UNIX_APP_DIR);
        });
    }

    static Path saveDirectory(OperatingSystem os, UnaryOperator<String> env, UnaryOperator<String> properties) {
        Objects.requireNonNull(os, "os");
        Objects.requireNonNull(env, "env");
        Objects.requireNonNull(properties, "properties");

        return readOverride(properties, DirectoryKind.SAVE).orElseGet(() -> switch (os) {
            case WINDOWS -> windowsLocalAppDir(env, properties).resolve("saves");
            case MACOS -> macApplicationSupportDir(properties).resolve("saves");
            case UNIX ->
                EnvVar.XDG_STATE_HOME
                        .readAbsolutePath(env)
                        .orElseGet(
                                () -> fallbackHome(properties).resolve(".local").resolve("state"))
                        .resolve(UNIX_APP_DIR)
                        .resolve("saves");
        });
    }

    static Path logDirectory(OperatingSystem os, UnaryOperator<String> env, UnaryOperator<String> properties) {
        Objects.requireNonNull(os, "os");
        Objects.requireNonNull(env, "env");
        Objects.requireNonNull(properties, "properties");

        return readOverride(properties, DirectoryKind.LOG).orElseGet(() -> switch (os) {
            case WINDOWS -> windowsLocalAppDir(env, properties).resolve("logs");
            case MACOS ->
                fallbackHome(properties).resolve("Library").resolve("Logs").resolve(NATIVE_APP_DIR);
            case UNIX ->
                EnvVar.XDG_STATE_HOME
                        .readAbsolutePath(env)
                        .map(base -> base.resolve(UNIX_APP_DIR).resolve("logs"))
                        .orElseGet(() -> fallbackHome(properties)
                                .resolve(".open-reunion")
                                .resolve("logs"));
        });
    }

    private static Path macApplicationSupportDir(UnaryOperator<String> properties) {
        return fallbackHome(properties)
                .resolve("Library")
                .resolve("Application Support")
                .resolve(NATIVE_APP_DIR);
    }

    private static Path windowsLocalAppDir(UnaryOperator<String> env, UnaryOperator<String> properties) {
        return EnvVar.LOCALAPPDATA
                .readAbsolutePath(env)
                .orElseGet(() -> fallbackHome(properties).resolve("AppData").resolve("Local"))
                .resolve(NATIVE_APP_DIR);
    }

    private static Optional<Path> readOverride(UnaryOperator<String> properties, DirectoryKind kind) {
        return Optional.ofNullable(properties.apply(kind.propertyName()))
                .filter(value -> !value.isBlank())
                .map(Path::of);
    }

    private static Optional<Path> tryParsePath(String rawPath) {
        try {
            return Optional.of(Path.of(rawPath));
        } catch (InvalidPathException _) {
            return Optional.empty();
        }
    }

    private static Path fallbackHome(UnaryOperator<String> properties) {
        return homeDirectory(properties).orElseGet(() -> Path.of("."));
    }
}
