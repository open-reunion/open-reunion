package org.openreunion.desktop;

import com.badlogic.gdx.Input;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.LocalActor;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.SatelliteState;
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
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SpaceLocalView.PendingOfferView;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.testing.bundled.BundledCampaignFixtures;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

/**
 * End-to-end Wayland desktop smoke exercising paid Space Local intelligence (Stranger portrait/booth, all six report
 * topics in the bounded 7-row menu, Earthlings 15x pricing, accepted Spy mission without item-stock corruption, and
 * return notice modal), plus Carrier-borne Spy Satellite deployment with info-level Spy Ship guard and SAT2 launch
 * overlay.
 */
class PaidIntelligenceDesktopSmokeTest {
    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Paid intelligence purchase, dialogue, and state persistence pass")
    void runSmoke() throws IOException {
        Path mediaDir = OriginalMediaAssumptions.assumeFloppyDir();
        Path logsDir = tempDir.resolve("logs");
        SmokeTestHarness.withIsolatedLogs(logsDir, () -> runScenario(mediaDir, tempDir));
        SmokeTestHarness.verifyCleanLog(logsDir, "PaidIntelligence");
    }

    private static void runScenario(Path media, Path scratch) throws IOException {
        Path captureDir = SmokeTestHarness.captureSubdir("paid-intelligence");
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

        // 2. Arm Spy & Carrier save -> Click Space Local console (105, 65) -> Click Stranger (258, 135).
        runner.addPreAndRender(
                "arm-spy-and-carrier-save",
                (a, _, _) -> armSpyAndCarrierSave(a.session(), storage, catalogue),
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM after arming Spy save"));
        runner.addClick(
                "open-space-local",
                SmokeStepRunner.scenePoint(105, 65),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.SPACE_LOCAL,
                        "Expected SPACE_LOCAL"));
        runner.addClick("open-bartender", SmokeStepRunner.scenePoint(58, 105), Input.Buttons.LEFT, false, null);
        addBarQuestionClickAndAdvance(runner, "ask-for-drink", 2, null);
        addCachedClickOnRelease(
                runner,
                "ask-for-news",
                locateBarQuestionRow(15),
                Input.Buttons.LEFT,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).economy().spaceLocal().pendingOffer() instanceof PendingOfferView.Active offer
                                && offer.replied()
                                && offer.replyLine() == 3,
                        "Expected no new information after Phoenix contacts"));
        runner.addClick("reveal-news", SmokeStepRunner.scenePoint(80, 160), Input.Buttons.LEFT, false, null);
        runner.addClick("acknowledge-news", SmokeStepRunner.scenePoint(80, 160), Input.Buttons.LEFT, false, null);
        runner.addClick(
                "enter-spy-dialogue",
                SmokeStepRunner.scenePoint(258, 135),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            active(a).economy().spaceLocal().pendingOffer() instanceof PendingOfferView.Active offer
                                    && offer.actor() == LocalActor.SPY
                                    && offer.questions().equals(List.of(9)),
                            "Expected Spy entry offer with q9");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "01-spy-stranger-entry");
                });

        // 3. Click q9 -> verify all 6 Spy topics (10..14, 26) visible on rows 1..6 inside bounded box -> select
        // Earthlings (q26) -> Colony tier (q19) -> verify 150,000 quote -> accept (q23).
        addBarQuestionClickAndAdvance(runner, "spy-menu3-q9", 9, (a, _, _, fbw, fbh) -> {
            var offer =
                    (PendingOfferView.Active) active(a).economy().spaceLocal().pendingOffer();
            SmokeStepRunner.require(
                    offer.questions().equals(List.of(10, 11, 12, 13, 14, 26)),
                    "Expected all 6 Spy report topics on Menu 6, got " + offer.questions());
            SmokeStepRunner.require(
                    DiplomacyAndLocalInput.spaceLocalVisualRowCount(a, offer) == 6,
                    "Expected 6 compacted visual rows for all Spy topics");
            SmokeStepRunner.require(
                    DiplomacyAndLocalInput.wrappedBarQuestionIdAtRow(
                                    a, a.session().projection(), 6)
                            == 26,
                    "Expected Earthlings (q26) selectable at row 6");
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "02-spy-six-topics");
        });
        addBarQuestionClickAndAdvance(runner, "spy-earthlings-q26", 26, (a, _, _, _, _) -> {
            var offer =
                    (PendingOfferView.Active) active(a).economy().spaceLocal().pendingOffer();
            SmokeStepRunner.require(
                    offer.questions().equals(List.of(19, 20, 21, 22)),
                    "Expected Menu 8 report kinds after q26, got " + offer.questions());
        });
        addCachedClickOnRelease(
                runner, "spy-earthlings-colony-q19", locateBarQuestionRow(19), Input.Buttons.LEFT, (a, _, _, _, _) -> {
                    var offer = (PendingOfferView.Active)
                            active(a).economy().spaceLocal().pendingOffer();
                    SmokeStepRunner.require(
                            offer.replied() && offer.offerPrice() == 150_000L,
                            "Expected Earthlings Colony quote 150,000, got " + offer.offerPrice());
                });
        runner.addClick(
                "spy-q19-reveal",
                SmokeStepRunner.scenePoint(80, 160),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) ->
                        runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "03-earthlings-quote-150k"));
        runner.addClick(
                "spy-q19-advance-to-menu9",
                SmokeStepRunner.scenePoint(80, 160),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    var offer = (PendingOfferView.Active)
                            active(a).economy().spaceLocal().pendingOffer();
                    SmokeStepRunner.require(
                            !offer.replied() && offer.questions().contains(23),
                            "Expected Menu 9 accept prompt with q23");
                });
        addBarQuestionClickAndAdvance(runner, "spy-accept-q23", 23, (a, _, _, _, _) -> {
            SmokeStepRunner.require(
                    !(active(a).economy().spaceLocal().pendingOffer() instanceof PendingOfferView.Active),
                    "Expected dialogue closed after Spy job accepted");
            SmokeStepRunner.require(
                    active(a).economy().spaceLocal().activeJobs().size() == 1, "Expected 1 active Spy job queued");
            SmokeStepRunner.require(
                    active(a).economy().homeItemStock().getOrDefault("satellite", 0) == 5,
                    "Expected satellite stock preserved at 5");
        });

        // 4. Arm 1-hour timer on queued Spy job -> advance clock cleanly -> verify SPY_REPORT_READY modal (line 39) ->
        // ACK.
        runner.addPreAndRender(
                "advance-spy-job-return",
                (a, _, _) -> {
                    setFirstSpyJobTimerToOneHour(a.session(), storage, catalogue);
                    advanceOneHourStopAtNotice(a.session());
                },
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            active(a).pendingNotice() instanceof PendingNoticeView.LocalJobReturned job
                                    && "SPY_REPORT_READY".equals(job.kind()),
                            "Expected SPY_REPORT_READY modal notice");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "04-spy-report-ready");
                });
        List<String> earthlingBodies = List.of("sun.p3", "sun.p3.m1", "sun.p4", "sun.p5.m2", "sun.p5.m5");
        runner.addClick(
                "ack-spy-report-ready",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            active(a).pendingNotice() instanceof PendingNoticeView.CampaignAlert alert
                                    && "SPY_REPORT".equals(alert.kind())
                                    && earthlingBodies.getFirst().equals(alert.targetId()),
                            "Expected SPY_REPORT modal for sun.p3 after line 39 ACK, got "
                                    + active(a).pendingNotice());
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "05-spy-report-earth");
                });
        for (int idx = 0; idx < earthlingBodies.size() - 1; idx++) {
            String nextBody = earthlingBodies.get(idx + 1);
            runner.addClick(
                    "ack-spy-report-" + earthlingBodies.get(idx),
                    SmokeStepRunner.scenePoint(160, 120),
                    Input.Buttons.LEFT,
                    false,
                    (a, _, _, _, _) -> SmokeStepRunner.require(
                            active(a).pendingNotice() instanceof PendingNoticeView.CampaignAlert alert
                                    && "SPY_REPORT".equals(alert.kind())
                                    && nextBody.equals(alert.targetId()),
                            "Expected SPY_REPORT modal for " + nextBody + ", got "
                                    + active(a).pendingNotice()));
        }
        runner.addClick(
                "ack-spy-report-last",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).pendingNotice() instanceof PendingNoticeView.None,
                        "Expected all SPY notices cleared after final colony ACK, got "
                                + active(a).pendingNotice()));

        // 5. Select Morgrul-owned amnesty.p7 (Info=29) -> Open Colony Info -> verify CMD_ADD_SPY_SAT present &
        // CMD_ADD_SPY_SHIP absent -> Click CMD_ADD_SPY_SAT -> SAT2.PIC launch overlay & clock pause -> Dismiss -> Exit.
        runner.addPreAndRender(
                "open-jade-colony-info-info29",
                (a, _, _) -> {
                    assertApplied(a.session(), new GameCommand.SelectBody("amnesty.p7"));
                    assertApplied(a.session(), new GameCommand.OpenColonyInfo());
                },
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COLONY_INFO,
                            "Expected COLONY_INFO on amnesty.p7");
                    ToolbarSlots tb = DesktopToolbarResolver.activeToolbar(
                            a.session().catalogue(), a.session().projection(), a.uiState());
                    SmokeStepRunner.require(
                            tb.contains(ToolbarCommand.ADD_SPY_SAT), "Expected ADD_SPY_SAT enabled at Info 29");
                    SmokeStepRunner.require(
                            !tb.contains(ToolbarCommand.ADD_SPY_SHIP), "Expected ADD_SPY_SHIP blocked below Info 30");
                });
        addCachedClick(
                runner,
                "deploy-spy-satellite",
                locateToolbarCommand(ToolbarCommand.ADD_SPY_SAT),
                Input.Buttons.LEFT,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.uiState().survey().isSatelliteAnimActive()
                                    && a.uiState().survey().satelliteAnimKind() == 2,
                            "Expected SAT2 Spy Satellite launch overlay active");
                    SmokeStepRunner.require(
                            !DesktopInputRouter.isClockLiveScreen(a.session().projection(), a.uiState()),
                            "Expected campaign clock paused during Spy Satellite launch overlay");
                    SmokeStepRunner.require(
                            SatelliteState.SPY.equals(
                                    active(a).economy().recon().bodySatellites().get("amnesty.p7")),
                            "Expected Spy Satellite code 2 recorded on amnesty.p7");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "06-spy-satellite-launch");
                });
        runner.addClick(
                "dismiss-spy-sat-overlay",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        !a.uiState().survey().isSatelliteAnimActive(),
                        "Expected Spy Satellite launch overlay dismissed"));
        addCachedClick(
                runner,
                "back-to-command-room",
                locateToolbarCommand(ToolbarCommand.BACK_TO_MAIN),
                Input.Buttons.LEFT,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected return to COMMAND_ROOM"));
        runner.addKeyJustPressed(
                "paid-intel-escape-exit",
                Input.Keys.ESCAPE,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.EXITED,
                        "Expected EXITED on Escape from Command Room"));

        runner.run(app, () -> WindowPreferences.DEFAULTS);
        SmokeTestHarness.verifyPresenterClosed(app, "PaidIntelligence");
        SmokeStepRunner.require(
                app.session().projection().activeScreen() == NavigationScreen.EXITED,
                "PaidIntelligenceDesktopSmokeTest expected EXITED");
        System.out.println("PAID_INTELLIGENCE_DESKTOP_FRAMES " + runner.summarySuffix());
    }

    private static void addBarQuestionClickAndAdvance(
            SmokeStepRunner runner, String tag, int questionId, SmokeStepRunner.PostFrameCheck postCheck) {
        addCachedClick(runner, tag + "-select", locateBarQuestionRow(questionId), Input.Buttons.LEFT, null);
        runner.addClick(tag + "-reveal", SmokeStepRunner.scenePoint(80, 160), Input.Buttons.LEFT, false, null);
        runner.addClick(tag + "-advance", SmokeStepRunner.scenePoint(80, 160), Input.Buttons.LEFT, false, postCheck);
    }

    private static SmokeStepRunner.CursorLocator locateBarQuestionRow(int targetQuestionId) {
        return (app, lw, lh) -> {
            int matchedRow = -1;
            for (int r = 1; r <= 7; r++) {
                if (DiplomacyAndLocalInput.wrappedBarQuestionIdAtRow(
                                app, app.session().projection(), r)
                        == targetQuestionId) {
                    matchedRow = r;
                    break;
                }
            }
            SmokeStepRunner.require(matchedRow > 0, "Expected Space Local question row for id " + targetQuestionId);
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

    private static void addCachedClickOnRelease(
            SmokeStepRunner runner,
            String label,
            SmokeStepRunner.CursorLocator locator,
            int button,
            SmokeStepRunner.PostFrameCheck releaseCheck) {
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
        runner.addPress(label + ":press", (_, _, _) -> cached, button, false, null);
        runner.addRelease(label + ":release", (_, _, _) -> cached, false, releaseCheck);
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

    private static void armSpyAndCarrierSave(PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(session, storage, catalogue, "smoke-paid-intel", fx -> {
            fx.credits(1_500_000L)
                    .storyGrade(3)
                    .editStoryClocks(sc -> sc.toBuilder()
                            .jaanosianSosDone(true)
                            .jaanosianFallDone(true)
                            .morgrulAttack3Won(true)
                            .build());
            for (String sys : List.of("mirach", "lyrae", "orionis", "antares", "phoenix")) {
                fx.setSystemKnowledge(sys, SystemKnowledge.EXPLORED);
            }
            fx.setPlanetKnowledge("amnesty.p7", PlanetKnowledge.EXPLORED)
                    .setBodyKnowledge("amnesty.p7", true, 29, false)
                    .setAllFactionsAliveExcept(
                            Set.of("humans"),
                            FactionRelation.HOSTILE,
                            Map.of("phelonian", FactionRelation.NEUTRAL),
                            Map.of("kall", "amnesty.p6"))
                    .setLocalAvailability(LocalActor.SPY, 2)
                    .setLocalAvailability(LocalActor.SPY_HUNTER, 2)
                    .setLocalFlags(Set.of(SpaceLocalFlag.BARTENDER_SPY_HINT_GIVEN, SpaceLocalFlag.SPY_CONTACTED))
                    .markInventionsDone(List.of(
                            "satellite-carrier",
                            "spy-satellite",
                            "spy-ship",
                            "satellite",
                            "solar-plant",
                            "hyperspace-drive"))
                    .stockHomeItems(Map.of(
                            "satellite-carrier", 2,
                            "spy-satellite", 2,
                            "spy-ship", 2,
                            "satellite", 5,
                            "solar-plant", 2))
                    .clearPlayerFleets()
                    .upsertFleet(
                            "1",
                            "Recon Carrier",
                            FleetKind.CARRIER,
                            FleetStatus.ORBITING,
                            "amnesty.p7",
                            0,
                            0,
                            0,
                            Map.of(UnitClass.HUNTER, 1))
                    .upsertFleetSlotAttachments("1", UnitClass.HUNTER, 2, 2, 2, 2)
                    .unlockAllFleetAccess(1L, "1")
                    .appointRole(StaffRole.PILOT, "jack-benson", 20);
        });
    }

    private static void setFirstSpyJobTimerToOneHour(
            PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(
                session, storage, catalogue, "smoke-spy-1hr", fx -> fx.setAllLocalJobHours(1));
    }

    private static void advanceOneHourStopAtNotice(PlaySession session) {
        int before = active(session).elapsedHours();
        assertApplied(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        for (int i = 0; i < 120 && active(session).elapsedHours() == before; i++) {
            if (!(active(session).pendingNotice() instanceof PendingNoticeView.None)) {
                return;
            }
            assertApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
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
}
