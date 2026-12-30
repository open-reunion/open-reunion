package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.badlogic.gdx.Application;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Graphics;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.audio.AudioDevice;
import com.badlogic.gdx.graphics.GL20;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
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
import org.openreunion.media.asset.CombatPictureAsset;
import org.openreunion.media.asset.DiplomacyScenePictureAsset;
import org.openreunion.media.asset.PlanetPictureAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.model.BattleSide;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.GroundUnitMode;
import org.openreunion.model.HeroId;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.OreKind;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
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
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonyEconomyView;
import org.openreunion.session.projection.FleetRosterView.FleetSlotRowView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.GroundCombatView.GroundCombatResultView;
import org.openreunion.session.projection.GroundCombatView.GroundUnitView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundAssignmentView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundEncounterView;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.ManufacturingView.ManufacturingEntryView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SpaceCombatView.SpaceCombatResultView;
import org.openreunion.testing.CampaignSnapshotFixture;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.testing.bundled.BundledCampaignFixtures;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.input.PointerButtons;

/**
 * Tier 1 desktop UI verification for offensive Mirach 3 ground loss (`GRBEOSZT`, `GRICON`, `GRWAR`, `GRLOST`/`GRANIM`
 * exact 13-tick cadence and frame reuse, `[65]` zoomed Star Map return, `F11` QuickSave + Disk reload, interactive
 * `GROUND_ASSIGNMENT` & `GROUND_COMBAT` orders/retreat), paid replacement Info-Buy (`trooper`, `battle-tank`,
 * `twin-laser-gun`), Group Composition fitting, Fleet Control Dispatch, static `GRVICT` 60 Hz cached-frame reuse, and
 * `FACTION_ELIMINATED` -> Story line `35` -> Scene `3` (`PIC3`/`ATV2`) -> Stage-5 Star Map systems 4-6 (`NAPR4..6`) +
 * deferred save flush across Floppy and Official English CD.
 */
class MorgrulConquestDesktopUiTest {
    private static final String HOME = "amnesty.p5";
    private static final String MIRACH_3 = "mirach.p3";
    private static final String MIRACH_3_M1 = "mirach.p3.m1";
    private static final String MIRACH_3_M2 = "mirach.p3.m2";
    private static final String PHOENIX_3 = "phoenix.p3";
    private static final long TEST_SEED = 9_621L;

