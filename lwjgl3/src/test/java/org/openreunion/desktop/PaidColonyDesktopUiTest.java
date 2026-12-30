package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.badlogic.gdx.Input;
import com.badlogic.gdx.audio.AudioDevice;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.platform.NativeDirectoryChooser;
import org.openreunion.facilities.ColonyStarterCatalogue;
import org.openreunion.facilities.SurfaceTerrain;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.PlanetPictureAsset;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonisationEditorView;
import org.openreunion.session.projection.ColonisationEditorView.ColonisationSlotView;
import org.openreunion.session.projection.FacilityView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.screen.colony.ColonyScreenHotspots;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

class PaidColonyDesktopUiTest {
    private static final String HOME = "amnesty.p5";
    private static final String KLATOO = "amnesty.p2";
    private static final String BARADA = "amnesty.p2.m1";
    private static final String AMNESTY_2 = "amnesty.p3";

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "Paid colonisation toolbar icon, builder refusal modals, Screen 28 EPUL/KOLONIZ/dither/F9 fidelity, credit flash, Escape abort, ColonyFounded notice, and starter placement work identically on Floppy and CD")
    void paidColonyDesktopWorkflowToolbarModalRenderingAndFoundingAcrossBothEditions(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();

        // Part A: Exact 156,500 credits leaves 110,000 after pilot/developer/grade-1/grade-2 hires so Housing
        // (+5,000) is affordable while Nuclear Plant (+35,000) and post-William-Forbs confirm trigger hiba + flash.
        verifyBuilderRefusalsRenderingFlashAndAbort(catalogue, mediaDir, tempDir.resolve("part-a"));

        // Part B: 900,000 credits confirms Klatoo colonisation with starters 1, 3, 4, shows ColonyFounded notice modal
        // with "message" SFX, and auto-places selected starter buildings on Klatoo surface.
        verifyConfirmColonyFoundedAndStarterPlacement(catalogue, mediaDir, tempDir.resolve("part-b"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "Station Expansion improvement controls 1..4 miner station deployment, Cargo Manifest planet storage display, Pending colonisation storage, and Planet Info station label across Floppy and CD")
    void stationExpansionToolbarStorageAndPlanetInfoParityAcrossBothEditions(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();

        verifyStationMode(catalogue, mediaDir, tempDir.resolve("base-off"), false);
        verifyStationMode(catalogue, mediaDir, tempDir.resolve("exp-on"), true);
    }

    private static void verifyBuilderRefusalsRenderingFlashAndAbort(
            DefinitionCatalogue catalogue, Path mediaDir, Path workDir) throws IOException {
        ApplicationPreferences prefs = desktopPrefs(mediaDir, false);
        var prefStore = PreferencesPersistence.forFile(workDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(workDir.resolve("saves"));
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                seedForPaidColony(catalogue, 156_500L),
                prefs,
                MediaManifestLoader.loadDefault(),
                9101L,
                storage);
        var app = newEntryApp(session, prefs, prefStore);
        try {
            enterCommandRoom(app, session);

            // Prepare Trade fleet orbiting Klatoo (15,000 + 4,500 hired -> 137,000 credits remain).
            String fleetId = prepareOrbitingTradeFleet(session, KLATOO, 1);

            // Already-founded HOME must never show CMD_COLONISATION on Info or Surface.
            assertThat(dispatch(session, new GameCommand.SelectBody(HOME)).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenColonyInfo()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState())
                            .contains(ToolbarCommand.COLONISATION))
                    .isFalse();
            assertThat(dispatch(session, new GameCommand.OpenColonySurface()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState())
                            .contains(ToolbarCommand.COLONISATION))
                    .isFalse();

            // Eligible Klatoo exposes CMD_COLONISATION across COLONY_INFO, COLONY_SURFACE, and FLEET_CONTROL.
            assertThat(dispatch(session, new GameCommand.SelectBody(KLATOO)).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenColonyInfo()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState())
                            .contains(ToolbarCommand.COLONISATION))
                    .isTrue();

            // 1. No builder hired -> click CMD_COLONISATION on COLONY_INFO shows refusal modal + "hiba".
            app.renderCpuFrameForTesting();
            app.audioController().clearSfxHistoryForTesting();
            clickToolbarCommand(app, session, catalogue, ToolbarCommand.COLONISATION);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_INFO);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("hiba");
            assertThat(app.uiState().localModal()).isNotNull();
            assertThat(String.join(" ", app.uiState().localModal().lines())).contains("You have no builder hired!");
            clickScene(app, 160, 120);
            assertThat(app.uiState().localModal()).isNull();

            // 2. Grade 1 builder -> click CMD_COLONISATION on COLONY_SURFACE shows rank refusal modal + "hiba".
            assertThat(dispatch(session, new GameCommand.HireCandidate("arwen-nielson"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenColonySurface()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState())
                            .contains(ToolbarCommand.COLONISATION))
                    .isTrue();
            app.renderCpuFrameForTesting();
            app.audioController().clearSfxHistoryForTesting();
            clickToolbarCommand(app, session, catalogue, ToolbarCommand.COLONISATION);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("hiba");
            assertThat(app.uiState().localModal()).isNotNull();
            assertThat(String.join(" ", app.uiState().localModal().lines()))
                    .contains("Your builder cannot construct this colony yet.");
            clickScene(app, 160, 120);

            // 3. Grade 2 builder -> click CMD_COLONISATION from FLEET_CONTROL plays "buildcol" and opens Screen 28.
            assertThat(dispatch(session, new GameCommand.HireCandidate("elanor-brady"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            long creditsAtScreen28 = active(session).resources().credits();
            assertThat(creditsAtScreen28).isBetween(105_000L, 134_999L);
            assertThat(dispatch(session, new GameCommand.OpenFleetControl()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.SelectFleetGroup(fleetId))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState())
                            .contains(ToolbarCommand.COLONISATION))
                    .isTrue();
            app.renderCpuFrameForTesting();
            app.audioController().clearSfxHistoryForTesting();
            clickToolbarCommand(app, session, catalogue, ToolbarCommand.COLONISATION);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONISATION);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("buildcol");
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState()))
                    .isEqualTo(ColonyScreenHotspots.colonisationToolbar());

            // 4. Verify Screen 28 pixel fidelity: KOLONIZ.PIC backdrop, EPUL<tb>.PIC palette/offset 0x90, 0x40
            // chequerboard dithering on unselected slots, and F9 labels ("Sorry" on Windtrap, costs, total).
            app.renderCpuFrameForTesting();
            IndexedCanvas canvas = app.presenter().canvas();
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);
            IndexedPicture kolonizPic = app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.KOLONIZ);
            assertPictureRegionMatches(canvas, kolonizPic, 0, 0, 320, 60, 0, 49, 0x40);

            int tb = DesktopWorldTextCatalogue.describeBodySurface(catalogue, KLATOO)
                    .terrainBinding();
            IndexedPicture epulPic = app.mediaRoles().readIndexedPicture(admitted, PlanetPictureAsset.buildings(tb));
            ColonisationEditorView editor = active(session).economy().colonisationEditor();
            ColonisationSlotView nuclearSlot = slot(editor, 1);
            ColonisationSlotView windtrapSlot = slot(editor, 2);
            ColonisationSlotView housingSlot = slot(editor, 6);
            assertThat(windtrapSlot.available()).isFalse();
            assertThat(nuclearSlot.available()).isTrue();
            assertThat(housingSlot.available()).isTrue();

            ColonyStarterCatalogue.Entry nuclearEntry = ColonyStarterCatalogue.slot(1);
            ColonyStarterCatalogue.Entry windtrapEntry = ColonyStarterCatalogue.slot(2);
            ColonyStarterCatalogue.Entry housingEntry = ColonyStarterCatalogue.slot(6);
            SurfaceBuildingTiles.BuildingTiles nuclearTiles =
                    SurfaceBuildingTiles.forFacility(nuclearSlot.facilityTypeId());
            assertThat(nuclearTiles).isNotNull();
            assertChequerboardSlotPixels(canvas, epulPic, nuclearEntry, nuclearTiles, false);
            assertTextDrawn(
                    canvas,
                    charset,
                    nuclearEntry.screenX() + 2,
                    nuclearEntry.screenY() - 11,
                    5,
                    Integer.toString(nuclearSlot.cost()),
                    0xF9);
            assertTextDrawn(
                    canvas, charset, windtrapEntry.screenX() + 2, windtrapEntry.screenY() - 11, 5, "Sorry", 0xF9);
            assertTextDrawn(canvas, charset, 180, 185, 15, "Cost of colony:", 0xF9);
            assertTextDrawn(canvas, charset, 276, 185, 6, "100000", 0xF9);

            // 5. Clicking unavailable Windtrap is silent; unaffordable Nuclear Plant triggers "hiba" + credits flash;
            // affordable Housing (+5,000 -> 105,000 <= 110,000) plays "x", un-dithers sprite, and updates cost.
            for (int t = 0; t < 6; t++) {
                app.stepAnimationFrameForTesting();
            }
            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, windtrapEntry.screenX() + 8, windtrapEntry.screenY() + 8);
            assertThat(app.audioController().sfxHistoryForTesting()).isEmpty();
            assertThat(app.uiState().isCreditsFlashActive()).isFalse();

            clickScene(app, nuclearEntry.screenX() + 12, nuclearEntry.screenY() + 12);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("hiba");
            assertThat(app.uiState().isCreditsFlashActive()).isTrue();
            assertThat(active(session).economy().colonisationEditor().totalCost())
                    .isEqualTo(100_000L);

            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, housingEntry.screenX() + 8, housingEntry.screenY() + 8);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("x");
            assertThat(active(session).economy().colonisationEditor().totalCost())
                    .isEqualTo(100_000L + housingSlot.cost());
            var neutralVp = new SceneViewport(320, 200, 1280, 800).sceneToViewport(0.5, 199.5);
            app.processPointerObservation(0, neutralVp.x(), neutralVp.y(), 1280, 800);
            app.renderCpuFrameForTesting();
            SurfaceBuildingTiles.BuildingTiles housingTiles =
                    SurfaceBuildingTiles.forFacility(housingSlot.facilityTypeId());
            assertChequerboardSlotPixels(canvas, epulPic, housingEntry, housingTiles, true);
            assertTextDrawn(canvas, charset, 276, 185, 6, Long.toString(100_000L + housingSlot.cost()), 0xF9);

            // 6. Portrait/arrow hotspots 1..3 show captions on hover and stay silent no-ops on click;
            // Keyboard focus cycles targets skipping hotspots 1..3 on COLONISATION;
            // Escape dispatches CMD_ABORT ("abort").
            long quoteBeforeDeadClicks =
                    active(session).economy().colonisationEditor().totalCost();
            for (var dead : List.of(
                    java.util.Map.entry(new int[] {290, 75}, "Change people"),
                    java.util.Map.entry(new int[] {278, 110}, "Previous people"),
                    java.util.Map.entry(new int[] {302, 110}, "Next people"))) {
                var vpDead = new SceneViewport(320, 200, 1280, 800)
                        .sceneToViewport(dead.getKey()[0] + 0.5, dead.getKey()[1] + 0.5);
                app.processPointerObservation(0, vpDead.x(), vpDead.y(), 1280, 800);
                assertThat(app.uiState().hoverCaption()).isEqualTo(dead.getValue());
                app.audioController().clearSfxHistoryForTesting();
                clickScene(app, dead.getKey()[0], dead.getKey()[1]);
                assertThat(app.audioController().sfxHistoryForTesting()).isEmpty();
                assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONISATION);
                assertThat(active(session).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
                assertThat(active(session).economy().colonisationEditor().totalCost())
                        .isEqualTo(quoteBeforeDeadClicks);
                assertThat(active(session).resources().credits()).isEqualTo(creditsAtScreen28);
            }

            var visitedCaptions = new java.util.ArrayList<String>();
            for (int step = 1; step <= 8; step++) {
                app.processKeyDown(Input.Keys.TAB, false);
                assertThat(app.uiState().pointerSceneY())
                        .as("Keyboard focus must skip portrait/arrow hotspots y in [54..115] on COLONISATION")
                        .satisfies(y -> assertThat(y < 54 || y > 115).isTrue());
                visitedCaptions.add(app.uiState().hoverCaption());
            }
            assertThat(visitedCaptions).contains("Nuclear Plant", "Windtrap");
            assertThat(visitedCaptions).doesNotContain("Change people", "Previous people", "Next people");

            app.audioController().clearSfxHistoryForTesting();
            app.processKeyDown(Input.Keys.ESCAPE, false);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("abort");
            assertThat(active(session).resources().credits()).isEqualTo(creditsAtScreen28);

            // 7. Spending down below 100,000 makes CMD_OK_BUILD_IT click trigger "hiba" + credits flash on Screen 28.
            assertThat(dispatch(session, new GameCommand.HireCandidate("william-forbs"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            long creditsAfterForbs = creditsAtScreen28 - 70_000L;
            assertThat(active(session).resources().credits()).isEqualTo(creditsAfterForbs);
            assertThat(creditsAfterForbs).isLessThan(100_000L);
            clickToolbarCommand(app, session, catalogue, ToolbarCommand.COLONISATION);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONISATION);
            for (int t = 0; t < 6; t++) {
                app.stepAnimationFrameForTesting();
            }
            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, 20, 16); // Slot 1: CMD_OK_BUILD_IT
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONISATION);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("hiba");
            assertThat(app.uiState().isCreditsFlashActive()).isTrue();
            app.processKeyDown(Input.Keys.ESCAPE, false);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);
        } finally {
            app.dispose();
        }
    }

    private static void verifyConfirmColonyFoundedAndStarterPlacement(
            DefinitionCatalogue catalogue, Path mediaDir, Path workDir) throws IOException {
        ApplicationPreferences prefs = desktopPrefs(mediaDir, false);
        var prefStore = PreferencesPersistence.forFile(workDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(workDir.resolve("saves"));
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                seedForPaidColony(catalogue, 900_000L),
                prefs,
                MediaManifestLoader.loadDefault(),
                9102L,
                storage);
        var app = newEntryApp(session, prefs, prefStore);
        try {
            enterCommandRoom(app, session);
            assertThat(dispatch(session, new GameCommand.HireCandidate("elanor-brady"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.SelectBody(KLATOO)).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenColonyInfo()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            clickToolbarCommand(app, session, catalogue, ToolbarCommand.COLONISATION);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONISATION);

            // Toggle slots 1 (Nuclear Plant), 3 (Builder Plant), 4 (Mine) and confirm via CMD_OK_BUILD_IT.
            clickStarterSlot(1, app);
            clickStarterSlot(3, app);
            clickStarterSlot(4, app);
            long totalCost = active(session).economy().colonisationEditor().totalCost();
            long creditsBeforeConfirm = active(session).resources().credits();
            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, 20, 16); // CMD_OK_BUILD_IT
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("buildcol");
            assertThat(active(session).resources().credits()).isEqualTo(creditsBeforeConfirm - totalCost);
            var pendingBody = active(session).economy().body(KLATOO).orElseThrow();
            assertThat(pendingBody.foundingPending()).isTrue();
            assertThat(DesktopWorldTextCatalogue.formatSurfaceTypeSummary(
                            DesktopWorldTextCatalogue.describeBodySurface(catalogue, KLATOO), pendingBody, 40, true))
                    .endsWith(", under colonisation");

            assertThat(dispatch(session, new GameCommand.ReturnToCommandRoom()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            PendingNoticeView.ColonyFounded founded = null;
            for (int h = 0; h < 200; h++) {
                app.audioController().clearSfxHistoryForTesting();
                advanceOneHourPreservingFounded(session);
                if (active(session).pendingNotice() instanceof PendingNoticeView.ColonyFounded cf) {
                    founded = cf;
                    break;
                }
            }
            assertThat(founded).isNotNull();
            app.renderCpuFrameForTesting();
            assertThat(app.audioController().sfxHistoryForTesting()).contains("message");
            IndexedCanvas canvas = app.presenter().canvas();
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);
            assertNoticeModalDrawn(
                    canvas, charset, List.of("Colony construction has begun", "on " + founded.bodyName()));

            // Acknowledge notice, let starter tasks complete, then open Klatoo surface and check placed starters.
            clickScene(app, 160, 120);
            assertThat(active(session).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
            for (int h = 0; h < 240 && !active(session).economy().starterTasks().isEmpty(); h++) {
                advanceOneHourAndAckNotices(session);
            }
            assertThat(active(session).economy().starterTasks()).isEmpty();
            assertThat(dispatch(session, new GameCommand.SelectBody(KLATOO)).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenColonySurface()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            List<FacilityView> klatooFacilities = active(session).economy().facilities().stream()
                    .filter(f -> KLATOO.equals(f.bodyId()))
                    .toList();
            assertThat(klatooFacilities)
                    .extracting(FacilityView::typeId)
                    .contains("command-centre", "nuclear-generator", "builder-plant", "mine");
            assertThat(klatooFacilities).allSatisfy(f -> {
                assertThat(f.column()).isLessThan(SurfaceTerrain.UNPLACED_COORD);
                assertThat(f.row()).isLessThan(SurfaceTerrain.UNPLACED_COORD);
            });
            app.renderCpuFrameForTesting();
        } finally {
            app.dispose();
        }
    }

    private static void verifyStationMode(
            DefinitionCatalogue catalogue, Path mediaDir, Path workDir, boolean stationExpansion) throws IOException {
        ApplicationPreferences prefs = desktopPrefs(mediaDir, stationExpansion);
        var prefStore = PreferencesPersistence.forFile(workDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(workDir.resolve("saves"));
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                seedForPaidColony(catalogue, 900_000L),
                prefs,
                MediaManifestLoader.loadDefault(),
                stationExpansion ? 9202L : 9201L,
                storage);
        var app = newEntryApp(session, prefs, prefStore);
        try {
            enterCommandRoom(app, session);
            assertThat(dispatch(session, new GameCommand.HireCandidate("elanor-brady"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            String fleetId = prepareOrbitingTradeFleet(session, BARADA, 6);

            assertThat(dispatch(session, new GameCommand.SelectBody(BARADA)).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenColonyInfo()).status())
                    .isEqualTo(CommandStatus.APPLIED);

            IndexedCanvas canvas = app.presenter().canvas();
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);

            // Deploy 1st Miner Station via toolbar button: plays "addstat", Planet Info renders "Miner Station".
            app.renderCpuFrameForTesting();
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState())
                            .contains(ToolbarCommand.ADD_MINER_STATION))
                    .isTrue();
            app.audioController().clearSfxHistoryForTesting();
            clickToolbarCommand(app, session, catalogue, ToolbarCommand.ADD_MINER_STATION);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("addstat");
            assertThat(active(session).economy().body(BARADA).orElseThrow().deployedDroids())
                    .isEqualTo(1);
            ackAllNotices(session);
            app.renderCpuFrameForTesting();
            assertTextDrawn(canvas, charset, 194, 149, 20, "Miner Station", 0xF9);

            if (!stationExpansion) {
                assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState())
                                .contains(ToolbarCommand.ADD_MINER_STATION))
                        .isFalse();
                assertThat(dispatch(session, new GameCommand.OpenFleetControl()).status())
                        .isEqualTo(CommandStatus.APPLIED);
                assertThat(dispatch(session, new GameCommand.OpenCargoManifest())
                                .status())
                        .isEqualTo(CommandStatus.APPLIED);
                app.renderCpuFrameForTesting();
                assertTextDrawn(canvas, charset, 128, 193, 31, "Storage space on planet: 10000", 0xF9);

                // Pending colony on AMNESTY_2 (0 droids) and BARADA (1 droid) under STATION_EXPANSION OFF both keep
                // ADD_MINER_STATION hidden, and AMNESTY_2 renders 0 capacity in Cargo Manifest.
                startPendingColony(session, AMNESTY_2);
                moveOrbitingFleet(session, fleetId, AMNESTY_2);
                assertThat(dispatch(session, new GameCommand.OpenColonyInfo()).status())
                        .isEqualTo(CommandStatus.APPLIED);
                app.renderCpuFrameForTesting();
                assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState())
                                .contains(ToolbarCommand.ADD_MINER_STATION))
                        .isFalse();
                assertThat(dispatch(session, new GameCommand.OpenFleetControl()).status())
                        .isEqualTo(CommandStatus.APPLIED);
                assertThat(dispatch(session, new GameCommand.OpenCargoManifest())
                                .status())
                        .isEqualTo(CommandStatus.APPLIED);
                app.renderCpuFrameForTesting();
                assertTextDrawn(canvas, charset, 128, 193, 31, "Storage space on planet: 0", 0xF9);

                startPendingColony(session, BARADA);
                assertThat(dispatch(session, new GameCommand.SelectBody(BARADA)).status())
                        .isEqualTo(CommandStatus.APPLIED);
                assertThat(dispatch(session, new GameCommand.OpenColonyInfo()).status())
                        .isEqualTo(CommandStatus.APPLIED);
                app.renderCpuFrameForTesting();
                assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState())
                                .contains(ToolbarCommand.ADD_MINER_STATION))
                        .isFalse();
                return;
            }

            // STATION_EXPANSION ON: deploy stations 2, 3, and 4 via toolbar and verify Planet Info & Cargo Manifest.
            for (int expected = 2; expected <= 4; expected++) {
                assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState())
                                .contains(ToolbarCommand.ADD_MINER_STATION))
                        .isTrue();
                app.audioController().clearSfxHistoryForTesting();
                clickToolbarCommand(app, session, catalogue, ToolbarCommand.ADD_MINER_STATION);
                assertThat(app.audioController().sfxHistoryForTesting()).contains("addstat");
                assertThat(active(session).economy().body(BARADA).orElseThrow().deployedDroids())
                        .isEqualTo(expected);
                app.renderCpuFrameForTesting();
                assertTextDrawn(canvas, charset, 194, 149, 20, "Miner Station x" + expected, 0xF9);
            }
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState())
                            .contains(ToolbarCommand.ADD_MINER_STATION))
                    .isFalse();

            assertThat(dispatch(session, new GameCommand.OpenFleetControl()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenCargoManifest()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            assertTextDrawn(canvas, charset, 128, 193, 31, "Storage space on planet: 40000", 0xF9);

            // Pending colony with 0 droids on KLATOO under STATION_EXPANSION ON renders 10,000 t & hides button.
            startPendingColony(session, KLATOO);
            moveOrbitingFleet(session, fleetId, KLATOO);
            assertThat(dispatch(session, new GameCommand.OpenColonyInfo()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState())
                            .contains(ToolbarCommand.ADD_MINER_STATION))
                    .isFalse();
            assertThat(dispatch(session, new GameCommand.OpenFleetControl()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenCargoManifest()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            assertTextDrawn(canvas, charset, 128, 193, 31, "Storage space on planet: 10000", 0xF9);

            // Pending colony with 1 deployed station on AMNESTY_2 under STATION_EXPANSION ON keeps
            // CMD_ADD_MINER_STATION visible on COLONY_INFO, COLONY_SURFACE, and FLEET_CONTROL -> 2 stations (20,000 t).
            moveOrbitingFleet(session, fleetId, AMNESTY_2);
            assertThat(dispatch(session, new GameCommand.SelectBody(AMNESTY_2)).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenColonyInfo()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            clickToolbarCommand(app, session, catalogue, ToolbarCommand.ADD_MINER_STATION);
            ackAllNotices(session);
            startPendingColony(session, AMNESTY_2);
            assertThat(dispatch(session, new GameCommand.OpenColonyInfo()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState())
                            .contains(ToolbarCommand.ADD_MINER_STATION))
                    .isTrue();
            assertThat(dispatch(session, new GameCommand.OpenColonySurface()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState())
                            .contains(ToolbarCommand.ADD_MINER_STATION))
                    .isTrue();
            assertThat(dispatch(session, new GameCommand.OpenFleetControl()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState())
                            .contains(ToolbarCommand.ADD_MINER_STATION))
                    .isTrue();
            assertThat(dispatch(session, new GameCommand.OpenColonyInfo()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            app.audioController().clearSfxHistoryForTesting();
            clickToolbarCommand(app, session, catalogue, ToolbarCommand.ADD_MINER_STATION);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("addstat");
            assertThat(active(session).economy().body(AMNESTY_2).orElseThrow().deployedDroids())
                    .isEqualTo(2);
            assertThat(dispatch(session, new GameCommand.OpenFleetControl()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenCargoManifest()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            assertTextDrawn(canvas, charset, 128, 193, 31, "Storage space on planet: 20000", 0xF9);
        } finally {
            app.dispose();
        }
    }

    private static String prepareOrbitingTradeFleet(PlaySession session, String targetBodyId, int stations) {
        assertThat(dispatch(session, new GameCommand.HireCandidate("thomas-dempsey"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(dispatch(session, new GameCommand.HireCandidate("bruce-jordan"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(dispatch(session, new GameCommand.OpenResearch()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(dispatch(session, new GameCommand.ToggleResearch("transfer-ship"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(dispatch(session, new GameCommand.ReturnToCommandRoom()).status())
                .isEqualTo(CommandStatus.APPLIED);
        for (int h = 0; h < 20; h++) {
            boolean done = active(session).economy().research().projects().stream()
                    .anyMatch(p -> "transfer-ship".equals(p.inventionId()) && p.knowledge() == ResearchKnowledge.DONE);
            if (done) {
                break;
            }
            advanceOneHourAndAckNotices(session);
        }
        assertThat(dispatch(session, new GameCommand.OpenShipInfo()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(dispatch(session, new GameCommand.OpenNewFleetEditor()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(dispatch(session, new GameCommand.SetNewFleetEditorName("Hauler"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(dispatch(session, new GameCommand.CommitNewFleetGroup()).status())
                .isEqualTo(CommandStatus.APPLIED);
        String fleetId = active(session).economy().fleets().selectedMobileFleetId();
        assertThat(dispatch(
                                session,
                                new GameCommand.AdjustGroupUnit(
                                        fleetId, FleetEquipmentCategory.TRADE_SHIPS, 0, stations))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(dispatch(
                                session,
                                new GameCommand.AdjustGroupAttachment(
                                        fleetId, FleetEquipmentCategory.TRADE_SHIPS, 0, 3, stations))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(dispatch(session, new GameCommand.OpenFleetControl()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(dispatch(session, new GameCommand.ToggleFleetLaunchOrDock(fleetId))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        moveOrbitingFleet(session, fleetId, targetBodyId);
        return fleetId;
    }

    private static void moveOrbitingFleet(PlaySession session, String fleetId, String targetBodyId) {
        assertThat(dispatch(session, new GameCommand.OpenFleetControl()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(dispatch(session, new GameCommand.SelectFleetGroup(fleetId)).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(dispatch(session, new GameCommand.OpenDestinationPicker()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(dispatch(session, new GameCommand.OrderFleetMove(fleetId, targetBodyId))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(dispatch(session, new GameCommand.ReturnToCommandRoom()).status())
                .isEqualTo(CommandStatus.APPLIED);
        for (int h = 0; h < 120; h++) {
            var fleet = active(session).economy().fleets().playerFleets().stream()
                    .filter(f -> fleetId.equals(f.id()))
                    .findFirst()
                    .orElseThrow();
            if (fleet.status() == FleetStatus.ORBITING && targetBodyId.equals(fleet.targetBodyId())) {
                return;
            }
            advanceOneHourAndAckNotices(session);
        }
        throw new AssertionError("Fleet " + fleetId + " did not reach orbit at " + targetBodyId);
    }

    private static void startPendingColony(PlaySession session, String bodyId) {
        assertThat(dispatch(session, new GameCommand.SelectBody(bodyId)).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(dispatch(session, new GameCommand.OpenColonisation(bodyId)).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(dispatch(session, new GameCommand.ToggleColonisationStarter(6))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(dispatch(session, new GameCommand.ConfirmColonisation()).status())
                .isEqualTo(CommandStatus.APPLIED);
    }

    private static void clickStarterSlot(int slotIndex, DesktopApplication app) {
        ColonyStarterCatalogue.Entry entry = ColonyStarterCatalogue.slot(slotIndex);
        clickScene(app, entry.screenX() + 10, entry.screenY() + 10);
    }

    private static void clickToolbarCommand(
            DesktopApplication app, PlaySession session, DefinitionCatalogue catalogue, ToolbarCommand command) {
        ToolbarSlots toolbar = DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState());
        int idx = toolbar.indexOf(command).orElse(-1);
        assertThat(idx)
                .as("Expected toolbar command %s in active toolbar", command)
                .isGreaterThanOrEqualTo(0);
        int targetPage = idx >= ToolbarSlots.SLOTS_PER_PAGE ? 1 : 0;
        if (app.uiState().toolbarPage() != targetPage) {
            clickScene(app, 304, 16);
        }
        int x = 20 + ((idx % ToolbarSlots.SLOTS_PER_PAGE) * 48);
        clickScene(app, x, 16);
    }

    private static void assertChequerboardSlotPixels(
            IndexedCanvas canvas,
            IndexedPicture epulPic,
            ColonyStarterCatalogue.Entry entry,
            SurfaceBuildingTiles.BuildingTiles tiles,
            boolean selected) {
        int widthPx = tiles.columns() * SurfaceBuildingTiles.TILE_PIXELS;
        int heightPx = tiles.rows() * SurfaceBuildingTiles.TILE_PIXELS;
        int checkedSprites = 0;
        for (int dy = 0; dy < heightPx; dy++) {
            for (int dx = 0; dx < widthPx; dx++) {
                int x = entry.screenX() + dx;
                int y = entry.screenY() + dy;
                boolean even = ((x + y) & 1) == 0;
                if (!selected && even) {
                    assertThat(canvas.pixelAt(x, y))
                            .as("Expected 0x40 dither at (%d,%d)", x, y)
                            .isEqualTo(0x40);
                } else {
                    int tileX = dx / SurfaceBuildingTiles.TILE_PIXELS;
                    int tileY = dy / SurfaceBuildingTiles.TILE_PIXELS;
                    int ord = tiles.tileAt(tileX, tileY);
                    int srcX = ((ord % SurfaceBuildingTiles.SHEET_COLUMNS) * SurfaceBuildingTiles.TILE_PIXELS)
                            + (dx % SurfaceBuildingTiles.TILE_PIXELS);
                    int srcY = ((ord / SurfaceBuildingTiles.SHEET_COLUMNS) * SurfaceBuildingTiles.TILE_PIXELS)
                            + (dy % SurfaceBuildingTiles.TILE_PIXELS);
                    int expected = (epulPic.indexAt(srcX, srcY) + 0x90) & 0xFF;
                    assertThat(canvas.pixelAt(x, y))
                            .as("Expected EPUL sprite pixel at (%d,%d) selected=%s", x, y, selected)
                            .isEqualTo(expected);
                    checkedSprites++;
                }
            }
        }
        assertThat(checkedSprites).isPositive();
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

    private static ApplicationPreferences desktopPrefs(Path mediaDir, boolean stationExpansion) {
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true)
                .with(Improvement.STATION_EXPANSION, stationExpansion);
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

    private static NewGameSeed seedForPaidColony(DefinitionCatalogue catalogue, long credits) throws IOException {
        String raw;
        try (InputStream in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            assertThat(in).isNotNull();
            raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        String patched = replaceRequired(raw, "\"credits\": 120000", "\"credits\": " + credits);
        patched = replaceRequired(
                patched, "\"amnesty\\.p3\": \"discoverable-observatory-or-fleet\",", "\"amnesty.p3\": \"discovered\",");
        patched = replaceRequired(
                patched,
                "(\"body\": \"amnesty\\.p2\",\\s*\"surveyed\":)\\s*false(,\\s*\"infoLevel\":)\\s*0",
                "$1 true$2 45");
        patched = replaceRequired(
                patched,
                "(\"body\": \"amnesty\\.p2\\.m1\",\\s*\"surveyed\":)\\s*false(,\\s*\"infoLevel\":)\\s*0",
                "$1 true$2 45");
        patched = replaceRequired(
                patched,
                "(\"body\": \"amnesty\\.p3\",\\s*\"surveyed\":)\\s*false(,\\s*\"infoLevel\":)\\s*0",
                "$1 true$2 45");
        patched = replaceRequired(patched, "(\"id\": \"miner-station\",\\s*\"knowledge\": \")unknown\"", "$1done\"");
        patched =
                replaceRequired(patched, "(\"id\": \"transfer-ship\",\\s*\"knowledge\": \")unknown\"", "$1available\"");
        patched = replaceRequired(patched, "(\"id\": \"control-centre\",\\s*\"knowledge\": \")unknown\"", "$1done\"");
        patched = replaceRequired(patched, "\"transfer-ship\": 10000,", "\"transfer-ship\": 10,");
        patched = replaceRequired(
                patched,
                "(\"remoteOres\": \\[\\],\\s*\"items\": \\{[\\s\\S]*?\"miner-station\":)\\s*0(,\\s*\"transfer-ship\":)\\s*0,",
                "$1 6$2 6,");
        return NewGameSeedLoader.decode(patched.getBytes(StandardCharsets.UTF_8), catalogue);
    }

    private static String replaceRequired(String input, String regex, String replacement) {
        String out = input.replaceFirst(regex, replacement);
        assertThat(out).as("Expected regex to match seed JSON: %s", regex).isNotEqualTo(input);
        return out;
    }

    private static ColonisationSlotView slot(ColonisationEditorView editor, int slotIndex) {
        return editor.slots().stream()
                .filter(s -> s.slotIndex() == slotIndex)
                .findFirst()
                .orElseThrow();
    }

    private static void enterCommandRoom(DesktopApplication app, PlaySession session) {
        dispatch(session, new GameCommand.OpenNewGameSetup());
        dispatch(session, new GameCommand.AdvanceFromNewGameSetup());
        dispatch(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        clickScene(app, 160, 100);
    }

    private static void advanceOneHourPreservingFounded(PlaySession session) {
        int before = active(session).elapsedHours();
        dispatch(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        for (int i = 0; i < 120 && active(session).elapsedHours() == before; i++) {
            PendingNoticeView pn = active(session).pendingNotice();
            if (pn instanceof PendingNoticeView.ColonyFounded) {
                return;
            }
            if (!(pn instanceof PendingNoticeView.None)) {
                ackSingleNotice(session, pn);
                continue;
            }
            dispatch(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        }
    }

    private static void advanceOneHourAndAckNotices(PlaySession session) {
        int before = active(session).elapsedHours();
        dispatch(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        for (int i = 0; i < 120 && active(session).elapsedHours() == before; i++) {
            ackAllNotices(session);
            dispatch(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        }
        ackAllNotices(session);
    }

    private static void ackAllNotices(PlaySession session) {
        for (int step = 0; step < 32 && !(active(session).pendingNotice() instanceof PendingNoticeView.None); step++) {
            ackSingleNotice(session, active(session).pendingNotice());
        }
        assertThat(active(session).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
    }

    private static void ackSingleNotice(PlaySession session, PendingNoticeView pn) {
        GameCommand ack = switch (pn) {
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

    private static CommandOutcome dispatch(PlaySession session, GameCommand cmd) {
        return session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, cmd));
    }

    private static CampaignView.Active active(PlaySession session) {
        return (CampaignView.Active) session.projection().campaign();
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
