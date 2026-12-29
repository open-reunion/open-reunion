package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.badlogic.gdx.Input;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.forces.Forces.StartingForces;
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
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedIcon;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.model.DestinationPickerMode;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.model.OreKind;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.TradeRoutePhase;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.CampaignSnapshot.BodyKnowledge;
import org.openreunion.persistence.CampaignSnapshot.InventionEntry;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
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
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonyEconomyView;
import org.openreunion.session.projection.FleetRosterView;
import org.openreunion.session.projection.FleetRosterView.DestinationPickerView;
import org.openreunion.session.projection.FleetRosterView.NewFleetEditorView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.FleetRosterView.TradeRouteAssignment;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.screen.fleet.FleetScreenHotspots;
import org.openreunion.ui.screen.toolbar.ScreenHotspot;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

class TradeRoutesDesktopUiTest {
    private static final int MAX_DRAIN_NOTICES = 64;

    static List<Arguments> localMediaEditions() {
        return DesktopMediaSupport.localMediaPairs();
    }

    @Test
    @DisplayName(
            "Disabled TRADE_ROUTES hides Group Page 1 route actions, hides Inspector button on Ship Info and Fleet Control, and rejects inspector entry")
    void disabledTradeRoutesHidesAllRouteUiAndRejectsInspector(@TempDir Path tempDir) throws IOException {
        Path mediaDir = OriginalMediaAssumptions.assumeFirstMediaDir();

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        NewGameSeed seed = seedWithOresAndCredits(catalogue, 350_000L, 2_000L);
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(mediaDir);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session =
                PlaySession.forMediaTesting(catalogue, seed, prefs, MediaManifestLoader.loadDefault(), 912L, storage);
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(app, session);
            prepareTradeFleetScenario(session, storage, catalogue);

            dispatch(session, new GameCommand.OpenShipInfo());
            ToolbarSlots shipToolbar =
                    DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState());
            assertThat(shipToolbar.contains(ToolbarCommand.ROUTE)).isFalse();

