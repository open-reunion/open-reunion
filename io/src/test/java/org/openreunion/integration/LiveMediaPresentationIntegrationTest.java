package org.openreunion.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaAdmissionResult;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.media.asset.AdlibTrackAsset;
import org.openreunion.media.asset.AlienPictureAsset;
import org.openreunion.media.asset.CombatPictureAsset;
import org.openreunion.media.asset.CommandRoomAnimAsset;
import org.openreunion.media.asset.CutsceneAnimAsset;
import org.openreunion.media.asset.CutsceneMusicAsset;
import org.openreunion.media.asset.CutsceneStillAsset;
import org.openreunion.media.asset.DialogueTextAsset;
import org.openreunion.media.asset.DiplomacyScenePictureAsset;
import org.openreunion.media.asset.PictureAsset;
import org.openreunion.media.asset.RawTextTableAsset;
import org.openreunion.media.asset.SfxAsset;
import org.openreunion.media.asset.SoundtrackModuleAsset;
import org.openreunion.media.asset.SurfaceMapAsset;
import org.openreunion.media.asset.TextTableAsset;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.asset.UiSfxAsset;
import org.openreunion.media.asset.VectorAsset;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedIcon;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.InfoBuyViewport;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.PicMask;
import org.openreunion.media.presentation.PreparedSfxClip;
import org.openreunion.media.presentation.PreparedSurfaceMap;
import org.openreunion.media.presentation.PreparedVecModel;
import org.openreunion.media.presentation.StreamingMusicTrack;
import org.openreunion.media.presentation.VecViewportRenderer;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.testing.OriginalMediaTestPaths;

class LiveMediaPresentationIntegrationTest {
    static Stream<Arguments> mediaEditions() {
        return Stream.of(
                Arguments.of(
                        "Floppy", OriginalMediaTestPaths.configuredFloppyDir().orElse(null)),
                Arguments.of(
                        "Official English CD",
                        OriginalMediaTestPaths.configuredEnglishCdDir().orElse(null)));
    }

