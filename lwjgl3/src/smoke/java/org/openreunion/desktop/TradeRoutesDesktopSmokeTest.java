package org.openreunion.desktop;

import com.badlogic.gdx.Input;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.forces.Forces.StartingForces;
import org.openreunion.i18n.TextKey;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.i18n.TextCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.CampaignSnapshot.BodyKnowledge;
import org.openreunion.persistence.CampaignSnapshot.InventionEntry;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.persistence.StrategicState;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.preferences.WindowPreferences;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.FleetRosterView.TradeRouteAssignment;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

/**
 * End-to-end Wayland desktop smoke exercising Automated Trade Routes: Group Composition Page 1 ADD/DELETE, Destination
 * Picker {@code "trade-route"} stop creation, 5-hour live dwell & ore delivery, Ship Info green LED & status readout,
 * read-only Route Inspector cycling, manual cockpit override, and clean exit across GL frames.
 */
class TradeRoutesDesktopSmokeTest {
    private static final int MAX_DRAIN_NOTICES = 64;

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Trade route creation, inspector rendering, and cargo transfer pass")
    void runSmoke() throws IOException {
        Path mediaDir = OriginalMediaAssumptions.assumeFloppyDir();
        Path logsDir = tempDir.resolve("logs");
        SmokeTestHarness.withIsolatedLogs(logsDir, () -> runScenario(mediaDir, tempDir));
        SmokeTestHarness.verifyCleanLog(logsDir, "TradeRoutes");
    }

    private static void runScenario(Path media, Path scratch) throws IOException {
        Path captureDir = SmokeTestHarness.captureSubdir("trade-routes");
        var runner = new SmokeStepRunner(captureDir);
        Path savesDir = scratch.resolve("saves");
        var prefStore = PreferencesPersistence.forFile(scratch.resolve("config/preferences.json"));

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        NewGameSeed seed = seedWithOresAndCredits(catalogue, 350_000L);
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.TRADE_ROUTES, true)
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(media);
        prefStore.save(prefs);
        SaveStorage storage = new FileSaveStorage(savesDir);
        PlaySession session = PlaySession.forMediaTesting(
                catalogue, seed, prefs, MediaManifestLoader.loadDefault(), SmokeStepRunner.readSmokeSeed(), storage);
        var app = DesktopApplication.forTesting(session, prefs, prefStore);
        var state = new SmokeState();

