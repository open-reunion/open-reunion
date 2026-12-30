package org.openreunion.desktop;

import com.badlogic.gdx.Input;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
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
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.persistence.SettledInteraction;
import org.openreunion.persistence.StoryClockState;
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
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.screen.colony.ColonyScreenHotspots;

/**
 * End-to-end Wayland desktop smoke exercising the Jaanosian distress arc: StoryMessageLine(10) with "attentio" SFX,
 * pre-talk rolling autosave capture on Slot 0, Talk 4 (ALIEN2, SZEK2, SAJAT1, ANIM/TALK.SPD, KERDES4.AT, VALASZ4.AT),
 * in-interaction Disk continuity & Escape isolation, and q5 military grants (Hunter, Laser Cannon, Army group kind).
 */
class DistressAndAnswerDesktopSmokeTest {
    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Distress call and answer diplomacy dialogue sequence renders and settles cleanly")
    void runSmoke() throws IOException {
        Path mediaDir = OriginalMediaAssumptions.assumeFloppyDir();
        Path logsDir = tempDir.resolve("logs");
        SmokeTestHarness.withIsolatedLogs(logsDir, () -> runScenario(mediaDir, tempDir));
        SmokeTestHarness.verifyCleanLog(logsDir, "DistressAndAnswer");
    }

