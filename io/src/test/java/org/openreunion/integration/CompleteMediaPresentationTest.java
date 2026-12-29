package org.openreunion.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.AdmittedMember;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaAdmissionResult;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.media.asset.CommandRoomAnimAsset;
import org.openreunion.media.asset.CutsceneAnimAsset;
import org.openreunion.media.asset.CutsceneMusicAsset;
import org.openreunion.media.asset.CutsceneStillAsset;
import org.openreunion.media.asset.IntroMode12StripAsset;
import org.openreunion.media.format.mod.ModDecoder;
import org.openreunion.media.format.mod.ModFormatException;
import org.openreunion.media.format.mod.ModModule;
import org.openreunion.media.format.mod.ModSample;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.StreamingMusicTrack;
import org.openreunion.testing.OriginalMediaAssumptions;

class CompleteMediaPresentationTest {
    private static final List<CutsceneStillAsset> VICTORY_PICTURE_ASSETS = List.of(
            CutsceneStillAsset.VICTORY_TX1,
            CutsceneStillAsset.VICTORY_TX2,
            CutsceneStillAsset.VICTORY_PAL1,
            CutsceneStillAsset.VICTORY_RETURN,
            CutsceneStillAsset.VICTORY_TX3,
            CutsceneStillAsset.VICTORY_EARTH,
            CutsceneStillAsset.VICTORY_END,
            CutsceneStillAsset.VICTORY_TX4,
            CutsceneStillAsset.VICTORY_TX5,
            CutsceneStillAsset.VICTORY_CR1,
            CutsceneStillAsset.VICTORY_CR2,
            CutsceneStillAsset.VICTORY_CR3);

    private static final List<CommandRoomAnimAsset> WINDOW_ANIM_ASSETS = List.of(
            CommandRoomAnimAsset.of(1),
            CommandRoomAnimAsset.of(2),
            CommandRoomAnimAsset.of(3),
            CommandRoomAnimAsset.of(4),
            CommandRoomAnimAsset.of(5),
            CommandRoomAnimAsset.of(6));

