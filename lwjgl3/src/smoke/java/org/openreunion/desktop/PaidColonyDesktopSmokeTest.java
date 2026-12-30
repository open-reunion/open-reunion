package org.openreunion.desktop;

import com.badlogic.gdx.Input;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.facilities.ColonyStarterCatalogue;
import org.openreunion.facilities.SurfaceTerrain;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.persistence.SaveStorage;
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
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FacilityView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.screen.colony.ColonyScreenHotspots;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

/**
 * End-to-end Wayland desktop smoke exercising paid remote colony setup (builder refusal modals, Screen 28
 * KOLONIZ/EPUL/dither/F9 rendering, abort/confirm, ColonyFounded notice, and starter auto-placement) and optional
 * Station Expansion multi-station deployment, Cargo Manifest storage, and Planet Info station count display.
 */
class PaidColonyDesktopSmokeTest {
    private static final String KLATOO = "amnesty.p2";
    private static final String BARADA = "amnesty.p2.m1";

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Paid colonisation and Station Expansion flow pass across desktop frames")
    void runSmoke() throws IOException {
        Path mediaDir = OriginalMediaAssumptions.assumeFloppyDir();
        Path logsDir = tempDir.resolve("logs");
        SmokeTestHarness.withIsolatedLogs(logsDir, () -> runScenario(mediaDir, tempDir));
        SmokeTestHarness.verifyCleanLog(logsDir, "PaidColony");
    }

    private static void runScenario(Path media, Path scratch) throws IOException {
        Path captureDir = SmokeTestHarness.captureSubdir("paid-colony");
        var runner = new SmokeStepRunner(captureDir);
        Path savesDir = scratch.resolve("saves");
        var prefStore = PreferencesPersistence.forFile(scratch.resolve("config/preferences.json"));

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        NewGameSeed seed = seedForPaidColony(catalogue);
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true)
                .with(Improvement.STATION_EXPANSION, true);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(media);
        prefStore.save(prefs);
        SaveStorage storage = new FileSaveStorage(savesDir);
        PlaySession session = PlaySession.forMediaTesting(
                catalogue, seed, prefs, MediaManifestLoader.loadDefault(), SmokeStepRunner.readSmokeSeed(), storage);
        var app = DesktopApplication.forTesting(session, prefs, prefStore);

