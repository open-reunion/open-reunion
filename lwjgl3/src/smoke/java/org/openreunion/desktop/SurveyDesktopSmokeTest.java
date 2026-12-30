package org.openreunion.desktop;

import com.badlogic.gdx.Input;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.i18n.TextCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.PlanetPictureAsset;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.model.DiscoveryRoute;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.StaffRole;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.preferences.WindowPreferences;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.KnownBodyView;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.ManufacturingView.ManufacturingEntryView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.screen.survey.SurveyScreenHotspots;

/**
 * Multi-frame Wayland desktop smoke test exercising Research-Design, Info-Buy 3D/Picture/Select/Qty Editor, Star Map
 * system & zoomed views, Planet Info direct satellite launch overlay, Apollo {@code Info >= 10} survey & mining
 * readiness, Messages Log unread-to-viewed transitions, Campaign Disk, and Game Credits with backbuffer-exact
 * {@code 320x200 GL_NEAREST} pixel verification across Floppy and English CD editions.
 */
class SurveyDesktopSmokeTest {
    private static final String HOME_BODY_ID = "amnesty.p5";
    private static final String APOLLO_BODY_ID = "amnesty.p5.m1";

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Research-Design, Info-Buy, Star Map, satellite launch, and Messages Log render exactly")
    void runSmoke() throws IOException {
        Path mediaDir = OriginalMediaAssumptions.assumeFloppyDir();
        SmokeTestHarness.withIsolatedLogs(tempDir.resolve("logs"), () -> runScenario(mediaDir, tempDir));
    }

