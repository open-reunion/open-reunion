package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.badlogic.gdx.Input;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.model.DiscoveryRoute;
import org.openreunion.model.HeroId;
import org.openreunion.model.StaffRole;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.PersonnelView;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.time.OpportunityGate;
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;

class StatefulInputAndExclusionsTest {
    private static final int VP_W = 1000;
    private static final int VP_H = 700;

    private enum CommandersEntry {
        DOOR,
        TOOLBAR,
        COMMAND_AND_RELOAD
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(CommandersEntry.class)
    @DisplayName(
            "Commanders opens hiring after leaving an unpaid university offer, even after revisiting specialisation")
    void commandersAfterUnpaidOffer(CommandersEntry entry, @TempDir Path tempDir) {
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                91L,
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);
            app.dispatchFromUi(new GameCommand.OpenPersonnel());
            app.dispatchFromUi(new GameCommand.HireCandidate("thomas-dempsey"));
            app.dispatchFromUi(new GameCommand.ReturnToCommandRoom());
            clickScene(app, 60, 145);
            clickScene(app, 160, 132);
            clickScene(app, 160, 104);
            var offered = (CampaignView.Active) session.projection().campaign();
            var quote = offered.economy().personnel().activeQuote();
            assertThat(quote).isInstanceOf(PersonnelView.ActiveCourseQuoteView.Quoted.class);
            assertThat(app.uiState().advisorMenuIndex()).isEqualTo(2);
            clickScene(app, 24, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            switch (entry) {
                case COMMAND_AND_RELOAD -> {
                    app.dispatchFromUi(new GameCommand.OpenPersonnel());
                    assertThat(app.uiState().personnelSubscreen())
                            .isEqualTo(DesktopUiState.PersonnelSubscreen.COMMANDERS_HIRING);
                    var originalId = session.sessionId();
                    assertThat(app.dispatchFromUi(new GameCommand.RequestSave(1, "Hiring"))
                                    .status())
                            .isEqualTo(CommandStatus.APPLIED);
                    assertThat(app.dispatchFromUi(new GameCommand.OpenCampaignDisk())
                                    .status())
                            .isEqualTo(CommandStatus.APPLIED);
                    assertThat(app.dispatchFromUi(new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)))
                                    .status())
                            .isEqualTo(CommandStatus.APPLIED);
                    assertThat(session.sessionId()).isNotEqualTo(originalId);
                }
                case DOOR -> {
                    clickScene(app, 60, 145);
                    clickScene(app, 160, 132);
                    assertThat(app.uiState().advisorMenuIndex()).isEqualTo(3);
                    assertThat(app.uiState().advisorAnswerLine1()).isNotBlank();
                    clickScene(app, 24, 16);
                    clickScene(app, 175, 70);
                    int frames =
                            DesktopUiState.COMMAND_ROOM_DOOR_FRAMES * DesktopUiState.COMMAND_ROOM_DOOR_TICKS_PER_FRAME;
                    for (int i = 0; i < frames; i++) {
                        app.stepAnimationFrameForTesting();
                    }
                }
                case TOOLBAR -> {
                    if (app.uiState().toolbarPage() == 0) {
                        clickScene(app, 304, 16);
                    }
                    clickScene(app, 24, 16);
                }
            }
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.PERSONNEL);
            var reopened = (CampaignView.Active) session.projection().campaign();
            assertThat(reopened.resources().credits())
                    .isEqualTo(offered.resources().credits());
            assertThat(reopened.economy().personnel())
                    .isEqualTo(offered.economy().personnel());
            assertThat(app.uiState().personnelSubscreen())
                    .isEqualTo(DesktopUiState.PersonnelSubscreen.COMMANDERS_HIRING);
            assertThat(app.uiState().advisorMenuIndex()).isOne();
            assertThat(app.uiState().advisorQuestionLine()).isEmpty();
            assertThat(app.uiState().advisorAnswerLine1()).isEmpty();
            assertThat(app.uiState().advisorAnswerLine2()).isEmpty();
            clickScene(app, 175, 70);
            assertThat(app.uiState().selectedCandidateId()).isNotBlank();
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Cross-screen hold bleed-through is blocked across OPTIONS->DISK, SETUP->CHOISE, 1->2, 1->24, and 20->4")
    void crossScreenHoldBleedThroughBlockedAcrossTransitions(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();

        // 1) ENTRY_MENU (OPTIONS) -> ENTRY_DISK at (120, 90): lies over Choice 2 AND Disk Slot 3
        var menuSession = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                51L,
                SaveStorage.unavailable());
        var menuApp = DesktopApplication.forTesting(
                menuSession, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            int initialSlot = menuApp.uiState().diskSelectedSlot();
            assertThat(initialSlot).isEqualTo(1);
            pressScene(menuApp, 120, 90);
            assertThat(menuSession.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_DISK);
            holdScene(menuApp, 120, 90);
            assertThat(menuApp.uiState().diskSelectedSlot()).isEqualTo(initialSlot);
            releaseScene(menuApp, 120, 90);
            clickScene(menuApp, 120, 90);
            assertThat(menuApp.uiState().diskSelectedSlot()).isEqualTo(3);
        } finally {
            menuApp.dispose();
        }

        // 2) NEW_GAME_SETUP -> HERO_SELECTION: holding Next button coordinates into CHOISE half triggers zero hero
        // selection
        var setupSession = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                52L,
                SaveStorage.unavailable());
        var setupApp = DesktopApplication.forTesting(
                setupSession, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            clickScene(setupApp, 160, 62);
            assertThat(setupSession.projection().activeScreen()).isEqualTo(NavigationScreen.NEW_GAME_SETUP);
            var nextBtn = DesktopUiLayout.newGameSetup(VP_W, VP_H).nextButton();
            setupApp.processPointerObservation(0, nextBtn.centreX(), nextBtn.centreY(), VP_W, VP_H);
            setupApp.processPointerObservation(
                    PointerButtons.LEFT_BUTTON_BIT, nextBtn.centreX(), nextBtn.centreY(), VP_W, VP_H);
            assertThat(setupSession.projection().activeScreen()).isEqualTo(NavigationScreen.HERO_SELECTION);
            setupApp.processPointerObservation(
                    PointerButtons.LEFT_BUTTON_BIT, nextBtn.centreX(), nextBtn.centreY(), VP_W, VP_H);
            assertThat(setupSession.projection().activeScreen()).isEqualTo(NavigationScreen.HERO_SELECTION);
            setupApp.processPointerObservation(0, nextBtn.centreX(), nextBtn.centreY(), VP_W, VP_H);
            setupApp.processPointerObservation(
                    PointerButtons.LEFT_BUTTON_BIT, nextBtn.centreX(), nextBtn.centreY(), VP_W, VP_H);
            assertThat(setupSession.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        } finally {
            setupApp.dispose();
        }

        // 3) Command Room (1) -> Commanders (2) at (175, 70): lies over Hotspot 7 AND Candidate 2
        var roomSession = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                53L,
                new FileSaveStorage(tempDir));
        var roomApp = DesktopApplication.forTesting(
                roomSession, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(roomSession);
            pressScene(roomApp, 175, 70);
            assertThat(roomSession.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(roomApp.uiState().isCommandRoomDoorAnimating()).isTrue();
            int doorFrames = DesktopUiState.COMMAND_ROOM_DOOR_FRAMES * DesktopUiState.COMMAND_ROOM_DOOR_TICKS_PER_FRAME;
            for (int f = 0; f < doorFrames; f++) {
                holdScene(roomApp, 175, 70);
                roomApp.stepAnimationFrameForTesting();
            }
            assertThat(roomSession.projection().activeScreen()).isEqualTo(NavigationScreen.PERSONNEL);
            assertThat(roomApp.uiState().personnelSubscreen())
                    .isEqualTo(DesktopUiState.PersonnelSubscreen.COMMANDERS_HIRING);
            holdScene(roomApp, 175, 70);
            assertThat(roomApp.uiState().selectedCandidateId()).isEmpty();
            releaseScene(roomApp, 175, 70);
            clickScene(roomApp, 175, 70);
            assertThat(roomApp.uiState().selectedCandidateId()).isNotBlank();

            // 4) Hire Builder Arwen then return to Room and press (215, 115) -> Advisor Dialogue (24)
            clickScene(roomApp, 120, 16); // Builders
            clickScene(roomApp, 60, 90); // Arwen
            clickScene(roomApp, 260, 16); // Hire Man -> types acceptance then auto-returns to Command Room
            for (int i = 0; i < roomApp.uiState().hireAcceptanceFrames(); i++) {
                roomApp.stepAnimationFrameForTesting();
            }
            long revAtRoom = roomSession.projection().revision();
            pressScene(roomApp, 215, 115);
            assertThat(roomSession.projection().activeScreen()).isEqualTo(NavigationScreen.PERSONNEL);
            assertThat(roomApp.uiState().personnelSubscreen())
                    .isEqualTo(DesktopUiState.PersonnelSubscreen.ADVISOR_DIALOGUE);
            long revAfterEnter24 = roomSession.projection().revision();
            assertThat(revAfterEnter24).isGreaterThan(revAtRoom);
            holdScene(roomApp, 160, 129);
            assertThat(roomSession.projection().revision()).isEqualTo(revAfterEnter24);
            releaseScene(roomApp, 160, 129);

            // 5) Surface (20) -> Mine (4): place and finish a mine, then confirm holding does not bounce back
            clickScene(roomApp, 24, 16);
            roomSession
                    .gateway()
                    .submit(CommandEnvelope.of(
                            roomSession.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenPersonnel()));
            roomSession
                    .gateway()
                    .submit(CommandEnvelope.of(
                            roomSession.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.HireCandidate("william-forbs")));
            roomSession
                    .gateway()
                    .submit(CommandEnvelope.of(
                            roomSession.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToCommandRoom()));
            var minePlace = roomSession
                    .gateway()
                    .submit(CommandEnvelope.of(
                            roomSession.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.PlaceFacility("mine", "amnesty.p5", 1, 5, false)));
            assertThat(minePlace.status()).isEqualTo(CommandStatus.APPLIED);
            for (int h = 0;
                    h < 120
                            && !hasFinishedMine((CampaignView.Active)
                                    roomSession.projection().campaign());
                    h++) {
                roomSession
                        .gateway()
                        .submit(CommandEnvelope.of(
                                roomSession.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.BoostClock(OpportunityGate.ClockGesture.LEFT_RELEASED)));
                roomSession
                        .gateway()
                        .submit(CommandEnvelope.of(
                                roomSession.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.AdvanceOpportunity(OpportunityGate.Phase.WAITING)));
                if (roomSession.projection().campaign() instanceof CampaignView.Active activeNotice) {
                    String noticeId = extractNoticeId(activeNotice.pendingNotice());
                    if (noticeId != null) {
                        roomSession
                                .gateway()
                                .submit(CommandEnvelope.of(
                                        roomSession.sessionId(),
                                        CommandSource.HEADLESS,
                                        new GameCommand.AcknowledgeNotice(noticeId)));
                    }
                }
            }
            clickScene(roomApp, 150, 175);
            assertThat(roomSession.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);
            int[] mineCentre = findFinishedMinePixel(
                    (CampaignView.Active) roomSession.projection().campaign());
            pressScene(roomApp, mineCentre[0], mineCentre[1]);
            assertThat(roomApp.uiState().isSurfaceShowingMine()).isTrue();
            holdScene(roomApp, mineCentre[0], mineCentre[1]);
            assertThat(roomApp.uiState().isSurfaceShowingMine()).isTrue();
            releaseScene(roomApp, mineCentre[0], mineCentre[1]);
            clickScene(roomApp, mineCentre[0], mineCentre[1]);
            assertThat(roomApp.uiState().isSurfaceShowingMine()).isFalse();
        } finally {
            roomApp.dispose();
        }
    }

    @Test
    @DisplayName("Blocking modals and inline save/discovery editors lock out toolbar, arrow, clock, and scene hotspots")
    void modalsAndInlineEditorsLockOutChromeAndEnforceEditingRules(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true),
                54L,
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);

            // Hotspot 2 "SHIPS" on Colony Info now navigates directly to SHIP_INFO
            clickScene(app, 150, 175);
            clickScene(app, 120, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_INFO);
            clickScene(app, 25, 115);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SHIP_INFO);
            clickScene(app, 24, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

            // Command Room Page 2 slot 9 opens MAIN_COMPUTER and Back returns to COMMAND_ROOM
            clickScene(app, 304, 16);
            clickScene(app, 120, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.MAIN_COMPUTER);
            clickScene(app, 24, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

            // Blocking modal on Command Room: toolbar/clock clicks dismiss modal only without advancing or navigating
            app.uiState().showLocalModal("modal:lockout-1", List.of("LOCKOUT MODAL"));
            assertThat(DesktopModalRenderer.hasBlockingModal(app.uiState(), session.projection()))
                    .isTrue();
            var startDate = ((CampaignView.Active) session.projection().campaign()).date();
            // Hover stays empty; click at Clock (260, 40) only dismisses modal without advancing Clock
            hoverScene(app, 24, 16);
            assertThat(app.uiState().hoverCaption()).isEmpty();
            clickScene(app, 260, 40);
            assertThat(DesktopModalRenderer.hasBlockingModal(app.uiState(), session.projection()))
                    .isFalse();
            assertThat(((CampaignView.Active) session.projection().campaign()).date())
                    .isEqualTo(startDate);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

            // Open modal again and click Toolbar Slot 1 (24, 16): dismisses modal only, stays on COMMAND_ROOM
            app.uiState().showLocalModal("modal:lockout-2", List.of("LOCKOUT MODAL 2"));
            assertThat(DesktopModalRenderer.hasBlockingModal(app.uiState(), session.projection()))
                    .isTrue();
            clickScene(app, 24, 16);
            assertThat(DesktopModalRenderer.hasBlockingModal(app.uiState(), session.projection()))
                    .isFalse();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

            // Inline DISK_SAVE_NAME editor lockout, max 19 chars, allowed filter, Escape cancel & Enter commit
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenCampaignDisk()));
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            clickScene(app, 120, 16); // SAVE slot 1
            assertThat(app.uiState().inlineEditorKind()).isEqualTo(DesktopUiState.InlineEditorKind.DISK_SAVE_NAME);
            long revWhileEditing = session.projection().revision();

            // Toolbar slot 1 (Back), Clock, Arrow, and Audio buttons do nothing while inline editor is open
            clickScene(app, 24, 16);
            clickScene(app, 260, 40);
            clickScene(app, 300, 16);
            clickScene(app, 280, 160);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            assertThat(session.projection().revision()).isEqualTo(revWhileEditing);

            // Clear prefill and enforce max 19 length and disallowed symbols
            for (int i = 0; i < 8; i++) {
                app.processKeyDown(Input.Keys.BACKSPACE, false);
            }
            assertThat(app.uiState().inlineText()).isEmpty();
            app.processKeyTyped('#');
            app.processKeyTyped('$');
            assertThat(app.uiState().inlineText()).isEmpty();
            for (int i = 0; i < 20; i++) {
                app.processKeyTyped((char) ('A' + i));
            }
            assertThat(app.uiState().inlineText()).hasSize(19);
            assertThat(app.uiState().inlineText())
                    .startsWith("ABCDEFGHIJKLMNOPQR")
                    .endsWith("T");

            // Escape aborts save editor and exits Disk back to COMMAND_ROOM without writing
            app.processKeyDown(Input.Keys.ESCAPE, false);
            assertThat(app.uiState().inlineEditorKind()).isEqualTo(DesktopUiState.InlineEditorKind.NONE);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(app.slotLabelStore().customLabel(1)).isEmpty();

            // Re-open Campaign Disk, select SAVE, type valid label, press Enter to save and return to COMMAND_ROOM
            if (app.uiState().toolbarPage() == 0) {
                clickScene(app, 300, 16);
            }
            clickScene(app, 168, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            clickScene(app, 120, 16);
            app.processKeyDown(Input.Keys.BACKSPACE, false);
            for (char ch : "Z_09-A.B(2)'".toCharArray()) {
                app.processKeyTyped(ch);
            }
            assertThat(app.uiState().inlineText()).isEqualTo("Save Z_09-A.B(2)'");
            app.processKeyDown(Input.Keys.ENTER, false);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(app.slotLabelStore().customLabel(1)).contains("Save Z_09-A.B(2)'");

            // Discovery modal starts as ANNOUNCEMENT then transitions to max-9 inline editor
            app.uiState().syncDiscoveryPrompt("disc#2");
            assertThat(app.uiState().discoveryModalStage()).isEqualTo(DesktopUiState.DiscoveryModalStage.ANNOUNCEMENT);
            assertThat(app.uiState().inlineEditorKind()).isEqualTo(DesktopUiState.InlineEditorKind.NONE);
            app.uiState().advanceDiscoveryToNaming("disc#2", "AB_CD-EFGH I");
            app.processKeyTyped('_');
            assertThat(app.uiState().inlineText()).isEqualTo("ABCDEFGH ");
            assertThat(app.uiState().inlineEditorKind())
                    .isEqualTo(DesktopUiState.InlineEditorKind.DISCOVERY_PLANET_NAME);
            assertThat(app.uiState().inlineText()).hasSize(9);
            app.processKeyTyped('Z');
            assertThat(app.uiState().inlineText()).hasSize(9).endsWith("Z");
            app.uiState().syncDiscoveryPrompt("");
            assertThat(app.uiState().discoveryModalStage()).isEqualTo(DesktopUiState.DiscoveryModalStage.NONE);

            // Held H key advances live clock on Command Room cleanly and stays blocked on Campaign Disk
            long hoursBefore = ((CampaignView.Active) session.projection().campaign()).elapsedHours();
            for (int i = 0; i < 6; i++) {
                app.processKeyDown(Input.Keys.H, false);
            }
            assertThat(((CampaignView.Active) session.projection().campaign()).elapsedHours())
                    .isEqualTo(hoursBefore + 1);

            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenCampaignDisk()));
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            app.processKeyDown(Input.Keys.H, false);
            assertThat(((CampaignView.Active) session.projection().campaign()).elapsedHours())
                    .isEqualTo(hoursBefore + 1);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName("Hover status box (16..123, 37..44) erases cleanly back to exact TEXT.PIC pixels on shrink and exit")
    void hoverStatusBoxErasesToExactTextPicPixels(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff())
                .withMediaDirectory(floppyDir);
        var session = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);
            IndexedPicture textPic = app.mediaRoles()
                    .readIndexedPicture(session.admittedMediaSet().orElseThrow(), UiScreenPictureAsset.TEXT);

            // Switch to Page 2 so Slot 4 holds "DISK OPERATIONS" (15 chars)
            clickScene(app, 300, 16);
            hoverScene(app, 168, 16);
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().hoverCaption()).isEqualTo("DISK OPERATIONS");
            assertThat(countCyanInk(app, 16, 37, 90, 8)).isGreaterThan(30);

            // Move hover to Clock ("Game date", 9 chars): trailing (70..123, 37..44) must revert to TEXT.PIC + 0x24
            hoverScene(app, 260, 40);
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().hoverCaption()).isEqualTo("Game date");
            assertThat(countCyanInk(app, 16, 37, 54, 8)).isGreaterThan(5);
            assertMatchesTextPicRegion(app, textPic, 70, 37, 54, 8);

            // Move off-hotspot into non-interactive header band: entire (16..123, 37..44) must equal TEXT.PIC
            hoverScene(app, 200, 33);
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().hoverCaption()).isEmpty();
            assertMatchesTextPicRegion(app, textPic, 16, 37, 108, 8);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName("Startup press gate, slow vs fast Clock hold cadence, and button-switch release barrier hold")
    void startupGateClockHoldCadenceAndButtonSwitchBarrier() {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                55L,
                SaveStorage.unavailable());
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            // Startup begins disarmed while button held
            holdScene(app, 160, 62);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);
            releaseScene(app, 160, 62);
            clickScene(app, 160, 62);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.NEW_GAME_SETUP);

            enterCommandRoom(session);
            var startDate = ((CampaignView.Active) session.projection().campaign()).date();

            // Left hold on Clock advances 1 hour every 6 held frames (counter 95 -> 100)
            pressScene(app, 260, 40);
            assertThat(((CampaignView.Active) session.projection().campaign()).date())
                    .isEqualTo(startDate);
            int leftHours = 0;
            for (int f = 0; f < 12; f++) {
                var before = ((CampaignView.Active) session.projection().campaign()).date();
                holdScene(app, 260, 40);
                var after = ((CampaignView.Active) session.projection().campaign()).date();
                if (!after.equals(before)) {
                    leftHours++;
                }
            }
            assertThat(leftHours).isEqualTo(2);

            // Switching directly from held LEFT to held RIGHT without releasing drops active hold via barrier
            var dateBeforeSwitch = ((CampaignView.Active) session.projection().campaign()).date();
            var clockPt = new SceneViewport(320, 200, VP_W, VP_H).sceneToViewport(260.5, 40.5);
            app.processPointerObservation(PointerButtons.RIGHT_BUTTON_BIT, clockPt.x(), clockPt.y(), VP_W, VP_H);
            app.processPointerObservation(PointerButtons.RIGHT_BUTTON_BIT, clockPt.x(), clockPt.y(), VP_W, VP_H);
            assertThat(((CampaignView.Active) session.projection().campaign()).date())
                    .isEqualTo(dateBeforeSwitch);

            // After release, RIGHT press + 3 held frames advances 1 hour per frame (1 + 3 = 4 hours)
            app.processPointerObservation(0, clockPt.x(), clockPt.y(), VP_W, VP_H);
            var beforeFast = ((CampaignView.Active) session.projection().campaign()).date();
            app.processPointerObservation(PointerButtons.RIGHT_BUTTON_BIT, clockPt.x(), clockPt.y(), VP_W, VP_H);
            for (int f = 0; f < 3; f++) {
                app.processPointerObservation(PointerButtons.RIGHT_BUTTON_BIT, clockPt.x(), clockPt.y(), VP_W, VP_H);
            }
            var afterFast = ((CampaignView.Active) session.projection().campaign()).date();
            assertThat(afterFast.hour() - beforeFast.hour()).isEqualTo(4);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName("Disabled TRADE_ROUTES, disabled KEYBOARD_INPUT, and unmapped menus/shortcuts remain blocked")
    void negativeExtensionsAndUnmappedShortcutsGated(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var tradeOffOnly = ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true);
        var session = PlaySession.forSyntheticTesting(
                catalogue, NewGameSeedLoader.loadStandard(catalogue), tradeOffOnly, 56L, new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);

            // Route extension commands are unavailable and unnamed when TRADE_ROUTES is OFF
            for (ToolbarCommand cmd : List.of(
                    ToolbarCommand.ROUTE,
                    ToolbarCommand.ROUTE_ADD,
                    ToolbarCommand.ROUTE_DELETE,
                    ToolbarCommand.ROUTE_OK,
                    ToolbarCommand.ROUTE_UNDO)) {
                assertThat(cmd.isAvailable(false)).isFalse();
                assertThat(cmd.hoverCaption(false, app.uiState().textCatalogue()))
                        .isEmpty();
            }

            // KEYBOARD_INPUT = OFF ignores D, T, H, Space, Tab, 1..7, F2..F10, Enter, Escape, and F1/F12
            long revBeforeKeys = session.projection().revision();
            int[] blockedKeys = {
                Input.Keys.D,
                Input.Keys.T,
                Input.Keys.H,
                Input.Keys.SPACE,
                Input.Keys.TAB,
                Input.Keys.NUM_1,
                Input.Keys.NUM_2,
                Input.Keys.NUM_3,
                Input.Keys.NUM_4,
                Input.Keys.NUM_5,
                Input.Keys.NUM_6,
                Input.Keys.NUM_7,
                Input.Keys.F1,
                Input.Keys.F2,
                Input.Keys.F3,
                Input.Keys.F4,
                Input.Keys.F6,
                Input.Keys.F7,
                Input.Keys.F8,
                Input.Keys.F9,
                Input.Keys.F10,
                Input.Keys.ENTER,
                Input.Keys.ESCAPE
            };
            for (int key : blockedKeys) {
                app.processKeyDown(key, false);
            }
            assertThat(session.projection().revision()).isEqualTo(revBeforeKeys);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(app.uiState().isKeyboardFocusVisible()).isFalse();

            // AUTOSAVE = ON allows F5 QuickSave even while KEYBOARD_INPUT = OFF
            app.processKeyDown(Input.Keys.F5, false);
            assertThat(Files.exists(tempDir.resolve("autosave.json"))).isTrue();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

            // F1 remains strictly blocked even with KEYBOARD_INPUT = ON; F12 toggles Open Reunion's
            // Settings overlay cleanly without mutating campaign state or opening a gameplay modal.
            app.dispatchFromUi(new GameCommand.SetImprovement(Improvement.KEYBOARD_INPUT, true));
            long revAfterToggle = session.projection().revision();
            app.processKeyDown(Input.Keys.F1, false);
            assertThat(session.projection().revision()).isEqualTo(revAfterToggle);
            assertThat(app.isSettingsOverlayOpen()).isFalse();
            assertThat(DesktopModalRenderer.hasBlockingModal(app.uiState(), session.projection()))
                    .isFalse();

            app.processKeyDown(Input.Keys.F12, false);
            assertThat(app.isSettingsOverlayOpen()).isTrue();
            assertThat(session.projection().revision()).isEqualTo(revAfterToggle);
            assertThat(DesktopModalRenderer.hasBlockingModal(app.uiState(), session.projection()))
                    .isFalse();
            app.processKeyDown(Input.Keys.F12, false);
            assertThat(app.isSettingsOverlayOpen()).isFalse();
            assertThat(session.projection().revision()).isEqualTo(revAfterToggle);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName("Discovery planet-name modal locks out toolbar, clock, arrow, and scene clicks and commits on Enter")
    void discoveryModalLocksOutPointersAndCommitsRenameOnEnter(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                59L,
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);
            String discoveredBodyId = "";
            String defaultName = "";
            for (int step = 0; step < 6_000; step++) {
                var active = (CampaignView.Active) session.projection().campaign();
                if (active.pendingNotice()
                        instanceof
                        PendingNoticeView.DiscoveryPrompt(String _, String bodyId, DiscoveryRoute _, String name)) {
                    discoveredBodyId = bodyId;
                    defaultName = name;
                    break;
                }
                if (!(active.pendingNotice() instanceof PendingNoticeView.None)) {
                    String nid = extractNoticeId(active.pendingNotice());
                    session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.AcknowledgeNotice(nid)));
                    continue;
                }
                if (!active.owedHourPending()) {
                    session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.BoostClock(OpportunityGate.ClockGesture.LEFT_RELEASED)));
                }
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.AdvanceOpportunity(OpportunityGate.Phase.WAITING)));
            }
            assertThat(discoveredBodyId).isNotEmpty();

            hoverScene(app, 24, 16);
            long revLocked = session.projection().revision();
            assertThat(app.uiState().hoverCaption()).isEmpty();
            assertThat(app.uiState().cursorId()).isZero();
            assertThat(app.uiState().discoveryModalStage()).isEqualTo(DesktopUiState.DiscoveryModalStage.ANNOUNCEMENT);
            assertThat(app.uiState().inlineEditorKind()).isEqualTo(DesktopUiState.InlineEditorKind.NONE);

            // First click dismisses Stage 1 announcement into Stage 2 naming prompt without advancing campaign rev.
            clickScene(app, 160, 120);
            assertThat(session.projection().revision()).isEqualTo(revLocked);
            assertThat(app.uiState().discoveryModalStage()).isEqualTo(DesktopUiState.DiscoveryModalStage.NAMING);
            assertThat(app.uiState().inlineEditorKind())
                    .isEqualTo(DesktopUiState.InlineEditorKind.DISCOVERY_PLANET_NAME);

            // Toolbar slot, page arrow, clock, and scene hotspot clicks must do nothing during DISCOVERY_PLANET_NAME.
            int[][] lockProbeCoords = {{24, 16}, {300, 16}, {260, 40}, {150, 175}};
            for (int[] xy : lockProbeCoords) {
                hoverScene(app, xy[0], xy[1]);
                assertThat(app.uiState().hoverCaption()).isEmpty();
                assertThat(app.uiState().cursorId()).isZero();
                clickScene(app, xy[0], xy[1]);
            }
            assertThat(session.projection().revision()).isEqualTo(revLocked);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(app.uiState().inlineEditorKind())
                    .isEqualTo(DesktopUiState.InlineEditorKind.DISCOVERY_PLANET_NAME);

            for (int i = 0; i < defaultName.length(); i++) {
                app.processKeyDown(Input.Keys.BACKSPACE, false);
            }
            for (char c : "JadeOne".toCharArray()) {
                app.processKeyTyped(c);
            }
            app.processKeyDown(Input.Keys.ENTER, false);
            assertThat(app.uiState().inlineEditorKind()).isEqualTo(DesktopUiState.InlineEditorKind.NONE);
            var after = (CampaignView.Active) session.projection().campaign();
            assertThat(after.pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
            String targetId = discoveredBodyId;
            assertThat(after.knownBodies())
                    .anyMatch(kb -> kb.bodyId().equals(targetId) && "JadeOne".equals(kb.displayName()));
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Colony Surface edge strips, Radar drag, and right-drag continuously scroll while held and stop on release")
    void surfaceEdgeRadarAndRightDragContinuousHoldsWorkCleanly(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                60L,
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);
            clickScene(app, 150, 175);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);
            assertThat(app.uiState().surfaceScrollX()).isZero();
            assertThat(app.uiState().surfaceScrollY()).isZero();

            // Continuous Right edge scroll hold (318, 100) then release.
            pressScene(app, 318, 100);
            holdScene(app, 318, 100);
            holdScene(app, 318, 100);
            assertThat(app.uiState().surfaceScrollX()).isEqualTo(3);
            releaseScene(app, 318, 100);
            assertThat(app.uiState().activeHold()).isEqualTo(DesktopUiState.ActiveHold.NONE);
            assertThat(app.uiState().surfaceScrollX()).isEqualTo(3);

            // Continuous Down edge scroll hold (200, 198).
            pressScene(app, 200, 198);
            holdScene(app, 200, 198);
            assertThat(app.uiState().surfaceScrollY()).isEqualTo(2);
            releaseScene(app, 200, 198);

            // Left (90, 100) and Up (200, 50) edge scroll holds.
            pressScene(app, 90, 100);
            holdScene(app, 90, 100);
            assertThat(app.uiState().surfaceScrollX()).isEqualTo(1);
            releaseScene(app, 90, 100);
            pressScene(app, 200, 50);
            assertThat(app.uiState().surfaceScrollY()).isEqualTo(1);
            releaseScene(app, 200, 50);

            // Radar drag hold ((45,175) -> (65,185)).
            pressScene(app, 45, 175);
            assertThat(app.uiState().activeHold()).isEqualTo(DesktopUiState.ActiveHold.SURFACE_RADAR_DRAG);
            int scrollXAtPress = app.uiState().surfaceScrollX();
            int scrollYAtPress = app.uiState().surfaceScrollY();
            holdScene(app, 65, 185);
            assertThat(app.uiState().surfaceScrollX()).isGreaterThan(scrollXAtPress);
            assertThat(app.uiState().surfaceScrollY()).isGreaterThan(scrollYAtPress);
            releaseScene(app, 65, 185);
            assertThat(app.uiState().activeHold()).isEqualTo(DesktopUiState.ActiveHold.NONE);

            // Reset to (0,0) via top-left Radar click, then verify continuous Right-drag hold towards bottom-right.
            clickScene(app, 20, 145);
            int beforeRightDragX = app.uiState().surfaceScrollX();
            int beforeRightDragY = app.uiState().surfaceScrollY();
            pressRightScene(app, 280, 175);
            assertThat(app.uiState().activeHold()).isEqualTo(DesktopUiState.ActiveHold.SURFACE_RIGHT_DRAG);
            holdRightScene(app, 280, 175);
            assertThat(app.uiState().surfaceScrollX()).isGreaterThanOrEqualTo(beforeRightDragX + 2);
            assertThat(app.uiState().surfaceScrollY()).isGreaterThanOrEqualTo(beforeRightDragY + 2);
            releaseScene(app, 280, 175);
            assertThat(app.uiState().activeHold()).isEqualTo(DesktopUiState.ActiveHold.NONE);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Keyboard focus navigation (Tab, Arrows, Shift+Arrow, Enter across frames, 1..7, F2..F10, Surface edge pan, occlusion, H barrier)")
    void keyboardPlayFocusNavigationEdgePanShortcutsAndHeldHBarrier(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true),
                61L,
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);

            // Establish stationary physical mouse baseline at (0, 199), then advance focus with Tab / Shift+Tab.
            hoverScene(app, 0, 199);
            app.processKeyDown(Input.Keys.TAB, false);
            assertThat(app.uiState().isKeyboardFocusVisible()).isTrue();
            assertThat(app.uiState().focusTargetIndex()).isZero();
            assertThat(app.uiState().pointerSceneX()).isEqualTo(24);
            assertThat(app.uiState().pointerSceneY()).isEqualTo(16);
            assertThat(app.uiState().hoverCaption()).isEqualTo("INFO-BUY");

            // Stationary physical pointer on next frame keeps keyboard focus & focused coords alive.
            hoverScene(app, 0, 199);
            assertThat(app.uiState().isKeyboardFocusVisible()).isTrue();
            assertThat(app.uiState().pointerSceneX()).isEqualTo(24);
            assertThat(app.uiState().pointerSceneY()).isEqualTo(16);

            // Second Tab moves to index 1, Shift+Tab wraps back cleanly.
            app.processKeyDown(Input.Keys.TAB, false);
            assertThat(app.uiState().focusTargetIndex()).isEqualTo(1);
            assertThat(app.uiState().pointerSceneX()).isEqualTo(72);
            assertThat(app.uiState().pointerSceneY()).isEqualTo(16);
            app.processKeyDown(Input.Keys.TAB, true);
            assertThat(app.uiState().focusTargetIndex()).isZero();
            assertThat(app.uiState().pointerSceneX()).isEqualTo(24);

            // Physical mouse movement immediately clears focus reticle.
            hoverScene(app, 10, 190);
            assertThat(app.uiState().isKeyboardFocusVisible()).isFalse();

            // Tab + directional Arrows + Shift+Arrow 5px fine cursor nudge.
            app.processKeyDown(Input.Keys.TAB, false);
            app.processKeyDown(Input.Keys.RIGHT, false);
            assertThat(app.uiState().isKeyboardFocusVisible()).isTrue();
            int rightX = app.uiState().pointerSceneX();
            int rightY = app.uiState().pointerSceneY();
            assertThat(rightX).isGreaterThan(24);
            app.processKeyDown(Input.Keys.DOWN, false);
            assertThat(app.uiState().pointerSceneY()).isGreaterThan(rightY);
            app.processKeyDown(Input.Keys.UP, false);
            int nudgeStartX = app.uiState().pointerSceneX();
            app.processKeyDown(Input.Keys.RIGHT, true);
            assertThat(app.uiState().isKeyboardFocusVisible()).isTrue();
            assertThat(app.uiState().pointerSceneX())
                    .isEqualTo(nudgeStartX + KeyboardFocusController.FINE_CURSOR_STEP_PX);

            // Navigate Tab to slot 5 PLANET MAIN (216, 16), hold stationary physical mouse, then Enter across frames.
            hoverScene(app, 20, 190);
            assertThat(app.uiState().isKeyboardFocusVisible()).isFalse();
            for (int step = 0; step < 5; step++) {
                app.processKeyDown(Input.Keys.TAB, false);
            }
            assertThat(app.uiState().pointerSceneX()).isEqualTo(216);
            assertThat(app.uiState().pointerSceneY()).isEqualTo(16);
            hoverScene(app, 20, 190);
            assertThat(app.uiState().pointerSceneX()).isEqualTo(216);
            assertThat(app.uiState().isKeyboardFocusVisible()).isTrue();
            app.processKeyDown(Input.Keys.ENTER, false);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);

            // Held H across screen transition must stay blocked until H is released.
            assertThat(app.uiState().isClockHoldKeyBlockedUntilRelease()).isTrue();
            int oppBefore = ((CampaignView.Active) session.projection().campaign()).opportunityCounter();
            app.processKeyHeldForTesting(Input.Keys.H);
            assertThat(((CampaignView.Active) session.projection().campaign()).opportunityCounter())
                    .isEqualTo(oppBefore);
            app.processKeyReleasedForTesting(Input.Keys.H);
            app.processKeyDown(Input.Keys.H, false);
            app.processKeyHeldForTesting(Input.Keys.H);
            assertThat(((CampaignView.Active) session.projection().campaign()).opportunityCounter())
                    .isGreaterThan(oppBefore);

            // Colony Surface outer-edge arrow pans by 1 tile without moving off edge tile.
            app.uiState().setKeyboardPointerLocation(309, 61, true);
            app.processKeyDown(Input.Keys.RIGHT, false);
            assertThat(app.uiState().surfaceScrollX()).isEqualTo(1);
            assertThat(app.uiState().pointerSceneX()).isEqualTo(309);
            app.uiState().setKeyboardPointerLocation(101, 189, true);
            app.processKeyDown(Input.Keys.DOWN, false);
            assertThat(app.uiState().surfaceScrollY()).isEqualTo(1);
            assertThat(app.uiState().pointerSceneY()).isEqualTo(189);
            app.processKeyDown(Input.Keys.LEFT, false);
            assertThat(app.uiState().surfaceScrollX()).isZero();
            app.uiState().setKeyboardPointerLocation(101, 61, true);
            app.processKeyDown(Input.Keys.UP, false);
            assertThat(app.uiState().surfaceScrollY()).isZero();

            // F2 returns to Command Room, 7 toggles Page 2, NUM_4 opens Disk, Escape returns, F6/F8 jump cleanly.
            app.processKeyDown(Input.Keys.F2, false);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            app.processKeyDown(Input.Keys.NUM_7, false);
            assertThat(app.uiState().toolbarPage()).isEqualTo(1);
            app.processKeyDown(Input.Keys.NUM_4, false);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            app.processKeyDown(Input.Keys.ESCAPE, false);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            app.processKeyDown(Input.Keys.F8, false);
            assertThat(app.uiState().isCommandRoomDoorAnimating()).isTrue();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            for (int f = 0; f < 24 && app.uiState().isCommandRoomDoorAnimating(); f++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().isCommandRoomDoorAnimating()).isFalse();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.PERSONNEL);
            app.processKeyDown(Input.Keys.F6, false);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_LOCAL);

            // Every scene focus target on Space Local Bar lands on its intended hotspot without occlusion.
            List<KeyboardFocusController.FocusTarget> barTargets =
                    KeyboardFocusController.computeFocusTargets(app, session.projection(), app.uiState());
            int sceneTargetCount = 0;
            for (var target : barTargets) {
                if (target.y() >= 49) {
                    app.uiState().setKeyboardPointerLocation(target.x(), target.y(), true);
                    new DesktopInputRouter().refreshHoverAtCurrentPointer(app, session.projection(), app.uiState());
                    assertThat(app.uiState().hoverCaption()).isNotBlank();
                    sceneTargetCount++;
                }
            }
            assertThat(sceneTargetCount).isGreaterThanOrEqualTo(3);
        } finally {
            app.dispose();
        }
    }

    private static int countCyanInk(DesktopApplication app, int x0, int y0, int w, int h) {
        int count = 0;
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                int idx = app.presenter().canvas().pixelAt(x0 + dx, y0 + dy);
                if (idx >= 0x34 && idx <= 0x36) {
                    count++;
                }
            }
        }
        return count;
    }

    private static void assertMatchesTextPicRegion(
            DesktopApplication app, IndexedPicture textPic, int x0, int y0, int w, int h) {
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                int sx = x0 + dx;
                int sy = y0 + dy;
                int expected = (textPic.indexAt(sx, sy - 32) + 0x24) & 0xFF;
                int actual = app.presenter().canvas().pixelAt(sx, sy);
                assertThat(actual).isEqualTo(expected);
                assertThat(actual < 0x34 || actual > 0x36).isTrue();
            }
        }
    }

    private static boolean hasFinishedMine(CampaignView.Active active) {
        return active.economy().facilities().stream()
                .anyMatch(f -> "amnesty.p5".equals(f.bodyId())
                        && f.remainingWork() == 0
                        && ("mine".equals(f.typeId()) || "miner-station".equals(f.typeId())));
    }

    private static String extractNoticeId(PendingNoticeView notice) {
        return switch (notice) {
            case PendingNoticeView.IdeaReady(String id, String _) -> id;
            case PendingNoticeView.CourseCompleted(String id, StaffRole _) -> id;
            case PendingNoticeView.LocalJobReturned(String id, String _, LocalisedText _) -> id;
            case PendingNoticeView.CivilNotice(String id, String _, String _, LocalisedText _, boolean _) -> id;
            case PendingNoticeView.DiscoveryPrompt(String id, String _, DiscoveryRoute _, String _) -> id;
            case PendingNoticeView.ResearchCompleted(String id, String _) -> id;
            case PendingNoticeView.ResearchAdvisory(String id, String _, int _) -> id;
            case PendingNoticeView.MoonExploration(String id, String _, boolean _, String _) -> id;
            case PendingNoticeView.ReconNotice(String id, String _, String _, LocalisedText _, String _) -> id;
            case PendingNoticeView.SatelliteTheft(String id, LocalisedText _) -> id;
            case PendingNoticeView.FirstContact contact -> contact.noticeId();
            case PendingNoticeView.StoryMessageLine storyMsg -> storyMsg.noticeId();
            case PendingNoticeView.ColonyFounded founded -> founded.noticeId();
            case PendingNoticeView.CampaignAlert alert -> alert.noticeId();
            case PendingNoticeView.None() -> null;
        };
    }

    private static int[] findFinishedMinePixel(CampaignView.Active active) {
        var mine = active.economy().facilities().stream()
                .filter(f -> "amnesty.p5".equals(f.bodyId())
                        && f.remainingWork() == 0
                        && ("mine".equals(f.typeId()) || "miner-station".equals(f.typeId())))
                .findFirst()
                .orElseThrow();
        int sx = 93 + ((mine.column() - 1) * 16) + 8;
        int sy = 53 + ((mine.row() - 1) * 16) + 8;
        return new int[] {sx, sy};
    }

    private static void enterCommandRoom(PlaySession session) {
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenNewGameSetup()));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.AdvanceFromNewGameSetup()));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.SelectHero(HeroId.HERO_ONE)));
    }

    private static void hoverScene(DesktopApplication app, int sx, int sy) {
        var vp = new SceneViewport(320, 200, VP_W, VP_H).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), VP_W, VP_H);
    }

    private static void pressScene(DesktopApplication app, int sx, int sy) {
        var vp = new SceneViewport(320, 200, VP_W, VP_H).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), VP_W, VP_H);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, vp.x(), vp.y(), VP_W, VP_H);
    }

    private static void holdScene(DesktopApplication app, int sx, int sy) {
        var vp = new SceneViewport(320, 200, VP_W, VP_H).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, vp.x(), vp.y(), VP_W, VP_H);
    }

    private static void releaseScene(DesktopApplication app, int sx, int sy) {
        var vp = new SceneViewport(320, 200, VP_W, VP_H).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), VP_W, VP_H);
    }

    private static void pressRightScene(DesktopApplication app, int sx, int sy) {
        var vp = new SceneViewport(320, 200, VP_W, VP_H).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), VP_W, VP_H);
        app.processPointerObservation(PointerButtons.RIGHT_BUTTON_BIT, vp.x(), vp.y(), VP_W, VP_H);
    }

    private static void holdRightScene(DesktopApplication app, int sx, int sy) {
        var vp = new SceneViewport(320, 200, VP_W, VP_H).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(PointerButtons.RIGHT_BUTTON_BIT, vp.x(), vp.y(), VP_W, VP_H);
    }

    private static void clickScene(DesktopApplication app, int sx, int sy) {
        pressScene(app, sx, sy);
        releaseScene(app, sx, sy);
    }
}