    @Test
    @DisplayName(
            "Live Floppy and English CD corpora pass complete manifest admission, DAC invariants, and 0-diff base glyph checks")
    void verifiesDualEditionLiveMediaAndCharsetParity() {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        Path cdDir = OriginalMediaAssumptions.assumeEnglishCdDir();

        AdmittedMediaSet floppySet = admitComplete(floppyDir, MediaRecipe.ENGLISH_FLOPPY_EDITION);
        AdmittedMediaSet cdSet = admitComplete(cdDir, MediaRecipe.ENGLISH_CD_EDITION);

        var repo = new MediaRoleRepository();

        // Compare CHARSET1.PIC across Floppy (20x16) and English CD (40x8) for all 78 shared glyphs (0..77).
        CharsetGlyphSheet floppySheet = repo.readCharsetSheet(floppySet);
        CharsetGlyphSheet cdSheet = repo.readCharsetSheet(cdSet);
        assertThat(floppySheet.compactCdLayout()).isFalse();
        assertThat(floppySheet.columns()).isEqualTo(20);
        assertThat(floppySheet.cellPitchX()).isEqualTo(16);
        assertThat(cdSheet.compactCdLayout()).isTrue();
        assertThat(cdSheet.columns()).isEqualTo(40);
        assertThat(cdSheet.cellPitchX()).isEqualTo(8);

        for (int ordinal = 0; ordinal < CharsetGlyphSheet.BASE_GLYPH_ORDER.length(); ordinal++) {
            char ch = CharsetGlyphSheet.BASE_GLYPH_ORDER.charAt(ordinal);
            CharsetGlyphSheet.GlyphRegion floppyCell = floppySheet.glyphRegionFor(ch);
            CharsetGlyphSheet.GlyphRegion cdCell = cdSheet.glyphRegionFor(ch);
            for (int y = 0; y < CharsetGlyphSheet.GLYPH_HEIGHT; y++) {
                for (int x = 0; x < CharsetGlyphSheet.GLYPH_WIDTH; x++) {
                    assertThat(floppySheet.rawPixelAt(floppyCell.srcX() + x, floppyCell.srcY() + y))
                            .as("Glyph '%s' ordinal %d pixel (%d,%d)", ch, ordinal, x, y)
                            .isEqualTo(cdSheet.rawPixelAt(cdCell.srcX() + x, cdCell.srcY() + y));
                }
            }
        }

        // Explicitly confirm digit '3', punctuation, brackets '(' / ')', Floppy miss blank, and CD accents.
        for (char required : "0123456789:%-/.()".toCharArray()) {
            assertThat(hasNonZeroInk(floppySheet, required))
                    .as("Expected non-zero ink for '%s'", required)
                    .isTrue();
        }
        CharsetGlyphSheet.GlyphRegion floppyMiss = floppySheet.glyphRegionFor('\u008E');
        assertThat(floppyMiss).isEqualTo(new CharsetGlyphSheet.GlyphRegion(288, 24, 6, 8));
        assertThat(hasNonZeroInk(floppySheet, '\u008E')).isFalse();
        assertThat(hasNonZeroInk(cdSheet, '\u008E')).isTrue();
        assertThat(hasNonZeroInk(cdSheet, '\u0082')).isTrue();
        assertThat(hasNonZeroInk(cdSheet, '\u0001')).isTrue();
        CharsetGlyphSheet.GlyphRegion cdSpace = cdSheet.glyphRegionFor(' ');
        assertThat(cdSheet.glyphRegionFor('\u0083')).isEqualTo(cdSpace);
        assertThat(cdSheet.glyphRegionFor('\u008C')).isEqualTo(cdSpace);
        assertThat(cdSheet.glyphRegionFor('\u008B')).isEqualTo(cdSpace);
        assertThat(cdSheet.glyphRegionFor('\u018E')).isEqualTo(cdSpace);

        // Verify DAC invariants, icons, CRT Disk contrast, MAIN17.ANI, and RAW tables on both sets.
        verifyLiveCompositorSuite(repo, floppySet);
        verifyLiveCompositorSuite(repo, cdSet);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("mediaEditions")
    @DisplayName("All 35 catalogue models render bounded blue faces and repaint without advancing rotation")
    void shadedCatalogue(String edition, Path mediaDir) {
        Path directory = OriginalMediaAssumptions.assumeMediaDir(edition, mediaDir);
        var admitted = ((MediaAdmissionResult.Admitted)
                        MediaAdmission.admit(directory, MediaManifestLoader.loadDefault()))
                .mediaSet();
        var repo = new MediaRoleRepository();
        var viewport = new InfoBuyViewport();
        var canvas = new IndexedCanvas();
        var dac = new VgaDac();
        canvas.clear(3);
        for (int ordinal = 1; ordinal <= 35; ordinal++) {
            var model = repo.prepareInfoBuyModel(admitted, VectorAsset.of(ordinal));
            viewport.render(canvas, dac, model, ordinal, 0);
            byte[] initial = canvas.snapshotRegion(6, 55, 114, 115);
            int count = 0;
            for (byte pixel : initial) {
                int colour = Byte.toUnsignedInt(pixel);
                if (colour != 0x40) {
                    assertThat(colour).as("product %d", ordinal).isBetween(0xC0, 0xEF);
                    count++;
                }
            }
            assertThat(count).as("product %d", ordinal).isPositive();
            viewport.render(canvas, dac, model, ordinal, 67);
            byte[] turned = canvas.snapshotRegion(6, 55, 114, 115);
            assertThat(turned).isNotEqualTo(initial);
            canvas.fillRect(6, 55, 114, 115, 0);
            viewport.render(canvas, dac, model, ordinal, 67);
            assertThat(canvas.snapshotRegion(6, 55, 114, 115)).isEqualTo(turned);
            assertThat(canvas.pixelAt(5, 112)).isEqualTo(3);
            assertThat(canvas.pixelAt(120, 112)).isEqualTo(3);
        }
    }

    @Test
    @DisplayName(
            "Complete manifest admits both Floppy and English CD read-only, caches presentation SMP/MOD/VEC roles, and tracks LRU hits/misses")
    void admitsDualEditionAndCachesPresentationRoles() {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        Path cdDir = OriginalMediaAssumptions.assumeEnglishCdDir();

        AdmittedMediaSet floppy = admitComplete(floppyDir, MediaRecipe.ENGLISH_FLOPPY_EDITION);
        AdmittedMediaSet cd = admitComplete(cdDir, MediaRecipe.ENGLISH_CD_EDITION);
        assertThat(floppy.findMember("SAVE/SETUP.SPD")).isEmpty();

        var repo = new MediaRoleRepository();
        PreparedSfxClip satSfx = repo.prepareSfxClip(floppy, UiSfxAsset.SAT1);
        assertThat(repo.prepareSfxClip(floppy, UiSfxAsset.SAT1)).isSameAs(satSfx);
        assertThat(repo.smpCacheMisses()).isEqualTo(1);
        assertThat(repo.smpCacheHits()).isEqualTo(1);

        StreamingMusicTrack track = repo.openMusicTrack(floppy, SoundtrackModuleAsset.MAIN1, 44_100);
        assertThat(repo.modCacheMisses()).isEqualTo(1);
        repo.openMusicTrack(floppy, SoundtrackModuleAsset.MAIN1, 44_100);
        assertThat(repo.modCacheHits()).isEqualTo(1);
        short[] pcm = new short[1024 * 2];
        assertThat(track.mixFrames(pcm, 1024)).isEqualTo(1024);

        StreamingMusicTrack fmTrack = repo.openAdlibMusicTrack(floppy, AdlibTrackAsset.MAIN1, 44_100);
        assertThat(repo.adlibCacheMisses()).isEqualTo(1);
        repo.openAdlibMusicTrack(floppy, AdlibTrackAsset.MAIN1, 44_100);
        assertThat(repo.adlibCacheHits()).isEqualTo(1);
        short[] fmPcm = new short[4096 * 2];
        assertThat(fmTrack.mixFrames(fmPcm, 4096)).isEqualTo(4096);
        assertThat(fmTrack.bpm()).isZero();

        PreparedVecModel v3 = repo.prepareVecModel(floppy, VectorAsset.of(3));
        assertThat(repo.prepareVecModel(floppy, VectorAsset.of(3))).isSameAs(v3);
        assertThat(repo.vecCacheMisses()).isEqualTo(1);
        assertThat(repo.vecCacheHits()).isEqualTo(1);

        var canvas = new IndexedCanvas();
        canvas.clear(0x99);
        VecViewportRenderer.renderWireframe(
                canvas,
                v3,
                VecViewportRenderer.INFO_BUY_VIEWPORT_X,
                VecViewportRenderer.INFO_BUY_VIEWPORT_Y,
                VecViewportRenderer.INFO_BUY_VIEWPORT_W,
                VecViewportRenderer.INFO_BUY_VIEWPORT_H,
                0.45,
                0.35,
                0x40,
                0x42,
                0x44,
                0x46);

        int bgPixels = 0;
        int inkPixels = 0;
        for (int y = 0; y < IndexedCanvas.HEIGHT; y++) {
            for (int x = 0; x < IndexedCanvas.WIDTH; x++) {
                boolean inside = x >= VecViewportRenderer.INFO_BUY_VIEWPORT_X
                        && x < VecViewportRenderer.INFO_BUY_VIEWPORT_X + VecViewportRenderer.INFO_BUY_VIEWPORT_W
                        && y >= VecViewportRenderer.INFO_BUY_VIEWPORT_Y
                        && y < VecViewportRenderer.INFO_BUY_VIEWPORT_Y + VecViewportRenderer.INFO_BUY_VIEWPORT_H;
                int px = canvas.pixelAt(x, y);
                if (!inside) {
                    assertThat(px).isEqualTo(0x99);
                } else if (px == 0x40) {
                    bgPixels++;
                } else {
                    assertThat(px).isIn(0x42, 0x44, 0x46);
                    inkPixels++;
                }
            }
        }
        assertThat(bgPixels).isPositive();
        assertThat(inkPixels).isPositive();

        repo.evictAll();
        assertThat(repo.prepareVecModel(cd, VectorAsset.of(3))).isNotSameAs(v3);
    }

    @Test
    @DisplayName(
            "Complete manifest admits Floppy and Official English CD read-only and decodes war preparation PIC, AT, SMP, and SPD assets")
    void admitsDualEditionAndDecodesWarPrepAssets() {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        Path cdDir = OriginalMediaAssumptions.assumeEnglishCdDir();

        AdmittedMediaSet floppy = admitComplete(floppyDir, MediaRecipe.ENGLISH_FLOPPY_EDITION);
        AdmittedMediaSet cd = admitComplete(cdDir, MediaRecipe.ENGLISH_CD_EDITION);

        var repo = new MediaRoleRepository();
        for (AdmittedMediaSet edition : List.of(floppy, cd)) {
            IndexedPicture colinfo = repo.readIndexedPicture(edition, UiScreenPictureAsset.COLINFO);
            assertThat(colinfo.width()).isEqualTo(320);
            assertThat(colinfo.height()).isEqualTo(151);

            IndexedPicture spwar = repo.readIndexedPicture(edition, CombatPictureAsset.SPWAR);
            assertThat(spwar.width()).isEqualTo(320);
            assertThat(spwar.height()).isEqualTo(151);

            for (PictureAsset picAsset : List.of(
                    DiplomacyScenePictureAsset.SZEK4,
                    DiplomacyScenePictureAsset.PIC2,
                    AlienPictureAsset.portrait(4),
                    CombatPictureAsset.SPHATTER,
                    CombatPictureAsset.SPANTS,
                    CombatPictureAsset.spaceFace(0),
                    CombatPictureAsset.spaceFace(1),
                    CombatPictureAsset.spaceFace(2),
                    CombatPictureAsset.spaceFace(3))) {
                IndexedPicture pic = repo.readIndexedPicture(edition, picAsset);
                assertThat(pic.width()).isPositive();
                assertThat(pic.height()).isPositive();
                assertThat(pic.visibleIndices()).hasSize(pic.width() * pic.height());
            }

            IndexedPicture pic2 = repo.readIndexedPicture(edition, DiplomacyScenePictureAsset.PIC2);
            assertThat(pic2.width()).isEqualTo(320);
            assertThat(pic2.height()).isEqualTo(200);
            List<IndexedPicture> main14Frames = repo.readAnimFrames(edition, CommandRoomAnimAsset.of(14));
            assertThat(main14Frames).hasSize(71);
            assertThat(main14Frames).allSatisfy(frame -> {
                assertThat(frame.width()).isEqualTo(320);
                assertThat(frame.height()).isEqualTo(200);
            });

            assertThat(repo.readTextLines(edition, DialogueTextAsset.alienTalkQuestions(5)))
                    .hasSizeGreaterThanOrEqualTo(6);
            assertThat(repo.readTextLines(edition, DialogueTextAsset.alienTalkReplies(5)))
                    .hasSizeGreaterThanOrEqualTo(6);

            for (SfxAsset sfxAsset : List.of(UiSfxAsset.ATTACK, UiSfxAsset.HIPER, UiSfxAsset.RETREAT)) {
                assertThat(repo.prepareSfxClip(edition, sfxAsset).sampleCount()).isPositive();
            }

            StreamingMusicTrack spaceTrack = repo.openMusicTrack(edition, SoundtrackModuleAsset.SPACE, 44_100);
            assertThat(spaceTrack.mixFrames(new short[1024 * 2], 1024)).isEqualTo(1024);
        }
    }

    @Test
    @DisplayName(
            "Complete manifest admits dual-edition dialogue/expansion assets and renderHologramWireframe clips to Command Room hologram bounds")
    void admitsDualEditionAndRendersHologramWireframe() {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        Path cdDir = OriginalMediaAssumptions.assumeEnglishCdDir();

        AdmittedMediaSet floppy = admitComplete(floppyDir, MediaRecipe.ENGLISH_FLOPPY_EDITION);
        AdmittedMediaSet cd = admitComplete(cdDir, MediaRecipe.ENGLISH_CD_EDITION);

        var repo = new MediaRoleRepository();
        PreparedVecModel v9 = repo.prepareVecModel(floppy, VectorAsset.of(9));
        var canvas = new IndexedCanvas();
        canvas.clear(0x99);
        VecViewportRenderer.renderHologramWireframe(
                canvas,
                v9,
                0,
                0,
                VecViewportRenderer.HOLOGRAM_INITIAL_ANGLE_Z,
                VecViewportRenderer.HOLOGRAM_WIREFRAME_COLOUR);

        int wirePixels = 0;
        for (int y = 0; y < IndexedCanvas.HEIGHT; y++) {
            for (int x = 0; x < IndexedCanvas.WIDTH; x++) {
                boolean inside = x >= VecViewportRenderer.COMMAND_ROOM_HOLO_X
                        && x < VecViewportRenderer.COMMAND_ROOM_HOLO_X + VecViewportRenderer.COMMAND_ROOM_HOLO_W
                        && y >= VecViewportRenderer.COMMAND_ROOM_HOLO_Y
                        && y < VecViewportRenderer.COMMAND_ROOM_HOLO_Y + VecViewportRenderer.COMMAND_ROOM_HOLO_H;
                int px = canvas.pixelAt(x, y);
                if (!inside) {
                    assertThat(px).isEqualTo(0x99);
                } else if (px == VecViewportRenderer.HOLOGRAM_WIREFRAME_COLOUR) {
                    wirePixels++;
                } else {
                    assertThat(px).isEqualTo(0x99);
                }
            }
        }
        assertThat(wirePixels).isPositive();
        assertThat(repo.readAnimFrames(floppy, CommandRoomAnimAsset.of(10))).hasSize(3);
        assertThat(repo.readTextLines(cd, DialogueTextAsset.alienTalkQuestions(2)))
                .isNotEmpty();
        assertThat(repo.readTextLines(cd, DialogueTextAsset.alienTalkReplies(2)))
                .isNotEmpty();
        assertThat(repo.readIndexedPicture(cd, UiScreenPictureAsset.HOLO1).height())
                .isEqualTo(151);
        assertThat(repo.prepareSfxClip(floppy, UiSfxAsset.HOLO).resampleToStereo(44_100).length)
                .isPositive();
        assertThat(repo.readIndexedPicture(floppy, UiScreenPictureAsset.KOLONIZ).height())
                .isEqualTo(151);
        assertThat(repo.readIndexedPicture(cd, UiScreenPictureAsset.KOLONIZ).height())
                .isEqualTo(151);
        assertThat(repo.readTextLines(floppy, DialogueTextAsset.alienTalkQuestions(4)))
                .isNotEmpty();
        assertThat(repo.readTextLines(cd, DialogueTextAsset.alienTalkReplies(4)))
                .isNotEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({"Floppy", "Official English CD"})
    @DisplayName("Typed MediaRoleRepository overloads hit repository caches consistently across both editions")
    void typedOverloadsHitRepositoryCachesAcrossEditions(String edition) {
        Path mediaDir = "Floppy".equals(edition)
                ? OriginalMediaAssumptions.assumeFloppyDir()
                : OriginalMediaAssumptions.assumeEnglishCdDir();
        AdmittedMediaSet admitted = ((MediaAdmissionResult.Admitted)
                        MediaAdmission.admit(mediaDir, MediaManifestLoader.loadDefault()))
                .mediaSet();
        var repo = new MediaRoleRepository();

        IndexedPicture byHandle = repo.readIndexedPicture(admitted, UiScreenPictureAsset.OPTIONS);
        IndexedPicture byPath = repo.readIndexedPicture(admitted, UiScreenPictureAsset.OPTIONS);
        assertThat(byPath).isSameAs(byHandle);

        PreparedSurfaceMap mapByHandle = repo.readSurfaceMap(admitted, SurfaceMapAsset.of(1, 0));
        PreparedSurfaceMap mapByPath = repo.readSurfaceMap(admitted, SurfaceMapAsset.of(1, 0));
        assertThat(mapByPath).isSameAs(mapByHandle);
        assertThat(repo.mapCacheHits()).isEqualTo(1L);

        List<String> textByHandle = repo.readTextLines(admitted, TextTableAsset.MESSAGES);
        List<String> textByPath = repo.readTextLines(admitted, TextTableAsset.MESSAGES);
        assertThat(textByPath).isSameAs(textByHandle);
        assertThat(repo.textCacheHits()).isEqualTo(1L);

        PreparedSfxClip sfxByHandle = repo.prepareSfxClip(admitted, UiSfxAsset.CLICK_OK);
        PreparedSfxClip sfxByPath = repo.prepareSfxClip(admitted, UiSfxAsset.CLICK_OK);
        assertThat(sfxByPath).isSameAs(sfxByHandle);
        assertThat(repo.smpCacheHits()).isEqualTo(1L);

        PreparedVecModel vecByHandle = repo.prepareVecModel(admitted, VectorAsset.of(1));
        PreparedVecModel vecByPath = repo.prepareVecModel(admitted, VectorAsset.of(1));
        assertThat(vecByPath).isSameAs(vecByHandle);
        assertThat(repo.vecCacheHits()).isEqualTo(1L);

        assertThat(admitted.findMember(UiScreenPictureAsset.OPTIONS)).isPresent();
        assertThat(repo.openMusicTrack(admitted, CutsceneMusicAsset.INTRO_2, 44_100))
                .isNotNull();
        assertThat(repo.openMusicTrack(admitted, CutsceneMusicAsset.INTRO_2, 44_100))
                .isNotNull();
        assertThat(repo.modCacheHits()).isEqualTo(1L);

        assertThat(repo.openAdlibMusicTrack(admitted, AdlibTrackAsset.MAIN1, 44_100))
                .isNotNull();
        assertThat(repo.openAdlibMusicTrack(admitted, AdlibTrackAsset.MAIN1, 44_100))
                .isNotNull();
        assertThat(repo.adlibCacheHits()).isEqualTo(1L);

        List<String> rawByHandle = repo.readRawSlots(admitted, RawTextTableAsset.SPECIES_NAMES, 35);
        List<String> rawByPath = repo.readRawSlots(admitted, RawTextTableAsset.SPECIES_NAMES, 35);
        assertThat(rawByPath).isSameAs(rawByHandle).hasSize(144);

        byte[] palByHandle = repo.readCutscenePalette(admitted, CutsceneStillAsset.CREDITS_PAL3);
        byte[] palByPath = repo.readCutscenePalette(admitted, CutsceneStillAsset.CREDITS_PAL3);
        assertThat(palByPath).isEqualTo(palByHandle).hasSize(IndexedPicture.PALETTE_BYTES);

        List<IndexedPicture> animByHandle = repo.readAnimFrames(admitted, CutsceneAnimAsset.VICTORY_ENDING);
        List<IndexedPicture> animByPath = repo.readAnimFrames(admitted, CutsceneAnimAsset.VICTORY_ENDING);
        assertThat(animByPath).isSameAs(animByHandle).hasSize(19);
        assertThat(repo.decodeAnimFramesUncached(admitted, CutsceneAnimAsset.intro(7), true))
                .isNotEmpty();
        assertThat(repo.decodeAnimFramesRangeUncached(admitted, CutsceneAnimAsset.credits(3), 30, 32, false))
                .hasSize(2);
        assertThat(repo.prepareInfoBuyModel(admitted, VectorAsset.of(1))).isNotNull();
    }

    @Test
    @DisplayName(
            "Live Floppy media yields exact SPWAR radar (132 spans, 13409 px) and MUSZI windscreen (291 spans, 19423 px) masks")
    void extractsLiveFloppyMasksAndCachesInRepository() {
        verifyLiveEditionMasks(OriginalMediaAssumptions.assumeFloppyDir());
    }

    @Test
    @DisplayName(
            "Live English CD media yields exact SPWAR radar (132 spans, 13409 px) and MUSZI windscreen (291 spans, 19423 px) masks")
    void extractsLiveEnglishCdMasksAndCachesInRepository() {
        verifyLiveEditionMasks(OriginalMediaAssumptions.assumeEnglishCdDir());
    }

    private static void verifyLiveEditionMasks(Path mediaDir) {
        MediaAdmissionResult result = MediaAdmission.admit(mediaDir, MediaManifestLoader.loadDefault());
        assertThat(result).isInstanceOf(MediaAdmissionResult.Admitted.class);
        AdmittedMediaSet admitted = ((MediaAdmissionResult.Admitted) result).mediaSet();

        var repo = new MediaRoleRepository();
        PicMask radar = repo.readSpaceCombatRadarMask(admitted);
        PicMask windscreen = repo.readCockpitWindscreenMask(admitted);

        assertThat(radar.isSyntheticFallback()).isFalse();
        assertThat(radar.rowSpans()).hasSize(132);
        assertThat(radar.pixelCount()).isEqualTo(13_409);
        assertThat(repo.readSpaceCombatRadarMask(admitted)).isSameAs(radar);

        assertThat(windscreen.isSyntheticFallback()).isFalse();
        assertThat(windscreen.rowSpans()).hasSize(291);
        assertThat(windscreen.pixelCount()).isEqualTo(19_423);
        assertThat(repo.readCockpitWindscreenMask(admitted)).isSameAs(windscreen);

        repo.evictAll();
        PicMask reloadedRadar = repo.readSpaceCombatRadarMask(admitted);
        assertThat(reloadedRadar).isEqualTo(radar).isNotSameAs(radar);
    }

    private static void verifyLiveCompositorSuite(MediaRoleRepository repo, AdmittedMediaSet mediaSet) {
        IndexedPicture iconMain = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.ICON_MAIN);
        IndexedPicture textPic = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.TEXT);
        List<IndexedIcon> icons = repo.readToolbarIcons(mediaSet);
        assertThat(icons).hasSize(68);
        assertThat(repo.readAnimFrames(mediaSet, CommandRoomAnimAsset.of(17))).hasSize(23);
        List<IndexedPicture> main17FirstFrame = repo.readAnimFramesFirstFrame(mediaSet, CommandRoomAnimAsset.of(17));
        assertThat(main17FirstFrame).hasSize(23);
        IndexedPicture closedTray = main17FirstFrame.get(22);
        int maxClosedIndex = 0;
        for (int y = 0; y < closedTray.height(); y++) {
            for (int x = 0; x < closedTray.width(); x++) {
                maxClosedIndex = Math.max(maxClosedIndex, closedTray.indexAt(x, y));
            }
        }
        assertThat(maxClosedIndex).isLessThanOrEqualTo(79);
        assertThat(repo.readCommanderBios(mediaSet)).hasSize(12);
        assertThat(repo.readRawSlots(mediaSet, RawTextTableAsset.SPECIES_NAMES, 35))
                .hasSize(144);
        assertThat(repo.readRawSlots(mediaSet, RawTextTableAsset.DISCOVERY_SLOTS, 30))
                .hasSize(245);

        var dac = new VgaDac();
        dac.initialiseSharedChrome(iconMain, textPic);
        byte[] expectedChrome = dac.snapshotSixBitRange(0x00, 0x36);

        IndexedPicture mainPic = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.MAIN);
        dac.loadScenePaletteRange(mainPic, 0x40, 177);
        assertThat(dac.snapshotSixBitRange(0x00, 0x36)).isEqualTo(expectedChrome);
        assertContrast(dac, 0x34, 0x35);
        assertContrast(dac, 0xF9, 0xFA);
        assertContrast(dac, 0xFC, 0xFD);