        // 1. Entry Menu -> New Game Setup -> Hero 1 -> Command Room -> dismiss hero splash.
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
                        a.uiState().heroConfirmationSplash() == null, "Expected splash dismissed"));

        // 2. Open Klatoo COLONY_INFO without a builder -> click CMD_COLONISATION -> refusal modal + "hiba".
        runner.addPreAndRender(
                "open-klatoo-info-no-builder",
                (a, _, _) -> {
                    assertApplied(a.session(), new GameCommand.SelectBody(KLATOO));
                    assertApplied(a.session(), new GameCommand.OpenColonyInfo());
                    a.audioController().clearSfxHistoryForTesting();
                },
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        DesktopToolbarResolver.activeToolbar(
                                        catalogue, a.session().projection(), a.uiState())
                                .contains(ToolbarCommand.COLONISATION),
                        "Expected COLONISATION in Klatoo COLONY_INFO toolbar"));
        addToolbarClick(
                runner,
                "click-colonisation-no-builder",
                catalogue,
                ToolbarCommand.COLONISATION,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.uiState().localModal() != null
                                    && String.join(" ", a.uiState().localModal().lines())
                                            .contains("You have no builder hired!"),
                            "Expected missing builder refusal modal");
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("hiba"),
                            "Expected hiba SFX on builder refusal");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "01-builder-refusal-modal");
                });
        runner.addClick(
                "dismiss-builder-refusal",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().localModal() == null, "Expected builder refusal modal dismissed"));

        // 3. Hire Grade 2 builder, prepare Trade hauler with 2 stations at Barada, deploy 2nd Miner Station under
        // STATION_EXPANSION ON, check Planet Info "Miner Station x2" and Cargo Manifest "20000" capacity.
        runner.addPreAndRender(
                "deploy-station-expansion-outposts",
                (a, _, _) -> {
                    assertApplied(a.session(), new GameCommand.ReturnToCommandRoom());
                    assertApplied(a.session(), new GameCommand.HireCandidate("elanor-brady"));
                    prepareOrbitingTradeFleet(a.session(), BARADA, 2);
                    assertApplied(a.session(), new GameCommand.SelectBody(BARADA));
                    assertApplied(a.session(), new GameCommand.OpenColonyInfo());
                    assertApplied(a.session(), new GameCommand.DeployMinerStation(BARADA));
                    ackAllNotices(a.session());
                    a.audioController().clearSfxHistoryForTesting();
                },
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        DesktopToolbarResolver.activeToolbar(
                                        catalogue, a.session().projection(), a.uiState())
                                .contains(ToolbarCommand.ADD_MINER_STATION),
                        "Expected ADD_MINER_STATION for 2nd station under Station Expansion"));
        addToolbarClick(
                runner, "deploy-second-miner-station", catalogue, ToolbarCommand.ADD_MINER_STATION, (a, _, _, _, _) -> {
                    BodyEconomyView barada = active(a).economy().body(BARADA).orElseThrow();
                    SmokeStepRunner.require(barada.deployedDroids() == 2, "Expected 2 deployed stations on Barada");
                    SmokeStepRunner.require(
                            barada.storageCapacityPerOre() == 20_000L, "Expected 20,000 t capacity with 2 stations");
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("addstat"),
                            "Expected addstat SFX on 2nd station");
                    var admitted = a.session().admittedMediaSet().orElseThrow();
                    CharsetGlyphSheet charset = a.mediaRoles().readCharsetSheet(admitted);
                    assertTextDrawn(a.presenter().canvas(), charset, 194, 149, "Miner Station x2", 0xF9);
                });
        runner.addPreAndRender(
                "check-station-expansion-manifest",
                (a, _, _) -> {
                    SmokeStepRunner.finishAlertFlash(a);
                    assertApplied(a.session(), new GameCommand.OpenFleetControl());
                    assertApplied(a.session(), new GameCommand.OpenCargoManifest());
                },
                (a, _, _, fbw, fbh) -> {
                    var admitted = a.session().admittedMediaSet().orElseThrow();
                    CharsetGlyphSheet charset = a.mediaRoles().readCharsetSheet(admitted);
                    assertTextDrawn(a.presenter().canvas(), charset, 128, 193, "Storage space on planet: 20000", 0xF9);
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "02-station-expansion-manifest");
                });

        // 4. Open Klatoo Colonisation (Screen 28), toggle slot 1 ("Nuclear Plant") & slot 3 ("Builder Plant"),
        // verify visuals & cost label, confirm via CMD_OK_BUILD_IT ("buildcol").
        runner.addPreAndRender(
                "open-klatoo-info-with-builder",
                (a, _, _) -> {
                    assertApplied(a.session(), new GameCommand.SelectBody(KLATOO));
                    assertApplied(a.session(), new GameCommand.OpenColonyInfo());
                    a.audioController().clearSfxHistoryForTesting();
                },
                null);
        addToolbarClick(
                runner, "enter-colonisation-screen28", catalogue, ToolbarCommand.COLONISATION, (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COLONISATION,
                            "Expected NavigationScreen.COLONISATION");
                    SmokeStepRunner.require(
                            DesktopToolbarResolver.activeToolbar(
                                            catalogue, a.session().projection(), a.uiState())
                                    .equals(ColonyScreenHotspots.colonisationToolbar()),
                            "Expected Colonisation toolbar");
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("buildcol"),
                            "Expected buildcol SFX entering Screen 28");
                    var admitted = a.session().admittedMediaSet().orElseThrow();
                    CharsetGlyphSheet charset = a.mediaRoles().readCharsetSheet(admitted);
                    IndexedCanvas canvas = a.presenter().canvas();
                    assertTextDrawn(canvas, charset, 180, 185, "Cost of colony:", 0xF9);
                    assertTextDrawn(canvas, charset, 276, 185, "100000", 0xF9);
                    assertTextDrawn(canvas, charset, 76, 119, "Sorry", 0xF9);
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "03-colonisation-setup");
                });
        runner.addClick(
                "toggle-starter-nuclear",
                SmokeStepRunner.scenePoint(
                        ColonyStarterCatalogue.slot(1).screenX() + 10,
                        ColonyStarterCatalogue.slot(1).screenY() + 10),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).economy().colonisationEditor().totalCost() > 100_000L,
                        "Expected totalCost to increase after toggling Nuclear Plant"));
        runner.addClick(
                "toggle-starter-builder-plant",
                SmokeStepRunner.scenePoint(
                        ColonyStarterCatalogue.slot(3).screenX() + 10,
                        ColonyStarterCatalogue.slot(3).screenY() + 10),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    a.audioController().clearSfxHistoryForTesting();
                    long total = active(a).economy().colonisationEditor().totalCost();
                    var admitted = a.session().admittedMediaSet().orElseThrow();
                    CharsetGlyphSheet charset = a.mediaRoles().readCharsetSheet(admitted);
                    assertTextDrawn(a.presenter().canvas(), charset, 276, 185, Long.toString(total), 0xF9);
                });
        runner.addClick(
                "confirm-colonisation",
                SmokeStepRunner.scenePoint(20, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COLONY_SURFACE,
                            "Expected COLONY_SURFACE after ConfirmColonisation");
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("buildcol"),
                            "Expected buildcol SFX on ConfirmColonisation");
                    SmokeStepRunner.require(
                            active(a).economy().body(KLATOO).orElseThrow().foundingPending(),
                            "Expected Klatoo foundingPending == true");
                });

        // 5. Advance hours until ColonyFounded notice triggers -> verify modal + "message" SFX -> dismiss & inspect
        // auto-placed Klatoo surface starters.
        runner.addPreAndRender(
                "wait-klatoo-colony-founded",
                (a, _, _) -> {
                    assertApplied(a.session(), new GameCommand.ReturnToCommandRoom());
                    PendingNoticeView.ColonyFounded founded = null;
                    for (int h = 0; h < 200; h++) {
                        a.audioController().clearSfxHistoryForTesting();
                        advanceOneHourPreservingFounded(a.session());
                        if (active(a).pendingNotice() instanceof PendingNoticeView.ColonyFounded cf) {
                            founded = cf;
                            break;
                        }
                    }
                    SmokeStepRunner.require(founded != null, "Expected ColonyFounded notice for Klatoo");
                },
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("message"),
                            "Expected message SFX on ColonyFounded");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "04-colony-founded-notice");
                });
        runner.addClick(
                "dismiss-colony-founded-notice",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).pendingNotice() instanceof PendingNoticeView.None,
                        "Expected ColonyFounded notice dismissed"));
        runner.addPreAndRender(
                "open-founded-klatoo-surface",
                (a, _, _) -> {
                    for (int h = 0;
                            h < 240 && !active(a).economy().starterTasks().isEmpty();
                            h++) {
                        advanceOneHourWaitNoAck(a.session());
                        ackAllNotices(a.session());
                    }
                    SmokeStepRunner.require(
                            active(a).economy().starterTasks().isEmpty(), "Expected starterTasks completed");
                    assertApplied(a.session(), new GameCommand.SelectBody(KLATOO));
                    assertApplied(a.session(), new GameCommand.OpenColonySurface());
                },
                (a, _, _, fbw, fbh) -> {
                    List<FacilityView> facs = active(a).economy().facilities().stream()
                            .filter(f -> KLATOO.equals(f.bodyId()))
                            .toList();
                    SmokeStepRunner.require(
                            facs.stream().anyMatch(f -> "command-centre".equals(f.typeId()))
                                    && facs.stream().anyMatch(f -> "nuclear-generator".equals(f.typeId()))
                                    && facs.stream().anyMatch(f -> "builder-plant".equals(f.typeId())),
                            "Expected placed starters + command-centre on Klatoo");
                    SmokeStepRunner.require(
                            facs.stream()
                                    .allMatch(f -> f.column() < SurfaceTerrain.UNPLACED_COORD
                                            && f.row() < SurfaceTerrain.UNPLACED_COORD),
                            "Expected valid terrain placement on Klatoo");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "05-klatoo-founded-surface");
                });

        runner.addClick(
                "surface-back-to-command-room",
                SmokeStepRunner.scenePoint(20, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM before Escape exit"));
        runner.addKeyJustPressed(
                "paid-colony-escape-exit",
                Input.Keys.ESCAPE,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.EXITED,
                        "Expected EXITED on Escape from Command Room"));

        runner.run(app, () -> WindowPreferences.DEFAULTS);
        SmokeTestHarness.verifyPresenterClosed(app, "PaidColony");
        SmokeStepRunner.require(
                app.session().projection().activeScreen() == NavigationScreen.EXITED,
                "PaidColonyDesktopSmokeTest expected EXITED");
        System.out.println("PAID_COLONY_DESKTOP_FRAMES " + runner.summarySuffix());
    }

    private static void addToolbarClick(
            SmokeStepRunner runner,
            String label,
            DefinitionCatalogue catalogue,
            ToolbarCommand command,
            SmokeStepRunner.PostFrameCheck postCheck) {
        double[] cached = new double[2];
        runner.addMove(
                label + ":arm",
                (app, lw, lh) -> {
                    ToolbarSlots toolbar = DesktopToolbarResolver.activeToolbar(
                            catalogue, app.session().projection(), app.uiState());
                    int pageOffset = app.uiState().toolbarPage() * ToolbarSlots.SLOTS_PER_PAGE;
                    for (int i = pageOffset;
                            i < ToolbarSlots.SLOT_COUNT && i < pageOffset + ToolbarSlots.SLOTS_PER_PAGE;
                            i++) {
                        if (toolbar.commandAt(i).filter(cmd -> cmd == command).isPresent()) {
                            double[] pt = SmokeStepRunner.scenePoint(20 + ((i - pageOffset) * 48), 16)
                                    .locate(app, lw, lh);
                            cached[0] = pt[0];
                            cached[1] = pt[1];
                            return pt;
                        }
                    }
                    throw new IllegalStateException("Toolbar command not on active page: " + command);
                },
                null);
        runner.addPress(label + ":press", (_, _, _) -> cached, Input.Buttons.LEFT, false, postCheck);
        runner.addRelease(label + ":release", (_, _, _) -> cached, false, null);
    }

    private static String prepareOrbitingTradeFleet(PlaySession session, String targetBodyId, int stations) {
        assertApplied(session, new GameCommand.HireCandidate("thomas-dempsey"));
        assertApplied(session, new GameCommand.HireCandidate("bruce-jordan"));
        assertApplied(session, new GameCommand.OpenResearch());
        assertApplied(session, new GameCommand.ToggleResearch("transfer-ship"));
        assertApplied(session, new GameCommand.ReturnToCommandRoom());
        for (int h = 0; h < 20; h++) {
            boolean done = active(session).economy().research().projects().stream()
                    .anyMatch(p -> "transfer-ship".equals(p.inventionId()) && p.knowledge() == ResearchKnowledge.DONE);
            if (done) {
                break;
            }
            advanceOneHourWaitNoAck(session);
            ackAllNotices(session);
        }
        assertApplied(session, new GameCommand.OpenShipInfo());
        assertApplied(session, new GameCommand.OpenNewFleetEditor());
        assertApplied(session, new GameCommand.SetNewFleetEditorName("Expansion Haul"));
        assertApplied(session, new GameCommand.CommitNewFleetGroup());
        String fleetId = active(session).economy().fleets().selectedMobileFleetId();
        assertApplied(
                session, new GameCommand.AdjustGroupUnit(fleetId, FleetEquipmentCategory.TRADE_SHIPS, 0, stations));
        assertApplied(
                session,
                new GameCommand.AdjustGroupAttachment(fleetId, FleetEquipmentCategory.TRADE_SHIPS, 0, 3, stations));
        assertApplied(session, new GameCommand.OpenFleetControl());
        assertApplied(session, new GameCommand.ToggleFleetLaunchOrDock(fleetId));
        assertApplied(session, new GameCommand.OpenDestinationPicker());
        assertApplied(session, new GameCommand.OrderFleetMove(fleetId, targetBodyId));
        assertApplied(session, new GameCommand.ReturnToCommandRoom());
        for (int h = 0; h < 120; h++) {
            var fleet = active(session).economy().fleets().playerFleets().stream()
                    .filter(f -> fleetId.equals(f.id()))
                    .findFirst()
                    .orElseThrow();
            if (fleet.status() == FleetStatus.ORBITING && targetBodyId.equals(fleet.targetBodyId())) {
                return fleetId;
            }
            advanceOneHourWaitNoAck(session);
            ackAllNotices(session);
        }
        throw new IllegalStateException("Fleet did not orbit " + targetBodyId);
    }

    private static NewGameSeed seedForPaidColony(DefinitionCatalogue catalogue) throws IOException {
        String raw;
        try (InputStream in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            SmokeStepRunner.require(in != null, "Missing standard.json");
            raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        String patched = replaceRequired(raw, "\"credits\": 120000", "\"credits\": 900000");
        patched = replaceRequired(
                patched, "\"amnesty\\.p3\": \"discoverable-observatory-or-fleet\",", "\"amnesty.p3\": \"discovered\",");
        patched = replaceRequired(
                patched,
                "(\"body\": \"amnesty\\.p2\",\\s*\"surveyed\":)\\s*false(,\\s*\"infoLevel\":)\\s*0",
                "$1 true$2 45");
        patched = replaceRequired(
                patched,
                "(\"body\": \"amnesty\\.p2\\.m1\",\\s*\"surveyed\":)\\s*false(,\\s*\"infoLevel\":)\\s*0",
                "$1 true$2 45");
        patched = replaceRequired(patched, "(\"id\": \"miner-station\",\\s*\"knowledge\": \")unknown\"", "$1done\"");
        patched =
                replaceRequired(patched, "(\"id\": \"transfer-ship\",\\s*\"knowledge\": \")unknown\"", "$1available\"");
        patched = replaceRequired(patched, "(\"id\": \"control-centre\",\\s*\"knowledge\": \")unknown\"", "$1done\"");
        patched = replaceRequired(patched, "\"transfer-ship\": 10000,", "\"transfer-ship\": 10,");
        patched = replaceRequired(
                patched,
                "(\"remoteOres\": \\[\\],\\s*\"items\": \\{[\\s\\S]*?\"miner-station\":)\\s*0(,\\s*\"transfer-ship\":)\\s*0,",
                "$1 4$2 4,");
        return NewGameSeedLoader.decode(patched.getBytes(StandardCharsets.UTF_8), catalogue);
    }

    private static String replaceRequired(String input, String regex, String replacement) {
        String out = input.replaceFirst(regex, replacement);
        SmokeStepRunner.require(!out.equals(input), "Seed JSON regex did not match: " + regex);
        return out;
    }

    private static CampaignView.Active active(DesktopApplication app) {
        return active(app.session());
    }

    private static CampaignView.Active active(PlaySession session) {
        return (CampaignView.Active) session.projection().campaign();
    }

    private static void assertApplied(PlaySession session, GameCommand command) {
        CommandOutcome out =
                session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, command));
        SmokeStepRunner.require(
                out.status() == CommandStatus.APPLIED, "Expected APPLIED for " + command + ", got " + out.detail());
    }

    private static void advanceOneHourPreservingFounded(PlaySession session) {
        int before = active(session).elapsedHours();
        assertApplied(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        for (int i = 0; i < 120 && active(session).elapsedHours() == before; i++) {
            if (active(session).pendingNotice() instanceof PendingNoticeView.ColonyFounded) {
                return;
            }
            if (!(active(session).pendingNotice() instanceof PendingNoticeView.None)) {
                ackAllNotices(session);
                continue;
            }
            assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        }
    }

    private static void advanceOneHourWaitNoAck(PlaySession session) {
        int before = active(session).elapsedHours();
        assertApplied(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        for (int i = 0; i < 120 && active(session).elapsedHours() == before; i++) {
            if (!(active(session).pendingNotice() instanceof PendingNoticeView.None)) {
                return;
            }
            assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        }
    }

    private static void ackAllNotices(PlaySession session) {
        while (session.projection().campaign() instanceof CampaignView.Active activeCampaign
                && !(activeCampaign.pendingNotice() instanceof PendingNoticeView.None)) {
            PendingNoticeView pn = activeCampaign.pendingNotice();
            if (pn instanceof PendingNoticeView.DiscoveryPrompt dp) {
                assertApplied(session, new GameCommand.AcknowledgeDiscoveryNaming(dp.noticeId(), dp.currentName()));
                continue;
            }
            String id = switch (pn) {
                case PendingNoticeView.IdeaReady n -> n.noticeId();
                case PendingNoticeView.CourseCompleted n -> n.noticeId();
                case PendingNoticeView.CivilNotice n -> n.noticeId();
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
                case PendingNoticeView.DiscoveryPrompt _ -> "";
                case PendingNoticeView.None _ -> "";
            };
            assertApplied(session, new GameCommand.AcknowledgeNotice(id));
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
}
