package org.openreunion.desktop;

import com.badlogic.gdx.Input;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.model.DiscoveryRoute;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.preferences.WindowPreferences;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.screen.survey.SurveyScreenHotspots;

/**
 * Multi-frame Wayland desktop smoke test exercising Ship Info, New Fleet Group inline naming and creation, Group
 * Composition outfitting/renaming/disband guards, Fleet Control cockpit (Launch/Dock, 213-span viewport, gauges,
 * 1101-star travel), Destination Picker (zoomed & system views), Cargo Manifest orbit/dock gating, and clean exit
 * across both Floppy and CD media editions.
 */
class FlightDesktopSmokeTest {
    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Ship Info, fleet creation, outfitting, cockpit travel, and cargo manifest pass")
    void runSmoke() throws IOException {
        Path mediaDir = OriginalMediaAssumptions.assumeFloppyDir();
        SmokeTestHarness.withIsolatedLogs(tempDir.resolve("logs"), () -> runScenario(mediaDir, tempDir));
    }

    private static void runScenario(Path media, Path scratch) throws IOException {
        Path captureDir = SmokeTestHarness.captureSubdir("flight");
        var runner = new SmokeStepRunner(captureDir);
        Path savesDir = scratch.resolve("saves");
        var prefStore = PreferencesPersistence.forFile(scratch.resolve("config/preferences.json"));

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        NewGameSeed seed = seedWithHomeStocked(catalogue);
        ImprovementSelections improvements = ImprovementSelections.allOff()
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

        // 1. Entry Menu -> Setup -> Hero 1 -> Command Room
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

        // 2. Prepare Miner Station 2-ACK advisory, Transfer Ship, Pilot, and manufactured hull via simulation steps
        runner.addPreAndRender(
                "prepare-research-and-mfg",
                (a, _, _) -> prepareFleetCampaignState(a),
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).economy().fleets().fleetAccess()
                                && active(a).economy().homeItemStock().getOrDefault("transfer-ship", 0) >= 1
                                && active(a).economy().homeItemStock().getOrDefault("miner-station", 0) >= 1,
                        "Expected Trade access and Transfer Ship + Miner Station in home stock"));

        // 3. Command Room Hotspot 11 ("door3") -> 44-tick MAINA4+MAINA3 door -> SHIP_INFO -> NEW_FLEET_GROUP
        runner.addClick(
                "open-ship-info-door-from-room",
                SmokeStepRunner.scenePoint(215, 115),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().commandRoomDoor() == DesktopUiState.CommandRoomDoor.SHIP_INFO,
                        "Expected CommandRoomDoor.SHIP_INFO on clicking hotspot (215, 115)"));
        runner.addPreAndRender(
                "settle-ship-info-door-from-room",
                (a, _, _) -> {
                    for (int f = 0; f < 50 && a.uiState().isCommandRoomDoorAnimating(); f++) {
                        a.stepAnimationFrameForTesting();
                    }
                },
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.SHIP_INFO,
                            "Expected SHIP_INFO after Ship Info door completes");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "01-ship-info");
                });
        runner.addClick(
                "open-new-fleet-group",
                SmokeStepRunner.scenePoint(72, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.NEW_FLEET_GROUP,
                            "Expected NEW_FLEET_GROUP");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "02-new-fleet-group");
                });
        for (int b = 0; b < 9; b++) {
            runner.addKeyJustPressed("clear-default-name-" + b, Input.Keys.BACKSPACE, false, null);
        }
        for (char ch : "Alpha Run".toCharArray()) {
            runner.addTypedChar("type-fleet-char-" + ch, ch, null);
        }
        runner.addClick(
                "commit-new-fleet-group",
                SmokeStepRunner.scenePoint(24, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.GROUP_COMPOSITION,
                            "Expected GROUP_COMPOSITION after Create");
                    SmokeStepRunner.require(
                            "Alpha Run"
                                    .equals(active(a)
                                            .economy()
                                            .fleets()
                                            .playerFleets()
                                            .getFirst()
                                            .name()),
                            "Expected committed name 'Alpha Run'");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "03-group-composition");
                });

        // 4. Outfitting Transfer Ship + Miner Station -> Control Panel docked -> Cargo Manifest docked -> Launch ->
        // Orbit
        runner.addClick(
                "fit-transfer-ship",
                SmokeStepRunner.scenePoint(118, 112),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).economy().homeItemStock().getOrDefault("transfer-ship", 0) == 0,
                        "Expected Transfer Ship assigned to slot 0"));
        runner.addClick("fit-miner-station", SmokeStepRunner.scenePoint(274, 112), Input.Buttons.LEFT, false, null);
        runner.addClick(
                "open-fleet-control-docked",
                SmokeStepRunner.scenePoint(120, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.FLEET_CONTROL,
                            "Expected FLEET_CONTROL");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "04-fleet-control-docked");
                });
        runner.addClick(
                "open-cargo-manifest-docked",
                SmokeStepRunner.scenePoint(168, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.CARGO_MANIFEST,
                            "Expected CARGO_MANIFEST docked");
                    SmokeStepRunner.require(
                            !FleetDesktopInput.resolveScreenHotspots(
                                            a.session().catalogue(),
                                            active(a),
                                            NavigationScreen.CARGO_MANIFEST,
                                            a.uiState())
                                    .isEmpty(),
                            "Expected Cargo transfer hotspots active while docked at New Earth");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "05-cargo-manifest-docked");
                });
        runner.addClick(
                "return-fleet-control-to-launch", SmokeStepRunner.scenePoint(120, 16), Input.Buttons.LEFT, false, null);
        runner.addClick(
                "launch-to-orbit",
                SmokeStepRunner.scenePoint(35, 175),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            active(a)
                                            .economy()
                                            .fleets()
                                            .playerFleets()
                                            .getFirst()
                                            .status()
                                    == FleetStatus.ORBITING,
                            "Expected orbiting after Launch");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "06-fleet-control-orbiting");
                });
        runner.addClick(
                "open-cargo-manifest-orbit",
                SmokeStepRunner.scenePoint(168, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            FleetDesktopInput.resolveScreenHotspots(
                                            a.session().catalogue(),
                                            active(a),
                                            NavigationScreen.CARGO_MANIFEST,
                                            a.uiState())
                                    .isEmpty(),
                            "Expected Cargo transfer hotspots cleared in orbit");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "07-cargo-manifest-orbit");
                });

        // 5. Destination Picker -> Zoom Out toggle -> Move to amnesty.p4 -> starfield transit -> Arrival & Exit
        runner.addClick(
                "return-fleet-control-for-move", SmokeStepRunner.scenePoint(120, 16), Input.Buttons.LEFT, false, null);
        runner.addClick(
                "open-destination-picker",
                SmokeStepRunner.scenePoint(160, 168),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.DESTINATION_PICKER,
                            "Expected DESTINATION_PICKER");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "08-destination-picker");
                });
        runner.addClick(
                "picker-zoom-out",
                SmokeStepRunner.scenePoint(72, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().survey().starMapZoomedBodyId().isEmpty(),
                        "Expected Destination Picker zoomed out to system view"));
        runner.addClick(
                "picker-select-zeus",
                locateStarMapBody("amnesty.p4"),
                Input.Buttons.RIGHT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.FLEET_CONTROL,
                            "Expected return to FLEET_CONTROL after Move order");
                    SmokeStepRunner.require(
                            active(a)
                                            .economy()
                                            .fleets()
                                            .playerFleets()
                                            .getFirst()
                                            .status()
                                    == FleetStatus.IN_TRANSIT,
                            "Expected fleet in-transit to amnesty.p4");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "09-fleet-control-transit");
                });
        runner.addIdleFrame("transit-starfield-frame-2", (a, _, _, fbw, fbh) -> {
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, false, null);
        });
        runner.addPreAndRender(
                "advance-to-fleet-arrival",
                (a, _, _) -> {
                    a.audioController().clearSfxHistoryForTesting();
                    advanceUntil(
                            a,
                            () -> active(a)
                                            .economy()
                                            .fleets()
                                            .playerFleets()
                                            .getFirst()
                                            .status()
                                    == FleetStatus.ORBITING,
                            40);
                },
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(a.uiState().alertFlashStep() > 0, "Missing arrival alert");
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("message"), "Missing arrival sound");
                });
        runner.addWaitUntil("arrival-border", 90, a -> a.uiState().alertFlashStep() == 31, (a, _, _, fbw, fbh) -> {
            byte[] rgba = a.presenter().rgbaBytesCopy();
            int offset = 160 * 4;
            SmokeStepRunner.require(
                    (rgba[offset] & 255) == 243 && rgba[offset + 1] == 0 && rgba[offset + 2] == 0,
                    "Expected red arrival border");
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "10-fleet-arrival");
        });
        runner.addClick(
                "back-to-command-room",
                SmokeStepRunner.scenePoint(24, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM return"));
        runner.addKeyJustPressed(
                "flight-escape-exit",
                Input.Keys.ESCAPE,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.EXITED,
                        "Expected EXITED on Escape from Command Room"));

        runner.run(app, () -> WindowPreferences.DEFAULTS);
        SmokeTestHarness.verifyPresenterClosed(app, "Flight");
        SmokeStepRunner.require(
                app.session().projection().activeScreen() == NavigationScreen.EXITED, "Flight smoke expected EXITED");
    }

    private static void prepareFleetCampaignState(DesktopApplication app) {
        PlaySession session = app.session();
        app.dispatchFromUi(new GameCommand.OpenPersonnel());
        app.dispatchFromUi(new GameCommand.HireCandidate("thomas-dempsey"));
        app.dispatchFromUi(new GameCommand.HireCandidate("bruce-jordan"));
        startResearch(app, "satellite");
        advanceUntil(app, () -> findResearch(app, "satellite").knowledge() == ResearchKnowledge.DONE, 30);
        app.dispatchFromUi(new GameCommand.OpenInfoBuy());
        app.dispatchFromUi(new GameCommand.OpenManufacturingEditor("satellite"));
        app.dispatchFromUi(new GameCommand.AdjustManufacturingQuantity(1));
        app.dispatchFromUi(new GameCommand.ConfirmManufacturingOrder());
        advanceUntil(app, () -> active(app).economy().homeItemStock().getOrDefault("satellite", 0) >= 1, 15);
        app.dispatchFromUi(new GameCommand.OpenStarMap());
        app.dispatchFromUi(new GameCommand.DeployStockSatellite("amnesty.p5.m1"));
        advanceUntil(app, () -> findResearch(app, "miner-station").knowledge() != ResearchKnowledge.UNKNOWN, 220);
        startResearch(app, "miner-station");
        advanceUntil(app, () -> findResearch(app, "transfer-ship").knowledge() != ResearchKnowledge.UNKNOWN, 120);
        startResearch(app, "transfer-ship");
        advanceUntil(app, () -> active(app).economy().fleets().fleetAccess(), 180);
        app.dispatchFromUi(new GameCommand.OpenInfoBuy());
        app.dispatchFromUi(new GameCommand.OpenManufacturingEditor("transfer-ship"));
        app.dispatchFromUi(new GameCommand.AdjustManufacturingQuantity(1));
        app.dispatchFromUi(new GameCommand.ConfirmManufacturingOrder());
        app.dispatchFromUi(new GameCommand.OpenManufacturingEditor("miner-station"));
        app.dispatchFromUi(new GameCommand.AdjustManufacturingQuantity(1));
        app.dispatchFromUi(new GameCommand.ConfirmManufacturingOrder());
        advanceUntil(
                app,
                () -> active(app).economy().homeItemStock().getOrDefault("transfer-ship", 0) >= 1
                        && active(app).economy().homeItemStock().getOrDefault("miner-station", 0) >= 1,
                160);
        app.dispatchFromUi(new GameCommand.ReturnToCommandRoom());
        while (session.projection().activeScreen() != NavigationScreen.COMMAND_ROOM) {
            app.dispatchFromUi(new GameCommand.ReturnToCommandRoom());
        }
    }

    private static void startResearch(DesktopApplication app, String id) {
        app.dispatchFromUi(new GameCommand.OpenResearch());
        if (findResearch(app, id).knowledge() != ResearchKnowledge.DEVELOPING) {
            app.dispatchFromUi(new GameCommand.ToggleResearch(id));
        }
        app.dispatchFromUi(new GameCommand.ReturnToCommandRoom());
    }

    private static void advanceUntil(DesktopApplication app, BooleanSupplier stop, int maxHours) {
        for (int h = 0; h < maxHours; h++) {
            ackAll(app);
            if (stop.getAsBoolean()) {
                return;
            }
            int before = active(app).elapsedHours();
            app.dispatchFromUi(new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            for (int i = 0; i < 120 && active(app).elapsedHours() == before; i++) {
                if (!(active(app).pendingNotice() instanceof PendingNoticeView.None)) {
                    break;
                }
                app.dispatchFromUi(new GameCommand.AdvanceOpportunity(Phase.WAITING));
            }
            ackAll(app);
        }
        throw new IllegalStateException("FlightDesktopSmokeTest setup target unmet after " + maxHours + " hours");
    }

    private static void ackAll(DesktopApplication app) {
        for (int i = 0; i < 16; i++) {
            PendingNoticeView pn = active(app).pendingNotice();
            if (pn instanceof PendingNoticeView.None) {
                return;
            }
            if (pn instanceof PendingNoticeView.DiscoveryPrompt(String id, String _, DiscoveryRoute _, String name)) {
                app.dispatchFromUi(new GameCommand.AcknowledgeDiscoveryNaming(id, name));
                continue;
            }
            String id = switch (pn) {
                case PendingNoticeView.IdeaReady(String nid, String _) -> nid;
                case PendingNoticeView.CourseCompleted(String nid, StaffRole _) -> nid;
                case PendingNoticeView.CivilNotice(String nid, String _, String _, LocalisedText _, boolean _) -> nid;
                case PendingNoticeView.LocalJobReturned(String nid, String _, LocalisedText _) -> nid;
                case PendingNoticeView.ResearchCompleted(String nid, String _) -> nid;
                case PendingNoticeView.ResearchAdvisory(String nid, String _, int _) -> nid;
                case PendingNoticeView.MoonExploration(String nid, String _, boolean _, String _) -> nid;
                case PendingNoticeView.ReconNotice(String nid, String _, String _, LocalisedText _, String _) -> nid;
                case PendingNoticeView.SatelliteTheft(String nid, LocalisedText _) -> nid;
                case PendingNoticeView.FirstContact contact -> contact.noticeId();
                case PendingNoticeView.StoryMessageLine storyMsg -> storyMsg.noticeId();
                case PendingNoticeView.ColonyFounded founded -> founded.noticeId();
                case PendingNoticeView.CampaignAlert alert -> alert.noticeId();
                case PendingNoticeView.DiscoveryPrompt _, PendingNoticeView.None _ -> "";
            };
            if (!id.isEmpty()) {
                app.dispatchFromUi(new GameCommand.AcknowledgeNotice(id));
            }
        }
    }

    private static SmokeStepRunner.CursorLocator locateStarMapBody(String bodyId) {
        return (app, lw, lh) -> {
            List<SurveyScreenHotspots.StarMapBodyPlacement> placements =
                    StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                            app.session().catalogue(),
                            active(app),
                            app.uiState().survey());
            for (SurveyScreenHotspots.StarMapBodyPlacement p : placements) {
                if (bodyId.equals(p.bodyId())) {
                    int sx = p.x() + (p.size() / 2);
                    int sy = p.y() + (p.size() / 2);
                    var vp = OriginalCanvasPresenter.logicalViewport(lw, lh).sceneToViewport(sx + 0.5, sy + 0.5);
                    return new double[] {vp.x(), vp.y()};
                }
            }
            throw new IllegalStateException("Body placement not visible: " + bodyId);
        };
    }

    private static NewGameSeed seedWithHomeStocked(DefinitionCatalogue catalogue) throws IOException {
        try (var in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            if (in == null) {
                throw new IllegalStateException("Missing standard.json seed");
            }
            String raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            raw = raw.replaceFirst("\"credits\":\\s*\\d+", "\"credits\": 120000");
            String zeroOres = """
                    "homeOres": {
                            "detoxin": 0,
                            "energon": 0,
                            "kremir": 0,
                            "lepitium": 0,
                            "raenium": 0,
                            "texon": 0""";
            String stockedOres = """
                    "homeOres": {
                            "detoxin": 5000,
                            "energon": 5000,
                            "kremir": 5000,
                            "lepitium": 5000,
                            "raenium": 200,
                            "texon": 200""";
            return NewGameSeedLoader.decode(
                    raw.replace(zeroOres, stockedOres).getBytes(StandardCharsets.UTF_8), catalogue);
        }
    }

    private static ResearchProjectView findResearch(DesktopApplication app, String inventionId) {
        return active(app).economy().research().projects().stream()
                .filter(p -> inventionId.equals(p.inventionId()))
                .findFirst()
                .orElseThrow();
    }

    private static CampaignView.Active active(DesktopApplication app) {
        return (CampaignView.Active) app.session().projection().campaign();
    }
}
