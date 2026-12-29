package org.openreunion.io.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.io.platform.UserDirectories.DirectoryKind;

class UserDirectoriesTest {
    private static final Path ROOT = Path.of("").toAbsolutePath().getRoot();

    private static Path abs(String... segments) {
        Path path = ROOT;
        for (String segment : segments) {
            path = path.resolve(segment);
        }
        return path;
    }

    @Test
    @DisplayName("Linux resolves XDG config and state directories and falls back cleanly to home defaults")
    void linuxResolvesXdgAndHomeFallbacks() {
        var home = Map.of("user.home", abs("home", "alice").toString());
        var xdg = Map.of(
                "XDG_CONFIG_HOME", abs("xdg", "cfg").toString(),
                "XDG_STATE_HOME", abs("xdg", "state").toString());

        assertThat(UserDirectories.configDirectory(OperatingSystem.UNIX, xdg::get, home::get))
                .isEqualTo(abs("xdg", "cfg", "open-reunion"));
        assertThat(UserDirectories.saveDirectory(OperatingSystem.UNIX, xdg::get, home::get))
                .isEqualTo(abs("xdg", "state", "open-reunion", "saves"));
        assertThat(UserDirectories.logDirectory(OperatingSystem.UNIX, xdg::get, home::get))
                .isEqualTo(abs("xdg", "state", "open-reunion", "logs"));

        var relativeXdg = Map.of("XDG_CONFIG_HOME", "relative/cfg", "XDG_STATE_HOME", "relative/state");
        assertThat(UserDirectories.configDirectory(OperatingSystem.UNIX, relativeXdg::get, home::get))
                .isEqualTo(abs("home", "alice", ".config", "open-reunion"));
        assertThat(UserDirectories.saveDirectory(OperatingSystem.UNIX, relativeXdg::get, home::get))
                .isEqualTo(abs("home", "alice", ".local", "state", "open-reunion", "saves"));
        assertThat(UserDirectories.logDirectory(OperatingSystem.UNIX, relativeXdg::get, home::get))
                .isEqualTo(abs("home", "alice", ".open-reunion", "logs"));
    }

    @Test
    @DisplayName("Windows resolves APPDATA and LOCALAPPDATA directories and ignores relative or invalid env values")
    void windowsResolvesAppDataAndHomeFallbacks() {
        var home = Map.of("user.home", abs("users", "alice").toString());
        var env = Map.of(
                "APPDATA", abs("win", "roaming").toString(),
                "LOCALAPPDATA", abs("win", "local").toString());

        assertThat(UserDirectories.configDirectory(OperatingSystem.WINDOWS, env::get, home::get))
                .isEqualTo(abs("win", "roaming", "Open Reunion"));
        assertThat(UserDirectories.saveDirectory(OperatingSystem.WINDOWS, env::get, home::get))
                .isEqualTo(abs("win", "local", "Open Reunion", "saves"));
        assertThat(UserDirectories.logDirectory(OperatingSystem.WINDOWS, env::get, home::get))
                .isEqualTo(abs("win", "local", "Open Reunion", "logs"));

        var invalidEnv = Map.of("APPDATA", "relative/roaming", "LOCALAPPDATA", "\u0000bad");
        assertThat(UserDirectories.configDirectory(OperatingSystem.WINDOWS, invalidEnv::get, home::get))
                .isEqualTo(abs("users", "alice", "AppData", "Roaming", "Open Reunion"));
        assertThat(UserDirectories.saveDirectory(OperatingSystem.WINDOWS, invalidEnv::get, home::get))
                .isEqualTo(abs("users", "alice", "AppData", "Local", "Open Reunion", "saves"));
        assertThat(UserDirectories.logDirectory(OperatingSystem.WINDOWS, invalidEnv::get, home::get))
                .isEqualTo(abs("users", "alice", "AppData", "Local", "Open Reunion", "logs"));
    }

    @Test
    @DisplayName("macOS resolves Application Support and Logs directories under user home")
    void macOsResolvesLibraryDirectories() {
        var home = Map.of("user.home", abs("Users", "alice").toString());
        var env = Map.<String, String>of();

        assertThat(UserDirectories.configDirectory(OperatingSystem.MACOS, env::get, home::get))
                .isEqualTo(abs("Users", "alice", "Library", "Application Support", "Open Reunion"));
        assertThat(UserDirectories.saveDirectory(OperatingSystem.MACOS, env::get, home::get))
                .isEqualTo(abs("Users", "alice", "Library", "Application Support", "Open Reunion", "saves"));
        assertThat(UserDirectories.logDirectory(OperatingSystem.MACOS, env::get, home::get))
                .isEqualTo(abs("Users", "alice", "Library", "Logs", "Open Reunion"));
    }

    @Test
    @DisplayName("Explicit DirectoryKind system properties override OS defaults across all platforms")
    void explicitPropertiesOverrideAllPlatforms() {
        var props = Map.of(
                "user.home",
                abs("home", "alice").toString(),
                DirectoryKind.CONFIG.propertyName(),
                abs("custom", "cfg").toString(),
                DirectoryKind.SAVE.propertyName(),
                abs("custom", "saves").toString(),
                DirectoryKind.LOG.propertyName(),
                abs("custom", "logs").toString());
        var env = Map.of(
                "APPDATA", abs("win", "roaming").toString(),
                "LOCALAPPDATA", abs("win", "local").toString());

        for (OperatingSystem os : OperatingSystem.values()) {
            assertThat(UserDirectories.configDirectory(os, env::get, props::get))
                    .isEqualTo(abs("custom", "cfg"));
            assertThat(UserDirectories.saveDirectory(os, env::get, props::get)).isEqualTo(abs("custom", "saves"));
            assertThat(UserDirectories.logDirectory(os, env::get, props::get)).isEqualTo(abs("custom", "logs"));
        }

        var invalidOverride = Map.of(DirectoryKind.SAVE.propertyName(), "\u0000bad");
        assertThatThrownBy(() -> UserDirectories.saveDirectory(OperatingSystem.UNIX, env::get, invalidOverride::get))
                .isInstanceOf(InvalidPathException.class);
    }

    @Test
    @DisplayName(
            "homeDirectory returns Optional.empty when user.home is missing, blank, or malformed and falls back to '.'")
    void homeDirectoryHandlesMissingAndMalformedValues() {
        assertThat(UserDirectories.homeDirectory(
                        Map.of("user.home", abs("home", "alice").toString())::get))
                .contains(abs("home", "alice"));
        assertThat(UserDirectories.homeDirectory(Map.<String, String>of()::get)).isEmpty();
        assertThat(UserDirectories.homeDirectory(Map.of("user.home", "   ")::get))
                .isEmpty();
        assertThat(UserDirectories.homeDirectory(Map.of("user.home", "\u0000bad")::get))
                .isEmpty();

        assertThat(UserDirectories.logDirectory(
                        OperatingSystem.MACOS, Map.<String, String>of()::get, Map.of("user.home", "\u0000bad")::get))
                .isEqualTo(Path.of(".").resolve("Library").resolve("Logs").resolve("Open Reunion"));
    }
}
