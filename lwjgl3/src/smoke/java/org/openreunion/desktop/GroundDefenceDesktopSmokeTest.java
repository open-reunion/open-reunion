package org.openreunion.desktop;

import com.badlogic.gdx.Input;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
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
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.persistence.SettledInteraction;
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
import org.openreunion.session.projection.GroundCombatView.GroundCombatResultView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundAssignmentView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SpaceCombatView.SpaceCombatResultView;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.testing.bundled.BundledCampaignFixtures;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.screen.colony.ColonyScreenHotspots;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

/**
 * End-to-end Wayland desktop smoke exercising Home ground defence handoff onto Ground Assignment ({@code GRBEOSZT.PIC}
 * interactive slot adjust/add/remove with defensive {@code CANCEL ATTACK} suppression), live tactical Ground Combat
 * ({@code GRWAR.PIC}, {@code GRANIM1..14.ANI} portrait cadence, {@code ANIM/EARTH.SPD}), Victory Result
 * ({@code GRVICT.PIC}, {@code CMD_END_BATTLE} {@code endbattl} SFX), Defeat Result ({@code GRLOST.PIC}, animated
 * {@code GRANIM.PIC}), and {@code DEFEAT_ENDING} ({@code DEATHSZ1.PIC}, {@code ANIM/FAILURE.SPD}).
 */
class GroundDefenceDesktopSmokeTest {
    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Ground defence assignment, combat resolution, and defeat audio transitions pass")
    void runSmoke() throws IOException {
        Path mediaDir = OriginalMediaAssumptions.assumeFloppyDir();
        Path logsDir = tempDir.resolve("logs");
        SmokeTestHarness.withIsolatedLogs(logsDir, () -> runScenario(mediaDir, tempDir));
        SmokeTestHarness.verifyCleanLog(logsDir, "GroundDefence");
    }

