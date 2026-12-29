package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.desktop.cutscene.CutsceneArtworkOverrideSource;
import org.openreunion.preferences.ScalingMode;

class DesktopLauncherArgsTest {
    @Test
    @DisplayName("DesktopLauncher parses --save-dir CLI option and openreunion.saveDir JVM property")
    void parsesSaveDirectoryOptionAndProperty() {
        var parsed = DesktopLauncher.parseArgs(new String[] {"--save-dir", "/tmp/reunion-saves"});
        assertThat(parsed.saveDirectory()).contains(Path.of("/tmp/reunion-saves"));
        assertThat(parsed.scalingMode()).isEmpty();

        String previous = System.getProperty("openreunion.saveDir");
        try {
            System.setProperty("openreunion.saveDir", "/tmp/prop-saves");
            var fromProperty = DesktopLauncher.parseArgs(new String[0]);
            assertThat(fromProperty.saveDirectory()).contains(Path.of("/tmp/prop-saves"));

            var overridden = DesktopLauncher.parseArgs(new String[] {"--save-dir", "/tmp/cli-saves"});
            assertThat(overridden.saveDirectory()).contains(Path.of("/tmp/cli-saves"));
        } finally {
            restoreProperty("openreunion.saveDir", previous);
        }

        assertThatThrownBy(() -> DesktopLauncher.parseArgs(new String[] {"--save-dir"}))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("--save-dir");
        for (String flag : new String[] {"--media-dir", "--config-dir", "--save-dir"}) {
            assertThatThrownBy(() -> DesktopLauncher.parseArgs(new String[] {flag, "   "}))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining(flag);
        }
    }

    @Test
    @DisplayName("DesktopLauncher parses --scaling CLI flag and openreunion.scaling property with CLI precedence")
    void parsesScalingOptionAndProperty() {
        var fromCli = DesktopLauncher.parseArgs(new String[] {"--scaling", "pixel-art"});
        assertThat(fromCli.scalingMode()).contains(ScalingMode.PIXEL_ART);

        String previous = System.getProperty("openreunion.scaling");
        try {
            System.setProperty("openreunion.scaling", "crt-shadow");
            var fromProp = DesktopLauncher.parseArgs(new String[0]);
            assertThat(fromProp.scalingMode()).contains(ScalingMode.CRT_SHADOW);

            var cliOverrides = DesktopLauncher.parseArgs(new String[] {"--scaling", "jinc"});
            assertThat(cliOverrides.scalingMode()).contains(ScalingMode.JINC);

            System.setProperty("openreunion.scaling", "bad-filter");
            var cliOverridesInvalidProp = DesktopLauncher.parseArgs(new String[] {"--scaling", "bilinear"});
            assertThat(cliOverridesInvalidProp.scalingMode()).contains(ScalingMode.BILINEAR);

            assertThatThrownBy(() -> DesktopLauncher.parseArgs(new String[0]))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("openreunion.scaling");
        } finally {
            restoreProperty("openreunion.scaling", previous);
        }

        var combined = DesktopLauncher.parseArgs(new String[] {"--ephemeral-preferences", "--scaling", "crt-grille"});
        assertThat(combined.ephemeralPreferences()).isTrue();
        assertThat(combined.scalingMode()).contains(ScalingMode.CRT_GRILLE);

        var expSuperXbr = DesktopLauncher.parseArgs(new String[] {"--scaling", "super-xbr"});
        assertThat(expSuperXbr.scalingMode()).contains(ScalingMode.SUPER_XBR);
        var expHalation = DesktopLauncher.parseArgs(new String[] {"--scaling", "crt-halation"});
        assertThat(expHalation.scalingMode()).contains(ScalingMode.CRT_HALATION);
        var expScaleFx = DesktopLauncher.parseArgs(new String[] {"--scaling", "scalefx"});
        assertThat(expScaleFx.scalingMode()).contains(ScalingMode.SCALEFX);

        assertThatThrownBy(() -> DesktopLauncher.parseArgs(new String[] {"--scaling"}))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("--scaling");
        assertThatThrownBy(() -> DesktopLauncher.parseArgs(new String[] {"--scaling", "   "}))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("--scaling");
        assertThatThrownBy(() -> DesktopLauncher.parseArgs(new String[] {"--scaling", "crt-royale"}))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("crt-royale");
        assertThatThrownBy(() -> DesktopLauncher.parseArgs(new String[] {"--scaling=pixel-art"}))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("--scaling=pixel-art");
        assertThatThrownBy(() -> DesktopLauncher.parseArgs(new String[] {"--scaling", "NEAREST"}))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("NEAREST");
        assertThatThrownBy(() -> DesktopLauncher.parseArgs(new String[] {"--scaling", " pixel-art "}))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName(
            "DesktopLauncher parses --cutscene-override-dir and openreunion.cutsceneOverrideDir and resolves override roots safely")
    void parsesAndResolvesCutsceneOverrideDirectory() {
        String previous = System.getProperty("openreunion.cutsceneOverrideDir");
        try {
            System.setProperty("openreunion.cutsceneOverrideDir", "/tmp/prop-overrides");
            var fromProp = DesktopLauncher.parseArgs(new String[0]);
            assertThat(fromProp.cutsceneOverrideDirectory()).contains(Path.of("/tmp/prop-overrides"));

            var cliOverride = DesktopLauncher.parseArgs(new String[] {"--cutscene-override-dir", "/tmp/cli-overrides"});
            assertThat(cliOverride.cutsceneOverrideDirectory()).contains(Path.of("/tmp/cli-overrides"));
            assertThat(DesktopLauncher.resolveCutsceneArtworkOverrides(cliOverride))
                    .isInstanceOfSatisfying(
                            DirectoryCutsceneArtworkOverrideSource.class,
                            src -> assertThat(src.rootDirectory()).isEqualTo(Path.of("/tmp/cli-overrides")));

            System.clearProperty("openreunion.cutsceneOverrideDir");
            var ephemeral = DesktopLauncher.parseArgs(new String[] {"--ephemeral-preferences"});
            assertThat(DesktopLauncher.resolveCutsceneArtworkOverrides(ephemeral))
                    .isSameAs(CutsceneArtworkOverrideSource.none());

            var defaultConfig = DesktopLauncher.parseArgs(new String[] {"--config-dir", "/tmp/custom-cfg"});
            assertThat(DesktopLauncher.resolveCutsceneArtworkOverrides(defaultConfig))
                    .isInstanceOfSatisfying(
                            DirectoryCutsceneArtworkOverrideSource.class,
                            src -> assertThat(src.rootDirectory())
                                    .isEqualTo(Path.of("/tmp/custom-cfg", "overrides", "cutscene")));
        } finally {
            restoreProperty("openreunion.cutsceneOverrideDir", previous);
        }

        assertThatThrownBy(() -> DesktopLauncher.parseArgs(new String[] {"--cutscene-override-dir"}))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("--cutscene-override-dir");
        assertThatThrownBy(() -> DesktopLauncher.parseArgs(new String[] {"--cutscene-override-dir", "   "}))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("--cutscene-override-dir");
    }

    private static void restoreProperty(String key, String value) {
        if (value == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, value);
        }
    }
}
