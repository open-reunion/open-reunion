package org.openreunion.desktop;

import com.badlogic.gdx.Input;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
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
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.StaffRole;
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
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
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
 * End-to-end Wayland desktop smoke exercising live Descriptor 29 automatic space combat (left circular radar wedge,
 * SPFACE, right-pane SA cinema, WARSND SFX), Descriptor 30 SPVICT/END BATTLE [65], Scene 3 (PICS/PIC3.PIC and
 * ANIM/ATV2.SPD), Talk 6 Prisoner inline Scene 10 (PICS/PIC10.PIC, ANIM/MAIN13.ANI, tractor SFX), Disk return without
 * Scene 10 replay, and line 48 terminal-exit continuation.
 */
class MorgrulDefenceDesktopSmokeTest {
    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Morgrul defence space encounter, ATV2 cue, and recovery flow pass")
    void runSmoke() throws IOException {
        Path mediaDir = OriginalMediaAssumptions.assumeFloppyDir();
        Path logsDir = tempDir.resolve("logs");
        SmokeTestHarness.withIsolatedLogs(logsDir, () -> runScenario(mediaDir, tempDir));
        SmokeTestHarness.verifyCleanLog(logsDir, "MorgrulDefence");
    }

    private static void runScenario(Path media, Path scratch) throws IOException {
        Path captureDir = SmokeTestHarness.captureSubdir("morgrul-defence");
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
                storage,
                () -> 4_109L);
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

