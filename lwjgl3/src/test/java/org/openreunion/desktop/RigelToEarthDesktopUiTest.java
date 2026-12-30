package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.badlogic.gdx.Application;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Graphics;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.audio.AudioDevice;
import com.badlogic.gdx.graphics.GL20;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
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
import org.openreunion.media.admission.AdmittedMember;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaAdmissionResult;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.media.asset.AlienPictureAsset;
import org.openreunion.media.asset.DiplomacyScenePictureAsset;
import org.openreunion.media.asset.FacilityPictureAsset;
import org.openreunion.media.asset.PlanetPictureAsset;
import org.openreunion.media.asset.TextTableAsset;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.asset.VectorAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.VecViewportRenderer;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.DiscoveryRoute;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.model.LocalActor;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SpaceLocalFlag;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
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
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.DiplomacyView;
import org.openreunion.session.projection.FacilityView;
import org.openreunion.session.projection.FleetRosterView.FleetSlotRowView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.KnownBodyView;
import org.openreunion.session.projection.ManufacturingView.ManufacturingEntryView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.session.projection.SpaceLocalView.PendingOfferView;
import org.openreunion.testing.CampaignSnapshotFixture;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.testing.bundled.BundledCampaignFixtures;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

/**
 * Tier 1 desktop UI verification for the Rigel-to-Earth late-campaign arc across Floppy and Official English CD:
 * {@code playable-complete} media admission, Rigel exploration and guarded wreck ({@code PICS/PIC6.PIC} + {@code atv3}
 * music + idle GL cache reuse), Radar midpoint line 33 modal and Mental Radar research ({@code V34.VEC} Command Room
 * hologram + {@code rigel.p2} inline discovery naming), Syonian contact and Talk 10 ({@code SZEK11.PIC},
 * {@code ALIEN11.PIC}, {@code KERDES10.AT}, {@code VALASZ10.AT}, save/reload on locked reply 7), Earth arrival
 * ({@code MKA_CONTACT} + Bounty Hunter {@code Stranger -> Bounty-Hunter}, {@code q5} refusal vs {@code q6} accept, busy
 * hiding, {@code BOUNTY_RETURNED} line 41 modal and message log), Sol Star Map ({@code NAPR8.PIC}), Earth Info 39 vs 40
 * Ground War gating ({@code FAJ12.PIC} / {@code ALIEN12.PIC}), late Info-Buy/Research/Group Composition, and rank-3
 * Energy Shield construction ({@code EPULET20.PIC}).
 */
class RigelToEarthDesktopUiTest {
    private static final String HOME = "amnesty.p5";
    private static final String LYRAE_3 = "lyrae.p3";
    private static final String ORIONIS_3 = "orionis.p3";
    private static final String RIGEL_1 = "rigel.p1";
    private static final String RIGEL_2 = "rigel.p2";
    private static final String EARTH = "sun.p3";

    private static final String PIC6_SHA256 = "c81f976e33acbd451a69027d03a345be6b26e81d9c98c46cb80d3f4d0f16214e";
    private static final String SZEK11_SHA256 = "667f5a821fcca38f0b611c742e5cb85ef1446267a3720d21a4aba1716d1448ff";
    private static final String KERDES10_SHA256 = "f983ec7187f7815b2e0fa2404332b62ec9a19ba3a45338a6a17e70edd11c3ec6";
    private static final String VALASZ10_SHA256 = "d994d0f77f12cd3137351215f27e74c89e94d741c87be300e112f79a389fe2c8";