    private static void runScenario(Path media, Path scratch) throws IOException {
        Path captureDir = SmokeTestHarness.captureSubdir("ground-defence");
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

        // 1. Entry Menu -> New Game Setup -> Hero 1 -> Command Room -> dismiss hero splash.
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

        // 2. Arm Home Ground Defence win save (45 Home Troopers vs 8 Morgrul Troopers) -> advance to GROUND_ASSIGNMENT.
        runner.addPreAndRender(
                "enter-home-ground-assignment",
                (a, _, _) -> {
                    armHomeDefenceSave(a.session(), storage, catalogue, 45, 8, 0);
                    advanceToHomeAttackGroundAssignment(a.session());
                },
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.GROUND_ASSIGNMENT,
                            "Expected GROUND_ASSIGNMENT");
                    ToolbarSlots tb = DesktopToolbarResolver.activeToolbar(
                            a.session().catalogue(), a.session().projection(), a.uiState());
                    SmokeStepRunner.require(
                            tb.contains(ToolbarCommand.OK_ATTACK), "Expected OK_ATTACK on GROUND_ASSIGNMENT");
                    SmokeStepRunner.require(
                            !tb.contains(ToolbarCommand.CANCEL_ATTACK), "Expected defensive CANCEL ATTACK suppressed");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "01-ground-assignment");
                });
        runner.addClick(
                "ground-assignment-adjust-minus",
                SmokeStepRunner.scenePoint(77 + 60, 62),
                Input.Buttons.RIGHT,
                false,
                (a, _, _, _, _) -> {
                    PendingGroundAssignmentView assign =
                            active(a).economy().groundCombat().pendingAssignment();
                    SmokeStepRunner.require(
                            !assign.attackerPool().isEmpty()
                                    && assign.attackerPool().getFirst() == 1,
                            "Expected 1 Trooper returned to pool");
                });
        addCachedClick(
                runner,
                "ground-assignment-add-trooper",
                locateToolbarCommand(ToolbarCommand.ADD_TROOPER),
                Input.Buttons.LEFT,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("unitadd"), "Expected unitadd SFX");
                    SmokeStepRunner.require(
                            active(a)
                                            .economy()
                                            .groundCombat()
                                            .pendingAssignment()
                                            .attackerSlots()
                                            .size()
                                    == 3,
                            "Expected 3rd Trooper slot added");
                });
        runner.addClick(
                "ground-assignment-remove-slot3",
                SmokeStepRunner.scenePoint((2 * 77) + 18, 62),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a)
                                        .economy()
                                        .groundCombat()
                                        .pendingAssignment()
                                        .attackerSlots()
                                        .size()
                                == 2,
                        "Expected slot 3 removed cleanly"));

        // 3. Click OK, ATTACK [11] -> GROUND_COMBAT (live GRWAR + GRANIM1..14 portrait animation + ANIM/EARTH.SPD).
        int[] initialPortraitFrame = {-1};
        addCachedClick(
                runner,
                "start-ground-combat",
                locateToolbarCommand(ToolbarCommand.OK_ATTACK),
                Input.Buttons.LEFT,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.GROUND_COMBAT,
                            "Expected GROUND_COMBAT");
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("attack"), "Expected attack SFX");
                    SmokeStepRunner.require(
                            a.audioController().activeMusicPath().contains("ANIM/EARTH.SPD"),
                            "Expected ANIM/EARTH.SPD on GROUND_COMBAT");
                    initialPortraitFrame[0] = a.uiState().groundCombatPortrait().currentFrameIndex();
                });
        runner.addWaitUntil(
                "wait-ground-portrait-advance",
                60,
                a -> a.session().projection().activeScreen() != NavigationScreen.GROUND_COMBAT
                        || a.uiState().groundCombatPortrait().currentFrameIndex() != initialPortraitFrame[0],
                (a, _, _, fbw, fbh) -> {
                    if (a.session().projection().activeScreen() == NavigationScreen.GROUND_COMBAT) {
                        runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "02-ground-combat-live");
                    }
                });
        runner.addWaitForGroundCombatResult("wait-ground-victory", 2_500, (a, _, _, fbw, fbh) -> {
            GroundCombatResultView win = active(a).economy().groundCombat().result();
            SmokeStepRunner.require(
                    a.session().projection().activeScreen() == NavigationScreen.GROUND_COMBAT_RESULT
                            && win.active()
                            && win.playerWon(),
                    "Expected victorious GROUND_COMBAT_RESULT");
            SmokeStepRunner.require(
                    DesktopToolbarResolver.activeToolbar(
                                    a.session().catalogue(), a.session().projection(), a.uiState())
                            .equals(ColonyScreenHotspots.groundCombatResultToolbar()),
                    "Expected END BATTLE toolbar on GROUND_COMBAT_RESULT");
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "03-ground-combat-victory");
        });
        addCachedClick(
                runner,
                "end-ground-victory-battle",
                locateToolbarCommand(ToolbarCommand.END_BATTLE),
                Input.Buttons.LEFT,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("endbattl"),
                            "Expected endbattl SFX on END BATTLE [65]");
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.STAR_MAP,
                            "Expected STAR_MAP after winning END BATTLE [65]");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "04-ground-victory-settled");
                });

        // 4. Arm lethal Home defeat (2 Troopers vs 120 Troopers + 30 Tanks) -> GRLOST + animated GRANIM.PIC ->
        // DEFEAT_ENDING.
        int[] defeatPortraitFrame = {-1};
        runner.addPreAndRender(
                "enter-home-defeat-combat",
                (a, _, _) -> {
                    armHomeDefenceSave(a.session(), storage, catalogue, 2, 120, 30);
                    advanceToHomeAttackGroundAssignment(a.session());
                    assertApplied(a.session(), new GameCommand.StartGroundBattle());
                    if (active(a).economy().groundCombat().pendingEncounter().paused()) {
                        assertApplied(a.session(), new GameCommand.ToggleGroundCombatPause(false));
                    }
                },
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.GROUND_COMBAT,
                            "Expected GROUND_COMBAT for defeat battle");
                    defeatPortraitFrame[0] = a.uiState().groundCombatPortrait().currentFrameIndex();
                });
        runner.addWaitUntil(
                "wait-ground-defeat-portrait-advance",
                60,
                a -> a.session().projection().activeScreen() != NavigationScreen.GROUND_COMBAT
                        || a.uiState().groundCombatPortrait().currentFrameIndex() != defeatPortraitFrame[0],
                null);
        runner.addWaitForGroundCombatResult("wait-ground-defeat", 2_500, (a, _, _, _, _) -> {
            GroundCombatResultView loss = active(a).economy().groundCombat().result();
            SmokeStepRunner.require(
                    a.session().projection().activeScreen() == NavigationScreen.GROUND_COMBAT_RESULT
                            && loss.active()
                            && !loss.playerWon(),
                    "Expected defeat GROUND_COMBAT_RESULT");
        });
        int[] initialGranimFrame = {0};
        runner.addIdleFrame(
                "capture-grlost-frame0",
                (a, _, _, _, _) -> initialGranimFrame[0] = a.uiState().groundLossAnimFrame());
        runner.addWaitUntil(
                "wait-granim-advance",
                30,
                a -> a.uiState().groundLossAnimFrame() != initialGranimFrame[0],
                (a, _, _, fbw, fbh) ->
                        runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "05-ground-defeat-granim"));
        addCachedClick(
                runner,
                "end-ground-defeat-battle",
                locateToolbarCommand(ToolbarCommand.END_BATTLE),
                Input.Buttons.LEFT,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.DEFEAT_ENDING,
                            "Expected DEFEAT_ENDING after terminal Home loss END BATTLE [65]");
                    SmokeStepRunner.require(
                            a.audioController().activeMusicPath().contains("ANIM/FAILURE.SPD"),
                            "Expected ANIM/FAILURE.SPD on DEFEAT_ENDING");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, false, "06-defeat-ending");
                });
        runner.addPreAndRender(
                "request-clean-exit-from-defeat",
                (a, _, _) -> {
                    var out = a.session()
                            .gateway()
                            .submit(CommandEnvelope.of(
                                    a.session().sessionId(), CommandSource.HEADLESS, new GameCommand.RequestExit()));
                    SmokeStepRunner.require(
                            out.status() == CommandStatus.TERMINAL,
                            "Expected TERMINAL for RequestExit, got " + out.status() + ": " + out.detail());
                },
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.EXITED,
                        "Expected EXITED on clean exit request"));

        runner.run(app, () -> WindowPreferences.DEFAULTS);
        SmokeTestHarness.verifyPresenterClosed(app, "GroundDefence");
        SmokeStepRunner.require(
                app.session().projection().activeScreen() == NavigationScreen.EXITED,
                "GroundDefenceDesktopSmokeTest expected EXITED");
        System.out.println("GROUND_DEFENCE_DESKTOP_FRAMES " + runner.summarySuffix());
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

    private static SmokeStepRunner.CursorLocator locateToolbarCommand(ToolbarCommand command) {
        return (app, lw, lh) -> {
            ToolbarSlots tb = DesktopToolbarResolver.activeToolbar(
                    app.session().catalogue(), app.session().gateway().readProjection(), app.uiState());
            int foundSlot = -1;
            for (int i = 0; i < ToolbarSlots.SLOTS_PER_PAGE; i++) {
                if (tb.commandAt(i).filter(cmd -> cmd == command).isPresent()) {
                    foundSlot = i + 1;
                    break;
                }
            }
            SmokeStepRunner.require(foundSlot > 0, "Expected command " + command + " on page 1 toolbar");
            int sx = ((foundSlot - 1) * 48) + 20;
            var vp = OriginalCanvasPresenter.logicalViewport(lw, lh).sceneToViewport(sx + 0.5, 16.5);
            return new double[] {vp.x(), vp.y()};
        };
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
                "smoke-home-ground-def",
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

    private static void advanceToHomeAttackGroundAssignment(PlaySession session) {
        int startHr = active(session).elapsedHours();
        assertApplied(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        for (int i = 0; i < 240 && session.projection().activeScreen() != NavigationScreen.GROUND_ASSIGNMENT; i++) {
            PendingNoticeView notice = active(session).pendingNotice();
            if (!(notice instanceof PendingNoticeView.None)) {
                assertApplied(session, new GameCommand.AcknowledgeNotice(noticeId(notice)));
            } else if (session.projection().activeScreen() == NavigationScreen.SPACE_COMBAT) {
                assertApplied(session, new GameCommand.RetreatFromSpaceCombat());
            } else if (session.projection().activeScreen() == NavigationScreen.SPACE_COMBAT_RESULT) {
                SpaceCombatResultView sp =
                        active(session).economy().spaceCombat().result();
                assertApplied(session, new GameCommand.EndSpaceBattle(sp.battleId(), sp.resultId()));
            } else {
                assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
                if (active(session).elapsedHours() > startHr + 2) {
                    break;
                }
            }
        }
        SmokeStepRunner.require(
                session.projection().activeScreen() == NavigationScreen.GROUND_ASSIGNMENT,
                "Expected GROUND_ASSIGNMENT after advancing to home attack");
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
            case PendingNoticeView.None() -> "";
        };
    }
}
