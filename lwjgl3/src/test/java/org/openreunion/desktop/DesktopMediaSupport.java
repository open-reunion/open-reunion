package org.openreunion.desktop;

import java.util.List;
import org.junit.jupiter.params.provider.Arguments;
import org.openreunion.testing.OriginalMediaTestPaths;

/** Provides JUnit parameterised edition argument lists backed by {@link OriginalMediaTestPaths}. */
final class DesktopMediaSupport {
    private DesktopMediaSupport() {}

    static List<Arguments> localMediaEditions() {
        return List.of(
                Arguments.of(
                        "Floppy", OriginalMediaTestPaths.configuredFloppyDir().orElse(null), false, 3173),
                Arguments.of(
                        "Official English CD",
                        OriginalMediaTestPaths.configuredEnglishCdDir().orElse(null),
                        true,
                        3985));
    }

    static List<Arguments> localMediaPairs() {
        return List.of(
                Arguments.of(
                        "Floppy", OriginalMediaTestPaths.configuredFloppyDir().orElse(null)),
                Arguments.of(
                        "Official English CD",
                        OriginalMediaTestPaths.configuredEnglishCdDir().orElse(null)));
    }
}
