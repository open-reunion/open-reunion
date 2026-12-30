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
import org.openreunion.media.admission.AdmittedMember;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.media.asset.CombatPictureAsset;
import org.openreunion.media.asset.DiplomacyScenePictureAsset;
import org.openreunion.media.asset.PlanetPictureAsset;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.HeroId;
import org.openreunion.model.ResearchKnowledge;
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
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.GroundCombatView.GroundCombatResultView;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.session.projection.SpaceCombatView.SpaceCombatResultView;
import org.openreunion.testing.CampaignSnapshotFixture;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.testing.bundled.BundledCampaignFixtures;
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.input.PointerButtons;

/**
 * Tier 1 desktop UI verification for League Resolution across Floppy and Official English CD: {@code playable-complete}
 * revision {@code 2} ({@code PICS/PIC5.PIC}), final League conquest {@code FACTION_ELIMINATED -> StoryMessageLine 32 ->
 * Scene 5 (PIC5.PIC + ATV4.SPD / GRWAR/ATV4.PIC)}, modal contrast and deferred save flush, Stage-6 Rigel reveal
 * ({@code PLANETS/NAPR7.PIC} with 0 planets and Main Computer exclusion), Cruiser Research ({@code Developed}) and
 * Info-Buy ({@code VECTORS/V33.VEC}, Space Station prerequisite), living allied Undorling preservation at
 * {@code lyrae.p3}, disk reload, and hostile-survivor blocked counterexample.
 */
class LeagueResolutionDesktopUiTest {
    private static final String ORIONIS_3 = "orionis.p3";
    private static final String LYRAE_3 = "lyrae.p3";
    private static final String LYRAE_5 = "lyrae.p5";
    private static final String LYRAE_7 = "lyrae.p7";
    private static final String RIGEL_2 = "rigel.p2";
    private static final String PIC5_SHA256 = "dc44ed8e3e50db6966ec52cb4819b97b6bfafb024a3f7f50a8cddb534ce673e8";

