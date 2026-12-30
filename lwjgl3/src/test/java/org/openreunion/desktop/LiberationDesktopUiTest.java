package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.badlogic.gdx.Application;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Graphics;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.audio.AudioDevice;
import com.badlogic.gdx.graphics.GL20;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.platform.NativeDirectoryChooser;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.json.ParsedJsonObject;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.AdmittedMember;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaAdmissionResult;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.media.admission.MediaRejection;
import org.openreunion.media.admission.MediaRejectionReason;
import org.openreunion.media.asset.CutsceneAnimAsset;
import org.openreunion.media.asset.CutsceneMusicAsset;
import org.openreunion.media.asset.CutsceneStillAsset;
import org.openreunion.media.asset.PictureAsset;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.model.StaffRole;
import org.openreunion.model.UnitClass;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.preferences.MusicFormat;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.GroundCombatView;
import org.openreunion.session.projection.MediaStateProjection;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SpaceCombatView;
import org.openreunion.session.projection.TerminalOutcome;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.testing.bundled.BundledCampaignFixtures;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.screen.colony.ColonyScreenHotspots;
import org.openreunion.ui.screen.fleet.FleetScreenHotspots;
import org.openreunion.ui.screen.survey.SurveyScreenHotspots;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

class LiberationDesktopUiTest {
    private static final String HOME = "amnesty.p5";
    private static final String EARTH = "sun.p3";
    private static final long TEST_SEED = 19_451L;

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "Desktop UI admits playable-complete, plays full Descriptor 36 Victory sequence with fades, 16-frame ANIM1, white-flash RETURN, 800-line CR1..CR3 scroll, suppressed chrome/cursors, and ENDSEQ.MOD even under FM mode")
    void playsVictoryEndingSequenceWithFadesScrollSuppressedChromeCursorsAndEndseqAcrossEditions(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        MediaRecipe loaded = MediaManifestLoader.loadDefault();
        assertThat(DesktopLauncher.loadProductionRecipe()).isEqualTo(loaded);
        assertThat(loaded.recipeRevision()).isEqualTo(2);
        assertThat(loaded.requiredMembers()).hasSize(867);

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs =
                desktopPrefs(mediaDir).withAudio(desktopPrefs(mediaDir).audio().withMusicFormat(MusicFormat.FM));
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));

        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                TEST_SEED,
                storage,
                () -> TEST_SEED);
        var app = newEntryApp(session, prefs, prefStore);
        var bridge = new FakeCursorBridge();
        app.setWindowCursorBridgeForTesting(bridge);
        try {
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            assertThat(admitted.membersByCanonicalPath()).hasSize(867);
            armAndWinEarthLiberationToVictoryScreen(app, session, storage);

            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.VICTORY_ENDING);
            assertThat(active(session).storyGrade()).isEqualTo(6);
            assertThat(active(session).economy().terminalOutcome())
                    .isEqualTo(new TerminalOutcome.Victory("EARTH_LIBERATED"));
            assertThat(active(session).economy().body(EARTH).orElseThrow().ownedByPlayer())
                    .isTrue();
            assertThat(active(session).economy().body(EARTH).orElseThrow().population())
                    .isBetween(2_000, 4_999);

            // Verify ENDSEQ.MOD plays unconditionally even when MusicFormat.FM preference is active.
            assertThat(app.audioController().activeTrackKey()).isEqualTo("endseq");
            assertThat(app.audioController().activeMusicPath()).isEqualTo("VICTORY/ENDSEQ.MOD");
            assertThat(app.audioController().activeMusicFormat()).isEqualTo(MusicFormat.MOD);
            assertThat(app.audioController().isPlayingMusic()).isTrue();
            assertThat(app.audioController().activeTrackKey()).isNotEqualTo("failure");
            assertThat(app.preferredMusicFormat()).isEqualTo(MusicFormat.FM);
            short[] musicPcm = new short[1024 * 2];
            app.audioController().mixNextChunkForTesting(musicPcm, 1024);
            assertThat(hasNonZeroAudio(musicPcm)).isTrue();

            // Verify zero toolbar/hotspots, non-live clock, and ignored pointer/keyboard inputs on VICTORY_ENDING.
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState()))
                    .isEqualTo(ToolbarSlots.empty());
            assertThat(DesktopInputRouter.activeScreenHotspots(app, session.projection(), app.uiState()))
                    .isEmpty();
            assertThat(DesktopInputRouter.isClockLiveScreen(session.projection(), app.uiState()))
                    .isFalse();

            // Verify initial TX1 tick 0 starts at exact RGB (0, 0, 0) across all 64,000 pixels.
            assertThat(app.uiState().victoryStage()).isEqualTo(VictoryStage.TX1);
            assertThat(app.uiState().victoryStageTick()).isZero();
            app.renderCpuFrameForTesting();
            assertAllPixelsRgb(app.presenter().rgbaBytesCopy(), 0, 0, 0);

            // Advance to TX1 full brightness, verify full 320x200 matches TX1.PIC with zero chrome and zero software
            // cursor even with pointer inside the scene!
            advanceToVictoryStageAndTick(app, VictoryStage.TX1, 40);
            app.uiState().updatePointerLocation(500.0, 350.0, 160, 100, true);
            app.renderCpuFrameForTesting();
            byte[] withPointerInside = app.presenter().rgbaBytesCopy();
            app.uiState().updatePointerLocation(0.0, 0.0, -1, -1, false);
            app.renderCpuFrameForTesting();
            byte[] withPointerOutside = app.presenter().rgbaBytesCopy();
            assertThat(withPointerInside).isEqualTo(withPointerOutside);
            IndexedPicture tx1Pic = app.mediaRoles().readIndexedPicture(admitted, CutsceneStillAsset.VICTORY_TX1);
            assertCanvasMatchesFullPicture(
                    app.presenter().canvas(), app.presenter().dac(), tx1Pic);

            // Verify clicks and keys are ignored without advancing or skipping stage.
            VictoryStage stageBeforeInput = app.uiState().victoryStage();
            int tickBeforeInput = app.uiState().victoryStageTick();
            long revBeforeInput = session.projection().revision();
            clickScene(app, 160, 100);
            for (int key : List.of(
                    Input.Keys.SPACE,
                    Input.Keys.ENTER,
                    Input.Keys.ESCAPE,
                    Input.Keys.H,
                    Input.Keys.TAB,
                    Input.Keys.F2,
                    Input.Keys.F5,
                    Input.Keys.F11)) {
                app.processKeyDown(key, false);
            }
            assertThat(app.uiState().victoryStage()).isEqualTo(stageBeforeInput);
            assertThat(app.uiState().victoryStageTick()).isEqualTo(tickBeforeInput);
            assertThat(app.uiState().isKeyboardFocusVisible()).isFalse();
            assertThat(session.projection().revision()).isEqualTo(revBeforeInput);

            // Verify OS cursor hiding inside scaled 320x200 viewport and restoration in letterbox / EXITED.
            verifyOsCursorVisibilityOnVictoryEnding(app, bridge);

            // Verify TX1 ends at exact black before TX2.
            advanceToVictoryStageEnd(app, VictoryStage.TX1);
            app.renderCpuFrameForTesting();
            assertAllPixelsRgb(app.presenter().rgbaBytesCopy(), 0, 0, 0);

            // Verify TX2 stage starts black, shows TX2.PIC, and ends black.
            app.stepAnimationFrameForTesting();
            assertThat(app.uiState().victoryStage()).isEqualTo(VictoryStage.TX2);
            app.renderCpuFrameForTesting();
            assertAllPixelsRgb(app.presenter().rgbaBytesCopy(), 0, 0, 0);
            advanceToVictoryStageAndTick(app, VictoryStage.TX2, 40);
            app.renderCpuFrameForTesting();
            assertCanvasMatchesFullPicture(
                    app.presenter().canvas(),
                    app.presenter().dac(),
                    app.mediaRoles().readIndexedPicture(admitted, CutsceneStillAsset.VICTORY_TX2));
            advanceToVictoryStageEnd(app, VictoryStage.TX2);
            app.renderCpuFrameForTesting();
            assertAllPixelsRgb(app.presenter().rgbaBytesCopy(), 0, 0, 0);

            // Verify PAL1 fades in from black to full PAL1.PIC without fading back out before ANIM1.
            app.stepAnimationFrameForTesting();
            assertThat(app.uiState().victoryStage()).isEqualTo(VictoryStage.PAL1);
            app.renderCpuFrameForTesting();
            assertAllPixelsRgb(app.presenter().rgbaBytesCopy(), 0, 0, 0);
            advanceToVictoryStageEnd(app, VictoryStage.PAL1);
            app.renderCpuFrameForTesting();
            IndexedPicture pal1Pic = app.mediaRoles().readIndexedPicture(admitted, CutsceneStillAsset.VICTORY_PAL1);
            assertCanvasMatchesFullPicture(
                    app.presenter().canvas(), app.presenter().dac(), pal1Pic);

            // Verify ANIM1 plays ONLY frames 0..15 (16 frames), never frames 16..18!
            app.stepAnimationFrameForTesting();
            assertThat(app.uiState().victoryStage()).isEqualTo(VictoryStage.ANIM1);
            List<IndexedPicture> aniFrames =
                    app.mediaRoles().readAnimFrames(admitted, CutsceneAnimAsset.VICTORY_ENDING);
            assertThat(aniFrames).hasSize(19);
            Set<Integer> seenAnimFrames = new HashSet<>();
            while (app.uiState().victoryStage() == VictoryStage.ANIM1) {
                int frame = app.uiState().victoryAnimFrame();
                seenAnimFrames.add(frame);
                assertThat(frame).isBetween(0, 15);
                if (app.uiState().victoryStageTick() < 80) {
                    app.renderCpuFrameForTesting();
                    assertCanvasMatchesPicturePixels(app.presenter().canvas(), aniFrames.get(frame));
                }
                app.stepAnimationFrameForTesting();
            }
            assertThat(seenAnimFrames).containsExactlyInAnyOrder(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15);

            // Verify RETURN opens at pure white flash (255,255,255), fades to full RETURN.PIC palette, then fades to
            // black.
            assertThat(app.uiState().victoryStage()).isEqualTo(VictoryStage.RETURN);
            assertThat(app.uiState().victoryStageTick()).isZero();
            app.renderCpuFrameForTesting();
            assertAllPixelsRgb(app.presenter().rgbaBytesCopy(), 255, 255, 255);
            advanceToVictoryStageAndTick(app, VictoryStage.RETURN, 10);
            app.renderCpuFrameForTesting();
            assertCanvasMatchesFullPicture(
                    app.presenter().canvas(),
                    app.presenter().dac(),
                    app.mediaRoles().readIndexedPicture(admitted, CutsceneStillAsset.VICTORY_RETURN));
            advanceToVictoryStageEnd(app, VictoryStage.RETURN);
            app.renderCpuFrameForTesting();
            assertAllPixelsRgb(app.presenter().rgbaBytesCopy(), 0, 0, 0);

            // Verify ordered TX3 -> EARTH -> END -> TX4 -> TX5 progression.
            List<Map.Entry<VictoryStage, PictureAsset>> tailCards = List.of(
                    Map.entry(VictoryStage.TX3, CutsceneStillAsset.VICTORY_TX3),
                    Map.entry(VictoryStage.EARTH, CutsceneStillAsset.VICTORY_EARTH),
                    Map.entry(VictoryStage.END, CutsceneStillAsset.VICTORY_END),
                    Map.entry(VictoryStage.TX4, CutsceneStillAsset.VICTORY_TX4),
                    Map.entry(VictoryStage.TX5, CutsceneStillAsset.VICTORY_TX5));
            for (var card : tailCards) {
                app.stepAnimationFrameForTesting();
                assertThat(app.uiState().victoryStage()).isEqualTo(card.getKey());
                app.renderCpuFrameForTesting();
                assertAllPixelsRgb(app.presenter().rgbaBytesCopy(), 0, 0, 0);
                advanceToVictoryStageAndTick(app, card.getKey(), 70);
                app.renderCpuFrameForTesting();
                assertCanvasMatchesFullPicture(
                        app.presenter().canvas(),
                        app.presenter().dac(),
                        app.mediaRoles().readIndexedPicture(admitted, card.getValue()));
                advanceToVictoryStageEnd(app, card.getKey());
                app.renderCpuFrameForTesting();
                assertAllPixelsRgb(app.presenter().rgbaBytesCopy(), 0, 0, 0);
            }

            // Verify CR1..CR3 800-line vertical scroll: black at 0, CR1 at 200, CR2 at 400, CR3 at 600, all black at
            // 800.
            app.stepAnimationFrameForTesting();
            assertThat(app.uiState().victoryStage()).isEqualTo(VictoryStage.CREDITS_SCROLL);
            assertThat(app.uiState().victoryScrollLine()).isZero();
            app.renderCpuFrameForTesting();
            assertAllPixelsRgb(app.presenter().rgbaBytesCopy(), 0, 0, 0);

            advanceToCreditsLine(app, 200);
            app.renderCpuFrameForTesting();
            assertCanvasMatchesFullPicture(
                    app.presenter().canvas(),
                    app.presenter().dac(),
                    app.mediaRoles().readIndexedPicture(admitted, CutsceneStillAsset.VICTORY_CR1));

            advanceToCreditsLine(app, 400);
            app.renderCpuFrameForTesting();
            assertCanvasMatchesFullPicture(
                    app.presenter().canvas(),
                    app.presenter().dac(),
                    app.mediaRoles().readIndexedPicture(admitted, CutsceneStillAsset.VICTORY_CR2));

            advanceToCreditsLine(app, 600);
            app.renderCpuFrameForTesting();
            assertCanvasMatchesFullPicture(
                    app.presenter().canvas(),
                    app.presenter().dac(),
                    app.mediaRoles().readIndexedPicture(admitted, CutsceneStillAsset.VICTORY_CR3));

            advanceToCreditsLine(app, 800);
            app.renderCpuFrameForTesting();
            assertAllPixelsRgb(app.presenter().rgbaBytesCopy(), 0, 0, 0);

            // Next tick completes sequence and dispatches RequestExit cleanly -> EXITED.
            app.stepAnimationFrameForTesting();
            assertThat(app.uiState().victoryStage()).isEqualTo(VictoryStage.COMPLETED);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.EXITED);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Missing ending assets trigger runtime recovery to MEDIA_BOOTSTRAP preserving settled victory state and support reselect recovery or clean exit")
    void missingEndingAssetsRecoverToMediaBootstrapWithoutMutatingSettledVictory(@TempDir Path tempDir)
            throws IOException {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();

        MediaRecipe loaded = MediaManifestLoader.loadDefault();

        // 1. Entering VICTORY_ENDING with a recipe omitting VICTORY/* catches MediaVerificationException
        // -> MEDIA_BOOTSTRAP, retains TerminalOutcome.Victory("EARTH_LIBERATED"), refuses strategic actions, and exits.
        verifyMissingEndingAssetRecoveryBranch(
                catalogue,
                floppyDir,
                loaded.without(m -> m.canonicalRelativePath().startsWith("VICTORY/")),
                "VICTORY/ENDSEQ.MOD",
                tempDir.resolve("rigel-subset"));

        // 2. Derived recipe omitting ONLY VICTORY/ENDSEQ.MOD catches missing audio role immediately on VICTORY_ENDING.
        verifyMissingEndingAssetRecoveryBranch(
                catalogue,
                floppyDir,
                loaded.without(CutsceneMusicAsset.VICTORY_ENDSEQ),
                "VICTORY/ENDSEQ.MOD",
                tempDir.resolve("missing-endseq"));

        // 3. Derived recipe omitting ONLY VICTORY/CR3.PIC catches missing visual role immediately on VICTORY_ENDING.
        verifyMissingEndingAssetRecoveryBranch(
                catalogue,
                floppyDir,
                loaded.without(CutsceneStillAsset.VICTORY_CR3),
                "VICTORY/CR3.PIC",
                tempDir.resolve("missing-cr3"));

        // 4. Full playable-complete recovery: retained snapshot insulates live victory on TX1.PIC deletion ->
        // runtime failure drops to MEDIA_BOOTSTRAP preserving settled state -> failed RetryMedia ->
        // SelectMediaDirectory to valid complete copy -> resumes VICTORY_ENDING cleanly from TX1 to EXITED!
        Path completeCopy = copyPlayableComplete(floppyDir, tempDir.resolve("complete-copy"));
        Path mutableCopy = copyPlayableComplete(floppyDir, tempDir.resolve("mutable-copy"));
        ApplicationPreferences prefs = desktopPrefs(mutableCopy);
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("recovery-config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("recovery-saves"));
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                TEST_SEED + 7L,
                storage,
                () -> TEST_SEED + 7L);
        var app = newEntryApp(session, prefs, prefStore);
        try {
            String noticeId = armAndWinEarthLiberationToAlert(app, session, storage);
            CommandOutcome ackOutcome = app.dispatchFromUi(new GameCommand.AcknowledgeNotice(noticeId));
            assertThat(ackOutcome.status()).isEqualTo(CommandStatus.APPLIED);

            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.VICTORY_ENDING);
            assertThat(active(session).economy().terminalOutcome())
                    .isEqualTo(new TerminalOutcome.Victory("EARTH_LIBERATED"));
            long settledRevision = session.projection().revision();
            int settledPop = active(session).economy().body(EARTH).orElseThrow().population();
            assertThat(settledPop).isBetween(2_000, 4_999);
            assertThat(app.audioController().isPlayingMusic()).isTrue();

            // Retained admission snapshot insulates live Victory rendering even after deleting TX1.PIC on disk.
            Files.delete(mutableCopy.resolve("VICTORY/TX1.PIC"));
            app.renderCpuFrameForTesting();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.VICTORY_ENDING);

            AdmittedMediaSet admittedCopy = session.admittedMediaSet().orElseThrow();
            session.reportMediaFailure(
                    admittedCopy,
                    new MediaRejection(
                            MediaRejectionReason.MISSING_REQUIRED_MEMBER,
                            "picture.indexed",
                            "VICTORY/TX1.PIC",
                            admittedCopy.recipeId(),
                            admittedCopy.recipeRevision(),
                            "Missing VICTORY/TX1.PIC on disk"));

            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);
            assertThat(session.projection().mediaState())
                    .isInstanceOfSatisfying(MediaStateProjection.Rejected.class, rejected -> {
                        assertThat(rejected.rejection().reason())
                                .isEqualTo(MediaRejectionReason.MISSING_REQUIRED_MEMBER);
                        assertThat(rejected.rejection().relativePath()).isEqualTo("VICTORY/TX1.PIC");
                    });
            assertThat(active(session).economy().terminalOutcome())
                    .isEqualTo(new TerminalOutcome.Victory("EARTH_LIBERATED"));
            assertThat(active(session).economy().body(EARTH).orElseThrow().ownedByPlayer())
                    .isTrue();
            assertThat(active(session).economy().body(EARTH).orElseThrow().population())
                    .isEqualTo(settledPop);

            // Retry while still missing fails on disk AND syncs stopped music on MEDIA_BOOTSTRAP.
            CommandOutcome failedRetry = app.dispatchFromUi(new GameCommand.RetryMedia());
            assertThat(failedRetry.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(failedRetry.reason()).isEqualTo(RejectionReason.MEDIA_REJECTED);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);
            assertThat(app.audioController().isPlayingMusic()).isFalse();

            // Strategic commands remain refused on MEDIA_BOOTSTRAP with terminal victory settled.
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.AdvanceOpportunity(Phase.WAITING)))
                            .reason())
                    .isEqualTo(RejectionReason.WRONG_PHASE);

            // Reselect intact playable-complete copy -> returns directly to VICTORY_ENDING at TX1 and plays cleanly!
            CommandOutcome reselected = app.dispatchFromUi(new GameCommand.SelectMediaDirectory(completeCopy));
            assertThat(reselected.status()).isEqualTo(CommandStatus.APPLIED);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.VICTORY_ENDING);
            assertThat(session.projection().revision()).isGreaterThan(settledRevision);
            assertThat(active(session).economy().body(EARTH).orElseThrow().population())
                    .isEqualTo(settledPop);
            assertThat(active(session).economy().terminalOutcome())
                    .isEqualTo(new TerminalOutcome.Victory("EARTH_LIBERATED"));
            assertThat(app.uiState().victoryStage()).isEqualTo(VictoryStage.TX1);
            assertThat(app.audioController().activeMusicPath()).isEqualTo("VICTORY/ENDSEQ.MOD");

            for (int step = 0; step < 3_500 && session.projection().activeScreen() != NavigationScreen.EXITED; step++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.EXITED);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Dormant descriptors 6, 9, 26, 27, and 31 have zero vector specs, zero NavigationScreen bindings, and zero dormant toolbar commands")
    void dormantDescriptorsHaveZeroActiveScreenOrToolbarBindings() throws IOException {
        Set<Integer> dormantDescriptors = Set.of(6, 9, 26, 27, 31);
        String json;
        try (InputStream in =
                LiberationDesktopUiTest.class.getResourceAsStream("/org/openreunion/desktop/ui-screen-vectors.json")) {
            assertThat(in).isNotNull();
            json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        record VictoryVectorRecord(
                String key,
                int descriptor,
                String backdropPath,
                boolean clockLive,
                List<String> toolbar,
                List<Object> hotspots,
                List<Object> excludedRegions) {}
        ParsedJsonObject root = StrictJson.parseObject(json);
        Set<Integer> vectorDescriptors = new HashSet<>();
        for (ParsedJsonObject screen : root.requireObjectList("screens")) {
            int descriptor = screen.requireInt("descriptor");
            vectorDescriptors.add(descriptor);
            if (descriptor == 36) {
                VictoryVectorRecord victoryVector = screen.bind(VictoryVectorRecord.class);
                assertThat(victoryVector.key()).isEqualTo("VICTORY_ENDING");
                assertThat(victoryVector.hotspots()).isEmpty();
                assertThat(victoryVector.toolbar()).containsExactly("", "", "", "", "", "", "", "", "", "", "", "");
            }
        }
        assertThat(vectorDescriptors).contains(36);
        assertThat(vectorDescriptors).doesNotContainAnyElementsOf(dormantDescriptors);

        assertThat(EnumSet.allOf(NavigationScreen.class)).doesNotContainNull();
        for (NavigationScreen nav : NavigationScreen.values()) {
            assertThat(nav.name()).doesNotContain("TRADER", "MERCHANT", "KERESKED", "DORMANT");
        }
        assertThat(ToolbarCommand.values()).hasSize(76);
        assertThat(Arrays.stream(ToolbarCommand.values())
                        .filter(ToolbarCommand::original)
                        .count())
                .isEqualTo(71L);
        assertThat(Arrays.stream(ToolbarCommand.values())
                        .filter(cmd -> !cmd.original())
                        .count())
                .isEqualTo(5L);
        for (ToolbarCommand command : ToolbarCommand.values()) {
            assertThat(command.name()).doesNotContain("NONE", "TRADE", "RESOURCE_MINE", "TALK_TO_MAN", "DEFEND");
        }
        for (ToolbarSlots toolbar : List.of(
                ColonyScreenHotspots.commandRoomToolbar(),
                ColonyScreenHotspots.commandersToolbar(),
                ColonyScreenHotspots.advisorToolbar(true),
                ColonyScreenHotspots.colonisationToolbar(),
                ColonyScreenHotspots.spaceLocalBarToolbar(),
                ColonyScreenHotspots.spaceLocalDialogueToolbar(true),
                ColonyScreenHotspots.alienTalkToolbar(true),
                ColonyScreenHotspots.mainComputerToolbar(),
                ColonyScreenHotspots.spaceCombatToolbar(),
                ColonyScreenHotspots.spaceCombatResultToolbar(),
                ColonyScreenHotspots.groundCombatToolbar(),
                ColonyScreenHotspots.groundCombatResultToolbar(),
                ColonyScreenHotspots.defeatEndingToolbar(),
                ColonyScreenHotspots.victoryEndingToolbar(),
                ColonyScreenHotspots.diskToolbar(true, false),
                FleetScreenHotspots.cargoManifestToolbar(),
                FleetScreenHotspots.newFleetGroupToolbar(),
                SurveyScreenHotspots.researchToolbar(),
                SurveyScreenHotspots.infoBuyToolbar(),
                SurveyScreenHotspots.buyEditorToolbar())) {
            for (ToolbarCommand cmd : toolbar.presentCommands()) {
                assertThat(cmd.original()).isTrue();
            }
        }
    }

    private void verifyMissingEndingAssetRecoveryBranch(
            DefinitionCatalogue catalogue, Path mediaDir, MediaRecipe recipe, String expectedMissingPath, Path root)
            throws IOException {
        var prefStore = PreferencesPersistence.forFile(root.resolve("config/preferences.json"));
        ApplicationPreferences prefs = desktopPrefs(mediaDir);
        prefStore.save(prefs);
        var storage = new FileSaveStorage(root.resolve("saves"));
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                recipe,
                TEST_SEED + 11L,
                storage,
                () -> TEST_SEED + 11L);
        var app = newEntryApp(session, prefs, prefStore);
        try {
            armAndWinEarthLiberationToVictoryScreen(app, session, storage);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);
            assertThat(session.projection().mediaState())
                    .isInstanceOfSatisfying(MediaStateProjection.Rejected.class, rejected -> {
                        assertThat(rejected.rejection().reason())
                                .isEqualTo(MediaRejectionReason.MISSING_REQUIRED_MEMBER);
                        assertThat(rejected.rejection().relativePath()).isEqualTo(expectedMissingPath);
                    });
            assertThat(active(session).economy().terminalOutcome())
                    .isEqualTo(new TerminalOutcome.Victory("EARTH_LIBERATED"));
            assertThat(active(session).economy().body(EARTH).orElseThrow().ownedByPlayer())
                    .isTrue();

            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.AdvanceOpportunity(Phase.WAITING)))
                            .reason())
                    .isEqualTo(RejectionReason.WRONG_PHASE);
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.RequestSave(2, "blocked-save")))
                            .reason())
                    .isEqualTo(RejectionReason.WRONG_PHASE);

            CommandOutcome exited = session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.RequestExit()));
            assertThat(exited.status()).isEqualTo(CommandStatus.TERMINAL);
            assertThat(exited.projection().activeScreen()).isEqualTo(NavigationScreen.EXITED);
        } finally {
            app.dispose();
        }
    }

    private static void verifyOsCursorVisibilityOnVictoryEnding(DesktopApplication app, FakeCursorBridge bridge) {
        var state = new StubGdxState();
        Graphics prevGraphics = Gdx.graphics;
        Input prevInput = Gdx.input;
        Application prevApp = Gdx.app;
        GL20 prevGl = Gdx.gl;
        try {
            Gdx.graphics = createGraphicsStub(state);
            Gdx.input = createInputStub(state);
            Gdx.app = createAppStub();
            Gdx.gl = null;

            // Inside scaled 320x200 viewport -> OS cursor hidden, while software cursor still stays suppressed.
            state.cursorX = 500.0;
            state.cursorY = 350.0;
            app.draw();
            assertThat(app.cursorController().isOsCursorHidden()).isTrue();

            // Moving into top letterbox margin restores normal OS cursor immediately.
            state.cursorY = 10.0;
            app.draw();
            assertThat(app.cursorController().isOsCursorHidden()).isFalse();

            // Re-entering scaled viewport hides OS cursor again cleanly.
            state.cursorX = 500.0;
            state.cursorY = 350.0;
            app.draw();
            assertThat(app.cursorController().isOsCursorHidden()).isTrue();

            // Window focus loss restores OS cursor.
            bridge.focused = false;
            app.draw();
            assertThat(app.cursorController().isOsCursorHidden()).isFalse();
            bridge.focused = true;
            app.draw();
            assertThat(app.cursorController().isOsCursorHidden()).isTrue();
        } finally {
            Gdx.graphics = prevGraphics;
            Gdx.input = prevInput;
            Gdx.app = prevApp;
            Gdx.gl = prevGl;
        }
    }

    private static void armAndWinEarthLiberationToVictoryScreen(
            DesktopApplication app, PlaySession session, FileSaveStorage storage) {
        String noticeId = armAndWinEarthLiberationToAlert(app, session, storage);
        app.dispatchFromUi(new GameCommand.AcknowledgeNotice(noticeId));
    }

    private static String armAndWinEarthLiberationToAlert(
            DesktopApplication app, PlaySession session, FileSaveStorage storage) {
        dispatchApplied(session, new GameCommand.OpenNewGameSetup());
        dispatchApplied(session, new GameCommand.AdvanceFromNewGameSetup());
        dispatchApplied(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        clickScene(app, 160, 100);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

        BundledCampaignFixtures.mutateAndReloadSlot1(
                session,
                storage,
                session.catalogue(),
                "liberation-ui-seed",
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

        dispatchApplied(session, new GameCommand.OpenStarMap());
        dispatchApplied(session, new GameCommand.InitiateGroundAssault("1", EARTH));
        for (int i = 0; i < 64 && session.projection().activeScreen() == NavigationScreen.SPACE_COMBAT; i++) {
            dispatchApplied(session, new GameCommand.StepSpaceCombat(50));
        }
        SpaceCombatView.SpaceCombatResultView spRes =
                active(session).economy().spaceCombat().result();
        assertThat(spRes.playerWon()).isTrue();
        dispatchApplied(session, new GameCommand.EndSpaceBattle(spRes.battleId(), spRes.resultId()));
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);

        dispatchApplied(session, new GameCommand.StartGroundBattle());
        for (int i = 0; i < 64 && session.projection().activeScreen() == NavigationScreen.GROUND_COMBAT; i++) {
            dispatchApplied(session, new GameCommand.StepGroundCombat(50));
        }
        GroundCombatView.GroundCombatResultView grRes =
                active(session).economy().groundCombat().result();
        assertThat(grRes.playerWon()).isTrue();
        assertThat(active(session).economy().terminalOutcome()).isEqualTo(new TerminalOutcome.None());
        assertThat(active(session).economy().body(EARTH).orElseThrow().ownedByPlayer())
                .isFalse();

        dispatchApplied(session, new GameCommand.EndGroundBattle(grRes.battleId(), grRes.resultId()));
        PendingNoticeView notice = active(session).pendingNotice();
        assertThat(notice).isInstanceOfSatisfying(PendingNoticeView.CampaignAlert.class, alert -> {
            assertThat(alert.kind()).isEqualTo("FACTION_ELIMINATED");
            assertThat(alert.factionId()).isEqualTo("earthling");
            assertThat(alert.targetId()).isEqualTo(EARTH);
        });
        assertThat(active(session).economy().body(EARTH).orElseThrow().ownedByPlayer())
                .isFalse();

        return DesktopInputSupport.noticeIdOf(notice);
    }

    private static void advanceToVictoryStageAndTick(DesktopApplication app, VictoryStage targetStage, int targetTick) {
        for (int i = 0; i < 1000; i++) {
            if (app.uiState().victoryStage() == targetStage && app.uiState().victoryStageTick() >= targetTick) {
                return;
            }
            app.stepAnimationFrameForTesting();
        }
        throw new AssertionError("Timed out advancing to " + targetStage + " tick " + targetTick);
    }

    private static void advanceToVictoryStageEnd(DesktopApplication app, VictoryStage stage) {
        int guard = 0;
        while (app.uiState().victoryStage() == stage && guard < 1000) {
            int currentTick = app.uiState().victoryStageTick();
            app.stepAnimationFrameForTesting();
            if (app.uiState().victoryStage() != stage) {
                // Re-step isn't needed if caller advances one tick AFTER checking end; check boundary!
                throw new AssertionError(
                        "Stage " + stage + " ended before caller checked last tick (lastTick=" + currentTick + ")");
            }
            if (isLastTickOfStage(stage, app.uiState().victoryStageTick())) {
                return;
            }
            guard++;
        }
        throw new AssertionError("Timed out waiting for end of stage " + stage);
    }

    private static boolean isLastTickOfStage(VictoryStage stage, int tick) {
        return tick == stage.lastTick();
    }

    private static void advanceToCreditsLine(DesktopApplication app, int targetLine) {
        for (int i = 0; i < 1000; i++) {
            if (app.uiState().victoryStage() == VictoryStage.CREDITS_SCROLL
                    && app.uiState().victoryScrollLine() == targetLine) {
                return;
            }
            app.stepAnimationFrameForTesting();
        }
        throw new AssertionError("Timed out advancing credits scroll to line " + targetLine);
    }

    private static void assertAllPixelsRgb(byte[] rgba, int expectedR, int expectedG, int expectedB) {
        assertThat(rgba).hasSize(IndexedCanvas.RGBA_BYTE_COUNT);
        for (int i = 0; i < IndexedCanvas.PIXEL_COUNT; i++) {
            int off = i * 4;
            int r = rgba[off] & 0xFF;
            int g = rgba[off + 1] & 0xFF;
            int b = rgba[off + 2] & 0xFF;
            int a = rgba[off + 3] & 0xFF;
            if (r != expectedR || g != expectedG || b != expectedB || a != 255) {
                throw new AssertionError("Pixel " + i + " expected (" + expectedR + "," + expectedG + "," + expectedB
                        + ",255) but got (" + r + "," + g + "," + b + "," + a + ")");
            }
        }
    }

    private static void assertCanvasMatchesFullPicture(IndexedCanvas canvas, VgaDac dac, IndexedPicture pic) {
        assertCanvasMatchesPicturePixels(canvas, pic);
        byte[] rawPal = pic.rawPaletteBytes();
        for (int slot = 0; slot < VgaDac.ENTRY_COUNT; slot++) {
            int base = slot * 3;
            assertThat(dac.sixBitChannel(slot, 0)).isEqualTo((rawPal[base] & 0xFF) >>> 2);
            assertThat(dac.sixBitChannel(slot, 1)).isEqualTo((rawPal[base + 1] & 0xFF) >>> 2);
            assertThat(dac.sixBitChannel(slot, 2)).isEqualTo((rawPal[base + 2] & 0xFF) >>> 2);
        }
    }

    private static void assertCanvasMatchesPicturePixels(IndexedCanvas canvas, IndexedPicture pic) {
        for (int y = 0; y < IndexedCanvas.HEIGHT; y++) {
            for (int x = 0; x < IndexedCanvas.WIDTH; x++) {
                assertThat(canvas.pixelAt(x, y))
                        .as("Pixel mismatch at (%d,%d)", x, y)
                        .isEqualTo(pic.indexAt(x, y));
            }
        }
    }

    private static Path copyPlayableComplete(Path source, Path destination) throws IOException {
        Files.createDirectories(destination);
        var res = MediaAdmission.admit(source, MediaManifestLoader.loadDefault());
        assertThat(res).isInstanceOf(MediaAdmissionResult.Admitted.class);
        AdmittedMediaSet admitted = ((MediaAdmissionResult.Admitted) res).mediaSet();
        for (AdmittedMember member : admitted.membersByCanonicalPath().values()) {
            Path target = destination.resolve(member.canonicalRelativePath());
            Files.createDirectories(target.getParent());
            Files.write(target, MediaAdmission.readVerifiedBytes(admitted, member));
        }
        return destination;
    }

    private static boolean hasNonZeroAudio(short[] pcm) {
        for (short s : pcm) {
            if (s != 0) {
                return true;
            }
        }
        return false;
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
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> fakeAudio)
                .build();
    }

    private static void clickScene(DesktopApplication app, int sx, int sy) {
        var vp = new SceneViewport(320, 200, 1000, 700).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, false, vp.x(), vp.y(), 1000, 700);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, false, vp.x(), vp.y(), 1000, 700);
        app.processPointerObservation(0, false, vp.x(), vp.y(), 1000, 700);
    }

    private static CampaignView.Active active(PlaySession session) {
        return (CampaignView.Active) session.projection().campaign();
    }

    private static CommandOutcome dispatchApplied(PlaySession session, GameCommand cmd) {
        CommandOutcome out =
                session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, cmd));
        assertThat(out.status()).as("Command %s: %s", cmd, out.detail()).isEqualTo(CommandStatus.APPLIED);
        return out;
    }

    private static final class FakeCursorBridge implements DesktopCursorController.WindowCursorBridge {
        boolean focused = true;
        boolean hovered = true;

        @Override
        public boolean isFocused() {
            return focused;
        }

        @Override
        public boolean isHovered() {
            return hovered;
        }

        @Override
        public boolean setCursorHidden(boolean hidden) {
            return true;
        }
    }

    private static final class StubGdxState {
        int logicalW = 1000;
        int logicalH = 700;
        int backBufferW = 1000;
        int backBufferH = 700;
        double cursorX = 500.0;
        double cursorY = 350.0;
        float rawDeltaSeconds = (float) PresentationClock.FIXED_STEP_SECONDS;
    }

    private static Graphics createGraphicsStub(StubGdxState state) {
        return (Graphics) Proxy.newProxyInstance(
                LiberationDesktopUiTest.class.getClassLoader(),
                new Class<?>[] {Graphics.class},
                (_, method, _) -> switch (method.getName()) {
                    case "getWidth" -> state.logicalW;
                    case "getHeight" -> state.logicalH;
                    case "getBackBufferWidth" -> state.backBufferW;
                    case "getBackBufferHeight" -> state.backBufferH;
                    case "getRawDeltaTime", "getDeltaTime" -> state.rawDeltaSeconds;
                    default -> defaultPrimitiveValue(method.getReturnType());
                });
    }

    private static Input createInputStub(StubGdxState state) {
        return (Input) Proxy.newProxyInstance(
                LiberationDesktopUiTest.class.getClassLoader(),
                new Class<?>[] {Input.class},
                (_, method, _) -> switch (method.getName()) {
                    case "getX" -> (int) Math.round(state.cursorX);
                    case "getY" -> (int) Math.round(state.cursorY);
                    default -> defaultPrimitiveValue(method.getReturnType());
                });
    }

    private static Application createAppStub() {
        return (Application) Proxy.newProxyInstance(
                LiberationDesktopUiTest.class.getClassLoader(),
                new Class<?>[] {Application.class},
                (_, method, _) -> defaultPrimitiveValue(method.getReturnType()));
    }

    private static Object defaultPrimitiveValue(Class<?> returnType) {
        if (!returnType.isPrimitive() || returnType == void.class) {
            return null;
        }
        if (returnType == boolean.class) {
            return false;
        }
        if (returnType == int.class) {
            return 0;
        }
        if (returnType == long.class) {
            return 0L;
        }
        if (returnType == float.class) {
            return 0.0f;
        }
        if (returnType == double.class) {
            return 0.0d;
        }
        if (returnType == byte.class) {
            return (byte) 0;
        }
        if (returnType == short.class) {
            return (short) 0;
        }
        if (returnType == char.class) {
            return '\0';
        }
        return null;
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
            return 512;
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
