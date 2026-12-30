package org.openreunion.desktop;

import com.badlogic.gdx.Input;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.facilities.SurfaceTerrain;
import org.openreunion.forces.Forces.StartingForces;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.PlanetPictureAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.OreKind;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.persistence.CampaignSnapshot;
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
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.screen.colony.ColonyScreenHotspots;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

/**
 * End-to-end Wayland desktop smoke exercising remote freight workflows: Home Cargo Manifest 12 Hz hold and zero-move
 * flash suppression, Group Composition disband guards, Apollo Miner Station deployment (retaining Control Panel icon 16
 * across Surface and Info, FAJ1 update, Control Centre notice), no-spaceport item-transfer modal, remote outpost
 * surface rendering, and Home return disbanding across admitted media editions.
 */
class RemoteFreightDesktopSmokeTest {
    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Remote freight scheduling, delivery tracking, and UI feedback pass")
    void runSmoke() throws IOException {
        Path mediaDir = OriginalMediaAssumptions.assumeFloppyDir();
        Path logsDir = tempDir.resolve("logs");
        SmokeTestHarness.withIsolatedLogs(logsDir, () -> runScenario(mediaDir, tempDir));
        SmokeTestHarness.verifyCleanLog(logsDir, "RemoteFreight");
    }

    private static void runScenario(Path media, Path scratch) throws IOException {
        Path captureDir = SmokeTestHarness.captureSubdir("remote-freight");
        var runner = new SmokeStepRunner(captureDir);
        Path savesDir = scratch.resolve("saves");
        var prefStore = PreferencesPersistence.forFile(scratch.resolve("config/preferences.json"));

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        NewGameSeed seed = seedWithOresAndCredits(catalogue, 350_000L);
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
        var state = new SmokeState();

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
                        a.uiState().heroConfirmationSplash() == null, "Expected hero splash dismissed"));

        // 2. Prepare freight state and create Hauler Trade group with 1 Transfer Ship + 1 Miner Station.
        runner.addPreAndRender(
                "prepare-freight-state",
                (a, _, _) -> prepareFreightGroup(a, storage, catalogue, state),
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.CARGO_MANIFEST,
                            "Expected CARGO_MANIFEST at Home");
                    AdmittedMediaSet admitted = a.session().admittedMediaSet().orElseThrow();
                    CharsetGlyphSheet charset = a.mediaRoles().readCharsetSheet(admitted);
                    PlayerFleetView fleet = findFleet(a, state.fleetId);
                    String expectedSpace = String.format(
                            Locale.ROOT, "Space: %6d/%d", fleet.usedCargoSpaceTonnes(), fleet.cargoCapacityTonnes());
                    long homeCap =
                            active(a).economy().body("amnesty.p5").orElseThrow().storageCapacityPerOre();
                    String storageLine = "Storage space on planet: " + homeCap;
                    assertTextDrawn(a.presenter().canvas(), charset, 5, 193, expectedSpace, 0xF9);
                    assertTextDrawn(a.presenter().canvas(), charset, 128, 193, storageLine, 0xF9);
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "01-cargo-manifest-home");
                });

        // 3. Empty row 5 (Raenium=0): holding 6 frames leaves cargoFlashRow == 0 and Raenium colour == 0xF9.
        for (int hold = 0; hold < 6; hold++) {
            final int frame = hold;
            runner.addPress(
                    "cargo-empty-hold-" + hold,
                    SmokeStepRunner.scenePoint(75, 96),
                    Input.Buttons.LEFT,
                    false,
                    (a, _, _, _, _) -> {
                        SmokeStepRunner.require(
                                a.uiState().activeHold() == DesktopUiState.ActiveHold.CARGO_TRANSFER,
                                "Expected CARGO_TRANSFER hold on empty row frame " + frame);
                        SmokeStepRunner.require(
                                a.uiState().fleet().snapshot().cargoFlashRow() == 0,
                                "Zero-move transfer must not flash row");
                    });
        }
        runner.addRelease("cargo-empty-release", SmokeStepRunner.scenePoint(319, 199), false, (a, _, _, _, _) -> {
            AdmittedMediaSet admitted = a.session().admittedMediaSet().orElseThrow();
            CharsetGlyphSheet charset = a.mediaRoles().readCharsetSheet(admitted);
            assertTextDrawn(a.presenter().canvas(), charset, 112, ((4 + 1) * 8) + 53, "Raenium", 0xF9);
        });

        // 4. Non-zero Detoxin transfer arms 4-frame 0xFC flash and settles cleanly across release.
        runner.addPress(
                "cargo-detoxin-transfer",
                SmokeStepRunner.scenePoint(242, 64),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            findFleet(a, state.fleetId).cargoOres().detoxin() > 0,
                            "Expected Detoxin transferred onto fleet");
                    SmokeStepRunner.require(
                            a.uiState().fleet().snapshot().cargoFlashRow() == 1, "Expected Detoxin row flash armed");
                });
        runner.addMove("cargo-detoxin-flash-check", SmokeStepRunner.scenePoint(319, 199), (a, _, _, fbw, fbh) -> {
            AdmittedMediaSet admitted = a.session().admittedMediaSet().orElseThrow();
            CharsetGlyphSheet charset = a.mediaRoles().readCharsetSheet(admitted);
            assertTextDrawn(a.presenter().canvas(), charset, 112, 61, "Detoxin", 0xFC);
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "02-cargo-manifest-flash");
        });
        for (int wait = 0; wait < 4; wait++) {
            runner.addIdleFrame("cargo-flash-settle-" + wait, null);
        }
        runner.addPreAndRender(
                "offload-detoxin-then-check-flash-cleared",
                (a, _, _) -> {
                    SmokeStepRunner.require(
                            a.uiState().fleet().snapshot().cargoFlashRow() == 0,
                            "Expected cargo flash cleared after 4 frames");
                    assertApplied(
                            a.session(), new GameCommand.TransferCargoOre(state.fleetId, OreKind.DETOXIN, true, false));
                },
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        findFleet(a, state.fleetId).usedCargoSpaceTonnes() == 0,
                        "Expected Detoxin offloaded to planet"));

        // 5. Load 1 Miner Droid onto Hauler, verify Group Composition DISBAND UNIT hidden while loaded.
        runner.addClick(
                "load-miner-droid",
                (a, lw, lh) -> locateCargoItemArrow(a, lw, lh, 12, true),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        findFleet(a, state.fleetId).cargoItems().get(12) == 1, "Expected 1 Miner Droid in cargo"));
        runner.addPreAndRender(
                "open-group-composition-loaded",
                (a, _, _) -> assertApplied(a.session(), new GameCommand.OpenGroupComposition(false)),
                (a, _, _, fbw, fbh) -> {
                    ToolbarSlots tb = DesktopToolbarResolver.activeToolbar(
                            a.session().catalogue(), a.session().projection(), a.uiState());
                    SmokeStepRunner.require(
                            !tb.contains(ToolbarCommand.DISBAND_UNIT),
                            "Loaded group must hide DISBAND UNIT toolbar command");
                    SmokeStepRunner.require(
                            dispatch(a.session(), new GameCommand.DisbandFleetGroup(state.fleetId))
                                            .status()
                                    == CommandStatus.REJECTED,
                            "Expected DisbandFleetGroup rejected while cargo loaded");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "03-group-comp-loaded");
                });

        // 6. Fly and dock Hauler on Apollo (amnesty.p5.m1).
        runner.addPreAndRender(
                "fly-and-dock-apollo",
                (a, _, _) -> flyAndDockAt(a.session(), state.fleetId, "amnesty.p5.m1"),
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.FLEET_CONTROL,
                            "Expected FLEET_CONTROL docked at Apollo");
                    SmokeStepRunner.require(
                            "amnesty.p5.m1".equals(findFleet(a, state.fleetId).targetBodyId())
                                    && findFleet(a, state.fleetId).status() == FleetStatus.DOCKED,
                            "Expected Hauler docked on Apollo");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "04-fleet-control-apollo");
                });

        // 7. FLEET_CONTROL -> COLONY_SURFACE (Slot 6 CMD_PLANET_MAIN) retains Icon 16 + Icon 10, returns cleanly.
        runner.addClick(
                "apollo-surface-from-fleet-control",
                SmokeStepRunner.scenePoint(260, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COLONY_SURFACE,
                            "Expected COLONY_SURFACE from Fleet Control Slot 6");
                    SmokeStepRunner.require(
                            a.uiState().isSurfaceFromFleetControl(), "Expected surfaceFromFleetControl true");
                    ToolbarSlots tb = DesktopToolbarResolver.activeToolbar(
                            a.session().catalogue(), a.session().projection(), a.uiState());
                    SmokeStepRunner.require(
                            tb.commandAt(4)
                                            .filter(cmd -> cmd == ToolbarCommand.CONTROL_PANEL)
                                            .isPresent()
                                    && tb.commandAt(5)
                                            .filter(cmd -> cmd == ToolbarCommand.ADD_MINER_STATION)
                                            .isPresent(),
                            "Expected Control Panel + Miner Station on Apollo surface from Fleet Control");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "05-apollo-surface-from-fleet");
                });
        runner.addClick(
                "colony-info-from-surface",
                SmokeStepRunner.scenePoint(120, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COLONY_INFO,
                            "Expected COLONY_INFO from COLONY_SURFACE");
                    SmokeStepRunner.require(
                            a.uiState().isPlanetInfoFromFleetControl(),
                            "Expected COLONY_INFO to retain Fleet Control return flag");
                    SmokeStepRunner.require(
                            DesktopToolbarResolver.activeToolbar(
                                            a.session().catalogue(), a.session().projection(), a.uiState())
                                    .contains(ToolbarCommand.CONTROL_PANEL),
                            "Expected Control Panel icon 16 on COLONY_INFO");
                });
        runner.addClick(
                "return-surface-from-colony-info",
                SmokeStepRunner.scenePoint(120, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COLONY_SURFACE,
                            "Expected return to COLONY_SURFACE from COLONY_INFO");
                    SmokeStepRunner.require(
                            a.uiState().isSurfaceFromFleetControl(),
                            "Expected COLONY_SURFACE to retain Fleet Control return flag after COLONY_INFO hop");
                });
        runner.addClick(
                "return-fleet-control-from-surface",
                SmokeStepRunner.scenePoint(216, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.FLEET_CONTROL,
                        "Expected return to FLEET_CONTROL via retained Icon 16 on Surface"));

        // 8. FLEET_CONTROL -> COLONY_INFO -> ADD MINER STATION ("addstat" + Control Centre notice + FAJ1 + Icon 16).
        runner.addPreAndRender(
                "open-apollo-info-from-fleet-control",
                (a, _, _) -> {
                    assertApplied(a.session(), new GameCommand.SelectBody("amnesty.p5.m1"));
                    assertApplied(a.session(), new GameCommand.OpenColonyInfo());
                },
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COLONY_INFO,
                            "Expected COLONY_INFO");
                    SmokeStepRunner.require(
                            a.uiState().isPlanetInfoFromFleetControl(), "Expected planetInfoFromFleetControl true");
                    ToolbarSlots tb = DesktopToolbarResolver.activeToolbar(
                            a.session().catalogue(), a.session().projection(), a.uiState());
                    SmokeStepRunner.require(
                            tb.commandAt(3)
                                            .filter(cmd -> cmd == ToolbarCommand.CONTROL_PANEL)
                                            .isPresent()
                                    && tb.commandAt(4)
                                            .filter(cmd -> cmd == ToolbarCommand.ADD_MINER_STATION)
                                            .isPresent(),
                            "Expected Control Panel + Miner Station on Apollo Colony Info");
                    a.audioController().clearSfxHistoryForTesting();
                });
        runner.addClick(
                "deploy-miner-station",
                SmokeStepRunner.scenePoint(216, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("addstat"),
                            "Expected addstat SFX on ADD MINER STATION");
                    var body = active(a).economy().body("amnesty.p5.m1").orElseThrow();
                    SmokeStepRunner.require(body.deployedDroids() == 1, "Expected 1 deployed Miner Station");
                    SmokeStepRunner.require(
                            !(active(a).pendingNotice() instanceof PendingNoticeView.None),
                            "Expected Control Centre attention notice on colonisable Apollo");
                    AdmittedMediaSet admitted = a.session().admittedMediaSet().orElseThrow();
                    IndexedPicture faj1 =
                            a.mediaRoles().readIndexedPicture(admitted, PlanetPictureAsset.speciesIcon(1));
                    assertPictureRegionMatches(a.presenter().canvas(), faj1, 2, 2, 53, 43, 2, 51, 0x70);
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "06-apollo-faj1-notice");
                });
        runner.addClick(
                "dismiss-control-centre-notice",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            active(a).pendingNotice() instanceof PendingNoticeView.None,
                            "Expected Control Centre notice dismissed");
                    ToolbarSlots tb = DesktopToolbarResolver.activeToolbar(
                            a.session().catalogue(), a.session().projection(), a.uiState());
                    SmokeStepRunner.require(
                            tb.commandAt(3)
                                    .filter(cmd -> cmd == ToolbarCommand.CONTROL_PANEL)
                                    .isPresent(),
                            "Expected Control Panel retained on Colony Info after ADD MINER STATION");
                });
        runner.addClick(
                "return-fleet-control-from-info",
                SmokeStepRunner.scenePoint(168, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.FLEET_CONTROL,
                        "Expected return to FLEET_CONTROL via retained Icon 16 on Info"));

        // 9. Apollo Cargo Manifest (pf == 0): item transfer shows no-spaceport modal + "hiba".
        runner.addPreAndRender(
                "open-cargo-apollo",
                (a, _, _) -> {
                    assertApplied(a.session(), new GameCommand.OpenCargoManifest());
                    a.audioController().clearSfxHistoryForTesting();
                },
                null);
        runner.addClick(
                "apollo-item-no-spaceport",
                (a, lw, lh) -> locateCargoItemArrow(a, lw, lh, 12, false),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("hiba"),
                            "Expected hiba SFX on pf == 0 item transfer");
                    SmokeStepRunner.require(
                            a.uiState().localModal() != null
                                    && List.of("You need a spaceport to transfer items.")
                                            .equals(a.uiState().localModal().lines()),
                            "Expected exact no-spaceport modal");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "07-apollo-no-spaceport-modal");
                });
        runner.addClick(
                "dismiss-no-spaceport-modal",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().localModal() == null, "Expected no-spaceport modal dismissed"));

        // 10. Apollo remote Miner Station starts UNPLACED_COORD and auto-places when Colony Surface opens.
        runner.addPreAndRender(
                "open-apollo-outpost-surface",
                (a, _, _) -> {
                    SmokeStepRunner.require(
                            active(a).economy().facilities().stream()
                                    .anyMatch(f -> "amnesty.p5.m1".equals(f.bodyId())
                                            && "miner-station".equals(f.typeId())
                                            && f.column() == SurfaceTerrain.UNPLACED_COORD
                                            && f.row() == SurfaceTerrain.UNPLACED_COORD),
                            "Expected UNPLACED_COORD remote Miner Station facility on Apollo before opening Surface");
                    assertApplied(a.session(), new GameCommand.SelectBody("amnesty.p5.m1"));
                    assertApplied(a.session(), new GameCommand.OpenColonySurface());
                },
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            active(a).economy().facilities().stream()
                                    .anyMatch(f -> "amnesty.p5.m1".equals(f.bodyId())
                                            && "miner-station".equals(f.typeId())
                                            && f.column() < SurfaceTerrain.UNPLACED_COORD
                                            && f.row() < SurfaceTerrain.UNPLACED_COORD),
                            "Expected placed remote Miner Station facility on Apollo Surface");
                    SmokeStepRunner.require(
                            DesktopToolbarResolver.activeToolbar(
                                            a.session().catalogue(), a.session().projection(), a.uiState())
                                    .equals(ColonyScreenHotspots.surfaceToolbar(false, false)),
                            "Expected non-owned outpost surface toolbar");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "08-apollo-outpost-surface");
                });

        // 11. Return Home, offload Miner Droid, remove Transfer Ship (-1), Page 2 DISBAND UNIT, Escape exit.
        runner.addPreAndRender(
                "return-home-and-prepare-disband",
                (a, _, _) -> {
                    flyAndDockAt(a.session(), state.fleetId, "amnesty.p5");
                    assertApplied(a.session(), new GameCommand.OpenCargoManifest());
                    assertApplied(a.session(), new GameCommand.TransferCargoItem(state.fleetId, 12, true));
                },
                null);
        runner.addPreAndRender(
                "remove-transfer-ship-hull",
                (a, _, _) -> {
                    assertApplied(a.session(), new GameCommand.OpenGroupComposition(false));
                    assertApplied(
                            a.session(),
                            new GameCommand.AdjustGroupUnit(state.fleetId, FleetEquipmentCategory.TRADE_SHIPS, 0, -1));
                },
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        findFleet(a, state.fleetId).manuallyDisbandable(),
                        "Expected group manuallyDisbandable after emptying cargo and hulls"));
        runner.addClick(
                "group-comp-page-2",
                SmokeStepRunner.scenePoint(304, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().toolbarPage() == 1, "Expected Group Composition toolbar page 2"));
        runner.addClick(
                "group-comp-disband",
                SmokeStepRunner.scenePoint(20, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).economy().fleets().playerFleets().isEmpty(),
                        "Expected fleet group disbanded via Page 2 DISBAND UNIT"));

        runner.addPreAndRender(
                "return-command-room-for-exit",
                (a, _, _) -> assertApplied(a.session(), new GameCommand.ReturnToCommandRoom()),
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM before Escape exit"));
        runner.addKeyJustPressed(
                "remote-freight-escape-exit",
                Input.Keys.ESCAPE,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.EXITED,
                        "Expected EXITED on Escape from Command Room"));

        runner.run(app, () -> WindowPreferences.DEFAULTS);
        SmokeTestHarness.verifyPresenterClosed(app, "RemoteFreight");
        SmokeStepRunner.require(
                app.session().projection().activeScreen() == NavigationScreen.EXITED,
                "RemoteFreightDesktopSmokeTest expected EXITED");
        System.out.println("REMOTE_FREIGHT_DESKTOP_FRAMES " + runner.summarySuffix());
    }

    private static void prepareFreightGroup(
            DesktopApplication app, SaveStorage storage, DefinitionCatalogue catalogue, SmokeState state) {
        PlaySession session = app.session();
        assertApplied(session, new GameCommand.OpenPersonnel());
        assertApplied(session, new GameCommand.HireCandidate("thomas-dempsey"));
        assertApplied(session, new GameCommand.HireCandidate("bruce-jordan"));
        assertApplied(session, new GameCommand.ReturnToCommandRoom());
        assertApplied(session, new GameCommand.OpenCampaignDisk());
        assertApplied(session, new GameCommand.RequestSave(1, "freight-base"));
        CampaignSnapshot baseSnap =
                ((SaveStorage.LoadResult.Loaded) storage.read(new SaveSlot.ManualSlot(1), catalogue)).snapshot();

        CampaignSnapshot readySnap = prepareFreightSnapshot(catalogue, baseSnap);
        storage.write(new SaveSlot.ManualSlot(2), SaveKind.MANUAL, readySnap);
        assertApplied(session, new GameCommand.OpenCampaignDisk());
        assertApplied(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)));

        assertApplied(session, new GameCommand.OpenShipInfo());
        assertApplied(session, new GameCommand.OpenNewFleetEditor());
        assertApplied(session, new GameCommand.SetNewFleetEditorName("Hauler"));
        assertApplied(session, new GameCommand.CycleNewFleetEditorKind());
        assertApplied(session, new GameCommand.CommitNewFleetGroup());
        state.fleetId = active(app).economy().fleets().playerFleets().getFirst().id();
        assertApplied(
                session, new GameCommand.AdjustGroupUnit(state.fleetId, FleetEquipmentCategory.TRADE_SHIPS, 0, 1));
        assertApplied(
                session,
                new GameCommand.AdjustGroupAttachment(state.fleetId, FleetEquipmentCategory.TRADE_SHIPS, 0, 3, 1));
        assertApplied(session, new GameCommand.OpenCargoManifest());
    }

    private static CampaignSnapshot prepareFreightSnapshot(DefinitionCatalogue catalogue, CampaignSnapshot base) {
        var updatedBodies = new ArrayList<CampaignSnapshot.BodyKnowledge>(
                base.universe().bodies().size());
        for (var bk : base.universe().bodies()) {
            if ("amnesty.p5.m1".equals(bk.body().toBodyId().value())) {
                updatedBodies.add(new CampaignSnapshot.BodyKnowledge(bk.body(), true, 20, true));
            } else {
                updatedBodies.add(bk);
            }
        }
        var universe = new CampaignSnapshot.UniverseKnowledge(
                base.universe().names(),
                base.universe().systems(),
                base.universe().planets(),
                updatedBodies);
        var inventions =
                new ArrayList<CampaignSnapshot.InventionEntry>(base.inventions().size());
        for (var inv : base.inventions()) {
            String id = inv.id().value();
            if ("satellite".equals(id)
                    || "trade-ship".equals(id)
                    || "miner-station".equals(id)
                    || "transfer-ship".equals(id)
                    || "miner-droid".equals(id)) {
                inventions.add(new CampaignSnapshot.InventionEntry(inv.id(), ResearchKnowledge.DONE, -1));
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
        items.put("transfer-ship", 1);
        items.put("miner-station", 1);
        items.put("miner-droid", 2);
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

    private static void flyAndDockAt(PlaySession session, String fleetId, String bodyId) {
        assertApplied(session, new GameCommand.OpenFleetControl());
        assertApplied(session, new GameCommand.ToggleFleetLaunchOrDock(fleetId));
        assertApplied(session, new GameCommand.OpenDestinationPicker());
        assertApplied(session, new GameCommand.OrderFleetMove(fleetId, bodyId));
        for (int h = 0; h < 20; h++) {
            ackAllNotices(session);
            var activeCampaign = (CampaignView.Active) session.projection().campaign();
            PlayerFleetView fleet = activeCampaign.economy().fleets().playerFleets().stream()
                    .filter(f -> fleetId.equals(f.id()))
                    .findFirst()
                    .orElseThrow();
            if (fleet.status() == FleetStatus.ORBITING) {
                break;
            }
            int before = activeCampaign.elapsedHours();
            assertApplied(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            for (int tick = 0; tick < 120; tick++) {
                var now = (CampaignView.Active) session.projection().campaign();
                if (now.elapsedHours() > before || !(now.pendingNotice() instanceof PendingNoticeView.None)) {
                    break;
                }
                dispatch(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
            }
        }
        ackAllNotices(session);
        assertApplied(session, new GameCommand.OpenFleetControl());
        assertApplied(session, new GameCommand.ToggleFleetLaunchOrDock(fleetId));
    }

    private static void ackAllNotices(PlaySession session) {
        while (session.projection().campaign() instanceof CampaignView.Active activeCampaign
                && !(activeCampaign.pendingNotice() instanceof PendingNoticeView.None)) {
            String id = switch (activeCampaign.pendingNotice()) {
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
            assertApplied(session, new GameCommand.AcknowledgeNotice(id));
        }
    }

    private static double[] locateCargoItemArrow(
            DesktopApplication app, int lw, int lh, int slotIndex, boolean toShip) {
        int rowIdx = FleetDesktopRenderer.activeCargoSlotIndices(active(app).economy())
                .indexOf(slotIndex);
        SmokeStepRunner.require(rowIdx >= 0, "Missing active cargo item slot " + slotIndex);
        int sy = ((rowIdx + 1) * 8) + 101 + 3;
        int sx = toShip ? 242 : 75;
        return SmokeStepRunner.scenePoint(sx, sy).locate(app, lw, lh);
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
                SmokeStepRunner.require(
                        actual.pixelAt(dstX + dx, dstY + dy) == expected,
                        "Picture mismatch at (%d,%d)".formatted(dstX + dx, dstY + dy));
            }
        }
    }

    private static NewGameSeed seedWithOresAndCredits(DefinitionCatalogue catalogue, long credits) throws IOException {
        try (var in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            SmokeStepRunner.require(in != null, "Missing standard.json seed");
            String raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            raw = raw.replaceFirst("\"credits\":\\s*\\d+", "\"credits\": " + credits);
            raw = raw.replaceFirst("\"capacityThousands\":\\s*0", "\"capacityThousands\": 5");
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
                            "detoxin": 2000,
                            "energon": 2000,
                            "kremir": 2000,
                            "lepitium": 2000,
                            "raenium": 0,
                            "texon": 200""";
            NewGameSeed decoded = NewGameSeedLoader.decode(
                    raw.replace(zeroOres, stockedOres).getBytes(StandardCharsets.UTF_8), catalogue);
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
        private String fleetId;
    }
}