    private static final int TOOLBAR_Y = 16;
    private static final int TOOLBAR_PAGE_TOGGLE_X = 304;
    private static final int TAB_SYSTEM_X = 288;
    private static final int TAB_LYRAE_Y = 153;
    private static final int TAB_RIGEL_Y = 172;
    private static final int ZOOMED_FLEET_TAB1_X = 273;
    private static final int ZOOMED_FLEET_TAB1_Y = 58;
    private static final int DISK_ROW_X = 60;
    private static final int DISK_ROW_2_Y = 71;
    private static final long TEST_SEED = 13_421L;

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "Desktop UI admits PIC5.PIC under the complete manifest rev 2, transitions line 32 -> Scene 5 -> Stage 6 Rigel/Cruiser across Floppy and CD, and blocks resolution with hostile survivor")
    void leagueResolutionScene5Stage6RigelCruiserAndBlockedControlAcrossEditions(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        MediaRecipe loaded = MediaManifestLoader.loadDefault();
        assertThat(DesktopLauncher.loadProductionRecipe()).isEqualTo(loaded);
        assertThat(loaded.recipeRevision()).isEqualTo(2);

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
            AdmittedMember pic5Spec = admitted.findMember("PICS/PIC5.PIC").orElseThrow();
            assertThat(pic5Spec.sizeBytes()).isEqualTo(47_054L);
            assertThat(pic5Spec.sha256()).isEqualTo(PIC5_SHA256);

            IndexedCanvas canvas = app.presenter().canvas();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);
            VgaDac dac = app.presenter().dac();

            // Capture pristine new-game baseline in slot 3 so subsequent scenarios reset without stale Stage-6 state.
            dispatchApplied(session, new GameCommand.OpenCampaignDisk());
            dispatchApplied(session, new GameCommand.RequestSave(3, "league-fresh-baseline"));

            // 1. Arm Stage-5 pre-assault save (Druedians & Hirachi defeated, Undorlings allied at lyrae.p3, Lisonians
            // holding lyrae.p7) and drive space + ground assault through GRVICT win with deferred manual save.
            armLeagueResolutionSave(session, storage, catalogue, false);
            conquerLyrae7ToGroundVictory(app, session, true);

            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            IndexedPicture grvict = app.mediaRoles().readIndexedPicture(admitted, CombatPictureAsset.GRVICT);
            assertPictureRegionMatches(canvas, grvict, 0, 0, 70, 50, 0, 49, 0x40);
            GroundCombatResultView uiWin =
                    active(session).economy().groundCombat().result();
            assertThat(uiWin.playerWon()).isTrue();
            for (int c = 1; c <= 4; c++) {
                String pText =
                        String.format(Locale.ROOT, "%4d", uiWin.playerLosses().get(c - 1));
                String hText =
                        String.format(Locale.ROOT, "%4d", uiWin.hostileLosses().get(c - 1));
                assertTextDrawn(canvas, charset, 0x57, (c * 9) + 0x4F, 4, pText, 0xF9);
                assertTextDrawn(canvas, charset, 0x57, (c * 9) + 0x86, 4, hText, 0xF9);
            }
            verifyIdleFrameReuseOnDraw(app, 10);
            assertThat(session.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);
            assertPreSettlementStateIntact(session);

            // 2. [65] END BATTLE -> endbattl + attentio -> FACTION_ELIMINATED (deferred save held, Stage 5 intact).
            app.audioController().clearSfxHistoryForTesting();
            clickToolbarSlot(app, 1); // CMD_END_BATTLE [65]
            assertThat(app.audioController().sfxHistoryForTesting()).contains("endbattl", "attentio");
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
            assertThat(active(session).pendingNotice())
                    .isInstanceOfSatisfying(
                            PendingNoticeView.CampaignAlert.class,
                            alert -> assertThat(alert.kind()).isEqualTo("FACTION_ELIMINATED"));
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            assertThat(dac.luma(0xFA) - dac.luma(0x02)).isGreaterThanOrEqualTo(40);
            assertThat(dac.luma(0xFA) - dac.luma(0xF9)).isGreaterThanOrEqualTo(40);
            assertThat(session.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);
            assertPreSettlementStateIntact(session);

            // 3. ACK FACTION_ELIMINATED -> StoryMessageLine 32 modal: verify decoded MESSAGE.TXT, contrast >= 40, modal
            // lockout still holds Stage 5 / Rigel -1 / Cruiser UNKNOWN / deferred save.
            clickScene(app, 160, 120);
            assertThat(active(session).pendingNotice())
                    .isInstanceOfSatisfying(
                            PendingNoticeView.StoryMessageLine.class,
                            sm -> assertThat(sm.lineNumber()).isEqualTo(32));
            List<String> line32Modal = DesktopModalRenderer.formatNoticeModalLines(
                    app.mediaRoles(),
                    admitted,
                    catalogue,
                    active(session),
                    active(session).pendingNotice());
            assertThat(line32Modal).isNotEmpty();
            assertThat(String.join(" ", line32Modal)).doesNotContain("Story message", "Message line ");

            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            String firstNonBlank = line32Modal.stream()
                    .filter(line -> !line.isBlank())
                    .findFirst()
                    .orElseThrow();
            int maxW = line32Modal.stream().mapToInt(String::length).max().orElse(1);
            int yIdx = line32Modal.indexOf(firstNonBlank);
            int modalX0 = 160 - ((maxW * 6) / 2);
            int modalY0 = 124 - ((line32Modal.size() * 9) / 2);
            assertTextDrawn(canvas, charset, modalX0, modalY0 + 1 + (yIdx * 9), maxW, firstNonBlank, 0xF9);
            assertThat(dac.luma(0xFA) - dac.luma(0x02)).isGreaterThanOrEqualTo(40);
            assertThat(dac.luma(0xFA) - dac.luma(0xF9)).isGreaterThanOrEqualTo(40);
            assertThat(session.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);
            assertPreSettlementStateIntact(session);

            // Modal lockout blocks escape while StoryMessageLine 32 awaits confirmation.
            app.processKeyDown(Input.Keys.ESCAPE, false);
            assertThat(active(session).pendingNotice()).isInstanceOf(PendingNoticeView.StoryMessageLine.class);
            assertPreSettlementStateIntact(session);

            // 4. ACK line 32 -> EnterAlienScene 5 (PIC5.PIC full 320x200 with bottom-left cursor cutout, ATV4.SPD +
            // GRWAR/ATV4.PIC under FM toggle, diskSyncTrackState 3, 0-frame idle GL cache reuse, deferred save held).
            clickScene(app, 160, 120);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_SCENE);
            assertThat(active(session).economy().diplomacy().activeAlienScene()).isEqualTo(5);
            assertThat(active(session).storyGrade()).isEqualTo(6);
            assertThat(active(session).economy().starMap().systemKnowledge().get("rigel"))
                    .isEqualTo(SystemKnowledge.DISCOVERED);
            assertThat(findProject(active(session), "cruiser").knowledge()).isEqualTo(ResearchKnowledge.DONE);
            assertThat(session.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);

            assertThat(app.audioController().activeMusicPath()).isEqualTo("ANIM/ATV4.SPD");
            assertThat(app.audioController().diskSyncTrackState()).isEqualTo(3);
            assertThat(app.audioController().switchMusicFormat(admitted, MusicFormat.FM))
                    .isTrue();
            assertThat(app.audioController().activeMusicPath()).isEqualTo("GRWAR/ATV4.PIC");
            assertThat(app.audioController().switchMusicFormat(admitted, MusicFormat.MOD))
                    .isTrue();
            assertThat(app.audioController().activeMusicPath()).isEqualTo("ANIM/ATV4.SPD");

            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            IndexedPicture pic5 = app.mediaRoles().readIndexedPicture(admitted, DiplomacyScenePictureAsset.PIC5);
            assertPictureRegionMatches(canvas, pic5, 0, 0, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT - 1, 0, 0, 0x40);
            assertPictureRegionMatches(
                    canvas, pic5, 16, IndexedCanvas.HEIGHT - 1, IndexedCanvas.WIDTH - 16, 1, 16, 199, 0x40);
            hoverScene(app, 0, 0);
            app.renderCpuFrameForTesting();
            assertPictureRegionMatches(canvas, pic5, 0, IndexedCanvas.HEIGHT - 1, 16, 1, 0, 199, 0x40);
            verifyIdleFrameReuseOnDraw(app, 10);

            // 5. Pointer dismissal on Scene 5 -> COMMAND_ROOM, flushes deferred manual save slot 2, Stage 6 settled.
            clickScene(app, 160, 100);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(session.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Written.class);
            assertThat(active(session).storyGrade()).isEqualTo(6);
            assertThat(active(session).economy().diplomacy().contactedFactions())
                    .noneMatch(f -> "lisonian".equals(f.factionId())
                            || "druedian".equals(f.factionId())
                            || "hirachi".equals(f.factionId()))
                    .anySatisfy(f -> {
                        assertThat(f.factionId()).isEqualTo("undorling");
                        assertThat(f.relation()).isEqualTo(FactionRelation.ALLIED);
                    });

            // 6. Verify Rigel Star Map tab 7 renders NAPR7 sun with 0 planets, Main Computer hides Rigel, and Lyrae 3
            // retains allied Undorling insignia.
            app.processKeyDown(Input.Keys.F3, false);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
            clickScene(app, TAB_SYSTEM_X, TAB_RIGEL_Y);
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().survey().starMapSystemId()).isEqualTo("rigel");
            assertThat(StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                            catalogue, active(session), app.uiState().survey()))
                    .isEmpty();
            IndexedPicture napr7 = app.mediaRoles().readIndexedPicture(admitted, PlanetPictureAsset.starSystem(7));
            assertKeyedSpriteMatches(canvas, napr7, 0, 1, 64, 64, 128, 92, 0x80, 0x80);

            // Inspect Lyrae 3 insignia (Undorling homeworld still owned and visible on Planet Info).
            clickScene(app, TAB_SYSTEM_X, TAB_LYRAE_Y);
            dispatchApplied(session, new GameCommand.SelectBody(LYRAE_3));
            dispatchApplied(session, new GameCommand.OpenColonyInfo());
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            BodyEconomyView lyrae3Body = active(session).economy().body(LYRAE_3).orElseThrow();
            assertThat(lyrae3Body.ownedByPlayer()).isFalse();
            assertThat(lyrae3Body.visibleOwnerOrdinal()).isEqualTo(8);
            IndexedPicture undorlingFaj =
                    app.mediaRoles().readIndexedPicture(admitted, PlanetPictureAsset.speciesIcon(8));
            assertPictureRegionMatches(canvas, undorlingFaj, 2, 2, 53, 43, 2, 51, 0x70);

            // Main Computer omits unrevealed Rigel rows while keeping known Lyrae/Orionis colonies.
            dispatchApplied(session, new GameCommand.OpenMainComputer());
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            assertThat(active(session).economy().mainComputer().rows())
                    .isNotEmpty()
                    .noneMatch(r -> r.bodyId().startsWith("rigel."))
                    .anyMatch(r -> r.bodyId().equals(LYRAE_7));

            // 7. Research displays Cruiser as Developed; Info-Buy renders Cruiser V33 wireframe, Stores 0, and requires
            // Space Station stock before opening buy editor.
            dispatchApplied(session, new GameCommand.OpenResearch());
            int cruiserIdx =
                    findProjectIndex(active(session).economy().research().projects(), "cruiser");
            clickScene(app, ((cruiserIdx % 5) * 32) + 15, ((cruiserIdx / 5) * 16) + 53 + 7);
            assertThat(app.uiState().survey().researchSelectedSlot()).isEqualTo(cruiserIdx + 1);
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            assertTextDrawn(canvas, charset, 200, 88, 16, "Cruiser", 0xF9);
            assertTextDrawn(canvas, charset, 190, 100, 18, "Developed", 0xF9);

            dispatchApplied(session, new GameCommand.OpenInfoBuy());
            hoverScene(app, 0, 199);
            selectInfoBuyRecipe(app, session, "cruiser");
            app.renderCpuFrameForTesting();
            IndexedPicture infoPic = app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.INFO);
            assertRectDiffersFromReference(canvas, infoPic, 6, 55, 114, 115, 0, 49, 0x40, 20);
            assertTextDrawn(canvas, charset, 136, 59, 29, "Cruiser", 0xF4);
            assertTextDrawn(canvas, charset, 14, 189, 7, "Stores:", 0xF9);
            assertTextDrawn(canvas, charset, 100, 189, 10, "0", 0xFC);
            clickToolbarSlot(app, 3); // CMD_BUY_ITEM [18] blocked without Space Station
            assertThat(active(session).economy().manufacturing().editor())
                    .isInstanceOf(ActiveManufacturingEditorView.None.class);
            assertThat(app.uiState().localModal()).isNotNull();
            clickScene(app, 160, 120);
            assertThat(app.uiState().localModal()).isNull();

            // 8. Disk row 2 load restores settled Stage 6, Rigel knowledge 0, Cruiser DONE, and living Undorling ally.
            app.processKeyDown(Input.Keys.ESCAPE, false);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            clickCommandRoomToolbarSlot(app, 1, 4); // CMD_DISK_OPERATIONS [1] on page 2 slot 4
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            clickScene(app, DISK_ROW_X, DISK_ROW_2_Y);
            assertThat(app.uiState().diskSelectedSlot()).isEqualTo(2);
            clickToolbarSlot(app, 2); // CMD_LOAD [47]
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(active(session).storyGrade()).isEqualTo(6);
            assertThat(active(session).economy().starMap().systemKnowledge().get("rigel"))
                    .isEqualTo(SystemKnowledge.DISCOVERED);
            assertThat(findProject(active(session), "cruiser").knowledge()).isEqualTo(ResearchKnowledge.DONE);
            assertThat(active(session).economy().diplomacy().contactedFactions())
                    .anyMatch(f -> "undorling".equals(f.factionId()) && f.relation() == FactionRelation.ALLIED);

            // 9. Verify Space key dismissal works cleanly on Scene 5 as well as pointer click.
            armLeagueResolutionSave(session, storage, catalogue, false);
            conquerLyrae7ToGroundVictory(app, session, false);
            clickToolbarSlot(app, 1); // [65] -> FACTION_ELIMINATED
            clickScene(app, 160, 120); // ACK FACTION_ELIMINATED -> StoryMessageLine 32
            clickScene(app, 160, 120); // ACK StoryMessageLine 32 -> Scene 5
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_SCENE);
            assertThat(active(session).economy().diplomacy().activeAlienScene()).isEqualTo(5);
            app.processKeyDown(Input.Keys.SPACE, false);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(active(session).storyGrade()).isEqualTo(6);

            // 10. Hostile-survivor control: with Druedians alive and hostile at orionis.p3, conquering lyrae.p7 emits
            // FACTION_ELIMINATED only (no line 32, no Scene 5, Stage 5 preserved, Rigel -1, Cruiser UNKNOWN).
            armLeagueResolutionSave(session, storage, catalogue, true);
            conquerLyrae7ToGroundVictory(app, session, false);
            clickToolbarSlot(app, 1); // [65] -> FACTION_ELIMINATED
            assertThat(active(session).pendingNotice())
                    .isInstanceOfSatisfying(
                            PendingNoticeView.CampaignAlert.class,
                            alert -> assertThat(alert.kind()).isEqualTo("FACTION_ELIMINATED"));
            clickScene(app, 160, 120); // ACK FACTION_ELIMINATED -> STAR_MAP directly
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
            assertThat(active(session).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
            assertPreSettlementStateIntact(session);
            assertThat(active(session).economy().diplomacy().contactedFactions())
                    .noneMatch(f -> "lisonian".equals(f.factionId()))
                    .anyMatch(f -> "druedian".equals(f.factionId()) && f.relation() == FactionRelation.HOSTILE);
        } finally {
            app.dispose();
        }
    }

    private static void conquerLyrae7ToGroundVictory(
            DesktopApplication app, PlaySession session, boolean queueDeferredSlot2Save) {
        app.processKeyDown(Input.Keys.F3, false);
        hoverScene(app, 0, 199);
        if (!app.uiState().survey().starMapZoomedBodyId().isEmpty()) {
            clickToolbarSlot(app, 2); // CMD_ZOOM_OUT [33]
        }
        clickScene(app, TAB_SYSTEM_X, TAB_LYRAE_Y);
        assertThat(app.uiState().survey().starMapSystemId()).isEqualTo("lyrae");
        clickOrbitingPlanet(app, session, LYRAE_7);
        assertThat(app.uiState().survey().starMapZoomedBodyId()).isEqualTo(LYRAE_7);
        clickScene(app, ZOOMED_FLEET_TAB1_X, ZOOMED_FLEET_TAB1_Y);
        app.renderCpuFrameForTesting();

        clickToolbarSlot(app, 4); // CMD_GROUND_WAR [71]
        for (int tick = 0;
                tick < 2_500 && session.projection().activeScreen() == NavigationScreen.SPACE_COMBAT;
                tick++) {
            app.stepAnimationFrameForTesting();
        }
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
        SpaceCombatResultView spWin = active(session).economy().spaceCombat().result();
        assertThat(spWin.playerWon()).isTrue();
        assertThat(spWin.groundHandoff()).isTrue();

        clickToolbarSlot(app, 1); // CMD_END_BATTLE [65] -> GROUND_ASSIGNMENT
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);

        if (queueDeferredSlot2Save) {
            CommandOutcome deferredReq = dispatchApplied(session, new GameCommand.RequestSave(2, "stage6-deferred"));
            assertThat(deferredReq.projection().saveRequestStatus()).isInstanceOf(SaveRequestStatus.Deferred.class);
        }

        clickToolbarSlot(app, 1); // CMD_OK_ATTACK [11]
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_COMBAT);
        if (active(session).economy().groundCombat().pendingEncounter().paused()) {
            dispatchApplied(session, new GameCommand.ToggleGroundCombatPause(false));
        }
        for (int tick = 0;
                tick < 2_500 && session.projection().activeScreen() == NavigationScreen.GROUND_COMBAT;
                tick++) {
            app.stepAnimationFrameForTesting();
        }
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_COMBAT_RESULT);
    }

    private static void assertPreSettlementStateIntact(PlaySession session) {
        assertThat(active(session).storyGrade()).isEqualTo(5);
        assertThat(active(session).economy().starMap().systemKnowledge().get("rigel"))
                .isEqualTo(SystemKnowledge.HIDDEN);
        assertThat(findProject(active(session), "cruiser").knowledge()).isEqualTo(ResearchKnowledge.UNKNOWN);
        assertThat(active(session).economy().diplomacy().contactedFactions())
                .anySatisfy(f -> assertThat(f.factionId()).isEqualTo("undorling"));
    }

    private static void armLeagueResolutionSave(
            PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue, boolean druedianHostileSurvivor) {
        if (session.projection().activeScreen() != NavigationScreen.CAMPAIGN_DISK) {
            dispatchApplied(session, new GameCommand.OpenCampaignDisk());
        }
        dispatchApplied(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(3)));
        BundledCampaignFixtures.mutateAndReloadSlot1(
                session,
                storage,
                catalogue,
                druedianHostileSurvivor ? "ui-league-blocked" : "ui-league-resolve",
                fx -> {
                    fx.credits(900_000L)
                            .storyGrade(5)
                            .editStoryClocks(sc -> sc.toBuilder()
                                    .jaanosianMeeting1Done(true)
                                    .jaanosianMeeting2Done(true)
                                    .jaanosianSosDone(true)
                                    .jaanosianFallDone(true)
                                    .morgrulAttack1Done(true)
                                    .morgrulAttack2Done(true)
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
                                    "plasma-gun",
                                    "spy-satellite"))
                            .setSystemKnowledge("amnesty", SystemKnowledge.EXPLORED)
                            .setSystemKnowledge("phoenix", SystemKnowledge.EXPLORED)
                            .setSystemKnowledge("mirach", SystemKnowledge.EXPLORED)
                            .setSystemKnowledge("antares", SystemKnowledge.EXPLORED)
                            .setSystemKnowledge("orionis", SystemKnowledge.EXPLORED)
                            .setSystemKnowledge("lyrae", SystemKnowledge.EXPLORED)
                            .setSystemKnowledge("rigel", SystemKnowledge.HIDDEN)
                            .markBodyKnown(ORIONIS_3, 60)
                            .markBodyKnown(LYRAE_3, 60)
                            .markBodyKnown(LYRAE_5, 60)
                            .markBodyKnown(LYRAE_7, 60)
                            .removeHoldingsInSystem("antares");
                    if (druedianHostileSurvivor) {
                        fx.setForeignHolding(ORIONIS_3, "druedian", true);
                    } else {
                        fx.setPlayerHolding(ORIONIS_3, false);
                    }
                    for (String body : List.of(
                            LYRAE_5, "orionis.p1.m2", "orionis.p2", "orionis.p2.m1", "lyrae.p3.m1", "lyrae.p5.m3")) {
                        fx.setPlayerHolding(body, false);
                    }
                    fx.setForeignHolding(LYRAE_3, "undorling", true)
                            .setForeignHolding("lyrae.p4", "undorling", false)
                            .setForeignHolding(LYRAE_7, "lisonian", true)
                            .setForeignHolding(RIGEL_2, "syonian", true)
                            .clearColoniesInSystem("antares")
                            .removeDeploymentsInSystem("antares")
                            .setFactionRelation("eran", "", true, FactionRelation.ALLIED)
                            .setFactionRelation("undorling", LYRAE_3, true, FactionRelation.ALLIED)
                            .setFactionRelation("lisonian", LYRAE_7, true, FactionRelation.HOSTILE)
                            .setFactionRelation("hirachi", "", false, FactionRelation.ELIMINATED);
                    if (druedianHostileSurvivor) {
                        fx.setFactionRelation("druedian", ORIONIS_3, true, FactionRelation.HOSTILE);
                    } else {
                        fx.setFactionRelation("druedian", "", false, FactionRelation.ELIMINATED);
                    }
                    fx.retainGarrisonsOnlyForForeignHoldings()
                            .upsertGarrison(
                                    LYRAE_7,
                                    Map.of(
                                            UnitClass.STARFIGHTER, 1,
                                            UnitClass.TROOPER, 3,
                                            UnitClass.BATTLE_TANK, 1))
                            .removeForeignForcesInSystem("antares")
                            .removeForeignForcesForFaction("hirachi");
                    if (druedianHostileSurvivor) {
                        fx.removeForeignForcesForFactionExceptAt("druedian", ORIONIS_3);
                    } else {
                        fx.removeForeignForcesForFaction("druedian");
                    }
                    fx.removeForeignForcesForFactionExceptAt("lisonian", LYRAE_7)
                            .removeForeignForcesForFactionExceptAt("undorling", LYRAE_3)
                            .upsertForeignForce(
                                    "1",
                                    "lisonian",
                                    LYRAE_7,
                                    ForeignForceMission.ASSAULT,
                                    ForeignForceActivity.STATIONED,
                                    Map.of(UnitClass.TROOPER, 2))
                            .setForeignForcesActivityAt(LYRAE_3, ForeignForceActivity.STATIONED);
                    // Preserve original mission=ASSAULT on surviving undorling forces at LYRAE_3
                    fx.clearPlayerFleets();
                    putCustomLeagueStrikeFleet(fx, "1", "Strike", FleetStatus.ORBITING, LYRAE_7);
                    fx.unlockAllFleetAccess(1L, "1")
                            .appointRole(StaffRole.FIGHTER, "kyle-douglas", 25)
                            .appointRole(StaffRole.PILOT, "julie-anne-roxford", 25)
                            .appointRole(StaffRole.BUILDER, "elanor-brady", 20);
                });
    }

    private static void putCustomLeagueStrikeFleet(
            CampaignSnapshotFixture fx, String id, String name, FleetStatus status, String bodyId) {
        int sf = 55;
        int d = 4;
        int tk = 40;
        int ac = 20;
        fx.upsertFleet(
                        id,
                        name,
                        FleetKind.ARMY,
                        status,
                        bodyId,
                        0,
                        0,
                        0,
                        Map.of(
                                UnitClass.STARFIGHTER, sf,
                                UnitClass.DESTROYER, d,
                                UnitClass.BATTLE_TANK, tk,
                                UnitClass.AIRCRAFT, ac))
                .upsertFleetSlotAttachments(id, UnitClass.STARFIGHTER, 0, sf * 4, sf, 0)
                .upsertFleetSlotAttachments(id, UnitClass.DESTROYER, 0, d * 2, d * 4, d)
                .upsertFleetSlotAttachments(id, UnitClass.BATTLE_TANK, tk * 3, tk, 0, 0)
                .upsertFleetSlotAttachments(id, UnitClass.AIRCRAFT, 0, ac * 4, ac, 0);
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

    private static int findProjectIndex(List<ResearchProjectView> projects, String targetId) {
        for (int i = 0; i < projects.size(); i++) {
            if (targetId.equals(projects.get(i).inventionId())) {
                return i;
            }
        }
        throw new AssertionError("Missing research project: " + targetId);
    }

    private static ResearchProjectView findProject(CampaignView.Active active, String inventionId) {
        return active.economy().research().projects().stream()
                .filter(p -> inventionId.equals(p.inventionId()))
                .findFirst()
                .orElseThrow();
    }

    private static void selectInfoBuyRecipe(DesktopApplication app, PlaySession session, String recipeId) {
        var unlocked = app.uiState().survey().availableProducts(active(session).economy());
        int targetIdx = -1;
        for (int i = 0; i < unlocked.size(); i++) {
            if (recipeId.equals(unlocked.get(i).recipeId())) {
                targetIdx = i;
                break;
            }
        }
        assertThat(targetIdx)
                .as("Expected unlocked Info-Buy recipe: %s", recipeId)
                .isGreaterThanOrEqualTo(0);
        for (int step = 0; step < 30; step++) {
            int idx = app.uiState().survey().infoBuySelectedIndex();
            if (idx == targetIdx) {
                return;
            }
            clickToolbarSlot(app, targetIdx < idx ? 5 : 6); // CMD_PROJECT_UP / CMD_PROJECT_DOWN
        }
        throw new AssertionError("Failed to select Info-Buy recipe: " + recipeId);
    }

    private static void clickToolbarSlot(DesktopApplication app, int slot1To6) {
        clickScene(app, ((slot1To6 - 1) * 48) + 20, TOOLBAR_Y);
    }

    private static void clickCommandRoomToolbarSlot(DesktopApplication app, int page0Or1, int slot1To6) {
        if (app.uiState().toolbarPage() != page0Or1) {
            clickScene(app, TOOLBAR_PAGE_TOGGLE_X, TOOLBAR_Y);
        }
        clickToolbarSlot(app, slot1To6);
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
                LeagueResolutionDesktopUiTest.class.getClassLoader(),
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
                LeagueResolutionDesktopUiTest.class.getClassLoader(),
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
                LeagueResolutionDesktopUiTest.class.getClassLoader(),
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
