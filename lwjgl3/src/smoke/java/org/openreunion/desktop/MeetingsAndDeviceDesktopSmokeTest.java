package org.openreunion.desktop;

import com.badlogic.gdx.Input;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.persistence.StrategicState;
import org.openreunion.politics.Politics;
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
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.screen.colony.ColonyScreenHotspots;

/**
 * End-to-end Wayland desktop smoke exercising Kalls Meetings 1 &amp; 2 ({@code ALIEN_TALK} scenes 2 &amp; 3),
 * in-interaction Disk {@code 12} music persistence and Escape isolation, scientist loan developer hiding and Command
 * Room {@code V9.VEC} hologram return, Klaatoo device reveal unlocking Star Map known systems, and Morgrul Fall
 * {@code ALIEN_SCENE} animation across admitted editions.
 */
class MeetingsAndDeviceDesktopSmokeTest {
    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Alien meetings, device discovery dialogue, and ATV1 playback pass")
    void runSmoke() throws IOException {
        Path mediaDir = OriginalMediaAssumptions.assumeFloppyDir();
        Path logsDir = tempDir.resolve("logs");
        SmokeTestHarness.withIsolatedLogs(logsDir, () -> runScenario(mediaDir, tempDir));
        SmokeTestHarness.verifyCleanLog(logsDir, "MeetingsAndDevice");
    }

