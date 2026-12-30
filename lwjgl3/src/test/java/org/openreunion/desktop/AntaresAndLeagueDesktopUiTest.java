package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.badlogic.gdx.audio.AudioDevice;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.platform.NativeDirectoryChooser;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.AlienPictureAsset;
import org.openreunion.media.asset.DiplomacyScenePictureAsset;
import org.openreunion.media.asset.PlanetPictureAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.model.LocalActor;
import org.openreunion.model.SpaceLocalFlag;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.TradeRoutePhase;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.MessageLogEntryView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SpaceLocalView.PendingOfferView;
import org.openreunion.testing.CampaignSnapshotFixture;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.testing.bundled.BundledCampaignFixtures;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.input.PointerButtons;

/**
 * Tier 1 dual-edition desktop UI verification for Antares warning/supernova Scene {@code 7}, Eran Talk {@code 9},
 * pre-removal screen evacuation, destroyed-Antares Star Map & Destination Picker suppression, Space Local Bartender
 * League tip, Eran Menu {@code 2} deals & {@code ERAN_RETURNED} ({@code MESSAGE.TXT} line {@code 40}), and
 * {@code DesktopLauncher} recipe admission across Floppy and Official English CD.
 */
class AntaresAndLeagueDesktopUiTest {
    private static final String HOME = "amnesty.p5";
    private static final String ANTARES_2 = "antares.p2";
    private static final long TEST_SEED = 9_712L;

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "Desktop UI admits the complete manifest, renders Talk 9/Scene 7/ERAN_RETURNED line 40, evacuates affected screens, and suppresses destroyed Antares sun/planets/hotspot 19 across Floppy and CD")
    void antaresAndLeagueUiParityAndAssetsAcrossEditions(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        assertThat(DesktopLauncher.loadProductionRecipe()).isEqualTo(MediaManifestLoader.loadDefault());

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = desktopPrefs(mediaDir);
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("ui-config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("ui-saves"));
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                TEST_SEED,
                storage,
                () -> TEST_SEED);
        var app = newEntryApp(session, prefs, prefStore);
        try {
            enterCommandRoom(app, session);
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            IndexedCanvas canvas = app.presenter().canvas();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);

            // 1. Trigger Eran Talk 9 on fleet arrival at seeded Antares colony & verify SZEK6/ALIEN6/KERDES9/VALASZ9.
            armTalk9Save(session, storage, catalogue);
            dispatchApplied(session, new GameCommand.OpenFleetControl());
            dispatchApplied(session, new GameCommand.OpenDestinationPicker());
            dispatchApplied(session, new GameCommand.OrderFleetMove("1", ANTARES_2));
            advanceHoursUntil(
                    session,
                    160,
                    () -> active(session).pendingNotice() instanceof PendingNoticeView.StoryMessageLine s
                            && s.lineNumber() == 45);
            List<String> line45Modal = DesktopModalRenderer.formatNoticeModalLines(
                    app.mediaRoles(),
                    admitted,
                    catalogue,
                    active(session),
                    active(session).pendingNotice());
            assertThat(line45Modal).isNotEmpty();
            assertThat(String.join(" ", line45Modal)).doesNotContain("Story message", "Message line ");
            for (int storyLine : List.of(25, 28, 43)) {
                List<String> expectedStoryLines = DesktopModalRenderer.formatNoticeModalLines(
                        app.mediaRoles(),
                        admitted,
                        catalogue,
                        active(session),
                        new PendingNoticeView.StoryMessageLine("synthetic-" + storyLine, storyLine, "eran"));
                assertThat(expectedStoryLines)
                        .as("Expected formatted MESSAGE.TXT lines for story line %d", storyLine)
                        .isNotEmpty();
                assertThat(String.join(" ", expectedStoryLines))
                        .as("Expected real MESSAGE.TXT content rather than fallback for story line %d", storyLine)
                        .doesNotContain("Story message", "Message line ");
            }
            assertThat(app.dispatchFromUi(new GameCommand.AcknowledgeNotice(
                                    noticeId(active(session).pendingNotice())))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
            assertThat(active(session).economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(9, 1, List.of(1), false, 0, 0));

            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            IndexedPicture atvezeto =
                    app.mediaRoles().readIndexedPicture(admitted, DiplomacyScenePictureAsset.ATVEZETO);
            assertPictureRegionMatches(canvas, atvezeto, 0, 0, 20, 80, 0, 49, 0x40);
            IndexedPicture szek6 = app.mediaRoles().readIndexedPicture(admitted, DiplomacyScenePictureAsset.SZEK6);
            assertPictureRegionMatches(canvas, szek6, 1, 1, 106, 80, 115, 50, 0x40);
            IndexedPicture alien6 = app.mediaRoles().readIndexedPicture(admitted, AlienPictureAsset.portrait(6));
            assertPictureRegionMatches(canvas, alien6, 2, 1, 95, 149, 224, 50, 0xB0);

            clickAlienTalkQuestion(app, session, 1);
            assertThat(active(session).economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(9, 2, List.of(2), false, 0, 0));
            clickAlienTalkQuestion(app, session, 2);
            assertThat(active(session).economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(9, 3, List.of(3, 4), false, 0, 0));

            clickAlienTalkQuestion(app, session, 3);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(active(session).pendingNotice())
                    .isInstanceOfSatisfying(
                            PendingNoticeView.StoryMessageLine.class,
                            m -> assertThat(m.lineNumber()).isEqualTo(46));
            List<String> line46Modal = DesktopModalRenderer.formatNoticeModalLines(
                    app.mediaRoles(),
                    admitted,
                    catalogue,
                    active(session),
                    active(session).pendingNotice());
            assertThat(line46Modal).isNotEmpty();
            assertThat(app.dispatchFromUi(new GameCommand.AcknowledgeNotice(
                                    noticeId(active(session).pendingNotice())))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);

            // 2. Verify zoomed ANTARES_2 clears automatically, pre-removal screen evacuates, and Scene 7 keeps track.
            app.audioController().selectMusicTrack(admitted, 1);
            String trackBeforeScene7 = app.audioController().activeTrackKey();
            assertThat(trackBeforeScene7).isNotEmpty();

            dispatchApplied(session, new GameCommand.OpenStarMap());
            dispatchApplied(session, new GameCommand.SwitchStarMapSystem("antares"));
            app.uiState().survey().setStarMapSystemId("antares");
            app.uiState().survey().setStarMapZoomedBodyId(ANTARES_2);

            dispatchApplied(session, new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
            dispatchApplied(session, new GameCommand.SelectFleetGroup("2"));
            dispatchApplied(session, new GameCommand.OpenTradeRouteInspector());
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.TRADE_ROUTE_INSPECTOR);

            advanceHoursUntil(
                    session,
                    700,
                    () -> active(session).pendingNotice() instanceof PendingNoticeView.StoryMessageLine s
                            && s.lineNumber() == 27);
            // Pre-ACK line 27 still sees pre-removal Star Map placements and preserved zoom underneath the modal.
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            assertThat(active(session).economy().starMap().antaresDestroyed()).isFalse();
            assertThat(app.uiState().survey().starMapZoomedBodyId()).isEqualTo(ANTARES_2);
            assertThat(StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                            catalogue, active(session), app.uiState().survey()))
                    .isNotEmpty();
            List<String> line27Modal = DesktopModalRenderer.formatNoticeModalLines(
                    app.mediaRoles(),
                    admitted,
                    catalogue,
                    active(session),
                    active(session).pendingNotice());
            assertThat(line27Modal).isNotEmpty();
            assertThat(String.join(" ", line27Modal)).doesNotContain("Story message", "Message line ");

            assertThat(app.dispatchFromUi(new GameCommand.AcknowledgeNotice(
                                    noticeId(active(session).pendingNotice())))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_SCENE);
            assertThat(active(session).economy().diplomacy().activeAlienScene()).isEqualTo(7);
            assertThat(app.audioController().activeTrackKey()).isEqualTo(trackBeforeScene7);
            assertThat(app.uiState().survey().starMapZoomedBodyId()).isEmpty();

            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            IndexedPicture pic7 = app.mediaRoles().readIndexedPicture(admitted, DiplomacyScenePictureAsset.PIC7);
            assertPictureRegionMatches(canvas, pic7, 0, 0, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT - 1, 0, 0, 0x40);
            assertPictureRegionMatches(
                    canvas, pic7, 16, IndexedCanvas.HEIGHT - 1, IndexedCanvas.WIDTH - 16, 1, 16, 199, 0x40);
            hoverScene(app, 0, 0);
            app.renderCpuFrameForTesting();
            assertPictureRegionMatches(canvas, pic7, 0, IndexedCanvas.HEIGHT - 1, 16, 1, 0, 199, 0x40);

            clickScene(app, 160, 100);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

            // Verify MAIN_COMPUTER hides destroyed Antares rows and MESSAGES_LOG draws TRADE_ROUTE_ENDED.
            assertThat(app.dispatchFromUi(new GameCommand.OpenMainComputer()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.MAIN_COMPUTER);
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            assertThat(active(session).economy().mainComputer().rows())
                    .isNotEmpty()
                    .noneMatch(row -> row.bodyId().startsWith("antares."));
            assertThat(app.dispatchFromUi(new GameCommand.ReturnToCommandRoom()).status())
                    .isEqualTo(CommandStatus.APPLIED);

            List<MessageLogEntryView> postDestroyMessages =
                    active(session).economy().messages();
            int endedMsgIdx = -1;
            for (int i = postDestroyMessages.size() - 1; i >= 0; i--) {
                MessageLogEntryView entry = postDestroyMessages.get(i);
                if ("TRADE_ROUTE_ENDED".equals(entry.kind()) && "Trade 2".equals(entry.subjectId())) {
                    endedMsgIdx = i;
                    break;
                }
            }
            assertThat(endedMsgIdx)
                    .as("Expected TRADE_ROUTE_ENDED message log entry for Trade 2")
                    .isNotNegative();
            int endedRow = 0;
            for (int i = postDestroyMessages.size() - 1; i > endedMsgIdx; i--) {
                endedRow += DesktopResearchAndLogTextCatalogue.formatMessageLogLines(
                                app.mediaRoles(), admitted, catalogue, active(session), postDestroyMessages.get(i))
                        .size();
            }
            List<String> endedLogLines = DesktopResearchAndLogTextCatalogue.formatMessageLogLines(
                    app.mediaRoles(), admitted, catalogue, active(session), postDestroyMessages.get(endedMsgIdx));
            assertThat(endedLogLines).isNotEmpty();
            assertThat(endedRow).isLessThan(15);
            assertThat(app.dispatchFromUi(new GameCommand.OpenMessagesLog()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.MESSAGES_LOG);
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            assertTextDrawn(canvas, charset, 10, 57 + (endedRow * 9), 50, endedLogLines.getFirst(), 0xFC);
            assertThat(app.dispatchFromUi(new GameCommand.ReturnToCommandRoom()).status())
                    .isEqualTo(CommandStatus.APPLIED);

            // 3. Verify destroyed Antares Star Map renders empty starfield (no NAPR4 sun/planets) and no hotspot 19.
            dispatchApplied(session, new GameCommand.OpenStarMap());
            dispatchApplied(session, new GameCommand.SwitchStarMapSystem("antares"));
            app.uiState().survey().setStarMapSystemId("antares");
            app.uiState().survey().setStarMapZoomedBodyId("");
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();

            IndexedPicture hatter1 = app.mediaRoles().readIndexedPicture(admitted, PlanetPictureAsset.backdrop(1));
            assertPictureRegionMatches(canvas, hatter1, 128, 92 - 49, 64, 64, 128, 92, 0x40);
            assertThat(StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                            catalogue, active(session), app.uiState().survey()))
                    .isEmpty();

            dispatchApplied(session, new GameCommand.OpenFleetControl());
            dispatchApplied(session, new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
            dispatchApplied(session, new GameCommand.SelectFleetGroup("3"));
            dispatchApplied(session, new GameCommand.OpenDestinationPicker());
            app.uiState().survey().setStarMapSystemId("antares");
            assertThat(DesktopInputRouter.activeScreenHotspots(app, session.projection(), app.uiState()))
                    .noneMatch(h -> h.logicalId() == 19 || h.logicalId() >= 20);
            clickScene(app, 160, 124);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.DESTINATION_PICKER);

            // 4. Verify Space Local Bartender tip, Eran Menu 2, ERAN_RETURNED MESSAGE.TXT line 40 modal, and line 44.
            dispatchApplied(session, new GameCommand.CancelDestinationPicker());
            dispatchApplied(session, new GameCommand.ReturnToCommandRoom());
            armLeagueSpaceLocalSave(session, storage, catalogue);
            dispatchApplied(session, new GameCommand.OpenSpaceLocal());
            clickScene(app, 58, 110); // BARTENDER booth (slot 6)
            assertThat(((PendingOfferView.Active)
                                    active(session).economy().spaceLocal().pendingOffer())
                            .questions())
                    .containsExactly(12, 1, 2);
            clickBarQuestion(app, session, 12);
            assertThat(((PendingOfferView.Active)
                                    active(session).economy().spaceLocal().pendingOffer())
                            .questions())
                    .containsExactly(13, 14);
            clickBarQuestion(app, session, 13);
            assertThat(active(session).economy().spaceLocal().hasFlag(SpaceLocalFlag.BARTENDER_LEAGUE_TIP_PAID))
                    .isTrue();

            clickScene(app, 120, 165); // ERAN booth (slot 5)
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            IndexedPicture kocs5 = app.mediaRoles().readIndexedPicture(admitted, AlienPictureAsset.barPatron(5));
            assertPictureKeyedMatches(canvas, kocs5, 1, 1, 79, 76, 77, 49, 0x00, 0x40);
            IndexedPicture alien6Bar = app.mediaRoles().readIndexedPicture(admitted, AlienPictureAsset.portrait(6));
            assertPictureRegionMatches(canvas, alien6Bar, 1, 1, 95, 143, 224, 50, 0xB0);
            assertThat(((PendingOfferView.Active)
                                    active(session).economy().spaceLocal().pendingOffer())
                            .questions())
                    .containsExactly(2);
            clickBarQuestion(app, session, 2);
            clickBarQuestion(app, session, 3);
            clickBarQuestion(app, session, 4);
            assertThat(((PendingOfferView.Active)
                                    active(session).economy().spaceLocal().pendingOffer())
                            .questions())
                    .containsExactly(5, 6);
            clickBarQuestion(app, session, 6);
            assertThat(active(session).economy().spaceLocal().activeJobs())
                    .extracting(j -> j.actor())
                    .containsExactly(LocalActor.ERAN);

            setEranJobTimerToOneHour(session, storage, catalogue);
            advanceOneHourStopAtNotice(session);
            assertThat(active(session).pendingNotice())
                    .isInstanceOfSatisfying(
                            PendingNoticeView.LocalJobReturned.class,
                            j -> assertThat(j.kind()).isEqualTo("ERAN_RETURNED"));

            List<String> expectedLine40 = DesktopModalRenderer.formatNoticeModalLines(
                    app.mediaRoles(),
                    admitted,
                    catalogue,
                    active(session),
                    active(session).pendingNotice());
            assertThat(expectedLine40.getFirst()).doesNotContain("SPACE LOCAL REPORT");
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            String firstNonBlank = expectedLine40.stream()
                    .filter(s -> !s.isBlank())
                    .findFirst()
                    .orElseThrow();
            int maxW = expectedLine40.stream().mapToInt(String::length).max().orElse(1);
            int yIdx = expectedLine40.indexOf(firstNonBlank);
            int modalX0 = 160 - ((maxW * 6) / 2);
            int modalY0 = 124 - ((expectedLine40.size() * 9) / 2);
            assertTextDrawn(canvas, charset, modalX0, modalY0 + 1 + (yIdx * 9), maxW, firstNonBlank, 0xF9);

            assertThat(app.dispatchFromUi(new GameCommand.AcknowledgeNotice(
                                    noticeId(active(session).pendingNotice())))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(((PendingNoticeView.StoryMessageLine) active(session).pendingNotice()).lineNumber())
                    .isEqualTo(44);
            assertThat(app.dispatchFromUi(new GameCommand.AcknowledgeNotice(
                                    noticeId(active(session).pendingNotice())))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            List<String> logLines = DesktopResearchAndLogTextCatalogue.formatMessageLogLines(
                    app.mediaRoles(),
                    admitted,
                    catalogue,
                    active(session),
                    active(session).economy().messages().getLast());
            assertThat(logLines).isNotEmpty();
            dispatchApplied(session, new GameCommand.OpenMessagesLog());
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            assertTextDrawn(canvas, charset, 10, 57, 50, logLines.getFirst(), 0xFC);
            dispatchApplied(session, new GameCommand.ReturnToCommandRoom());
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "All 7 pre-removal descriptors including Mine Control evacuate to Command Room via Scene 7 under both Antares and Home selections across Floppy and CD")
    void preRemovalDescriptorsAndMineControlEvacuateAcrossSelectionsAndEditions(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = desktopPrefs(mediaDir);
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("ui-sweep-config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("ui-sweep-saves"));
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                TEST_SEED + 2L,
                storage,
                () -> TEST_SEED + 2L);
        var app = newEntryApp(session, prefs, prefStore);
        try {
            enterCommandRoom(app, session);
            CampaignSnapshot preDestructionSnap = createPreRemovalSweepSnapshot(session, storage, catalogue);

            List<String> selectionBodies = List.of(ANTARES_2, HOME);
            List<PreRemovalViewCase> cases = List.of(
                    new PreRemovalViewCase("COLONY_SURFACE-standard", NavigationScreen.COLONY_SURFACE, false),
                    new PreRemovalViewCase("COLONY_SURFACE-mine", NavigationScreen.COLONY_SURFACE, true),
                    new PreRemovalViewCase("COLONY_INFO", NavigationScreen.COLONY_INFO, false),
                    new PreRemovalViewCase("CARGO_MANIFEST", NavigationScreen.CARGO_MANIFEST, false),
                    new PreRemovalViewCase("SHIP_INFO", NavigationScreen.SHIP_INFO, false),
                    new PreRemovalViewCase("FLEET_CONTROL", NavigationScreen.FLEET_CONTROL, false),
                    new PreRemovalViewCase("GROUP_COMPOSITION", NavigationScreen.GROUP_COMPOSITION, false),
                    new PreRemovalViewCase("TRADE_ROUTE_INSPECTOR", NavigationScreen.TRADE_ROUTE_INSPECTOR, false));

            for (String selectedBody : selectionBodies) {
                String selectedFleetId = ANTARES_2.equals(selectedBody) ? "2" : "4";
                for (PreRemovalViewCase viewCase : cases) {
                    storage.write(new SaveSlot.ManualSlot(1), SaveKind.MANUAL, preDestructionSnap);
                    dispatchUiApplied(app, new GameCommand.OpenCampaignDisk());
                    dispatchUiApplied(app, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)));
                    assertThat(app.uiState().isSurfaceShowingMine()).isFalse();

                    openPreRemovalViewCase(app, selectedBody, selectedFleetId, viewCase);
                    assertThat(session.projection().activeScreen())
                            .as("%s under selection %s", viewCase.label(), selectedBody)
                            .isEqualTo(viewCase.expectedScreen());
                    assertThat(app.uiState().isSurfaceShowingMine()).isEqualTo(viewCase.expectMineControl());
                    assertThat(active(session).economy().starMap().antaresDestroyed())
                            .isFalse();

                    hoverScene(app, 0, 199);
                    app.renderCpuFrameForTesting();

                    advanceHoursUntil(
                            session,
                            8,
                            () -> active(session).pendingNotice() instanceof PendingNoticeView.StoryMessageLine s
                                    && s.lineNumber() == 27);
                    assertThat(session.projection().activeScreen())
                            .as("%s under selection %s before ACK", viewCase.label(), selectedBody)
                            .isEqualTo(viewCase.expectedScreen());
                    assertThat(app.uiState().isSurfaceShowingMine()).isEqualTo(viewCase.expectMineControl());
                    assertThat(active(session).economy().starMap().antaresDestroyed())
                            .isFalse();
                    app.renderCpuFrameForTesting();

                    dispatchUiApplied(
                            app,
                            new GameCommand.AcknowledgeNotice(
                                    noticeId(active(session).pendingNotice())));
                    assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_SCENE);
                    assertThat(active(session).economy().diplomacy().activeAlienScene())
                            .isEqualTo(7);
                    assertThat(active(session).economy().starMap().antaresDestroyed())
                            .isTrue();
                    assertThat(app.uiState().isSurfaceShowingMine())
                            .as(
                                    "Expected Mine Control flag cleared on evacuation from %s (%s)",
                                    viewCase.label(), selectedBody)
                            .isFalse();

                    clickScene(app, 160, 100);
                    assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
                    assertThat(app.uiState().isSurfaceShowingMine()).isFalse();
                }
            }
        } finally {
            app.dispose();
        }
    }

    private record PreRemovalViewCase(String label, NavigationScreen expectedScreen, boolean expectMineControl) {}

    private static void dispatchUiApplied(DesktopApplication app, GameCommand cmd) {
        CommandOutcome out = app.dispatchFromUi(cmd);
        assertThat(out.status()).as("UI command %s: %s", cmd, out.detail()).isEqualTo(CommandStatus.APPLIED);
    }

    private static void openPreRemovalViewCase(
            DesktopApplication app, String selectedBody, String selectedFleetId, PreRemovalViewCase viewCase) {
        dispatchUiApplied(app, new GameCommand.SelectBody(selectedBody));
        switch (viewCase.expectedScreen()) {
            case COLONY_SURFACE -> {
                dispatchUiApplied(app, new GameCommand.OpenColonySurface());
                if (viewCase.expectMineControl()) {
                    app.uiState().setSurfaceShowingMine(true);
                }
            }
            case COLONY_INFO -> dispatchUiApplied(app, new GameCommand.OpenColonyInfo());
            case CARGO_MANIFEST -> {
                dispatchUiApplied(app, new GameCommand.OpenShipInfo());
                dispatchUiApplied(app, new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
                dispatchUiApplied(app, new GameCommand.SelectFleetGroup(selectedFleetId));
                dispatchUiApplied(app, new GameCommand.OpenCargoManifest());
            }
            case SHIP_INFO -> {
                dispatchUiApplied(app, new GameCommand.OpenShipInfo());
                dispatchUiApplied(app, new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
                dispatchUiApplied(app, new GameCommand.SelectFleetGroup(selectedFleetId));
            }
            case FLEET_CONTROL -> {
                dispatchUiApplied(app, new GameCommand.OpenFleetControl());
                dispatchUiApplied(app, new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
                dispatchUiApplied(app, new GameCommand.SelectFleetGroup(selectedFleetId));
            }
            case GROUP_COMPOSITION -> {
                dispatchUiApplied(app, new GameCommand.OpenFleetControl());
                dispatchUiApplied(app, new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
                dispatchUiApplied(app, new GameCommand.SelectFleetGroup(selectedFleetId));
                dispatchUiApplied(app, new GameCommand.OpenGroupComposition(false));
            }
            case TRADE_ROUTE_INSPECTOR -> {
                dispatchUiApplied(app, new GameCommand.OpenShipInfo());
                dispatchUiApplied(app, new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
                dispatchUiApplied(app, new GameCommand.SelectFleetGroup(selectedFleetId));
                dispatchUiApplied(app, new GameCommand.OpenTradeRouteInspector());
            }
            default -> throw new IllegalArgumentException("Unexpected sweep screen: " + viewCase.expectedScreen());
        }
    }

    @SuppressWarnings("unchecked")
    private static CampaignSnapshot createPreRemovalSweepSnapshot(
            PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        dispatchApplied(session, new GameCommand.OpenCampaignDisk());
        dispatchApplied(session, new GameCommand.RequestSave(1, "ui-pre-removal-sweep"));
        var loadRes = storage.read(new SaveSlot.ManualSlot(1), catalogue);
        assertThat(loadRes).isInstanceOf(SaveStorage.LoadResult.Loaded.class);
        CampaignSnapshot base = ((SaveStorage.LoadResult.Loaded) loadRes).snapshot();
        return CampaignSnapshotFixture.mutate(
                base,
                fx -> fx.credits(900_000L)
                        .markInventionsDone(List.of("hyperspace-drive"))
                        .storyGrade(5)
                        .editStoryClocks(sc -> sc.toBuilder()
                                .jaanosianMeeting1Done(true)
                                .jaanosianMeeting2Done(true)
                                .jaanosianSosDone(true)
                                .jaanosianFallDone(true)
                                .morgrulAttack1Done(true)
                                .morgrulAttack2Done(true)
                                .firstJumpSeen(true)
                                .morgrulAttack3Done(true)
                                .morgrulWave3FollowUpDone(true)
                                .driftingShipDone(true)
                                .kallFirstClockDone(true)
                                .kallReinforcementSent(true)
                                .kallTurnDone(true)
                                .kallJointAttackDone(true)
                                .firstBattleWon(true)
                                .morgrulAttack3Won(true)
                                .phelonianTalkDone(true)
                                .morgrulBeaten(true)
                                .antaresWarned(true)
                                .antaresRescueTalkArmed(false)
                                .antaresDestroyed(false)
                                .antaresDestroyTimer(1)
                                .build())
                        .setSystemKnowledge("amnesty", SystemKnowledge.EXPLORED)
                        .setSystemKnowledge("antares", SystemKnowledge.EXPLORED)
                        .markBodyKnown(HOME, 100)
                        .markBodyKnown(ANTARES_2, 100)
                        .setPlayerHolding(ANTARES_2, false)
                        .setFactionRelation("eran", "", true, FactionRelation.ALLIED)
                        .addFacilityIfAbsent(HOME, "mine", 1, 5)
                        .addFacilityIfAbsent(ANTARES_2, "command-centre", 1, 1)
                        .addFacilityIfAbsent(ANTARES_2, "nuclear-generator", 1, 3)
                        .addFacilityIfAbsent(ANTARES_2, "mine", 1, 5)
                        .removeGarrison(ANTARES_2)
                        .removeForeignForcesAt(ANTARES_2)
                        .clearPlayerFleets()
                        .upsertFleet(
                                "2",
                                "Trade Antares",
                                FleetKind.TRADE,
                                FleetStatus.DOCKED,
                                ANTARES_2,
                                0,
                                0,
                                0,
                                Map.of(UnitClass.HUNTER, 1))
                        .upsertFleet(
                                "4",
                                "Trade Home",
                                FleetKind.TRADE,
                                FleetStatus.DOCKED,
                                HOME,
                                0,
                                0,
                                0,
                                Map.of(UnitClass.HUNTER, 1))
                        .clearTradeRoutes()
                        .upsertTradeRoute("2", List.of(HOME, ANTARES_2), 1, 1, TradeRoutePhase.DOCKED, 5, false)
                        .upsertTradeRoute("4", List.of(HOME, ANTARES_2), 0, 1, TradeRoutePhase.DOCKED, 5, false)
                        .unlockAllFleetAccess(4L, "2")
                        .appointRole(StaffRole.PILOT, "julie-anne-roxford", 25));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "Talk 9 decline path (q4) preserves Eran unavailability and emits no rescue message across Floppy and CD")
    void talk9DeclineControlLeavesEranUnavailableAndEmitsNoLine46(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = desktopPrefs(mediaDir);
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("ui-decline-config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("ui-decline-saves"));
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                TEST_SEED + 1L,
                storage,
                () -> TEST_SEED + 1L);
        var app = newEntryApp(session, prefs, prefStore);
        try {
            enterCommandRoom(app, session);
            armTalk9Save(session, storage, catalogue);
            dispatchApplied(session, new GameCommand.OpenFleetControl());
            dispatchApplied(session, new GameCommand.OpenDestinationPicker());
            dispatchApplied(session, new GameCommand.OrderFleetMove("1", ANTARES_2));
            advanceHoursUntil(
                    session,
                    160,
                    () -> active(session).pendingNotice() instanceof PendingNoticeView.StoryMessageLine s
                            && s.lineNumber() == 45);
            dispatchApplied(
                    session,
                    new GameCommand.AcknowledgeNotice(noticeId(active(session).pendingNotice())));
            clickAlienTalkQuestion(app, session, 1);
            clickAlienTalkQuestion(app, session, 2);
            clickAlienTalkQuestion(app, session, 4);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(active(session).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
            assertThat(active(session).economy().spaceLocal().availability().getOrDefault(LocalActor.ERAN, 0))
                    .isEqualTo(1);
            assertThat(
                            SpaceLocalAndDiplomacyRenderer.barPatronsVisible(
                                    active(session).economy().spaceLocal())[4])
                    .isFalse();
        } finally {
            app.dispose();
        }
    }

    private static void armTalk9Save(PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(
                session,
                storage,
                catalogue,
                "ui-talk9-destroy",
                fx -> fx.credits(900_000L)
                        .markInventionsDone(List.of("hyperspace-drive"))
                        .storyGrade(5)
                        .editStoryClocks(sc -> sc.toBuilder()
                                .jaanosianMeeting1Done(true)
                                .jaanosianMeeting2Done(true)
                                .jaanosianSosDone(true)
                                .jaanosianFallDone(true)
                                .morgrulAttack1Done(true)
                                .morgrulAttack2Done(true)
                                .firstJumpSeen(true)
                                .morgrulAttack3Done(true)
                                .morgrulWave3FollowUpDone(true)
                                .driftingShipDone(true)
                                .kallFirstClockDone(true)
                                .kallReinforcementSent(true)
                                .kallTurnDone(true)
                                .kallJointAttackDone(true)
                                .firstBattleWon(true)
                                .morgrulAttack3Won(true)
                                .phelonianTalkDone(true)
                                .morgrulBeaten(true)
                                .antaresWarned(true)
                                .antaresRescueTalkArmed(true)
                                .antaresDestroyed(false)
                                .antaresDestroyTimer(300)
                                .build())
                        .setSystemKnowledge("antares", SystemKnowledge.EXPLORED)
                        .markBodyKnown(ANTARES_2, 25)
                        .clearPlayerFleets()
                        .upsertFleet(
                                "1",
                                "Probe",
                                FleetKind.CARRIER,
                                FleetStatus.ORBITING,
                                HOME,
                                0,
                                0,
                                0,
                                Map.of(UnitClass.HUNTER, 1))
                        .upsertFleet(
                                "2",
                                "Trade 2",
                                FleetKind.TRADE,
                                FleetStatus.DOCKED,
                                HOME,
                                0,
                                0,
                                0,
                                Map.of(UnitClass.HUNTER, 1))
                        .upsertFleet(
                                "3",
                                "Escort",
                                FleetKind.ARMY,
                                FleetStatus.ORBITING,
                                HOME,
                                0,
                                0,
                                0,
                                Map.of(UnitClass.HUNTER, 1))
                        .clearTradeRoutes()
                        .upsertTradeRoute("2", List.of(HOME, ANTARES_2), 0, 1, TradeRoutePhase.DOCKED, 2, false)
                        .unlockAllFleetAccess(3L, "1")
                        .appointRole(StaffRole.PILOT, "julie-anne-roxford", 25));
    }

    private static void armLeagueSpaceLocalSave(
            PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(
                session,
                storage,
                catalogue,
                "ui-league-bar",
                fx -> fx.credits(400_000L)
                        .storyGrade(5)
                        .editStoryClocks(sc -> sc.toBuilder()
                                .morgrulBeaten(true)
                                .antaresDestroyed(true)
                                .leagueFirstAttackDone(true)
                                .build())
                        .setSystemKnowledge("orionis", SystemKnowledge.EXPLORED)
                        .setSystemKnowledge("lyrae", SystemKnowledge.EXPLORED)
                        .setSystemKnowledge("antares", SystemKnowledge.EXPLORED)
                        .setFactionRelation("eran", "", true, FactionRelation.ALLIED)
                        .setFactionRelation("lisonian", "lyrae.p7", true, FactionRelation.HOSTILE)
                        .setFactionRelation("undorling", "lyrae.p3", true, FactionRelation.HOSTILE)
                        .setLocalAvailability(LocalActor.ERAN, 2)
                        .setLocalAvailability(LocalActor.BARTENDER, 0)
                        .setLocalAvailability(LocalActor.PIRATE, 0)
                        .setLocalFlags(Set.of()));
    }

    private static void setEranJobTimerToOneHour(
            PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(
                session, storage, catalogue, "ui-eran-job-1hr", fx -> fx.setAllLocalJobHours(1));
    }

    private static void clickAlienTalkQuestion(DesktopApplication app, PlaySession session, int targetQuestionLine) {
        int matchedRow = -1;
        for (int r = 1; r <= 7; r++) {
            if (DiplomacyAndLocalInput.wrappedAlienTalkQuestionLineAtRow(app, session.projection(), r)
                    == targetQuestionLine) {
                matchedRow = r;
                break;
            }
        }
        assertThat(matchedRow)
                .as("Expected AlienTalk menu row for question line %d", targetQuestionLine)
                .isPositive();
        clickScene(app, 40, 134 + ((matchedRow - 1) * 9) + 4);
        app.renderCpuFrameForTesting();
        if (app.uiState().isTypewriterTyping()) {
            clickScene(app, 80, 160);
        }
        clickScene(app, 80, 160);
    }

    private static void clickBarQuestion(DesktopApplication app, PlaySession session, int targetQuestionId) {
        int matchedRow = -1;
        for (int r = 1; r <= 7; r++) {
            if (DiplomacyAndLocalInput.wrappedBarQuestionIdAtRow(app, session.projection(), r) == targetQuestionId) {
                matchedRow = r;
                break;
            }
        }
        assertThat(matchedRow)
                .as("Expected Space Local menu visual row for question %d", targetQuestionId)
                .isPositive();
        clickScene(app, 40, 134 + ((matchedRow - 1) * 9) + 4);
        app.renderCpuFrameForTesting();
        if (app.uiState().isTypewriterTyping()) {
            clickScene(app, 80, 160);
        }
        clickScene(app, 80, 160);
    }

    private static void advanceHoursUntil(PlaySession session, int maxHours, BooleanSupplier condition) {
        for (int h = 0; h < maxHours; h++) {
            if (condition.getAsBoolean()) {
                return;
            }
            dispatchApplied(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            for (int tick = 0; tick < 80; tick++) {
                if (condition.getAsBoolean()) {
                    return;
                }
                CampaignView.Active cur = active(session);
                PendingNoticeView notice = cur.pendingNotice();
                if (!(notice instanceof PendingNoticeView.None)) {
                    dispatchApplied(session, new GameCommand.AcknowledgeNotice(noticeId(notice)));
                    continue;
                }
                if (session.projection().activeScreen() == NavigationScreen.ALIEN_SCENE) {
                    dispatchApplied(session, new GameCommand.DismissAlienScene());
                    continue;
                }
                dispatchApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
                if (!active(session).owedHourPending() && active(session).opportunityCounter() == 0) {
                    break;
                }
            }
        }
        assertThat(condition.getAsBoolean())
                .as("Condition not satisfied within %d hours", maxHours)
                .isTrue();
    }

    private static void advanceOneHourStopAtNotice(PlaySession session) {
        int before = active(session).elapsedHours();
        dispatchApplied(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        for (int i = 0; i < 120 && active(session).elapsedHours() == before; i++) {
            if (!(active(session).pendingNotice() instanceof PendingNoticeView.None)) {
                return;
            }
            dispatchApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        }
    }

    private static ApplicationPreferences desktopPrefs(Path mediaDir) {
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true)
                .with(Improvement.TRADE_ROUTES, true);
        return ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(mediaDir);
    }

    private static DesktopApplication newEntryApp(
            PlaySession session, ApplicationPreferences prefs, PreferencesPersistence prefStore) {
        var fakeAudio = new FakeAudioDevice();
        return DesktopApplication.builder(session, prefs, prefStore)
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(false)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> fakeAudio)
                .build();
    }

    private static void enterCommandRoom(DesktopApplication app, PlaySession session) {
        dispatchApplied(session, new GameCommand.OpenNewGameSetup());
        dispatchApplied(session, new GameCommand.AdvanceFromNewGameSetup());
        dispatchApplied(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        clickScene(app, 160, 100);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
    }

    private static void hoverScene(DesktopApplication app, int sx, int sy) {
        var vp = new SceneViewport(320, 200, 1280, 800).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1280, 800);
    }

    private static void clickScene(DesktopApplication app, int sx, int sy) {
        var vp = new SceneViewport(320, 200, 1280, 800).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1280, 800);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, vp.x(), vp.y(), 1280, 800);
        app.processPointerObservation(0, vp.x(), vp.y(), 1280, 800);
    }

    private static CampaignView.Active active(PlaySession session) {
        return (CampaignView.Active) session.projection().campaign();
    }

    private static CommandOutcome dispatchApplied(PlaySession session, GameCommand cmd) {
        CommandOutcome out =
                session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, cmd));
        assertThat(out.status()).as("Command %s: %s", cmd, out.detail()).isEqualTo(CommandStatus.APPLIED);
        return out;
    }

    private static String noticeId(PendingNoticeView notice) {
        return switch (notice) {
            case PendingNoticeView.IdeaReady n -> n.noticeId();
            case PendingNoticeView.CourseCompleted n -> n.noticeId();
            case PendingNoticeView.CivilNotice n -> n.noticeId();
            case PendingNoticeView.DiscoveryPrompt n -> n.noticeId();
            case PendingNoticeView.LocalJobReturned n -> n.noticeId();
            case PendingNoticeView.ResearchCompleted n -> n.noticeId();
            case PendingNoticeView.ResearchAdvisory n -> n.noticeId();
            case PendingNoticeView.MoonExploration n -> n.noticeId();
            case PendingNoticeView.ReconNotice n -> n.noticeId();
            case PendingNoticeView.SatelliteTheft n -> n.noticeId();
            case PendingNoticeView.FirstContact n -> n.noticeId();
            case PendingNoticeView.StoryMessageLine n -> n.noticeId();
            case PendingNoticeView.ColonyFounded n -> n.noticeId();
            case PendingNoticeView.CampaignAlert n -> n.noticeId();
            case PendingNoticeView.None _ -> "";
        };
    }

    private static void assertPictureRegionMatches(
            IndexedCanvas actual,
            IndexedPicture pic,
            int srcX,
            int srcY,
            int w,
            int h,
            int dstX,
            int dstY,
            int paletteOffset) {
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                int expected = (pic.indexAt(srcX + dx, srcY + dy) + paletteOffset) & 0xFF;
                assertThat(actual.pixelAt(dstX + dx, dstY + dy))
                        .as("Picture mismatch at (%d,%d)", dstX + dx, dstY + dy)
                        .isEqualTo(expected);
            }
        }
    }

    private static void assertPictureKeyedMatches(
            IndexedCanvas actual,
            IndexedPicture pic,
            int srcX,
            int srcY,
            int w,
            int h,
            int dstX,
            int dstY,
            int transparentIdx,
            int paletteOffset) {
        int matchedNonKey = 0;
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                int src = pic.indexAt(srcX + dx, srcY + dy);
                if (src != transparentIdx && src != 0) {
                    assertThat(actual.pixelAt(dstX + dx, dstY + dy))
                            .as("Keyed sprite mismatch at (%d,%d)", dstX + dx, dstY + dy)
                            .isEqualTo((src + paletteOffset) & 0xFF);
                    matchedNonKey++;
                }
            }
        }
        assertThat(matchedNonKey).isPositive();
    }

    private static void assertTextDrawn(
            IndexedCanvas actual, CharsetGlyphSheet charset, int x, int y, int widthChars, String text, int colour) {
        var ref = new IndexedCanvas();
        ref.fillRect(x, y, widthChars * 6, 8, 0x00);
        CharsetBlitter.drawText6x8(ref, charset, x, y, widthChars, text, colour);
        int glyphPixels = 0;
        for (int dy = 0; dy < 8 && (y + dy) < IndexedCanvas.HEIGHT; dy++) {
            for (int dx = 0; dx < widthChars * 6 && (x + dx) < IndexedCanvas.WIDTH; dx++) {
                int refPx = ref.pixelAt(x + dx, y + dy);
                if (refPx != 0x00) {
                    assertThat(actual.pixelAt(x + dx, y + dy))
                            .as("Text pixel mismatch at (%d,%d) for '%s'", x + dx, y + dy, text)
                            .isEqualTo(refPx);
                    glyphPixels++;
                }
            }
        }
        assertThat(glyphPixels).isPositive();
    }

    private static final class FakeAudioDevice implements AudioDevice {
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
    }
}
