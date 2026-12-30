package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.badlogic.gdx.Input;
import com.badlogic.gdx.audio.AudioDevice;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.platform.NativeDirectoryChooser;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.AlienPictureAsset;
import org.openreunion.media.asset.DiplomacyScenePictureAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.model.HeroId;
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
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.input.PointerButtons;

class DistressAndAnswerDesktopUiTest {
    private static final long LOAD_SEED = 1_961L;

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "Jaanosian distress with Communicator plays attentio on StoryMessageLine(10), captures pre-talk rolling autosave on Slot 0, renders Talk 4 media & in-interaction Disk continuity, and unlocks Army, Hunter & Laser Cannon via q5 on Floppy and CD")
    void distressMessageAutosaveTalk4DiskContinuityAndUnlocksHoldAcrossEditions(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = desktopPrefs(mediaDir);
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                seedForDistress(catalogue, true),
                prefs,
                MediaManifestLoader.loadDefault(),
                861L,
                storage,
                () -> LOAD_SEED);
        var app = newEntryApp(session, prefs, prefStore);
        try {
            enterCommandRoom(app, session);
            armDistressClockAndReload(session, storage, catalogue);

            // 1. Advancing 1 hour emits StoryMessageLine(10), playing "attentio" SFX and rendering MESSAGE.TXT line 10.
            app.audioController().clearSfxHistoryForTesting();
            advanceOneHourStopAtNotice(session);
            assertThat(active(session).pendingNotice()).isInstanceOf(PendingNoticeView.StoryMessageLine.class);
            var line10 = (PendingNoticeView.StoryMessageLine) active(session).pendingNotice();
            assertThat(line10.lineNumber()).isEqualTo(10);
            assertThat(line10.subjectId()).isEqualTo("jaanosian");

            app.renderCpuFrameForTesting();
            assertThat(app.audioController().sfxHistoryForTesting()).contains("attentio");
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            IndexedCanvas canvas = app.presenter().canvas();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);
            List<String> modalLines =
                    DesktopModalRenderer.formatNoticeModalLines(app.mediaRoles(), admitted, catalogue, line10);
            assertThat(modalLines).isNotEmpty();
            assertNoticeModalDrawn(canvas, charset, modalLines);

            // 2. Dismissing line 10 immediately opens Talk 4 (ALIEN_TALK) and writes pre-talk HOUR_READY Slot 0.
            clickScene(app, 160, 120);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
            assertThat(active(session).economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(4, 1, List.of(1), false, 0, 0));

            SaveStorage.LoadResult rollingResult = storage.read(new SaveSlot.RollingSlot(), catalogue);
            assertThat(rollingResult).isInstanceOf(SaveStorage.LoadResult.Loaded.class);
            CampaignSnapshot rollingSnap = ((SaveStorage.LoadResult.Loaded) rollingResult).snapshot();
            assertThat(rollingSnap.activeScreen()).isEqualTo("COMMAND_ROOM");
            assertThat(rollingSnap.continuation()).isEqualTo(ContinuationKind.HOUR_READY);
            assertThat(rollingSnap.strategic().economy().storyClocks().jaanosianSosDone())
                    .isFalse();
            assertThat(rollingSnap.strategic().economy().storyClocks().jaanosianSosTimer())
                    .isEqualTo(1);

            // 3. Render Talk 4: ATVEZETO, SZEK2, SAJAT1, ALIEN2 (0xB0), TEXT/KERDES4.AT menu rows, ANIM/TALK.SPD.
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            assertThat(app.audioController().activeMusicPath()).isEqualTo("ANIM/TALK.SPD");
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
            assertThat(regionContainsFontColour(canvas, 6, 134, 216, 18, 0xF9)).isTrue();

            // 4. Open in-interaction Disk: sees rolling Autosave on row 13, keeps ANIM/TALK.SPD, Escape stays on
            // Disk, saves mid-interaction to slot 2, reloads it keeping Talk 4 & ANIM/TALK.SPD continuous.
            clickScene(app, 20, 16); // Slot 1: DISK_OPERATIONS
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            assertThat(app.audioController().activeMusicPath()).isEqualTo("ANIM/TALK.SPD");
            app.renderCpuFrameForTesting();
            String rollingDateLabel = "Auto "
                    + rollingSnap.date().year()
                    + "-"
                    + rollingSnap.date().month()
                    + "-"
                    + rollingSnap.date().day();
            assertTextDrawn(canvas, charset, 16, 166, 19, rollingDateLabel, 0xB0);

            clickScene(app, 120, 16); // Slot 3: SAVE
            app.processKeyDown(Input.Keys.ESCAPE, false);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            clickScene(app, 20, 16); // Exit Disk back to Talk 4
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
            assertThat(app.audioController().activeMusicPath()).isEqualTo("ANIM/TALK.SPD");

            // Save mid-interaction to slot 2, then reload and confirm Talk 4 & ANIM/TALK.SPD resume faithfully.
            assertThat(dispatch(session, new GameCommand.OpenCampaignDisk()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.RequestSave(2, "talk4-mid"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
            assertThat(app.audioController().activeMusicPath()).isEqualTo("ANIM/TALK.SPD");

            assertThat(dispatch(session, new GameCommand.OpenCampaignDisk()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
            assertThat(active(session).economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(4, 1, List.of(1), false, 0, 0));
            app.renderCpuFrameForTesting();
            assertThat(app.audioController().activeMusicPath()).isEqualTo("ANIM/TALK.SPD");

            // 5. Drive q1 -> q3 -> Menu 4 -> q5 via UI pointer clicks, verifying locked VALASZ4.AT reply & grants.
            clickTalkOption(app, session, 1);
            app.renderCpuFrameForTesting();
            for (int tick = 0; tick < 8; tick++) {
                app.stepAnimationFrameForTesting();
            }
            app.renderCpuFrameForTesting();
            assertThat(active(session).economy().diplomacy().interaction())
                    .isInstanceOfSatisfying(
                            ActiveInteractionView.AlienTalk.class,
                            t -> assertThat(t.locked()).isTrue());
            assertThat(regionContainsFontColour(canvas, 6, 134, 216, 54, 0xF9)).isTrue();
            clickScene(app, 80, 160); // Complete typewriter
            clickScene(app, 80, 160); // Acknowledge reply

            clickTalkOption(app, session, 3);
            app.renderCpuFrameForTesting();
            clickScene(app, 80, 160);
            clickScene(app, 80, 160);
            assertThat(active(session).economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(4, 4, List.of(4, 5, 6), false, 0, 0));

            clickTalkOption(app, session, 5);
            app.renderCpuFrameForTesting();
            assertThat(active(session).economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(4, 4, List.of(4, 5, 6), true, 6, 0));
            assertThat(knowledgeOf(active(session), "hunter")).isEqualTo(ResearchKnowledge.DONE);
            assertThat(knowledgeOf(active(session), "laser-cannon")).isEqualTo(ResearchKnowledge.DONE);
            assertThat(active(session).economy().fleets().groupKindPermissions())
                    .containsExactly(true, true, false, false);

            clickScene(app, 80, 160);
            clickScene(app, 80, 160);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

            // 6. Verify unlocked Army group kind renders and cycles in NEW_FLEET_GROUP.
            assertThat(dispatch(session, new GameCommand.HireCandidate("bruce-jordan"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenShipInfo()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenNewFleetEditor()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            assertTextDrawn(canvas, charset, 135, 119, 13, "Army", 0xFC);
            clickScene(app, 170, 122); // Change type -> Trade
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            assertTextDrawn(canvas, charset, 135, 119, 13, "Trade", 0xFC);
            clickScene(app, 170, 122); // Change type -> cycles back to Army
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            assertTextDrawn(canvas, charset, 135, 119, 13, "Army", 0xFC);
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "Jaanosian distress q6 refusal exits cleanly without grants, and missing Communicator emits line 6 without Talk 4 across Floppy and CD")
    void distressRefusalQ6AndMissingCommunicatorLine6HoldAcrossEditions(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();

        // Branch A: Communicator DONE, choose q6 -> exits Talk 4 without grants.
        verifyRefusalBranch(catalogue, mediaDir, tempDir.resolve("refuse"));

        // Branch B: Communicator DEVELOPING -> StoryMessageLine(6), no Talk 4.
        verifyMissingCommunicatorBranch(catalogue, mediaDir, tempDir.resolve("no-comm"));
    }

    private static void verifyRefusalBranch(DefinitionCatalogue catalogue, Path mediaDir, Path workDir)
            throws IOException {
        ApplicationPreferences prefs = desktopPrefs(mediaDir);
        var prefStore = PreferencesPersistence.forFile(workDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(workDir.resolve("saves"));
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                seedForDistress(catalogue, true),
                prefs,
                MediaManifestLoader.loadDefault(),
                862L,
                storage,
                () -> LOAD_SEED);
        var app = newEntryApp(session, prefs, prefStore);
        try {
            enterCommandRoom(app, session);
            armDistressClockAndReload(session, storage, catalogue);
            advanceOneHourStopAtNotice(session);
            clickScene(app, 160, 120);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);

            clickTalkOption(app, session, 1);
            app.renderCpuFrameForTesting();
            clickScene(app, 80, 160);
            clickScene(app, 80, 160);

            clickTalkOption(app, session, 3);
            app.renderCpuFrameForTesting();
            clickScene(app, 80, 160);
            clickScene(app, 80, 160);
            assertThat(active(session).economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(4, 4, List.of(4, 5, 6), false, 0, 0));

            clickTalkOption(app, session, 6);
            app.renderCpuFrameForTesting();
            assertThat(active(session).economy().diplomacy().interaction())
                    .isInstanceOfSatisfying(
                            ActiveInteractionView.AlienTalk.class,
                            t -> assertThat(t.locked()).isTrue());
            clickScene(app, 80, 160);
            clickScene(app, 80, 160);

            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(active(session).economy().diplomacy().interaction())
                    .isInstanceOf(ActiveInteractionView.None.class);
            assertThat(knowledgeOf(active(session), "hunter")).isEqualTo(ResearchKnowledge.UNKNOWN);
            assertThat(knowledgeOf(active(session), "laser-cannon")).isEqualTo(ResearchKnowledge.UNKNOWN);
            assertThat(active(session).economy().fleets().groupKindPermissions())
                    .containsExactly(false, true, false, false);
        } finally {
            app.dispose();
        }
    }

    private static void verifyMissingCommunicatorBranch(DefinitionCatalogue catalogue, Path mediaDir, Path workDir)
            throws IOException {
        ApplicationPreferences prefs = desktopPrefs(mediaDir);
        var prefStore = PreferencesPersistence.forFile(workDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(workDir.resolve("saves"));
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                seedForDistress(catalogue, false),
                prefs,
                MediaManifestLoader.loadDefault(),
                863L,
                storage,
                () -> LOAD_SEED);
        var app = newEntryApp(session, prefs, prefStore);
        try {
            enterCommandRoom(app, session);
            armDistressClockAndReload(session, storage, catalogue);

            app.audioController().clearSfxHistoryForTesting();
            advanceOneHourStopAtNotice(session);
            assertThat(active(session).pendingNotice()).isInstanceOf(PendingNoticeView.StoryMessageLine.class);
            var line6 = (PendingNoticeView.StoryMessageLine) active(session).pendingNotice();
            assertThat(line6.lineNumber()).isEqualTo(6);
            app.renderCpuFrameForTesting();
            assertThat(app.audioController().sfxHistoryForTesting()).contains("attentio");

            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            List<String> lines =
                    DesktopModalRenderer.formatNoticeModalLines(app.mediaRoles(), admitted, catalogue, line6);
            assertThat(lines).isNotEmpty();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);
            assertNoticeModalDrawn(app.presenter().canvas(), charset, lines);

            clickScene(app, 160, 120);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(active(session).economy().diplomacy().interaction())
                    .isInstanceOf(ActiveInteractionView.None.class);
        } finally {
            app.dispose();
        }
    }

    private static void armDistressClockAndReload(
            PlaySession session, FileSaveStorage storage, DefinitionCatalogue catalogue) {
        assertThat(dispatch(session, new GameCommand.OpenCampaignDisk()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(dispatch(session, new GameCommand.RequestSave(1, "distress-base"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        CampaignSnapshot base =
                ((SaveStorage.LoadResult.Loaded) storage.read(new SaveSlot.ManualSlot(1), catalogue)).snapshot();
        var baseEco = base.strategic().economy();
        var systems = new java.util.LinkedHashMap<>(base.universe().systems());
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
        SaveStorage.WriteResult writeRes = storage.write(new SaveSlot.ManualSlot(4), SaveKind.MANUAL, armed);
        assertThat(writeRes).as("Write result: %s", writeRes).isInstanceOf(SaveStorage.WriteResult.Written.class);
        assertThat(dispatch(session, new GameCommand.OpenCampaignDisk()).status())
                .isEqualTo(CommandStatus.APPLIED);
        CommandOutcome loadOutcome = dispatch(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(4)));
        assertThat(loadOutcome.status())
                .as("LoadSave detail: %s", loadOutcome.detail())
                .isEqualTo(CommandStatus.APPLIED);
    }

    private static void clickTalkOption(DesktopApplication app, PlaySession session, int targetQuestionLine) {
        int matchedRow = -1;
        for (int r = 1; r <= 7; r++) {
            if (DiplomacyAndLocalInput.wrappedAlienTalkQuestionLineAtRow(app, session.projection(), r)
                    == targetQuestionLine) {
                matchedRow = r;
                break;
            }
        }
        assertThat(matchedRow)
                .as("Expected Talk 4 visual row for question line %d", targetQuestionLine)
                .isGreaterThan(0);
        int sy = 134 + ((matchedRow - 1) * 9) + 4;
        clickScene(app, 40, sy);
    }

    private static ResearchKnowledge knowledgeOf(CampaignView.Active active, String inventionId) {
        return active.economy().research().projects().stream()
                .filter(p -> inventionId.equals(p.inventionId()))
                .findFirst()
                .orElseThrow()
                .knowledge();
    }

    private static boolean regionContainsFontColour(IndexedCanvas canvas, int x, int y, int w, int h, int colour) {
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                if (canvas.pixelAt(x + dx, y + dy) == colour) {
                    return true;
                }
            }
        }
        return false;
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

    private static void assertNoticeModalDrawn(IndexedCanvas canvas, CharsetGlyphSheet charset, List<String> lines) {
        int lineCount = Math.min(DesktopModalRenderer.MODAL_MAX_LINES, lines.size());
        int maxW = 1;
        for (int i = 0; i < lineCount; i++) {
            maxW = Math.max(
                    maxW,
                    Math.min(
                            DesktopModalRenderer.MODAL_LINE_MAX_CHARS,
                            lines.get(i).length()));
        }
        int x0 = 160 - ((maxW * 6) / 2);
        int y0 = 124 - ((lineCount * 9) / 2);
        for (int i = 0; i < lineCount; i++) {
            String raw = lines.get(i);
            String clipped = raw.length() > DesktopModalRenderer.MODAL_LINE_MAX_CHARS
                    ? raw.substring(0, DesktopModalRenderer.MODAL_LINE_MAX_CHARS)
                    : raw;
            assertTextDrawn(canvas, charset, x0, y0 + 1 + (i * 9), maxW, clipped, 0xF9);
        }
    }

    private static void assertTextDrawn(
            IndexedCanvas actual, CharsetGlyphSheet charset, int x, int y, int widthChars, String text, int colour) {
        var ref = new IndexedCanvas();
        ref.fillRect(x, y, widthChars * 6, 8, 0x00);
        CharsetBlitter.drawText6x8(ref, charset, x, y, widthChars, text, colour);
        int glyphPixels = 0;
        for (int dy = 0; dy < 8 && (y + dy) < IndexedCanvas.HEIGHT; dy++) {
            for (int dx = 0; dx < widthChars * 6 && (x + dx) < IndexedCanvas.WIDTH; dx++) {
                int refPx = ref.pixelAt(x + dx, y + dy);
                if (refPx != 0x00) {
                    assertThat(actual.pixelAt(x + dx, y + dy))
                            .as("Pixel mismatch at (%d,%d) for '%s'", x + dx, y + dy, text)
                            .isEqualTo(refPx);
                    glyphPixels++;
                }
            }
        }
        assertThat(glyphPixels)
                .as("Expected non-empty glyph pixels for '%s'", text)
                .isPositive();
    }

    private static ApplicationPreferences desktopPrefs(Path mediaDir) {
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
        return ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(mediaDir);
    }

    private static DesktopApplication newEntryApp(
            PlaySession session, ApplicationPreferences prefs, PreferencesPersistence prefStore) {
        var fakeAudio = new FakeAudioDevice();
        return DesktopApplication.builder(session, prefs, prefStore)
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(false)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> fakeAudio)
                .build();
    }

    private static NewGameSeed seedForDistress(DefinitionCatalogue catalogue, boolean communicatorDone)
            throws IOException {
        String raw;
        try (InputStream in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            assertThat(in).isNotNull();
            raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        String commKnowledge = communicatorDone ? "done" : "developing";
        String patched = replaceRequired(
                raw, "\"amnesty\\.p7\": \"discoverable-observatory\",", "\"amnesty.p7\": \"explored\",");
        patched = replaceRequired(
                patched, "(\"id\": \"communicator\",\\s*\"knowledge\": \")unknown\"", "$1" + commKnowledge + "\"");
        patched = replaceRequired(
                patched,
                "(\"id\": \"jaanosian\",\\s*\"currentHome\": \"amnesty\\.p7\",\\s*\"alive\": true,\\s*\"relation\":)\\s*\"uncontacted\",",
                "$1 \"neutral\",");
        return NewGameSeedLoader.decode(patched.getBytes(StandardCharsets.UTF_8), catalogue);
    }

    private static String replaceRequired(String input, String regex, String replacement) {
        String out = input.replaceFirst(regex, replacement);
        if (Objects.equals(input, out)) {
            throw new IllegalStateException("Expected regex to match seed JSON: " + regex);
        }
        return out;
    }

    private static void enterCommandRoom(DesktopApplication app, PlaySession session) {
        dispatch(session, new GameCommand.OpenNewGameSetup());
        dispatch(session, new GameCommand.AdvanceFromNewGameSetup());
        dispatch(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        clickScene(app, 160, 100);
    }

    private static void advanceOneHourStopAtNotice(PlaySession session) {
        int before = active(session).elapsedHours();
        dispatch(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        for (int i = 0; i < 120 && active(session).elapsedHours() == before; i++) {
            if (!(active(session).pendingNotice() instanceof PendingNoticeView.None)) {
                return;
            }
            dispatch(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        }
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
