package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.badlogic.gdx.Input;
import com.badlogic.gdx.audio.AudioDevice;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.platform.DirectoryChoice;
import org.openreunion.desktop.platform.NativeDirectoryChooser;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.AlienPictureAsset;
import org.openreunion.media.asset.DiplomacyScenePictureAsset;
import org.openreunion.media.asset.MediaAssetPaths;
import org.openreunion.media.asset.PlanetPictureAsset;
import org.openreunion.media.asset.SfxAsset;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.VecViewportRenderer;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.HeroId;
import org.openreunion.model.LocalActor;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.CampaignSnapshot.InventionEntry;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.RetainedEconomyState.PersonnelSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.persistence.SettledInteraction;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.persistence.StrategicState;
import org.openreunion.personnel.CourseSlot;
import org.openreunion.personnel.PersonnelCatalogue;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.AudioPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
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
import org.openreunion.session.projection.SpaceLocalView.PendingOfferView;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.screen.colony.ColonyScreenHotspots;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

class MeetingsAndDeviceDesktopUiTest {
    private static final long DISCOVERY_COLLISION_LOAD_SEED = 261L;

    static List<Arguments> localMediaEditions() {
        return DesktopMediaSupport.localMediaPairs();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName(
            "AlienTalk (Talk 2/3), In-Interaction Disk 12 (TALK.SPD continuity & Music prefs), Developer loan + slot 14 Unknown -> Reveal, Command Room V9.VEC Hologram, AlienScene MAIN10.ANI + ATV1.SPD, and Star Map known tabs work identically on Floppy and CD")
    void meetingsDeviceHologramCutsceneAndStarMapContractHoldsAcrossBothEditions(
            String editionName, Path mediaDir, @TempDir Path tempDir) {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(mediaDir);
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                777L,
                storage,
                deterministicLoadEntropy(1_777L));
        var fakeDevice = new FakeAudioDevice();
        var app = DesktopApplication.builder(session, prefs, prefStore)
                .directoryChooser((_, _) -> new DirectoryChoice.Cancelled())
                .pollSystemPointer(false)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> fakeDevice)
                .build();
        try {
            enterCommandRoom(app, session);

            // Save clean base state with hired Developer thomas-dempsey.
            assertThat(dispatch(session, new GameCommand.OpenPersonnel()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.HireCandidate("thomas-dempsey"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.ReturnToCommandRoom()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenCampaignDisk()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.RequestSave(1, "diplomacy-base"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            CampaignSnapshot base =
                    ((SaveStorage.LoadResult.Loaded) storage.read(new SaveSlot.ManualSlot(1), catalogue)).snapshot();

            // 1. Seed Meeting 1 (Talk 2), Communicator DONE -> advance 1 hour -> enters ALIEN_TALK(2).
            CampaignSnapshot talk2Snap = patchCampaignSnapshot(
                    base,
                    true,
                    false,
                    false,
                    0,
                    200_000L,
                    StoryClockState.builder()
                            .jaanosianMeeting1Timer(1)
                            .jaanosianMeeting2Timer(100)
                            .jaanosianSosTimer(200)
                            .jaanosianFallTimer(300)
                            .build());
            writeAndLoad(session, storage, 2, talk2Snap);
            advanceFullHourAndAckNotices(session);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
            assertThat(active(session).economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(2, 1, List.of(1), false, 0, 0));

            // Render Descriptor 34 (ATVEZETO + SZEK2 + SAJAT1 + ALIEN2 + KERDES2.AT), verify ANIM/TALK.SPD playing.
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            assertThat(app.audioController().activeMusicPath()).isEqualTo("ANIM/TALK.SPD");
            IndexedCanvas canvas = app.presenter().canvas();
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            assertPictureRegionMatches(
                    canvas,
                    app.mediaRoles().readIndexedPicture(admitted, DiplomacyScenePictureAsset.SAJAT1),
                    1,
                    1,
                    65,
                    80,
                    23,
                    50,
                    0x40);
            assertPictureRegionMatches(
                    canvas,
                    app.mediaRoles().readIndexedPicture(admitted, DiplomacyScenePictureAsset.SZEK2),
                    1,
                    1,
                    106,
                    80,
                    115,
                    50,
                    0x40);
            assertPictureRegionMatches(
                    canvas,
                    app.mediaRoles().readIndexedPicture(admitted, AlienPictureAsset.portrait(2)),
                    2,
                    1,
                    95,
                    149,
                    224,
                    50,
                    0xB0);

            long beforeHover = session.projection().revision();
            hoverScene(app, 40, 138);
            assertThat(app.uiState().alienTalkHoverRow()).isOne();
            assertThat(session.projection().revision()).isEqualTo(beforeHover);
            hoverScene(app, 1, 180);
            assertThat(app.uiState().alienTalkHoverRow()).isZero();

            // In-interaction Disk 12 keeps ANIM/TALK.SPD continuous, Esc on SAVE stays on Disk 12, and Music 2
            // persists.
            clickScene(app, 20, 16); // Slot 1 Disk
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            assertThat(app.audioController().activeMusicPath()).isEqualTo("ANIM/TALK.SPD");
            assertThat(DesktopToolbarResolver.activeToolbar(session.catalogue(), session.projection(), app.uiState()))
                    .isEqualTo(ToolbarSlots.builder()
                            .add(ToolbarCommand.BACK_TO_MAIN)
                            .add(ToolbarCommand.LOAD)
                            .add(ToolbarCommand.SAVE)
                            .skip()
                            .add(ToolbarCommand.EXIT_TO_DOS)
                            .build());
            clickScene(app, 120, 16); // Slot 3 SAVE
            app.processKeyDown(Input.Keys.ESCAPE, false);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            clickScene(app, 297, 160); // Music 2
            assertThat(app.audioController().activeMusicPath()).isEqualTo("ANIM/MAIN2.SPD");
            assertThat(prefStore.load().audio().musicTrack()).isEqualTo(AudioPreferences.TRACK_TWO);
            clickScene(app, 20, 16); // Return from Disk 12 -> resumes ALIEN_TALK & ANIM/TALK.SPD!
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
            assertThat(app.audioController().activeMusicPath()).isEqualTo("ANIM/TALK.SPD");

            // Click Talk 2 question 1 -> locked reply + "kiiro" SFX + VALASZ2.AT typewriter, dismiss through menu 2 ->
            // q3 -> q4 accepts loan (scientistLoanTimer > 0) and exits to COMMAND_ROOM.
            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, 40, 138); // q1
            app.renderCpuFrameForTesting();
            for (int tick = 0; tick < 6; tick++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.audioController().sfxHistoryForTesting()).contains("kiiro");
            assertThat(active(session).economy().diplomacy().interaction())
                    .isInstanceOfSatisfying(
                            ActiveInteractionView.AlienTalk.class,
                            t -> assertThat(t.locked()).isTrue());
            clickScene(app, 80, 160); // Complete typewriter
            clickScene(app, 80, 160); // Acknowledge locked reply -> menu 2
            app.renderCpuFrameForTesting();
            clickScene(app, 40, 138); // q2
            app.renderCpuFrameForTesting();
            clickScene(app, 80, 160);
            clickScene(app, 80, 160); // Acknowledge q2 -> menu 3
            assertThat(dispatch(session, new GameCommand.AnswerAlienTalk(3)).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.AcknowledgeAlienTalkReply())
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.AnswerAlienTalk(4)).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.AcknowledgeAlienTalkReply())
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(active(session).economy().personnel().scientistLoanTimer())
                    .isGreaterThan(0);

            // 2. While scientistLoanTimer > 0 on COMMAND_ROOM: Developer sprite & hotspot (4 at 65,180) are hidden.
            hoverScene(app, 65, 180);
            assertThat(app.uiState().hoverCaption()).isEmpty();
            clickScene(app, 65, 180);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

            // 3. Seed Meeting 2 (Talk 3 -> FOR_ANALYSIS while !deviceRevealed), then verify slot 14 "Unknown" masking
            // + Command Room Hologram V9.VEC + live Research refresh upon reveal.
            CampaignSnapshot talk3Snap = patchCampaignSnapshot(
                    base,
                    true,
                    false,
                    false,
                    0,
                    50_000L,
                    StoryClockState.builder()
                            .jaanosianMeeting1Done(true)
                            .jaanosianMeeting2Timer(1)
                            .jaanosianSosTimer(100)
                            .jaanosianFallTimer(100)
                            .build());
            writeAndLoad(session, storage, 3, talk3Snap);
            advanceOneHour(session);
            ackAllNotices(session);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
            assertThat(active(session).economy().diplomacy().interaction())
                    .isInstanceOfSatisfying(
                            ActiveInteractionView.AlienTalk.class,
                            t -> assertThat(t.talkId()).isEqualTo(3));
            for (int q : List.of(1, 2, 5, 6)) {
                assertThat(dispatch(session, new GameCommand.AnswerAlienTalk(q)).status())
                        .isEqualTo(CommandStatus.APPLIED);
                assertThat(dispatch(session, new GameCommand.AcknowledgeAlienTalkReply())
                                .status())
                        .isEqualTo(CommandStatus.APPLIED);
            }
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

            // Open Research (Descriptor 3) while !deviceRevealed: slot 14 hovers "Unknown" & click does not start.
            assertThat(dispatch(session, new GameCommand.OpenResearch()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            hoverScene(app, 100, 90);
            assertThat(app.uiState().hoverCaption()).isEqualTo("Unknown");
            app.renderCpuFrameForTesting();
            clickScene(app, 100, 90);
            assertThat(active(session).economy().research().activeInventionId()).isEmpty();

            // 4. Arm Morgrul Fall (Timer4=1) -> line 11 -> ALIEN_SCENE(1): verify PIC1.PIC + 3 MAIN10.ANI frames +
            // ANIM/ATV1.SPD -> SPACE key dismisses cleanly to COMMAND_ROOM.
            CampaignSnapshot fallSnap = patchCampaignSnapshot(
                    base,
                    true,
                    false,
                    false,
                    0,
                    50_000L,
                    StoryClockState.builder()
                            .jaanosianMeeting1Done(true)
                            .jaanosianMeeting2Done(true)
                            .jaanosianSosDone(true)
                            .jaanosianFallTimer(1)
                            .build());
            writeAndLoad(session, storage, 4, fallSnap);
            advanceOneHour(session);
            assertThat(active(session).pendingNotice())
                    .isInstanceOfSatisfying(
                            PendingNoticeView.StoryMessageLine.class,
                            l -> assertThat(l.lineNumber()).isEqualTo(11));
            ackAllNotices(session);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_SCENE);
            app.renderCpuFrameForTesting();
            assertThat(app.audioController().activeMusicPath()).isEqualTo("ANIM/ATV1.SPD");
            int f0 = app.uiState().alienSceneFrame();
            for (int tick = 0; tick < 10; tick++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().alienSceneFrame()).isEqualTo((f0 + 1) % 3);
            for (int tick = 0; tick < 10; tick++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().alienSceneFrame()).isEqualTo((f0 + 2) % 3);
            app.processKeyDown(Input.Keys.SPACE, false);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

            // 5. Return loaned developer first -> hologram cue plays "holo", renders V9.VEC in 0x41 green with 0 RNG
            // draws & 0 session mutations, SPACE dismisses iris, Developer hotspot reappears, then hire "klaatoo" ->
            // deviceRevealTimer=1 -> line 30 reveals Research slot 14, and Star Map switches known systems with "x"
            // SFX.
            CampaignSnapshot loanReturnSnap = patchCampaignSnapshot(
                    base,
                    true,
                    false,
                    true,
                    1,
                    300_000L,
                    StoryClockState.builder()
                            .jaanosianMeeting1Done(true)
                            .jaanosianMeeting2Done(true)
                            .jaanosianSosDone(true)
                            .jaanosianFallDone(true)
                            .deviceRevealTimer(500)
                            .build());
            writeAndLoad(session, storage, 5, loanReturnSnap);
            app.audioController().clearSfxHistoryForTesting();
            advanceFullHourAndAckNotices(session);
            assertThat(active(session).economy().personnel().scientistLoanTimer())
                    .isZero();
            // Sync projection to Command Room -> starts hologram BEAM_RISE + plays "holo" SFX!
            app.renderCpuFrameForTesting();
            assertThat(app.audioController().sfxHistoryForTesting()).contains("holo");
            assertThat(app.uiState().commandRoomHologram().phase())
                    .isNotEqualTo(CommandRoomHologramState.Phase.INACTIVE);
            long drawsBeforeHolo = session.campaignDiagnostics().orElseThrow().gameplayDraws();
            long revBeforeHolo = session.projection().revision();
            for (int t = 0;
                    t < 80 && app.uiState().commandRoomHologram().phase() != CommandRoomHologramState.Phase.SPINNING;
                    t++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().commandRoomHologram().phase()).isEqualTo(CommandRoomHologramState.Phase.SPINNING);
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            boolean sawGreenWire = false;
            for (int y = VecViewportRenderer.COMMAND_ROOM_HOLO_Y;
                    y < VecViewportRenderer.COMMAND_ROOM_HOLO_Y + VecViewportRenderer.COMMAND_ROOM_HOLO_H
                            && !sawGreenWire;
                    y++) {
                for (int x = VecViewportRenderer.COMMAND_ROOM_HOLO_X;
                        x < VecViewportRenderer.COMMAND_ROOM_HOLO_X + VecViewportRenderer.COMMAND_ROOM_HOLO_W;
                        x++) {
                    if (canvas.pixelAt(x, y) == VecViewportRenderer.HOLOGRAM_WIREFRAME_COLOUR) {
                        sawGreenWire = true;
                        break;
                    }
                }
            }
            assertThat(sawGreenWire).isTrue();
            assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws())
                    .isEqualTo(drawsBeforeHolo);
            assertThat(session.projection().revision()).isEqualTo(revBeforeHolo);

            // Key SPACE closes hologram iris to INACTIVE with 0 mutations.
            app.processKeyDown(Input.Keys.SPACE, false);
            for (int t = 0; t < 60 && app.uiState().commandRoomHologram().isActive(); t++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().commandRoomHologram().isActive()).isFalse();
            assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws())
                    .isEqualTo(drawsBeforeHolo);
            assertThat(session.projection().revision()).isEqualTo(revBeforeHolo);

            // Developer hotspot reappears cleanly after loan ends.
            hoverScene(app, 65, 180);
            assertThat(app.uiState().hoverCaption()).isNotEmpty();

            // Hire skilled developer "klaatoo" (physics/maths >= 5) and trigger deviceRevealTimer=1 -> line 30 ->
            // Research slot 14 refreshes live from "Unknown" to real name.
            assertThat(dispatch(session, new GameCommand.OpenPersonnel()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.HireCandidate("klaatoo"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.ReturnToCommandRoom()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenCampaignDisk()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.RequestSave(6, "klaatoo-ready"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            CampaignSnapshot klaatooBase =
                    ((SaveStorage.LoadResult.Loaded) storage.read(new SaveSlot.ManualSlot(6), catalogue)).snapshot();
            CampaignSnapshot revealSnap = patchCampaignSnapshot(
                    klaatooBase,
                    true,
                    false,
                    true,
                    0,
                    300_000L,
                    StoryClockState.builder()
                            .jaanosianMeeting1Done(true)
                            .jaanosianMeeting2Done(true)
                            .jaanosianSosDone(true)
                            .jaanosianFallDone(true)
                            .deviceRevealTimer(1)
                            .build());
            writeAndLoad(session, storage, 7, revealSnap);
            advanceOneHour(session);
            assertThat(active(session).pendingNotice())
                    .isInstanceOfSatisfying(
                            PendingNoticeView.StoryMessageLine.class,
                            l -> assertThat(l.lineNumber()).isEqualTo(30));
            ackAllNotices(session);
            assertThat(dispatch(session, new GameCommand.OpenResearch()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            hoverScene(app, 100, 90);
            assertThat(app.uiState().hoverCaption())
                    .isEqualTo(DesktopResearchAndLogTextCatalogue.inventionResearchName(catalogue, "hyperspace-drive"));

            // Star Map known-system filtering + 0x48 active fill + SwitchStarMapSystem("phoenix") + "x" SFX.
            CampaignSnapshot starSnap = patchCampaignSnapshot(
                    base,
                    true,
                    true,
                    true,
                    0,
                    50_000L,
                    StoryClockState.builder()
                            .jaanosianMeeting1Done(true)
                            .jaanosianMeeting2Done(true)
                            .jaanosianSosDone(true)
                            .jaanosianFallDone(true)
                            .deviceRevealed(true)
                            .build());
            writeAndLoad(session, storage, 6, starSnap);
            assertThat(dispatch(session, new GameCommand.OpenStarMap()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            IndexedPicture hatter3 = app.mediaRoles().readIndexedPicture(admitted, PlanetPictureAsset.backdrop(3));
            int keyDx = -1;
            int keyDy = -1;
            findKeyed:
            for (int dy = 0; dy < 19; dy++) {
                for (int dx = 0; dx < 64; dx++) {
                    if (hatter3.indexAt(dx, dy) == 0
                            && hatter3.indexAt(64 + dx, dy) == 0
                            && canvas.pixelAt(256 + dx, 68 + dy) != 0x48) {
                        keyDx = dx;
                        keyDy = dy;
                        break findKeyed;
                    }
                }
            }
            assertThat(keyDx).isNotNegative();
            assertThat(canvas.pixelAt(256 + keyDx, 49 + keyDy)).isEqualTo(0x48); // AMNESTY active fill
            assertThat(canvas.pixelAt(256 + keyDx, 68 + keyDy)).isNotEqualTo(0x48); // PHOENIX inactive
            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, 280, 77); // SwitchStarMapSystem("phoenix")
            assertThat(app.audioController().sfxHistoryForTesting()).contains("x");
            assertThat(active(session).economy().starMap().selectedSystemId()).isEqualTo("phoenix");
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            assertThat(canvas.pixelAt(256 + keyDx, 49 + keyDy)).isNotEqualTo(0x48); // AMNESTY now inactive
            assertThat(canvas.pixelAt(256 + keyDx, 68 + keyDy)).isEqualTo(0x48); // PHOENIX now active
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName("Research (3) renders completed percentage and paused CDS.PIC icon on a skill limit, loan or course")
    void researchAwayAndPausedDeveloperRendersCompletedPercentAndTile(
            String editionName, Path mediaDir, @TempDir Path tempDir) {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(mediaDir);
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                779L,
                storage,
                deterministicLoadEntropy(1_779L));
        var fakeDevice = new FakeAudioDevice();
        var app = DesktopApplication.builder(session, prefs, prefStore)
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(false)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> fakeDevice)
                .build();

        try {
            enterCommandRoom(app, session);
            CampaignSnapshot baseSnap = saveBaselineSlot1(session, storage, catalogue, "base-research");
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);
            IndexedPicture cdsPic = app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.CDS);

            var stalled = patchResearchAndPoliticsSnapshot(
                    baseSnap,
                    Map.of("cruiser", 100),
                    Map.of("cruiser", ResearchKnowledge.DEVELOPING),
                    "cruiser",
                    "thomas-dempsey",
                    0,
                    List.of(),
                    FactionRelation.NEUTRAL,
                    StoryClockState.empty());
            writeAndLoad(session, storage, 4, stalled);
            app.dispatchFromUi(new GameCommand.OpenResearch());
            var research = active(session).economy().research();
            assertThat(research.developerAvailable()).isTrue();
            var cruiser = research.projects().stream()
                    .filter(p -> p.inventionId().equals("cruiser"))
                    .findFirst()
                    .orElseThrow();
            assertThat(cruiser.skillShortfall()).isPositive();
            for (int tick = 0; tick < 12; tick++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().survey().researchSpinFrameIndex())
                    .as("skill-limited progress clock")
                    .isZero();

            // Case 1: Developer away on Jaanosian loan.
            CampaignSnapshot loanedSnap = patchResearchAndPoliticsSnapshot(
                    baseSnap,
                    Map.of("miner-droid", 100),
                    Map.of("miner-droid", ResearchKnowledge.DEVELOPING),
                    "miner-droid",
                    "thomas-dempsey",
                    5,
                    List.of(),
                    FactionRelation.NEUTRAL,
                    StoryClockState.empty());
            writeAndLoad(session, storage, 2, loanedSnap);
            assertThat(dispatch(session, new GameCommand.OpenResearch()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            int droidSlot =
                    findProjectSlot1Based(active(session).economy().research().projects(), "miner-droid");
            app.uiState().survey().setResearchSelectedSlot(droidSlot);
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            int loanSpinBefore = app.uiState().survey().researchSpinFrameIndex();
            for (int tick = 0; tick < 12; tick++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().survey().researchSpinFrameIndex()).isEqualTo(loanSpinBefore);
            ResearchProjectView projLoan = active(session).economy().research().projects().stream()
                    .filter(p -> "miner-droid".equals(p.inventionId()))
                    .findFirst()
                    .orElseThrow();
            assertTextDrawn(
                    app.presenter().canvas(),
                    charset,
                    190,
                    112,
                    "Completed: " + projLoan.completedPercent() + "%",
                    0xF9);

            // Case 2: Developer away on University course -> paused (1, 9) icon tile renders cleanly.
            CampaignSnapshot courseSnap = patchResearchAndPoliticsSnapshot(
                    baseSnap,
                    Map.of("miner-droid", 100),
                    Map.of("miner-droid", ResearchKnowledge.DEVELOPING),
                    "miner-droid",
                    "thomas-dempsey",
                    0,
                    List.of(new CourseSlot(StaffRole.DEVELOPER, 5, 1)),
                    FactionRelation.NEUTRAL,
                    StoryClockState.empty());
            writeAndLoad(session, storage, 3, courseSnap);
            assertThat(dispatch(session, new GameCommand.OpenResearch()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            app.uiState().survey().setResearchSelectedSlot(droidSlot);
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            int courseSpinBefore = app.uiState().survey().researchSpinFrameIndex();
            for (int tick = 0; tick < 12; tick++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().survey().researchSpinFrameIndex()).isEqualTo(courseSpinBefore);
            int visibleIdx = findVisibleProjectGridIndex(
                    active(session).economy().research().projects(), "miner-droid");
            assertThat(visibleIdx)
                    .as("Expected miner-droid visible index in research grid on %s", editionName)
                    .isGreaterThanOrEqualTo(0);
            int tileX = (visibleIdx % 5) * 32;
            int tileY = ((visibleIdx / 5) * 16) + 53;
            app.renderCpuFrameForTesting();
            var tile = app.presenter().canvas().snapshotRegion(tileX, tileY, 31, 14);
            for (int y = 0; y < 14; y++) {
                for (int x = 0; x < 31; x++) {
                    int expected = (y == 2 && (x == 26 || x == 27)) ? 0x50 : cdsPic.indexAt(288 + x, 16 + y) + 0x40;
                    assertThat(tile[y * 31 + x] & 255)
                            .as("paused project pixel %d,%d", x, y)
                            .isEqualTo(expected);
                }
            }
            assertTextDrawn(
                    app.presenter().canvas(),
                    charset,
                    190,
                    112,
                    "Completed: " + projLoan.completedPercent() + "%",
                    0xF9);
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName(
            "Non-9 research hologram VEC ordinal, IRIS_CLOSE palette skip, unpolled key dismissal, and ALIEN_SCENE alert flash clear work on Floppy and CD")
    void nonNineHologramOrdinalIrisPaletteSkipUnpolledKeyAndAlienSceneFlashClear(
            String editionName, Path mediaDir, @TempDir Path tempDir) {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(mediaDir);
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                781L,
                storage,
                deterministicLoadEntropy(1_781L));
        var fakeDevice = new FakeAudioDevice();
        var app = DesktopApplication.builder(session, prefs, prefStore)
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(false)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> fakeDevice)
                .build();

        try {
            enterCommandRoom(app, session);
            CampaignSnapshot baseSnap = saveBaselineSlot1(session, storage, catalogue, "base-holo");
            CampaignSnapshot readySnap = patchResearchAndPoliticsSnapshot(
                    baseSnap,
                    Map.of("miner-droid", 1),
                    Map.of("miner-droid", ResearchKnowledge.DEVELOPING),
                    "miner-droid",
                    "klaatoo",
                    0,
                    List.of(),
                    FactionRelation.NEUTRAL,
                    StoryClockState.builder()
                            .jaanosianMeeting1Done(true)
                            .jaanosianMeeting2Done(true)
                            .jaanosianSosDone(true)
                            .jaanosianFallTimer(2)
                            .build());
            writeAndLoad(session, storage, 2, readySnap);
            if (session.projection().activeScreen() != NavigationScreen.COMMAND_ROOM) {
                assertThat(dispatch(session, new GameCommand.ReturnToCommandRoom())
                                .status())
                        .isEqualTo(CommandStatus.APPLIED);
            }

            // Advance 1 hour on COMMAND_ROOM -> miner-droid finishes and triggers non-9 Command Room hologram.
            advanceFullHourAndAckNotices(session);
            int vecOrdinal = active(session).economy().research().commandRoomHologramVecOrdinal();
            assertThat(vecOrdinal)
                    .as("Expected non-9 VEC ordinal for completed miner-droid on %s", editionName)
                    .isBetween(1, 35)
                    .isNotEqualTo(9);

            app.renderCpuFrameForTesting();
            assertThat(app.uiState().commandRoomHologram().isActive()).isTrue();
            assertThat(app.uiState().commandRoomHologram().vecOrdinal()).isEqualTo(vecOrdinal);
            for (int step = 0;
                    step < 120
                            && app.uiState().commandRoomHologram().phase() != CommandRoomHologramState.Phase.SPINNING;
                    step++) {
                app.stepAnimationFrameForTesting();
                app.renderCpuFrameForTesting();
            }
            assertThat(app.uiState().commandRoomHologram().phase()).isEqualTo(CommandRoomHologramState.Phase.SPINNING);

            // Press unpolled KEY_A to dismiss -> IRIS_CLOSE skips HOLO1.PIC palette load (keeps MAIN.PIC scene range).
            app.processKeyDown(Input.Keys.A, false);
            assertThat(app.uiState().commandRoomHologram().phase())
                    .isEqualTo(CommandRoomHologramState.Phase.IRIS_CLOSE);
            app.renderCpuFrameForTesting();

            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            IndexedPicture mainPic = app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.MAIN);
            byte[] mainRawPal = mainPic.rawPaletteBytes();
            VgaDac dac = app.presenter().dac();
            for (int s = 0; s < 176; s++) {
                int slot = 0x40 + s;
                assertThat(dac.sixBitChannel(slot, 0)).isEqualTo((mainRawPal[s * 3] & 0xFF) >>> 2);
                assertThat(dac.sixBitChannel(slot, 1)).isEqualTo((mainRawPal[(s * 3) + 1] & 0xFF) >>> 2);
                assertThat(dac.sixBitChannel(slot, 2)).isEqualTo((mainRawPal[(s * 3) + 2] & 0xFF) >>> 2);
            }
            for (int step = 0; step < 80 && app.uiState().commandRoomHologram().isActive(); step++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().commandRoomHologram().isActive()).isFalse();

            // Next hour: Jaanosian Fall (timer 1 -> 0 -> line 11 -> ALIEN_SCENE): cutscene clears DAC alert flash and
            // unpolled KEY_A dismisses back to COMMAND_ROOM.
            app.uiState().triggerAlertFlash();
            for (int step = 0; step < 10; step++) {
                app.stepAnimationFrameForTesting();
            }
            app.renderCpuFrameForTesting();
            assertThat(dac.sixBitChannel(0, 0))
                    .as("Expected active red alert DAC flash before ALIEN_SCENE on %s", editionName)
                    .isPositive();

            advanceOneHour(session);
            ackAllNotices(session);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_SCENE);
            app.uiState().triggerAlertFlash();
            for (int step = 0; step < 10; step++) {
                app.stepAnimationFrameForTesting();
            }
            app.renderCpuFrameForTesting();
            assertThat(dac.sixBitChannel(0, 0))
                    .as("Expected ALIEN_SCENE render to clear DAC red alert flash on %s", editionName)
                    .isZero();

            app.processKeyDown(Input.Keys.A, false);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            for (int step = 0; step < 260 && app.uiState().alertFlashStep() >= 0; step++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().alertFlashStep()).isNegative();
            app.renderCpuFrameForTesting();
            assertThat(dac.sixBitChannel(0, 0)).isZero();
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName(
            "Space Local (25) locked reply exposes Disk (1)/KEY_D and Advisor (24) preserves reply across suspended Disk (12) Save/Escape")
    void spaceLocalLockedReplyAndAdvisorSuspendedDiskPreserveInteractionAcrossSave(
            String editionName, Path mediaDir, @TempDir Path tempDir) {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(mediaDir);
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                783L,
                storage,
                deterministicLoadEntropy(1_783L));
        var fakeDevice = new FakeAudioDevice();
        var app = DesktopApplication.builder(session, prefs, prefStore)
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(false)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> fakeDevice)
                .build();

        try {
            enterCommandRoom(app, session);

            // Part 1: Space Local (25) locked reply shows toolbar [1] and supports KEY_D to Disk (12) and back.
            assertThat(dispatch(session, new GameCommand.OpenSpaceLocal()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenLocalActor(LocalActor.BARTENDER))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            var barOffer = (PendingOfferView.Active)
                    active(session).economy().spaceLocal().pendingOffer();
            assertThat(barOffer.questions()).isNotEmpty();
            hoverScene(app, 40, 138);
            assertThat(app.uiState().barHoverRow()).isOne();
            assertThat(dispatch(
                                    session,
                                    new GameCommand.ChooseLocalQuestion(
                                            barOffer.questions().getFirst()))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            assertThat(DesktopToolbarResolver.activeToolbar(session.catalogue(), session.projection(), app.uiState()))
                    .isEqualTo(ToolbarSlots.of(ToolbarCommand.DISK_OPERATIONS));

            app.processKeyDown(Input.Keys.D, false);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            clickScene(app, 20, 16); // Return to locked Space Local reply
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_LOCAL);
            assertThat(active(session).economy().spaceLocal().pendingOffer())
                    .isInstanceOf(PendingOfferView.Active.class);
            assertThat(dispatch(session, new GameCommand.AcknowledgeLocalReply())
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.ReturnToCommandRoom()).status())
                    .isEqualTo(CommandStatus.APPLIED);

            // Part 2: Command Room Pilot portrait -> Advisor (24) -> live option -> reply -> KEY_D suspended Disk ->
            // Save+Escape isolation -> return restores Advisor reply -> reply strip click ACKs.
            assertThat(dispatch(session, new GameCommand.HireCandidate("bruce-jordan"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            hoverScene(app, 270, 145);
            clickScene(app, 270, 145); // Pilot portrait on Command Room
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.PERSONNEL);
            assertThat(app.uiState().personnelSubscreen())
                    .isEqualTo(DesktopUiState.PersonnelSubscreen.ADVISOR_DIALOGUE);

            clickScene(app, 160, 98); // Menu 1 option row 1 -> ShowAdvisorReply
            assertThat(active(session).economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.Advisor(StaffRole.PILOT, 1, true, 1));

            app.processKeyDown(Input.Keys.D, false);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            assertThat(DesktopToolbarResolver.activeToolbar(session.catalogue(), session.projection(), app.uiState()))
                    .isEqualTo(ColonyScreenHotspots.diskToolbar(true, true));

            clickScene(app, 120, 16); // SAVE -> inline DISK_SAVE_NAME editor
            assertThat(app.uiState().inlineEditorKind()).isEqualTo(DesktopUiState.InlineEditorKind.DISK_SAVE_NAME);
            app.processKeyDown(Input.Keys.ESCAPE, false);
            assertThat(app.uiState().inlineEditorKind()).isEqualTo(DesktopUiState.InlineEditorKind.NONE);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);

            clickScene(app, 20, 16); // Back to Advisor (24)
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.PERSONNEL);
            assertThat(app.uiState().personnelSubscreen())
                    .isEqualTo(DesktopUiState.PersonnelSubscreen.ADVISOR_DIALOGUE);
            assertThat(active(session).economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.Advisor(StaffRole.PILOT, 1, true, 1));

            app.renderCpuFrameForTesting();
            clickScene(app, 100, 65); // Complete typewriter or ACK
            if (active(session).economy().diplomacy().interaction() instanceof ActiveInteractionView.Advisor adv
                    && adv.locked()) {
                clickScene(app, 100, 65); // ACK reply
            }
            assertThat(active(session).economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.Advisor(StaffRole.PILOT, 1, false, 0));

            // Developer Menu 1 -> row 5 switches to Menu 3.
            assertThat(dispatch(session, new GameCommand.ReturnToCommandRoom()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.HireCandidate("thomas-dempsey"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            clickScene(app, 67, 152); // Developer portrait
            clickScene(app, 160, 130); // Menu 1 row 5 (SelectAdvisorMenu(3))
            assertThat(active(session).economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.Advisor(StaffRole.DEVELOPER, 3, false, 0));
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName("Disk (12) Stop music stops TALK.SPD continuity cleanly, syncs track state 0, and renders Stop lamp")
    void diskStopMusicUpdatesSyncStateAndRendersStopLamp(String editionName, Path mediaDir, @TempDir Path tempDir) {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(mediaDir);
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                785L,
                storage,
                deterministicLoadEntropy(1_785L));
        var fakeDevice = new FakeAudioDevice();
        var app = DesktopApplication.builder(session, prefs, prefStore)
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(false)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> fakeDevice)
                .build();

        try {
            enterCommandRoom(app, session);
            CampaignSnapshot baseSnap = saveBaselineSlot1(session, storage, catalogue, "base-disk-stop");
            CampaignSnapshot meetingSnap = patchResearchAndPoliticsSnapshot(
                    baseSnap,
                    Map.of(),
                    Map.of("communicator", ResearchKnowledge.DONE),
                    "",
                    "thomas-dempsey",
                    0,
                    List.of(),
                    FactionRelation.NEUTRAL,
                    StoryClockState.builder()
                            .jaanosianMeeting1Timer(1)
                            .jaanosianMeeting2Timer(100)
                            .jaanosianSosTimer(200)
                            .jaanosianFallTimer(300)
                            .build());
            writeAndLoad(session, storage, 2, meetingSnap);
            if (session.projection().activeScreen() != NavigationScreen.COMMAND_ROOM) {
                assertThat(dispatch(session, new GameCommand.ReturnToCommandRoom())
                                .status())
                        .isEqualTo(CommandStatus.APPLIED);
            }

            advanceFullHourAndAckNotices(session);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
            app.renderCpuFrameForTesting();
            assertThat(app.audioController().diskSyncTrackState()).isEqualTo(3);

            app.processKeyDown(Input.Keys.D, false);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            clickScene(app, 290, 175); // Disk Stop music hotspot
            for (int step = 0; step < 30 && app.uiState().isDiskTrayAnimating(); step++) {
                app.stepAnimationFrameForTesting();
            }
            app.renderCpuFrameForTesting();

            assertThat(app.audioController().diskSyncTrackState()).isEqualTo(AudioPreferences.TRACK_STOPPED);
            assertThat(app.uiState().diskMusicTrack()).isZero();
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            IndexedPicture diskBrPic = app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.DISKBR);
            assertPictureRegionMatches(app.presenter().canvas(), diskBrPic, 43, 35, 33, 10, 180, 123, 0x40);
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName(
            "Keyboard focus uses visual MenuLineCount and blocks F3..F10 on choice-ready AlienTalk (34) and SpaceLocal (25)")
    void keyboardFocusMenuLineCountAndFunctionKeyBlockOnChoiceReadyMeetings(
            String editionName, Path mediaDir, @TempDir Path tempDir) {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(mediaDir);
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                787L,
                storage,
                deterministicLoadEntropy(1_787L));
        var fakeDevice = new FakeAudioDevice();
        var app = DesktopApplication.builder(session, prefs, prefStore)
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(false)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> fakeDevice)
                .build();

        try {
            enterCommandRoom(app, session);
            CampaignSnapshot baseSnap = saveBaselineSlot1(session, storage, catalogue, "base-kb-menu");
            CampaignSnapshot meetingSnap = patchResearchAndPoliticsSnapshot(
                    baseSnap,
                    Map.of(),
                    Map.of("communicator", ResearchKnowledge.DONE),
                    "",
                    "thomas-dempsey",
                    0,
                    List.of(),
                    FactionRelation.NEUTRAL,
                    StoryClockState.builder()
                            .jaanosianMeeting1Timer(1)
                            .jaanosianMeeting2Timer(100)
                            .jaanosianSosTimer(200)
                            .jaanosianFallTimer(300)
                            .build());
            writeAndLoad(session, storage, 2, meetingSnap);
            if (session.projection().activeScreen() != NavigationScreen.COMMAND_ROOM) {
                assertThat(dispatch(session, new GameCommand.ReturnToCommandRoom())
                                .status())
                        .isEqualTo(CommandStatus.APPLIED);
            }

            // Choice-ready ALIEN_TALK (34): toolbar + alienTalkVisualRowCount, and F3 stays on ALIEN_TALK.
            advanceFullHourAndAckNotices(session);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
            var talk = (ActiveInteractionView.AlienTalk)
                    active(session).economy().diplomacy().interaction();
            int expectedTalkRows = DiplomacyAndLocalInput.alienTalkVisualRowCount(app, talk);
            List<KeyboardFocusController.FocusTarget> talkTargets =
                    KeyboardFocusController.computeFocusTargets(app, session.projection(), app.uiState());
            assertThat(talkTargets.stream().filter(t -> t.y() >= 134).count()).isEqualTo(expectedTalkRows);
            assertThat(talkTargets).hasSize(1 + expectedTalkRows);
            app.processKeyDown(Input.Keys.F3, false);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);

            // Walk Talk 2 reconsider path back to COMMAND_ROOM.
            for (int q : new int[] {1, 2, 3, 5, 6}) {
                assertThat(dispatch(session, new GameCommand.AnswerAlienTalk(q)).status())
                        .isEqualTo(CommandStatus.APPLIED);
                assertThat(dispatch(session, new GameCommand.AcknowledgeAlienTalkReply())
                                .status())
                        .isEqualTo(CommandStatus.APPLIED);
            }
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

            // Choice-ready SPACE_LOCAL (25): toolbar + spaceLocalVisualRowCount, and F3 stays on SPACE_LOCAL.
            assertThat(dispatch(session, new GameCommand.OpenSpaceLocal()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenLocalActor(LocalActor.BARTENDER))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            var barOffer = (PendingOfferView.Active)
                    active(session).economy().spaceLocal().pendingOffer();
            int expectedBarRows = DiplomacyAndLocalInput.spaceLocalVisualRowCount(app, barOffer);
            List<KeyboardFocusController.FocusTarget> barTargets =
                    KeyboardFocusController.computeFocusTargets(app, session.projection(), app.uiState());
            assertThat(barTargets.stream().filter(t -> t.y() >= 134).count()).isEqualTo(expectedBarRows);
            assertThat(barTargets).hasSize(1 + expectedBarRows);
            app.processKeyDown(Input.Keys.F3, false);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_LOCAL);
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName("Every desktop SFX base name and non-blank ToolbarCommand sound resolves to an admitted .SMP member")
    void allDesktopSoundEffectsResolveToAdmittedMembersOnFloppyAndCd(
            String editionName, Path mediaDir, @TempDir Path tempDir) {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = ApplicationPreferences.defaults().withMediaDirectory(mediaDir);
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                789L,
                storage,
                deterministicLoadEntropy(1_789L));
        var app = DesktopApplication.builder(session, prefs, prefStore)
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(false)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .build();

        try {
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            Set<String> allSfx = new LinkedHashSet<>(List.of(
                    "addroid",
                    "hiba",
                    "x",
                    "icon",
                    "pilots",
                    "builders",
                    "fighters",
                    "develope",
                    "research",
                    "messages",
                    "door1",
                    "door2",
                    "starmap",
                    "local",
                    "surface",
                    "door3",
                    "welcome",
                    "buildin",
                    "destruct",
                    "mine",
                    "talk",
                    "build",
                    "okay",
                    "abort",
                    "sat1",
                    "addstat",
                    "change",
                    "group",
                    "controll",
                    "launch",
                    "landing",
                    "transfer",
                    "baseeff",
                    "planet",
                    "moveship",
                    "select",
                    "designre",
                    "designab",
                    "startdes",
                    "planetin",
                    "message",
                    "holo",
                    "kiiro"));
            for (ToolbarCommand command : ToolbarCommand.values()) {
                command.soundEffect().ifPresent(sfx -> allSfx.add(sfx.cueName()));
            }
            for (String sfx : allSfx) {
                String relPath = "SOUND/" + sfx.trim().toUpperCase(Locale.ROOT) + ".SMP";
                assertThat(admitted.findMember(relPath))
                        .as("Missing admitted SFX %s on %s", relPath, editionName)
                        .isPresent();
                var sfxAsset = MediaAssetPaths.findByCanonicalPath(relPath)
                        .filter(SfxAsset.class::isInstance)
                        .map(SfxAsset.class::cast)
                        .orElseThrow(() -> new AssertionError("Missing typed SfxAsset for " + relPath));
                assertThat(app.mediaRoles().prepareSfxClip(admitted, sfxAsset).sampleCount())
                        .as("Empty SFX PCM for %s on %s", relPath, editionName)
                        .isPositive();
            }
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName(
            "Meeting 1 defers AlienTalk until a same-hour DiscoveryPrompt is acknowledged via AcknowledgeDiscoveryNaming, then enters Talk 2 cleanly")
    void meeting1DefersAlienTalkUntilSameHourDiscoveryPromptAcknowledged(
            String editionName, Path mediaDir, @TempDir Path tempDir) {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(mediaDir);
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                777L,
                storage,
                () -> DISCOVERY_COLLISION_LOAD_SEED);
        var fakeDevice = new FakeAudioDevice();
        var app = DesktopApplication.builder(session, prefs, prefStore)
                .directoryChooser((_, _) -> new DirectoryChoice.Cancelled())
                .pollSystemPointer(false)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> fakeDevice)
                .build();
        try {
            enterCommandRoom(app, session);
            assertThat(dispatch(session, new GameCommand.OpenPersonnel()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.HireCandidate("thomas-dempsey"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.ReturnToCommandRoom()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            CampaignSnapshot base = saveBaselineSlot1(session, storage, catalogue, "diplomacy-discovery-base");
            CampaignSnapshot talk2Snap = patchCampaignSnapshot(
                    base,
                    true,
                    false,
                    false,
                    0,
                    200_000L,
                    StoryClockState.builder()
                            .jaanosianMeeting1Timer(1)
                            .jaanosianMeeting2Timer(100)
                            .jaanosianSosTimer(200)
                            .jaanosianFallTimer(300)
                            .build());

            writeAndLoad(session, storage, 2, talk2Snap);
            advanceOneHour(session);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(active(session).pendingNotice()).isInstanceOf(PendingNoticeView.DiscoveryPrompt.class);
            ackAllNotices(session);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
            assertThat(active(session).economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(2, 1, List.of(1), false, 0, 0));

            writeAndLoad(session, storage, 2, talk2Snap);
            advanceFullHourAndAckNotices(session);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
            assertThat(active(session).economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(2, 1, List.of(1), false, 0, 0));
        } finally {
            app.dispose();
        }
    }

    private static LongSupplier deterministicLoadEntropy(long initialSeed) {
        var next = new AtomicLong(initialSeed);
        return next::getAndIncrement;
    }

    private static CampaignSnapshot saveBaselineSlot1(
            PlaySession session, FileSaveStorage storage, DefinitionCatalogue catalogue, String requestId) {
        assertThat(dispatch(session, new GameCommand.OpenCampaignDisk()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(dispatch(session, new GameCommand.RequestSave(1, requestId)).status())
                .isEqualTo(CommandStatus.APPLIED);
        return ((SaveStorage.LoadResult.Loaded) storage.read(new SaveSlot.ManualSlot(1), catalogue)).snapshot();
    }

    private static CampaignSnapshot patchResearchAndPoliticsSnapshot(
            CampaignSnapshot base,
            Map<String, Integer> researchWorkPatch,
            Map<String, ResearchKnowledge> knowledgePatch,
            String activeResearchId,
            String developerId,
            int scientistLoanTimer,
            List<CourseSlot> courses,
            FactionRelation jaanosianRelation,
            StoryClockState storyClocks) {
        var inventions = new ArrayList<InventionEntry>(base.inventions().size());
        for (InventionEntry entry : base.inventions()) {
            ResearchKnowledge override = knowledgePatch.get(entry.id().value());
            if (override != null) {
                inventions.add(new InventionEntry(entry.id(), override, -1));
            } else {
                inventions.add(entry);
            }
        }

        OpeningRecords oldRec = base.strategic().records();
        var researchWork = new LinkedHashMap<>(oldRec.researchWork());
        researchWork.putAll(researchWorkPatch);
        var records = new OpeningRecords(
                oldRec.colonies(),
                oldRec.deployments(),
                oldRec.retainedConstructionPower(),
                oldRec.candidateMemory(),
                researchWork,
                oldRec.queue(),
                oldRec.pieceWork(),
                oldRec.items(),
                oldRec.localAvailability());

        RetainedEconomyState oldEco = base.strategic().economy();
        PersonnelSnapshot oldPers = oldEco.personnel();
        var appointments = new EnumMap<StaffRole, String>(StaffRole.class);
        appointments.putAll(oldPers.appointments());
        var exp = new EnumMap<StaffRole, Integer>(StaffRole.class);
        exp.putAll(oldPers.currentExperience());
        if (developerId != null && !developerId.isEmpty()) {
            appointments.put(StaffRole.DEVELOPER, developerId);
            exp.put(StaffRole.DEVELOPER, Math.max(20, exp.getOrDefault(StaffRole.DEVELOPER, 0)));
        }
        var devSkills = (developerId != null && !developerId.isEmpty())
                ? PersonnelCatalogue.candidate(developerId).startingSkills()
                : oldPers.currentSkills();
        var personnel =
                new PersonnelSnapshot(appointments, exp, devSkills, courses, oldPers.activeQuote(), scientistLoanTimer);
        var economy = oldEco.toBuilder()
                .starterTasks(List.of())
                .treasuryCarry(oldEco.treasuryCarry())
                .remoteOres(oldEco.remoteOres())
                .storageAlertState(oldEco.storageAlertState())
                .colonyDetails(oldEco.colonyDetails())
                .personnel(personnel)
                .spaceLocal(oldEco.spaceLocal())
                .selectedBody(oldEco.selectedBody())
                .activeResearchId(activeResearchId)
                .satelliteTheftDone(oldEco.satelliteTheftDone())
                .satelliteTheftTimer(oldEco.satelliteTheftTimer())
                .reconDetails(oldEco.reconDetails())
                .messages(oldEco.messages())
                .activeFleetListMode(oldEco.activeFleetListMode())
                .selectedMobileFleetId(oldEco.selectedMobileFleetId())
                .selectedPlanetForceId(oldEco.selectedPlanetForceId())
                .storyClocks(storyClocks)
                .interaction(oldEco.interaction())
                .selectedStarMapSystemId(oldEco.selectedStarMapSystemId())
                .build();

        var jaanosianId = base.strategic().politics().factions().stream()
                .map(f -> f.id())
                .filter(id -> "jaanosian".equals(id.value()))
                .findFirst()
                .orElseThrow();
        Politics politics = base.strategic().politics().withRelation(jaanosianId, jaanosianRelation);
        var strategic = new StrategicState(politics, base.strategic().forces(), records, economy);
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
                inventions,
                base.noticeAllocatorLastSequence(),
                strategic);
    }

    private static int findProjectSlot1Based(List<ResearchProjectView> projects, String targetId) {
        for (int i = 0; i < projects.size(); i++) {
            if (targetId.equals(projects.get(i).inventionId())) {
                return i + 1;
            }
        }
        return 1;
    }

    private static int findVisibleProjectGridIndex(List<ResearchProjectView> projects, String targetId) {
        int idx = 0;
        for (ResearchProjectView proj : projects) {
            if (proj.knowledge() != ResearchKnowledge.UNKNOWN) {
                if (targetId.equals(proj.inventionId())) {
                    return idx;
                }
                idx++;
            }
        }
        return -1;
    }

    private static void assertTextDrawn(
            IndexedCanvas actual, CharsetGlyphSheet charset, int x, int y, String text, int baseColour) {
        for (int c = 0; c < text.length(); c++) {
            var region = charset.glyphRegionFor(text.charAt(c));
            int dstX = x + (c * CharsetGlyphSheet.GLYPH_WIDTH);
            for (int row = 0; row < CharsetGlyphSheet.GLYPH_HEIGHT; row++) {
                for (int col = 0; col < CharsetGlyphSheet.GLYPH_WIDTH; col++) {
                    int expected = (charset.rawPixelAt(region.srcX() + col, region.srcY() + row) + baseColour) & 0xFF;
                    assertThat(actual.pixelAt(dstX + col, y + row))
                            .as("Glyph mismatch for '%s' at (%d,%d)", text, dstX + col, y + row)
                            .isEqualTo(expected);
                }
            }
        }
    }

    private static CampaignSnapshot patchCampaignSnapshot(
            CampaignSnapshot base,
            boolean communicatorDone,
            boolean hyperspaceDriveDone,
            boolean discoverPhoenixAndOfferDrive,
            int scientistLoanTimer,
            long credits,
            StoryClockState clocks) {
        var inventions =
                new ArrayList<CampaignSnapshot.InventionEntry>(base.inventions().size());
        for (var inv : base.inventions()) {
            String id = inv.id().value();
            if (communicatorDone && "communicator".equals(id)) {
                inventions.add(new CampaignSnapshot.InventionEntry(inv.id(), ResearchKnowledge.DONE, -1));
            } else if ("hyperspace-drive".equals(id) && hyperspaceDriveDone) {
                inventions.add(new CampaignSnapshot.InventionEntry(inv.id(), ResearchKnowledge.DONE, -1));
            } else if ("hyperspace-drive".equals(id) && discoverPhoenixAndOfferDrive) {
                inventions.add(new CampaignSnapshot.InventionEntry(inv.id(), ResearchKnowledge.FOR_ANALYSIS, -1));
            } else {
                inventions.add(inv);
            }
        }
        var systems = new LinkedHashMap<>(base.universe().systems());
        if (discoverPhoenixAndOfferDrive) {
            var phoenix = base.universe().systems().keySet().stream()
                    .filter(s -> "phoenix".equals(s.value()))
                    .findFirst()
                    .orElseThrow();
            systems.put(phoenix, SystemKnowledge.EXPLORED);
        }
        var universe = new CampaignSnapshot.UniverseKnowledge(
                base.universe().names(),
                systems,
                base.universe().planets(),
                base.universe().bodies());
        RetainedEconomyState eco = base.strategic().economy();
        RetainedEconomyState.PersonnelSnapshot oldPersonnel = eco.personnel();
        RetainedEconomyState.PersonnelSnapshot patchedPersonnel = new RetainedEconomyState.PersonnelSnapshot(
                oldPersonnel.appointments(),
                oldPersonnel.currentExperience(),
                oldPersonnel.currentSkills(),
                oldPersonnel.courses(),
                oldPersonnel.activeQuote(),
                scientistLoanTimer);
        RetainedEconomyState patchedEco = eco.toBuilder()
                .interaction(new SettledInteraction.None())
                .selectedStarMapSystemId("amnesty")
                .starterTasks(List.of())
                .treasuryCarry(eco.treasuryCarry())
                .remoteOres(eco.remoteOres())
                .storageAlertState(eco.storageAlertState())
                .colonyDetails(eco.colonyDetails())
                .personnel(patchedPersonnel)
                .spaceLocal(eco.spaceLocal())
                .selectedBody(eco.selectedBody())
                .activeResearchId(eco.activeResearchId())
                .satelliteTheftDone(eco.satelliteTheftDone())
                .satelliteTheftTimer(eco.satelliteTheftTimer())
                .reconDetails(eco.reconDetails())
                .messages(eco.messages())
                .activeFleetListMode(eco.activeFleetListMode())
                .selectedMobileFleetId(eco.selectedMobileFleetId())
                .selectedPlanetForceId(eco.selectedPlanetForceId())
                .storyClocks(clocks)
                .build();
        OpeningRecords recs = base.strategic().records();
        var jaanosian = base.strategic().politics().factions().stream()
                .map(f -> f.id())
                .filter(id -> "jaanosian".equals(id.value()))
                .findFirst()
                .orElseThrow();
        var politics = base.strategic().politics().withRelation(jaanosian, FactionRelation.NEUTRAL);
        var strategic = new StrategicState(politics, base.strategic().forces(), recs, patchedEco);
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
                credits,
                base.homeOres(),
                base.productionRate(),
                base.storyGrade(),
                base.sampledDeadline(),
                base.elapsedHours(),
                universe,
                base.facilities(),
                base.facilityAllocatorLastSequence(),
                inventions,
                base.noticeAllocatorLastSequence(),
                strategic);
    }

    private static void writeAndLoad(
            PlaySession session, FileSaveStorage storage, int slotIndex, CampaignSnapshot snapshot) {
        var slot = new SaveSlot.ManualSlot(slotIndex);
        storage.write(slot, SaveKind.MANUAL, snapshot);
        assertThat(dispatch(session, new GameCommand.OpenCampaignDisk()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(dispatch(session, new GameCommand.LoadSave(slot)).status()).isEqualTo(CommandStatus.APPLIED);
    }

    private static void assertPictureRegionMatches(
            IndexedCanvas actual,
            IndexedPicture pic,
            int srcX,
            int srcY,
            int w,
            int h,
            int dstX,
            int dstY,
            int paletteOffset) {
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                int expected = (pic.indexAt(srcX + dx, srcY + dy) + paletteOffset) & 0xFF;
                assertThat(actual.pixelAt(dstX + dx, dstY + dy))
                        .as("Picture mismatch at (%d,%d)", dstX + dx, dstY + dy)
                        .isEqualTo(expected);
            }
        }
    }

    private static void enterCommandRoom(DesktopApplication app, PlaySession session) {
        dispatch(session, new GameCommand.OpenNewGameSetup());
        dispatch(session, new GameCommand.AdvanceFromNewGameSetup());
        dispatch(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        clickScene(app, 160, 100);
    }

    private static void advanceFullHourAndAckNotices(PlaySession session) {
        int before = active(session).elapsedHours();
        dispatch(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        for (int i = 0; i < 120 && active(session).elapsedHours() == before; i++) {
            ackAllNotices(session);
            dispatch(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        }
        ackAllNotices(session);
    }

    private static void advanceOneHour(PlaySession session) {
        int before = active(session).elapsedHours();
        dispatch(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        for (int i = 0; i < 120 && active(session).elapsedHours() == before; i++) {
            if (!(active(session).pendingNotice() instanceof PendingNoticeView.None)) {
                return;
            }
            dispatch(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        }
    }

    private static void ackAllNotices(PlaySession session) {
        for (int step = 0; step < 32 && !(active(session).pendingNotice() instanceof PendingNoticeView.None); step++) {
            GameCommand ack = switch (active(session).pendingNotice()) {
                case PendingNoticeView.DiscoveryPrompt n ->
                    new GameCommand.AcknowledgeDiscoveryNaming(n.noticeId(), n.currentName());
                case PendingNoticeView.IdeaReady n -> new GameCommand.AcknowledgeNotice(n.noticeId());
                case PendingNoticeView.CourseCompleted n -> new GameCommand.AcknowledgeNotice(n.noticeId());
                case PendingNoticeView.CivilNotice n -> new GameCommand.AcknowledgeNotice(n.noticeId());
                case PendingNoticeView.LocalJobReturned n -> new GameCommand.AcknowledgeNotice(n.noticeId());
                case PendingNoticeView.ResearchCompleted n -> new GameCommand.AcknowledgeNotice(n.noticeId());
                case PendingNoticeView.ResearchAdvisory n -> new GameCommand.AcknowledgeNotice(n.noticeId());
                case PendingNoticeView.MoonExploration n -> new GameCommand.AcknowledgeNotice(n.noticeId());
                case PendingNoticeView.ReconNotice n -> new GameCommand.AcknowledgeNotice(n.noticeId());
                case PendingNoticeView.SatelliteTheft n -> new GameCommand.AcknowledgeNotice(n.noticeId());
                case PendingNoticeView.FirstContact n -> new GameCommand.AcknowledgeNotice(n.noticeId());
                case PendingNoticeView.StoryMessageLine n -> new GameCommand.AcknowledgeNotice(n.noticeId());
                case PendingNoticeView.ColonyFounded founded -> new GameCommand.AcknowledgeNotice(founded.noticeId());
                case PendingNoticeView.CampaignAlert alert -> new GameCommand.AcknowledgeNotice(alert.noticeId());
                case PendingNoticeView.None _ -> throw new AssertionError("Unexpected None notice");
            };
            assertThat(dispatch(session, ack).status()).isEqualTo(CommandStatus.APPLIED);
        }
        assertThat(active(session).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
    }

    private static CommandOutcome dispatch(PlaySession session, GameCommand cmd) {
        return session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, cmd));
    }

    private static CampaignView.Active active(PlaySession session) {
        return (CampaignView.Active) session.projection().campaign();
    }

    private static void hoverScene(DesktopApplication app, int sx, int sy) {
        var vp = new SceneViewport(320, 200, 1280, 800).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1280, 800);
    }

    private static void clickScene(DesktopApplication app, int sx, int sy) {
        var vp = new SceneViewport(320, 200, 1280, 800).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1280, 800);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, vp.x(), vp.y(), 1280, 800);
        app.processPointerObservation(0, vp.x(), vp.y(), 1280, 800);
    }

    private static final class FakeAudioDevice implements AudioDevice {
        @Override
        public boolean isMono() {
            return false;
        }

        @Override
        public void writeSamples(short[] samples, int offset, int numSamples) {}

        @Override
        public void writeSamples(float[] samples, int offset, int numSamples) {}

        @Override
        public int getLatency() {
            return 1024;
        }

        @Override
        public void dispose() {}

        @Override
        public void setVolume(float volume) {}

        @Override
        public void pause() {}

        @Override
        public void resume() {}
    }
}
