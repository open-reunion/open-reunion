package org.openreunion.desktop;

import com.badlogic.gdx.Input;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.preferences.WindowPreferences;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonyEconomyView;
import org.openreunion.session.projection.FleetRosterView.FleetSlotRowView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.GroundCombatView.GroundCombatResultView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundAssignmentView;
import org.openreunion.session.projection.ManufacturingView.ManufacturingEntryView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.testing.CampaignSnapshotFixture;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.testing.bundled.BundledCampaignFixtures;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

/**
 * End-to-end Wayland desktop smoke verifying zoomed Star Map [71] Mirach 3 assault through {@code GROUND_ASSIGNMENT}
 * ({@code GRBEOSZT.PIC}), live {@code GROUND_COMBAT} ({@code GRWAR.PIC}, {@code GRANIM1..14}, {@code ANIM/EARTH.SPD}),
 * offensive ground defeat {@code GRLOST.PIC} + {@code GRANIM.PIC} animation with idle GL cached-frame reuse between
 * updates, [65] zoomed {@code STAR_MAP} return -> [33] zoom out -> {@code F11} QuickSave -> real {@code CAMPAIGN_DISK}
 * Row 13 reload, paid Battle Tank and Twin Laser Gun Info-Buy manufacturing, Group Composition fitting, Fleet Control
 * Launch/{@code DESTINATION_PICKER} dispatch, decisive Mirach 3 conquest with static {@code GRVICT.PIC} 60 Hz GL
 * cached-frame reuse, {@code FACTION_ELIMINATED} -> Story line {@code 35} -> Scene {@code 3}
 * ({@code PIC3.PIC}/{@code ATV2.SPD}, idle GL cached-frame reuse) -> Stage-5 {@code COMMAND_ROOM} -> Star Map systems
 * 4-6 (`ANTARES`, `ORIONIS`, `LYRAE`) -> deferred Slot 2 real {@code CAMPAIGN_DISK} Row 2 reload.
 */
class MorgrulConquestDesktopSmokeTest {
    private static final String HOME = "amnesty.p5";
    private static final String MIRACH_3 = "mirach.p3";
    private static final String MIRACH_3_M1 = "mirach.p3.m1";
    private static final String MIRACH_3_M2 = "mirach.p3.m2";
    private static final String PHOENIX_3 = "phoenix.p3";

    // Spec-derived 320x200 canonical scene coordinates.
    private static final int TOOLBAR_Y = 16;
    private static final int TOOLBAR_PAGE_TOGGLE_X = 304;
    private static final int TAB_SYSTEM_X = 288;
    private static final int TAB_MIRACH_Y = 96;
    private static final int TAB_ANTARES_Y = 115;
    private static final int TAB_ORIONIS_Y = 134;
    private static final int TAB_LYRAE_Y = 153;
    private static final int ZOOMED_FLEET_TAB1_X = 273;
    private static final int ZOOMED_FLEET_TAB1_Y = 58;
    private static final int DISK_ROW_X = 60;
    private static final int DISK_ROW_2_Y = 71;
    private static final int DISK_ROW_13_Y = 170;
    private static final int GROUP_COMP_PAGE_DOWN_X = 305;
    private static final int GROUP_COMP_PAGE_DOWN_Y = 138;
    private static final int GROUP_COMP_UNIT_ROW1_X = 119;
    private static final int GROUP_COMP_UNIT_ROW1_Y = 122;
    private static final int GROUP_COMP_TANK_TWIN_X = 197;
    private static final int GROUP_COMP_TANK_TWIN_Y = 122;
    private static final int FLEET_CTRL_LAUNCH_X = 35;
    private static final int FLEET_CTRL_LAUNCH_Y = 175;
    private static final int FLEET_CTRL_MOVE_X = 160;
    private static final int FLEET_CTRL_MOVE_Y = 168;

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Morgrul conquest campaign progression, combat, and ATV2 transitions pass")
    void runSmoke() throws IOException {
        Path mediaDir = OriginalMediaAssumptions.assumeFloppyDir();
        Path logsDir = tempDir.resolve("logs");
        SmokeTestHarness.withIsolatedLogs(logsDir, () -> runScenario(mediaDir, tempDir));
        SmokeTestHarness.verifyCleanLog(logsDir, "MorgrulConquest");
    }

    private static void runScenario(Path media, Path scratch) throws IOException {
        Path captureDir = SmokeTestHarness.captureSubdir("morgrul-conquest");
        var runner = new SmokeStepRunner(captureDir);
        Path savesDir = scratch.resolve("saves");
        var prefStore = PreferencesPersistence.forFile(scratch.resolve("config/preferences.json"));

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(media);
        prefStore.save(prefs);
        SaveStorage storage = new FileSaveStorage(savesDir);
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                SmokeStepRunner.readSmokeSeed(),
                storage);
        var app = DesktopApplication.forTesting(session, prefs, prefStore);

