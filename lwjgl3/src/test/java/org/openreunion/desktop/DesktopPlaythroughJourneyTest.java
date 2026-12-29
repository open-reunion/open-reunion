package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.badlogic.gdx.Input;
import com.badlogic.gdx.audio.AudioDevice;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.platform.NativeDirectoryChooser;
import org.openreunion.headless.HeadlessCommandRunner;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.ParsedJsonObject;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.CommandRoomAnimAsset;
import org.openreunion.media.asset.PlanetPictureAsset;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.model.DiscoveryRoute;
import org.openreunion.model.HeroId;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignDiagnostics;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.KnownBodyView;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.ManufacturingView.ManufacturingEntryView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.geometry.ViewportPoint;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.screen.survey.SurveyScreenHotspots;

/**
 * Dual-edition Tier-1 desktop UI, audio, text, modal, and keyboard-vs-pointer equivalence journeys covering
 * operator-reported workflows and edge contracts without requiring live Wayland windows.
 */
class DesktopPlaythroughJourneyTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final NewGameSeed STANDARD_SEED = NewGameSeedLoader.loadStandard(CATALOGUE);

    @TempDir
    Path tempDir;

    static Stream<Arguments> localEditions() {
        return DesktopMediaSupport.localMediaEditions().stream()
                .map(args -> Arguments.of(args.get()[0], args.get()[1], args.get()[2], args.get()[3]));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localEditions")
    @DisplayName(
            "Tier-1 UI playthrough verifies Research, MAINA1 door, Info-Buy, Star Map occlusion, SZATELIT, Messages, and Discovery")
    void tier1UiPlaythroughCoversCoreVisualTextAndModalJourneys(
            String edition, Path mediaDir, boolean expectCdCharset, int expectedCharsetBytes) throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(edition, mediaDir);
        Path runDir = tempDir.resolve(slug(edition) + "-ui");
        Path savesDir = runDir.resolve("saves");
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff())
                .withMediaDirectory(mediaDir);
        NewGameSeed stockedSeed = loadSeedWithHomeOres(120_000, new StartingHomeOres(100, 100, 100, 100, 10, 10));
        PlaySession session = PlaySession.forMediaTesting(
                CATALOGUE, stockedSeed, prefs, MediaManifestLoader.loadDefault(), 101L, new FileSaveStorage(savesDir));
        DesktopApplication app = createAudioEnabledApp(session, prefs);
        try {
            // Entry -> New Game -> Hero 1 -> Command Room (Track 1 active).
            clickScene(app, 160, 62);
            clickLogicalPoint(app, 794.0, 601.0);
            clickScene(app, 240, 100);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(app.audioController().activeTrackNumber()).isEqualTo(1);
            assertThat(app.audioController().isPlayingMusic()).isTrue();
            clickScene(app, 160, 100);
            assertThat(app.uiState().heroConfirmationSplash()).isNull();

            // Verify edition-specific CHARSET1.PIC admission & layout, and empty MESSAGES_LOG before events.
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            assertThat(admitted.findMember("GRAFIKA/CHARSET1.PIC").orElseThrow().sizeBytes())
                    .isEqualTo(expectedCharsetBytes);
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);
            assertThat(charset.compactCdLayout()).isEqualTo(expectCdCharset);

            ensureCommandRoomToolbarPage(app, 0);
            clickScene(app, 264, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.MESSAGES_LOG);
            app.renderCpuFrameForTesting();
            IndexedCanvas canvas = app.presenter().canvas();
            assertThat(regionContainsIndex(canvas, 10, 48, 300, 8, 0xFC)).isFalse();
            assertThat(regionContainsIndex(canvas, 10, 48, 300, 8, 0xF9)).isFalse();
            clickScene(app, 24, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

            // Invention labels & Research-Design Miner Droid + INTRO2 spin pause while Developer is on course.
            assertThat(DesktopResearchAndLogTextCatalogue.inventionResearchName(CATALOGUE, "satellite-carrier"))
                    .isEqualTo("Sat.carrier");
            assertThat(DesktopResearchAndLogTextCatalogue.readInventionText(app.mediaRoles(), admitted, 4)
                            .title())
                    .isEqualTo("S. D. V.");

            // Hire Thomas Dempsey via Commanders page 2, verify portrait outline & bio/reply pixels, then start Miner
            // Droid.
            clickScene(app, 304, 16);
            clickScene(app, 24, 16);
            clickScene(app, 216, 16);
            clickScene(app, 159, 104);
            app.renderCpuFrameForTesting();
            app.uiState().completeTypewriter();
            app.renderCpuFrameForTesting();
            assertThat(canvas.pixelAt(109, 49) & 0xFF).isEqualTo(0xE9);
            assertThat(canvas.pixelAt(4, 49) & 0xFF).isEqualTo(0xE8);
            assertThat(regionContainsIndex(canvas, 10, 164, 300, 8, 0xFA)
                            || regionContainsIndex(canvas, 10, 164, 300, 8, 0xFB))
                    .isTrue();
            var thomasDempsey = active(app).economy().personnel().candidates().stream()
                    .filter(c -> "thomas-dempsey".equals(c.id()))
                    .findFirst()
                    .orElseThrow();
            String personnelLine0 = app.uiState().hireStatusReply().isEmpty()
                    ? DesktopDialogueTextCatalogue.formatCandidateBioLines(
                                    app.mediaRoles(),
                                    admitted,
                                    active(app).economy().personnel(),
                                    thomasDempsey)
                            .getFirst()
                    : app.uiState().hireStatusReply();
            assertThat(personnelLine0).isNotBlank();
            assertCanvasTextAt(
                    canvas,
                    charset,
                    10,
                    164,
                    50,
                    personnelLine0.length() > 50 ? personnelLine0.substring(0, 50) : personnelLine0,
                    0xF9);

            clickScene(app, 264, 16);
            completeHireAcceptance(app);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

            clickScene(app, 60, 145);
            clickScene(app, 160, 132);
            assertThat(app.uiState().advisorMenuIndex()).isEqualTo(3);
            movePointerScene(app, 190, 104);
            app.renderCpuFrameForTesting();
            assertCanvasTextAt(canvas, charset, 112, 102, 7, "Physics", 0xFC);
            movePointerScene(app, 1, 180);
            app.renderCpuFrameForTesting();
            assertCanvasTextAt(canvas, charset, 112, 102, 7, "Physics", 0xF9);
            clickScene(app, 24, 16);
            clickScene(app, 60, 100);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.RESEARCH);
            clickResearchSlot(app, "miner-droid");
            assertThat(active(app).economy().research().activeInventionId()).isEqualTo("miner-droid");

            assertDrawer(app, 32, 30, true);
            for (int tick = 0; tick < 46; tick++) {
                assertTile(app, 32, 40 + tick % 45 / 5);
                app.stepAnimationFrameForTesting();
            }
            clickResearchSlot(app, "satellite");
            assertDrawer(app, 32, 30, false);
            assertDrawer(app, 64, 10, true);
            clickResearchSlot(app, "satellite");
            assertDrawer(app, 64, 10, false);
            assertTile(app, 64, 10);
            clickResearchSlot(app, "miner-droid");
            assertDrawer(app, 32, 30, true);

            // Spin advances when developer is available.
            movePointerScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            // Verify patched Research bottom-bar label "Physics:" (replacing baked "Phisics:" typo) on live canvas.
            CharsetGlyphSheet.GlyphRegion glyphY = charset.glyphRegionFor('y');
            for (int row = 0; row < CharsetGlyphSheet.GLYPH_HEIGHT; row++) {
                for (int col = 0; col < CharsetGlyphSheet.GLYPH_WIDTH; col++) {
                    int rawPx = charset.rawPixelAt(glyphY.srcX() + col, glyphY.srcY() + row);
                    int expectedColour = switch (rawPx) {
                        case 1 -> 0x60;
                        case 2 -> 0x61;
                        default -> 0x40;
                    };
                    assertThat(canvas.pixelAt(163 + col, 188 + row) & 0xFF).isEqualTo(expectedColour);
                }
            }
            int initialSpin = app.uiState().survey().researchSpinFrameIndex();
            boolean spinMoved = false;
            for (int f = 0; f < 40; f++) {
                app.stepAnimationFrameForTesting();
                if (app.uiState().survey().researchSpinFrameIndex() != initialSpin) {
                    spinMoved = true;
                    break;
                }
            }
            assertThat(spinMoved).isTrue();

            // Complete Miner Droid, verify live modal pixels without placeholder text, click to acknowledge.
            advanceUiUntil(
                    app,
                    30,
                    a -> a.pendingNotice() instanceof PendingNoticeView.ResearchCompleted rc
                            && "miner-droid".equals(rc.inventionId()),
                    n -> n instanceof PendingNoticeView.ResearchCompleted rc && "miner-droid".equals(rc.inventionId()));
            assertThat(DesktopModalRenderer.hasBlockingModal(app.uiState(), session.projection()))
                    .isTrue();
            app.renderCpuFrameForTesting();
            String minerModalText = "The Miner droid is ready for production.";
            assertThat(minerModalText).doesNotContainIgnoringCase("hello");
            int minerBoxX0 = 160 - ((minerModalText.length() * 6) / 2);
            int minerBoxY0 = 124 - (9 / 2);
            assertThat(canvas.pixelAt(minerBoxX0 - 3, minerBoxY0 - 3) & 0xFF).isEqualTo(0x04);
            assertThat(canvas.pixelAt(minerBoxX0 - 2, minerBoxY0 - 2) & 0xFF).isEqualTo(0x02);
            assertCanvasTextAt(
                    canvas, charset, minerBoxX0, minerBoxY0 + 1, minerModalText.length(), minerModalText, 0xF9);
            clickScene(app, 160, 120);
            assertThat(findResearch(active(app), "miner-droid").knowledge()).isEqualTo(ResearchKnowledge.DONE);
            assertTile(app, 32, 29);

            // Start Satellite, verify 14% rendered progress pixels, send Developer on course, verify spin freezes.
            clickResearchSlot(app, "satellite");
            assertDrawer(app, 64, 10, true);
            advanceUiUntil(app, 4, a -> findResearch(a, "satellite").remainingWork() < 10_000, _ -> false);
            assertThat(findResearch(active(app), "satellite").completedPercent())
                    .isEqualTo(14);
            app.renderCpuFrameForTesting();
            assertCanvasTextAt(canvas, charset, 190, 112, 18, "Completed: 14%", 0xF9);
            clickResearchSlot(app, "miner-droid");
            assertCompletedInspection(app, 32);
            assertTile(app, 64, 44);
            app.dispatchFromUi(new GameCommand.OpenPersonnel());
            app.dispatchFromUi(new GameCommand.RequestCourseQuote(StaffRole.DEVELOPER, 1));
            app.dispatchFromUi(new GameCommand.ConfirmCourseQuote());
            app.dispatchFromUi(new GameCommand.OpenResearch());
            assertThat(active(app).economy().research().developerAvailable()).isFalse();
            app.renderCpuFrameForTesting();
            int frozenSpin = app.uiState().survey().researchSpinFrameIndex();
            for (int f = 0; f < 12; f++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().survey().researchSpinFrameIndex()).isEqualTo(frozenSpin);

            // Wait in the Command Room for the Developer's return.
            clickScene(app, 24, 16);
            advanceUiUntil(app, 400, _ -> false, PendingNoticeView.CourseCompleted.class::isInstance);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(active(app).pendingNotice()).isInstanceOf(PendingNoticeView.CourseCompleted.class);
            app.renderCpuFrameForTesting();
            assertThat(canvas.pixelAt(19, 117) & 0xFF).isEqualTo(0x04);
            assertThat(canvas.pixelAt(300, 131) & 0xFF).isEqualTo(0x04);
            assertCanvasTextAt(canvas, charset, 22, 121, 46, "Your advisor has returned from the university.", 0xF9);
            clickScene(app, 160, 120);
            assertThat(active(app).economy().research().developerAvailable()).isTrue();
            app.dispatchFromUi(new GameCommand.OpenResearch());

            // Finish Satellite research.
            advanceUiUntil(
                    app,
                    400,
                    a -> findResearch(a, "satellite").knowledge() == ResearchKnowledge.DONE
                            && a.pendingNotice() instanceof PendingNoticeView.None,
                    _ -> false);
            clickScene(app, 24, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

            // Command Room Info-Buy door lockout (MAINA1.PIC, 24 ticks) + VEC/Pic/Select + Buy editor pixel diffs.
            app.audioController().clearSfxHistoryForTesting();
            pressAndReleaseScene(app, 285, 75);
            assertThat(app.uiState().commandRoomDoor()).isEqualTo(DesktopUiState.CommandRoomDoor.INFO_BUY);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("door2");
            for (int tick = 0;
                    tick < 23 && session.projection().activeScreen() == NavigationScreen.COMMAND_ROOM;
                    tick++) {
                assertThat(app.uiState().commandRoomDoor()).isEqualTo(DesktopUiState.CommandRoomDoor.INFO_BUY);
                app.stepAnimationFrameForTesting();
            }
            for (int tick = 0;
                    tick < 10 && session.projection().activeScreen() == NavigationScreen.COMMAND_ROOM;
                    tick++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.INFO_BUY);
            assertThat(app.uiState().commandRoomDoor()).isEqualTo(DesktopUiState.CommandRoomDoor.NONE);

            app.renderCpuFrameForTesting();
            int[] infoVecBaseline = snapshotCanvasRect(canvas, 0, 49, 320, 151);

            clickScene(app, 220, 110);
            assertThat(app.uiState().survey().isInfoBuyShowPicture()).isTrue();
            app.renderCpuFrameForTesting();
            int[] infoPicSnapshot = snapshotCanvasRect(canvas, 0, 49, 320, 151);
            assertThat(countRectDiffs(infoVecBaseline, infoPicSnapshot)).isGreaterThan(100);

            clickScene(app, 220, 110);
            assertThat(app.uiState().survey().isInfoBuyShowPicture()).isFalse();
            clickScene(app, 60, 110);
            assertThat(app.uiState().survey().isInfoBuyListMode()).isTrue();
            app.renderCpuFrameForTesting();
            int[] infoListSnapshot = snapshotCanvasRect(canvas, 0, 49, 320, 151);
            assertThat(countRectDiffs(infoVecBaseline, infoListSnapshot)).isGreaterThan(100);

            clickScene(app, 168, 16);
            assertThat(app.uiState().survey().isInfoBuyListMode()).isFalse();

            // Select Satellite recipe on Info-Buy and confirm 1 unit.
            List<ManufacturingEntryView> unlocked =
                    SurveyUiState.unlockedEntries(active(app).economy());
            for (int step = 0; step < unlocked.size() && !"satellite".equals(selectedInfoBuyRecipeId(app)); step++) {
                clickScene(app, 264, 16);
            }
            for (int step = 0; step < unlocked.size() && !"satellite".equals(selectedInfoBuyRecipeId(app)); step++) {
                clickScene(app, 216, 16);
            }
            assertThat(selectedInfoBuyRecipeId(app)).isEqualTo("satellite");
            app.renderCpuFrameForTesting();
            int[] satInfoBaseline = snapshotCanvasRect(canvas, 0, 49, 320, 151);
            clickScene(app, 120, 16);
            assertThat(active(app).economy().manufacturing().editor())
                    .isInstanceOf(ActiveManufacturingEditorView.Open.class);
            app.renderCpuFrameForTesting();
            int[] satEditorSnapshot = snapshotCanvasRect(canvas, 0, 49, 320, 151);
            assertThat(countRectDiffs(satInfoBaseline, satEditorSnapshot)).isGreaterThan(100);

            // Keyboard shortcut lockout while Buy Quantity Editor is open.
            app.processKeyDown(Input.Keys.F2, false);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.INFO_BUY);

            clickScene(app, 72, 16);
            clickScene(app, 216, 16);
            assertThat(active(app).economy().manufacturing().editor())
                    .isInstanceOf(ActiveManufacturingEditorView.None.class);
            assertThat(findMfg(active(app), "satellite").pieceWork()).isEqualTo(50);

            advanceUiUntil(app, 10, a -> a.economy().homeItemStock().getOrDefault("satellite", 0) >= 1, _ -> false);

            // Return to Command Room -> verify PLANET MAIN opens New Earth COLONY_SURFACE, then Star Map.
            clickScene(app, 24, 16);
            ensureCommandRoomToolbarPage(app, 0);
            clickScene(app, 216, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);
            assertThat(active(app).economy().selectedBodyId()).isEqualTo("amnesty.p5");
            clickScene(app, 120, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_INFO);
            assertThat(active(app).economy().selectedBodyId()).isEqualTo("amnesty.p5");
            clickScene(app, 24, 16);

            // Star Map: sun occlusion (160,124), zoomed New Earth badge, right-click Apollo, SZATELIT launch animation.
            ensureCommandRoomToolbarPage(app, 0);
            clickScene(app, 168, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
            verifySunOcclusionBehindAndInFront(app, admitted);

            int[] newEarthPt = locateStarMapBody(app, "amnesty.p5");
            clickScene(app, newEarthPt[0], newEarthPt[1]);
            assertThat(app.uiState().survey().starMapZoomedBodyId()).isEqualTo("amnesty.p5");
            app.renderCpuFrameForTesting();

            clickScene(app, 72, 16);
            assertThat(app.uiState().survey().starMapZoomedBodyId()).isEmpty();
            newEarthPt = locateStarMapBody(app, "amnesty.p5");
            clickScene(app, newEarthPt[0], newEarthPt[1]);
            assertThat(app.uiState().survey().starMapZoomedBodyId()).isEqualTo("amnesty.p5");
            int[] apolloPt = locateStarMapBody(app, "amnesty.p5.m1");
            rightClickScene(app, apolloPt[0], apolloPt[1]);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_INFO);
            assertThat(active(app).economy().selectedBodyId()).isEqualTo("amnesty.p5.m1");
            app.renderCpuFrameForTesting();
            int[] apolloUnknownPreview = snapshotCanvasRect(canvas, 2, 147, 92, 51);
            for (int k = 0; k < 6; k++) {
                assertCanvasTextAt(canvas, charset, 160, 149 + (k * 8), 3, "???", 0xF9);
            }

            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, 168, 16);
            assertThat(app.uiState().survey().isSatelliteAnimActive()).isTrue();
            assertThat(app.audioController().sfxHistoryForTesting()).contains("sat1");
            int initialSatStep = app.uiState().survey().satelliteAnimStep();
            app.renderCpuFrameForTesting();
            int[] satFrameBefore = snapshotCanvasRect(canvas, 0, 49, 320, 151);
            app.stepAnimationFrameForTesting();
            app.stepAnimationFrameForTesting();
            assertThat(app.uiState().survey().satelliteAnimStep()).isEqualTo(initialSatStep + 1);
            app.renderCpuFrameForTesting();
            int[] satFrameAfter = snapshotCanvasRect(canvas, 0, 49, 320, 151);
            assertThat(countRectDiffs(satFrameBefore, satFrameAfter)).isGreaterThan(50);
            clickScene(app, 160, 100);
            assertThat(app.uiState().survey().isSatelliteAnimActive()).isFalse();

            // Messages Log: Info 10 MINING_READY -> Apollo preview & ore reveal -> TEXT/MESSAGE.TXT -> 0xFC->0xF9 ->
            // load reset.
            advanceUiUntil(
                    app,
                    160,
                    a -> findKnownBody(a, "amnesty.p5.m1").infoLevel() >= 10
                            && a.pendingNotice() instanceof PendingNoticeView.ReconNotice rn
                            && "amnesty.p5.m1".equals(rn.bodyId()),
                    n -> n instanceof PendingNoticeView.ReconNotice rn && "amnesty.p5.m1".equals(rn.bodyId()));
            clickScene(app, 160, 120);
            assertThat(findKnownBody(active(app), "amnesty.p5.m1").infoLevel()).isGreaterThanOrEqualTo(10);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_INFO);
            app.renderCpuFrameForTesting();
            int[] apolloKnownPreview = snapshotCanvasRect(canvas, 2, 147, 92, 51);
            assertThat(countRectDiffs(apolloUnknownPreview, apolloKnownPreview)).isGreaterThan(100);
            for (int k = 0; k < 6; k++) {
                int y = 149 + (k * 8);
                assertThat(matchesCanvasTextAt(canvas, charset, 160, y, 3, "???", 0xF9))
                        .isFalse();
                assertThat(matchesCanvasTextAt(canvas, charset, 160, y, 3, "YES", 0xF9)
                                || matchesCanvasTextAt(canvas, charset, 160, y, 3, "NO ", 0xF9))
                        .isTrue();
            }

            clickScene(app, 24, 16);
            ensureCommandRoomToolbarPage(app, 0);
            clickScene(app, 264, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.MESSAGES_LOG);

            List<String> formattedLogLines = new ArrayList<>();
            for (var msg : active(app).economy().messages()) {
                List<String> wrapped = DesktopResearchAndLogTextCatalogue.formatMessageLogLines(
                        app.mediaRoles(), admitted, CATALOGUE, msg);
                assertThat(wrapped).allSatisfy(line -> assertThat(line.length()).isLessThanOrEqualTo(50));
                formattedLogLines.addAll(wrapped);
            }
            String joinedLog = String.join(" ", formattedLogLines);
            assertThat(joinedLog).doesNotContain("Message line ").contains("ores on the planet");

            app.renderCpuFrameForTesting();
            assertThat(regionContainsIndex(canvas, 10, 48, 300, 1, 0xFC)).isFalse();
            assertThat(regionContainsIndex(canvas, 10, 57, 300, 8, 0xFC)).isTrue();

            clickScene(app, 24, 16);
            ensureCommandRoomToolbarPage(app, 0);
            clickScene(app, 264, 16);
            app.renderCpuFrameForTesting();
            assertThat(regionContainsIndex(canvas, 10, 57, 300, 8, 0xFC)).isFalse();
            assertThat(regionContainsIndex(canvas, 10, 57, 300, 8, 0xF9)).isTrue();

            // Save slot 1, reload via CAMPAIGN_DISK, verify messages read history resets.
            assertThat(app.dispatchFromUi(new GameCommand.OpenCampaignDisk()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(app.dispatchFromUi(new GameCommand.RequestSave(1, "tier1-log-reset"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(app.dispatchFromUi(new GameCommand.OpenCampaignDisk()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(app.dispatchFromUi(new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(app.uiState().messagesReadCutoff(active(app).economy().messages()))
                    .isZero();
        } finally {
            app.dispose();
        }

        // Two-stage DiscoveryPrompt modal driven via UI entry (ANNOUNCEMENT + "message" SFX -> NAMING + rename).
        Path discSaves = runDir.resolve("disc-saves");
        PlaySession discSession = PlaySession.forMediaTesting(
                CATALOGUE,
                STANDARD_SEED,
                prefs,
                MediaManifestLoader.loadDefault(),
                59L,
                new FileSaveStorage(discSaves));
        DesktopApplication discApp = createAudioEnabledApp(discSession, prefs);
        try {
            clickScene(discApp, 160, 62);
            clickLogicalPoint(discApp, 794.0, 601.0);
            clickScene(discApp, 240, 100);
            clickScene(discApp, 160, 100);
            assertThat(discSession.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

            advanceHeadlessToDiscoveryPrompt(discSession, 6_500);
            PendingNoticeView.DiscoveryPrompt prompt =
                    (PendingNoticeView.DiscoveryPrompt) active(discApp).pendingNotice();
            String defaultName = prompt.currentName();
            AdmittedMediaSet discAdmitted = discSession.admittedMediaSet().orElseThrow();
            CharsetGlyphSheet discCharset = discApp.mediaRoles().readCharsetSheet(discAdmitted);

            discApp.audioController().clearSfxHistoryForTesting();
            discApp.renderCpuFrameForTesting();
            assertThat(discApp.uiState().discoveryModalStage())
                    .isEqualTo(DesktopUiState.DiscoveryModalStage.ANNOUNCEMENT);
            assertThat(discApp.audioController().sfxHistoryForTesting()).contains("message");
            IndexedCanvas discCanvas = discApp.presenter().canvas();
            List<String> stage1Lines = DesktopModalRenderer.formatDiscoveryAnnouncementLines(CATALOGUE, prompt);
            int stage1MaxW = stage1Lines.stream().mapToInt(String::length).max().orElse(1);
            int stage1X0 = 160 - ((stage1MaxW * 6) / 2);
            int stage1Y0 = 124 - ((stage1Lines.size() * 9) / 2);
            assertThat(discCanvas.pixelAt(stage1X0 - 3, stage1Y0 - 3) & 0xFF).isEqualTo(0x04);
            for (int i = 0; i < stage1Lines.size(); i++) {
                assertCanvasTextAt(
                        discCanvas,
                        discCharset,
                        stage1X0,
                        stage1Y0 + 1 + (i * 9),
                        stage1MaxW,
                        stage1Lines.get(i),
                        0xF9);
            }

            clickScene(discApp, 160, 120);
            assertThat(discApp.uiState().discoveryModalStage()).isEqualTo(DesktopUiState.DiscoveryModalStage.NAMING);
            assertThat(discApp.uiState().inlineEditorKind())
                    .isEqualTo(DesktopUiState.InlineEditorKind.DISCOVERY_PLANET_NAME);

            for (int i = 0; i < defaultName.length(); i++) {
                discApp.processKeyDown(Input.Keys.BACKSPACE, false);
            }
            for (char c : "NewApollo".toCharArray()) {
                discApp.processKeyTyped(c);
            }
            movePointerScene(discApp, 0, 199);
            discApp.renderCpuFrameForTesting();
            String discSystemName = DesktopWorldTextCatalogue.resolveSystemDisplayName(CATALOGUE, prompt.bodyId());
            String namingPrefix = " New planet name in " + discSystemName + " system? ";
            int stage2MaxW = namingPrefix.length() + 10;
            int stage2X0 = 160 - ((stage2MaxW * 6) / 2);
            int stage2Y0 = 124 - (27 / 2);
            int stage2LineY = stage2Y0 + 10;
            int stage2InputX = stage2X0 + (namingPrefix.length() * 6);
            assertThat(discCanvas.pixelAt(stage2X0 - 3, stage2Y0 - 3) & 0xFF).isEqualTo(0x04);
            assertCanvasTextAt(
                    discCanvas, discCharset, stage2X0, stage2LineY, namingPrefix.length(), namingPrefix, 0xF9);
            assertCanvasTextAt(discCanvas, discCharset, stage2InputX, stage2LineY, 9, "NewApollo", 0xFC);

            discApp.processKeyDown(Input.Keys.ENTER, false);
            assertThat(discApp.uiState().discoveryModalStage()).isEqualTo(DesktopUiState.DiscoveryModalStage.NONE);
            assertThat(findKnownBody(active(discApp), prompt.bodyId()).displayName())
                    .isEqualTo("NewApollo");

            // Route wire key "mental-radar" renders Stage 1 announcement cleanly.
            var radarPrompt = new PendingNoticeView.DiscoveryPrompt(
                    "disc-radar", "rigel.p2", DiscoveryRoute.MENTAL_RADAR, "Rigel 2");
            assertThat(String.join(
                            " ",
                            DesktopModalRenderer.formatNoticeModalLines(
                                    discApp.mediaRoles(), discAdmitted, CATALOGUE, radarPrompt)))
                    .isNotEmpty()
                    .doesNotContain("mental-radar");
        } finally {
            discApp.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localEditions")
    @DisplayName(
            "Tier-1 audio & feedback journey verifies Music Track 1/Track 2/Stop, Commanders voiceovers, kiiro typewriter, Space Local ambient, lamps, and Credits")
    void tier1AudioAndFeedbackJourneyCoversAllChannelsAndControls(
            String edition, Path mediaDir, boolean expectCdCharset, int expectedCharsetBytes) {
        OriginalMediaAssumptions.assumeMediaDir(edition, mediaDir);
        Path savesDir = tempDir.resolve(slug(edition) + "-audio-saves");
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff())
                .withMediaDirectory(mediaDir);
        PlaySession session = PlaySession.forMediaTesting(
                CATALOGUE,
                STANDARD_SEED,
                prefs,
                MediaManifestLoader.loadDefault(),
                303L,
                new FileSaveStorage(savesDir));
        DesktopApplication app = createAudioEnabledApp(session, prefs);
        try {
            assertThat(app.audioController().isBackendEnabled()).isTrue();
            assertThat(app.audioController().activeTrackNumber()).isZero();
            assertThat(app.audioController().activeMusicPath()).isEqualTo(DesktopAudioController.ENTRY_MENU_MUSIC_PATH);
            assertThat(app.audioController().isPlayingMusic()).isTrue();
            assertThat(app.audioController().isHeroVoiceHeld()).isTrue();

            // New Game Setup keeps CHOISE.SPD seamless; Hero Selection unmutes sample 6; Hero 1 starts Track 1.
            clickScene(app, 160, 62);
            assertThat(app.audioController().activeMusicPath()).isEqualTo(DesktopAudioController.ENTRY_MENU_MUSIC_PATH);
            assertThat(app.audioController().isHeroVoiceHeld()).isTrue();
            clickLogicalPoint(app, 794.0, 601.0);
            assertThat(app.audioController().activeMusicPath()).isEqualTo(DesktopAudioController.ENTRY_MENU_MUSIC_PATH);
            assertThat(app.audioController().isPlayingMusic()).isTrue();
            assertThat(app.audioController().isHeroVoiceHeld()).isFalse();
            clickScene(app, 240, 100);
            clickScene(app, 160, 100);
            assertThat(app.audioController().activeTrackNumber()).isEqualTo(1);
            assertThat(app.audioController().isPlayingMusic()).isTrue();

            // Campaign Disk lamps, Music 2 swap, Stop, Save slot 1, and Credits typewriter.
            clickScene(app, 304, 16);
            clickScene(app, 168, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            assertThat(app.uiState().diskMusicTrack()).isEqualTo(1);
            app.renderCpuFrameForTesting();

            clickScene(app, 297, 160);
            for (int t = 0; t < 240 && app.uiState().isDiskTrayAnimating(); t++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.audioController().activeTrackNumber()).isEqualTo(2);
            assertThat(app.audioController().isPlayingMusic()).isTrue();

            clickScene(app, 290, 175);
            for (int t = 0; t < 240 && app.uiState().isDiskTrayAnimating(); t++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.audioController().activeTrackNumber()).isZero();
            assertThat(app.audioController().isPlayingMusic()).isFalse();

            // Credits typewriter renders and advances without crashing.
            clickScene(app, 160, 16);
            assertThat(app.uiState().survey().isCreditsSubscreenActive()).isTrue();
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().isTypewriterTyping()).isTrue();
            clickScene(app, 24, 16);
            assertThat(app.uiState().survey().isCreditsSubscreenActive()).isFalse();

            // Save to slot 1 so we can verify Entry Disk default Track 1 vs Stop suppression next.
            app.dispatchFromUi(new GameCommand.RequestSave(1, "audio-slot"));

            // Command Room -> Commanders unconditional role voiceovers ("pilots", "builders", "fighters", "develope").
            clickScene(app, 24, 16);
            clickScene(app, 175, 75);
            for (int t = 0; t < 40 && session.projection().activeScreen() == NavigationScreen.COMMAND_ROOM; t++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.PERSONNEL);
            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, 72, 16);
            clickScene(app, 72, 16);
            clickScene(app, 120, 16);
            clickScene(app, 120, 16);
            clickScene(app, 168, 16);
            clickScene(app, 216, 16);
            assertThat(app.audioController().sfxHistoryForTesting())
                    .containsExactly("pilots", "pilots", "builders", "builders", "fighters", "develope");

            // Return to Command Room (reset toolbar page 0) -> open PLANET MAIN -> Space Local -> kiiro + local1..8.
            clickScene(app, 24, 16);
            ensureCommandRoomToolbarPage(app, 0);
            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, 216, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);
            assertThat(app.audioController().sfxHistoryForTesting()).isNotEmpty();

            clickScene(app, 24, 16);
            ensureCommandRoomToolbarPage(app, 1);
            clickScene(app, 72, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_LOCAL);
            app.audioController().drainVoicesForTesting();
            app.audioController().clearSfxHistoryForTesting();
            app.stepAnimationFrameForTesting();
            assertThat(app.audioController().lastPubAmbientIndexForTesting()).isBetween(1, 8);
            assertThat(app.audioController().sfxHistoryForTesting())
                    .anySatisfy(name -> assertThat(name).startsWith("local"));

            // Click Bartender then Question 1 for typewriter kiiro check without flooding.
            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, 58, 110);
            pressAndReleaseScene(app, 60, 138);
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().isTypewriterTyping()).isTrue();
            for (int f = 0; f < 4; f++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.audioController().sfxHistoryForTesting()).contains("kiiro");
            app.uiState().completeTypewriter();
            assertThat(app.uiState().isTypewriterTyping()).isFalse();
            app.audioController().clearSfxHistoryForTesting();
            app.renderCpuFrameForTesting();
            app.stepAnimationFrameForTesting();
            assertThat(app.audioController().sfxHistoryForTesting()).doesNotContain("kiiro");
        } finally {
            app.dispose();
        }

        // Entry Disk Load: Track 1 auto-starts when not stopped, whereas Entry Disk Stop suppresses Track 1.
        PlaySession loadAutoSession = PlaySession.forMediaTesting(
                CATALOGUE,
                STANDARD_SEED,
                prefs,
                MediaManifestLoader.loadDefault(),
                304L,
                new FileSaveStorage(savesDir));
        DesktopApplication loadAutoApp = createAudioEnabledApp(loadAutoSession, prefs);
        try {
            clickScene(loadAutoApp, 160, 96);
            clickScene(loadAutoApp, 60, 66);
            clickScene(loadAutoApp, 24, 16);
            assertThat(loadAutoSession.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(loadAutoApp.audioController().activeTrackNumber()).isEqualTo(1);
        } finally {
            loadAutoApp.dispose();
        }

        PlaySession loadStoppedSession = PlaySession.forMediaTesting(
                CATALOGUE,
                STANDARD_SEED,
                prefs,
                MediaManifestLoader.loadDefault(),
                305L,
                new FileSaveStorage(savesDir));
        DesktopApplication loadStoppedApp = createAudioEnabledApp(loadStoppedSession, prefs);
        try {
            clickScene(loadStoppedApp, 160, 96);
            assertThat(loadStoppedApp.audioController().activeTrackNumber()).isEqualTo(1);
            clickScene(loadStoppedApp, 290, 175);
            for (int t = 0; t < 240 && loadStoppedApp.uiState().isDiskTrayAnimating(); t++) {
                loadStoppedApp.stepAnimationFrameForTesting();
            }
            assertThat(loadStoppedApp.audioController().activeTrackNumber()).isZero();
            clickScene(loadStoppedApp, 60, 66);
            clickScene(loadStoppedApp, 24, 16);
            assertThat(loadStoppedSession.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(loadStoppedApp.audioController().activeTrackNumber()).isZero();
        } finally {
            loadStoppedApp.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localEditions")
    @DisplayName(
            "Pure pointer-only defaults, keyboard-only navigation, and HeadlessCommandRunner JSONL produce identical state and RNG diagnostics")
    void keyboardOnlyPointerAndHeadlessJsonlEquivalence(
            String edition, Path mediaDir, boolean expectCdCharset, int expectedCharsetBytes) throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(edition, mediaDir);
        ApplicationPreferences pointerPrefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff())
                .withMediaDirectory(mediaDir);
        ApplicationPreferences keyboardPrefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true))
                .withMediaDirectory(mediaDir);

        Path baseDir = tempDir.resolve(slug(edition) + "-input-equivalence");
        FileSaveStorage pointerStorage = new FileSaveStorage(baseDir.resolve("pointer-saves"));
        FileSaveStorage keyboardStorage = new FileSaveStorage(baseDir.resolve("keyboard-saves"));
        FileSaveStorage headlessStorage = new FileSaveStorage(baseDir.resolve("headless-saves"));

        PlaySession pointerSession = PlaySession.forMediaTesting(
                CATALOGUE, STANDARD_SEED, pointerPrefs, MediaManifestLoader.loadDefault(), 777L, pointerStorage);
        PlaySession keyboardSession = PlaySession.forMediaTesting(
                CATALOGUE, STANDARD_SEED, keyboardPrefs, MediaManifestLoader.loadDefault(), 777L, keyboardStorage);
        PlaySession headlessSession = PlaySession.forMediaTesting(
                CATALOGUE, STANDARD_SEED, keyboardPrefs, MediaManifestLoader.loadDefault(), 777L, headlessStorage);

        // 1. Pure pointer path with KEYBOARD_INPUT disabled (accepting default "Save 1").
        DesktopApplication pointerApp = createAudioEnabledApp(pointerSession, pointerPrefs);
        try {
            clickScene(pointerApp, 160, 62);
            clickLogicalPoint(pointerApp, 794.0, 601.0);
            clickScene(pointerApp, 240, 100);
            clickScene(pointerApp, 160, 100);
            clickScene(pointerApp, 304, 16);
            clickScene(pointerApp, 24, 16);
            clickScene(pointerApp, 216, 16);
            clickScene(pointerApp, 159, 104);
            clickScene(pointerApp, 264, 16);
            completeHireAcceptance(pointerApp);
            clickScene(pointerApp, 60, 100);
            clickResearchSlot(pointerApp, "miner-droid");
            clickScene(pointerApp, 24, 16);
            advanceHoursPointer(pointerApp, 2);
            if (pointerApp.uiState().toolbarPage() != 1) {
                clickScene(pointerApp, 304, 16);
            }
            clickScene(pointerApp, 168, 16);
            clickScene(pointerApp, 60, 66);
            clickScene(pointerApp, 120, 16);
            assertThat(pointerApp.uiState().inlineEditorKind())
                    .isEqualTo(DesktopUiState.InlineEditorKind.DISK_SAVE_NAME);
            assertThat(pointerApp.uiState().inlineText()).isEqualTo("Save 1");
            pointerApp.processKeyDown(Input.Keys.ENTER, false);
        } finally {
            pointerApp.dispose();
        }

        // 2. Pure keyboard-only path (zero clickScene calls, accepting default "Save 1").
        DesktopApplication keyboardApp = createAudioEnabledApp(keyboardSession, keyboardPrefs);
        try {
            keyboardApp.processKeyDown(Input.Keys.TAB, false);
            keyboardApp.processKeyDown(Input.Keys.ENTER, false);
            keyboardApp.processKeyDown(Input.Keys.ENTER, false);
            keyboardApp.processKeyDown(Input.Keys.TAB, false);
            keyboardApp.processKeyDown(Input.Keys.TAB, false);
            keyboardApp.processKeyDown(Input.Keys.ENTER, false);
            keyboardApp.processKeyDown(Input.Keys.ENTER, false);

            keyboardApp.processKeyDown(Input.Keys.F8, false);
            for (int t = 0;
                    t < 40 && keyboardSession.projection().activeScreen() == NavigationScreen.COMMAND_ROOM;
                    t++) {
                keyboardApp.stepAnimationFrameForTesting();
            }
            assertThat(keyboardSession.projection().activeScreen()).isEqualTo(NavigationScreen.PERSONNEL);
            keyboardApp.processKeyDown(Input.Keys.NUM_5, false);
            moveFocusTo(keyboardApp, 159, 104);
            keyboardApp.processKeyDown(Input.Keys.ENTER, false);
            keyboardApp.processKeyDown(Input.Keys.NUM_6, false);
            completeHireAcceptance(keyboardApp);
            assertThat(keyboardSession.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

            keyboardApp.processKeyDown(Input.Keys.F7, false);
            assertThat(keyboardSession.projection().activeScreen()).isEqualTo(NavigationScreen.RESEARCH);
            int[] minerCentre = researchSlotCentre("miner-droid");
            moveFocusTo(keyboardApp, minerCentre[0], minerCentre[1]);
            keyboardApp.processKeyDown(Input.Keys.ENTER, false);
            keyboardApp.processKeyDown(Input.Keys.F2, false);

            advanceHoursKeyboard(keyboardApp, 2);

            keyboardApp.processKeyDown(Input.Keys.NUM_7, false);
            keyboardApp.processKeyDown(Input.Keys.NUM_4, false);
            assertThat(keyboardSession.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            moveFocusTo(keyboardApp, 76, 68);
            keyboardApp.processKeyDown(Input.Keys.ENTER, false);
            keyboardApp.processKeyDown(Input.Keys.NUM_3, false);
            assertThat(keyboardApp.uiState().inlineEditorKind())
                    .isEqualTo(DesktopUiState.InlineEditorKind.DISK_SAVE_NAME);
            keyboardApp.processKeyDown(Input.Keys.ENTER, false);
        } finally {
            keyboardApp.dispose();
        }

        // 3. HeadlessCommandRunner JSONL path with StrictJson response validation.
        String jsonl = """
                {"command":"openNewGameSetup"}
                {"command":"advanceFromNewGameSetup"}
                {"command":"selectHero","hero":"%s"}
                {"command":"openPersonnel"}
                {"command":"hireCandidate","candidateId":"thomas-dempsey"}
                {"command":"returnToCommandRoom"}
                {"command":"openResearch"}
                {"command":"toggleResearch","inventionId":"miner-droid"}
                {"command":"returnToCommandRoom"}
                {"command":"boostClock","gesture":"LEFT_RELEASED"}
                {"command":"advanceHours","phase":"WAITING","hours":1,"opportunities":4}
                {"command":"boostClock","gesture":"LEFT_RELEASED"}
                {"command":"advanceHours","phase":"WAITING","hours":1,"opportunities":4}
                {"command":"openCampaignDisk"}
                {"command":"requestSave","slot":1,"requestId":"input-eq-save"}
                """.formatted(HeroId.HERO_ONE.stableId());
        var outWriter = new StringWriter();
        int headlessExit = HeadlessCommandRunner.run(
                new BufferedReader(new StringReader(jsonl)), new PrintWriter(outWriter), headlessSession);
        assertThat(headlessExit).isZero();
        List<String> responseLines = outWriter.toString().lines().toList();
        assertThat(responseLines).hasSize(15);
        for (String line : responseLines) {
            ParsedJsonObject parsed = StrictJson.parseObject(line, JsonBudget.COMMAND_RESPONSE, NullPolicy.FORBID_ALL);
            assertThat(parsed.requireString("status")).isEqualTo("APPLIED");
        }

        CampaignView.Active ptrActive =
                (CampaignView.Active) pointerSession.projection().campaign();
        CampaignView.Active kbActive =
                (CampaignView.Active) keyboardSession.projection().campaign();
        CampaignView.Active hdlActive =
                (CampaignView.Active) headlessSession.projection().campaign();

        assertThat(kbActive)
                .usingRecursiveComparison()
                .ignoringFields(
                        "campaignId",
                        "lastCommandElapsedHours",
                        "economy.research.commandRoomHologramCue",
                        "economy.research.commandRoomHologramVecOrdinal")
                .isEqualTo(ptrActive);
        assertThat(hdlActive)
                .usingRecursiveComparison()
                .ignoringFields(
                        "campaignId",
                        "lastCommandElapsedHours",
                        "economy.research.commandRoomHologramCue",
                        "economy.research.commandRoomHologramVecOrdinal")
                .isEqualTo(ptrActive);

        CampaignDiagnostics ptrDiag = pointerSession.campaignDiagnostics().orElseThrow();
        CampaignDiagnostics kbDiag = keyboardSession.campaignDiagnostics().orElseThrow();
        CampaignDiagnostics hdlDiag = headlessSession.campaignDiagnostics().orElseThrow();
        assertThat(kbDiag.gameplayDraws()).isEqualTo(ptrDiag.gameplayDraws());
        assertThat(kbDiag.randomState()).isEqualTo(ptrDiag.randomState());
        assertThat(kbDiag.sampledDeadline()).isEqualTo(ptrDiag.sampledDeadline());
        assertThat(hdlDiag.gameplayDraws()).isEqualTo(ptrDiag.gameplayDraws());
        assertThat(hdlDiag.randomState()).isEqualTo(ptrDiag.randomState());
        assertThat(hdlDiag.sampledDeadline()).isEqualTo(ptrDiag.sampledDeadline());

        assertThat(baseDir.resolve("pointer-saves").resolve("slot-01.json")).exists();
        assertThat(baseDir.resolve("keyboard-saves").resolve("slot-01.json")).exists();
        assertThat(baseDir.resolve("headless-saves").resolve("slot-01.json")).exists();
    }

    private static DesktopApplication createAudioEnabledApp(PlaySession session, ApplicationPreferences prefs) {
        return DesktopApplication.builder(session, prefs, PreferencesPersistence.ephemeral())
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> createNoOpAudioDevice())
                .build();
    }

    private static AudioDevice createNoOpAudioDevice() {
        return new AudioDevice() {
            @Override
            public boolean isMono() {
                return false;
            }

            @Override
            public void writeSamples(short[] samples, int offset, int numSamples) {
                LockSupport.parkNanos(23_000_000L);
            }

            @Override
            public void writeSamples(float[] samples, int offset, int numSamples) {
                LockSupport.parkNanos(23_000_000L);
            }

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
    }

    private static void verifySunOcclusionBehindAndInFront(DesktopApplication app, AdmittedMediaSet admitted) {
        IndexedPicture napr1Ref = app.mediaRoles().readIndexedPicture(admitted, PlanetPictureAsset.starSystem(1));
        SurveyUiState survey = app.uiState().survey();
        survey.setStarMapZoomedBodyId("");
        CampaignView.Active baseActive = active(app);
        List<KnownBodyView> knownWithP1 = new ArrayList<>(baseActive.knownBodies());
        if (knownWithP1.stream().noneMatch(b -> "amnesty.p1".equals(b.bodyId()))) {
            knownWithP1.add(new KnownBodyView("amnesty.p1", "amnesty", "Amnesty 1", false, 0, false, false));
        }
        CampaignView.Active viewWithInner = new CampaignView.Active(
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
                knownWithP1,
                baseActive.localForces(),
                baseActive.pendingNotice(),
                baseActive.economy());

        IndexedCanvas canvas = new IndexedCanvas();
        VgaDac dac = new VgaDac();
        boolean verifiedBehind = false;
        boolean verifiedFront = false;
        for (int t = 0; t < 800 && !(verifiedBehind && verifiedFront); t++) {
            survey.advanceOneTick(false, false, true);
            List<SurveyScreenHotspots.StarMapBodyPlacement> placements =
                    StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(CATALOGUE, viewWithInner, survey);
            SurveyScreenHotspots.StarMapBodyPlacement p1 = placements.stream()
                    .filter(p -> "amnesty.p1".equals(p.bodyId()))
                    .findFirst()
                    .orElseThrow();
            int cx = p1.x() + (p1.size() / 2);
            int cy = p1.y() + (p1.size() / 2);
            if (!verifiedBehind && cx >= 145 && cx <= 175 && cy >= 98 && cy <= 114) {
                assertThat(p1.farPass()).isTrue();
                StarMapMessagesAndCreditsRenderer.renderStarMap(
                        canvas, dac, app.mediaRoles(), admitted, CATALOGUE, viewWithInner, app.uiState());
                int occludedSunPixels = 0;
                for (int dy = 0; dy < p1.size(); dy++) {
                    for (int dx = 0; dx < p1.size(); dx++) {
                        int x = p1.x() + dx;
                        int y = p1.y() + dy;
                        if (x >= 128 && x < 192 && y >= 92 && y < 156) {
                            int sunPx = (napr1Ref.indexAt(x - 128, 1 + (y - 92)) + 0x80) & 0xFF;
                            if (sunPx != 0x80) {
                                assertThat(canvas.pixelAt(x, y)).isEqualTo(sunPx);
                                occludedSunPixels++;
                            }
                        }
                    }
                }
                assertThat(occludedSunPixels).isGreaterThan(30);
                verifiedBehind = true;
            }
            if (!verifiedFront && cx >= 145 && cx <= 175 && cy >= 132 && cy <= 148) {
                assertThat(p1.farPass()).isFalse();
                verifiedFront = true;
            }
        }
        assertThat(verifiedBehind).isTrue();
        assertThat(verifiedFront).isTrue();
    }

    private static int[] locateStarMapBody(DesktopApplication app, String bodyId) {
        List<SurveyScreenHotspots.StarMapBodyPlacement> placements =
                StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                        CATALOGUE, active(app), app.uiState().survey());
        SurveyScreenHotspots.StarMapBodyPlacement placement = placements.stream()
                .filter(p -> bodyId.equals(p.bodyId()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing star map body placement: " + bodyId));
        return new int[] {placement.x() + (placement.size() / 2), placement.y() + (placement.size() / 2)};
    }

    private static void clickResearchSlot(DesktopApplication app, String inventionId) {
        int[] xy = researchSlotCentre(inventionId);
        clickScene(app, xy[0], xy[1]);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localEditions")
    @DisplayName("Disk controls return when the tray settles and completed Research drawers close after inspection")
    void movingTray(String edition, Path mediaDir, boolean compact, int bytes) {
        OriginalMediaAssumptions.assumeMediaDir(edition, mediaDir);
        var prefs = ApplicationPreferences.defaults().withMediaDirectory(mediaDir);
        var session = PlaySession.forMediaTesting(
                CATALOGUE, STANDARD_SEED, prefs, MediaManifestLoader.loadDefault(), 101L, new FileSaveStorage(tempDir));
        var app = createAudioEnabledApp(session, prefs);
        try {
            clickScene(app, 160, 90);
            assertDeck(app);
            app.dispatchFromUi(new GameCommand.ReturnToEntryMenu());
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);
            clickScene(app, 160, 62);
            clickLogicalPoint(app, 794, 601);
            clickScene(app, 240, 100);
            clickScene(app, 160, 100);
            app.dispatchFromUi(new GameCommand.OpenCampaignDisk());
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            assertDeck(app);
            app.dispatchFromUi(new GameCommand.ReturnToCommandRoom());
            app.dispatchFromUi(new GameCommand.OpenResearch());
            assertThat(findResearch(active(app), "nuclear-generator").knowledge())
                    .isEqualTo(ResearchKnowledge.DONE);
            assertTile(app, 0, 29);
            clickResearchSlot(app, "nuclear-generator");
            assertCompletedInspection(app, 0);
            assertTile(app, 64, 10);
            assertTile(app, 32, 30);
            app.audioController().clearSfxHistoryForTesting();
            clickResearchSlot(app, "satellite");
            assertDrawer(app, 64, 10, true);
            assertTile(app, 64, 19);
            assertThat(app.uiState().survey().researchMarker()).isEqualTo(SurveyUiState.ResearchMarker.RESET);
            clickResearchSlot(app, "satellite");
            assertDrawer(app, 64, 10, false);
            assertTile(app, 64, 10);
            assertThat(app.audioController().sfxHistoryForTesting()).containsExactly("startdes", "designab");
            clickResearchSlot(app, "miner-droid");
            app.dispatchFromUi(new GameCommand.ReturnToCommandRoom());
            app.dispatchFromUi(new GameCommand.OpenResearch());
            assertTile(app, 32, 39);
        } finally {
            app.dispose();
        }
    }

    private static void assertDeck(DesktopApplication app) {
        var ui = app.uiState();
        var tray = app.mediaRoles()
                .readAnimFramesFirstFrame(app.session().admittedMediaSet().orElseThrow(), CommandRoomAnimAsset.of(17));
        for (int x : List.of(280, 298, 290)) {
            if (x == 280 && ui.diskMusicTrack() == 1) {
                continue;
            }
            clickScene(app, x, x == 290 ? 175 : 160);
            movePointerScene(app, 0, 90);
            int count = 0;
            while (ui.isDiskTrayAnimating() && count++ < 250) {
                app.renderCpuFrameForTesting();
                assertThat(KeyboardFocusController.computeFocusTargets(
                                app, app.session().projection(), ui))
                        .noneMatch(point -> point.x() >= 166 && point.x() < 266 && point.y() >= 183);
                var frame = tray.get(ui.diskTrayFrameIndex());
                for (int left : List.of(166, 216, 241)) {
                    for (int y = 183; y <= 196; y++) {
                        for (int col = left; col < left + 25; col++) {
                            assertThat(app.presenter().canvas().pixelAt(col, y))
                                    .isEqualTo(frame.indexAt(col - 166, y - 150) + 64);
                        }
                    }
                }
                app.stepAnimationFrameForTesting();
            }
            assertThat(count).isBetween(1, 249);
            assertThat(KeyboardFocusController.computeFocusTargets(
                                    app, app.session().projection(), ui)
                            .stream()
                            .filter(point -> point.x() >= 166 && point.x() < 266 && point.y() >= 183))
                    .hasSize(3);
            assertThat(DesktopInputRouter.activeScreenHotspots(
                            app, app.session().projection(), ui))
                    .extracting(h -> h.logicalId())
                    .contains(6, 7, 8);
        }
        assertThat(ui.diskTrayFrameIndex()).isEqualTo(22);
    }

    private static void assertCompletedInspection(DesktopApplication app, int x) {
        for (int frame :
                new int[] {29, 28, 27, 26, 25, 24, 23, 22, 1, 0, 0, 0, 1, 22, 23, 24, 25, 26, 27, 28, 29, 29}) {
            for (int tick = 0; tick < 3; tick++) {
                assertTile(app, x, frame);
                app.stepAnimationFrameForTesting();
            }
        }
        assertTile(app, x, 29);
    }

    private static void assertDrawer(DesktopApplication app, int x, int base, boolean inward) {
        for (int tick = 0; tick < 33; tick++) {
            int step = Math.min(9, tick / 3);
            assertTile(app, x, base + (inward ? step : 9 - step));
            app.stepAnimationFrameForTesting();
        }
    }

    private static void assertTile(DesktopApplication app, int x, int frame) {
        movePointerScene(app, 0, 199);
        app.renderCpuFrameForTesting();
        var sheet = app.mediaRoles()
                .readIndexedPicture(app.session().admittedMediaSet().orElseThrow(), UiScreenPictureAsset.CDS);
        for (int y = 0; y < 14; y++) {
            for (int col = 0; col < 31; col++) {
                if ((col == 26 || col == 27) && (y == 2 || y == 11)) {
                    continue;
                }
                assertThat(app.presenter().canvas().pixelAt(x + col, 53 + y))
                        .as("frame %d at %d,%d", frame, col, y)
                        .isEqualTo(64 + sheet.indexAt(frame % 10 * 32 + col, frame / 10 * 16 + y));
            }
        }
    }

    private static int[] researchSlotCentre(String inventionId) {
        return switch (inventionId) {
            case "nuclear-generator" -> new int[] {14, 60};
            case "miner-droid" -> new int[] {46, 60};
            case "satellite" -> new int[] {78, 60};
            default -> throw new IllegalArgumentException("Unsupported test research slot: " + inventionId);
        };
    }

    private static void advanceUiUntil(
            DesktopApplication app,
            int maxHours,
            Predicate<CampaignView.Active> stopPredicate,
            Predicate<PendingNoticeView> stopOnNotice) {
        int maxIterations = maxHours * 2 + 2_000;
        int hours = 0;
        for (int i = 0; i < maxIterations && hours < maxHours; i++) {
            CampaignView.Active current = active(app);
            if (stopPredicate.test(current)) {
                return;
            }
            PendingNoticeView notice = current.pendingNotice();
            if (!(notice instanceof PendingNoticeView.None)) {
                if (stopOnNotice.test(notice)) {
                    return;
                }
                if (notice instanceof PendingNoticeView.DiscoveryPrompt) {
                    return;
                }
                clickScene(app, 160, 120);
                continue;
            }
            hours++;
            int beforeElapsed = current.elapsedHours();
            app.dispatchFromUi(new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            for (int opp = 0; opp < 120; opp++) {
                CampaignView.Active now = active(app);
                if (now.elapsedHours() > beforeElapsed
                        || !(now.pendingNotice() instanceof PendingNoticeView.None)
                        || stopPredicate.test(now)) {
                    break;
                }
                app.dispatchFromUi(new GameCommand.AdvanceOpportunity(Phase.WAITING));
            }
        }
        assertThat(stopPredicate.test(active(app)))
                .as(
                        "UI advance unmet after %d hours at %s",
                        maxHours, active(app).date())
                .isTrue();
    }

    private static void advanceHoursPointer(DesktopApplication app, int targetDeltaHours) {
        int targetElapsed = active(app).elapsedHours() + targetDeltaHours;
        for (int step = 0; step < 600 && active(app).elapsedHours() < targetElapsed; step++) {
            if (DesktopModalRenderer.hasBlockingModal(
                    app.uiState(), app.session().gateway().readProjection())) {
                clickScene(app, 160, 120);
                continue;
            }
            rightClickScene(app, 268, 40);
        }
        assertThat(active(app).elapsedHours()).isGreaterThanOrEqualTo(targetElapsed);
    }

    private static void advanceHoursKeyboard(DesktopApplication app, int targetDeltaHours) {
        int targetElapsed = active(app).elapsedHours() + targetDeltaHours;
        for (int step = 0; step < 600 && active(app).elapsedHours() < targetElapsed; step++) {
            if (DesktopModalRenderer.hasBlockingModal(
                    app.uiState(), app.session().gateway().readProjection())) {
                app.processKeyDown(Input.Keys.ENTER, false);
                continue;
            }
            app.processKeyDown(Input.Keys.H, false);
            for (int opp = 0; opp < 120 && active(app).elapsedHours() < targetElapsed; opp++) {
                if (DesktopModalRenderer.hasBlockingModal(
                        app.uiState(), app.session().gateway().readProjection())) {
                    break;
                }
                app.processKeyHeldForTesting(Input.Keys.H);
            }
            app.processKeyReleasedForTesting(Input.Keys.H);
        }
        assertThat(active(app).elapsedHours()).isGreaterThanOrEqualTo(targetElapsed);
    }

    private static void moveFocusTo(DesktopApplication app, int sceneX, int sceneY) {
        List<KeyboardFocusController.FocusTarget> targets = KeyboardFocusController.computeFocusTargets(
                app, app.session().gateway().readProjection(), app.uiState());
        for (int i = 0; i < targets.size() + 2; i++) {
            app.processKeyDown(Input.Keys.TAB, false);
            int curX = app.uiState().pointerSceneX();
            int curY = app.uiState().pointerSceneY();
            if (Math.abs(curX - sceneX) <= 12 && Math.abs(curY - sceneY) <= 6) {
                return;
            }
        }
        throw new AssertionError("Focus never reached (" + sceneX + "," + sceneY + ")");
    }

    private static String selectedInfoBuyRecipeId(DesktopApplication app) {
        List<ManufacturingEntryView> unlocked =
                SurveyUiState.unlockedEntries(active(app).economy());
        int idx = Math.clamp(app.uiState().survey().infoBuySelectedIndex(), 0, unlocked.size() - 1);
        return unlocked.get(idx).recipeId();
    }

    private static void movePointerScene(DesktopApplication app, int sx, int sy) {
        ViewportPoint vp = OriginalCanvasPresenter.logicalViewport(1000, 700).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1000, 700);
    }

    private static void clickScene(DesktopApplication app, int sx, int sy) {
        ViewportPoint vp = OriginalCanvasPresenter.logicalViewport(1000, 700).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1000, 700);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, vp.x(), vp.y(), 1000, 700);
        app.processPointerObservation(0, vp.x(), vp.y(), 1000, 700);
    }

    private static void pressAndReleaseScene(DesktopApplication app, int sx, int sy) {
        ViewportPoint vp = OriginalCanvasPresenter.logicalViewport(1000, 700).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1000, 700);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, vp.x(), vp.y(), 1000, 700);
        app.processPointerObservation(0, vp.x(), vp.y(), 1000, 700);
    }

    private static void rightClickScene(DesktopApplication app, int sx, int sy) {
        ViewportPoint vp = OriginalCanvasPresenter.logicalViewport(1000, 700).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1000, 700);
        app.processPointerObservation(PointerButtons.RIGHT_BUTTON_BIT, vp.x(), vp.y(), 1000, 700);
        app.processPointerObservation(0, vp.x(), vp.y(), 1000, 700);
    }

    private static void clickLogicalPoint(DesktopApplication app, double x, double y) {
        app.processPointerObservation(0, x, y, 1000, 700);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, x, y, 1000, 700);
        app.processPointerObservation(0, x, y, 1000, 700);
    }

    private static int[] snapshotCanvasRect(IndexedCanvas canvas, int x0, int y0, int w, int h) {
        int[] out = new int[w * h];
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                out[(dy * w) + dx] = canvas.pixelAt(x0 + dx, y0 + dy) & 0xFF;
            }
        }
        return out;
    }

    private static int countRectDiffs(int[] a, int[] b) {
        assertThat(a.length).isEqualTo(b.length);
        int diffs = 0;
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) {
                diffs++;
            }
        }
        return diffs;
    }

    private static void assertCanvasTextAt(
            IndexedCanvas canvas,
            CharsetGlyphSheet charset,
            int x,
            int y,
            int widthChars,
            String text,
            int baseColour) {
        assertThat(matchesCanvasTextAt(canvas, charset, x, y, widthChars, text, baseColour))
                .as("Expected '%s' in %dx8 box at (%d,%d) colour 0x%02X", text, widthChars * 6, x, y, baseColour & 0xFF)
                .isTrue();
    }

    private static boolean matchesCanvasTextAt(
            IndexedCanvas canvas,
            CharsetGlyphSheet charset,
            int x,
            int y,
            int widthChars,
            String text,
            int baseColour) {
        for (int charIdx = 0; charIdx < widthChars; charIdx++) {
            char ch = charIdx < text.length() ? text.charAt(charIdx) : ' ';
            CharsetGlyphSheet.GlyphRegion region = charset.glyphRegionFor(ch);
            int dstBaseX = x + (charIdx * CharsetGlyphSheet.GLYPH_WIDTH);
            for (int row = 0; row < CharsetGlyphSheet.GLYPH_HEIGHT; row++) {
                int py = y + row;
                for (int col = 0; col < CharsetGlyphSheet.GLYPH_WIDTH; col++) {
                    int px = dstBaseX + col;
                    int expected = (charset.rawPixelAt(region.srcX() + col, region.srcY() + row) + baseColour) & 0xFF;
                    if ((canvas.pixelAt(px, py) & 0xFF) != expected) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static boolean regionContainsIndex(IndexedCanvas canvas, int x, int y, int w, int h, int colourIndex) {
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                if ((canvas.pixelAt(x + dx, y + dy) & 0xFF) == (colourIndex & 0xFF)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static CampaignView.Active active(DesktopApplication app) {
        return (CampaignView.Active) app.session().gateway().readProjection().campaign();
    }

    private static ResearchProjectView findResearch(CampaignView.Active active, String inventionId) {
        return active.economy().research().projects().stream()
                .filter(p -> inventionId.equals(p.inventionId()))
                .findFirst()
                .orElseThrow();
    }

    private static ManufacturingEntryView findMfg(CampaignView.Active active, String recipeId) {
        return active.economy().manufacturing().entries().stream()
                .filter(e -> recipeId.equals(e.recipeId()))
                .findFirst()
                .orElseThrow();
    }

    private static KnownBodyView findKnownBody(CampaignView.Active active, String bodyId) {
        return active.knownBodies().stream()
                .filter(b -> bodyId.equals(b.bodyId()))
                .findFirst()
                .orElseThrow();
    }

    private record StartingHomeOres(int detoxin, int energon, int kremir, int lepitium, int raenium, int texon) {}

    private static NewGameSeed loadSeedWithHomeOres(int credits, StartingHomeOres ores) throws IOException {
        String raw;
        try (InputStream in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            assertThat(in).isNotNull();
            raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        String zeroOres = """
                "homeOres": {
                        "detoxin": 0,
                        "energon": 0,
                        "kremir": 0,
                        "lepitium": 0,
                        "raenium": 0,
                        "texon": 0""";
        String customOres = """
                "homeOres": {
                        "detoxin": %d,
                        "energon": %d,
                        "kremir": %d,
                        "lepitium": %d,
                        "raenium": %d,
                        "texon": %d""".formatted(
                        ores.detoxin(), ores.energon(), ores.kremir(), ores.lepitium(), ores.raenium(), ores.texon());
        String patched =
                raw.replace("\"credits\": 120000", "\"credits\": " + credits).replace(zeroOres, customOres);
        return NewGameSeedLoader.decode(patched.getBytes(StandardCharsets.UTF_8), CATALOGUE);
    }

    private static void advanceHeadlessToDiscoveryPrompt(PlaySession session, int maxHours) {
        int maxSteps = maxHours * 2 + 2_000;
        for (int step = 0; step < maxSteps; step++) {
            CampaignView.Active current =
                    (CampaignView.Active) session.gateway().readProjection().campaign();
            PendingNoticeView notice = current.pendingNotice();
            if (notice instanceof PendingNoticeView.DiscoveryPrompt) {
                return;
            }
            if (!(notice instanceof PendingNoticeView.None)) {
                String noticeId = extractNoticeId(notice);
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.AcknowledgeNotice(noticeId)));
                continue;
            }
            if (!current.owedHourPending()) {
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED)));
            }
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.AdvanceOpportunity(Phase.WAITING)));
        }
        throw new AssertionError("DiscoveryPrompt not reached within " + maxHours + " hours");
    }

    private static String extractNoticeId(PendingNoticeView notice) {
        return switch (notice) {
            case PendingNoticeView.IdeaReady n -> n.noticeId();
            case PendingNoticeView.CourseCompleted n -> n.noticeId();
            case PendingNoticeView.CivilNotice n -> n.noticeId();
            case PendingNoticeView.LocalJobReturned n -> n.noticeId();
            case PendingNoticeView.ResearchCompleted n -> n.noticeId();
            case PendingNoticeView.ResearchAdvisory n -> n.noticeId();
            case PendingNoticeView.MoonExploration n -> n.noticeId();
            case PendingNoticeView.ReconNotice n -> n.noticeId();
            case PendingNoticeView.SatelliteTheft n -> n.noticeId();
            case PendingNoticeView.DiscoveryPrompt n -> n.noticeId();
            case PendingNoticeView.FirstContact n -> n.noticeId();
            case PendingNoticeView.StoryMessageLine n -> n.noticeId();
            case PendingNoticeView.ColonyFounded founded -> founded.noticeId();
            case PendingNoticeView.CampaignAlert alert -> alert.noticeId();
            case PendingNoticeView.None() -> throw new IllegalStateException("Expected non-None notice");
        };
    }

    private static void ensureCommandRoomToolbarPage(DesktopApplication app, int desiredPage) {
        if (app.uiState().toolbarPage() != desiredPage) {
            clickScene(app, 304, 16);
        }
        assertThat(app.uiState().toolbarPage()).isEqualTo(desiredPage);
    }

    private static void completeHireAcceptance(DesktopApplication app) {
        int frames = app.uiState().hireAcceptanceFrames();
        for (int i = 0; i < frames; i++) {
            app.stepAnimationFrameForTesting();
        }
    }

    private static String slug(String edition) {
        return edition.toLowerCase(Locale.ROOT).replace(' ', '-');
    }
}
