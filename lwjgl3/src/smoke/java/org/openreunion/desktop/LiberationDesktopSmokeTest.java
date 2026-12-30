package org.openreunion.desktop;

import com.badlogic.gdx.Input;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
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
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.MediaRejection;
import org.openreunion.media.admission.MediaRejectionReason;
import org.openreunion.media.asset.CutsceneMusicAsset;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.model.StaffRole;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.preferences.MusicFormat;
import org.openreunion.preferences.WindowPreferences;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.MediaStateProjection;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.TerminalOutcome;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.testing.bundled.BundledCampaignFixtures;
import org.openreunion.time.OpportunityGate.Phase;

/**
 * End-to-end Wayland desktop smoke verifying Earth liberation and the complete Descriptor 36 Victory sequence under the
 * loaded {@code playable-complete} media manifest across local editions: Earth orbital/ground assault ->
 * {@code FACTION_ELIMINATED} alert -> settled {@code EARTH_LIBERATED} outcome -> runtime missing-ending-role recovery
 * preserving terminal state -> full-screen fades, clamped 16-frame {@code ANIM1}, white-flash {@code RETURN}, 800-line
 * {@code CR1..CR3} scroll, ignored input/suppressed chrome, {@code ENDSEQ.MOD} playback under {@link MusicFormat#FM},
 * and clean {@code EXITED} shutdown.
 */
class LiberationDesktopSmokeTest {
    private static final String HOME = "amnesty.p5";
    private static final String EARTH = "sun.p3";

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Earth liberation ending, missing ENDSEQ recovery warning, and Victory credits pass")
    void runSmoke() throws IOException {
        Path mediaDir = OriginalMediaAssumptions.assumeFloppyDir();
        Path logsDir = tempDir.resolve("logs");
        Path mediaCopy = SmokeTestHarness.copyAdmittedMedia(mediaDir, tempDir.resolve("media"));
        SmokeTestHarness.withIsolatedLogs(logsDir, () -> runScenario(mediaCopy, mediaDir, tempDir));
        SmokeTestHarness.verifyExpectedRecoveryLog(
                logsDir, "Liberation", "Runtime media verification failed for audio.music", 1);
    }

    private static void runScenario(Path media, Path completeMedia, Path scratch) throws IOException {
        SmokeStepRunner.require(
                DesktopLauncher.loadProductionRecipe().equals(MediaManifestLoader.loadDefault()),
                "Expected DesktopLauncher.loadProductionRecipe() == MediaManifestLoader.loadDefault()");
        Path captureDir = SmokeTestHarness.captureSubdir("liberation");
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
        prefs = prefs.withAudio(prefs.audio().withMusicFormat(MusicFormat.FM));
        prefStore.save(prefs);
        verifyOrganicMissingEndingDetection(catalogue, media, scratch.resolve("organic-recovery"), improvements);
        SaveStorage storage = new FileSaveStorage(savesDir);
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                SmokeStepRunner.readSmokeSeed(),
                storage);
        var app = DesktopApplication.forTesting(session, prefs, prefStore);

        final int[] settledEarthPopulation = new int[1];

        // 1. Enter campaign cleanly via Entry Menu -> New Game Setup -> Hero 1 -> Command Room.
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

