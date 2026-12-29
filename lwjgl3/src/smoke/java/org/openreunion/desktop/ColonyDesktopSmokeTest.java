package org.openreunion.desktop;

import com.badlogic.gdx.Input;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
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
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.PreparedSurfaceMap;
import org.openreunion.model.HeroId;
import org.openreunion.model.LocalActor;
import org.openreunion.model.StaffRole;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.AudioPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.preferences.WindowPreferences;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionId;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonyEconomyView;
import org.openreunion.session.projection.FacilityView;
import org.openreunion.session.projection.MediaStateProjection;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PersonnelView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SpaceLocalView;
import org.openreunion.testing.OriginalMediaAssumptions;

/**
 * Multi-frame Wayland desktop smoke test exercising all real-media colony screens, dual {@code 320x200} + native
 * framebuffer pixel verification, cross-screen hold bleed-through guards, pixel-level absent-staff visibility,
 * Shift-repeat placement, in-menu saves, retained Disk rendering, and autosave slot layout.
 */
class ColonyDesktopSmokeTest {
    private static final String HOME_BODY_ID = "amnesty.p5";
    private static final int HIRE_ACCEPTANCE_WAIT_FRAMES = ((TextCatalogueLoader.loadEnglish()
                                    .get(TextKey.CANDIDATE_BIO_HIRE_ACCEPTED)
                                    .length()
                            + 1)
                    * 2)
            + 5;
    private static final int BUILDER_SEAT_X = 200;
    private static final int BUILDER_SEAT_Y = 100;
    private static final int BUILDER_SEAT_W = 46;
    private static final int BUILDER_SEAT_H = 65;

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Primary colony flow verifies screens, absent staff pixels, Shift-repeat placement, and Disk save")
    void primaryColonyFlow() throws IOException {
        Path mediaSource = OriginalMediaAssumptions.assumeFloppyDir();
        Path scratch = Files.createDirectories(tempDir.resolve("primary"));
        Path media = SmokeTestHarness.copyAdmittedMedia(mediaSource, scratch.resolve("media"));
        Path savesDir = Files.createDirectory(scratch.resolve("saves"));
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        NewGameSeed seed = NewGameSeedLoader.loadStandard(catalogue);
        Path captureDir = SmokeTestHarness.captureSubdir("colony-primary");
        SmokeTestHarness.withIsolatedLogs(scratch.resolve("logs"), () -> {
            var primaryRunner = new SmokeStepRunner(captureDir);
            runPrimaryScenario(primaryRunner, catalogue, seed, media, savesDir, scratch);
            System.out.println("COLONY_DESKTOP_SMOKE_PRIMARY_PASS " + primaryRunner.summarySuffix());
        });
    }

    @Test
    @DisplayName("Autosave colony flow persists autosaves and loads them back from Entry Disk")
    void autosaveAndEntryAutosaveFlow() throws IOException {
        Path media = OriginalMediaAssumptions.assumeFloppyDir();
        Path scratch = Files.createDirectories(tempDir.resolve("autosave"));
        Path autosaveSavesDir = Files.createDirectory(scratch.resolve("saves-autosave"));
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        NewGameSeed seed = NewGameSeedLoader.loadStandard(catalogue);
        Path captureDir = SmokeTestHarness.captureSubdir("colony-autosave");
        SmokeTestHarness.withIsolatedLogs(scratch.resolve("logs-autosave"), () -> {
            var autosaveRunner = new SmokeStepRunner(captureDir);
            runAutosaveScenario(autosaveRunner, catalogue, seed, media, autosaveSavesDir);
            System.out.println("COLONY_DESKTOP_SMOKE_AUTOSAVE_PASS " + autosaveRunner.summarySuffix());
        });
        SmokeTestHarness.withIsolatedLogs(scratch.resolve("logs-entry-autosave"), () -> {
            var entryAutosaveRunner = new SmokeStepRunner(captureDir);
            runEntryAutosaveScenario(entryAutosaveRunner, catalogue, seed, media, autosaveSavesDir);
            System.out.println("COLONY_DESKTOP_SMOKE_ENTRY_AUTOSAVE_PASS " + entryAutosaveRunner.summarySuffix());
        });
    }

