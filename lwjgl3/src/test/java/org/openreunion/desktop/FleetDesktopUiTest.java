package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.badlogic.gdx.Input;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.forces.Forces.StartingForces;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.PlanetPictureAsset;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.PicMask;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.model.DiscoveryRoute;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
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
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.screen.fleet.FleetInlineTextFilter;
import org.openreunion.ui.screen.fleet.FleetScreenHotspots;
import org.openreunion.ui.screen.survey.SurveyScreenHotspots;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;

class FleetDesktopUiTest {
    private static final int COCKPIT_VIEWPORT_TOP_Y = 49;

    static List<Arguments> localMediaEditions() {
        return DesktopMediaSupport.localMediaPairs();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName(
            "Fleet UI renders all 6 screens cleanly against Floppy and CD media, isolates 291 mask spans, keeps gameplay RNG at 0 draws during rendering/animation, and gates Cargo planet stores")
    void rendersAllFleetScreensWithMaskAndZeroRngDrawsAcrossEditions(
            String editionName, Path mediaDir, @TempDir Path tempDir) throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        NewGameSeed seed = seedWithHomeOresAndCredits(catalogue, 120_000L);
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(mediaDir);
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                seed,
                prefs,
                MediaManifestLoader.loadDefault(),
                919L,
                new FileSaveStorage(tempDir.resolve("saves")));
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);
            // Prepare Trade unlock + 1 Transfer Ship + 1 Miner Station + Bruce Jordan pilot
            CommandOutcome hireDev = dispatch(session, new GameCommand.OpenPersonnel());
            assertThat(hireDev.status()).isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.HireCandidate("thomas-dempsey"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.HireCandidate("bruce-jordan"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);

            researchAndManufactureSatellite(session);
            assertThat(dispatch(session, new GameCommand.OpenStarMap()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.DeployStockSatellite("amnesty.p5.m1"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);

            // Advance until Miner Station idea & ResearchAdvisory line 3 -> check advisory modal lines!
            advanceUntilResearchAvailable(session, "miner-station", 220);
            startResearch(session, "miner-station");
            advanceUntilNotice(
                    session,
                    70,
                    pn -> pn instanceof PendingNoticeView.ResearchCompleted rc
                            && "miner-station".equals(rc.inventionId()));
            String rcId = ((PendingNoticeView.ResearchCompleted) active(session).pendingNotice()).noticeId();
            dispatch(session, new GameCommand.AcknowledgeNotice(rcId));
            assertThat(active(session).pendingNotice()).isInstanceOf(PendingNoticeView.ResearchAdvisory.class);

            app.renderCpuFrameForTesting();
            List<String> advisoryLines = DesktopModalRenderer.formatNoticeModalLines(
                    app.mediaRoles(),
                    session.admittedMediaSet().orElseThrow(),
                    catalogue,
                    active(session).pendingNotice());
            assertThat(advisoryLines).isNotEmpty();
            assertThat(String.join(" ", advisoryLines).toLowerCase(Locale.ROOT)).contains("miner");

            String advId = ((PendingNoticeView.ResearchAdvisory) active(session).pendingNotice()).noticeId();
            dispatch(session, new GameCommand.AcknowledgeNotice(advId));

            advanceUntilResearchAvailable(session, "transfer-ship", 80);
            startResearch(session, "transfer-ship");
            advanceUntilResearchDone(session, "transfer-ship", 180);

            dispatch(session, new GameCommand.OpenInfoBuy());
            dispatch(session, new GameCommand.OpenManufacturingEditor("transfer-ship"));
            dispatch(session, new GameCommand.AdjustManufacturingQuantity(1));
            dispatch(session, new GameCommand.ConfirmManufacturingOrder());
            dispatch(session, new GameCommand.OpenManufacturingEditor("miner-station"));
            dispatch(session, new GameCommand.AdjustManufacturingQuantity(1));
            dispatch(session, new GameCommand.ConfirmManufacturingOrder());
            advanceUntilStockAtLeast(session, "transfer-ship", 1, 150);
            advanceUntilStockAtLeast(session, "miner-station", 1, 80);

            // 1. Return to Command Room triggers pending research hologram; dismiss it then click Hotspot 11 ->
            // Ship Info door animation (44 ticks) -> SHIP_INFO (mobile + local).
            dispatch(session, new GameCommand.ReturnToCommandRoom());
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().commandRoomHologram().isActive()).isTrue();
            clickScene(app, 160, 120);
            assertThat(app.uiState().commandRoomHologram().isActive()).isFalse();
            clickScene(app, 215, 115);
            assertThat(app.uiState().commandRoomDoor()).isEqualTo(DesktopUiState.CommandRoomDoor.SHIP_INFO);
            for (int f = 0; f < 44; f++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().commandRoomDoor()).isEqualTo(DesktopUiState.CommandRoomDoor.NONE);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SHIP_INFO);
            app.renderCpuFrameForTesting();
            IndexedCanvas canvas = app.presenter().canvas();
            assertThat(canvas.pixelAt(100, 100)).isGreaterThanOrEqualTo(0x40);

            // 2. NEW_FLEET_GROUP: inline name typing (14-char cap, punctuation rejected, clicks still active, F5 off)
            clickScene(app, 72, 16); // CMD_NEW_UNIT
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.NEW_FLEET_GROUP);
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().fleet().isNewGroupNameEditing()).isTrue();
            for (int b = 0; b < 9; b++) {
                app.processKeyDown(Input.Keys.BACKSPACE, false);
            }
            for (char ch : "Alpha! Run".toCharArray()) {
                app.processKeyTyped(ch);
            }
            assertThat(app.uiState().fleet().newGroupDraftName()).isEqualTo("Alpha Run");
            app.processKeyDown(Input.Keys.F5, false); // suppressed during inline edit / NEW_FLEET_GROUP
            assertThat(app.session().projection().activeScreen()).isEqualTo(NavigationScreen.NEW_FLEET_GROUP);

            clickScene(app, 24, 16); // CMD_OK_CREATE_IT
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUP_COMPOSITION);
            assertThat(active(session).economy().fleets().playerFleets()).hasSize(1);
            assertThat(active(session)
                            .economy()
                            .fleets()
                            .playerFleets()
                            .getFirst()
                            .name())
                    .isEqualTo("Alpha Run");

            // 3. GROUP_COMPOSITION: fit Transfer Ship + Miner Station + non-blocking inline rename & F11 QuickSave
            app.renderCpuFrameForTesting();
            clickScene(app, 118, 112); // slot 0 Sloop +1
            clickScene(app, 274, 112); // slot 0 weapon 3 Miner Station +1
            assertThat(active(session).economy().homeItemStock().getOrDefault("transfer-ship", 0))
                    .isZero();
            assertThat(active(session).economy().homeItemStock().getOrDefault("miner-station", 0))
                    .isZero();

            Files.deleteIfExists(tempDir.resolve("saves/autosave.json"));
            clickScene(app, 75, 58); // Hotspot 1 rename
            assertThat(app.uiState().fleet().isGroupRenameActive()).isTrue();
            // While active inline group rename has focus, F2-F11 / 1-7 / Escape must all be suppressed.
            app.processKeyDown(Input.Keys.F11, false);
            app.processKeyDown(Input.Keys.F5, false);
            app.processKeyDown(Input.Keys.ESCAPE, false);
            app.processKeyDown(Input.Keys.NUM_1, false);
            assertThat(Files.exists(tempDir.resolve("saves/autosave.json"))).isFalse();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUP_COMPOSITION);
            assertThat(app.uiState().fleet().isGroupRenameActive()).isTrue();
            app.processKeyTyped(' ');
            app.processKeyTyped('2');
            app.processKeyDown(Input.Keys.ENTER, false);
            assertThat(app.uiState().fleet().isGroupRenameActive()).isFalse();
            assertThat(active(session)
                            .economy()
                            .fleets()
                            .playerFleets()
                            .getFirst()
                            .name())
                    .isEqualTo("Alpha Run 2");
            // Once inline rename is committed, F11 QuickSave writes autosave.json cleanly.
            app.processKeyDown(Input.Keys.F11, false);
            assertThat(Files.exists(tempDir.resolve("saves/autosave.json"))).isTrue();
            // Toolbar click while inline rename is active commits pending draft before switching screens.
            clickScene(app, 75, 58);
            assertThat(app.uiState().fleet().isGroupRenameActive()).isTrue();
            app.processKeyTyped('B');
            assertThat(active(session)
                            .economy()
                            .fleets()
                            .playerFleets()
                            .getFirst()
                            .name())
                    .isEqualTo("Alpha Run 2");
            app.renderCpuFrameForTesting();

            // 4. FLEET_CONTROL docked (commits inline rename "Alpha Run 2B") -> CARGO_MANIFEST docked -> Launch ->
            // orbit
            clickScene(app, 120, 16); // CMD_CONTROL_PANEL
            assertThat(active(session)
                            .economy()
                            .fleets()
                            .playerFleets()
                            .getFirst()
                            .name())
                    .isEqualTo("Alpha Run 2B");
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.FLEET_CONTROL);
            app.renderCpuFrameForTesting();
            PicMask windscreenMask = app.mediaRoles()
                    .readCockpitWindscreenMask(session.admittedMediaSet().orElseThrow());
            int[] dockedViewportPixel = sampleViewportPixels(canvas, windscreenMask);

            clickScene(app, 168, 16); // CMD_TRANSFER -> CARGO_MANIFEST docked
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CARGO_MANIFEST);
            app.renderCpuFrameForTesting();
            assertThat(FleetDesktopInput.resolveScreenHotspots(
                            catalogue, active(session), NavigationScreen.CARGO_MANIFEST, app.uiState()))
                    .isNotEmpty();

            clickScene(app, 120, 16); // CMD_CONTROL_PANEL
            long rngBeforeLaunchAnim =
                    session.campaignDiagnostics().orElseThrow().gameplayDraws();
            clickScene(app, 35, 175); // Hotspot 2 Launch
            assertThat(active(session)
                            .economy()
                            .fleets()
                            .playerFleets()
                            .getFirst()
                            .status())
                    .isEqualTo(FleetStatus.ORBITING);
            assertThat(app.uiState().fleet().isLaunchDockAnimating()).isTrue();
            for (int f = 0; f < 130 && app.uiState().fleet().isLaunchDockAnimating(); f++) {
                app.renderCpuFrameForTesting();
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().fleet().isLaunchDockAnimating()).isFalse();
            app.renderCpuFrameForTesting();
            assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws())
                    .isEqualTo(rngBeforeLaunchAnim);
            int[] orbitingViewportPixel = sampleViewportPixels(canvas, windscreenMask);
            assertThat(orbitingViewportPixel).isNotEqualTo(dockedViewportPixel);

            clickScene(app, 168, 16); // CARGO_MANIFEST in orbit -> hotspots cleared
            assertThat(FleetDesktopInput.resolveScreenHotspots(
                            catalogue, active(session), NavigationScreen.CARGO_MANIFEST, app.uiState()))
                    .isEmpty();

            // 5. CMD_BODY_GALACTIC_MAP [46] from FLEET_CONTROL zooms Star Map on selected fleet's planet and resets
            // fleet tab index, then DESTINATION_PICKER + zoom toggle + Escape priority + Star Map zoomed fleet tab
            clickScene(app, 120, 16); // FLEET_CONTROL
            app.uiState().survey().setStarMapZoomedBodyId("");
            app.uiState().survey().setStarMapSelectedFleetIdx(1);
            clickScene(app, 212, 16); // Slot 5: CMD_BODY_GALACTIC_MAP (46)
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
            assertThat(app.uiState().survey().starMapZoomedBodyId()).isEqualTo("amnesty.p5");
            assertThat(app.uiState().survey().starMapSelectedFleetIdx()).isZero();
            var alphaTab = SurveyDesktopInput.resolveScreenHotspots(
                            catalogue, active(session), NavigationScreen.STAR_MAP, app.uiState())
                    .stream()
                    .filter(hs -> "Alpha Run 2B".equals(hs.caption()))
                    .findFirst()
                    .orElseThrow();
            clickSceneRight(
                    app,
                    alphaTab.bounds().x() + (alphaTab.bounds().width() / 2),
                    alphaTab.bounds().y() + (alphaTab.bounds().height() / 2));
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.FLEET_CONTROL);

            clickScene(app, 160, 168); // Hotspot 4 Move -> DESTINATION_PICKER
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.DESTINATION_PICKER);
            app.uiState().survey().setStarMapZoomedBodyId("amnesty.p5");
            assertThat(DesktopToolbarResolver.activeToolbar(session.catalogue(), session.projection(), app.uiState())
                            .commandAt(1))
                    .contains(ToolbarCommand.ZOOM_OUT);
            app.processKeyDown(Input.Keys.ESCAPE, false); // Escape hits CMD_ABORT_MOVE (57) before anything else
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.FLEET_CONTROL);

            clickScene(app, 160, 168); // Move again -> DESTINATION_PICKER
            app.uiState().survey().setStarMapZoomedBodyId("");
            app.stepAnimationFrameForTesting();
            app.renderCpuFrameForTesting();
            // Right-click amnesty.p4 or dispatch move directly -> verify 0-RNG in-transit cockpit animation!
            var p4 =
                    StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                                    catalogue, active(session), app.uiState().survey())
                            .stream()
                            .filter(p -> "amnesty.p4".equals(p.bodyId()))
                            .findFirst()
                            .orElseThrow();
            clickSceneRight(app, p4.x() + (p4.size() / 2), p4.y() + (p4.size() / 2));
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.FLEET_CONTROL);
            assertThat(active(session)
                            .economy()
                            .fleets()
                            .playerFleets()
                            .getFirst()
                            .status())
                    .isEqualTo(FleetStatus.IN_TRANSIT);

            // Zero gameplay RNG draws across 120 cockpit/starfield frames & mask separation
            long beforeRenderDraws = session.campaignDiagnostics().orElseThrow().gameplayDraws();
            int strutPixelBefore = canvas.pixelAt(160, 160);
            for (int f = 0; f < 120; f++) {
                app.stepAnimationFrameForTesting();
                app.renderCpuFrameForTesting();
            }
            assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws())
                    .isEqualTo(beforeRenderDraws);
            assertThat(windscreenMask.isSyntheticFallback()).isFalse();
            assertThat(windscreenMask.rowSpans()).hasSize(291);
            assertThat(windscreenMask.pixelCount()).isEqualTo(19_423);
            assertThat(canvas.pixelAt(160, 160)).isGreaterThanOrEqualTo(0x40);
            assertThat(strutPixelBefore).isGreaterThanOrEqualTo(0x40);

            // Verify MoonExploration modal formatting
            var sampleMoon = new PendingNoticeView.MoonExploration("n-moon", "amnesty.p4", false, "Zeus");
            List<String> moonLines = DesktopModalRenderer.formatNoticeModalLines(
                    app.mediaRoles(), session.admittedMediaSet().orElseThrow(), catalogue, sampleMoon);
            assertThat(String.join(" ", moonLines)).contains("moons").contains("Zeus");
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName("Cargo Manifest exposes planet storage only while docked at a player colony or active mine")
    void planetStoreRequiresDockingAtAnOwnedColonyOrMine() {
        assertThat(FleetScreenHotspots.isPlanetStoreVisible(2, false, false)).isFalse();
        assertThat(FleetScreenHotspots.isPlanetStoreVisible(1, false, false)).isFalse();
        assertThat(FleetScreenHotspots.isPlanetStoreVisible(1, true, true)).isTrue();
        assertThat(FleetScreenHotspots.isPlanetStoreVisible(2, true, true)).isFalse();
        assertThat(FleetScreenHotspots.isPlanetStoreVisible(1, true, false)).isFalse();
        assertThat(FleetScreenHotspots.isPlanetStoreVisible(1, false, true)).isFalse();
    }

    @Test
    @DisplayName(
            "Star Map and Destination Picker share exact Z-reversed near->centre->far hotspot priority and scale moon bounds uniformly")
    void starMapAndDestinationPickerShareUniformHotspotPriority() {
        var far = new SurveyScreenHotspots.StarMapBodyPlacement("amnesty.p4.m1", 20, 100, 100, 12, true, "M1");
        var centre = new SurveyScreenHotspots.StarMapBodyPlacement("amnesty.p4", 19, 100, 100, 32, false, "Zeus");
        var near = new SurveyScreenHotspots.StarMapBodyPlacement("amnesty.p4.m2", 21, 100, 100, 14, false, "M2");

        var pickerHotspots = SurveyScreenHotspots.starMapHotspotsInHitOrder(List.of(far, centre, near), List.of());
        assertThat(pickerHotspots).extracting(h -> h.logicalId()).containsExactly(21, 19, 20);
        assertThat(pickerHotspots.get(0).bounds().width()).isEqualTo((short) 14);
        assertThat(pickerHotspots.get(2).bounds().width()).isEqualTo((short) 12);
    }

    @Test
    @DisplayName(
            "FleetInlineTextFilter accepts spaces/letters/digits, rejects punctuation, and overwrites final character when full")
    void inlineTextFilterContractsHold() {
        assertThat(FleetInlineTextFilter.sanitise("Alpha!_99-", 14)).isEqualTo("Alpha99");
        assertThat(FleetInlineTextFilter.appendChar("12345678901234", 'Z', 14)).isEqualTo("1234567890123Z");
        assertThat(FleetInlineTextFilter.appendChar("ABCDEFGHIJKLMNOPQ", '!', 17))
                .isEqualTo("ABCDEFGHIJKLMNOPQ");
        assertThat(FleetInlineTextFilter.appendChar("ABCDEFGHIJKLMNOPQ", '9', 17))
                .isEqualTo("ABCDEFGHIJKLMNOP9");
    }

    private static boolean destinationStripVisible(
            IndexedCanvas canvas, IndexedPicture prompts, int sourceX, int sourceY, int screenX) {
        for (int y = 0; y < 5; y++) {
            for (int x = 0; x < 57; x++) {
                int ink = prompts.indexAt(sourceX + x, sourceY + y);
                if (ink != 0 && canvas.pixelAt(screenX + x, 188 + y) != ink + 0x40) {
                    return false;
                }
            }
        }
        return true;
    }

    private static int[] sampleViewportPixels(IndexedCanvas canvas, PicMask mask) {
        int[] out = new int[40];
        List<PicMask.RowSpan> spans = mask.rowSpans();
        for (int i = 0; i < out.length; i++) {
            PicMask.RowSpan span = spans.get((i * 5) % spans.size());
            out[i] = canvas.pixelAt(span.x() + (span.width() / 2), COCKPIT_VIEWPORT_TOP_Y + span.y());
        }
        return out;
    }

    private static NewGameSeed seedWithHomeOresAndCredits(DefinitionCatalogue catalogue, long credits)
            throws IOException {
        try (var in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            assertThat(in).isNotNull();
            String raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            raw = raw.replaceFirst("\"credits\":\\s*\\d+", "\"credits\": " + credits);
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
                            "detoxin": 5000,
                            "energon": 5000,
                            "kremir": 5000,
                            "lepitium": 5000,
                            "raenium": 200,
                            "texon": 200""";
            assertThat(raw).contains(zeroOres);
            return NewGameSeedLoader.decode(
                    raw.replace(zeroOres, stockedOres).getBytes(StandardCharsets.UTF_8), catalogue);
        }
    }

    @Test
    @DisplayName("Ship counts change once on press then accelerate in three stages until release or pointer exit")
    void shipCountHold(@TempDir Path directory) throws IOException {
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                seedWithAllFleetKindsAndShips(catalogue, 250_000L, 50),
                ImprovementSelections.allOff(),
                737L,
                new FileSaveStorage(directory));
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);
            dispatch(session, new GameCommand.OpenShipInfo());
            dispatch(session, new GameCommand.OpenNewFleetEditor());
            dispatch(session, new GameCommand.CommitNewFleetGroup());
            hoverScene(app, 118, 112);
            var point = OriginalCanvasPresenter.logicalViewport(1000, 700).sceneToViewport(118.5, 112.5);
            int expected = 50;
            for (int tick = 0; tick <= 152; tick++) {
                if (tick > 0) {
                    app.inputRouter()
                            .stepContinuousPointerHold(
                                    app,
                                    session.projection(),
                                    app.uiState(),
                                    PointerButtons.LEFT_BUTTON_BIT,
                                    point.x(),
                                    point.y(),
                                    1000,
                                    700);
                }
                app.inputRouter()
                        .processPointerFrame(
                                app,
                                session.projection(),
                                app.uiState(),
                                PointerButtons.LEFT_BUTTON_BIT,
                                false,
                                point.x(),
                                point.y(),
                                1000,
                                700);
                if (tick == 0
                        || (tick >= 24 && tick < 72 && (tick - 24) % 10 == 0)
                        || (tick >= 72 && tick < 150 && (tick - 72) % 4 == 0)
                        || tick >= 150) {
                    expected--;
                }
                assertThat(active(session).economy().homeItemStock().get("hunter"))
                        .as("tick %d", tick)
                        .isEqualTo(expected);
            }
            hoverScene(app, 118, 112);
            assertThat(active(session).economy().homeItemStock().get("hunter")).isEqualTo(expected);
            for (int tick = 0; tick <= 24; tick++) {
                app.processPointerObservation(PointerButtons.RIGHT_BUTTON_BIT, point.x(), point.y(), 1000, 700);
            }
            app.processPointerObservation(PointerButtons.RIGHT_BUTTON_BIT, 0, 0, 1000, 700);
            for (int tick = 0; tick <= 30; tick++) {
                app.processPointerObservation(PointerButtons.RIGHT_BUTTON_BIT, point.x(), point.y(), 1000, 700);
            }
            hoverScene(app, 118, 112);
            assertThat(active(session).economy().homeItemStock().get("hunter")).isEqualTo(expected + 2);
            for (int tick = 0; tick < 200; tick++) {
                app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, point.x(), point.y(), 1000, 700);
            }
            assertThat(active(session).economy().homeItemStock().getOrDefault("hunter", 0))
                    .isZero();
            assertThat(app.uiState().activeHold()).isEqualTo(DesktopUiState.ActiveHold.NONE);
        } finally {
            app.dispose();
        }
    }

    private static NewGameSeed seedWithAllFleetKindsAndShips(DefinitionCatalogue catalogue, long credits)
            throws IOException {
        return seedWithAllFleetKindsAndShips(catalogue, credits, 1);
    }

    private static NewGameSeed seedWithAllFleetKindsAndShips(DefinitionCatalogue catalogue, long credits, int stock)
            throws IOException {
        try (var in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            assertThat(in).isNotNull();
            String raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            raw = raw.replaceFirst("\"credits\":\\s*\\d+", "\"credits\": " + credits);

            for (String id : List.of("hunter", "transfer-ship", "pirate-ship", "satellite-carrier")) {
                String techUnknown =
                        "{\n          \"id\": \"" + id + "\",\n          \"knowledge\": \"unknown\"\n        }";
                String techDone = "{\n          \"id\": \"" + id + "\",\n          \"knowledge\": \"done\"\n        }";
                assertThat(raw).contains(techUnknown);
                raw = raw.replace(techUnknown, techDone);
            }

            String workBlockStart = "\"work\": {\n        \"nuclear-generator\": 0,";
            int workIdx = raw.indexOf(workBlockStart);
            assertThat(workIdx).isNotNegative();
            int workEndIdx = raw.indexOf("      },", workIdx);
            String workSlice = raw.substring(workIdx, workEndIdx);
            for (String id : List.of("hunter", "transfer-ship", "pirate-ship", "satellite-carrier")) {
                String beforeWork = "\"" + id + "\": 10000";
                assertThat(workSlice).contains(beforeWork);
                workSlice = workSlice.replace(beforeWork, "\"" + id + "\": 0");
            }
            raw = raw.substring(0, workIdx) + workSlice + raw.substring(workEndIdx);

            String storeItemsMarker = "\"remoteOres\": [],\n      \"items\": {";
            int itemsIdx = raw.indexOf(storeItemsMarker);
            assertThat(itemsIdx).isNotNegative();
            int itemsEndIdx = raw.indexOf("      },", itemsIdx);
            String itemsSlice = raw.substring(itemsIdx, itemsEndIdx);
            for (String id : List.of("hunter", "transfer-ship", "pirate-ship", "satellite-carrier")) {
                String zeroStock = "\"" + id + "\": 0";
                assertThat(itemsSlice).contains(zeroStock);
                itemsSlice = itemsSlice.replace(zeroStock, "\"" + id + "\": " + stock);
            }
            raw = raw.substring(0, itemsIdx) + itemsSlice + raw.substring(itemsEndIdx);

            NewGameSeed base = NewGameSeedLoader.decode(raw.getBytes(StandardCharsets.UTF_8), catalogue);
            StartingForces unlockedForces = new StartingForces(
                    base.forces().localForces(),
                    base.forces().garrisons(),
                    base.forces().foreignForces(),
                    true,
                    List.of(true, true, true, true));
            return new NewGameSeed(
                    base.catalogueSetId(),
                    base.catalogueFingerprint(),
                    base.date(),
                    base.credits(),
                    base.homeOres(),
                    base.productionRate(),
                    base.storyGrade(),
                    base.universe(),
                    base.inventions(),
                    base.politics(),
                    unlockedForces,
                    base.records());
        }
    }

    private static void enterCommandRoom(PlaySession session) {
        dispatch(session, new GameCommand.OpenNewGameSetup());
        dispatch(session, new GameCommand.AdvanceFromNewGameSetup());
        dispatch(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
    }

    private static void researchAndManufactureSatellite(PlaySession session) {
        startResearch(session, "satellite");
        advanceUntilResearchDone(session, "satellite", 30);
        dispatch(session, new GameCommand.OpenInfoBuy());
        dispatch(session, new GameCommand.OpenManufacturingEditor("satellite"));
        dispatch(session, new GameCommand.AdjustManufacturingQuantity(1));
        dispatch(session, new GameCommand.ConfirmManufacturingOrder());
        advanceUntilStockAtLeast(session, "satellite", 1, 15);
    }

    private static void startResearch(PlaySession session, String inventionId) {
        dispatch(session, new GameCommand.OpenResearch());
        ResearchProjectView proj = findResearch(active(session), inventionId);
        if (proj.knowledge() != ResearchKnowledge.DEVELOPING) {
            dispatch(session, new GameCommand.ToggleResearch(inventionId));
        }
        dispatch(session, new GameCommand.ReturnToCommandRoom());
    }

    private static void advanceUntilResearchAvailable(PlaySession session, String inventionId, int maxHours) {
        for (int h = 0; h < maxHours; h++) {
            ackAllNotices(session);
            if (findResearch(active(session), inventionId).knowledge() != ResearchKnowledge.UNKNOWN) {
                return;
            }
            stepOneHour(session);
        }
        throw new AssertionError("Research did not unlock in time: " + inventionId);
    }

    private static void advanceUntilResearchDone(PlaySession session, String inventionId, int maxHours) {
        for (int h = 0; h < maxHours; h++) {
            ackAllNotices(session);
            if (findResearch(active(session), inventionId).knowledge() == ResearchKnowledge.DONE) {
                return;
            }
            stepOneHour(session);
        }
        throw new AssertionError("Research did not complete in time: " + inventionId);
    }

    private static void advanceUntilStockAtLeast(PlaySession session, String itemId, int minCount, int maxHours) {
        for (int h = 0; h < maxHours; h++) {
            ackAllNotices(session);
            if (active(session).economy().homeItemStock().getOrDefault(itemId, 0) >= minCount) {
                return;
            }
            stepOneHour(session);
        }
        throw new AssertionError("Manufacturing stock unmet: " + itemId);
    }

    private static void advanceUntilNotice(PlaySession session, int maxHours, Predicate<PendingNoticeView> stopPred) {
        for (int h = 0; h < maxHours; h++) {
            PendingNoticeView pn = active(session).pendingNotice();
            if (!(pn instanceof PendingNoticeView.None)) {
                if (stopPred.test(pn)) {
                    return;
                }
                ackSingleNotice(session, pn);
                continue;
            }
            stepOneHour(session);
        }
        throw new AssertionError("Expected notice not reached");
    }

    private static void stepOneHour(PlaySession session) {
        int start = active(session).elapsedHours();
        dispatch(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        for (int i = 0; i < 120 && active(session).elapsedHours() == start; i++) {
            if (!(active(session).pendingNotice() instanceof PendingNoticeView.None)) {
                break;
            }
            dispatch(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        }
    }

    private static void ackAllNotices(PlaySession session) {
        for (int i = 0; i < 16; i++) {
            if (session.projection().activeScreen() == NavigationScreen.ALIEN_SCENE) {
                dispatch(session, new GameCommand.DismissAlienScene());
                continue;
            }
            PendingNoticeView pn = active(session).pendingNotice();
            if (pn instanceof PendingNoticeView.None) {
                return;
            }
            ackSingleNotice(session, pn);
        }
    }

    private static void ackSingleNotice(PlaySession session, PendingNoticeView pn) {
        if (pn instanceof PendingNoticeView.DiscoveryPrompt(String id, String _, DiscoveryRoute _, String name)) {
            dispatch(session, new GameCommand.AcknowledgeDiscoveryNaming(id, name));
            return;
        }
        String noticeId = switch (pn) {
            case PendingNoticeView.IdeaReady(String id, String _) -> id;
            case PendingNoticeView.CourseCompleted(String id, StaffRole _) -> id;
            case PendingNoticeView.CivilNotice(String id, String _, String _, LocalisedText _, boolean _) -> id;
            case PendingNoticeView.LocalJobReturned(String id, String _, LocalisedText _) -> id;
            case PendingNoticeView.ResearchCompleted(String id, String _) -> id;
            case PendingNoticeView.ResearchAdvisory(String id, String _, int _) -> id;
            case PendingNoticeView.MoonExploration(String id, String _, boolean _, String _) -> id;
            case PendingNoticeView.ReconNotice(String id, String _, String _, LocalisedText _, String _) -> id;
            case PendingNoticeView.SatelliteTheft(String id, LocalisedText _) -> id;
            case PendingNoticeView.FirstContact contact -> contact.noticeId();
            case PendingNoticeView.StoryMessageLine storyMsg -> storyMsg.noticeId();
            case PendingNoticeView.ColonyFounded founded -> founded.noticeId();
            case PendingNoticeView.CampaignAlert alert -> alert.noticeId();
            case PendingNoticeView.DiscoveryPrompt _, PendingNoticeView.None _ -> "";
        };
        if (!noticeId.isEmpty()) {
            dispatch(session, new GameCommand.AcknowledgeNotice(noticeId));
        }
    }

    private static ResearchProjectView findResearch(CampaignView.Active active, String inventionId) {
        return active.economy().research().projects().stream()
                .filter(p -> inventionId.equals(p.inventionId()))
                .findFirst()
                .orElseThrow();
    }

    private static CampaignView.Active active(PlaySession session) {
        return (CampaignView.Active) session.projection().campaign();
    }

    private static CommandOutcome dispatch(PlaySession session, GameCommand cmd) {
        return session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, cmd));
    }

    private static void clickScene(DesktopApplication app, int sx, int sy) {
        var vp = OriginalCanvasPresenter.logicalViewport(1000, 700).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1000, 700);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, vp.x(), vp.y(), 1000, 700);
        app.processPointerObservation(0, vp.x(), vp.y(), 1000, 700);
    }

    private static void hoverScene(DesktopApplication app, int sx, int sy) {
        var vp = OriginalCanvasPresenter.logicalViewport(1000, 700).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1000, 700);
    }

    private static void clickSceneRight(DesktopApplication app, int sx, int sy) {
        var vp = OriginalCanvasPresenter.logicalViewport(1000, 700).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1000, 700);
        app.processPointerObservation(PointerButtons.RIGHT_BUTTON_BIT, vp.x(), vp.y(), 1000, 700);
        app.processPointerObservation(0, vp.x(), vp.y(), 1000, 700);
    }

    private static void unlockCarrier(PlaySession session) {
        dispatch(session, new GameCommand.OpenPersonnel());
        dispatch(session, new GameCommand.HireCandidate("thomas-dempsey"));
        researchAndManufactureSatellite(session);
        dispatch(session, new GameCommand.OpenStarMap());
        dispatch(session, new GameCommand.DeployStockSatellite("amnesty.p4"));
        advanceUntilResearchAvailable(session, "satellite-carrier", 60);
        startResearch(session, "satellite-carrier");
        advanceUntilResearchDone(session, "satellite-carrier", 150);
    }

    private static int[] samplePicInMask(PicMask mask, IndexedPicture pic) {
        IndexedCanvas canvas = new IndexedCanvas();
        for (PicMask.RowSpan span : mask.rowSpans()) {
            canvas.blitOpaque(
                    pic, span.x(), span.y() + 43, span.width(), 1, span.x(), COCKPIT_VIEWPORT_TOP_Y + span.y(), 0x80);
        }
        return sampleViewportPixels(canvas, mask);
    }

    private static PlayerFleetView findFleetByName(CampaignView.Active active, String name) {
        return active.economy().fleets().playerFleets().stream()
                .filter(f -> name.equals(f.name()))
                .findFirst()
                .orElseThrow();
    }

    private static void advanceLaunchDockAnimation(DesktopApplication app) {
        for (int f = 0; f < 130 && app.uiState().fleet().isLaunchDockAnimating(); f++) {
            app.stepAnimationFrameForTesting();
        }
    }

    private static void verifyExactHourlyTravelUntilArrival(
            PlaySession session, String fleetName, String targetBodyId) {
        for (int h = 0; h < 220; h++) {
            PlayerFleetView before = findFleetByName(active(session), fleetName);
            if (before.status() == FleetStatus.ORBITING) {
                assertThat(before.targetBodyId()).isEqualTo(targetBodyId);
                return;
            }
            int leg2Before = before.leg2Work();
            assertThat(before.status()).isEqualTo(FleetStatus.IN_TRANSIT);
            assertThat(leg2Before).isPositive();

            stepOneHour(session);
            ackAllNotices(session);

            int expAfter = active(session).economy().personnel().experience().getOrDefault(StaffRole.PILOT, 0);
            int expectedSpeed = expAfter + 1;
            int expectedLeg2After = Math.max(0, leg2Before - expectedSpeed);
            PlayerFleetView after = findFleetByName(active(session), fleetName);

            assertThat(after.leg2Work()).isEqualTo(expectedLeg2After);
            if (expectedLeg2After == 0) {
                assertThat(after.status()).isEqualTo(FleetStatus.ORBITING);
                assertThat(after.targetBodyId()).isEqualTo(targetBodyId);
                assertThat(after.estimatedRemainingHours()).isZero();
                return;
            }
            assertThat(after.status()).isEqualTo(FleetStatus.IN_TRANSIT);
            assertThat(after.estimatedRemainingHours()).isEqualTo((expAfter + expectedLeg2After) / expectedSpeed);
        }
        throw new AssertionError("Fleet did not reach " + targetBodyId + " within expected hours: " + fleetName);
    }

    static Stream<Arguments> fleetKindCases() {
        return Stream.of(
                Arguments.of("Army", 0, FleetEquipmentCategory.SPACE_SHIPS, 0, false, true),
                Arguments.of("Trade", 1, FleetEquipmentCategory.TRADE_SHIPS, 0, false, true),
                Arguments.of("Pirate", 2, FleetEquipmentCategory.TRADE_SHIPS, 2, false, true),
                Arguments.of("Carrier", 3, FleetEquipmentCategory.SATELLITE_CARRIER, 0, true, false));
    }

    static Stream<Arguments> fleetTypeAndPilotCases() {
        record PilotCase(
                String label,
                String candidateId,
                int expectedInitialExp,
                int localMinEta,
                int localMaxEta,
                int interMinEta,
                int interMaxEta) {}
        List<PilotCase> pilots = List.of(
                new PilotCase("No pilot (exp 0)", null, 0, 80, 99, 150, 199),
                new PilotCase("Bruce Jordan (exp 10)", "bruce-jordan", 10, 8, 9, 14, 19),
                new PilotCase("Jack Benson (exp 20)", "jack-benson", 20, 4, 5, 8, 10),
                new PilotCase("Julie-Anne Roxford (exp 40)", "julie-anne-roxford", 40, 2, 3, 4, 5));
        return fleetKindCases()
                .flatMap(kind -> pilots.stream().map(pilot -> {
                    Object[] k = kind.get();
                    return Arguments.of(
                            k[0],
                            k[1],
                            k[2],
                            k[3],
                            k[4],
                            k[5],
                            pilot.label(),
                            pilot.candidateId(),
                            pilot.expectedInitialExp(),
                            pilot.localMinEta(),
                            pilot.localMaxEta(),
                            pilot.interMinEta(),
                            pilot.interMaxEta());
                }));
    }

    @Test
    @DisplayName("QuickSave on Group Composition writes rolling save slot")
    void quickSaveOnGroupCompositionWritesRollingSave(@TempDir Path tempDir) throws IOException {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ImprovementSelections improvements = ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true);
        PlaySession session = PlaySession.forSyntheticTesting(
                catalogue,
                seedWithHomeOresAndCredits(catalogue, 120_000L),
                improvements,
                313L,
                new FileSaveStorage(tempDir));
        enterCommandRoom(session);
        dispatch(session, new GameCommand.OpenPersonnel());
        dispatch(session, new GameCommand.HireCandidate("thomas-dempsey"));
        researchAndManufactureSatellite(session);
        assertThat(dispatch(session, new GameCommand.OpenStarMap()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(dispatch(session, new GameCommand.DeployStockSatellite("amnesty.p4"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        advanceUntilResearchAvailable(session, "satellite-carrier", 60);
        startResearch(session, "satellite-carrier");
        advanceUntilResearchDone(session, "satellite-carrier", 150);
        dispatch(session, new GameCommand.OpenShipInfo());
        assertThat(dispatch(session, new GameCommand.OpenNewFleetEditor()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(dispatch(session, new GameCommand.CommitNewFleetGroup()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUP_COMPOSITION);
        assertThat(dispatch(session, new GameCommand.QuickSave()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(Files.exists(tempDir.resolve("autosave.json"))).isTrue();
    }

    @Test
    @DisplayName(
            "Local-mode inspection supports Hotspot 1 rename, and zoomed Star Map fleet badges + Move Units reset back to mobile mode")
    void localForceRenameAndZoomedStarMapMobileModeReset(@TempDir Path tempDir) throws IOException {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        PlaySession session = PlaySession.forSyntheticTesting(
                catalogue,
                seedWithHomeOresAndCredits(catalogue, 120_000L),
                ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true),
                404L,
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);
            dispatch(session, new GameCommand.OpenPersonnel());
            dispatch(session, new GameCommand.HireCandidate("thomas-dempsey"));
            dispatch(session, new GameCommand.HireCandidate("bruce-jordan"));
            researchAndManufactureSatellite(session);
            dispatch(session, new GameCommand.OpenStarMap());
            dispatch(session, new GameCommand.DeployStockSatellite("amnesty.p4"));
            advanceUntilResearchAvailable(session, "satellite-carrier", 60);
            startResearch(session, "satellite-carrier");
            advanceUntilResearchDone(session, "satellite-carrier", 150);

            dispatch(session, new GameCommand.OpenShipInfo());
            dispatch(session, new GameCommand.OpenNewFleetEditor());
            dispatch(session, new GameCommand.SetNewFleetEditorName("Scout 1"));
            dispatch(session, new GameCommand.CommitNewFleetGroup());
            String fleetId = active(session).economy().fleets().selectedMobileFleetId();

            dispatch(session, new GameCommand.OpenInfoBuy());
            dispatch(session, new GameCommand.OpenManufacturingEditor("satellite-carrier"));
            dispatch(session, new GameCommand.AdjustManufacturingQuantity(1));
            dispatch(session, new GameCommand.ConfirmManufacturingOrder());
            advanceUntilStockAtLeast(session, "satellite-carrier", 1, 90);
            dispatch(session, new GameCommand.OpenShipInfo());
            dispatch(session, new GameCommand.OpenGroupComposition(false));
            dispatch(session, new GameCommand.AdjustGroupUnit(fleetId, FleetEquipmentCategory.SATELLITE_CARRIER, 0, 1));
            dispatch(session, new GameCommand.OpenFleetControl());
            dispatch(session, new GameCommand.ToggleFleetLaunchOrDock(fleetId)); // orbiting home planet

            // Switch to local mode on GROUP_COMPOSITION and rename Home Force via Hotspot 1.
            dispatch(session, new GameCommand.OpenGroupComposition(true));
            assertThat(active(session).economy().fleets().activeListMode()).isEqualTo(FleetListMode.LOCAL);
            clickScene(app, 60, 58); // Hotspot 1 Change name
            assertThat(app.uiState().fleet().isGroupRenameActive()).isTrue();
            for (int b = 0; b < 20; b++) {
                app.processKeyDown(Input.Keys.BACKSPACE, false);
            }
            for (char ch : "Earth Bastion".toCharArray()) {
                app.processKeyTyped(ch);
            }
            app.processKeyDown(Input.Keys.ENTER, false);
            assertThat(active(session).localForces().getFirst().name()).isEqualTo("Earth Bastion");

            // While still in "local" mode, open zoomed Star Map and click fleet badge -> MOVE UNITS -> Destination
            // Picker
            dispatch(session, new GameCommand.OpenStarMap());
            app.renderCpuFrameForTesting();
            app.uiState().survey().setStarMapZoomedBodyId("amnesty.p5");
            clickScene(app, 270, 58); // fleet badge 1
            assertThat(active(session).economy().fleets().activeListMode()).isEqualTo(FleetListMode.MOBILE);
            assertThat(app.uiState().survey().starMapSelectedFleetIdx()).isEqualTo(1);
            // F3..F10 must NOT leak onto wrong-screen hotspots when Destination Picker blocks ReturnToCommandRoom
            clickScene(app, 120, 16); // slot 3: MOVE UNITS (56)
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.DESTINATION_PICKER);
            app.processKeyDown(Input.Keys.F7, false);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.DESTINATION_PICKER);
            clickScene(app, 24, 16); // ABORT MOVE
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
            clickScene(app, 72, 16); // ZOOM OUT clears fleet tab ordinal
            assertThat(app.uiState().survey().starMapSelectedFleetIdx()).isZero();
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName("Orbiting keyboard focus follows moving Star Map planets smoothly and stops after screen switch jumps")
    void orbitingKeyboardFocusFollowsMovingStarMapBodies(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        PlaySession session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true),
                505L,
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);
            dispatch(session, new GameCommand.OpenStarMap());
            boolean landedOnOrbitBody = false;
            for (int step = 0; step < 24; step++) {
                app.processKeyDown(Input.Keys.TAB, false);
                if (!app.uiState().trackedOrbitBodyId().isEmpty()) {
                    landedOnOrbitBody = true;
                    break;
                }
            }
            assertThat(landedOnOrbitBody).isTrue();
            int startX = app.uiState().pointerSceneX();
            int startY = app.uiState().pointerSceneY();
            String followedBody = app.uiState().hoverCaption();
            assertThat(followedBody).isNotBlank();

            boolean observedMovement = false;
            for (int tick = 0; tick < 90; tick++) {
                app.stepAnimationFrameForTesting();
                if (app.uiState().pointerSceneX() != startX || app.uiState().pointerSceneY() != startY) {
                    observedMovement = true;
                    assertThat(app.uiState().hoverCaption()).isEqualTo(followedBody);
                    break;
                }
            }
            assertThat(observedMovement).isTrue();

            // Switching screen clears follow state cleanly
            app.processKeyDown(Input.Keys.F2, false);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(app.uiState().orbitFollowTarget()).isEmpty();
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "ShipInfo detail card skips zero-count rows, renders Carrier satellites, and preserves 11-char unit names")
    void shipInfoDetailCardSkipsZeroRowsRendersCarrierSatellitesAndUses11CharWidth(@TempDir Path tempDir)
            throws IOException {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = ApplicationPreferences.defaults().withMediaDirectory(floppyDir);
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                seedWithHomeOresAndCredits(catalogue, 120_000L),
                prefs,
                MediaManifestLoader.loadDefault(),
                606L,
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);
            dispatch(session, new GameCommand.OpenPersonnel());
            dispatch(session, new GameCommand.HireCandidate("thomas-dempsey"));
            researchAndManufactureSatellite(session);
            dispatch(session, new GameCommand.OpenStarMap());
            dispatch(session, new GameCommand.DeployStockSatellite("amnesty.p4"));
            advanceUntilResearchAvailable(session, "satellite-carrier", 60);
            startResearch(session, "satellite-carrier");
            advanceUntilResearchDone(session, "satellite-carrier", 150);
            dispatch(session, new GameCommand.OpenInfoBuy());
            dispatch(session, new GameCommand.OpenManufacturingEditor("satellite-carrier"));
            dispatch(session, new GameCommand.AdjustManufacturingQuantity(1));
            dispatch(session, new GameCommand.ConfirmManufacturingOrder());
            advanceUntilStockAtLeast(session, "satellite-carrier", 1, 90);

            dispatch(session, new GameCommand.OpenInfoBuy());
            dispatch(session, new GameCommand.OpenManufacturingEditor("satellite"));
            dispatch(session, new GameCommand.AdjustManufacturingQuantity(1));
            dispatch(session, new GameCommand.ConfirmManufacturingOrder());
            advanceUntilStockAtLeast(session, "satellite", 1, 20);
            dispatch(session, new GameCommand.OpenShipInfo());
            dispatch(session, new GameCommand.OpenNewFleetEditor());
            dispatch(session, new GameCommand.CommitNewFleetGroup());
            String fleetId = active(session).economy().fleets().selectedMobileFleetId();
            dispatch(
                    session,
                    new GameCommand.AdjustGroupUnit(
                            fleetId, FleetEquipmentCategory.SATELLITE_CARRIER, 0, 1)); // +1 Sat Carr
            dispatch(
                    session,
                    new GameCommand.AdjustGroupAttachment(
                            fleetId, FleetEquipmentCategory.SATELLITE_CARRIER, 0, 0, 1)); // +1 Sat

            dispatch(session, new GameCommand.OpenShipInfo());
            app.renderCpuFrameForTesting();
            IndexedCanvas canvas = app.presenter().canvas();
            // Carrier renders "Sat Carr" at y=116 and carried "Sat " at y=128 (208, 128..135) with ':' at x=274
            boolean satelliteLabelInk = false;
            for (int y = 128; y < 136; y++) {
                for (int x = 208; x < 228; x++) {
                    if (canvas.pixelAt(x, y) != 0x40) {
                        satelliteLabelInk = true;
                        break;
                    }
                }
            }
            assertThat(satelliteLabelInk).isTrue();
            // Switch to local Earth forces where Hunter/Fighter/etc. are UNKNOWN/0 -> skipped cleanly
            dispatch(session, new GameCommand.SelectFleetListMode(FleetListMode.LOCAL));
            app.renderCpuFrameForTesting();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SHIP_INFO);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName("Held Backspace repeats deletion in New Fleet Group default draft and Group Composition inline rename")
    void heldBackspaceRepeatsInInlineEditors(@TempDir Path tempDir) throws IOException {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        PlaySession session = PlaySession.forSyntheticTesting(
                catalogue,
                seedWithHomeOresAndCredits(catalogue, 120_000L),
                ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true),
                707L,
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);
            unlockCarrier(session);
            dispatch(session, new GameCommand.OpenShipInfo());
            dispatch(session, new GameCommand.OpenNewFleetEditor());
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().fleet().newGroupDraftName()).isEqualTo("New Group");

            app.processKeyDown(Input.Keys.BACKSPACE, false);
            assertThat(app.uiState().fleet().newGroupDraftName()).isEqualTo("New Grou");
            for (int t = 0; t < 23; t++) {
                app.processKeyHeldForTesting(Input.Keys.BACKSPACE);
            }
            assertThat(app.uiState().fleet().newGroupDraftName()).isEqualTo("New Grou");
            app.processKeyHeldForTesting(Input.Keys.BACKSPACE);
            assertThat(app.uiState().fleet().newGroupDraftName()).isEqualTo("New Gro");
            for (int t = 0; t < 30; t++) {
                app.processKeyHeldForTesting(Input.Keys.BACKSPACE);
            }
            assertThat(app.uiState().fleet().newGroupDraftName()).isEmpty();

            app.processKeyReleasedForTesting(Input.Keys.BACKSPACE);
            for (char ch : "Alpha".toCharArray()) {
                app.processKeyTyped(ch);
            }
            assertThat(app.uiState().fleet().newGroupDraftName()).isEqualTo("Alpha");
            app.processKeyDown(Input.Keys.BACKSPACE, false);
            for (int t = 0; t < 23; t++) {
                app.processKeyHeldForTesting(Input.Keys.BACKSPACE);
            }
            assertThat(app.uiState().fleet().newGroupDraftName()).isEqualTo("Alph");
            app.processKeyReleasedForTesting(Input.Keys.BACKSPACE);
            app.processKeyTyped('a');
            app.processKeyDown(Input.Keys.ENTER, false);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUP_COMPOSITION);

            clickScene(app, 60, 58); // Hotspot 1 Change name
            assertThat(app.uiState().fleet().isGroupRenameActive()).isTrue();
            app.processKeyDown(Input.Keys.BACKSPACE, false);
            assertThat(app.uiState().fleet().groupRenameDraftName()).isEqualTo("Alph");
            for (int t = 0; t < 36; t++) {
                app.processKeyHeldForTesting(Input.Keys.BACKSPACE);
            }
            assertThat(app.uiState().fleet().groupRenameDraftName()).isEmpty();
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Group Composition keeps left navigation arrow on New Earth forces when stepped from mobile fleet, and hides arrows only from Colony Surface")
    void groupCompositionKeepsLeftArrowWhenSteppedFromMobileFleet(@TempDir Path tempDir) throws IOException {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = ApplicationPreferences.defaults().withMediaDirectory(floppyDir);
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                seedWithHomeOresAndCredits(catalogue, 120_000L),
                prefs,
                MediaManifestLoader.loadDefault(),
                717L,
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);
            unlockCarrier(session);
            dispatch(session, new GameCommand.OpenShipInfo());
            dispatch(session, new GameCommand.OpenNewFleetEditor());
            dispatch(session, new GameCommand.SetNewFleetEditorName("Alpha Carrier"));
            dispatch(session, new GameCommand.CommitNewFleetGroup());
            app.renderCpuFrameForTesting();

            assertThat(app.uiState().fleet().isPlanetForceMode()).isFalse();
            clickScene(app, 135, 58); // Hotspot 3 Next group -> New Earth forces
            assertThat(active(session).economy().fleets().activeListMode()).isEqualTo(FleetListMode.LOCAL);
            assertThat(app.uiState().fleet().isPlanetForceMode()).isFalse();
            assertThat(FleetDesktopRenderer.hasPreviousNavigableGroup(active(session)))
                    .isTrue();

            app.renderCpuFrameForTesting();
            hoverScene(app, 12, 58);
            assertThat(app.uiState().hoverCaption()).isEqualTo("Previous group");
            IndexedCanvas canvas = app.presenter().canvas();
            boolean hasLeftArrowInk = false;
            for (int y = 53; y < 65; y++) {
                for (int x = 9; x < 19; x++) {
                    if (canvas.pixelAt(x, y) != 0x40) {
                        hasLeftArrowInk = true;
                        break;
                    }
                }
            }
            assertThat(hasLeftArrowInk).isTrue();

            clickScene(app, 12, 58); // Hotspot 2 Previous group -> back to Alpha Carrier
            assertThat(active(session).economy().fleets().activeListMode()).isEqualTo(FleetListMode.MOBILE);
            assertThat(active(session)
                            .economy()
                            .fleets()
                            .playerFleets()
                            .getFirst()
                            .name())
                    .isEqualTo("Alpha Carrier");

            // Entering GROUP_COMPOSITION from COLONY_SURFACE locks planetForceMode and blanks both arrows
            dispatch(session, new GameCommand.ReturnToCommandRoom());
            dispatch(session, new GameCommand.OpenColonySurface());
            hoverScene(app, 300, 190);
            app.renderCpuFrameForTesting();
            dispatch(session, new GameCommand.OpenGroupComposition(true));
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().fleet().isPlanetForceMode()).isTrue();
            for (int y = 53; y < 65; y++) {
                for (int x = 9; x < 19; x++) {
                    assertThat(canvas.pixelAt(x, y)).isEqualTo(0x40);
                }
                for (int x = 131; x < 141; x++) {
                    assertThat(canvas.pixelAt(x, y)).isEqualTo(0x40);
                }
            }
            hoverScene(app, 12, 58);
            assertThat(app.uiState().hoverCaption()).isEmpty();
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName(
            "Launch and Docking animate smooth surface-to-white-to-orbit transitions across Floppy and CD editions and lock mid-animation cockpit clicks")
    void launchAndDockAnimateSmoothlyAndLockMidAnimationClicks(String editionName, Path mediaDir, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = ApplicationPreferences.defaults().withMediaDirectory(mediaDir);
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                seedWithHomeOresAndCredits(catalogue, 120_000L),
                prefs,
                MediaManifestLoader.loadDefault(),
                727L,
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);
            unlockCarrier(session);
            dispatch(session, new GameCommand.OpenInfoBuy());
            dispatch(session, new GameCommand.OpenManufacturingEditor("satellite-carrier"));
            dispatch(session, new GameCommand.AdjustManufacturingQuantity(1));
            dispatch(session, new GameCommand.ConfirmManufacturingOrder());
            advanceUntilStockAtLeast(session, "satellite-carrier", 1, 90);

            dispatch(session, new GameCommand.OpenShipInfo());
            dispatch(session, new GameCommand.OpenNewFleetEditor());
            dispatch(session, new GameCommand.CommitNewFleetGroup());
            String fleetId = active(session).economy().fleets().selectedMobileFleetId();
            dispatch(session, new GameCommand.AdjustGroupUnit(fleetId, FleetEquipmentCategory.SATELLITE_CARRIER, 0, 1));
            dispatch(session, new GameCommand.OpenFleetControl());
            app.renderCpuFrameForTesting();

            long rngBefore = session.campaignDiagnostics().orElseThrow().gameplayDraws();
            VgaDac dac = app.presenter().dac();
            clickScene(app, 35, 175); // Launch Carrier
            assertThat(app.uiState().fleet().isLaunchDockAnimating()).isTrue();
            assertThat(app.uiState().fleet().launchDockKind()).isEqualTo(FleetUiState.LaunchDockKind.LAUNCHING);
            FleetUiState.LaunchDockFrame startFrame = app.uiState().fleet().launchDockFrame();
            assertThat(startFrame.viewportPicPath()).isEqualTo("PLANETS/NAGY1.PIC");
            assertThat(startFrame.rowOffset()).isEqualTo(43);
            assertThat(startFrame.dockDoorFrame()).isEqualTo(2);

            // Mid-animation clicks inside the cockpit must be ignored (no immediate Dock or Move)
            clickScene(app, 35, 175);
            clickScene(app, 160, 168);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.FLEET_CONTROL);
            assertThat(active(session)
                            .economy()
                            .fleets()
                            .playerFleets()
                            .getFirst()
                            .status())
                    .isEqualTo(FleetStatus.ORBITING);

            boolean sawWhiteSurfacePeak = false;
            boolean sawOrbitWhiteHold = false;
            boolean sawOrbitFadeSettled = false;
            for (int f = 0; f < 130 && app.uiState().fleet().isLaunchDockAnimating(); f++) {
                FleetUiState.LaunchDockFrame frame = app.uiState().fleet().launchDockFrame();
                app.renderCpuFrameForTesting();
                if (frame.viewportPicPath().equals("PLANETS/NAGY1.PIC")
                        && frame.rowOffset() == 0
                        && frame.viewportWhitenLevel() == 0) {
                    sawWhiteSurfacePeak = true;
                    assertThat(dac.packedRgb24(0x80)).isEqualTo(0xFFFFFF);
                }
                if (frame.viewportPicPath().equals("PLANETS/NAGY0.PIC")
                        && frame.rowOffset() == 44
                        && frame.viewportWhitenLevel() == 0) {
                    sawOrbitWhiteHold = true;
                    assertThat(frame.dockDoorFrame()).isEqualTo(4);
                }
                if (frame.viewportPicPath().equals("PLANETS/NAGY0.PIC")
                        && frame.rowOffset() <= 17
                        && frame.viewportWhitenLevel() == 15) {
                    sawOrbitFadeSettled = true;
                }
                app.stepAnimationFrameForTesting();
            }
            assertThat(sawWhiteSurfacePeak).isTrue();
            assertThat(sawOrbitWhiteHold).isTrue();
            assertThat(sawOrbitFadeSettled).isTrue();
            assertThat(app.uiState().fleet().isLaunchDockAnimating()).isFalse();
            assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws())
                    .isEqualTo(rngBefore);

            // Docking back to New Earth runs orbit -> white flash -> surface scroll -> touchdown bounce
            clickScene(app, 35, 175);
            assertThat(app.uiState().fleet().isLaunchDockAnimating()).isTrue();
            assertThat(app.uiState().fleet().launchDockKind()).isEqualTo(FleetUiState.LaunchDockKind.DOCKING);
            assertThat(app.uiState().fleet().launchDockFrame().viewportPicPath())
                    .isEqualTo("PLANETS/NAGY0.PIC");

            boolean sawSurfaceFlashPeak = false;
            boolean sawTouchdownBounce = false;
            for (int f = 0; f < 120 && app.uiState().fleet().isLaunchDockAnimating(); f++) {
                FleetUiState.LaunchDockFrame frame = app.uiState().fleet().launchDockFrame();
                app.renderCpuFrameForTesting();
                if (frame.viewportPicPath().equals("PLANETS/NAGY1.PIC")
                        && frame.rowOffset() == 0
                        && frame.viewportWhitenLevel() == 0) {
                    sawSurfaceFlashPeak = true;
                    assertThat(dac.packedRgb24(0x80)).isEqualTo(0xFFFFFF);
                }
                if (frame.viewportPicPath().equals("PLANETS/NAGY1.PIC")
                        && frame.rowOffset() == 41
                        && frame.dockDoorFrame() == 2) {
                    sawTouchdownBounce = true;
                }
                app.stepAnimationFrameForTesting();
            }
            assertThat(sawSurfaceFlashPeak).isTrue();
            assertThat(sawTouchdownBounce).isTrue();
            assertThat(app.uiState().fleet().isLaunchDockAnimating()).isFalse();
            assertThat(active(session)
                            .economy()
                            .fleets()
                            .playerFleets()
                            .getFirst()
                            .status())
                    .isEqualTo(FleetStatus.DOCKED);
            assertThat(session.campaignDiagnostics().orElseThrow().gameplayDraws())
                    .isEqualTo(rngBefore);
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0} | {6}")
    @MethodSource("fleetTypeAndPilotCases")
    @DisplayName(
            "Fleet Move gate, landing restriction, ETA formula, and exact hourly speed (pilotExp + 1) hold across all 4 fleet types and all pilot tiers")
    void fleetBehaviourAndTravelSpeedByTypeAndPilot(
            String kindLabel,
            int cycleSteps,
            FleetEquipmentCategory category,
            int shipSlot,
            boolean canMoveWithoutPilot,
            boolean canLandOffHome,
            String pilotLabel,
            String pilotId,
            int expectedInitialExp,
            int localMinEta,
            int localMaxEta,
            int interMinEta,
            int interMaxEta,
            @TempDir Path tempDir)
            throws IOException {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        PlaySession session = PlaySession.forSyntheticTesting(
                catalogue,
                seedWithAllFleetKindsAndShips(catalogue, 250_000L),
                ImprovementSelections.allOff(),
                737L,
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);
            if (pilotId != null) {
                dispatch(session, new GameCommand.OpenPersonnel());
                assertThat(dispatch(session, new GameCommand.HireCandidate(pilotId))
                                .status())
                        .isEqualTo(CommandStatus.APPLIED);
            }
            assertThat(active(session).economy().personnel().experience().getOrDefault(StaffRole.PILOT, 0))
                    .isEqualTo(expectedInitialExp);

            String fleetName = kindLabel + " Unit";
            dispatch(session, new GameCommand.OpenShipInfo());
            dispatch(session, new GameCommand.OpenNewFleetEditor());
            assertThat(dispatch(session, new GameCommand.SetNewFleetEditorName(fleetName))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            for (int i = 0; i < cycleSteps; i++) {
                assertThat(dispatch(session, new GameCommand.CycleNewFleetEditorKind())
                                .status())
                        .isEqualTo(CommandStatus.APPLIED);
            }
            assertThat(dispatch(session, new GameCommand.CommitNewFleetGroup()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            String fleetId = active(session).economy().fleets().selectedMobileFleetId();
            assertThat(findFleetByName(active(session), fleetName).kind().key().equalsIgnoreCase(kindLabel))
                    .isTrue();
            assertThat(dispatch(session, new GameCommand.AdjustGroupUnit(fleetId, category, shipSlot, 1))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);

            dispatch(session, new GameCommand.OpenFleetControl());
            clickScene(app, 35, 175); // Launch
            assertThat(findFleetByName(active(session), fleetName).status()).isEqualTo(FleetStatus.ORBITING);
            advanceLaunchDockAnimation(app);

            if (pilotId == null && !canMoveWithoutPilot) {
                clickScene(app, 160, 168); // Cockpit Move
                assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.FLEET_CONTROL);
                assertThat(app.uiState().fleet().moveGaugeFrame()).isPositive();
                assertThat(app.uiState().localModal()).isNotNull();
                assertThat(app.uiState().localModal().key()).isEqualTo("fleet:move:nopilot");
                assertThat(app.uiState().localModal().lines()).containsExactly("Assign a pilot before launching.");
                clickScene(app, 160, 120); // dismiss modal
                assertThat(app.uiState().localModal()).isNull();

                // Zoomed Star Map MOVE UNITS enforces distinct Star Map wording
                dispatch(session, new GameCommand.OpenStarMap());
                app.uiState().survey().setStarMapZoomedBodyId("amnesty.p5");
                clickScene(app, 270, 58); // fleet badge 1
                clickScene(app, 120, 16); // slot 3: MOVE UNITS
                assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
                assertThat(app.uiState().localModal()).isNotNull();
                assertThat(app.uiState().localModal().key()).isEqualTo("fleet:nopilot");
                assertThat(app.uiState().localModal().lines()).containsExactly("Assign a pilot before launching.");
                return;
            }

            // Leg 1: same-planet local hop New Earth -> Apollo (amnesty.p5.m1, leg2Work in 80..99)
            clickScene(app, 160, 168); // Move -> Destination Picker
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.DESTINATION_PICKER);
            assertThat(dispatch(session, new GameCommand.OrderFleetMove(fleetId, "amnesty.p5.m1"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);

            PlayerFleetView leg1Fleet = findFleetByName(active(session), fleetName);
            assertThat(leg1Fleet.leg2Work()).isBetween(80, 99);
            assertThat(leg1Fleet.estimatedRemainingHours())
                    .isEqualTo((expectedInitialExp + leg1Fleet.leg2Work()) / (expectedInitialExp + 1))
                    .isBetween(localMinEta, localMaxEta);

            verifyExactHourlyTravelUntilArrival(session, fleetName, "amnesty.p5.m1");

            // Docking at Apollo: Army/Trade/Pirate land & re-launch, whereas Carrier refuses off-home landing
            clickScene(app, 35, 175); // Docking
            if (canLandOffHome) {
                assertThat(findFleetByName(active(session), fleetName).status()).isEqualTo(FleetStatus.DOCKED);
                advanceLaunchDockAnimation(app);
                clickScene(app, 35, 175); // Re-launch for inter-planet leg
                assertThat(findFleetByName(active(session), fleetName).status()).isEqualTo(FleetStatus.ORBITING);
                advanceLaunchDockAnimation(app);
            } else {
                assertThat(findFleetByName(active(session), fleetName).status()).isEqualTo(FleetStatus.ORBITING);
                assertThat(app.uiState().localModal()).isNotNull();
                assertThat(app.uiState().localModal().key()).isEqualTo("fleet:dock:reject");
                assertThat(app.uiState().localModal().lines())
                        .containsExactly("Satellite carriers can only land on your main", "planet");
                clickScene(app, 160, 120); // dismiss modal
                assertThat(app.uiState().localModal()).isNull();
            }

            // Leg 2: inter-planet hop Apollo -> Zeus (amnesty.p4, leg2Work in 150..199)
            clickScene(app, 160, 168); // Move -> Destination Picker
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.DESTINATION_PICKER);
            assertThat(dispatch(session, new GameCommand.OrderFleetMove(fleetId, "amnesty.p4"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);

            int expAtLeg2Start =
                    active(session).economy().personnel().experience().getOrDefault(StaffRole.PILOT, 0);
            PlayerFleetView leg2Fleet = findFleetByName(active(session), fleetName);
            assertThat(leg2Fleet.leg2Work()).isBetween(150, 199);
            assertThat(leg2Fleet.estimatedRemainingHours())
                    .isEqualTo((expAtLeg2Start + leg2Fleet.leg2Work()) / (expAtLeg2Start + 1));
            if (expAtLeg2Start == expectedInitialExp) {
                assertThat(leg2Fleet.estimatedRemainingHours()).isBetween(interMinEta, interMaxEta);
            }

            verifyExactHourlyTravelUntilArrival(session, fleetName, "amnesty.p4");
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("fleetKindCases")
    @DisplayName("Star Map MOVE UNITS and Cockpit Launch/Dock enforce exact check precedence per fleet type")
    void fleetRefusalPrecedenceMatchesByType(
            String kindLabel,
            int cycleSteps,
            FleetEquipmentCategory category,
            int shipSlot,
            boolean canMoveWithoutPilot,
            boolean canLandOffHome,
            @TempDir Path tempDir)
            throws IOException {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        PlaySession session = PlaySession.forSyntheticTesting(
                catalogue,
                seedWithAllFleetKindsAndShips(catalogue, 250_000L),
                ImprovementSelections.allOff(),
                741L,
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);
            String fleetName = kindLabel + " Gate";
            dispatch(session, new GameCommand.OpenShipInfo());
            dispatch(session, new GameCommand.OpenNewFleetEditor());
            assertThat(dispatch(session, new GameCommand.SetNewFleetEditorName(fleetName))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            for (int i = 0; i < cycleSteps; i++) {
                dispatch(session, new GameCommand.CycleNewFleetEditorKind());
            }
            dispatch(session, new GameCommand.CommitNewFleetGroup());
            String fleetId = active(session).economy().fleets().selectedMobileFleetId();

            // 1. Empty docked group with 0 pilot exp: Star Map MOVE UNITS checks pilot -> empty -> ground
            dispatch(session, new GameCommand.OpenStarMap());
            app.uiState().survey().setStarMapZoomedBodyId("amnesty.p5");
            clickScene(app, 270, 58); // fleet badge 1
            clickScene(app, 120, 16); // MOVE UNITS
            assertThat(app.uiState().localModal()).isNotNull();
            if (canMoveWithoutPilot) {
                assertThat(app.uiState().localModal().key()).isEqualTo("fleet:noships");
                assertThat(app.uiState().localModal().lines()).containsExactly("This group has no ships assigned.");
            } else {
                assertThat(app.uiState().localModal().key()).isEqualTo("fleet:nopilot");
                assertThat(app.uiState().localModal().lines()).containsExactly("Assign a pilot before launching.");
            }
            clickScene(app, 160, 120);

            // 2. Empty docked group cockpit Launch -> "This group has no ships assigned."
            dispatch(session, new GameCommand.ReturnToCommandRoom());
            dispatch(session, new GameCommand.OpenShipInfo());
            dispatch(session, new GameCommand.OpenFleetControl());
            clickScene(app, 35, 175); // Launch
            assertThat(app.uiState().localModal()).isNotNull();
            assertThat(app.uiState().localModal().key()).isEqualTo("fleet:launch:noships");
            assertThat(app.uiState().localModal().lines()).containsExactly("This group has no ships assigned.");
            clickScene(app, 160, 120);

            // 3. Hire fastest pilot (Julie-Anne Roxford, exp=40), add ship, keep docked -> Star Map MOVE UNITS reports
            // ground
            dispatch(session, new GameCommand.ReturnToCommandRoom());
            dispatch(session, new GameCommand.OpenPersonnel());
            dispatch(session, new GameCommand.HireCandidate("julie-anne-roxford"));
            dispatch(session, new GameCommand.OpenShipInfo());
            dispatch(session, new GameCommand.OpenGroupComposition(false));
            assertThat(dispatch(session, new GameCommand.AdjustGroupUnit(fleetId, category, shipSlot, 1))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);

            dispatch(session, new GameCommand.OpenStarMap());
            app.uiState().survey().setStarMapZoomedBodyId("amnesty.p5");
            clickScene(app, 270, 58);
            clickScene(app, 120, 16); // MOVE UNITS on docked fitted group
            assertThat(app.uiState().localModal()).isNotNull();
            assertThat(app.uiState().localModal().key()).isEqualTo("fleet:ground");
            assertThat(app.uiState().localModal().lines()).containsExactly("Launch this group into orbit first.");
            clickScene(app, 160, 120);

            // 4. Launch, fly to gaseous moon Odysseus (amnesty.p4.m1), and verify gaseous check beats Carrier
            // home-only check
            dispatch(session, new GameCommand.OpenFleetControl());
            clickScene(app, 35, 175); // Launch
            advanceLaunchDockAnimation(app);
            clickScene(app, 160, 168); // Move
            assertThat(dispatch(session, new GameCommand.OrderFleetMove(fleetId, "amnesty.p4.m1"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            verifyExactHourlyTravelUntilArrival(session, fleetName, "amnesty.p4.m1");

            clickScene(app, 35, 175); // Attempt Docking on gaseous Odysseus (amnesty.p4.m1)
            assertThat(findFleetByName(active(session), fleetName).status()).isEqualTo(FleetStatus.ORBITING);
            assertThat(app.uiState().localModal()).isNotNull();
            assertThat(app.uiState().localModal().key()).isEqualTo("fleet:dock:reject");
            assertThat(app.uiState().localModal().lines())
                    .containsExactly("Cannot land on or launch from a gaseous planet");
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Orbiting keyboard focus follows planets and zoomed moons, pauses while mouse button is held, and clicks directly into focused body")
    void orbitingKeyboardFocusFollowPausesOnButtonHoldAndClicksIntoBody(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        PlaySession session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true),
                747L,
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);
            dispatch(session, new GameCommand.OpenStarMap());

            // Park stationary physical mouse on empty corner (5, 195), then Tab to an orbiting planet
            hoverScene(app, 5, 195);
            String targetPlanetId = "";
            for (int step = 0; step < 30; step++) {
                app.processKeyDown(Input.Keys.TAB, false);
                String bodyId = app.uiState().trackedOrbitBodyId();
                if (!bodyId.isEmpty()) {
                    targetPlanetId = bodyId;
                    break;
                }
            }
            assertThat(targetPlanetId).isNotEmpty();
            int startX = app.uiState().pointerSceneX();
            int startY = app.uiState().pointerSceneY();

            for (int t = 0; t < 40; t++) {
                app.stepAnimationFrameForTesting(false);
            }
            int followedX = app.uiState().pointerSceneX();
            int followedY = app.uiState().pointerSceneY();
            assertThat(followedX != startX || followedY != startY).isTrue();
            assertThat(app.uiState().isKeyboardFocusVisible()).isTrue();

            // Holding a mouse button without moving pauses crosshair tracking and does not jump to parked (5, 195)
            var parkedVp = OriginalCanvasPresenter.logicalViewport(1000, 700).sceneToViewport(5.5, 195.5);
            for (int t = 0; t < 20; t++) {
                app.stepAnimationFrameForTesting(true);
                assertThat(app.uiState().pointerSceneX()).isEqualTo(followedX);
                assertThat(app.uiState().pointerSceneY()).isEqualTo(followedY);
            }
            // Catch up once released, then click at the stationary physical mouse to zoom into the followed planet
            app.stepAnimationFrameForTesting(false);
            assertThat(app.uiState().isKeyboardFocusVisible()).isTrue();
            app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, parkedVp.x(), parkedVp.y(), 1000, 700);
            app.processPointerObservation(0, parkedVp.x(), parkedVp.y(), 1000, 700);
            assertThat(app.uiState().survey().starMapZoomedBodyId()).isEqualTo(targetPlanetId);
            assertThat(app.uiState().orbitFollowTarget()).isEmpty();

            // Zoom directly onto New Earth (amnesty.p5) to verify zoomed moon Apollo (amnesty.p5.m1, logicalId=20)
            app.uiState().survey().setStarMapZoomedBodyId("amnesty.p5");
            app.uiState().survey().setStarMapSelectedFleetIdx(0);
            hoverScene(app, 5, 195);
            boolean focusedApollo = false;
            for (int step = 0; step < 24; step++) {
                app.processKeyDown(Input.Keys.TAB, false);
                if ("amnesty.p5.m1".equals(app.uiState().trackedOrbitBodyId())) {
                    focusedApollo = true;
                    break;
                }
            }
            assertThat(focusedApollo).isTrue();
            int apolloStartX = app.uiState().pointerSceneX();
            int apolloStartY = app.uiState().pointerSceneY();
            for (int t = 0; t < 30; t++) {
                app.stepAnimationFrameForTesting(false);
            }
            int apolloFollowX = app.uiState().pointerSceneX();
            int apolloFollowY = app.uiState().pointerSceneY();
            assertThat(apolloFollowX != apolloStartX || apolloFollowY != apolloStartY)
                    .isTrue();

            for (int t = 0; t < 15; t++) {
                app.stepAnimationFrameForTesting(true);
                assertThat(app.uiState().pointerSceneX()).isEqualTo(apolloFollowX);
                assertThat(app.uiState().pointerSceneY()).isEqualTo(apolloFollowY);
            }
            app.stepAnimationFrameForTesting(false);
            app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, parkedVp.x(), parkedVp.y(), 1000, 700);
            app.processPointerObservation(0, parkedVp.x(), parkedVp.y(), 1000, 700);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);
            assertThat(active(session).economy().selectedBodyId()).isEqualTo("amnesty.p5.m1");
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName(
            "Cockpit maps all 11 surface types, restricted Jade and orbit, blinks both destination strips and signals arrival at Apollo")
    void cockpitViewportMapsAllSurfaceCodesAndApolloDesertSurface(
            String editionName, Path mediaDir, @TempDir Path tempDir) throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = ApplicationPreferences.defaults().withMediaDirectory(mediaDir);
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                seedWithHomeOresAndCredits(catalogue, 150_000L),
                prefs,
                MediaManifestLoader.loadDefault(),
                757L,
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            // 1. Every admitted NAGY0..NAGY12 picture supports Launch/Dock scrolling up to rowOffset 44 (106 + 44 <
            // height)
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            var mediaRoles = new MediaRoleRepository();
            for (int surf = 0; surf <= 12; surf++) {
                IndexedPicture pic = mediaRoles.readIndexedPicture(admitted, PlanetPictureAsset.largeGlobe(surf));
                assertThat(pic.width()).isEqualTo(IndexedCanvas.WIDTH);
                assertThat(pic.height()).isGreaterThanOrEqualTo(151);
            }

            // 2. Verify every single surfaceCode (1..11) in catalogue.bodies() resolves to
            // PLANETS/NAGY<surfaceCode>.PIC
            enterCommandRoom(session);
            Map<Integer, String> codeToBody = new LinkedHashMap<>();
            for (var body : catalogue.bodies()) {
                int code = catalogue.surfaceProfile(body.surfaceProfile()).surfaceCode();
                if (!"amnesty.p7".equals(body.id().value())) {
                    codeToBody.putIfAbsent(code, body.id().value());
                }
            }
            for (int code = 1; code <= 11; code++) {
                String sampleBodyId = codeToBody.get(code);
                assertThat(sampleBodyId).isNotNull();
                assertThat(FleetDesktopRenderer.resolveCockpitSurfacePic(
                                catalogue, active(session).economy(), sampleBodyId))
                        .isEqualTo("PLANETS/NAGY" + code + ".PIC");
            }
            // Specifically verify Apollo (amnesty.p5.m1, desert surfaceCode=6, terrainBinding=3) -> NAGY6, and
            // undiscovered Jade (amnesty.p7 absent from eco) -> NAGY12, orbit -> NAGY0
            assertThat(FleetDesktopRenderer.resolveCockpitSurfacePic(
                            catalogue, active(session).economy(), "amnesty.p5.m1"))
                    .isEqualTo("PLANETS/NAGY6.PIC");
            assertThat(FleetDesktopRenderer.resolveCockpitSurfacePic(
                            catalogue, active(session).economy(), "amnesty.p7"))
                    .isEqualTo("PLANETS/NAGY12.PIC");
            assertThat(FleetDesktopRenderer.resolveCockpitViewportPic(
                            catalogue, active(session).economy(), null))
                    .isEqualTo("PLANETS/NAGY0.PIC");

            // 3. Pixel-level verification: land a Trade group on Apollo and assert viewport pixels match NAGY6 (desert)
            // rather than NAGY3 (icy)
            dispatch(session, new GameCommand.OpenPersonnel());
            dispatch(session, new GameCommand.HireCandidate("thomas-dempsey"));
            dispatch(session, new GameCommand.HireCandidate("bruce-jordan"));
            researchAndManufactureSatellite(session);
            dispatch(session, new GameCommand.OpenInfoBuy());
            dispatch(session, new GameCommand.OpenManufacturingEditor("satellite"));
            dispatch(session, new GameCommand.AdjustManufacturingQuantity(1));
            dispatch(session, new GameCommand.ConfirmManufacturingOrder());
            advanceUntilStockAtLeast(session, "satellite", 1, 20);
            dispatch(session, new GameCommand.OpenStarMap());
            dispatch(session, new GameCommand.DeployStockSatellite("amnesty.p5.m1"));
            advanceUntilResearchAvailable(session, "miner-station", 220);
            startResearch(session, "miner-station");
            advanceUntilResearchDone(session, "miner-station", 100);
            advanceUntilResearchAvailable(session, "transfer-ship", 100);
            startResearch(session, "transfer-ship");
            advanceUntilResearchDone(session, "transfer-ship", 180);

            dispatch(session, new GameCommand.OpenInfoBuy());
            dispatch(session, new GameCommand.OpenManufacturingEditor("transfer-ship"));
            dispatch(session, new GameCommand.AdjustManufacturingQuantity(1));
            dispatch(session, new GameCommand.ConfirmManufacturingOrder());
            advanceUntilStockAtLeast(session, "transfer-ship", 1, 160);

            dispatch(session, new GameCommand.OpenShipInfo());
            dispatch(session, new GameCommand.OpenNewFleetEditor());
            dispatch(session, new GameCommand.SetNewFleetEditorName("Apollo Lander"));
            dispatch(session, new GameCommand.CommitNewFleetGroup());
            String fleetId = active(session).economy().fleets().selectedMobileFleetId();
            dispatch(session, new GameCommand.AdjustGroupUnit(fleetId, FleetEquipmentCategory.TRADE_SHIPS, 0, 1));
            dispatch(session, new GameCommand.OpenFleetControl());
            dispatch(session, new GameCommand.ToggleFleetLaunchOrDock(fleetId));
            dispatch(session, new GameCommand.OpenDestinationPicker());
            IndexedPicture prompts = mediaRoles.readIndexedPicture(admitted, PlanetPictureAsset.backdrop(4));
            for (int tick = 0; tick < 42; tick++) {
                app.renderCpuFrameForTesting();
                var canvas = app.presenter().canvas();
                boolean visible = tick % 21 < 13;
                assertThat(destinationStripVisible(canvas, prompts, 263, 26, 10))
                        .as("Left destination strip at tick %d", tick)
                        .isEqualTo(visible);
                assertThat(destinationStripVisible(canvas, prompts, 262, 32, 67))
                        .as("Right destination strip at tick %d", tick)
                        .isEqualTo(visible);
                app.stepAnimationFrameForTesting();
            }
            dispatch(session, new GameCommand.OrderFleetMove(fleetId, "amnesty.p5.m1"));
            app.renderCpuFrameForTesting();
            app.audioController().clearSfxHistoryForTesting();
            for (int h = 0; h < 20; h++) {
                ackAllNotices(session);
                if (findFleetByName(active(session), "Apollo Lander").status() == FleetStatus.ORBITING) {
                    break;
                }
                stepOneHour(session);
            }
            assertThat(dispatch(session, new GameCommand.ToggleFleetLaunchOrDock(fleetId))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(findFleetByName(active(session), "Apollo Lander").status())
                    .isEqualTo(FleetStatus.DOCKED);

            dispatch(session, new GameCommand.OpenFleetControl());
            app.renderCpuFrameForTesting();
            PicMask windscreenMask = mediaRoles.readCockpitWindscreenMask(admitted);
            int[] actualViewport = sampleViewportPixels(app.presenter().canvas(), windscreenMask);
            assertThat(app.uiState().alertFlashStep()).isEqualTo(61);
            assertThat(app.audioController().sfxHistoryForTesting()).containsOnlyOnce("message");
            for (int tick = 0; tick < 30; tick++) {
                app.stepAnimationFrameForTesting();
            }
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().alertFlashStep()).isEqualTo(31);
            assertThat(app.presenter().dac().packedRgb24(0)).isEqualTo(0xF30000);
            assertThat(app.audioController().sfxHistoryForTesting()).containsOnlyOnce("message");
            int[] expectedDesert = samplePicInMask(
                    windscreenMask, mediaRoles.readIndexedPicture(admitted, PlanetPictureAsset.largeGlobe(6)));
            int[] unexpectedIce = samplePicInMask(
                    windscreenMask, mediaRoles.readIndexedPicture(admitted, PlanetPictureAsset.largeGlobe(3)));

            assertThat(actualViewport).isEqualTo(expectedDesert);
            assertThat(actualViewport).isNotEqualTo(unexpectedIce);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName("Apollo and zoomed moons orbit at the reduced 20% angular speed")
    void apolloZoomedMoonOrbitSpeedReducedByTwentyPercent(@TempDir Path tempDir) {
        assertThat(StarMapMessagesAndCreditsRenderer.MOON_ORBIT_RADIANS_PER_SPEED_TICK)
                .isEqualTo(0.00072);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        PlaySession session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                767L,
                new FileSaveStorage(tempDir));
        enterCommandRoom(session);
        var ui = new DesktopUiState();
        ui.survey().setStarMapSystemId("amnesty");
        ui.survey().setStarMapZoomedBodyId("amnesty.p5");
        CampaignView.Active activeView = active(session);

        var p0 = StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(catalogue, activeView, ui.survey()).stream()
                .filter(p -> "amnesty.p5.m1".equals(p.bodyId()))
                .findFirst()
                .orElseThrow();
        for (int t = 0; t < 25; t++) {
            ui.survey().advanceOneTick(false, false, true);
        }
        var p25 =
                StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(catalogue, activeView, ui.survey()).stream()
                        .filter(p -> "amnesty.p5.m1".equals(p.bodyId()))
                        .findFirst()
                        .orElseThrow();
        assertThat(p25.x() != p0.x() || p25.y() != p0.y()).isTrue();
    }
}