    // Spec-derived 320x200 canonical scene coordinates.
    private static final int TOOLBAR_Y = 16;
    private static final int TOOLBAR_PAGE_TOGGLE_X = 304;
    private static final int TAB_MIRACH_X = 288;
    private static final int TAB_MIRACH_Y = 96;
    private static final int TAB_ANTARES_Y = 115;
    private static final int TAB_ORIONIS_Y = 134;
    private static final int TAB_LYRAE_Y = 153;
    private static final int ZOOMED_FLEET_TAB1_X = 273;
    private static final int ZOOMED_FLEET_TAB1_Y = 58;
    private static final int GROUND_ASSIGN_SLOT1_ADJUST_X = 66;
    private static final int GROUND_ASSIGN_SLOT1_ADJUST_Y = 64;
    private static final int GROUND_COMBAT_MOVE_X = 32;
    private static final int GROUND_COMBAT_MOVE_Y = 176;
    private static final int GROUND_COMBAT_ATTACK_X = 32;
    private static final int GROUND_COMBAT_ATTACK_Y = 192;
    private static final int DISK_ROW_X = 60;
    private static final int DISK_ROW_13_Y = 170;
    private static final int GROUP_COMP_PAGE_DOWN_X = 305;
    private static final int GROUP_COMP_PAGE_DOWN_Y = 138;
    private static final int GROUP_COMP_UNIT_ROW0_X = 119;
    private static final int GROUP_COMP_UNIT_ROW0_Y = 112;
    private static final int GROUP_COMP_UNIT_ROW1_X = 119;
    private static final int GROUP_COMP_UNIT_ROW1_Y = 122;
    private static final int GROUP_COMP_TANK_TWIN_X = 197;
    private static final int GROUP_COMP_TANK_TWIN_Y = 122;
    private static final int FLEET_CTRL_LAUNCH_X = 35;
    private static final int FLEET_CTRL_LAUNCH_Y = 175;
    private static final int FLEET_CTRL_MOVE_X = 160;
    private static final int FLEET_CTRL_MOVE_Y = 168;

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "Offensive Mirach 3 ground assault renders GRBEOSZT/GRWAR/GRANIM1..14, matches headless defeat parity, animates GRLOST/GRANIM every 13 ticks with cached reuse, returns [65] to zoomed mirach.p3, and reloads via F11 + Disk across Floppy and CD")
    void offensiveGroundLossRenderingAnimationParityStarMapReturnAndDiskReloadAcrossEditions(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = desktopPrefs(mediaDir);

        var uiPrefStore = PreferencesPersistence.forFile(tempDir.resolve("ui-config/preferences.json"));
        uiPrefStore.save(prefs);
        var uiStorage = new FileSaveStorage(tempDir.resolve("ui-saves"));
        PlaySession uiSession = createSession(catalogue, prefs, uiStorage, TEST_SEED);
        var app = newEntryApp(uiSession, prefs, uiPrefStore);

        var refStorage = new FileSaveStorage(tempDir.resolve("ref-saves"));
        PlaySession refSession = createSession(catalogue, prefs, refStorage, TEST_SEED);
        try {
            enterCommandRoom(app, uiSession);
            enterCommandRoomDirect(refSession);
            AdmittedMediaSet admitted = uiSession.admittedMediaSet().orElseThrow();
            IndexedCanvas canvas = app.presenter().canvas();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);

            // 1. Arm Mirach 3 orbital victory -> GROUND_ASSIGNMENT probe with 2 Troopers vs strong garrison.
            armMirachGroundLossSave(uiSession, uiStorage, catalogue);
            copySlot1AndLoadReference(uiStorage, refStorage, refSession, catalogue);

            dispatchApplied(refSession, new GameCommand.OpenStarMap());
            dispatchApplied(refSession, new GameCommand.SwitchStarMapSystem("mirach"));
            dispatchApplied(refSession, new GameCommand.SelectBody(MIRACH_3));
            dispatchApplied(refSession, new GameCommand.InitiateGroundAssault("1", MIRACH_3));
            for (int i = 0; i < 400 && refSession.projection().activeScreen() == NavigationScreen.SPACE_COMBAT; i++) {
                dispatchApplied(refSession, new GameCommand.StepSpaceCombat(40));
            }
            SpaceCombatResultView refSp =
                    active(refSession).economy().spaceCombat().result();
            assertThat(refSp.playerWon()).isTrue();
            assertThat(refSp.groundHandoff()).isTrue();
            dispatchApplied(refSession, new GameCommand.EndSpaceBattle(refSp.battleId(), refSp.resultId()));
            assertThat(refSession.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);
            dispatchApplied(refSession, new GameCommand.StartGroundBattle());
            if (active(refSession).economy().groundCombat().pendingEncounter().paused()) {
                dispatchApplied(refSession, new GameCommand.ToggleGroundCombatPause(false));
            }
            for (int i = 0;
                    i < 2_500 && refSession.projection().activeScreen() == NavigationScreen.GROUND_COMBAT;
                    i++) {
                dispatchApplied(refSession, new GameCommand.StepGroundCombat(1));
            }
            assertThat(refSession.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_COMBAT_RESULT);
            GroundCombatResultView refLoss =
                    active(refSession).economy().groundCombat().result();
            assertThat(refLoss.playerWon()).isFalse();

            // 2. Drive identical UI path via zoomed Star Map -> [71] (slot 4) -> SPVICT [65] (slot 1) ->
            // GROUND_ASSIGNMENT.
            openZoomedMirach3AndSelectStrike(app, uiSession);
            clickToolbarSlot(app, 4); // CMD_GROUND_WAR [71]
            for (int tick = 0;
                    tick < 2_500 && uiSession.projection().activeScreen() == NavigationScreen.SPACE_COMBAT;
                    tick++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
            clickToolbarSlot(app, 1); // CMD_END_BATTLE [65]
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);
            assertThat(DesktopInputRouter.isClockLiveScreen(uiSession.projection(), app.uiState()))
                    .isFalse();

            PendingGroundAssignmentView assign =
                    active(uiSession).economy().groundCombat().pendingAssignment();
            assertThat(assign.active()).isTrue();
            assertThat(assign.playerAttack()).isTrue();
            assertThat(assign.battleBodyId()).isEqualTo(MIRACH_3);

            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            IndexedPicture grbeoszt = app.mediaRoles().readIndexedPicture(admitted, CombatPictureAsset.GRBEOSZT);
            IndexedPicture gricon = app.mediaRoles().readIndexedPicture(admitted, CombatPictureAsset.GRICON);
            assertPictureRegionMatches(canvas, grbeoszt, 0, 121, 50, 28, 0, 170, 0x40);
            assertPictureRegionMatches(canvas, gricon, 0, 0, 16, 16, 10, 56, 0x40);

            // 3. Start battle [11] (slot 1) -> GRWAR + GRANIM1..14 portrait pixels with zero RNG coupling, then finish
            // battle matching headless parity.
            app.audioController().clearSfxHistoryForTesting();
            clickToolbarSlot(app, 1); // CMD_OK_ATTACK [11]
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_COMBAT);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("attack");
            assertThat(app.audioController().activeMusicPath()).isEqualTo("ANIM/EARTH.SPD");

            if (!active(uiSession).economy().groundCombat().pendingEncounter().paused()) {
                dispatchApplied(uiSession, new GameCommand.ToggleGroundCombatPause(true));
            }
            app.renderCpuFrameForTesting();
            IndexedPicture grwar = app.mediaRoles().readIndexedPicture(admitted, CombatPictureAsset.GRWAR);
            assertPictureRegionMatches(canvas, grwar, 0, 132, 64, 34, 0, 132, 0x40);
            assertThat(app.uiState().groundCombatPortrait().currentClipId()).isBetween(1, 14);
            int[] portraitBefore = snapshotRegion(canvas, 3, 52, 58, 79);
            assertThat(Arrays.stream(portraitBefore).anyMatch(px -> px != 0x40)).isTrue();
            long drawsBeforePortrait =
                    uiSession.campaignDiagnostics().orElseThrow().gameplayDraws();
            int pFrame0 = app.uiState().groundCombatPortrait().currentFrameIndex();
            boolean portraitAdvanced = false;
            for (int t = 0; t < 20; t++) {
                app.stepAnimationFrameForTesting();
                if (app.uiState().groundCombatPortrait().currentFrameIndex() != pFrame0) {
                    portraitAdvanced = true;
                    break;
                }
            }
            assertThat(portraitAdvanced).isTrue();
            app.renderCpuFrameForTesting();
            int[] portraitAfter = snapshotRegion(canvas, 3, 52, 58, 79);
            assertThat(portraitAfter).isNotEqualTo(portraitBefore);
            assertThat(uiSession.campaignDiagnostics().orElseThrow().gameplayDraws())
                    .isEqualTo(drawsBeforePortrait);

            dispatchApplied(uiSession, new GameCommand.ToggleGroundCombatPause(false));
            for (int tick = 0;
                    tick < 2_500 && uiSession.projection().activeScreen() == NavigationScreen.GROUND_COMBAT;
                    tick++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_COMBAT_RESULT);
            GroundCombatResultView uiLoss =
                    active(uiSession).economy().groundCombat().result();
            assertThat(uiLoss.playerWon()).isFalse();
            assertThat(uiLoss.retreated()).isFalse();
            assertThat(uiLoss).isEqualTo(refLoss);

            // 4. Verify GRLOST + GRANIM exact 13-tick cadence and 0->1->2->0 wrap with cached frame reuse between
            // changes.
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            IndexedPicture grlost = app.mediaRoles().readIndexedPicture(admitted, CombatPictureAsset.GRLOST);
            IndexedPicture granim = app.mediaRoles().readIndexedPicture(admitted, CombatPictureAsset.GRANIM);
            assertPictureRegionMatches(canvas, grlost, 0, 0, 70, 50, 0, 49, 0x40);
            for (int c = 1; c <= 4; c++) {
                String pText =
                        String.format(Locale.ROOT, "%4d", uiLoss.playerLosses().get(c - 1));
                String hText =
                        String.format(Locale.ROOT, "%4d", uiLoss.hostileLosses().get(c - 1));
                assertTextDrawn(canvas, charset, 0x57, (c * 9) + 0x4F, 4, pText, 0xF9);
                assertTextDrawn(canvas, charset, 0x57, (c * 9) + 0x86, 4, hText, 0xF9);
            }
            assertThat(app.uiState().groundLossAnimFrame()).isZero();
            assertPictureRegionMatches(canvas, granim, 0, 0, 0x32, 0x3D, 235, 50, 0x40);
            verifyGrLost13TickCadenceAndWrap(app, canvas, granim);

            // 5. END BATTLE [65] (slot 1) -> plays endbattl, returns to zoomed mirach.p3 STAR_MAP with live clock and
            // intact ships.
            app.audioController().clearSfxHistoryForTesting();
            clickToolbarSlot(app, 1); // CMD_END_BATTLE [65]
            assertThat(app.audioController().sfxHistoryForTesting()).contains("endbattl");
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
            assertThat(active(uiSession).economy().starMap().selectedSystemId()).isEqualTo("mirach");
            assertThat(app.uiState().survey().starMapSystemId()).isEqualTo("mirach");
            assertThat(app.uiState().survey().starMapZoomedBodyId()).isEqualTo(MIRACH_3);
            assertThat(DesktopInputRouter.isClockLiveScreen(uiSession.projection(), app.uiState()))
                    .isTrue();
            PlayerFleetView surviving = findFleet(active(uiSession), "1");
            assertThat(findSlot(surviving, 0, 0).count()).isEqualTo(6);
            assertThat(findSlot(surviving, 0, 1).count()).isEqualTo(8);
            assertThat(findSlot(surviving, 0, 2).count()).isEqualTo(1);
            assertThat(findSlot(surviving, 1, 0).count()).isZero();

            // 6. Zoom out [33] (slot 2), F11 QuickSave, Escape -> Disk row 13 reload preserves STAR_MAP cleanly.
            clickToolbarSlot(app, 2); // CMD_ZOOM_OUT [33]
            assertThat(app.uiState().survey().starMapZoomedBodyId()).isEmpty();
            Path autosavePath = tempDir.resolve("ui-saves/autosave.json");
            Files.deleteIfExists(autosavePath);
            app.processKeyDown(Input.Keys.F11, false);
            assertThat(Files.exists(autosavePath)).isTrue();

            app.processKeyDown(Input.Keys.ESCAPE, false);
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            clickCommandRoomToolbarSlot(app, 1, 4); // CMD_DISK_OPERATIONS [1] on page 2 slot 4
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            clickScene(app, DISK_ROW_X, DISK_ROW_13_Y);
            assertThat(app.uiState().diskSelectedSlot()).isEqualTo(13);
            clickToolbarSlot(app, 2); // CMD_LOAD [47]
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
            assertThat(active(uiSession).economy().starMap().selectedSystemId()).isEqualTo("mirach");
            assertThat(app.uiState().survey().starMapSystemId()).isEqualTo("mirach");
            assertThat(findFleet(active(uiSession), "1").targetBodyId()).isEqualTo(MIRACH_3);

            // 7. Interactive GROUND_ASSIGNMENT edits + CMD_CANCEL_ATTACK [42] + GROUND_COMBAT Move/Attack/Retreat [72].
            armMirachGroundLossSave(uiSession, uiStorage, catalogue, "mirach-ground-interactive");
            openZoomedMirach3AndSelectStrike(app, uiSession);
            clickToolbarSlot(app, 4); // CMD_GROUND_WAR [71]
            for (int tick = 0;
                    tick < 2_500 && uiSession.projection().activeScreen() == NavigationScreen.SPACE_COMBAT;
                    tick++) {
                app.stepAnimationFrameForTesting();
            }
            clickToolbarSlot(app, 1); // CMD_END_BATTLE [65]
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);

            // Adjust slot 1 (-1 -> pool[0] += 1), add Trooper slot via CMD_ADD_TROOPER [43] (slot 3), remove added
            // slot, restore slot 1 (+1), then verify CMD_CANCEL_ATTACK [42] (slot 2) returns to zoomed mirach.p3
            // STAR_MAP.
            int slotsBefore = active(uiSession)
                    .economy()
                    .groundCombat()
                    .pendingAssignment()
                    .attackerSlots()
                    .size();
            rightClickScene(app, GROUND_ASSIGN_SLOT1_ADJUST_X, GROUND_ASSIGN_SLOT1_ADJUST_Y);
            assertThat(active(uiSession)
                            .economy()
                            .groundCombat()
                            .pendingAssignment()
                            .attackerPool()
                            .getFirst())
                    .isEqualTo(1);
            clickToolbarSlot(app, 3); // CMD_ADD_TROOPER [43]
            assertThat(active(uiSession)
                            .economy()
                            .groundCombat()
                            .pendingAssignment()
                            .attackerSlots())
                    .hasSize(slotsBefore + 1);
            int addedColX = ((slotsBefore % 4) * 77) + 19;
            int addedRowY = ((slotsBefore / 4) * 23) + 64;
            clickScene(app, addedColX, addedRowY);
            assertThat(active(uiSession)
                            .economy()
                            .groundCombat()
                            .pendingAssignment()
                            .attackerSlots())
                    .hasSize(slotsBefore);
            clickScene(app, GROUND_ASSIGN_SLOT1_ADJUST_X, GROUND_ASSIGN_SLOT1_ADJUST_Y);
            assertThat(active(uiSession)
                            .economy()
                            .groundCombat()
                            .pendingAssignment()
                            .attackerPool()
                            .getFirst())
                    .isZero();

            app.audioController().clearSfxHistoryForTesting();
            clickToolbarSlot(app, 2); // CMD_CANCEL_ATTACK [42]
            assertThat(app.audioController().sfxHistoryForTesting()).contains("cancel");
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
            assertThat(app.uiState().survey().starMapZoomedBodyId()).isEqualTo(MIRACH_3);

            // Re-enter battle -> test Move, Attack, and CMD_GROUND_RETREAT [72] (slot 1).
            clickScene(app, ZOOMED_FLEET_TAB1_X, ZOOMED_FLEET_TAB1_Y);
            clickToolbarSlot(app, 4); // CMD_GROUND_WAR [71]
            for (int tick = 0;
                    tick < 2_500 && uiSession.projection().activeScreen() == NavigationScreen.SPACE_COMBAT;
                    tick++) {
                app.stepAnimationFrameForTesting();
            }
            clickToolbarSlot(app, 1); // CMD_END_BATTLE [65]
            clickToolbarSlot(app, 1); // CMD_OK_ATTACK [11]
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_COMBAT);
            if (!active(uiSession).economy().groundCombat().pendingEncounter().paused()) {
                dispatchApplied(uiSession, new GameCommand.ToggleGroundCombatPause(true));
            }
            GroundUnitView ownUnit = active(uiSession).economy().groundCombat().pendingEncounter().units().stream()
                    .filter(u -> u.side() == BattleSide.ATTACKER && u.slotIndex() == 1)
                    .findFirst()
                    .orElseThrow();
            GroundUnitView enemyUnit = active(uiSession).economy().groundCombat().pendingEncounter().units().stream()
                    .filter(u -> u.side() == BattleSide.DEFENDER && u.count() > 0)
                    .findFirst()
                    .orElseThrow();
            clickScene(app, 64 + (ownUnit.x() * 16) + 8, 52 + (ownUnit.y() * 16) + 8);
            assertThat(active(uiSession)
                            .economy()
                            .groundCombat()
                            .pendingEncounter()
                            .selectedOwnSide())
                    .isTrue();
            assertThat(active(uiSession)
                            .economy()
                            .groundCombat()
                            .pendingEncounter()
                            .selectedSlot())
                    .isEqualTo(1);
            int[] openCell = findOpenGroundCell(
                    active(uiSession).economy().groundCombat().pendingEncounter(), ownUnit);
            clickScene(app, GROUND_COMBAT_MOVE_X, GROUND_COMBAT_MOVE_Y);
            clickScene(app, 64 + (openCell[0] * 16) + 8, 52 + (openCell[1] * 16) + 8);
            assertThat(active(uiSession).economy().groundCombat().pendingEncounter().units().stream()
                            .filter(u -> u.side() == BattleSide.ATTACKER && u.slotIndex() == 1)
                            .findFirst()
                            .orElseThrow()
                            .mode())
                    .isEqualTo(GroundUnitMode.MOVE);
            clickScene(app, GROUND_COMBAT_ATTACK_X, GROUND_COMBAT_ATTACK_Y);
            clickScene(app, 64 + (enemyUnit.x() * 16) + 8, 52 + (enemyUnit.y() * 16) + 8);
            assertThat(active(uiSession).economy().groundCombat().pendingEncounter().units().stream()
                            .filter(u -> u.side() == BattleSide.ATTACKER && u.slotIndex() == 1)
                            .findFirst()
                            .orElseThrow()
                            .mode())
                    .isEqualTo(GroundUnitMode.ATTACK);

            app.audioController().clearSfxHistoryForTesting();
            clickToolbarSlot(app, 1); // CMD_GROUND_RETREAT [72]
            assertThat(app.audioController().sfxHistoryForTesting()).contains("retreat");
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_COMBAT_RESULT);
            assertThat(active(uiSession).economy().groundCombat().result().retreated())
                    .isTrue();
            assertThat(active(uiSession).economy().groundCombat().result().playerWon())
                    .isFalse();
            assertThat(findSlot(findFleet(active(uiSession), "1"), 1, 0).count())
                    .isGreaterThan(0);
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "Paid ground Info-Buy enforces 1-short gates and buys replacements, Group Composition fits Strike, Fleet Control dispatches retry, GRVICT reuses 60 Hz cached frames across 22 ticks, and FACTION_ELIMINATED -> line 35 -> Scene 3 settles Stage-5 systems 4-6 + deferred save across Floppy and CD")
    void paidGroundReplacementConquestStaticVictoryReuseScene3AndStage5SystemsAcrossEditions(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = desktopPrefs(mediaDir);

        var uiPrefStore = PreferencesPersistence.forFile(tempDir.resolve("ui-config/preferences.json"));
        uiPrefStore.save(prefs);
        var uiStorage = new FileSaveStorage(tempDir.resolve("ui-saves"));
        PlaySession uiSession = createSession(catalogue, prefs, uiStorage, TEST_SEED + 31L);
        var app = newEntryApp(uiSession, prefs, uiPrefStore);
        try {
            enterCommandRoom(app, uiSession);
            AdmittedMediaSet admitted = uiSession.admittedMediaSet().orElseThrow();
            IndexedCanvas canvas = app.presenter().canvas();

            RecipeCost trooperRecipe = recipeCost(catalogue, "trooper");
            RecipeCost tankRecipe = recipeCost(catalogue, "battle-tank");
            RecipeCost twinRecipe = recipeCost(catalogue, "twin-laser-gun");

            // 1a. 1-credit short control on Trooper (4499 vs 4500) + ample Trooper UI buy debit.
            armGroundRefitSave(uiSession, uiStorage, catalogue, 4_499L, 150_000, 150_000);
            dispatchApplied(uiSession, new GameCommand.OpenInfoBuy());
            hoverScene(app, 0, 199);
            selectInfoBuyRecipe(app, uiSession, "trooper");
            clickToolbarSlot(app, 3); // CMD_BUY_ITEM [18]
            clickToolbarSlot(app, 2); // CMD_ADD_ONE [26]
            var shortTrooperCred = (ActiveManufacturingEditorView.Open)
                    active(uiSession).economy().manufacturing().editor();
            assertThat(shortTrooperCred.recipeId()).isEqualTo("trooper");
            assertThat(shortTrooperCred.maxQuantity()).isZero();
            assertThat(shortTrooperCred.stagedQuantity()).isZero();
            clickToolbarSlot(app, 6); // CMD_CANCEL_BUY [32]

            // 1b. 1-short Energon clamp on Battle Tank (allows 1, blocks 2nd with shortOres = {"energon"}).
            int tankOneShortEnergon = (tankRecipe.ores()[1] * 2) - 1;
            armGroundRefitSave(uiSession, uiStorage, catalogue, 900_000L, tankOneShortEnergon, 150_000);
            dispatchApplied(uiSession, new GameCommand.OpenInfoBuy());
            hoverScene(app, 0, 199);
            selectInfoBuyRecipe(app, uiSession, "battle-tank");
            clickToolbarSlot(app, 3); // CMD_BUY_ITEM [18]
            clickToolbarSlot(app, 2); // CMD_ADD_ONE [26]
            clickToolbarSlot(app, 2); // CMD_ADD_ONE [26]
            var shortTankOre = (ActiveManufacturingEditorView.Open)
                    active(uiSession).economy().manufacturing().editor();
            assertThat(shortTankOre.recipeId()).isEqualTo("battle-tank");
            assertThat(active(uiSession).resources().energon()).isEqualTo(tankOneShortEnergon);
            assertThat(shortTankOre.maxQuantity()).isOne();
            assertThat(shortTankOre.stagedQuantity()).isOne();
            assertThat(shortTankOre.shortOresOnLastAdjust()).isEqualTo(Set.of(OreKind.ENERGON));
            clickToolbarSlot(app, 6); // CMD_CANCEL_BUY [32]

            // 2. Continuous ample-ore paid ground replacement refit via Info-Buy (trooper, battle-tank,
            // twin-laser-gun).
            armGroundRefitSave(uiSession, uiStorage, catalogue, 900_000L, 150_000, 150_000);
            dispatchApplied(uiSession, new GameCommand.OpenInfoBuy());
            hoverScene(app, 0, 199);

            selectInfoBuyRecipe(app, uiSession, "trooper");
            long credBeforeTr = active(uiSession).resources().credits();
            CampaignResources resBeforeTr = active(uiSession).resources();
            clickToolbarSlot(app, 3); // CMD_BUY_ITEM [18]
            clickToolbarSlot(app, 2); // CMD_ADD_ONE [26]
            clickToolbarSlot(app, 5); // CMD_OK_BUY [30]
            assertThat(active(uiSession).resources().credits()).isEqualTo(credBeforeTr - trooperRecipe.price());
            assertSixOreDebit(resBeforeTr, active(uiSession).resources(), trooperRecipe.ores(), 1);

            selectInfoBuyRecipe(app, uiSession, "battle-tank");
            long credBeforeTk = active(uiSession).resources().credits();
            CampaignResources resBeforeTk = active(uiSession).resources();
            clickToolbarSlot(app, 3); // CMD_BUY_ITEM [18]
            for (int i = 0; i < 4; i++) {
                clickToolbarSlot(app, 2); // CMD_ADD_ONE [26]
            }
            clickToolbarSlot(app, 5); // CMD_OK_BUY [30]
            assertThat(active(uiSession).resources().credits()).isEqualTo(credBeforeTk - (4L * tankRecipe.price()));
            assertSixOreDebit(resBeforeTk, active(uiSession).resources(), tankRecipe.ores(), 4);

            selectInfoBuyRecipe(app, uiSession, "twin-laser-gun");
            long credBeforeTwin = active(uiSession).resources().credits();
            CampaignResources resBeforeTwin = active(uiSession).resources();
            clickToolbarSlot(app, 3); // CMD_BUY_ITEM [18]
            for (int i = 0; i < 4; i++) {
                clickToolbarSlot(app, 2); // CMD_ADD_ONE [26]
            }
            clickToolbarSlot(app, 5); // CMD_OK_BUY [30]
            assertThat(active(uiSession).resources().credits()).isEqualTo(credBeforeTwin - (4L * twinRecipe.price()));
            assertSixOreDebit(resBeforeTwin, active(uiSession).resources(), twinRecipe.ores(), 4);

            advanceHoursUntil(
                    uiSession,
                    40,
                    () -> active(uiSession).economy().homeItemStock().getOrDefault("battle-tank", 0) >= 4
                            && active(uiSession).economy().homeItemStock().getOrDefault("twin-laser-gun", 0) >= 4
                            && active(uiSession).economy().homeItemStock().getOrDefault("trooper", 0) >= 1);

            // 3. Open GROUP_COMPOSITION, page to ground category (page down), fit Battle Tank + Twin Laser Gun +
            // Trooper.
            dispatchApplied(uiSession, new GameCommand.OpenShipInfo());
            dispatchApplied(uiSession, new GameCommand.SelectFleetListMode(FleetListMode.MOBILE));
            dispatchApplied(uiSession, new GameCommand.SelectFleetGroup("1"));
            dispatchApplied(uiSession, new GameCommand.OpenGroupComposition(false));
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.GROUP_COMPOSITION);

            clickScene(app, GROUP_COMP_PAGE_DOWN_X, GROUP_COMP_PAGE_DOWN_Y);
            assertThat(app.uiState().fleet().compositionCategory()).isEqualTo(FleetEquipmentCategory.GROUND_UNITS);

            int tanksBefore = findSlot(findFleet(active(uiSession), "1"), 1, 1).count();
            int tankTwinsBefore = findSlot(findFleet(active(uiSession), "1"), 1, 1)
                    .attachments()
                    .get(1);
            clickScene(app, GROUP_COMP_UNIT_ROW0_X, GROUP_COMP_UNIT_ROW0_Y); // +1 Trooper (s=0)
            for (int k = 0; k < 4; k++) {
                clickScene(app, GROUP_COMP_UNIT_ROW1_X, GROUP_COMP_UNIT_ROW1_Y); // +4 Tanks (s=1)
                clickScene(app, GROUP_COMP_TANK_TWIN_X, GROUP_COMP_TANK_TWIN_Y); // +4 Tank Twin (s=1,w=1)
            }
            PlayerFleetView fittedStrike = findFleet(active(uiSession), "1");
            assertThat(findSlot(fittedStrike, 1, 1).count()).isEqualTo(tanksBefore + 4);
            assertThat(findSlot(fittedStrike, 1, 1).attachments().get(1)).isEqualTo(tankTwinsBefore + 4);

            // 4. FLEET_CONTROL -> Launch -> wait dock anim -> Move -> DESTINATION_PICKER -> MIRACH -> Mirach 3.
            dispatchApplied(uiSession, new GameCommand.OpenFleetControl());
            clickScene(app, FLEET_CTRL_LAUNCH_X, FLEET_CTRL_LAUNCH_Y);
            assertThat(findFleet(active(uiSession), "1").status()).isEqualTo(FleetStatus.ORBITING);
            for (int f = 0; f < 130 && app.uiState().fleet().isLaunchDockAnimating(); f++) {
                app.stepAnimationFrameForTesting();
            }
            clickScene(app, FLEET_CTRL_MOVE_X, FLEET_CTRL_MOVE_Y);
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.DESTINATION_PICKER);
            if (!app.uiState().survey().starMapZoomedBodyId().isEmpty()) {
                clickToolbarSlot(app, 2); // CMD_ZOOM_OUT [33]
            }
            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, TAB_MIRACH_X, TAB_MIRACH_Y);
            clickOrbitingPlanet(app, uiSession, MIRACH_3);
            assertThat(app.uiState().survey().starMapZoomedBodyId()).isEqualTo(MIRACH_3);
            clickScene(app, 160, 120);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("moveship");
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.FLEET_CONTROL);

            advanceHoursUntil(
                    uiSession,
                    120,
                    () -> findFleet(active(uiSession), "1").status() == FleetStatus.ORBITING
                            && MIRACH_3.equals(findFleet(active(uiSession), "1").targetBodyId()));

            // 5. Launch decisive conquest -> clear space -> queue deferred Slot 2 save -> win Ground Combat ->
            // verify static GRVICT.PIC reuses cached frames across 22 idle 60 Hz ticks.
            openZoomedMirach3AndSelectStrike(app, uiSession);
            clickToolbarSlot(app, 4); // CMD_GROUND_WAR [71]
            for (int tick = 0;
                    tick < 2_500 && uiSession.projection().activeScreen() == NavigationScreen.SPACE_COMBAT;
                    tick++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
            clickToolbarSlot(app, 1); // CMD_END_BATTLE [65]
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);

            CommandOutcome deferredReq = dispatchApplied(uiSession, new GameCommand.RequestSave(2, "stage5-deferred"));
            assertThat(deferredReq.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);

            clickToolbarSlot(app, 1); // CMD_OK_ATTACK [11]
            for (int tick = 0;
                    tick < 2_500 && uiSession.projection().activeScreen() == NavigationScreen.GROUND_COMBAT;
                    tick++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_COMBAT_RESULT);
            GroundCombatResultView win =
                    active(uiSession).economy().groundCombat().result();
            assertThat(win.playerWon()).isTrue();

            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            CharsetGlyphSheet conquestCharset = app.mediaRoles().readCharsetSheet(admitted);
            IndexedPicture grvict = app.mediaRoles().readIndexedPicture(admitted, CombatPictureAsset.GRVICT);
            assertPictureRegionMatches(canvas, grvict, 235, 1, 50, 61, 235, 50, 0x40);
            for (int c = 1; c <= 4; c++) {
                String pText =
                        String.format(Locale.ROOT, "%4d", win.playerLosses().get(c - 1));
                String hText =
                        String.format(Locale.ROOT, "%4d", win.hostileLosses().get(c - 1));
                assertTextDrawn(canvas, conquestCharset, 0x57, (c * 9) + 0x4F, 4, pText, 0xF9);
                assertTextDrawn(canvas, conquestCharset, 0x57, (c * 9) + 0x86, 4, hText, 0xF9);
            }
            assertThat(app.uiState().groundLossAnimFrame()).isZero();
            verifyIdleFrameReuseOnDraw(app, 22);
            assertThat(app.uiState().groundLossAnimFrame()).isZero();

            // 6. END BATTLE [65] -> FACTION_ELIMINATED ("attentio") -> Story line 35 ("attentio") -> Scene 3
            // (`PICS/PIC3.PIC`, `ANIM/ATV2.SPD`, full 320x200 pixels & idle reuse) -> settled Stage-5 COMMAND_ROOM +
            // deferred save written + Star Map systems 4-6 (`NAPR4/5/6.PIC`).
            app.audioController().clearSfxHistoryForTesting();
            clickToolbarSlot(app, 1); // CMD_END_BATTLE [65]
            assertThat(app.audioController().sfxHistoryForTesting()).contains("endbattl", "attentio");
            assertThat(active(uiSession).pendingNotice())
                    .isInstanceOfSatisfying(
                            PendingNoticeView.CampaignAlert.class,
                            alert -> assertThat(alert.kind()).isEqualTo("FACTION_ELIMINATED"));
            assertThat(uiSession.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);

            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, 160, 120);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("attentio");
            assertThat(active(uiSession).pendingNotice())
                    .isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, msg -> {
                        assertThat(msg.lineNumber()).isEqualTo(35);
                        assertThat(msg.subjectId()).isEqualTo("morgrul");
                    });
            assertThat(uiSession.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);

            clickScene(app, 160, 120);
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_SCENE);
            assertThat(active(uiSession).economy().diplomacy().activeAlienScene())
                    .isEqualTo(3);
            assertThat(active(uiSession).storyGrade()).isEqualTo(5);
            assertThat(uiSession.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            assertThat(app.audioController().activeMusicPath()).isEqualTo("ANIM/ATV2.SPD");
            assertThat(app.audioController().diskSyncTrackState()).isEqualTo(3);
            IndexedPicture pic3 = app.mediaRoles().readIndexedPicture(admitted, DiplomacyScenePictureAsset.PIC3);
            assertPictureRegionMatches(canvas, pic3, 0, 0, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT - 1, 0, 0, 0x40);
            assertPictureRegionMatches(
                    canvas, pic3, 16, IndexedCanvas.HEIGHT - 1, IndexedCanvas.WIDTH - 16, 1, 16, 199, 0x40);
            hoverScene(app, 0, 0);
            app.renderCpuFrameForTesting();
            assertPictureRegionMatches(canvas, pic3, 0, IndexedCanvas.HEIGHT - 1, 16, 1, 0, 199, 0x40);
            verifyIdleFrameReuseOnDraw(app, 10);

            clickScene(app, 160, 100);
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(uiSession.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);
            assertThat(uiStorage.read(new SaveSlot.ManualSlot(2), catalogue))
                    .isInstanceOf(SaveStorage.LoadResult.Loaded.class);
            assertThat(active(uiSession).economy().body(MIRACH_3).map(BodyEconomyView::ownedByPlayer))
                    .contains(true);

            // Switch to Star Map, verify systems 4-6 tabs (`ANTARES`/`ORIONIS`/`LYRAE`) and central stars
            // `NAPR4/5/6.PIC`.
            app.processKeyDown(Input.Keys.F3, false);
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
            String[] sysIds = {"antares", "orionis", "lyrae"};
            int[] sysTabY = {TAB_ANTARES_Y, TAB_ORIONIS_Y, TAB_LYRAE_Y};
            int[] naprOrdinals = {4, 5, 6};
            hoverScene(app, 0, 199);
            for (int i = 0; i < sysIds.length; i++) {
                String sys = sysIds[i];
                assertThat(active(uiSession)
                                .economy()
                                .starMap()
                                .systemKnowledge()
                                .get(sys))
                        .isEqualTo(SystemKnowledge.DISCOVERED);
                clickScene(app, TAB_MIRACH_X, sysTabY[i]);
                assertThat(app.uiState().survey().starMapSystemId()).isEqualTo(sys);
                app.renderCpuFrameForTesting();
                IndexedPicture napr =
                        app.mediaRoles().readIndexedPicture(admitted, PlanetPictureAsset.starSystem(naprOrdinals[i]));
                assertKeyedSpriteMatches(canvas, napr, 0, 1, 64, 64, 128, 92, 0x80, 0x80);
            }
            assertThat(app.presenter().postBlitBatchCalls()).isZero();
        } finally {
            app.dispose();
        }
    }

    private static void verifyGrLost13TickCadenceAndWrap(
            DesktopApplication app, IndexedCanvas canvas, IndexedPicture granim) {
        var state = new StubGdxState();
        Graphics prevGraphics = Gdx.graphics;
        Input prevInput = Gdx.input;
        Application prevApp = Gdx.app;
        GL20 prevGl = Gdx.gl;
        try {
            Gdx.graphics = createGraphicsStub(state);
            Gdx.input = createInputStub(state);
            Gdx.app = createAppStub();
            Gdx.gl = null;
            app.resize(1280, 800);

            var parked = new SceneViewport(320, 200, 1280, 800).sceneToViewport(0.5, 199.5);
            state.cursorX = parked.x();
            state.cursorY = parked.y();
            state.rawDeltaSeconds = 0.0f;
            app.draw();
            long fullPresents = app.presenter().fullPresents();
            long cachedPresents = app.presenter().cachedPresents();

            state.rawDeltaSeconds = (float) PresentationClock.FIXED_STEP_SECONDS;
            for (int tick = 1; tick <= 39; tick++) {
                app.draw();
                cachedPresents += (tick % 13 == 0) ? 0L : 1L;
                fullPresents += (tick % 13 == 0) ? 1L : 0L;
                int expectedFrame = (tick / 13) % 3;
                assertThat(app.uiState().groundLossAnimFrame())
                        .as("Expected GRANIM frame %d at tick %d", expectedFrame, tick)
                        .isEqualTo(expectedFrame);
                assertThat(app.presenter().fullPresents())
                        .as("Unexpected full present at tick %d", tick)
                        .isEqualTo(fullPresents);
                assertThat(app.presenter().cachedPresents())
                        .as("Unexpected cached present count at tick %d", tick)
                        .isEqualTo(cachedPresents);
                if (tick == 12 || tick == 13 || tick == 26 || tick == 39) {
                    assertPictureRegionMatches(canvas, granim, expectedFrame * 0x33, 0, 0x32, 0x3D, 235, 50, 0x40);
                }
            }
        } finally {
            Gdx.graphics = prevGraphics;
            Gdx.input = prevInput;
            Gdx.app = prevApp;
            Gdx.gl = prevGl;
        }
    }

    private static void verifyIdleFrameReuseOnDraw(DesktopApplication app, int drawCount) {
        var state = new StubGdxState();
        Graphics prevGraphics = Gdx.graphics;
        Input prevInput = Gdx.input;
        Application prevApp = Gdx.app;
        GL20 prevGl = Gdx.gl;
        try {
            Gdx.graphics = createGraphicsStub(state);
            Gdx.input = createInputStub(state);
            Gdx.app = createAppStub();
            Gdx.gl = null;
            app.resize(1280, 800);

            var parked = new SceneViewport(320, 200, 1280, 800).sceneToViewport(0.5, 199.5);
            state.cursorX = parked.x();
            state.cursorY = parked.y();
            state.rawDeltaSeconds = (float) PresentationClock.FIXED_STEP_SECONDS;
            app.draw();
            long presentsAfterFirstDraw = app.presenter().fullPresents();
            long cachedAfterFirstDraw = app.presenter().cachedPresents();

            for (int i = 0; i < drawCount; i++) {
                app.draw();
            }
            assertThat(app.presenter().fullPresents()).isEqualTo(presentsAfterFirstDraw);
            assertThat(app.presenter().cachedPresents()).isEqualTo(cachedAfterFirstDraw + drawCount);
        } finally {
            Gdx.graphics = prevGraphics;
            Gdx.input = prevInput;
            Gdx.app = prevApp;
            Gdx.gl = prevGl;
        }
    }

    private static void armMirachGroundLossSave(
            PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        armMirachGroundLossSave(session, storage, catalogue, "mirach-ground-loss");
    }

    private static void armMirachGroundLossSave(
            PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue, String requestId) {
        BundledCampaignFixtures.mutateAndReloadSlot1(session, storage, catalogue, requestId, fx -> {
            fx.credits(400_000L);
            patchStage4Base(fx, true);
            patchMirachGarrisons(fx, 0, 0, 0, 61, 40);
            fx.clearPlayerFleets();
            putCustomArmyFleet(fx, "1", "Strike", FleetStatus.ORBITING, MIRACH_3, 6, 8, 1, 2, 0);
            fx.unlockAllFleetAccess(1L, "1");
        });
    }

    private static void armGroundRefitSave(
            PlaySession session,
            SaveStorage storage,
            DefinitionCatalogue catalogue,
            long credits,
            int exactEnergon,
            int otherOres) {
        BundledCampaignFixtures.mutateAndReloadSlot1(
                session, storage, catalogue, "mirach-ground-refit-" + credits + "-" + exactEnergon, fx -> {
                    fx.credits(credits);
                    patchStage4Base(fx, false);
                    fx.setManufacturingRate(100)
                            .clearManufacturingQueue()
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
                            .stockHomeItems(Map.of(
                                    "space-station", 1,
                                    "laser-cannon", 16))
                            .homeOres(new OreAmounts(
                                    otherOres, exactEnergon, otherOres, otherOres, otherOres, otherOres));
                    patchMirachGarrisons(fx, 0, 0, 0, 5, 2);
                    fx.clearPlayerFleets();
                    putCustomArmyFleet(fx, "1", "Strike", FleetStatus.DOCKED, HOME, 6, 8, 2, 0, 16);
                    fx.unlockAllFleetAccess(1L, "1");
                });
    }

    private static void patchStage4Base(CampaignSnapshotFixture fx, boolean kallAtMirach3) {
        fx.storyGrade(4)
                .editStoryClocks(sc -> sc.toBuilder()
                        .jaanosianSosDone(true)
                        .jaanosianFallDone(true)
                        .morgrulAttack1Done(true)
                        .morgrulAttack2Done(true)
                        .morgrulAttack3Done(true)
                        .morgrulAttack3Won(true)
                        .firstJumpSeen(true)
                        .build())
                .markInventionsDone(List.of("hyperspace-drive"))
                .setSystemKnowledge("amnesty", SystemKnowledge.EXPLORED)
                .setSystemKnowledge("phoenix", SystemKnowledge.EXPLORED)
                .setSystemKnowledge("mirach", SystemKnowledge.EXPLORED)
                .setPlanetKnowledge(MIRACH_3, PlanetKnowledge.EXPLORED)
                .setPlanetKnowledge(PHOENIX_3, PlanetKnowledge.EXPLORED)
                .markBodyKnown(MIRACH_3, 45)
                .markBodyKnown(MIRACH_3_M1, 45)
                .markBodyKnown(MIRACH_3_M2, 45)
                .markBodyKnown(PHOENIX_3, 45)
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
                        kallAtMirach3 ? MIRACH_3 : PHOENIX_3,
                        ForeignForceMission.ASSAULT,
                        ForeignForceActivity.STATIONED,
                        Map.of(UnitClass.TROOPER, 20, UnitClass.BATTLE_TANK, 10))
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

    private static void putCustomArmyFleet(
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

    private static void copySlot1AndLoadReference(
            SaveStorage srcStorage, SaveStorage dstStorage, PlaySession refSession, DefinitionCatalogue catalogue) {
        var loadSrc = srcStorage.read(new SaveSlot.ManualSlot(1), catalogue);
        assertThat(loadSrc).isInstanceOf(SaveStorage.LoadResult.Loaded.class);
        CampaignSnapshot snap = ((SaveStorage.LoadResult.Loaded) loadSrc).snapshot();
        dstStorage.write(new SaveSlot.ManualSlot(1), SaveKind.MANUAL, snap);
        if (refSession.projection().activeScreen() != NavigationScreen.CAMPAIGN_DISK) {
            dispatchApplied(refSession, new GameCommand.OpenCampaignDisk());
        }
        dispatchApplied(refSession, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)));
    }

    private static void openZoomedMirach3AndSelectStrike(DesktopApplication app, PlaySession session) {
        app.processKeyDown(Input.Keys.F3, false);
        hoverScene(app, 0, 199);
        if (!app.uiState().survey().starMapZoomedBodyId().isEmpty()) {
            clickToolbarSlot(app, 2); // CMD_ZOOM_OUT [33]
        }
        if (!"mirach".equals(app.uiState().survey().starMapSystemId())) {
            clickScene(app, TAB_MIRACH_X, TAB_MIRACH_Y);
        }
        assertThat(app.uiState().survey().starMapSystemId()).isEqualTo("mirach");
        clickOrbitingPlanet(app, session, MIRACH_3);
        assertThat(app.uiState().survey().starMapZoomedBodyId()).isEqualTo(MIRACH_3);
        clickScene(app, ZOOMED_FLEET_TAB1_X, ZOOMED_FLEET_TAB1_Y);
        app.renderCpuFrameForTesting();
    }

    /** Computes the dynamic orbital coordinate on unzoomed Star Map / Destination Picker for a moving body. */
    private static void clickOrbitingPlanet(DesktopApplication app, PlaySession session, String bodyId) {
        for (var placement : StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                session.catalogue(), active(session), app.uiState().survey())) {
            if (bodyId.equals(placement.bodyId())) {
                int cx = placement.x() + (placement.size() / 2);
                int cy = placement.y() + (placement.size() / 2);
                clickScene(app, cx, cy);
                return;
            }
        }
        throw new AssertionError("Missing orbiting body placement: " + bodyId);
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

    private static void selectInfoBuyRecipe(DesktopApplication app, PlaySession session, String recipeId) {
        List<String> unlocked = unlockedRecipeIds(active(session).economy());
        int targetIdx = unlocked.indexOf(recipeId);
        assertThat(targetIdx)
                .as("Expected unlocked Info-Buy recipe: %s", recipeId)
                .isGreaterThanOrEqualTo(0);
        for (int step = 0; step < 30; step++) {
            int idx = app.uiState().survey().infoBuySelectedIndex();
            if (idx == targetIdx) {
                return;
            }
            clickToolbarSlot(app, targetIdx < idx ? 5 : 6); // CMD_PROJECT_UP (slot 5) / CMD_PROJECT_DOWN (slot 6)
        }
        throw new AssertionError("Failed to select Info-Buy recipe: " + recipeId);
    }

    private static void clickToolbarSlot(DesktopApplication app, int slot1To6) {
        clickScene(app, ((slot1To6 - 1) * 48) + 20, TOOLBAR_Y);
    }

    private static void clickCommandRoomToolbarSlot(DesktopApplication app, int page0Or1, int slot1To6) {
        if (app.uiState().toolbarPage() != page0Or1) {
            clickScene(app, TOOLBAR_PAGE_TOGGLE_X, TOOLBAR_Y);
        }
        clickToolbarSlot(app, slot1To6);
    }

    private static int[] findOpenGroundCell(PendingGroundEncounterView encounter, GroundUnitView origin) {
        for (int dx = 1; dx <= 4; dx++) {
            for (int dy = 0; dy <= 2; dy++) {
                int cx = Math.clamp(origin.x() + dx, 2, 13);
                int cy = Math.clamp(origin.y() + dy, 0, 8);
                boolean occupiedByUnit =
                        encounter.units().stream().anyMatch(u -> u.count() > 0 && u.x() == cx && u.y() == cy);
                boolean occupiedByBase = encounter.bases().stream().anyMatch(b -> b.occupiesTile(cx, cy));
                if (!occupiedByUnit && !occupiedByBase) {
                    return new int[] {cx, cy};
                }
            }
        }
        throw new AssertionError("No open adjacent ground cell found near " + origin.x() + "," + origin.y());
    }

    private static int[] snapshotRegion(IndexedCanvas canvas, int x, int y, int w, int h) {
        int[] pixels = new int[w * h];
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                pixels[(dy * w) + dx] = canvas.pixelAt(x + dx, y + dy);
            }
        }
        return pixels;
    }

    private static void assertKeyedSpriteMatches(
            IndexedCanvas actual,
            IndexedPicture pic,
            int srcX,
            int srcY,
            int w,
            int h,
            int dstX,
            int dstY,
            int paletteOffset,
            int keyOffset) {
        int drawnPixels = 0;
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                int raw = pic.indexAt(srcX + dx, srcY + dy);
                if (raw != 0) {
                    int expected = (raw + paletteOffset) & 0xFF;
                    if (expected != keyOffset) {
                        assertThat(actual.pixelAt(dstX + dx, dstY + dy))
                                .as("Keyed sprite pixel mismatch at (%d,%d)", dstX + dx, dstY + dy)
                                .isEqualTo(expected);
                        drawnPixels++;
                    }
                }
            }
        }
        assertThat(drawnPixels).isGreaterThan(100);
    }

    private record RecipeCost(int price, int[] ores) {}

    private static RecipeCost recipeCost(DefinitionCatalogue catalogue, String recipeId) {
        for (var recipe : catalogue.recipes()) {
            if (recipeId.equals(recipe.id().value())) {
                var ores = recipe.ores();
                return new RecipeCost(recipe.price(), new int[] {
                    ores.detoxin(), ores.energon(), ores.kremir(), ores.lepitium(), ores.raenium(), ores.texon()
                });
            }
        }
        throw new AssertionError("Missing manufacturing recipe: " + recipeId);
    }

    private static void assertSixOreDebit(CampaignResources before, CampaignResources after, int[] unitOres, int qty) {
        assertThat(after.detoxin()).isEqualTo(before.detoxin() - (unitOres[0] * qty));
        assertThat(after.energon()).isEqualTo(before.energon() - (unitOres[1] * qty));
        assertThat(after.kremir()).isEqualTo(before.kremir() - (unitOres[2] * qty));
        assertThat(after.lepitium()).isEqualTo(before.lepitium() - (unitOres[3] * qty));
        assertThat(after.raenium()).isEqualTo(before.raenium() - (unitOres[4] * qty));
        assertThat(after.texon()).isEqualTo(before.texon() - (unitOres[5] * qty));
    }

    private static void advanceHoursUntil(PlaySession session, int maxHours, BooleanSupplier condition) {
        for (int h = 0; h < maxHours; h++) {
            if (condition.getAsBoolean()) {
                return;
            }
            dispatchApplied(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            for (int tick = 0; tick < 80; tick++) {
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
                if (cur.owedHourPending() || cur.opportunityCounter() >= 100) {
                    dispatchApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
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

    private static ApplicationPreferences desktopPrefs(Path mediaDir) {
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
        return ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(mediaDir);
    }

    private static PlaySession createSession(
            DefinitionCatalogue catalogue, ApplicationPreferences prefs, SaveStorage storage, long seed)
            throws IOException {
        return PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                seed,
                storage,
                () -> seed);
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
        enterCommandRoomDirect(session);
        clickScene(app, 160, 100);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
    }

    private static void enterCommandRoomDirect(PlaySession session) {
        dispatchApplied(session, new GameCommand.OpenNewGameSetup());
        dispatchApplied(session, new GameCommand.AdvanceFromNewGameSetup());
        dispatchApplied(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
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

    private static CampaignView.Active active(PlaySession session) {
        return (CampaignView.Active) session.projection().campaign();
    }

    private static CommandOutcome dispatchApplied(PlaySession session, GameCommand cmd) {
        CommandOutcome out = dispatchRaw(session, cmd);
        assertThat(out.status()).as("Command %s: %s", cmd, out.detail()).isEqualTo(CommandStatus.APPLIED);
        return out;
    }

    private static CommandOutcome dispatchRaw(PlaySession session, GameCommand cmd) {
        return session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, cmd));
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

    private static void hoverScene(DesktopApplication app, int sx, int sy) {
        var vp = new SceneViewport(320, 200, 1280, 800).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1280, 800);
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

    private static final class StubGdxState {
        double cursorX;
        double cursorY;
        float rawDeltaSeconds;
    }

    private static Graphics createGraphicsStub(StubGdxState state) {
        var monitor = new Graphics.Monitor(0, 0, "Wayland-Test") {};
        return (Graphics) Proxy.newProxyInstance(
                MorgrulConquestDesktopUiTest.class.getClassLoader(),
                new Class<?>[] {Graphics.class},
                (_, method, _) -> switch (method.getName()) {
                    case "getWidth" -> 1280;
                    case "getHeight" -> 800;
                    case "getBackBufferWidth" -> 1280;
                    case "getBackBufferHeight" -> 800;
                    case "getRawDeltaTime", "getDeltaTime" -> state.rawDeltaSeconds;
                    case "getMonitors" -> new Graphics.Monitor[] {monitor};
                    case "getDisplayMode" -> new Graphics.DisplayMode(1920, 1080, 60, 32) {};
                    default -> defaultPrimitiveValue(method.getReturnType());
                });
    }

    private static Input createInputStub(StubGdxState state) {
        return (Input) Proxy.newProxyInstance(
                MorgrulConquestDesktopUiTest.class.getClassLoader(),
                new Class<?>[] {Input.class},
                (_, method, _) -> switch (method.getName()) {
                    case "getX" -> (int) Math.round(state.cursorX);
                    case "getY" -> (int) Math.round(state.cursorY);
                    case "isButtonPressed", "isKeyPressed", "isKeyJustPressed" -> false;
                    default -> defaultPrimitiveValue(method.getReturnType());
                });
    }

    private static Application createAppStub() {
        return (Application) Proxy.newProxyInstance(
                MorgrulConquestDesktopUiTest.class.getClassLoader(),
                new Class<?>[] {Application.class},
                (_, method, _) -> defaultPrimitiveValue(method.getReturnType()));
    }

    private static Object defaultPrimitiveValue(Class<?> returnType) {
        if (!returnType.isPrimitive() || returnType == void.class) {
            return null;
        }
        if (returnType == boolean.class) {
            return false;
        }
        if (returnType == int.class) {
            return 0;
        }
        if (returnType == long.class) {
            return 0L;
        }
        if (returnType == float.class) {
            return 0.0f;
        }
        if (returnType == double.class) {
            return 0.0d;
        }
        if (returnType == byte.class) {
            return (byte) 0;
        }
        if (returnType == short.class) {
            return (short) 0;
        }
        if (returnType == char.class) {
            return '\0';
        }
        return null;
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