    private static void runPrimaryScenario(
            SmokeStepRunner runner,
            DefinitionCatalogue catalogue,
            NewGameSeed seed,
            Path media,
            Path savesDir,
            Path scratch) {
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.REPEAT_PLACEMENT, true)
                .with(Improvement.KEYBOARD_INPUT, true);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(media);
        var storage = new FileSaveStorage(savesDir);
        PlaySession session = PlaySession.forMediaTesting(
                catalogue, seed, prefs, MediaManifestLoader.loadDefault(), SmokeStepRunner.readSmokeSeed(), storage);
        SessionId initialSessionId = session.sessionId();
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());

        var placedMineId = new AtomicReference<>("");
        var taxBefore = new AtomicInteger();
        var moraleBeforeRef = new AtomicReference<Double>();
        var attitudeBeforeRef = new AtomicReference<>("");
        var attitudePixelsBeforeRef = new AtomicReference<int[]>();
        var taxPixelsBeforeRef = new AtomicReference<int[]>();
        var facilityCountRef = new AtomicInteger();
        var droidsBeforeMine = new AtomicInteger();
        var stockBeforeMine = new AtomicInteger();

        // 1. Entry Menu -> New Game Setup -> Hero 1 -> Command Room Page 1 + bare MAIN.PIC Builder seat check
        runner.addClick(
                "entry-new-game",
                SmokeStepRunner.scenePoint(160, 62),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.NEW_GAME_SETUP,
                        "Expected NEW_GAME_SETUP after clicking New Game"));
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
                        "Expected HERO_SELECTION after clicking Next"));
        runner.addClick(
                "hero-one", SmokeStepRunner.scenePoint(240, 100), Input.Buttons.LEFT, false, (a, lw, lh, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                            "Expected COMMAND_ROOM after selecting Hero 1");
                    String waylandDisplay = System.getenv("WAYLAND_DISPLAY");
                    if (waylandDisplay != null && !waylandDisplay.isBlank()) {
                        SmokeStepRunner.require(
                                lw == 1000 && lh == 700,
                                "Expected 1000x700 logical window on Wayland, got " + lw + "x" + lh);
                        SmokeStepRunner.require(
                                fbw >= lw && fbh >= lh && (long) fbw * lh == (long) fbh * lw,
                                "Expected scaled framebuffer >= logical window on Wayland, got " + fbw + "x" + fbh);
                    }
                    SmokeStepRunner.require(
                            a.uiState().heroConfirmationSplash() == HeroId.HERO_ONE,
                            "Expected HERO_ONE confirmation splash immediately after selection");
                    CampaignView.Active active = active(a);
                    SmokeStepRunner.require(active.hero() == HeroId.HERO_ONE, "Expected HERO_ONE selected");
                    SmokeStepRunner.require(
                            active.facilityCount() == 23,
                            "Expected SAVE/INIT 23 initial facilities, got " + active.facilityCount());
                    SmokeStepRunner.require(
                            active.resources().credits() == 120_000L,
                            "Expected 120,000 initial credits, got "
                                    + active.resources().credits());
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, false, "04b-hero-splash");
                });
        runner.addIdleFrame("hero-splash-2", null);
        runner.addIdleFrame(
                "hero-splash-3",
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().heroConfirmationSplash() == HeroId.HERO_ONE,
                        "Expected HERO_ONE confirmation splash to remain active after 3 frames"));
        runner.addClick(
                "hero-splash-dismiss",
                SmokeStepRunner.scenePoint(160, 100),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().heroConfirmationSplash() == null,
                        "Expected hero confirmation splash dismissed on click"));
        runner.addMove("command-room-page1", SmokeStepRunner.scenePoint(20, 180), (a, _, _, fbw, fbh) -> {
            SmokeStepRunner.require(
                    a.uiState().heroConfirmationSplash() == null, "Expected hero confirmation splash cleared");
            SmokeStepRunner.require(a.uiState().toolbarPage() == 0, "Expected Command Room Page 1");
            int diffs = countBuilderSeatDiffPixels(a);
            SmokeStepRunner.require(
                    diffs == 0, "Unhired Builder seat must match bare MAIN.PIC (0 diff pixels), got " + diffs);
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "10-command-room-page1");
        });

        // 2. Toggle Page 2 -> hover Disk Operations -> capture 11-command-room-page2 -> toggle back to Page 1
        runner.addClick(
                "command-room-to-page2",
                SmokeStepRunner.scenePoint(300, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(a.uiState().toolbarPage() == 1, "Expected toolbar page 2"));
        runner.addMove("command-room-page2-hover", SmokeStepRunner.scenePoint(168, 16), (a, _, _, fbw, fbh) -> {
            SmokeStepRunner.require(a.uiState().toolbarPage() == 1, "Expected toolbar page 2");
            SmokeStepRunner.require(
                    "DISK OPERATIONS".equals(a.uiState().hoverCaption()),
                    "Expected DISK OPERATIONS hover caption, got: "
                            + a.uiState().hoverCaption());
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "11-command-room-page2");
        });
        runner.addClick(
                "command-room-to-page1",
                SmokeStepRunner.scenePoint(300, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) ->
                        SmokeStepRunner.require(a.uiState().toolbarPage() == 0, "Expected toolbar page 1 return"));

        // 3. Multi-frame animated door + cross-screen hold bleed-through 1 -> 2 at (175, 70)
        runner.addRelease("open-commanders:arm", SmokeStepRunner.scenePoint(175, 70), false, null);
        runner.addPress(
                "open-commanders:press",
                SmokeStepRunner.scenePoint(175, 70),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.uiState().isCommandRoomDoorAnimating(),
                            "Expected Commanders door animation active on press");
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                            "Expected COMMAND_ROOM during Commanders door animation");
                });
        int doorHoldFrames = DesktopUiState.COMMAND_ROOM_DOOR_FRAMES * DesktopUiState.COMMAND_ROOM_DOOR_TICKS_PER_FRAME;
        for (int i = 0; i < doorHoldFrames; i++) {
            boolean finalHeldFrame = i == doorHoldFrames - 1;
            runner.addPress(
                    "open-commanders:held-" + (i + 1),
                    SmokeStepRunner.scenePoint(175, 70),
                    Input.Buttons.LEFT,
                    false,
                    (a, _, _, _, _) -> {
                        if (finalHeldFrame) {
                            SmokeStepRunner.require(
                                    !a.uiState().isCommandRoomDoorAnimating(),
                                    "Expected Commanders door animation finished on final held frame");
                            SmokeStepRunner.require(
                                    a.session().projection().activeScreen() == NavigationScreen.PERSONNEL,
                                    "Expected PERSONNEL after Commanders door animation completes");
                            SmokeStepRunner.require(
                                    a.uiState().personnelSubscreen()
                                            == DesktopUiState.PersonnelSubscreen.COMMANDERS_HIRING,
                                    "Expected COMMANDERS_HIRING subscreen");
                            SmokeStepRunner.require(
                                    a.uiState().selectedCandidateId().isEmpty(),
                                    "Held pointer bleed-through across door animation must not select Candidate 2");
                        } else {
                            SmokeStepRunner.require(
                                    a.uiState().isCommandRoomDoorAnimating(),
                                    "Held press must keep Commanders door animating until completion");
                            SmokeStepRunner.require(
                                    a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                                    "Held press must remain on COMMAND_ROOM until door finishes");
                        }
                    });
        }
        runner.addRelease(
                "open-commanders:release", SmokeStepRunner.scenePoint(175, 70), false, (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.PERSONNEL,
                            "Release must remain on PERSONNEL");
                    SmokeStepRunner.require(
                            a.uiState().selectedCandidateId().isEmpty(),
                            "Releasing held pointer must leave candidate unselected");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "12-commanders");
                });

        // 4. Select Builders -> Candidate 1 (arwen-nielson) -> Hire Man -> Back -> seated Builder pixel check
        runner.addClick(
                "select-builders-1",
                SmokeStepRunner.scenePoint(120, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().selectedHireRole() == StaffRole.BUILDER, "Expected BUILDER role selected"));
        runner.addClick(
                "select-arwen",
                SmokeStepRunner.scenePoint(60, 90),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        "arwen-nielson".equals(a.uiState().selectedCandidateId()),
                        "Expected arwen-nielson selected, got: " + a.uiState().selectedCandidateId()));
        runner.addClick(
                "hire-arwen", SmokeStepRunner.scenePoint(260, 16), Input.Buttons.LEFT, false, (a, _, _, _, _) -> {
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
                            !active(a).economy().personnel().appointments().containsKey(StaffRole.BUILDER),
                            "Expected builder not yet appointed before typing finishes");
                });
        runner.addWaitUntil(
                "hire-arwen:complete",
                HIRE_ACCEPTANCE_WAIT_FRAMES,
                a -> a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            "arwen-nielson"
                                    .equals(active(a)
                                            .economy()
                                            .personnel()
                                            .appointments()
                                            .get(StaffRole.BUILDER)),
                            "Expected arwen-nielson appointed as builder");
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                            "Expected automatic return to COMMAND_ROOM after hiring arwen-nielson");
                });
        runner.addMove("command-room-seated", SmokeStepRunner.scenePoint(20, 180), (a, _, _, fbw, fbh) -> {
            int diffs = countBuilderSeatDiffPixels(a);
            SmokeStepRunner.require(
                    diffs >= 100, "Expected seated Builder >= 100 differing pixels vs bare MAIN.PIC, got " + diffs);
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "13-command-room-seated");
        });

        // 5. Click seated Builder -> Advisor Dialogue -> request course quote on release
        runner.addClick(
                "open-builder-advisor",
                SmokeStepRunner.scenePoint(215, 115),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.PERSONNEL,
                            "Expected PERSONNEL on clicking Builder advisor");
                    SmokeStepRunner.require(
                            a.uiState().personnelSubscreen() == DesktopUiState.PersonnelSubscreen.ADVISOR_DIALOGUE,
                            "Expected ADVISOR_DIALOGUE subscreen");
                    SmokeStepRunner.require(a.uiState().advisorStaffKind() == 2, "Expected Builder advisor kind 2");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "14-advisor-dialogue");
                });
        runner.addRelease("advisor-quote:arm", SmokeStepRunner.scenePoint(160, 132), false, null);
        runner.addPress(
                "advisor-quote:press",
                SmokeStepRunner.scenePoint(160, 132),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().advisorHoverRow() == 5,
                        "Expected advisor menu row 5 highlighted while pressed, got "
                                + a.uiState().advisorHoverRow()));
        runner.addRelease("advisor-quote:release", SmokeStepRunner.scenePoint(160, 132), false, (a, _, _, _, _) -> {
            SmokeStepRunner.require(
                    active(a).economy().personnel().activeQuote() instanceof PersonnelView.ActiveCourseQuoteView.Quoted,
                    "Expected course quote after releasing advisor menu row 5");
            SmokeStepRunner.require(a.uiState().advisorMenuIndex() == 2, "Expected advisor menu 2 after course quote");
            SmokeStepRunner.require(
                    a.uiState().isTypewriterTyping(),
                    "Expected advisor course quote reply typewriter active on release");
            boolean musicStopped = a.audioController().diskSyncTrackState() == AudioPreferences.TRACK_STOPPED;
            int expectedTrayFrame = musicStopped ? 22 : 0;
            SmokeStepRunner.require(
                    a.uiState().diskTrayFrameIndex() == expectedTrayFrame,
                    "Expected Disk CD tray frame "
                            + expectedTrayFrame
                            + " (musicStopped="
                            + musicStopped
                            + "), got "
                            + a.uiState().diskTrayFrameIndex());
        });

        // 6. Returnable Disk Slot 2 -> SAVE -> type 'A' -> capture 15-disk-inline-save -> Enter -> returns with Quoted
        runner.addClick(
                "advisor-open-disk",
                SmokeStepRunner.scenePoint(72, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.CAMPAIGN_DISK,
                        "Expected CAMPAIGN_DISK via returnable Disk slot 2"));
        runner.addClick(
                "disk-start-save", SmokeStepRunner.scenePoint(120, 16), Input.Buttons.LEFT, false, (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.uiState().inlineEditorKind() == DesktopUiState.InlineEditorKind.DISK_SAVE_NAME,
                            "Expected inline save editor active");
                    SmokeStepRunner.require(
                            "Save 1".equals(a.uiState().inlineText()),
                            "Expected default Save 1 label, got: " + a.uiState().inlineText());
                });
        runner.addTypedChar("disk-save-type-a", 'A', (a, _, _, fbw, fbh) -> {
            SmokeStepRunner.require(
                    "Save 1A".equals(a.uiState().inlineText()),
                    "Expected Save 1A after typing A, got: " + a.uiState().inlineText());
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "15-disk-inline-save");
        });
        runner.addKeyJustPressed("disk-save-commit", Input.Keys.ENTER, false, (a, _, _, _, _) -> {
            SmokeStepRunner.require(Files.exists(savesDir.resolve("slot-01.json")), "Expected slot-01.json written");
            SmokeStepRunner.require(
                    a.session().projection().saveRequestStatus() instanceof SaveRequestStatus.Written,
                    "Expected SaveRequestStatus.Written");
            SmokeStepRunner.require(
                    a.session().projection().activeScreen() == NavigationScreen.PERSONNEL,
                    "Expected return to PERSONNEL after inline save");
            SmokeStepRunner.require(
                    a.uiState().personnelSubscreen() == DesktopUiState.PersonnelSubscreen.ADVISOR_DIALOGUE,
                    "Expected ADVISOR_DIALOGUE restored after inline save");
            SmokeStepRunner.require(
                    active(a).economy().personnel().activeQuote() instanceof PersonnelView.ActiveCourseQuoteView.Quoted,
                    "Expected active course quote intact after inline save");
        });

        // 7. Confirm enrolment on release -> Command Room -> capture 16-command-room-away + 0 diff pixels
        runner.addRelease("confirm-course:arm", SmokeStepRunner.scenePoint(160, 95), false, null);
        runner.addPress(
                "confirm-course:press",
                SmokeStepRunner.scenePoint(160, 95),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().advisorHoverRow() == 1,
                        "Expected menu 2 row 1 highlighted while pressed, got "
                                + a.uiState().advisorHoverRow()));
        runner.addRelease("confirm-course:release", SmokeStepRunner.scenePoint(160, 95), false, (a, _, _, _, _) -> {
            SmokeStepRunner.require(
                    !active(a).economy().personnel().courses().isEmpty(),
                    "Expected active course after confirming course");
            SmokeStepRunner.require(
                    a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                    "Expected automatic return to COMMAND_ROOM after enrolment");
        });
        runner.addMove("command-room-away", SmokeStepRunner.scenePoint(20, 180), (a, _, _, fbw, fbh) -> {
            int diffs = countBuilderSeatDiffPixels(a);
            SmokeStepRunner.require(
                    diffs == 0, "Away Builder seat must match bare MAIN.PIC (0 diff pixels), got " + diffs);
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "16-command-room-away");
        });

        // 8. Hire Grade 3 Builder william-forbs -> open Colony Surface -> capture 17-surface-browse
        runner.addClick(
                "open-commanders-2",
                SmokeStepRunner.scenePoint(175, 70),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.uiState().isCommandRoomDoorAnimating(),
                            "Expected Commanders door animation on second hiring pass");
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                            "Expected COMMAND_ROOM while Commanders door animates");
                });
        runner.addWaitUntil(
                "open-commanders-2:door",
                24,
                a -> a.session().projection().activeScreen() == NavigationScreen.PERSONNEL,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            !a.uiState().isCommandRoomDoorAnimating(),
                            "Expected Commanders door animation finished on second hiring pass");
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.PERSONNEL,
                            "Expected PERSONNEL for second hiring pass");
                });
        runner.addClick(
                "select-builders-2",
                SmokeStepRunner.scenePoint(120, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().selectedHireRole() == StaffRole.BUILDER, "Expected BUILDER role"));
        runner.addClick(
                "select-forbs",
                SmokeStepRunner.scenePoint(260, 90),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        "william-forbs".equals(a.uiState().selectedCandidateId()),
                        "Expected william-forbs selected, got: " + a.uiState().selectedCandidateId()));
        runner.addClick(
                "hire-forbs", SmokeStepRunner.scenePoint(260, 16), Input.Buttons.LEFT, false, (a, _, _, _, _) -> {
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
                            "arwen-nielson"
                                    .equals(active(a)
                                            .economy()
                                            .personnel()
                                            .appointments()
                                            .get(StaffRole.BUILDER)),
                            "Expected arwen-nielson still appointed before typing finishes");
                });
        runner.addWaitUntil(
                "hire-forbs:complete",
                HIRE_ACCEPTANCE_WAIT_FRAMES,
                a -> a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            "william-forbs"
                                    .equals(active(a)
                                            .economy()
                                            .personnel()
                                            .appointments()
                                            .get(StaffRole.BUILDER)),
                            "Expected william-forbs appointed as builder");
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                            "Expected automatic return to COMMAND_ROOM after hiring william-forbs");
                });
        runner.addClick(
                "open-surface",
                SmokeStepRunner.scenePoint(150, 175),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COLONY_SURFACE,
                            "Expected COLONY_SURFACE");
                    SmokeStepRunner.require(
                            a.uiState().selectedFacilityKind() == 1,
                            "Expected initial facility kind 1, got "
                                    + a.uiState().selectedFacilityKind());
                    SmokeStepRunner.require(
                            a.uiState().surfaceScrollX() == 14 && a.uiState().surfaceScrollY() == 13,
                            "Expected COLONY_SURFACE centred on amnesty.p5 command-centre at (14, 13), got ("
                                    + a.uiState().surfaceScrollX()
                                    + ", "
                                    + a.uiState().surfaceScrollY()
                                    + ")");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "17-surface-browse");
                });
        runner.addClick(
                "surface-scroll-open-region",
                SmokeStepRunner.scenePoint(22, 145),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().surfaceScrollX() == 0 && a.uiState().surfaceScrollY() == 0,
                        "Expected radar click (22, 145) to scroll amnesty.p5 to (0, 0), got ("
                                + a.uiState().surfaceScrollX()
                                + ", "
                                + a.uiState().surfaceScrollY()
                                + ")"));

        // 9. Step to mine -> blocked click flash -> place mine (INSPECT) -> step to housing -> Shift-repeat 2+1
        int stepsToMine = countBuildableStepsForward(catalogue, HOME_BODY_ID, 1, 4);
        for (int i = 0; i < stepsToMine; i++) {
            boolean last = i == stepsToMine - 1;
            runner.addClick(
                    "surface-step-mine-" + (i + 1),
                    SmokeStepRunner.scenePoint(5, 113),
                    Input.Buttons.LEFT,
                    false,
                    last
                            ? (a, _, _, _, _) -> SmokeStepRunner.require(
                                    a.uiState().selectedFacilityKind() == 4,
                                    "Expected facility kind 4 (mine), got "
                                            + a.uiState().selectedFacilityKind())
                            : null);
        }
        runner.addClick(
                "surface-build-mine",
                SmokeStepRunner.scenePoint(20, 56),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.uiState().surfaceMode() == DesktopUiState.SurfaceMode.BUILD,
                            "Expected BUILD mode for mine");
                    facilityCountRef.set(active(a).facilityCount());
                });
        var blockedScenePoint = new AtomicReference<int[]>();
        SmokeStepRunner.CursorLocator blockedSiteLocator = (a, lw, lh) -> {
            int[] cached = blockedScenePoint.get();
            if (cached == null) {
                int[] cell = findBlockedOrOccupiedSurfaceSite(a, 3, 3);
                int sx = 93 + ((cell[0] - 1 - a.uiState().surfaceScrollX()) * 16) + 8;
                int sy = 53 + ((cell[1] - 1 - a.uiState().surfaceScrollY()) * 16) + 8;
                cached = new int[] {sx, sy};
                blockedScenePoint.set(cached);
            }
            var pt = OriginalCanvasPresenter.logicalViewport(lw, lh).sceneToViewport(cached[0] + 0.5, cached[1] + 0.5);
            return new double[] {pt.x(), pt.y()};
        };
        runner.addClick("surface-blocked-click", blockedSiteLocator, Input.Buttons.LEFT, false, (a, _, _, fbw, fbh) -> {
            SmokeStepRunner.require(
                    active(a).facilityCount() == facilityCountRef.get(),
                    "Blocked terrain click must not add a facility");
            SmokeStepRunner.require(
                    "Can't build here".equals(a.uiState().statusFlashMessage()),
                    "Expected Can't build here flash, got: " + a.uiState().statusFlashMessage());
            SmokeStepRunner.require(
                    a.uiState().surfaceMode() == DesktopUiState.SurfaceMode.BUILD,
                    "Failed placement must retain BUILD mode");
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "18-surface-error-flash");
        });
        addOpenSurfaceClick(runner, "place-mine", 3, 3, false, (a, _, _, fbw, fbh) -> {
            SmokeStepRunner.require(active(a).facilityCount() == facilityCountRef.get() + 1, "Expected mine placed");
            facilityCountRef.incrementAndGet();
            SmokeStepRunner.require(
                    a.uiState().surfaceMode() == DesktopUiState.SurfaceMode.INSPECT,
                    "Non-Shift placement must enter INSPECT mode");
            String mineId = a.uiState().inspectedFacilityId();
            SmokeStepRunner.require(!mineId.isEmpty(), "Expected inspected facility ID for placed mine");
            SmokeStepRunner.require(
                    "mine".equals(findFacilityById(a, mineId).typeId()), "Expected inspected facility to be mine");
            placedMineId.set(mineId);
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "19-surface-inspect");
        });
        runner.addClick(
                "mine-inspect-to-browse",
                SmokeStepRunner.scenePoint(120, 100),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            a.uiState().surfaceMode() == DesktopUiState.SurfaceMode.BROWSE,
                            "Clicking INSPECT viewport must return to BROWSE");
                    FacilityView mine = findFacilityById(a, placedMineId.get());
                    SmokeStepRunner.require(
                            mine.remainingWork() > 80,
                            "Expected newly placed mine in stage 3 construction, got work=" + mine.remainingWork());
                    verifyPlacedFacilityUsesStageTile(a, mine, 222, 160);
                });

        int housingKind = DesktopWorldTextCatalogue.facilityKindOrdinal("housing");
        int stepsToHousing = countBuildableStepsForward(catalogue, HOME_BODY_ID, 4, housingKind);
        for (int i = 0; i < stepsToHousing; i++) {
            boolean last = i == stepsToHousing - 1;
            runner.addClick(
                    "surface-step-housing-" + (i + 1),
                    SmokeStepRunner.scenePoint(5, 113),
                    Input.Buttons.LEFT,
                    false,
                    last
                            ? (a, _, _, _, _) -> SmokeStepRunner.require(
                                    a.uiState().selectedFacilityKind() == housingKind,
                                    "Expected facility kind " + housingKind + " (housing), got "
                                            + a.uiState().selectedFacilityKind())
                            : null);
        }
        runner.addClick(
                "surface-build-housing",
                SmokeStepRunner.scenePoint(20, 56),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().surfaceMode() == DesktopUiState.SurfaceMode.BUILD,
                        "Expected BUILD mode for housing"));
        for (int i = 0; i < 3; i++) {
            int copyIndex = i + 1;
            boolean shiftHeld = i < 2;
            addOpenSurfaceClick(runner, "place-housing-" + copyIndex, 2, 2, shiftHeld, (a, _, _, _, _) -> {
                SmokeStepRunner.require(
                        active(a).facilityCount() == facilityCountRef.get() + 1,
                        "Expected housing #" + copyIndex + " placed");
                facilityCountRef.incrementAndGet();
                DesktopUiState.SurfaceMode expectedMode =
                        shiftHeld ? DesktopUiState.SurfaceMode.BUILD : DesktopUiState.SurfaceMode.INSPECT;
                SmokeStepRunner.require(
                        a.uiState().surfaceMode() == expectedMode,
                        "Housing #" + copyIndex + " expected surfaceMode=" + expectedMode + ", got "
                                + a.uiState().surfaceMode());
            });
        }
        runner.addClick(
                "housing-inspect-to-browse",
                SmokeStepRunner.scenePoint(120, 100),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().surfaceMode() == DesktopUiState.SurfaceMode.BROWSE,
                        "Clicking housing INSPECT viewport must return to BROWSE"));

        // 10. Fast-advance Clock until placed mine completes, then test 20 -> 4 hold bleed-through and exit Mine
        SmokeStepRunner.CursorLocator advanceMineCursor = (a, lw, lh) -> {
            int sx;
            int sy;
            if (DesktopModalRenderer.hasBlockingModal(a.uiState(), a.session().projection())) {
                sx = 160;
                sy = 120;
            } else if (findFacilityById(a, placedMineId.get()).remainingWork() == 0) {
                sx = 5;
                sy = 133;
            } else {
                sx = 260;
                sy = 40;
            }
            var pt = OriginalCanvasPresenter.logicalViewport(lw, lh).sceneToViewport(sx + 0.5, sy + 0.5);
            return new double[] {pt.x(), pt.y()};
        };
        // Facility remainingWork spans 100..159; allow ample headroom plus modal & two-stage discovery dismissal steps.
        int maxClockSteps = 48;
        for (int i = 0; i < maxClockSteps; i++) {
            boolean last = i == maxClockSteps - 1;
            runner.addPreAndRender(
                    "fast-advance-mine-discovery-" + (i + 1),
                    (a, _, _) -> {
                        if (a.uiState().inlineEditorKind() == DesktopUiState.InlineEditorKind.DISCOVERY_PLANET_NAME) {
                            a.processKeyDown(Input.Keys.ENTER, false);
                        }
                    },
                    null);
            runner.addClick(
                    "fast-advance-mine-" + (i + 1),
                    advanceMineCursor,
                    Input.Buttons.RIGHT,
                    false,
                    last
                            ? (a, _, _, _, _) -> {
                                var mineNow = findFacilityById(a, placedMineId.get());
                                SmokeStepRunner.require(
                                        mineNow.remainingWork() == 0,
                                        "Expected mine construction finished within "
                                                + maxClockSteps
                                                + " hours (remainingWork="
                                                + mineNow.remainingWork()
                                                + ", notice="
                                                + active(a).pendingNotice()
                                                + ", inlineEditor="
                                                + a.uiState().inlineEditorKind()
                                                + ")");
                                SmokeStepRunner.require(
                                        !DesktopModalRenderer.hasBlockingModal(
                                                a.uiState(), a.session().projection()),
                                        "Expected no active blocking modal before entering mine");
                                SmokeStepRunner.require(
                                        a.session().projection().activeScreen() == NavigationScreen.COLONY_SURFACE,
                                        "Expected COLONY_SURFACE after fast-advancing clock");
                            }
                            : null);
        }

        SmokeStepRunner.CursorLocator mineCellLocator = (a, lw, lh) -> {
            FacilityView mine = findFacilityById(a, placedMineId.get());
            int sx = 93 + ((mine.column() - 1 - a.uiState().surfaceScrollX()) * 16) + 8;
            int sy = 53 + ((mine.row() - 1 - a.uiState().surfaceScrollY()) * 16) + 8;
            var pt = OriginalCanvasPresenter.logicalViewport(lw, lh).sceneToViewport(sx + 0.5, sy + 0.5);
            return new double[] {pt.x(), pt.y()};
        };
        runner.addRelease("open-mine:arm", mineCellLocator, false, null);
        runner.addPress("open-mine:press", mineCellLocator, Input.Buttons.LEFT, false, (a, _, _, _, _) -> {
            SmokeStepRunner.require(a.uiState().isSurfaceShowingMine(), "Expected mine view open on press");
            SmokeStepRunner.require(
                    a.uiState().selectedFacilityKind() == 4,
                    "Expected selectedFacilityKind=4 (mine) on opening mine view, got "
                            + a.uiState().selectedFacilityKind());
            droidsBeforeMine.set(
                    active(a).economy().body(HOME_BODY_ID).orElseThrow().deployedDroids());
            stockBeforeMine.set(active(a).economy().homeItemStock().getOrDefault("miner-droid", 0));
        });
        runner.addPress(
                "open-mine:held",
                mineCellLocator,
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().isSurfaceShowingMine(), "Held button must not bounce out of mine view"));
        runner.addRelease(
                "open-mine:release",
                mineCellLocator,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().isSurfaceShowingMine(), "Releasing button must keep mine view open"));
        runner.addClick(
                "deploy-miner-droid",
                SmokeStepRunner.scenePoint(120, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    int droidsAfter =
                            active(a).economy().body(HOME_BODY_ID).orElseThrow().deployedDroids();
                    int stockAfter = active(a).economy().homeItemStock().getOrDefault("miner-droid", 0);
                    SmokeStepRunner.require(
                            droidsAfter == droidsBeforeMine.get() + 1,
                            "Expected deployed miner droids "
                                    + (droidsBeforeMine.get() + 1)
                                    + " after CMD_ADD_DROIDS, got "
                                    + droidsAfter);
                    SmokeStepRunner.require(
                            stockAfter == stockBeforeMine.get() - 1,
                            "Expected miner-droid stock "
                                    + (stockBeforeMine.get() - 1)
                                    + " after CMD_ADD_DROIDS, got "
                                    + stockAfter);
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "20-mine");
                });
        runner.addClick(
                "exit-mine", SmokeStepRunner.scenePoint(160, 120), Input.Buttons.LEFT, false, (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            !a.uiState().isSurfaceShowingMine(), "Click inside mine view must return to surface");
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COLONY_SURFACE,
                            "Expected COLONY_SURFACE after exiting mine view");
                    SmokeStepRunner.require(
                            a.uiState().selectedFacilityKind() == 4,
                            "Expected selectedFacilityKind=4 (mine) retained after exiting mine view, got "
                                    + a.uiState().selectedFacilityKind());
                });
        runner.addClick(
                "surface-catalogue-info",
                SmokeStepRunner.scenePoint(42, 90),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.uiState().surfaceMode() == DesktopUiState.SurfaceMode.CATALOGUE_INFO,
                            "Expected CATALOGUE_INFO mode after clicking preview thumbnail");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "18b-surface-catalogue-info");
                });
        runner.addClick(
                "surface-catalogue-info-close",
                SmokeStepRunner.scenePoint(120, 100),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().surfaceMode() == DesktopUiState.SurfaceMode.BROWSE,
                        "Clicking CATALOGUE_INFO viewport must return to BROWSE"));
        runner.addClick(
                "surface-demolish-mode",
                SmokeStepRunner.scenePoint(64, 56),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.uiState().surfaceMode() == DesktopUiState.SurfaceMode.DEMOLISH,
                            "Expected DEMOLISH mode after clicking Destroy");
                    facilityCountRef.set(active(a).facilityCount());
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "19b-surface-demolish");
                });
        var demolishedFacilityId = new AtomicReference<>("");
        var demolishedTypeId = new AtomicReference<>("");
        var droidsBeforeDemolish = new AtomicInteger();
        var stockBeforeDemolish = new AtomicInteger();
        var demolishedScenePoint = new AtomicReference<int[]>();
        SmokeStepRunner.CursorLocator finishedFacilityLocator = (a, lw, lh) -> {
            int[] cached = demolishedScenePoint.get();
            if (cached == null) {
                int scrollX = a.uiState().surfaceScrollX();
                int scrollY = a.uiState().surfaceScrollY();
                FacilityView target = null;
                for (FacilityView f : active(a).economy().facilities()) {
                    if (HOME_BODY_ID.equals(f.bodyId())
                            && "housing".equals(f.typeId())
                            && f.remainingWork() == 0
                            && f.column() >= scrollX + 1
                            && f.column() <= scrollX + 14
                            && f.row() >= scrollY + 1
                            && f.row() <= scrollY + 9) {
                        target = f;
                    }
                }
                if (target == null) {
                    target = findFacilityById(a, placedMineId.get());
                }
                SmokeStepRunner.require(
                        target.remainingWork() == 0,
                        "Expected finished facility for demolish check, got remainingWork=" + target.remainingWork());
                demolishedFacilityId.set(target.facilityId());
                demolishedTypeId.set(target.typeId());
                droidsBeforeDemolish.set(
                        active(a).economy().body(HOME_BODY_ID).orElseThrow().deployedDroids());
                stockBeforeDemolish.set(active(a).economy().homeItemStock().getOrDefault("miner-droid", 0));
                int sx = 93 + ((target.column() - 1 - a.uiState().surfaceScrollX()) * 16) + 8;
                int sy = 53 + ((target.row() - 1 - a.uiState().surfaceScrollY()) * 16) + 8;
                cached = new int[] {sx, sy};
                demolishedScenePoint.set(cached);
            }
            var pt = OriginalCanvasPresenter.logicalViewport(lw, lh).sceneToViewport(cached[0] + 0.5, cached[1] + 0.5);
            return new double[] {pt.x(), pt.y()};
        };
        runner.addClick(
                "surface-demolish-facility", finishedFacilityLocator, Input.Buttons.LEFT, false, (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            active(a).facilityCount() == facilityCountRef.get() - 1,
                            "Demolish mode click must remove finished facility");
                    facilityCountRef.decrementAndGet();
                    boolean stillPresent = active(a).economy().facilities().stream()
                            .anyMatch(f -> demolishedFacilityId.get().equals(f.facilityId()));
                    SmokeStepRunner.require(!stillPresent, "Demolished facility ID must no longer exist");
                    if ("mine".equals(demolishedTypeId.get())) {
                        int droidsAfter = active(a)
                                .economy()
                                .body(HOME_BODY_ID)
                                .orElseThrow()
                                .deployedDroids();
                        int stockAfter = active(a).economy().homeItemStock().getOrDefault("miner-droid", 0);
                        SmokeStepRunner.require(
                                droidsAfter == droidsBeforeDemolish.get() - 1
                                        && stockAfter == stockBeforeDemolish.get() + 1,
                                "Demolishing manned mine must return excess miner droid to stock");
                    }
                });
        runner.addClick(
                "surface-demolish-done",
                SmokeStepRunner.scenePoint(64, 56),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().surfaceMode() == DesktopUiState.SurfaceMode.BROWSE,
                        "Second Destroy click must return surface to BROWSE"));
        var radarScrollX = new AtomicInteger();
        var radarScrollY = new AtomicInteger();
        runner.addClick(
                "surface-radar-scroll-far",
                SmokeStepRunner.scenePoint(55, 180),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    int sx = a.uiState().surfaceScrollX();
                    int sy = a.uiState().surfaceScrollY();
                    SmokeStepRunner.require(
                            sx > 0 || sy > 0, "Clicking lower-right radar must scroll surface off (0,0)");
                    radarScrollX.set(sx);
                    radarScrollY.set(sy);
                });
        runner.addClick(
                "surface-radar-scroll-back",
                SmokeStepRunner.scenePoint(20, 145),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    int sx = a.uiState().surfaceScrollX();
                    int sy = a.uiState().surfaceScrollY();
                    SmokeStepRunner.require(
                            sx < radarScrollX.get() || sy < radarScrollY.get(),
                            "Clicking upper-left radar must scroll back towards (0,0)");
                });

        // 11. Colony Info -> Decrease Tax -> SEE SURFACE (Mode 3) -> return to Command Room
        runner.addClick(
                "open-colony-info",
                SmokeStepRunner.scenePoint(120, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COLONY_INFO,
                            "Expected COLONY_INFO");
                    SmokeStepRunner.require(a.uiState().colonyInfoMode() == 0, "Expected Colony Info mode 0");
                    BodyEconomyView bodyBefore =
                            active(a).economy().body(HOME_BODY_ID).orElseThrow();
                    taxBefore.set(bodyBefore.taxRate());
                    moraleBeforeRef.set(bodyBefore.morale());
                    String expectedAttitude = DesktopWorldTextCatalogue.formatPopulationAttitude(bodyBefore);
                    attitudeBeforeRef.set(expectedAttitude);
                    SmokeStepRunner.require(
                            bodyBefore.morale() >= 0.0 && bodyBefore.morale() < 70.0 && !expectedAttitude.isBlank(),
                            "Expected delivered morale in 0..69 range, got " + bodyBefore.morale());
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "21-colony-info");
                    attitudePixelsBeforeRef.set(snapshotCanvasRect(a.presenter().canvas(), 97, 69, 216, 8));
                    taxPixelsBeforeRef.set(snapshotCanvasRect(a.presenter().canvas(), 97, 85, 210, 8));
                });
        runner.addClick(
                "decrease-tax", SmokeStepRunner.scenePoint(216, 16), Input.Buttons.LEFT, false, (a, _, _, fbw, fbh) -> {
                    BodyEconomyView bodyAfter =
                            active(a).economy().body(HOME_BODY_ID).orElseThrow();
                    int actualTax = bodyAfter.taxRate();
                    SmokeStepRunner.require(
                            actualTax == taxBefore.get() - 1,
                            "Expected tax rate " + (taxBefore.get() - 1) + ", got " + actualTax);
                    SmokeStepRunner.require(
                            Double.compare(bodyAfter.morale(), moraleBeforeRef.get()) == 0,
                            "Expected delivered morale unchanged immediately after tax click: before="
                                    + moraleBeforeRef.get()
                                    + ", after="
                                    + bodyAfter.morale());
                    SmokeStepRunner.require(
                            DesktopWorldTextCatalogue.formatPopulationAttitude(bodyAfter)
                                    .equals(attitudeBeforeRef.get()),
                            "Expected attitude string unchanged after tax click");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, null);
                    int attitudeDiff =
                            countCanvasRectDiffs(a.presenter().canvas(), 97, 69, 216, 8, attitudePixelsBeforeRef.get());
                    int taxDiff =
                            countCanvasRectDiffs(a.presenter().canvas(), 97, 85, 210, 8, taxPixelsBeforeRef.get());
                    SmokeStepRunner.require(
                            attitudeDiff == 0,
                            "Expected 0 differing pixels in Planet Info Attitude (97,69)-(312,76) immediately after tax click, got "
                                    + attitudeDiff);
                    SmokeStepRunner.require(
                            taxDiff > 0,
                            "Expected Tax label region (97,85)-(306,92) pixels to update after decrease-tax, got 0");
                });
        runner.addClick(
                "colony-info-see-surface",
                SmokeStepRunner.scenePoint(30, 170),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(a.uiState().colonyInfoMode() == 3, "Expected Colony Info mode 3");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "22-colony-info-surface");
                });
        runner.addClick(
                "colony-info-mode0-return",
                SmokeStepRunner.scenePoint(160, 120),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) ->
                        SmokeStepRunner.require(a.uiState().colonyInfoMode() == 0, "Expected return to mode 0"));
        // 12. Back -> Space Local Bar -> Bartender -> Returnable Disk (12 rows)
        runner.addClick(
                "colony-info-back",
                SmokeStepRunner.scenePoint(24, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected return to COMMAND_ROOM"));
        // Exclude x=233 from A2's smoke check box because A6 (233..236, 49..84) composites over column 233.
        // Track A1..A9 rects (suppressed tracks where patron is available at entry are skipped via active flags).
        int[][] barRegions = {
            {166, 52, 23, 7},
            {210, 79, 23, 25},
            {210, 57, 22, 9},
            {78, 77, 11, 13},
            {161, 78, 16, 9},
            {233, 49, 4, 36},
            {269, 56, 22, 10},
            {181, 82, 16, 17},
            {267, 88, 9, 1}
        };
        boolean[] barTrackActive = new boolean[barRegions.length];
        int[][] barEntrySnapshots = new int[barRegions.length][];
        int[] barFirstDiffSteps = new int[barRegions.length];
        Arrays.fill(barFirstDiffSteps, -1);
        runner.addClick(
                "open-space-local",
                SmokeStepRunner.scenePoint(100, 70),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.SPACE_LOCAL,
                            "Expected SPACE_LOCAL");
                    var campaign =
                            (CampaignView.Active) a.session().projection().campaign();
                    SpaceLocalView local = campaign.economy().spaceLocal();
                    // Index order: A1(always), A2(always), A3(!patron10), A4(always), A5(!patron9), A6(always),
                    // A7(always), A8(!patron7), A9(!patron3). State 2 replaces the animation with patron overlay.
                    int[] suppressingPatronOneBased = {0, 0, 10, 0, 9, 0, 0, 7, 3};
                    for (int idx = 0; idx < barRegions.length; idx++) {
                        int p = suppressingPatronOneBased[idx];
                        barTrackActive[idx] = p == 0
                                || SpaceLocalAndDiplomacyRenderer.availabilityState(local, LocalActor.fromIndex(p))
                                        != 2;
                        int[] r = barRegions[idx];
                        barEntrySnapshots[idx] =
                                snapshotCanvasRect(a.presenter().canvas(), r[0], r[1], r[2], r[3]);
                    }
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "24-space-local-bar");
                });
        for (int step = 1; step <= 60; step++) {
            int idleStep = step;
            runner.addIdleFrame("space-local-idle-" + idleStep, (a, _, _, fbw, fbh) -> {
                IndexedCanvas canvas = a.presenter().canvas();
                for (int idx = 0; idx < barRegions.length; idx++) {
                    if (!barTrackActive[idx]) {
                        continue;
                    }
                    int[] r = barRegions[idx];
                    if (barFirstDiffSteps[idx] < 0
                            && countCanvasRectDiffs(canvas, r[0], r[1], r[2], r[3], barEntrySnapshots[idx]) > 0) {
                        barFirstDiffSteps[idx] = idleStep;
                    }
                }
                if (idleStep == 10) {
                    SmokeStepRunner.require(
                            barFirstDiffSteps[0] > 0 && barFirstDiffSteps[5] > 0,
                            "Expected fast Space Local ambient animations (A1 and A6) to advance by idle frame 10");
                    SmokeStepRunner.require(
                            countCanvasRectDiffs(canvas, 210, 79, 23, 25, barEntrySnapshots[1]) == 0,
                            "Expected staggered Space Local patron animation A2 to hold frame 0 through idle frame 10");
                    SmokeStepRunner.require(
                            countCanvasRectDiffs(canvas, 78, 77, 11, 13, barEntrySnapshots[3]) == 0,
                            "Expected staggered Space Local creature animation A4 to hold frame 0 through idle frame 10");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, null);
                } else if (idleStep == 60) {
                    Set<Integer> distinctFirstSteps = new HashSet<>();
                    for (int idx = 0; idx < barFirstDiffSteps.length; idx++) {
                        if (!barTrackActive[idx]) {
                            continue;
                        }
                        SmokeStepRunner.require(
                                barFirstDiffSteps[idx] > 0,
                                "Expected Space Local region index " + idx + " (A" + (idx + 1)
                                        + ") to animate within 60 frames");
                        distinctFirstSteps.add(barFirstDiffSteps[idx]);
                    }
                    SmokeStepRunner.require(
                            distinctFirstSteps.size() >= 4,
                            "Expected staggered non-lockstep Space Local transitions, got steps="
                                    + Arrays.toString(barFirstDiffSteps));
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, null);
                }
            });
        }
        runner.addClick(
                "open-bartender",
                SmokeStepRunner.scenePoint(50, 100),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            active(a).economy().spaceLocal().pendingOffer()
                                            instanceof SpaceLocalView.PendingOfferView.Active offer
                                    && offer.actor() == LocalActor.BARTENDER
                                    && !offer.replied(),
                            "Expected unanswered bartender dialogue");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "25-space-local-talk");
                });
        runner.addClick(
                "bartender-ask-question-1",
                SmokeStepRunner.scenePoint(100, 138),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().barHoverRow() == 1,
                        "Expected Bar dialogue row 1 highlighted while pressed, got "
                                + a.uiState().barHoverRow()));
        runner.addIdleFrame("bartender-reply-settled", (a, _, _, fbw, fbh) -> {
            SmokeStepRunner.require(
                    active(a).economy().spaceLocal().pendingOffer()
                                    instanceof SpaceLocalView.PendingOfferView.Active offer
                            && offer.replied(),
                    "Expected replied Bartender dialogue after releasing question 1");
            runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, null);
        });
        runner.addWaitUntil("bartender-typewriter-done", 400, a -> !a.uiState().isTypewriterTyping(), null);
        runner.addClick(
                "bartender-acknowledge",
                SmokeStepRunner.scenePoint(100, 160),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        active(a).economy().spaceLocal().pendingOffer()
                                        instanceof SpaceLocalView.PendingOfferView.Active offer
                                && offer.actor() == LocalActor.BARTENDER
                                && !offer.replied()
                                && offer.menuIndex() == 5,
                        "Expected Bartender reply acknowledged into unanswered Menu 5"));
        runner.addClick(
                "space-local-open-disk",
                SmokeStepRunner.scenePoint(24, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.CAMPAIGN_DISK,
                            "Expected CAMPAIGN_DISK via Space Local returnable Disk slot 1");
                    boolean musicStopped = a.audioController().diskSyncTrackState() == AudioPreferences.TRACK_STOPPED;
                    DesktopUiState.DiskTrayPhase expectedPhase = musicStopped
                            ? DesktopUiState.DiskTrayPhase.IDLE_OPEN
                            : DesktopUiState.DiskTrayPhase.IDLE_CLOSED;
                    int expectedTrayFrame = musicStopped ? 22 : 0;
                    SmokeStepRunner.require(
                            a.uiState().diskTrayPhase() == expectedPhase
                                    && a.uiState().diskTrayFrameIndex() == expectedTrayFrame,
                            "Expected Disk CD tray "
                                    + expectedPhase
                                    + " at frame "
                                    + expectedTrayFrame
                                    + " (musicStopped="
                                    + musicStopped
                                    + "), got phase="
                                    + a.uiState().diskTrayPhase()
                                    + " frame="
                                    + a.uiState().diskTrayFrameIndex());
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "26-disk-12rows");
                });

        runner.addPreAndRender(
                "disk-source-offline",
                (a, _, _) -> {
                    moveUnchecked(media, scratch.resolve("offline"));
                    a.mediaRoles().evictAll();
                    a.presenter().invalidateGpu();
                },
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.CAMPAIGN_DISK
                                    && a.session().projection().mediaState() instanceof MediaStateProjection.Admitted,
                            "Disk interrupted after source removal");
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, null);
                });
        // 14. Select Slot 1 -> Load Slot 2 -> restores PERSONNEL / ADVISOR_DIALOGUE with Quoted -> Back -> Escape exit
        runner.addClick(
                "disk-select-slot-1",
                SmokeStepRunner.scenePoint(60, 66),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().diskSelectedSlot() == 1,
                        "Expected Disk slot 1 selected, got " + a.uiState().diskSelectedSlot()));
        runner.addClick(
                "disk-load-slot-1",
                SmokeStepRunner.scenePoint(72, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            !a.session().sessionId().equals(initialSessionId),
                            "Loading Slot 1 must install a fresh SessionId");
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.PERSONNEL,
                            "Loading Slot 1 must restore PERSONNEL");
                    SmokeStepRunner.require(
                            a.uiState().personnelSubscreen() == DesktopUiState.PersonnelSubscreen.ADVISOR_DIALOGUE,
                            "Loading Slot 1 must restore ADVISOR_DIALOGUE subscreen");
                    SmokeStepRunner.require(
                            active(a).economy().personnel().activeQuote()
                                    instanceof PersonnelView.ActiveCourseQuoteView.Quoted,
                            "Loading Slot 1 must preserve active Quoted course quote");
                    SmokeStepRunner.require(
                            a.uiState().advisorStaffKind() == 2,
                            "Loading Slot 1 must restore Builder advisorStaffKind=2, got "
                                    + a.uiState().advisorStaffKind());
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, null);
                    verifyAdvisorPortraitMatchesFaces(a, 2);
                });
        runner.addClick(
                "advisor-back-after-load",
                SmokeStepRunner.scenePoint(24, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Expected COMMAND_ROOM after Back from restored ADVISOR_DIALOGUE"));
        runner.addKeyJustPressed(
                "run1-escape-exit",
                Input.Keys.ESCAPE,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.EXITED,
                        "Expected EXITED on Run 1 Escape from Command Room"));

        runner.run(app, () -> WindowPreferences.DEFAULTS);
        verifyPresenterClosed(app, "Primary run");
        SmokeStepRunner.require(
                app.session().projection().activeScreen() == NavigationScreen.EXITED, "Primary run expected EXITED");
    }

    private static void runAutosaveScenario(
            SmokeStepRunner runner, DefinitionCatalogue catalogue, NewGameSeed seed, Path media, Path savesDir) {
        ImprovementSelections improvements =
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true).with(Improvement.KEYBOARD_INPUT, true);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(media);
        var storage = new FileSaveStorage(savesDir);
        PlaySession session = PlaySession.forMediaTesting(
                catalogue, seed, prefs, MediaManifestLoader.loadDefault(), SmokeStepRunner.readSmokeSeed(), storage);
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());

        runner.addClick(
                "r2-entry-new-game",
                SmokeStepRunner.scenePoint(160, 62),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.NEW_GAME_SETUP,
                        "Run 2 expected NEW_GAME_SETUP"));
        runner.addClick(
                "r2-setup-next",
                (_, lw, lh) -> {
                    DesktopUiLayout.UiRect next =
                            DesktopUiLayout.newGameSetup(lw, lh).nextButton();
                    return new double[] {next.centreX(), next.centreY()};
                },
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.HERO_SELECTION,
                        "Run 2 expected HERO_SELECTION"));
        runner.addClick(
                "r2-hero-one",
                SmokeStepRunner.scenePoint(240, 100),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Run 2 expected COMMAND_ROOM"));
        runner.addIdleFrame("r2-hero-splash-2", null);
        runner.addIdleFrame(
                "r2-hero-splash-3",
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().heroConfirmationSplash() == HeroId.HERO_ONE,
                        "Run 2 expected HERO_ONE confirmation splash to remain active after 3 frames"));
        runner.addClick(
                "r2-hero-splash-dismiss",
                SmokeStepRunner.scenePoint(160, 100),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().heroConfirmationSplash() == null,
                        "Run 2 expected hero confirmation splash dismissed on click"));
        runner.addIdleFrame(
                "r2-hero-splash-settled",
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.uiState().heroConfirmationSplash() == null,
                        "Run 2 expected hero confirmation splash cleared"));
        runner.addKeyJustPressed(
                "r2-quicksave",
                Input.Keys.F11,
                false,
                (_, _, _, _, _) -> SmokeStepRunner.require(
                        Files.exists(savesDir.resolve("autosave.json")),
                        "Expected autosave.json written by F11 QuickSave"));
        runner.addKeyJustPressed(
                "r2-open-disk",
                Input.Keys.D,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.CAMPAIGN_DISK,
                        "Run 2 expected CAMPAIGN_DISK via D"));
        runner.addClick(
                "r2-select-row-13",
                SmokeStepRunner.scenePoint(60, 170),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.uiState().diskSelectedSlot() == 13,
                            "Expected autosave row 13 selected, got "
                                    + a.uiState().diskSelectedSlot());
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "27-disk-13rows");
                });
        runner.addKeyJustPressed(
                "r2-escape-room",
                Input.Keys.ESCAPE,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                        "Run 2 expected COMMAND_ROOM on Escape"));
        runner.addKeyJustPressed(
                "r2-escape-exit",
                Input.Keys.ESCAPE,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.EXITED,
                        "Run 2 expected EXITED on Escape"));

        runner.run(app, () -> WindowPreferences.DEFAULTS);
        verifyPresenterClosed(app, "Autosave run");
        SmokeStepRunner.require(
                app.session().projection().activeScreen() == NavigationScreen.EXITED, "Autosave run expected EXITED");
    }

    private static void runEntryAutosaveScenario(
            SmokeStepRunner runner, DefinitionCatalogue catalogue, NewGameSeed seed, Path media, Path savesDir) {
        ImprovementSelections improvements =
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true).with(Improvement.KEYBOARD_INPUT, true);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(media);
        var storage = new FileSaveStorage(savesDir);
        PlaySession session = PlaySession.forMediaTesting(
                catalogue, seed, prefs, MediaManifestLoader.loadDefault(), SmokeStepRunner.readSmokeSeed(), storage);
        SessionId initialEntrySessionId = session.sessionId();
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());

        runner.addClick(
                "entry-autosave-open-disk",
                SmokeStepRunner.scenePoint(120, 90),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.ENTRY_DISK,
                        "Entry autosave run expected ENTRY_DISK"));
        runner.addClick(
                "entry-autosave-select-row-13",
                SmokeStepRunner.scenePoint(60, 170),
                Input.Buttons.LEFT,
                false,
                (a, _, _, fbw, fbh) -> {
                    SmokeStepRunner.require(
                            a.uiState().diskSelectedSlot() == 13,
                            "Entry Disk expected autosave row 13 selected, got "
                                    + a.uiState().diskSelectedSlot());
                    runner.verifyAndCaptureOriginalFrame(a, fbw, fbh, true, "28-entry-disk-13rows");
                });
        runner.addClick(
                "entry-autosave-load-row-13",
                SmokeStepRunner.scenePoint(24, 16),
                Input.Buttons.LEFT,
                false,
                (a, _, _, _, _) -> {
                    SmokeStepRunner.require(
                            !a.session().sessionId().equals(initialEntrySessionId),
                            "Entry Disk row 13 load must install a fresh SessionId");
                    SmokeStepRunner.require(
                            a.session().projection().activeScreen() == NavigationScreen.COMMAND_ROOM,
                            "Entry Disk row 13 load expected COMMAND_ROOM");
                    SmokeStepRunner.require(
                            a.session().projection().campaign() instanceof CampaignView.Active,
                            "Entry Disk row 13 load expected active campaign");
                });
        runner.addKeyJustPressed(
                "entry-autosave-escape-exit",
                Input.Keys.ESCAPE,
                false,
                (a, _, _, _, _) -> SmokeStepRunner.require(
                        a.session().projection().activeScreen() == NavigationScreen.EXITED,
                        "Entry autosave run expected EXITED on Escape"));

        runner.run(app, () -> WindowPreferences.DEFAULTS);
        verifyPresenterClosed(app, "Entry autosave run");
        SmokeStepRunner.require(
                app.session().projection().activeScreen() == NavigationScreen.EXITED,
                "Entry autosave run expected EXITED");
    }

    private static void addOpenSurfaceClick(
            SmokeStepRunner runner,
            String label,
            int cols,
            int rows,
            boolean shiftHeld,
            SmokeStepRunner.PostFrameCheck postCheck) {
        var chosenCell = new AtomicReference<int[]>();
        SmokeStepRunner.CursorLocator locator = (app, lw, lh) -> {
            int[] cell = chosenCell.get();
            if (cell == null) {
                cell = findOpenSurfaceSite(app, cols, rows);
                chosenCell.set(cell);
            }
            int sx = 93 + ((cell[0] - 1 - app.uiState().surfaceScrollX()) * 16) + 8;
            int sy = 53 + ((cell[1] - 1 - app.uiState().surfaceScrollY()) * 16) + 8;
            var pt = OriginalCanvasPresenter.logicalViewport(lw, lh).sceneToViewport(sx + 0.5, sy + 0.5);
            return new double[] {pt.x(), pt.y()};
        };
        runner.addClick(label, locator, Input.Buttons.LEFT, shiftHeld, postCheck);
    }

    private static int[] findBlockedOrOccupiedSurfaceSite(DesktopApplication app, int cols, int rows) {
        CampaignView.Active active = active(app);
        ColonyEconomyView eco = active.economy();
        String bodyId = eco.selectedBodyId();
        var desc = DesktopWorldTextCatalogue.describeBodySurface(app.session().catalogue(), bodyId);
        AdmittedMediaSet mediaSet = app.session().admittedMediaSet().orElseThrow();
        PreparedSurfaceMap map = app.mediaRoles().readSurfaceMap(mediaSet, desc.mapAsset());
        int minCol = app.uiState().surfaceScrollX() + 1;
        int minRow = app.uiState().surfaceScrollY() + 1;
        int maxCol = Math.min(minCol + 14 - 1, map.width());
        int maxRow = Math.min(minRow + 9 - 1, map.height());
        for (int r = minRow; r <= maxRow; r++) {
            for (int c = minCol; c <= maxCol; c++) {
                if (!isPatchOpen(eco, bodyId, map, c, r, cols, rows)) {
                    return new int[] {c, r};
                }
            }
        }
        throw new AssertionError("Expected blocked/occupied " + cols + "x" + rows + " site in viewport on " + bodyId);
    }

    private static int[] findOpenSurfaceSite(DesktopApplication app, int cols, int rows) {
        CampaignView.Active active = active(app);
        ColonyEconomyView eco = active.economy();
        String bodyId = eco.selectedBodyId();
        var desc = DesktopWorldTextCatalogue.describeBodySurface(app.session().catalogue(), bodyId);
        AdmittedMediaSet mediaSet = app.session().admittedMediaSet().orElseThrow();
        PreparedSurfaceMap map = app.mediaRoles().readSurfaceMap(mediaSet, desc.mapAsset());

        int minCol = app.uiState().surfaceScrollX() + 1;
        int minRow = app.uiState().surfaceScrollY() + 1;
        int maxColFull = Math.min(minCol + 14 - cols, map.width() - cols + 1);
        int maxRowFull = Math.min(minRow + 9 - rows, map.height() - rows + 1);
        int[] fullFit = scanOpenPatch(eco, bodyId, map, cols, rows, minCol, minRow, maxColFull, maxRowFull);
        if (fullFit != null) {
            return fullFit;
        }
        int maxColClick = Math.min(minCol + 14 - 1, map.width() - cols + 1);
        int maxRowClick = Math.min(minRow + 9 - 1, map.height() - rows + 1);
        int[] partialFit = scanOpenPatch(eco, bodyId, map, cols, rows, minCol, minRow, maxColClick, maxRowClick);
        if (partialFit != null) {
            return partialFit;
        }
        throw new AssertionError("Expected open " + cols + "x" + rows + " patch in current viewport on " + bodyId);
    }

    private static int[] scanOpenPatch(
            ColonyEconomyView eco,
            String bodyId,
            PreparedSurfaceMap map,
            int cols,
            int rows,
            int minCol,
            int minRow,
            int maxCol,
            int maxRow) {
        for (int r = minRow; r <= maxRow; r++) {
            for (int c = minCol; c <= maxCol; c++) {
                if (isPatchOpen(eco, bodyId, map, c, r, cols, rows)) {
                    return new int[] {c, r};
                }
            }
        }
        return null;
    }

    private static boolean isPatchOpen(
            ColonyEconomyView eco, String bodyId, PreparedSurfaceMap map, int col, int row, int cols, int rows) {
        for (int dr = 0; dr < rows; dr++) {
            for (int dc = 0; dc < cols; dc++) {
                int tc = col + dc;
                int tr = row + dr;
                if (tc < 1 || tr < 1 || tc > map.width() || tr > map.height()) {
                    return false;
                }
                if (map.tileAt(tc - 1, tr - 1) >= 12) {
                    return false;
                }
            }
        }
        for (FacilityView f : eco.facilities()) {
            if (!bodyId.equals(f.bodyId())) {
                continue;
            }
            if (f.column() < 1 || f.row() < 1 || f.column() > map.width() || f.row() > map.height()) {
                continue;
            }
            SurfaceBuildingTiles.BuildingTiles tiles = SurfaceBuildingTiles.forFacility(f.typeId());
            int fw = tiles != null ? tiles.columns() : 2;
            int fh = tiles != null ? tiles.rows() : 2;
            if (col < f.column() + fw && col + cols > f.column() && row < f.row() + fh && row + rows > f.row()) {
                return false;
            }
        }
        return true;
    }

    private static int countBuildableStepsForward(
            DefinitionCatalogue catalogue, String bodyId, int fromKindInclusive, int toKindInclusive) {
        int clicks = 0;
        for (int kind = fromKindInclusive + 1; kind <= toKindInclusive; kind++) {
            String typeId = DesktopWorldTextCatalogue.facilityTypeIdForKind(kind);
            if (DesktopWorldTextCatalogue.isFacilityBuildableOnBody(catalogue, bodyId, typeId)) {
                clicks++;
            }
        }
        return clicks;
    }

    private static int countBuilderSeatDiffPixels(DesktopApplication app) {
        AdmittedMediaSet mediaSet = app.session().admittedMediaSet().orElseThrow();
        IndexedPicture mainPic = app.mediaRoles().readIndexedPicture(mediaSet, UiScreenPictureAsset.MAIN);
        IndexedCanvas canvas = app.presenter().canvas();
        int diffs = 0;
        for (int dy = 0; dy < BUILDER_SEAT_H; dy++) {
            int y = BUILDER_SEAT_Y + dy;
            for (int dx = 0; dx < BUILDER_SEAT_W; dx++) {
                int x = BUILDER_SEAT_X + dx;
                int expected = (mainPic.indexAt(x, y - 49) + 0x40) & 0xFF;
                if (canvas.pixelAt(x, y) != expected) {
                    diffs++;
                }
            }
        }
        return diffs;
    }

    private static void verifyAdvisorPortraitMatchesFaces(DesktopApplication app, int staffKind) {
        AdmittedMediaSet mediaSet = app.session().admittedMediaSet().orElseThrow();
        IndexedPicture facesPic =
                app.mediaRoles().readIndexedPicture(mediaSet, UiScreenPictureAsset.commanderPortraitSheet(staffKind));
        int rank = CommandRoomAndPersonnelRenderer.hiredRankForKind(
                active(app).economy().personnel(), staffKind);
        SmokeStepRunner.require(
                rank >= 1 && rank <= 3,
                "Expected hired advisor rank in 1..3 for staffKind=" + staffKind + ", got " + rank);
        int srcX = 5 + ((rank - 1) * 106);
        IndexedCanvas canvas = app.presenter().canvas();
        int diffs = 0;
        for (int dy = 0; dy < 109; dy++) {
            for (int dx = 0; dx < 98; dx++) {
                int expected = (facesPic.indexAt(srcX + dx, 1 + dy) + 0x40) & 0xFF;
                if (canvas.pixelAt(5 + dx, 90 + dy) != expected) {
                    diffs++;
                }
            }
        }
        SmokeStepRunner.require(
                diffs == 0,
                "Expected restored advisor portrait FACES" + staffKind + ".PIC with 0 differing pixels, got " + diffs);
    }

    private static void verifyPlacedFacilityUsesStageTile(
            DesktopApplication app, FacilityView facility, int expectedStageOrd, int finishedOrd) {
        AdmittedMediaSet mediaSet = app.session().admittedMediaSet().orElseThrow();
        var desc = DesktopWorldTextCatalogue.describeBodySurface(app.session().catalogue(), facility.bodyId());
        IndexedPicture epulPic =
                app.mediaRoles().readIndexedPicture(mediaSet, PlanetPictureAsset.buildings(desc.terrainBinding()));
        IndexedCanvas canvas = app.presenter().canvas();
        int vc = (facility.column() - 1) - app.uiState().surfaceScrollX();
        int vr = (facility.row() - 1) - app.uiState().surfaceScrollY();
        int dstX = 93 + (vc * 16);
        int dstY = 53 + (vr * 16);
        int stageSx = (expectedStageOrd % 20) * 16;
        int stageSy = (expectedStageOrd / 20) * 16;
        int finSx = (finishedOrd % 20) * 16;
        int finSy = (finishedOrd / 20) * 16;
        int stageDiffs = 0;
        int finDiffs = 0;
        for (int py = 0; py < 16; py++) {
            for (int px = 0; px < 16; px++) {
                int actual = canvas.pixelAt(dstX + px, dstY + py);
                int expectedStage = (epulPic.indexAt(stageSx + px, stageSy + py) + 0xB0) & 0xFF;
                int expectedFin = (epulPic.indexAt(finSx + px, finSy + py) + 0xB0) & 0xFF;
                if (actual != expectedStage) {
                    stageDiffs++;
                }
                if (actual != expectedFin) {
                    finDiffs++;
                }
            }
        }
        SmokeStepRunner.require(
                stageDiffs == 0,
                "Expected construction stage tile " + expectedStageOrd + " with 0 differing pixels, got " + stageDiffs);
        SmokeStepRunner.require(
                finDiffs > 0, "Under-construction facility must not render finished tile " + finishedOrd);
    }

    private static FacilityView findFacilityById(DesktopApplication app, String facilityId) {
        Objects.requireNonNull(facilityId, "facilityId");
        for (FacilityView f : active(app).economy().facilities()) {
            if (facilityId.equals(f.facilityId())) {
                return f;
            }
        }
        throw new AssertionError("Facility not found: " + facilityId);
    }

    private static int[] snapshotCanvasRect(IndexedCanvas canvas, int x0, int y0, int w, int h) {
        int[] pixels = new int[w * h];
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                pixels[(dy * w) + dx] = canvas.pixelAt(x0 + dx, y0 + dy);
            }
        }
        return pixels;
    }

    private static int countCanvasRectDiffs(IndexedCanvas canvas, int x0, int y0, int w, int h, int[] baseline) {
        int diffs = 0;
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                if (canvas.pixelAt(x0 + dx, y0 + dy) != baseline[(dy * w) + dx]) {
                    diffs++;
                }
            }
        }
        return diffs;
    }

    private static void verifyPresenterClosed(DesktopApplication app, String runLabel) {
        OriginalCanvasPresenter presenter = app.presenter();
        SmokeStepRunner.require(presenter.isDisposed(), runLabel + " presenter not disposed after exit");
        SmokeStepRunner.require(
                presenter.cachedKey().isEmpty(), runLabel + " presenter retained cachedKey after disposal");
        SmokeStepRunner.require(presenter.uploads() >= 1L, runLabel + " expected at least 1 GPU texture upload");
        SmokeStepRunner.require(presenter.disposals() == presenter.uploads(), runLabel + " GPU texture leak detected");
        SmokeStepRunner.require(presenter.postBlitBatchCalls() == 0L, runLabel + " expected 0 post-blit batch calls");
    }

    private static void moveUnchecked(Path source, Path target) {
        try {
            Files.createDirectories(target.getParent());
            Files.move(source, target);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private static CampaignView.Active active(DesktopApplication app) {
        return (CampaignView.Active) app.session().projection().campaign();
    }
}
