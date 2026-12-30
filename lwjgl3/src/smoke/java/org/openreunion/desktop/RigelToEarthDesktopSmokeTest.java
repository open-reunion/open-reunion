package org.openreunion.desktop;

import com.badlogic.gdx.Input;
import java.io.IOException;
import java.nio.file.Path;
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
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.LocalActor;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SpaceLocalFlag;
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
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FacilityView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.KnownBodyView;
import org.openreunion.session.projection.ManufacturingView.ManufacturingEntryView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.session.projection.SpaceLocalView.PendingOfferView;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.testing.bundled.BundledCampaignFixtures;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

/**
 * End-to-end Wayland desktop smoke verifying the Rigel-to-Earth arc under the loaded {@code playable-complete} media
 * manifest: Rigel 1 wreck -> line 31 -> Scene 6 ({@code PICS/PIC6.PIC}, {@code ANIM/ATV3.SPD}, 0-frame idle GL cache
 * reuse), Radar-50 midpoint line 33 -> Mental Radar ({@code V34.VEC} Command Room hologram + {@code rigel.p2} discovery
 * naming), Syonian Talk 10 ({@code SZEK11.PIC}, {@code ALIEN11.PIC}, Disk Slot 2 save/reload at locked reply 7 -> Sol &
 * Energy Shield), Earth arrival ({@code MKA_CONTACT}, Bounty Hunter contract & {@code BOUNTY_RETURNED} line 41 modal),
 * Sol Star Map ({@code NAPR8.PIC}), Earth Info 40 ({@code FAJ12/ALIEN12} & {@code [71]} Ground War), Info-Buy
 * {@code V33.VEC} Cruiser + Group Composition, and rank-3 Energy Shield construction ({@code EPULET20.PIC}).
 */
class RigelToEarthDesktopSmokeTest {
    private static final String HOME = "amnesty.p5";
    private static final String LYRAE_3 = "lyrae.p3";
    private static final String ORIONIS_3 = "orionis.p3";
    private static final String RIGEL_1 = "rigel.p1";
    private static final String RIGEL_2 = "rigel.p2";
    private static final String EARTH = "sun.p3";

    private static final int TOOLBAR_Y = 16;
    private static final int TOOLBAR_PAGE_TOGGLE_X = 304;
    private static final int DISK_ROW_X = 60;
    private static final int DISK_ROW_2_Y = 71;
    private static final int SYSTEM_TAB_X = 288;
    private static final int RIGEL_TAB_Y = 172;
    private static final int SUN_TAB_Y = 191;
    private static final int BAR_BOUNTY_X = 191;
    private static final int BAR_BOUNTY_Y = 141;
    private static final int BAR_MKA_X = 219;
    private static final int BAR_MKA_Y = 68;

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Rigel-to-Earth late-campaign progression, ATV3 playback, and fleet actions pass")
    void runSmoke() throws IOException {
        Path mediaDir = OriginalMediaAssumptions.assumeFloppyDir();
        Path logsDir = tempDir.resolve("logs");
        SmokeTestHarness.withIsolatedLogs(logsDir, () -> runScenario(mediaDir, tempDir));
        SmokeTestHarness.verifyCleanLog(logsDir, "RigelToEarth");
    }