    private static final int TOOLBAR_Y = 16;
    private static final int DISK_ROW_X = 60;
    private static final int DISK_ROW_2_Y = 71;
    private static final int RIGEL_TAB_Y = 172;
    private static final int SUN_TAB_Y = 191;
    private static final int SYSTEM_TAB_X = 288;
    private static final int BAR_BOUNTY_X = 191;
    private static final int BAR_BOUNTY_Y = 141;
    private static final int BAR_MKA_X = 219;
    private static final int BAR_MKA_Y = 68;
    private static final long TEST_SEED = 14_717L;

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "Desktop UI admits the complete manifest across Floppy and CD and drives Rigel wreck, Mental Radar hologram/discovery, Syonian Talk 10 persistence, Bounty Hunter line 41 modal, Sol/Earth Recon gating, late equipment, and Energy Shield")
    void rigelToEarthLateCampaignAcrossEditions(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        MediaRecipe loaded = MediaManifestLoader.loadDefault();
        assertThat(DesktopLauncher.loadProductionRecipe()).isEqualTo(loaded);
        assertThat(loaded.recipeRevision()).isEqualTo(2);
        assertThat(loaded.requiredMembers()).hasSize(867);

        var directAdmission = MediaAdmission.admit(mediaDir, loaded);
        assertThat(directAdmission).isInstanceOf(MediaAdmissionResult.Admitted.class);

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = desktopPrefs(mediaDir);
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("ui-config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("ui-saves"));
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                TEST_SEED,
                storage,
                () -> TEST_SEED);
        var app = newEntryApp(session, prefs, prefStore);
        try {
            enterCommandRoom(app, session);
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            verifyRigelToEarthAdmittedMembers(admitted);

            IndexedCanvas canvas = app.presenter().canvas();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);
            VgaDac dac = app.presenter().dac();

            // Capture pristine new-game baseline in slot 3 so sub-scenarios isolate cleanly.
            dispatchApplied(session, new GameCommand.OpenCampaignDisk());
            dispatchApplied(session, new GameCommand.RequestSave(3, "rigel-earth-baseline"));

            // Scenario 1: Rigel arrival, hidden rigel.p2 on NAPR7.PIC, Carrier dock refusal, Rigel 1 dock ->
            // line 31 -> Scene 6 (PIC6.PIC + atv3 MOD/FM + 0-frame GL cache reuse).
            armStage6PreRigelSave(session, storage, catalogue);
            verifyRigelArrivalAndWreckScene6(app, session, admitted, canvas, charset);

            // Scenario 2: Radar-50 midpoint warning (line 33) -> Research Mental radar -> V34.VEC hologram ->
            // D4 rigel.p2 inline discovery naming.
            verifyRadarMidpointHologramAndRigel2Discovery(app, session, admitted, canvas, charset, dac);

            // Scenario 3: Syonian First Contact -> line 29 -> Talk 10 (SZEK11/ALIEN11/KERDES10/VALASZ10) ->
            // Disk save & reload on locked reply 7 -> ACK revealing Sol & Energy Shield.
            verifySyonianContactTalk10AndSaveReload(app, session, admitted, canvas, charset);

            // Scenario 4: Pre-MKA Bounty Hunter + Earth arrival (MKA_CONTACT) -> Stranger -> Bounty-Hunter,
            // q5 refusal vs q6 accept, hidden while busy, BOUNTY_RETURNED line 41 modal & message log.
            verifyBountyHunterAndEarthGarrisonClamp(app, session, storage, catalogue, admitted, canvas, charset);

            // Scenario 5: Sol Star Map (NAPR8.PIC 8 planets), Earth Info 39 vs 40 FAJ12/ALIEN12 & [71] Ground War.
            verifySolStarMapAndEarthReconGating(app, session, storage, catalogue, admitted, canvas, charset);

            // Scenario 6: Late kit in Info-Buy (V31..33.VEC, V34/35 excluded), Group Composition fitting, and
            // Energy Shield rank-3 gate + EPULET20.PIC + Planet Info display.
            verifyLateEquipmentAndEnergyShield(app, session, storage, catalogue, admitted, canvas, charset);
        } finally {
            app.dispose();
        }
    }

    private static void verifyRigelToEarthAdmittedMembers(AdmittedMediaSet admitted) {
        assertMember(admitted, "PICS/PIC6.PIC", 42_637L, PIC6_SHA256);
        assertMember(admitted, "PICS/SZEK11.PIC", 5_601L, SZEK11_SHA256);
        assertMember(admitted, "TEXT/KERDES10.AT", 323L, KERDES10_SHA256);
        assertMember(admitted, "TEXT/VALASZ10.AT", 969L, VALASZ10_SHA256);
    }

    private static void assertMember(AdmittedMediaSet admitted, String path, long sizeBytes, String sha256) {
        AdmittedMember member = admitted.findMember(path).orElseThrow();
        assertThat(member.sizeBytes()).isEqualTo(sizeBytes);
        assertThat(member.sha256()).isEqualTo(sha256);
    }

    private static void verifyRigelArrivalAndWreckScene6(
            DesktopApplication app,
            PlaySession session,
            AdmittedMediaSet admitted,
            IndexedCanvas canvas,
            CharsetGlyphSheet charset) {
        // Launch Strike (id "1") from Home to Rigel via Star Map + Destination Picker.
        app.processKeyDown(Input.Keys.F3, false);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
        clickScene(app, SYSTEM_TAB_X, RIGEL_TAB_Y);
        assertThat(app.uiState().survey().starMapSystemId()).isEqualTo("rigel");
        assertThat(active(session).economy().starMap().systemKnowledge().get("rigel"))
                .isEqualTo(SystemKnowledge.DISCOVERED);

        dispatchApplied(session, new GameCommand.OpenStarMap());
        dispatchApplied(session, new GameCommand.SelectFleetGroup("1"));
        dispatchApplied(session, new GameCommand.OpenDestinationPicker());
        dispatchApplied(session, new GameCommand.OrderFleetInterstellarMove("1", "rigel"));

        boolean[] sawRigelSystemExplored = {false};
        boolean[] sawRigel1Discovery = {false};
        advanceHoursHandlingNotices(
                app,
                session,
                320,
                () -> {
                    PlayerFleetView strike = findFleet(active(session), "1");
                    return strike.status() == FleetStatus.ORBITING && RIGEL_1.equals(strike.targetBodyId());
                },
                notice -> {
                    if (notice instanceof PendingNoticeView.CampaignAlert alert
                            && "SYSTEM_EXPLORED".equals(alert.kind())
                            && "rigel".equals(alert.targetId())) {
                        sawRigelSystemExplored[0] = true;
                    } else if (notice instanceof PendingNoticeView.DiscoveryPrompt prompt
                            && RIGEL_1.equals(prompt.bodyId())) {
                        sawRigel1Discovery[0] = true;
                    }
                });

        assertThat(sawRigelSystemExplored[0]).isTrue();
        assertThat(sawRigel1Discovery[0]).isTrue();
        acknowledgePendingIfAny(session);
        assertThat(active(session).economy().starMap().systemKnowledge().get("rigel"))
                .isEqualTo(SystemKnowledge.EXPLORED);

        // Star Map Rigel (NAPR7.PIC): Rigel 1 is visible while hidden Rigel 2 remains -4 and absent from Main Computer.
        dispatchApplied(session, new GameCommand.OpenStarMap());
        clickScene(app, SYSTEM_TAB_X, RIGEL_TAB_Y);
        app.renderCpuFrameForTesting();
        var rigelPlacements = StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                session.catalogue(), active(session), app.uiState().survey());
        assertThat(rigelPlacements.stream().anyMatch(p -> RIGEL_1.equals(p.bodyId())))
                .isTrue();
        assertThat(rigelPlacements.stream().noneMatch(p -> RIGEL_2.equals(p.bodyId())))
                .isTrue();
        dispatchApplied(session, new GameCommand.OpenMainComputer());
        assertThat(active(session).economy().mainComputer().rows()).noneMatch(r -> RIGEL_2.equals(r.bodyId()));
        dispatchApplied(session, new GameCommand.ReturnToCommandRoom());

        // Fleet Control: remote Carrier dock at rigel.p1 refuses cleanly without line 31; Strike dock emits line 31.
        clickScene(app, toolbarSlotX(3), TOOLBAR_Y); // CMD_SHIP_INFO
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SHIP_INFO);
        clickScene(app, toolbarSlotX(2), TOOLBAR_Y); // CMD_CONTROL_PANEL
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.FLEET_CONTROL);
        dispatchApplied(session, new GameCommand.SelectFleetGroup("2"));
        clickScene(app, 35, 175); // Fleet Control hotspot 2: Launch/Dock (Carrier refusal opens local modal)
        assertThat(active(session).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(app.uiState().localModal()).isNotNull();
        clickScene(app, 160, 120); // Dismiss Carrier dock-restriction modal
        assertThat(app.uiState().localModal()).isNull();

        dispatchApplied(session, new GameCommand.SelectFleetGroup("1"));
        clickScene(app, 35, 175);
        assertThat(findFleet(active(session), "1").status()).isEqualTo(FleetStatus.DOCKED);
        assertThat(active(session).pendingNotice())
                .isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, sm -> {
                    assertThat(sm.lineNumber()).isEqualTo(31);
                    assertThat(sm.subjectId()).isEqualTo("plasma-gun");
                });
        assertThat(findProject(active(session), "plasma-gun").knowledge()).isEqualTo(ResearchKnowledge.UNKNOWN);
        assertThat(findProject(active(session), "missile-launcher").knowledge()).isEqualTo(ResearchKnowledge.UNKNOWN);

        hoverScene(app, 0, 199);
        app.renderCpuFrameForTesting();
        assertNoticeModalLinesDrawn(canvas, charset, splitMessageLine(app, admitted, 31));

        // ACK line 31 -> plasma-gun + missile-launcher FOR_ANALYSIS, mental-radar scheduled, Scene 6 opens.
        clickScene(app, 160, 120);
        assertThat(findProject(active(session), "plasma-gun").knowledge()).isEqualTo(ResearchKnowledge.FOR_ANALYSIS);
        assertThat(findProject(active(session), "missile-launcher").knowledge())
                .isEqualTo(ResearchKnowledge.FOR_ANALYSIS);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_SCENE);
        assertThat(active(session).economy().diplomacy().activeAlienScene()).isEqualTo(6);

        assertThat(app.audioController().activeMusicPath()).isEqualTo("ANIM/ATV3.SPD");
        assertThat(app.audioController().switchMusicFormat(admitted, MusicFormat.FM))
                .isTrue();
        assertThat(app.audioController().activeMusicPath()).isEqualTo("GRWAR/ATV3.PIC");
        assertThat(app.audioController().switchMusicFormat(admitted, MusicFormat.MOD))
                .isTrue();
        assertThat(app.audioController().activeMusicPath()).isEqualTo("ANIM/ATV3.SPD");

        hoverScene(app, 0, 199);
        app.renderCpuFrameForTesting();
        assertThat(app.uiState().alienSceneFrame()).isZero();
        IndexedPicture pic6 = app.mediaRoles().readIndexedPicture(admitted, DiplomacyScenePictureAsset.PIC6);
        assertPictureRegionMatches(canvas, pic6, 0, 0, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT - 1, 0, 0, 0x40);
        assertPictureRegionMatches(
                canvas, pic6, 16, IndexedCanvas.HEIGHT - 1, IndexedCanvas.WIDTH - 16, 1, 16, 199, 0x40);
        hoverScene(app, 0, 0);
        app.renderCpuFrameForTesting();
        assertPictureRegionMatches(canvas, pic6, 0, IndexedCanvas.HEIGHT - 1, 16, 1, 0, 199, 0x40);
        verifyIdleFrameReuseOnDraw(app, 10);

        // Dismiss Scene 6 via pointer click.
        clickScene(app, 160, 120);
        assertThat(session.projection().activeScreen()).isNotEqualTo(NavigationScreen.ALIEN_SCENE);
    }

    private static void verifyRadarMidpointHologramAndRigel2Discovery(
            DesktopApplication app,
            PlaySession session,
            AdmittedMediaSet admitted,
            IndexedCanvas canvas,
            CharsetGlyphSheet charset,
            VgaDac dac) {
        if (session.projection().activeScreen() != NavigationScreen.COMMAND_ROOM) {
            dispatchApplied(session, new GameCommand.ReturnToCommandRoom());
        }

        // Advance until Mental Radar midpoint warning (line 33).
        boolean[] sawLine33 = {false};
        advanceHoursUntilPaused(
                app,
                session,
                200,
                () -> active(session).pendingNotice() instanceof PendingNoticeView.StoryMessageLine sm
                        && sm.lineNumber() == 33);
        assertThat(active(session).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.StoryMessageLine.class, sm -> sawLine33[0] = sm.lineNumber() == 33);
        assertThat(sawLine33[0]).isTrue();

        hoverScene(app, 0, 199);
        app.renderCpuFrameForTesting();
        assertNoticeModalLinesDrawn(canvas, charset, splitMessageLine(app, admitted, 33));
        clickScene(app, 160, 120);

        // Continue advancing until Mental Radar IdeaReady arrives.
        advanceHoursUntilPaused(
                app,
                session,
                200,
                () -> active(session).pendingNotice() instanceof PendingNoticeView.IdeaReady idea
                        && "mental-radar".equals(idea.inventionId()));
        assertThat(active(session).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.IdeaReady.class,
                        idea -> assertThat(idea.inventionId()).isEqualTo("mental-radar"));
        clickScene(app, 160, 120);
        acknowledgePendingIfAny(session);

        // Open Research [2] from Command Room toolbar and click Mental Radar slot 34 (idx 33).
        clickScene(app, toolbarSlotX(2), TOOLBAR_Y);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.RESEARCH);
        int mrIdx = inventionSlotIndex(active(session), "mental-radar");
        int mrX = ((mrIdx % 5) * 32) + 15;
        int mrY = ((mrIdx / 5) * 16) + 60;
        clickScene(app, mrX, mrY);
        assertThat(findProject(active(session), "mental-radar").knowledge())
                .isIn(ResearchKnowledge.ANALYSING, ResearchKnowledge.DEVELOPING);

        // Return to Command Room before advancing clock to completion so the V34.VEC hologram fires on ACK!
        clickScene(app, toolbarSlotX(1), TOOLBAR_Y);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

        // Advance until Mental Radar research completes on COMMAND_ROOM.
        advanceHoursUntilPaused(
                app,
                session,
                400,
                () -> active(session).pendingNotice() instanceof PendingNoticeView.ResearchCompleted rc
                        && "mental-radar".equals(rc.inventionId()));
        assertThat(active(session).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.ResearchCompleted.class,
                        rc -> assertThat(rc.inventionId()).isEqualTo("mental-radar"));
        app.audioController().clearSfxHistoryForTesting();
        clickScene(app, 160, 120);
        if (!(active(session).pendingNotice() instanceof PendingNoticeView.None)) {
            acknowledgeCurrentNotice(session, active(session).pendingNotice());
        }
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        app.renderCpuFrameForTesting();
        assertThat(app.audioController().sfxHistoryForTesting()).contains("holo");
        CommandRoomHologramState holo = app.uiState().commandRoomHologram();
        assertThat(holo.isActive()).isTrue();
        assertThat(holo.vecOrdinal()).isEqualTo(34);

        for (int i = 0; i < 80 && holo.phase() != CommandRoomHologramState.Phase.SPINNING; i++) {
            app.stepAnimationFrameForTesting();
        }
        assertThat(holo.phase()).isEqualTo(CommandRoomHologramState.Phase.SPINNING);
        hoverScene(app, 0, 199);
        app.renderCpuFrameForTesting();

        // Confirm V34.VEC wireframe pixels render inside Command Room hologram viewport and differ from V9.VEC.
        int greenPixels = 0;
        for (int y = VecViewportRenderer.COMMAND_ROOM_HOLO_Y;
                y < VecViewportRenderer.COMMAND_ROOM_HOLO_Y + VecViewportRenderer.COMMAND_ROOM_HOLO_H;
                y++) {
            for (int x = VecViewportRenderer.COMMAND_ROOM_HOLO_X;
                    x < VecViewportRenderer.COMMAND_ROOM_HOLO_X + VecViewportRenderer.COMMAND_ROOM_HOLO_W;
                    x++) {
                if (canvas.pixelAt(x, y) == VecViewportRenderer.HOLOGRAM_WIREFRAME_COLOUR) {
                    greenPixels++;
                }
            }
        }
        assertThat(greenPixels).isGreaterThan(30);

        var v9Compare = new IndexedCanvas();
        dac.setSceneColour(VecViewportRenderer.HOLOGRAM_WIREFRAME_COLOUR, 0, 56, 0);
        VecViewportRenderer.renderHologramWireframe(
                v9Compare,
                app.mediaRoles().prepareVecModel(admitted, VectorAsset.of(9)),
                holo.angleXThirdDeg(),
                holo.angleYThirdDeg(),
                holo.angleZThirdDeg(),
                VecViewportRenderer.HOLOGRAM_WIREFRAME_COLOUR);
        int diffVsV9 = 0;
        for (int y = VecViewportRenderer.COMMAND_ROOM_HOLO_Y;
                y < VecViewportRenderer.COMMAND_ROOM_HOLO_Y + VecViewportRenderer.COMMAND_ROOM_HOLO_H;
                y++) {
            for (int x = VecViewportRenderer.COMMAND_ROOM_HOLO_X;
                    x < VecViewportRenderer.COMMAND_ROOM_HOLO_X + VecViewportRenderer.COMMAND_ROOM_HOLO_W;
                    x++) {
                boolean actualLine = canvas.pixelAt(x, y) == VecViewportRenderer.HOLOGRAM_WIREFRAME_COLOUR;
                boolean v9Line = v9Compare.pixelAt(x, y) == VecViewportRenderer.HOLOGRAM_WIREFRAME_COLOUR;
                if (actualLine != v9Line) {
                    diffVsV9++;
                }
            }
        }
        assertThat(diffVsV9).isGreaterThan(15);

        // Advance D4 pass until Mental Radar discovers rigel.p2 -> test inline naming editor -> SyonWorld.
        advanceHoursUntilPaused(
                app,
                session,
                4_000,
                () -> active(session).pendingNotice() instanceof PendingNoticeView.DiscoveryPrompt dp
                        && RIGEL_2.equals(dp.bodyId()));
        PendingNoticeView.DiscoveryPrompt rigel2Prompt =
                (PendingNoticeView.DiscoveryPrompt) active(session).pendingNotice();
        assertThat(rigel2Prompt.bodyId()).isEqualTo(RIGEL_2);
        assertThat(rigel2Prompt.route()).isEqualTo(DiscoveryRoute.MENTAL_RADAR);

        clickScene(app, 160, 120);
        assertThat(app.uiState().isDiscoveryNamingActive(rigel2Prompt.noticeId()))
                .isTrue();
        for (int b = 0; b < 12; b++) {
            app.processKeyDown(Input.Keys.BACKSPACE, false);
        }
        for (char ch : "SyonWorld".toCharArray()) {
            app.processKeyTyped(ch);
        }
        app.processKeyDown(Input.Keys.ENTER, false);

        assertThat(active(session).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        KnownBodyView syonPrime = findKnownBody(active(session), RIGEL_2);
        assertThat(syonPrime.displayName()).isEqualTo("SyonWorld");
        assertThat(syonPrime.infoLevel()).isGreaterThanOrEqualTo(0);

        dispatchApplied(session, new GameCommand.OpenStarMap());
        clickScene(app, SYSTEM_TAB_X, RIGEL_TAB_Y);
        var updatedPlacements = StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                session.catalogue(), active(session), app.uiState().survey());
        assertThat(updatedPlacements.stream().anyMatch(p -> RIGEL_2.equals(p.bodyId())))
                .isTrue();
        dispatchApplied(session, new GameCommand.ReturnToCommandRoom());
    }

    private static void verifySyonianContactTalk10AndSaveReload(
            DesktopApplication app,
            PlaySession session,
            AdmittedMediaSet admitted,
            IndexedCanvas canvas,
            CharsetGlyphSheet charset) {
        // Launch Strike back to orbit if docked at rigel.p1, then move to Rigel 2 to trigger Syonian contact -> line 29
        // -> Talk 10.
        if (findFleet(active(session), "1").status() == FleetStatus.DOCKED) {
            dispatchApplied(session, new GameCommand.OpenFleetControl());
            dispatchApplied(session, new GameCommand.SelectFleetGroup("1"));
            dispatchApplied(session, new GameCommand.ToggleFleetLaunchOrDock("1"));
        }
        dispatchApplied(session, new GameCommand.OpenStarMap());
        dispatchApplied(session, new GameCommand.SelectFleetGroup("1"));
        dispatchApplied(session, new GameCommand.OpenDestinationPicker());
        dispatchApplied(session, new GameCommand.OrderFleetMove("1", RIGEL_2));
        advanceHoursUntilPaused(
                app,
                session,
                100,
                () -> active(session).pendingNotice() instanceof PendingNoticeView.FirstContact fc
                        && "syonian".equals(fc.factionId()));
        assertThat(active(session).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.FirstContact.class,
                        fc -> assertThat(fc.factionId()).isEqualTo("syonian"));

        // ACK FirstContact -> StoryMessageLine(29) modal renders MESSAGE.TXT line 29.
        clickScene(app, 160, 120);
        assertThat(active(session).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.StoryMessageLine.class,
                        sm -> assertThat(sm.lineNumber()).isEqualTo(29));
        hoverScene(app, 0, 199);
        app.renderCpuFrameForTesting();
        assertNoticeModalLinesDrawn(canvas, charset, splitMessageLine(app, admitted, 29));

        // ACK line 29 -> ALIEN_TALK Table 10 with SZEK11.PIC, ALIEN11.PIC, KERDES10.AT, VALASZ10.AT, "talk" music.
        clickScene(app, 160, 120);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
        assertThat(app.audioController().activeMusicPath()).containsIgnoringCase("TALK");
        assertThat(active(session).economy().diplomacy().interaction())
                .isInstanceOfSatisfying(
                        ActiveInteractionView.AlienTalk.class,
                        t -> assertThat(t.talkId()).isEqualTo(10));

        hoverScene(app, 0, 199);
        app.renderCpuFrameForTesting();
        IndexedPicture szek11 = app.mediaRoles().readIndexedPicture(admitted, DiplomacyScenePictureAsset.SZEK11);
        assertPictureRegionMatches(canvas, szek11, 1, 1, 106, 80, 115, 50, 0x40);
        IndexedPicture alien11 = app.mediaRoles().readIndexedPicture(admitted, AlienPictureAsset.portrait(11));
        assertPictureRegionMatches(canvas, alien11, 2, 1, 95, 149, 224, 50, 0xB0);

        for (int q = 1; q <= 6; q++) {
            var preClickTalk = (ActiveInteractionView.AlienTalk)
                    active(session).economy().diplomacy().interaction();
            List<String> expectedOpts = DesktopDialogueTextCatalogue.readAlienTalkMenuOptionTexts(
                    app.mediaRoles(), admitted, 10, preClickTalk.questions());
            List<DesktopDialogueTextCatalogue.WrappedOptionRow> wrapped =
                    DesktopDialogueTextCatalogue.wrapOptionRows(expectedOpts, 36, 7);
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            for (int r = 0; r < wrapped.size(); r++) {
                String line = wrapped.get(r).text();
                if (!line.isBlank()) {
                    assertTextDrawn(canvas, charset, 6, 134 + (r * 9), 36, line, 0xF9);
                }
            }
            clickAlienTalkQuestion(app, q);
            finishTypewriter(app);
            var lockedTalk = (ActiveInteractionView.AlienTalk)
                    active(session).economy().diplomacy().interaction();
            assertThat(lockedTalk.locked()).isTrue();
            assertThat(lockedTalk.replyLine()).isEqualTo(q + 1);
            String rawReply =
                    DesktopDialogueTextCatalogue.readAlienTalkReplyText(app.mediaRoles(), admitted, 10, q + 1);
            List<String> replyLines = DesktopDialogueTextCatalogue.wrapLines(rawReply, 36, 7);
            for (int r = 0; r < replyLines.size(); r++) {
                if (!replyLines.get(r).isBlank()) {
                    assertTextDrawn(canvas, charset, 6, 134 + (r * 9), 36, replyLines.get(r), 0xF9);
                }
            }
            if (q < 6) {
                clickScene(app, 80, 160);
            }
        }

        // At final locked reply 7: open CAMPAIGN_DISK via toolbar, verify "talk" music continues, save to Slot 2
        // (with Sol & Energy Shield already granted on q6 choice), reload Slot 2 back into locked reply 7!
        clickScene(app, toolbarSlotX(1), TOOLBAR_Y);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
        assertThat(app.audioController().activeMusicPath()).containsIgnoringCase("TALK");

        clickScene(app, DISK_ROW_X, DISK_ROW_2_Y);
        assertThat(app.uiState().diskSelectedSlot()).isEqualTo(2);
        clickScene(app, toolbarSlotX(3), TOOLBAR_Y); // CMD_SAVE
        for (int b = 0; b < 24; b++) {
            app.processKeyDown(Input.Keys.BACKSPACE, false);
        }
        for (char ch : "Talk 10 Lock 7".toCharArray()) {
            app.processKeyTyped(ch);
        }
        app.processKeyDown(Input.Keys.ENTER, false);
        assertThat(findProject(active(session), "energy-shield").knowledge()).isEqualTo(ResearchKnowledge.DONE);
        assertThat(active(session).economy().starMap().systemKnowledge().get("sun"))
                .isEqualTo(SystemKnowledge.DISCOVERED);

        clickScene(app, DISK_ROW_X, DISK_ROW_2_Y);
        clickScene(app, toolbarSlotX(2), TOOLBAR_Y); // CMD_LOAD
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
        assertThat(active(session).economy().diplomacy().interaction())
                .isInstanceOfSatisfying(ActiveInteractionView.AlienTalk.class, t -> {
                    assertThat(t.talkId()).isEqualTo(10);
                    assertThat(t.locked()).isTrue();
                    assertThat(t.replyLine()).isEqualTo(7);
                });

        finishTypewriter(app);
        clickScene(app, 80, 160);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(findProject(active(session), "energy-shield").knowledge()).isEqualTo(ResearchKnowledge.DONE);
        assertThat(active(session).economy().starMap().systemKnowledge().get("sun"))
                .isEqualTo(SystemKnowledge.DISCOVERED);
        assertThat(factionRelation(active(session), "syonian")).isEqualTo(FactionRelation.ALLIED);
    }

    private static void verifyBountyHunterAndEarthGarrisonClamp(
            DesktopApplication app,
            PlaySession session,
            SaveStorage storage,
            DefinitionCatalogue catalogue,
            AdmittedMediaSet admitted,
            IndexedCanvas canvas,
            CharsetGlyphSheet charset) {
        // 1. Pre-MKA Bounty Hunter test: initial "Stranger" name, KOCSMB7 + ALIEN15 portraits, q1 -> "Bounty-Hunter",
        // then Menu 6 q7 exit before Earth arrival.
        openSpaceLocal(app, session);
        assertThat(active(session).economy().spaceLocal().availability().get(LocalActor.BOUNTY_HUNTER))
                .isEqualTo(2);
        assertThat(active(session).economy().spaceLocal().availability().get(LocalActor.MKA_CONTACT))
                .isEqualTo(1);

        hoverScene(app, 0, 199);
        app.renderCpuFrameForTesting();
        IndexedPicture piratesPic = app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.PIRATES);
        // Verify Bounty Hunter body below barAnim #1 (210..233, 79..103).
        assertKeyedSpriteMatches(canvas, piratesPic, 1, 23, 56, 96, 163, 104, 0x40, 0x40);
        assertThat(DesktopDialogueTextCatalogue.barPatronName(
                        LocalActor.BOUNTY_HUNTER,
                        active(session).economy().spaceLocal().localFlags()))
                .isEqualTo("Stranger");

        clickScene(app, BAR_BOUNTY_X, BAR_BOUNTY_Y);
        hoverScene(app, 0, 199);
        app.renderCpuFrameForTesting();
        IndexedPicture kocsmb7 = app.mediaRoles().readIndexedPicture(admitted, AlienPictureAsset.barPatron(7));
        assertKeyedSpriteMatches(canvas, kocsmb7, 1, 1, 79, 76, 77, 49, 0x40, 0x40);
        IndexedPicture alien15 = app.mediaRoles().readIndexedPicture(admitted, AlienPictureAsset.portrait(15));
        assertPictureRegionMatches(canvas, alien15, 1, 1, 95, 143, 224, 50, 0xB0);

        clickBarQuestion(app, 1);
        finishTypewriter(app);
        clickScene(app, 80, 160);
        assertThat(DesktopDialogueTextCatalogue.barPatronName(
                        LocalActor.BOUNTY_HUNTER,
                        active(session).economy().spaceLocal().localFlags()))
                .isEqualTo("Bounty-Hunter");

        clickScene(app, BAR_BOUNTY_X, BAR_BOUNTY_Y);
        clickBarQuestion(app, 7);
        finishTypewriter(app);
        clickScene(app, 80, 160);
        assertThat(active(session).economy().spaceLocal().pendingOffer()).isInstanceOf(PendingOfferView.None.class);
        dispatchApplied(session, new GameCommand.ReturnToCommandRoom());

        // 2. Travel Strike to Sol Earth (sun.p3) -> MKA_CONTACT opens, Earthling FirstContact (relation 2) + line 38.
        armStrikeFleetReadyForEarth(session, storage, catalogue);
        dispatchApplied(session, new GameCommand.OpenStarMap());
        dispatchApplied(session, new GameCommand.SelectFleetGroup("1"));
        dispatchApplied(session, new GameCommand.OpenDestinationPicker());
        dispatchApplied(session, new GameCommand.OrderFleetInterstellarMove("1", "sun"));
        advanceHoursHandlingNotices(
                app,
                session,
                320,
                () -> {
                    PlayerFleetView pf = findFleet(active(session), "1");
                    return pf.status() == FleetStatus.ORBITING && "sun".equals(systemOfBody(pf.targetBodyId()));
                },
                _ -> {});
        dispatchApplied(session, new GameCommand.OpenStarMap());
        dispatchApplied(session, new GameCommand.SelectFleetGroup("1"));
        dispatchApplied(session, new GameCommand.OpenDestinationPicker());
        dispatchApplied(session, new GameCommand.OrderFleetMove("1", EARTH));
        boolean[] sawEarthContact = {false};
        boolean[] sawLine38 = {false};
        advanceHoursHandlingNotices(
                app,
                session,
                120,
                () -> findFleet(active(session), "1").status() == FleetStatus.ORBITING
                        && EARTH.equals(findFleet(active(session), "1").targetBodyId())
                        && sawLine38[0],
                notice -> {
                    if (notice instanceof PendingNoticeView.FirstContact fc && "earthling".equals(fc.factionId())) {
                        sawEarthContact[0] = true;
                    } else if (notice instanceof PendingNoticeView.StoryMessageLine sm && sm.lineNumber() == 38) {
                        sawLine38[0] = true;
                    }
                });
        assertThat(sawEarthContact[0]).isTrue();
        assertThat(sawLine38[0]).isTrue();
        acknowledgePendingIfAny(session);
        assertThat(factionRelation(active(session), "earthling")).isEqualTo(FactionRelation.HOSTILE);
        assertThat(active(session).economy().spaceLocal().availability().get(LocalActor.MKA_CONTACT))
                .isEqualTo(2);

        // 3. Space Local MKA_CONTACT deal (100k -> sets flags[6]) then Bounty Hunter q2 -> q3 -> q5 refusal ->
        // reopen Menu 3 -> q6 accept (100k debit, hidden while busy).
        openSpaceLocal(app, session);
        clickScene(app, BAR_MKA_X, BAR_MKA_Y);
        for (int q : List.of(1, 2, 3, 7, 10)) {
            clickBarQuestion(app, q);
            finishTypewriter(app);
            clickScene(app, 80, 160);
        }
        assertThat(active(session).economy().spaceLocal().hasFlag(SpaceLocalFlag.MKA_CONTACT_DISCLOSED))
                .isTrue();

        long creditsBeforeRefusal = active(session).resources().credits();
        clickScene(app, BAR_BOUNTY_X, BAR_BOUNTY_Y);
        for (int q : List.of(2, 3, 5)) {
            clickBarQuestion(app, q);
            finishTypewriter(app);
            clickScene(app, 80, 160);
        }
        assertThat(active(session).economy().spaceLocal().hasFlag(SpaceLocalFlag.BOUNTY_HUNTER_REFUSED))
                .isTrue();
        assertThat(active(session).resources().credits()).isEqualTo(creditsBeforeRefusal);

        clickScene(app, BAR_BOUNTY_X, BAR_BOUNTY_Y);
        assertThat(active(session).economy().spaceLocal().pendingOffer())
                .isInstanceOfSatisfying(PendingOfferView.Active.class, offer -> {
                    assertThat(offer.menuIndex()).isEqualTo(3);
                    assertThat(offer.questions()).containsExactly(6);
                });
        clickBarQuestion(app, 6);
        finishTypewriter(app);
        clickScene(app, 80, 160);
        assertThat(active(session).resources().credits()).isEqualTo(creditsBeforeRefusal - 100_000L);

        // While busy, Bounty Hunter booth overlay is hidden and clicks do not open a dialogue.
        hoverScene(app, 0, 199);
        app.renderCpuFrameForTesting();
        assertRectDiffersFromReference(canvas, piratesPic, 163, 82, 56, 118, 162, 81, 0x40, 200);
        clickScene(app, BAR_BOUNTY_X, BAR_BOUNTY_Y);
        assertThat(active(session).economy().spaceLocal().pendingOffer()).isInstanceOf(PendingOfferView.None.class);

        dispatchApplied(session, new GameCommand.ReturnToCommandRoom());
        Map<String, Integer> earthBefore =
                readBodyGarrisonCounts(session, storage, catalogue, EARTH, "ui-inspect-garrison-before");

        // 4. Advance hours until BOUNTY_RETURNED modal appears: verify MESSAGE.TXT line 41 modal & garrison clamp!
        advanceHoursUntilPaused(
                app,
                session,
                250,
                () -> active(session).pendingNotice() instanceof PendingNoticeView.LocalJobReturned ret
                        && "BOUNTY_RETURNED".equals(ret.kind()));
        assertThat(active(session).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.LocalJobReturned.class,
                        ret -> assertThat(ret.kind()).isEqualTo("BOUNTY_RETURNED"));

        hoverScene(app, 0, 199);
        app.renderCpuFrameForTesting();
        List<String> expectedLine41 = splitMessageLine(app, admitted, 41);
        assertNoticeModalLinesDrawn(canvas, charset, expectedLine41);

        clickScene(app, 160, 120);
        assertThat(active(session).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(active(session).economy().messages().stream()
                        .anyMatch(e -> "MESSAGE_LINE".equals(e.kind())
                                && "earthling".equals(e.subjectId())
                                && e.messageLine() == 41))
                .isTrue();

        Map<String, Integer> earthAfter =
                readBodyGarrisonCounts(session, storage, catalogue, EARTH, "ui-inspect-garrison-after");
        assertThat(earthAfter.get("cruiser")).isEqualTo(Math.max(0, earthBefore.get("cruiser") - 2));
        assertThat(earthAfter.get("battle-tank")).isEqualTo(Math.max(0, earthBefore.get("battle-tank") - 10));
        assertThat(earthAfter.get("aircraft")).isEqualTo(Math.max(0, earthBefore.get("aircraft") - 10));
        assertThat(earthAfter.get("missile-launcher")).isEqualTo(Math.max(0, earthBefore.get("missile-launcher") - 10));
    }

    private static void verifySolStarMapAndEarthReconGating(
            DesktopApplication app,
            PlaySession session,
            SaveStorage storage,
            DefinitionCatalogue catalogue,
            AdmittedMediaSet admitted,
            IndexedCanvas canvas,
            CharsetGlyphSheet charset) {
        armSolReconCheckSave(session, storage, catalogue, 39);

        // Sol Star Map (NAPR8.PIC): all 8 planets visible.
        dispatchApplied(session, new GameCommand.OpenStarMap());
        clickScene(app, SYSTEM_TAB_X, SUN_TAB_Y);
        assertThat(app.uiState().survey().starMapSystemId()).isEqualTo("sun");
        app.renderCpuFrameForTesting();
        var sunPlacements = StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                session.catalogue(), active(session), app.uiState().survey());
        assertThat(sunPlacements).hasSize(8);

        // Info 39 on sun.p3: Planet Info hides Earthlings/FAJ12/ALIEN12 and zoomed [71] Ground War is disabled!
        clickOrbitingPlanet(app, session, EARTH);
        assertThat(app.uiState().survey().starMapZoomedBodyId()).isEqualTo(EARTH);
        clickScene(app, 273, 58); // Select orbiting Strike tab 1
        assertThat(app.uiState().survey().starMapSelectedFleetIdx()).isEqualTo(1);
        ToolbarSlots zoomedAt39 = DesktopToolbarResolver.resolveSurveyToolbar(
                catalogue, active(session), session.projection().activeScreen(), app.uiState());
        assertThat(zoomedAt39.contains(ToolbarCommand.GROUND_WAR)).isFalse();

        dispatchApplied(session, new GameCommand.SelectBody(EARTH));
        dispatchApplied(session, new GameCommand.OpenColonyInfo());
        hoverScene(app, 0, 199);
        app.renderCpuFrameForTesting();
        IndexedPicture faj13 = app.mediaRoles().readIndexedPicture(admitted, PlanetPictureAsset.speciesIcon(13));
        assertPictureRegionMatches(canvas, faj13, 2, 2, 53, 43, 2, 51, 0x70);
        assertTextDrawn(canvas, charset, 94, 53, 35, "ALIEN PLANET: Earth", 0xF9);
        clickScene(app, 28, 72); // Planet Info hotspot 1 -> blocked below info 40
        assertThat(app.uiState().colonyInfoMode()).isZero();

        // Info 40 on sun.p3: FAJ12 + ALIEN12 + Earthlings revealed, and zoomed [71] Ground War enables!
        armSolReconCheckSave(session, storage, catalogue, 40);
        dispatchApplied(session, new GameCommand.SelectBody(EARTH));
        dispatchApplied(session, new GameCommand.OpenColonyInfo());
        hoverScene(app, 0, 199);
        app.renderCpuFrameForTesting();
        IndexedPicture faj12 = app.mediaRoles().readIndexedPicture(admitted, PlanetPictureAsset.speciesIcon(12));
        assertPictureRegionMatches(canvas, faj12, 2, 2, 53, 43, 2, 51, 0x70);
        assertTextDrawn(canvas, charset, 94, 53, 35, "Earthlings planet: Earth", 0xF9);

        clickScene(app, 28, 72); // Planet Info hotspot 1 -> ALIEN12.PIC + SZ_FAJ.RAW
        assertThat(app.uiState().colonyInfoMode()).isEqualTo(1);
        hoverScene(app, 0, 199);
        app.renderCpuFrameForTesting();
        IndexedPicture alien12 = app.mediaRoles().readIndexedPicture(admitted, AlienPictureAsset.portrait(12));
        assertPictureRegionMatches(canvas, alien12, 1, 1, 94, 143, 2, 54, 0x60);
        clickScene(app, 160, 120);

        dispatchApplied(session, new GameCommand.OpenStarMap());
        clickScene(app, SYSTEM_TAB_X, SUN_TAB_Y);
        clickOrbitingPlanet(app, session, EARTH);
        clickScene(app, 273, 58); // Select orbiting Strike tab 1
        assertThat(app.uiState().survey().starMapSelectedFleetIdx()).isEqualTo(1);
        ToolbarSlots zoomedAt40 = DesktopToolbarResolver.resolveSurveyToolbar(
                catalogue, active(session), session.projection().activeScreen(), app.uiState());
        assertThat(zoomedAt40.contains(ToolbarCommand.GROUND_WAR)).isTrue();
        dispatchApplied(session, new GameCommand.ReturnToCommandRoom());
    }

    private static void verifyLateEquipmentAndEnergyShield(
            DesktopApplication app,
            PlaySession session,
            SaveStorage storage,
            DefinitionCatalogue catalogue,
            AdmittedMediaSet admitted,
            IndexedCanvas canvas,
            CharsetGlyphSheet charset) {
        armLateEquipmentAndEnergyShieldSave(session, storage, catalogue);

        // Info-Buy lists plasma-gun/missile-launcher/cruiser (V31..33.VEC) and excludes mental-radar/energy-shield.
        clickScene(app, toolbarSlotX(1), TOOLBAR_Y); // CMD_INFO_BUY
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.INFO_BUY);
        List<ManufacturingEntryView> unlocked =
                SurveyUiState.unlockedEntries(active(session).economy());
        List<String> unlockedIds =
                unlocked.stream().map(ManufacturingEntryView::recipeId).toList();
        assertThat(unlockedIds).contains("plasma-gun", "missile-launcher", "cruiser");
        assertThat(unlockedIds).doesNotContain("mental-radar", "energy-shield");

        for (String lateRecipe : List.of("plasma-gun", "missile-launcher", "cruiser")) {
            int idx = unlockedIds.indexOf(lateRecipe);
            app.uiState().survey().setInfoBuySelectedIndex(idx, unlocked.size());
            app.uiState().survey().setWireframe(true);
            app.renderCpuFrameForTesting();
            int wireframePixels = countNonFillPixels(
                    canvas,
                    VecViewportRenderer.INFO_BUY_VIEWPORT_X,
                    VecViewportRenderer.INFO_BUY_VIEWPORT_Y,
                    VecViewportRenderer.INFO_BUY_VIEWPORT_W,
                    VecViewportRenderer.INFO_BUY_VIEWPORT_H,
                    0x40);
            assertThat(wireframePixels)
                    .as("Expected non-empty wireframe viewport for %s", lateRecipe)
                    .isGreaterThan(30);
            app.uiState().survey().setWireframe(false);
        }

        // Group Composition: fit Cruiser + Plasma gun (category 1) and Missile launcher (category 3) into Strike.
        dispatchApplied(session, new GameCommand.OpenFleetControl());
        dispatchApplied(session, new GameCommand.SelectFleetGroup("1"));
        dispatchApplied(session, new GameCommand.OpenGroupComposition(false));
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUP_COMPOSITION);
        app.renderCpuFrameForTesting();
        clickScene(app, 118, (3 * 10) + 112); // Cat 1 unit slot 3: Cruiser
        clickScene(app, (3 * 38) + 159, (3 * 10) + 112); // Cat 1 weapon slot 3: Plasm
        clickScene(app, 305, 138); // Cat 1 -> 2
        clickScene(app, 305, 138); // Cat 2 -> 3
        clickScene(app, 118, (3 * 10) + 112); // Cat 3 unit slot 3: Miss tank
        PlayerFleetView strikeFitted = findFleet(active(session), "1");
        FleetSlotRowView cruiserRow = findFleetSlot(strikeFitted, 0, 3);
        FleetSlotRowView missileLauncherRow = findFleetSlot(strikeFitted, 1, 3);
        assertThat(cruiserRow.count()).isGreaterThanOrEqualTo(1);
        assertThat(cruiserRow.attachments().get(3)).isGreaterThanOrEqualTo(1);
        assertThat(missileLauncherRow.count()).isGreaterThanOrEqualTo(1);

        // Energy Shield on Colony Surface: rank-2 builder blocks Build mode ("surface:build:rank"), while
        // rank-3 builder constructs it!
        dispatchApplied(session, new GameCommand.ReturnToCommandRoom());
        dispatchApplied(session, new GameCommand.SelectBody(HOME));
        dispatchApplied(session, new GameCommand.OpenColonySurface());
        int energyShieldKind = DesktopWorldTextCatalogue.facilityKindOrdinal("energy-shield");
        assertThat(energyShieldKind).isEqualTo(20);
        app.uiState().setSelectedFacilityKind(energyShieldKind);
        clickScene(app, 22, 56); // Build blocked for rank-2 builder (elanor-brady)
        assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.BROWSE);
        assertThat(app.uiState().localModal()).isNotNull();
        assertThat(app.uiState().localModal().lines())
                .containsExactly("Elanor Brady cannot construct", "this building yet.");
        clickScene(app, 160, 120);

        // Appoint rank-3 builder (william-forbs), reopen Colony Surface, inspect EPULET20.PIC, place 4x2, finish,
        // and verify Planet Info right-hand asset list renders "Energy Shield".
        dispatchApplied(session, new GameCommand.ReturnToCommandRoom());
        dispatchApplied(session, new GameCommand.OpenPersonnel());
        dispatchApplied(session, new GameCommand.HireCandidate("william-forbs"));
        dispatchApplied(session, new GameCommand.SelectBody(HOME));
        dispatchApplied(session, new GameCommand.OpenColonySurface());
        assertThat(DesktopWorldTextCatalogue.isFacilitySelectableOnBody(
                        catalogue, active(session), HOME, "energy-shield"))
                .isTrue();

        app.uiState().setSelectedFacilityKind(energyShieldKind);
        clickScene(app, 50, 95); // Hotspot 5: Catalogue Info -> EPULET20.PIC
        assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.CATALOGUE_INFO);
        hoverScene(app, 0, 199);
        app.renderCpuFrameForTesting();
        IndexedPicture epulet20 = app.mediaRoles().readIndexedPicture(admitted, FacilityPictureAsset.of(20));
        assertPictureRegionMatches(canvas, epulet20, 2, 2, 86, 68, 228, 56, 0x40);
        clickScene(app, 160, 120);

        app.renderCpuFrameForTesting();
        clickScene(app, 22, 56); // Hotspot 10: Build mode
        assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.BUILD);
        long creditsBeforeShield = active(session).resources().credits();
        placeShieldInCurrentViewport(app, session);
        assertThat(active(session).resources().credits()).isEqualTo(creditsBeforeShield - 170_000L);
        assertThat(active(session).economy().facilities().stream()
                        .anyMatch(f -> HOME.equals(f.bodyId()) && "energy-shield".equals(f.typeId())))
                .isTrue();

        advanceHoursUntil(
                app,
                session,
                200,
                () -> active(session).economy().facilities().stream()
                        .anyMatch(f -> HOME.equals(f.bodyId())
                                && "energy-shield".equals(f.typeId())
                                && f.remainingWork() == 0));
        dispatchApplied(session, new GameCommand.OpenColonyInfo());
        hoverScene(app, 0, 199);
        app.renderCpuFrameForTesting();
        assertThat(isTextDrawnAtAnyRow(canvas, charset, 194, 149, 8, 6, 20, "Energy Shield", 0xF9))
                .as("Expected Energy Shield rendered in Planet Info asset list")
                .isTrue();
    }

    private static void armStage6PreRigelSave(PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(session, storage, catalogue, "ui-stage6-prerigel", fx -> {
            fx.credits(900_000L).storyGrade(6);
            markStage5CompletedFlags(fx);
            fx.setFactionRelation("eran", "", true, FactionRelation.ALLIED)
                    .setFactionRelation("druedian", "", false, FactionRelation.ELIMINATED)
                    .setFactionRelation("hirachi", "", false, FactionRelation.ELIMINATED)
                    .setFactionRelation("lisonian", "", false, FactionRelation.ELIMINATED)
                    .setFactionRelation("undorling", LYRAE_3, true, FactionRelation.ALLIED)
                    .setFactionRelation("syonian", RIGEL_2, true, FactionRelation.UNCONTACTED)
                    .setFactionRelation("earthling", EARTH, true, FactionRelation.UNCONTACTED)
                    .setSystemKnowledge("amnesty", SystemKnowledge.EXPLORED)
                    .setSystemKnowledge("phoenix", SystemKnowledge.EXPLORED)
                    .setSystemKnowledge("mirach", SystemKnowledge.EXPLORED)
                    .setSystemKnowledge("antares", SystemKnowledge.EXPLORED)
                    .setSystemKnowledge("orionis", SystemKnowledge.EXPLORED)
                    .setSystemKnowledge("lyrae", SystemKnowledge.EXPLORED)
                    .setSystemKnowledge("rigel", SystemKnowledge.DISCOVERED)
                    .setSystemKnowledge("sun", SystemKnowledge.HIDDEN)
                    .setPlanetKnowledge(RIGEL_1, PlanetKnowledge.HIDDEN)
                    .setPlanetKnowledge(RIGEL_2, PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR)
                    .markBodyKnown(ORIONIS_3, 60)
                    .markBodyKnown(LYRAE_3, 60)
                    .markBodyKnown("lyrae.p5", 60)
                    .markBodyKnown("lyrae.p7", 60)
                    .removeHoldingsInSystem("antares");
            for (String body : List.of(
                    ORIONIS_3,
                    "lyrae.p5",
                    "lyrae.p7",
                    "orionis.p1.m2",
                    "orionis.p2",
                    "orionis.p2.m1",
                    "lyrae.p3.m1",
                    "lyrae.p5.m3")) {
                fx.setPlayerHolding(body, false);
            }
            fx.setForeignHolding(LYRAE_3, "undorling", true)
                    .setForeignHolding("lyrae.p4", "undorling", false)
                    .setForeignHolding(RIGEL_2, "syonian", true)
                    .clearColoniesInSystem("antares")
                    .removeDeploymentsInSystem("antares")
                    .retainGarrisonsOnlyForForeignHoldings()
                    .removeForeignForcesInSystem("antares")
                    .removeForeignForcesForFaction("hirachi")
                    .removeForeignForcesForFaction("druedian")
                    .removeForeignForcesForFaction("lisonian")
                    .removeForeignForcesForFactionExceptAt("undorling", LYRAE_3)
                    .markInventionsDone(List.of(
                            "hyperspace-drive",
                            "hunter",
                            "starfighter",
                            "destroyer",
                            "trooper",
                            "battle-tank",
                            "aircraft",
                            "laser-cannon",
                            "twin-laser-gun",
                            "missile",
                            "spy-satellite",
                            "cruiser",
                            "space-station",
                            "satellite"));
            appointMaxedStaff(fx);
            fx.clearPlayerFleets()
                    .upsertArmyFleet(
                            "1",
                            "Strike",
                            FleetStatus.ORBITING,
                            HOME,
                            0,
                            Map.of(
                                    UnitClass.HUNTER, 2,
                                    UnitClass.STARFIGHTER, 20,
                                    UnitClass.DESTROYER, 4,
                                    UnitClass.CRUISER, 4,
                                    UnitClass.TROOPER, 25,
                                    UnitClass.BATTLE_TANK, 10))
                    .upsertFleetSlotAttachments("1", UnitClass.HUNTER, 0, 2, 0, 0)
                    .upsertFleet(
                            "2",
                            "Carrier",
                            FleetKind.CARRIER,
                            FleetStatus.ORBITING,
                            RIGEL_1,
                            0,
                            0,
                            0,
                            Map.of(UnitClass.HUNTER, 1))
                    .upsertFleetSlotAttachments("2", UnitClass.HUNTER, 2, 2, 0, 0)
                    .unlockAllFleetAccess(2L, "1");
        });
    }

    private static void armStrikeFleetReadyForEarth(
            PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(
                session,
                storage,
                catalogue,
                "ui-ready-earth",
                fx -> fx.credits(900_000L).updateFleetPosition("1", FleetStatus.ORBITING, RIGEL_2));
    }

    private static void armSolReconCheckSave(
            PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue, int earthInfoLevel) {
        BundledCampaignFixtures.mutateAndReloadSlot1(
                session, storage, catalogue, "ui-sol-recon-" + earthInfoLevel, fx -> {
                    fx.setSystemKnowledge("sun", SystemKnowledge.EXPLORED);
                    for (int n = 1; n <= 8; n++) {
                        fx.setPlanetKnowledge("sun.p" + n, PlanetKnowledge.EXPLORED);
                    }
                    fx.setBodyKnowledge(EARTH, true, earthInfoLevel, false)
                            .updateFleetPosition("1", FleetStatus.ORBITING, EARTH);
                });
    }

    private static void armLateEquipmentAndEnergyShieldSave(
            PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(
                session,
                storage,
                catalogue,
                "ui-late-kit-shield",
                fx -> fx.credits(1_500_000L)
                        .markInventionsDone(
                                List.of("cruiser", "plasma-gun", "missile-launcher", "mental-radar", "energy-shield"))
                        .stockHomeItems(Map.of(
                                "space-station", 1,
                                "cruiser", 1,
                                "plasma-gun", 2,
                                "missile-launcher", 1,
                                "missile", 5))
                        .appointRole(StaffRole.BUILDER, "elanor-brady", 20)
                        .updateFleetPosition("1", FleetStatus.DOCKED, HOME));
    }

    private static Map<String, Integer> readBodyGarrisonCounts(
            PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue, String bodyId, String requestId) {
        NavigationScreen savedScreen = session.projection().activeScreen();
        dispatchApplied(session, new GameCommand.OpenCampaignDisk());
        dispatchApplied(session, new GameCommand.RequestSave(1, requestId));
        var loaded = (SaveStorage.LoadResult.Loaded) storage.read(new SaveSlot.ManualSlot(1), catalogue);
        var out = new LinkedHashMap<String, Integer>();
        CampaignSnapshotFixture.garrisonCounts(loaded.snapshot(), bodyId)
                .forEach((unitClass, count) -> out.put(unitClass.key(), count));
        if (savedScreen == NavigationScreen.COMMAND_ROOM
                && session.projection().activeScreen() != NavigationScreen.COMMAND_ROOM) {
            dispatchApplied(session, new GameCommand.ReturnToCommandRoom());
        }
        return out;
    }

    private static void appointMaxedStaff(CampaignSnapshotFixture fx) {
        fx.appointRole(StaffRole.DEVELOPER, "klaatoo", 40)
                .appointRole(StaffRole.BUILDER, "william-forbs", 40)
                .appointRole(StaffRole.PILOT, "julie-anne-roxford", 40)
                .appointRole(StaffRole.FIGHTER, "mach", 40)
                .currentSkills(new DisciplineLevels(10, 10, 10, 10));
    }

    private static void markStage5CompletedFlags(CampaignSnapshotFixture fx) {
        fx.editStoryClocks(sc -> sc.toBuilder()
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
                .build());
    }

    private static void openSpaceLocal(DesktopApplication app, PlaySession session) {
        if (session.projection().activeScreen() != NavigationScreen.COMMAND_ROOM) {
            dispatchApplied(session, new GameCommand.ReturnToCommandRoom());
        }
        clickScene(app, 304, TOOLBAR_Y); // Toolbar page 2
        clickScene(app, toolbarSlotX(2), TOOLBAR_Y); // CMD_SPACE_LOCAL
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_LOCAL);
    }

    private static void clickBarQuestion(DesktopApplication app, int questionId) {
        app.renderCpuFrameForTesting();
        for (int row = 1; row <= 7; row++) {
            if (DiplomacyAndLocalInput.wrappedBarQuestionIdAtRow(
                            app, app.session().gateway().readProjection(), row)
                    == questionId) {
                clickScene(app, 110, 134 + ((row - 1) * 9) + 4);
                return;
            }
        }
        throw new AssertionError("Missing bar question row for q" + questionId);
    }

    private static void clickAlienTalkQuestion(DesktopApplication app, int questionLine) {
        app.renderCpuFrameForTesting();
        for (int row = 1; row <= 7; row++) {
            if (DiplomacyAndLocalInput.wrappedAlienTalkQuestionLineAtRow(
                            app, app.session().gateway().readProjection(), row)
                    == questionLine) {
                clickScene(app, 110, 134 + ((row - 1) * 9) + 4);
                return;
            }
        }
        throw new AssertionError("Missing AlienTalk question row for q" + questionLine);
    }

    private static void finishTypewriter(DesktopApplication app) {
        app.renderCpuFrameForTesting();
        if (app.uiState().isTypewriterTyping()) {
            clickScene(app, 80, 160);
        }
        hoverScene(app, 0, 199);
        app.renderCpuFrameForTesting();
    }

    private static void advanceHoursHandlingNotices(
            DesktopApplication app,
            PlaySession session,
            int maxHours,
            BooleanSupplier done,
            java.util.function.Consumer<PendingNoticeView> onNotice) {
        for (int h = 0;
                h < maxHours
                        && (!done.getAsBoolean()
                                || !(active(session).pendingNotice() instanceof PendingNoticeView.None));
                h++) {
            PendingNoticeView notice = active(session).pendingNotice();
            if (!(notice instanceof PendingNoticeView.None)) {
                onNotice.accept(notice);
                acknowledgeCurrentNotice(session, notice);
                continue;
            }
            advanceHour(session);
            PendingNoticeView post = active(session).pendingNotice();
            if (!(post instanceof PendingNoticeView.None)) {
                onNotice.accept(post);
                acknowledgeCurrentNotice(session, post);
            }
        }
        assertThat(done.getAsBoolean())
                .as("Condition not met within %d hours", maxHours)
                .isTrue();
    }

    private static void advanceHoursUntilPaused(
            DesktopApplication app, PlaySession session, int maxHours, BooleanSupplier matchNotice) {
        for (int h = 0; h < maxHours && !matchNotice.getAsBoolean(); h++) {
            PendingNoticeView notice = active(session).pendingNotice();
            if (!(notice instanceof PendingNoticeView.None)) {
                acknowledgeCurrentNotice(session, notice);
                continue;
            }
            advanceHour(session);
        }
        assertThat(matchNotice.getAsBoolean())
                .as("Target notice did not appear within %d hours", maxHours)
                .isTrue();
    }

    private static void advanceHour(PlaySession session) {
        dispatchApplied(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        dispatchApplied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
    }

    private static void advanceHoursUntil(
            DesktopApplication app, PlaySession session, int maxHours, BooleanSupplier condition) {
        advanceHoursHandlingNotices(app, session, maxHours, condition, _ -> {});
    }

    private static void acknowledgePendingIfAny(PlaySession session) {
        for (int i = 0; i < 16 && !(active(session).pendingNotice() instanceof PendingNoticeView.None); i++) {
            acknowledgeCurrentNotice(session, active(session).pendingNotice());
        }
    }

    private static void acknowledgeCurrentNotice(PlaySession session, PendingNoticeView notice) {
        if (notice instanceof PendingNoticeView.DiscoveryPrompt dp) {
            dispatchApplied(session, new GameCommand.AcknowledgeDiscoveryNaming(dp.noticeId(), dp.currentName()));
            return;
        }
        String id = DesktopInputSupport.noticeIdOf(notice);
        if (!id.isEmpty()) {
            dispatchApplied(session, new GameCommand.AcknowledgeNotice(id));
        }
    }

    private static void placeShieldInCurrentViewport(DesktopApplication app, PlaySession session) {
        int scrollX = app.uiState().surfaceScrollX();
        int scrollY = app.uiState().surfaceScrollY();
        for (int dy = 0; dy <= 9 - 2; dy++) {
            for (int dx = 0; dx <= 14 - 4; dx++) {
                int col = scrollX + dx + 1;
                int row = scrollY + dy + 1;
                if (overlapsExistingFacility(active(session), col, row, 4, 2)) {
                    continue;
                }
                clickScene(app, 93 + (dx * 16) + 8, 53 + (dy * 16) + 8);
                if (active(session).economy().facilities().stream()
                        .anyMatch(f -> HOME.equals(f.bodyId()) && "energy-shield".equals(f.typeId()))) {
                    return;
                }
            }
        }
        throw new AssertionError("No clear buildable 4x2 terrain slot found in current viewport");
    }

    private static boolean overlapsExistingFacility(CampaignView.Active active, int col, int row, int cols, int rows) {
        for (FacilityView fac : active.economy().facilities()) {
            if (!HOME.equals(fac.bodyId())) {
                continue;
            }
            var fp = SurfaceBuildingTiles.forFacility(fac.typeId());
            if (col < fac.column() + fp.columns()
                    && col + cols > fac.column()
                    && row < fac.row() + fp.rows()
                    && row + rows > fac.row()) {
                return true;
            }
        }
        return false;
    }

    private static List<String> splitMessageLine(DesktopApplication app, AdmittedMediaSet admitted, int oneBasedLine) {
        List<String> lines = app.mediaRoles().readTextLines(admitted, TextTableAsset.MESSAGES);
        return DesktopModalRenderer.splitModalLines(lines.get(oneBasedLine - 1));
    }

    private static void assertNoticeModalLinesDrawn(
            IndexedCanvas canvas, CharsetGlyphSheet charset, List<String> expectedLines) {
        int lineCount = Math.min(DesktopModalRenderer.MODAL_MAX_LINES, expectedLines.size());
        var clamped = new ArrayList<String>(lineCount);
        int maxW = 1;
        for (int i = 0; i < lineCount; i++) {
            String line = expectedLines.get(i);
            String trimmed = line.length() > DesktopModalRenderer.MODAL_LINE_MAX_CHARS
                    ? line.substring(0, DesktopModalRenderer.MODAL_LINE_MAX_CHARS)
                    : line;
            clamped.add(trimmed);
            maxW = Math.max(maxW, trimmed.length());
        }
        int height = clamped.size() * 9;
        int x0 = 160 - ((maxW * 6) / 2);
        int y0 = 124 - (height / 2);
        for (int i = 0; i < clamped.size(); i++) {
            if (!clamped.get(i).isBlank()) {
                assertTextDrawn(canvas, charset, x0, y0 + 1 + (i * 9), maxW, clamped.get(i), 0xF9);
            }
        }
    }

    private static int countNonFillPixels(IndexedCanvas canvas, int x0, int y0, int w, int h, int backgroundColour) {
        int count = 0;
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                if (canvas.pixelAt(x0 + dx, y0 + dy) != backgroundColour) {
                    count++;
                }
            }
        }
        return count;
    }

    private static int inventionSlotIndex(CampaignView.Active active, String inventionId) {
        List<ResearchProjectView> projects = active.economy().research().projects();
        for (int i = 0; i < projects.size(); i++) {
            if (inventionId.equals(projects.get(i).inventionId())) {
                return i;
            }
        }
        throw new AssertionError("Missing invention project: " + inventionId);
    }

    private static FleetSlotRowView findFleetSlot(PlayerFleetView fleet, int row, int slotIndex) {
        return fleet.slots().stream()
                .filter(s -> s.row() == row && s.slotIndex() == slotIndex)
                .findFirst()
                .orElseThrow();
    }

    private static PlayerFleetView findFleet(CampaignView.Active active, String fleetId) {
        return active.economy().fleets().playerFleets().stream()
                .filter(f -> fleetId.equals(f.id()))
                .findFirst()
                .orElseThrow();
    }

    private static ResearchProjectView findProject(CampaignView.Active active, String inventionId) {
        return active.economy().research().projects().stream()
                .filter(p -> inventionId.equals(p.inventionId()))
                .findFirst()
                .orElseThrow();
    }

    private static KnownBodyView findKnownBody(CampaignView.Active active, String bodyId) {
        return active.knownBodies().stream()
                .filter(b -> bodyId.equals(b.bodyId()))
                .findFirst()
                .orElseThrow();
    }

    private static FactionRelation factionRelation(CampaignView.Active active, String factionId) {
        return active.economy().diplomacy().contactedFactions().stream()
                .filter(f -> factionId.equals(f.factionId()))
                .findFirst()
                .map(DiplomacyView.ContactedFactionView::relation)
                .orElse(FactionRelation.UNCONTACTED);
    }

    private static String systemOfBody(String bodyId) {
        int dot = bodyId.indexOf('.');
        return dot >= 0 ? bodyId.substring(0, dot) : bodyId;
    }

    private static int toolbarSlotX(int oneBasedSlot) {
        return ((oneBasedSlot - 1) * 48) + 20;
    }

    private static void clickScene(DesktopApplication app, int sx, int sy) {
        var vp = new SceneViewport(320, 200, 1280, 800).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1280, 800);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, vp.x(), vp.y(), 1280, 800);
        app.processPointerObservation(0, vp.x(), vp.y(), 1280, 800);
    }

    private static void hoverScene(DesktopApplication app, int sx, int sy) {
        var vp = new SceneViewport(320, 200, 1280, 800).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1280, 800);
    }

    private static void clickOrbitingPlanet(DesktopApplication app, PlaySession session, String bodyId) {
        for (var placement : StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                session.catalogue(), active(session), app.uiState().survey())) {
            if (bodyId.equals(placement.bodyId())) {
                int cx = placement.x() + (placement.size() / 2);
                int cy = placement.y() + (placement.size() / 2);
                clickScene(app, cx, cy);
                return;
            }
        }
        throw new AssertionError("Missing orbiting body placement: " + bodyId);
    }

    private static void assertRectDiffersFromReference(
            IndexedCanvas actual,
            IndexedPicture reference,
            int x,
            int y,
            int w,
            int h,
            int refOffsetX,
            int refOffsetY,
            int paletteOffset,
            int minChangedPixels) {
        int diff = 0;
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                int refPx = (reference.indexAt(x + dx - refOffsetX, y + dy - refOffsetY) + paletteOffset) & 0xFF;
                if (actual.pixelAt(x + dx, y + dy) != refPx) {
                    diff++;
                }
            }
        }
        assertThat(diff).isGreaterThanOrEqualTo(minChangedPixels);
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

    private static void assertKeyedSpriteMatches(
            IndexedCanvas actual,
            IndexedPicture pic,
            int srcX,
            int srcY,
            int w,
            int h,
            int dstX,
            int dstY,
            int paletteOffset,
            int keyOffset) {
        int drawnPixels = 0;
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                int raw = pic.indexAt(srcX + dx, srcY + dy);
                if (raw != 0) {
                    int expected = (raw + paletteOffset) & 0xFF;
                    if (expected != keyOffset) {
                        assertThat(actual.pixelAt(dstX + dx, dstY + dy))
                                .as("Keyed sprite pixel mismatch at (%d,%d)", dstX + dx, dstY + dy)
                                .isEqualTo(expected);
                        drawnPixels++;
                    }
                }
            }
        }
        assertThat(drawnPixels).isGreaterThan(100);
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
                            .as("Text pixel mismatch at (%d,%d) for '%s'", x + dx, y + dy, text)
                            .isEqualTo(refPx);
                    glyphPixels++;
                }
            }
        }
        assertThat(glyphPixels)
                .as("Expected non-empty glyph pixels for '%s'", text)
                .isPositive();
    }

    private static boolean isTextDrawnAtAnyRow(
            IndexedCanvas actual,
            CharsetGlyphSheet charset,
            int x,
            int y0,
            int rowStride,
            int rowCount,
            int widthChars,
            String text,
            int colour) {
        for (int row = 0; row < rowCount; row++) {
            int y = y0 + (row * rowStride);
            var ref = new IndexedCanvas();
            ref.fillRect(x, y, widthChars * 6, 8, 0x00);
            CharsetBlitter.drawText6x8(ref, charset, x, y, widthChars, text, colour);
            boolean allMatch = true;
            int glyphPixels = 0;
            for (int dy = 0; dy < 8 && (y + dy) < IndexedCanvas.HEIGHT && allMatch; dy++) {
                for (int dx = 0; dx < widthChars * 6 && (x + dx) < IndexedCanvas.WIDTH; dx++) {
                    int refPx = ref.pixelAt(x + dx, y + dy);
                    if (refPx != 0x00) {
                        glyphPixels++;
                        if (actual.pixelAt(x + dx, y + dy) != refPx) {
                            allMatch = false;
                            break;
                        }
                    }
                }
            }
            if (glyphPixels > 0 && allMatch) {
                return true;
            }
        }
        return false;
    }

    private static void verifyIdleFrameReuseOnDraw(DesktopApplication app, int drawCount) {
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
            app.resize(1280, 800);

            var parked = new SceneViewport(320, 200, 1280, 800).sceneToViewport(0.5, 199.5);
            state.cursorX = parked.x();
            state.cursorY = parked.y();
            state.rawDeltaSeconds = (float) PresentationClock.FIXED_STEP_SECONDS;
            app.draw();
            long presentsAfterFirstDraw = app.presenter().fullPresents();
            long cachedAfterFirstDraw = app.presenter().cachedPresents();

            for (int i = 0; i < drawCount; i++) {
                app.draw();
            }
            assertThat(app.presenter().fullPresents()).isEqualTo(presentsAfterFirstDraw);
            assertThat(app.presenter().cachedPresents()).isEqualTo(cachedAfterFirstDraw + drawCount);
        } finally {
            Gdx.graphics = prevGraphics;
            Gdx.input = prevInput;
            Gdx.app = prevApp;
            Gdx.gl = prevGl;
        }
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
        dispatchApplied(session, new GameCommand.OpenNewGameSetup());
        dispatchApplied(session, new GameCommand.AdvanceFromNewGameSetup());
        dispatchApplied(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        clickScene(app, 160, 100);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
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

    private static final class StubGdxState {
        double cursorX;
        double cursorY;
        float rawDeltaSeconds;
    }

    private static Graphics createGraphicsStub(StubGdxState state) {
        var monitor = new Graphics.Monitor(0, 0, "Wayland-Test") {};
        return (Graphics) Proxy.newProxyInstance(
                RigelToEarthDesktopUiTest.class.getClassLoader(),
                new Class<?>[] {Graphics.class},
                (_, method, _) -> switch (method.getName()) {
                    case "getWidth" -> 1280;
                    case "getHeight" -> 800;
                    case "getBackBufferWidth" -> 1280;
                    case "getBackBufferHeight" -> 800;
                    case "getRawDeltaTime", "getDeltaTime" -> state.rawDeltaSeconds;
                    case "getMonitors" -> new Graphics.Monitor[] {monitor};
                    case "getDisplayMode" -> new Graphics.DisplayMode(1920, 1080, 60, 32) {};
                    default -> defaultPrimitiveValue(method.getReturnType());
                });
    }

    private static Input createInputStub(StubGdxState state) {
        return (Input) Proxy.newProxyInstance(
                RigelToEarthDesktopUiTest.class.getClassLoader(),
                new Class<?>[] {Input.class},
                (_, method, _) -> switch (method.getName()) {
                    case "getX" -> (int) Math.round(state.cursorX);
                    case "getY" -> (int) Math.round(state.cursorY);
                    case "isButtonPressed", "isKeyPressed", "isKeyJustPressed" -> false;
                    default -> defaultPrimitiveValue(method.getReturnType());
                });
    }

    private static Application createAppStub() {
        return (Application) Proxy.newProxyInstance(
                RigelToEarthDesktopUiTest.class.getClassLoader(),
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
        public void writeSamples(short[] samples, int offset, int numSamples) {
            try {
                Thread.sleep(10L);
            } catch (InterruptedException _) {
                Thread.currentThread().interrupt();
            }
        }

        @Override
        public void writeSamples(float[] samples, int offset, int numSamples) {
            try {
                Thread.sleep(10L);
            } catch (InterruptedException _) {
                Thread.currentThread().interrupt();
            }
        }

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
