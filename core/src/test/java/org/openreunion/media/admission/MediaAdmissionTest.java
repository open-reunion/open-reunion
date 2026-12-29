package org.openreunion.media.admission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.media.asset.BinaryDataAsset;
import org.openreunion.media.asset.MediaAssetPath;
import org.openreunion.media.asset.UiScreenPictureAsset;

class MediaAdmissionTest {
    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "MediaRecipe rejects duplicate paths inside a variant, duplicate edition labels, and unlabelled aliases")
    void rejectsDuplicateVariantPathsLabelsAndAliases() {
        var pic = new MediaRecipe.RequiredMember(
                "scene.entry-menu",
                "GRAFIKA/OPTIONS.PIC",
                3L,
                MediaAdmission.sha256Hex("PIC".getBytes(StandardCharsets.UTF_8)));
        var picLower = new MediaRecipe.RequiredMember(
                "scene.entry-menu",
                "grafika\\options.pic",
                3L,
                MediaAdmission.sha256Hex("PIC".getBytes(StandardCharsets.UTF_8)));
        var init = new MediaRecipe.RequiredMember(
                "data.initial-facilities",
                "SAVE/INIT",
                4L,
                MediaAdmission.sha256Hex("INIT".getBytes(StandardCharsets.UTF_8)));

        assertThatThrownBy(() -> new MediaRecipe.EditionVariant("dup-path", List.of(pic, picLower)))
                .isInstanceOf(IllegalArgumentException.class);

        var primary = new MediaRecipe.EditionVariant("edition-a", List.of(pic, init));
        var dupLabel = new MediaRecipe.EditionVariant("edition-a", List.of(init, pic));
        assertThatThrownBy(() -> new MediaRecipe("multi", 1, 16, List.of(primary, dupLabel)))
                .isInstanceOf(IllegalArgumentException.class);

        var unlabelledAlias = new MediaRecipe.EditionVariant("edition-b", List.of(init, pic));
        assertThatThrownBy(() -> new MediaRecipe("multi", 1, 16, List.of(primary, unlabelledAlias)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName(
            "MediaRecipe supports value equality and immutable without(...) derivation across multi-edition variants")
    void supportsValueEqualityAndImmutableWithoutDerivation() {
        var shared = new MediaRecipe.RequiredMember(
                "scene.entry-menu",
                UiScreenPictureAsset.OPTIONS.canonicalRelativePath(),
                3L,
                MediaAdmission.sha256Hex("PIC".getBytes(StandardCharsets.UTF_8)));
        var init = new MediaRecipe.RequiredMember(
                "data.initial-facilities",
                BinaryDataAsset.INITIAL_FACILITIES.canonicalRelativePath(),
                4L,
                MediaAdmission.sha256Hex("INIT".getBytes(StandardCharsets.UTF_8)));
        var floppyCharset = new MediaRecipe.RequiredMember(
                "font.charset-one",
                UiScreenPictureAsset.CHARSET1.canonicalRelativePath(),
                6L,
                MediaAdmission.sha256Hex("FLOPPY".getBytes(StandardCharsets.UTF_8)));
        var cdCharset = new MediaRecipe.RequiredMember(
                "font.charset-one",
                UiScreenPictureAsset.CHARSET1.canonicalRelativePath(),
                2L,
                MediaAdmission.sha256Hex("CD".getBytes(StandardCharsets.UTF_8)));

        var recipeA = new MediaRecipe(
                "multi-test",
                2,
                64,
                List.of(
                        new MediaRecipe.EditionVariant(
                                MediaRecipe.ENGLISH_FLOPPY_EDITION, List.of(shared, init, floppyCharset)),
                        new MediaRecipe.EditionVariant(
                                MediaRecipe.ENGLISH_CD_EDITION, List.of(shared, init, cdCharset))));
        var recipeB = new MediaRecipe(
                "multi-test",
                2,
                64,
                List.of(
                        new MediaRecipe.EditionVariant(
                                MediaRecipe.ENGLISH_FLOPPY_EDITION, List.of(shared, init, floppyCharset)),
                        new MediaRecipe.EditionVariant(
                                MediaRecipe.ENGLISH_CD_EDITION, List.of(shared, init, cdCharset))));

        assertThat(recipeA).isEqualTo(recipeB).hasSameHashCodeAs(recipeB);
        assertThat(recipeA.toString())
                .contains("multi-test")
                .contains("recipeRevision=2")
                .contains("editionCount=2");
        assertThat(recipeA.without()).isSameAs(recipeA);

        MediaRecipe withoutInit = recipeA.without(BinaryDataAsset.INITIAL_FACILITIES);
        assertThat(withoutInit.recipeId()).isEqualTo("multi-test");
        assertThat(withoutInit.recipeRevision()).isEqualTo(2);
        assertThat(withoutInit.maxTraversalEntries()).isEqualTo(64);
        assertThat(withoutInit.findMember(BinaryDataAsset.INITIAL_FACILITIES)).isEmpty();
        assertThat(recipeA.findMember(BinaryDataAsset.INITIAL_FACILITIES)).isPresent();
        for (MediaRecipe.EditionVariant variant : withoutInit.editionVariants()) {
            assertThat(variant.requiredMembers()).hasSize(2);
        }

        MediaRecipe withoutOptionsByPredicate =
                withoutInit.without(member -> member.canonicalRelativePath().startsWith("GRAFIKA/OPT"));
        assertThat(withoutOptionsByPredicate.editionVariants())
                .allSatisfy(variant -> assertThat(variant.requiredMembers()).hasSize(1));

        // Removing the sole differing member makes distinct editions identical and must fail loudly.
        assertThatThrownBy(() -> recipeA.without(UiScreenPictureAsset.CHARSET1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> recipeA.without(_ -> true)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> recipeA.without((MediaAssetPath[]) null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> recipeA.without((MediaAssetPath) null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> recipeA.without((Predicate<MediaRecipe.RequiredMember>) null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName(
            "Multi-variant admission accepts primary and alternate editions by label and reports the closest rejection")
    void admitsAlternateEditionVariantsAndReportsClosestRejection() throws IOException {
        byte[] sharedBytes = "SHARED_BYTES".getBytes(StandardCharsets.UTF_8);
        byte[] floppyCharset = "FLOPPY_CHARSET".getBytes(StandardCharsets.UTF_8);
        byte[] cdCharset = "ENGLISH_CD_CHARSET!".getBytes(StandardCharsets.UTF_8);
        byte[] laterBytes = "LATER_SHARED".getBytes(StandardCharsets.UTF_8);

        var sharedSpec = new MediaRecipe.RequiredMember(
                "scene.entry-menu", "GRAFIKA/OPTIONS.PIC", sharedBytes.length, MediaAdmission.sha256Hex(sharedBytes));
        var floppyCharsetSpec = new MediaRecipe.RequiredMember(
                "font.charset-one",
                "GRAFIKA/CHARSET1.PIC",
                floppyCharset.length,
                MediaAdmission.sha256Hex(floppyCharset));
        var cdCharsetSpec = new MediaRecipe.RequiredMember(
                "font.charset-one", "GRAFIKA/CHARSET1.PIC", cdCharset.length, MediaAdmission.sha256Hex(cdCharset));
        var laterSpec = new MediaRecipe.RequiredMember(
                "data.initial-facilities", "SAVE/INIT", laterBytes.length, MediaAdmission.sha256Hex(laterBytes));

        var recipe = new MediaRecipe(
                "multi-colony",
                1,
                64,
                List.of(
                        new MediaRecipe.EditionVariant(
                                "floppy-edition", List.of(sharedSpec, floppyCharsetSpec, laterSpec)),
                        new MediaRecipe.EditionVariant("cd-edition", List.of(sharedSpec, cdCharsetSpec, laterSpec))));

        Path floppyRoot = createVariantTree("variant-floppy", sharedBytes, floppyCharset, laterBytes);
        var floppyResult = MediaAdmission.admit(floppyRoot, recipe);
        assertThat(floppyResult).isInstanceOfSatisfying(MediaAdmissionResult.Admitted.class, admitted -> {
            assertThat(admitted.mediaSet().editionLabel()).isEqualTo("floppy-edition");
            assertThat(admitted.mediaSet().findMember("GRAFIKA/CHARSET1.PIC"))
                    .get()
                    .satisfies(member -> {
                        assertThat(member.sizeBytes()).isEqualTo(floppyCharset.length);
                        assertThat(member.sha256()).isEqualTo(floppyCharsetSpec.expectedSha256());
                    });
        });

        Path cdRoot = createVariantTree("variant-cd", sharedBytes, cdCharset, laterBytes);
        var cdResult = MediaAdmission.admit(cdRoot, recipe);
        assertThat(cdResult).isInstanceOfSatisfying(MediaAdmissionResult.Admitted.class, admitted -> {
            assertThat(admitted.mediaSet().editionLabel()).isEqualTo("cd-edition");
            assertThat(admitted.mediaSet().findMember("GRAFIKA/CHARSET1.PIC"))
                    .get()
                    .satisfies(member -> {
                        assertThat(member.sizeBytes()).isEqualTo(cdCharset.length);
                        assertThat(member.sha256()).isEqualTo(cdCharsetSpec.expectedSha256());
                    });
        });

        // Alternate-size charset with tampered bytes must fail with MEMBER_DIGEST_MISMATCH on CD variant.
        byte[] tamperedCd = "ENGLISH_CD_CHANGED!".getBytes(StandardCharsets.UTF_8);
        assertThat(tamperedCd.length).isEqualTo(cdCharset.length);
        Path tamperedCdRoot = createVariantTree("variant-tampered-cd", sharedBytes, tamperedCd, laterBytes);
        assertThat(MediaAdmission.admit(tamperedCdRoot, recipe))
                .isInstanceOfSatisfying(MediaAdmissionResult.Rejected.class, rejected -> {
                    assertThat(rejected.rejection().reason()).isEqualTo(MediaRejectionReason.MEMBER_DIGEST_MISMATCH);
                    assertThat(rejected.rejection().relativePath()).isEqualTo("GRAFIKA/CHARSET1.PIC");
                });

        // Clean CD charset with missing SAVE/INIT must advance past CHARSET1 and report MISSING_REQUIRED_MEMBER.
        Path missingLaterRoot = createVariantTree("variant-missing-later", sharedBytes, cdCharset, null);
        assertThat(MediaAdmission.admit(missingLaterRoot, recipe))
                .isInstanceOfSatisfying(MediaAdmissionResult.Rejected.class, rejected -> {
                    assertThat(rejected.rejection().reason()).isEqualTo(MediaRejectionReason.MISSING_REQUIRED_MEMBER);
                    assertThat(rejected.rejection().relativePath()).isEqualTo("SAVE/INIT");
                });

        // Charset size matching neither variant must mention both expected byte sizes.
        byte[] oddCharset = "ODD".getBytes(StandardCharsets.UTF_8);
        Path oddRoot = createVariantTree("variant-odd-size", sharedBytes, oddCharset, laterBytes);
        assertThat(MediaAdmission.admit(oddRoot, recipe))
                .isInstanceOfSatisfying(MediaAdmissionResult.Rejected.class, rejected -> {
                    assertThat(rejected.rejection().reason()).isEqualTo(MediaRejectionReason.MEMBER_SIZE_MISMATCH);
                    assertThat(rejected.rejection().relativePath()).isEqualTo("GRAFIKA/CHARSET1.PIC");
                    assertThat(rejected.rejection().detail())
                            .contains(String.valueOf(floppyCharset.length))
                            .contains(String.valueOf(cdCharset.length));
                });
    }

    private Path createVariantTree(String name, byte[] optionsBytes, byte[] charsetBytes, byte[] initBytes)
            throws IOException {
        Path root = tempDir.resolve(name);
        Files.createDirectories(root.resolve("GRAFIKA"));
        Files.write(root.resolve("GRAFIKA/OPTIONS.PIC"), optionsBytes);
        Files.write(root.resolve("GRAFIKA/CHARSET1.PIC"), charsetBytes);
        if (initBytes != null) {
            Files.createDirectories(root.resolve("SAVE"));
            Files.write(root.resolve("SAVE/INIT"), initBytes);
        }
        return root;
    }

    @Test
    @DisplayName(
            "Media admission admits case-folded read-only trees and retains a detached snapshot across file changes")
    void admitsValidTreeReadOnlyAndRetainsVerifiedBytes() throws IOException {
        Path root = tempDir.resolve("valid-media");
        byte[] picBytes = "ENTRY_PIC_BYTES".getBytes(StandardCharsets.UTF_8);
        byte[] initBytes = "INIT_BYTES_1234".getBytes(StandardCharsets.UTF_8);
        var recipe = customRecipe(picBytes, initBytes, 4096);

        Files.createDirectories(root.resolve("grafika"));
        Files.createDirectories(root.resolve("save"));
        Files.write(root.resolve("grafika/options.pic"), picBytes);
        Files.write(root.resolve("save/init"), initBytes);
        Files.writeString(root.resolve("README.TXT"), "extra safe file");

        var result = MediaAdmission.admit(root, recipe);
        assertThat(result).isInstanceOf(MediaAdmissionResult.Admitted.class);
        var admitted = ((MediaAdmissionResult.Admitted) result).mediaSet();
        assertThat(admitted.walkedEntryCount()).isEqualTo(6);
        assertThat(admitted.recipeId()).isEqualTo("test-recipe");
        assertThat(admitted.recipeRevision()).isEqualTo(1);
        assertThat(admitted.findMember("GRAFIKA/OPTIONS.PIC")).isPresent();
        var member = admitted.findMember("GRAFIKA/OPTIONS.PIC").orElseThrow();
        assertThat(MediaAdmission.readVerifiedBytes(admitted, member)).isEqualTo(picBytes);

        var other = (MediaAdmissionResult.Admitted) MediaAdmission.admit(root, recipe);
        assertThat(other.mediaSet()).isEqualTo(admitted).hasSameHashCodeAs(admitted);
        var copy = MediaAdmission.readVerifiedBytes(admitted, member);
        copy[0] ^= 1;
        Files.write(root.resolve("grafika/options.pic"), copy);
        assertThat(MediaAdmission.readVerifiedBytes(admitted, member)).isEqualTo(picBytes);
        assertThat(MediaAdmission.admit(root, recipe))
                .isInstanceOfSatisfying(
                        MediaAdmissionResult.Rejected.class,
                        rejected -> assertThat(rejected.rejection().reason())
                                .isEqualTo(MediaRejectionReason.MEMBER_DIGEST_MISMATCH));
        Files.write(root.resolve("grafika/options.pic"), new byte[] {1});
        assertThat(MediaAdmission.admit(root, recipe))
                .isInstanceOfSatisfying(
                        MediaAdmissionResult.Rejected.class,
                        rejected -> assertThat(rejected.rejection().reason())
                                .isEqualTo(MediaRejectionReason.MEMBER_SIZE_MISMATCH));
        assertThatThrownBy(() -> MediaAdmission.readVerifiedBytes(member, " ", 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MediaAdmission.readVerifiedBytes(member, "test-recipe", 0))
                .isInstanceOf(IllegalArgumentException.class);

        Files.move(root, tempDir.resolve("offline"));
        assertThat(MediaAdmission.readVerifiedBytes(
                        admitted, admitted.findMember("SAVE/INIT").orElseThrow()))
                .isEqualTo(initBytes);
        assertThat(MediaAdmission.admit(root, recipe)).isInstanceOf(MediaAdmissionResult.Rejected.class);
    }

    @Test
    @DisplayName("A parent symlink cannot redirect retained bytes and fails a fresh admission")
    void retainedMemberIgnoresParentSwap() throws IOException {
        byte[] picture = {1, 2, 3};
        byte[] init = {4, 5, 6};
        Path root = createValidRoot("media", picture, init);
        var admitted = (MediaAdmissionResult.Admitted) MediaAdmission.admit(root, customRecipe(picture, init, 16));
        var binding = admitted.mediaSet();
        var member = binding.findMember("GRAFIKA/OPTIONS.PIC").orElseThrow();
        Path movedDirectory = Files.move(root.resolve("GRAFIKA"), tempDir.resolve("moved"));
        Files.createSymbolicLink(root.resolve("GRAFIKA"), movedDirectory);

        assertThat(MediaAdmission.readVerifiedBytes(binding, member)).isEqualTo(picture);
        assertThat(MediaAdmission.admit(root, customRecipe(picture, init, 16)))
                .isInstanceOfSatisfying(
                        MediaAdmissionResult.Rejected.class,
                        rejected -> assertThat(rejected.rejection().reason())
                                .isEqualTo(MediaRejectionReason.SYMLINK_REJECTED));
    }

    @Test
    @DisplayName("Retained content lookup refuses a member from another binding even when its digest matches")
    void refusesUnboundMember() throws IOException {
        byte[] picture = {1, 2, 3};
        byte[] init = {4, 5, 6};
        var recipe = customRecipe(picture, init, 16);
        var first =
                (MediaAdmissionResult.Admitted) MediaAdmission.admit(createValidRoot("first", picture, init), recipe);
        var second =
                (MediaAdmissionResult.Admitted) MediaAdmission.admit(createValidRoot("second", picture, init), recipe);
        var member = second.mediaSet().findMember("GRAFIKA/OPTIONS.PIC").orElseThrow();

        assertThatThrownBy(() -> MediaAdmission.readVerifiedBytes(first.mediaSet(), member))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("binding");
    }

    @Test
    @DisplayName(
            "Media admission enforces missing, file-root, missing-member, size, digest, symlink, and entry-limit rules")
    void rejectsInvalidAndUnsafeMediaTrees() throws IOException {
        byte[] picBytes = "PIC".getBytes(StandardCharsets.UTF_8);
        byte[] initBytes = "INIT".getBytes(StandardCharsets.UTF_8);
        var recipe = customRecipe(picBytes, initBytes, 4096);

        // Missing directory
        var missing = MediaAdmission.admit(tempDir.resolve("does-not-exist"), recipe);
        assertThat(missing).isInstanceOf(MediaAdmissionResult.Rejected.class);
        var missingRejection = ((MediaAdmissionResult.Rejected) missing).rejection();
        assertThat(missingRejection.reason()).isEqualTo(MediaRejectionReason.MISSING_DIRECTORY);
        assertThat(missingRejection.detail()).doesNotContain(tempDir.toString());

        // Regular file as root
        Path regularRoot = tempDir.resolve("not-a-dir.txt");
        Files.writeString(regularRoot, "hi");
        var notDir = MediaAdmission.admit(regularRoot, recipe);
        assertThat(((MediaAdmissionResult.Rejected) notDir).rejection().reason())
                .isEqualTo(MediaRejectionReason.NOT_A_DIRECTORY);

        // Missing member
        Path missingMemberRoot = tempDir.resolve("missing-member");
        Files.createDirectories(missingMemberRoot.resolve("GRAFIKA"));
        Files.write(missingMemberRoot.resolve("GRAFIKA/OPTIONS.PIC"), picBytes);
        var missingInit = MediaAdmission.admit(missingMemberRoot, recipe);
        assertThat(((MediaAdmissionResult.Rejected) missingInit).rejection().reason())
                .isEqualTo(MediaRejectionReason.MISSING_REQUIRED_MEMBER);

        // Size mismatch
        Path badSizeRoot = createValidRoot("bad-size", picBytes, initBytes);
        Files.write(badSizeRoot.resolve("SAVE/INIT"), "LONG_INIT".getBytes(StandardCharsets.UTF_8));
        var badSize = MediaAdmission.admit(badSizeRoot, recipe);
        assertThat(((MediaAdmissionResult.Rejected) badSize).rejection().reason())
                .isEqualTo(MediaRejectionReason.MEMBER_SIZE_MISMATCH);

        // Digest mismatch
        Path badDigestRoot = createValidRoot("bad-digest", picBytes, initBytes);
        Files.write(badDigestRoot.resolve("SAVE/INIT"), "XXXX".getBytes(StandardCharsets.UTF_8));
        var badDigest = MediaAdmission.admit(badDigestRoot, recipe);
        assertThat(((MediaAdmissionResult.Rejected) badDigest).rejection().reason())
                .isEqualTo(MediaRejectionReason.MEMBER_DIGEST_MISMATCH);

        // Descendant symlink
        Path symlinkRoot = createValidRoot("symlink", picBytes, initBytes);
        Path symlinkTarget = tempDir.resolve("outside-target.dat");
        Files.writeString(symlinkTarget, "outside");
        Files.createSymbolicLink(symlinkRoot.resolve("GRAFIKA/link.txt"), symlinkTarget);
        var symlink = MediaAdmission.admit(symlinkRoot, recipe);
        assertThat(((MediaAdmissionResult.Rejected) symlink).rejection().reason())
                .isEqualTo(MediaRejectionReason.SYMLINK_REJECTED);

        // Traversal entry limit: 4096 allowed, 4097 rejected
        Path limitOk = createValidRoot("limit-ok", picBytes, initBytes);
        // Root + GRAFIKA + OPTIONS.PIC + SAVE + INIT = 5 entries already; add 4091 extras = 4096 total
        Path extraDir = limitOk.resolve("EXTRA");
        Files.createDirectories(extraDir);
        for (int i = 0; i < 4090; i++) {
            Files.createFile(extraDir.resolve("F" + i));
        }
        assertThat(MediaAdmission.admit(limitOk, recipe)).isInstanceOf(MediaAdmissionResult.Admitted.class);
        Files.createFile(extraDir.resolve("OVER_LIMIT"));
        var overLimit = MediaAdmission.admit(limitOk, recipe);
        var overRejection = ((MediaAdmissionResult.Rejected) overLimit).rejection();
        assertThat(overRejection.reason()).isEqualTo(MediaRejectionReason.ENTRY_LIMIT_EXCEEDED);
        assertThat(overRejection.expectedRecipeId()).isEqualTo("test-recipe");
        assertThat(overRejection.expectedRecipeRevision()).isEqualTo(1);
    }

    @Test
    @DisplayName("Media admission rejects case-colliding relative paths on case-sensitive filesystems")
    void rejectsCaseCollidingRelativePaths() throws IOException {
        Path probeDir = Files.createDirectory(tempDir.resolve("case-sensitivity-probe"));
        Files.writeString(probeDir.resolve("case-probe.dat"), "1");
        Files.writeString(probeDir.resolve("CASE-PROBE.DAT"), "2");
        boolean caseSensitive;
        try (Stream<Path> entries = Files.list(probeDir)) {
            caseSensitive = entries.count() == 2L;
        }
        Assumptions.assumeTrue(caseSensitive, "Host filesystem under tempDir is case-insensitive");

        byte[] picBytes = "PIC".getBytes(StandardCharsets.UTF_8);
        byte[] initBytes = "INIT".getBytes(StandardCharsets.UTF_8);
        var recipe = customRecipe(picBytes, initBytes, 4096);

        Path collisionRoot = createValidRoot("collision", picBytes, initBytes);
        Files.writeString(collisionRoot.resolve("GRAFIKA/extra.dat"), "1");
        Files.writeString(collisionRoot.resolve("GRAFIKA/EXTRA.DAT"), "2");
        var collision = MediaAdmission.admit(collisionRoot, recipe);
        assertThat(collision)
                .isInstanceOfSatisfying(
                        MediaAdmissionResult.Rejected.class,
                        rejected -> assertThat(rejected.rejection().reason())
                                .isEqualTo(MediaRejectionReason.CASE_COLLISION));
    }

    @Test
    @DisplayName("Media admission rejects unreadable directories when POSIX permissions are enforced")
    void rejectsUnreadableDirectory() throws IOException {
        Assumptions.assumeTrue(
                tempDir.getFileSystem().supportedFileAttributeViews().contains("posix"),
                "POSIX file permissions unsupported on host filesystem");

        byte[] picBytes = "PIC".getBytes(StandardCharsets.UTF_8);
        byte[] initBytes = "INIT".getBytes(StandardCharsets.UTF_8);
        var recipe = customRecipe(picBytes, initBytes, 4096);

        Path unreadableDir = tempDir.resolve("unreadable");
        Files.createDirectories(unreadableDir);
        Files.setPosixFilePermissions(unreadableDir, EnumSet.noneOf(PosixFilePermission.class));
        try {
            Assumptions.assumeFalse(Files.isReadable(unreadableDir), "Current user can read chmod-000 directories");
            var result = MediaAdmission.admit(unreadableDir, recipe);
            assertThat(result)
                    .isInstanceOfSatisfying(
                            MediaAdmissionResult.Rejected.class,
                            rejected -> assertThat(rejected.rejection().reason())
                                    .isEqualTo(MediaRejectionReason.UNREADABLE));
        } finally {
            Files.setPosixFilePermissions(unreadableDir, EnumSet.allOf(PosixFilePermission.class));
        }
    }

    @Test
    @DisplayName("Media admission rejects special non-regular filesystem entries such as named pipes")
    void rejectsSpecialNonRegularEntries() throws Exception {
        Assumptions.assumeTrue(
                tempDir.getFileSystem().supportedFileAttributeViews().contains("posix"),
                "POSIX named pipes unsupported on host filesystem");

        byte[] picBytes = "PIC".getBytes(StandardCharsets.UTF_8);
        byte[] initBytes = "INIT".getBytes(StandardCharsets.UTF_8);
        var recipe = customRecipe(picBytes, initBytes, 4096);

        Path fifoRoot = createValidRoot("fifo-root", picBytes, initBytes);
        Process mkfifo;
        try {
            mkfifo = new ProcessBuilder("mkfifo", fifoRoot.resolve("named_pipe").toString()).start();
        } catch (IOException ex) {
            Assumptions.assumeTrue(false, "mkfifo unavailable: " + ex.getMessage());
            return;
        }
        boolean finished = mkfifo.waitFor(10, TimeUnit.SECONDS);
        if (!finished) {
            mkfifo.destroyForcibly();
        }
        Assumptions.assumeTrue(finished && mkfifo.exitValue() == 0, "mkfifo unavailable");
        var specialResult = MediaAdmission.admit(fifoRoot, recipe);
        assertThat(specialResult)
                .isInstanceOfSatisfying(
                        MediaAdmissionResult.Rejected.class,
                        rejected -> assertThat(rejected.rejection().reason())
                                .isEqualTo(MediaRejectionReason.UNSAFE_FILE_TYPE));
    }

    private Path createValidRoot(String name, byte[] picBytes, byte[] initBytes) throws IOException {
        Path root = tempDir.resolve(name);
        Files.createDirectories(root.resolve("GRAFIKA"));
        Files.createDirectories(root.resolve("SAVE"));
        Files.write(root.resolve("GRAFIKA/OPTIONS.PIC"), picBytes);
        Files.write(root.resolve("SAVE/INIT"), initBytes);
        return root;
    }

    private static MediaRecipe customRecipe(byte[] picBytes, byte[] initBytes, int maxEntries) {
        return new MediaRecipe(
                "test-recipe",
                1,
                "test-edition",
                maxEntries,
                List.of(
                        new MediaRecipe.RequiredMember(
                                "scene.entry-menu",
                                "GRAFIKA/OPTIONS.PIC",
                                picBytes.length,
                                MediaAdmission.sha256Hex(picBytes)),
                        new MediaRecipe.RequiredMember(
                                "data.initial-facilities",
                                "SAVE/INIT",
                                initBytes.length,
                                MediaAdmission.sha256Hex(initBytes))));
    }

    @Test
    @DisplayName("Admitted members identify missing content before validating its length")
    void rejectsNullContent() {
        assertThatThrownBy(
                        () -> new AdmittedMember("image", "image.pic", tempDir.resolve("image.pic"), 1, "digest", null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("content");
    }
}