        // 1. Entry -> New Game Setup -> Hero 1 -> Command Room -> dismiss hero splash.
        runner.addClick(
                "entry-new-game",
                SmokeStepRunner.scenePoint(160, 62),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.NEW_GAME_SETUP,
                        "Expected NEW_GAME_SETUP"));
        runner.addKeyJustPressed(
                "new-game-next",
                Input.Keys.ENTER,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.HERO_SELECTION,
                        "Expected HERO_SELECTION"));
        runner.addClick(
                "select-hero1",
                SmokeStepRunner.scenePoint(240, 100),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM
                                && a.uiState().heroConfirmationSplash() != null,
                        "Expected Hero 1 splash"));
        runner.addClick(
                "dismiss-hero-splash",
                SmokeStepRunner.scenePoint(160, 100),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().heroConfirmationSplash() == null, "Expected splash dismissed"));

        // 2. Explicit smoke pace jump to armed Battle 1 ground-loss save (COMMAND_ROOM), then drive UI via F3 ->
        // zoomed Mirach 3 -> [71] -> SPVICT [65] -> GROUND_ASSIGNMENT -> [11] -> GROUND_COMBAT -> GRLOST + GRANIM ->
        // [65] -> [33] -> F11 QuickSave -> real CAMPAIGN_DISK Row 13 reload.
        runner.addPreAndRender(
                "pace-jump-arm-mirach-ground-loss",
                (a, _, _) -> armMirachGroundLossSave(a.session(), storage, catalogue),
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM after pace-jump load"));
        runner.addKeyJustPressed(
                "open-mirach-star-map-ui",
                Input.Keys.F3,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.STAR_MAP,
                        "Expected STAR_MAP via F3"));
        runner.addClick(
                "loss-mirach-tab",
                SmokeStepRunner.scenePoint(TAB_SYSTEM_X, TAB_MIRACH_Y),
                Input.Buttons.LEFT,
                false,
                null);
        addCachedClick(runner, "loss-zoom-mirach3", locateOrbitingBody(MIRACH_3), Input.Buttons.LEFT, null);
        runner.addClick(
                "loss-select-strike",
                SmokeStepRunner.scenePoint(ZOOMED_FLEET_TAB1_X, ZOOMED_FLEET_TAB1_Y),
                Input.Buttons.LEFT,
                false,
                null);
        runner.addClick(
                "loss-launch-ground-war",
                SmokeStepRunner.scenePoint(toolbarSlotX(4), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.SPACE_COMBAT
                                || a.session().projection().activeScreen() == NavigationScreen.SPACE_COMBAT_RESULT,
                        "Expected SPACE_COMBAT or immediate SPACE_COMBAT_RESULT on [71]"));
        // Mirach 3 fixture has zero defending ships, so space combat resolves straight into SPACE_COMBAT_RESULT.
        runner.addWaitForSpaceCombatResult("wait-space-clear-for-ground-loss", 2_500, null);
        runner.addClick(
                "enter-ground-loss-assignment",
                SmokeStepRunner.scenePoint(toolbarSlotX(1), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.GROUND_ASSIGNMENT,
                            "Expected GROUND_ASSIGNMENT");
                    PendingGroundAssignmentView assign =
                            active(a).economy().groundCombat().pendingAssignment();
                    SmokeStepRunner.require(
                            assign.active() && assign.playerAttack() && MIRACH_3.equals(assign.battleBodyId()),
                            "Expected offensive Mirach 3 GROUND_ASSIGNMENT");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "01-ground-assignment-offensive");
                });

        int[] initialPortraitFrame = {-1};
        runner.addClick(
                "start-offensive-ground-loss",
                SmokeStepRunner.scenePoint(toolbarSlotX(1), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.GROUND_COMBAT,
                            "Expected GROUND_COMBAT on [11]");
                    SmokeStepRunner.require(
                            a.audioController().activeMusicPath().contains("ANIM/EARTH.SPD"),
                            "Expected ANIM/EARTH.SPD during offensive ground combat");
                    initialPortraitFrame[0] = a.uiState().groundCombatPortrait().currentFrameIndex();
                });
        runner.addWaitUntil(
                "wait-ground-loss-portrait",
                60,
                a -> a.session().projection().activeScreen() != NavigationScreen.GROUND_COMBAT
                        || a.uiState().groundCombatPortrait().currentFrameIndex() != initialPortraitFrame[0],
                (a, _, _, fbw, fbh) -> {
                    if (a.session().projection().activeScreen() == NavigationScreen.GROUND_COMBAT) {
                        runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "02-ground-combat-offensive-live");
                    }
                });
        runner.addWaitForGroundCombatResult("wait-offensive-ground-defeat", 2_500, (a, _, _, _, _) -> {
            GroundCombatResultView loss = active(a).economy().groundCombat().result();
            SmokeStepRunner.require(
                    loss.active() && !loss.playerWon() && !loss.retreated(),
                    "Expected offensive defeat GROUND_COMBAT_RESULT");
        });

        int[] initialGranimFrame = {0};
        long[] grlostFull = {0L};
        long[] grlostUploads = {0L};
        long[] grlostCached = {0L};
        runner.addMove("grlost-park-cursor", SmokeStepRunner.scenePoint(0, 199), (a, _, _, _, _) -> {
            initialGranimFrame[0] = a.uiState().groundLossAnimFrame();
            grlostFull[0] = a.presenter().fullPresents();
            grlostUploads[0] = a.presenter().uploads();
            grlostCached[0] = a.presenter().cachedPresents();
        });
        for (int t = 1; t <= 4; t++) {
            final int tick = t;
            runner.addIdleFrame(
                    "grlost-idle-" + tick,
                    (a, _, _, _, _) -> SmokeStepRunner.require(
                            a.presenter().fullPresents() == grlostFull[0]
                                    && a.presenter().uploads() == grlostUploads[0]
                                    && a.presenter().cachedPresents() == grlostCached[0] + tick
                                    && a.uiState().groundLossAnimFrame() == initialGranimFrame[0],
                            "Expected GRLOST cached present without upload or re-composite on tick " + tick));
        }
        runner.addWaitUntil(
                "wait-grlost-granim-advance",
                30,
                a -> a.uiState().groundLossAnimFrame() != initialGranimFrame[0],
                (a, _, _, fbw, fbh) ->
                        runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "03-ground-defeat-grlost-granim"));

        runner.addClick(
                "end-ground-loss-battle",
                SmokeStepRunner.scenePoint(toolbarSlotX(1), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("endbattl"),
                            "Expected endbattl SFX on [65]");
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.STAR_MAP,
                            "Expected STAR_MAP after offensive ground defeat [65]");
                    SmokeStepRunner.require(
                            MIRACH_3.equals(a.uiState().survey().starMapZoomedBodyId()),
                            "Expected preserved mirach.p3 zoom after offensive ground loss");
                    SmokeStepRunner.require(
                            a.uiState().survey().starMapSelectedFleetIdx() == 0,
                            "Expected cleared fleet tab index on post-loss return");
                });
        runner.addClick(
                "zoom-out-post-ground-loss",
                SmokeStepRunner.scenePoint(toolbarSlotX(2), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().survey().starMapZoomedBodyId().isEmpty(),
                        "Expected cleared Star Map zoom on [33]"));
        runner.addKeyJustPressed(
                "quicksave-post-ground-loss",
                Input.Keys.F11,
                false,
                (_, _, _, _, _) -> SmokeStepRunner.require(
                        Files.exists(savesDir.resolve("autosave.json")), "Expected F11 autosave.json written"));
        runner.addKeyJustPressed(
                "escape-before-autosave-reload",
                Input.Keys.ESCAPE,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM before Disk autosave reload"));
        runner.addClick(
                "command-room-page2-for-autosave",
                SmokeStepRunner.scenePoint(TOOLBAR_PAGE_TOGGLE_X, TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                null);
        runner.addClick(
                "open-disk-for-autosave-reload",
                SmokeStepRunner.scenePoint(toolbarSlotX(4), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.CAMPAIGN_DISK,
                        "Expected CAMPAIGN_DISK"));
        runner.addClick(
                "select-autosave-row13",
                SmokeStepRunner.scenePoint(DISK_ROW_X, DISK_ROW_13_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().diskSelectedSlot() == 13, "Expected autosave row 13 selected"));
        runner.addClick(
                "load-autosave-row13",
                SmokeStepRunner.scenePoint(toolbarSlotX(2), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.STAR_MAP,
                            "Expected STAR_MAP restored from autosave.json");
                    SmokeStepRunner.require(
                            "mirach".equals(a.uiState().survey().starMapSystemId()),
                            "Expected mirach Star Map restored from autosave.json");
                    PlayerFleetView restoredStrike = findFleet(active(a), "1");
                    SmokeStepRunner.require(
                            MIRACH_3.equals(restoredStrike.targetBodyId())
                                    && restoredStrike.status() == FleetStatus.ORBITING
                                    && findSlot(restoredStrike, 0, 0).count() == 6
                                    && findSlot(restoredStrike, 0, 1).count() == 8
                                    && findSlot(restoredStrike, 0, 2).count() == 1
                                    && findSlot(restoredStrike, 1, 0).count() == 0,
                            "Expected surviving Strike warships and 0 Troopers after autosave reload");
                });

        // 3. Explicit smoke pace jump to paid ground refit save (COMMAND_ROOM), then drive UI via Info-Buy -> exact
        // recipe delta scroll -> Buy/Confirm -> pace-jump wait -> Escape -> Ship Info -> Group Composition -> Fleet
        // Control Launch/Move -> Destination Picker -> pace-jump transit -> zoomed Galactic Map -> Conquest & Slot 2
        // Disk reload.
        var standardSeed = NewGameSeedLoader.loadStandard(catalogue);
        var doneAtRefit = new HashSet<String>(List.of(
                "space-station",
                "destroyer",
                "starfighter",
                "hunter",
                "trooper",
                "battle-tank",
                "laser-cannon",
                "twin-laser-gun",
                "missile",
                "plasma-gun",
                "hyperspace-drive"));
        for (var inv : standardSeed.inventions()) {
            if (inv.knowledge() == ResearchKnowledge.DONE) {
                doneAtRefit.add(inv.id().value());
            }
        }
        var unlockedAtRefit = new ArrayList<String>();
        for (var recipe : catalogue.recipes()) {
            if (doneAtRefit.contains(recipe.invention().value())) {
                unlockedAtRefit.add(recipe.id().value());
            }
        }
        int battleTankIdx = unlockedAtRefit.indexOf("battle-tank");
        int twinLaserIdx = unlockedAtRefit.indexOf("twin-laser-gun");
        SmokeStepRunner.require(
                battleTankIdx >= 0 && twinLaserIdx >= 0, "Expected unlocked refit recipes in catalogue");

        runner.addPreAndRender(
                "pace-jump-arm-ground-refit",
                (a, _, _) -> armGroundRefitSave(a.session(), storage, catalogue),
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM after paid ground refit pace jump"));
        runner.addClick(
                "open-info-buy-ui",
                SmokeStepRunner.scenePoint(toolbarSlotX(1), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.INFO_BUY,
                        "Expected INFO_BUY via Command Room slot 1"));
        for (int s = 0; s < battleTankIdx; s++) {
            boolean last = (s == battleTankIdx - 1);
            runner.addClick(
                    "scroll-tank-" + s,
                    SmokeStepRunner.scenePoint(toolbarSlotX(6), TOOLBAR_Y),
                    Input.Buttons.LEFT,
                    false,
                    last
                            ? (a, _, _, _, _) -> {
                                List<String> unlocked =
                                        unlockedRecipeIds(active(a).economy());
                                int idx = a.uiState().survey().infoBuySelectedIndex();
                                SmokeStepRunner.require(
                                        "battle-tank".equals(unlocked.get(idx)),
                                        "Expected battle-tank selected via exact toolbar scroll");
                            }
                            : null);
        }
        runner.addClick(
                "buy-item-tanks",
                SmokeStepRunner.scenePoint(toolbarSlotX(3), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                null);
        for (int k = 0; k < 4; k++) {
            runner.addClick(
                    "plus-tank-" + k,
                    SmokeStepRunner.scenePoint(toolbarSlotX(2), TOOLBAR_Y),
                    Input.Buttons.LEFT,
                    false,
                    null);
        }
        runner.addClick(
                "confirm-buy-tanks",
                SmokeStepRunner.scenePoint(toolbarSlotX(5), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    int q = manufacturingQueueFor(active(a).economy(), "battle-tank");
                    SmokeStepRunner.require(q == 4, "Expected 4 Battle Tanks queued via INFO_BUY");
                });

        int twinDelta = Math.abs(twinLaserIdx - battleTankIdx);
        int twinScrollSlot = twinLaserIdx < battleTankIdx ? toolbarSlotX(5) : toolbarSlotX(6);
        for (int s = 0; s < twinDelta; s++) {
            boolean last = (s == twinDelta - 1);
            runner.addClick(
                    "scroll-twin-" + s,
                    SmokeStepRunner.scenePoint(twinScrollSlot, TOOLBAR_Y),
                    Input.Buttons.LEFT,
                    false,
                    last
                            ? (a, _, _, _, _) -> {
                                List<String> unlocked =
                                        unlockedRecipeIds(active(a).economy());
                                int idx = a.uiState().survey().infoBuySelectedIndex();
                                SmokeStepRunner.require(
                                        "twin-laser-gun".equals(unlocked.get(idx)),
                                        "Expected twin-laser-gun selected via exact toolbar scroll");
                            }
                            : null);
        }
        runner.addClick(
                "buy-item-twins",
                SmokeStepRunner.scenePoint(toolbarSlotX(3), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                null);
        for (int k = 0; k < 4; k++) {
            runner.addClick(
                    "plus-twin-" + k,
                    SmokeStepRunner.scenePoint(toolbarSlotX(2), TOOLBAR_Y),
                    Input.Buttons.LEFT,
                    false,
                    null);
        }
        runner.addClick(
                "confirm-buy-twins",
                SmokeStepRunner.scenePoint(toolbarSlotX(5), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    int q = manufacturingQueueFor(active(a).economy(), "twin-laser-gun");
                    SmokeStepRunner.require(q == 4, "Expected 4 Twin Laser Guns queued via INFO_BUY");
                });

        // Explicit smoke pace jump: advance hours until ordered Battle Tanks & Twin Laser Guns enter Home stock.
        runner.addPreAndRender(
                "pace-jump-finish-mfg",
                (a, _, _) -> advanceHoursUntil(
                        a.session(),
                        40,
                        () -> active(a.session()).economy().homeItemStock().getOrDefault("battle-tank", 0) >= 4
                                && active(a.session()).economy().homeItemStock().getOrDefault("twin-laser-gun", 0)
                                        >= 4),
                null);
        runner.addKeyJustPressed(
                "escape-info-buy-to-room",
                Input.Keys.ESCAPE,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM on Escape from INFO_BUY"));
        runner.addClick(
                "open-ship-info-ui",
                SmokeStepRunner.scenePoint(toolbarSlotX(3), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.SHIP_INFO,
                        "Expected SHIP_INFO via Command Room slot 3"));
        runner.addClick(
                "open-group-comp-ui",
                SmokeStepRunner.scenePoint(toolbarSlotX(3), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.GROUP_COMPOSITION,
                        "Expected GROUP_COMPOSITION via Ship Info slot 3"));
        runner.addClick(
                "page-group-comp-ground",
                SmokeStepRunner.scenePoint(GROUP_COMP_PAGE_DOWN_X, GROUP_COMP_PAGE_DOWN_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().fleet().compositionCategory() == FleetEquipmentCategory.GROUND_UNITS,
                        "Expected ground category 3"));
        for (int k = 0; k < 4; k++) {
            runner.addClick(
                    "fit-tank-" + k,
                    SmokeStepRunner.scenePoint(GROUP_COMP_UNIT_ROW1_X, GROUP_COMP_UNIT_ROW1_Y),
                    Input.Buttons.LEFT,
                    false,
                    null);
            runner.addClick(
                    "fit-tank-twin-" + k,
                    SmokeStepRunner.scenePoint(GROUP_COMP_TANK_TWIN_X, GROUP_COMP_TANK_TWIN_Y),
                    Input.Buttons.LEFT,
                    false,
                    k == 3
                            ? (a, _, _, fbw, fbh) -> {
                                PlayerFleetView strike = findFleet(active(a), "1");
                                SmokeStepRunner.require(
                                        findSlot(strike, 1, 1).count() == 20, "Expected 20 fitted Battle Tanks");
                                SmokeStepRunner.require(
                                        findSlot(strike, 1, 1).attachments().get(1) == 20,
                                        "Expected 20 fitted Tank Twin Laser Guns");
                                runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "04-group-comp-ground-refit");
                            }
                            : null);
        }

        runner.addClick(
                "open-fleet-control",
                SmokeStepRunner.scenePoint(toolbarSlotX(3), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.FLEET_CONTROL,
                        "Expected FLEET_CONTROL"));
        runner.addClick(
                "launch-conquest-strike",
                SmokeStepRunner.scenePoint(FLEET_CTRL_LAUNCH_X, FLEET_CTRL_LAUNCH_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        findFleet(active(a), "1").status() == FleetStatus.ORBITING, "Expected orbiting Strike"));
        runner.addWaitUntil(
                "wait-conquest-dock-anim", 130, a -> !a.uiState().fleet().isLaunchDockAnimating(), null);
        runner.addClick(
                "open-conquest-picker",
                SmokeStepRunner.scenePoint(FLEET_CTRL_MOVE_X, FLEET_CTRL_MOVE_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.DESTINATION_PICKER,
                        "Expected DESTINATION_PICKER"));
        runner.addClick(
                "picker-zoom-out",
                SmokeStepRunner.scenePoint(toolbarSlotX(2), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().survey().starMapZoomedBodyId().isEmpty(), "Expected unzoomed picker"));
        runner.addClick(
                "picker-mirach",
                SmokeStepRunner.scenePoint(TAB_SYSTEM_X, TAB_MIRACH_Y),
                Input.Buttons.LEFT,
                false,
                null);
        addCachedClick(
                runner,
                "picker-mirach3",
                locateOrbitingBody(MIRACH_3),
                Input.Buttons.LEFT,
                (a, _, _, _, _) -> a.audioController().clearSfxHistoryForTesting());
        runner.addClick(
                "picker-confirm", SmokeStepRunner.scenePoint(160, 120), Input.Buttons.LEFT, false, (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("moveship"),
                            "Expected moveship SFX on Destination Picker confirm");
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.FLEET_CONTROL,
                            "Expected FLEET_CONTROL after confirm");
                });

        // Explicit smoke pace jump: advance flight hours until Strike orbits Mirach 3, then open Star Map via UI.
        runner.addPreAndRender(
                "pace-jump-arrive-mirach3",
                (a, _, _) -> advanceHoursUntil(
                        a.session(),
                        120,
                        () -> findFleet(active(a.session()), "1").status() == FleetStatus.ORBITING
                                && MIRACH_3.equals(
                                        findFleet(active(a.session()), "1").targetBodyId())),
                null);
        runner.addClick(
                "open-zoomed-mirach3-star-map",
                SmokeStepRunner.scenePoint(toolbarSlotX(4), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.STAR_MAP
                                && MIRACH_3.equals(a.uiState().survey().starMapZoomedBodyId()),
                        "Expected zoomed Mirach 3 STAR_MAP via Fleet Control slot 4"));
        runner.addClick(
                "conquest-select-strike",
                SmokeStepRunner.scenePoint(ZOOMED_FLEET_TAB1_X, ZOOMED_FLEET_TAB1_Y),
                Input.Buttons.LEFT,
                false,
                null);
        runner.addClick(
                "conquest-launch-war",
                SmokeStepRunner.scenePoint(toolbarSlotX(4), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                null);
        // Conquest Mirach 3 fixture has zero defending ships, so space combat resolves straight into
        // SPACE_COMBAT_RESULT.
        runner.addWaitForSpaceCombatResult("wait-conquest-space-clear", 2_500, null);
        runner.addClick(
                "conquest-enter-ground-assignment",
                SmokeStepRunner.scenePoint(toolbarSlotX(1), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.GROUND_ASSIGNMENT,
                        "Expected GROUND_ASSIGNMENT before final conquest"));
        runner.addPreAndRender(
                "queue-deferred-stage5-save",
                (a, _, _) -> {
                    var out = a.session()
                            .gateway()
                            .submit(CommandEnvelope.of(
                                    a.session().sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.RequestSave(2, "smoke-stage5-deferred")));
                    SmokeStepRunner.require(
                            out.projection().saveRequestStatus() instanceof SaveRequestStatus.Deferred,
                            "Expected Deferred save on GROUND_ASSIGNMENT");
                },
                null);
        int[] conquestPortraitFrame = {-1};
        runner.addClick(
                "start-conquest-ground-battle",
                SmokeStepRunner.scenePoint(toolbarSlotX(1), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> conquestPortraitFrame[0] =
                        a.uiState().groundCombatPortrait().currentFrameIndex());
        runner.addWaitUntil(
                "wait-conquest-portrait-advance",
                60,
                a -> a.session().projection().activeScreen() != NavigationScreen.GROUND_COMBAT
                        || a.uiState().groundCombatPortrait().currentFrameIndex() != conquestPortraitFrame[0],
                null);
        runner.addWaitForGroundCombatResult("wait-conquest-ground-victory", 2_500, (a, _, _, fbw, fbh) -> {
            GroundCombatResultView win = active(a).economy().groundCombat().result();
            SmokeStepRunner.require(
                    win.active() && win.playerWon(), "Expected victorious conquest GROUND_COMBAT_RESULT");
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "05-ground-conquest-grvict");
        });

        // Wait for any arrival alert pulse to finish so static GRVICT GL cache reuse is deterministic across seeds
        // when Battle 2 finishes in fewer than 244 presentation ticks.
        runner.addPreAndRender("grvict-finish-alert-flash", (a, _, _) -> SmokeStepRunner.finishAlertFlash(a), null);

        // Verify static GRVICT.PIC 60 Hz cached-frame reuse (no fullPresents or uploads) across 16 idle ticks.
        long[] grvictFull = {0L};
        long[] grvictUploads = {0L};
        long[] grvictCached = {0L};
        runner.addMove("grvict-park-cursor", SmokeStepRunner.scenePoint(0, 199), (a, _, _, _, _) -> {
            grvictFull[0] = a.presenter().fullPresents();
            grvictUploads[0] = a.presenter().uploads();
            grvictCached[0] = a.presenter().cachedPresents();
        });
        for (int t = 1; t <= 16; t++) {
            final int tick = t;
            runner.addIdleFrame(
                    "grvict-idle-" + tick,
                    (a, _, _, _, _) -> SmokeStepRunner.require(
                            a.presenter().fullPresents() == grvictFull[0]
                                    && a.presenter().uploads() == grvictUploads[0]
                                    && a.presenter().cachedPresents() == grvictCached[0] + tick
                                    && a.uiState().groundLossAnimFrame() == 0,
                            "Expected static GRVICT cached present across 60 Hz idle tick " + tick));
        }

        // End victory -> FACTION_ELIMINATED -> line 35 -> Scene 3 (idle cached reuse) -> Stage 5 Command Room ->
        // Star Map systems 4-6 (`ANTARES`, `ORIONIS`, `LYRAE`) -> real CAMPAIGN_DISK Slot 2 reload.
        runner.addClick(
                "end-conquest-victory",
                SmokeStepRunner.scenePoint(toolbarSlotX(1), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("endbattl"),
                            "Expected endbattl SFX on [65]");
                    SmokeStepRunner.require(
                            active(a).pendingNotice() instanceof PendingNoticeView.CampaignAlert alert
                                    && "FACTION_ELIMINATED".equals(alert.kind()),
                            "Expected FACTION_ELIMINATED alert");
                    SmokeStepRunner.require(
                            a.session().projection().saveRequestStatus() instanceof SaveRequestStatus.Deferred,
                            "Expected deferred save held on FACTION_ELIMINATED");
                });
        runner.addClick(
                "ack-faction-eliminated",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            active(a).pendingNotice() instanceof PendingNoticeView.StoryMessageLine msg
                                    && msg.lineNumber() == 35,
                            "Expected StoryMessageLine(35)");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "06-story-line-35");
                });
        runner.addClick(
                "ack-story-line-35",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.ALIEN_SCENE
                                    && active(a).economy().diplomacy().activeAlienScene() == 3,
                            "Expected ALIEN_SCENE 3");
                    SmokeStepRunner.require(
                            a.audioController().activeMusicPath().contains("ANIM/ATV2.SPD"),
                            "Expected ANIM/ATV2.SPD on Scene 3");
                    SmokeStepRunner.require(active(a).storyGrade() == 5, "Expected Stage 5 storyGrade");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, false, "07-scene-3-morgrul-end");
                });

        long[] scene3Full = {0L};
        long[] scene3Uploads = {0L};
        long[] scene3Cached = {0L};
        runner.addMove("scene3-park-cursor", SmokeStepRunner.scenePoint(0, 199), (a, _, _, _, _) -> {
            scene3Full[0] = a.presenter().fullPresents();
            scene3Uploads[0] = a.presenter().uploads();
            scene3Cached[0] = a.presenter().cachedPresents();
        });
        for (int t = 1; t <= 4; t++) {
            final int tick = t;
            runner.addIdleFrame(
                    "scene3-idle-" + tick,
                    (a, _, _, _, _) -> SmokeStepRunner.require(
                            a.presenter().fullPresents() == scene3Full[0]
                                    && a.presenter().uploads() == scene3Uploads[0]
                                    && a.presenter().cachedPresents() == scene3Cached[0] + tick,
                            "Expected ALIEN_SCENE 3 cached present without re-composite on tick " + tick));
        }

        runner.addClick(
                "dismiss-scene-3", SmokeStepRunner.scenePoint(160, 100), Input.Buttons.LEFT, false, (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                            "Expected Stage 5 COMMAND_ROOM");
                    SmokeStepRunner.require(
                            a.session().projection().saveRequestStatus() instanceof SaveRequestStatus.Written,
                            "Expected deferred Slot 2 save flushed as Written");
                });
        runner.addKeyJustPressed(
                "open-stage5-star-map",
                Input.Keys.F3,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.STAR_MAP,
                        "Expected Stage 5 STAR_MAP"));
        runner.addClick(
                "select-antares-system",
                SmokeStepRunner.scenePoint(TAB_SYSTEM_X, TAB_ANTARES_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            "antares".equals(a.uiState().survey().starMapSystemId()),
                            "Expected Antares system active on Stage 5 Star Map");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "08-stage5-star-map-antares");
                });
        runner.addClick(
                "select-orionis-system",
                SmokeStepRunner.scenePoint(TAB_SYSTEM_X, TAB_ORIONIS_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        "orionis".equals(a.uiState().survey().starMapSystemId()),
                        "Expected Orionis system active on Stage 5 Star Map"));
        runner.addClick(
                "select-lyrae-system",
                SmokeStepRunner.scenePoint(TAB_SYSTEM_X, TAB_LYRAE_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        "lyrae".equals(a.uiState().survey().starMapSystemId()),
                        "Expected Lyrae system active on Stage 5 Star Map"));

        runner.addKeyJustPressed(
                "escape-stage5-before-slot2-reload",
                Input.Keys.ESCAPE,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected Stage 5 COMMAND_ROOM before Disk Slot 2 reload"));
        runner.addClick(
                "command-room-page2-for-slot2",
                SmokeStepRunner.scenePoint(TOOLBAR_PAGE_TOGGLE_X, TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                null);
        runner.addClick(
                "open-disk-for-slot2-reload",
                SmokeStepRunner.scenePoint(toolbarSlotX(4), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.CAMPAIGN_DISK,
                        "Expected CAMPAIGN_DISK for Slot 2 reload"));
        runner.addClick(
                "select-stage5-slot2",
                SmokeStepRunner.scenePoint(DISK_ROW_X, DISK_ROW_2_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) ->
                        SmokeStepRunner.require(a.uiState().diskSelectedSlot() == 2, "Expected Slot 2 selected"));
        runner.addClick(
                "load-stage5-slot2",
                SmokeStepRunner.scenePoint(toolbarSlotX(2), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                            "Expected COMMAND_ROOM restored from Slot 2");
                    CampaignView.Active reloaded = active(a);
                    SmokeStepRunner.require(
                            reloaded.storyGrade() == 5
                                    && reloaded.economy()
                                            .body(MIRACH_3)
                                            .map(b -> b.ownedByPlayer())
                                            .orElse(false)
                                    && SystemKnowledge.DISCOVERED.equals(reloaded.economy()
                                            .starMap()
                                            .systemKnowledge()
                                            .get("antares"))
                                    && SystemKnowledge.DISCOVERED.equals(reloaded.economy()
                                            .starMap()
                                            .systemKnowledge()
                                            .get("orionis"))
                                    && SystemKnowledge.DISCOVERED.equals(reloaded.economy()
                                            .starMap()
                                            .systemKnowledge()
                                            .get("lyrae")),
                            "Expected settled Stage 5 invariants after real Slot 2 Disk reload");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "09-stage5-slot2-reloaded");
                });

        runner.addPreAndRender(
                "request-clean-exit",
                (a, _, _) -> {
                    var out = a.session()
                            .gateway()
                            .submit(CommandEnvelope.of(
                                    a.session().sessionId(), CommandSource.HEADLESS, new GameCommand.RequestExit()));
                    SmokeStepRunner.require(
                            out.status() == CommandStatus.TERMINAL,
                            "Expected TERMINAL on RequestExit, got " + out.status() + ": " + out.detail());
                },
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.EXITED,
                        "Expected EXITED after clean shutdown request"));

        runner.run(app, () -> WindowPreferences.DEFAULTS);
        SmokeTestHarness.verifyPresenterClosed(app, "MorgrulConquest");
        SmokeStepRunner.require(
                app.session().projection().activeScreen() == NavigationScreen.EXITED,
                "MorgrulConquestDesktopSmokeTest expected EXITED");
        System.out.println("MORGRUL_CONQUEST_DESKTOP_FRAMES " + runner.summarySuffix());
    }

    private static void addCachedClick(
            SmokeStepRunner runner,
            String label,
            SmokeStepRunner.CursorLocator locator,
            int button,
            SmokeStepRunner.PostFrameCheck postCheck) {
        double[] cached = new double[2];
        runner.addRelease(
                label + ":arm",
                (app, lw, lh) -> {
                    double[] pt = locator.locate(app, lw, lh);
                    cached[0] = pt[0];
                    cached[1] = pt[1];
                    return pt;
                },
                false,
                null);
        runner.addPress(label + ":press", (_, _, _) -> cached, button, false, postCheck);
        runner.addRelease(label + ":release", (_, _, _) -> cached, false, null);
    }

    private static int toolbarSlotX(int slot1To6) {
        return ((slot1To6 - 1) * 48) + 20;
    }

    private static List<String> unlockedRecipeIds(ColonyEconomyView eco) {
        var doneInventions = new HashSet<String>();
        for (ResearchProjectView proj : eco.research().projects()) {
            if (proj.knowledge() == ResearchKnowledge.DONE) {
                doneInventions.add(proj.inventionId());
            }
        }
        var out = new ArrayList<String>();
        for (ManufacturingEntryView entry : eco.manufacturing().entries()) {
            if (doneInventions.contains(entry.inventionId())) {
                out.add(entry.recipeId());
            }
        }
        return out;
    }

    private static int manufacturingQueueFor(ColonyEconomyView eco, String recipeId) {
        for (ManufacturingEntryView entry : eco.manufacturing().entries()) {
            if (recipeId.equals(entry.recipeId())) {
                return entry.queue();
            }
        }
        throw new IllegalStateException("Missing manufacturing entry: " + recipeId);
    }

    /**
     * Locates a moving orbiting body dynamically on unzoomed Star Map / Destination Picker (all static buttons, tabs,
     * and zoomed fleet slots use spec-derived coordinates).
     */
    private static SmokeStepRunner.CursorLocator locateOrbitingBody(String bodyId) {
        return (app, lw, lh) -> {
            for (var placement : StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                    app.session().catalogue(), active(app), app.uiState().survey())) {
                if (bodyId.equals(placement.bodyId())) {
                    double sx = placement.x() + (placement.size() * 0.5);
                    double sy = placement.y() + (placement.size() * 0.5);
                    var vp = OriginalCanvasPresenter.logicalViewport(lw, lh).sceneToViewport(sx, sy);
                    return new double[] {vp.x(), vp.y()};
                }
            }
            throw new IllegalStateException("Missing orbiting body placement: " + bodyId);
        };
    }

    private static void armMirachGroundLossSave(
            PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(session, storage, catalogue, "smoke-mirach-ground-loss", fx -> {
            fx.credits(400_000L);
            patchMirachBase(fx);
            patchMirachGarrisons(fx, 0, 0, 0, 61, 40);
            fx.clearPlayerFleets();
            putMilitaryFleet(fx, "1", "Strike", FleetStatus.ORBITING, MIRACH_3, 6, 8, 1, 2, 0);
            fx.unlockAllFleetAccess(1L, "1");
        });
    }

    private static void armGroundRefitSave(PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(session, storage, catalogue, "smoke-mirach-conquest", fx -> {
            fx.credits(900_000L);
            patchMirachBase(fx);
            fx.setManufacturingRate(100)
                    .markInventionsDone(List.of(
                            "space-station",
                            "destroyer",
                            "starfighter",
                            "hunter",
                            "trooper",
                            "battle-tank",
                            "laser-cannon",
                            "twin-laser-gun",
                            "missile",
                            "plasma-gun",
                            "hyperspace-drive"))
                    .stockHomeItems(Map.of("space-station", 1, "laser-cannon", 20))
                    .homeOresUniform(150_000);
            patchMirachGarrisons(fx, 0, 0, 0, 5, 2);
            fx.clearPlayerFleets();
            putMilitaryFleet(fx, "1", "Strike", FleetStatus.DOCKED, HOME, 6, 8, 2, 0, 16);
            fx.unlockAllFleetAccess(1L, "1");
        });
    }

    private static void patchMirachBase(CampaignSnapshotFixture fx) {
        fx.markInventionsDone(List.of("hyperspace-drive"))
                .storyGrade(4)
                .editStoryClocks(sc -> sc.toBuilder()
                        .jaanosianSosDone(true)
                        .jaanosianFallDone(true)
                        .morgrulAttack3Won(true)
                        .firstJumpSeen(true)
                        .build())
                .setSystemKnowledge("amnesty", SystemKnowledge.EXPLORED)
                .setSystemKnowledge("phoenix", SystemKnowledge.EXPLORED)
                .setSystemKnowledge("mirach", SystemKnowledge.EXPLORED)
                .setPlanetKnowledge(MIRACH_3, PlanetKnowledge.EXPLORED)
                .setPlanetKnowledge(PHOENIX_3, PlanetKnowledge.EXPLORED)
                .setBodyKnowledge(MIRACH_3, true, 45, false)
                .setBodyKnowledge(MIRACH_3_M1, true, 45, false)
                .setBodyKnowledge(MIRACH_3_M2, true, 45, false)
                .setBodyKnowledge(PHOENIX_3, true, 45, false)
                .setFactionRelation("morgrul", MIRACH_3, true, FactionRelation.HOSTILE)
                .setFactionRelation("kall", PHOENIX_3, true, FactionRelation.ALLIED)
                .removeForeignForcesForFaction("morgrul")
                .upsertForeignForce(
                        "1",
                        "morgrul",
                        MIRACH_3_M1,
                        ForeignForceMission.ASSAULT,
                        ForeignForceActivity.DORMANT,
                        Map.of())
                .upsertForeignForce(
                        "2",
                        "kall",
                        PHOENIX_3,
                        ForeignForceMission.ASSAULT,
                        ForeignForceActivity.STATIONED,
                        Map.of(UnitClass.TROOPER, 10, UnitClass.BATTLE_TANK, 5))
                .appointRole(StaffRole.FIGHTER, "kyle-douglas", 25)
                .appointRole(StaffRole.PILOT, "julie-anne-roxford", 25)
                .appointRole(StaffRole.BUILDER, "elanor-brady", 20);
    }

    private static void patchMirachGarrisons(
            CampaignSnapshotFixture fx, int p3H, int p3Sf, int p3D, int p3Tr, int p3Tk) {
        fx.upsertGarrison(
                        MIRACH_3,
                        Map.of(
                                UnitClass.HUNTER, p3H,
                                UnitClass.STARFIGHTER, p3Sf,
                                UnitClass.DESTROYER, p3D,
                                UnitClass.TROOPER, p3Tr,
                                UnitClass.BATTLE_TANK, p3Tk))
                .upsertGarrison(MIRACH_3_M1, Map.of());
    }

    private static void putMilitaryFleet(
            CampaignSnapshotFixture fx,
            String id,
            String name,
            FleetStatus status,
            String bodyId,
            int h,
            int sf,
            int d,
            int tr,
            int tk) {
        fx.upsertFleet(
                        id,
                        name,
                        FleetKind.ARMY,
                        status,
                        bodyId,
                        0,
                        0,
                        0,
                        Map.of(
                                UnitClass.HUNTER, h,
                                UnitClass.STARFIGHTER, sf,
                                UnitClass.DESTROYER, d,
                                UnitClass.TROOPER, tr,
                                UnitClass.BATTLE_TANK, tk))
                .upsertFleetSlotAttachments(id, UnitClass.HUNTER, h * 2, h, 0, 0)
                .upsertFleetSlotAttachments(id, UnitClass.STARFIGHTER, 0, sf * 4, sf, 0)
                .upsertFleetSlotAttachments(id, UnitClass.DESTROYER, 0, d * 2, d * 4, d)
                .upsertFleetSlotAttachments(id, UnitClass.TROOPER, tr, 0, 0, 0)
                .upsertFleetSlotAttachments(id, UnitClass.BATTLE_TANK, tk * 3, tk, 0, 0);
    }

    private static void advanceHoursUntil(PlaySession session, int maxHours, BooleanSupplier condition) {
        for (int h = 0; h < maxHours; h++) {
            if (condition.getAsBoolean()) {
                return;
            }
            assertApplied(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            for (int tick = 0; tick < 80; tick++) {
                CampaignView.Active cur = active(session);
                PendingNoticeView notice = cur.pendingNotice();
                if (!(notice instanceof PendingNoticeView.None)) {
                    assertApplied(session, new GameCommand.AcknowledgeNotice(noticeId(notice)));
                    continue;
                }
                if (session.projection().activeScreen() == NavigationScreen.ALIEN_SCENE) {
                    assertApplied(session, new GameCommand.DismissAlienScene());
                    continue;
                }
                if (cur.owedHourPending() || cur.opportunityCounter() >= 100) {
                    assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
                    continue;
                }
                assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
                if (!active(session).owedHourPending() && active(session).opportunityCounter() == 0) {
                    break;
                }
            }
        }
        SmokeStepRunner.require(
                condition.getAsBoolean(), "Smoke condition not satisfied within " + maxHours + " hours");
    }

    private static PlayerFleetView findFleet(CampaignView.Active active, String id) {
        return active.economy().fleets().playerFleets().stream()
                .filter(f -> f.id().equals(id))
                .findFirst()
                .orElseThrow();
    }

    private static FleetSlotRowView findSlot(PlayerFleetView fleet, int row, int slotIndex) {
        return fleet.slots().stream()
                .filter(s -> s.row() == row && s.slotIndex() == slotIndex)
                .findFirst()
                .orElseThrow();
    }

    private static CampaignView.Active active(DesktopApplication app) {
        return active(app.session());
    }

    private static CampaignView.Active active(PlaySession session) {
        return (CampaignView.Active) session.projection().campaign();
    }

    private static void assertApplied(PlaySession session, GameCommand command) {
        var out = session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, command));
        SmokeStepRunner.require(
                out.status() == CommandStatus.APPLIED, "Expected APPLIED for " + command + ", got " + out.detail());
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
}
