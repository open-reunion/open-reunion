package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.provider.Arguments;
import org.openreunion.testing.OriginalMediaTestPaths;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
class DesktopMediaSupportTest {
    @Test
    @DisplayName("Unset and blank media properties populate null directory slots with stable edition metadata")
    void unsetAndBlankPropertiesProduceNullDirectorySlots() {
        String prevFloppy = System.getProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY);
        String prevCd = System.getProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY);
        try {
            System.clearProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY);
            System.setProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY, "   ");

            List<Arguments> editions = DesktopMediaSupport.localMediaEditions();
            assertThat(editions).hasSize(2);
            assertThat(editions.get(0).get()).containsExactly("Floppy", null, false, 3173);
            assertThat(editions.get(1).get()).containsExactly("Official English CD", null, true, 3985);

            List<Arguments> pairs = DesktopMediaSupport.localMediaPairs();
            assertThat(pairs).hasSize(2);
            assertThat(pairs.get(0).get()).containsExactly("Floppy", null);
            assertThat(pairs.get(1).get()).containsExactly("Official English CD", null);
        } finally {
            restoreProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY, prevFloppy);
            restoreProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY, prevCd);
        }
    }

    @Test
    @DisplayName("Configured whitespace-padded media properties populate trimmed Path values in argument lists")
    void configuredPropertiesProduceTrimmedPathArguments(@TempDir Path floppyDir, @TempDir Path cdDir) {
        String prevFloppy = System.getProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY);
        String prevCd = System.getProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY);
        try {
            System.setProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY, " " + floppyDir + " ");
            System.setProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY, "\t" + cdDir + "\n");

            List<Arguments> editions = DesktopMediaSupport.localMediaEditions();
            assertThat(editions).hasSize(2);
            assertThat(editions.get(0).get()).containsExactly("Floppy", floppyDir, false, 3173);
            assertThat(editions.get(1).get()).containsExactly("Official English CD", cdDir, true, 3985);

            List<Arguments> pairs = DesktopMediaSupport.localMediaPairs();
            assertThat(pairs).hasSize(2);
            assertThat(pairs.get(0).get()).containsExactly("Floppy", floppyDir);
            assertThat(pairs.get(1).get()).containsExactly("Official English CD", cdDir);
        } finally {
            restoreProperty(OriginalMediaTestPaths.FLOPPY_PROPERTY, prevFloppy);
            restoreProperty(OriginalMediaTestPaths.ENGLISH_CD_PROPERTY, prevCd);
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