    private static void runScenario(Path media, Path scratch) throws IOException {
        Path captureDir = SmokeTestHarness.captureSubdir("distress-and-answer");
        var runner = new SmokeStepRunner(captureDir);
        Path savesDir = scratch.resolve("saves");
        var prefStore = PreferencesPersistence.forFile(scratch.resolve("config/preferences.json"));

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        NewGameSeed seed = seedForDistress(catalogue);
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
                        a.uiState().heroConfirmationSplash() == null, "Expected splash dismissed"));

        // 2. Arm distress timer (jaanosianSosTimer == 1) with Trade access unlocked and Communicator DONE -> advance 1h
        // -> StoryMessageLine(10) + "attentio" SFX.
        runner.addPreAndRender(
                "trigger-distress-message-line10",
                (a, _, _) -> {
                    armDistressClockAndReload(a.session(), storage, catalogue);
                    a.audioController().clearSfxHistoryForTesting();
                    advanceOneHourWaitNoAck(a.session());
                    SmokeStepRunner.require(
                            active(a).pendingNotice() instanceof PendingNoticeView.StoryMessageLine line
                                    && line.lineNumber() == 10,
                            "Expected StoryMessageLine(10) on Jaanosian distress hour");
                },
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("attentio"),
                            "Expected attentio SFX on StoryMessageLine(10)");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "01-distress-message-line10");
                });

        // 3. Dismiss line 10 -> opens Talk 4 immediately, writes pre-talk HOUR_READY rolling autosave to Slot 0,
        // and starts ANIM/TALK.SPD.
        runner.addClick(
                "dismiss-line10-enter-talk4",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.ALIEN_TALK,
                            "Expected ALIEN_TALK after acknowledging distress notice");
                    SmokeStepRunner.require(
                            active(a).economy().diplomacy().interaction()
                                            instanceof ActiveInteractionView.AlienTalk talk
                                    && talk.talkId() == 4
                                    && talk.menuNumber() == 1,
                            "Expected Talk 4 menu 1");
                    SmokeStepRunner.require(
                            a.audioController().activeMusicPath().contains("ANIM/TALK.SPD"),
                            "Expected ANIM/TALK.SPD active on Talk 4");
                    SaveStorage.LoadResult rolling = storage.read(new SaveSlot.RollingSlot(), catalogue);
                    SmokeStepRunner.require(
                            rolling instanceof SaveStorage.LoadResult.Loaded loaded
                                    && loaded.snapshot().continuation() == ContinuationKind.HOUR_READY
                                    && !loaded.snapshot()
                                            .strategic()
                                            .economy()
                                            .storyClocks()
                                            .jaanosianSosDone()
                                    && loaded.snapshot()
                                                    .strategic()
                                                    .economy()
                                                    .storyClocks()
                                                    .jaanosianSosTimer()
                                            == 1,
                            "Expected pre-talk HOUR_READY rolling autosave in Slot 0");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "02-talk4-menu1");
                });

        // 4. Open in-interaction Disk: sees rolling Autosave on row 13, Escape from SAVE stays on Disk, return keeps
        // Talk 4 & ANIM/TALK.SPD continuous.
        runner.addClick(
                "talk4-open-suspended-disk",
                SmokeStepRunner.scenePoint(20, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.CAMPAIGN_DISK,
                            "Expected suspended CAMPAIGN_DISK");
                    SmokeStepRunner.require(
                            DesktopToolbarResolver.activeToolbar(
                                            a.session().catalogue(), a.session().projection(), a.uiState())
                                    .equals(ColonyScreenHotspots.diskToolbar(true, true)),
                            "Expected in-interaction Disk toolbar");
                    SmokeStepRunner.require(
                            a.audioController().activeMusicPath().contains("ANIM/TALK.SPD"),
                            "Expected ANIM/TALK.SPD uninterrupted across Disk");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "03-talk4-suspended-disk");
                });
        runner.addClick(
                "disk-open-save",
                SmokeStepRunner.scenePoint(120, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().inlineEditorKind() == DesktopUiState.InlineEditorKind.DISK_SAVE_NAME,
                        "Expected inline SAVE editor"));
        runner.addKeyJustPressed(
                "disk-escape-stays-on-disk",
                Input.Keys.ESCAPE,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().inlineEditorKind() == DesktopUiState.InlineEditorKind.NONE
                                && a.session().projection().activeScreen() == NavigationScreen.CAMPAIGN_DISK,
                        "Expected Escape from SAVE to remain on CAMPAIGN_DISK"));
        runner.addClick(
                "disk-return-to-talk4",
                SmokeStepRunner.scenePoint(20, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.ALIEN_TALK,
                            "Expected return to Talk 4");
                    SmokeStepRunner.require(
                            a.audioController().activeMusicPath().contains("ANIM/TALK.SPD"),
                            "Expected ANIM/TALK.SPD uninterrupted");
                });

        // 5. Walk q1 -> q3 -> q5 via UI pointer clicks, capturing reply typewriter frame and verifying Hunter, Laser
        // Cannon, and Army unlocks before exiting cleanly to COMMAND_ROOM.
        for (int q : List.of(1, 3, 5)) {
            addCachedClick(runner, "talk4-answer-q" + q, locateAlienTalkQuestion(q), Input.Buttons.LEFT, null);
            runner.addWaitUntil("talk4-typewriter-q" + q, 20, a -> a.uiState().isTypewriterTyping(), null);
            runner.addClick(
                    "talk4-finish-q" + q,
                    SmokeStepRunner.scenePoint(80, 160),
                    Input.Buttons.LEFT,
                    false,
                    (a, _, _, fbw, fbh) -> {
                        if (q == 5) {
                            SmokeStepRunner.require(
                                    knowledgeOf(active(a), "hunter") == ResearchKnowledge.DONE, "Expected hunter DONE");
                            SmokeStepRunner.require(
                                    knowledgeOf(active(a), "laser-cannon") == ResearchKnowledge.DONE,
                                    "Expected laser-cannon DONE");
                            SmokeStepRunner.require(
                                    active(a)
                                            .economy()
                                            .fleets()
                                            .groupKindPermissions()
                                            .equals(List.of(true, true, false, false)),
                                    "Expected Army group permission unlocked alongside Trade");
                            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "04-talk4-q5-reply");
                        }
                    });
            runner.addClick("talk4-ack-q" + q, SmokeStepRunner.scenePoint(80, 160), Input.Buttons.LEFT, false, null);
        }

        // 6. Open NEW_FLEET_GROUP and verify Army group kind renders and cycles, then return and Escape exit.
        runner.addPreAndRender(
                "open-new-fleet-army-check",
                (a, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                            "Expected COMMAND_ROOM after Talk 4 completion");
                    assertApplied(a.session(), new GameCommand.HireCandidate("bruce-jordan"));
                    assertApplied(a.session(), new GameCommand.OpenShipInfo());
                    assertApplied(a.session(), new GameCommand.OpenNewFleetEditor());
                },
                (a, _, _, fbw, fbh) -> {
                    var admitted = a.session().admittedMediaSet().orElseThrow();
                    CharsetGlyphSheet charset = a.mediaRoles().readCharsetSheet(admitted);
                    assertTextDrawn(a.presenter().canvas(), charset, 135, 119, "Army", 0xFC);
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "05-army-group-unlocked");
                });
        runner.addClick(
                "new-fleet-cancel",
                SmokeStepRunner.scenePoint(68, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.SHIP_INFO,
                        "Expected Abort click to cancel New Fleet Group back to SHIP_INFO"));
        runner.addClick(
                "ship-info-back-to-command-room",
                SmokeStepRunner.scenePoint(20, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM before Escape exit"));
        runner.addKeyJustPressed(
                "distress-escape-exit",
                Input.Keys.ESCAPE,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.EXITED,
                        "Expected EXITED on Escape from Command Room"));

        runner.run(app, () -> WindowPreferences.DEFAULTS);
        SmokeTestHarness.verifyPresenterClosed(app, "DistressAndAnswer");
        SmokeStepRunner.require(
                app.session().projection().activeScreen() == NavigationScreen.EXITED,
                "DistressAndAnswerDesktopSmokeTest expected EXITED");
        System.out.println("DISTRESS_AND_ANSWER_DESKTOP_FRAMES " + runner.summarySuffix());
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

    private static void armDistressClockAndReload(
            PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        assertApplied(session, new GameCommand.OpenCampaignDisk());
        assertApplied(session, new GameCommand.RequestSave(1, "distress-base"));
        CampaignSnapshot base =
                ((SaveStorage.LoadResult.Loaded) storage.read(new SaveSlot.ManualSlot(1), catalogue)).snapshot();
        var baseEco = base.strategic().economy();
        var systems = new LinkedHashMap<>(base.universe().systems());
        var phoenixId = base.universe().systems().keySet().stream()
                .filter(s -> "phoenix".equals(s.value()))
                .findFirst()
                .orElseThrow();
        systems.put(phoenixId, SystemKnowledge.EXPLORED);
        var universe = new CampaignSnapshot.UniverseKnowledge(
                base.universe().names(),
                systems,
                base.universe().planets(),
                base.universe().bodies());
        var eco = baseEco.toBuilder()
                .interaction(new SettledInteraction.None())
                .selectedStarMapSystemId("amnesty")
                .starterTasks(List.of())
                .treasuryCarry(baseEco.treasuryCarry())
                .remoteOres(baseEco.remoteOres())
                .storageAlertState(baseEco.storageAlertState())
                .colonyDetails(baseEco.colonyDetails())
                .personnel(baseEco.personnel())
                .spaceLocal(baseEco.spaceLocal())
                .selectedBody(baseEco.selectedBody())
                .activeResearchId(baseEco.activeResearchId())
                .satelliteTheftDone(baseEco.satelliteTheftDone())
                .satelliteTheftTimer(baseEco.satelliteTheftTimer())
                .reconDetails(baseEco.reconDetails())
                .messages(baseEco.messages())
                .activeFleetListMode(baseEco.activeFleetListMode())
                .selectedMobileFleetId(baseEco.selectedMobileFleetId())
                .selectedPlanetForceId(baseEco.selectedPlanetForceId())
                .storyClocks(StoryClockState.builder()
                        .jaanosianMeeting1Done(true)
                        .jaanosianMeeting2Done(true)
                        .jaanosianSosTimer(1)
                        .jaanosianFallTimer(300)
                        .deviceRevealed(true)
                        .build())
                .build();
        CampaignSnapshot armed = new CampaignSnapshot(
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
                base.inventions(),
                base.noticeAllocatorLastSequence(),
                new StrategicState(
                        base.strategic().politics(),
                        base.strategic().forces().unlockGroupAccess(true, List.of(1)),
                        base.strategic().records(),
                        eco));
        storage.write(new SaveSlot.ManualSlot(4), SaveKind.MANUAL, armed);
        assertApplied(session, new GameCommand.OpenCampaignDisk());
        assertApplied(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(4)));
    }

    private static NewGameSeed seedForDistress(DefinitionCatalogue catalogue) throws IOException {
        String raw;
        try (InputStream in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            SmokeStepRunner.require(in != null, "Missing standard.json");
            raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        String patched = replaceRequired(
                raw, "\"amnesty\\.p7\": \"discoverable-observatory\",", "\"amnesty.p7\": \"explored\",");
        patched = replaceRequired(patched, "(\"id\": \"communicator\",\\s*\"knowledge\": \")unknown\"", "$1done\"");
        patched = replaceRequired(
                patched,
                "(\"id\": \"jaanosian\",\\s*\"currentHome\": \"amnesty\\.p7\",\\s*\"alive\": true,\\s*\"relation\":)\\s*\"uncontacted\",",
                "$1 \"neutral\",");
        return NewGameSeedLoader.decode(patched.getBytes(StandardCharsets.UTF_8), catalogue);
    }

    private static String replaceRequired(String input, String regex, String replacement) {
        String out = input.replaceFirst(regex, replacement);
        SmokeStepRunner.require(!out.equals(input), "Seed JSON regex did not match: " + regex);
        return out;
    }

    private static ResearchKnowledge knowledgeOf(CampaignView.Active active, String inventionId) {
        return active.economy().research().projects().stream()
                .filter(p -> inventionId.equals(p.inventionId()))
                .findFirst()
                .orElseThrow()
                .knowledge();
    }

    private static CampaignView.Active active(DesktopApplication app) {
        return active(app.session());
    }

    private static CampaignView.Active active(PlaySession session) {
        return (CampaignView.Active) session.projection().campaign();
    }

    private static void assertApplied(PlaySession session, GameCommand command) {
        CommandOutcome out =
                session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, command));
        SmokeStepRunner.require(
                out.status() == CommandStatus.APPLIED, "Expected APPLIED for " + command + ", got " + out.detail());
    }

    private static void advanceOneHourWaitNoAck(PlaySession session) {
        int before = active(session).elapsedHours();
        assertApplied(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        for (int i = 0; i < 120 && active(session).elapsedHours() == before; i++) {
            if (!(active(session).pendingNotice() instanceof PendingNoticeView.None)) {
                return;
            }
            assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        }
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
}
