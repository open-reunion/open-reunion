package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.openreunion.headless.playthrough.PlaythroughSuiteRunner.MediaRoots.MediaRoot;
import org.openreunion.testing.OriginalMediaTestPaths;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
class MediaEditionSupportTest {
    @Test
    @DisplayName("Unset or blank media properties report unavailable roots and fail loudly on direct resolution")
    void unsetAndBlankPropertiesReportUnavailable() {
        String prevFloppy = System.getProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY);
        String prevCd = System.getProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY);
        try {
            System.clearProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY);
            System.setProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY, "  ");

            assertThat(MediaEditionSupport.isAvailable(PlaythroughMediaMode.SYNTHETIC))
                    .isTrue();
            assertThat(MediaEditionSupport.isAvailable(PlaythroughMediaMode.FLOPPY))
                    .isFalse();
            assertThat(MediaEditionSupport.isAvailable(PlaythroughMediaMode.ENGLISH_CD))
                    .isFalse();
            assertThat(MediaEditionSupport.isAvailable(PlaythroughMediaMode.DUAL_EDITION))
                    .isFalse();
            assertThat(MediaEditionSupport.mediaRoots().floppy()).isInstanceOf(MediaRoot.Unavailable.class);
            assertThat(MediaEditionSupport.mediaRoots().englishCd()).isInstanceOf(MediaRoot.Unavailable.class);
            assertThatThrownBy(MediaEditionSupport::resolveFloppyDir)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(OriginalMediaTestPaths.FLOPPY_PROPERTY);
            assertThatThrownBy(MediaEditionSupport::resolveEnglishCdDir)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY);
        } finally {
            restoreProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY, prevFloppy);
            restoreProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY, prevCd);
        }
    }

    @Test
    @DisplayName("Configured media directories expose Directory roots and resolve trimmed paths")
    void configuredDirectoriesResolveToDirectoryRoots(@TempDir Path floppyDir, @TempDir Path cdDir) {
        String prevFloppy = System.getProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY);
        String prevCd = System.getProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY);
        try {
            System.setProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY, " " + floppyDir + " ");
            System.setProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY, cdDir.toString());

            assertThat(MediaEditionSupport.resolveFloppyDir()).isEqualTo(floppyDir);
            assertThat(MediaEditionSupport.resolveEnglishCdDir()).isEqualTo(cdDir);
            assertThat(MediaEditionSupport.resolveMediaDir(PlaythroughMediaMode.FLOPPY))
                    .isEqualTo(floppyDir);
            assertThat(MediaEditionSupport.resolveMediaDir(PlaythroughMediaMode.ENGLISH_CD))
                    .isEqualTo(cdDir);
            assertThat(MediaEditionSupport.isAvailable(PlaythroughMediaMode.DUAL_EDITION))
                    .isTrue();
            assertThat(MediaEditionSupport.mediaRoots().floppy()).isEqualTo(new MediaRoot.Directory(floppyDir));
            assertThat(MediaEditionSupport.mediaRoots().englishCd()).isEqualTo(new MediaRoot.Directory(cdDir));
        } finally {
            restoreProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY, prevFloppy);
            restoreProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY, prevCd);
        }
    }

    @Test
    @DisplayName("Non-existent paths and regular files report unavailable roots across all real-media modes")
    void nonExistentAndRegularFilePathsAreUnavailable(@TempDir Path tempDir) throws IOException {
        Path missingDir = tempDir.resolve("missing");
        Path regularFile = tempDir.resolve("media.txt");
        Files.writeString(regularFile, "not a directory");

        String prevFloppy = System.getProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY);
        String prevCd = System.getProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY);
        try {
            System.setProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY, missingDir.toString());
            System.setProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY, regularFile.toString());

            assertThat(MediaEditionSupport.isAvailable(PlaythroughMediaMode.SYNTHETIC))
                    .isTrue();
            assertThat(MediaEditionSupport.isAvailable(PlaythroughMediaMode.FLOPPY))
                    .isFalse();
            assertThat(MediaEditionSupport.isAvailable(PlaythroughMediaMode.ENGLISH_CD))
                    .isFalse();
            assertThat(MediaEditionSupport.isAvailable(PlaythroughMediaMode.DUAL_EDITION))
                    .isFalse();
            assertThat(MediaEditionSupport.mediaRoots().floppy()).isInstanceOf(MediaRoot.Unavailable.class);
            assertThat(MediaEditionSupport.mediaRoots().englishCd()).isInstanceOf(MediaRoot.Unavailable.class);
        } finally {
            restoreProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY, prevFloppy);
            restoreProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY, prevCd);
        }
    }

    @Test
    @DisplayName("resolveMediaDir rejects synthetic and dual-edition modes with IllegalArgumentException")
    void resolveMediaDirRejectsNonSingleEditionModes() {
        assertThatThrownBy(() -> MediaEditionSupport.resolveMediaDir(PlaythroughMediaMode.SYNTHETIC))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MediaEditionSupport.resolveMediaDir(PlaythroughMediaMode.DUAL_EDITION))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static void restoreProperty(String key, String previousValue) {
        if (previousValue == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, previousValue);
        }
    }
}
