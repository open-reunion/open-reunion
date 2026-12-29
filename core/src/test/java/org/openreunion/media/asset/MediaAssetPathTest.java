package org.openreunion.media.asset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class MediaAssetPathTest {
    @Test
    @DisplayName(
            "MediaAssetPaths.allPlayableComplete holds 867 unique uppercase forward-slash handles with case-insensitive lookup")
    void allPlayableCompleteContains867UniqueNormalisedHandles() {
        List<MediaAssetPath> all = MediaAssetPaths.allPlayableComplete();
        assertThat(all).hasSize(867);

        Set<String> handlePaths = new HashSet<>(all.size() * 2);
        for (MediaAssetPath asset : all) {
            String path = asset.canonicalRelativePath();
            assertThat(handlePaths.add(path))
                    .as("Duplicate canonical path in MediaAssetPaths: %s", path)
                    .isTrue();
            assertThat(path).isEqualTo(path.toUpperCase(Locale.ROOT)).doesNotContain("\\");
            assertThat(MediaAssetPaths.findByCanonicalPath(
                            path.replace('/', '\\').toLowerCase(Locale.ROOT)))
                    .contains(asset);
        }

        assertThat(MediaAssetPaths.findByCanonicalPath("GRAFIKA/DOES_NOT_EXIST.PIC"))
                .isEmpty();
        assertThatThrownBy(() -> MediaAssetPaths.findByCanonicalPath(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> all.add(BinaryDataAsset.INITIAL_FACILITIES))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName(
            "Format-typed sealed MediaAssetPath subtypes strictly partition extensions and separate GRWAR AdLib tunes from PictureAsset")
    void sealedSubtypesStrictlyMatchCanonicalExtensions() {
        for (MediaAssetPath asset : MediaAssetPaths.allPlayableComplete()) {
            String path = asset.canonicalRelativePath();
            switch (asset) {
                case PictureAsset _ ->
                    assertThat(path)
                            .as("PictureAsset must be a visual .PIC outside GRWAR/: %s", path)
                            .endsWith(".PIC")
                            .doesNotStartWith("GRWAR/");
                case AnimAsset _ -> assertThat(path).endsWith(".ANI");
                case AdlibTrackAsset _ -> assertThat(path).startsWith("GRWAR/").endsWith(".PIC");
                case ModuleMusicAsset _ -> assertThat(path).matches(".*\\.(MOD|SPD)$");
                case SfxAsset _ -> assertThat(path).endsWith(".SMP");
                case VectorAsset _ -> assertThat(path).endsWith(".VEC");
                case SurfaceMapAsset _ -> assertThat(path).endsWith(".MAP");
                case TransformedTextAsset _ -> assertThat(path).matches(".*\\.(TXT|AT|LOC|SP)$");
                case RawTextTableAsset _ -> assertThat(path).endsWith(".RAW");
                case BinaryDataAsset _ -> assertThat(path).isIn("SAVE/INIT", "ICON/ICON.ALL", "WAR/ANIM/ANIM.DEF");
            }
        }
    }

    @Test
    @DisplayName("Validated asset family factories enforce exact admitted ranges, gaps, and case-insensitive lookups")
    void familyFactoriesEnforceExactRangesAndGaps() {
        assertThat(SurfaceMapAsset.of(5, 8).canonicalRelativePath()).isEqualTo("MAP/MAP5_8.MAP");
        assertThat(SurfaceMapAsset.tryOf(5, 9)).isEmpty();
        assertThatThrownBy(() -> SurfaceMapAsset.of(5, 9)).isInstanceOf(IllegalArgumentException.class);
        assertThat(SurfaceMapAsset.variantCount(1)).isEqualTo(10);
        assertThat(SurfaceMapAsset.variantCount(0)).isZero();
        assertThat(SurfaceMapAsset.variantCount(-1)).isZero();
        assertThat(SurfaceMapAsset.variantCount(12)).isZero();

        assertThat(DialogueTextAsset.spaceLocalQuestions(1).canonicalRelativePath())
                .isEqualTo("TEXT/KERDES1.LOC");
        assertThat(DialogueTextAsset.trySpaceLocalQuestions(8)).isEmpty();
        assertThat(DialogueTextAsset.tryAlienTalkQuestions(1)).isEmpty();
        assertThat(DialogueTextAsset.tryAlienTalkReplies(8)).isEmpty();
        assertThat(DialogueTextAsset.alienTalkReplies(10).canonicalRelativePath())
                .isEqualTo("TEXT/VALASZ10.AT");

        assertThat(AlienPictureAsset.barPatron(7).canonicalRelativePath()).isEqualTo("ALIEN/KOCSMB7.PIC");
        assertThat(AlienPictureAsset.tryBarPatron(6)).isEmpty();
        assertThat(AlienPictureAsset.tryBarPatron(8)).isEmpty();
        assertThat(AlienPictureAsset.tryPortrait(17)).isEmpty();

        assertThat(DiplomacyScenePictureAsset.tryScene(8)).isEmpty();
        assertThat(DiplomacyScenePictureAsset.scene(10)).isEqualTo(DiplomacyScenePictureAsset.PIC10);
        assertThat(DiplomacyScenePictureAsset.tryChair(1)).isEmpty();
        assertThat(DiplomacyScenePictureAsset.tryChair(7)).isEmpty();
        assertThat(DiplomacyScenePictureAsset.chair(11)).isEqualTo(DiplomacyScenePictureAsset.SZEK11);

        assertThat(CombatPictureAsset.tryGroundField(2)).isEmpty();
        assertThat(CombatPictureAsset.groundFieldOrDefault(2)).isEqualTo(CombatPictureAsset.GRF1);
        assertThat(CombatPictureAsset.spaceFace(0)).isEqualTo(CombatPictureAsset.SPFACE0);
        assertThat(CombatPictureAsset.trySpaceFace(4)).isEmpty();

        assertThat(GroundWarSfxAsset.tryOf(12)).isEmpty();
        assertThat(GroundWarSfxAsset.of(20).canonicalRelativePath()).isEqualTo("SOUND3/GRSND20.SMP");
        assertThat(SpaceWarSfxAsset.tryOf(46)).isEmpty();
        assertThat(CommandRoomAnimAsset.tryOf(7)).isEmpty();
        assertThat(CommandRoomAnimAsset.of(17).canonicalRelativePath()).isEqualTo("ANIM/MAIN17.ANI");
        assertThat(CutsceneAnimAsset.tryIntro(2)).isEmpty();
        assertThat(CutsceneAnimAsset.tryCredits(5)).isEmpty();
        assertThat(CutsceneAnimAsset.VICTORY_ENDING.canonicalRelativePath()).isEqualTo("VICTORY/ANIM1.ANI");
        assertThat(CombatAnimAsset.tryGroundPortrait(15)).isEmpty();
        assertThat(CombatAnimAsset.trySpaceWeapon(26)).isEmpty();

        assertThat(IntroMode12StripAsset.of("10_2", 5).canonicalRelativePath()).isEqualTo("INTROP/10_2X5.PIC");
        assertThat(IntroMode12StripAsset.tryOf("22", 1)).isEmpty();
        assertThat(IntroMode12StripAsset.tryOf("1", 6)).isEmpty();

        assertThat(PlanetPictureAsset.surfaceAnimation(5).canonicalRelativePath())
                .isEqualTo("PLANETS/FANIM5.PIC");
        assertThat(PlanetPictureAsset.trySurfaceAnimation(2)).isEmpty();
        assertThat(PlanetPictureAsset.COCKPIT_FRAME.canonicalRelativePath()).isEqualTo("PLANETS/MUSZI.PIC");
        assertThat(PlanetPictureAsset.all()).hasSize(100);
        assertThat(PlanetPictureAsset.all()).isSameAs(PlanetPictureAsset.all());
        assertThatThrownBy(() -> PlanetPictureAsset.all().clear()).isInstanceOf(UnsupportedOperationException.class);

        assertThat(VectorAsset.tryOf(0)).isEmpty();
        assertThatThrownBy(() -> VectorAsset.of(0)).isInstanceOf(IllegalArgumentException.class);
        assertThat(VectorAsset.of(35).canonicalRelativePath()).isEqualTo("VECTORS/V35.VEC");
        assertThat(FacilityPictureAsset.tryOf(27)).isEmpty();
        assertThatThrownBy(() -> FacilityPictureAsset.of(27)).isInstanceOf(IllegalArgumentException.class);
        assertThat(InfoPictureAsset.tryOf(0)).isEmpty();
        assertThatThrownBy(() -> InfoPictureAsset.of(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SpaceWarSfxAsset.of(46)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GroundWarSfxAsset.of(12)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CommandRoomAnimAsset.of(7)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CutsceneAnimAsset.tryOf(null, 1)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> DialogueTextAsset.tryOf(null, 1)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> CombatAnimAsset.tryOf(null, 1)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> AlienPictureAsset.tryOf(null, 1)).isInstanceOf(NullPointerException.class);
        assertThat(IntroMode12StripAsset.tryOf(null, 1)).isEmpty();
        assertThat(UiSfxAsset.fromCueName(null)).isEmpty();
        assertThat(SoundtrackModuleAsset.fromTrackKey(null)).isEmpty();
        assertThat(AdlibTrackAsset.fromTrackKey(null)).isEmpty();

        assertThat(UiSfxAsset.CLICK_OK.cueName()).isEqualTo("click-ok");
        assertThat(UiSfxAsset.fromCueName("  Click-Ok ")).contains(UiSfxAsset.CLICK_OK);
        assertThat(UiSfxAsset.fromCueName("missing")).isEmpty();
        for (UiSfxAsset asset : UiSfxAsset.all()) {
            assertThat(UiSfxAsset.fromCueName(asset.cueName())).contains(asset);
        }
        assertThat(SoundtrackModuleAsset.fromTrackKey("MAIN1")).contains(SoundtrackModuleAsset.MAIN1);
        assertThat(AdlibTrackAsset.fromTrackKey("MAIN1")).contains(AdlibTrackAsset.MAIN1);
        assertThat(AdlibTrackAsset.fromTrackKey("no")).isEmpty();
        assertThat(CutsceneStillAsset.creditsMode12Strip(5)).isEqualTo(CutsceneStillAsset.CREDITS_A5);
        assertThat(CutsceneStillAsset.tryCreditsMode12Strip(6)).isEmpty();
        assertThat(UiScreenPictureAsset.commanderPortraitSheet(4)).isEqualTo(UiScreenPictureAsset.FACES4);
        assertThat(UiScreenPictureAsset.satellitePicture(1)).isEqualTo(UiScreenPictureAsset.SAT1);
    }
}
