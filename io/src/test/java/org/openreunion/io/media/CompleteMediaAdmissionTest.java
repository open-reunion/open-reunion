package org.openreunion.io.media;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.AdmittedMember;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaAdmissionResult;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.media.admission.MediaRejectionReason;
import org.openreunion.testing.OriginalMediaAssumptions;

class CompleteMediaAdmissionTest {
    private static final List<String> VICTORY_PICTURE_PATHS = List.of(
            "VICTORY/TX1.PIC",
            "VICTORY/TX2.PIC",
            "VICTORY/PAL1.PIC",
            "VICTORY/RETURN.PIC",
            "VICTORY/TX3.PIC",
            "VICTORY/EARTH.PIC",
            "VICTORY/END.PIC",
            "VICTORY/TX4.PIC",
            "VICTORY/TX5.PIC",
            "VICTORY/CR1.PIC",
            "VICTORY/CR2.PIC",
            "VICTORY/CR3.PIC");

    private static final List<String> WINDOW_ANIM_PATHS = List.of(
            "ANIM/MAIN1.ANI", "ANIM/MAIN2.ANI", "ANIM/MAIN3.ANI", "ANIM/MAIN4.ANI", "ANIM/MAIN5.ANI", "ANIM/MAIN6.ANI");

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Bundled complete manifest rev 2 defines 867 members per edition, preserves canonical hashes, excludes SAVE/SETUP.SPD and the 8 unused corpus files, and rejects missing or corrupt members")
    void admitsAndValidatesCompleteManifestAcrossEditions() throws IOException {
        MediaRecipe recipe = MediaManifestLoader.loadDefault();
        assertThat(recipe.recipeId()).isEqualTo("playable-complete");
        assertThat(recipe.recipeRevision()).isEqualTo(2);
        assertThat(recipe.maxTraversalEntries()).isEqualTo(4096);
        assertThat(recipe.editionVariants())
                .extracting(MediaRecipe.EditionVariant::editionLabel)
                .containsExactly(MediaRecipe.ENGLISH_FLOPPY_EDITION, MediaRecipe.ENGLISH_CD_EDITION);
        for (MediaRecipe.EditionVariant variant : recipe.editionVariants()) {
            assertThat(variant.requiredMembers()).hasSize(867);
        }

        for (String path : VICTORY_PICTURE_PATHS) {
            assertThat(recipe.findMember(path))
                    .as("Expected %s in complete manifest", path)
                    .isPresent();
        }
        for (String path : List.of("VICTORY/ANIM1.ANI", "VICTORY/ENDSEQ.MOD")) {
            assertThat(recipe.findMember(path))
                    .as("Expected %s in complete manifest", path)
                    .isPresent();
        }
        for (String path : WINDOW_ANIM_PATHS) {
            assertThat(recipe.findMember(path))
                    .as("Expected %s in complete manifest", path)
                    .isPresent();
        }
        for (String path : List.of(
                "CREDITS/A1.PIC",
                "CREDITS/PAL3.PIC",
                "CREDITS/STEAL2.MOD",
                "INTRO/INTRO2.MOD",
                "INTROP/19X5.PIC",
                "ICON/ICON.ALL",
                "ICON/ICONMAIN.PIC",
                "MAP/MAP1_0.MAP",
                "TEXT/MESSAGE.TXT",
                "GRAFIKA/FACES.PIC",
                "GRAFIKA/BOLYGO.PIC",
                "GRAFIKA/DESIGNER.PIC",
                "ANIM/MAIN17.ANI",
                "GRAFIKA/RESEARCH.PIC",
                "GRAFIKA/SZATELIT.PIC",
                "VECTORS/V1.VEC",
                "SOUND/SAT1.SMP",
                "ANIM/MAIN1.SPD",
                "GRWAR/MAIN1.PIC",
                "GRWAR/MAIN2.PIC",
                "GRAFIKA/TRANSFER.PIC",
                "PLANETS/MUSZI.PIC",
                "GRAFIKA/KOLONIZ.PIC",
                "WAR/SPWAR.PIC",
                "WAR/SPVICT.PIC",
                "WAR/ANIM/ANIM.DEF",
                "WAR/GRWAR.PIC",
                "SOUND3/GRSND1.SMP",
                "SOUND3/GRSND32.SMP",
                "GRAFIKA/DEATH.PIC",
                "PICS/PIC5.PIC",
                "PICS/PIC6.PIC",
                "PICS/SZEK11.PIC",
                "TEXT/KERDES10.AT",
                "TEXT/VALASZ10.AT")) {
            assertThat(recipe.findMember(path))
                    .as("Expected %s in complete manifest", path)
                    .isPresent();
        }
        for (int actor : List.of(1, 2, 3, 4, 5, 6, 7, 9, 10)) {
            assertThat(recipe.findMember("TEXT/KERDES" + actor + ".LOC")).isPresent();
            assertThat(recipe.findMember("TEXT/VALASZ" + actor + ".LOC")).isPresent();
        }
        for (String unused : List.of(
                "SAVE/SETUP.SPD",
                "CREDITS/ANIM28.ANI",
                "CREDITS/CHARMED.PIC",
                "CREDITS/GRANDSLA.PIC",
                "CREDITS/STEAL3.MOD",
                "INTRO/PAL13.PIC",
                "INTRO/PAL14.PIC",
                "INTRO/PAL21.PIC",
                "INTRO/PLANET2.PIC")) {
            assertThat(recipe.findMember(unused))
                    .as("Expected unused corpus file %s absent from complete manifest", unused)
                    .isEmpty();
        }

        assertMemberSpec(
                recipe,
                "GRAFIKA/OPTIONS.PIC",
                "scene.entry-menu",
                6_652L,
                "b941cd6e6e73e92c9b5048811a8b29597813b9129883e522e2e03d618fbe4c9d");
        assertMemberSpec(
                recipe,
                "SAVE/INIT",
                "data.initial-facilities",
                14_002L,
                "a643823bf57c28de54a211079b9e0e6dc5725e9469e57439977ee579fcc8f069");
        assertMemberSpec(
                recipe,
                "GRAFIKA/CHARSET1.PIC",
                "font.charset-one",
                3_173L,
                "6028aae336d26d5b955e3136934d725e9ca2592c76a4a6302c612af459d464d8");
        assertThat(recipe.editionVariants().getLast().requiredMembers()).anySatisfy(member -> {
            assertThat(member.canonicalRelativePath()).isEqualTo("GRAFIKA/CHARSET1.PIC");
            assertThat(member.expectedBytes()).isEqualTo(3_985L);
            assertThat(member.expectedSha256())
                    .isEqualTo("e608f0cb25c83849ba1eae10feb4ccc80a18aa90260dc446536632c6a667c820");
        });
        assertMemberSpec(
                recipe,
                "PICS/PIC5.PIC",
                "scene.cutscene-five",
                47_054L,
                "dc44ed8e3e50db6966ec52cb4819b97b6bfafb024a3f7f50a8cddb534ce673e8");
        assertMemberSpec(
                recipe,
                "PICS/PIC6.PIC",
                "scene.cutscene-six",
                42_637L,
                "c81f976e33acbd451a69027d03a345be6b26e81d9c98c46cb80d3f4d0f16214e");
        assertMemberSpec(
                recipe,
                "PICS/SZEK11.PIC",
                "sprite.alien-talk-chair-eleven",
                5_601L,
                "667f5a821fcca38f0b611c742e5cb85ef1446267a3720d21a4aba1716d1448ff");
        assertMemberSpec(
                recipe,
                "TEXT/KERDES10.AT",
                "text.alien-talk-questions-ten",
                323L,
                "f983ec7187f7815b2e0fa2404332b62ec9a19ba3a45338a6a17e70edd11c3ec6");
        assertMemberSpec(
                recipe,
                "TEXT/VALASZ10.AT",
                "text.alien-talk-replies-ten",
                969L,
                "d994d0f77f12cd3137351215f27e74c89e94d741c87be300e112f79a389fe2c8");
        assertMemberSpec(
                recipe,
                "VICTORY/ENDSEQ.MOD",
                "music.victory-ending",
                179_786L,
                "ff5a98b9120e560b6fb09ea223f45b307205214fca11b6ae39ecc9f86552b74f");
        assertMemberSpec(
                recipe,
                "INTRO/INTRO2.MOD",
                "audio.music.intro-intro2",
                385_760L,
                "ec38705500e53d583d3e5d6d5d2081f5155ee9791361885141bd4484a8de6879");
        assertMemberSpec(
                recipe,
                "VICTORY/TX1.PIC",
                "scene.victory-tx1",
                4_574L,
                "62cce0c3f9620c940a7d22239e706655caad65893251e218111d4a4b1574f4c9");
        assertMemberSpec(
                recipe,
                "VICTORY/ANIM1.ANI",
                "anim.victory-one",
                52_545L,
                "ace4a90b7c6028b38527f7e53bc0a4f0634916dd62b8d3f3780ec20449b46020");

        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        Path cdDir = OriginalMediaAssumptions.assumeEnglishCdDir();

        MediaAdmissionResult floppyResult = MediaAdmission.admit(floppyDir, recipe);
        assertThat(floppyResult).isInstanceOfSatisfying(MediaAdmissionResult.Admitted.class, admitted -> {
            assertThat(admitted.mediaSet().editionLabel()).isEqualTo(MediaRecipe.ENGLISH_FLOPPY_EDITION);
            assertThat(admitted.mediaSet().membersByCanonicalPath()).hasSize(867);
        });
        MediaAdmissionResult cdResult = MediaAdmission.admit(cdDir, recipe);
        assertThat(cdResult).isInstanceOfSatisfying(MediaAdmissionResult.Admitted.class, admitted -> {
            assertThat(admitted.mediaSet().editionLabel()).isEqualTo(MediaRecipe.ENGLISH_CD_EDITION);
            assertThat(admitted.mediaSet().membersByCanonicalPath()).hasSize(867);
        });

        AdmittedMediaSet admittedFloppy = ((MediaAdmissionResult.Admitted) floppyResult).mediaSet();
        Path copyRoot = tempDir.resolve("complete-copy");
        for (AdmittedMember member : admittedFloppy.membersByCanonicalPath().values()) {
            Path target = copyRoot.resolve(member.canonicalRelativePath());
            Files.createDirectories(target.getParent());
            Files.write(target, MediaAdmission.readVerifiedBytes(admittedFloppy, member));
        }
        assertThat(MediaAdmission.admit(copyRoot, recipe)).isInstanceOf(MediaAdmissionResult.Admitted.class);

        assertMissingRejected(copyRoot, recipe, "VICTORY/TX1.PIC", "scene.victory-tx1");
        assertCorruptRejected(copyRoot, recipe, "VICTORY/TX1.PIC", "scene.victory-tx1");
        assertMissingRejected(copyRoot, recipe, "VICTORY/ENDSEQ.MOD", "music.victory-ending");
        assertCorruptRejected(copyRoot, recipe, "VICTORY/ENDSEQ.MOD", "music.victory-ending");
        assertMissingRejected(copyRoot, recipe, "INTRO/INTRO2.MOD", "audio.music.intro-intro2");
        assertCorruptRejected(copyRoot, recipe, "INTRO/INTRO2.MOD", "audio.music.intro-intro2");
        assertCorruptRejected(copyRoot, recipe, "PICS/PIC6.PIC", "scene.cutscene-six");
        assertCorruptRejected(copyRoot, recipe, "PICS/SZEK11.PIC", "sprite.alien-talk-chair-eleven");
        assertCorruptRejected(copyRoot, recipe, "TEXT/KERDES10.AT", "text.alien-talk-questions-ten");
        assertCorruptRejected(copyRoot, recipe, "TEXT/VALASZ10.AT", "text.alien-talk-replies-ten");
    }