    private static void runScenario(Path media, Path scratch) throws IOException {
        Path captureDir = SmokeTestHarness.captureSubdir("survey");
        var runner = new SmokeStepRunner(captureDir);
        Path savesDir = scratch.resolve("saves");
        Path prefFile = scratch.resolve("config/preferences.json");
        var prefStore = PreferencesPersistence.forFile(prefFile);

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        NewGameSeed seed = NewGameSeedLoader.loadStandard(catalogue);
        ImprovementSelections improvements = ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(media);
        prefStore.save(prefs);
        SaveStorage storage = new FileSaveStorage(savesDir);
        PlaySession session = PlaySession.forMediaTesting(
                catalogue, seed, prefs, MediaManifestLoader.loadDefault(), SmokeStepRunner.readSmokeSeed(), storage);
        var app = DesktopApplication.forTesting(session, prefs, prefStore);

        // 1. Entry Menu (CHOISE.SPD held) -> New Game Setup -> Hero Selection (voice unmuted) -> Command Room
        runner.addIdleFrame("entry-menu-audio", (a, _, _, _, _) -> {
            if (a.audioController().isBackendEnabled()) {
                SmokeStepRunner.require(
                        a.audioController().isPlayingMusic()
                                && DesktopAudioController.ENTRY_MENU_MUSIC_PATH.equals(
                                        a.audioController().activeMusicPath())
                                && a.audioController().isHeroVoiceHeld(),
                        "Expected Entry Menu CHOISE.SPD active with held hero voice");
            }
        });
        runner.addClick(
                "entry-new-game", SmokeStepRunner.scenePoint(160, 62), Input.Buttons.LEFT, false, (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.NEW_GAME_SETUP,
                            "Expected NEW_GAME_SETUP after New Game click");
                    if (a.audioController().isBackendEnabled()) {
                        SmokeStepRunner.require(
                                a.audioController().isHeroVoiceHeld()
                                        && DesktopAudioController.ENTRY_MENU_MUSIC_PATH.equals(
                                                a.audioController().activeMusicPath()),
                                "Expected CHOISE.SPD held across NEW_GAME_SETUP");
                    }
                });
        runner.addClick(
                "setup-next",
                (_, lw, lh) -> {
                    DesktopUiLayout.UiRect next =
                            DesktopUiLayout.newGameSetup(lw, lh).nextButton();
                    return new double[] {next.centreX(), next.centreY()};
                },
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.HERO_SELECTION,
                            "Expected HERO_SELECTION after Setup Next");
                    if (a.audioController().isBackendEnabled()) {
                        SmokeStepRunner.require(
                                a.audioController().isPlayingMusic()
                                        && DesktopAudioController.ENTRY_MENU_MUSIC_PATH.equals(
                                                a.audioController().activeMusicPath())
                                        && !a.audioController().isHeroVoiceHeld(),
                                "Expected HERO_SELECTION CHOISE.SPD unmuted");
                    }
                });
        runner.addClick(
                "hero-one", SmokeStepRunner.scenePoint(240, 100), Input.Buttons.LEFT, false, (a, lw, lh, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                            "Expected COMMAND_ROOM after Hero 1 click");
                    if (a.audioController().isBackendEnabled()) {
                        SmokeStepRunner.require(
                                a.audioController().activeTrackNumber() == 1,
                                "Expected background Music Track 1 enabled on new game start, got "
                                        + a.audioController().activeTrackNumber());
                    }
                    String waylandDisplay = System.getenv("WAYLAND_DISPLAY");
                    if (waylandDisplay != null && !waylandDisplay.isBlank()) {
                        SmokeStepRunner.require(
                                lw == 1000 && lh == 700,
                                "Expected 1000x700 logical window on Wayland, got " + lw + "x" + lh);
                        SmokeStepRunner.require(
                                fbw >= lw && fbh >= lh,
                                "Expected scaled framebuffer >= logical window on Wayland, got " + fbw + "x" + fbh);
                    }
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, false, null);
                });
        runner.addClick(
                "hero-splash-dismiss",
                SmokeStepRunner.scenePoint(160, 100),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().heroConfirmationSplash() == null, "Expected hero splash dismissed on click"));
        runner.addMove("command-room-ready", SmokeStepRunner.scenePoint(20, 180), (a, _, _, fbw, fbh) -> {
            SmokeStepRunner.require(active(a).facilityCount() == 23, "Expected SAVE/INIT 23 facilities");
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "01-command-room");
        });

        // 2. Hire Thomas Dempsey (Developer grade 2, candidate slot 2)
        runner.addClick(
                "to-page2-commanders",
                SmokeStepRunner.scenePoint(304, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(a.uiState().toolbarPage() == 1, "Expected Command Room toolbar page 2");
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("icon"),
                            "Expected 'icon' SFX on toolbar page toggle");
                });
        runner.addClick(
                "open-commanders", SmokeStepRunner.scenePoint(24, 16), Input.Buttons.LEFT, false, (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.PERSONNEL,
                            "Expected PERSONNEL after clicking Commanders");
                    a.audioController().clearSfxHistoryForTesting();
                });
        runner.addClick(
                "reclick-pilots", SmokeStepRunner.scenePoint(72, 16), Input.Buttons.LEFT, false, (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.uiState().selectedHireRole() == StaffRole.PILOT, "Expected PILOT hire category active");
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("pilots")
                                    && !a.audioController()
                                            .sfxHistoryForTesting()
                                            .contains("x"),
                            "Expected 'pilots' voiceover (not 'x') when clicking Pilots tab immediately on entry");
                });
        runner.addClick(
                "select-developers",
                SmokeStepRunner.scenePoint(216, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.uiState().selectedHireRole() == StaffRole.DEVELOPER,
                            "Expected DEVELOPER hire category selected");
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("develope"),
                            "Expected 'develope' SFX when switching to Developers tab");
                });
        runner.addClick(
                "select-thomas",
                SmokeStepRunner.scenePoint(159, 104),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        "thomas-dempsey".equals(a.uiState().selectedCandidateId()),
                        "Expected thomas-dempsey selected, got " + a.uiState().selectedCandidateId()));
        runner.addClick(
                "hire-thomas", SmokeStepRunner.scenePoint(264, 16), Input.Buttons.LEFT, false, (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.uiState().isHireAcceptancePending(),
                            "Expected hire acceptance typing pending immediately on HIRE MAN");
                    SmokeStepRunner.require(
                            "Gladly. I accept the position.".equals(a.uiState().hireStatusReply()),
                            "Expected 'Gladly. I accept the position.' reply before debit/commit");
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.PERSONNEL,
                            "Expected PERSONNEL while typing acceptance");
                    SmokeStepRunner.require(
                            !active(a).economy().personnel().appointments().containsKey(StaffRole.DEVELOPER),
                            "Expected developer not yet appointed before typing finishes");
                });
        runner.addWaitUntil(
                "hire-thomas:complete",
                ((TextCatalogueLoader.loadEnglish()
                                                .get(TextKey.CANDIDATE_BIO_HIRE_ACCEPTED)
                                                .length()
                                        + 1)
                                * 2)
                        + 5,
                a -> a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            "thomas-dempsey"
                                    .equals(active(a)
                                            .economy()
                                            .personnel()
                                            .appointments()
                                            .get(StaffRole.DEVELOPER)),
                            "Expected thomas-dempsey appointed as developer");
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                            "Expected auto-return to COMMAND_ROOM after hiring developer");
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("welcome"),
                            "Expected 'welcome' SFX after hiring developer");
                    a.audioController().clearSfxHistoryForTesting();
                });

        // 3. Research-Design (Descriptor 3): toggle Command Room back to Page 1 -> start Satellite -> ascending 14%
        runner.addClick(
                "to-page1-after-hire",
                SmokeStepRunner.scenePoint(304, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(a.uiState().toolbarPage() == 0, "Expected Command Room toolbar page 1");
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("icon"),
                            "Expected 'icon' SFX on toolbar page toggle return");
                });
        runner.addRelease("open-research:arm", SmokeStepRunner.scenePoint(72, 16), false, null);
        runner.addPress(
                "open-research:press",
                SmokeStepRunner.scenePoint(72, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.RESEARCH,
                        "Expected RESEARCH screen"));
        runner.addPress(
                "open-research:hold-bleed-check",
                SmokeStepRunner.scenePoint(78, 60),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).economy().research().activeInventionId().isEmpty(),
                        "Held press must not bleed through to Satellite slot on RESEARCH"));
        runner.addRelease(
                "open-research:release",
                SmokeStepRunner.scenePoint(78, 60),
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).economy().research().activeInventionId().isEmpty(),
                        "Release after cross-screen hold must not select Satellite on RESEARCH"));
        runner.addClick(
                "start-satellite-research",
                SmokeStepRunner.scenePoint(78, 60),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            "satellite".equals(active(a).economy().research().activeInventionId()),
                            "Expected satellite research active");
                    ResearchProjectView sat = findResearch(a, "satellite");
                    SmokeStepRunner.require(sat.remainingWork() == 10_000, "Expected 10000 remainingWork initially");
                    SmokeStepRunner.require(sat.completedPercent() == 0, "Expected 0% completed initially");
                });
        runner.addClick(
                "research-advance-hour1",
                SmokeStepRunner.scenePoint(260, 40),
                Input.Buttons.RIGHT,
                false,
                (a, _, _, _, _) -> {
                    ResearchProjectView sat = findResearch(a, "satellite");
                    SmokeStepRunner.require(
                            sat.remainingWork() == 8_572 && sat.completedPercent() == 14,
                            "Expected ascending 14% (remainingWork=8572), got work="
                                    + sat.remainingWork()
                                    + " pct="
                                    + sat.completedPercent());
                });
        runner.addMove("research-developing-capture", SmokeStepRunner.scenePoint(0, 199), (a, _, _, fbw, fbh) -> {
            AdmittedMediaSet admitted = a.session().admittedMediaSet().orElseThrow();
            CharsetGlyphSheet charset = a.mediaRoles().readCharsetSheet(admitted);
            CharsetGlyphSheet.GlyphRegion glyphY = charset.glyphRegionFor('y');
            IndexedCanvas canvas = a.presenter().canvas();
            for (int r = 0; r < CharsetGlyphSheet.GLYPH_HEIGHT; r++) {
                for (int c = 0; c < CharsetGlyphSheet.GLYPH_WIDTH; c++) {
                    int rawPx = charset.rawPixelAt(glyphY.srcX() + c, glyphY.srcY() + r);
                    int expectedColour = switch (rawPx) {
                        case 1 -> 0x60;
                        case 2 -> 0x61;
                        default -> 0x40;
                    };
                    int actual = canvas.pixelAt(163 + c, 188 + r) & 0xFF;
                    SmokeStepRunner.require(
                            actual == expectedColour,
                            "Expected Research Physics 'y' pixel ("
                                    + (163 + c)
                                    + ","
                                    + (188 + r)
                                    + ")="
                                    + expectedColour
                                    + " got "
                                    + actual);
                }
            }
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "02-research-developing");
        });

        // 4. Advance until ResearchCompleted -> acknowledge modal -> accumulate stores from SAVE/INIT
        Predicate<DesktopApplication> satResearchNoticeArrived =
                a -> active(a).pendingNotice() instanceof PendingNoticeView.ResearchCompleted rc
                        && "satellite".equals(rc.inventionId());
        runner.addWaitUntil(
                "wait-research-completed",
                40,
                (a, _, _) -> {
                    if (!satResearchNoticeArrived.test(a)) {
                        advanceOneHourAutoAckExcept(a, p -> p instanceof PendingNoticeView.ResearchCompleted);
                    }
                },
                satResearchNoticeArrived::test,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            DesktopModalRenderer.hasBlockingModal(
                                    a.uiState(), a.session().projection()),
                            "Expected ResearchCompleted blocking modal");
                    List<String> lines = DesktopModalRenderer.formatNoticeModalLines(
                            a.mediaRoles(),
                            a.session().admittedMediaSet().orElseThrow(),
                            a.session().catalogue(),
                            active(a).pendingNotice());
                    String modalText = String.join(" ", lines);
                    SmokeStepRunner.require(
                            modalText.contains("The Satellite is ready for production")
                                    && !modalText.toLowerCase(Locale.ROOT).contains("hello")
                                    && !modalText.contains("You have invented"),
                            "Unexpected ResearchCompleted modal text: " + modalText);
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "02b-research-completed");
                });
        runner.addClick(
                "ack-research-completed",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            !(active(a).pendingNotice() instanceof PendingNoticeView.ResearchCompleted),
                            "Expected ResearchCompleted modal dismissed, still got "
                                    + active(a).pendingNotice());
                    acknowledgeResidualNonResearchNotice(a);
                    SmokeStepRunner.require(
                            !DesktopModalRenderer.hasBlockingModal(
                                    a.uiState(), a.session().projection()),
                            "Expected no blocking modal after ResearchCompleted, got notice="
                                    + active(a).pendingNotice()
                                    + " localModal="
                                    + a.uiState().localModal());
                    SmokeStepRunner.require(
                            findResearch(a, "satellite").knowledge() == ResearchKnowledge.DONE,
                            "Expected satellite knowledge DONE");
                });

        Predicate<DesktopApplication> oresReadyForSatellite = a -> {
            var res = active(a).resources();
            return res.credits() >= 780L
                    && res.detoxin() >= 37L
                    && res.energon() >= 31L
                    && res.kremir() >= 12L
                    && res.lepitium() >= 5L;
        };
        runner.addWaitUntil(
                "wait-natural-save-init-ores",
                400,
                (a, _, _) -> {
                    if (!oresReadyForSatellite.test(a)) {
                        advanceOneHourAutoAckExcept(a, _ -> false);
                    }
                },
                oresReadyForSatellite::test,
                null);

        // 5. Info-Buy (Descriptors 5, 14, 15): 3D VEC -> INFO3.PIC -> SELECT.PIC -> Buy Qty Editor (+1, OK,BUY)
        runner.addClick(
                "research-back",
                SmokeStepRunner.scenePoint(24, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM return from Research"));
        runner.addClick(
                "open-info-buy",
                SmokeStepRunner.scenePoint(24, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.INFO_BUY,
                        "Expected INFO_BUY screen"));
        runner.addMove("info-buy-vec-capture", SmokeStepRunner.scenePoint(0, 199), (a, _, _, fbw, fbh) -> {
            SmokeStepRunner.require(!a.uiState().survey().isInfoBuyShowPicture(), "Expected 3D VEC info mode");
            int shaded = 0;
            for (byte pixel : a.presenter().canvas().snapshotRegion(6, 55, 114, 115)) {
                if (Byte.toUnsignedInt(pixel) >= 0xC0 && Byte.toUnsignedInt(pixel) <= 0xEF) {
                    shaded++;
                }
            }
            SmokeStepRunner.require(shaded > 100, "Expected filled blue catalogue polygons");
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "03-info-buy-vec");
        });
        runner.addClick(
                "info-buy-see-picture",
                SmokeStepRunner.scenePoint(200, 100),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().survey().isInfoBuyShowPicture(), "Expected INFO3.PIC picture mode"));
        runner.addMove("info-buy-picture-capture", SmokeStepRunner.scenePoint(0, 199), (a, _, _, fbw, fbh) -> {
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "04-info-buy-picture");
        });
        runner.addClick(
                "info-buy-open-select",
                SmokeStepRunner.scenePoint(50, 100),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().survey().isInfoBuyListMode(), "Expected Descriptor 14 SELECT list mode"));
        runner.addMove("info-buy-select-capture", SmokeStepRunner.scenePoint(0, 199), (a, _, _, fbw, fbh) -> {
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "05-info-buy-select");
        });
        runner.addClick(
                "info-buy-open-editor",
                SmokeStepRunner.scenePoint(120, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).economy().manufacturing().editor() instanceof ActiveManufacturingEditorView.Open open
                                && "satellite".equals(open.recipeId()),
                        "Expected Buy Qty Editor open on satellite"));
        runner.addClick(
                "info-buy-add-one",
                SmokeStepRunner.scenePoint(72, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).economy().manufacturing().editor() instanceof ActiveManufacturingEditorView.Open open
                                && open.stagedQuantity() == 1
                                && open.netCreditDelta() == -780L,
                        "Expected staged quantity 1 and live -780 credit delta"));
        runner.addMove("info-buy-editor-capture", SmokeStepRunner.scenePoint(0, 199), (a, _, _, fbw, fbh) -> {
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "06-info-buy-editor");
        });
        runner.addClick(
                "info-buy-ok-buy", SmokeStepRunner.scenePoint(216, 16), Input.Buttons.LEFT, false, (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            !(active(a).economy().manufacturing().editor()
                                    instanceof ActiveManufacturingEditorView.Open),
                            "Expected Buy Qty Editor closed after OK,BUY");
                    ManufacturingEntryView sat = findManufacturing(a, "satellite");
                    SmokeStepRunner.require(
                            sat.queue() == 1 && sat.pieceWork() == 50,
                            "Expected queued satellite pieceWork=50 after OK,BUY, got queue="
                                    + sat.queue()
                                    + " pieceWork="
                                    + sat.pieceWork());
                    SmokeStepRunner.require(
                            regionContainsIndex(a.presenter().canvas(), 264, 180, 12, 8, 0xFC),
                            "Expected Time to go '5' pixels drawn in 0xFC after OK,BUY");
                });

        Predicate<DesktopApplication> satelliteInStock =
                a -> active(a).economy().homeItemStock().getOrDefault("satellite", 0) >= 1;
        runner.addWaitUntil(
                "wait-satellite-built",
                30,
                (a, _, _) -> {
                    if (!satelliteInStock.test(a)) {
                        advanceOneHourAutoAckExcept(a, _ -> false);
                    }
                },
                satelliteInStock::test,
                null);

        // 6. Command Room Info-Buy door animation (MAINA1.PIC) + Star Map (Descriptor 7)
        runner.addClick(
                "info-buy-back",
                SmokeStepRunner.scenePoint(24, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM return from Info-Buy"));
        runner.addRelease(
                "open-info-buy-door:arm",
                SmokeStepRunner.scenePoint(285, 75),
                false,
                (a, _, _, _, _) -> a.audioController().clearSfxHistoryForTesting());
        runner.addPress(
                "open-info-buy-door:press",
                SmokeStepRunner.scenePoint(285, 75),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                            "Expected COMMAND_ROOM active during MAINA1.PIC Info-Buy door animation");
                    SmokeStepRunner.require(
                            a.uiState().commandRoomDoor() == DesktopUiState.CommandRoomDoor.INFO_BUY,
                            "Expected CommandRoomDoor.INFO_BUY active on hotspot (285, 75)");
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("door2"),
                            "Expected 'door2' SFX when triggering Info-Buy door");
                });
        runner.addRelease("open-info-buy-door:release", SmokeStepRunner.scenePoint(285, 75), false, null);
        for (int i = 0; i < 11; i++) {
            boolean captureMid = (i == 10);
            runner.addIdleFrame(
                    "info-buy-door-anim-" + (i + 1),
                    captureMid
                            ? (a, _, _, fbw, fbh) -> {
                                SmokeStepRunner.require(
                                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM
                                                && a.uiState().commandRoomDoor()
                                                        == DesktopUiState.CommandRoomDoor.INFO_BUY,
                                        "Expected Info-Buy door animation still locking Command Room mid-playback");
                                runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, false, "06b-info-buy-door");
                            }
                            : null);
        }
        runner.addWaitUntil(
                "wait-info-buy-door-finish",
                30,
                a -> a.session().projection().activeScreen() == NavigationScreen.INFO_BUY,
                null);
        runner.addClick(
                "info-buy-door-back",
                SmokeStepRunner.scenePoint(24, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM return after Info-Buy door entry"));
        runner.addClick(
                "open-starmap",
                SmokeStepRunner.scenePoint(168, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.STAR_MAP,
                        "Expected STAR_MAP screen"));
        runner.addMove("starmap-system-capture", SmokeStepRunner.scenePoint(0, 199), (a, _, _, fbw, fbh) -> {
            SmokeStepRunner.require(
                    a.uiState().survey().starMapZoomedBodyId().isEmpty(), "Expected unzoomed system view");
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "07-starmap-system");
        });
        runner.addClick(
                "starmap-zoom-home",
                locateStarMapBody(HOME_BODY_ID),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        HOME_BODY_ID.equals(a.uiState().survey().starMapZoomedBodyId()),
                        "Expected Star Map zoomed onto New Earth, got "
                                + a.uiState().survey().starMapZoomedBodyId()));
        runner.addMove("starmap-zoomed-capture", SmokeStepRunner.scenePoint(0, 199), (a, _, _, fbw, fbh) -> {
            verifyZoomedHomeStarMapPixels(a);
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "08-starmap-zoomed");
        });

        // 7. Right-click Apollo -> Planet Info (Descriptor 8) -> ADD SATELLITE -> SZATELIT/SAT1 overlay -> dismiss
        runner.addClick(
                "starmap-apollo-info",
                locateStarMapBody(APOLLO_BODY_ID),
                Input.Buttons.RIGHT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COLONY_INFO,
                            "Expected COLONY_INFO on right-clicking Apollo");
                    SmokeStepRunner.require(
                            APOLLO_BODY_ID.equals(active(a).economy().selectedBodyId()),
                            "Expected Apollo selected on Planet Info");
                });
        runner.addMove(
                "hover-add-satellite",
                SmokeStepRunner.scenePoint(168, 16),
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        "ADD SATELLITE".equals(a.uiState().hoverCaption()),
                        "Expected ADD SATELLITE caption, got " + a.uiState().hoverCaption()));
        var satelliteStartStep = new AtomicInteger(-1);
        runner.addClick(
                "launch-apollo-satellite",
                SmokeStepRunner.scenePoint(168, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.uiState().survey().isSatelliteAnimActive(),
                            "Expected SZATELIT/SAT1 launch overlay active");
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("sat1"),
                            "Expected 'sat1' SFX on ADD SATELLITE launch");
                    SmokeStepRunner.require(
                            SurveyUiState.SATELLITE_TICKS_PER_STEP == 2 && SurveyUiState.SATELLITE_END_HOLD_TICKS == 60,
                            "Expected calibrated satellite launch pacing 2 ticks/step + 60 end-hold ticks");
                    satelliteStartStep.set(a.uiState().survey().satelliteAnimStep());
                });
        runner.addMove("satellite-launch-capture", SmokeStepRunner.scenePoint(0, 199), (a, _, _, fbw, fbh) -> {
            SmokeStepRunner.require(
                    a.uiState().survey().isSatelliteAnimActive(), "Expected launch overlay still active for capture");
            SmokeStepRunner.require(
                    a.uiState().survey().satelliteAnimStep() == satelliteStartStep.get() + 1,
                    "Expected satellite overlay step to advance by 1 across 2 ticks/step");
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "09-satellite-launch");
        });
        runner.addClick(
                "dismiss-satellite-launch",
                SmokeStepRunner.scenePoint(160, 100),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        !a.uiState().survey().isSatelliteAnimActive(), "Expected launch overlay dismissed on click"));
        runner.addMove("planet-info-satellite-capture", SmokeStepRunner.scenePoint(0, 199), (a, _, _, fbw, fbh) -> {
            SmokeStepRunner.require(
                    active(a)
                            .economy()
                            .recon()
                            .bodySatellites()
                            .getOrDefault(APOLLO_BODY_ID, SatelliteState.NONE)
                            .equals(SatelliteState.REGULAR),
                    "Expected Apollo satellite count == 1");
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "10-planet-info-satellite");
        });

        // 8. Advance hours until Apollo crosses Info >= 10 (MINING_READY modal) -> acknowledge -> Messages Log (11)
        Predicate<DesktopApplication> apolloMiningNoticeArrived =
                a -> active(a).pendingNotice() instanceof PendingNoticeView.ReconNotice rn
                        && APOLLO_BODY_ID.equals(rn.bodyId())
                        && "MINING_READY".equals(rn.kind());
        runner.addWaitUntil(
                "wait-apollo-mining-ready",
                400,
                (a, _, _) -> {
                    if (!apolloMiningNoticeArrived.test(a)) {
                        advanceOneHourAutoAckExcept(
                                a,
                                p -> p instanceof PendingNoticeView.ReconNotice rn
                                        && APOLLO_BODY_ID.equals(rn.bodyId())
                                        && "MINING_READY".equals(rn.kind()));
                    }
                },
                apolloMiningNoticeArrived::test,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        DesktopModalRenderer.hasBlockingModal(
                                a.uiState(), a.session().projection()),
                        "Expected Apollo MINING_READY blocking modal"));
        runner.addClick(
                "ack-apollo-mining-ready",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    KnownBodyView apollo = findKnownBody(a, APOLLO_BODY_ID);
                    SmokeStepRunner.require(apollo.infoLevel() >= 10, "Expected Apollo infoLevel >= 10");
                    SmokeStepRunner.require(apollo.miningReady(), "Expected Apollo miningReady == true");
                });
        runner.addClick(
                "planet-info-back",
                SmokeStepRunner.scenePoint(24, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM return from Planet Info"));
        runner.addClick(
                "open-messages-log",
                SmokeStepRunner.scenePoint(264, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.MESSAGES_LOG,
                        "Expected MESSAGES_LOG screen"));
        runner.addMove("messages-log-unread-capture", SmokeStepRunner.scenePoint(0, 199), (a, _, _, fbw, fbh) -> {
            SmokeStepRunner.require(!active(a).economy().messages().isEmpty(), "Expected non-empty Messages Log");
            var admitted = a.session().admittedMediaSet().orElseThrow();
            List<String> renderedLines = new ArrayList<>();
            for (var msg : active(a).economy().messages()) {
                renderedLines.addAll(DesktopResearchAndLogTextCatalogue.formatMessageLogLines(
                        a.mediaRoles(), admitted, a.session().catalogue(), msg));
            }
            String joinedLog = String.join(" ", renderedLines);
            SmokeStepRunner.require(
                    !joinedLog.contains("Message line "),
                    "Messages Log must decode MESSAGE_LINE entries without raw 'Message line ' fallback: " + joinedLog);
            boolean hasMessageLine2 = active(a).economy().messages().stream()
                    .anyMatch(m -> "MESSAGE_LINE".equals(m.kind()) && m.messageLine() == 2);
            if (hasMessageLine2) {
                SmokeStepRunner.require(
                        joinedLog.contains("ores on the planet"),
                        "Expected decoded TEXT/MESSAGE.TXT line 2 in Messages Log: " + joinedLog);
            }
            SmokeStepRunner.require(
                    regionContainsIndex(a.presenter().canvas(), 10, 57, 300, 8, 0xFC),
                    "Expected unread message highlighted in 0xFC");
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "11-messages-log");
        });
        runner.addClick(
                "messages-log-back",
                SmokeStepRunner.scenePoint(24, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM return committing read cutoff"));
        runner.addClick(
                "reopen-messages-log",
                SmokeStepRunner.scenePoint(264, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.MESSAGES_LOG,
                        "Expected MESSAGES_LOG reopen"));
        runner.addMove("messages-log-viewed-check", SmokeStepRunner.scenePoint(0, 199), (a, _, _, _, _) -> {
            IndexedCanvas canvas = a.presenter().canvas();
            SmokeStepRunner.require(
                    !regionContainsIndex(canvas, 10, 57, 300, 8, 0xFC),
                    "Expected previously unread message cleared from 0xFC");
            SmokeStepRunner.require(
                    regionContainsIndex(canvas, 10, 57, 300, 8, 0xF9), "Expected viewed message rendered in 0xF9");
        });
        runner.addClick(
                "messages-log-exit-to-room",
                SmokeStepRunner.scenePoint(24, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM return before Disk"));

        // 9. Campaign Disk (Descriptor 12) -> Game Credits (Descriptor 10)
        runner.addClick(
                "room-to-page2-disk",
                SmokeStepRunner.scenePoint(304, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().toolbarPage() == 1, "Expected Command Room page 2 for Disk"));
        runner.addClick(
                "open-campaign-disk",
                SmokeStepRunner.scenePoint(168, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.CAMPAIGN_DISK,
                        "Expected CAMPAIGN_DISK screen"));
        runner.addMove("disk-audio-capture", SmokeStepRunner.scenePoint(0, 199), (a, _, _, fbw, fbh) -> {
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "12-disk-audio");
        });
        runner.addRelease("open-credits:arm", SmokeStepRunner.scenePoint(168, 16), false, null);
        runner.addPress(
                "open-credits:press",
                SmokeStepRunner.scenePoint(168, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.uiState().survey().isCreditsSubscreenActive(), "Expected Credits subscreen active");
                    a.audioController().clearSfxHistoryForTesting();
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, false, null);
                });
        runner.addRelease(
                "open-credits:release",
                SmokeStepRunner.scenePoint(168, 16),
                false,
                (a, _, _, fbw, fbh) -> runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, false, null));
        for (int i = 0; i < 40; i++) {
            boolean checkChirp = (i == 39);
            runner.addIdleFrame("credits-typewriter-wait-" + (i + 1), (a, _, _, fbw, fbh) -> {
                if (checkChirp) {
                    SmokeStepRunner.require(
                            a.audioController().sfxHistoryForTesting().contains("kiiro"),
                            "Expected 'kiiro' SFX emitted by Credits typewriter");
                }
                runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, false, null);
            });
        }
        runner.addRelease(
                "complete-credits-typewriter:arm",
                SmokeStepRunner.scenePoint(160, 100),
                false,
                (a, _, _, fbw, fbh) -> runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, false, null));
        runner.addPress(
                "complete-credits-typewriter:press",
                SmokeStepRunner.scenePoint(160, 100),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(!a.uiState().isTypewriterTyping(), "Expected Credits typewriter finished");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, null);
                });
        runner.addRelease("complete-credits-typewriter:release", SmokeStepRunner.scenePoint(160, 100), false, null);
        runner.addMove("credits-capture", SmokeStepRunner.scenePoint(0, 199), (a, _, _, fbw, fbh) -> {
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "13-credits");
        });
        runner.addClick(
                "credits-back",
                SmokeStepRunner.scenePoint(24, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM after exiting Credits"));
        runner.addClick(
                "open-planet-main-arrow-sfx",
                SmokeStepRunner.scenePoint(150, 175),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COLONY_SURFACE,
                            "Expected COLONY_SURFACE from Command Room hotspot");
                    a.audioController().clearSfxHistoryForTesting();
                });
        runner.addClick(
                "planet-main-arrow-down-x",
                SmokeStepRunner.scenePoint(5, 113),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.audioController().sfxHistoryForTesting().contains("x"),
                        "Expected 'x' SFX on Planet Main Invention Down arrow step"));
        runner.addClick(
                "planet-main-arrow-back",
                SmokeStepRunner.scenePoint(24, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM return from Planet Main"));
        runner.addClick(
                "open-space-local-ambient",
                SmokeStepRunner.scenePoint(100, 70),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.SPACE_LOCAL,
                            "Expected SPACE_LOCAL from Command Room hotspot");
                    a.audioController().clearSfxHistoryForTesting();
                });
        runner.addWaitUntil(
                "wait-space-local-ambient",
                12,
                (a, _, _) -> a.audioController().drainVoicesForTesting(),
                a -> a.audioController().sfxHistoryForTesting().stream()
                        .anyMatch(s ->
                                s.startsWith("local") && s.length() == 6 && s.charAt(5) >= '1' && s.charAt(5) <= '8'),
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.SPACE_LOCAL,
                        "Expected SPACE_LOCAL active while checking local1..8 ambient"));
        runner.addClick(
                "space-local-ambient-back",
                SmokeStepRunner.scenePoint(24, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM return from Space Local"));
        runner.addKeyJustPressed(
                "survey-escape-exit",
                Input.Keys.ESCAPE,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.EXITED,
                        "Expected EXITED on Escape from Command Room"));

        runner.run(app, () -> WindowPreferences.DEFAULTS);
        SmokeTestHarness.verifyPresenterClosed(app, "Survey");
        SmokeStepRunner.require(
                app.session().projection().activeScreen() == NavigationScreen.EXITED,
                "Survey run expected EXITED screen");
    }

    private static SmokeStepRunner.CursorLocator locateStarMapBody(String bodyId) {
        return (app, lw, lh) -> {
            List<SurveyScreenHotspots.StarMapBodyPlacement> placements =
                    StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                            app.session().catalogue(),
                            active(app),
                            app.uiState().survey());
            for (SurveyScreenHotspots.StarMapBodyPlacement p : placements) {
                if (bodyId.equals(p.bodyId())) {
                    int sx = p.x() + (p.size() / 2);
                    int sy = p.y() + (p.size() / 2);
                    var vp = OriginalCanvasPresenter.logicalViewport(lw, lh).sceneToViewport(sx + 0.5, sy + 0.5);
                    return new double[] {vp.x(), vp.y()};
                }
            }
            throw new IllegalStateException("Body placement not visible on Star Map: " + bodyId);
        };
    }

    private static void advanceOneHourAutoAckExcept(DesktopApplication app, Predicate<PendingNoticeView> keepNotice) {
        for (int guard = 0; guard < 16; guard++) {
            PendingNoticeView pn = active(app).pendingNotice();
            if (!(pn instanceof PendingNoticeView.None)) {
                if (keepNotice.test(pn)) {
                    return;
                }
                acknowledgeSingleNotice(app, pn);
                continue;
            }
            break;
        }
        int startHours = active(app).elapsedHours();
        for (int guard = 0; guard < 8 && active(app).elapsedHours() == startHours; guard++) {
            PendingNoticeView pn = active(app).pendingNotice();
            if (!(pn instanceof PendingNoticeView.None)) {
                if (keepNotice.test(pn)) {
                    return;
                }
                acknowledgeSingleNotice(app, pn);
                continue;
            }
            if (!active(app).owedHourPending() && active(app).opportunityCounter() < 100) {
                app.dispatchFromUi(new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            }
            app.dispatchFromUi(new GameCommand.AdvanceOpportunity(Phase.WAITING));
        }
        PendingNoticeView after = active(app).pendingNotice();
        if (!(after instanceof PendingNoticeView.None) && !keepNotice.test(after)) {
            acknowledgeSingleNotice(app, after);
        }
    }

    private static void acknowledgeResidualNonResearchNotice(DesktopApplication app) {
        for (int guard = 0; guard < 16; guard++) {
            PendingNoticeView pn = active(app).pendingNotice();
            if (pn instanceof PendingNoticeView.None || pn instanceof PendingNoticeView.ResearchCompleted) {
                return;
            }
            acknowledgeSingleNotice(app, pn);
        }
    }

    private static void acknowledgeSingleNotice(DesktopApplication app, PendingNoticeView pn) {
        if (pn instanceof PendingNoticeView.DiscoveryPrompt(String id, String _, DiscoveryRoute _, String name)) {
            app.dispatchFromUi(new GameCommand.AcknowledgeDiscoveryNaming(id, name));
            return;
        }
        String noticeId = switch (pn) {
            case PendingNoticeView.IdeaReady(String id, String _) -> id;
            case PendingNoticeView.CourseCompleted(String id, StaffRole _) -> id;
            case PendingNoticeView.CivilNotice(String id, String _, String _, LocalisedText _, boolean _) -> id;
            case PendingNoticeView.LocalJobReturned(String id, String _, LocalisedText _) -> id;
            case PendingNoticeView.ResearchCompleted(String id, String _) -> id;
            case PendingNoticeView.ResearchAdvisory(String id, String _, int _) -> id;
            case PendingNoticeView.MoonExploration(String id, String _, boolean _, String _) -> id;
            case PendingNoticeView.ReconNotice(String id, String _, String _, LocalisedText _, String _) -> id;
            case PendingNoticeView.SatelliteTheft(String id, LocalisedText _) -> id;
            case PendingNoticeView.FirstContact contact -> contact.noticeId();
            case PendingNoticeView.StoryMessageLine storyMsg -> storyMsg.noticeId();
            case PendingNoticeView.ColonyFounded founded -> founded.noticeId();
            case PendingNoticeView.CampaignAlert alert -> alert.noticeId();
            case PendingNoticeView.DiscoveryPrompt _, PendingNoticeView.None _ -> "";
        };
        if (!noticeId.isBlank()) {
            app.session()
                    .gateway()
                    .submit(CommandEnvelope.of(
                            app.session().sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.AcknowledgeNotice(noticeId)));
        }
    }

    private static void verifyZoomedHomeStarMapPixels(DesktopApplication app) {
        AdmittedMediaSet admitted = app.session().admittedMediaSet().orElseThrow();
        IndexedCanvas canvas = app.presenter().canvas();
        IndexedPicture hatter2 = app.mediaRoles().readIndexedPicture(admitted, PlanetPictureAsset.backdrop(2));
        IndexedPicture hatter4 = app.mediaRoles().readIndexedPicture(admitted, PlanetPictureAsset.backdrop(4));
        IndexedPicture napr1 = app.mediaRoles().readIndexedPicture(admitted, PlanetPictureAsset.starSystem(1));
        for (int r = 0; r < 7; r++) {
            for (int c = 0; c < 7; c++) {
                int flagRaw = hatter4.indexAt(9 + c, 34 + r);
                int expected;
                if (flagRaw != 0) {
                    expected = (flagRaw + 0x40) & 0xFF;
                } else {
                    int planetRaw = napr1.indexAt(192 + c, 1 + r);
                    expected = planetRaw != 0
                            ? ((planetRaw + 0x80) & 0xFF)
                            : ((hatter2.indexAt(144 + c, 59 + r) + 0x40) & 0xFF);
                }
                int actual = canvas.pixelAt(144 + c, 108 + r);
                SmokeStepRunner.require(
                        actual == expected,
                        "Expected zoomed New Earth owner insignia pixel mismatch at ("
                                + (144 + c)
                                + ","
                                + (108 + r)
                                + "): expected="
                                + expected
                                + " actual="
                                + actual);
            }
        }
        for (int r = 0; r < 9; r++) {
            for (int c = 0; c < 33; c++) {
                int expected = (hatter2.indexAt(270 + c, 5 + r) + 0x40) & 0xFF;
                int actual = canvas.pixelAt(270 + c, 54 + r);
                SmokeStepRunner.require(
                        actual == expected,
                        "Expected clean HATTER2 right-panel pixel at ("
                                + (270 + c)
                                + ","
                                + (54 + r)
                                + "): expected="
                                + expected
                                + " actual="
                                + actual);
            }
        }
    }

    private static boolean regionContainsIndex(IndexedCanvas canvas, int x0, int y0, int w, int h, int targetIndex) {
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                if (canvas.pixelAt(x0 + dx, y0 + dy) == targetIndex) {
                    return true;
                }
            }
        }
        return false;
    }

    private static ManufacturingEntryView findManufacturing(DesktopApplication app, String recipeId) {
        return active(app).economy().manufacturing().entries().stream()
                .filter(e -> recipeId.equals(e.recipeId()))
                .findFirst()
                .orElseThrow();
    }

    private static ResearchProjectView findResearch(DesktopApplication app, String inventionId) {
        return active(app).economy().research().projects().stream()
                .filter(p -> inventionId.equals(p.inventionId()))
                .findFirst()
                .orElseThrow();
    }

    private static KnownBodyView findKnownBody(DesktopApplication app, String bodyId) {
        return active(app).knownBodies().stream()
                .filter(b -> bodyId.equals(b.bodyId()))
                .findFirst()
                .orElseThrow();
    }

    private static CampaignView.Active active(DesktopApplication app) {
        return (CampaignView.Active) app.session().projection().campaign();
    }
}