        // 2. Patch Stage 6 save -> liberate Earth -> stop on FACTION_ELIMINATED CampaignAlert notice before closing.
        runner.addPreAndRender(
                "liberate-earth-to-alert",
                (a, _, _) -> armAndWinEarthLiberationToAlert(a.session(), storage, catalogue),
                (a, _, _, fbw, fbh) -> {
                    PendingNoticeView notice = active(a).pendingNotice();
                    SmokeStepRunner.require(
                            notice instanceof PendingNoticeView.CampaignAlert alert
                                    && "FACTION_ELIMINATED".equals(alert.kind())
                                    && "earthling".equals(alert.factionId())
                                    && EARTH.equals(alert.targetId()),
                            "Expected FACTION_ELIMINATED CampaignAlert for earthling at Earth, got " + notice);
                    SmokeStepRunner.require(
                            !active(a).economy().body(EARTH).orElseThrow().ownedByPlayer(),
                            "Expected Earth ownership deferred until alert acknowledgement");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "01-ground-victory-alert");
                });

        // 3. Acknowledge FACTION_ELIMINATED into settled VICTORY_ENDING, delete VICTORY/ENDSEQ.MOD on disk, report
        // runtime missing-role failure -> MEDIA_BOOTSTRAP -> failed RetryMedia -> blocked strategic actions.
        runner.addPreAndRender(
                "acknowledge-missing-endseq-recovery",
                (a, _, _) -> {
                    String noticeId = DesktopInputSupport.noticeIdOf(active(a).pendingNotice());
                    CommandOutcome out = a.dispatchFromUi(new GameCommand.AcknowledgeNotice(noticeId));
                    SmokeStepRunner.require(
                            out.status() == CommandStatus.APPLIED,
                            "Expected APPLIED for AcknowledgeNotice, got " + out);
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.VICTORY_ENDING,
                            "Expected VICTORY_ENDING after acknowledging FACTION_ELIMINATED");
                    SmokeStepRunner.require(
                            active(a)
                                    .economy()
                                    .terminalOutcome()
                                    .equals(new TerminalOutcome.Victory("EARTH_LIBERATED")),
                            "Expected settled EARTH_LIBERATED on VICTORY_ENDING");
                    var settledEarth = active(a).economy().body(EARTH).orElseThrow();
                    SmokeStepRunner.require(
                            settledEarth.ownedByPlayer()
                                    && settledEarth.population() >= 2_000
                                    && settledEarth.population() <= 4_999,
                            "Expected settled Earth population in 2000..4999, got " + settledEarth.population());
                    settledEarthPopulation[0] = settledEarth.population();
                    try {
                        Files.deleteIfExists(media.resolve("VICTORY/ENDSEQ.MOD"));
                    } catch (IOException ex) {
                        throw new UncheckedIOException(ex);
                    }
                    AdmittedMediaSet admittedCopy =
                            a.session().admittedMediaSet().orElseThrow();
                    a.session()
                            .reportMediaFailure(
                                    admittedCopy,
                                    new MediaRejection(
                                            MediaRejectionReason.MISSING_REQUIRED_MEMBER,
                                            "audio.music",
                                            "VICTORY/ENDSEQ.MOD",
                                            admittedCopy.recipeId(),
                                            admittedCopy.recipeRevision(),
                                            "Missing VICTORY/ENDSEQ.MOD on disk"));
                },
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.MEDIA_BOOTSTRAP,
                            "Expected MEDIA_BOOTSTRAP after reporting missing VICTORY/ENDSEQ.MOD");
                    SmokeStepRunner.require(
                            a.session().projection().mediaState() instanceof MediaStateProjection.Rejected rejected
                                    && rejected.rejection().reason() == MediaRejectionReason.MISSING_REQUIRED_MEMBER
                                    && "VICTORY/ENDSEQ.MOD"
                                            .equals(rejected.rejection().relativePath()),
                            "Expected MISSING_REQUIRED_MEMBER rejection for VICTORY/ENDSEQ.MOD, got "
                                    + a.session().projection().mediaState());
                    SmokeStepRunner.require(active(a).storyGrade() == 6, "Expected story grade 6 preserved");
                    SmokeStepRunner.require(
                            active(a)
                                    .economy()
                                    .terminalOutcome()
                                    .equals(new TerminalOutcome.Victory("EARTH_LIBERATED")),
                            "Expected settled EARTH_LIBERATED preserved on MEDIA_BOOTSTRAP");
                    var earth = active(a).economy().body(EARTH).orElseThrow();
                    SmokeStepRunner.require(
                            earth.ownedByPlayer() && earth.population() == settledEarthPopulation[0],
                            "Expected liberated Earth owner and population preserved across recovery");
                    CommandOutcome retryRejected = a.dispatchFromUi(new GameCommand.RetryMedia());
                    SmokeStepRunner.require(
                            retryRejected.status() == CommandStatus.REJECTED
                                    && retryRejected.reason() == RejectionReason.MEDIA_REJECTED,
                            "Expected RetryMedia rejected while VICTORY/ENDSEQ.MOD missing");
                    SmokeStepRunner.require(
                            !a.audioController().isPlayingMusic(), "Expected music stopped on MEDIA_BOOTSTRAP");
                    CommandOutcome strategicRejected = a.session()
                            .gateway()
                            .submit(CommandEnvelope.of(
                                    a.session().sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.AdvanceOpportunity(Phase.WAITING)));
                    SmokeStepRunner.require(
                            strategicRejected.reason() == RejectionReason.WRONG_PHASE,
                            "Expected strategic action blocked during recovery");
                    runner.capturePreCampaignFrame(fbw, fbh, "02-victory-recovery-bootstrap");
                });

        // 4. Reselect intact complete media -> organically enters Descriptor 36 VICTORY_ENDING at TX1 with ENDSEQ.MOD.
        runner.addPreAndRender(
                "reselect-complete-media-recovery",
                (a, _, _) -> {
                    CommandOutcome selected = a.dispatchFromUi(new GameCommand.SelectMediaDirectory(completeMedia));
                    SmokeStepRunner.require(
                            selected.status() == CommandStatus.APPLIED,
                            "Expected complete media reselection applied, got " + selected);
                },
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.VICTORY_ENDING
                                    && a.uiState().victoryStage() == VictoryStage.TX1,
                            "Expected resume onto VICTORY_ENDING at TX1 after recovery");
                    SmokeStepRunner.require(
                            active(a).economy().terminalOutcome().equals(new TerminalOutcome.Victory("EARTH_LIBERATED"))
                                    && active(a)
                                                    .economy()
                                                    .body(EARTH)
                                                    .orElseThrow()
                                                    .population()
                                            == settledEarthPopulation[0],
                            "Expected settled EARTH_LIBERATED preserved across recovery");
                    if (a.audioController().isBackendEnabled()) {
                        SmokeStepRunner.require(
                                a.audioController().isPlayingMusic()
                                        && "endseq".equals(a.audioController().activeTrackKey())
                                        && "VICTORY/ENDSEQ.MOD"
                                                .equals(a.audioController().activeMusicPath())
                                        && a.audioController().activeMusicFormat() == MusicFormat.MOD
                                        && a.preferredMusicFormat() == MusicFormat.FM,
                                "Expected VICTORY/ENDSEQ.MOD forced to MOD under MusicFormat.FM");
                    }
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, false, "03-victory-tx1-entry");
                });

        // 5. Verify ignored click/Escape during TX1 and advance TX1 to peak brightness with zero chrome/cursor.
        runner.addClick(
                "victory-ignore-click",
                SmokeStepRunner.scenePoint(160, 100),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.VICTORY_ENDING
                                && a.uiState().victoryStage() == VictoryStage.TX1,
                        "Expected click ignored on VICTORY_ENDING"));
        runner.addKeyJustPressed(
                "victory-ignore-escape",
                Input.Keys.ESCAPE,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.VICTORY_ENDING
                                && !a.uiState().isKeyboardFocusVisible()
                                && a.uiState().victoryStage() == VictoryStage.TX1,
                        "Expected Escape ignored on VICTORY_ENDING"));
        addVictoryMilestoneStep(
                runner, "victory-tx1-peak", VictoryStage.TX1, 40, "04-victory-tx1-peak", (_, _, _, _, _) -> {});

        // 6. Verify live Wayland Victory milestones: clamped ANIM1 frame 15, white flash RETURN, EARTH, CR1..CR3,
        // black,
        // and clean EXITED shutdown.
        addVictoryMilestoneStep(
                runner,
                "victory-anim1-frame15",
                VictoryStage.ANIM1,
                75,
                "05-victory-anim1-frame15",
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().victoryAnimFrame() == 15,
                        "Expected ANIM1 clamped at frame 15, got " + a.uiState().victoryAnimFrame()));
        addVictoryMilestoneStep(
                runner,
                "victory-return-white-flash",
                VictoryStage.RETURN,
                0,
                "06-victory-return-flash",
                (a, _, _, _, _) -> assertCanonicalFrameRgb(
                        a.presenter().rgbaBytesCopy(), 255, 255, 255, "RETURN tick 0 white flash"));
        addVictoryMilestoneStep(
                runner, "victory-return-hold", VictoryStage.RETURN, 10, "07-victory-return", (_, _, _, _, _) -> {});
        addVictoryMilestoneStep(
                runner, "victory-earth", VictoryStage.EARTH, 70, "08-victory-earth", (_, _, _, _, _) -> {});
        addVictoryMilestoneStep(
                runner,
                "victory-cr1",
                VictoryStage.CREDITS_SCROLL,
                200,
                "09-victory-cr1",
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().victoryScrollLine() == 200, "Expected CR1 scroll line 200"));
        addVictoryMilestoneStep(
                runner,
                "victory-cr2",
                VictoryStage.CREDITS_SCROLL,
                400,
                "10-victory-cr2",
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().victoryScrollLine() == 400, "Expected CR2 scroll line 400"));
        addVictoryMilestoneStep(
                runner,
                "victory-cr3",
                VictoryStage.CREDITS_SCROLL,
                600,
                "11-victory-cr3",
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().victoryScrollLine() == 600, "Expected CR3 scroll line 600"));
        addVictoryMilestoneStep(
                runner,
                "victory-credits-end",
                VictoryStage.CREDITS_SCROLL,
                800,
                "12-victory-credits-end",
                (a, _, _, _, _) -> assertCanonicalFrameRgb(
                        a.presenter().rgbaBytesCopy(), 0, 0, 0, "CREDITS_SCROLL line 800 black"));
        runner.addWaitUntil(
                "victory-complete-exit",
                10,
                a -> a.session().projection().activeScreen() == NavigationScreen.EXITED,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.EXITED
                                && a.uiState().victoryStage() == VictoryStage.COMPLETED,
                        "Expected clean automatic RequestExit -> EXITED after Victory ending"));

        runner.run(app, () -> WindowPreferences.DEFAULTS);
        SmokeTestHarness.verifyPresenterClosed(app, "Liberation");
        SmokeStepRunner.require(
                app.session().projection().activeScreen() == NavigationScreen.EXITED,
                "LiberationDesktopSmokeTest expected terminal EXITED screen");
        System.out.println("LIBERATION_DESKTOP_FRAMES " + runner.summarySuffix());
    }

    private static void addVictoryMilestoneStep(
            SmokeStepRunner runner,
            String label,
            VictoryStage targetStage,
            int targetTick,
            String captureStem,
            SmokeStepRunner.PostFrameCheck extraCheck) {
        runner.addWaitUntil(
                label,
                4_000,
                (a, _, _) -> {
                    VictoryStage stopStage;
                    int stopTick;
                    if (targetTick == 0 && targetStage.ordinal() > 0) {
                        stopStage = VictoryStage.values()[targetStage.ordinal() - 1];
                        stopTick = stopStage.lastTick();
                    } else {
                        stopStage = targetStage;
                        stopTick = Math.max(0, targetTick - 1);
                    }
                    for (int guard = 0; guard < 3_500; guard++) {
                        VictoryStage stage = a.uiState().victoryStage();
                        int tick = a.uiState().victoryStageTick();
                        if (stage == VictoryStage.ANIM1) {
                            SmokeStepRunner.require(
                                    a.uiState().victoryAnimFrame() <= 15,
                                    "ANIM1 exceeded frame limit 15: "
                                            + a.uiState().victoryAnimFrame());
                        }
                        if (stage.ordinal() > stopStage.ordinal() || (stage == stopStage && tick >= stopTick)) {
                            return;
                        }
                        a.stepAnimationFrameForTesting();
                    }
                    throw new AssertionError("Timed out pre-stepping to " + targetStage + " tick " + targetTick);
                },
                a -> a.uiState().victoryStage() == targetStage && a.uiState().victoryStageTick() >= targetTick,
                (a, lw, lh, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.VICTORY_ENDING,
                            "Expected VICTORY_ENDING active at " + label);
                    extraCheck.verify(a, lw, lh, fbw, fbh);
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, false, captureStem);
                });
    }

    private static void armAndWinEarthLiberationToAlert(
            PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(
                session,
                storage,
                catalogue,
                "liberation-smoke-seed",
                fx -> fx.credits(900_000L)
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
                        .setFactionRelation("jaanosian", "", false, FactionRelation.ELIMINATED)
                        .setFactionRelation("phelonian", "", false, FactionRelation.ELIMINATED)
                        .setFactionRelation("morgrul", "", false, FactionRelation.ELIMINATED)
                        .setFactionRelation("eran", "", true, FactionRelation.ALLIED)
                        .setFactionRelation("druedian", "", false, FactionRelation.ELIMINATED)
                        .setFactionRelation("hirachi", "", false, FactionRelation.ELIMINATED)
                        .setFactionRelation("lisonian", "", false, FactionRelation.ELIMINATED)
                        .setFactionRelation("undorling", "lyrae.p3", true, FactionRelation.ALLIED)
                        .setFactionRelation("syonian", "rigel.p2", true, FactionRelation.ALLIED)
                        .setFactionRelation("earthling", EARTH, true, FactionRelation.HOSTILE)
                        .removeHoldingsInSystem("antares")
                        .clearColoniesInSystem("antares")
                        .removeDeploymentsInSystem("antares")
                        .removeForeignForcesInSystem("antares")
                        .removeForeignForcesForFaction("earthling")
                        .removeGarrisonsInSystem("antares")
                        .upsertGarrison(EARTH, Map.of(UnitClass.HUNTER, 1, UnitClass.TROOPER, 2))
                        .clearPlayerFleets()
                        .upsertArmyFleet(
                                "1",
                                "Liberator",
                                FleetStatus.ORBITING,
                                EARTH,
                                0,
                                Map.of(
                                        UnitClass.HUNTER, 40,
                                        UnitClass.DESTROYER, 10,
                                        UnitClass.TROOPER, 60,
                                        UnitClass.BATTLE_TANK, 40))
                        .upsertFleetSlotAttachments("1", UnitClass.HUNTER, 80, 0, 0, 0)
                        .upsertFleetSlotAttachments("1", UnitClass.DESTROYER, 20, 40, 0, 0)
                        .upsertFleetSlotAttachments("1", UnitClass.TROOPER, 0, 60, 0, 0)
                        .upsertFleetSlotAttachments("1", UnitClass.BATTLE_TANK, 0, 40, 0, 0)
                        .unlockAllFleetAccess(1L, "1")
                        .markBodyKnown(HOME, 100)
                        .markBodyKnown(EARTH, 50)
                        .markInventionsDone(List.of(
                                "hyperspace-drive",
                                "hunter",
                                "destroyer",
                                "cruiser",
                                "trooper",
                                "battle-tank",
                                "plasma-gun",
                                "missile-launcher"))
                        .appointRole(StaffRole.PILOT, "julie-anne-roxford", 40)
                        .appointRole(StaffRole.FIGHTER, "mach", 40));

        assertApplied(session, new GameCommand.OpenStarMap());
        assertApplied(session, new GameCommand.InitiateGroundAssault("1", EARTH));
        for (int i = 0; i < 64 && session.projection().activeScreen() == NavigationScreen.SPACE_COMBAT; i++) {
            assertApplied(session, new GameCommand.StepSpaceCombat(50));
        }
        var spRes = active(session).economy().spaceCombat().result();
        SmokeStepRunner.require(spRes.playerWon(), "Expected Earth orbit space win");
        assertApplied(session, new GameCommand.EndSpaceBattle(spRes.battleId(), spRes.resultId()));

        assertApplied(session, new GameCommand.StartGroundBattle());
        for (int i = 0; i < 64 && session.projection().activeScreen() == NavigationScreen.GROUND_COMBAT; i++) {
            assertApplied(session, new GameCommand.StepGroundCombat(50));
        }
        var grRes = active(session).economy().groundCombat().result();
        SmokeStepRunner.require(grRes.playerWon(), "Expected Earth ground battle win");
        assertApplied(session, new GameCommand.EndGroundBattle(grRes.battleId(), grRes.resultId()));
    }

    private static void assertCanonicalFrameRgb(
            byte[] rgba, int expectedR, int expectedG, int expectedB, String label) {
        SmokeStepRunner.require(
                rgba.length == IndexedCanvas.RGBA_BYTE_COUNT,
                "Unexpected RGBA byte count on " + label + ": " + rgba.length);
        for (int i = 0; i < IndexedCanvas.PIXEL_COUNT; i++) {
            int off = i * 4;
            int r = rgba[off] & 0xFF;
            int g = rgba[off + 1] & 0xFF;
            int b = rgba[off + 2] & 0xFF;
            int a = rgba[off + 3] & 0xFF;
            if (r != expectedR || g != expectedG || b != expectedB || a != 255) {
                throw new AssertionError("Pixel " + i + " on " + label + " expected (" + expectedR + "," + expectedG
                        + "," + expectedB + ",255) got (" + r + "," + g + "," + b + "," + a + ")");
            }
        }
    }

    private static void assertApplied(PlaySession session, GameCommand command) {
        CommandOutcome out =
                session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, command));
        SmokeStepRunner.require(
                out.status() == CommandStatus.APPLIED, "Expected APPLIED for " + command + ", got " + out);
    }

    private static CampaignView.Active active(DesktopApplication app) {
        return (CampaignView.Active) app.session().projection().campaign();
    }

    private static CampaignView.Active active(PlaySession session) {
        return (CampaignView.Active) session.projection().campaign();
    }

    private static void verifyOrganicMissingEndingDetection(
            DefinitionCatalogue catalogue, Path mediaDir, Path organicRoot, ImprovementSelections improvements)
            throws IOException {
        var organicRecipe = MediaManifestLoader.loadDefault().without(CutsceneMusicAsset.VICTORY_ENDSEQ);
        var prefStore = PreferencesPersistence.forFile(organicRoot.resolve("config/preferences.json"));
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(mediaDir);
        prefs = prefs.withAudio(prefs.audio().withMusicFormat(MusicFormat.FM));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(organicRoot.resolve("saves"));
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                organicRecipe,
                SmokeStepRunner.readSmokeSeed() + 19L,
                storage,
                () -> SmokeStepRunner.readSmokeSeed() + 19L);
        var app = DesktopApplication.forTesting(session, prefs, prefStore);
        try {
            assertApplied(session, new GameCommand.OpenNewGameSetup());
            assertApplied(session, new GameCommand.AdvanceFromNewGameSetup());
            assertApplied(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
            armAndWinEarthLiberationToAlert(session, storage, catalogue);
            String noticeId = DesktopInputSupport.noticeIdOf(active(session).pendingNotice());
            CommandOutcome ackOutcome = app.dispatchFromUi(new GameCommand.AcknowledgeNotice(noticeId));
            SmokeStepRunner.require(
                    ackOutcome.status() == CommandStatus.APPLIED,
                    "Expected APPLIED on organic missing-ending AcknowledgeNotice, got " + ackOutcome);
            SmokeStepRunner.require(
                    session.projection().activeScreen() == NavigationScreen.MEDIA_BOOTSTRAP,
                    "Expected organic MEDIA_BOOTSTRAP when VICTORY/ENDSEQ.MOD omitted by recipe");
            SmokeStepRunner.require(
                    session.projection().mediaState() instanceof MediaStateProjection.Rejected rejected
                            && rejected.rejection().reason() == MediaRejectionReason.MISSING_REQUIRED_MEMBER
                            && "VICTORY/ENDSEQ.MOD".equals(rejected.rejection().relativePath()),
                    "Expected organic MISSING_REQUIRED_MEMBER rejection for VICTORY/ENDSEQ.MOD");
            SmokeStepRunner.require(
                    active(session).economy().terminalOutcome().equals(new TerminalOutcome.Victory("EARTH_LIBERATED")),
                    "Expected settled EARTH_LIBERATED preserved on organic MEDIA_BOOTSTRAP");
        } finally {
            app.dispose();
        }
    }
}