    private static void runScenario(Path media, Path scratch) throws IOException {
        Path captureDir = SmokeTestHarness.captureSubdir("meetings-and-device");
        var runner = new SmokeStepRunner(captureDir);
        Path savesDir = scratch.resolve("saves");
        var prefStore = PreferencesPersistence.forFile(scratch.resolve("config/preferences.json"));

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        NewGameSeed seed = seedWithCredits(catalogue, 350_000);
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

        // 2. Capture base snapshot (Developer hired) and trigger Kalls Talk 2 (ALIEN_TALK scene 2).
        runner.addPreAndRender(
                "prepare-and-trigger-talk2",
                (a, _, _) -> {
                    assertApplied(a.session(), new GameCommand.OpenPersonnel());
                    assertApplied(a.session(), new GameCommand.HireCandidate("klaatoo"));
                    assertApplied(a.session(), new GameCommand.ReturnToCommandRoom());
                    assertApplied(a.session(), new GameCommand.OpenCampaignDisk());
                    assertApplied(a.session(), new GameCommand.RequestSave(1, "meetings-base"));
                    state.baseSnap = ((SaveStorage.LoadResult.Loaded)
                                    storage.read(new SaveSlot.ManualSlot(1), catalogue))
                            .snapshot();

                    CampaignSnapshot talk2Snap = buildStorySnapshot(
                            state.baseSnap,
                            Map.of("communicator", ResearchKnowledge.DONE),
                            StoryClockState.builder()
                                    .jaanosianMeeting1Timer(1)
                                    .jaanosianMeeting2Timer(500)
                                    .jaanosianSosTimer(600)
                                    .jaanosianFallTimer(700)
                                    .build(),
                            0);
                    storage.write(new SaveSlot.ManualSlot(2), SaveKind.MANUAL, talk2Snap);
                    assertApplied(a.session(), new GameCommand.OpenCampaignDisk());
                    assertApplied(a.session(), new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)));
                    advanceOneHourWaitNoAck(a.session());
                },
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.ALIEN_TALK,
                            "Expected ALIEN_TALK scene 2");
                    SmokeStepRunner.require(
                            active(a).economy().diplomacy().interaction()
                                            instanceof ActiveInteractionView.AlienTalk talk
                                    && talk.talkId() == 2,
                            "Expected talkId == 2");
                    SmokeStepRunner.require(
                            a.audioController().activeMusicPath().contains("ANIM/TALK.SPD"),
                            "Expected ANIM/TALK.SPD active on ALIEN_TALK");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "01-kalls-talk2");
                });

        // 3. Open In-Interaction Disk 12 (Slot 1 CMD_DISK_OPERATIONS), change music to track 2, Escape SAVE stays
        // on Disk 12, return to ALIEN_TALK.
        runner.addClick(
                "talk2-open-disk12",
                SmokeStepRunner.scenePoint(20, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.CAMPAIGN_DISK,
                            "Expected CAMPAIGN_DISK suspended from ALIEN_TALK");
                    SmokeStepRunner.require(
                            DesktopToolbarResolver.activeToolbar(
                                            a.session().catalogue(), a.session().projection(), a.uiState())
                                    .equals(ColonyScreenHotspots.diskToolbar(true, true)),
                            "Expected suspended in-interaction Disk 12 toolbar");
                    SmokeStepRunner.require(
                            a.audioController().activeMusicPath().contains("ANIM/TALK.SPD"),
                            "Expected ANIM/TALK.SPD uninterrupted across Disk 12 entry");
                    if (a.audioController().isBackendEnabled()) {
                        SmokeStepRunner.require(
                                a.audioController().diskSyncTrackState() == 3,
                                "Expected diskSyncTrackState() == 3 while ANIM/TALK.SPD is playing");
                    }
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "02-in-interaction-disk");
                });
        runner.addClick(
                "disk12-select-music-2",
                SmokeStepRunner.scenePoint(298, 161),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(a.uiState().diskMusicTrack() == 2, "Expected diskMusicTrack == 2");
                    if (a.audioController().isBackendEnabled()) {
                        SmokeStepRunner.require(
                                a.audioController().diskSyncTrackState() == 2,
                                "Expected diskSyncTrackState() == 2 after switching to Track 2");
                    }
                    SmokeStepRunner.require(prefStore.load().audio().musicTrack() == 2, "Expected Music 2 persisted");
                });
        runner.addClick(
                "disk12-open-save-editor",
                SmokeStepRunner.scenePoint(120, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().inlineEditorKind() == DesktopUiState.InlineEditorKind.DISK_SAVE_NAME,
                        "Expected inline SAVE editor on Disk 12"));
        runner.addKeyJustPressed("disk12-escape-save-editor", Input.Keys.ESCAPE, false, (a, _, _, _, _) -> {
            SmokeStepRunner.require(
                    a.uiState().inlineEditorKind() == DesktopUiState.InlineEditorKind.NONE,
                    "Expected inline SAVE editor dismissed on Escape");
            SmokeStepRunner.require(
                    a.session().projection().activeScreen() == NavigationScreen.CAMPAIGN_DISK,
                    "Expected Escape from inline SAVE to remain on CAMPAIGN_DISK");
        });
        runner.addClick(
                "disk12-return-to-talk2",
                SmokeStepRunner.scenePoint(20, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.ALIEN_TALK,
                            "Expected return to ALIEN_TALK from Disk 12");
                    SmokeStepRunner.require(
                            a.audioController().activeMusicPath().contains("ANIM/TALK.SPD"),
                            "Expected ANIM/TALK.SPD uninterrupted after returning from Disk 12");
                });

        // 4. Walk Talk 2 (q=1 -> q=2 -> q=3 -> q=4 accept loan) via UI clicks -> developer hidden + slot 14 Unknown.
        for (int q = 1; q <= 4; q++) {
            final int questionId = q;
            runner.addClick(
                    "talk2-answer-" + questionId, locateAlienTalkQuestion(questionId), Input.Buttons.LEFT, false, null);
            for (int tick = 0; tick < 3; tick++) {
                runner.addIdleFrame("talk2-typewriter-" + questionId + "-" + tick, null);
            }
            runner.addPreAndRender(
                    "talk2-finish-typewriter-" + questionId,
                    (a, _, _) -> {
                        if (questionId == 1) {
                            // Ensure typewriter emission ran cleanly before completing.
                            a.uiState().completeTypewriter();
                        } else if (a.uiState().isTypewriterTyping()) {
                            a.uiState().completeTypewriter();
                        }
                    },
                    null);
            runner.addClick(
                    "talk2-ack-" + questionId,
                    SmokeStepRunner.scenePoint(110, 150),
                    Input.Buttons.LEFT,
                    false,
                    (a, _, _, _, _) -> {
                        if (questionId == 4) {
                            SmokeStepRunner.require(
                                    a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                                    "Expected COMMAND_ROOM after accepting scientist loan");
                            SmokeStepRunner.require(
                                    active(a).economy().personnel().scientistLoanTimer() > 0,
                                    "Expected active scientist loan timer");
                        }
                    });
        }
        runner.addIdleFrame("room-loaned-dev-hidden", (a, _, _, fbw, fbh) -> {
            SmokeStepRunner.require(
                    !CommandRoomAndPersonnelRenderer.computeVisibleAdvisors(
                            active(a).economy().personnel())[3],
                    "Expected Developer hidden on Command Room while loaned");
            SmokeStepRunner.require(
                    findResearch(a, "hyperspace-drive").knowledge() == ResearchKnowledge.UNKNOWN,
                    "Expected hyperspace-drive UNKNOWN before Meeting 2");
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "03-room-loaned-dev-hidden");
        });

        // 5. Stage 2: Load Loan Return (timer=1) + Talk 3 ready (m2Timer=1): verify V9.VEC hologram + "holo" + SPACE
        // dismissal restores Developer, then open Talk 3 and purchase hyperspace-drive into negative balance.
        runner.addPreAndRender(
                "prepare-loan-return-hologram",
                (a, _, _) -> {
                    CampaignSnapshot loanReturnSnap = buildStorySnapshot(
                            state.baseSnap,
                            Map.of("communicator", ResearchKnowledge.DONE),
                            StoryClockState.builder()
                                    .jaanosianMeeting1Done(true)
                                    .jaanosianMeeting2Timer(2)
                                    .jaanosianSosTimer(500)
                                    .jaanosianFallTimer(600)
                                    .build(),
                            1);
                    storage.write(new SaveSlot.ManualSlot(3), SaveKind.MANUAL, loanReturnSnap);
                    assertApplied(a.session(), new GameCommand.OpenCampaignDisk());
                    assertApplied(a.session(), new GameCommand.LoadSave(new SaveSlot.ManualSlot(3)));
                    if (a.session().projection().activeScreen() != NavigationScreen.COMMAND_ROOM) {
                        assertApplied(a.session(), new GameCommand.ReturnToCommandRoom());
                    }
                    a.audioController().clearSfxHistoryForTesting();
                    advanceFullHourAndAckNotices(a.session());
                    SmokeStepRunner.require(
                            active(a).economy().research().commandRoomHologramCue() >= 1,
                            "Expected commandRoomHologramCue >= 1 after loan return hour");
                },
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.uiState().commandRoomHologram().isActive(),
                            "Expected V9.VEC Command Room hologram active on loan return");
                    SmokeStepRunner.require(
                            a.uiState().commandRoomHologram().vecOrdinal() == 9,
                            "Expected V9.VEC hologram ordinal 9 on loan return");
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("holo"),
                            "Expected holo SFX on hologram activation");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "04-room-hologram-active");
                });
        runner.addKeyJustPressed("dismiss-hologram-space", Input.Keys.SPACE, false, null);
        runner.addWaitUntil(
                "wait-hologram-iris-close",
                60,
                a -> !a.uiState().commandRoomHologram().isActive(),
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        CommandRoomAndPersonnelRenderer.computeVisibleAdvisors(
                                active(a).economy().personnel())[3],
                        "Expected Developer hotspot restored after hologram dismissed"));

        // Next hour triggers Meeting 2 (line 9) -> ACK -> Kalls Talk 3 (scene 3).
        runner.addPreAndRender(
                "trigger-kalls-talk3",
                (a, _, _) -> {
                    advanceOneHourWaitNoAck(a.session());
                    SmokeStepRunner.require(
                            active(a).pendingNotice() instanceof PendingNoticeView.StoryMessageLine line
                                    && line.lineNumber() == 9,
                            "Expected StoryMessageLine(9) before Kalls Talk 3");
                    ackAllNotices(a.session());
                },
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.ALIEN_TALK,
                            "Expected ALIEN_TALK scene 3");
                    SmokeStepRunner.require(
                            active(a).economy().diplomacy().interaction()
                                            instanceof ActiveInteractionView.AlienTalk talk
                                    && talk.talkId() == 3,
                            "Expected talkId == 3");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "05-kalls-talk3");
                });
        for (int q : List.of(1, 2, 5, 6)) {
            runner.addClick("talk3-answer-" + q, locateAlienTalkQuestion(q), Input.Buttons.LEFT, false, null);
            runner.addIdleFrame("talk3-wait-" + q, null);
            runner.addPreAndRender(
                    "talk3-finish-typewriter-" + q,
                    (a, _, _) -> {
                        if (a.uiState().isTypewriterTyping()) {
                            a.uiState().completeTypewriter();
                        }
                    },
                    null);
            runner.addClick("talk3-ack-" + q, SmokeStepRunner.scenePoint(110, 150), Input.Buttons.LEFT, false, null);
        }
        runner.addIdleFrame("talk3-returned-to-room", (a, _, _, _, _) -> {
            SmokeStepRunner.require(
                    a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                    "Expected COMMAND_ROOM after Kalls Talk 3");
            SmokeStepRunner.require(
                    findResearch(a, "hyperspace-drive").knowledge() == ResearchKnowledge.FOR_ANALYSIS,
                    "Expected hyperspace-drive FOR_ANALYSIS after Talk 3 purchase");
        });

        // 6. Stage 3: Morgrul Fall (fallTimer=1) + Klaatoo Device Reveal (deviceRevealTimer=1).
        runner.addPreAndRender(
                "prepare-and-trigger-morgrul-fall",
                (a, _, _) -> {
                    CampaignSnapshot fallSnap = buildStorySnapshot(
                            state.baseSnap,
                            Map.of(
                                    "communicator", ResearchKnowledge.DONE,
                                    "trade-ship", ResearchKnowledge.DONE,
                                    "hyperspace-drive", ResearchKnowledge.FOR_ANALYSIS),
                            StoryClockState.builder()
                                    .jaanosianMeeting1Done(true)
                                    .jaanosianMeeting2Done(true)
                                    .jaanosianSosDone(true)
                                    .jaanosianFallTimer(1)
                                    .morgrulAttack1Timer(500)
                                    .morgrulAttack2Timer(500)
                                    .deviceRevealTimer(1)
                                    .build(),
                            0);
                    storage.write(new SaveSlot.ManualSlot(4), SaveKind.MANUAL, fallSnap);
                    assertApplied(a.session(), new GameCommand.OpenCampaignDisk());
                    assertApplied(a.session(), new GameCommand.LoadSave(new SaveSlot.ManualSlot(4)));
                    advanceOneHourWaitNoAck(a.session());
                    SmokeStepRunner.require(
                            active(a).pendingNotice() instanceof PendingNoticeView.StoryMessageLine line
                                    && line.lineNumber() == 11,
                            "Expected StoryMessageLine(11) before Morgrul Fall ALIEN_SCENE");
                    ackAllNotices(a.session());
                },
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.ALIEN_SCENE,
                            "Expected ALIEN_SCENE for Morgrul Fall");
                    SmokeStepRunner.require(
                            a.audioController().activeMusicPath().contains("ANIM/ATV1.SPD"),
                            "Expected ANIM/ATV1.SPD music on Morgrul Fall cutscene");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "06-morgrul-fall-scene");
                });
        runner.addClick(
                "dismiss-morgrul-fall-scene",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM after dismissing ALIEN_SCENE"));

        // 7. Stage 4: Klaatoo Device Reveal (deviceRevealTimer=1) -> line 30 -> Research slot 14 revealed + Star Map!
        runner.addPreAndRender(
                "trigger-device-reveal-and-open-research",
                (a, _, _) -> {
                    CampaignSnapshot revealSnap = buildStorySnapshot(
                            state.baseSnap,
                            Map.of(
                                    "communicator", ResearchKnowledge.DONE,
                                    "trade-ship", ResearchKnowledge.DONE,
                                    "hyperspace-drive", ResearchKnowledge.FOR_ANALYSIS),
                            StoryClockState.builder()
                                    .jaanosianMeeting1Done(true)
                                    .jaanosianMeeting2Done(true)
                                    .jaanosianSosDone(true)
                                    .jaanosianFallDone(true)
                                    .morgrulAttack1Timer(500)
                                    .morgrulAttack2Timer(500)
                                    .deviceRevealTimer(1)
                                    .build(),
                            0);
                    storage.write(new SaveSlot.ManualSlot(5), SaveKind.MANUAL, revealSnap);
                    assertApplied(a.session(), new GameCommand.OpenCampaignDisk());
                    assertApplied(a.session(), new GameCommand.LoadSave(new SaveSlot.ManualSlot(5)));
                    if (a.session().projection().activeScreen() != NavigationScreen.COMMAND_ROOM) {
                        assertApplied(a.session(), new GameCommand.ReturnToCommandRoom());
                    }
                    advanceOneHourWaitNoAck(a.session());
                    SmokeStepRunner.require(
                            active(a).pendingNotice() instanceof PendingNoticeView.StoryMessageLine line
                                    && line.lineNumber() == 30,
                            "Expected StoryMessageLine(30) device reveal notice");
                    ackAllNotices(a.session());
                    assertApplied(a.session(), new GameCommand.OpenResearch());
                },
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            active(a).economy().research().deviceRevealed(),
                            "Expected deviceRevealed == true after line 30");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "07-device-revealed-research");
                });
        runner.addPreAndRender(
                "open-starmap-after-reveal",
                (a, _, _) -> {
                    assertApplied(a.session(), new GameCommand.ToggleResearch("hyperspace-drive"));
                    for (int h = 0; h < 250; h++) {
                        if (findResearch(a, "hyperspace-drive").knowledge() == ResearchKnowledge.DONE) {
                            break;
                        }
                        advanceOneHourWaitNoAck(a.session());
                        ackAllNotices(a.session());
                    }
                    SmokeStepRunner.require(
                            findResearch(a, "hyperspace-drive").knowledge() == ResearchKnowledge.DONE,
                            "Expected hyperspace-drive research DONE before Star Map switching");
                    assertApplied(a.session(), new GameCommand.OpenStarMap());
                    a.audioController().clearSfxHistoryForTesting();
                },
                null);
        runner.addClick(
                "starmap-switch-phoenix-tab",
                SmokeStepRunner.scenePoint(285, 77),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            "phoenix".equals(a.uiState().survey().starMapSystemId()),
                            "Expected Phoenix star map tab active");
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("x"),
                            "Expected x SFX on Star Map known-system tab switch");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "08-starmap-phoenix-tab");
                });

        runner.addClick(
                "starmap-back-to-command-room",
                SmokeStepRunner.scenePoint(20, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM before Escape exit"));
        runner.addKeyJustPressed(
                "meetings-device-escape-exit",
                Input.Keys.ESCAPE,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.EXITED,
                        "Expected EXITED on Escape from Command Room"));

        runner.run(app, () -> WindowPreferences.DEFAULTS);
        SmokeTestHarness.verifyPresenterClosed(app, "MeetingsAndDevice");
        SmokeStepRunner.require(
                app.session().projection().activeScreen() == NavigationScreen.EXITED,
                "MeetingsAndDeviceDesktopSmokeTest expected EXITED");
        System.out.println("MEETINGS_AND_DEVICE_DESKTOP_FRAMES " + runner.summarySuffix());
    }

    private static SmokeStepRunner.CursorLocator locateAlienTalkQuestion(int questionId) {
        return (app, lw, lh) -> {
            var talk = (ActiveInteractionView.AlienTalk)
                    active(app).economy().diplomacy().interaction();
            int optionIdx = talk.questions().indexOf(questionId);
            SmokeStepRunner.require(
                    optionIdx >= 0, "Question ID " + questionId + " not offered in " + talk.questions());
            var mediaSet = app.session().admittedMediaSet().orElseThrow();
            List<String> texts = DesktopDialogueTextCatalogue.readAlienTalkMenuOptionTexts(
                    app.mediaRoles(), mediaSet, talk.talkId(), talk.questions());
            List<DesktopDialogueTextCatalogue.WrappedOptionRow> rows =
                    DesktopDialogueTextCatalogue.wrapOptionRows(texts, 36, 7);
            for (int r = 0; r < rows.size(); r++) {
                if (rows.get(r).optionIndex() == optionIdx + 1) {
                    int sy = 136 + (r * 9);
                    return SmokeStepRunner.scenePoint(110, sy).locate(app, lw, lh);
                }
            }
            throw new IllegalStateException("Wrapped row not found for questionId=" + questionId);
        };
    }

    private static CampaignSnapshot buildStorySnapshot(
            CampaignSnapshot base,
            Map<String, ResearchKnowledge> knowledgeOverrides,
            StoryClockState storyClocks,
            int scientistLoanTimer) {
        var jaanosianId = base.strategic().politics().factions().stream()
                .map(Politics.Faction::id)
                .filter(id -> "jaanosian".equals(id.value()))
                .findFirst()
                .orElseThrow();
        Politics updatedPolitics = base.strategic().politics().withRelation(jaanosianId, FactionRelation.NEUTRAL);
        var updatedInventions =
                new ArrayList<CampaignSnapshot.InventionEntry>(base.inventions().size());
        for (var inv : base.inventions()) {
            ResearchKnowledge override = knowledgeOverrides.get(inv.id().value());
            if (override != null) {
                int deadline = override == ResearchKnowledge.FOR_ANALYSIS
                        ? -1
                        : (override == ResearchKnowledge.DONE ? -1 : inv.ideaHours());
                updatedInventions.add(new CampaignSnapshot.InventionEntry(inv.id(), override, deadline));
            } else {
                updatedInventions.add(inv);
            }
        }
        RetainedEconomyState eco = base.strategic().economy();
        var updatedPersonnel = new RetainedEconomyState.PersonnelSnapshot(
                eco.personnel().appointments(),
                eco.personnel().currentExperience(),
                eco.personnel().currentSkills(),
                eco.personnel().courses(),
                eco.personnel().activeQuote(),
                scientistLoanTimer);
        var updatedEco = eco.toBuilder()
                .starterTasks(List.of())
                .treasuryCarry(eco.treasuryCarry())
                .remoteOres(eco.remoteOres())
                .storageAlertState(eco.storageAlertState())
                .colonyDetails(eco.colonyDetails())
                .personnel(updatedPersonnel)
                .spaceLocal(eco.spaceLocal())
                .selectedBody(eco.selectedBody())
                .activeResearchId(eco.activeResearchId())
                .satelliteTheftDone(true)
                .satelliteTheftTimer(0)
                .reconDetails(eco.reconDetails())
                .messages(eco.messages())
                .activeFleetListMode(eco.activeFleetListMode())
                .selectedMobileFleetId(eco.selectedMobileFleetId())
                .selectedPlanetForceId(eco.selectedPlanetForceId())
                .storyClocks(storyClocks)
                .interaction(eco.interaction())
                .selectedStarMapSystemId(eco.selectedStarMapSystemId())
                .build();
        var updatedStrategic = new StrategicState(
                updatedPolitics, base.strategic().forces(), base.strategic().records(), updatedEco);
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
                base.universe(),
                base.facilities(),
                base.facilityAllocatorLastSequence(),
                updatedInventions,
                base.noticeAllocatorLastSequence(),
                updatedStrategic);
    }

    private static void advanceFullHourAndAckNotices(PlaySession session) {
        int before = ((CampaignView.Active) session.projection().campaign()).elapsedHours();
        assertApplied(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        for (int tick = 0; tick < 120; tick++) {
            ackAllNotices(session);
            if (((CampaignView.Active) session.projection().campaign()).elapsedHours() > before) {
                break;
            }
            dispatch(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        }
        ackAllNotices(session);
    }

    private static void advanceOneHourWaitNoAck(PlaySession session) {
        int before = ((CampaignView.Active) session.projection().campaign()).elapsedHours();
        assertApplied(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        for (int tick = 0; tick < 120; tick++) {
            var now = (CampaignView.Active) session.projection().campaign();
            if (now.elapsedHours() > before
                    || !(now.pendingNotice() instanceof PendingNoticeView.None)
                    || session.projection().activeScreen() == NavigationScreen.ALIEN_TALK
                    || session.projection().activeScreen() == NavigationScreen.ALIEN_SCENE) {
                return;
            }
            dispatch(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        }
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

    private static NewGameSeed seedWithCredits(DefinitionCatalogue catalogue, int credits) throws IOException {
        try (var in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            SmokeStepRunner.require(in != null, "Missing standard.json seed");
            NewGameSeed decoded = NewGameSeedLoader.decode(in.readAllBytes(), catalogue);
            return new NewGameSeed(
                    decoded.catalogueSetId(),
                    decoded.catalogueFingerprint(),
                    decoded.date(),
                    credits,
                    decoded.homeOres(),
                    decoded.productionRate(),
                    decoded.storyGrade(),
                    decoded.universe(),
                    decoded.inventions(),
                    decoded.politics(),
                    decoded.forces(),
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

    private static ResearchProjectView findResearch(DesktopApplication app, String inventionId) {
        return active(app).economy().research().projects().stream()
                .filter(p -> inventionId.equals(p.inventionId()))
                .findFirst()
                .orElseThrow();
    }

    private static CampaignView.Active active(DesktopApplication app) {
        return (CampaignView.Active) app.session().projection().campaign();
    }

    private static final class SmokeState {
        CampaignSnapshot baseSnap;
    }
}
