package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.badlogic.gdx.Input;
import com.badlogic.gdx.audio.AudioDevice;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.platform.NativeDirectoryChooser;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.AlienPictureAsset;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.model.LocalActor;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.SpaceLocalFlag;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.UnitClass;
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
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SpaceLocalView.PendingOfferView;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.testing.bundled.BundledCampaignFixtures;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

/**
 * Tier 1 desktop UI verification for Space Local Stranger dialogue, 6 logical intelligence report topics, Earthlings
 * pricing without adjacent store mutation or UI RNG coupling, Spy-Report return modals, Carrier Group Composition, Spy
 * Satellite and Spy Ship info-level guards, and SAT2/SAT3 launch overlays across Floppy and Official English CD.
 */
class PaidIntelligenceDesktopUiTest {
    private static final long LOAD_SEED = 5_209L;

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName("A carried satellite finishes launching before its transient loss warning accepts fresh input")
    void satelliteLoss(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = desktopPrefs(mediaDir);
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = createGroundDefenceSession(catalogue, prefs, storage, 1_101L);
        var app = newEntryApp(session, prefs, prefStore);
        try {
            enterCommandRoom(app, session);
            for (String finish : List.of("mouse", "keyboard", "natural", "surface")) {
                armCarrierAndReconSave(session, storage, catalogue, "amnesty.p7", "orbiting", 29, 0);
                if ("keyboard".equals(finish)) {
                    dispatch(session, new GameCommand.OpenShipInfo());
                    dispatch(session, new GameCommand.SelectFleetGroup("1"));
                    dispatch(session, new GameCommand.OpenFleetControl());
                } else {
                    dispatch(session, new GameCommand.SelectBody("amnesty.p7"));
                    GameCommand open = "surface".equals(finish)
                            ? new GameCommand.OpenColonySurface()
                            : new GameCommand.OpenColonyInfo();
                    assertThat(dispatch(session, open).status()).isEqualTo(CommandStatus.APPLIED);
                }
                app.renderCpuFrameForTesting();
                assertThat(app.dispatchFromUi(new GameCommand.DeployCarriedSatellite("amnesty.p4"))
                                .status())
                        .isEqualTo(CommandStatus.REJECTED);
                assertThat(app.uiState().survey().isSatelliteAnimActive()).isFalse();
                var messages = active(session).economy().messages();
                app.audioController().clearSfxHistoryForTesting();
                clickToolbarCommand(app, ToolbarCommand.ADD_SATELLITE);
                var loss = active(session).pendingNotice();
                assertThat(active(session)
                                .economy()
                                .fleets()
                                .playerFleets()
                                .getFirst()
                                .slots()
                                .getFirst()
                                .attachments()
                                .getFirst())
                        .isEqualTo(1);
                assertThat(loss)
                        .isInstanceOfSatisfying(
                                PendingNoticeView.CampaignAlert.class,
                                alert -> assertThat(alert.kind()).isEqualTo("SATELLITE_LOST"));
                assertThat(active(session).economy().messages()).isEqualTo(messages);
                assertThat(active(session)
                                .economy()
                                .recon()
                                .bodySatellites()
                                .getOrDefault("amnesty.p7", SatelliteState.NONE))
                        .isEqualTo(SatelliteState.NONE);
                assertThat(app.audioController().sfxHistoryForTesting()).containsExactly("sat1");
                assertThat(app.uiState()
                                .survey()
                                .defersNotice(new PendingNoticeView.CampaignAlert(
                                        "other", "SATELLITE_LOST", "", "amnesty.p7", LocalisedText.plain("unrelated"))))
                        .isFalse();
                assertThat(app.uiState().survey().defersNotice(new PendingNoticeView.IdeaReady("other", "satellite")))
                        .isFalse();
                int beforeFinish = switch (finish) {
                    case "mouse", "keyboard" -> 60;
                    default -> 207;
                };
                for (int tick = 0; tick < beforeFinish; tick++) {
                    app.stepAnimationFrameForTesting();
                }
                app.renderCpuFrameForTesting();
                assertThat(app.uiState().survey().isSatelliteAnimActive()).isTrue();
                assertThat(DesktopModalRenderer.hasBlockingModal(app.uiState(), session.projection()))
                        .isFalse();
                switch (finish) {
                    case "mouse" -> clickScene(app, 160, 115);
                    case "keyboard" -> app.processKeyDown(Input.Keys.ENTER, false);
                    default -> app.stepAnimationFrameForTesting();
                }
                app.renderCpuFrameForTesting();
                assertThat(app.uiState().survey().isSatelliteAnimActive()).isFalse();
                assertThat(active(session).pendingNotice()).isEqualTo(loss);
                assertThat(DesktopModalRenderer.hasBlockingModal(app.uiState(), session.projection()))
                        .isTrue();
                assertThat(app.audioController().sfxHistoryForTesting()).containsExactly("sat1", "attentio");
                if ("keyboard".equals(finish)) {
                    app.processKeyReleasedForTesting(Input.Keys.ENTER);
                    app.processKeyDown(Input.Keys.ENTER, false);
                } else {
                    clickScene(app, 160, 115);
                }
                assertThat(active(session).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
                assertThat(active(session).economy().messages()).isEqualTo(messages);
            }
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "Space Local Stranger renders BESZED/KOCSMB2/ALIEN10, exposes all 6 report topics, quotes Earthlings x15 cleanly, keeps UI RNG idle, and shows line 39 modal on Floppy and CD")
    void spaceLocalSpy6TopicsEarthlingsPricingAndReportReadyAcrossEditions(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = desktopPrefs(mediaDir);
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = createGroundDefenceSession(catalogue, prefs, storage, 1_101L);
        var app = newEntryApp(session, prefs, prefStore);
        try {
            enterCommandRoom(app, session);
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            IndexedCanvas canvas = app.presenter().canvas();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);

            armSpyDialogueSave(session, storage, catalogue);

            assertThat(dispatch(session, new GameCommand.OpenSpaceLocal()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_LOCAL);
            int satellitesBefore = active(session).economy().homeItemStock().getOrDefault("satellite", 0);
            long drawsBeforeBar = session.campaignDiagnostics().orElseThrow().gameplayDraws();

            clickScene(app, 58, 105);
            clickBarQuestion(app, session, 2);
            clickBarQuestionNoAck(app, session, 15);
            var news = (PendingOfferView.Active)
                    active(session).economy().spaceLocal().pendingOffer();
            assertThat(news.replyLine()).isEqualTo(3);
            acknowledgeBarReply(app);
            assertThat(active(session).economy().spaceLocal().pendingOffer()).isInstanceOf(PendingOfferView.None.class);

            // Click Space Local Stranger hotspot (236, 89, 45, 93) at (258, 135), then move cursor off portrait.
            hoverScene(app, 258, 135);
            app.renderCpuFrameForTesting();
            clickScene(app, 258, 135);
            hoverScene(app, 0, 199);
            assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws())
                    .isEqualTo(drawsBeforeBar);
            assertThat(active(session).economy().spaceLocal().pendingOffer())
                    .isInstanceOfSatisfying(PendingOfferView.Active.class, offer -> {
                        assertThat(offer.actor()).isEqualTo(LocalActor.SPY);
                        assertThat(offer.questions()).containsExactly(9);
                    });

            app.renderCpuFrameForTesting();
            IndexedPicture beszed = app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.BESZED);
            IndexedPicture alien10 = app.mediaRoles().readIndexedPicture(admitted, AlienPictureAsset.portrait(10));
            IndexedPicture kocsmb2 = app.mediaRoles().readIndexedPicture(admitted, AlienPictureAsset.barPatron(2));
            assertPictureRegionMatches(canvas, beszed, 0, 0, 75, 80, 0, 49, 0x40);
            assertPictureRegionMatches(canvas, alien10, 1, 1, 95, 143, 224, 50, 0xB0);
            assertPictureKeyedMatches(canvas, kocsmb2, 1, 1, 79, 76, 77, 49, 0x40, 0x40);
            assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws())
                    .isEqualTo(drawsBeforeBar);

            // Navigate menu 3 -> q9 -> menu 6 exposing all 6 logical Spy report topics.
            clickBarQuestion(app, session, 9);
            var topicsMenu = (PendingOfferView.Active)
                    active(session).economy().spaceLocal().pendingOffer();
            assertThat(topicsMenu.questions()).containsExactly(10, 11, 12, 13, 14, 26);
            List<String> topicTexts = DesktopDialogueTextCatalogue.readLocalMenuOptionTexts(
                    app.mediaRoles(), admitted, 2, topicsMenu.questions());
            assertThat(topicTexts).hasSize(6);
            assertThat(topicTexts.getLast()).containsIgnoringCase("earth");
            List<DesktopDialogueTextCatalogue.WrappedOptionRow> topicRows =
                    DesktopDialogueTextCatalogue.wrapOptionRows(topicTexts, 36, 7);
            assertThat(topicRows).hasSize(6);
            assertThat(topicRows)
                    .allSatisfy(row -> assertThat(row.text().length()).isLessThanOrEqualTo(36));
            assertThat(topicRows.getLast().text()).containsIgnoringCase("Earthlings");
            assertThat(DiplomacyAndLocalInput.spaceLocalVisualRowCount(app, topicsMenu))
                    .isEqualTo(6);
            for (int r = 1; r <= 6; r++) {
                assertThat(DiplomacyAndLocalInput.wrappedBarQuestionIdAtRow(app, session.projection(), r))
                        .isEqualTo(topicsMenu.questions().get(r - 1));
            }
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            for (int r = 0; r < Math.min(7, topicRows.size()); r++) {
                String rowText = topicRows.get(r).text();
                if (!rowText.isEmpty()) {
                    assertTextDrawn(canvas, charset, 6, 134 + (r * 9), 36, rowText, 0xF9);
                }
            }

            // League submenu (q14 -> menu 7 -> q15..18), then leave and reopen directly to Earthlings (q26).
            clickBarQuestion(app, session, 14);
            var leagueMenu = (PendingOfferView.Active)
                    active(session).economy().spaceLocal().pendingOffer();
            assertThat(leagueMenu.questions()).containsExactly(15, 16, 17, 18);

            // Reopen Stranger via Disk return or close/reopen to test all 4 Earthlings quote tiers (x15).
            assertThat(dispatch(session, new GameCommand.CloseLocalDialogue()).status())
                    .isEqualTo(CommandStatus.APPLIED);

            verifyEarthlingsQuoteTier(app, session, canvas, charset, 19, 150_000L);
            verifyEarthlingsQuoteTier(app, session, canvas, charset, 21, 300_000L);
            verifyEarthlingsQuoteTier(app, session, canvas, charset, 22, 105_000L);
            verifyEarthlingsQuoteTier(app, session, canvas, charset, 20, 210_000L);

            // Menu 9 accept (q23) schedules the bounded Spy job without corrupting satellite stock.
            clickBarQuestion(app, session, 23);
            assertThat(active(session).economy().spaceLocal().activeJobs()).hasSize(1);
            assertThat(active(session).economy().homeItemStock().getOrDefault("satellite", 0))
                    .isEqualTo(satellitesBefore);

            // Trigger 1-hour return -> SPY_REPORT_READY modal renders MESSAGE.TXT line 39.
            setFirstSpyJobTimerToOneHour(session, storage, catalogue);
            advanceOneHourStopAtNotice(session);
            assertThat(active(session).pendingNotice())
                    .isInstanceOfSatisfying(
                            PendingNoticeView.LocalJobReturned.class,
                            job -> assertThat(job.kind()).isEqualTo("SPY_REPORT_READY"));

            List<String> expectedModal = DesktopModalRenderer.formatNoticeModalLines(
                    app.mediaRoles(),
                    admitted,
                    catalogue,
                    active(session),
                    active(session).pendingNotice());
            assertThat(expectedModal).isNotEmpty();
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            int lineCount = Math.min(DesktopModalRenderer.MODAL_MAX_LINES, expectedModal.size());
            int maxW = 1;
            for (int i = 0; i < lineCount; i++) {
                maxW = Math.max(
                        maxW,
                        Math.min(
                                DesktopModalRenderer.MODAL_LINE_MAX_CHARS,
                                expectedModal.get(i).length()));
            }
            int modalX0 = 160 - ((maxW * 6) / 2);
            int modalY0 = 124 - ((lineCount * 9) / 2);
            int nonBlankIdx = -1;
            for (int i = 0; i < lineCount; i++) {
                if (!expectedModal.get(i).isBlank()) {
                    nonBlankIdx = i;
                    break;
                }
            }
            assertThat(nonBlankIdx).isNotNegative();
            String nonBlankLine = expectedModal.get(nonBlankIdx);
            assertThat(nonBlankLine).containsIgnoringCase("spy");
            assertTextDrawn(canvas, charset, modalX0, modalY0 + 1 + (nonBlankIdx * 9), maxW, nonBlankLine, 0xF9);
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "Carrier Group Composition renders Spy attachments, Info 29 blocks Spy Ship while allowing Spy Sat (SAT2), Info 30 allows Spy Ship (SAT3), and launch overlay pauses clock on Floppy and CD")
    void carrierGroupCompositionSpyDeploymentGuardsAndLaunchOverlayAcrossEditions(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = desktopPrefs(mediaDir);
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = createGroundDefenceSession(catalogue, prefs, storage, 1_102L);
        var app = newEntryApp(session, prefs, prefStore);
        try {
            enterCommandRoom(app, session);
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            IndexedCanvas canvas = app.presenter().canvas();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);

            // Phase 1: Docked Carrier at Home (amnesty.p5) renders GROUP_COMPOSITION footer labels cleanly via UI.
            armCarrierAndReconSave(session, storage, catalogue, "amnesty.p5", "docked", 29);
            hoverScene(app, 0, 199);
            assertThat(dispatch(session, new GameCommand.OpenShipInfo()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenFleetControl()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenGroupComposition(false))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUP_COMPOSITION);
            app.renderCpuFrameForTesting();
            assertTextDrawn(canvas, charset, 16, 176, 8, "Sat Carr", 0xF9);
            assertTextDrawn(canvas, charset, 99, 186, 5, "SpySt", 0xF9);
            assertTextDrawn(canvas, charset, 161, 176, 5, "SpySh", 0xF9);

            // Phase 2: Carrier orbiting Morgrul-owned amnesty.p7 with Info=29 -> CMD_ADD_SPY_SAT enabled,
            // CMD_ADD_SPY_SHIP blocked!
            armCarrierAndReconSave(session, storage, catalogue, "amnesty.p7", "orbiting", 29);
            assertThat(dispatch(session, new GameCommand.SelectBody("amnesty.p7"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenColonyInfo()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_INFO);
            ToolbarSlots toolbarInfo29 = DesktopToolbarResolver.activeToolbar(
                    app.session().catalogue(), session.projection(), app.uiState());
            assertThat(toolbarInfo29.contains(ToolbarCommand.ADD_SPY_SAT)).isTrue();
            assertThat(toolbarInfo29.contains(ToolbarCommand.ADD_SPY_SHIP)).isFalse();
            assertThat(dispatchRaw(session, new GameCommand.DeploySpyShip("amnesty.p7"))
                            .status())
                    .isEqualTo(CommandStatus.REJECTED);

            // Click ADD_SPY_SAT on COLONY_INFO -> launches SAT2.PIC overlay and freezes campaign clock!
            clickToolbarCommand(app, ToolbarCommand.ADD_SPY_SAT);
            assertThat(app.uiState().survey().isSatelliteAnimActive()).isTrue();
            assertThat(app.uiState().survey().satelliteAnimKind()).isEqualTo(2);
            assertThat(DesktopInputRouter.isClockLiveScreen(session.projection(), app.uiState()))
                    .isFalse();
            assertThat(active(session).economy().recon().bodySatellites().get("amnesty.p7"))
                    .isEqualTo(SatelliteState.SPY);

            app.renderCpuFrameForTesting();
            IndexedPicture szatelit = app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.SZATELIT);
            var overlayRef = new IndexedCanvas();
            StarMapMessagesAndCreditsRenderer.renderSatelliteLaunchOverlay(
                    overlayRef, app.presenter().dac(), app.mediaRoles(), admitted, 2, 0);
            assertThat(countCanvasDiffsInViewport(canvas, szatelit, 49)).isPositive();
            assertThat(overlayRef.pixelsCopy()).isNotEmpty();

            // Click dismisses SAT2 launch overlay.
            clickScene(app, 160, 120);
            assertThat(app.uiState().survey().isSatelliteAnimActive()).isFalse();

            // Phase 3: amnesty.p7 with Info=30 -> CMD_ADD_SPY_SHIP enabled, deploys Spy Ship with SAT3.PIC overlay!
            armCarrierAndReconSave(session, storage, catalogue, "amnesty.p7", "orbiting", 30);
            assertThat(dispatch(session, new GameCommand.SelectBody("amnesty.p7"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenColonyInfo()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            ToolbarSlots toolbarInfo30 = DesktopToolbarResolver.activeToolbar(
                    app.session().catalogue(), session.projection(), app.uiState());
            assertThat(toolbarInfo30.contains(ToolbarCommand.ADD_SPY_SHIP)).isTrue();

            clickToolbarCommand(app, ToolbarCommand.ADD_SPY_SHIP);
            assertThat(app.uiState().survey().isSatelliteAnimActive()).isTrue();
            assertThat(app.uiState().survey().satelliteAnimKind()).isEqualTo(3);
            assertThat(DesktopInputRouter.isClockLiveScreen(session.projection(), app.uiState()))
                    .isFalse();
            assertThat(active(session)
                            .economy()
                            .body("amnesty.p7")
                            .orElseThrow()
                            .spyShips())
                    .isPositive();
            app.renderCpuFrameForTesting();
            assertThat(countCanvasDiffsInViewport(canvas, szatelit, 49)).isPositive();
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "Stock ADD SATELLITE toolbar button deploys satellite, removes icon, and runs SAT1 overlay on Colony Surface and Fleet Control across Floppy and CD")
    void stockAddSatelliteDeploysAndLaunchesOverlayOnColonySurfaceAndFleetControlAcrossEditions(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = desktopPrefs(mediaDir);
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = createGroundDefenceSession(catalogue, prefs, storage, 1_103L);
        var app = newEntryApp(session, prefs, prefStore);
        try {
            enterCommandRoom(app, session);

            BundledCampaignFixtures.mutateAndReloadSlot1(
                    session,
                    storage,
                    catalogue,
                    "ui-stock-sat-surface-fleet",
                    fx -> fx.stockHomeItems(Map.of("satellite", 2))
                            .clearPlayerFleets()
                            .upsertArmyFleet(
                                    "1",
                                    "Recon Escort",
                                    FleetStatus.ORBITING,
                                    "amnesty.p4",
                                    0,
                                    Map.of(UnitClass.HUNTER, 1))
                            .unlockAllFleetAccess(1L, "1"));

            // 1. Colony Surface (Terrain) on Apollo (amnesty.p5.m1) deploys stock satellite and plays SAT1 overlay.
            assertThat(dispatch(session, new GameCommand.SelectBody("amnesty.p5.m1"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenColonySurface()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);

            ToolbarSlots surfaceToolbarBefore = DesktopToolbarResolver.activeToolbar(
                    app.session().catalogue(), session.projection(), app.uiState());
            assertThat(surfaceToolbarBefore.contains(ToolbarCommand.ADD_SATELLITE_STOCK))
                    .isTrue();

            clickToolbarCommand(app, ToolbarCommand.ADD_SATELLITE_STOCK);
            assertThat(active(session).economy().recon().bodySatellites())
                    .containsEntry("amnesty.p5.m1", SatelliteState.REGULAR);
            assertThat(active(session).economy().homeItemStock().getOrDefault("satellite", 0))
                    .isEqualTo(1);
            assertThat(app.uiState().survey().isSatelliteAnimActive()).isTrue();
            assertThat(app.uiState().survey().satelliteAnimKind()).isEqualTo(1);
            assertThat(DesktopInputRouter.isClockLiveScreen(session.projection(), app.uiState()))
                    .isFalse();

            ToolbarSlots surfaceToolbarAfter = DesktopToolbarResolver.activeToolbar(
                    app.session().catalogue(), session.projection(), app.uiState());
            assertThat(surfaceToolbarAfter.contains(ToolbarCommand.ADD_SATELLITE_STOCK))
                    .isFalse();

            app.renderCpuFrameForTesting();
            clickScene(app, 160, 120);
            assertThat(app.uiState().survey().isSatelliteAnimActive()).isFalse();
            app.renderCpuFrameForTesting();

            // 2. Fleet Control with stationary fleet orbiting Zeus (amnesty.p4) deploys stock satellite cleanly.
            assertThat(dispatch(session, new GameCommand.OpenShipInfo()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenFleetControl()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.FLEET_CONTROL);

            ToolbarSlots fleetToolbarBefore = DesktopToolbarResolver.activeToolbar(
                    app.session().catalogue(), session.projection(), app.uiState());
            assertThat(fleetToolbarBefore.contains(ToolbarCommand.ADD_SATELLITE_STOCK))
                    .isTrue();

            clickToolbarCommand(app, ToolbarCommand.ADD_SATELLITE_STOCK);
            assertThat(active(session).economy().recon().bodySatellites())
                    .containsEntry("amnesty.p4", new SatelliteState.TheftCooldown(30));
            assertThat(active(session).economy().homeItemStock().getOrDefault("satellite", 0))
                    .isZero();
            assertThat(app.uiState().survey().isSatelliteAnimActive()).isTrue();
            assertThat(app.uiState().survey().satelliteAnimKind()).isEqualTo(1);
            assertThat(DesktopInputRouter.isClockLiveScreen(session.projection(), app.uiState()))
                    .isFalse();

            ToolbarSlots fleetToolbarAfter = DesktopToolbarResolver.activeToolbar(
                    app.session().catalogue(), session.projection(), app.uiState());
            assertThat(fleetToolbarAfter.contains(ToolbarCommand.ADD_SATELLITE_STOCK))
                    .isFalse();

            app.renderCpuFrameForTesting();
            clickScene(app, 160, 120);
            assertThat(app.uiState().survey().isSatelliteAnimActive()).isFalse();
            app.renderCpuFrameForTesting();
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "Spy-Hunter click opens KOCSMB1/ALIEN16 dialogue, Bartender intro renames Stranger->Spy, and active Spy timer hides bar sprite and hotspot on Floppy and CD")
    void spyHunterClickBartenderIntroRenameAndTimerHideAcrossEditions(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = desktopPrefs(mediaDir);
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = createGroundDefenceSession(catalogue, prefs, storage, 1_103L);
        var app = newEntryApp(session, prefs, prefStore);
        try {
            enterCommandRoom(app, session);
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            IndexedCanvas canvas = app.presenter().canvas();

            // Seed fresh Wave-3 victory bar state matching Save 53: Spy avail=2, Spy-Hunter avail=0, localFlags all
            // false.
            armWave3BarSave(session, storage, catalogue);

            assertThat(dispatch(session, new GameCommand.OpenSpaceLocal()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_LOCAL);

            // 1. Hover and click Spy-Hunter (281, 60, 38, 140) -> opens SPY_HUNTER dialogue cleanly.
            hoverScene(app, 300, 120);
            assertThat(app.uiState().hoverCaption()).isEqualTo("Spy-Hunter");
            clickScene(app, 300, 120);
            hoverScene(app, 0, 199);
            assertThat(active(session).economy().spaceLocal().pendingOffer())
                    .isInstanceOfSatisfying(PendingOfferView.Active.class, offer -> {
                        assertThat(offer.actor()).isEqualTo(LocalActor.SPY_HUNTER);
                        assertThat(offer.questions()).containsExactly(1);
                    });

            app.renderCpuFrameForTesting();
            IndexedPicture beszed = app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.BESZED);
            IndexedPicture alien16 = app.mediaRoles().readIndexedPicture(admitted, AlienPictureAsset.portrait(16));
            IndexedPicture kocsmb1 = app.mediaRoles().readIndexedPicture(admitted, AlienPictureAsset.barPatron(1));
            assertPictureRegionMatches(canvas, beszed, 0, 0, 75, 80, 0, 49, 0x40);
            assertPictureRegionMatches(canvas, alien16, 1, 1, 95, 143, 224, 50, 0xB0);
            assertPictureKeyedMatches(canvas, kocsmb1, 1, 1, 79, 76, 77, 49, 0x40, 0x40);

            clickBarQuestion(app, session, 1);
            assertThat(active(session).economy().spaceLocal().pendingOffer()).isInstanceOf(PendingOfferView.None.class);

            // 2. Before Bartender intro, hovering patron 2 reads "Stranger".
            hoverScene(app, 258, 135);
            assertThat(app.uiState().hoverCaption()).isEqualTo("Stranger");

            // Bartender (31, 77, 55, 69) at (58, 105) -> q7 -> q9 -> q10 flips localFlags[2] = true.
            clickScene(app, 58, 105);
            hoverScene(app, 0, 199);
            assertThat(active(session).economy().spaceLocal().pendingOffer())
                    .isInstanceOfSatisfying(
                            PendingOfferView.Active.class,
                            offer -> assertThat(offer.actor()).isEqualTo(LocalActor.BARTENDER));
            clickBarQuestion(app, session, 7);
            clickBarQuestion(app, session, 9);
            clickBarQuestion(app, session, 10);
            assertThat(active(session).economy().spaceLocal().pendingOffer()).isInstanceOf(PendingOfferView.None.class);

            // Patron 2 caption must now dynamically read "Spy".
            hoverScene(app, 258, 135);
            assertThat(app.uiState().hoverCaption()).isEqualTo("Spy");

            // 3. First report -> q2 -> q5 (30k) -> q8 reveals Mirach (-1 -> 0); explore Mirach and hire Spy for Morgrul
            // Colony (q9 -> q10 -> q19 -> q23).
            clickScene(app, 258, 135);
            hoverScene(app, 0, 199);
            clickBarQuestion(app, session, 2);
            clickBarQuestion(app, session, 5);
            clickBarQuestion(app, session, 8);
            assertThat(active(session).economy().starMap().systemKnowledge().get("mirach"))
                    .isEqualTo(SystemKnowledge.DISCOVERED);

            markMirachExplored(session, storage, catalogue);
            assertThat(dispatch(session, new GameCommand.OpenSpaceLocal()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            clickScene(app, 258, 135);
            hoverScene(app, 0, 199);
            clickBarQuestion(app, session, 9);
            clickBarQuestion(app, session, 10);
            clickBarQuestion(app, session, 19);
            clickBarQuestion(app, session, 23);
            assertThat(active(session).economy().spaceLocal().activeJobs()).hasSize(1);
            assertThat(active(session).economy().spaceLocal().pendingOffer()).isInstanceOf(PendingOfferView.None.class);

            var local = active(session).economy().spaceLocal();
            assertThat(SpaceLocalAndDiplomacyRenderer.barPatronsVisible(local)[1])
                    .isFalse();

            hoverScene(app, 258, 135);
            assertThat(app.uiState().hoverCaption()).isEmpty();
            clickScene(app, 258, 135);
            assertThat(active(session).economy().spaceLocal().pendingOffer()).isInstanceOf(PendingOfferView.None.class);

            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            IndexedPicture kocsma = app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.KOCSMA);
            // While Spy job timerHours > 0, KOCSMA.PIC background at patron 2's torso (240, 120, 35, 50) must not be
            // covered by PIRATES.PIC overlay.
            assertPictureRegionMatches(canvas, kocsma, 240, 120 - 49, 35, 50, 240, 120, 0x40);
        } finally {
            app.dispose();
        }
    }

    private static void verifyEarthlingsQuoteTier(
            DesktopApplication app,
            PlaySession session,
            IndexedCanvas canvas,
            CharsetGlyphSheet charset,
            int tierQuestionId,
            long expectedPrice) {
        assertThat(dispatch(session, new GameCommand.OpenLocalActor(LocalActor.SPY))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        clickBarQuestion(app, session, 9);
        clickBarQuestion(app, session, 26);
        clickBarQuestionNoAck(app, session, tierQuestionId);
        var offer =
                (PendingOfferView.Active) active(session).economy().spaceLocal().pendingOffer();
        assertThat(offer.replied()).isTrue();
        assertThat(offer.offerPrice()).isEqualTo(expectedPrice);
        String expectedPrefix = offer.replyVariant() == 0 ? "It will be " : "My work will cost ";
        String expectedQuote = expectedPrefix + expectedPrice + " credits.";

        app.renderCpuFrameForTesting();
        if (app.uiState().isTypewriterTyping()) {
            clickScene(app, 80, 160);
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
        } else {
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
        }
        List<String> lines = DesktopDialogueTextCatalogue.wrapLines(expectedQuote, 36, 7);
        for (int r = 0; r < lines.size(); r++) {
            String line = lines.get(r);
            if (!line.isEmpty()) {
                assertTextDrawn(canvas, charset, 6, 134 + (r * 9), 36, line, 0xF9);
            }
        }
        // Unless this is the q20 test that leads directly into accept q23, leave cleanly.
        if (tierQuestionId != 20) {
            clickScene(app, 80, 160);
            assertThat(dispatch(session, new GameCommand.CloseLocalDialogue()).status())
                    .isEqualTo(CommandStatus.APPLIED);
        } else {
            clickScene(app, 80, 160);
        }
    }

    private static void clickBarQuestion(DesktopApplication app, PlaySession session, int targetQuestionId) {
        clickBarQuestionNoAck(app, session, targetQuestionId);
        acknowledgeBarReply(app);
    }

    private static void acknowledgeBarReply(DesktopApplication app) {
        app.renderCpuFrameForTesting();
        if (app.uiState().isTypewriterTyping()) {
            clickScene(app, 80, 160);
        }
        clickScene(app, 80, 160);
    }

    private static void clickBarQuestionNoAck(DesktopApplication app, PlaySession session, int targetQuestionId) {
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
        int sy = 134 + ((matchedRow - 1) * 9) + 4;
        clickScene(app, 40, sy);
    }

    private static void armWave3BarSave(PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(
                session,
                storage,
                catalogue,
                "ui-wave3-bar",
                fx -> fx.credits(500_000L)
                        .storyGrade(4)
                        .editStoryClocks(sc -> sc.toBuilder()
                                .jaanosianSosDone(true)
                                .jaanosianFallDone(true)
                                .morgrulAttack3Done(true)
                                .morgrulAttack3Won(true)
                                .build())
                        .setFactionRelation("morgrul", "amnesty.p7", true, FactionRelation.HOSTILE)
                        .setLocalAvailability(LocalActor.SPY, 2)
                        .setLocalAvailability(LocalActor.SPY_HUNTER, 0)
                        .setLocalAvailability(LocalActor.BARTENDER, 0)
                        .setLocalFlags(Set.of()));
    }

    private static void markMirachExplored(PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(
                session,
                storage,
                catalogue,
                "ui-mirach-explored",
                fx -> fx.setSystemKnowledge("mirach", SystemKnowledge.EXPLORED));
    }

    private static void armSpyDialogueSave(PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(session, storage, catalogue, "ui-spy-topics", fx -> {
            fx.credits(1_500_000L)
                    .storyGrade(3)
                    .editStoryClocks(sc -> sc.toBuilder()
                            .jaanosianSosDone(true)
                            .jaanosianFallDone(true)
                            .morgrulAttack3Won(true)
                            .build());
            for (String sys : List.of("mirach", "lyrae", "orionis", "antares", "phoenix")) {
                fx.setSystemKnowledge(sys, SystemKnowledge.EXPLORED);
            }
            fx.setAllFactionsAliveExcept(
                            Set.of("humans"),
                            FactionRelation.HOSTILE,
                            Map.of("phelonian", FactionRelation.NEUTRAL),
                            Map.of("kall", "amnesty.p6"))
                    .setLocalAvailability(LocalActor.SPY, 2)
                    .setLocalAvailability(LocalActor.SPY_HUNTER, 2)
                    .setLocalFlags(Set.of(SpaceLocalFlag.BARTENDER_SPY_HINT_GIVEN, SpaceLocalFlag.SPY_CONTACTED))
                    .stockHomeItems(Map.of("satellite", 5));
        });
    }

    private static void setFirstSpyJobTimerToOneHour(
            PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(
                session, storage, catalogue, "ui-spy-job-1hr", fx -> fx.setAllLocalJobHours(1));
    }

    private static void armCarrierAndReconSave(
            PlaySession session,
            SaveStorage storage,
            DefinitionCatalogue catalogue,
            String carrierBody,
            String carrierStatus,
            int targetInfoLevel) {
        armCarrierAndReconSave(session, storage, catalogue, carrierBody, carrierStatus, targetInfoLevel, 2);
    }

    private static void armCarrierAndReconSave(
            PlaySession session,
            SaveStorage storage,
            DefinitionCatalogue catalogue,
            String carrierBody,
            String carrierStatus,
            int targetInfoLevel,
            int stock) {
        BundledCampaignFixtures.mutateAndReloadSlot1(
                session,
                storage,
                catalogue,
                "ui-carrier-recon",
                fx -> fx.credits(900_000L)
                        .storyGrade(3)
                        .editStoryClocks(
                                sc -> sc.toBuilder().morgrulAttack3Won(true).build())
                        .markInventionsDone(List.of(
                                "satellite-carrier",
                                "spy-satellite",
                                "spy-ship",
                                "satellite",
                                "solar-plant",
                                "hyperspace-drive"))
                        .stockHomeItems(Map.of(
                                "satellite-carrier", 2,
                                "spy-satellite", 2,
                                "spy-ship", 2,
                                "satellite", stock,
                                "solar-plant", 2))
                        .markBodyKnown("amnesty.p7", targetInfoLevel)
                        .setBodyKnowledge("amnesty.p7", true, targetInfoLevel, false)
                        .setFactionRelation("morgrul", "amnesty.p7", true, FactionRelation.HOSTILE)
                        .clearPlayerFleets()
                        .upsertFleet(
                                "1",
                                "Recon Carrier",
                                FleetKind.CARRIER,
                                FleetStatus.fromKey(carrierStatus).orElseThrow(),
                                carrierBody,
                                0,
                                0,
                                0,
                                Map.of(UnitClass.HUNTER, 1))
                        .upsertFleetSlotAttachments("1", UnitClass.HUNTER, 2, 2, 2, 2)
                        .unlockAllFleetAccess(1L, "1")
                        .appointRole(StaffRole.PILOT, "jack-benson", 20));
    }

    private static void clickToolbarCommand(DesktopApplication app, ToolbarCommand command) {
        ToolbarSlots toolbar = DesktopToolbarResolver.activeToolbar(
                app.session().catalogue(), app.session().gateway().readProjection(), app.uiState());
        int idx = toolbar.indexOf(command).orElse(-1);
        assertThat(idx).as("Expected command %s on toolbar", command).isNotNegative();
        int desiredPage = idx / ToolbarSlots.SLOTS_PER_PAGE;
        if (app.uiState().toolbarPage() != desiredPage) {
            clickScene(app, 295, 16);
        }
        int slot = (idx % ToolbarSlots.SLOTS_PER_PAGE) + 1;
        clickScene(app, ((slot - 1) * 48) + 20, 16);
    }

    private static int countCanvasDiffsInViewport(IndexedCanvas canvas, IndexedPicture background, int startY) {
        int diffs = 0;
        for (int y = startY; y < IndexedCanvas.HEIGHT; y++) {
            for (int x = 0; x < IndexedCanvas.WIDTH; x++) {
                int bgPx = (background.indexAt(x, y - startY) + 0x40) & 0xFF;
                if (canvas.pixelAt(x, y) != bgPx) {
                    diffs++;
                }
            }
        }
        return diffs;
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
        assertThat(glyphPixels)
                .as("Expected non-empty glyph pixels for '%s'", text)
                .isPositive();
    }

    private static PlaySession createGroundDefenceSession(
            DefinitionCatalogue catalogue, ApplicationPreferences prefs, SaveStorage storage, long seedVal)
            throws IOException {
        return PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                seedVal,
                storage,
                () -> LOAD_SEED);
    }

    private static ApplicationPreferences desktopPrefs(Path mediaDir) {
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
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
        dispatch(session, new GameCommand.OpenNewGameSetup());
        dispatch(session, new GameCommand.AdvanceFromNewGameSetup());
        dispatch(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        clickScene(app, 160, 100);
    }

    private static void advanceOneHourStopAtNotice(PlaySession session) {
        int before = active(session).elapsedHours();
        dispatch(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        for (int i = 0; i < 120 && active(session).elapsedHours() == before; i++) {
            if (!(active(session).pendingNotice() instanceof PendingNoticeView.None)) {
                return;
            }
            dispatch(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        }
    }

    private static CommandOutcome dispatch(PlaySession session, GameCommand cmd) {
        CommandOutcome out = dispatchRaw(session, cmd);
        assertThat(out.status()).as("Command %s: %s", cmd, out.detail()).isEqualTo(CommandStatus.APPLIED);
        return out;
    }

    private static CommandOutcome dispatchRaw(PlaySession session, GameCommand cmd) {
        return session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, cmd));
    }

    private static CampaignView.Active active(PlaySession session) {
        return (CampaignView.Active) session.projection().campaign();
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

    private static final class FakeAudioDevice implements AudioDevice {
        @Override
        public boolean isMono() {
            return false;
        }

        @Override
        public void writeSamples(short[] samples, int offset, int numSamples) {
            try {
                Thread.sleep(10L);
            } catch (InterruptedException _) {
                Thread.currentThread().interrupt();
            }
        }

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
