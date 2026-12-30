package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.badlogic.gdx.audio.AudioDevice;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.model.BattleSide;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.HeroId;
import org.openreunion.model.StaffRole;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.persistence.SettledInteraction;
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
import org.openreunion.session.projection.GroundCombatView.GroundCombatResultView;
import org.openreunion.session.projection.GroundCombatView.GroundUnitView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundAssignmentView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SpaceCombatView.SpaceCombatResultView;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.testing.bundled.BundledCampaignFixtures;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

/**
 * Tier 1 desktop UI verification for Ground Forces Deployment ({@code Descriptor 19}), Ground Battle ({@code Descriptor
 * 32}), tactical portrait animations without gameplay RNG coupling, deterministic battle parity, Ground Battle End
 * Summary ({@code Descriptor 30}) with Victory {@code GRVICT.PIC} vs animated Defeat
 * {@code GRLOST.PIC}/{@code GRANIM.PIC}, and Defeat Ending ({@code Descriptor 35}) across Floppy and Official English
 * CD.
 */
class GroundDefenceDesktopUiTest {
    private static final long LOAD_SEED = 6_309L;

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "Ground Assignment renders GRBEOSZT/GRICON with frozen clock, maps interactive adjust/add/remove clicks, and keeps CANCEL ATTACK [42] offensive-only across Floppy and CD")
    void groundAssignmentToolbarInteractiveSlotsAndCancelGuardAcrossEditions(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = desktopPrefs(mediaDir);
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = createGroundDefenceSession(catalogue, prefs, storage, 1_201L);
        var app = newEntryApp(session, prefs, prefStore);
        try {
            enterCommandRoom(app, session);
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            IndexedCanvas canvas = app.presenter().canvas();

            // 1. Defensive Ground Assignment -> CANCEL ATTACK [42] suppressed, frozen clock, GRBEOSZT/GRICON rendered.
            armHomeDefenceSave(session, storage, catalogue, 45, 1, 0);
            advanceToHomeAttackGroundAssignment(session);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);
            assertThat(DesktopInputRouter.isClockLiveScreen(session.projection(), app.uiState()))
                    .isFalse();
            ToolbarSlots defToolbar =
                    DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState());
            assertThat(defToolbar.contains(ToolbarCommand.OK_ATTACK)).isTrue();
            assertThat(defToolbar.contains(ToolbarCommand.CANCEL_ATTACK)).isFalse();
            assertThat(dispatchRaw(session, new GameCommand.CancelGroundAttack())
                            .status())
                    .isEqualTo(CommandStatus.REJECTED);

            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            IndexedPicture grbeoszt = app.mediaRoles().readIndexedPicture(admitted, CombatPictureAsset.GRBEOSZT);
            IndexedPicture gricon = app.mediaRoles().readIndexedPicture(admitted, CombatPictureAsset.GRICON);
            assertPictureRegionMatches(canvas, grbeoszt, 0, 121, 50, 28, 0, 170, 0x40);
            assertPictureRegionMatches(canvas, gricon, 0, 0, 16, 16, 10, 56, 0x40);

            // Click slot 2 right-adjust (-1 -> pool +1), then toolbar ADD_TROOPER -> adds slot 3, then left-click slot
            // 3 remove.
            PendingGroundAssignmentView beforeClicks =
                    active(session).economy().groundCombat().pendingAssignment();
            assertThat(beforeClicks.attackerSlots()).hasSize(2);
            int slot2Initial = beforeClicks.attackerSlots().get(1).count();
            int col1X = 77;
            rightClickScene(app, col1X + 60, 62);
            PendingGroundAssignmentView afterDec =
                    active(session).economy().groundCombat().pendingAssignment();
            assertThat(afterDec.attackerSlots().get(1).count()).isEqualTo(slot2Initial - 1);
            assertThat(afterDec.attackerPool().getFirst()).isEqualTo(1);

            app.audioController().clearSfxHistoryForTesting();
            clickToolbarCommand(app, ToolbarCommand.ADD_TROOPER);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("unitadd");
            assertThat(active(session)
                            .economy()
                            .groundCombat()
                            .pendingAssignment()
                            .attackerSlots())
                    .hasSize(3);

            clickScene(app, (2 * 77) + 18, 62);
            assertThat(active(session)
                            .economy()
                            .groundCombat()
                            .pendingAssignment()
                            .attackerSlots())
                    .hasSize(2);
            dispatch(session, new GameCommand.StartGroundBattle());
            if (active(session).economy().groundCombat().pendingEncounter().paused()) {
                dispatch(session, new GameCommand.ToggleGroundCombatPause(false));
            }
            for (int i = 0; i < 2_500 && session.projection().activeScreen() == NavigationScreen.GROUND_COMBAT; i++) {
                app.stepAnimationFrameForTesting();
            }
            GroundCombatResultView defWin =
                    active(session).economy().groundCombat().result();
            assertThat(defWin.playerWon()).isTrue();
            dispatch(session, new GameCommand.EndGroundBattle(defWin.battleId(), defWin.resultId()));

            // 2. Offensive Ground Assignment -> CMD_CANCEL_ATTACK [42] visible and returns cleanly with "cancel" SFX.
            armPhoenixOffensiveAssaultSave(session, storage, catalogue, 10, 0);
            enterOffensiveGroundAssignment(session);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);
            ToolbarSlots offToolbar =
                    DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState());
            assertThat(offToolbar.contains(ToolbarCommand.CANCEL_ATTACK)).isTrue();

            app.uiState().survey().setStarMapSelectedFleetIdx(1);
            app.audioController().clearSfxHistoryForTesting();
            clickToolbarCommand(app, ToolbarCommand.CANCEL_ATTACK);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("cancel");
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
            assertThat(app.uiState().survey().starMapSystemId()).isEqualTo("phoenix");
            assertThat(app.uiState().survey().starMapZoomedBodyId()).isEqualTo("phoenix.p5");
            assertThat(app.uiState().survey().starMapSelectedFleetIdx()).isZero();
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "Ground Combat renders GRWAR/GRF and GRANIM1..14 portrait with zero RNG coupling, dispatches Move/Attack/Retreat, and matches headless outcome parity on Floppy and CD")
    void groundCombatPortraitZeroRngOrdersAndDeterministicParityAcrossEditions(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = desktopPrefs(mediaDir);

        // 1. Reference headless run captures deterministic ground battle result.
        var refPrefStore = PreferencesPersistence.forFile(tempDir.resolve("ref-config/preferences.json"));
        refPrefStore.save(prefs);
        var refStorage = new FileSaveStorage(tempDir.resolve("ref-saves"));
        PlaySession refSession = createGroundDefenceSession(catalogue, prefs, refStorage, 1_202L);
        enterCommandRoomDirect(refSession);
        armHomeDefenceSave(refSession, refStorage, catalogue, 45, 10, 0);
        advanceToHomeAttackGroundAssignment(refSession);
        dispatch(refSession, new GameCommand.StartGroundBattle());
        if (active(refSession).economy().groundCombat().pendingEncounter().paused()) {
            dispatch(refSession, new GameCommand.ToggleGroundCombatPause(false));
        }
        for (int i = 0; i < 2_500 && refSession.projection().activeScreen() == NavigationScreen.GROUND_COMBAT; i++) {
            dispatch(refSession, new GameCommand.StepGroundCombat(1));
        }
        assertThat(refSession.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_COMBAT_RESULT);
        GroundCombatResultView refResult =
                active(refSession).economy().groundCombat().result();

        // 2. Desktop DesktopApplication run on identical seed and initial save.
        var uiPrefStore = PreferencesPersistence.forFile(tempDir.resolve("ui-config/preferences.json"));
        uiPrefStore.save(prefs);
        var uiStorage = new FileSaveStorage(tempDir.resolve("ui-saves"));
        PlaySession uiSession = createGroundDefenceSession(catalogue, prefs, uiStorage, 1_202L);
        var app = newEntryApp(uiSession, prefs, uiPrefStore);
        try {
            enterCommandRoom(app, uiSession);
            armHomeDefenceSave(uiSession, uiStorage, catalogue, 45, 10, 0);
            advanceToHomeAttackGroundAssignment(uiSession);
            app.audioController().clearSfxHistoryForTesting();
            clickToolbarCommand(app, ToolbarCommand.OK_ATTACK);
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_COMBAT);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("attack");
            assertThat(DesktopInputRouter.isClockLiveScreen(uiSession.projection(), app.uiState()))
                    .isFalse();

            // Pause ground combat so we can step portrait frames and test UI unit selection/move/attack without
            // advancing ticks.
            if (!active(uiSession).economy().groundCombat().pendingEncounter().paused()) {
                dispatch(uiSession, new GameCommand.ToggleGroundCombatPause(true));
            }
            app.renderCpuFrameForTesting();
            AdmittedMediaSet admitted = uiSession.admittedMediaSet().orElseThrow();
            IndexedCanvas canvas = app.presenter().canvas();
            IndexedPicture grwar = app.mediaRoles().readIndexedPicture(admitted, CombatPictureAsset.GRWAR);
            assertPictureRegionMatches(canvas, grwar, 0, 132, 64, 34, 0, 132, 0x40);
            assertThat(app.uiState().groundCombatPortrait().currentClipId()).isBetween(1, 14);

            // Step animation while paused: portrait frame advances and draws inside (3, 52, 58, 79) with ZERO gameplay
            // RNG draws!
            long drawsBeforePortrait =
                    uiSession.campaignDiagnostics().orElseThrow().gameplayDraws();
            byte[] portraitBefore = snapshotRegion(canvas, 3, 52, 58, 79);
            int frameBefore = app.uiState().groundCombatPortrait().currentFrameIndex();
            boolean frameAdvanced = false;
            for (int t = 0; t < 20; t++) {
                app.stepAnimationFrameForTesting();
                if (app.uiState().groundCombatPortrait().currentFrameIndex() != frameBefore) {
                    frameAdvanced = true;
                    break;
                }
            }
            assertThat(frameAdvanced).isTrue();
            app.renderCpuFrameForTesting();
            assertThat(uiSession.campaignDiagnostics().orElseThrow().gameplayDraws())
                    .isEqualTo(drawsBeforePortrait);
            assertThat(snapshotRegion(canvas, 3, 52, 58, 79)).isNotEqualTo(portraitBefore);

            // Unpause and step cleanly through to GROUND_COMBAT_RESULT matching headless parity!
            dispatch(uiSession, new GameCommand.ToggleGroundCombatPause(false));
            for (int i = 0; i < 2_500 && uiSession.projection().activeScreen() == NavigationScreen.GROUND_COMBAT; i++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_COMBAT_RESULT);
            GroundCombatResultView uiResult =
                    active(uiSession).economy().groundCombat().result();
            assertThat(uiResult).isEqualTo(refResult);
            clickToolbarCommand(app, ToolbarCommand.END_BATTLE);
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);

            // 3. Reload into second battle to verify click Move / Attack / GROUND_RETREAT UI bindings.
            armHomeDefenceSave(uiSession, uiStorage, catalogue, 45, 10, 0);
            advanceToHomeAttackGroundAssignment(uiSession);
            clickToolbarCommand(app, ToolbarCommand.OK_ATTACK);
            if (!active(uiSession).economy().groundCombat().pendingEncounter().paused()) {
                dispatch(uiSession, new GameCommand.ToggleGroundCombatPause(true));
            }
            GroundUnitView ownSlot1 = active(uiSession).economy().groundCombat().pendingEncounter().units().stream()
                    .filter(u -> u.side() == BattleSide.ATTACKER && u.slotIndex() == 1)
                    .findFirst()
                    .orElseThrow();
            clickScene(app, 64 + (ownSlot1.x() * 16) + 8, 52 + (ownSlot1.y() * 16) + 8);
            assertThat(active(uiSession)
                            .economy()
                            .groundCombat()
                            .pendingEncounter()
                            .selectedSlot())
                    .isEqualTo(1);
            assertThat(active(uiSession)
                            .economy()
                            .groundCombat()
                            .pendingEncounter()
                            .selectedOwnSide())
                    .isTrue();

            clickScene(app, 20, 176); // MOVE button hotspot 2
            assertThat(app.uiState().groundOrderMode()).isEqualTo(GroundOrderMode.MOVE);
            clickScene(app, 64 + (4 * 16) + 8, 52 + (4 * 16) + 8);
            assertThat(app.uiState().groundOrderMode()).isEqualTo(GroundOrderMode.NONE);

            GroundUnitView enemySlot1 = active(uiSession).economy().groundCombat().pendingEncounter().units().stream()
                    .filter(u -> u.side() == BattleSide.DEFENDER && u.slotIndex() == 1)
                    .findFirst()
                    .orElseThrow();
            clickScene(app, 20, 192); // ATTACK button hotspot 3
            assertThat(app.uiState().groundOrderMode()).isEqualTo(GroundOrderMode.ATTACK);
            clickScene(app, 64 + (enemySlot1.x() * 16) + 8, 52 + (enemySlot1.y() * 16) + 8);
            assertThat(app.uiState().groundOrderMode()).isEqualTo(GroundOrderMode.NONE);

            app.audioController().clearSfxHistoryForTesting();
            clickToolbarCommand(app, ToolbarCommand.GROUND_RETREAT);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("retreat");
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_COMBAT_RESULT);
            assertThat(active(uiSession).economy().groundCombat().result().retreated())
                    .isTrue();
            assertThat(app.uiState().groundCombatPortrait().isActiveForBattle(uiResult.battleId()))
                    .isFalse();
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "Descriptor 30 Victory omits GRANIM and plays endbattl, while Defeat renders GRLOST with animated GRANIM inset before Descriptor 35 defeat ending on Floppy and CD")
    void groundResultVictoryOmitsGranimAndDefeatAnimatesGranimBeforeDefeatEndingAcrossEditions(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = desktopPrefs(mediaDir);
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = createGroundDefenceSession(catalogue, prefs, storage, 1_203L);
        var app = newEntryApp(session, prefs, prefStore);
        try {
            enterCommandRoom(app, session);
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            IndexedCanvas canvas = app.presenter().canvas();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);

            // 1. Victory result -> WAR/GRVICT.PIC WITHOUT GRANIM.PIC, 4x2 casualty counts, END BATTLE [65] plays
            // endbattl.
            armHomeDefenceSave(session, storage, catalogue, 45, 8, 0);
            advanceToHomeAttackGroundAssignment(session);
            dispatch(session, new GameCommand.StartGroundBattle());
            if (active(session).economy().groundCombat().pendingEncounter().paused()) {
                dispatch(session, new GameCommand.ToggleGroundCombatPause(false));
            }
            for (int i = 0; i < 2_500 && session.projection().activeScreen() == NavigationScreen.GROUND_COMBAT; i++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_COMBAT_RESULT);
            GroundCombatResultView win =
                    active(session).economy().groundCombat().result();
            assertThat(win.playerWon()).isTrue();
            assertThat(DesktopInputRouter.isClockLiveScreen(session.projection(), app.uiState()))
                    .isFalse();

            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            IndexedPicture grvict = app.mediaRoles().readIndexedPicture(admitted, CombatPictureAsset.GRVICT);
            assertPictureRegionMatches(canvas, grvict, 235, 1, 50, 61, 235, 50, 0x40);
            for (int c = 1; c <= 4; c++) {
                String pText =
                        String.format(Locale.ROOT, "%4d", win.playerLosses().get(c - 1));
                String hText =
                        String.format(Locale.ROOT, "%4d", win.hostileLosses().get(c - 1));
                assertTextDrawn(canvas, charset, 0x57, (c * 9) + 0x4F, 4, pText, 0xF9);
                assertTextDrawn(canvas, charset, 0x57, (c * 9) + 0x86, 4, hText, 0xF9);
            }
            app.audioController().clearSfxHistoryForTesting();
            clickToolbarCommand(app, ToolbarCommand.END_BATTLE);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("endbattl");
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);

            // 2. Defeat result -> WAR/GRLOST.PIC WITH GRANIM.PIC inset at (235, 50) animating every 13 ticks ->
            // DEFEAT_ENDING!
            armHomeDefenceSave(session, storage, catalogue, 2, 120, 30);
            advanceToHomeAttackGroundAssignment(session);
            dispatch(session, new GameCommand.StartGroundBattle());
            if (active(session).economy().groundCombat().pendingEncounter().paused()) {
                dispatch(session, new GameCommand.ToggleGroundCombatPause(false));
            }
            for (int i = 0; i < 2_500 && session.projection().activeScreen() == NavigationScreen.GROUND_COMBAT; i++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_COMBAT_RESULT);
            GroundCombatResultView loss =
                    active(session).economy().groundCombat().result();
            assertThat(loss.playerWon()).isFalse();
            assertThat(DesktopInputRouter.isClockLiveScreen(session.projection(), app.uiState()))
                    .isFalse();

            IndexedPicture grlost = app.mediaRoles().readIndexedPicture(admitted, CombatPictureAsset.GRLOST);
            IndexedPicture granim = app.mediaRoles().readIndexedPicture(admitted, CombatPictureAsset.GRANIM);
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            int f0 = Math.clamp(app.uiState().groundLossAnimFrame(), 0, 2);
            assertPictureRegionMatches(canvas, grlost, 0, 0, 70, 50, 0, 49, 0x40);
            assertPictureRegionMatches(canvas, granim, f0 * 0x33, 0, 0x32, 0x3D, 235, 50, 0x40);

            for (int t = 0; t < 13; t++) {
                app.stepAnimationFrameForTesting();
            }
            int f1 = Math.clamp(app.uiState().groundLossAnimFrame(), 0, 2);
            assertThat(f1).isNotEqualTo(f0);
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            assertPictureRegionMatches(canvas, granim, f1 * 0x33, 0, 0x32, 0x3D, 235, 50, 0x40);

            // END BATTLE [65] after home defeat enters Descriptor 35 DEFEAT_ENDING (DEATHSZ1.PIC).
            clickToolbarCommand(app, ToolbarCommand.END_BATTLE);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.DEFEAT_ENDING);
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            IndexedPicture deathsz1 = app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.DEATHSZ1);
            assertPictureRegionMatches(canvas, deathsz1, 0, 0, 80, 60, 0, 0, 0);
        } finally {
            app.dispose();
        }
    }

    private static void armHomeDefenceSave(
            PlaySession session,
            SaveStorage storage,
            DefinitionCatalogue catalogue,
            int homeTroopers,
            int attackerTroopers,
            int attackerTanks) {
        BundledCampaignFixtures.mutateAndReloadSlot1(
                session,
                storage,
                catalogue,
                "ui-home-ground-def",
                fx -> fx.credits(300_000L)
                        .storyGrade(3)
                        .editStoryClocks(sc -> sc.toBuilder()
                                .jaanosianSosDone(true)
                                .jaanosianFallDone(true)
                                .morgrulAttack3Won(true)
                                .build())
                        .setFactionRelation("morgrul", "amnesty.p7", true, FactionRelation.HOSTILE)
                        .setLocalForceUnit("amnesty.p5", UnitClass.TROOPER, homeTroopers, 10)
                        .clearPlayerFleets()
                        .upsertForeignForce(
                                "1",
                                "morgrul",
                                "amnesty.p5",
                                ForeignForceMission.STATIONED,
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                1,
                                1,
                                Map.of(UnitClass.TROOPER, attackerTroopers, UnitClass.BATTLE_TANK, attackerTanks))
                        .interaction(new SettledInteraction.None())
                        .activeScreenRunning("COMMAND_ROOM"));
    }

    private static void armPhoenixOffensiveAssaultSave(
            PlaySession session,
            SaveStorage storage,
            DefinitionCatalogue catalogue,
            int attackers,
            int defenderTroopers) {
        BundledCampaignFixtures.mutateAndReloadSlot1(
                session,
                storage,
                catalogue,
                "ui-off-ground",
                fx -> fx.credits(300_000L)
                        .storyGrade(4)
                        .editStoryClocks(
                                sc -> sc.toBuilder().morgrulAttack3Won(true).build())
                        .markInventionsDone(List.of("hyperspace-drive"))
                        .markBodyKnown("phoenix.p5", 45)
                        .setFactionRelation("phelonian", "phoenix.p5", true, FactionRelation.HOSTILE)
                        .appointRole(StaffRole.FIGHTER, "kyle-douglas", 20)
                        .clearPlayerFleets()
                        .upsertArmyFleet(
                                "1",
                                "Assault 1",
                                FleetStatus.ORBITING,
                                "phoenix.p5",
                                0,
                                Map.of(UnitClass.HUNTER, 5, UnitClass.TROOPER, attackers))
                        .upsertGarrison("phoenix.p5", Map.of(UnitClass.TROOPER, defenderTroopers))
                        .setForeignForcesActivityAt("phoenix.p5", ForeignForceActivity.DORMANT)
                        .unlockAllFleetAccess(1L, "1"));
    }

    private static void advanceToHomeAttackGroundAssignment(PlaySession session) {
        int startHr = active(session).elapsedHours();
        dispatch(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        for (int i = 0; i < 240 && session.projection().activeScreen() != NavigationScreen.GROUND_ASSIGNMENT; i++) {
            PendingNoticeView notice = active(session).pendingNotice();
            if (!(notice instanceof PendingNoticeView.None)) {
                dispatch(session, new GameCommand.AcknowledgeNotice(noticeIdOf(notice)));
            } else if (session.projection().activeScreen() == NavigationScreen.SPACE_COMBAT) {
                dispatch(session, new GameCommand.RetreatFromSpaceCombat());
            } else if (session.projection().activeScreen() == NavigationScreen.SPACE_COMBAT_RESULT) {
                SpaceCombatResultView sp =
                        active(session).economy().spaceCombat().result();
                dispatch(session, new GameCommand.EndSpaceBattle(sp.battleId(), sp.resultId()));
            } else {
                dispatch(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
                if (active(session).elapsedHours() > startHr + 2) {
                    break;
                }
            }
        }
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);
    }

    private static void enterOffensiveGroundAssignment(PlaySession session) {
        dispatch(session, new GameCommand.OpenStarMap());
        dispatch(session, new GameCommand.SwitchStarMapSystem("phoenix"));
        dispatch(session, new GameCommand.SelectBody("phoenix.p5"));
        dispatch(session, new GameCommand.InitiateGroundAssault("1", "phoenix.p5"));
        for (int i = 0; i < 400 && session.projection().activeScreen() == NavigationScreen.SPACE_COMBAT; i++) {
            dispatch(session, new GameCommand.StepSpaceCombat(40));
        }
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
        SpaceCombatResultView sp = active(session).economy().spaceCombat().result();
        dispatch(session, new GameCommand.EndSpaceBattle(sp.battleId(), sp.resultId()));
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);
    }

    private static boolean toolbarContains(int[] toolbar, int cmdId) {
        for (int cmd : toolbar) {
            if (cmd == cmdId) {
                return true;
            }
        }
        return false;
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

    private static byte[] snapshotRegion(IndexedCanvas canvas, int x, int y, int w, int h) {
        byte[] out = new byte[w * h];
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                out[(dy * w) + dx] = (byte) canvas.pixelAt(x + dx, y + dy);
            }
        }
        return out;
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
        enterCommandRoomDirect(session);
        clickScene(app, 160, 100);
    }

    private static void enterCommandRoomDirect(PlaySession session) {
        dispatch(session, new GameCommand.OpenNewGameSetup());
        dispatch(session, new GameCommand.AdvanceFromNewGameSetup());
        dispatch(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
    }

    private static String noticeIdOf(PendingNoticeView notice) {
        return switch (notice) {
            case PendingNoticeView.CampaignAlert n -> n.noticeId();
            case PendingNoticeView.StoryMessageLine n -> n.noticeId();
            case PendingNoticeView.IdeaReady n -> n.noticeId();
            case PendingNoticeView.LocalJobReturned n -> n.noticeId();
            case PendingNoticeView.FirstContact n -> n.noticeId();
            case PendingNoticeView.DiscoveryPrompt n -> n.noticeId();
            case PendingNoticeView.ResearchCompleted n -> n.noticeId();
            case PendingNoticeView.ResearchAdvisory n -> n.noticeId();
            case PendingNoticeView.MoonExploration n -> n.noticeId();
            case PendingNoticeView.ReconNotice n -> n.noticeId();
            case PendingNoticeView.SatelliteTheft n -> n.noticeId();
            case PendingNoticeView.CourseCompleted n -> n.noticeId();
            case PendingNoticeView.CivilNotice n -> n.noticeId();
            case PendingNoticeView.ColonyFounded n -> n.noticeId();
            case PendingNoticeView.None _ -> "";
        };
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

    private static void rightClickScene(DesktopApplication app, int sx, int sy) {
        var vp = new SceneViewport(320, 200, 1280, 800).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1280, 800);
        app.processPointerObservation(PointerButtons.RIGHT_BUTTON_BIT, vp.x(), vp.y(), 1280, 800);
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
