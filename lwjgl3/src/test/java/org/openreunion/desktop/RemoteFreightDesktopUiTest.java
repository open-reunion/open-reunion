package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.platform.NativeDirectoryChooser;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.facilities.SurfaceTerrain;
import org.openreunion.forces.FleetCargo;
import org.openreunion.forces.FleetComposition;
import org.openreunion.forces.FleetUnitSlot;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.LocalForce;
import org.openreunion.forces.Forces.StartingForces;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.Forces.UnitWeapons;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.preferences.PreferencesStore;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.PlanetPictureAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.model.OreKind;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.CampaignSnapshot.BodyKnowledge;
import org.openreunion.persistence.CampaignSnapshot.FacilityEntry;
import org.openreunion.persistence.CampaignSnapshot.InventionEntry;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.RetainedEconomyState.PersonnelSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.persistence.StrategicState;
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
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.LocalForceView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.screen.colony.ColonyScreenHotspots;
import org.openreunion.ui.screen.survey.SurveyScreenHotspots;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

class RemoteFreightDesktopUiTest {

    static List<Arguments> localMediaEditions() {
        return DesktopMediaSupport.localMediaPairs();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName(
            "Cargo Manifest 12 Hz hold, zero-transfer flash suppression, pf==0 no-spaceport modal+hiba, Miner Station deployment+FAJ1/Surface, and Disband guard work identically on Floppy and CD")
    void remoteFreightDesktopWorkflowMatchesContractAcrossBothEditions(
            String editionName, Path mediaDir, @TempDir Path tempDir) throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        NewGameSeed seed = seedWithOresAndCredits(catalogue, 350_000L);
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(mediaDir);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session =
                PlaySession.forMediaTesting(catalogue, seed, prefs, MediaManifestLoader.loadDefault(), 912L, storage);
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(app, session);

            // Prepare Developer + Pilot, unlock satellite, transfer-ship, miner-station, and miner-droid.
            assertThat(dispatch(session, new GameCommand.OpenPersonnel()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.HireCandidate("thomas-dempsey"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.HireCandidate("bruce-jordan"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.ReturnToCommandRoom()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenCampaignDisk()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.RequestSave(1, "freight-base"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            CampaignSnapshot baseSnap =
                    ((SaveStorage.LoadResult.Loaded) storage.read(new SaveSlot.ManualSlot(1), catalogue)).snapshot();

            // Seed transfer-ship=1, miner-station=1, miner-droid=2 in Home stock, Home spaceport, Apollo surveyed
            // (infoLevel=20, miningReady=true), and completed technologies via a clean snapshot.
            CampaignSnapshot readySnap = prepareFreightSnapshot(catalogue, baseSnap);
            storage.write(new SaveSlot.ManualSlot(2), SaveKind.MANUAL, readySnap);
            assertThat(dispatch(session, new GameCommand.OpenCampaignDisk()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);

            // Create Trade group "Hauler" with 1 Transfer Ship + 1 Miner Station + 1 Miner Droid at New Earth.
            assertThat(dispatch(session, new GameCommand.OpenShipInfo()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenNewFleetEditor()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.SetNewFleetEditorName("Hauler"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.CycleNewFleetEditorKind())
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.CommitNewFleetGroup()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            String fleetId =
                    active(session).economy().fleets().playerFleets().getFirst().id();
            assertThat(dispatch(
                                    session,
                                    new GameCommand.AdjustGroupUnit(fleetId, FleetEquipmentCategory.TRADE_SHIPS, 0, 1))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(
                                    session,
                                    new GameCommand.AdjustGroupAttachment(
                                            fleetId, FleetEquipmentCategory.TRADE_SHIPS, 0, 3, 1))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);

            // 1. Cargo Manifest at New Earth: Space: used/cap, Storage space on planet, 12 Hz hold-repeat,
            // zero-transfer
            // flash suppression, and non-zero 4-frame 0xFC flash.
            assertThat(dispatch(session, new GameCommand.OpenCargoManifest()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            parkCursor(app);
            app.renderCpuFrameForTesting();
            IndexedCanvas canvas = app.presenter().canvas();
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);
            PlayerFleetView initialFleet = findFleetById(active(session), fleetId);
            String expectedSpace = String.format(
                    Locale.ROOT,
                    "Space: %6d/%d",
                    initialFleet.usedCargoSpaceTonnes(),
                    initialFleet.cargoCapacityTonnes());
            long homeCap =
                    active(session).economy().body("amnesty.p5").orElseThrow().storageCapacityPerOre();
            String storageLine = "Storage space on planet: " + homeCap;
            assertTextDrawn(canvas, charset, 5, 193, expectedSpace.length(), expectedSpace, 0xF9);
            assertTextDrawn(canvas, charset, 128, 193, storageLine.length(), storageLine, 0xF9);

            // Attempt empty row 5 (Raenium=0 on planet and ship): Ship->Planet x=75, y=96 transfers 0 and must NOT
            // arm cargoFlashRow (stays 0, "Raenium" remains 0xF9).
            assertThat(findFleetById(active(session), fleetId).cargoOres().raenium())
                    .isZero();
            pressAndHoldScene(app, 75, 96);
            assertThat(app.uiState().activeHold()).isEqualTo(DesktopUiState.ActiveHold.CARGO_TRANSFER);
            assertThat(app.uiState().fleet().snapshot().cargoFlashRow()).isZero();
            parkCursor(app);
            app.renderCpuFrameForTesting();
            assertTextDrawn(canvas, charset, 112, ((4 + 1) * 8) + 53, 7, "Raenium", 0xF9);
            // Step across 5 ticks (12 Hz = 5 ticks @ 60 Hz) while holding: activeHold remains CARGO_TRANSFER then
            // clears cleanly on release with zero unintended transfer.
            for (int tick = 0; tick < 5; tick++) {
                app.stepAnimationFrameForTesting();
            }
            releaseScene(app, 75, 96);
            assertThat(app.uiState().activeHold()).isEqualTo(DesktopUiState.ActiveHold.NONE);

            // Verify Left click/command transfers 100-tonne step (12 Hz repeat while held), and Right click
            // transfers remaining full stack (500 tonnes total, arming 4-frame 0xFC flash).
            long detoxinStart =
                    findFleetById(active(session), fleetId).cargoOres().detoxin();
            assertThat(dispatch(session, new GameCommand.TransferCargoOre(fleetId, OreKind.DETOXIN, false, true))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            long detoxinAfterHeldStep =
                    findFleetById(active(session), fleetId).cargoOres().detoxin();
            assertThat(detoxinAfterHeldStep).isEqualTo(detoxinStart + 100);

            pressAndHoldScene(app, 242, 64);
            long detoxinAfterPress =
                    findFleetById(active(session), fleetId).cargoOres().detoxin();
            assertThat(detoxinAfterPress).isEqualTo(detoxinAfterHeldStep + 100);
            assertThat(app.uiState().fleet().snapshot().cargoFlashRow()).isEqualTo(1);
            parkCursor(app);
            app.renderCpuFrameForTesting();
            assertTextDrawn(canvas, charset, 112, 61, 7, "Detoxin", 0xFC);

            // First 4 ticks advance flash countdown to 0 without repeating yet.
            for (int tick = 0; tick < 4; tick++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().fleet().snapshot().cargoFlashRow()).isZero();
            assertThat(findFleetById(active(session), fleetId).cargoOres().detoxin())
                    .isEqualTo(detoxinAfterPress);

            // 5th tick hits 12 Hz hold cadence (5 ticks @ 60 Hz): transfers another 100 tonnes; release + 10 idle
            // ticks transfer 0 more; Right-click transfers remaining 200 tonnes in one shot.
            var heldPos = new SceneViewport(320, 200, 1280, 800).sceneToViewport(242.5, 64.5);
            app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, heldPos.x(), heldPos.y(), 1280, 800);
            app.stepAnimationFrameForTesting();
            releaseScene(app, 242, 64);
            for (int tick = 0; tick < 10; tick++) {
                app.stepAnimationFrameForTesting();
            }
            long detoxinAfterHoldRepeat =
                    findFleetById(active(session), fleetId).cargoOres().detoxin();
            assertThat(detoxinAfterHoldRepeat).isEqualTo(detoxinAfterPress + 100);

            rightClickScene(app, 242, 64);
            assertThat(findFleetById(active(session), fleetId).cargoOres().detoxin())
                    .isEqualTo(detoxinAfterHeldStep + 400);

            // Offload all 500 tonnes of Detoxin so 500t capacity is free for the Miner Droid, then load 1 Miner Droid.
            assertThat(dispatch(session, new GameCommand.TransferCargoOre(fleetId, OreKind.DETOXIN, true, false))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(findFleetById(active(session), fleetId).usedCargoSpaceTonnes())
                    .isZero();
            assertThat(active(session).economy().homeItemStock().getOrDefault("miner-droid", 0))
                    .isGreaterThanOrEqualTo(1);
            int activeMinerRowIdx = FleetDesktopRenderer.activeCargoSlotIndices(
                            active(session).economy())
                    .indexOf(12);
            assertThat(activeMinerRowIdx).isGreaterThanOrEqualTo(0);
            int minerY = ((activeMinerRowIdx + 1) * 8) + 101 + 3;
            clickScene(app, 242, minerY);
            assertThat(app.uiState().localModal()).isNull();
            assertThat(findFleetById(active(session), fleetId).cargoItems().get(12))
                    .isEqualTo(1);

            // 2. Group Composition DISBAND UNIT (37): while cargo/items remain, toolbar hides slot 7
            // (manuallyDisbandable == false), direct DisbandFleetGroup rejects, and CMD_DISBAND_UNIT plays "hiba".
            assertThat(dispatch(session, new GameCommand.OpenGroupComposition(false))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            assertThat(DesktopToolbarResolver.activeToolbar(session.catalogue(), session.projection(), app.uiState())
                            .contains(ToolbarCommand.DISBAND_UNIT))
                    .isFalse();
            assertThat(dispatch(session, new GameCommand.DisbandFleetGroup(fleetId))
                            .status())
                    .isEqualTo(CommandStatus.REJECTED);
            app.audioController().clearSfxHistoryForTesting();
            assertThat(FleetDesktopInput.handleToolbarCommand(
                            app, app.uiState(), NavigationScreen.GROUP_COMPOSITION, ToolbarCommand.DISBAND_UNIT))
                    .isTrue();
            assertThat(app.audioController().sfxHistoryForTesting()).contains("hiba");
            assertThat(findFleetById(active(session), fleetId)).isNotNull();

            // Fly and dock on Apollo (amnesty.p5.m1) while pf == 0 (no Miner Station deployed yet).
            assertThat(dispatch(session, new GameCommand.OpenFleetControl()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.ToggleFleetLaunchOrDock(fleetId))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenDestinationPicker())
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OrderFleetMove(fleetId, "amnesty.p5.m1"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            for (int h = 0; h < 20; h++) {
                ackAllNotices(session);
                if (findFleetById(active(session), fleetId).status() == FleetStatus.ORBITING) {
                    break;
                }
                advanceOneHour(session);
            }
            assertThat(dispatch(session, new GameCommand.ToggleFleetLaunchOrDock(fleetId))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);

            // 3. Docked on Apollo before deploying Miner Station:
            // (a) Fleet Control Slot 6 (CMD_PLANET_MAIN = 41) opens COLONY_SURFACE retaining Icon 16 (Control Panel)
            // + Icon 10 (ADD MINER STATION) and returns cleanly via Slot 5.
            // (b) Entering COLONY_INFO from Fleet Control retains Icon 16 + Icon 10, deploys Miner Station
            // ("addstat" + FAJ1.PIC portrait), and retains Icon 16 on Slot 4 to return to FLEET_CONTROL.
            assertThat(dispatch(session, new GameCommand.OpenFleetControl()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            clickScene(app, 260, 16); // Slot 6: CMD_PLANET_MAIN -> COLONY_SURFACE
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);
            assertThat(app.uiState().isSurfaceFromFleetControl()).isTrue();
            ToolbarSlots surfaceToolbar =
                    DesktopToolbarResolver.activeToolbar(session.catalogue(), session.projection(), app.uiState());
            assertThat(surfaceToolbar.commandAt(4)).contains(ToolbarCommand.CONTROL_PANEL);
            assertThat(surfaceToolbar.commandAt(5)).contains(ToolbarCommand.ADD_MINER_STATION);
            clickScene(app, 216, 16); // Slot 5: CONTROL_PANEL -> returns to FLEET_CONTROL
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.FLEET_CONTROL);

            assertThat(dispatch(session, new GameCommand.SelectBody("amnesty.p5.m1"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenColonyInfo()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_INFO);
            assertThat(app.uiState().isPlanetInfoFromFleetControl()).isTrue();
            ToolbarSlots infoToolbar =
                    DesktopToolbarResolver.activeToolbar(session.catalogue(), session.projection(), app.uiState());
            assertThat(infoToolbar.commandAt(3)).contains(ToolbarCommand.CONTROL_PANEL);
            assertThat(infoToolbar.commandAt(4)).contains(ToolbarCommand.ADD_MINER_STATION);

            // Click ADD MINER STATION (Slot 5 on Page 1, x=216, y=16): plays "addstat", schedules Control
            // Centre attention notice on colonisable Apollo, & immediately updates portrait to FAJ1.PIC.
            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, 216, 16);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("addstat");
            var apolloBody = active(session).economy().body("amnesty.p5.m1").orElseThrow();
            assertThat(apolloBody.deployedDroids()).isEqualTo(1);
            assertThat(active(session).pendingNotice()).isNotInstanceOf(PendingNoticeView.None.class);
            parkCursor(app);
            app.renderCpuFrameForTesting();
            IndexedPicture faj1 = app.mediaRoles().readIndexedPicture(admitted, PlanetPictureAsset.speciesIcon(1));
            assertPictureRegionMatches(canvas, faj1, 2, 2, 53, 43, 2, 51, 0x70);

            // Dismiss Control Centre attention notice, then verify Control Panel icon (16) is still retained on
            // Slot 4 and returns cleanly to FLEET_CONTROL.
            clickScene(app, 160, 120);
            assertThat(active(session).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
            app.renderCpuFrameForTesting();
            ToolbarSlots afterDeployToolbar =
                    DesktopToolbarResolver.activeToolbar(session.catalogue(), session.projection(), app.uiState());
            assertThat(afterDeployToolbar.commandAt(3)).contains(ToolbarCommand.CONTROL_PANEL);
            clickScene(app, 168, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.FLEET_CONTROL);

            // 4. Now Apollo is an active miner outpost (deployedDroids == 1) with pf == 0 (no spaceport):
            // Cargo Manifest hides planet item stock column and item arrow triggers modal + "hiba" SFX.
            assertThat(dispatch(session, new GameCommand.OpenCargoManifest()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            parkCursor(app);
            app.renderCpuFrameForTesting();
            assertThat(regionContainsFontGlyphs(canvas, 12, minerY - 3, 6 * 6, 8, 0xF9))
                    .isFalse();
            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, 75, minerY);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("hiba");
            assertThat(app.uiState().localModal()).isNotNull();
            assertThat(app.uiState().localModal().lines()).containsExactly("You need a spaceport to transfer items.");
            clickScene(app, 160, 120); // Dismiss modal
            assertThat(app.uiState().localModal()).isNull();

            // 5. Remote Miner Station starts unplaced (UNPLACED_COORD) when deployed off-surface and auto-places onto
            // a valid terrain cell as soon as Apollo Colony Surface is opened.
            assertThat(active(session).economy().facilities())
                    .anyMatch(f -> "amnesty.p5.m1".equals(f.bodyId())
                            && "miner-station".equals(f.typeId())
                            && f.column() == SurfaceTerrain.UNPLACED_COORD
                            && f.row() == SurfaceTerrain.UNPLACED_COORD);
            assertThat(dispatch(session, new GameCommand.SelectBody("amnesty.p5.m1"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenColonySurface()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(active(session).economy().facilities())
                    .anyMatch(f -> "amnesty.p5.m1".equals(f.bodyId())
                            && "miner-station".equals(f.typeId())
                            && f.column() < SurfaceTerrain.UNPLACED_COORD
                            && f.row() < SurfaceTerrain.UNPLACED_COORD);
            app.renderCpuFrameForTesting();
            assertThat(DesktopToolbarResolver.activeToolbar(session.catalogue(), session.projection(), app.uiState()))
                    .isEqualTo(ColonyScreenHotspots.surfaceToolbar(false, false));

            // 6. Fly back to Home (spaceport + founded colony), offload cargo & miner-droid, remove Transfer Ship (-1),
            // then DISBAND UNIT succeeds.
            assertThat(dispatch(session, new GameCommand.OpenFleetControl()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.ToggleFleetLaunchOrDock(fleetId))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenDestinationPicker())
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OrderFleetMove(fleetId, "amnesty.p5"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            for (int h = 0; h < 20; h++) {
                ackAllNotices(session);
                if (findFleetById(active(session), fleetId).status() == FleetStatus.ORBITING) {
                    break;
                }
                advanceOneHour(session);
            }
            assertThat(dispatch(session, new GameCommand.ToggleFleetLaunchOrDock(fleetId))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenCargoManifest()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            assertThat(dispatch(session, new GameCommand.TransferCargoOre(fleetId, OreKind.DETOXIN, true, false))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.TransferCargoItem(fleetId, 12, true))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenGroupComposition(false))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(
                                    session,
                                    new GameCommand.AdjustGroupUnit(fleetId, FleetEquipmentCategory.TRADE_SHIPS, 0, -1))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            clickScene(app, 304, 16); // Page 2
            clickScene(app, 20, 16); // Slot 1 on Page 2 = DISBAND UNIT (37)
            assertThat(active(session).economy().fleets().playerFleets()).isEmpty();
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName(
            "Off-home LocalForce warehouse renders Mine Control droid digits and drives editable vs read-only Group Composition")
    void remoteLocalForceWarehouseSupportsMineControlAndGroupComposition(
            String editionName, Path mediaDir, @TempDir Path tempDir) throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(mediaDir);
        var prefStore = new PreferencesStore(tempDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                seedWithOresAndCredits(catalogue, 350_000L),
                prefs,
                MediaManifestLoader.loadDefault(),
                709L,
                storage);
        var app = DesktopApplication.builder(session, prefs, prefStore)
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(false)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .build();

        try {
            enterCommandRoom(app, session);
            CampaignSnapshot baseSnap = saveAndReadSlot(session, storage, catalogue, 1, "base-warehouse");
            CampaignSnapshot warehouseSnap = prepareRemoteWarehouseSnapshot(catalogue, baseSnap);
            assertThat(storage.write(new SaveSlot.ManualSlot(2), SaveKind.MANUAL, warehouseSnap))
                    .isInstanceOf(SaveStorage.WriteResult.Written.class);
            assertThat(dispatch(session, new GameCommand.OpenCampaignDisk()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            CommandOutcome loadWarehouse = dispatch(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)));
            assertThat(loadWarehouse.status())
                    .as("LoadSave slot 2 detail=%s", loadWarehouse.detail())
                    .isEqualTo(CommandStatus.APPLIED);

            List<PlayerFleetView> fleets = active(session).economy().fleets().playerFleets();
            String strikeId = fleets.stream()
                    .filter(f -> "Strike 1".equals(f.name()))
                    .findFirst()
                    .orElseThrow()
                    .id();
            String haulerId = fleets.stream()
                    .filter(f -> "Hauler 1".equals(f.name()))
                    .findFirst()
                    .orElseThrow()
                    .id();

            // Select founded Kllatoo outpost -> scroll Miner Station at (7, 2) into view, click it to open Mine
            // Control (verifying selectedFacilityKind updates to miner-station), verify remote droid count "02" and
            // deploy from items[12].
            assertThat(dispatch(session, new GameCommand.SelectBody("amnesty.p2"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenColonySurface()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            int[] kllatooDim = ColonySurfaceInput.mapDimensions(app, session.projection());
            app.uiState().setSurfaceScroll(0, 0, kllatooDim[0], kllatooDim[1]);
            app.renderCpuFrameForTesting();
            parkCursor(app);
            int mineClickX = 93 + ((7 - 1 - app.uiState().surfaceScrollX()) * 16) + 8;
            int mineClickY = 53 + ((2 - 1 - app.uiState().surfaceScrollY()) * 16) + 8;
            clickScene(app, mineClickX, mineClickY);
            assertThat(app.uiState().isSurfaceShowingMine()).isTrue();
            assertThat(app.uiState().selectedFacilityKind())
                    .isEqualTo(DesktopWorldTextCatalogue.facilityKindOrdinal("miner-station"));
            app.renderCpuFrameForTesting();
            byte[] beforeOnesDigit = captureRegionBytes(app.presenter().canvas(), 128, 144, 16, 35);

            clickToolbarCommand(app, session, ToolbarCommand.ADD_DROIDS);
            app.renderCpuFrameForTesting();
            byte[] afterOnesDigit = captureRegionBytes(app.presenter().canvas(), 128, 144, 16, 35);
            assertThat(afterOnesDigit)
                    .as("Remote droid ones digit at (128, 144) on %s", editionName)
                    .isNotEqualTo(beforeOnesDigit);
            assertThat(active(session)
                            .economy()
                            .body("amnesty.p2")
                            .orElseThrow()
                            .deployedDroids())
                    .isEqualTo(1);
            assertThat(active(session).localForces().stream()
                            .filter(lf -> "amnesty.p2".equals(lf.bodyId()))
                            .findFirst()
                            .orElseThrow()
                            .items()
                            .get(12))
                    .isEqualTo(1);

            // Group Composition on Strike 1 at Kllatoo: Hunter (0xFC) and Laser Cannon equip from LocalForce stock.
            assertThat(dispatch(session, new GameCommand.OpenShipInfo()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.SelectFleetGroup(strikeId))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenGroupComposition(false))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();

            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);
            IndexedCanvas canvas = app.presenter().canvas();
            assertTextDrawn(canvas, charset, 16, 176, 6, "Hunter", 0xF9);
            assertTextDrawn(canvas, charset, 62, 176, 1, "2", 0xF9);
            assertTextDrawn(canvas, charset, 188, 176, 5, "Laser", 0xF9);
            assertTextDrawn(canvas, charset, 222, 176, 1, "3", 0xF9);
            assertBoxContainsColour(canvas, 106, 108, 26, 9, 0xFD);
            assertBoxLacksColour(canvas, 106, 108, 26, 9, 0xFA);

            clickScene(app, 119, 112); // +1 Hunter
            clickScene(app, 159, 112); // +1 Laser cannon
            PlayerFleetView updatedStrike = findFleetById(active(session), strikeId);
            assertThat(updatedStrike.slots().stream()
                            .filter(s -> s.row() == 0 && s.slotIndex() == 0)
                            .findFirst()
                            .orElseThrow())
                    .satisfies(slot -> {
                        assertThat(slot.count()).isEqualTo(1);
                        assertThat(slot.attachments().get(0)).isEqualTo(1);
                    });
            LocalForceView kllatooForce = active(session).localForces().stream()
                    .filter(lf -> "amnesty.p2".equals(lf.bodyId()))
                    .findFirst()
                    .orElseThrow();
            assertThat(kllatooForce.items().get(0)).isEqualTo(1);
            assertThat(kllatooForce.items().get(8)).isEqualTo(2);

            // Switch to Hauler 1 (Category 2 Transfer ship, remoteStockIndex == 0): 0xF9 read-only & no footer stock.
            assertThat(dispatch(session, new GameCommand.SelectFleetGroup(haulerId))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            clickScene(app, 305, 138); // Page down to Trade category 2
            app.renderCpuFrameForTesting();
            assertTextDrawn(canvas, charset, 16, 176, 5, "Sloop", 0xF9);
            assertBoxLacksColour(canvas, 62, 176, 24, 8, 0xFA);
            assertBoxContainsColour(canvas, 106, 108, 26, 9, 0xFA);
            assertBoxLacksColour(canvas, 106, 108, 26, 9, 0xFD);

            clickScene(app, 119, 112); // Rejected off-home Transfer ship add
            assertThat(findFleetById(active(session), haulerId).slots().stream()
                            .filter(s -> s.row() == 0 && s.slotIndex() == 0)
                            .findFirst()
                            .orElseThrow()
                            .count())
                    .isEqualTo(1);
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName(
            "Fleet Control preserves Control Panel icon 16 across Surface and Info hops and gates Miner Station by moon-ignoring planet match")
    void fleetControlSurfaceInfoHandoffAndMoonIgnoringMinerStation(
            String editionName, Path mediaDir, @TempDir Path tempDir) throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(mediaDir);
        var prefStore = new PreferencesStore(tempDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                seedWithOresAndCredits(catalogue, 350_000L),
                prefs,
                MediaManifestLoader.loadDefault(),
                711L,
                storage);
        var app = DesktopApplication.builder(session, prefs, prefStore)
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(false)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .build();

        try {
            enterCommandRoom(app, session);
            CampaignSnapshot baseSnap = saveAndReadSlot(session, storage, catalogue, 1, "base-handoff");
            CampaignSnapshot readySnap = prepareFreightSnapshot(catalogue, baseSnap);
            storage.write(new SaveSlot.ManualSlot(2), SaveKind.MANUAL, readySnap);
            assertThat(dispatch(session, new GameCommand.OpenCampaignDisk()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);

            // Create Hauler Trade fleet at HOME (amnesty.p5) with 1 Transfer ship + 1 Miner Station.
            assertThat(dispatch(session, new GameCommand.OpenShipInfo()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenNewFleetEditor()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.SetNewFleetEditorName("Hauler"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.CycleNewFleetEditorKind())
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.CommitNewFleetGroup()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            String fleetId =
                    active(session).economy().fleets().playerFleets().getFirst().id();
            assertThat(dispatch(
                                    session,
                                    new GameCommand.AdjustGroupUnit(fleetId, FleetEquipmentCategory.TRADE_SHIPS, 0, 1))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(
                                    session,
                                    new GameCommand.AdjustGroupAttachment(
                                            fleetId, FleetEquipmentCategory.TRADE_SHIPS, 0, 3, 1))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenFleetControl()).status())
                    .isEqualTo(CommandStatus.APPLIED);

            // Docked on founded HOME (amnesty.p5), CMD_ADD_MINER_STATION must be absent on FLEET_CONTROL.
            assertThat(dispatch(session, new GameCommand.SelectBody("amnesty.p5"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(DesktopToolbarResolver.activeToolbar(session.catalogue(), session.projection(), app.uiState())
                            .contains(ToolbarCommand.ADD_MINER_STATION))
                    .isFalse();

            // Navigate Fleet Control (17) -> Surface (20) <-> Info (8) -> Fleet Control (17), retaining Icon 16 and
            // verifying moon-ignoring (1, 5) ADD_MINER_STATION eligibility on Apollo (amnesty.p5.m1).
            parkCursor(app);
            clickToolbarCommand(app, session, ToolbarCommand.PLANET_MAIN);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);
            assertThat(app.uiState().isSurfaceFromFleetControl()).isTrue();
            assertThat(DesktopToolbarResolver.activeToolbar(session.catalogue(), session.projection(), app.uiState())
                            .presentCommands())
                    .contains(ToolbarCommand.CONTROL_PANEL)
                    .doesNotContain(ToolbarCommand.ADD_MINER_STATION);

            assertThat(dispatch(session, new GameCommand.SelectBody("amnesty.p5.m1"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(DesktopToolbarResolver.activeToolbar(session.catalogue(), session.projection(), app.uiState())
                            .presentCommands())
                    .contains(ToolbarCommand.CONTROL_PANEL, ToolbarCommand.ADD_MINER_STATION);

            clickToolbarCommand(app, session, ToolbarCommand.PLANET_INFO);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_INFO);
            assertThat(app.uiState().isPlanetInfoFromFleetControl()).isTrue();
            assertThat(DesktopToolbarResolver.activeToolbar(session.catalogue(), session.projection(), app.uiState())
                            .presentCommands())
                    .contains(ToolbarCommand.CONTROL_PANEL, ToolbarCommand.ADD_MINER_STATION);

            clickToolbarCommand(app, session, ToolbarCommand.PLANET_MAIN);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);
            assertThat(app.uiState().isSurfaceFromFleetControl()).isTrue();

            clickToolbarCommand(app, session, ToolbarCommand.CONTROL_PANEL);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.FLEET_CONTROL);

            clickToolbarCommand(app, session, ToolbarCommand.PLANET_MAIN);
            clickToolbarCommand(app, session, ToolbarCommand.PLANET_INFO);
            clickToolbarCommand(app, session, ToolbarCommand.CONTROL_PANEL);
            assertThat(session.projection().activeScreen())
                    .as("Direct Control Panel click from Colony Info returns to Fleet Control on %s", editionName)
                    .isEqualTo(NavigationScreen.FLEET_CONTROL);

            // Deploy Miner Station on Apollo from Colony Surface while fleet stays docked at HOME -> after notice ACK,
            // deployedDroids == 1 and second deploy icon hides.
            clickToolbarCommand(app, session, ToolbarCommand.PLANET_MAIN);
            assertThat(dispatch(session, new GameCommand.SelectBody("amnesty.p5.m1"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            clickToolbarCommand(app, session, ToolbarCommand.ADD_MINER_STATION);
            ackAllNotices(session);
            assertThat(active(session)
                            .economy()
                            .body("amnesty.p5.m1")
                            .orElseThrow()
                            .deployedDroids())
                    .isEqualTo(1);
            assertThat(DesktopToolbarResolver.activeToolbar(session.catalogue(), session.projection(), app.uiState())
                            .contains(ToolbarCommand.ADD_MINER_STATION))
                    .isFalse();
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName(
            "Star Map preserves non-Amnesty Phoenix zoom-out selection and Destination Picker enforces hyperdrive kit and pilot grade")
    void starMapPhoenixZoomOutAndDestinationPickerHyperdriveAndPilotGates(
            String editionName, Path mediaDir, @TempDir Path tempDir) throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(mediaDir);
        var prefStore = new PreferencesStore(tempDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                seedWithOresAndCredits(catalogue, 500_000L),
                prefs,
                MediaManifestLoader.loadDefault(),
                713L,
                storage);
        var app = DesktopApplication.builder(session, prefs, prefStore)
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(false)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .build();

        try {
            enterCommandRoom(app, session);
            CampaignSnapshot baseSnap = saveAndReadSlot(session, storage, catalogue, 1, "base-interstellar");
            CampaignSnapshot interstellarSnap = prepareInterstellarSnapshot(catalogue, baseSnap);
            storage.write(new SaveSlot.ManualSlot(2), SaveKind.MANUAL, interstellarSnap);
            assertThat(dispatch(session, new GameCommand.OpenCampaignDisk()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);

            List<PlayerFleetView> fleets = active(session).economy().fleets().playerFleets();
            String hunterOnlyId = fleets.stream()
                    .filter(f -> "Scout 1".equals(f.name()))
                    .findFirst()
                    .orElseThrow()
                    .id();
            String destroyerId = fleets.stream()
                    .filter(f -> "Starship".equals(f.name()))
                    .findFirst()
                    .orElseThrow()
                    .id();

            // 1. Star Map: click Phoenix tab (288, 77), zoom into a Phoenix planet, zoom out -> stays on Phoenix.
            assertThat(dispatch(session, new GameCommand.OpenStarMap()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            parkCursor(app);
            clickScene(app, 288, 77); // System tab 2 = PHOENIX
            assertThat(active(session).economy().starMap().selectedSystemId()).isEqualTo("phoenix");
            assertThat(app.uiState().survey().starMapSystemId()).isEqualTo("phoenix");

            SurveyScreenHotspots.StarMapBodyPlacement firstPhoenixPlanet =
                    StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                                    catalogue, active(session), app.uiState().survey())
                            .stream()
                            .findFirst()
                            .orElseThrow();
            clickScene(
                    app,
                    firstPhoenixPlanet.x() + (firstPhoenixPlanet.size() / 2),
                    firstPhoenixPlanet.y() + (firstPhoenixPlanet.size() / 2));
            assertThat(app.uiState().survey().starMapZoomedBodyId()).isNotEmpty();

            clickToolbarCommand(app, session, ToolbarCommand.ZOOM_OUT);
            assertThat(app.uiState().survey().starMapZoomedBodyId()).isEmpty();
            assertThat(active(session).economy().starMap().selectedSystemId())
                    .as("Star Map zoom-out must preserve Phoenix on %s", editionName)
                    .isEqualTo("phoenix");
            assertThat(app.uiState().survey().starMapSystemId()).isEqualTo("phoenix");

            // 2. Switch system back to Amnesty, open Destination Picker for Hunter-only orbiting Scout -> no
            // hyperdrive.
            clickScene(app, 288, 58); // System tab 1 = AMNESTY
            assertThat(dispatch(session, new GameCommand.OpenShipInfo()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.SelectFleetGroup(hunterOnlyId))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenFleetControl()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            clickScene(app, 160, 168); // Move hotspot (18)
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.DESTINATION_PICKER);

            clickToolbarCommand(app, session, ToolbarCommand.ZOOM_OUT);
            clickScene(app, 288, 77); // Phoenix tab in Destination Picker
            assertThat(app.uiState().localModal()).isNotNull();
            assertThat(app.uiState().localModal().lines()).containsExactly("This group lacks a hyperdrive.");
            clickScene(app, 160, 100); // Dismiss modal
            assertThat(app.uiState().localModal()).isNull();
            clickToolbarCommand(app, session, ToolbarCommand.ABORT_MOVE);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.FLEET_CONTROL);

            // 3. Destroyer orbiting Starship with Grade-1 pilot Bruce Jordan -> long-voyage rejection modal.
            assertThat(dispatch(session, new GameCommand.SelectFleetGroup(destroyerId))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            clickScene(app, 160, 168); // Move hotspot -> Destination Picker
            clickToolbarCommand(app, session, ToolbarCommand.ZOOM_OUT);
            clickScene(app, 288, 77); // Phoenix tab
            assertThat(app.uiState().localModal()).isNotNull();
            assertThat(app.uiState().localModal().lines())
                    .containsExactly("Destination exceeds your pilot's", "navigation range.");
            clickScene(app, 160, 100); // Dismiss modal
            clickToolbarCommand(app, session, ToolbarCommand.ABORT_MOVE);

            // 4. Hire Grade-3 pilot Julie-Anne Roxford -> Destination Picker switches to Phoenix cleanly.
            assertThat(dispatch(session, new GameCommand.ReturnToCommandRoom()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.HireCandidate("julie-anne-roxford"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenShipInfo()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.SelectFleetGroup(destroyerId))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenFleetControl()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            clickScene(app, 160, 168);
            clickToolbarCommand(app, session, ToolbarCommand.ZOOM_OUT);
            clickScene(app, 288, 77);
            assertThat(app.uiState().localModal()).isNull();
            assertThat(app.uiState().survey().starMapSystemId()).isEqualTo("phoenix");
        } finally {
            app.dispose();
        }
    }

    private static CampaignSnapshot saveAndReadSlot(
            PlaySession session, FileSaveStorage storage, DefinitionCatalogue catalogue, int slotIndex, String label) {
        var slot = new SaveSlot.ManualSlot(slotIndex);
        assertThat(dispatch(session, new GameCommand.OpenCampaignDisk()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(dispatch(session, new GameCommand.RequestSave(slotIndex, label))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        return ((SaveStorage.LoadResult.Loaded) storage.read(slot, catalogue)).snapshot();
    }

    private static void clickToolbarCommand(DesktopApplication app, PlaySession session, ToolbarCommand command) {
        ToolbarSlots toolbar =
                DesktopToolbarResolver.activeToolbar(session.catalogue(), session.projection(), app.uiState());
        int idx = toolbar.indexOf(command)
                .orElseThrow(() -> new AssertionError("Command " + command + " not present on toolbar: " + toolbar));
        if (idx >= ToolbarSlots.SLOTS_PER_PAGE && app.uiState().toolbarPage() == 0) {
            clickScene(app, 304, 16);
        } else if (idx < ToolbarSlots.SLOTS_PER_PAGE && app.uiState().toolbarPage() == 1) {
            clickScene(app, 304, 16);
        }
        int slotOnPage = idx % ToolbarSlots.SLOTS_PER_PAGE;
        clickScene(app, (slotOnPage * 48) + 24, 16);
    }

    private static byte[] captureRegionBytes(IndexedCanvas canvas, int x, int y, int w, int h) {
        byte[] out = new byte[w * h];
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                out[(dy * w) + dx] = (byte) canvas.pixelAt(x + dx, y + dy);
            }
        }
        return out;
    }

    private static void assertBoxContainsColour(IndexedCanvas canvas, int x, int y, int w, int h, int colourIndex) {
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                if (canvas.pixelAt(x + dx, y + dy) == colourIndex) {
                    return;
                }
            }
        }
        throw new AssertionError(String.format(
                Locale.ROOT, "Expected palette index 0x%02X inside box (%d,%d,%d,%d)", colourIndex, x, y, w, h));
    }

    private static void assertBoxLacksColour(IndexedCanvas canvas, int x, int y, int w, int h, int colourIndex) {
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                if (canvas.pixelAt(x + dx, y + dy) == colourIndex) {
                    throw new AssertionError(String.format(
                            Locale.ROOT,
                            "Unexpected palette index 0x%02X at (%d,%d) inside box (%d,%d,%d,%d)",
                            colourIndex,
                            x + dx,
                            y + dy,
                            x,
                            y,
                            w,
                            h));
                }
            }
        }
    }

    private static CampaignSnapshot prepareRemoteWarehouseSnapshot(
            DefinitionCatalogue catalogue, CampaignSnapshot base) {
        var home = base.universe().bodies().stream()
                .map(BodyKnowledge::body)
                .filter(b -> "amnesty.p5".equals(b.toBodyId().value()))
                .findFirst()
                .orElseThrow();
        var kllatoo = base.universe().planets().keySet().stream()
                .filter(p -> "amnesty.p2".equals(p.toBodyId().value()))
                .findFirst()
                .orElseThrow();

        var planets = new HashMap<>(base.universe().planets());
        planets.put(kllatoo, PlanetKnowledge.EXPLORED);
        var bodies = new ArrayList<>(base.universe().bodies());
        bodies.removeIf(b -> kllatoo.equals(b.body()));
        bodies.add(new BodyKnowledge(kllatoo, true, 70, true));
        var universe =
                new UniverseKnowledge(base.universe().names(), base.universe().systems(), planets, bodies);

        var spType = catalogue.facilityTypes().stream()
                .map(f -> f.id())
                .filter(id -> "spaceport".equals(id.value()))
                .findFirst()
                .orElseThrow();
        var msType = catalogue.facilityTypes().stream()
                .map(f -> f.id())
                .filter(id -> "miner-station".equals(id.value()))
                .findFirst()
                .orElseThrow();
        var facilities = new ArrayList<>(base.facilities());
        long nextSeq = base.facilityAllocatorLastSequence() + 1;
        facilities.add(new FacilityEntry(
                nextSeq++,
                new FacilityInstallation(
                        spType,
                        new FacilityInstallation.Site(kllatoo, 1, 1),
                        new FacilityInstallation.Work(0, 100),
                        new FacilityInstallation.Operation(true, 0, 0, 100))));
        facilities.add(new FacilityEntry(
                nextSeq++,
                new FacilityInstallation(
                        msType,
                        new FacilityInstallation.Site(kllatoo, 7, 2),
                        new FacilityInstallation.Work(0, 100),
                        new FacilityInstallation.Operation(true, 0, 0, 100))));

        var inventions = new ArrayList<InventionEntry>(base.inventions().size());
        for (InventionEntry entry : base.inventions()) {
            String id = entry.id().value();
            if ("hunter".equals(id)
                    || "laser-cannon".equals(id)
                    || "miner-droid".equals(id)
                    || "transfer-ship".equals(id)
                    || "miner-station".equals(id)) {
                inventions.add(new InventionEntry(entry.id(), ResearchKnowledge.DONE, 0));
            } else {
                inventions.add(entry);
            }
        }

        OpeningRecords.Colony homeColony = base.strategic().records().colonies().stream()
                .filter(c -> "amnesty.p5".equals(c.body()))
                .findFirst()
                .orElseThrow();
        var colonies = new ArrayList<>(base.strategic().records().colonies());
        colonies.removeIf(c -> "amnesty.p2".equals(c.body()));
        colonies.add(new OpeningRecords.Colony(
                "amnesty.p2", true, 500, 10, 5, homeColony.morale(), ColonyHazardState.NONE, 0));

        OpeningRecords oldRecords = base.strategic().records();
        var records = new OpeningRecords(
                colonies,
                oldRecords.deployments(),
                oldRecords.retainedConstructionPower(),
                oldRecords.candidateMemory(),
                oldRecords.researchWork(),
                oldRecords.queue(),
                oldRecords.pieceWork(),
                Map.of(),
                oldRecords.localAvailability());

        Forces oldForces = base.strategic().forces();
        var filteredGarrisons = oldForces.garrisons().stream()
                .filter(g -> !kllatoo.equals(g.body()))
                .toList();
        var factions =
                base.strategic().politics().factions().stream().map(f -> f.id()).toList();
        var forces0 = new StartingForces(
                        List.of(
                                LocalForce.of(home, UnitCounts.zero(), 10),
                                new LocalForce(
                                        kllatoo,
                                        "Planet forces",
                                        UnitCounts.zero(),
                                        UnitWeapons.zero(),
                                        10,
                                        List.of(2, 0, 0, 0, 0, 0, 0, 0, 3, 0, 0, 0, 2))),
                        filteredGarrisons,
                        List.of(),
                        true,
                        List.of(true, true, true, true))
                .instantiate(factions);
        var strikeCreate = forces0.createPlayerFleet("Strike 1", FleetKind.ARMY, kllatoo);
        var haulerCreate = strikeCreate.forces().createPlayerFleet("Hauler 1", FleetKind.TRADE, kllatoo);
        Forces finalForces = haulerCreate
                .forces()
                .updatePlayerFleet(
                        strikeCreate.created().id(),
                        f -> new PlayerFleet(
                                f.name(),
                                FleetKind.ARMY,
                                FleetStatus.DOCKED,
                                kllatoo,
                                0,
                                0,
                                0,
                                FleetComposition.empty(),
                                FleetCargo.empty()))
                .updatePlayerFleet(
                        haulerCreate.created().id(),
                        f -> new PlayerFleet(
                                f.name(),
                                FleetKind.TRADE,
                                FleetStatus.DOCKED,
                                kllatoo,
                                0,
                                0,
                                0,
                                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(1, 0, 0, 0, 0)),
                                FleetCargo.empty()));

        RetainedEconomyState oldEco = base.strategic().economy();
        var economy = oldEco.toBuilder()
                .starterTasks(List.of())
                .treasuryCarry(oldEco.treasuryCarry())
                .remoteOres(oldEco.remoteOres())
                .storageAlertState(oldEco.storageAlertState())
                .colonyDetails(oldEco.colonyDetails())
                .personnel(oldEco.personnel())
                .spaceLocal(oldEco.spaceLocal())
                .selectedBody(oldEco.selectedBody())
                .activeResearchId(oldEco.activeResearchId())
                .satelliteTheftDone(oldEco.satelliteTheftDone())
                .satelliteTheftTimer(oldEco.satelliteTheftTimer())
                .reconDetails(oldEco.reconDetails())
                .messages(oldEco.messages())
                .activeFleetListMode(FleetListMode.MOBILE)
                .selectedMobileFleetId("")
                .selectedPlanetForceId("")
                .storyClocks(oldEco.storyClocks())
                .interaction(oldEco.interaction())
                .selectedStarMapSystemId("amnesty")
                .build();
        var politics = base.strategic().politics().claimBodyForPlayer(kllatoo, false);
        var strategic = new StrategicState(politics, finalForces, records, economy);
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
                facilities,
                nextSeq - 1,
                inventions,
                base.noticeAllocatorLastSequence(),
                strategic);
    }

    private static CampaignSnapshot prepareInterstellarSnapshot(DefinitionCatalogue catalogue, CampaignSnapshot base) {
        var home = base.universe().bodies().stream()
                .map(BodyKnowledge::body)
                .filter(b -> "amnesty.p5".equals(b.toBodyId().value()))
                .findFirst()
                .orElseThrow();
        var phoenixSysId = catalogue.systems().stream()
                .map(s -> s.id())
                .filter(id -> "phoenix".equals(id.value()))
                .findFirst()
                .orElseThrow();
        var systems = new HashMap<>(base.universe().systems());
        systems.put(phoenixSysId, SystemKnowledge.EXPLORED);
        var planets = new HashMap<>(base.universe().planets());
        var bodies = new ArrayList<>(base.universe().bodies());
        for (var p : base.universe().planets().keySet()) {
            if ("phoenix".equals(p.system().value())) {
                planets.put(p, PlanetKnowledge.EXPLORED);
                bodies.removeIf(b -> p.equals(b.body()));
                bodies.add(new BodyKnowledge(p, true, 60, false));
            }
        }
        var universe = new UniverseKnowledge(base.universe().names(), systems, planets, bodies);

        var inventions = new ArrayList<InventionEntry>(base.inventions().size());
        for (InventionEntry entry : base.inventions()) {
            String id = entry.id().value();
            if ("hunter".equals(id) || "destroyer".equals(id) || "hyperspace-drive".equals(id)) {
                inventions.add(new InventionEntry(entry.id(), ResearchKnowledge.DONE, 0));
            } else {
                inventions.add(entry);
            }
        }

        Forces oldForces = base.strategic().forces();
        var forces0 = Forces.builder()
                .localForces(oldForces.localForces())
                .garrisons(oldForces.garrisons())
                .foreignForces(oldForces.foreignForces())
                .playerFleets(List.of())
                .localAllocator(oldForces.localAllocator())
                .foreignAllocators(oldForces.foreignAllocators())
                .playerFleetAllocator(0L)
                .fleetAccess(true)
                .groupKindPermissions(List.of(true, true, true, true))
                .build();
        var scoutCreate = forces0.createPlayerFleet("Scout 1", FleetKind.ARMY, home);
        var starshipCreate = scoutCreate.forces().createPlayerFleet("Starship", FleetKind.ARMY, home);
        Forces finalForces = starshipCreate
                .forces()
                .updatePlayerFleet(
                        scoutCreate.created().id(),
                        f -> new PlayerFleet(
                                f.name(),
                                FleetKind.ARMY,
                                FleetStatus.ORBITING,
                                home,
                                0,
                                0,
                                0,
                                FleetComposition.empty().withSlot(0, 0, new FleetUnitSlot(1, 0, 0, 0, 0)),
                                FleetCargo.empty()))
                .updatePlayerFleet(
                        starshipCreate.created().id(),
                        f -> new PlayerFleet(
                                f.name(),
                                FleetKind.ARMY,
                                FleetStatus.ORBITING,
                                home,
                                0,
                                0,
                                0,
                                FleetComposition.empty().withSlot(0, 2, new FleetUnitSlot(1, 0, 0, 0, 0)),
                                FleetCargo.empty()));

        RetainedEconomyState oldEco = base.strategic().economy();
        PersonnelSnapshot oldPers = oldEco.personnel();
        var appointments = new EnumMap<StaffRole, String>(StaffRole.class);
        appointments.putAll(oldPers.appointments());
        appointments.put(StaffRole.PILOT, "bruce-jordan");
        var exp = new EnumMap<StaffRole, Integer>(StaffRole.class);
        exp.putAll(oldPers.currentExperience());
        exp.put(StaffRole.PILOT, 10);
        var personnel = new PersonnelSnapshot(
                appointments,
                exp,
                oldPers.currentSkills(),
                oldPers.courses(),
                oldPers.activeQuote(),
                oldPers.scientistLoanTimer());
        var economy = oldEco.toBuilder()
                .starterTasks(List.of())
                .treasuryCarry(oldEco.treasuryCarry())
                .remoteOres(oldEco.remoteOres())
                .storageAlertState(oldEco.storageAlertState())
                .colonyDetails(oldEco.colonyDetails())
                .personnel(personnel)
                .spaceLocal(oldEco.spaceLocal())
                .selectedBody(oldEco.selectedBody())
                .activeResearchId(oldEco.activeResearchId())
                .satelliteTheftDone(oldEco.satelliteTheftDone())
                .satelliteTheftTimer(oldEco.satelliteTheftTimer())
                .reconDetails(oldEco.reconDetails())
                .messages(oldEco.messages())
                .activeFleetListMode(FleetListMode.MOBILE)
                .selectedMobileFleetId("")
                .selectedPlanetForceId("")
                .storyClocks(oldEco.storyClocks())
                .interaction(oldEco.interaction())
                .selectedStarMapSystemId("amnesty")
                .build();
        var strategic = new StrategicState(
                base.strategic().politics(), finalForces, base.strategic().records(), economy);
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
                base.facilities(),
                base.facilityAllocatorLastSequence(),
                inventions,
                base.noticeAllocatorLastSequence(),
                strategic);
    }

    private static CampaignSnapshot prepareFreightSnapshot(DefinitionCatalogue catalogue, CampaignSnapshot base) {
        var updatedBodies = new ArrayList<CampaignSnapshot.BodyKnowledge>(
                base.universe().bodies().size());
        boolean sawApollo = false;
        for (var bk : base.universe().bodies()) {
            if ("amnesty.p5.m1".equals(bk.body().toBodyId().value())) {
                updatedBodies.add(new CampaignSnapshot.BodyKnowledge(bk.body(), true, 20, true));
                sawApollo = true;
            } else {
                updatedBodies.add(bk);
            }
        }
        if (!sawApollo) {
            var apolloRef = base.universe().bodies().stream()
                    .map(CampaignSnapshot.BodyKnowledge::body)
                    .filter(b -> "amnesty.p5.m1".equals(b.toBodyId().value()))
                    .findFirst()
                    .orElseThrow();
            updatedBodies.add(new CampaignSnapshot.BodyKnowledge(apolloRef, true, 20, true));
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

    private static NewGameSeed seedWithOresAndCredits(DefinitionCatalogue catalogue, long credits) throws IOException {
        try (var in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            assertThat(in).isNotNull();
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
            assertThat(raw).contains(zeroOres);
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

    private static PlayerFleetView findFleetById(CampaignView.Active active, String fleetId) {
        return active.economy().fleets().playerFleets().stream()
                .filter(f -> fleetId.equals(f.id()))
                .findFirst()
                .orElseThrow();
    }

    private static boolean regionContainsFontGlyphs(IndexedCanvas canvas, int x, int y, int w, int h, int colour) {
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                if (canvas.pixelAt(x + dx, y + dy) == colour) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void assertTextDrawn(
            IndexedCanvas actual, CharsetGlyphSheet charset, int x, int y, int widthChars, String text, int colour) {
        var ref = new IndexedCanvas();
        ref.fillRect(x, y, widthChars * 6, 8, 0x00);
        CharsetBlitter.drawText6x8(ref, charset, x, y, widthChars, text, colour);
        for (int dy = 0; dy < 8 && (y + dy) < IndexedCanvas.HEIGHT; dy++) {
            for (int dx = 0; dx < widthChars * 6 && (x + dx) < IndexedCanvas.WIDTH; dx++) {
                int refPx = ref.pixelAt(x + dx, y + dy);
                if (refPx != 0x00) {
                    assertThat(actual.pixelAt(x + dx, y + dy))
                            .as("Pixel mismatch at (%d,%d) for '%s'", x + dx, y + dy, text)
                            .isEqualTo(refPx);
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
                assertThat(actual.pixelAt(dstX + dx, dstY + dy))
                        .as("Picture mismatch at (%d,%d)", dstX + dx, dstY + dy)
                        .isEqualTo(expected);
            }
        }
    }

    private static void enterCommandRoom(DesktopApplication app, PlaySession session) {
        dispatch(session, new GameCommand.OpenNewGameSetup());
        dispatch(session, new GameCommand.AdvanceFromNewGameSetup());
        dispatch(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        clickScene(app, 160, 100);
    }

    private static void advanceOneHour(PlaySession session) {
        int before = active(session).elapsedHours();
        dispatch(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        for (int i = 0; i < 120 && active(session).elapsedHours() == before; i++) {
            if (!(active(session).pendingNotice() instanceof PendingNoticeView.None)) {
                return;
            }
            dispatch(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        }
    }

    private static void ackAllNotices(PlaySession session) {
        while (!(active(session).pendingNotice() instanceof PendingNoticeView.None)) {
            String id = switch (active(session).pendingNotice()) {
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
            dispatch(session, new GameCommand.AcknowledgeNotice(id));
        }
    }

    private static CommandOutcome dispatch(PlaySession session, GameCommand cmd) {
        return session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, cmd));
    }

    private static CampaignView.Active active(PlaySession session) {
        return (CampaignView.Active) session.projection().campaign();
    }

    private static void parkCursor(DesktopApplication app) {
        var vp = new SceneViewport(320, 200, 1280, 800).sceneToViewport(319.5, 199.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1280, 800);
    }

    private static void clickScene(DesktopApplication app, int sx, int sy) {
        var vp = new SceneViewport(320, 200, 1280, 800).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1280, 800);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, vp.x(), vp.y(), 1280, 800);
        app.processPointerObservation(0, vp.x(), vp.y(), 1280, 800);
    }

    private static void rightClickScene(DesktopApplication app, int sx, int sy) {
        var vp = new SceneViewport(320, 200, 1280, 800).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1280, 800);
        app.processPointerObservation(PointerButtons.RIGHT_BUTTON_BIT, vp.x(), vp.y(), 1280, 800);
        app.processPointerObservation(0, vp.x(), vp.y(), 1280, 800);
    }

    private static void pressAndHoldScene(DesktopApplication app, int sx, int sy) {
        var vp = new SceneViewport(320, 200, 1280, 800).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1280, 800);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, vp.x(), vp.y(), 1280, 800);
    }

    private static void releaseScene(DesktopApplication app, int sx, int sy) {
        var vp = new SceneViewport(320, 200, 1280, 800).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1280, 800);
    }
}