        // 2. Arm Wave 2 battle + armed Phoenix 1 arrival save -> Zoom Jade -> Click Morgrul tab -> Click [55] ATTACK.
        runner.addPreAndRender(
                "arm-defence-save",
                (a, _, _) -> {
                    armDefenceVictoryAndPrisonerSave(a.session(), storage, catalogue);
                    assertApplied(a.session(), new GameCommand.OpenStarMap());
                },
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.STAR_MAP,
                        "Expected STAR_MAP after opening starmap"));
        runner.addPreAndRender(
                "zoom-jade",
                (a, _, _) -> {
                    a.uiState().survey().setStarMapSystemId("amnesty");
                    a.uiState().survey().setStarMapZoomedBodyId("amnesty.p7");
                },
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.STAR_MAP
                                && "amnesty.p7".equals(a.uiState().survey().starMapZoomedBodyId()),
                        "Expected zoomed STAR_MAP on Jade"));
        runner.addClick(
                "select-morgrul-tab",
                SmokeStepRunner.scenePoint(273, 90),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    int expectedSlot =
                            StarMapOrbitalTabs.zoomedOrbitalTabs(a.session().catalogue(), active(a), "amnesty.p7")
                                    .stream()
                                    .filter(t -> t.foreignFleet() != null
                                            && "morgrul".equals(t.foreignFleet().factionId()))
                                    .mapToInt(StarMapOrbitalTabs.ZoomedFleetTab::slotIndex)
                                    .findFirst()
                                    .orElse(-1);
                    SmokeStepRunner.require(
                            expectedSlot > 0 && a.uiState().survey().starMapSelectedFleetIdx() == expectedSlot,
                            "Expected Morgrul force selected at slot " + expectedSlot);
                });
        addCachedClick(
                runner,
                "attack-enter-space-combat",
                locateToolbarCommand(ToolbarCommand.ATTACK),
                Input.Buttons.LEFT,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.SPACE_COMBAT,
                            "Expected SPACE_COMBAT after zoomed [55] ATTACK");
                    SmokeStepRunner.require(
                            a.audioController().activeMusicPath().contains("ANIM/SPACE.SPD"),
                            "Expected ANIM/SPACE.SPD on SPACE_COMBAT");
                });

        // 3. Step live 60 Hz cinema & tactical simulation until weapon cinema renders, then wait for victory ->
        // Descriptor
        // 30.
        runner.addWaitUntil(
                "wait-space-combat-cinema",
                120,
                a -> a.uiState().spaceCombatCinema().hasNonCurtainPixels(),
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.SPACE_COMBAT,
                            "Expected SPACE_COMBAT during live cinema frame");
                    SmokeStepRunner.require(
                            a.uiState().spaceCombatCinema().hasNonCurtainPixels(),
                            "Expected right-pane SA cinema pixels drawn");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "01-space-combat-live");
                });
        runner.addWaitForSpaceCombatResult("wait-space-combat-victory", 2_000, (a, _, _, fbw, fbh) -> {
            SpaceCombatResultView result = active(a).economy().spaceCombat().result();
            SmokeStepRunner.require(
                    a.session().projection().activeScreen() == NavigationScreen.SPACE_COMBAT_RESULT
                            && result.active()
                            && result.playerWon(),
                    "Expected victorious SPACE_COMBAT_RESULT");
            SmokeStepRunner.require(
                    DesktopToolbarResolver.activeToolbar(
                                    a.session().catalogue(), a.session().projection(), a.uiState())
                            .equals(ColonyScreenHotspots.spaceCombatResultToolbar()),
                    "Expected END BATTLE toolbar on SPACE_COMBAT_RESULT");
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "02-space-combat-victory");
        });

        // 4. Click [65] END BATTLE -> plays "endbattl" -> line 16 -> Scene 3 (PICS/PIC3.PIC & ANIM/ATV2.SPD).
        addCachedClick(
                runner,
                "end-battle-line16",
                locateToolbarCommand(ToolbarCommand.END_BATTLE),
                Input.Buttons.LEFT,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("endbattl"),
                            "Expected endbattl SFX after END BATTLE [65]");
                    SmokeStepRunner.require(
                            active(a).pendingNotice() instanceof PendingNoticeView.StoryMessageLine msg
                                    && msg.lineNumber() == 16,
                            "Expected Story Message line 16 notice after Wave 2 victory");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "03-line16-notice");
                });
        runner.addClick(
                "ack-line16-enter-scene3",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.ALIEN_SCENE
                                    && active(a).economy().diplomacy().activeAlienScene() == 3,
                            "Expected ALIEN_SCENE 3 after line 16 ACK");
                    SmokeStepRunner.require(
                            a.audioController().activeMusicPath().contains("ANIM/ATV2.SPD"),
                            "Expected ANIM/ATV2.SPD on ALIEN_SCENE 3");
                    if (a.audioController().isBackendEnabled()) {
                        SmokeStepRunner.require(
                                a.audioController().diskSyncTrackState() == 3,
                                "Expected disk sync state 3 on ALIEN_SCENE 3");
                    }
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "04-scene3");
                });
        runner.addClick(
                "dismiss-scene3-and-trigger-phoenix1",
                SmokeStepRunner.scenePoint(160, 100),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                            "Expected COMMAND_ROOM after dismissing Scene 3");
                    advanceUntilLine18(a.session());
                    SmokeStepRunner.require(
                            active(a).pendingNotice() instanceof PendingNoticeView.StoryMessageLine msg
                                    && msg.lineNumber() == 18,
                            "Expected Story Message line 18 notice on armed Phoenix 1 arrival");
                });

        // 5. ACK line 18 -> Talk 6 inline Scene 10 -> wait for frame 10 ("tractor") -> skip -> Talk 6 -> Disk
        // round-trip
        // without replay -> Q2/Q4/Q5 -> line 48 ACK -> Exit.
        runner.addClick(
                "ack-line18-enter-talk6-scene10",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.ALIEN_TALK
                                    && active(a).economy().diplomacy().interaction()
                                            instanceof ActiveInteractionView.AlienTalk talk
                                    && talk.talkId() == 6,
                            "Expected ALIEN_TALK 6 after line 18 ACK");
                    SmokeStepRunner.require(
                            a.uiState().isPrisonerIntroActive(),
                            "Expected inline Scene 10 active on first entry to Talk 6");
                });
        runner.addWaitUntil(
                "wait-scene10-tractor-sfx",
                80,
                a -> a.uiState().prisonerIntroFrame() >= 9
                        && a.audioController().sfxHistoryForTesting().contains("tractor"),
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.uiState().isPrisonerIntroActive()
                                    && a.audioController()
                                            .sfxHistoryForTesting()
                                            .contains("tractor"),
                            "Expected Scene 10 to play tractor SFX on frame 10");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "05-talk6-scene10");
                });
        runner.addClick(
                "skip-scene10-reveal-talk6",
                SmokeStepRunner.scenePoint(160, 100),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            !a.uiState().isPrisonerIntroActive()
                                    && a.session().projection().activeScreen() == NavigationScreen.ALIEN_TALK,
                            "Expected click to skip Scene 10 into Talk 6");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "06-talk6-prisoner");
                });
        addCachedClick(
                runner,
                "talk6-open-disk",
                locateToolbarCommand(ToolbarCommand.DISK_OPERATIONS),
                Input.Buttons.LEFT,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.CAMPAIGN_DISK,
                        "Expected CAMPAIGN_DISK from Talk 6"));
        addCachedClick(
                runner,
                "disk-return-to-talk6-no-replay",
                locateToolbarCommand(ToolbarCommand.BACK_TO_MAIN),
                Input.Buttons.LEFT,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.ALIEN_TALK
                                && !a.uiState().isPrisonerIntroActive(),
                        "Expected return to Talk 6 without replaying Scene 10"));

        addTalkQuestionAndReplySteps(runner, "q2", 2);
        addTalkQuestionAndReplySteps(runner, "q4", 4);
        addTalkQuestionAndReplySteps(runner, "q5", 5);

        runner.addClick(
                "ack-line48-complete",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM
                                    && active(a).pendingNotice() instanceof PendingNoticeView.None
                                    && active(a).economy().messages().stream()
                                            .anyMatch(m -> "MESSAGE_LINE".equals(m.kind()) && m.messageLine() == 48),
                            "Expected Message line 48 committed after terminal Talk 6 ACK");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "07-line48-complete");
                });
        runner.addKeyJustPressed(
                "defence-escape-exit",
                Input.Keys.ESCAPE,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.EXITED,
                        "Expected EXITED on Escape from Command Room"));

        runner.run(app, () -> WindowPreferences.DEFAULTS);
        SmokeTestHarness.verifyPresenterClosed(app, "MorgrulDefence");
        SmokeStepRunner.require(
                app.session().projection().activeScreen() == NavigationScreen.EXITED,
                "MorgrulDefenceDesktopSmokeTest expected EXITED");
        System.out.println("MORGRUL_DEFENCE_DESKTOP_FRAMES " + runner.summarySuffix());
    }

    private static void addTalkQuestionAndReplySteps(SmokeStepRunner runner, String tag, int questionLine) {
        addCachedClick(runner, "talk6-select-" + tag, locateTalkQuestionRow(questionLine), Input.Buttons.LEFT, null);
        runner.addWaitUntil(
                "talk6-typing-" + tag,
                20,
                a -> a.uiState().isTypewriterTyping(),
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).economy().diplomacy().interaction() instanceof ActiveInteractionView.AlienTalk talk
                                && talk.locked(),
                        "Expected locked Talk 6 reply after " + tag));
        runner.addClick("talk6-reveal-" + tag, SmokeStepRunner.scenePoint(80, 160), Input.Buttons.LEFT, false, null);
        runner.addClick(
                "talk6-advance-" + tag,
                SmokeStepRunner.scenePoint(80, 160),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    if (questionLine == 5) {
                        SmokeStepRunner.require(
                                a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM
                                        && active(a).pendingNotice() instanceof PendingNoticeView.StoryMessageLine msg
                                        && msg.lineNumber() == 48,
                                "Expected terminal Talk 6 exit to surface Story Message line 48");
                    } else {
                        SmokeStepRunner.require(
                                active(a).economy().diplomacy().interaction()
                                                instanceof ActiveInteractionView.AlienTalk talk
                                        && !talk.locked(),
                                "Expected next Talk 6 question menu after " + tag);
                    }
                });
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

    private static SmokeStepRunner.CursorLocator locateTalkQuestionRow(int targetQuestionLine) {
        return (app, lw, lh) -> {
            int matchedRow = -1;
            for (int r = 1; r <= 7; r++) {
                if (DiplomacyAndLocalInput.wrappedAlienTalkQuestionLineAtRow(
                                app, app.session().projection(), r)
                        == targetQuestionLine) {
                    matchedRow = r;
                    break;
                }
            }
            SmokeStepRunner.require(matchedRow > 0, "Expected Talk 6 question row for line " + targetQuestionLine);
            int sy = 134 + ((matchedRow - 1) * 9) + 4;
            var vp = OriginalCanvasPresenter.logicalViewport(lw, lh).sceneToViewport(40.5, sy + 0.5);
            return new double[] {vp.x(), vp.y()};
        };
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
            SmokeStepRunner.require(foundSlot > 0, "Expected command " + command + " on active toolbar");
            int sx = ((foundSlot - 1) * 48) + 20;
            var vp = OriginalCanvasPresenter.logicalViewport(lw, lh).sceneToViewport(sx + 0.5, 16.5);
            return new double[] {vp.x(), vp.y()};
        };
    }

    private static void armDefenceVictoryAndPrisonerSave(
            PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(
                session,
                storage,
                catalogue,
                "smoke-defence",
                fx -> fx.setFactionRelation("morgrul", "amnesty.p7", true, FactionRelation.HOSTILE)
                        .upsertForeignForce(
                                "1",
                                "morgrul",
                                "amnesty.p7",
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                2)
                        .clearPlayerFleets()
                        .upsertArmyFleet(
                                "1", "Strike 1", FleetStatus.ORBITING, "amnesty.p7", 0, Map.of(UnitClass.HUNTER, 32))
                        .upsertFleetSlotAttachments("1", UnitClass.HUNTER, 0, 32, 0, 0)
                        .upsertArmyFleet(
                                "2", "Probe 2", FleetStatus.IN_TRANSIT, "phoenix.p1", 1, Map.of(UnitClass.HUNTER, 2))
                        .unlockAllFleetAccess(2L, "1")
                        .markBodyKnown("amnesty.p7", 45)
                        .markBodyKnown("phoenix.p1", 45)
                        .markInventionsDone(List.of("twin-laser-gun", "radio"))
                        .appointRole(StaffRole.FIGHTER, "kyle-douglas", 20)
                        .editStoryClocks(sc -> sc.toBuilder()
                                .jaanosianSosDone(true)
                                .jaanosianFallDone(true)
                                .morgrulAttack2Done(true)
                                .morgrulAttack2Open(true)
                                .driftingShipDone(true)
                                .driftingShipArmed(true)
                                .build())
                        .credits(200_000L));
    }

    private static void advanceUntilLine18(PlaySession session) {
        for (int hour = 0; hour < 5; hour++) {
            int before = active(session).elapsedHours();
            assertApplied(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            for (int i = 0; i < 120 && active(session).elapsedHours() == before; i++) {
                if (active(session).pendingNotice() instanceof PendingNoticeView.StoryMessageLine msg
                        && msg.lineNumber() == 18) {
                    return;
                }
                PendingNoticeView pending = active(session).pendingNotice();
                if (!(pending instanceof PendingNoticeView.None)) {
                    assertApplied(session, new GameCommand.AcknowledgeNotice(noticeId(pending)));
                    if (session.projection().activeScreen() == NavigationScreen.ALIEN_SCENE) {
                        assertApplied(session, new GameCommand.DismissAlienScene());
                    }
                }
                assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
            }
            if (active(session).pendingNotice() instanceof PendingNoticeView.StoryMessageLine msg
                    && msg.lineNumber() == 18) {
                return;
            }
        }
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
