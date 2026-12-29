package org.openreunion.testing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.opentest4j.TestAbortedException;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
class OriginalMediaTestPathsTest {
    @Test
    @DisplayName("Unset and blank media properties report empty paths and abort media assumptions")
    void unsetAndBlankPropertiesReportUnavailable() {
        String prevFloppy = System.getProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY);
        String prevCd = System.getProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY);
        try {
            System.clearProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY);
            System.setProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY, "   ");

            assertThat(OriginalMediaTestPaths.configuredFloppyDir()).isEmpty();
            assertThat(OriginalMediaTestPaths.configuredEnglishCdDir()).isEmpty();
            assertThat(OriginalMediaTestPaths.existingFloppyDir()).isEmpty();
            assertThat(OriginalMediaTestPaths.existingEnglishCdDir()).isEmpty();
            assertThat(OriginalMediaTestPaths.firstExistingMediaDir()).isEmpty();
            assertThat(OriginalMediaTestPaths.isDirectory(null)).isFalse();

            assertThatThrownBy(OriginalMediaAssumptions::assumeFloppyDir)
                    .isInstanceOf(TestAbortedException.class)
                    .hasMessageContaining(OriginalMediaTestPaths.FLOPPY_PROPERTY);
            assertThatThrownBy(OriginalMediaAssumptions::assumeEnglishCdDir)
                    .isInstanceOf(TestAbortedException.class)
                    .hasMessageContaining(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY);
            assertThatThrownBy(OriginalMediaAssumptions::assumeFirstMediaDir)
                    .isInstanceOf(TestAbortedException.class)
                    .hasMessageContaining(OriginalMediaTestPaths.FLOPPY_PROPERTY)
                    .hasMessageContaining(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY);
            assertThatThrownBy(() -> OriginalMediaAssumptions.assumeMediaDir("Floppy", null))
                    .isInstanceOf(TestAbortedException.class)
                    .hasMessageContaining("Floppy")
                    .hasMessageContaining(OriginalMediaTestPaths.FLOPPY_PROPERTY)
                    .hasMessageContaining(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY);
        } finally {
            restoreProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY, prevFloppy);
            restoreProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY, prevCd);
        }
    }

    @Test
    @DisplayName("Whitespace-padded existing directories resolve trimmed paths and satisfy assumptions")
    void trimmedExistingDirectoriesResolveAndPassAssumptions(@TempDir Path floppyDir, @TempDir Path cdDir) {
        String prevFloppy = System.getProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY);
        String prevCd = System.getProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY);
        try {
            System.setProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY, " " + floppyDir + " ");
            System.setProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY, "\u2000\t" + cdDir + "\n\u2000");

            assertThat(OriginalMediaTestPaths.configuredFloppyDir()).contains(floppyDir);
            assertThat(OriginalMediaTestPaths.configuredEnglishCdDir()).contains(cdDir);
            assertThat(OriginalMediaTestPaths.existingFloppyDir()).contains(floppyDir);
            assertThat(OriginalMediaTestPaths.existingEnglishCdDir()).contains(cdDir);
            assertThat(OriginalMediaTestPaths.isDirectory(floppyDir)).isTrue();
            assertThat(OriginalMediaTestPaths.isDirectory(cdDir)).isTrue();
            assertThat(OriginalMediaAssumptions.assumeFloppyDir()).isEqualTo(floppyDir);
            assertThat(OriginalMediaAssumptions.assumeEnglishCdDir()).isEqualTo(cdDir);
            assertThat(OriginalMediaAssumptions.assumeFirstMediaDir()).isEqualTo(floppyDir);
            assertThat(OriginalMediaAssumptions.assumeMediaDir("Official English CD", cdDir))
                    .isEqualTo(cdDir);
        } finally {
            restoreProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY, prevFloppy);
            restoreProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY, prevCd);
        }
    }

    @Test
    @DisplayName("Non-existent paths and regular files remain configured but fail directory checks and assumptions")
    void nonExistentPathsAndRegularFilesAreNotExistingDirectories(@TempDir Path tempDir) throws IOException {
        Path missingPath = tempDir.resolve("does-not-exist");
        Path regularFile = tempDir.resolve("not-a-directory.txt");
        Files.writeString(regularFile, "placeholder");

        String prevFloppy = System.getProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY);
        String prevCd = System.getProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY);
        try {
            System.setProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY, missingPath.toString());
            System.setProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY, regularFile.toString());

            assertThat(OriginalMediaTestPaths.configuredFloppyDir()).contains(missingPath);
            assertThat(OriginalMediaTestPaths.configuredEnglishCdDir()).contains(regularFile);
            assertThat(OriginalMediaTestPaths.existingFloppyDir()).isEmpty();
            assertThat(OriginalMediaTestPaths.existingEnglishCdDir()).isEmpty();
            assertThat(OriginalMediaTestPaths.firstExistingMediaDir()).isEmpty();
            assertThat(OriginalMediaTestPaths.isDirectory(missingPath)).isFalse();
            assertThat(OriginalMediaTestPaths.isDirectory(regularFile)).isFalse();

            assertThatThrownBy(OriginalMediaAssumptions::assumeFloppyDir)
                    .isInstanceOf(TestAbortedException.class)
                    .hasMessageContaining(missingPath.toString());
            assertThatThrownBy(OriginalMediaAssumptions::assumeEnglishCdDir)
                    .isInstanceOf(TestAbortedException.class)
                    .hasMessageContaining(regularFile.toString());
            assertThatThrownBy(OriginalMediaAssumptions::assumeFirstMediaDir).isInstanceOf(TestAbortedException.class);
            assertThatThrownBy(() -> OriginalMediaAssumptions.assumeMediaDir("Floppy", missingPath))
                    .isInstanceOf(TestAbortedException.class)
                    .hasMessageContaining(missingPath.toString());
            assertThatThrownBy(() -> OriginalMediaAssumptions.assumeMediaDir("Official English CD", regularFile))
                    .isInstanceOf(TestAbortedException.class)
                    .hasMessageContaining(regularFile.toString());
        } finally {
            restoreProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY, prevFloppy);
            restoreProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY, prevCd);
        }
    }

    @Test
    @DisplayName(
            "firstExistingMediaDir prefers Floppy and falls back to Official English CD when Floppy is unavailable")
    void firstExistingMediaDirPrefersFloppyAndFallsBackToCd(@TempDir Path tempDir) throws IOException {
        Path floppyDir = Files.createDirectory(tempDir.resolve("floppy"));
        Path cdDir = Files.createDirectory(tempDir.resolve("cd"));
        Path missingFloppy = tempDir.resolve("missing");
        Path fileFloppy = tempDir.resolve("file-floppy");
        Files.writeString(fileFloppy, "x");

        String prevFloppy = System.getProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY);
        String prevCd = System.getProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY);
        try {
            System.setProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY, floppyDir.toString());
            System.setProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY, cdDir.toString());
            assertThat(OriginalMediaTestPaths.firstExistingMediaDir()).contains(floppyDir);

            System.clearProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY);
            assertThat(OriginalMediaTestPaths.firstExistingMediaDir()).contains(cdDir);
            assertThat(OriginalMediaAssumptions.assumeFirstMediaDir()).isEqualTo(cdDir);

            System.setProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY, missingFloppy.toString());
            assertThat(OriginalMediaTestPaths.firstExistingMediaDir()).contains(cdDir);

            System.setProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY, fileFloppy.toString());
            assertThat(OriginalMediaTestPaths.firstExistingMediaDir()).contains(cdDir);

            System.clearProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY);
            assertThat(OriginalMediaTestPaths.firstExistingMediaDir()).isEmpty();
        } finally {
            restoreProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY, prevFloppy);
            restoreProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY, prevCd);
        }
    }

    @Test
    @DisplayName("Valid directory symlinks resolve as available while broken symlinks fail availability checks")
    void directorySymlinksAndBrokenSymlinksBehaveConsistently(@TempDir Path tempDir) throws IOException {
        Path realDir = Files.createDirectory(tempDir.resolve("real-media"));
        Path validLink = Files.createSymbolicLink(tempDir.resolve("valid-link"), realDir);
        Path brokenLink = Files.createSymbolicLink(tempDir.resolve("broken-link"), tempDir.resolve("missing-target"));

        String prevFloppy = System.getProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY);
        String prevCd = System.getProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY);
        try {
            System.setProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY, validLink.toString());
            System.setProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY, brokenLink.toString());

            assertThat(OriginalMediaTestPaths.existingFloppyDir()).contains(validLink);
            assertThat(OriginalMediaTestPaths.existingEnglishCdDir()).isEmpty();
            assertThat(OriginalMediaTestPaths.isDirectory(validLink)).isTrue();
            assertThat(OriginalMediaTestPaths.isDirectory(brokenLink)).isFalse();
            assertThat(OriginalMediaAssumptions.assumeFloppyDir()).isEqualTo(validLink);
            assertThatThrownBy(OriginalMediaAssumptions::assumeEnglishCdDir)
                    .isInstanceOf(TestAbortedException.class)
                    .hasMessageContaining(brokenLink.toString());
        } finally {
            restoreProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY, prevFloppy);
            restoreProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY, prevCd);
        }
    }

    @Test
    @DisplayName("Invalid property names, illegal path characters, and null edition labels fail loudly")
    void invalidArgumentsThrowExplicitExceptions() {
        String prevFloppy = System.getProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY);
        try {
            assertThatThrownBy(() -> OriginalMediaTestPaths.configuredDir(null))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> OriginalMediaTestPaths.configuredDir("   "))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> OriginalMediaAssumptions.assumeMediaDir(null, null))
                    .isInstanceOf(NullPointerException.class);

            System.setProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY, "bad\0path");
            assertThatThrownBy(OriginalMediaTestPaths::configuredFloppyDir).isInstanceOf(InvalidPathException.class);
        } finally {
            restoreProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY, prevFloppy);
        }
    }

    private static void restoreProperty(String key, String previousValue) {
        if (previousValue == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, previousValue);
        }
    }
}
