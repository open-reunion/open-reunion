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
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.MainComputerMode;
import org.openreunion.model.PlanetKnowledge;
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
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.testing.bundled.BundledCampaignFixtures;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.screen.colony.ColonyScreenHotspots;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

/**
 * End-to-end Wayland desktop smoke exercising interstellar war preparation: Main Computer (Descriptor 37), Destination
 * Picker hotspot 19 interstellar jumps and "Phoenix system" labels, Planet Forces [66] Status 7 fitting, Kall Talk 5
 * (PICS/SZEK4.PIC, ALIEN/ALIEN4.PIC, ANIM/TALK.SPD), Space Combat staging (Descriptor 29, WAR/* assets, ANIM/SPACE.SPD,
 * paused clock), and honest Retreat notice / save deferral flush.
 */
class WarPrepDesktopSmokeTest {
    @TempDir
    Path tempDir;

    @Test
    @DisplayName("War preparation dialogue, SPACE music cue, and fleet readiness pass")
    void runSmoke() throws IOException {
        Path mediaDir = OriginalMediaAssumptions.assumeFloppyDir();
        Path logsDir = tempDir.resolve("logs");
        SmokeTestHarness.withIsolatedLogs(logsDir, () -> runScenario(mediaDir, tempDir));
        SmokeTestHarness.verifyCleanLog(logsDir, "WarPrep");
    }