    private static void runScenario(Path media, Path scratch) throws IOException {
        Path captureDir = SmokeTestHarness.captureSubdir("rigel-to-earth");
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

        // 2. Pace-jump Stage 6 at Rigel 1 (Strike orbiting rigel.p1 after arrival, rigel.p2 still hidden -4),
        // dock via F4 Fleet Control [2] -> line 31 -> Scene 6 (PIC6.PIC, ATV3.SPD, 10-tick GL cache reuse).
        runner.addPreAndRender(
                "pace-jump-rigel1-orbit",
                (a, _, _) -> armRigel1WreckSave(a.session(), storage, catalogue),
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM
                                && active(a).storyGrade() == 6,
                        "Expected Stage 6 COMMAND_ROOM at Rigel 1 orbit"));
        runner.addKeyJustPressed(
                "open-rigel-starmap",
                Input.Keys.F3,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.STAR_MAP,
                        "Expected STAR_MAP on F3"));
        runner.addClick(
                "select-rigel-tab",
                SmokeStepRunner.scenePoint(SYSTEM_TAB_X, RIGEL_TAB_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    var placements = StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                            a.session().catalogue(), active(a), a.uiState().survey());
                    SmokeStepRunner.require(
                            "rigel".equals(a.uiState().survey().starMapSystemId())
                                    && placements.stream().anyMatch(p -> RIGEL_1.equals(p.bodyId()))
                                    && placements.stream().noneMatch(p -> RIGEL_2.equals(p.bodyId())),
                            "Expected Rigel Star Map with rigel.p1 visible and rigel.p2 hidden");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "01-rigel-napr7-hidden-p2");
                });
        runner.addClick(
                "back-from-rigel-starmap",
                SmokeStepRunner.scenePoint(toolbarSlotX(1), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM before SHIP_INFO"));
        runner.addClick(
                "open-ship-info",
                SmokeStepRunner.scenePoint(toolbarSlotX(3), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.SHIP_INFO,
                        "Expected SHIP_INFO from Command Room toolbar"));
        runner.addClick(
                "open-fleet-control",
                SmokeStepRunner.scenePoint(toolbarSlotX(2), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.FLEET_CONTROL,
                        "Expected FLEET_CONTROL from SHIP_INFO Control Panel"));
        runner.addClick(
                "dock-strike-at-rigel1",
                SmokeStepRunner.scenePoint(35, 175),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            active(a).pendingNotice() instanceof PendingNoticeView.StoryMessageLine sm
                                    && sm.lineNumber() == 31,
                            "Expected blocking StoryMessageLine 31 on Rigel 1 dock");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "02-line31-rigel-wreck");
                });
        runner.addClick(
                "ack-line31-enter-scene6",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.ALIEN_SCENE
                                    && active(a).economy().diplomacy().activeAlienScene() == 6
                                    && a.audioController().activeMusicPath().contains("ANIM/ATV3.SPD")
                                    && findProject(active(a), "plasma-gun").knowledge()
                                            == ResearchKnowledge.FOR_ANALYSIS,
                            "Expected ALIEN_SCENE 6 with ATV3 music and FOR_ANALYSIS plasma-gun");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, false, "03-scene6-pic6");
                });

        long[] scene6Full = {0L};
        long[] scene6Uploads = {0L};
        long[] scene6Cached = {0L};
        runner.addMove("scene6-park-cursor", SmokeStepRunner.scenePoint(0, 199), (a, _, _, fbw, fbh) -> {
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, false, null);
            scene6Full[0] = a.presenter().fullPresents();
            scene6Uploads[0] = a.presenter().uploads();
            scene6Cached[0] = a.presenter().cachedPresents();
        });
        for (int t = 1; t <= 10; t++) {
            final int tick = t;
            runner.addIdleFrame("scene6-idle-" + tick, (a, _, _, fbw, fbh) -> {
                runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, false, null);
                SmokeStepRunner.require(
                        a.presenter().fullPresents() == scene6Full[0]
                                && a.presenter().uploads() == scene6Uploads[0]
                                && a.presenter().cachedPresents() == scene6Cached[0] + tick,
                        "Expected static Scene 6 cached GL present on tick " + tick);
            });
        }
        runner.addClick(
                "dismiss-scene6",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() != NavigationScreen.ALIEN_SCENE,
                        "Expected exit from Scene 6 after click"));

        // 3. Advance to Radar-50 midpoint warning (line 33), Research Mental Radar -> V34.VEC Command Room hologram,
        // and D4 rigel.p2 inline discovery naming.
        runner.addPreAndRender(
                "advance-to-line33-radar-warning",
                (a, _, _) -> {
                    advanceHoursUntilPaused(
                            a.session(),
                            200,
                            () -> active(a).pendingNotice() instanceof PendingNoticeView.StoryMessageLine sm
                                    && sm.lineNumber() == 33);
                    if (a.session().projection().activeScreen() != NavigationScreen.COMMAND_ROOM) {
                        assertApplied(a.session(), new GameCommand.ReturnToCommandRoom());
                    }
                },
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            active(a).pendingNotice() instanceof PendingNoticeView.StoryMessageLine sm
                                    && sm.lineNumber() == 33,
                            "Expected StoryMessageLine 33 Radar midpoint modal");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "04-line33-radar-modal");
                });
        runner.addPreAndRender(
                "research-mental-radar-to-hologram",
                (a, _, _) -> {
                    acknowledgeCurrentNotice(a.session(), active(a).pendingNotice());
                    while (!(active(a).pendingNotice() instanceof PendingNoticeView.None)) {
                        acknowledgeCurrentNotice(a.session(), active(a).pendingNotice());
                    }
                    advanceHoursUntilPaused(
                            a.session(),
                            200,
                            () -> active(a).pendingNotice() instanceof PendingNoticeView.IdeaReady idea
                                    && "mental-radar".equals(idea.inventionId()));
                    while (!(active(a).pendingNotice() instanceof PendingNoticeView.None)) {
                        acknowledgeCurrentNotice(a.session(), active(a).pendingNotice());
                    }
                    assertApplied(a.session(), new GameCommand.OpenResearch());
                    assertApplied(a.session(), new GameCommand.ToggleResearch("mental-radar"));
                    assertApplied(a.session(), new GameCommand.ReturnToCommandRoom());
                    advanceHoursUntilPaused(
                            a.session(),
                            400,
                            () -> active(a).pendingNotice() instanceof PendingNoticeView.ResearchCompleted rc
                                    && "mental-radar".equals(rc.inventionId()));
                    acknowledgeCurrentNotice(a.session(), active(a).pendingNotice());
                    if (!(active(a).pendingNotice() instanceof PendingNoticeView.None)) {
                        acknowledgeCurrentNotice(a.session(), active(a).pendingNotice());
                    }
                },
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().commandRoomHologram().isActive()
                                && a.uiState().commandRoomHologram().vecOrdinal() == 34,
                        "Expected V34.VEC hologram on Mental Radar completion"));
        runner.addWaitUntil(
                "wait-v34-hologram-spinning",
                80,
                a -> a.uiState().commandRoomHologram().phase() == CommandRoomHologramState.Phase.SPINNING,
                (a, _, _, fbw, fbh) ->
                        runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "05-command-room-v34-hologram"));
        runner.addPreAndRender(
                "trigger-d4-rigel2-discovery",
                (a, _, _) -> advanceHoursUntilPaused(
                        a.session(),
                        4_000,
                        () -> active(a).pendingNotice() instanceof PendingNoticeView.DiscoveryPrompt dp
                                && RIGEL_2.equals(dp.bodyId())),
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).pendingNotice() instanceof PendingNoticeView.DiscoveryPrompt dp
                                && RIGEL_2.equals(dp.bodyId()),
                        "Expected D4 DiscoveryPrompt for rigel.p2"));
        runner.addClick(
                "open-rigel2-inline-naming",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    PendingNoticeView notice = active(a).pendingNotice();
                    SmokeStepRunner.require(
                            notice instanceof PendingNoticeView.DiscoveryPrompt dp
                                    && a.uiState().isDiscoveryNamingActive(dp.noticeId()),
                            "Expected active inline naming for rigel.p2");
                });
        runner.addKeyJustPressed("confirm-rigel2-discovery", Input.Keys.ENTER, false, (a, _, _, _, _) -> {
            KnownBodyView r2 = findKnownBody(active(a), RIGEL_2);
            SmokeStepRunner.require(r2.infoLevel() >= 0, "Expected rigel.p2 revealed after naming confirm");
        });

        // 4. Syonian contact at rigel.p2 -> line 29 -> Talk 10 (SZEK11, ALIEN11) -> Disk Slot 2 save/reload on
        // locked reply 7 -> ACK revealing Sol & Energy Shield.
        runner.addPreAndRender(
                "approach-rigel2-to-syonian-talk10",
                (a, _, _) -> {
                    if (findFleet(active(a), "1").status() == FleetStatus.DOCKED) {
                        assertApplied(a.session(), new GameCommand.OpenFleetControl());
                        assertApplied(a.session(), new GameCommand.SelectFleetGroup("1"));
                        assertApplied(a.session(), new GameCommand.ToggleFleetLaunchOrDock("1"));
                    }
                    assertApplied(a.session(), new GameCommand.OpenStarMap());
                    assertApplied(a.session(), new GameCommand.SelectFleetGroup("1"));
                    assertApplied(a.session(), new GameCommand.OpenDestinationPicker());
                    assertApplied(a.session(), new GameCommand.OrderFleetMove("1", RIGEL_2));
                    advanceHoursUntilPaused(
                            a.session(),
                            100,
                            () -> active(a).pendingNotice() instanceof PendingNoticeView.FirstContact fc
                                    && "syonian".equals(fc.factionId()));
                    acknowledgeCurrentNotice(a.session(), active(a).pendingNotice());
                },
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).pendingNotice() instanceof PendingNoticeView.StoryMessageLine sm
                                && sm.lineNumber() == 29,
                        "Expected StoryMessageLine 29 before Syonian Talk 10"));
        runner.addClick(
                "ack-line29-enter-talk10",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.ALIEN_TALK
                                    && active(a).economy().diplomacy().interaction()
                                            instanceof ActiveInteractionView.AlienTalk t
                                    && t.talkId() == 10,
                            "Expected ALIEN_TALK Table 10");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "06-syonian-talk10");
                });
        addCachedClick(runner, "talk10-q1-select", locateQuestionRow(true, 1), Input.Buttons.LEFT, null);
        runner.addClick(
                "reveal-talk10-reply2",
                SmokeStepRunner.scenePoint(80, 160),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).economy().diplomacy().interaction() instanceof ActiveInteractionView.AlienTalk t
                                && t.talkId() == 10
                                && t.locked()
                                && t.replyLine() == 2,
                        "Expected Talk 10 locked reply 2 after live q1 click"));
        runner.addClick(
                "ack-talk10-reply2",
                SmokeStepRunner.scenePoint(80, 160),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).economy().diplomacy().interaction() instanceof ActiveInteractionView.AlienTalk t
                                && t.talkId() == 10
                                && !t.locked()
                                && t.menuNumber() == 2,
                        "Expected Talk 10 Menu 2 after live q1 click"));
        runner.addPreAndRender(
                "advance-talk10-to-locked-reply7",
                (a, _, _) -> {
                    for (int q = 2; q <= 6; q++) {
                        assertApplied(a.session(), new GameCommand.AnswerAlienTalk(q));
                        if (q < 6) {
                            assertApplied(a.session(), new GameCommand.AcknowledgeAlienTalkReply());
                        }
                    }
                },
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).economy().diplomacy().interaction() instanceof ActiveInteractionView.AlienTalk t
                                && t.locked()
                                && t.replyLine() == 7,
                        "Expected Talk 10 locked reply 7"));
        runner.addClick(
                "open-disk-from-talk10",
                SmokeStepRunner.scenePoint(toolbarSlotX(1), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.CAMPAIGN_DISK
                                && a.audioController()
                                        .activeMusicPath()
                                        .toUpperCase()
                                        .contains("TALK"),
                        "Expected CAMPAIGN_DISK with continuous TALK music"));
        runner.addClick(
                "select-slot2-for-talk10-save",
                SmokeStepRunner.scenePoint(DISK_ROW_X, DISK_ROW_2_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) ->
                        SmokeStepRunner.require(a.uiState().diskSelectedSlot() == 2, "Expected Disk Slot 2 selected"));
        runner.addClick(
                "begin-talk10-slot2-save",
                SmokeStepRunner.scenePoint(toolbarSlotX(3), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                null);
        runner.addKeyJustPressed(
                "confirm-talk10-slot2-save",
                Input.Keys.ENTER,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        findProject(active(a), "energy-shield").knowledge() == ResearchKnowledge.DONE
                                && SystemKnowledge.DISCOVERED.equals(active(a)
                                        .economy()
                                        .starMap()
                                        .systemKnowledge()
                                        .get("sun")),
                        "Expected Sol revealed and Energy Shield DONE on Talk 10 q6 choice"));
        runner.addClick(
                "reselect-slot2-for-load",
                SmokeStepRunner.scenePoint(DISK_ROW_X, DISK_ROW_2_Y),
                Input.Buttons.LEFT,
                false,
                null);
        runner.addClick(
                "load-talk10-slot2",
                SmokeStepRunner.scenePoint(toolbarSlotX(2), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.ALIEN_TALK
                                    && active(a).economy().diplomacy().interaction()
                                            instanceof ActiveInteractionView.AlienTalk t
                                    && t.talkId() == 10
                                    && t.locked()
                                    && t.replyLine() == 7,
                            "Expected Slot 2 reload to resume Talk 10 locked reply 7");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "07-talk10-reloaded-reply7");
                });
        runner.addWaitUntil(
                "finish-talk10-reply7-typewriter", 60, a -> !a.uiState().isTypewriterTyping(), null);
        runner.addClick(
                "ack-talk10-reply7",
                SmokeStepRunner.scenePoint(80, 160),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM
                                && SystemKnowledge.DISCOVERED.equals(active(a)
                                        .economy()
                                        .starMap()
                                        .systemKnowledge()
                                        .get("sun"))
                                && findProject(active(a), "energy-shield").knowledge() == ResearchKnowledge.DONE,
                        "Expected Sol revealed and Energy Shield DONE after Talk 10 ACK"));

        // 5. Earth arrival (MKA_CONTACT) -> Space Local Bounty Hunter (Stranger -> Bounty-Hunter, q5 refusal -> q6
        // accept, hidden while busy, BOUNTY_RETURNED line 41 modal), Sol Star Map NAPR8 + Earth Info 40 + [71] Ground
        // War + Info-Buy V33 + Group Composition + Rank-3 Energy Shield (EPULET20.PIC).
        runner.addPreAndRender(
                "arrive-earth-trigger-mka",
                (a, _, _) -> {
                    armEarthArrivalReady(a.session(), storage, catalogue);
                    assertApplied(a.session(), new GameCommand.OpenStarMap());
                    assertApplied(a.session(), new GameCommand.SelectFleetGroup("1"));
                    assertApplied(a.session(), new GameCommand.OpenDestinationPicker());
                    assertApplied(a.session(), new GameCommand.OrderFleetInterstellarMove("1", "sun"));
                    advanceHoursHandlingNotices(a.session(), 320, () -> {
                        PlayerFleetView pf = findFleet(active(a), "1");
                        return pf.status() == FleetStatus.ORBITING
                                && pf.targetBodyId().startsWith("sun.");
                    });
                    assertApplied(a.session(), new GameCommand.OpenStarMap());
                    assertApplied(a.session(), new GameCommand.SelectFleetGroup("1"));
                    assertApplied(a.session(), new GameCommand.OpenDestinationPicker());
                    assertApplied(a.session(), new GameCommand.OrderFleetMove("1", EARTH));
                    advanceHoursHandlingNotices(
                            a.session(),
                            120,
                            () -> findFleet(active(a), "1").status() == FleetStatus.ORBITING
                                    && EARTH.equals(findFleet(active(a), "1").targetBodyId()));
                    while (!(active(a).pendingNotice() instanceof PendingNoticeView.None)) {
                        acknowledgeCurrentNotice(a.session(), active(a).pendingNotice());
                    }
                    assertApplied(a.session(), new GameCommand.ReturnToCommandRoom());
                },
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        Integer.valueOf(2)
                                .equals(active(a)
                                        .economy()
                                        .spaceLocal()
                                        .availability()
                                        .get(LocalActor.MKA_CONTACT)),
                        "Expected MKA_CONTACT unlocked on Earth arrival"));
        runner.addClick(
                "page2-toolbar-for-bar",
                SmokeStepRunner.scenePoint(TOOLBAR_PAGE_TOGGLE_X, TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                null);
        runner.addClick(
                "open-space-local",
                SmokeStepRunner.scenePoint(toolbarSlotX(2), TOOLBAR_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.SPACE_LOCAL,
                            "Expected SPACE_LOCAL");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "08-space-local-bounty");
                });
        runner.addClick(
                "click-mka-booth",
                SmokeStepRunner.scenePoint(BAR_MKA_X, BAR_MKA_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).economy().spaceLocal().pendingOffer() instanceof PendingOfferView.Active offer
                                && offer.actor() == LocalActor.MKA_CONTACT
                                && offer.menuIndex() == 1,
                        "Expected live BAR_MKA click to open MKA_CONTACT menu 1"));
        addCachedClick(runner, "mka-q1-select", locateQuestionRow(false, 1), Input.Buttons.LEFT, null);
        runner.addClick(
                "reveal-mka-reply2",
                SmokeStepRunner.scenePoint(80, 160),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).economy().spaceLocal().pendingOffer() instanceof PendingOfferView.Active offer
                                && offer.actor() == LocalActor.MKA_CONTACT
                                && offer.replied()
                                && offer.replyLine() == 2,
                        "Expected MKA_CONTACT locked reply 2 after live q1 click"));
        runner.addClick(
                "ack-mka-reply2",
                SmokeStepRunner.scenePoint(80, 160),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).economy().spaceLocal().pendingOffer() instanceof PendingOfferView.Active offer
                                && offer.actor() == LocalActor.MKA_CONTACT
                                && offer.menuIndex() == 2,
                        "Expected MKA_CONTACT Menu 2 after live q1 click"));
        runner.addPreAndRender(
                "complete-mka-through-q10",
                (a, _, _) -> {
                    for (int q : List.of(2, 3, 7, 10)) {
                        assertApplied(a.session(), new GameCommand.ChooseLocalQuestion(q));
                        assertApplied(a.session(), new GameCommand.AcknowledgeLocalReply());
                    }
                },
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).economy().spaceLocal().pendingOffer() instanceof PendingOfferView.None
                                && active(a).economy().spaceLocal().hasFlag(SpaceLocalFlag.MKA_CONTACT_DISCLOSED),
                        "Expected MKA_CONTACT exit after q10 with mka-contact-disclosed"));
        runner.addClick(
                "click-bounty-booth-menu1",
                SmokeStepRunner.scenePoint(BAR_BOUNTY_X, BAR_BOUNTY_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).economy().spaceLocal().pendingOffer() instanceof PendingOfferView.Active offer
                                && offer.actor() == LocalActor.BOUNTY_HUNTER
                                && offer.menuIndex() == 1,
                        "Expected live BAR_BOUNTY click to open BOUNTY_HUNTER menu 1"));
        runner.addPreAndRender(
                "advance-bounty-menu1",
                (a, _, _) -> {
                    assertApplied(a.session(), new GameCommand.ChooseLocalQuestion(1));
                    assertApplied(a.session(), new GameCommand.AcknowledgeLocalReply());
                },
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).economy().spaceLocal().pendingOffer() instanceof PendingOfferView.None,
                        "Expected BOUNTY_HUNTER menu 1 exit"));
        runner.addClick(
                "click-bounty-booth-menu2",
                SmokeStepRunner.scenePoint(BAR_BOUNTY_X, BAR_BOUNTY_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).economy().spaceLocal().pendingOffer() instanceof PendingOfferView.Active offer
                                && offer.actor() == LocalActor.BOUNTY_HUNTER
                                && offer.menuIndex() == 2,
                        "Expected live BAR_BOUNTY click to open BOUNTY_HUNTER menu 2"));
        runner.addPreAndRender(
                "advance-bounty-menu2",
                (a, _, _) -> {
                    for (int q : List.of(2, 3, 5)) {
                        assertApplied(a.session(), new GameCommand.ChooseLocalQuestion(q));
                        assertApplied(a.session(), new GameCommand.AcknowledgeLocalReply());
                    }
                },
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).economy().spaceLocal().pendingOffer() instanceof PendingOfferView.None,
                        "Expected BOUNTY_HUNTER menu 2/4/5 exit"));
        runner.addClick(
                "click-bounty-booth-menu3",
                SmokeStepRunner.scenePoint(BAR_BOUNTY_X, BAR_BOUNTY_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).economy().spaceLocal().pendingOffer() instanceof PendingOfferView.Active offer
                                && offer.actor() == LocalActor.BOUNTY_HUNTER
                                && offer.menuIndex() == 3,
                        "Expected live BAR_BOUNTY click to open BOUNTY_HUNTER menu 3"));
        runner.addPreAndRender(
                "complete-bounty-contract",
                (a, _, _) -> {
                    assertApplied(a.session(), new GameCommand.ChooseLocalQuestion(6));
                    assertApplied(a.session(), new GameCommand.AcknowledgeLocalReply());
                },
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).economy().spaceLocal().activeJobs().stream()
                                .anyMatch(j -> j.actor() == LocalActor.BOUNTY_HUNTER),
                        "Expected active BOUNTY_HUNTER job while patron hidden in SPACE_LOCAL"));
        runner.addPreAndRender(
                "advance-to-bounty-returned-modal",
                (a, _, _) -> {
                    assertApplied(a.session(), new GameCommand.ReturnToCommandRoom());
                    advanceHoursUntilPaused(
                            a.session(),
                            250,
                            () -> active(a).pendingNotice() instanceof PendingNoticeView.LocalJobReturned ret
                                    && "BOUNTY_RETURNED".equals(ret.kind()));
                },
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            active(a).pendingNotice() instanceof PendingNoticeView.LocalJobReturned ret
                                    && "BOUNTY_RETURNED".equals(ret.kind()),
                            "Expected BOUNTY_RETURNED modal");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "09-bounty-returned-line41");
                });
        runner.addClick(
                "ack-bounty-returned-line41",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).pendingNotice() instanceof PendingNoticeView.None
                                && active(a).economy().messages().stream()
                                        .anyMatch(e ->
                                                "MESSAGE_LINE".equals(e.kind()) && "earthling".equals(e.subjectId())),
                        "Expected BOUNTY_RETURNED ACK logged in Message Log"));

        runner.addPreAndRender(
                "arm-sol-info40-and-late-kit",
                (a, _, _) -> armSolAndEnergyShieldVerifySave(a.session(), storage, catalogue),
                null);
        runner.addKeyJustPressed(
                "open-sol-starmap",
                Input.Keys.F3,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.STAR_MAP, "Expected STAR_MAP"));
        runner.addClick(
                "select-sun-tab",
                SmokeStepRunner.scenePoint(SYSTEM_TAB_X, SUN_TAB_Y),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    var placements = StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                            a.session().catalogue(), active(a), a.uiState().survey());
                    SmokeStepRunner.require(
                            "sun".equals(a.uiState().survey().starMapSystemId()) && placements.size() == 8,
                            "Expected Sol Star Map NAPR8 with 8 planets");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "10-sol-napr8-8planets");
                });
        runner.addPreAndRender(
                "open-earth-info40",
                (a, _, _) -> {
                    a.uiState().survey().setStarMapZoomedBodyId(EARTH);
                    a.uiState().survey().setStarMapSelectedFleetIdx(1);
                    ToolbarSlots earthToolbar = DesktopToolbarResolver.resolveSurveyToolbar(
                            catalogue, active(a), a.session().projection().activeScreen(), a.uiState());
                    SmokeStepRunner.require(
                            earthToolbar.contains(ToolbarCommand.GROUND_WAR),
                            "Expected Ground War enabled on zoomed Earth at info 40");
                    a.uiState().survey().setStarMapZoomedBodyId("");
                    assertApplied(a.session(), new GameCommand.SelectBody(EARTH));
                    assertApplied(a.session(), new GameCommand.OpenColonyInfo());
                },
                (a, _, _, fbw, fbh) ->
                        runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "11-earth-info40-faj12"));
        runner.addPreAndRender(
                "verify-infobuy-cruiser-v33",
                (a, _, _) -> {
                    assertApplied(a.session(), new GameCommand.OpenInfoBuy());
                    List<ManufacturingEntryView> unlocked =
                            SurveyUiState.unlockedEntries(active(a).economy());
                    int cruiserIdx = -1;
                    for (int i = 0; i < unlocked.size(); i++) {
                        if ("cruiser".equals(unlocked.get(i).recipeId())) {
                            cruiserIdx = i;
                        }
                        SmokeStepRunner.require(
                                !"mental-radar".equals(unlocked.get(i).recipeId())
                                        && !"energy-shield"
                                                .equals(unlocked.get(i).recipeId()),
                                "Expected non-manufactured late techs excluded from Info-Buy");
                    }
                    SmokeStepRunner.require(cruiserIdx >= 0, "Expected Cruiser in Info-Buy");
                    a.uiState().survey().setInfoBuySelectedIndex(cruiserIdx, unlocked.size());
                },
                (a, _, _, fbw, fbh) ->
                        runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "12-infobuy-cruiser-v33"));
        runner.addPreAndRender(
                "build-energy-shield-rank3",
                (a, _, _) -> {
                    assertApplied(a.session(), new GameCommand.SelectBody(HOME));
                    assertApplied(a.session(), new GameCommand.OpenColonySurface());
                    placeEnergyShieldOnOpenLand(a.session());
                    advanceHoursUntilPaused(
                            a.session(),
                            200,
                            () -> active(a).economy().facilities().stream()
                                    .anyMatch(f -> HOME.equals(f.bodyId())
                                            && "energy-shield".equals(f.typeId())
                                            && f.remainingWork() == 0));
                    a.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("energy-shield"));
                    a.uiState().setSurfaceMode(DesktopUiState.SurfaceMode.CATALOGUE_INFO);
                },
                (a, _, _, fbw, fbh) ->
                        runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "13-energy-shield-epulet20"));

        // 6. Clean exit through EXITED and verify GPU texture disposal / log hygiene.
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
        SmokeTestHarness.verifyPresenterClosed(app, "RigelToEarth");
        SmokeStepRunner.require(
                app.session().projection().activeScreen() == NavigationScreen.EXITED,
                "RigelToEarthDesktopSmokeTest expected EXITED");
        System.out.println("RIGEL_TO_EARTH_DESKTOP_FRAMES " + runner.summarySuffix());
    }

    private static void armRigel1WreckSave(PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(session, storage, catalogue, "smoke-stage6-rigel1", fx -> {
            fx.credits(900_000L)
                    .storyGrade(6)
                    .editStoryClocks(sc -> sc.toBuilder()
                            .jaanosianMeeting1Done(true)
                            .jaanosianMeeting2Done(true)
                            .jaanosianSosDone(true)
                            .jaanosianFallDone(true)
                            .morgrulAttack1Done(true)
                            .morgrulAttack2Done(true)
                            .deviceRevealed(true)
                            .firstJumpSeen(true)
                            .morgrulAttack3Done(true)
                            .morgrulWave3FollowUpDone(true)
                            .driftingShipDone(true)
                            .kallFirstClockDone(true)
                            .kallReinforcementSent(true)
                            .kallTurnDone(true)
                            .kallJointAttackDone(true)
                            .firstBattleWon(true)
                            .morgrulAttack3Won(true)
                            .phelonianTalkDone(true)
                            .morgrulBeaten(true)
                            .antaresWarned(true)
                            .antaresDestroyed(true)
                            .leagueFirstAttackDone(true)
                            .build())
                    .setFactionRelation("eran", "", true, FactionRelation.ALLIED)
                    .setFactionRelation("druedian", "", false, FactionRelation.ELIMINATED)
                    .setFactionRelation("hirachi", "", false, FactionRelation.ELIMINATED)
                    .setFactionRelation("lisonian", "", false, FactionRelation.ELIMINATED)
                    .setFactionRelation("undorling", LYRAE_3, true, FactionRelation.ALLIED)
                    .setFactionRelation("syonian", RIGEL_2, true, FactionRelation.UNCONTACTED)
                    .setFactionRelation("earthling", EARTH, true, FactionRelation.UNCONTACTED);
            for (String s : List.of("amnesty", "phoenix", "mirach", "antares", "orionis", "lyrae", "rigel")) {
                fx.setSystemKnowledge(s, SystemKnowledge.EXPLORED);
            }
            fx.setSystemKnowledge("sun", SystemKnowledge.HIDDEN)
                    .setPlanetKnowledge(RIGEL_1, PlanetKnowledge.EXPLORED)
                    .setPlanetKnowledge(RIGEL_2, PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR)
                    .markBodyKnown(ORIONIS_3, 60)
                    .markBodyKnown(LYRAE_3, 60)
                    .markBodyKnown("lyrae.p5", 60)
                    .markBodyKnown("lyrae.p7", 60)
                    .markBodyKnown(RIGEL_1, 10)
                    .removeHoldingsInSystem("antares");
            for (String body : List.of(
                    ORIONIS_3,
                    "lyrae.p5",
                    "lyrae.p7",
                    "orionis.p1.m2",
                    "orionis.p2",
                    "orionis.p2.m1",
                    "lyrae.p3.m1",
                    "lyrae.p5.m3")) {
                fx.setPlayerHolding(body, false);
            }
            fx.setForeignHolding(LYRAE_3, "undorling", true)
                    .setForeignHolding("lyrae.p4", "undorling", false)
                    .setForeignHolding(RIGEL_2, "syonian", true)
                    .clearColoniesInSystem("antares")
                    .removeDeploymentsInSystem("antares")
                    .retainGarrisonsOnlyForForeignHoldings()
                    .removeForeignForcesInSystem("antares")
                    .removeForeignForcesForFaction("hirachi")
                    .removeForeignForcesForFaction("druedian")
                    .removeForeignForcesForFaction("lisonian")
                    .removeForeignForcesForFactionExceptAt("undorling", LYRAE_3)
                    .markInventionsDone(List.of(
                            "hyperspace-drive",
                            "hunter",
                            "starfighter",
                            "destroyer",
                            "trooper",
                            "battle-tank",
                            "aircraft",
                            "laser-cannon",
                            "twin-laser-gun",
                            "missile",
                            "spy-satellite",
                            "cruiser",
                            "space-station",
                            "satellite"))
                    .appointRole(StaffRole.DEVELOPER, "klaatoo", 40)
                    .appointRole(StaffRole.BUILDER, "william-forbs", 40)
                    .appointRole(StaffRole.PILOT, "julie-anne-roxford", 40)
                    .appointRole(StaffRole.FIGHTER, "mach", 40)
                    .currentSkills(new DisciplineLevels(10, 10, 10, 10))
                    .clearPlayerFleets()
                    .upsertArmyFleet(
                            "1",
                            "Strike",
                            FleetStatus.ORBITING,
                            RIGEL_1,
                            0,
                            Map.of(
                                    UnitClass.HUNTER, 2,
                                    UnitClass.STARFIGHTER, 20,
                                    UnitClass.DESTROYER, 4,
                                    UnitClass.CRUISER, 4,
                                    UnitClass.TROOPER, 25,
                                    UnitClass.BATTLE_TANK, 10))
                    .unlockAllFleetAccess(1L, "1")
                    .activeFleetListMode(FleetListMode.MOBILE);
        });
    }

    private static void armEarthArrivalReady(PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(
                session,
                storage,
                catalogue,
                "smoke-earth-arrival",
                fx -> fx.credits(900_000L).updateFleetPosition("1", FleetStatus.ORBITING, RIGEL_2));
    }

    private static void armSolAndEnergyShieldVerifySave(
            PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(session, storage, catalogue, "smoke-sol-shield", fx -> {
            fx.credits(1_200_000L).setSystemKnowledge("sun", SystemKnowledge.EXPLORED);
            for (int n = 1; n <= 8; n++) {
                fx.setPlanetKnowledge("sun.p" + n, PlanetKnowledge.EXPLORED);
            }
            fx.markBodyKnown(EARTH, 40)
                    .markInventionsDone(
                            List.of("cruiser", "plasma-gun", "missile-launcher", "mental-radar", "energy-shield"))
                    .appointRole(StaffRole.BUILDER, "william-forbs", 40);
        });
    }

    private static void advanceHoursUntilPaused(PlaySession session, int maxHours, BooleanSupplier matchNotice) {
        for (int h = 0; h < maxHours && !matchNotice.getAsBoolean(); h++) {
            PendingNoticeView notice = active(session).pendingNotice();
            if (!(notice instanceof PendingNoticeView.None)) {
                acknowledgeCurrentNotice(session, notice);
                continue;
            }
            advanceHour(session);
        }
        SmokeStepRunner.require(matchNotice.getAsBoolean(), "Target notice did not appear within " + maxHours + "h");
    }

    private static void advanceHoursHandlingNotices(PlaySession session, int maxHours, BooleanSupplier done) {
        for (int h = 0;
                h < maxHours
                        && (!done.getAsBoolean()
                                || !(active(session).pendingNotice() instanceof PendingNoticeView.None));
                h++) {
            PendingNoticeView notice = active(session).pendingNotice();
            if (!(notice instanceof PendingNoticeView.None)) {
                acknowledgeCurrentNotice(session, notice);
                continue;
            }
            advanceHour(session);
            PendingNoticeView post = active(session).pendingNotice();
            if (!(post instanceof PendingNoticeView.None)) {
                acknowledgeCurrentNotice(session, post);
            }
        }
        SmokeStepRunner.require(done.getAsBoolean(), "Condition not satisfied within " + maxHours + "h");
    }

    private static void advanceHour(PlaySession session) {
        assertApplied(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
    }

    private static void acknowledgeCurrentNotice(PlaySession session, PendingNoticeView notice) {
        if (notice instanceof PendingNoticeView.DiscoveryPrompt dp) {
            assertApplied(session, new GameCommand.AcknowledgeDiscoveryNaming(dp.noticeId(), dp.currentName()));
            return;
        }
        String id = DesktopInputSupport.noticeIdOf(notice);
        if (!id.isEmpty()) {
            assertApplied(session, new GameCommand.AcknowledgeNotice(id));
        }
    }

    private static void placeEnergyShieldOnOpenLand(PlaySession session) {
        for (int r = 1; r <= 20 - 2; r++) {
            for (int c = 1; c <= 40 - 4; c++) {
                boolean overlaps = false;
                for (FacilityView fac : active(session).economy().facilities()) {
                    if (!HOME.equals(fac.bodyId())) {
                        continue;
                    }
                    var fp = SurfaceBuildingTiles.forFacility(fac.typeId());
                    if (c < fac.column() + fp.columns()
                            && c + 4 > fac.column()
                            && r < fac.row() + fp.rows()
                            && r + 2 > fac.row()) {
                        overlaps = true;
                        break;
                    }
                }
                if (overlaps) {
                    continue;
                }
                CommandOutcome outcome = session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.PlaceFacility("energy-shield", HOME, c, r, false)));
                if (outcome.status() == CommandStatus.APPLIED) {
                    return;
                }
            }
        }
        throw new IllegalStateException("No clear buildable 4x2 terrain slot found on homeworld");
    }

    private static CampaignView.Active active(DesktopApplication app) {
        return active(app.session());
    }

    private static CampaignView.Active active(PlaySession session) {
        return (CampaignView.Active) session.projection().campaign();
    }

    private static PlayerFleetView findFleet(CampaignView.Active active, String fleetId) {
        return active.economy().fleets().playerFleets().stream()
                .filter(f -> fleetId.equals(f.id()))
                .findFirst()
                .orElseThrow();
    }

    private static ResearchProjectView findProject(CampaignView.Active active, String inventionId) {
        return active.economy().research().projects().stream()
                .filter(p -> inventionId.equals(p.inventionId()))
                .findFirst()
                .orElseThrow();
    }

    private static KnownBodyView findKnownBody(CampaignView.Active active, String bodyId) {
        return active.knownBodies().stream()
                .filter(b -> bodyId.equals(b.bodyId()))
                .findFirst()
                .orElseThrow();
    }

    private static int toolbarSlotX(int oneBasedSlot) {
        return ((oneBasedSlot - 1) * 48) + 20;
    }

    private static void assertApplied(PlaySession session, GameCommand command) {
        CommandOutcome outcome =
                session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, command));
        SmokeStepRunner.require(
                outcome.status() == CommandStatus.APPLIED, "Expected APPLIED for " + command + ", got " + outcome);
    }

    private static SmokeStepRunner.CursorLocator locateQuestionRow(boolean alienTalk, int targetQuestionCode) {
        return (app, lw, lh) -> {
            int matchedRow = -1;
            for (int r = 1; r <= 7; r++) {
                int code = alienTalk
                        ? DiplomacyAndLocalInput.wrappedAlienTalkQuestionLineAtRow(
                                app, app.session().projection(), r)
                        : DiplomacyAndLocalInput.wrappedBarQuestionIdAtRow(
                                app, app.session().projection(), r);
                if (code == targetQuestionCode) {
                    matchedRow = r;
                    break;
                }
            }
            SmokeStepRunner.require(matchedRow > 0, "Expected question row for code " + targetQuestionCode);
            int sy = 134 + ((matchedRow - 1) * 9) + 4;
            var vp = OriginalCanvasPresenter.logicalViewport(lw, lh).sceneToViewport(40.5, sy + 0.5);
            return new double[] {vp.x(), vp.y()};
        };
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
}