        // 1. Entry Menu -> New Game Setup -> Hero 1 -> Command Room -> dismiss splash.
        runner.addClick(
                "entry-new-game",
                SmokeStepRunner.scenePoint(160, 62),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.NEW_GAME_SETUP,
                        "Expected NEW_GAME_SETUP"));
        runner.addClick(
                "setup-next",
                (_, lw, lh) -> {
                    DesktopUiLayout.UiRect next =
                            DesktopUiLayout.newGameSetup(lw, lh).nextButton();
                    return new double[] {next.centreX(), next.centreY()};
                },
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.HERO_SELECTION,
                        "Expected HERO_SELECTION"));
        runner.addClick(
                "hero-one",
                SmokeStepRunner.scenePoint(240, 100),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM"));
        runner.addClick(
                "hero-splash-dismiss",
                SmokeStepRunner.scenePoint(160, 100),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().heroConfirmationSplash() == null, "Expected hero splash dismissed"));

        // 2. Prepare Route A + Reserve Hauler and mined Apollo outpost, land on Group Composition (Fleet 1).
        runner.addPreAndRender(
                "prepare-trade-routes",
                (a, _, _) -> prepareTradeRouteFixtures(a, storage, catalogue, state),
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.GROUP_COMPOSITION,
                            "Expected GROUP_COMPOSITION");
                    ToolbarSlots tb = DesktopToolbarResolver.activeToolbar(
                            catalogue, a.session().projection(), a.uiState());
                    SmokeStepRunner.require(
                            tb.commandAt(4)
                                    .filter(cmd -> cmd == ToolbarCommand.ROUTE_ADD)
                                    .isPresent(),
                            "Expected ROUTE_ADD on Group Composition Page 1");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "01-group-comp-page1");
                    AdmittedMediaSet admitted = a.session().admittedMediaSet().orElseThrow();
                    CharsetGlyphSheet charset = a.mediaRoles().readCharsetSheet(admitted);
                    assertTextDrawn(a.presenter().canvas(), charset, 206, 12, "ADD", 0x38);
                });
        runner.addClick(
                "group-add-route",
                SmokeStepRunner.scenePoint(212, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.DESTINATION_PICKER,
                            "Expected DESTINATION_PICKER");
                    AdmittedMediaSet admitted = a.session().admittedMediaSet().orElseThrow();
                    CharsetGlyphSheet charset = a.mediaRoles().readCharsetSheet(admitted);
                    assertAddTradeRouteBannerDrawn(a.presenter().canvas(), charset, 10, 188);
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "02-route-picker-empty");
                });

        // 4. Pick Stop 1 (New Earth) via right-click -> zoom into New Earth -> pick Stop 2 (Apollo) -> click OK.
        runner.addClick(
                "pick-stop1-new-earth",
                locateBodyCursor(catalogue, "amnesty.p5"),
                Input.Buttons.RIGHT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.uiState().fleet().tradeRouteDraftStops().equals(List.of("amnesty.p5")),
                            "Expected Stop 1 amnesty.p5 in draft list");
                    AdmittedMediaSet admitted = a.session().admittedMediaSet().orElseThrow();
                    CharsetGlyphSheet charset = a.mediaRoles().readCharsetSheet(admitted);
                    assertTextDrawn(a.presenter().canvas(), charset, 4, 52, "1 U New Earth", 0x34);
                });
        runner.addClick(
                "zoom-new-earth",
                locateBodyCursor(catalogue, "amnesty.p5"),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        "amnesty.p5".equals(a.uiState().survey().starMapZoomedBodyId()),
                        "Expected zoomed into New Earth"));
        runner.addClick(
                "pick-stop2-apollo",
                locateBodyCursor(catalogue, "amnesty.p5.m1"),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.uiState().fleet().tradeRouteDraftStops().equals(List.of("amnesty.p5", "amnesty.p5.m1")),
                            "Expected 2 draft stops [New Earth, Apollo]");
                    AdmittedMediaSet admitted = a.session().admittedMediaSet().orElseThrow();
                    CharsetGlyphSheet charset = a.mediaRoles().readCharsetSheet(admitted);
                    assertTextDrawn(a.presenter().canvas(), charset, 4, 61, "2 L Apollo", 0x38);
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "03-route-picker-2stops");
                });
        runner.addClick(
                "commit-route-ok", SmokeStepRunner.scenePoint(120, 16), Input.Buttons.LEFT, false, (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.GROUP_COMPOSITION,
                            "Expected return to GROUP_COMPOSITION after route OK");
                    PlayerFleetView f1 = findFleet(a, state.fleet1Id);
                    SmokeStepRunner.require(
                            f1.tradeRoute() instanceof TradeRouteAssignment.Active,
                            "Expected active trade route on Fleet 1");
                });

        // 5. Advance live hours until cargo loads at Apollo and delivers at New Earth (5h dwell both ends).
        runner.addPreAndRender(
                "run-live-route-cycle",
                (a, _, _) -> {
                    long homeBefore = totalHomeOres(a);
                    boolean sawCargo = false;
                    boolean delivered = false;
                    for (int h = 0; h < 60; h++) {
                        ackAllNotices(a.session());
                        PlayerFleetView f1 = findFleet(a, state.fleet1Id);
                        if (f1.usedCargoSpaceTonnes() > 0L) {
                            sawCargo = true;
                        }
                        if (sawCargo && totalHomeOres(a) > homeBefore) {
                            delivered = true;
                            break;
                        }
                        advanceOneHour(a.session());
                    }
                    SmokeStepRunner.require(sawCargo, "Expected Route A to load ore at Apollo");
                    SmokeStepRunner.require(delivered, "Expected Route A to deliver ore to New Earth");
                },
                null);

        // 6. Inspect SHIP_INFO green LED (Fleet 2 selected -> Fleet 1 unselected green LED) + Inspector Screen 39.
        runner.addPreAndRender(
                "open-ship-info-green-led",
                (a, _, _) -> {
                    assertApplied(a.session(), new GameCommand.SelectFleetGroup(state.fleet2Id));
                    assertApplied(a.session(), new GameCommand.OpenShipInfo());
                },
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.presenter().canvas().pixelAt(7, 67) == 0x39,
                            "Expected bright green LED centre on unselected active-route Fleet 1");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "04-ship-info-green-led");
                });
        runner.addPreAndRender(
                "open-route-inspector",
                (a, _, _) -> {
                    assertApplied(a.session(), new GameCommand.SelectFleetGroup(state.fleet1Id));
                    assertApplied(a.session(), new GameCommand.OpenTradeRouteInspector());
                },
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.TRADE_ROUTE_INSPECTOR,
                            "Expected TRADE_ROUTE_INSPECTOR");
                    AdmittedMediaSet admitted = a.session().admittedMediaSet().orElseThrow();
                    CharsetGlyphSheet charset = a.mediaRoles().readCharsetSheet(admitted);
                    assertTransparentTextDrawn(a.presenter().canvas(), charset, 30, 98, "HUB", 0x34);
                    assertTransparentTextDrawn(a.presenter().canvas(), charset, 30, 110, "LD", 0x38);
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "05-route-inspector");
                });

        // 7. Cycle '>' to Reserve Hauler -> '<' back to Route A -> click inside table row (read-only zero effect).
        runner.addClick(
                "inspector-next-trade-group",
                SmokeStepRunner.scenePoint(135, 58),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            state.fleet2Id.equals(active(a).economy().fleets().selectedMobileFleetId()),
                            "Expected '>' to select Fleet 2");
                    state.visualRevBeforeReadOnlyClick =
                            a.session().visualRevisionFor(a.session().projection());
                });
        runner.addClick(
                "inspector-row-readonly-click",
                SmokeStepRunner.scenePoint(100, 100),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().visualRevisionFor(a.session().projection()) == state.visualRevBeforeReadOnlyClick
                                && a.session().projection().activeScreen() == NavigationScreen.TRADE_ROUTE_INSPECTOR
                                && state.fleet2Id.equals(
                                        active(a).economy().fleets().selectedMobileFleetId())
                                && findFleet(a, state.fleet1Id).tradeRoute() instanceof TradeRouteAssignment.Active
                                && findFleet(a, state.fleet2Id).tradeRoute() instanceof TradeRouteAssignment.None,
                        "Expected Route Inspector rows strictly read-only"));
        runner.addClick(
                "inspector-prev-trade-group",
                SmokeStepRunner.scenePoint(12, 58),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        state.fleet1Id.equals(active(a).economy().fleets().selectedMobileFleetId()),
                        "Expected '<' to return to Fleet 1"));

        // 8. Delete route via Group Composition Page 1 and clean Escape exit from Command Room.
        runner.addClick(
                "inspector-to-group",
                SmokeStepRunner.scenePoint(168, 16), // CMD_GROUP in slot 3
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.GROUP_COMPOSITION,
                        "Expected GROUP_COMPOSITION"));
        runner.addClick(
                "group-delete-route",
                SmokeStepRunner.scenePoint(212, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        findFleet(a, state.fleet1Id).tradeRoute() instanceof TradeRouteAssignment.None,
                        "Expected route deleted via Page 1 DEL"));
        runner.addClick(
                "click-back-to-room",
                SmokeStepRunner.scenePoint(20, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM"));
        runner.addKeyJustPressed(
                "trade-routes-escape-exit",
                Input.Keys.ESCAPE,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.EXITED,
                        "Expected EXITED on Escape from Command Room"));

        runner.run(app, () -> WindowPreferences.DEFAULTS);
        SmokeTestHarness.verifyPresenterClosed(app, "TradeRoutes");
        SmokeStepRunner.require(
                app.session().projection().activeScreen() == NavigationScreen.EXITED,
                "TradeRoutesDesktopSmokeTest expected EXITED");
        System.out.println("TRADE_ROUTES_DESKTOP_FRAMES " + runner.summarySuffix());
    }

    private static SmokeStepRunner.CursorLocator locateBodyCursor(DefinitionCatalogue catalogue, String bodyId) {
        return (a, lw, lh) -> {
            var placement =
                    StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                                    catalogue, active(a), a.uiState().survey())
                            .stream()
                            .filter(p -> bodyId.equals(p.bodyId()))
                            .findFirst()
                            .orElseThrow();
            int sx = placement.x() + (placement.size() / 2);
            int sy = placement.y() + (placement.size() / 2);
            var vp = OriginalCanvasPresenter.logicalViewport(lw, lh).sceneToViewport(sx + 0.5, sy + 0.5);
            return new double[] {vp.x(), vp.y()};
        };
    }

    private static void prepareTradeRouteFixtures(
            DesktopApplication app, SaveStorage storage, DefinitionCatalogue catalogue, SmokeState state) {
        PlaySession session = app.session();
        assertApplied(session, new GameCommand.OpenPersonnel());
        assertApplied(session, new GameCommand.HireCandidate("thomas-dempsey"));
        assertApplied(session, new GameCommand.HireCandidate("bruce-jordan"));
        assertApplied(session, new GameCommand.ReturnToCommandRoom());
        assertApplied(session, new GameCommand.OpenCampaignDisk());
        assertApplied(session, new GameCommand.RequestSave(1, "route-base"));
        CampaignSnapshot baseSnap =
                ((SaveStorage.LoadResult.Loaded) storage.read(new SaveSlot.ManualSlot(1), catalogue)).snapshot();

        CampaignSnapshot readySnap = prepareSnapshot(catalogue, baseSnap);
        storage.write(new SaveSlot.ManualSlot(2), SaveKind.MANUAL, readySnap);
        assertApplied(session, new GameCommand.OpenCampaignDisk());
        assertApplied(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)));

        // Claim Apollo with 1 Miner Station and wait for ore before starting route.
        assertApplied(session, new GameCommand.OpenShipInfo());
        assertApplied(session, new GameCommand.OpenNewFleetEditor());
        assertApplied(session, new GameCommand.SetNewFleetEditorName("Route A"));
        assertApplied(session, new GameCommand.CycleNewFleetEditorKind());
        assertApplied(session, new GameCommand.CommitNewFleetGroup());
        state.fleet1Id =
                active(app).economy().fleets().playerFleets().getFirst().id();
        assertApplied(
                session, new GameCommand.AdjustGroupUnit(state.fleet1Id, FleetEquipmentCategory.TRADE_SHIPS, 0, 1));
        assertApplied(
                session,
                new GameCommand.AdjustGroupAttachment(state.fleet1Id, FleetEquipmentCategory.TRADE_SHIPS, 0, 3, 1));

        assertApplied(session, new GameCommand.OpenFleetControl());
        assertApplied(session, new GameCommand.ToggleFleetLaunchOrDock(state.fleet1Id));
        assertApplied(session, new GameCommand.OpenDestinationPicker());
        assertApplied(session, new GameCommand.OrderFleetMove(state.fleet1Id, "amnesty.p5.m1"));
        for (int h = 0; h < 20; h++) {
            ackAllNotices(session);
            if (findFleet(app, state.fleet1Id).status() == FleetStatus.ORBITING) {
                break;
            }
            advanceOneHour(session);
        }
        assertApplied(session, new GameCommand.DeployMinerStation("amnesty.p5.m1"));
        ackAllNotices(session);

        assertApplied(session, new GameCommand.OpenDestinationPicker());
        assertApplied(session, new GameCommand.OrderFleetMove(state.fleet1Id, "amnesty.p5"));
        for (int h = 0; h < 20; h++) {
            ackAllNotices(session);
            if (findFleet(app, state.fleet1Id).status() == FleetStatus.ORBITING) {
                break;
            }
            advanceOneHour(session);
        }
        assertApplied(session, new GameCommand.OpenFleetControl());
        assertApplied(session, new GameCommand.ToggleFleetLaunchOrDock(state.fleet1Id));
        ackAllNotices(session);
        for (int h = 0; h < 24; h++) {
            var ores = active(app).economy().body("amnesty.p5.m1").orElseThrow().ores();
            long total =
                    ores.detoxin() + ores.energon() + ores.kremir() + ores.lepitium() + ores.raenium() + ores.texon();
            if (total >= 20L) {
                break;
            }
            advanceOneHour(session);
            ackAllNotices(session);
        }

        // Create second Trade Group ("Reserve Hauler") at New Earth, then re-select Route A on Group Composition.
        assertApplied(session, new GameCommand.OpenShipInfo());
        assertApplied(session, new GameCommand.OpenNewFleetEditor());
        assertApplied(session, new GameCommand.SetNewFleetEditorName("Reserve Hauler"));
        assertApplied(session, new GameCommand.CycleNewFleetEditorKind());
        assertApplied(session, new GameCommand.CommitNewFleetGroup());
        state.fleet2Id = active(app).economy().fleets().playerFleets().getLast().id();
        assertApplied(
                session, new GameCommand.AdjustGroupUnit(state.fleet2Id, FleetEquipmentCategory.TRADE_SHIPS, 0, 1));
        assertApplied(session, new GameCommand.OpenShipInfo());
        assertApplied(session, new GameCommand.SelectFleetGroup(state.fleet1Id));
        assertApplied(session, new GameCommand.OpenGroupComposition(false));
    }

    private static CampaignSnapshot prepareSnapshot(DefinitionCatalogue catalogue, CampaignSnapshot base) {
        var updatedBodies =
                new ArrayList<BodyKnowledge>(base.universe().bodies().size());
        for (var bk : base.universe().bodies()) {
            if ("amnesty.p5.m1".equals(bk.body().toBodyId().value())) {
                updatedBodies.add(new BodyKnowledge(bk.body(), true, 20, true));
            } else {
                updatedBodies.add(bk);
            }
        }
        var universe = new UniverseKnowledge(
                base.universe().names(),
                base.universe().systems(),
                base.universe().planets(),
                updatedBodies);
        var inventions = new ArrayList<InventionEntry>(base.inventions().size());
        for (var inv : base.inventions()) {
            String id = inv.id().value();
            if ("satellite".equals(id)
                    || "trade-ship".equals(id)
                    || "miner-station".equals(id)
                    || "transfer-ship".equals(id)
                    || "miner-droid".equals(id)) {
                inventions.add(new InventionEntry(inv.id(), ResearchKnowledge.DONE, -1));
            } else {
                inventions.add(inv);
            }
        }
        OpeningRecords recs = base.strategic().records();
        var researchWork = new LinkedHashMap<>(recs.researchWork());
        for (String id : List.of("satellite", "trade-ship", "miner-station", "transfer-ship", "miner-droid")) {
            researchWork.put(id, 0);
        }
        var items = new LinkedHashMap<>(recs.items());
        items.put("transfer-ship", 2);
        items.put("miner-station", 1);
        var updatedRecs = new OpeningRecords(
                recs.colonies(),
                recs.deployments(),
                recs.retainedConstructionPower(),
                recs.candidateMemory(),
                researchWork,
                recs.queue(),
                recs.pieceWork(),
                items,
                recs.localAvailability());
        var strategic = new StrategicState(
                base.strategic().politics(),
                base.strategic().forces(),
                updatedRecs,
                base.strategic().economy());
        var updatedFacilities = new ArrayList<CampaignSnapshot.FacilityEntry>(base.facilities());
        long nextSeq = base.facilityAllocatorLastSequence();
        boolean hasHomeSpaceport = updatedFacilities.stream()
                .anyMatch(f -> "spaceport".equals(f.installation().type().value())
                        && "amnesty.p5"
                                .equals(f.installation()
                                        .site()
                                        .body()
                                        .toBodyId()
                                        .value()));
        if (!hasHomeSpaceport) {
            var spType = catalogue.facilityTypes().stream()
                    .map(f -> f.id())
                    .filter(id -> "spaceport".equals(id.value()))
                    .findFirst()
                    .orElseThrow();
            var homeBody = base.facilities().getFirst().installation().site().body();
            nextSeq++;
            updatedFacilities.add(new CampaignSnapshot.FacilityEntry(
                    nextSeq,
                    new FacilityInstallation(
                            spType,
                            new FacilityInstallation.Site(homeBody, 5, 5),
                            new FacilityInstallation.Work(0, 100),
                            new FacilityInstallation.Operation(true, 0, 0, 100))));
        }
        return new CampaignSnapshot(
                base.campaignId(),
                base.capturedRevision(),
                base.heroId(),
                base.improvements(),
                base.ruleSetId(),
                base.ruleSetRevision(),
                base.catalogueSetId(),
                base.catalogueFingerprint(),
                base.date(),
                base.opportunityCounter(),
                base.continuation(),
                base.admittedPhase(),
                base.admittedContext(),
                base.activeScreen(),
                base.credits(),
                base.homeOres(),
                base.productionRate(),
                base.storyGrade(),
                base.sampledDeadline(),
                base.elapsedHours(),
                universe,
                updatedFacilities,
                nextSeq,
                inventions,
                base.noticeAllocatorLastSequence(),
                strategic);
    }

    private static long totalHomeOres(DesktopApplication app) {
        var o = active(app).economy().body("amnesty.p5").orElseThrow().ores();
        return o.detoxin() + o.energon() + o.kremir() + o.lepitium() + o.raenium() + o.texon();
    }

    private static void advanceOneHour(PlaySession session) {
        int before = ((CampaignView.Active) session.projection().campaign()).elapsedHours();
        assertApplied(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        for (int tick = 0; tick < 120; tick++) {
            var now = (CampaignView.Active) session.projection().campaign();
            if (now.elapsedHours() > before || !(now.pendingNotice() instanceof PendingNoticeView.None)) {
                return;
            }
            dispatch(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        }
    }

    private static void ackAllNotices(PlaySession session) {
        String previousNoticeId = null;
        for (int drained = 0; drained <= MAX_DRAIN_NOTICES; drained++) {
            if (!(session.projection().campaign() instanceof CampaignView.Active activeCampaign)) {
                return;
            }
            PendingNoticeView pn = activeCampaign.pendingNotice();
            if (pn instanceof PendingNoticeView.None) {
                return;
            }
            SmokeStepRunner.require(
                    drained < MAX_DRAIN_NOTICES,
                    "Exceeded " + MAX_DRAIN_NOTICES + " notice acknowledgements; last pending notice: " + pn);
            String id = switch (pn) {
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
                case PendingNoticeView.ColonyFounded founded -> founded.noticeId();
                case PendingNoticeView.CampaignAlert alert -> alert.noticeId();
                case PendingNoticeView.None _ -> "";
            };
            SmokeStepRunner.require(
                    !id.equals(previousNoticeId), "AcknowledgeNotice did not clear or advance notice " + pn);
            previousNoticeId = id;
            assertApplied(session, new GameCommand.AcknowledgeNotice(id));
        }
    }

    private static void assertAddTradeRouteBannerDrawn(IndexedCanvas actual, CharsetGlyphSheet charset, int x, int y) {
        String banner = TextCatalogueLoader.loadEnglish().get(TextKey.ROUTE_BUILDER_BANNER);
        var ref = new IndexedCanvas();
        CharsetBlitter.drawText6x8(ref, charset, x, y, 18, banner, 0xFC);
        int widthPx = 18 * CharsetGlyphSheet.GLYPH_WIDTH;
        for (int dy = 0; dy < CharsetGlyphSheet.GLYPH_HEIGHT; dy++) {
            for (int dx = 0; dx < widthPx; dx++) {
                int actualPx = actual.pixelAt(x + dx, y + dy);
                int refPx = ref.pixelAt(x + dx, y + dy);
                SmokeStepRunner.require(
                        actualPx == refPx,
                        "ADD TRADE ROUTE pixel mismatch at (%d,%d): expected 0x%02X got 0x%02X"
                                .formatted(x + dx, y + dy, refPx, actualPx));
            }
        }
    }

    private static void assertTransparentTextDrawn(
            IndexedCanvas actual, CharsetGlyphSheet charset, int x, int y, String text, int colour) {
        var ref = new IndexedCanvas();
        ref.fillRect(x, y, text.length() * 6, 8, 0x00);
        CharsetBlitter.drawTransparentText6x8(ref, charset, x, y, text.length(), text, colour);
        for (int dy = 0; dy < 8 && (y + dy) < IndexedCanvas.HEIGHT; dy++) {
            for (int dx = 0; dx < text.length() * 6 && (x + dx) < IndexedCanvas.WIDTH; dx++) {
                int refPx = ref.pixelAt(x + dx, y + dy);
                if (refPx != 0x00) {
                    SmokeStepRunner.require(
                            actual.pixelAt(x + dx, y + dy) == refPx,
                            "Pixel mismatch at (%d,%d) for '%s'".formatted(x + dx, y + dy, text));
                }
            }
        }
    }

    private static void assertTextDrawn(
            IndexedCanvas actual, CharsetGlyphSheet charset, int x, int y, String text, int colour) {
        var ref = new IndexedCanvas();
        ref.fillRect(x, y, text.length() * 6, 8, 0x00);
        CharsetBlitter.drawText6x8(ref, charset, x, y, text.length(), text, colour);
        for (int dy = 0; dy < 8 && (y + dy) < IndexedCanvas.HEIGHT; dy++) {
            for (int dx = 0; dx < text.length() * 6 && (x + dx) < IndexedCanvas.WIDTH; dx++) {
                int refPx = ref.pixelAt(x + dx, y + dy);
                if (refPx != 0x00) {
                    SmokeStepRunner.require(
                            actual.pixelAt(x + dx, y + dy) == refPx,
                            "Pixel mismatch at (%d,%d) for '%s'".formatted(x + dx, y + dy, text));
                }
            }
        }
    }

    private static NewGameSeed seedWithOresAndCredits(DefinitionCatalogue catalogue, long credits) throws IOException {
        try (var in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            SmokeStepRunner.require(in != null, "Missing standard.json seed");
            String raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            raw = raw.replaceFirst("\"credits\":\\s*\\d+", "\"credits\": " + credits);
            raw = raw.replaceFirst("\"capacityThousands\":\\s*0", "\"capacityThousands\": 5");
            NewGameSeed decoded = NewGameSeedLoader.decode(raw.getBytes(StandardCharsets.UTF_8), catalogue);
            StartingForces unlockedForces = new StartingForces(
                    decoded.forces().localForces(),
                    decoded.forces().garrisons(),
                    decoded.forces().foreignForces(),
                    true,
                    List.of(true, true, true, true));
            return new NewGameSeed(
                    decoded.catalogueSetId(),
                    decoded.catalogueFingerprint(),
                    decoded.date(),
                    decoded.credits(),
                    decoded.homeOres(),
                    decoded.productionRate(),
                    decoded.storyGrade(),
                    decoded.universe(),
                    decoded.inventions(),
                    decoded.politics(),
                    unlockedForces,
                    decoded.records());
        }
    }

    private static CommandOutcome dispatch(PlaySession session, GameCommand cmd) {
        return session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, cmd));
    }

    private static void assertApplied(PlaySession session, GameCommand cmd) {
        CommandOutcome out = dispatch(session, cmd);
        SmokeStepRunner.require(
                out.status() == CommandStatus.APPLIED,
                "Expected APPLIED for " + cmd + " but got " + out.status() + ": " + out.detail());
    }

    private static PlayerFleetView findFleet(DesktopApplication app, String fleetId) {
        return active(app).economy().fleets().playerFleets().stream()
                .filter(f -> fleetId.equals(f.id()))
                .findFirst()
                .orElseThrow();
    }

    private static CampaignView.Active active(DesktopApplication app) {
        return (CampaignView.Active) app.session().projection().campaign();
    }

    private static final class SmokeState {
        String fleet1Id;
        String fleet2Id;
        long visualRevBeforeReadOnlyClick;
    }
}