    @Test
    @DisplayName(
            "MediaRoleRepository decodes all VICTORY pictures, 19-frame ANIM1.ANI, ENDSEQ.MOD track, and MAIN1..6 animations across Floppy and CD")
    void decodesCompleteEndingAndWindowResourcesAcrossEditions() throws ModFormatException {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        Path cdDir = OriginalMediaAssumptions.assumeEnglishCdDir();
        MediaRecipe recipe = MediaManifestLoader.loadDefault();

        MediaAdmissionResult floppyResult = MediaAdmission.admit(floppyDir, recipe);
        MediaAdmissionResult cdResult = MediaAdmission.admit(cdDir, recipe);
        assertThat(floppyResult).isInstanceOf(MediaAdmissionResult.Admitted.class);
        assertThat(cdResult).isInstanceOf(MediaAdmissionResult.Admitted.class);

        var repo = new MediaRoleRepository();
        for (AdmittedMediaSet admitted : List.of(
                ((MediaAdmissionResult.Admitted) floppyResult).mediaSet(),
                ((MediaAdmissionResult.Admitted) cdResult).mediaSet())) {
            for (CutsceneStillAsset picAsset : VICTORY_PICTURE_ASSETS) {
                IndexedPicture pic = repo.readIndexedPicture(admitted, picAsset);
                assertThat(pic.width()).isEqualTo(320);
                assertThat(pic.height()).isEqualTo(200);
            }

            List<IndexedPicture> animFrames = repo.readAnimFrames(admitted, CutsceneAnimAsset.VICTORY_ENDING);
            assertThat(animFrames).hasSize(19);
            for (IndexedPicture frame : animFrames) {
                assertThat(frame.width()).isEqualTo(320);
                assertThat(frame.height()).isEqualTo(200);
            }

            StreamingMusicTrack track = repo.openMusicTrack(admitted, CutsceneMusicAsset.VICTORY_ENDSEQ, 44_100);
            short[] pcm = new short[2048 * 2];
            int mixed = track.mixFrames(pcm, 2048);
            assertThat(mixed).isEqualTo(2048);
            assertThat(hasNonZeroAudio(pcm)).isTrue();

            int[] expectedWindowFrames = {9, 30, 13, 18, 28, 13};
            for (int i = 0; i < WINDOW_ANIM_ASSETS.size(); i++) {
                List<IndexedPicture> windowFrames = repo.readAnimFrames(admitted, WINDOW_ANIM_ASSETS.get(i));
                assertThat(windowFrames).hasSize(expectedWindowFrames[i]);
                for (IndexedPicture frame : windowFrames) {
                    assertThat(frame.width()).isEqualTo(44);
                    assertThat(frame.height()).isEqualTo(66);
                }
            }

            for (CutsceneStillAsset palAsset : List.of(
                    CutsceneStillAsset.CREDITS_PAL3, CutsceneStillAsset.CREDITS_PAL4, CutsceneStillAsset.INTRO_PAL11)) {
                byte[] pal = repo.readCutscenePalette(admitted, palAsset);
                assertThat(pal).hasSize(IndexedPicture.PALETTE_BYTES);
                for (byte b : pal) {
                    assertThat(Byte.toUnsignedInt(b)).isLessThanOrEqualTo(63);
                }
            }

            IndexedPicture wideCaption = repo.readIndexedPicture(admitted, IntroMode12StripAsset.of("19", 5));
            assertThat(wideCaption.width()).isEqualTo(636);
            assertThat(wideCaption.height()).isEqualTo(80);

            AdmittedMember intro2Member =
                    admitted.findMember(CutsceneMusicAsset.INTRO_2).orElseThrow();
            ModModule intro2 = ModDecoder.decodeWithFinalSampleDeficit(
                    MediaAdmission.readVerifiedBytes(admitted, intro2Member),
                    MediaRoleRepository.INTRO2_MOD_FINAL_SAMPLE_DEFICIT_BYTES);
            ModSample sample21 = intro2.sample(21);
            assertThat(sample21.lengthBytes()).isEqualTo(9_476);
            assertThat(sample21.pcmBytes()).hasSize(9_476);

            for (CutsceneMusicAsset cutsceneMod :
                    List.of(CutsceneMusicAsset.CREDITS_STEAL2, CutsceneMusicAsset.INTRO_2)) {
                StreamingMusicTrack introTrack = repo.openMusicTrack(admitted, cutsceneMod, 44_100);
                short[] introPcm = new short[2048 * 2];
                assertThat(introTrack.mixFrames(introPcm, 2048)).isEqualTo(2048);
                assertThat(hasNonZeroAudio(introPcm)).isTrue();
            }

            for (CutsceneAnimAsset firstFrameAnim : List.of(CutsceneAnimAsset.intro(7), CutsceneAnimAsset.intro(11))) {
                List<IndexedPicture> frames = repo.decodeAnimFramesUncached(admitted, firstFrameAnim, true);
                assertThat(frames).isNotEmpty();
                assertThat(frames.getFirst().width()).isEqualTo(320);
                assertThat(frames.getFirst().height()).isEqualTo(200);
            }

            List<IndexedPicture> anim3Range =
                    repo.decodeAnimFramesRangeUncached(admitted, CutsceneAnimAsset.credits(3), 30, 165, false);
            assertThat(anim3Range).hasSize(135);
            assertThat(anim3Range.getFirst().width()).isEqualTo(320);
            assertThat(anim3Range.getFirst().height()).isEqualTo(200);
        }
    }

    private static boolean hasNonZeroAudio(short[] pcm) {
        for (short sample : pcm) {
            if (sample != 0) {
                return true;
            }
        }
        return false;
    }
}