        IndexedPicture diskPic = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.DISK);
        dac.loadScenePaletteRange(diskPic, 0x40, 176);
        assertThat(dac.snapshotSixBitRange(0x00, 0x36)).isEqualTo(expectedChrome);
        assertContrast(dac, 0xB0, 0xB1);
        assertThat(dac.sixBitChannel(0xB3, 1)).isEqualTo(19);
        assertThat(dac.sixBitChannel(0xB4, 1)).isEqualTo(30);
        assertPeakChannelContrast(dac, 0xB3, 0xB4);

        var canvas = new IndexedCanvas();
        canvas.clear(0);
        canvas.blitOpaque(iconMain, 0, 0, 48, 32, 0, 0, 2);
        canvas.blitToolbarIcon(icons.get(1), 0);
        assertThat(canvas.pixelAt(43, 0)).isEqualTo((iconMain.indexAt(43, 0) + 2) & 0xFF);

        assertCursorBlitsAllNonZeroInk(iconMain, 1, 90, 100);
        assertCursorBlitsAllNonZeroInk(iconMain, 2, 318, 100);
        assertCursorBlitsAllNonZeroInk(iconMain, 3, 200, 50);
        assertCursorBlitsAllNonZeroInk(iconMain, 4, 200, 198);
    }

    private static void assertCursorBlitsAllNonZeroInk(IndexedPicture iconMain, int cursorId, int mouseX, int mouseY) {
        int srcBaseX = 144 + (cursorId * 16);
        int srcBaseY = 1;
        int sourceInkPixels = 0;
        for (int dy = 0; dy < 11; dy++) {
            for (int dx = 0; dx < 11; dx++) {
                if (iconMain.indexAt(srcBaseX + dx, srcBaseY + dy) != 0) {
                    sourceInkPixels++;
                }
            }
        }
        assertThat(sourceInkPixels).as("Cursor %d source ink pixels", cursorId).isGreaterThan(0);

        var cursorCanvas = new IndexedCanvas();
        cursorCanvas.clear(0);
        cursorCanvas.blitCursor(iconMain, cursorId, mouseX, mouseY);
        int blittedInkPixels = 0;
        for (int y = 0; y < IndexedCanvas.HEIGHT; y++) {
            for (int x = 0; x < IndexedCanvas.WIDTH; x++) {
                if (cursorCanvas.pixelAt(x, y) != 0) {
                    blittedInkPixels++;
                }
            }
        }
        assertThat(blittedInkPixels)
                .as("Cursor %d blitted ink pixels at (%d,%d)", cursorId, mouseX, mouseY)
                .isEqualTo(sourceInkPixels);
    }

    private static AdmittedMediaSet admitComplete(Path mediaDir, String expectedEdition) {
        MediaAdmissionResult result = MediaAdmission.admit(mediaDir, MediaManifestLoader.loadDefault());
        assertThat(result).isInstanceOf(MediaAdmissionResult.Admitted.class);
        AdmittedMediaSet set = ((MediaAdmissionResult.Admitted) result).mediaSet();
        assertThat(set.editionLabel()).isEqualTo(expectedEdition);
        assertThat(set.membersByCanonicalPath()).hasSize(867);
        return set;
    }

    private static boolean hasNonZeroInk(CharsetGlyphSheet sheet, char ch) {
        CharsetGlyphSheet.GlyphRegion region = sheet.glyphRegionFor(ch);
        for (int y = 0; y < region.height(); y++) {
            for (int x = 0; x < region.width(); x++) {
                if (sheet.rawPixelAt(region.srcX() + x, region.srcY() + y) != 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void assertContrast(VgaDac dac, int bgSlot, int fgSlot) {
        int diff = Math.abs(dac.luma(fgSlot) - dac.luma(bgSlot));
        assertThat(diff)
                .as("Luminance contrast between 0x%02X and 0x%02X", bgSlot, fgSlot)
                .isGreaterThanOrEqualTo(40);
    }

    private static void assertPeakChannelContrast(VgaDac dac, int bgSlot, int fgSlot) {
        int dr = Math.abs(dac.rgb8Channel(fgSlot, 0) - dac.rgb8Channel(bgSlot, 0));
        int dg = Math.abs(dac.rgb8Channel(fgSlot, 1) - dac.rgb8Channel(bgSlot, 1));
        int db = Math.abs(dac.rgb8Channel(fgSlot, 2) - dac.rgb8Channel(bgSlot, 2));
        assertThat(Math.max(dr, Math.max(dg, db)))
                .as("Peak RGB channel contrast between 0x%02X and 0x%02X", bgSlot, fgSlot)
                .isGreaterThanOrEqualTo(40);
    }
}