    private static void assertMemberSpec(
            MediaRecipe recipe, String path, String expectedRole, long expectedBytes, String expectedSha256) {
        var member = recipe.findMember(path).orElseThrow();
        assertThat(member.role()).isEqualTo(expectedRole);
        assertThat(member.expectedBytes()).isEqualTo(expectedBytes);
        assertThat(member.expectedSha256()).isEqualTo(expectedSha256);
    }

    private static void assertMissingRejected(
            Path copyRoot, MediaRecipe recipe, String relativePath, String expectedRole) throws IOException {
        Path target = copyRoot.resolve(relativePath);
        byte[] original = Files.readAllBytes(target);
        Files.delete(target);
        try {
            assertThat(MediaAdmission.admit(copyRoot, recipe))
                    .isInstanceOfSatisfying(MediaAdmissionResult.Rejected.class, rejected -> {
                        assertThat(rejected.rejection().reason())
                                .isEqualTo(MediaRejectionReason.MISSING_REQUIRED_MEMBER);
                        assertThat(rejected.rejection().role()).isEqualTo(expectedRole);
                        assertThat(rejected.rejection().relativePath()).isEqualTo(relativePath);
                    });
        } finally {
            Files.write(target, original);
        }
    }

    private static void assertCorruptRejected(
            Path copyRoot, MediaRecipe recipe, String relativePath, String expectedRole) throws IOException {
        Path target = copyRoot.resolve(relativePath);
        byte[] original = Files.readAllBytes(target);
        byte[] corrupted = original.clone();
        corrupted[0] ^= 0x01;
        Files.write(target, corrupted);
        try {
            assertThat(MediaAdmission.admit(copyRoot, recipe))
                    .isInstanceOfSatisfying(MediaAdmissionResult.Rejected.class, rejected -> {
                        assertThat(rejected.rejection().reason())
                                .isEqualTo(MediaRejectionReason.MEMBER_DIGEST_MISMATCH);
                        assertThat(rejected.rejection().role()).isEqualTo(expectedRole);
                        assertThat(rejected.rejection().relativePath()).isEqualTo(relativePath);
                    });
        } finally {
            Files.write(target, original);
        }
    }
}