    private static void runScenario(Path media, Path scratch) throws IOException {
        Path captureDir = SmokeTestHarness.captureSubdir("war-prep");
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

        // 2. Main Computer [74], [76] Useful Planets, two-row moons, and scrollbar drag.
        runner.addPreAndRender(
                "seed-main-computer-catalogue",
                (a, _, _) -> revealCatalogueViaSave(a.session(), storage, catalogue),
                null);
        runner.addClick("cmd-room-page2", SmokeStepRunner.scenePoint(295, 16), Input.Buttons.LEFT, false, null);
        runner.addClick(
                "open-main-computer",
                SmokeStepRunner.scenePoint(120, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.MAIN_COMPUTER,
                        "Expected MAIN_COMPUTER"));
        runner.addClick(
                "main-computer-useful-tab",
                SmokeStepRunner.scenePoint(120, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            active(a).economy().mainComputer().mode() == MainComputerMode.USEFUL,
                            "Expected Main Computer useful mode");
                    SmokeStepRunner.require(
                            active(a).economy().mainComputer().rows().size() > 15, "Expected > 15 rows for scrolling");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "01-main-computer-useful");
                });
        runner.addClick(
                "main-computer-scroll-click",
                SmokeStepRunner.scenePoint(314, 185),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) ->
                        SmokeStepRunner.require(a.uiState().mainComputerTopIndex() > 0, "Expected scrolled top index"));
        runner.addClick(
                "main-computer-back",
                SmokeStepRunner.scenePoint(20, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected return to COMMAND_ROOM"));

        // 3. Interstellar Destination Picker hotspot 19 -> Phoenix jump, "Phoenix system" display, and "hiper" SFX.
        runner.addPreAndRender(
                "arm-interstellar-and-open-picker",
                (a, _, _) -> {
                    armInterstellarAndGroundSave(a.session(), storage, catalogue);
                    assertApplied(a.session(), new GameCommand.OpenShipInfo());
                    assertApplied(a.session(), new GameCommand.OpenFleetControl());
                    assertApplied(a.session(), new GameCommand.OpenDestinationPicker());
                },
                null);
        runner.addClick(
                "picker-select-phoenix-tab",
                SmokeStepRunner.scenePoint(280, 76),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        "phoenix".equals(a.uiState().survey().starMapSystemId()),
                        "Expected Destination Picker switched to phoenix"));
        runner.addClick(
                "picker-hotspot-19-jump",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).economy().fleets().playerFleets().getFirst().systemStarTarget(),
                        "Expected fleet targeting phoenix system star"));
        runner.addPreAndRender(
                "verify-phoenix-system-and-arrival",
                (a, _, _) -> assertApplied(a.session(), new GameCommand.OpenShipInfo()),
                (a, _, _, fbw, fbh) -> {
                    var admitted = a.session().admittedMediaSet().orElseThrow();
                    CharsetGlyphSheet charset = a.mediaRoles().readCharsetSheet(admitted);
                    assertTextDrawn(a.presenter().canvas(), charset, 202, 70, "Destination:", 0xF9);
                    assertTextDrawn(a.presenter().canvas(), charset, 202, 79, "System: Phoenix", 0xF9);
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "02-interstellar-phoenix-system");
                });
        runner.addPreAndRender(
                "step-jump-to-phoenix-hiper",
                (a, _, _) -> {
                    assertApplied(a.session(), new GameCommand.OpenFleetControl());
                    a.audioController().clearSfxHistoryForTesting();
                    boolean explored = false;
                    for (int h = 0; h < 200; h++) {
                        for (int clear = 0; clear < 10; clear++) {
                            if (a.session().projection().activeScreen() == NavigationScreen.ALIEN_SCENE) {
                                a.dispatchFromUi(new GameCommand.DismissAlienScene());
                            } else if (!(active(a).pendingNotice() instanceof PendingNoticeView.None)) {
                                a.dispatchFromUi(new GameCommand.AcknowledgeNotice(
                                        noticeId(active(a).pendingNotice())));
                            } else {
                                break;
                            }
                        }
                        if (a.session().projection().activeScreen() != NavigationScreen.FLEET_CONTROL) {
                            a.dispatchFromUi(new GameCommand.OpenShipInfo());
                            a.dispatchFromUi(new GameCommand.OpenFleetControl());
                        }
                        a.renderCpuFrameForTesting();
                        if (active(a)
                                        .economy()
                                        .starMap()
                                        .systemKnowledge()
                                        .getOrDefault("phoenix", SystemKnowledge.HIDDEN)
                                == SystemKnowledge.EXPLORED) {
                            explored = true;
                            break;
                        }
                        assertApplied(a.session(), new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
                        assertApplied(a.session(), new GameCommand.AdvanceOpportunity(Phase.WAITING));
                    }
                    SmokeStepRunner.require(explored, "Expected Phoenix system explored after jump");
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("hiper"),
                            "Expected hiper SFX on interstellar jump arrival");
                },
                (a, _, _, fbw, fbh) -> runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "03-phoenix-arrived"));

        // 4. Colony Surface [66] Planet Forces -> hidden arrows & Ground category 3 Status 7 fitting.
        runner.addPreAndRender(
                "open-colony-surface-for-planet-forces",
                (a, _, _) -> {
                    assertApplied(a.session(), new GameCommand.ReturnToCommandRoom());
                    armInterstellarAndGroundSave(a.session(), storage, catalogue);
                    assertApplied(a.session(), new GameCommand.OpenColonySurface());
                },
                null);
        runner.addClick(
                "open-planet-forces",
                SmokeStepRunner.scenePoint(216, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.GROUP_COMPOSITION
                                && active(a).economy().fleets().activeListMode() == FleetListMode.LOCAL
                                && DesktopInputRouter.activeScreenHotspots(
                                                a, a.session().projection(), a.uiState())
                                        .stream()
                                        .noneMatch(hs -> hs.logicalId() == 2 || hs.logicalId() == 3),
                        "Expected local GROUP_COMPOSITION without prev/next arrows"));
        runner.addClick(
                "planet-forces-ground-category",
                SmokeStepRunner.scenePoint(305, 138),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().fleet().compositionCategory() == FleetEquipmentCategory.GROUND_UNITS,
                        "Expected Ground category 3"));
        runner.addClick(
                "planet-forces-add-trooper",
                SmokeStepRunner.scenePoint(118, 112),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).localForces().getFirst().units().getOrDefault(UnitClass.TROOPER, 0) == 1,
                        "Expected 1 Trooper added to local force"));
        runner.addClick(
                "planet-forces-mount-laser",
                SmokeStepRunner.scenePoint(159, 112),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            active(a)
                                            .localForces()
                                            .getFirst()
                                            .weapons()
                                            .get(UnitClass.TROOPER)
                                            .getFirst()
                                    == 1,
                            "Expected Laser Cannon mounted on Trooper");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "04-planet-forces-status7");
                });

        // 5. Kall Talk 5 (SZEK4, ALIEN4, ANIM/TALK.SPD) -> Zoomed STAR_MAP [55] -> SPACE_COMBAT & Retreat notice.
        runner.addPreAndRender(
                "arm-and-trigger-kall-talk5",
                (a, _, _) -> {
                    assertApplied(a.session(), new GameCommand.ReturnToCommandRoom());
                    armKallAndCombatSave(a.session(), storage, catalogue);
                    advanceOneHourWaitNoAck(a.session());
                    if (active(a).pendingNotice() instanceof PendingNoticeView.FirstContact fc) {
                        assertApplied(a.session(), new GameCommand.AcknowledgeNotice(fc.noticeId()));
                    }
                    SmokeStepRunner.require(
                            active(a).pendingNotice() instanceof PendingNoticeView.StoryMessageLine msg
                                    && msg.lineNumber() == 15,
                            "Expected StoryMessageLine(15) on Kall contact");
                },
                null);
        runner.addClick(
                "ack-line15-enter-talk5",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.ALIEN_TALK
                                    && active(a).economy().diplomacy().interaction()
                                            instanceof ActiveInteractionView.AlienTalk talk
                                    && talk.talkId() == 5,
                            "Expected Talk 5 ALIEN_TALK");
                    SmokeStepRunner.require(
                            a.audioController().activeMusicPath().contains("ANIM/TALK.SPD"),
                            "Expected ANIM/TALK.SPD on Talk 5");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "05-kall-talk5");
                });
        for (int q : List.of(1, 2, 4)) {
            addCachedClick(runner, "talk5-q" + q, locateAlienTalkQuestion(q), Input.Buttons.LEFT, null);
            runner.addWaitUntil("talk5-typing-q" + q, 20, a -> a.uiState().isTypewriterTyping(), null);
            runner.addClick("talk5-finish-q" + q, SmokeStepRunner.scenePoint(80, 160), Input.Buttons.LEFT, false, null);
            runner.addClick("talk5-ack-q" + q, SmokeStepRunner.scenePoint(80, 160), Input.Buttons.LEFT, false, null);
        }

        runner.addPreAndRender(
                "zoom-jade-select-morgrul-slot3",
                (a, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                            "Expected COMMAND_ROOM after Talk 5 exit");
                    assertApplied(a.session(), new GameCommand.OpenStarMap());
                    a.uiState().survey().setStarMapSystemId("amnesty");
                    a.uiState().survey().setStarMapZoomedBodyId("amnesty.p7");
                    a.uiState().survey().setStarMapSelectedFleetIdx(1);
                },
                null);
        runner.addClick(
                "select-morgrul-orbital-slot3",
                SmokeStepRunner.scenePoint(273, 74),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().survey().starMapSelectedFleetIdx() == 3, "Expected Morgrul F1 selected at slot 3"));
        addCachedClick(
                runner,
                "zoomed-attack-enter-space-combat",
                locateToolbarCommand(ToolbarCommand.ATTACK),
                Input.Buttons.LEFT,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.SPACE_COMBAT,
                            "Expected SPACE_COMBAT after zoomed ATTACK launch");
                    SmokeStepRunner.require(
                            !DesktopInputRouter.isClockLiveScreen(a.session().projection(), a.uiState()),
                            "Expected paused clock on SPACE_COMBAT");
                    SmokeStepRunner.require(
                            a.audioController().activeMusicPath().contains("ANIM/SPACE.SPD"),
                            "Expected ANIM/SPACE.SPD on SPACE_COMBAT");
                    SmokeStepRunner.require(
                            DesktopToolbarResolver.activeToolbar(
                                            a.session().catalogue(), a.session().projection(), a.uiState())
                                    .equals(ColonyScreenHotspots.spaceCombatToolbar()),
                            "Expected single RETREAT toolbar on SPACE_COMBAT");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "06-space-combat");
                });

        runner.addClick(
                "space-combat-retreat-result",
                SmokeStepRunner.scenePoint(20, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.SPACE_COMBAT_RESULT,
                            "Expected SPACE_COMBAT_RESULT after RETREAT");
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("retreat"), "Expected retreat SFX");
                    SmokeStepRunner.require(
                            DesktopToolbarResolver.activeToolbar(
                                            a.session().catalogue(), a.session().projection(), a.uiState())
                                    .equals(ColonyScreenHotspots.spaceCombatResultToolbar()),
                            "Expected single END BATTLE toolbar on SPACE_COMBAT_RESULT");
                    assertApplied(a.session(), new GameCommand.RequestSave(2, "smoke-defer"));
                    SmokeStepRunner.require(
                            a.session().projection().saveRequestStatus() instanceof SaveRequestStatus.Deferred,
                            "Expected RequestSave deferred on SPACE_COMBAT_RESULT");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "07-space-combat-retreat-result");
                });
        runner.addClick(
                "space-combat-end-battle-and-flush",
                SmokeStepRunner.scenePoint(20, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("endbattl"),
                            "Expected endbattl SFX on END BATTLE [65]");
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.STAR_MAP
                                    && a.session().projection().saveRequestStatus()
                                            instanceof SaveRequestStatus.Written,
                            "Expected clean settlement to STAR_MAP and deferred save flush");
                });
        runner.addKeyJustPressed(
                "warprep-escape-to-command-room",
                Input.Keys.ESCAPE,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM on Escape from STAR_MAP"));
        runner.addKeyJustPressed(
                "warprep-escape-exit",
                Input.Keys.ESCAPE,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.EXITED,
                        "Expected EXITED on Escape from Command Room"));

        runner.run(app, () -> WindowPreferences.DEFAULTS);
        SmokeTestHarness.verifyPresenterClosed(app, "WarPrep");
        SmokeStepRunner.require(
                app.session().projection().activeScreen() == NavigationScreen.EXITED,
                "WarPrepDesktopSmokeTest expected EXITED");
        System.out.println("WAR_PREP_DESKTOP_FRAMES " + runner.summarySuffix());
    }

    private static SmokeStepRunner.CursorLocator locateToolbarCommand(ToolbarCommand command) {
        return (app, lw, lh) -> {
            ToolbarSlots tb = DesktopToolbarResolver.activeToolbar(
                    app.session().catalogue(), app.session().projection(), app.uiState());
            for (int i = 0; i < ToolbarSlots.SLOTS_PER_PAGE; i++) {
                if (tb.commandAt(i).filter(cmd -> cmd == command).isPresent()) {
                    return SmokeStepRunner.scenePoint((i * 48) + 20, 16).locate(app, lw, lh);
                }
            }
            throw new IllegalStateException("Toolbar command not found on Page 1: " + command);
        };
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

    private static void revealCatalogueViaSave(
            PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(session, storage, catalogue, "smoke-mc", fx -> {
            for (String sys : List.of("amnesty", "phoenix", "mirach", "antares")) {
                fx.setSystemKnowledge(sys, SystemKnowledge.EXPLORED);
            }
            fx.revealAllBodiesMinInfo(45, Map.of("amnesty.p7", 45, "amnesty.p5.m1", 100), true)
                    .activeScreenRunning("COMMAND_ROOM");
        });
    }

    private static void armInterstellarAndGroundSave(
            PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(session, storage, catalogue, "smoke-interstellar", fx -> {
            for (String sys : List.of("phoenix", "mirach", "antares")) {
                fx.resetSystemKnowledge(sys, SystemKnowledge.DISCOVERED, PlanetKnowledge.DISCOVERED, false, 0, false);
            }
            fx.markInventionsDone(List.of("hyperspace-drive", "hunter", "destroyer", "trooper", "laser-cannon"))
                    .clearPlayerFleets()
                    .upsertArmyFleet(
                            "1",
                            "Jump 1",
                            FleetStatus.ORBITING,
                            "amnesty.p5",
                            0,
                            Map.of(UnitClass.HUNTER, 2, UnitClass.DESTROYER, 2))
                    .unlockAllFleetAccess(1L, "1")
                    .appointRole(StaffRole.PILOT, "jack-benson", 20)
                    .stockHomeItems(Map.of("trooper", 5, "laser-cannon", 5))
                    .credits(200_000L);
        });
    }

    private static void armKallAndCombatSave(PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(
                session,
                storage,
                catalogue,
                "smoke-kall-combat",
                fx -> fx.setFactionRelation("morgrul", "amnesty.p7", true, FactionRelation.HOSTILE)
                        .setFactionRelation("kall", "phoenix.p3", true, FactionRelation.UNCONTACTED)
                        .upsertForeignForce(
                                "1",
                                "morgrul",
                                "amnesty.p7",
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                4)
                        .clearPlayerFleets()
                        .upsertArmyFleet(
                                "1", "Strike 1", FleetStatus.ORBITING, "amnesty.p7", 0, Map.of(UnitClass.HUNTER, 4))
                        .upsertArmyFleet(
                                "2", "Contact 2", FleetStatus.IN_TRANSIT, "phoenix.p3", 1, Map.of(UnitClass.HUNTER, 2))
                        .unlockAllFleetAccess(2L, "1")
                        .markBodyKnown("amnesty.p7", 45)
                        .markBodyKnown("phoenix.p3", 45)
                        .markInventionsDone(List.of("communicator"))
                        .appointRole(StaffRole.FIGHTER, "kyle-douglas", 20)
                        .editStoryClocks(
                                sc -> sc.toBuilder().jaanosianSosDone(true).build())
                        .credits(200_000L));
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
