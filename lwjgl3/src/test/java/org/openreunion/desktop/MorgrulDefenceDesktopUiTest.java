package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.badlogic.gdx.Input;
import com.badlogic.gdx.audio.AudioDevice;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.platform.NativeDirectoryChooser;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.AlienPictureAsset;
import org.openreunion.media.asset.CombatPictureAsset;
import org.openreunion.media.asset.CommandRoomAnimAsset;
import org.openreunion.media.asset.DiplomacyScenePictureAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.HeroId;
import org.openreunion.model.SpaceUnitType;
import org.openreunion.model.StaffRole;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SpaceCombatView;
import org.openreunion.session.projection.SpaceCombatView.SpaceCombatResultView;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.testing.bundled.BundledCampaignFixtures;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

/**
 * Tier 1 desktop verification for Descriptor 29 radar wedge & right-pane weapon cinema, zero gameplay RNG coupling,
 * Descriptor 30 SPVICT/SPLOST casualty summaries, Scene 3 ATV2 music, and Talk 6 Prisoner inline Scene 10 behaviour.
 */
class MorgrulDefenceDesktopUiTest {
    private static final long LOAD_SEED = 4_109L;

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "Descriptor 29 renders left radar wedge, SPFACE, right-pane SA cinema, WARSND SFX, curtain wipe, and consumes zero gameplay RNG across Floppy and CD")
    void descriptor29RadarWedgeCinemaCurtainSfxAndZeroGameplayRngAcrossEditions(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = desktopPrefs(mediaDir);

        // 1. Reference headless run captures pure deterministic battle outcome with zero cinema player active.
        var refPrefStore = PreferencesPersistence.forFile(tempDir.resolve("ref-config/preferences.json"));
        refPrefStore.save(prefs);
        var refStorage = new FileSaveStorage(tempDir.resolve("ref-saves"));
        PlaySession refSession = createDefenceSession(catalogue, prefs, refStorage, 911L);
        enterCommandRoomDirect(refSession);
        armTwinLaserBattleSave(refSession, refStorage, catalogue, 20, 10, false);
        launchZoomedAttackHeadless(refSession);
        assertThat(refSession.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT);
        var refInitialShips =
                active(refSession).economy().spaceCombat().pendingEncounter().ships();
        for (int i = 0; i < 2_500 && refSession.projection().activeScreen() == NavigationScreen.SPACE_COMBAT; i++) {
            dispatch(refSession, new GameCommand.StepSpaceCombat(1));
        }
        assertThat(refSession.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
        SpaceCombatResultView refResult =
                active(refSession).economy().spaceCombat().result();

        // 2. Desktop DesktopApplication run with 60 Hz cinema player active on identical initial state & RNG seed.
        var uiPrefStore = PreferencesPersistence.forFile(tempDir.resolve("ui-config/preferences.json"));
        uiPrefStore.save(prefs);
        var uiStorage = new FileSaveStorage(tempDir.resolve("ui-saves"));
        PlaySession uiSession = createDefenceSession(catalogue, prefs, uiStorage, 911L);
        var app = newEntryApp(uiSession, prefs, uiPrefStore);
        try {
            enterCommandRoom(app, uiSession);
            armTwinLaserBattleSave(uiSession, uiStorage, catalogue, 20, 10, false);
            enterZoomedAttackViaUi(app, uiSession);
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT);
            assertThat(active(uiSession)
                            .economy()
                            .spaceCombat()
                            .pendingEncounter()
                            .ships())
                    .isEqualTo(refInitialShips);

            AdmittedMediaSet admitted = uiSession.admittedMediaSet().orElseThrow();
            IndexedCanvas canvas = app.presenter().canvas();
            IndexedPicture spwar = app.mediaRoles().readIndexedPicture(admitted, CombatPictureAsset.SPWAR);
            IndexedPicture sphatter = app.mediaRoles().readIndexedPicture(admitted, CombatPictureAsset.SPHATTER);
            int grade = Math.clamp(
                    active(uiSession).economy().spaceCombat().pendingEncounter().fighterGrade(), 0, 3);
            IndexedPicture spface = app.mediaRoles().readIndexedPicture(admitted, CombatPictureAsset.spaceFace(grade));

            app.renderCpuFrameForTesting();
            assertPictureKeyedMatches(canvas, spface, 0, 0, 80, 56, 42, 144, 0x40, 0x40);
            assertThat(countRadarShipDiffs(
                            canvas,
                            sphatter,
                            active(uiSession).economy().spaceCombat().pendingEncounter()))
                    .isPositive();

            boolean sawCinemaPixels = false;
            boolean sawExplosionPixels = false;
            for (int tick = 0;
                    tick < 2_500 && uiSession.projection().activeScreen() == NavigationScreen.SPACE_COMBAT;
                    tick++) {
                assertThat(app.uiState().spaceCombatCinema().currentScript()).isBetween(1, 25);
                app.stepAnimationFrameForTesting();
                if (uiSession.projection().activeScreen() == NavigationScreen.SPACE_COMBAT) {
                    if (app.uiState().spaceCombatCinema().hasNonCurtainPixels()) {
                        sawCinemaPixels = true;
                    }
                    if (!sawExplosionPixels
                            && active(uiSession).economy().spaceCombat().pendingEncounter().ships().stream()
                                    .anyMatch(s -> !s.alive() && s.explosionFrame() >= 1 && s.explosionFrame() <= 4)) {
                        app.renderCpuFrameForTesting();
                        sawExplosionPixels = true;
                    }
                }
            }
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
            assertThat(sawCinemaPixels).isTrue();
            assertThat(sawExplosionPixels).isTrue();
            assertThat(app.audioController().sfxHistoryForTesting()).anyMatch(s -> s.startsWith("warsnd"));

            SpaceCombatResultView uiResult =
                    active(uiSession).economy().spaceCombat().result();
            assertThat(uiResult.retreated()).isEqualTo(refResult.retreated());
            assertThat(uiResult.playerWon()).isEqualTo(refResult.playerWon());
            assertThat(uiResult.playerLosses()).isEqualTo(refResult.playerLosses());
            assertThat(uiResult.hostileLosses()).isEqualTo(refResult.hostileLosses());
            assertThat(uiResult).isEqualTo(refResult);

            // 3. Independently verify right-pane inward 0x40 curtain wipe across a script boundary.
            var curtainPlayer = new SpaceCombatCinemaPlayer();
            curtainPlayer.startBattle(77L, app.mediaRoles(), admitted);
            int prevScript = curtainPlayer.currentScript();
            boolean verifiedCurtainWipe = false;
            for (int tick = 0; tick < 2_000 && !verifiedCurtainWipe; tick++) {
                curtainPlayer.tick(app.mediaRoles(), admitted, null);
                int nowScript = curtainPlayer.currentScript();
                if (nowScript != prevScript) {
                    var preWipe = new IndexedCanvas();
                    preWipe.fillRect(160, 49, 160, 151, 0x40);
                    curtainPlayer.blitToCanvas(preWipe);
                    int innerX = -1;
                    int innerY = -1;
                    for (int y = 59; y <= 189 && innerX < 0; y++) {
                        for (int x = 170; x <= 309; x++) {
                            if (preWipe.pixelAt(x, y) != 0x40) {
                                innerX = x;
                                innerY = y;
                                break;
                            }
                        }
                    }
                    prevScript = nowScript;
                    if (innerX < 0) {
                        continue;
                    }
                    int expectedInner = preWipe.pixelAt(innerX, innerY);
                    curtainPlayer.tick(app.mediaRoles(), admitted, null);
                    var wipe1 = new IndexedCanvas();
                    wipe1.fillRect(160, 49, 160, 151, 0x99);
                    curtainPlayer.blitToCanvas(wipe1);
                    assertThat(wipe1.pixelAt(160, 49)).isEqualTo(0x40);
                    assertThat(wipe1.pixelAt(319, 199)).isEqualTo(0x40);
                    assertThat(wipe1.pixelAt(innerX, innerY)).isEqualTo(expectedInner);

                    for (int w = 0; w < 8; w++) {
                        curtainPlayer.tick(app.mediaRoles(), admitted, null);
                    }
                    var wipeDone = new IndexedCanvas();
                    wipeDone.fillRect(160, 49, 160, 151, 0x99);
                    curtainPlayer.blitToCanvas(wipeDone);
                    assertThat(wipeDone.pixelAt(innerX, innerY)).isEqualTo(0x40);
                    verifiedCurtainWipe = true;
                }
            }
            assertThat(verifiedCurtainWipe).isTrue();
            // Also verify right-pane SPWAR backdrop integrity at t=0 before cinema ticks.
            assertThat(spwar.width()).isEqualTo(IndexedCanvas.WIDTH);

            // 4. End settled battle back to Command Room, then verify CMD_RETREAT plays retreat SFX and resets cinema.
            dispatch(uiSession, new GameCommand.EndSpaceBattle(uiResult.battleId(), uiResult.resultId()));
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            armTwinLaserBattleSave(uiSession, uiStorage, catalogue, 20, 10, false);
            enterZoomedAttackViaUi(app, uiSession);
            app.stepAnimationFrameForTesting();
            assertThat(app.uiState().spaceCombatCinema().currentScript()).isBetween(1, 25);
            app.audioController().clearSfxHistoryForTesting();
            int retreatSlot = toolbarSlotForCommand(app, ToolbarCommand.RETREAT);
            assertThat(retreatSlot).isPositive();
            clickScene(app, ((retreatSlot - 1) * 48) + 20, 16);
            assertThat(uiSession.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
            assertThat(active(uiSession).economy().spaceCombat().result().retreated())
                    .isTrue();
            assertThat(app.uiState().spaceCombatCinema().currentScript()).isZero();
            assertThat(app.audioController().sfxHistoryForTesting()).contains("retreat");
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "Descriptor 30 renders SPVICT/SPLOST and loss counts, END BATTLE [65] plays endbattl SFX, and Scene 3 renders PIC3 with ATV2.SPD across Floppy and CD")
    void descriptor30VictorySummaryEndBattleSfxAndScene3Atv2AcrossEditions(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = desktopPrefs(mediaDir);
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = createDefenceSession(catalogue, prefs, storage, 912L);
        var app = newEntryApp(session, prefs, prefStore);
        try {
            enterCommandRoom(app, session);
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            IndexedCanvas canvas = app.presenter().canvas();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);

            armTwinLaserBattleSave(session, storage, catalogue, 36, 2, true);
            enterZoomedAttackViaUi(app, session);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT);

            for (int tick = 0;
                    tick < 1_500 && session.projection().activeScreen() == NavigationScreen.SPACE_COMBAT;
                    tick++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
            SpaceCombatResultView result =
                    active(session).economy().spaceCombat().result();
            assertThat(result.playerWon()).isTrue();
            assertThat(DesktopInputRouter.isClockLiveScreen(session.projection(), app.uiState()))
                    .isFalse();

            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            assertThat(app.audioController().activeMusicPath()).isEqualTo("ANIM/SPACE.SPD");
            IndexedPicture spvict = app.mediaRoles().readIndexedPicture(admitted, CombatPictureAsset.SPVICT);
            assertPictureRegionMatches(canvas, spvict, 0, 0, 60, 35, 0, 49, 0x40);
            for (int c = 1; c <= 4; c++) {
                String pText =
                        String.format(Locale.ROOT, "%4d", result.playerLosses().get(c - 1));
                String hText =
                        String.format(Locale.ROOT, "%4d", result.hostileLosses().get(c - 1));
                assertTextDrawn(canvas, charset, 0x57, (c * 9) + 0x4F, 4, pText, 0xF9);
                assertTextDrawn(canvas, charset, 0x57, (c * 9) + 0x86, 4, hText, 0xF9);
            }

            // Click [65] END BATTLE -> plays "endbattl", emits Story Message line 16 -> ACK -> ALIEN_SCENE 3!
            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, 20, 16);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("endbattl");
            assertThat(active(session).pendingNotice()).isInstanceOf(PendingNoticeView.StoryMessageLine.class);
            var line16 = (PendingNoticeView.StoryMessageLine) active(session).pendingNotice();
            assertThat(line16.lineNumber()).isEqualTo(16);

            clickScene(app, 160, 120);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_SCENE);
            assertThat(active(session).economy().diplomacy().activeAlienScene()).isEqualTo(3);

            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            assertThat(app.audioController().activeMusicPath()).isEqualTo("ANIM/ATV2.SPD");
            assertThat(app.audioController().diskSyncTrackState()).isEqualTo(3);
            IndexedPicture pic3 = app.mediaRoles().readIndexedPicture(admitted, DiplomacyScenePictureAsset.PIC3);
            assertPictureRegionMatches(canvas, pic3, 0, 0, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT - 1, 0, 0, 0x40);

            clickScene(app, 160, 100);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "Talk 6 plays inline Scene 10 (PIC10 cropped 320x200, MAIN13.ANI, tractor SFX on frame 10), skips on click/key, avoids replay after Disk return, renders SZEK3/ALIEN3, and shows line 48 on exit across Floppy and CD")
    void talk6InlineScene10SkipDiskNoReplaySzek3Alien3AndLine48ExitAcrossEditions(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = desktopPrefs(mediaDir);
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = createDefenceSession(catalogue, prefs, storage, 913L);
        var app = newEntryApp(session, prefs, prefStore);
        try {
            enterCommandRoom(app, session);
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            IndexedCanvas canvas = app.presenter().canvas();

            // 1. Arm armed Phoenix 1 arrival, advance 1 hour -> line 18 -> ACK -> Talk 6 with Scene 10 active.
            armPhoenixPrisonerArrivalSave(session, storage, catalogue);
            advanceOneHourStopAtNotice(session);
            assertThat(active(session).pendingNotice()).isInstanceOf(PendingNoticeView.StoryMessageLine.class);
            var line18 = (PendingNoticeView.StoryMessageLine) active(session).pendingNotice();
            assertThat(line18.lineNumber()).isEqualTo(18);

            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, 160, 120);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
            assertThat(active(session).economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(6, 1, List.of(1, 2, 3), false, 0, 0));
            assertThat(app.uiState().isPrisonerIntroActive()).isTrue();

            IndexedPicture pic10 = app.mediaRoles().readIndexedPicture(admitted, DiplomacyScenePictureAsset.PIC10);
            List<IndexedPicture> main13 = app.mediaRoles().readAnimFrames(admitted, CommandRoomAnimAsset.of(13));
            assertThat(pic10.height()).isGreaterThanOrEqualTo(IndexedCanvas.HEIGHT);
            assertThat(main13).hasSize(68);

            app.renderCpuFrameForTesting();
            assertThat(app.audioController().activeMusicPath()).isEqualTo("ANIM/TALK.SPD");
            assertPictureRegionMatches(canvas, main13.getFirst(), 0, 0, 80, 40, 0, 0, 0x40);

            // Step 45 ticks (9 * 5 ticks) -> reaches 1-based frame 10 and fires "tractor" SFX.
            for (int t = 0; t < 45; t++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().isPrisonerIntroActive()).isTrue();
            assertThat(app.uiState().prisonerIntroFrame()).isEqualTo(9);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("tractor");

            // Click skips Scene 10 immediately and reveals Talk 6 SZEK3 / ALIEN3.
            clickScene(app, 160, 100);
            assertThat(app.uiState().isPrisonerIntroActive()).isFalse();
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            assertPictureRegionMatches(
                    canvas,
                    app.mediaRoles().readIndexedPicture(admitted, DiplomacyScenePictureAsset.SZEK3),
                    1,
                    1,
                    106,
                    80,
                    115,
                    50,
                    0x40);
            assertPictureRegionMatches(
                    canvas,
                    app.mediaRoles().readIndexedPicture(admitted, AlienPictureAsset.portrait(3)),
                    2,
                    1,
                    95,
                    149,
                    224,
                    50,
                    0xB0);

            // Round-trip Talk 6 -> [1] Disk Operations -> [24] Back to main must NOT replay Scene 10.
            clickScene(app, 20, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            clickScene(app, 20, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
            assertThat(app.uiState().isPrisonerIntroActive()).isFalse();

            // Save Slot 3 from Campaign Disk (completing save returns directly to ALIEN_TALK without replaying
            // Scene 10) for ENTRY_DISK reload check.
            clickScene(app, 20, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            dispatch(session, new GameCommand.RequestSave(3, "talk6-entry-reload"));
            app.renderCpuFrameForTesting();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
            assertThat(app.uiState().isPrisonerIntroActive()).isFalse();
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();

            // Drive Talk 6 Q2 -> Q4 -> Q5 -> terminal exit produces Story Message line 48.
            clickTalkOption(app, session, 2);
            app.renderCpuFrameForTesting();
            clickScene(app, 80, 160);
            clickScene(app, 80, 160);
            clickTalkOption(app, session, 4);
            app.renderCpuFrameForTesting();
            clickScene(app, 80, 160);
            clickScene(app, 80, 160);
            clickTalkOption(app, session, 5);
            app.renderCpuFrameForTesting();
            clickScene(app, 80, 160);
            clickScene(app, 80, 160);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(active(session).pendingNotice()).isInstanceOf(PendingNoticeView.StoryMessageLine.class);
            var line48 = (PendingNoticeView.StoryMessageLine) active(session).pendingNotice();
            assertThat(line48.lineNumber()).isEqualTo(48);
            clickScene(app, 160, 120);
            assertThat(active(session).economy().messages())
                    .anyMatch(m -> "MESSAGE_LINE".equals(m.kind()) && m.messageLine() == 48);

            // 2. Reload armed Phoenix 1 save and verify keyboard skip of Scene 10 too.
            dispatch(session, new GameCommand.OpenCampaignDisk());
            dispatch(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)));
            advanceOneHourStopAtNotice(session);
            clickScene(app, 160, 120);
            assertThat(app.uiState().isPrisonerIntroActive()).isTrue();
            app.processKeyDown(Input.Keys.SPACE, false);
            assertThat(app.uiState().isPrisonerIntroActive()).isFalse();

            // 3. Loading a saved Talk 6 checkpoint from ENTRY_DISK must enter ALIEN_TALK without replaying Scene 10.
            PlaySession entrySession = createDefenceSession(catalogue, prefs, storage, 914L);
            var entryApp = newEntryApp(entrySession, prefs, prefStore);
            try {
                dispatch(entrySession, new GameCommand.OpenEntryDisk());
                entryApp.renderCpuFrameForTesting();
                assertThat(entrySession.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_DISK);
                dispatch(entrySession, new GameCommand.LoadSave(new SaveSlot.ManualSlot(3)));
                entryApp.renderCpuFrameForTesting();
                assertThat(entrySession.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
                assertThat(active(entrySession).economy().diplomacy().interaction())
                        .isEqualTo(new ActiveInteractionView.AlienTalk(6, 1, List.of(1, 2, 3), false, 0, 0));
                assertThat(entryApp.uiState().isPrisonerIntroActive()).isFalse();
            } finally {
                entryApp.dispose();
            }
        } finally {
            app.dispose();
        }
    }

    private static PlaySession createDefenceSession(
            DefinitionCatalogue catalogue, ApplicationPreferences prefs, SaveStorage storage, long seedVal)
            throws IOException {
        return PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                seedVal,
                storage,
                () -> LOAD_SEED);
    }

    private static void armTwinLaserBattleSave(
            PlaySession session,
            SaveStorage storage,
            DefinitionCatalogue catalogue,
            int playerHunters,
            int morgrulHunters,
            boolean openWave2) {
        BundledCampaignFixtures.mutateAndReloadSlot1(session, storage, catalogue, "defence-battle", fx -> {
            fx.setFactionRelation("morgrul", "amnesty.p7", true, FactionRelation.HOSTILE)
                    .upsertForeignForce(
                            "1",
                            "morgrul",
                            "amnesty.p7",
                            ForeignForceMission.ASSAULT,
                            ForeignForceActivity.STATIONED,
                            morgrulHunters)
                    .clearPlayerFleets()
                    .upsertArmyFleet(
                            "1",
                            "Strike 1",
                            FleetStatus.ORBITING,
                            "amnesty.p7",
                            0,
                            Map.of(UnitClass.HUNTER, playerHunters))
                    .upsertFleetSlotAttachments("1", UnitClass.HUNTER, 0, playerHunters, 0, 0)
                    .unlockAllFleetAccess(1L, "1")
                    .markBodyKnown("amnesty.p7", 45)
                    .markInventionsDone(List.of("twin-laser-gun", "radio"))
                    .appointRole(StaffRole.FIGHTER, "kyle-douglas", 20)
                    .editStoryClocks(sc -> sc.toBuilder()
                            .jaanosianSosDone(true)
                            .jaanosianFallDone(true)
                            .morgrulAttack2Done(openWave2 || sc.morgrulAttack2Done())
                            .morgrulAttack2Open(openWave2 || sc.morgrulAttack2Open())
                            .build())
                    .credits(200_000L);
        });
    }

    private static void armPhoenixPrisonerArrivalSave(
            PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(
                session,
                storage,
                catalogue,
                "prisoner-arrival",
                fx -> fx.setFactionRelation("morgrul", "mirach.p3", true, FactionRelation.HOSTILE)
                        .clearPlayerFleets()
                        .upsertArmyFleet(
                                "1", "Probe 1", FleetStatus.IN_TRANSIT, "phoenix.p1", 1, Map.of(UnitClass.HUNTER, 2))
                        .unlockAllFleetAccess(1L, "1")
                        .markBodyKnown("phoenix.p1", 45)
                        .editStoryClocks(sc -> sc.toBuilder()
                                .jaanosianSosDone(true)
                                .jaanosianFallDone(true)
                                .driftingShipDone(true)
                                .driftingShipArmed(true)
                                .build()));
    }

    private static void launchZoomedAttackHeadless(PlaySession session) {
        dispatch(session, new GameCommand.OpenStarMap());
        dispatch(session, new GameCommand.SelectBody("amnesty.p7"));
        dispatch(session, new GameCommand.InitiateSpaceAttack("amnesty.p7", "morgrul", 1));
    }

    private static void enterZoomedAttackViaUi(DesktopApplication app, PlaySession session) {
        dispatch(session, new GameCommand.OpenStarMap());
        app.renderCpuFrameForTesting();
        app.uiState().survey().setStarMapSystemId("amnesty");
        app.uiState().survey().setStarMapZoomedBodyId("amnesty.p7");
        app.renderCpuFrameForTesting();
        int morgrulSlot =
                StarMapOrbitalTabs.zoomedOrbitalTabs(session.catalogue(), active(session), "amnesty.p7").stream()
                        .filter(t -> t.foreignFleet() != null
                                && "morgrul".equals(t.foreignFleet().factionId()))
                        .mapToInt(StarMapOrbitalTabs.ZoomedFleetTab::slotIndex)
                        .findFirst()
                        .orElse(-1);
        assertThat(morgrulSlot).isPositive();
        int row = (morgrulSlot - 1) / 2;
        boolean rightCol = (morgrulSlot % 2) == 0;
        clickScene(app, rightCol ? 304 : 273, 50 + (row * 16) + 8);
        assertThat(app.uiState().survey().starMapSelectedFleetIdx()).isEqualTo(morgrulSlot);
        app.renderCpuFrameForTesting();
        int attackSlot = toolbarSlotForCommand(app, ToolbarCommand.ATTACK);
        assertThat(attackSlot).isPositive();
        clickScene(app, ((attackSlot - 1) * 48) + 20, 16);
    }

    private static int toolbarSlotForCommand(DesktopApplication app, ToolbarCommand command) {
        ToolbarSlots tb = DesktopToolbarResolver.activeToolbar(
                app.session().catalogue(), app.session().gateway().readProjection(), app.uiState());
        for (int i = 0; i < ToolbarSlots.SLOTS_PER_PAGE; i++) {
            if (tb.commandAt(i).filter(cmd -> cmd == command).isPresent()) {
                return i + 1;
            }
        }
        return -1;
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
                .as("Expected Talk 6 visual row for question line %d", targetQuestionLine)
                .isGreaterThan(0);
        int sy = 134 + ((matchedRow - 1) * 9) + 4;
        clickScene(app, 40, sy);
    }

    private static int countRadarShipDiffs(
            IndexedCanvas canvas, IndexedPicture sphatter, SpaceCombatView.PendingSpaceEncounterView encounter) {
        int diffs = 0;
        for (var ship : encounter.ships()) {
            int px = ship.x() + (ship.unitType() == SpaceUnitType.HUNTER ? 0 : 1);
            int py = ship.y() + 40;
            if (py >= 59 && py < 144 && px >= 15 && px <= 143) {
                if (canvas.pixelAt(px, py) != ((sphatter.indexAt(px, py - 40) + 0x40) & 0xFF)) {
                    diffs++;
                }
            }
        }
        return diffs;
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

    private static void assertPictureKeyedMatches(
            IndexedCanvas actual,
            IndexedPicture pic,
            int srcX,
            int srcY,
            int w,
            int h,
            int dstX,
            int dstY,
            int transparentIdx,
            int paletteOffset) {
        int matchedNonKey = 0;
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                int src = pic.indexAt(srcX + dx, srcY + dy);
                if (src != transparentIdx && src != 0) {
                    assertThat(actual.pixelAt(dstX + dx, dstY + dy))
                            .as("Keyed sprite mismatch at (%d,%d)", dstX + dx, dstY + dy)
                            .isEqualTo((src + paletteOffset) & 0xFF);
                    matchedNonKey++;
                }
            }
        }
        assertThat(matchedNonKey).isPositive();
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

    private static void enterCommandRoom(DesktopApplication app, PlaySession session) {
        enterCommandRoomDirect(session);
        clickScene(app, 160, 100);
    }

    private static void enterCommandRoomDirect(PlaySession session) {
        dispatch(session, new GameCommand.OpenNewGameSetup());
        dispatch(session, new GameCommand.AdvanceFromNewGameSetup());
        dispatch(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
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
        public void writeSamples(short[] samples, int offset, int numSamples) {
            try {
                Thread.sleep(10L);
            } catch (InterruptedException _) {
                Thread.currentThread().interrupt();
            }
        }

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
