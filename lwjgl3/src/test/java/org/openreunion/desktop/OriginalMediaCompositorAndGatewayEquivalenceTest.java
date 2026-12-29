package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.badlogic.gdx.Input;
import com.badlogic.gdx.audio.AudioDevice;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.platform.DirectoryChoice;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.i18n.TextCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedIcon;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.model.DiscoveryRoute;
import org.openreunion.model.HeroId;
import org.openreunion.model.LocalActor;
import org.openreunion.model.OreKind;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.StaffRole;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.AudioPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonyEconomyView;
import org.openreunion.session.projection.KnownBodyView;
import org.openreunion.session.projection.ManufacturingView;
import org.openreunion.session.projection.MessageLogEntryView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.PersonnelView;
import org.openreunion.session.projection.ResearchView;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.time.OpportunityGate;
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.screen.survey.SurveyScreenHotspots;

class OriginalMediaCompositorAndGatewayEquivalenceTest {
    private static final String CANONICAL_GLYPHS =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz?!()'\"+-:;.,1234567890%& /";

    private record ReferencePic(int width, int height, byte[] pixels, byte[] rawPalette) {
        int pixelAt(int x, int y) {
            return pixels[(y * width) + x] & 0xFF;
        }
    }

    static List<Arguments> localMediaEditions() {
        return DesktopMediaSupport.localMediaEditions();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName(
            "320x200 compositor, 6-bit DAC partition, cursors, CHARSET1 editions, scene layers, splashes, and absent staff")
    void compositorAndDacInvariantsHoldAcrossBothEditions(
            String editionName, Path mediaDir, boolean expectCdCharset, int expectedCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff())
                .withMediaDirectory(mediaDir);
        var session = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            byte[] iconAllBytes = MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("ICON/ICON.ALL").orElseThrow());
            List<byte[]> refIcons = decodeReferenceIcons(iconAllBytes);
            assertThat(refIcons).hasSize(68);
            List<IndexedIcon> prodIcons = app.mediaRoles().readToolbarIcons(admitted);
            assertThat(prodIcons).hasSize(68);
            for (int ord = 0; ord < 68; ord++) {
                IndexedIcon prodIcon = prodIcons.get(ord);
                byte[] refIcon = refIcons.get(ord);
                for (int y = 0; y < 24; y++) {
                    for (int x = 0; x < 39; x++) {
                        int expected = ((refIcon[(y * 40) + x] & 0xFF) + 2) & 0xFF;
                        assertThat(prodIcon.indexAt(x, y))
                                .as("ICON.ALL[%d] at (%d,%d)", ord, x, y)
                                .isEqualTo(expected);
                    }
                }
            }
            ReferencePic iconMain = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("ICON/ICONMAIN.PIC").orElseThrow()));
            ReferencePic textPic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/TEXT.PIC").orElseThrow()));
            ReferencePic optionsPic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/OPTIONS.PIC").orElseThrow()));
            ReferencePic choisePic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/CHOISE.PIC").orElseThrow()));
            ReferencePic mainPic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/MAIN.PIC").orElseThrow()));
            ReferencePic mainFacePic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/MAINFACE.PIC").orElseThrow()));
            ReferencePic facesPic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/FACES.PIC").orElseThrow()));
            ReferencePic dumaPic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/DUMA.PIC").orElseThrow()));
            ReferencePic designerPic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/DESIGNER.PIC").orElseThrow()));
            ReferencePic minerPic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/MINER.PIC").orElseThrow()));
            ReferencePic bolygoPic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/BOLYGO.PIC").orElseThrow()));
            ReferencePic kocsmaPic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/KOCSMA.PIC").orElseThrow()));
            ReferencePic kocsmaAnPic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/KOCSMAAN.PIC").orElseThrow()));
            ReferencePic beszed2Pic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/BESZED2.PIC").orElseThrow()));
            ReferencePic beszedPic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/BESZED.PIC").orElseThrow()));
            ReferencePic kocsmb4Pic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("ALIEN/KOCSMB4.PIC").orElseThrow()));
            int homeSurfaceCode = DesktopWorldTextCatalogue.describeBodySurface(catalogue, "amnesty.p5")
                    .surfaceCode();
            ReferencePic nagyHomePic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted,
                    admitted.findMember("PLANETS/NAGY" + homeSurfaceCode + ".PIC")
                            .orElseThrow()));
            ReferencePic diskPic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/DISK.PIC").orElseThrow()));
            byte[] charsetBytes = MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/CHARSET1.PIC").orElseThrow());
            assertThat(charsetBytes.length).isEqualTo(expectedCharsetBytes);
            ReferencePic charsetRef = decodeReferencePic(charsetBytes);

            IndexedCanvas canvas = app.presenter().canvas();
            VgaDac dac = app.presenter().dac();

            // Pre-game full-screen screens load ICONMAIN cursor colours into 0x02..0x20 without disturbing backdrop
            // slots
            movePointer(app, 160, 100);
            app.renderCpuFrameForTesting();
            verifyCursorDacAndBackdropMargins(canvas, dac, iconMain, optionsPic, 0);

            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenEntryDisk()));
            app.renderCpuFrameForTesting();
            byte[] entryDiskChromeDac = dac.snapshotSixBitRange(0x00, 0x36);
            assertRectMatchesReference(canvas, diskPic, 181, 112, 30, 10, 0, 49, 0x40);
            int cols = expectCdCharset ? 40 : 20;
            int pitchX = expectCdCharset ? 8 : 16;
            String emptySlotText = TextCatalogueLoader.loadEnglish().get(TextKey.DISK_EMPTY_SLOT);
            verifyCanvasTextBoxAgainstReference(canvas, charsetRef, cols, pitchX, 16, 64, 19, emptySlotText, 0xB3);
            verifyCanvasTextBoxAgainstReference(canvas, charsetRef, cols, pitchX, 16, 73, 19, emptySlotText, 0xB0);
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToEntryMenu()));

            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenNewGameSetup()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.AdvanceFromNewGameSetup()));
            movePointer(app, 160, 100);
            app.renderCpuFrameForTesting();
            verifyCursorDacAndBackdropMargins(canvas, dac, iconMain, choisePic, 1);

            // Dual-edition CHARSET1.PIC explicit geometry, lowercase/symbol/CP437 glyph vector verification
            assertThat(charsetRef.width()).isEqualTo(320);
            assertThat(charsetRef.height()).isEqualTo(32);
            for (int ord = 0; ord < CANONICAL_GLYPHS.length(); ord++) {
                char ch = CANONICAL_GLYPHS.charAt(ord);
                if (ch == ' ') {
                    continue;
                }
                int gx = (ord % cols) * pitchX;
                int gy = (ord / cols) * 8;
                int inkCount = 0;
                int shadowCount = 0;
                for (int r = 0; r < 8; r++) {
                    for (int c = 0; c < 6; c++) {
                        int px = charsetRef.pixelAt(gx + c, gy + r);
                        assertThat(px).isBetween(0, 2);
                        if (px == 1) {
                            inkCount++;
                        } else if (px == 2) {
                            shadowCount++;
                        }
                    }
                }
                int expectedMinInk = Character.isUpperCase(ch) || Character.isDigit(ch) ? 5 : 1;
                assertThat(inkCount).as("glyph '%s' ink pixels", ch).isGreaterThanOrEqualTo(expectedMinInk);
                if (Character.isUpperCase(ch) || Character.isDigit(ch)) {
                    assertThat(shadowCount).as("glyph '%s' shadow pixels", ch).isGreaterThanOrEqualTo(1);
                }
            }
            int spaceOrd = CANONICAL_GLYPHS.indexOf(' ');
            int spaceX = (spaceOrd % cols) * pitchX;
            int spaceY = (spaceOrd / cols) * 8;
            for (int r = 0; r < 8; r++) {
                for (int c = 0; c < 6; c++) {
                    assertThat(charsetRef.pixelAt(spaceX + c, spaceY + r)).isZero();
                }
            }
            CharsetGlyphSheet sheet = app.mediaRoles().readCharsetSheet(admitted);
            assertThat(sheet.glyphRegionFor('(').srcX()).isEqualTo((54 % cols) * pitchX);
            assertThat(sheet.glyphRegionFor('(').srcY()).isEqualTo((54 / cols) * 8);
            assertThat(sheet.glyphRegionFor(')').srcX()).isEqualTo((55 % cols) * pitchX);
            assertThat(sheet.glyphRegionFor(')').srcY()).isEqualTo((55 / cols) * 8);
            if (expectCdCharset) {
                assertThat(sheet.glyphRegionFor((char) 0x8E).srcX()).isEqualTo((80 % cols) * pitchX);
                assertThat(sheet.glyphRegionFor((char) 0x8E).srcY()).isEqualTo((80 / cols) * 8);
                assertThat(sheet.glyphRegionFor((char) 0x8D).srcX()).isEqualTo((99 % cols) * pitchX);
                assertThat(sheet.glyphRegionFor((char) 0x8D).srcY()).isEqualTo((99 / cols) * 8);
            } else {
                assertThat(sheet.glyphRegionFor((char) 0x8E).srcX()).isEqualTo((78 % cols) * pitchX);
                assertThat(sheet.glyphRegionFor((char) 0x8E).srcY()).isEqualTo((78 / cols) * 8);
            }

            // Enter Command Room cleanly and pin animTick = 0 + move cursor away from advisor seat & header boxes
            enterCommandRoom(session);
            movePointer(app, 0, 199);
            assertThat(app.uiState().animTick()).isZero();
            app.renderCpuFrameForTesting();

            // 6-bit VGA DAC normalisation & canonical chrome DAC[0x00..0x36]
            assertThat(dac.sixBitChannel(0x01, 0)).isEqualTo(30);
            assertThat(dac.rgb8Channel(0x01, 0)).isEqualTo((30 << 2) | (30 >>> 4));
            for (int i = 0; i < 34; i++) {
                for (int ch = 0; ch < 3; ch++) {
                    int expected6 = (iconMain.rawPalette()[(i * 3) + ch] & 0xFF) >>> 2;
                    assertThat(dac.sixBitChannel(0x02 + i, ch)).isEqualTo(expected6);
                }
            }
            for (int i = 0; i < 16; i++) {
                for (int ch = 0; ch < 3; ch++) {
                    int expected6 = (textPic.rawPalette()[(i * 3) + ch] & 0xFF) >>> 2;
                    assertThat(dac.sixBitChannel(0x24 + i, ch)).isEqualTo(expected6);
                }
            }
            byte[] canonicalChromeDac = dac.snapshotSixBitRange(0x00, 0x36);
            assertThat(entryDiskChromeDac).isEqualTo(canonicalChromeDac);

            // Verify 39x24 cropped ICON.ALL & untouched bevel column slot_x + 43 on Command Room Page 1 & Page 2
            int[] page1Icons = {23, 2, 13, 34, 37, 4};
            verifyToolbarSlotsAgainstReference(canvas, iconMain, refIcons, page1Icons);
            clickScene(app, 300, 16);
            app.renderCpuFrameForTesting();
            int[] page2Icons = {14, 39, 4, 1, -1, -1};
            verifyToolbarSlotsAgainstReference(canvas, iconMain, refIcons, page2Icons);
            clickScene(app, 300, 16);

            // Rendered Date/Clock (224..301, 37..44) and Credits (144..203, 37..44) exact character verification
            app.renderCpuFrameForTesting();
            var active = (CampaignView.Active) session.projection().campaign();
            String expectedCredits = Long.toString(active.resources().credits());
            verifyCanvasTextBoxAgainstReference(canvas, charsetRef, cols, pitchX, 144, 37, 10, expectedCredits, 0x34);
            var d = active.date();
            String expectedDate = d.year() + "-" + d.month() + "-" + d.day() + "-" + d.hour();
            verifyCanvasTextBoxAgainstReference(canvas, charsetRef, cols, pitchX, 224, 37, 13, expectedDate, 0x34);

            // Descriptor 1 MAIN.PIC absent vs seated vs away-at-university Builder verification
            assertRectMatchesReference(canvas, mainPic, 200, 100, 46, 65, 0, 49, 0x40);
            hireCandidate(session, "arwen-nielson");
            app.renderCpuFrameForTesting();
            assertRectDiffersFromReference(canvas, mainPic, 200, 100, 46, 65, 0, 49, 0x40, 100);
            verifyKeyedSpritePixelsMatchReference(canvas, mainPic, mainFacePic, 175, 100, 46, 65, 200, 100);

            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.RequestCourseQuote(StaffRole.BUILDER, 0)));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ConfirmCourseQuote()));
            app.renderCpuFrameForTesting();
            assertRectMatchesReference(canvas, mainPic, 200, 100, 46, 65, 0, 49, 0x40);

            // Shared chrome DAC[0x00..0x36] immutability & font-ramp contrast across every screen & sub-overlay
            assertContrastMeetsThreshold(dac, 0x35, 0x34, 40);
            assertContrastMeetsThreshold(dac, 0xFA, 0xF9, 40);
            assertContrastMeetsThreshold(dac, 0xFD, 0xFC, 40);
            assertContrastMeetsThreshold(dac, 0xF2, 0xF1, 40);
            assertContrastMeetsThreshold(dac, 0xF5, 0xF4, 40);

            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenPersonnel()));
            app.uiState().enterCommandersFromRoom();
            app.renderCpuFrameForTesting();
            assertChromeAndFontContrast(dac, canonicalChromeDac);
            assertRectMatchesReference(canvas, facesPic, 0, 160, 320, 3, 0, 49, 0x40);

            app.uiState().enterAdvisorFromRoom(2);
            app.renderCpuFrameForTesting();
            assertChromeAndFontContrast(dac, canonicalChromeDac);
            assertRectMatchesReference(canvas, dumaPic, 0, 49, 320, 5, 0, 49, 0x40);
            assertRectMatchesReference(canvas, dumaPic, 217, 78, 100, 10, 0, 49, 0x40);

            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenColonySurface()));
            app.uiState().setSurfaceShowingMine(false);
            app.uiState().setSurfaceMode(DesktopUiState.SurfaceMode.BROWSE);
            app.renderCpuFrameForTesting();
            assertChromeAndFontContrast(dac, canonicalChromeDac);
            assertRectMatchesReference(canvas, designerPic, 0, 49, 89, 1, 0, 49, 0x40);

            app.uiState().setSurfaceMode(DesktopUiState.SurfaceMode.CATALOGUE_INFO);
            app.renderCpuFrameForTesting();
            assertChromeAndFontContrast(dac, canonicalChromeDac);

            app.uiState().setSurfaceShowingMine(true);
            app.renderCpuFrameForTesting();
            assertChromeAndFontContrast(dac, canonicalChromeDac);
            assertRectMatchesReference(canvas, minerPic, 0, 49, 320, 6, 0, 49, 0x40);
            verifyCanvasTextBoxAgainstReference(canvas, charsetRef, cols, pitchX, 113, 57, 2, "--", 0xF9);

            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenColonyInfo()));
            app.uiState().setColonyInfoMode(0);
            app.renderCpuFrameForTesting();
            assertChromeAndFontContrast(dac, canonicalChromeDac);
            assertRectMatchesReference(canvas, bolygoPic, 56, 49, 35, 16, 0, 49, 0x40);
            verifyCanvasTextBoxAgainstReference(
                    canvas, charsetRef, cols, pitchX, 97, 69, 36, "30000 people like you", 0xF9);
            verifyCanvasTextBoxAgainstReference(canvas, charsetRef, cols, pitchX, 97, 85, 35, "Normal", 0xF9);

            app.uiState().setColonyInfoMode(3);
            app.renderCpuFrameForTesting();
            assertChromeAndFontContrast(dac, canonicalChromeDac);
            assertRectMatchesReference(canvas, nagyHomePic, 100, 100, 80, 40, 0, 49, 0x40);

            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenSpaceLocal()));
            assertThat(app.uiState().animTick()).isZero();
            app.renderCpuFrameForTesting();
            assertChromeAndFontContrast(dac, canonicalChromeDac);
            assertRectMatchesReference(canvas, kocsmaPic, 0, 49, 60, 20, 0, 49, 0x40);
            verifyKeyedSpritePixelsMatchReference(canvas, kocsmaPic, kocsmaAnPic, 0, 0, 23, 7, 166, 52);

            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.OpenLocalActor(LocalActor.BARTENDER)));
            app.renderCpuFrameForTesting();
            assertChromeAndFontContrast(dac, canonicalChromeDac);
            assertRectMatchesReference(canvas, beszed2Pic, 0, 49, 200, 60, 0, 49, 0x40);

            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.CloseLocalDialogue()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.OpenLocalActor(LocalActor.INFORMER)));
            app.renderCpuFrameForTesting();
            assertChromeAndFontContrast(dac, canonicalChromeDac);
            assertRectMatchesReference(canvas, beszedPic, 0, 49, 75, 60, 0, 49, 0x40);
            verifyKeyedSpritePixelsMatchReference(canvas, beszedPic, kocsmb4Pic, 1, 1, 79, 76, 77, 49);

            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenCampaignDisk()));
            app.renderCpuFrameForTesting();
            assertChromeAndFontContrast(dac, canonicalChromeDac);
            assertRectMatchesReference(canvas, diskPic, 181, 112, 30, 10, 0, 49, 0x40);
            verifyCanvasTextBoxAgainstReference(canvas, charsetRef, cols, pitchX, 16, 64, 19, emptySlotText, 0xB3);
            verifyCanvasTextBoxAgainstReference(canvas, charsetRef, cols, pitchX, 16, 73, 19, emptySlotText, 0xB0);
            assertContrastMeetsThreshold(dac, 0xB1, 0xB0, 40);
            int greenDiff = Math.abs(dac.rgb8Channel(0xB4, 1) - dac.rgb8Channel(0xB3, 1));
            assertThat(greenDiff).isGreaterThanOrEqualTo(40);

            // Hero Confirmation splashes HERO1.PIC / HERO2.PIC 320x200 full-screen verification
            for (HeroId hero : List.of(HeroId.HERO_ONE, HeroId.HERO_TWO)) {
                String path = hero == HeroId.HERO_TWO ? "GRAFIKA/HERO2.PIC" : "GRAFIKA/HERO1.PIC";
                ReferencePic expectedHero = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                        admitted, admitted.findMember(path).orElseThrow()));
                DesktopScreenCompositor.renderHeroConfirmationSplash(app.mediaRoles(), admitted, canvas, dac, hero);
                for (int y = 0; y < 200; y++) {
                    for (int x = 0; x < 320; x++) {
                        assertThat(canvas.pixelAt(x, y)).isEqualTo(expectedHero.pixelAt(x, y));
                    }
                }
                for (int slot = 0; slot < 256; slot++) {
                    for (int ch = 0; ch < 3; ch++) {
                        assertThat(dac.sixBitChannel(slot, ch))
                                .isEqualTo((expectedHero.rawPalette()[(slot * 3) + ch] & 0xFF) >>> 2);
                    }
                }
            }
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName(
            "Research-Design, Info-Buy 3D/Select/Editor, Star Map, ADD SATELLITE SZATELIT launch, Messages Log, Credits, and save/restore render exact pixels on both editions")
    void surveyScreensLaunchOverlayAndSaveRestoreRenderExactPixelsOnBothEditions(
            String editionName,
            Path mediaDir,
            boolean expectCdCharset,
            int expectedCharsetBytes,
            @TempDir Path tempDir) {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff())
                .withMediaDirectory(mediaDir);
        var session = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            ReferencePic charsetRef = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/CHARSET1.PIC").orElseThrow()));
            ReferencePic researchPic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/RESEARCH.PIC").orElseThrow()));
            ReferencePic cdsPic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/CDS.PIC").orElseThrow()));
            ReferencePic infoPic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/INFO.PIC").orElseThrow()));
            ReferencePic selectPic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/SELECT.PIC").orElseThrow()));
            ReferencePic info3Pic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("INFO/INFO3.PIC").orElseThrow()));
            ReferencePic hatter1Pic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("PLANETS/HATTER1.PIC").orElseThrow()));
            ReferencePic hatter2Pic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("PLANETS/HATTER2.PIC").orElseThrow()));
            ReferencePic hatter4Pic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("PLANETS/HATTER4.PIC").orElseThrow()));
            ReferencePic napr1Pic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("PLANETS/NAPR1.PIC").orElseThrow()));
            ReferencePic szatelitPic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/SZATELIT.PIC").orElseThrow()));
            ReferencePic sat1Pic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/SAT1.PIC").orElseThrow()));
            ReferencePic diskBrPic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/DISKBR.PIC").orElseThrow()));
            ReferencePic uzenetPic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/UZENET.PIC").orElseThrow()));
            int cols = expectCdCharset ? 40 : 20;
            int pitchX = expectCdCharset ? 8 : 16;

            enterCommandRoom(session);
            movePointer(app, 0, 199);

            // 1. Descriptor 3 Research-Design: No developer -> hire Thomas -> ascending "Completed: 14%"
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenResearch()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ToggleResearch("satellite")));
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().survey().researchSelectedSlot()).isEqualTo(3);
            var grid = app.presenter().canvas();
            assertThat(grid.snapshotRegion(90, 55, 2, 1)).containsExactly(0x41, 0x41);
            app.stepAnimationFrameForTesting();
            app.renderCpuFrameForTesting();
            var bright = grid.snapshotRegion(64, 53, 31, 14);
            for (int tick = 2; tick <= 42; tick++) {
                app.stepAnimationFrameForTesting();
                app.renderCpuFrameForTesting();
                var expected = bright.clone();
                int ink = tick >= 22 && tick <= 41 ? 0x41 : 0x50;
                expected[2 * 31 + 26] = (byte) ink;
                expected[2 * 31 + 27] = (byte) ink;
                assertThat(grid.snapshotRegion(64, 53, 31, 14))
                        .as("selected tile tick %d", tick)
                        .isEqualTo(expected);
            }
            app.uiState().survey().setResearchSelectedSlot(4);
            app.renderCpuFrameForTesting();
            assertThat(grid.snapshotRegion(122, 64, 2, 1)).containsExactly(0x50, 0x50);
            app.uiState().survey().setResearchSelectedSlot(3);
            app.renderCpuFrameForTesting();

            IndexedCanvas canvas = app.presenter().canvas();
            VgaDac dac = app.presenter().dac();
            assertRectMatchesReference(canvas, researchPic, 180, 50, 120, 10, 0, 49, 0x40);
            verifyCanvasTextBoxAgainstReference(canvas, charsetRef, cols, pitchX, 190, 112, 18, "No developer", 0xF9);
            verifyCanvasTextBoxAgainstReference(canvas, charsetRef, cols, pitchX, 8, 188, 14, "No developer", 0xF9);

            // Hire developer and step 1 game hour so Satellite remainingWork becomes 8572 -> "Completed: 14%".
            hireCandidate(session, "thomas-dempsey");
            advanceOneGameHour(session);
            app.renderCpuFrameForTesting();
            verifyCanvasTextBoxAgainstReference(canvas, charsetRef, cols, pitchX, 190, 112, 18, "Completed: 14%", 0xF9);
            verifyCanvasTextBoxAgainstReference(canvas, charsetRef, cols, pitchX, 8, 188, 14, "Thomas Dempsey", 0xF9);
            // Active OFF/ON LED left indicator at (76, 170) matches cdsPic (18, 79) 11x5 sprite.
            for (int r = 0; r < 5; r++) {
                for (int c = 0; c < 11; c++) {
                    assertThat(canvas.pixelAt(76 + c, 170 + r))
                            .isEqualTo((cdsPic.pixelAt(18 + c, 79 + r) + 0x40) & 0xFF);
                }
            }

            // evictAll() cold-cache determinism parity on Research-Design.
            byte[] warmPixels = canvas.pixelsCopy();
            app.mediaRoles().evictAll();
            app.renderCpuFrameForTesting();
            assertThat(canvas.pixelsCopy()).isEqualTo(warmPixels);

            // Advance step-by-step without auto-acknowledging ResearchCompleted so modal renders & is checked.
            boolean sawResearchNotice = false;
            for (int guard = 0; guard < 120; guard++) {
                if (((CampaignView.Active) session.projection().campaign()).pendingNotice()
                        instanceof PendingNoticeView.ResearchCompleted rc) {
                    sawResearchNotice = true;
                    app.renderCpuFrameForTesting();
                    assertThat(dac.luma(0xFA) - dac.luma(0xF9)).isGreaterThanOrEqualTo(40);
                    List<String> lines =
                            DesktopModalRenderer.formatNoticeModalLines(app.mediaRoles(), admitted, catalogue, rc);
                    assertThat(String.join(" ", lines))
                            .contains("The Satellite is ready for production.")
                            .doesNotContain("You have invented")
                            .doesNotContain("hello");
                    // Verify rendered modal box border index 4 and 0xF9 gold text inside centred modal.
                    assertThat(regionContainsPixelIndex(canvas, 0, 49, 320, 151, 2))
                            .isTrue();
                    assertThat(regionContainsPixelIndex(canvas, 0, 49, 320, 151, 4))
                            .isTrue();
                    acknowledgeAllNotices(session);
                    break;
                }
                advanceOneHourKeepingResearchNotice(session);
            }
            assertThat(sawResearchNotice).isTrue();
            assertThat(((CampaignView.Active) session.projection().campaign())
                            .economy()
                            .research()
                            .projects())
                    .anyMatch(p -> "satellite".equals(p.inventionId()) && p.knowledge() == ResearchKnowledge.DONE);
            // Mine ores before opening Info-Buy so ores >= Satellite requirements.
            while (((CampaignView.Active) session.projection().campaign())
                                    .resources()
                                    .detoxin()
                            < 37
                    || ((CampaignView.Active) session.projection().campaign())
                                    .resources()
                                    .energon()
                            < 31
                    || ((CampaignView.Active) session.projection().campaign())
                                    .resources()
                                    .kremir()
                            < 12
                    || ((CampaignView.Active) session.projection().campaign())
                                    .resources()
                                    .lepitium()
                            < 5) {
                advanceOneGameHour(session);
            }

            // 2. Descriptors 5, 14, 15 Info-Buy 3D VEC, INFO3.PIC Picture Toggle, SELECT List, and Buy Qty Editor.
            // Select Apollo (0 ores) first to confirm ore/credit checks still read New Earth home resources.
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.SelectBody("amnesty.p5.m1")));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenInfoBuy()));
            app.renderCpuFrameForTesting();
            // VecViewportRenderer draws non-background pixels inside left viewport (6, 55, 114, 115).
            assertRectDiffersFromReference(canvas, infoPic, 6, 55, 114, 115, 0, 49, 0x40, 20);
            verifyCanvasTextBoxAgainstReference(canvas, charsetRef, cols, pitchX, 136, 59, 9, "Satellite", 0xF4);

            // From Info-Buy the completed item supplies the selection even when no project is running.
            app.uiState().survey().setResearchSelectedSlot(4);
            app.dispatchFromUi(new GameCommand.OpenResearch());
            app.renderCpuFrameForTesting();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.RESEARCH);
            assertThat(app.uiState().survey().researchSelectedSlot()).isEqualTo(3);
            assertThat(grid.snapshotRegion(90, 64, 2, 1)).containsExactly(0x50, 0x50);
            app.dispatchFromUi(new GameCommand.OpenInfoBuy());
            app.renderCpuFrameForTesting();

            // Click Hotspot 1 ("See picture") -> INFO/INFO3.PIC copied from (6,6) 180x115 to (134,55).
            clickScene(app, 200, 100);
            movePointer(app, 0, 199);
            app.renderCpuFrameForTesting();
            for (int r = 0; r < 115; r++) {
                for (int c = 0; c < 180; c++) {
                    assertThat(canvas.pixelAt(134 + c, 55 + r))
                            .isEqualTo((info3Pic.pixelAt(6 + c, 6 + r) + 0x60) & 0xFF);
                }
            }

            // Click Hotspot 2 ("Select") -> Descriptor 14 blits SELECT.PIC (126x126) at (0, 49).
            clickScene(app, 50, 100);
            movePointer(app, 0, 199);
            app.renderCpuFrameForTesting();
            for (int r = 0; r < 4; r++) {
                for (int c = 0; c < 126; c++) {
                    assertThat(canvas.pixelAt(c, 49 + r)).isEqualTo((selectPic.pixelAt(c, r) + 0x40) & 0xFF);
                }
            }
            verifyCanvasTextBoxAgainstReference(canvas, charsetRef, cols, pitchX, 16, 55, 9, "Satellite", 0xFC);

            // Enter Descriptor 15 Buy Editor via Toolbar Slot 3 (BUY ITEM), stage +1 -> live Credits + yellow 0xF1
            // ores.
            long creditsBeforeEdit = ((CampaignView.Active) session.projection().campaign())
                    .resources()
                    .credits();
            clickScene(app, 100, 16);
            assertThat(((CampaignView.Active) session.projection().campaign())
                            .economy()
                            .manufacturing()
                            .editor())
                    .isInstanceOf(ManufacturingView.ActiveManufacturingEditorView.Open.class);
            clickScene(app, 55, 16); // Slot 2: ADD ONE
            var openEdit = (ManufacturingView.ActiveManufacturingEditorView.Open)
                    ((CampaignView.Active) session.projection().campaign())
                            .economy()
                            .manufacturing()
                            .editor();
            assertThat(openEdit.stagedQuantity()).isEqualTo(1);
            assertThat(openEdit.netCreditDelta()).isEqualTo(-780L);
            app.renderCpuFrameForTesting();
            verifyCanvasTextBoxAgainstReference(canvas, charsetRef, cols, pitchX, 14, 180, 13, "Bought items:", 0xF9);
            verifyCanvasTextBoxAgainstReference(canvas, charsetRef, cols, pitchX, 264, 180, 6, "5", 0xFC);
            verifyCanvasTextBoxAgainstReference(
                    canvas, charsetRef, cols, pitchX, 144, 37, 10, Long.toString(creditsBeforeEdit - 780L), 0x34);
            // New Earth (not Apollo's 0 ores) backs the order; if 1 piece sits at the ore ceiling (e.g., 37..73
            // Detoxin), Shop_DrawOreTextsMarked flashes 0xF4 for 8 frames before settling to 0xF1.
            if (openEdit.shortOresOnLastAdjust().contains(OreKind.DETOXIN)) {
                assertThat(regionContainsPixelIndex(canvas, 142, 142, 78, 8, 0xF4))
                        .isTrue();
                for (int t = 0; t < SurveyUiState.INFO_BUY_ORE_FLASH_TICKS; t++) {
                    app.stepAnimationFrameForTesting();
                }
                app.renderCpuFrameForTesting();
            }
            assertThat(regionContainsPixelIndex(canvas, 142, 142, 78, 8, 0xF1)).isTrue();
            assertThat(regionContainsPixelIndex(canvas, 142, 142, 78, 8, 0xF4)).isFalse();
            clickScene(app, 200, 16); // Slot 5: OK,BUY
            app.renderCpuFrameForTesting();
            verifyCanvasTextBoxAgainstReference(canvas, charsetRef, cols, pitchX, 264, 180, 6, "5", 0xFC);
            for (int h = 0; h < 4; h++) {
                advanceOneGameHour(session);
            }
            app.renderCpuFrameForTesting();
            verifyCanvasTextBoxAgainstReference(canvas, charsetRef, cols, pitchX, 264, 180, 6, "1", 0xFC);
            var activeAfter4h = (CampaignView.Active) session.projection().campaign();
            var satEntry10 = activeAfter4h.economy().manufacturing().entries().stream()
                    .filter(e -> "satellite".equals(e.recipeId()))
                    .findFirst()
                    .orElseThrow();
            assertThat(ResearchAndManufacturingRenderer.estimateTimeRemaining(satEntry10, 10, 2))
                    .isEqualTo(6);
            var multiPiece30 = new ManufacturingView.ManufacturingEntryView(
                    "satellite", "satellite", "satellite", 2, 30, 0, 780, 50, false);
            assertThat(ResearchAndManufacturingRenderer.estimateTimeRemaining(multiPiece30, 10, 2))
                    .isEqualTo(8);
            assertThat(ResearchAndManufacturingRenderer.estimateTimeRemaining(multiPiece30, 10, 1))
                    .isEqualTo(3);
            while (((CampaignView.Active) session.projection().campaign())
                            .economy()
                            .homeItemStock()
                            .getOrDefault("satellite", 0)
                    <= 0) {
                advanceOneGameHour(session);
            }

            // 3. Descriptor 7 Star Map system & zoomed view (including NAPR1 star (0,1) & HATTER4 (270,5) header).
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenStarMap()));
            app.renderCpuFrameForTesting();
            assertRectMatchesReference(canvas, hatter1Pic, 0, 49, 80, 20, 0, 49, 0x40);
            verifyStarSpriteMatchesReference(
                    canvas,
                    hatter1Pic,
                    napr1Pic,
                    StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                            catalogue,
                            (CampaignView.Active) session.projection().campaign(),
                            app.uiState().survey()));
            app.uiState().survey().setStarMapZoomedBodyId("amnesty.p5");
            app.renderCpuFrameForTesting();
            assertRectMatchesReference(canvas, hatter2Pic, 0, 49, 80, 20, 0, 49, 0x40);
            // Zoomed New Earth with initial base keeps clean HATTER2 right panel and shows HATTER4 (9,34) owner
            // insignia with no false base/fleet marker at (144,137).
            assertRectMatchesReference(canvas, hatter2Pic, 270, 54, 33, 9, 0, 49, 0x40);
            for (int r = 0; r < 7; r++) {
                for (int c = 0; c < 7; c++) {
                    int flagRaw = hatter4Pic.pixelAt(9 + c, 34 + r);
                    int expected;
                    if (flagRaw != 0) {
                        expected = (flagRaw + 0x40) & 0xFF;
                    } else {
                        int planetRaw = napr1Pic.pixelAt(192 + c, 1 + r);
                        expected = planetRaw != 0
                                ? ((planetRaw + 0x80) & 0xFF)
                                : ((hatter2Pic.pixelAt(144 + c, 108 - 49 + r) + 0x40) & 0xFF);
                    }
                    assertThat(canvas.pixelAt(144 + c, 108 + r)).isEqualTo(expected);
                }
            }

            // 4. Descriptor 8 Planet Info direct ADD SATELLITE (20) -> SZATELIT/SAT1 path -> "Satellite" asset
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.SelectBody("amnesty.p5.m1")));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenColonyInfo()));
            movePointer(app, 0, 199);
            app.renderCpuFrameForTesting();
            movePointer(app, 160, 16);
            assertThat(app.uiState().hoverCaption()).isEqualTo("ADD SATELLITE");

            clickScene(app, 160, 16);
            movePointer(app, 0, 199);
            assertThat(app.uiState().survey().isSatelliteAnimActive()).isTrue();
            assertThat(SurveyUiState.SATELLITE_TICKS_PER_STEP).isEqualTo(2);
            assertThat(SurveyUiState.SATELLITE_END_HOLD_TICKS).isEqualTo(60);
            app.renderCpuFrameForTesting();
            assertRectMatchesReference(canvas, szatelitPic, 0, 49, 100, 15, 0, 49, 0x40);
            for (int step = 0; step < SurveyUiState.SATELLITE_ANIM_STEPS; step++) {
                StarMapMessagesAndCreditsRenderer.SatelliteLaunchPose pose =
                        StarMapMessagesAndCreditsRenderer.computeSatelliteLaunchPose(step);
                assertThat(pose.x()).isBetween(122, 228);
                assertThat(pose.y()).isBetween(135, 165);
                assertThat(pose.frameIndex()).isBetween(0, 11);
            }
            int satOffsetY = sat1Pic.height() > 26 ? 1 : 0;
            StarMapMessagesAndCreditsRenderer.SatelliteLaunchPose pose0 =
                    StarMapMessagesAndCreditsRenderer.computeSatelliteLaunchPose(0);
            verifySatOverlayMatchesReference(
                    canvas,
                    szatelitPic,
                    sat1Pic,
                    ((pose0.frameIndex() % 10) * 32) + 1,
                    ((pose0.frameIndex() / 10) * 13) + satOffsetY,
                    pose0.x(),
                    pose0.y());
            int step65Ticks = 65 * SurveyUiState.SATELLITE_TICKS_PER_STEP;
            for (int tick = 0; tick < step65Ticks; tick++) {
                app.stepAnimationFrameForTesting();
            }
            // At step 65, analytic recession pose sits at (228, 165) while planet foreground >= 0x60 stays unoccluded.
            StarMapMessagesAndCreditsRenderer.SatelliteLaunchPose pose65 =
                    StarMapMessagesAndCreditsRenderer.computeSatelliteLaunchPose(65);
            app.renderCpuFrameForTesting();
            verifySatOverlayMatchesReference(
                    canvas,
                    szatelitPic,
                    sat1Pic,
                    ((pose65.frameIndex() % 10) * 32) + 1,
                    ((pose65.frameIndex() / 10) * 13) + satOffsetY,
                    pose65.x(),
                    pose65.y());
            int flightTicks = SurveyUiState.SATELLITE_ANIM_STEPS * SurveyUiState.SATELLITE_TICKS_PER_STEP;
            for (int tick = step65Ticks; tick < flightTicks; tick++) {
                app.stepAnimationFrameForTesting();
            }
            // During the 60-tick end hold, clean SZATELIT.PIC remains visible without repeating the rocket sprite.
            assertThat(app.uiState().survey().isSatelliteAnimActive()).isTrue();
            app.renderCpuFrameForTesting();
            assertRectMatchesReference(canvas, szatelitPic, 228, 165, 23, 12, 0, 49, 0x40);
            for (int tick = 0; tick < SurveyUiState.SATELLITE_END_HOLD_TICKS; tick++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().survey().isSatelliteAnimActive()).isFalse();
            assertThat(((CampaignView.Active) session.projection().campaign())
                            .economy()
                            .recon()
                            .bodySatellites()
                            .get("amnesty.p5.m1"))
                    .isEqualTo(SatelliteState.REGULAR);
            app.renderCpuFrameForTesting();
            verifyCanvasTextBoxAgainstReference(canvas, charsetRef, cols, pitchX, 194, 149, 9, "Satellite", 0xF9);

            // 5. Descriptor 11 Messages Log (unread FC -> viewed -> F9) and Descriptor 10 Game Credits
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenMessagesLog()));
            app.renderCpuFrameForTesting();
            // Avoid (0, 199) cursor footprint by verifying x >= 40 on bottom margin of UZENET.PIC.
            assertRectMatchesReference(canvas, uzenetPic, 40, 185, 280, 15, 0, 49, 0x40);
            var msgList = ((CampaignView.Active) session.projection().campaign())
                    .economy()
                    .messages();
            assertThat(msgList).isNotEmpty();
            assertThat(regionContainsPixelIndex(canvas, 10, 57, 300, 8, 0xFC)).isTrue();

            // Leaving via Back commits read tail -> re-entering renders same messages in F9 instead of FC.
            clickScene(app, 20, 16);
            assertThat(app.uiState().messagesReadCutoff(msgList)).isEqualTo(msgList.size());
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenMessagesLog()));
            app.renderCpuFrameForTesting();
            assertThat(regionContainsPixelIndex(canvas, 10, 57, 300, 8, 0xFC)).isFalse();
            assertThat(regionContainsPixelIndex(canvas, 10, 57, 300, 8, 0xF9)).isTrue();

            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenCampaignDisk()));
            clickScene(app, 160, 16); // GAME CREDITS slot 4
            assertThat(app.uiState().survey().isCreditsSubscreenActive()).isTrue();
            app.renderCpuFrameForTesting();
            assertThat(canvas.pixelAt(10, 190)).isEqualTo(0x40);
            clickScene(app, 160, 100); // Complete Credits typewriter
            assertThat(app.uiState().isTypewriterTyping()).isFalse();
            app.renderCpuFrameForTesting();
            verifyTransparentCanvasTextBoxAgainstReference(
                    canvas, charsetRef, cols, pitchX, 124, 53, 12, "OPEN REUNION", 0xFC, 0x40);
            verifyTransparentCanvasTextBoxAgainstReference(
                    canvas, charsetRef, cols, pitchX, 85, 71, 25, "Open Reunion contributors", 0xF9, 0x40);
            verifyTransparentCanvasTextBoxAgainstReference(
                    canvas, charsetRef, cols, pitchX, 91, 89, 23, "Independent Java engine", 0xF9, 0x40);
            clickScene(app, 20, 16); // Exit Credits back to Command Room
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

            // Verify Disk Music 1 lit lamp rendering (DISKBR.PIC) with enabled AudioDeviceFactory.
            verifyDiskTrackOneLitLampOnApp(session, prefs, diskBrPic);

            // Capture static Colony Info Apollo view before saving to compare 320x200 pixels across save/reload + mute.
            acknowledgeAllNotices(session);
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.SelectBody("amnesty.p5.m1")));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenColonyInfo()));
            movePointer(app, 0, 199);
            app.renderCpuFrameForTesting();
            byte[] preSaveColonyInfoPixels = canvas.pixelsCopy();
            SessionProjection preSaveProjection = session.projection();
            var openDiskOut = session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenCampaignDisk()));
            assertThat(openDiskOut.status())
                    .as("OpenCampaignDisk: %s", openDiskOut.detail())
                    .isEqualTo(CommandStatus.APPLIED);
            var saveOut = session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.RequestSave(SaveSlot.ManualSlot.MIN_SLOT, "survey-save-1")));
            assertThat(saveOut.status()).as("RequestSave: %s", saveOut.detail()).isEqualTo(CommandStatus.APPLIED);
            var restoredSession = PlaySession.create(
                    catalogue,
                    NewGameSeedLoader.loadStandard(catalogue),
                    prefs,
                    MediaManifestLoader.loadDefault(),
                    new FileSaveStorage(tempDir));
            var entryDiskOut = restoredSession
                    .gateway()
                    .submit(CommandEnvelope.of(
                            restoredSession.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenEntryDisk()));
            assertThat(entryDiskOut.status())
                    .as("OpenEntryDisk: %s", entryDiskOut.detail())
                    .isEqualTo(CommandStatus.APPLIED);
            var loadOut = restoredSession
                    .gateway()
                    .submit(CommandEnvelope.of(
                            restoredSession.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.LoadSave(new SaveSlot.ManualSlot(SaveSlot.ManualSlot.MIN_SLOT))));
            assertThat(loadOut.status()).as("LoadSave: %s", loadOut.detail()).isEqualTo(CommandStatus.APPLIED);
            var restoredApp = DesktopApplication.forTesting(restoredSession, prefs, PreferencesPersistence.ephemeral());
            try {
                assertThat(((CampaignView.Active) restoredSession.projection().campaign()).economy())
                        .isEqualTo(((CampaignView.Active) preSaveProjection.campaign()).economy());
                // Mute audio and navigate to the same Colony Info screen -> exact byte-for-byte 320x200 frame parity.
                restoredApp
                        .audioController()
                        .applyPreferences(AudioPreferences.builder()
                                .musicVolume(0)
                                .effectsVolume(0)
                                .muted(true)
                                .build());
                restoredApp.audioController().setSoundFxEnabled(false);
                restoredSession
                        .gateway()
                        .submit(CommandEnvelope.of(
                                restoredSession.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.SelectBody("amnesty.p5.m1")));
                restoredSession
                        .gateway()
                        .submit(CommandEnvelope.of(
                                restoredSession.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenColonyInfo()));
                movePointer(restoredApp, 0, 199);
                restoredApp.renderCpuFrameForTesting();
                assertThat(restoredApp.presenter().canvas().pixelsCopy()).isEqualTo(preSaveColonyInfoPixels);
            } finally {
                restoredApp.dispose();
            }
        } finally {
            app.dispose();
        }
    }

    private static void verifyStarSpriteMatchesReference(
            IndexedCanvas canvas,
            ReferencePic bg,
            ReferencePic napr1Pic,
            List<SurveyScreenHotspots.StarMapBodyPlacement> placements) {
        int verified = 0;
        for (int r = 0; r < 64; r++) {
            for (int c = 0; c < 64; c++) {
                int cx = 128 + c;
                int cy = 92 + r;
                boolean occludedByNearPlanet = false;
                for (var p : placements) {
                    if (!p.farPass() && p.toHotspot().bounds().contains(cx, cy)) {
                        occludedByNearPlanet = true;
                        break;
                    }
                }
                if (occludedByNearPlanet) {
                    continue;
                }
                int spriteShifted = (napr1Pic.pixelAt(c, 1 + r) + 0x80) & 0xFF;
                int expected = spriteShifted == 0x80 ? (bg.pixelAt(cx, cy - 49) + 0x40) & 0xFF : spriteShifted;
                assertThat(canvas.pixelAt(cx, cy)).isEqualTo(expected);
                verified++;
            }
        }
        assertThat(verified).isGreaterThanOrEqualTo(500);
    }

    private static void verifySatOverlayMatchesReference(
            IndexedCanvas canvas,
            ReferencePic szatelitPic,
            ReferencePic satPic,
            int srcX,
            int srcY,
            int dstX,
            int dstY) {
        for (int dy = 0; dy < 12; dy++) {
            for (int dx = 0; dx < 23; dx++) {
                int bg = (szatelitPic.pixelAt(dstX + dx, (dstY - 49) + dy) + 0x40) & 0xFF;
                int fgRaw = satPic.pixelAt(srcX + dx, srcY + dy);
                int expected = (bg < 0x60 && fgRaw != 0) ? ((fgRaw + 0x40) & 0xFF) : bg;
                assertThat(canvas.pixelAt(dstX + dx, dstY + dy)).isEqualTo(expected);
            }
        }
    }

    private static void verifyDiskTrackOneLitLampOnApp(
            PlaySession session, ApplicationPreferences prefs, ReferencePic diskBrPic) {
        var fakeDevice = new AudioDevice() {
            @Override
            public boolean isMono() {
                return false;
            }

            @Override
            public void writeSamples(short[] samples, int offset, int numSamples) {}

            @Override
            public void writeSamples(float[] samples, int offset, int numSamples) {}

            @Override
            public int getLatency() {
                return 1024;
            }

            @Override
            public void dispose() {}

            @Override
            public void setVolume(float volume) {}

            @Override
            public void pause() {}

            @Override
            public void resume() {}
        };
        var diskApp = DesktopApplication.builder(session, prefs, PreferencesPersistence.ephemeral())
                .directoryChooser((_, _) -> new DirectoryChoice.Cancelled())
                .pollSystemPointer(false)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> fakeDevice)
                .build();
        try {
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenCampaignDisk()));
            assertThat(diskApp.audioController().isBackendEnabled()).isTrue();
            clickScene(diskApp, 280, 160); // Track 1
            for (int t = 0; t < 160 && diskApp.uiState().isDiskTrayAnimating(); t++) {
                diskApp.stepAnimationFrameForTesting();
            }
            movePointer(diskApp, 0, 199);
            diskApp.renderCpuFrameForTesting();
            IndexedCanvas c = diskApp.presenter().canvas();
            for (int r = 0; r < 10; r++) {
                for (int col = 0; col < 30; col++) {
                    assertThat(c.pixelAt(181 + col, 112 + r))
                            .isEqualTo((diskBrPic.pixelAt(44 + col, 24 + r) + 0x40) & 0xFF);
                }
            }
            assertThat(diskApp.audioController().activeTrackNumber()).isEqualTo(1);
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToCommandRoom()));
        } finally {
            diskApp.dispose();
        }
    }

    private static void advanceOneHourKeepingResearchNotice(PlaySession session) {
        int before = ((CampaignView.Active) session.projection().campaign()).elapsedHours();
        for (int i = 0; i < 12; i++) {
            acknowledgeNonResearchNotices(session);
            if (((CampaignView.Active) session.projection().campaign()).pendingNotice()
                    instanceof PendingNoticeView.ResearchCompleted) {
                return;
            }
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.BoostClock(OpportunityGate.ClockGesture.LEFT_RELEASED)));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.AdvanceOpportunity(OpportunityGate.Phase.WAITING)));
            acknowledgeNonResearchNotices(session);
            if (((CampaignView.Active) session.projection().campaign()).pendingNotice()
                            instanceof PendingNoticeView.ResearchCompleted
                    || ((CampaignView.Active) session.projection().campaign()).elapsedHours() > before) {
                return;
            }
        }
    }

    private static void acknowledgeNonResearchNotices(PlaySession session) {
        for (int i = 0; i < 12; i++) {
            if (!(session.projection().campaign() instanceof CampaignView.Active active)) {
                return;
            }
            if (active.pendingNotice() instanceof PendingNoticeView.ResearchCompleted) {
                return;
            }
            String noticeId = switch (active.pendingNotice()) {
                case PendingNoticeView.IdeaReady(String id, String _) -> id;
                case PendingNoticeView.CourseCompleted(String id, StaffRole _) -> id;
                case PendingNoticeView.LocalJobReturned(String id, String _, LocalisedText _) -> id;
                case PendingNoticeView.CivilNotice(String id, String _, String _, LocalisedText _, boolean _) -> id;
                case PendingNoticeView.DiscoveryPrompt(String id, String _, DiscoveryRoute _, String _) -> id;
                case PendingNoticeView.ResearchCompleted(String _, String _) -> null;
                case PendingNoticeView.ResearchAdvisory(String id, String _, int _) -> id;
                case PendingNoticeView.MoonExploration(String id, String _, boolean _, String _) -> id;
                case PendingNoticeView.ReconNotice(String id, String _, String _, LocalisedText _, String _) -> id;
                case PendingNoticeView.SatelliteTheft(String id, LocalisedText _) -> id;
                case PendingNoticeView.FirstContact contact -> contact.noticeId();
                case PendingNoticeView.StoryMessageLine storyMsg -> storyMsg.noticeId();
                case PendingNoticeView.ColonyFounded founded -> founded.noticeId();
                case PendingNoticeView.CampaignAlert alert -> alert.noticeId();
                case PendingNoticeView.None() -> null;
            };
            if (noticeId == null) {
                return;
            }
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.AcknowledgeNotice(noticeId)));
        }
    }

    private static boolean regionContainsPixelIndex(
            IndexedCanvas canvas, int x0, int y0, int w, int h, int targetIndex) {
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                if (canvas.pixelAt(x0 + dx, y0 + dy) == targetIndex) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void advanceOneGameHour(PlaySession session) {
        int before = ((CampaignView.Active) session.projection().campaign()).elapsedHours();
        for (int i = 0; i < 12; i++) {
            acknowledgeAllNotices(session);
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.BoostClock(OpportunityGate.ClockGesture.LEFT_RELEASED)));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.AdvanceOpportunity(OpportunityGate.Phase.WAITING)));
            acknowledgeAllNotices(session);
            if (((CampaignView.Active) session.projection().campaign()).elapsedHours() > before) {
                return;
            }
        }
    }

    private static void acknowledgeAllNotices(PlaySession session) {
        for (int i = 0; i < 12; i++) {
            if (!(session.projection().campaign() instanceof CampaignView.Active active)) {
                return;
            }
            String noticeId = switch (active.pendingNotice()) {
                case PendingNoticeView.IdeaReady(String id, String _) -> id;
                case PendingNoticeView.CourseCompleted(String id, StaffRole _) -> id;
                case PendingNoticeView.LocalJobReturned(String id, String _, LocalisedText _) -> id;
                case PendingNoticeView.CivilNotice(String id, String _, String _, LocalisedText _, boolean _) -> id;
                case PendingNoticeView.DiscoveryPrompt(String id, String _, DiscoveryRoute _, String _) -> id;
                case PendingNoticeView.ResearchCompleted(String id, String _) -> id;
                case PendingNoticeView.ResearchAdvisory(String id, String _, int _) -> id;
                case PendingNoticeView.MoonExploration(String id, String _, boolean _, String _) -> id;
                case PendingNoticeView.ReconNotice(String id, String _, String _, LocalisedText _, String _) -> id;
                case PendingNoticeView.SatelliteTheft(String id, LocalisedText _) -> id;
                case PendingNoticeView.FirstContact contact -> contact.noticeId();
                case PendingNoticeView.StoryMessageLine storyMsg -> storyMsg.noticeId();
                case PendingNoticeView.ColonyFounded founded -> founded.noticeId();
                case PendingNoticeView.CampaignAlert alert -> alert.noticeId();
                case PendingNoticeView.None() -> null;
            };
            if (noticeId == null) {
                return;
            }
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.AcknowledgeNotice(noticeId)));
        }
    }

    @Test
    @DisplayName("UI pointer and keyboard actions match headless command gateway 1:1 in state and RNG draws")
    void uiAndHeadlessGatewayProduceIdenticalCampaignAndRngDraws(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var improvements = ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true);
        var seed = NewGameSeedLoader.loadStandard(catalogue);

        var uiSession = PlaySession.forSyntheticTesting(
                catalogue, seed, improvements, 777L, new FileSaveStorage(tempDir.resolve("ui")));
        var headlessSession = PlaySession.forSyntheticTesting(
                catalogue, seed, improvements, 777L, new FileSaveStorage(tempDir.resolve("headless")));
        var app = DesktopApplication.forTesting(
                uiSession, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            // UI sequence: Open Setup -> Next -> Hero 1 -> clear 120-frame splash -> Commanders door -> Hire -> Surface
            clickScene(app, 160, 62);
            clickLogical(app, DesktopUiLayout.newGameSetup(1000, 700).nextButton());
            clickScene(app, 240, 100);
            for (int i = 0; i < DesktopUiState.DEFAULT_HERO_SPLASH_FRAMES; i++) {
                app.stepAnimationFrameForTesting();
            }
            clickScene(app, 175, 70);
            int totalDoorFrames =
                    DesktopUiState.COMMAND_ROOM_DOOR_FRAMES * DesktopUiState.COMMAND_ROOM_DOOR_TICKS_PER_FRAME;
            for (int i = 0; i < totalDoorFrames; i++) {
                app.stepAnimationFrameForTesting();
            }
            clickScene(app, 120, 16);
            clickScene(app, 60, 90);
            clickScene(app, 260, 16);
            completeHireAcceptance(app);
            app.processKeyDown(Input.Keys.SPACE, false);
            app.processKeyDown(Input.Keys.T, false);
            app.processKeyDown(Input.Keys.F4, false); // Key shortcut F4 -> Colony Surface

            // Identical Headless sequence
            headlessSession
                    .gateway()
                    .submit(CommandEnvelope.of(
                            headlessSession.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenNewGameSetup()));
            headlessSession
                    .gateway()
                    .submit(CommandEnvelope.of(
                            headlessSession.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.AdvanceFromNewGameSetup()));
            headlessSession
                    .gateway()
                    .submit(CommandEnvelope.of(
                            headlessSession.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.SelectHero(HeroId.HERO_ONE)));
            headlessSession
                    .gateway()
                    .submit(CommandEnvelope.of(
                            headlessSession.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenPersonnel()));
            headlessSession
                    .gateway()
                    .submit(CommandEnvelope.of(
                            headlessSession.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.HireCandidate("arwen-nielson")));
            headlessSession
                    .gateway()
                    .submit(CommandEnvelope.of(
                            headlessSession.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.ReturnToCommandRoom()));
            headlessSession
                    .gateway()
                    .submit(CommandEnvelope.of(
                            headlessSession.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.BoostClock(OpportunityGate.ClockGesture.LEFT_RELEASED)));
            headlessSession
                    .gateway()
                    .submit(CommandEnvelope.of(
                            headlessSession.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.AdvanceOpportunity(OpportunityGate.Phase.WAITING)));
            headlessSession
                    .gateway()
                    .submit(CommandEnvelope.of(
                            headlessSession.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenColonySurface()));

            var uiActive = (CampaignView.Active) uiSession.projection().campaign();
            var headlessActive =
                    (CampaignView.Active) headlessSession.projection().campaign();
            assertThat(uiSession.projection().activeScreen())
                    .isEqualTo(headlessSession.projection().activeScreen());
            assertThat(uiActive.hero()).isEqualTo(headlessActive.hero());
            assertThat(uiActive.date()).isEqualTo(headlessActive.date());
            assertThat(uiActive.opportunityCounter()).isEqualTo(headlessActive.opportunityCounter());
            assertThat(uiActive.resources()).isEqualTo(headlessActive.resources());
            assertThat(uiActive.facilityCount()).isEqualTo(headlessActive.facilityCount());
            assertThat(uiActive.storyGrade()).isEqualTo(headlessActive.storyGrade());
            assertThat(uiActive.elapsedHours()).isEqualTo(headlessActive.elapsedHours());
            assertThat(uiActive.knownBodies()).isEqualTo(headlessActive.knownBodies());
            assertThat(uiActive.localForces()).isEqualTo(headlessActive.localForces());
            assertThat(uiActive.pendingNotice()).isEqualTo(headlessActive.pendingNotice());
            assertThat(uiActive.economy()).isEqualTo(headlessActive.economy());
            assertThat(uiSession.campaignDiagnostics().orElseThrow())
                    .isEqualTo(headlessSession.campaignDiagnostics().orElseThrow());
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Survey UI pointer actions match headless command gateway 1:1 through Thomas Dempsey hire and Satellite research tick")
    void surveyUiAndHeadlessGatewayProduceIdenticalResearchStateAndDraws(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var improvements = ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true);
        var seed = NewGameSeedLoader.loadStandard(catalogue);

        var uiSession = PlaySession.forSyntheticTesting(
                catalogue, seed, improvements, 888L, new FileSaveStorage(tempDir.resolve("ui-survey")));
        var headlessSession = PlaySession.forSyntheticTesting(
                catalogue, seed, improvements, 888L, new FileSaveStorage(tempDir.resolve("headless-survey")));
        var app = DesktopApplication.forTesting(
                uiSession, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            clickScene(app, 160, 62);
            clickLogical(app, DesktopUiLayout.newGameSetup(1000, 700).nextButton());
            clickScene(app, 240, 100);
            clickScene(app, 160, 100); // Dismiss Hero confirmation splash
            clickScene(app, 304, 16); // Page 2
            clickScene(app, 24, 16); // Commanders
            clickScene(app, 216, 16); // Developers
            clickScene(app, 159, 104); // Thomas Dempsey
            clickScene(app, 264, 16); // Hire Man -> types acceptance then auto-returns to Command Room
            completeHireAcceptance(app);
            clickScene(app, 304, 16); // Page 1
            clickScene(app, 72, 16); // Research-Design
            clickScene(app, 78, 60); // Satellite slot 3
            var vpClock = new SceneViewport(320, 200, 1000, 700).sceneToViewport(260.5, 40.5);
            app.processPointerObservation(0, vpClock.x(), vpClock.y(), 1000, 700);
            app.processPointerObservation(PointerButtons.RIGHT_BUTTON_BIT, vpClock.x(), vpClock.y(), 1000, 700);
            app.processPointerObservation(0, vpClock.x(), vpClock.y(), 1000, 700);

            headlessSession
                    .gateway()
                    .submit(CommandEnvelope.of(
                            headlessSession.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenNewGameSetup()));
            headlessSession
                    .gateway()
                    .submit(CommandEnvelope.of(
                            headlessSession.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.AdvanceFromNewGameSetup()));
            headlessSession
                    .gateway()
                    .submit(CommandEnvelope.of(
                            headlessSession.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.SelectHero(HeroId.HERO_ONE)));
            headlessSession
                    .gateway()
                    .submit(CommandEnvelope.of(
                            headlessSession.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenPersonnel()));
            headlessSession
                    .gateway()
                    .submit(CommandEnvelope.of(
                            headlessSession.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.HireCandidate("thomas-dempsey")));
            headlessSession
                    .gateway()
                    .submit(CommandEnvelope.of(
                            headlessSession.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.ReturnToCommandRoom()));
            headlessSession
                    .gateway()
                    .submit(CommandEnvelope.of(
                            headlessSession.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenResearch()));
            headlessSession
                    .gateway()
                    .submit(CommandEnvelope.of(
                            headlessSession.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.ToggleResearch("satellite")));
            headlessSession
                    .gateway()
                    .submit(CommandEnvelope.of(
                            headlessSession.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.BoostClock(OpportunityGate.ClockGesture.LEFT_RELEASED)));
            headlessSession
                    .gateway()
                    .submit(CommandEnvelope.of(
                            headlessSession.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.AdvanceOpportunity(OpportunityGate.Phase.WAITING)));

            var uiActive = (CampaignView.Active) uiSession.projection().campaign();
            var headlessActive =
                    (CampaignView.Active) headlessSession.projection().campaign();
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.RESEARCH);
            assertThat(uiSession.projection().activeScreen())
                    .isEqualTo(headlessSession.projection().activeScreen());
            assertThat(uiActive.economy()).isEqualTo(headlessActive.economy());
            assertThat(uiSession.campaignDiagnostics().orElseThrow())
                    .isEqualTo(headlessSession.campaignDiagnostics().orElseThrow());
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "MAINA5 radar light 1 remains stationary at (37..55, 49..69) without sliding horizontally across ticks 0..250")
    void mainA5RadarLightOneRemainsStationaryAcrossTicksZeroTo250(@TempDir Path tempDir) throws IOException {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff())
                .withMediaDirectory(floppyDir);
        var session = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);
            movePointer(app, 0, 199);
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            ReferencePic mainPic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/MAIN.PIC").orElseThrow()));
            ReferencePic mainA5 = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/MAINA5.PIC").orElseThrow()));
            IndexedCanvas canvas = app.presenter().canvas();

            app.renderCpuFrameForTesting();
            assertRectMatchesReference(canvas, mainPic, 37, 49, 19, 21, 0, 49, 0x40);

            int[][] leftConsoleLights = {
                {4, 118}, {8, 117}, {12, 116}, {1, 120}, {3, 120}, {6, 119}, {9, 119}, {13, 118}, {1, 123}, {14, 120},
                {15, 119}
            };
            int[][] toggleConsoleLights = {
                {224, 51}, {232, 59}, {235, 55}, {126, 51}, {134, 52}, {136, 51}, {138, 52}, {142, 51}
            };
            int[] tick1Snapshot = new int[19 * 21];
            for (int tick = 1; tick <= 250; tick++) {
                app.stepAnimationFrameForTesting();
                app.renderCpuFrameForTesting();

                int ledStep = tick / 6;
                for (int i = 0; i < leftConsoleLights.length; i++) {
                    int expectedLed = 0x40 + (((ledStep * 37) + (i * 19)) % 0xB0);
                    assertThat(canvas.pixelAt(leftConsoleLights[i][0], leftConsoleLights[i][1]))
                            .as("Left console LED %d at tick %d", i, tick)
                            .isEqualTo(expectedLed);
                }
                for (int i = 0; i < toggleConsoleLights.length; i++) {
                    int expectedLed = (((tick / 12) + i) & 1) == 0 ? 0x70 : 0x82;
                    assertThat(canvas.pixelAt(toggleConsoleLights[i][0], toggleConsoleLights[i][1]))
                            .as("Toggle console LED %d at tick %d", i, tick)
                            .isEqualTo(expectedLed);
                }
                // Absent Builder seat outside MAINA4 sliding door (205, 70, 16, 91) remains 100% pure MAIN.PIC (no
                // ambient console LED bleed onto y >= 100).
                assertRectMatchesReference(canvas, mainPic, 200, 100, 5, 65, 0, 49, 0x40);
                assertRectMatchesReference(canvas, mainPic, 221, 100, 25, 65, 0, 49, 0x40);
                assertRectMatchesReference(canvas, mainPic, 205, 161, 16, 4, 0, 49, 0x40);
                if (tick < 120 || ((tick - 120) % 300) >= 96) {
                    assertRectMatchesReference(canvas, mainPic, 200, 100, 46, 65, 0, 49, 0x40);
                }

                int frame1 = (tick / 5) % 38;
                int sx1 = (frame1 % 16) * 19;
                int sy1 = (frame1 / 16) * 22 + 1;
                for (int dy = 0; dy < 21; dy++) {
                    for (int dx = 0; dx < 19; dx++) {
                        int expected = (mainA5.pixelAt(sx1 + dx, sy1 + dy) + 0x40) & 0xFF;
                        int actual = canvas.pixelAt(37 + dx, 49 + dy);
                        assertThat(actual).isEqualTo(expected);
                        if (tick == 1) {
                            tick1Snapshot[(dy * 19) + dx] = actual;
                        }
                    }
                }
                // Margin pixels immediately around (37..55, 49..69) remain exact MAIN.PIC pixels across all ticks.
                assertRectMatchesReference(canvas, mainPic, 35, 49, 2, 22, 0, 49, 0x40);
                assertRectMatchesReference(canvas, mainPic, 56, 49, 2, 22, 0, 49, 0x40);
                assertRectMatchesReference(canvas, mainPic, 37, 70, 19, 2, 0, 49, 0x40);

                if (tick == 5) {
                    int diffs = 0;
                    for (int dy = 0; dy < 21; dy++) {
                        for (int dx = 0; dx < 19; dx++) {
                            if (canvas.pixelAt(37 + dx, 49 + dy) != tick1Snapshot[(dy * 19) + dx]) {
                                diffs++;
                            }
                        }
                    }
                    assertThat(diffs).isPositive();
                }
                if (tick == 191) {
                    for (int dy = 0; dy < 21; dy++) {
                        for (int dx = 0; dx < 19; dx++) {
                            assertThat(canvas.pixelAt(37 + dx, 49 + dy)).isEqualTo(tick1Snapshot[(dy * 19) + dx]);
                        }
                    }
                }
                if (tick < 120) {
                    assertRectMatchesReference(canvas, mainPic, 205, 70, 16, 29, 0, 49, 0x40);
                } else if (tick == 140) {
                    assertRectDiffersFromReference(canvas, mainPic, 205, 70, 16, 29, 0, 49, 0x40, 1);
                }
            }
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName(
            "Discovery modal renders canonical \"New planet name in Amnesty system?\" 3-line prompt with \"Amnesty 2\" prefill on both editions")
    void discoveryModalRendersCanonicalThreeLinePromptWithAmnestyTwoPrefill(
            String editionName, Path mediaDir, boolean expectCdCharset, int expectedCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff())
                .withMediaDirectory(mediaDir);
        var session = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            assertThat(DesktopWorldTextCatalogue.resolveSystemDisplayName(catalogue, "amnesty.p3"))
                    .isEqualTo("Amnesty");
            assertThat(DesktopWorldTextCatalogue.resolveSystemDisplayName(catalogue, "phoenix"))
                    .isEqualTo("Phoenix");

            enterCommandRoom(session);
            movePointer(app, 0, 199);

            SessionProjection base = session.projection();
            var active = (CampaignView.Active) base.campaign();
            var activeWithDiscovery = new CampaignView.Active(
                    active.campaignId(),
                    active.hero(),
                    active.date(),
                    active.opportunityCounter(),
                    active.resources(),
                    active.facilityCount(),
                    active.storyGrade(),
                    active.elapsedHours(),
                    active.lastCommandElapsedHours(),
                    active.owedHourPending(),
                    active.knownBodies(),
                    active.localForces(),
                    new PendingNoticeView.DiscoveryPrompt(
                            "disc#1", "amnesty.p3", DiscoveryRoute.OBSERVATORY, "Amnesty 2"),
                    active.economy());
            var promptProjection = new SessionProjection(
                    base.sessionId(),
                    base.revision(),
                    base.health(),
                    base.activeScreen(),
                    base.campaignCreated(),
                    base.mediaState(),
                    base.improvementSelections(),
                    activeWithDiscovery,
                    base.saveRequestStatus(),
                    base.legalNextCommands());

            app.uiState().syncDiscoveryPrompt("disc#1");
            assertThat(app.uiState().discoveryModalStage()).isEqualTo(DesktopUiState.DiscoveryModalStage.ANNOUNCEMENT);
            assertThat(app.uiState().inlineEditorKind()).isEqualTo(DesktopUiState.InlineEditorKind.NONE);

            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            ReferencePic charsetRef = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/CHARSET1.PIC").orElseThrow()));
            ReferencePic textPic = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/TEXT.PIC").orElseThrow()));
            DesktopScreenCompositor.renderOriginalFrame(
                    app.presenter(),
                    app.mediaRoles(),
                    admitted,
                    catalogue,
                    promptProjection,
                    app.uiState(),
                    List.of(),
                    app.slotLabelStore());

            IndexedCanvas canvas = app.presenter().canvas();
            int cols = expectCdCharset ? 40 : 20;
            int pitchX = expectCdCharset ? 8 : 16;

            // Stage 1 renders blocking observatory announcement + "Press mouse button" in header box.
            String stage1Line1 = "Your observatory found a new planet";
            String stage1Line2 = "in Amnesty system";
            int s1MaxW = Math.max(stage1Line1.length(), stage1Line2.length());
            int s1X0 = 160 - ((s1MaxW * 6) / 2);
            int s1Y0 = 124 - ((2 * 9) / 2);
            assertThat(canvas.pixelAt(s1X0 - 3, s1Y0 - 3)).isEqualTo(0x04);
            assertThat(canvas.pixelAt(s1X0 + (s1MaxW * 6) + 2, s1Y0 + 18 + 2)).isEqualTo(0x04);
            verifyCanvasTextBoxAgainstReference(
                    canvas, charsetRef, cols, pitchX, s1X0, s1Y0 + 1, s1MaxW, stage1Line1, 0xF9);
            verifyCanvasTextBoxAgainstReference(
                    canvas, charsetRef, cols, pitchX, s1X0, s1Y0 + 10, s1MaxW, stage1Line2, 0xF9);
            verifyCanvasTextBoxAgainstReference(
                    canvas, charsetRef, cols, pitchX, 16, 37, 18, "Press mouse button", 0x34);

            // Stage 2 transitions cleanly to editable naming prompt with "Amnesty 2" prefill.
            app.uiState().advanceDiscoveryToNaming("disc#1", "Amnesty 2");
            assertThat(app.uiState().inlineText()).isEqualTo("Amnesty 2");
            DesktopScreenCompositor.renderOriginalFrame(
                    app.presenter(),
                    app.mediaRoles(),
                    admitted,
                    catalogue,
                    promptProjection,
                    app.uiState(),
                    List.of(),
                    app.slotLabelStore());

            canvas = app.presenter().canvas();
            String expectedPrefix = " New planet name in Amnesty system? ";
            int maxW = expectedPrefix.length() + 10;
            int height = 3 * 9;
            int x0 = 160 - ((maxW * 6) / 2);
            int y0 = 124 - (height / 2);

            // Outer 0x04 frame encloses the 0x02 modal box; drawText6x8 fills blank lines 1 and 3 with 0xF9 spaces.
            assertThat(canvas.pixelAt(x0 - 3, y0 - 3)).isEqualTo(0x04);
            assertThat(canvas.pixelAt(x0 + (maxW * 6) + 2, y0 + height + 2)).isEqualTo(0x04);
            assertThat(canvas.pixelAt(x0 - 2, y0 - 2)).isEqualTo(0x02);
            for (int row = 0; row < 8; row++) {
                for (int col = 0; col < maxW * 6; col++) {
                    assertThat(canvas.pixelAt(x0 + col, y0 + 1 + row)).isEqualTo(0xF9);
                    assertThat(canvas.pixelAt(x0 + col, y0 + 19 + row)).isEqualTo(0xF9);
                }
            }

            // Middle line (line 2) renders the exact system question in 0xF9 followed by "Amnesty 2" in 0xFC.
            verifyCanvasTextBoxAgainstReference(
                    canvas, charsetRef, cols, pitchX, x0, y0 + 10, expectedPrefix.length(), expectedPrefix, 0xF9);
            verifyCanvasTextBoxAgainstReference(
                    canvas,
                    charsetRef,
                    cols,
                    pitchX,
                    x0 + (expectedPrefix.length() * 6),
                    y0 + 10,
                    9,
                    "Amnesty 2",
                    0xFC);

            // Discovery inline editor suppresses "Press mouse button" prompt in header box (16..123, 37..44).
            for (int y = 37; y <= 44; y++) {
                for (int x = 16; x <= 123; x++) {
                    assertThat(canvas.pixelAt(x, y)).isEqualTo((textPic.pixelAt(x, y - 32) + 0x24) & 0xFF);
                }
            }

            // Wire keys "fleet" and "mental-radar" (hyphenated DiscoveryEvaluator wire keys) render their Stage 1 text.
            var fleetPrompt =
                    new PendingNoticeView.DiscoveryPrompt("disc#f", "mirach.p1", DiscoveryRoute.FLEET, "Mirach 1");
            var fleetProj = new SessionProjection(
                    base.sessionId(),
                    base.revision(),
                    base.health(),
                    base.activeScreen(),
                    base.campaignCreated(),
                    base.mediaState(),
                    base.improvementSelections(),
                    new CampaignView.Active(
                            active.campaignId(),
                            active.hero(),
                            active.date(),
                            active.opportunityCounter(),
                            active.resources(),
                            active.facilityCount(),
                            active.storyGrade(),
                            active.elapsedHours(),
                            active.lastCommandElapsedHours(),
                            active.owedHourPending(),
                            active.knownBodies(),
                            active.localForces(),
                            fleetPrompt,
                            active.economy()),
                    base.saveRequestStatus(),
                    base.legalNextCommands());
            app.uiState().syncDiscoveryPrompt("disc#f");
            DesktopScreenCompositor.renderOriginalFrame(
                    app.presenter(),
                    app.mediaRoles(),
                    admitted,
                    catalogue,
                    fleetProj,
                    app.uiState(),
                    List.of(),
                    app.slotLabelStore());
            verifyCanvasTextBoxAgainstReference(
                    app.presenter().canvas(),
                    charsetRef,
                    cols,
                    pitchX,
                    160 - ((30 * 6) / 2),
                    124 - ((2 * 9) / 2) + 1,
                    30,
                    "Your pilots found a new planet",
                    0xF9);

            var radarPrompt =
                    new PendingNoticeView.DiscoveryPrompt("disc#r", "rigel.p2", DiscoveryRoute.MENTAL_RADAR, "Rigel 2");
            var radarProj = new SessionProjection(
                    base.sessionId(),
                    base.revision(),
                    base.health(),
                    base.activeScreen(),
                    base.campaignCreated(),
                    base.mediaState(),
                    base.improvementSelections(),
                    new CampaignView.Active(
                            active.campaignId(),
                            active.hero(),
                            active.date(),
                            active.opportunityCounter(),
                            active.resources(),
                            active.facilityCount(),
                            active.storyGrade(),
                            active.elapsedHours(),
                            active.lastCommandElapsedHours(),
                            active.owedHourPending(),
                            active.knownBodies(),
                            active.localForces(),
                            radarPrompt,
                            active.economy()),
                    base.saveRequestStatus(),
                    base.legalNextCommands());
            app.uiState().syncDiscoveryPrompt("disc#r");
            DesktopScreenCompositor.renderOriginalFrame(
                    app.presenter(),
                    app.mediaRoles(),
                    admitted,
                    catalogue,
                    radarProj,
                    app.uiState(),
                    List.of(),
                    app.slotLabelStore());
            verifyCanvasTextBoxAgainstReference(
                    app.presenter().canvas(),
                    charsetRef,
                    cols,
                    pitchX,
                    160 - ((33 * 6) / 2),
                    124 - ((2 * 9) / 2) + 1,
                    33,
                    "Your Psy-radar found a new planet",
                    0xF9);
        } finally {
            app.dispose();
        }
    }

    private static void verifyCursorDacAndBackdropMargins(
            IndexedCanvas canvas,
            VgaDac dac,
            ReferencePic iconMain,
            ReferencePic backdropPic,
            int preservedSlotUpperBoundInclusive) {
        for (int i = 0; i < 31; i++) {
            for (int ch = 0; ch < 3; ch++) {
                int expected6 = (iconMain.rawPalette()[(i * 3) + ch] & 0xFF) >>> 2;
                assertThat(dac.sixBitChannel(0x02 + i, ch)).isEqualTo(expected6);
            }
        }
        for (int slot = 0; slot < 256; slot++) {
            if (slot > preservedSlotUpperBoundInclusive && slot <= 0x20) {
                continue;
            }
            for (int ch = 0; ch < 3; ch++) {
                int expected6 = (backdropPic.rawPalette()[(slot * 3) + ch] & 0xFF) >>> 2;
                assertThat(dac.sixBitChannel(slot, ch)).isEqualTo(expected6);
            }
        }
        assertThat(canvas.pixelAt(0, 0)).isEqualTo(backdropPic.pixelAt(0, 0));
        assertThat(canvas.pixelAt(319, 199)).isEqualTo(backdropPic.pixelAt(319, 199));
    }

    private static void verifyToolbarSlotsAgainstReference(
            IndexedCanvas canvas, ReferencePic iconMain, List<byte[]> refIcons, int[] expectedIcons) {
        for (int slot = 0; slot < 6; slot++) {
            int slotX = slot * 48;
            int iconOrd = expectedIcons[slot];
            if (iconOrd >= 0) {
                byte[] iconPx = refIcons.get(iconOrd);
                for (int y = 0; y < 24; y++) {
                    for (int x = 0; x < 39; x++) {
                        int raw = iconPx[(y * 40) + x] & 0xFF;
                        int expected = (raw + 2) & 0xFF;
                        assertThat(canvas.pixelAt(slotX + 4 + x, 4 + y)).isEqualTo(expected);
                    }
                }
            } else {
                for (int y = 0; y < 32; y++) {
                    for (int x = 0; x < 48; x++) {
                        int expected = (iconMain.pixelAt(x, y) + 2) & 0xFF;
                        assertThat(canvas.pixelAt(slotX + x, y)).isEqualTo(expected);
                    }
                }
            }
            // Column slotX + 43 retains untouched ICONMAIN.PIC bevel pixel across all 32 rows (never overwritten)
            for (int y = 0; y < 32; y++) {
                int expectedBevel = (iconMain.pixelAt(43, y) + 2) & 0xFF;
                assertThat(canvas.pixelAt(slotX + 43, y)).isEqualTo(expectedBevel);
            }
        }
    }

    private static void verifyCanvasTextBoxAgainstReference(
            IndexedCanvas canvas,
            ReferencePic charset,
            int cols,
            int pitchX,
            int dstX,
            int dstY,
            int widthChars,
            String text,
            int baseColour) {
        for (int i = 0; i < widthChars; i++) {
            char ch = i < text.length() ? text.charAt(i) : ' ';
            int ord = CANONICAL_GLYPHS.indexOf(ch);
            if (ord < 0) {
                ord = 76;
            }
            int sx = (ord % cols) * pitchX;
            int sy = (ord / cols) * 8;
            for (int r = 0; r < 8; r++) {
                for (int c = 0; c < 6; c++) {
                    int expected = (charset.pixelAt(sx + c, sy + r) + baseColour) & 0xFF;
                    assertThat(canvas.pixelAt(dstX + (i * 6) + c, dstY + r)).isEqualTo(expected);
                }
            }
        }
    }

    private static void verifyTransparentCanvasTextBoxAgainstReference(
            IndexedCanvas canvas,
            ReferencePic charset,
            int cols,
            int pitchX,
            int dstX,
            int dstY,
            int widthChars,
            String text,
            int baseColour,
            int backgroundIndex) {
        for (int i = 0; i < widthChars; i++) {
            char ch = i < text.length() ? text.charAt(i) : ' ';
            int ord = CANONICAL_GLYPHS.indexOf(ch);
            if (ord < 0) {
                ord = 76;
            }
            int sx = (ord % cols) * pitchX;
            int sy = (ord / cols) * 8;
            for (int r = 0; r < 8; r++) {
                for (int c = 0; c < 6; c++) {
                    int glyphOffset = charset.pixelAt(sx + c, sy + r);
                    int expected = glyphOffset == 0 ? backgroundIndex : (glyphOffset + baseColour) & 0xFF;
                    assertThat(canvas.pixelAt(dstX + (i * 6) + c, dstY + r)).isEqualTo(expected);
                }
            }
        }
    }

    private static void assertRectMatchesReference(
            IndexedCanvas canvas,
            ReferencePic ref,
            int dstX,
            int dstY,
            int w,
            int h,
            int srcOriginX,
            int dstOriginY,
            int indexOffset) {
        for (int r = 0; r < h; r++) {
            for (int c = 0; c < w; c++) {
                int expected = (ref.pixelAt(srcOriginX + dstX + c, (dstY - dstOriginY) + r) + indexOffset) & 0xFF;
                assertThat(canvas.pixelAt(dstX + c, dstY + r)).isEqualTo(expected);
            }
        }
    }

    private static void assertRectDiffersFromReference(
            IndexedCanvas canvas,
            ReferencePic ref,
            int dstX,
            int dstY,
            int w,
            int h,
            int srcOriginX,
            int dstOriginY,
            int indexOffset,
            int minDiffPixels) {
        int diffs = 0;
        for (int r = 0; r < h; r++) {
            for (int c = 0; c < w; c++) {
                int expected = (ref.pixelAt(srcOriginX + dstX + c, (dstY - dstOriginY) + r) + indexOffset) & 0xFF;
                if (canvas.pixelAt(dstX + c, dstY + r) != expected) {
                    diffs++;
                }
            }
        }
        assertThat(diffs).isGreaterThanOrEqualTo(minDiffPixels);
    }

    private static void verifyKeyedSpritePixelsMatchReference(
            IndexedCanvas canvas,
            ReferencePic bg,
            ReferencePic sprite,
            int srcX,
            int srcY,
            int w,
            int h,
            int dstX,
            int dstY) {
        for (int r = 0; r < h; r++) {
            for (int c = 0; c < w; c++) {
                int spriteShifted = (sprite.pixelAt(srcX + c, srcY + r) + 0x40) & 0xFF;
                int expected =
                        spriteShifted == 0x40 ? (bg.pixelAt(dstX + c, (dstY - 49) + r) + 0x40) & 0xFF : spriteShifted;
                assertThat(canvas.pixelAt(dstX + c, dstY + r)).isEqualTo(expected);
            }
        }
    }

    private static void assertChromeAndFontContrast(VgaDac dac, byte[] canonicalChromeDac) {
        assertThat(dac.snapshotSixBitRange(0x00, 0x36)).isEqualTo(canonicalChromeDac);
        assertContrastMeetsThreshold(dac, 0x35, 0x34, 40);
        assertContrastMeetsThreshold(dac, 0xFA, 0xF9, 40);
        assertContrastMeetsThreshold(dac, 0xFD, 0xFC, 40);
    }

    private static void assertContrastMeetsThreshold(VgaDac dac, int fgSlot, int bgSlot, int minDeltaL) {
        int delta = Math.abs(dac.luma(fgSlot) - dac.luma(bgSlot));
        assertThat(delta).isGreaterThanOrEqualTo(minDeltaL);
    }

    private static ReferencePic decodeReferencePic(byte[] bytes) {
        String magic = new String(bytes, 0, 8, StandardCharsets.US_ASCII);
        if (!"SpidyGfx".equals(magic)) {
            throw new IllegalArgumentException("Unexpected header magic: " + magic);
        }
        int width = ((bytes[8] & 0xFF) | ((bytes[9] & 0xFF) << 8));
        int height = ((bytes[10] & 0xFF) | ((bytes[11] & 0xFF) << 8));
        int stride = width + (width & 1);
        byte[] stored = new byte[stride * height];
        int rleEnd = bytes.length - 769;
        int pos = 12;
        for (int row = 0; row < height; row++) {
            int rowBase = row * stride;
            int col = 0;
            while (col < stride) {
                int tok = bytes[pos++] & 0xFF;
                if (tok < 0xC0) {
                    stored[rowBase + col++] = (byte) tok;
                } else {
                    int count = tok & 0x3F;
                    byte val = bytes[pos++];
                    Arrays.fill(stored, rowBase + col, rowBase + col + count, val);
                    col += count;
                }
            }
        }
        if (pos != rleEnd || (bytes[pos] & 0xFF) != 0x0C) {
            throw new IllegalArgumentException("Invalid PIC trailer");
        }
        byte[] visible = new byte[width * height];
        for (int y = 0; y < height; y++) {
            System.arraycopy(stored, y * stride, visible, y * width, width);
        }
        byte[] palette = Arrays.copyOfRange(bytes, pos + 1, bytes.length);
        return new ReferencePic(width, height, visible, palette);
    }

    private static List<byte[]> decodeReferenceIcons(byte[] input) {
        List<byte[]> records = new ArrayList<>();
        int pos = 0;
        while (pos < input.length) {
            int len = (input[pos] & 0xFF) | ((input[pos + 1] & 0xFF) << 8);
            pos += 2;
            int end = pos + len;
            int rleEnd = end - 1;
            if ((input[rleEnd] & 0xFF) != 0x0C) {
                throw new IllegalArgumentException("Expected 0x0C trailer at icon record " + records.size());
            }
            byte[] pixels = new byte[40 * 24];
            for (int row = 0; row < 24; row++) {
                int col = 0;
                while (col < 40) {
                    int tok = input[pos++] & 0xFF;
                    if (tok < 0xC0) {
                        pixels[(row * 40) + col++] = (byte) tok;
                    } else {
                        int count = tok & 0x3F;
                        byte val = input[pos++];
                        Arrays.fill(pixels, (row * 40) + col, (row * 40) + col + count, val);
                        col += count;
                    }
                }
            }
            if (pos != rleEnd) {
                throw new IllegalArgumentException("Misaligned ICON.ALL record end at " + records.size());
            }
            pos = end;
            records.add(pixels);
        }
        return records;
    }

    private static void enterCommandRoom(PlaySession session) {
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenNewGameSetup()));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.AdvanceFromNewGameSetup()));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.SelectHero(HeroId.HERO_ONE)));
    }

    private static void hireCandidate(PlaySession session, String candidateId) {
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.HireCandidate(candidateId)));
    }

    private static void movePointer(DesktopApplication app, int sx, int sy) {
        var vp = new SceneViewport(320, 200, 1000, 700).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1000, 700);
    }

    private static void clickScene(DesktopApplication app, int sx, int sy) {
        var vp = new SceneViewport(320, 200, 1000, 700).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1000, 700);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, vp.x(), vp.y(), 1000, 700);
        app.processPointerObservation(0, vp.x(), vp.y(), 1000, 700);
    }

    private static void clickLogical(DesktopApplication app, DesktopUiLayout.UiRect rect) {
        app.processPointerObservation(0, rect.centreX(), rect.centreY(), 1000, 700);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, rect.centreX(), rect.centreY(), 1000, 700);
        app.processPointerObservation(0, rect.centreX(), rect.centreY(), 1000, 700);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName(
            "Research completion modal & Messages Log format 'The <title> is ready for production.' while IdeaReady reads KITALAL.TXT")
    void researchCompletionFormatsReadyTextWhileIdeaReadyReadsKitalalText(
            String editionName,
            Path mediaDir,
            boolean unusedExpectCdCharset,
            int unusedExpectedCharsetBytes,
            @TempDir Path tempDir) {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults()
                .withMediaDirectory(mediaDir)
                .withAudio(AudioPreferences.builder()
                        .musicVolume(0)
                        .effectsVolume(0)
                        .muted(true)
                        .build());
        var session = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();

            List<String> minerReady = DesktopModalRenderer.formatNoticeModalLines(
                    app.mediaRoles(),
                    admitted,
                    catalogue,
                    new PendingNoticeView.ResearchCompleted("rc1", "miner-droid"));
            assertThat(String.join(" ", minerReady))
                    .isEqualTo("The Miner droid is ready for production.")
                    .doesNotContainIgnoringCase("hello");

            List<String> satReady = DesktopModalRenderer.formatNoticeModalLines(
                    app.mediaRoles(), admitted, catalogue, new PendingNoticeView.ResearchCompleted("rc2", "satellite"));
            assertThat(String.join(" ", satReady)).isEqualTo("The Satellite is ready for production.");

            List<String> hyperReady = DesktopModalRenderer.formatNoticeModalLines(
                    app.mediaRoles(),
                    admitted,
                    catalogue,
                    new PendingNoticeView.ResearchCompleted("rc3", "hyperspace-drive"));
            assertThat(String.join(" ", hyperReady)).isEqualTo("The Hyperspace drv is ready for production.");

            List<String> carrierReady = DesktopModalRenderer.formatNoticeModalLines(
                    app.mediaRoles(),
                    admitted,
                    catalogue,
                    new PendingNoticeView.ResearchCompleted("rc4", "satellite-carrier"));
            assertThat(String.join(" ", carrierReady)).isEqualTo("The Sat.carrier is ready for production.");

            // Research product table covers all 35 inventions and all 24 recipes within 16 chars, distinct from
            // Info-Buy
            // SZ_TALAL.RAW ("S. D. V.").
            assertThat(catalogue.inventions()).hasSize(35);
            for (var inv : catalogue.inventions()) {
                String resolved = DesktopResearchAndLogTextCatalogue.inventionResearchName(
                        catalogue, inv.id().value());
                assertThat(resolved)
                        .isNotEmpty()
                        .hasSizeLessThanOrEqualTo(16)
                        .isNotEqualTo(inv.id().value());
            }
            for (var recipe : catalogue.recipes()) {
                String resolved = DesktopResearchAndLogTextCatalogue.inventionResearchName(
                        catalogue, recipe.id().value());
                assertThat(resolved)
                        .isNotEmpty()
                        .hasSizeLessThanOrEqualTo(16)
                        .isEqualTo(DesktopResearchAndLogTextCatalogue.inventionResearchName(
                                catalogue, recipe.invention().value()));
            }
            assertThat(DesktopResearchAndLogTextCatalogue.inventionResearchName(catalogue, "satellite-carrier"))
                    .isEqualTo("Sat.carrier");
            assertThat(DesktopResearchAndLogTextCatalogue.inventionResearchName(catalogue, "missile-launcher"))
                    .isEqualTo("Missile launcher");
            var carrierShopInfo = DesktopResearchAndLogTextCatalogue.readInventionText(app.mediaRoles(), admitted, 4);
            assertThat(carrierShopInfo.title()).isEqualTo("S. D. V.");
            assertThat(carrierShopInfo.descriptionLines()).contains("Satellite deployment vehicle");

            // Fallback manufacturing detail without subjectId avoids double prefix and fallback MESSAGE_LINE
            // normalises.
            String noDoublePrefix = DesktopResearchAndLogTextCatalogue.formatMessageLogEntry(
                    app.mediaRoles(),
                    null,
                    catalogue,
                    new MessageLogEntryView(
                            2927,
                            8,
                            18,
                            9,
                            "MANUFACTURING_COMPLETED",
                            "",
                            "",
                            LocalisedText.plain("Manufactured unit: Custom"),
                            0));
            assertThat(noDoublePrefix).isEqualTo("2927-8-18: Manufactured unit: Custom");
            String fallbackPipeNorm = DesktopResearchAndLogTextCatalogue.formatMessageLogEntry(
                    app.mediaRoles(),
                    null,
                    catalogue,
                    new MessageLogEntryView(2927, 8, 16, 12, "MESSAGE_LINE", "", "", LocalisedText.NONE, 2));
            assertThat(fallbackPipeNorm).isEqualTo("2927-8-16: Message line 2");

            List<String> satIdea = DesktopModalRenderer.formatNoticeModalLines(
                    app.mediaRoles(), admitted, catalogue, new PendingNoticeView.IdeaReady("ir1", "satellite"));
            assertThat(String.join(" ", satIdea)).isEqualTo("You have invented the Satellite");

            List<String> minerStationIdea = DesktopModalRenderer.formatNoticeModalLines(
                    app.mediaRoles(), admitted, catalogue, new PendingNoticeView.IdeaReady("ir2", "miner-station"));
            assertThat(String.join(" ", minerStationIdea)).isEqualTo("The Miner Station is invented");

            List<String> logLine2 = DesktopResearchAndLogTextCatalogue.formatMessageLogLines(
                    app.mediaRoles(),
                    admitted,
                    catalogue,
                    new MessageLogEntryView(
                            2927, 8, 16, 12, "MESSAGE_LINE", "amnesty.p5.m1", "miner-station", LocalisedText.NONE, 2));
            assertThat(logLine2).allSatisfy(row -> assertThat(row.length()).isLessThanOrEqualTo(50));
            assertThat(String.join(" ", logLine2))
                    .startsWith("2927-8-16: Your satellies have found some ores on the planet.")
                    .contains("extract and utilise these ores.")
                    .doesNotContain("Message line ");

            List<String> logLine33 = DesktopResearchAndLogTextCatalogue.formatMessageLogLines(
                    app.mediaRoles(),
                    admitted,
                    catalogue,
                    new MessageLogEntryView(
                            2927, 8, 20, 4, "MESSAGE_LINE", "", "mental-radar", LocalisedText.NONE, 33));
            assertThat(String.join(" ", logLine33))
                    .contains("scientists have started a research")
                    .doesNotContain("Message line ");

            String logManufactured = DesktopResearchAndLogTextCatalogue.formatMessageLogEntry(
                    app.mediaRoles(),
                    admitted,
                    catalogue,
                    new MessageLogEntryView(
                            2927,
                            8,
                            18,
                            8,
                            "MANUFACTURING_COMPLETED",
                            "",
                            "satellite",
                            LocalisedText.plain("Manufactured unit: satellite"),
                            0));
            assertThat(logManufactured).isEqualTo("2927-8-18: Manufactured unit: Satellite");

            String logCarrierMfg = DesktopResearchAndLogTextCatalogue.formatMessageLogEntry(
                    app.mediaRoles(),
                    admitted,
                    catalogue,
                    new MessageLogEntryView(
                            2927,
                            8,
                            18,
                            9,
                            "MANUFACTURING_COMPLETED",
                            "",
                            "satellite-carrier",
                            LocalisedText.plain("Manufactured unit: satellite-carrier"),
                            0));
            assertThat(logCarrierMfg).isEqualTo("2927-8-18: Manufactured unit: Sat.carrier");

            String logMiner = DesktopResearchAndLogTextCatalogue.formatMessageLogEntry(
                    app.mediaRoles(),
                    admitted,
                    catalogue,
                    new MessageLogEntryView(
                            2927,
                            8,
                            14,
                            9,
                            "RESEARCH_COMPLETED",
                            "amnesty.p5",
                            "miner-droid",
                            LocalisedText.plain("Miner droid finished"),
                            0));
            assertThat(logMiner)
                    .isEqualTo("2927-8-14: The Miner droid is ready for production.")
                    .doesNotContainIgnoringCase("hello");

            List<String> unknownResearch = DesktopModalRenderer.formatNoticeModalLines(
                    app.mediaRoles(),
                    admitted,
                    catalogue,
                    new PendingNoticeView.ResearchCompleted("rcx", "unknown-id"));
            assertThat(String.join(" ", unknownResearch)).isEqualTo("The unknown-id is ready for production.");

            List<String> unknownIdea = DesktopModalRenderer.formatNoticeModalLines(
                    app.mediaRoles(), admitted, catalogue, new PendingNoticeView.IdeaReady("irx", "unknown-id"));
            assertThat(String.join(" ", unknownIdea)).isEqualTo("NEW IDEA AVAILABLE! unknown-id");

            String logUnknown = DesktopResearchAndLogTextCatalogue.formatMessageLogEntry(
                    app.mediaRoles(),
                    null,
                    catalogue,
                    new MessageLogEntryView(
                            2927,
                            8,
                            14,
                            9,
                            "RESEARCH_COMPLETED",
                            "amnesty.p5",
                            "unknown-id",
                            LocalisedText.plain("Fallback detail"),
                            0));
            assertThat(logUnknown).isEqualTo("2927-8-14: The unknown-id is ready for production.");

            String logUnknownIdea = DesktopResearchAndLogTextCatalogue.formatMessageLogEntry(
                    app.mediaRoles(),
                    null,
                    catalogue,
                    new MessageLogEntryView(
                            2927,
                            8,
                            14,
                            9,
                            "IDEA_READY",
                            "amnesty.p5",
                            "unknown-id",
                            LocalisedText.plain("Fallback idea detail"),
                            0));
            assertThat(logUnknownIdea).isEqualTo("2927-8-14: Fallback idea detail");
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName(
            "Messages Log wraps decoded MESSAGE_LINE entries top-to-bottom within 15 rows and Research shows Sat.carrier distinct from Info-Buy S. D. V.")
    void messagesLogWrapsMessageTxtEntriesAndResearchUsesProductNameSatCarrier(
            String editionName, Path mediaDir, boolean expectCdCharset, int expectedCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults()
                .withMediaDirectory(mediaDir)
                .withAudio(AudioPreferences.builder()
                        .musicVolume(0)
                        .effectsVolume(0)
                        .muted(true)
                        .build());
        var session = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            ReferencePic charsetRef = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/CHARSET1.PIC").orElseThrow()));
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);
            int cols = expectCdCharset ? 40 : 20;
            int pitchX = expectCdCharset ? 8 : 16;

            var oldMfg = new MessageLogEntryView(
                    2927,
                    8,
                    14,
                    8,
                    "MANUFACTURING_COMPLETED",
                    "",
                    "satellite",
                    LocalisedText.plain("Manufactured unit: satellite"),
                    0);
            var line2 = new MessageLogEntryView(
                    2927, 8, 16, 12, "MESSAGE_LINE", "amnesty.p5.m1", "miner-station", LocalisedText.NONE, 2);
            app.uiState().recordMessagesViewed(List.of(oldMfg));
            app.uiState().commitViewedMessages();

            var base = session.projection();
            var active = (CampaignView.Active) base.campaign();
            var eco = active.economy();
            var ecoWithMsgs = ColonyEconomyView.builder()
                    .selectedBodyId(eco.selectedBodyId())
                    .terminalHomeLoss(eco.terminalHomeLoss())
                    .treasuryCarry(eco.treasuryCarry())
                    .bodies(eco.bodies())
                    .facilities(eco.facilities())
                    .personnel(eco.personnel())
                    .spaceLocal(eco.spaceLocal())
                    .homeItemStock(eco.homeItemStock())
                    .research(eco.research())
                    .manufacturing(eco.manufacturing())
                    .recon(eco.recon())
                    .messages(List.of(oldMfg, line2))
                    .build();
            var activeMsgs = new CampaignView.Active(
                    active.campaignId(),
                    active.hero(),
                    active.date(),
                    active.opportunityCounter(),
                    active.resources(),
                    active.facilityCount(),
                    active.storyGrade(),
                    active.elapsedHours(),
                    active.lastCommandElapsedHours(),
                    active.owedHourPending(),
                    active.knownBodies(),
                    active.localForces(),
                    new PendingNoticeView.None(),
                    ecoWithMsgs);

            var msgCanvas = new IndexedCanvas();
            var msgDac = new VgaDac();
            StarMapMessagesAndCreditsRenderer.renderMessagesLog(
                    msgCanvas, msgDac, app.mediaRoles(), admitted, catalogue, charset, activeMsgs, app.uiState());

            List<String> expectedWrapped = DesktopResearchAndLogTextCatalogue.formatMessageLogLines(
                    app.mediaRoles(), admitted, catalogue, line2);
            assertThat(expectedWrapped).hasSizeGreaterThanOrEqualTo(2);
            int row = 0;
            for (String wLine : expectedWrapped) {
                verifyCanvasTextBoxAgainstReference(
                        msgCanvas, charsetRef, cols, pitchX, 10, 57 + (row * 9), 50, wLine, 0xFC);
                row++;
            }
            verifyCanvasTextBoxAgainstReference(
                    msgCanvas,
                    charsetRef,
                    cols,
                    pitchX,
                    10,
                    57 + (row * 9),
                    50,
                    "2927-8-14: Manufactured unit: Satellite",
                    0xF9);

            app.uiState().survey().setResearchSelectedSlot(4);
            var researchProjects = eco.research().projects().stream()
                    .map(p -> "satellite-carrier".equals(p.inventionId())
                            ? new ResearchView.ResearchProjectView(
                                    p.inventionId(), ResearchKnowledge.AVAILABLE, 10_000, 10_000, 0)
                            : p)
                    .toList();
            var resView = new ResearchView("", 0, true, true, false, 0, 9, researchProjects);
            var activeResearch = new CampaignView.Active(
                    active.campaignId(),
                    active.hero(),
                    active.date(),
                    active.opportunityCounter(),
                    active.resources(),
                    active.facilityCount(),
                    active.storyGrade(),
                    active.elapsedHours(),
                    active.lastCommandElapsedHours(),
                    active.owedHourPending(),
                    active.knownBodies(),
                    active.localForces(),
                    new PendingNoticeView.None(),
                    ColonyEconomyView.builder()
                            .selectedBodyId(eco.selectedBodyId())
                            .terminalHomeLoss(eco.terminalHomeLoss())
                            .treasuryCarry(eco.treasuryCarry())
                            .bodies(eco.bodies())
                            .facilities(eco.facilities())
                            .personnel(eco.personnel())
                            .spaceLocal(eco.spaceLocal())
                            .homeItemStock(eco.homeItemStock())
                            .research(resView)
                            .manufacturing(eco.manufacturing())
                            .recon(eco.recon())
                            .messages(eco.messages())
                            .build());
            var resCanvas = new IndexedCanvas();
            var resDac = new VgaDac();
            IndexedPicture iconMain = app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.ICON_MAIN);
            IndexedPicture textPic = app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.TEXT);
            resDac.initialiseSharedChrome(iconMain, textPic);
            int[] protectedChromeRgb = new int[VgaDac.CHROME_PROTECTED_END + 1];
            for (int i = 0; i <= VgaDac.CHROME_PROTECTED_END; i++) {
                protectedChromeRgb[i] = resDac.packedRgb24(i);
            }
            ResearchAndManufacturingRenderer.renderResearch(
                    resCanvas, resDac, app.mediaRoles(), admitted, catalogue, charset, activeResearch, app.uiState());
            verifyCanvasTextBoxAgainstReference(resCanvas, charsetRef, cols, pitchX, 200, 88, 16, "Sat.carrier", 0xF9);

            // Verify bottom-bar "Phisics:" typo is patched to "Physics:" with matching contrast and preserved chrome.
            IndexedPicture rawResearch = app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.RESEARCH);
            assertThat(Math.abs(resDac.luma(0x60) - resDac.luma(0x40))).isGreaterThanOrEqualTo(40);
            for (int i = 0; i <= VgaDac.CHROME_PROTECTED_END; i++) {
                assertThat(resDac.packedRgb24(i)).isEqualTo(protectedChromeRgb[i]);
            }
            int yOrd = CANONICAL_GLYPHS.indexOf('y');
            int ySrcX = (yOrd % cols) * pitchX;
            int ySrcY = (yOrd / cols) * 8;
            int diffCountInPatchedCell = 0;
            for (int r = 0; r < 8; r++) {
                for (int c = 0; c < 6; c++) {
                    int expected = switch (charsetRef.pixelAt(ySrcX + c, ySrcY + r)) {
                        case 1 -> 0x60;
                        case 2 -> 0x61;
                        default -> 0x40;
                    };
                    int actual = resCanvas.pixelAt(163 + c, 188 + r) & 0xFF;
                    assertThat(actual).isEqualTo(expected);
                    int rawRes = (rawResearch.indexAt(163 + c, 188 - 49 + r) + 0x40) & 0xFF;
                    if (actual != rawRes) {
                        diffCountInPatchedCell++;
                    }
                }
            }
            assertThat(diffCountInPatchedCell).isPositive();
            // Adjacent 'P','h' and 's','i','c','s',':' columns remain true to RESEARCH.PIC.
            for (int r = 0; r < 8; r++) {
                for (int c = 151; c < 163; c++) {
                    assertThat(resCanvas.pixelAt(c, 188 + r) & 0xFF)
                            .isEqualTo((rawResearch.indexAt(c, 188 - 49 + r) + 0x40) & 0xFF);
                }
                for (int c = 169; c < 199; c++) {
                    assertThat(resCanvas.pixelAt(c, 188 + r) & 0xFF)
                            .isEqualTo((rawResearch.indexAt(c, 188 - 49 + r) + 0x40) & 0xFF);
                }
            }
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName("Command Room Info-Buy door renders MAINA1.PIC frames beneath the hired Pilot MAINFACE.PIC portrait")
    void commandRoomInfoBuyDoorRendersMainA1BeneathHiredPilotPortrait(
            String editionName,
            Path mediaDir,
            boolean unusedExpectCdCharset,
            int unusedExpectedCharsetBytes,
            @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults()
                .withMediaDirectory(mediaDir)
                .withAudio(AudioPreferences.builder()
                        .musicVolume(0)
                        .effectsVolume(0)
                        .muted(true)
                        .build());
        var session = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);
            var personnel = ((CampaignView.Active) session.projection().campaign())
                    .economy()
                    .personnel();
            String affordablePilotId = personnel.candidates().stream()
                    .filter(c -> c.role() == StaffRole.PILOT && c.hireCost() <= 10_000)
                    .map(PersonnelView.CandidateView::id)
                    .findFirst()
                    .orElseThrow();
            hireCandidate(session, affordablePilotId);

            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            IndexedPicture mainA1 = app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.MAINA1);
            ReferencePic mainFaceRef = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("GRAFIKA/MAINFACE.PIC").orElseThrow()));

            // Click Info-Buy console (285, 75), advance 12 ticks -> frame 3 (of 0..5).
            clickScene(app, 285, 75);
            for (int t = 0; t < 12; t++) {
                app.stepAnimationFrameForTesting();
            }
            movePointer(app, 0, 199);
            app.renderCpuFrameForTesting();
            IndexedCanvas canvas = app.presenter().canvas();

            // Non-occluded door strip at x = 296..318, y = 60..190 matches MAINA1 frame 3.
            int frameSrcX = 3 * 47;
            for (int dy = 3; dy < 130; dy += 5) {
                for (int dx = 23; dx < 45; dx += 5) {
                    int expected = (mainA1.indexAt(frameSrcX + dx, dy) + 0x40) & 0xFF;
                    assertThat(canvas.pixelAt(273 + dx, 57 + dy)).isEqualTo(expected);
                }
            }

            // Where rank-1 Pilot sprite (MAINFACE at (152, 1), dest (245, 103), 50x97) overlaps door x=273..294,
            // Pilot stays on top.
            int pilotFrontChecked = 0;
            for (int r = 0; r < 60; r++) {
                for (int c = 28; c < 50; c++) {
                    int px = (mainFaceRef.pixelAt(152 + c, 1 + r) + 0x40) & 0xFF;
                    if (px != 0x40) {
                        assertThat(canvas.pixelAt(245 + c, 103 + r)).isEqualTo(px);
                        pilotFrontChecked++;
                    }
                }
            }
            assertThat(pilotFrontChecked).isGreaterThan(100);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Star Map enforces (160,124) Z-occlusion, Amnesty orbit radii & scaling, HATTER4 owner insignia, and empty-orbit badges")
    void starMapRendersExactOrbitOcclusionOwnerInsigniaAndEmptyOrbitBadges(@TempDir Path tempDir) throws IOException {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults()
                .withMediaDirectory(floppyDir)
                .withAudio(AudioPreferences.builder()
                        .musicVolume(0)
                        .effectsVolume(0)
                        .muted(true)
                        .build());
        var session = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenStarMap()));
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            ReferencePic hatter1Ref = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("PLANETS/HATTER1.PIC").orElseThrow()));
            ReferencePic hatter2Ref = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("PLANETS/HATTER2.PIC").orElseThrow()));
            ReferencePic hatter3Ref = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("PLANETS/HATTER3.PIC").orElseThrow()));
            ReferencePic hatter4Ref = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("PLANETS/HATTER4.PIC").orElseThrow()));
            ReferencePic napr1Ref = decodeReferencePic(MediaAdmission.readVerifiedBytes(
                    admitted, admitted.findMember("PLANETS/NAPR1.PIC").orElseThrow()));
            IndexedCanvas canvas = app.presenter().canvas();
            VgaDac dac = app.presenter().dac();

            // Reveal Amnesty 1 (amnesty.p1) + Klatoo (amnesty.p2) alongside New Earth on a cloned active view so
            // we can verify Amnesty 1 crossing directly behind & in front of the Sun at y in [95..150].
            CampaignView.Active baseActive =
                    (CampaignView.Active) session.projection().campaign();
            var knownWithInner = List.of(
                    new KnownBodyView("amnesty.p1", "amnesty", "Amnesty 1", false, 0, false, false),
                    new KnownBodyView("amnesty.p2", "amnesty", "Klatoo", false, 0, false, false),
                    new KnownBodyView("amnesty.p2.m1", "amnesty", "Klatoo I", false, 0, false, false),
                    new KnownBodyView("amnesty.p2.m2", "amnesty", "Klatoo II", false, 0, false, false),
                    new KnownBodyView("amnesty.p5", "amnesty", "New Earth", true, 100, true, true),
                    new KnownBodyView("amnesty.p5.m1", "amnesty", "Apollo", false, 0, false, false));
            var syntheticActive = new CampaignView.Active(
                    baseActive.campaignId(),
                    baseActive.hero(),
                    baseActive.date(),
                    baseActive.opportunityCounter(),
                    baseActive.resources(),
                    baseActive.facilityCount(),
                    baseActive.storyGrade(),
                    baseActive.elapsedHours(),
                    baseActive.lastCommandElapsedHours(),
                    baseActive.owedHourPending(),
                    knownWithInner,
                    baseActive.localForces(),
                    baseActive.pendingNotice(),
                    baseActive.economy());

            SurveyUiState survey = app.uiState().survey();
            survey.setStarMapZoomedBodyId("");
            boolean verifiedBehindSun = false;
            boolean verifiedInFrontOfSun = false;
            boolean sawMidPlanetSize = false;
            for (int tick = 0; tick < 800 && !(verifiedBehindSun && verifiedInFrontOfSun && sawMidPlanetSize); tick++) {
                survey.advanceOneTick(false, false, true);
                List<SurveyScreenHotspots.StarMapBodyPlacement> placements =
                        StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(catalogue, syntheticActive, survey);
                SurveyScreenHotspots.StarMapBodyPlacement p1 = placements.stream()
                        .filter(p -> "amnesty.p1".equals(p.bodyId()))
                        .findFirst()
                        .orElseThrow();
                if (p1.size() > 16 && p1.size() < 32) {
                    sawMidPlanetSize = true;
                }
                int centreX = p1.x() + (p1.size() / 2);
                int centreY = p1.y() + (p1.size() / 2);
                // Check Amnesty 1 passing directly behind star (y in 98..112, rawY < 124, overlapping sun x in
                // 140..180)
                if (!verifiedBehindSun && centreX >= 145 && centreX <= 175 && centreY >= 98 && centreY <= 114) {
                    assertThat(p1.farPass()).isTrue();
                    StarMapMessagesAndCreditsRenderer.renderStarMap(
                            canvas, dac, app.mediaRoles(), admitted, catalogue, syntheticActive, app.uiState());
                    int opaqueSunOverPlanet = 0;
                    for (int dy = 0; dy < p1.size(); dy++) {
                        for (int dx = 0; dx < p1.size(); dx++) {
                            int cx = p1.x() + dx;
                            int cy = p1.y() + dy;
                            if (cx >= 128 && cx < 192 && cy >= 92 && cy < 156) {
                                int sunPx = (napr1Ref.pixelAt(cx - 128, 1 + (cy - 92)) + 0x80) & 0xFF;
                                if (sunPx != 0x80) {
                                    assertThat(canvas.pixelAt(cx, cy)).isEqualTo(sunPx);
                                    opaqueSunOverPlanet++;
                                }
                            }
                        }
                    }
                    assertThat(opaqueSunOverPlanet).isGreaterThan(30);
                    verifiedBehindSun = true;
                }
                if (!verifiedInFrontOfSun && centreX >= 145 && centreX <= 175 && centreY >= 132 && centreY <= 148) {
                    assertThat(p1.farPass()).isFalse();
                    StarMapMessagesAndCreditsRenderer.renderStarMap(
                            canvas, dac, app.mediaRoles(), admitted, catalogue, syntheticActive, app.uiState());
                    verifyStarSpriteMatchesReference(canvas, hatter1Ref, napr1Ref, placements);
                    verifiedInFrontOfSun = true;
                }
            }
            assertThat(verifiedBehindSun).isTrue();
            assertThat(verifiedInFrontOfSun).isTrue();
            assertThat(sawMidPlanetSize).isTrue();

            // Verify zoomed New Earth: no false square at (144,137), HATTER4 owner mark at (144,108), clean HATTER2
            // right
            // panel
            survey.setStarMapZoomedBodyId("amnesty.p5");
            StarMapMessagesAndCreditsRenderer.renderStarMap(
                    canvas, dac, app.mediaRoles(), admitted, catalogue, syntheticActive, app.uiState());
            boolean matchesBogusSquare = true;
            for (int r = 0; r < 7; r++) {
                for (int c = 0; c < 7; c++) {
                    int sq = (hatter3Ref.pixelAt(8 + c, 39 + r) + 0x40) & 0xFF;
                    if (sq != 0x40 && canvas.pixelAt(144 + c, 137 + r) != sq) {
                        matchesBogusSquare = false;
                    }
                }
            }
            assertThat(matchesBogusSquare).isFalse();
            assertRectMatchesReference(canvas, hatter2Ref, 270, 54, 33, 9, 0, 49, 0x40);

            // Verify zoomed unvisited body (Klatoo, !owned, infoLevel == 0) draws HATTER4 (194,18,33,9) at (270,54)
            survey.setStarMapZoomedBodyId("amnesty.p2");
            StarMapMessagesAndCreditsRenderer.renderStarMap(
                    canvas, dac, app.mediaRoles(), admitted, catalogue, syntheticActive, app.uiState());
            verifyKeyedSpritePixelsMatchReference(canvas, hatter2Ref, hatter4Ref, 194, 18, 33, 9, 270, 54);

            // Verify zoomed visited empty body (Klatoo surveyed, infoLevel == 20) draws HATTER4 (194,28,33,9) at
            // (270,54)
            var visitedEmptyKnown = List.of(
                    new KnownBodyView("amnesty.p2", "amnesty", "Klatoo", true, 20, false, true),
                    new KnownBodyView("amnesty.p5", "amnesty", "New Earth", true, 100, true, true));
            var visitedEmptyActive = new CampaignView.Active(
                    baseActive.campaignId(),
                    baseActive.hero(),
                    baseActive.date(),
                    baseActive.opportunityCounter(),
                    baseActive.resources(),
                    baseActive.facilityCount(),
                    baseActive.storyGrade(),
                    baseActive.elapsedHours(),
                    baseActive.lastCommandElapsedHours(),
                    baseActive.owedHourPending(),
                    visitedEmptyKnown,
                    baseActive.localForces(),
                    baseActive.pendingNotice(),
                    baseActive.economy());
            StarMapMessagesAndCreditsRenderer.renderStarMap(
                    canvas, dac, app.mediaRoles(), admitted, catalogue, visitedEmptyActive, app.uiState());
            verifyKeyedSpritePixelsMatchReference(canvas, hatter2Ref, hatter4Ref, 194, 28, 33, 9, 270, 54);
        } finally {
            app.dispose();
        }
    }

    private static void completeHireAcceptance(DesktopApplication app) {
        for (int i = 0; i < app.uiState().hireAcceptanceFrames(); i++) {
            app.stepAnimationFrameForTesting();
        }
    }
}