            dispatch(session, new GameCommand.OpenFleetControl());
            ToolbarSlots ctrlToolbar =
                    DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState());
            assertThat(ctrlToolbar.contains(ToolbarCommand.ROUTE)).isFalse();

            dispatch(session, new GameCommand.OpenGroupComposition(false));
            ToolbarSlots grpToolbar =
                    DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState());
            assertThat(grpToolbar.presentCommands())
                    .doesNotContain(ToolbarCommand.ROUTE_ADD, ToolbarCommand.ROUTE_DELETE);

            CommandOutcome openInspector = dispatch(session, new GameCommand.OpenTradeRouteInspector());
            assertThat(openInspector.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(openInspector.reason()).isEqualTo(RejectionReason.WRONG_PHASE);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUP_COMPOSITION);
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName(
            "Group Page 1 ADD/DELETE, Destination Picker trade-route mode, Ship Info LED/status, and Read-Only Route Inspector work identically on Floppy and CD")
    void tradeRoutesDesktopWorkflowMatchesContractAcrossBothEditions(
            String editionName, Path mediaDir, @TempDir Path tempDir) throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        NewGameSeed seed = seedWithOresAndCredits(catalogue, 350_000L, 2_000L);
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.TRADE_ROUTES, true)
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(mediaDir);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session =
                PlaySession.forMediaTesting(catalogue, seed, prefs, MediaManifestLoader.loadDefault(), 913L, storage);
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(app, session);
            List<String> fleetIds = prepareTradeFleetScenario(session, storage, catalogue);
            String fleet1Id = fleetIds.get(0);
            String fleet2Id = fleetIds.get(1);

            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);
            IndexedPicture iconMain = app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.ICON_MAIN);
            IndexedPicture hatter4 = app.mediaRoles().readIndexedPicture(admitted, PlanetPictureAsset.backdrop(4));
            List<IndexedIcon> toolbarIcons = app.mediaRoles().readToolbarIcons(admitted);

            // 1. Group Composition on Fleet 1 shows Page 2 down/up arrows and ADD TRADE ROUTE badge.
            dispatch(session, new GameCommand.OpenShipInfo());
            dispatch(session, new GameCommand.SelectFleetGroup(fleet1Id));
            dispatch(session, new GameCommand.OpenGroupComposition(false));
            parkCursor(app);
            app.renderCpuFrameForTesting();
            IndexedCanvas canvas = app.presenter().canvas();

            ToolbarSlots grpToolbarAdd =
                    DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState());
            assertThat(grpToolbarAdd.commandAt(4)).contains(ToolbarCommand.ROUTE_ADD);
            assertThat(grpToolbarAdd.commandAt(6)).contains(ToolbarCommand.PLANET_MAIN);
            // Down arrow from ICONMAIN.PIC at x=80 drawn at (288, 0) instead of red X (112).
            assertPictureRegionMatches(canvas, iconMain, 80, 0, 32, 32, 288, 0, 2);

            clickScene(app, 304, 16); // Toggle Page 2
            assertThat(app.uiState().toolbarPage()).isEqualTo(1);
            parkCursor(app);
            app.renderCpuFrameForTesting();
            assertPictureRegionMatches(canvas, iconMain, 48, 0, 32, 32, 288, 0, 2);
            clickScene(app, 304, 16);
            parkCursor(app);
            app.renderCpuFrameForTesting();
            assertTextDrawn(canvas, charset, 206, 12, 3, "ADD", 0x38);

            // 2. Clicking ADD enters DESTINATION_PICKER in "trade-route" mode, flashing "ADD TRADE ROUTE" using
            //    HATTER4.PIC 6x5 glyphs instead of HATTER4.PIC "Select Destination".
            long rngBeforePicker = session.campaignDiagnostics().orElseThrow().gameplayDraws();
            clickScene(app, 212, 16); // ADD
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.DESTINATION_PICKER);
            assertThat(DesktopInputRouter.isClockLiveScreen(session.projection(), app.uiState()))
                    .isFalse();
            assertThat(active(session).economy().fleets().destinationPicker())
                    .isInstanceOf(DestinationPickerView.Open.class);
            var pickerOpen = (DestinationPickerView.Open)
                    active(session).economy().fleets().destinationPicker();
            assertThat(pickerOpen.mode()).isEqualTo(DestinationPickerMode.TRADE_ROUTE);
            assertThat(app.uiState().fleet().tradeRouteDraftStops()).isEmpty();
            assertThat(DesktopToolbarResolver.resolveFleetToolbar(
                            catalogue, active(session), NavigationScreen.DESTINATION_PICKER, app.uiState()))
                    .isEqualTo(ToolbarSlots.of(ToolbarCommand.ABORT_MOVE));

            parkCursor(app);
            app.renderCpuFrameForTesting();
            assertAddTradeRouteBannerDrawn(canvas, charset, 10, 188);
            assertThat(matchesPictureRegion(canvas, hatter4, 263, 26, 57, 5, 10, 188, 0x40))
                    .isFalse();

            // Selecting an unowned body in star map (amnesty.p2, Klatoo) shows local modal and leaves draft empty.
            clickStarMapBodyRight(app, catalogue, session, "amnesty.p2");
            assertThat(app.uiState().localModal()).isNotNull();
            assertThat(app.uiState().fleet().tradeRouteDraftStops()).isEmpty();
            clickScene(app, 160, 120); // dismiss modal
            assertThat(app.uiState().localModal()).isNull();

            // Select Stop 1: New Earth (amnesty.p5) via zoomed click -> Stop 1 "U" cyan + UNDO button appears.
            clickStarMapBodyRight(app, catalogue, session, "amnesty.p5");
            assertThat(app.uiState().fleet().tradeRouteDraftStops()).containsExactly("amnesty.p5");
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState()))
                    .isEqualTo(ToolbarSlots.of(ToolbarCommand.ABORT_MOVE, ToolbarCommand.ROUTE_UNDO));
            app.renderCpuFrameForTesting();
            assertTextDrawn(canvas, charset, 4, 52, 18, "1 U New Earth", 0x34);
            assertTextDrawn(canvas, charset, 59, 12, 4, "UNDO", 0xF9);

            // A newly zoomed view restarts the prompt even during its hidden phase.
            for (int tick = 0; tick < 13; tick++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().fleet().isDestinationBlinkBarsVisible()).isFalse();
            clickStarMapBodyLeft(app, catalogue, session, "amnesty.p5");
            assertThat(app.uiState().fleet().isDestinationBlinkBarsVisible()).isTrue();
            assertThat(app.uiState().survey().starMapZoomedBodyId()).isEqualTo("amnesty.p5");
            clickStarMapBodyLeft(app, catalogue, session, "amnesty.p5.m1");
            assertThat(app.uiState().fleet().tradeRouteDraftStops()).containsExactly("amnesty.p5", "amnesty.p5.m1");
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState()))
                    .isEqualTo(ToolbarSlots.of(
                            ToolbarCommand.ABORT_MOVE,
                            ToolbarCommand.ROUTE_UNDO,
                            ToolbarCommand.ROUTE_OK,
                            ToolbarCommand.ZOOM_OUT));
            app.renderCpuFrameForTesting();
            assertTextDrawn(canvas, charset, 4, 52, 18, "1 U New Earth", 0x34);
            assertTextDrawn(canvas, charset, 4, 61, 18, "2 L Apollo", 0x38);

            // Duplicate Apollo is rejected and UNDO removes Apollo + invalidates FleetVisualSnapshot.
            clickStarMapBodyLeft(app, catalogue, session, "amnesty.p5.m1");
            assertThat(app.uiState().localModal()).isNotNull();
            clickScene(app, 160, 120);
            assertThat(app.uiState().fleet().tradeRouteDraftStops()).containsExactly("amnesty.p5", "amnesty.p5.m1");

            var snapBeforeUndo = app.uiState().fleet().snapshot();
            clickToolbarCommandSlot(app, session, ToolbarCommand.ROUTE_UNDO);
            assertThat(app.uiState().fleet().tradeRouteDraftStops()).containsExactly("amnesty.p5");
            assertThat(app.uiState().fleet().snapshot()).isNotEqualTo(snapBeforeUndo);
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState())
                            .contains(ToolbarCommand.ROUTE_OK))
                    .isFalse();

            // Escape aborts route creation with zero mutation.
            app.processKeyDown(Input.Keys.ESCAPE, false);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUP_COMPOSITION);
            assertThat(findFleetById(active(session), fleet1Id).tradeRoute())
                    .isEqualTo(new TradeRouteAssignment.None());
            assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws())
                    .isEqualTo(rngBeforePicker);

            // 3. Re-open ADD by keyboard, add New Earth + Apollo, and click OK -> returns to GROUP_COMPOSITION,
            // then verify that Page 1 switches to DEL TRADE ROUTE (80).
            for (int i = 0; i < 5; i++) {
                app.processKeyDown(Input.Keys.TAB, false);
            }
            assertThat(app.uiState().pointerSceneX()).isBetween(192, 239);
            assertThat(app.uiState().pointerSceneY()).isBetween(0, 32);
            app.processKeyDown(Input.Keys.ENTER, false);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.DESTINATION_PICKER);
            clickStarMapBodyRight(app, catalogue, session, "amnesty.p5");
            clickStarMapBodyLeft(app, catalogue, session, "amnesty.p5");
            clickStarMapBodyLeft(app, catalogue, session, "amnesty.p5.m1");
            clickToolbarCommandSlot(app, session, ToolbarCommand.ROUTE_OK);

            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUP_COMPOSITION);
            PlayerFleetView routedFleet1 = findFleetById(active(session), fleet1Id);
            assertThat(routedFleet1.tradeRoute()).isInstanceOf(TradeRouteAssignment.Active.class);
            assertThat(routedFleet1.status().isTravelling()).isTrue();
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState())
                            .presentCommands())
                    .contains(ToolbarCommand.ROUTE_DELETE)
                    .doesNotContain(ToolbarCommand.ROUTE_ADD);
            app.renderCpuFrameForTesting();
            assertTextDrawn(canvas, charset, 206, 12, 3, "DEL", 0xFC);

            // 4. SHIP_INFO shows green 7x6 LED on unselected active-route Fleet 1, preserves DAC[0x00..0x36], draws
            //    route status at (202, 108) when selected, and exposes ROUTE.
            dispatch(session, new GameCommand.SelectFleetGroup(fleet2Id));
            clickToolbarCommandSlot(app, session, ToolbarCommand.SHIP_INFO);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SHIP_INFO);

            VgaDac baselineDac = new VgaDac();
            baselineDac.initialiseSharedChrome(
                    iconMain, app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.TEXT));
            long rngBeforeUiRender = session.campaignDiagnostics().orElseThrow().gameplayDraws();
            app.renderCpuFrameForTesting();
            assertThat(canvas.pixelAt(5, 65)).isEqualTo(0x3B);
            assertThat(canvas.pixelAt(6, 66)).isEqualTo(0x3A);
            assertThat(canvas.pixelAt(7, 67)).isEqualTo(0x39);
            for (int slot = 0; slot <= VgaDac.CHROME_PROTECTED_END; slot++) {
                assertThat(app.presenter().dac().packedRgb24(slot))
                        .as("Protected chrome DAC slot 0x%02X changed", slot)
                        .isEqualTo(baselineDac.packedRgb24(slot));
            }

            clickScene(app, 30, 68); // Select Fleet 1 (Ship Info icon/name) -> opens Fleet Control, return to Ship Info
            if (session.projection().activeScreen() == NavigationScreen.FLEET_CONTROL) {
                assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState())
                                .contains(ToolbarCommand.ROUTE))
                        .isTrue();
                clickToolbarCommandSlot(app, session, ToolbarCommand.SHIP_INFO);
            }
            parkCursor(app);
            app.renderCpuFrameForTesting();
            assertThat(findFleetById(active(session), fleet1Id).id())
                    .isEqualTo(active(session).economy().fleets().selectedMobileFleetId());
            assertTextDrawn(canvas, charset, 202, 108, 19, "Transit: stop 2/2", 0xF9);
            ToolbarSlots shipToolbarWithRoute =
                    DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState());
            int routeSlotIdx =
                    shipToolbarWithRoute.indexOf(ToolbarCommand.ROUTE).orElse(-1);
            assertThat(routeSlotIdx).isBetween(0, ToolbarSlots.SLOTS_PER_PAGE - 1);
            IndexedIcon routeIcon = toolbarIcons.get(7);
            int iconX0 = (routeSlotIdx * 48) + 4;
            for (int dy = 0; dy < IndexedIcon.HEIGHT; dy++) {
                for (int dx = 0; dx < IndexedIcon.WIDTH; dx++) {
                    assertThat(canvas.pixelAt(iconX0 + dx, 4 + dy))
                            .as("ROUTE icon pixel (%d,%d)", dx, dy)
                            .isEqualTo(routeIcon.indexAt(dx, dy));
                }
            }

            // 5. Open TRADE_ROUTE_INSPECTOR from SHIP_INFO ROUTE: strictly read-only, BEOSZTAS + BENYIL,
            //    HUB cyan / LD green, DEPOT bar + %, < / > Trade cycling, zero RNG draws, F11 QuickSave, Escape ->
            // Room.
            clickToolbarCommandSlot(app, session, ToolbarCommand.ROUTE);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.TRADE_ROUTE_INSPECTOR);
            assertThat(DesktopInputRouter.isClockLiveScreen(session.projection(), app.uiState()))
                    .isTrue();
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState()))
                    .isEqualTo(ToolbarSlots.of(
                            ToolbarCommand.BACK_TO_MAIN,
                            ToolbarCommand.SHIP_INFO,
                            ToolbarCommand.CONTROL_PANEL,
                            ToolbarCommand.GROUP));

            parkCursor(app);
            app.renderCpuFrameForTesting();
            // Dark-slate table panel (8, 80, 304, 80) and ROUTE STATUS footer (2, 162, 316, 35) replace dead arrows
            // and the legacy rock-clone patch (65, 114 -> 2, 163).
            assertFilledRect(canvas, 8, 80, 304, 1, 0x3E);
            assertFilledRect(canvas, 8, 80, 1, 79, 0x3E);
            assertFilledRect(canvas, 8, 159, 304, 1, 0x3F);
            assertFilledRect(canvas, 311, 81, 1, 79, 0x3F);
            assertThat(canvas.pixelAt(12, 82)).isEqualTo(0x3D);
            assertThat(canvas.pixelAt(100, 100)).isEqualTo(0x3C);
            assertFilledRect(canvas, 2, 162, 316, 1, 0x3E);
            assertFilledRect(canvas, 2, 162, 1, 34, 0x3E);
            assertFilledRect(canvas, 2, 196, 316, 1, 0x3F);
            assertFilledRect(canvas, 317, 163, 1, 34, 0x3F);
            assertThat(canvas.pixelAt(4, 165)).isEqualTo(0x3D);
            assertThat(canvas.pixelAt(4, 180)).isEqualTo(0x3C);
            assertFilledRect(canvas, 11, 97, 2, 9, 0x3D);
            assertFilledRect(canvas, 11, 109, 2, 9, 0x39);
            assertFilledRect(canvas, 244, 99, 16, 1, 0x3F);
            assertFilledRect(canvas, 244, 103, 16, 1, 0x3F);
            assertFilledRect(canvas, 244, 111, 16, 1, 0x3F);
            assertFilledRect(canvas, 244, 115, 16, 1, 0x3F);
            assertTransparentTextDrawn(canvas, charset, 8, 164, 49, "ROUTE STATUS", 0x34);

            assertTextDrawn(canvas, charset, 24, 56, 17, "Route A", 0xFC);
            assertTransparentTextDrawn(canvas, charset, 16, 98, 1, "1", 0xF9);
            assertTransparentTextDrawn(canvas, charset, 30, 98, 3, "HUB", 0x34);
            assertTransparentTextDrawn(canvas, charset, 62, 98, 29, "Amnesty: New Earth", 0xF9);
            assertTransparentTextDrawn(canvas, charset, 16, 110, 1, "2", 0xFC);
            assertTransparentTextDrawn(canvas, charset, 30, 110, 3, "LD", 0x38);
            assertTransparentTextDrawn(canvas, charset, 62, 110, 29, "Amnesty: Apollo", 0xF9);
            assertTransparentTextDrawn(canvas, charset, 12, 175, 49, "2 stops: Amnesty/Amnesty", 0xF9);

            // Strictly read-only inside rows, footer, and blanked right arrows.
            long revBeforeClicks = session.projection().revision();
            clickScene(app, 100, 100);
            clickScene(app, 100, 112);
            clickScene(app, 300, 100);
            clickScene(app, 100, 180);
            assertThat(session.projection().revision()).isEqualTo(revBeforeClicks);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.TRADE_ROUTE_INSPECTOR);
            assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws())
                    .isEqualTo(rngBeforeUiRender);

            // Cycle '>' to Fleet 2 -> shows "No automated trade route assigned", then '<' back to Fleet 1.
            List<ScreenHotspot> inspectorHotspots1 = FleetDesktopInput.resolveScreenHotspots(
                    catalogue, active(session), NavigationScreen.TRADE_ROUTE_INSPECTOR, app.uiState());
            assertThat(inspectorHotspots1).extracting(ScreenHotspot::logicalId).containsExactly(2);
            clickScene(app, 135, 58); // '>'
            assertThat(active(session).economy().fleets().selectedMobileFleetId())
                    .isEqualTo(fleet2Id);
            List<ScreenHotspot> inspectorHotspots2 = FleetDesktopInput.resolveScreenHotspots(
                    catalogue, active(session), NavigationScreen.TRADE_ROUTE_INSPECTOR, app.uiState());
            assertThat(inspectorHotspots2).extracting(ScreenHotspot::logicalId).containsExactly(1);
            app.renderCpuFrameForTesting();
            assertTextDrawn(canvas, charset, 24, 56, 17, "Reserve Hauler", 0xFC);
            assertTransparentTextDrawn(canvas, charset, 12, 175, 49, "No automated trade route assigned", 0xF9);

            clickScene(app, 12, 58); // '<' back to Fleet 1
            assertThat(active(session).economy().fleets().selectedMobileFleetId())
                    .isEqualTo(fleet1Id);

            // F11 QuickSave succeeds on TRADE_ROUTE_INSPECTOR and reloads cleanly back to TRADE_ROUTE_INSPECTOR.
            Files.deleteIfExists(tempDir.resolve("saves/autosave.json"));
            app.processKeyDown(Input.Keys.F11, false);
            assertThat(Files.exists(tempDir.resolve("saves/autosave.json"))).isTrue();
            assertThat(dispatch(session, new GameCommand.OpenCampaignDisk()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.LoadSave(new SaveSlot.RollingSlot()))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.TRADE_ROUTE_INSPECTOR);

            // Switch to Group Composition via toolbar and verify Page 2 resets when stepping to an ARMY fleet.
            clickToolbarCommandSlot(app, session, ToolbarCommand.GROUP);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUP_COMPOSITION);
            dispatch(session, new GameCommand.OpenShipInfo());
            dispatch(session, new GameCommand.OpenNewFleetEditor());
            dispatch(session, new GameCommand.SetNewFleetEditorName("Escort"));
            dispatch(session, new GameCommand.CommitNewFleetGroup());
            String armyId =
                    active(session).economy().fleets().playerFleets().getLast().id();
            assertThat(dispatch(session, new GameCommand.OpenTradeRouteInspector())
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.SelectFleetGroup(armyId))
                            .status())
                    .isEqualTo(CommandStatus.REJECTED);
            assertThat(dispatch(session, new GameCommand.SelectFleetGroup(fleet2Id))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            dispatch(session, new GameCommand.OpenGroupComposition(false));
            clickScene(app, 304, 16); // Toggle Page 2 on Reserve Hauler (TRADE -> has Page 2)
            assertThat(app.uiState().toolbarPage()).isEqualTo(1);
            clickScene(app, 135, 58); // '>' step onto Escort (ARMY -> no Page 2!)
            assertThat(app.uiState().toolbarPage()).isZero();
            parkCursor(app);
            app.renderCpuFrameForTesting();
            // Red X (x=112) renders instead of blank slots; Page 1 slot 0 (BACK) renders non-blank!
            assertPictureRegionMatches(canvas, iconMain, 112, 0, 32, 32, 288, 0, 2);

            // Return to Fleet 1 Group Composition and delete the route via Page 1 DEL button.
            dispatch(session, new GameCommand.SelectFleetGroup(fleet1Id));
            app.audioController().clearSfxHistoryForTesting();
            var routePoint = new SceneViewport(320, 200, 1280, 800).sceneToViewport(212.5, 16.5);
            app.processPointerObservation(0, routePoint.x(), routePoint.y(), 1280, 800);
            for (int i = 0; i < 5; i++) {
                app.processPointerObservation(
                        PointerButtons.LEFT_BUTTON_BIT, routePoint.x(), routePoint.y(), 1280, 800);
                assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUP_COMPOSITION);
            }
            app.processPointerObservation(0, routePoint.x(), routePoint.y(), 1280, 800);
            app.renderCpuFrameForTesting();
            assertThat(app.audioController().sfxHistoryForTesting()).doesNotContain("message");
            assertThat(app.uiState().alertFlashStep()).isNegative();
            assertThat(findFleetById(active(session), fleet1Id).tradeRoute())
                    .isEqualTo(new TradeRouteAssignment.None());
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState())
                            .presentCommands())
                    .contains(ToolbarCommand.ROUTE_ADD)
                    .doesNotContain(ToolbarCommand.ROUTE_DELETE);

            // Escape on TRADE_ROUTE_INSPECTOR returns to Command Room via BACK_TO_MAIN.
            clickToolbarCommandSlot(app, session, ToolbarCommand.SHIP_INFO);
            clickToolbarCommandSlot(app, session, ToolbarCommand.ROUTE);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.TRADE_ROUTE_INSPECTOR);
            parkCursor(app);
            app.renderCpuFrameForTesting();
            assertTransparentTextDrawn(
                    canvas, charset, 12, 185, 49, "Open Group Composition Page 1 to add route", 0xF9);
            app.processKeyDown(Input.Keys.ESCAPE, false);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName("Accelerated cockpit pickup and unloading match headless hours, cargo, route phase and gameplay draws")
    void watchedRoute(String edition, Path mediaDir, @TempDir Path tempDir) throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(edition, mediaDir);
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var seed = seedWithOresAndCredits(catalogue, 350_000L, 2_000L);
        var prefs = ApplicationPreferences.defaults()
                .withMediaDirectory(mediaDir)
                .withDefaultImprovements(ImprovementSelections.allOff().with(Improvement.TRADE_ROUTES, true));
        var storage = new FileSaveStorage(tempDir);
        var session = PlaySession.forMediaTesting(
                catalogue, seed, prefs, MediaManifestLoader.loadDefault(), 914L, storage, () -> 914L);
        var control = PlaySession.forMediaTesting(
                catalogue, seed, prefs, MediaManifestLoader.loadDefault(), 914L, storage, () -> 914L);
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(app, session);
            String id = prepareTradeFleetScenario(session, storage, catalogue).getFirst();
            dispatch(session, new GameCommand.OpenShipInfo());
            dispatch(session, new GameCommand.SelectFleetGroup(id));
            dispatch(session, new GameCommand.OpenGroupComposition(false));
            dispatch(session, new GameCommand.OpenTradeRouteBuilder());
            dispatch(session, new GameCommand.CreateTradeRoute(id, List.of("amnesty.p5", "amnesty.p5.m1")));
            dispatch(session, new GameCommand.OpenFleetControl());
            dispatch(session, new GameCommand.OpenCampaignDisk());
            assertThat(dispatch(session, new GameCommand.RequestSave(3, "in-flight"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            dispatch(session, new GameCommand.OpenCampaignDisk());
            dispatch(control, new GameCommand.OpenEntryDisk());
            assertThat(dispatch(control, new GameCommand.LoadSave(new SaveSlot.ManualSlot(3)))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(3)))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            for (var loaded : List.of(session, control)) {
                dispatch(loaded, new GameCommand.OpenShipInfo());
                dispatch(loaded, new GameCommand.SelectFleetGroup(id));
                dispatch(loaded, new GameCommand.OpenFleetControl());
            }
            app.renderCpuFrameForTesting();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.FLEET_CONTROL);
            assertThat(app.uiState().fleet().isLaunchDockAnimating()).isFalse();
            app.audioController().clearSfxHistoryForTesting();
            int dwell = 0;
            for (int i = 0; i < 45; i++) {
                ackAllNotices(control);
                ackAllNotices(session);
                advanceOneHour(control);
                int hour = active(session).elapsedHours();
                app.dispatchFromUi(new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
                for (int j = 0;
                        j < 120
                                && active(session).elapsedHours() == hour
                                && active(session).pendingNotice() instanceof PendingNoticeView.None;
                        j++) {
                    app.dispatchFromUi(new GameCommand.AdvanceOpportunity(Phase.WAITING));
                }
                var fleet = findFleetById(active(session), id);
                assertThat(fleet).isEqualTo(findFleetById(active(control), id));
                assertThat(active(session).elapsedHours())
                        .isEqualTo(active(control).elapsedHours());
                assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws())
                        .isEqualTo(control.campaignDiagnostics().orElseThrow().gameplayDraws());
                if (fleet.status() == FleetStatus.DOCKED) {
                    dwell++;
                } else if (dwell == 10) {
                    break;
                }
            }
            assertThat(dwell).isEqualTo(10);
            assertThat(app.audioController().sfxHistoryForTesting().stream()
                            .filter(cue -> cue.equals("launch") || cue.equals("landing")))
                    .containsExactly("landing", "launch", "landing", "launch");
            var cockpit = app.uiState().fleet();
            assertThat(cockpit.launchDockFrame().viewportPicPath())
                    .isEqualTo(FleetDesktopRenderer.resolveCockpitSurfacePic(
                            catalogue, active(session).economy(), "amnesty.p5"));
            for (int tick = 0; tick < 125; tick++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(cockpit.isLaunchDockAnimating()).isFalse();
            app.uiState().showLocalModal("pause", List.of("Pause"));
            app.renderCpuFrameForTesting();
            app.audioController().clearSfxHistoryForTesting();
            for (int hour = 0; hour < 25; hour++) {
                ackAllNotices(session);
                advanceOneHour(session);
                app.renderCpuFrameForTesting();
                if (findFleetById(active(session), id).status() == FleetStatus.DOCKED) {
                    break;
                }
            }
            assertThat(findFleetById(active(session), id).status()).isEqualTo(FleetStatus.DOCKED);
            app.uiState().clearLocalModal();
            app.renderCpuFrameForTesting();
            assertThat(cockpit.isLaunchDockAnimating()).isFalse();
            assertThat(app.audioController().sfxHistoryForTesting()).doesNotContain("launch", "landing");
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName("Full hub renders crimson 100%! DEPOT in Route Inspector and crimson Hub depot full! on Ship Info")
    void fullHubRendersCrimsonInspectorAndShipInfoAlert(@TempDir Path tempDir) throws IOException {
        Path mediaDir = OriginalMediaAssumptions.assumeFirstMediaDir();

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        NewGameSeed seed = seedWithOresAndCredits(catalogue, 350_000L, 25_000L);
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.TRADE_ROUTES, true)
                .with(Improvement.KEYBOARD_INPUT, true);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(mediaDir);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session =
                PlaySession.forMediaTesting(catalogue, seed, prefs, MediaManifestLoader.loadDefault(), 914L, storage);
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(app, session);
            List<String> fleetIds = prepareTradeFleetScenario(session, storage, catalogue);
            assertThat(active(session)
                            .economy()
                            .body("amnesty.p5")
                            .orElseThrow()
                            .storageCapacityPerOre())
                    .isEqualTo(25_000L);
            String fleet1Id = fleetIds.get(0);

            // Create route [amnesty.p5, amnesty.p5.m1], let fleet finish pickup + dwell at Apollo, then fly back and
            // hit full New Earth hub.
            dispatch(session, new GameCommand.OpenShipInfo());
            dispatch(session, new GameCommand.SelectFleetGroup(fleet1Id));
            dispatch(session, new GameCommand.OpenGroupComposition(false));
            dispatch(session, new GameCommand.OpenTradeRouteBuilder());
            CommandOutcome created = dispatch(
                    session, new GameCommand.CreateTradeRoute(fleet1Id, List.of("amnesty.p5", "amnesty.p5.m1")));
            assertThat(created.status()).isEqualTo(CommandStatus.APPLIED);

            assertThat(dispatch(session, new GameCommand.OpenFleetControl()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            int dockedHours = 0;
            boolean sawHubFull = false;
            app.renderCpuFrameForTesting();
            app.audioController().clearSfxHistoryForTesting();
            for (int h = 0; h < 70; h++) {
                ackAllNotices(session);
                PlayerFleetView pf = findFleetById(active(session), fleet1Id);
                app.renderCpuFrameForTesting();
                var cockpit = app.uiState().fleet();
                if (pf.status() == FleetStatus.DOCKED) {
                    dockedHours++;
                    if (dockedHours == 1) {
                        for (int tick = 0; tick < 64; tick++) {
                            app.stepAnimationFrameForTesting();
                        }
                    }
                    assertThat(cockpit.launchDockKind()).isEqualTo(FleetUiState.LaunchDockKind.DOCKING);
                } else if (dockedHours > 0 && pf.targetBodyId().equals("amnesty.p5")) {
                    assertThat(cockpit.launchDockKind()).isEqualTo(FleetUiState.LaunchDockKind.LAUNCHING);
                }
                if (cockpit.isLaunchDockAnimating()) {
                    assertThat(cockpit.launchDockFrame().viewportPicPath())
                            .isEqualTo(FleetDesktopRenderer.resolveCockpitSurfacePic(
                                    catalogue, active(session).economy(), "amnesty.p5.m1"));
                }
                if (pf.tradeRoute() instanceof TradeRouteAssignment.Active tr && !tr.hubFullAlertArmed()) {
                    sawHubFull = true;
                    break;
                }
                advanceOneHour(session);
            }
            assertThat(sawHubFull).isTrue();
            assertThat(dockedHours).isEqualTo(5);
            assertThat(app.audioController().sfxHistoryForTesting())
                    .containsSubsequence("landing", "launch", "message")
                    .containsOnlyOnce("landing", "launch");
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().alertFlashStep()).isEqualTo(61);
            assertThat(app.audioController().sfxHistoryForTesting()).containsOnlyOnce("message");

            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);
            IndexedCanvas canvas = app.presenter().canvas();

            dispatch(session, new GameCommand.OpenShipInfo());
            app.renderCpuFrameForTesting();
            assertTextDrawn(canvas, charset, 202, 108, 19, "Hub depot full!", 0xFC);

            dispatch(session, new GameCommand.OpenTradeRouteInspector());
            app.renderCpuFrameForTesting();
            assertTransparentTextDrawn(canvas, charset, 264, 98, 6, "100%!", 0xFC);
            assertTransparentTextDrawn(canvas, charset, 12, 185, 49, "CIRCLING: New Earth storage full!", 0xFC);

            // Drain Hub slightly below exact capacity for an ore Fleet 1 carries, let Fleet 1 enter DOCKED phase while
            // hubFullAlertArmed is still false, and verify both Ship Info and Inspector show DOCKED unloading status
            // instead of "hub full!".
            String fleet2Id = fleetIds.get(1);
            CampaignResources carried = findFleetById(active(session), fleet1Id).cargoOres();
            OreKind drainOre = OreKind.DETOXIN;
            if (carried.raenium() > 0L) {
                drainOre = OreKind.RAENIUM;
            } else if (carried.energon() > 0L) {
                drainOre = OreKind.ENERGON;
            } else if (carried.kremir() > 0L) {
                drainOre = OreKind.KREMIR;
            } else if (carried.lepitium() > 0L) {
                drainOre = OreKind.LEPITIUM;
            } else if (carried.texon() > 0L) {
                drainOre = OreKind.TEXON;
            }
            assertThat(dispatch(session, new GameCommand.OpenShipInfo()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.SelectFleetGroup(fleet2Id))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenCargoManifest()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.TransferCargoOre(fleet2Id, drainOre, false, false))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(findFleetById(active(session), fleet2Id).usedCargoSpaceTonnes())
                    .isEqualTo(500);
            assertThat(dispatch(session, new GameCommand.OpenShipInfo()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.SelectFleetGroup(fleet1Id))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            boolean reachedDock = false;
            for (int h = 0; h < 70; h++) {
                ackAllNotices(session);
                PlayerFleetView pf = findFleetById(active(session), fleet1Id);
                if (pf.tradeRoute() instanceof TradeRouteAssignment.Active tr
                        && tr.currentStopIndex() == 0
                        && tr.phase() == TradeRoutePhase.DOCKED) {
                    reachedDock = true;
                    break;
                }
                advanceOneHour(session);
            }
            assertThat(reachedDock)
                    .withFailMessage(() -> "fleet=" + findFleetById(active(session), fleet1Id)
                            + ", homeOres="
                            + active(session)
                                    .economy()
                                    .body("amnesty.p5")
                                    .orElseThrow()
                                    .ores()
                            + ", homeCap="
                            + active(session)
                                    .economy()
                                    .body("amnesty.p5")
                                    .orElseThrow()
                                    .storageCapacityPerOre())
                    .isTrue();
            dispatch(session, new GameCommand.OpenShipInfo());
            app.renderCpuFrameForTesting();
            assertTextDrawn(canvas, charset, 202, 100, 19, "Time remaining:5", 0xF9);
            assertTextDrawn(canvas, charset, 202, 108, 19, "Hub: offloading", 0xF9);
            dispatch(session, new GameCommand.OpenTradeRouteInspector());
            app.renderCpuFrameForTesting();
            assertTransparentTextDrawn(canvas, charset, 12, 185, 49, "Unloading at hub (5h left)", 0xF9);

            advanceOneHour(session);
            ackAllNotices(session);
            dispatch(session, new GameCommand.OpenShipInfo());
            app.renderCpuFrameForTesting();
            assertTextDrawn(canvas, charset, 202, 100, 19, "Time remaining:4", 0xF9);
            assertTextDrawn(canvas, charset, 202, 108, 19, "Hub: offloading", 0xF9);
            dispatch(session, new GameCommand.OpenTradeRouteInspector());
            app.renderCpuFrameForTesting();
            assertTransparentTextDrawn(canvas, charset, 12, 185, 49, "Unloading at hub (4h left)", 0xF9);

            // A manual launch during the stopover ends the route and restarts the alert.
            for (int tick = 0; tick < 30; tick++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().alertFlashStep()).isEqualTo(31);
            app.audioController().clearSfxHistoryForTesting();
            assertThat(dispatch(session, new GameCommand.OpenFleetControl()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(app.dispatchFromUi(new GameCommand.ToggleFleetLaunchOrDock(fleet1Id))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            assertThat(active(session).economy().messages().getLast().kind()).isEqualTo("TRADE_ROUTE_ENDED");
            assertThat(app.uiState().alertFlashStep()).isEqualTo(61);
            assertThat(app.audioController().sfxHistoryForTesting()).containsOnlyOnce("message");
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Ship Info detail card shows dwell Time remaining and compacts moon rows during docked trade stopovers while keeping flight ETA during transit")
    void shipInfoStopoverDwellCompactsMoonLocationAndSeparatesManualDocking(@TempDir Path tempDir) throws IOException {
        Path mediaDir = OriginalMediaAssumptions.assumeFirstMediaDir();

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        NewGameSeed seed = seedWithOresAndCredits(catalogue, 350_000L, 2_000L);
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.TRADE_ROUTES, true)
                .with(Improvement.KEYBOARD_INPUT, true);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(mediaDir);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session =
                PlaySession.forMediaTesting(catalogue, seed, prefs, MediaManifestLoader.loadDefault(), 915L, storage);
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(app, session);
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);
            CampaignView.Active activeState = active(session);

            var zeroOres = new CampaignResources(0, 0, 0, 0, 0, 0, 0, 0);
            PlayerFleetView manualDocked = new PlayerFleetView(
                    "1",
                    "Manual",
                    FleetKind.TRADE,
                    FleetStatus.DOCKED,
                    "amnesty.p5.m1",
                    "amnesty",
                    false,
                    false,
                    0,
                    0,
                    0,
                    0,
                    List.of(),
                    zeroOres,
                    List.of(),
                    10_000L,
                    0L,
                    true,
                    true,
                    new TradeRouteAssignment.None());
            var manualCanvas = new IndexedCanvas();
            FleetDesktopRenderer.renderShipInfoDetailCardForMobile(
                    manualCanvas, catalogue, charset, activeState, manualDocked);
            assertTextDrawn(manualCanvas, charset, 202, 70, 19, "Currently on:", 0xF9);
            assertTextDrawn(manualCanvas, charset, 202, 79, 19, "System: Amnesty", 0xF9);
            assertTextDrawn(manualCanvas, charset, 202, 89, 19, "Planet: New Earth", 0xF9);
            assertTextDrawn(manualCanvas, charset, 202, 99, 19, "Moon: Apollo", 0xF9);

            PlayerFleetView routeDocked = new PlayerFleetView(
                    "2",
                    "Trader",
                    FleetKind.TRADE,
                    FleetStatus.DOCKED,
                    "amnesty.p5.m1",
                    "amnesty",
                    false,
                    false,
                    0,
                    0,
                    0,
                    0,
                    List.of(),
                    zeroOres,
                    List.of(),
                    10_000L,
                    0L,
                    true,
                    true,
                    new TradeRouteAssignment.Active(
                            List.of("amnesty.p5", "amnesty.p5.m1"), 1, 1, TradeRoutePhase.DOCKED, 3, true));
            var dockedCanvas = new IndexedCanvas();
            FleetDesktopRenderer.renderShipInfoDetailCardForMobile(
                    dockedCanvas, catalogue, charset, activeState, routeDocked);
            assertTextDrawn(dockedCanvas, charset, 202, 68, 19, "Currently on:", 0xF9);
            assertTextDrawn(dockedCanvas, charset, 202, 76, 19, "System: Amnesty", 0xF9);
            assertTextDrawn(dockedCanvas, charset, 202, 84, 19, "Planet: New Earth", 0xF9);
            assertTextDrawn(dockedCanvas, charset, 202, 92, 19, "Moon: Apollo", 0xF9);
            assertTextDrawn(dockedCanvas, charset, 202, 100, 19, "Time remaining:3", 0xF9);
            assertTextDrawn(dockedCanvas, charset, 202, 108, 19, "Stop 2/2: load", 0xF9);

            PlayerFleetView routeFlying = new PlayerFleetView(
                    "3",
                    "Hauler",
                    FleetKind.TRADE,
                    FleetStatus.IN_TRANSIT,
                    "amnesty.p5.m1",
                    "amnesty",
                    false,
                    false,
                    7,
                    0,
                    0,
                    7,
                    List.of(),
                    zeroOres,
                    List.of(),
                    10_000L,
                    0L,
                    true,
                    true,
                    new TradeRouteAssignment.Active(
                            List.of("amnesty.p5", "amnesty.p5.m1"), 1, 1, TradeRoutePhase.FLYING, 0, true));
            var flyingCanvas = new IndexedCanvas();
            FleetDesktopRenderer.renderShipInfoDetailCardForMobile(
                    flyingCanvas, catalogue, charset, activeState, routeFlying);
            assertTextDrawn(flyingCanvas, charset, 202, 68, 19, "Destination:", 0xF9);
            assertTextDrawn(flyingCanvas, charset, 202, 76, 19, "System: Amnesty", 0xF9);
            assertTextDrawn(flyingCanvas, charset, 202, 84, 19, "Planet: New Earth", 0xF9);
            assertTextDrawn(flyingCanvas, charset, 202, 92, 19, "Moon: Apollo", 0xF9);
            assertTextDrawn(flyingCanvas, charset, 202, 100, 19, "Time remaining:7", 0xF9);
            assertTextDrawn(flyingCanvas, charset, 202, 108, 19, "Transit: stop 2/2", 0xF9);

            // Multi-system 3-stop inspector footer accumulates ordered system names and captures hub name in one pass
            PlayerFleetView multiSystemFleet = new PlayerFleetView(
                    "9",
                    "Star Hauler",
                    FleetKind.TRADE,
                    FleetStatus.ORBITING,
                    "phoenix.p2",
                    "phoenix",
                    false,
                    false,
                    0,
                    0,
                    0,
                    0,
                    List.of(),
                    zeroOres,
                    List.of(),
                    10_000L,
                    0L,
                    true,
                    true,
                    new TradeRouteAssignment.Active(
                            List.of("amnesty.p5", "phoenix.p2", "mirach.p1"), 1, 1, TradeRoutePhase.FLYING, 0, false));
            ColonyEconomyView eco = activeState.economy();
            ColonyEconomyView ecoWithMulti = ColonyEconomyView.builder()
                    .selectedBodyId(eco.selectedBodyId())
                    .terminalHomeLoss(eco.terminalHomeLoss())
                    .treasuryCarry(eco.treasuryCarry())
                    .bodies(eco.bodies())
                    .facilities(eco.facilities())
                    .personnel(eco.personnel())
                    .spaceLocal(eco.spaceLocal())
                    .homeItemStock(eco.homeItemStock())
                    .research(eco.research())
                    .manufacturing(eco.manufacturing())
                    .recon(eco.recon())
                    .messages(eco.messages())
                    .fleets(rosterWithSelection("9", List.of(multiSystemFleet)))
                    .starMap(eco.starMap())
                    .diplomacy(eco.diplomacy())
                    .stationExpansionEnabled(eco.stationExpansionEnabled())
                    .starterTasks(eco.starterTasks())
                    .colonisationEditor(eco.colonisationEditor())
                    .mainComputer(eco.mainComputer())
                    .spaceCombat(eco.spaceCombat())
                    .groundCombat(eco.groundCombat())
                    .build();
            CampaignView.Active activeMulti = new CampaignView.Active(
                    activeState.campaignId(),
                    activeState.hero(),
                    activeState.date(),
                    activeState.opportunityCounter(),
                    activeState.resources(),
                    activeState.facilityCount(),
                    activeState.storyGrade(),
                    activeState.elapsedHours(),
                    activeState.lastCommandElapsedHours(),
                    activeState.owedHourPending(),
                    activeState.knownBodies(),
                    activeState.localForces(),
                    activeState.pendingNotice(),
                    ecoWithMulti);
            var inspectorCanvas = new IndexedCanvas();
            TradeRouteInspectorRenderer.render(
                    inspectorCanvas,
                    new VgaDac(),
                    app.mediaRoles(),
                    admitted,
                    catalogue,
                    charset,
                    activeMulti,
                    app.textCatalogue());
            assertTransparentTextDrawn(inspectorCanvas, charset, 12, 175, 49, "3 stops: Amnesty/Phoenix/Mirach", 0xF9);
            assertTransparentTextDrawn(
                    inspectorCanvas, charset, 12, 185, 49, "CIRCLING: New Earth storage full!", 0xFC);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName("FleetUiState stores trade route draft as immutable list shared with visual snapshots")
    void tradeRouteDraftStopsReusesImmutableListAndIsolatesSnapshots() {
        var uiState = new FleetUiState();
        List<String> initial = uiState.tradeRouteDraftStops();
        assertThat(initial).isEmpty();
        assertThat(uiState.tradeRouteDraftStops()).isSameAs(initial);
        assertThat(uiState.snapshot().tradeRouteDraftStops()).isSameAs(initial);
        assertThat(uiState.undoTradeRouteDraftStop()).isFalse();

        assertThat(uiState.addTradeRouteDraftStop("amnesty.p5")).isTrue();
        List<String> oneStop = uiState.tradeRouteDraftStops();
        assertThat(oneStop).containsExactly("amnesty.p5");
        assertThat(uiState.tradeRouteDraftStops()).isSameAs(oneStop);
        FleetUiState.FleetVisualSnapshot snapOne = uiState.snapshot();
        assertThat(snapOne.tradeRouteDraftStops()).isSameAs(oneStop);

        // Duplicate rejected without mutating draft
        assertThat(uiState.addTradeRouteDraftStop("amnesty.p5")).isFalse();
        assertThat(uiState.tradeRouteDraftStops()).isSameAs(oneStop);

        // Add up to 5 stops, reject 6th
        assertThat(uiState.addTradeRouteDraftStop("amnesty.p5.m1")).isTrue();
        assertThat(uiState.addTradeRouteDraftStop("amnesty.p1")).isTrue();
        assertThat(uiState.addTradeRouteDraftStop("amnesty.p2")).isTrue();
        assertThat(uiState.addTradeRouteDraftStop("amnesty.p3")).isTrue();
        assertThat(uiState.addTradeRouteDraftStop("amnesty.p4")).isFalse();

        List<String> fiveStops = uiState.tradeRouteDraftStops();
        assertThat(fiveStops).containsExactly("amnesty.p5", "amnesty.p5.m1", "amnesty.p1", "amnesty.p2", "amnesty.p3");
        assertThat(uiState.snapshot().tradeRouteDraftStops()).isSameAs(fiveStops);
        assertThat(snapOne.tradeRouteDraftStops()).containsExactly("amnesty.p5");

        // Returned list is unmodifiable and null stop rejected
        assertThatThrownBy(() -> fiveStops.add("amnesty.p4")).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> uiState.addTradeRouteDraftStop(null)).isInstanceOf(NullPointerException.class);

        // Undo step-by-step down to 1 -> 0 returns to shared empty list and isolates snapshots
        assertThat(uiState.undoTradeRouteDraftStop()).isTrue();
        assertThat(uiState.tradeRouteDraftStops())
                .containsExactly("amnesty.p5", "amnesty.p5.m1", "amnesty.p1", "amnesty.p2");
        assertThat(snapOne.tradeRouteDraftStops()).containsExactly("amnesty.p5");
        assertThat(uiState.undoTradeRouteDraftStop()).isTrue();
        assertThat(uiState.undoTradeRouteDraftStop()).isTrue();
        assertThat(uiState.undoTradeRouteDraftStop()).isTrue();
        assertThat(uiState.tradeRouteDraftStops()).containsExactly("amnesty.p5");
        assertThat(uiState.undoTradeRouteDraftStop()).isTrue();
        assertThat(uiState.tradeRouteDraftStops()).isSameAs(initial);
        assertThat(uiState.snapshot().tradeRouteDraftStops()).isSameAs(initial);
        assertThat(uiState.undoTradeRouteDraftStop()).isFalse();

        assertThat(uiState.addTradeRouteDraftStop("amnesty.p5")).isTrue();
        uiState.clearTradeRouteDraft();
        assertThat(uiState.tradeRouteDraftStops()).isSameAs(initial);
        assertThat(uiState.snapshot().tradeRouteDraftStops()).isSameAs(initial);

        assertThat(uiState.addTradeRouteDraftStop("phoenix.p2")).isTrue();
        uiState.resetAll();
        assertThat(uiState.tradeRouteDraftStops()).isEmpty();
    }

    @Test
    @DisplayName(
            "FleetDesktopRenderer.resolveTradeFleetSelection resolves single-pass trade fleet neighbours and fallback selection")
    void resolveTradeFleetSelectionHandlesEmptySingleInterleavedAndFallback() {
        assertThat(FleetDesktopRenderer.resolveTradeFleetSelection(FleetRosterView.empty()))
                .isSameAs(FleetDesktopRenderer.TradeFleetSelection.EMPTY);
        assertThat(FleetDesktopRenderer.TradeFleetSelection.EMPTY.hasPrevious()).isFalse();
        assertThat(FleetDesktopRenderer.TradeFleetSelection.EMPTY.hasNext()).isFalse();

        PlayerFleetView army1 = fleetStub("1", FleetScreenHotspots.KIND_ARMY);
        PlayerFleetView carrier2 = fleetStub("2", FleetScreenHotspots.KIND_CARRIER);
        FleetRosterView nonTradeRoster = rosterWithSelection("1", List.of(army1, carrier2));
        assertThat(FleetDesktopRenderer.resolveTradeFleetSelection(nonTradeRoster))
                .isSameAs(FleetDesktopRenderer.TradeFleetSelection.EMPTY);

        PlayerFleetView trade3 = fleetStub("3", FleetScreenHotspots.KIND_TRADE);
        assertThat(FleetDesktopRenderer.resolveTradeFleetSelection(rosterWithSelection("3", List.of(trade3))))
                .isEqualTo(new FleetDesktopRenderer.TradeFleetSelection.Selected(trade3, "", ""));

        PlayerFleetView trade4 = fleetStub("4", FleetScreenHotspots.KIND_TRADE);
        PlayerFleetView trade5 = fleetStub("5", FleetScreenHotspots.KIND_TRADE);
        List<PlayerFleetView> interleaved = List.of(army1, trade3, carrier2, trade4, trade5);

        assertThat(FleetDesktopRenderer.resolveTradeFleetSelection(rosterWithSelection("3", interleaved)))
                .isEqualTo(new FleetDesktopRenderer.TradeFleetSelection.Selected(trade3, "", "4"));
        assertThat(FleetDesktopRenderer.resolveTradeFleetSelection(rosterWithSelection("4", interleaved)))
                .isEqualTo(new FleetDesktopRenderer.TradeFleetSelection.Selected(trade4, "3", "5"));
        assertThat(FleetDesktopRenderer.resolveTradeFleetSelection(rosterWithSelection("5", interleaved)))
                .isEqualTo(new FleetDesktopRenderer.TradeFleetSelection.Selected(trade5, "4", ""));
        // Non-trade selection, blank selection, and unknown ID fall back to first Trade fleet
        for (String fallbackSelection : List.of("1", "", "999")) {
            assertThat(FleetDesktopRenderer.resolveTradeFleetSelection(
                            rosterWithSelection(fallbackSelection, interleaved)))
                    .isEqualTo(new FleetDesktopRenderer.TradeFleetSelection.Selected(trade3, "", "4"));
        }
        assertThatThrownBy(() -> FleetDesktopRenderer.resolveTradeFleetSelection(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new FleetDesktopRenderer.TradeFleetSelection.Selected(null, "", ""))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new FleetDesktopRenderer.TradeFleetSelection.Selected(trade3, null, ""))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new FleetDesktopRenderer.TradeFleetSelection.Selected(trade3, "", null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName(
            "DesktopWorldTextCatalogue.resolveSystemDisplayName resolves system names from planets, moons, bare IDs, and empty/null inputs")
    void resolveSystemDisplayNameHandlesBodiesSystemsAndEdgeCases() {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        assertThat(DesktopWorldTextCatalogue.resolveSystemDisplayName(catalogue, "amnesty.p5"))
                .isEqualTo("Amnesty");
        assertThat(DesktopWorldTextCatalogue.resolveSystemDisplayName(catalogue, "amnesty.p5.m1"))
                .isEqualTo("Amnesty");
        assertThat(DesktopWorldTextCatalogue.resolveSystemDisplayName(catalogue, "phoenix.p2"))
                .isEqualTo("Phoenix");
        assertThat(DesktopWorldTextCatalogue.resolveSystemDisplayName(catalogue, "amnesty"))
                .isEqualTo("Amnesty");
        assertThat(DesktopWorldTextCatalogue.resolveSystemDisplayName(catalogue, "phoenix"))
                .isEqualTo("Phoenix");
        assertThat(DesktopWorldTextCatalogue.resolveSystemDisplayName(catalogue, "foo.p1"))
                .isEqualTo("Foo");
        assertThat(DesktopWorldTextCatalogue.resolveSystemDisplayName(catalogue, ""))
                .isEmpty();
        assertThat(DesktopWorldTextCatalogue.resolveSystemDisplayName(catalogue, null))
                .isEmpty();
        assertThatThrownBy(() -> DesktopWorldTextCatalogue.resolveSystemDisplayName(null, "amnesty.p5"))
                .isInstanceOf(NullPointerException.class);
    }

    private static FleetRosterView rosterWithSelection(String selectedMobileFleetId, List<PlayerFleetView> fleets) {
        return new FleetRosterView(
                true,
                List.of(true, true, true, true),
                FleetListMode.MOBILE,
                selectedMobileFleetId,
                "",
                fleets,
                new NewFleetEditorView.None(),
                new DestinationPickerView.None(),
                false);
    }

    private static PlayerFleetView fleetStub(String id, int kindNumber) {
        return new PlayerFleetView(
                id,
                "Fleet " + id,
                kindNumber == FleetScreenHotspots.KIND_TRADE ? FleetKind.TRADE : FleetKind.ARMY,
                FleetStatus.ORBITING,
                "amnesty.p5",
                "amnesty",
                false,
                false,
                0,
                0,
                0,
                0,
                List.of(),
                new CampaignResources(0, 0, 0, 0, 0, 0, 0, 0),
                List.of(),
                500L,
                0L,
                true,
                true,
                TradeRouteAssignment.NONE);
    }

    private static List<String> prepareTradeFleetScenario(
            PlaySession session, FileSaveStorage storage, DefinitionCatalogue catalogue) {
        dispatch(session, new GameCommand.OpenPersonnel());
        dispatch(session, new GameCommand.HireCandidate("thomas-dempsey"));
        dispatch(session, new GameCommand.HireCandidate("bruce-jordan"));
        dispatch(session, new GameCommand.ReturnToCommandRoom());
        dispatch(session, new GameCommand.OpenCampaignDisk());
        dispatch(session, new GameCommand.RequestSave(1, "route-base"));
        CampaignSnapshot baseSnap =
                ((SaveStorage.LoadResult.Loaded) storage.read(new SaveSlot.ManualSlot(1), catalogue)).snapshot();

        CampaignSnapshot readySnap = prepareSnapshot(catalogue, baseSnap);
        storage.write(new SaveSlot.ManualSlot(2), SaveKind.MANUAL, readySnap);
        dispatch(session, new GameCommand.OpenCampaignDisk());
        dispatch(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(2)));

        // Create Trade Group 1 ("Route A") with 1 Transfer Ship + 1 Miner Station and claim Apollo + wait for ore.
        dispatch(session, new GameCommand.OpenShipInfo());
        dispatch(session, new GameCommand.OpenNewFleetEditor());
        dispatch(session, new GameCommand.SetNewFleetEditorName("Route A"));
        dispatch(session, new GameCommand.CycleNewFleetEditorKind());
        dispatch(session, new GameCommand.CommitNewFleetGroup());
        String fleet1Id =
                active(session).economy().fleets().playerFleets().getFirst().id();
        dispatch(session, new GameCommand.AdjustGroupUnit(fleet1Id, FleetEquipmentCategory.TRADE_SHIPS, 0, 1));
        dispatch(session, new GameCommand.AdjustGroupAttachment(fleet1Id, FleetEquipmentCategory.TRADE_SHIPS, 0, 3, 1));
        dispatch(session, new GameCommand.OpenFleetControl());
        dispatch(session, new GameCommand.ToggleFleetLaunchOrDock(fleet1Id));
        dispatch(session, new GameCommand.OpenDestinationPicker());
        dispatch(session, new GameCommand.OrderFleetMove(fleet1Id, "amnesty.p5.m1"));
        for (int h = 0; h < 20; h++) {
            ackAllNotices(session);
            if (findFleetById(active(session), fleet1Id).status() == FleetStatus.ORBITING) {
                break;
            }
            advanceOneHour(session);
        }
        dispatch(session, new GameCommand.DeployMinerStation("amnesty.p5.m1"));
        ackAllNotices(session);

        // Return Route A back to New Earth so Route creation & cycling start cleanly from Home.
        dispatch(session, new GameCommand.OpenDestinationPicker());
        dispatch(session, new GameCommand.OrderFleetMove(fleet1Id, "amnesty.p5"));
        for (int h = 0; h < 20; h++) {
            ackAllNotices(session);
            if (findFleetById(active(session), fleet1Id).status() == FleetStatus.ORBITING) {
                break;
            }
            advanceOneHour(session);
        }
        dispatch(session, new GameCommand.OpenFleetControl());
        dispatch(session, new GameCommand.ToggleFleetLaunchOrDock(fleet1Id));
        ackAllNotices(session);

        // Wait until Apollo mines some ore cleanly.
        for (int h = 0; h < 24; h++) {
            var apollo = active(session).economy().body("amnesty.p5.m1").orElseThrow();
            CampaignResources ores = apollo.ores();
            long total =
                    ores.detoxin() + ores.energon() + ores.kremir() + ores.lepitium() + ores.raenium() + ores.texon();
            if (total >= 20L) {
                break;
            }
            advanceOneHour(session);
            ackAllNotices(session);
        }

        // Create second idle Trade Group ("Reserve Hauler") at New Earth.
        dispatch(session, new GameCommand.OpenShipInfo());
        dispatch(session, new GameCommand.OpenNewFleetEditor());
        dispatch(session, new GameCommand.SetNewFleetEditorName("Reserve Hauler"));
        dispatch(session, new GameCommand.CycleNewFleetEditorKind());
        dispatch(session, new GameCommand.CommitNewFleetGroup());
        String fleet2Id =
                active(session).economy().fleets().playerFleets().getLast().id();
        dispatch(session, new GameCommand.AdjustGroupUnit(fleet2Id, FleetEquipmentCategory.TRADE_SHIPS, 0, 1));
        return List.of(fleet1Id, fleet2Id);
    }

    private static CampaignSnapshot prepareSnapshot(DefinitionCatalogue catalogue, CampaignSnapshot base) {
        var updatedBodies =
                new ArrayList<BodyKnowledge>(base.universe().bodies().size());
        for (var bk : base.universe().bodies()) {
            if ("amnesty.p5.m1".equals(bk.body().toBodyId().value())
                    || "amnesty.p2".equals(bk.body().toBodyId().value())) {
                updatedBodies.add(new BodyKnowledge(bk.body(), true, 20, true));
            } else {
                updatedBodies.add(bk);
            }
        }
        var universe = new UniverseKnowledge(
                base.universe().names(),
                base.universe().systems(),
                base.universe().planets(),
                updatedBodies);
        var inventions = new ArrayList<InventionEntry>(base.inventions().size());
        for (var inv : base.inventions()) {
            String id = inv.id().value();
            if ("satellite".equals(id)
                    || "trade-ship".equals(id)
                    || "miner-station".equals(id)
                    || "transfer-ship".equals(id)
                    || "miner-droid".equals(id)) {
                inventions.add(new InventionEntry(inv.id(), ResearchKnowledge.DONE, -1));
            } else {
                inventions.add(inv);
            }
        }
        OpeningRecords recs = base.strategic().records();
        var researchWork = new LinkedHashMap<>(recs.researchWork());
        for (String id : List.of("satellite", "trade-ship", "miner-station", "transfer-ship", "miner-droid")) {
            researchWork.put(id, 0);
        }
        var items = new LinkedHashMap<>(recs.items());
        items.put("transfer-ship", 2);
        items.put("miner-station", 1);
        var updatedRecs = new OpeningRecords(
                recs.colonies(),
                recs.deployments(),
                recs.retainedConstructionPower(),
                recs.candidateMemory(),
                researchWork,
                recs.queue(),
                recs.pieceWork(),
                items,
                recs.localAvailability());
        var strategic = new StrategicState(
                base.strategic().politics(),
                base.strategic().forces(),
                updatedRecs,
                base.strategic().economy());
        var updatedFacilities = new ArrayList<CampaignSnapshot.FacilityEntry>(base.facilities());
        long nextSeq = base.facilityAllocatorLastSequence();
        boolean hasHomeSpaceport = updatedFacilities.stream()
                .anyMatch(f -> "spaceport".equals(f.installation().type().value())
                        && "amnesty.p5"
                                .equals(f.installation()
                                        .site()
                                        .body()
                                        .toBodyId()
                                        .value()));
        if (!hasHomeSpaceport) {
            var spType = catalogue.facilityTypes().stream()
                    .map(f -> f.id())
                    .filter(id -> "spaceport".equals(id.value()))
                    .findFirst()
                    .orElseThrow();
            var homeBody = base.facilities().getFirst().installation().site().body();
            nextSeq++;
            updatedFacilities.add(new CampaignSnapshot.FacilityEntry(
                    nextSeq,
                    new FacilityInstallation(
                            spType,
                            new FacilityInstallation.Site(homeBody, 5, 5),
                            new FacilityInstallation.Work(0, 100),
                            new FacilityInstallation.Operation(true, 0, 0, 100))));
        }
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
                universe,
                updatedFacilities,
                nextSeq,
                inventions,
                base.noticeAllocatorLastSequence(),
                strategic);
    }

    private static NewGameSeed seedWithOresAndCredits(DefinitionCatalogue catalogue, long credits, long eachHomeOre)
            throws IOException {
        try (var in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            assertThat(in).isNotNull();
            String raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            raw = raw.replaceFirst("\"credits\":\\s*\\d+", "\"credits\": " + credits);
            raw = raw.replaceFirst("\"capacityThousands\":\\s*0", "\"capacityThousands\": 5");
            String zeroOres = """
                    "homeOres": {
                            "detoxin": 0,
                            "energon": 0,
                            "kremir": 0,
                            "lepitium": 0,
                            "raenium": 0,
                            "texon": 0""";
            String stockedOres = """
                    "homeOres": {
                            "detoxin": %1$d,
                            "energon": %1$d,
                            "kremir": %1$d,
                            "lepitium": %1$d,
                            "raenium": %1$d,
                            "texon": %1$d""".formatted(eachHomeOre);
            assertThat(raw).contains(zeroOres);
            NewGameSeed decoded = NewGameSeedLoader.decode(
                    raw.replace(zeroOres, stockedOres).getBytes(StandardCharsets.UTF_8), catalogue);
            StartingForces unlockedForces = new StartingForces(
                    decoded.forces().localForces(),
                    decoded.forces().garrisons(),
                    decoded.forces().foreignForces(),
                    true,
                    List.of(true, true, true, true));
            return new NewGameSeed(
                    decoded.catalogueSetId(),
                    decoded.catalogueFingerprint(),
                    decoded.date(),
                    decoded.credits(),
                    decoded.homeOres(),
                    decoded.productionRate(),
                    decoded.storyGrade(),
                    decoded.universe(),
                    decoded.inventions(),
                    decoded.politics(),
                    unlockedForces,
                    decoded.records());
        }
    }

    private static void clickToolbarCommandSlot(DesktopApplication app, PlaySession session, ToolbarCommand command) {
        ToolbarSlots toolbar =
                DesktopToolbarResolver.activeToolbar(session.catalogue(), session.projection(), app.uiState());
        int idx = toolbar.indexOf(command)
                .orElseThrow(() -> new AssertionError("Toolbar command " + command + " not present in active toolbar"));
        int targetPage = idx / ToolbarSlots.SLOTS_PER_PAGE;
        if (app.uiState().toolbarPage() != targetPage) {
            clickScene(app, 304, 16);
        }
        int slot = idx % ToolbarSlots.SLOTS_PER_PAGE;
        clickScene(app, (slot * 48) + 24, 16);
    }

    private static void clickStarMapBodyLeft(
            DesktopApplication app, DefinitionCatalogue catalogue, PlaySession session, String bodyId) {
        var placement =
                StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                                catalogue, active(session), app.uiState().survey())
                        .stream()
                        .filter(p -> bodyId.equals(p.bodyId()))
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("Missing star map body placement for " + bodyId));
        clickScene(app, placement.x() + (placement.size() / 2), placement.y() + (placement.size() / 2));
    }

    private static void clickStarMapBodyRight(
            DesktopApplication app, DefinitionCatalogue catalogue, PlaySession session, String bodyId) {
        var placement =
                StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                                catalogue, active(session), app.uiState().survey())
                        .stream()
                        .filter(p -> bodyId.equals(p.bodyId()))
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("Missing star map body placement for " + bodyId));
        rightClickScene(app, placement.x() + (placement.size() / 2), placement.y() + (placement.size() / 2));
    }

    private static PlayerFleetView findFleetById(CampaignView.Active active, String fleetId) {
        return active.economy().fleets().playerFleets().stream()
                .filter(f -> fleetId.equals(f.id()))
                .findFirst()
                .orElseThrow();
    }

    private static void assertFilledRect(IndexedCanvas actual, int x, int y, int w, int h, int index) {
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                assertThat(actual.pixelAt(x + dx, y + dy))
                        .as("Expected pixel 0x%02X at (%d,%d)", index, x + dx, y + dy)
                        .isEqualTo(index);
            }
        }
    }

    private static void assertAddTradeRouteBannerDrawn(IndexedCanvas actual, CharsetGlyphSheet charset, int x, int y) {
        String banner = TextCatalogueLoader.loadEnglish().get(TextKey.ROUTE_BUILDER_BANNER);
        var ref = new IndexedCanvas();
        CharsetBlitter.drawText6x8(ref, charset, x, y, 18, banner, 0xFC);
        int widthPx = 18 * CharsetGlyphSheet.GLYPH_WIDTH;
        for (int dy = 0; dy < CharsetGlyphSheet.GLYPH_HEIGHT; dy++) {
            for (int dx = 0; dx < widthPx; dx++) {
                assertThat(actual.pixelAt(x + dx, y + dy))
                        .as("ADD TRADE ROUTE pixel mismatch at (%d,%d)", x + dx, y + dy)
                        .isEqualTo(ref.pixelAt(x + dx, y + dy));
            }
        }
    }

    private static void assertTransparentTextDrawn(
            IndexedCanvas actual, CharsetGlyphSheet charset, int x, int y, int widthChars, String text, int colour) {
        var ref = new IndexedCanvas();
        ref.fillRect(x, y, widthChars * 6, 8, 0x00);
        CharsetBlitter.drawTransparentText6x8(ref, charset, x, y, widthChars, text, colour);
        for (int dy = 0; dy < 8 && (y + dy) < IndexedCanvas.HEIGHT; dy++) {
            for (int dx = 0; dx < widthChars * 6 && (x + dx) < IndexedCanvas.WIDTH; dx++) {
                int refPx = ref.pixelAt(x + dx, y + dy);
                if (refPx != 0x00) {
                    assertThat(actual.pixelAt(x + dx, y + dy))
                            .as("Pixel mismatch at (%d,%d) for '%s'", x + dx, y + dy, text)
                            .isEqualTo(refPx);
                }
            }
        }
    }

    private static void assertTextDrawn(
            IndexedCanvas actual, CharsetGlyphSheet charset, int x, int y, int widthChars, String text, int colour) {
        var ref = new IndexedCanvas();
        ref.fillRect(x, y, widthChars * 6, 8, 0x00);
        CharsetBlitter.drawText6x8(ref, charset, x, y, widthChars, text, colour);
        for (int dy = 0; dy < 8 && (y + dy) < IndexedCanvas.HEIGHT; dy++) {
            for (int dx = 0; dx < widthChars * 6 && (x + dx) < IndexedCanvas.WIDTH; dx++) {
                int refPx = ref.pixelAt(x + dx, y + dy);
                if (refPx != 0x00) {
                    assertThat(actual.pixelAt(x + dx, y + dy))
                            .as("Pixel mismatch at (%d,%d) for '%s'", x + dx, y + dy, text)
                            .isEqualTo(refPx);
                }
            }
        }
    }

    private static boolean matchesPictureRegion(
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
                if (actual.pixelAt(dstX + dx, dstY + dy) != expected) {
                    return false;
                }
            }
        }
        return true;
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
        String previousNoticeId = null;
        for (int drained = 0; drained <= MAX_DRAIN_NOTICES; drained++) {
            PendingNoticeView pn = active(session).pendingNotice();
            if (pn instanceof PendingNoticeView.None) {
                return;
            }
            if (drained == MAX_DRAIN_NOTICES) {
                throw new AssertionError(
                        "Exceeded " + MAX_DRAIN_NOTICES + " notice acknowledgements; last pending notice: " + pn);
            }
            String id = switch (pn) {
                case PendingNoticeView.IdeaReady n -> n.noticeId();
                case PendingNoticeView.CourseCompleted n -> n.noticeId();
                case PendingNoticeView.CivilNotice n -> n.noticeId();
                case PendingNoticeView.DiscoveryPrompt n -> n.noticeId();
                case PendingNoticeView.LocalJobReturned n -> n.noticeId();
                case PendingNoticeView.ResearchCompleted n -> n.noticeId();
                case PendingNoticeView.ResearchAdvisory n -> n.noticeId();
                case PendingNoticeView.MoonExploration n -> n.noticeId();
                case PendingNoticeView.ReconNotice n -> n.noticeId();
                case PendingNoticeView.SatelliteTheft n -> n.noticeId();
                case PendingNoticeView.FirstContact n -> n.noticeId();
                case PendingNoticeView.StoryMessageLine n -> n.noticeId();
                case PendingNoticeView.ColonyFounded founded -> founded.noticeId();
                case PendingNoticeView.CampaignAlert alert -> alert.noticeId();
                case PendingNoticeView.None _ -> "";
            };
            assertThat(id)
                    .as("AcknowledgeNotice did not clear or advance notice %s", pn)
                    .isNotEqualTo(previousNoticeId);
            previousNoticeId = id;
            CommandOutcome outcome = dispatch(session, new GameCommand.AcknowledgeNotice(id));
            assertThat(outcome.status())
                    .as("Expected AcknowledgeNotice(%s) to succeed for %s, got %s", id, pn, outcome)
                    .isEqualTo(CommandStatus.APPLIED);
        }
    }

    private static CommandOutcome dispatch(PlaySession session, GameCommand cmd) {
        return session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, cmd));
    }

    private static CampaignView.Active active(PlaySession session) {
        return (CampaignView.Active) session.projection().campaign();
    }

    private static void parkCursor(DesktopApplication app) {
        var vp = new SceneViewport(320, 200, 1280, 800).sceneToViewport(319.5, 199.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1280, 800);
    }

    private static void clickScene(DesktopApplication app, int sx, int sy) {
        var vp = new SceneViewport(320, 200, 1280, 800).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1280, 800);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, vp.x(), vp.y(), 1280, 800);
        app.processPointerObservation(0, vp.x(), vp.y(), 1280, 800);
    }

    private static void rightClickScene(DesktopApplication app, int sx, int sy) {
        var vp = new SceneViewport(320, 200, 1280, 800).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1280, 800);
        app.processPointerObservation(PointerButtons.RIGHT_BUTTON_BIT, vp.x(), vp.y(), 1280, 800);
        app.processPointerObservation(0, vp.x(), vp.y(), 1280, 800);
    }
}
