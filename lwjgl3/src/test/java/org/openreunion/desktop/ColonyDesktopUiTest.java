package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.badlogic.gdx.Input;
import com.badlogic.gdx.audio.AudioDevice;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.openreunion.collections.UnmodifiableEnumSet;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.platform.NativeDirectoryChooser;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.facilities.FacilityManager;
import org.openreunion.facilities.SurfaceTerrain;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.initialisation.InitialFacilities;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.preferences.PreferencesStore;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaAdmissionResult;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.media.admission.MediaRejection;
import org.openreunion.media.admission.MediaRejectionReason;
import org.openreunion.media.asset.BinaryDataAsset;
import org.openreunion.media.asset.CommandRoomAnimAsset;
import org.openreunion.media.asset.DialogueTextAsset;
import org.openreunion.media.asset.PlanetPictureAsset;
import org.openreunion.media.asset.TextTableAsset;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.PreparedSurfaceMap;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.DiscoveryRoute;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.HeroId;
import org.openreunion.model.LocalActor;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.SpaceLocalFlag;
import org.openreunion.model.StaffRole;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveSlotSummary;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.persistence.StrategicState;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.AudioPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.preferences.MusicFormat;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonyEconomyView;
import org.openreunion.session.projection.DiplomacyView;
import org.openreunion.session.projection.FacilityView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.KnownBodyView;
import org.openreunion.session.projection.MessageLogEntryView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.PersonnelView;
import org.openreunion.session.projection.ReconSummaryView;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.session.projection.SpaceLocalView;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.testing.OriginalMediaTestPaths;
import org.openreunion.time.OpportunityGate;
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;

class ColonyDesktopUiTest {
    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName("The alert pulses just the single-pixel gameplay perimeter, restarts and restores the scene")
    void alertPerimeter(String edition, Path directory, boolean compact, int bytes, @TempDir Path saves)
            throws Exception {
        OriginalMediaAssumptions.assumeMediaDir(edition, directory);
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults().withMediaDirectory(directory);
        var session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                91L,
                new FileSaveStorage(saves));
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoomAndClearSplash(session, app);
            app.processPointerObservation(0, 160, 100, 320, 200);
            app.renderCpuFrameForTesting();
            var ui = app.uiState();
            var presenter = app.presenter();
            ui.triggerAlertFlash();
            for (int i = 0; i < 30; i++) {
                app.stepAnimationFrameForTesting();
            }
            app.renderCpuFrameForTesting();
            var peak = presenter.rgbaBytesCopy();
            var inner = presenter.canvas().snapshotRegion(1, 1, 318, 198);
            var stored = presenter.dac().snapshotSixBit();
            assertThat(ui.alertFlashStep()).isEqualTo(31);
            ui.triggerAlertFlash();
            app.renderCpuFrameForTesting();
            assertThat(presenter.canvas().pixelAt(0, 0)).isNotZero();
            assertThat(presenter.canvas().snapshotRegion(1, 1, 318, 198)).isEqualTo(inner);
            for (int t = 0; t < 244; t++) {
                assertThat(ui.alertFlashStep()).isEqualTo(61 - t % 61);
                ui.advanceFrameTimers();
            }
            assertThat(ui.alertFlashStep()).isNegative();
            app.renderCpuFrameForTesting();
            assertThat(presenter.dac().snapshotSixBit()).isEqualTo(stored);
            assertThat(presenter.dac().packedRgb24(0)).isZero();
            assertThat(presenter.canvas().pixelAt(0, 0)).isNotZero();
            for (int y = 0; y < 200; y++) {
                for (int x = 0; x < 320; x++) {
                    if (x == 0 || x == 319 || y == 0 || y == 199) {
                        int i = (y * 320 + x) * 4;
                        assertThat(peak[i] & 255).as("red at %d,%d", x, y).isEqualTo(243);
                        assertThat(peak[i + 1] | peak[i + 2]).isZero();
                        assertThat(peak[i + 3] & 255).isEqualTo(255);
                    }
                }
            }
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(StaffRole.class)
    @DisplayName("Every advisor returns from university with the localised single-line notice")
    void universityReturnNotice(StaffRole role) {
        var notice = new PendingNoticeView.CourseCompleted("course-1", role);
        assertThat(DesktopModalRenderer.formatNoticeModalLines(
                        new MediaRoleRepository(), null, DefinitionCatalogueLoader.loadDefault(), notice))
                .containsExactly("Your advisor has returned from the university.");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName("Disk selection previews the verified save, clears empty rows and marks corruption in both columns")
    void diskPreview(String edition, Path directory, boolean compact, int bytes, @TempDir Path saves) throws Exception {
        OriginalMediaAssumptions.assumeMediaDir(edition, directory);
        Files.writeString(saves.resolve("slot-02.json"), "invalid");
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff())
                .withMediaDirectory(directory);
        var session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                91L,
                new FileSaveStorage(saves));
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoomAndClearSplash(session, app);
            app.dispatchFromUi(new GameCommand.OpenCampaignDisk());
            assertDiskHeader(app, "", "", 0x34);
            clickScene(app, 120, 16);
            var active = (CampaignView.Active) session.projection().campaign();
            String credits = Long.toString(active.resources().credits());
            var d = active.date();
            String date = "%d-%d-%d-%d".formatted(d.year(), d.month(), d.day(), d.hour());
            assertDiskHeader(app, credits, date, 0x34);
            app.processKeyDown(Input.Keys.ENTER, false);
            app.dispatchFromUi(new GameCommand.OpenCampaignDisk());
            assertDiskHeader(app, credits, date, 0x34);
            clickScene(app, 110, 76);
            assertDiskHeader(app, "ERROR", "ERROR", 0xFC);
            clickScene(app, 110, 85);
            assertDiskHeader(app, "", "", 0x34);
            clickScene(app, 110, 67);
            assertDiskHeader(app, credits, date, 0x34);
        } finally {
            app.dispose();
        }
    }

    private static void assertDiskHeader(DesktopApplication app, String credits, String date, int colour) {
        app.renderCpuFrameForTesting();
        var sheet = app.mediaRoles()
                .readCharsetSheet(app.session().admittedMediaSet().orElseThrow());
        assertTextRow(app.presenter().canvas(), sheet, 144, 37, 10, credits, colour);
        assertTextRow(app.presenter().canvas(), sheet, 224, 37, 13, date, colour);
    }

    private static void assertTextRow(
            IndexedCanvas canvas, CharsetGlyphSheet sheet, int x, int y, int width, String text, int colour) {
        var expected = new IndexedCanvas();
        CharsetBlitter.drawText6x8(expected, sheet, x, y, width, text, colour);
        for (int row = y; row < y + 8; row++) {
            for (int col = x; col < x + width * 6; col++) {
                assertThat(canvas.pixelAt(col, row))
                        .as("%s at %d,%d", text, col, row)
                        .isEqualTo(expected.pixelAt(col, row));
            }
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName("Trade fleet at Jade shows full names and a moon destination fits above the arrival timer")
    void fleetLocations(String edition, Path directory, boolean compact, int bytes, @TempDir Path saves) {
        OriginalMediaAssumptions.assumeMediaDir(edition, directory);
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults().withMediaDirectory(directory);
        var session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                91L,
                new FileSaveStorage(saves));
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoomAndClearSplash(session, app);
            var base = (CampaignView.Active) session.projection().campaign();
            var bodies = List.of(
                    new KnownBodyView("amnesty.p7", "amnesty", "Jade", false, 0, false, true),
                    new KnownBodyView("amnesty.p2", "amnesty", "New Earth", false, 0, false, true),
                    new KnownBodyView("amnesty.p2.m1", "amnesty", "Klatoo II", false, 0, false, true));
            var active = new CampaignView.Active(
                    base.campaignId(),
                    base.hero(),
                    base.date(),
                    base.opportunityCounter(),
                    base.resources(),
                    base.facilityCount(),
                    base.storyGrade(),
                    base.elapsedHours(),
                    base.lastCommandElapsedHours(),
                    base.owedHourPending(),
                    bodies,
                    base.localForces(),
                    base.pendingNotice(),
                    base.economy());
            var sheet =
                    app.mediaRoles().readCharsetSheet(session.admittedMediaSet().orElseThrow());
            var canvas = new IndexedCanvas();
            FleetDesktopRenderer.renderShipInfoDetailCardForMobile(
                    canvas, catalogue, sheet, active, tradeFleet("amnesty.p7", 1));
            assertTextRow(canvas, sheet, 202, 70, 19, "Currently on:", 0xF9);
            assertTextRow(canvas, sheet, 202, 79, 19, "System: Amnesty", 0xF9);
            assertTextRow(canvas, sheet, 202, 89, 19, "Planet: Jade", 0xF9);
            FleetDesktopRenderer.renderShipInfoDetailCardForMobile(
                    canvas, catalogue, sheet, active, tradeFleet("amnesty.p2.m1", 4));
            assertTextRow(canvas, sheet, 202, 68, 19, "Destination:", 0xF9);
            assertTextRow(canvas, sheet, 202, 76, 19, "System: Amnesty", 0xF9);
            assertTextRow(canvas, sheet, 202, 84, 19, "Planet: New Earth", 0xF9);
            assertTextRow(canvas, sheet, 202, 92, 19, "Moon: Klatoo II", 0xF9);
            assertTextRow(canvas, sheet, 202, 100, 19, "Time remaining:42", 0xF9);
        } finally {
            app.dispose();
        }
    }

    private static PlayerFleetView tradeFleet(String body, int status) {
        return PlayerFleetView.builder(
                        "trade",
                        "Trader",
                        FleetKind.TRADE,
                        status == 1 ? FleetStatus.DOCKED : FleetStatus.IN_TRANSIT,
                        new CampaignResources(0, 0, 0, 0, 0, 0, 0, 0))
                .targetBodyId(body)
                .leg1Work(0)
                .jumpWork(0)
                .leg2Work(0)
                .estimatedRemainingHours(42)
                .slots(List.of())
                .cargoItems(List.of())
                .cargoCapacityTonnes(0)
                .usedCargoSpaceTonnes(0)
                .hasFlightCapableShip(true)
                .manuallyDisbandable(true)
                .build();
    }

    @Test
    @DisplayName("Rolling history counts fresh fleet, route and storage alerts without replaying retained messages")
    void alertHistory() {
        var ui = new DesktopUiState();
        var old = new MessageLogEntryView(1, 1, 1, 1, "STORAGE_FULL", "amnesty.p5", "", LocalisedText.plain("Home"), 0);
        var other = new MessageLogEntryView(1, 1, 1, 2, "MESSAGE_LINE", "", "", LocalisedText.NONE, 1);
        var fresh = new MessageLogEntryView(
                1, 1, 1, 2, "STORAGE_FULL", "amnesty.p5.m1", "", LocalisedText.plain("Moon"), 0);
        assertThat(ui.observeMessageAlerts(List.of(other, old, other), true)).isZero();
        assertThat(ui.observeMessageAlerts(List.of(other, fresh, other), false)).isOne();
        assertThat(ui.observeMessageAlerts(List.of(other, fresh, other), false)).isZero();
        assertThat(ui.observeMessageAlerts(List.of(old), true)).isZero();
        var arrived =
                new MessageLogEntryView(1, 1, 1, 3, "FLEET_ARRIVED", "amnesty.p5", "Alpha", LocalisedText.NONE, 0);
        var ended =
                new MessageLogEntryView(1, 1, 1, 3, "TRADE_ROUTE_ENDED", "amnesty.p5", "Beta", LocalisedText.NONE, 0);
        var full = new MessageLogEntryView(
                1, 1, 1, 3, "TRADE_ROUTE_HUB_FULL", "amnesty.p5", "Gamma", LocalisedText.NONE, 0);
        var batch = List.of(old, arrived, other, ended, full);
        assertThat(ui.observeMessageAlerts(batch, false)).isEqualTo(3);
        assertThat(ui.observeMessageAlerts(List.copyOf(batch), false)).isZero();
        assertThat(ui.observeMessageAlerts(List.of(ended, full, arrived), false))
                .isOne();
        assertThat(ui.observeMessageAlerts(batch, true)).isZero();
    }

    @Test
    @DisplayName(
            "A newly full mine flashes and plays one message cue without blocking the clock or replaying on redraw")
    void storageCue(@TempDir Path directory) throws IOException {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        String raw;
        try (var in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            assertThat(in).isNotNull();
            raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        var stocked =
                raw.replace("\"energon\": 0", "\"energon\": 100000").replace("\"kremir\": 0", "\"kremir\": 100000");
        var seed = NewGameSeedLoader.decode(stocked.getBytes(StandardCharsets.UTF_8), catalogue);
        var prefs = ApplicationPreferences.defaults()
                .withMediaDirectory(floppyDir)
                .withDefaultImprovements(ImprovementSelections.allOff().with(Improvement.STORAGE_ALERTS, true));
        var session = PlaySession.forMediaTesting(
                catalogue, seed, prefs, MediaManifestLoader.loadDefault(), 919L, new FileSaveStorage(directory));
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoomAndClearSplash(session, app);
            app.audioController().clearSfxHistoryForTesting();
            advanceOneTestHour(session);
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().alertFlashStep()).isEqualTo(61);
            assertThat(((CampaignView.Active) session.projection().campaign()).pendingNotice())
                    .isInstanceOf(PendingNoticeView.None.class);
            app.stepAnimationFrameForTesting();
            assertThat(app.dispatchFromUi(new GameCommand.OpenMessagesLog()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().alertFlashStep()).isLessThan(61);
            assertThat(app.audioController().sfxHistoryForTesting()).containsOnlyOnce("message");
            assertThat(app.dispatchFromUi(new GameCommand.ReturnToCommandRoom()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.dispatchFromUi(new GameCommand.OpenCampaignDisk());
            assertThat(app.dispatchFromUi(new GameCommand.RequestSave(1, "mining"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(app.dispatchFromUi(new GameCommand.OpenCampaignDisk()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.audioController().clearSfxHistoryForTesting();
            assertThat(app.dispatchFromUi(new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().alertFlashStep()).isNegative();
            assertThat(app.audioController().sfxHistoryForTesting()).doesNotContain("message");
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName("Repeat placement keeps BUILD active while affordable and reverts to INSPECT on budget exhaustion")
    void repeatPlacementStaysInBuildUntilUnaffordable(@TempDir Path savesDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var repeatOn = ImprovementSelections.allOff().with(Improvement.REPEAT_PLACEMENT, true);
        var session = PlaySession.forSyntheticTesting(
                catalogue, NewGameSeedLoader.loadStandard(catalogue), repeatOn, 99L, new FileSaveStorage(savesDir));
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());

        clickScene(app, 160, 62);
        clickLogical(app, DesktopUiLayout.newGameSetup(1000, 700).nextButton());
        clickScene(app, 240, 100);
        clearHeroSplash(app);
        // Open Surface from Command Room hotspot 12 (150, 175)
        clickScene(app, 150, 175);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);

        // Select housing kind via down arrow or state, hire Builder + Developer via Commanders
        clickScene(app, 24, 16); // Back to Command Room
        openCommanders(app); // Commanders hotspot 7
        clickScene(app, 120, 16); // Slot 3 Builders
        clickScene(app, 60, 90); // Candidate 1 (Arwen)
        clickScene(app, 260, 16); // Hire Man -> auto-returns to Command Room
        completeHireAcceptance(app);
        openCommanders(app);
        clickScene(app, 210, 16); // Developers
        clickScene(app, 160, 90); // Candidate 2 (Thomas Dempsey, 15,000 Cr)
        clickScene(app, 260, 16); // Hire Man -> auto-returns to Command Room
        completeHireAcceptance(app);
        assertThat(((CampaignView.Active) session.projection().campaign())
                        .resources()
                        .credits())
                .isEqualTo(104_000L);

        // Open Surface and verify SurfaceBuildingTiles covers all 25 facilities matching catalogue footprint
        clickScene(app, 150, 175);
        for (var fac : catalogue.facilityTypes()) {
            SurfaceBuildingTiles.BuildingTiles tiles =
                    SurfaceBuildingTiles.forFacility(fac.id().value());
            assertThat(tiles).isNotNull();
            assertThat(tiles.columns()).isEqualTo(fac.footprint().columns());
            assertThat(tiles.rows()).isEqualTo(fac.footprint().rows());
        }

        // Enter Build mode for Housing (kind 7): Shift+click stays in BUILD while affordable; non-Shift reverts
        app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("housing"));
        clickScene(app, 20, 56); // Build button
        assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.BUILD);
        clickSceneWithShift(app, 93 + (4 * 16) + 8, 53 + (4 * 16) + 8);
        assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.BUILD);
        clickScene(app, 93 + (7 * 16) + 8, 53 + (4 * 16) + 8);
        assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.INSPECT);
        clickScene(app, 120, 100); // Info viewport -> returns to BROWSE
        assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.BROWSE);

        // Select University (53,000 Cr): Shift+click stays in BUILD when remaining credits >= cost,
        // then exits BUILD to INSPECT once funds drop below 53,000 Cr.
        var uniSession = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                repeatOn,
                101L,
                new FileSaveStorage(savesDir.resolve("uni")));
        var uniApp = DesktopApplication.forTesting(
                uniSession, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        clickScene(uniApp, 160, 62);
        clickLogical(uniApp, DesktopUiLayout.newGameSetup(1000, 700).nextButton());
        clickScene(uniApp, 240, 100);
        clearHeroSplash(uniApp);
        // Hire Builder Arwen so facility construction is unlocked
        openCommanders(uniApp);
        clickScene(uniApp, 120, 16);
        clickScene(uniApp, 60, 90);
        clickScene(uniApp, 260, 16);
        completeHireAcceptance(uniApp);
        clickScene(uniApp, 150, 175);
        int uniBefore = ((CampaignView.Active) uniSession.projection().campaign()).facilityCount();
        uniApp.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("university"));
        clickScene(uniApp, 20, 56);
        assertThat(uniApp.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.BUILD);
        int[] firstOpen =
                findOpenTile((CampaignView.Active) uniSession.projection().campaign(), 4, 4);
        clickSceneWithShift(uniApp, 93 + ((firstOpen[0] - 1) * 16) + 8, 53 + ((firstOpen[1] - 1) * 16) + 8);
        assertThat(((CampaignView.Active) uniSession.projection().campaign()).facilityCount())
                .isEqualTo(uniBefore + 1);
        assertThat(uniApp.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.BUILD);
        int[] secondOpen =
                findOpenTile((CampaignView.Active) uniSession.projection().campaign(), 4, 4);
        clickSceneWithShift(uniApp, 93 + ((secondOpen[0] - 1) * 16) + 8, 53 + ((secondOpen[1] - 1) * 16) + 8);
        assertThat(((CampaignView.Active) uniSession.projection().campaign()).facilityCount())
                .isEqualTo(uniBefore + 2);
        assertThat(uniApp.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.INSPECT);
        uniApp.dispose();
        app.dispose();
    }

    @Test
    @DisplayName("Canonical 320x200 Advisor Dialogue (24) supports course quotes and Returnable Disk (Cmd 1 in Slot 2)")
    void advisorDialogueSupportsCourseQuotesAndReturnableDisk(@TempDir Path savesDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                17L,
                new FileSaveStorage(savesDir));
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());

        clickScene(app, 160, 62);
        clickLogical(app, DesktopUiLayout.newGameSetup(1000, 700).nextButton());
        clickScene(app, 240, 100);
        clearHeroSplash(app);

        // Hire Builder first so Builder advisor seat (200, 100) becomes visible
        openCommanders(app);
        clickScene(app, 120, 16); // Builders
        clickScene(app, 60, 90); // Candidate 1
        clickScene(app, 260, 16); // Hire Man -> auto-returns to Command Room
        completeHireAcceptance(app);

        // Click seated Builder advisor -> opens Descriptor 24 inside PERSONNEL
        clickScene(app, 210, 130);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.PERSONNEL);
        assertThat(app.uiState().personnelSubscreen()).isEqualTo(DesktopUiState.PersonnelSubscreen.ADVISOR_DIALOGUE);

        // The OS can report the pointer leaving the choice in the same frame as release.
        long beforeDrag = session.projection().revision();
        clickScenePress(app, 160, 132);
        clickSceneRelease(app, 220, 132);
        assertThat(session.projection().revision()).isEqualTo(beforeDrag);
        assertThat(app.uiState().advisorHoverRow()).isZero();

        // Select option 5 ("Send advisor to the university?") at (160, 129) via press -> release
        clickScenePress(app, 160, 132);
        clickSceneRelease(app, 160, 132);
        assertThat(((CampaignView.Active) session.projection().campaign())
                        .economy()
                        .personnel()
                        .activeQuote())
                .isInstanceOf(PersonnelView.ActiveCourseQuoteView.Quoted.class);

        // Toolbar Slot 2 (x=72, y=16) is Returnable Disk Operations (Cmd 1)
        clickScene(app, 72, 16);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
        // Back from Disk (Slot 1 at x=24, y=16) restores PERSONNEL Advisor Dialogue unchanged
        clickScene(app, 24, 16);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.PERSONNEL);
        assertThat(app.uiState().personnelSubscreen()).isEqualTo(DesktopUiState.PersonnelSubscreen.ADVISOR_DIALOGUE);
        assertThat(((CampaignView.Active) session.projection().campaign())
                        .economy()
                        .personnel()
                        .activeQuote())
                .isInstanceOf(PersonnelView.ActiveCourseQuoteView.Quoted.class);

        // Cancel quote via menu 2 option 2 (y=102)
        clickScenePress(app, 160, 104);
        clickSceneRelease(app, 160, 104);
        assertThat(((CampaignView.Active) session.projection().campaign())
                        .economy()
                        .personnel()
                        .activeQuote())
                .isInstanceOf(PersonnelView.ActiveCourseQuoteView.None.class);
        app.dispose();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName("Developer training spells Physics correctly and preserves all other specialisations")
    void developerTrainingLabels(String edition, Path directory) {
        OriginalMediaAssumptions.assumeMediaDir(edition, directory);
        var admitted = ((MediaAdmissionResult.Admitted)
                        MediaAdmission.admit(directory, MediaManifestLoader.loadDefault()))
                .mediaSet();
        var repo = new MediaRoleRepository();
        var options = DesktopDialogueTextCatalogue.readAdvisorMenuOptions(repo, admitted, 3);
        var original = repo.readTextLines(admitted, TextTableAsset.ADVISOR_REPEAT_QUESTIONS)
                .subList(7, 11);
        assertThat(options)
                .containsExactly(
                        original.get(0), "Physics" + original.get(1).substring(7), original.get(2), original.get(3));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName("A save name keeps its punctuation and underscore on both selected and unselected Disk rows")
    void diskLabelRendering(String edition, Path directory, boolean compact, int bytes, @TempDir Path saveDir) {
        OriginalMediaAssumptions.assumeMediaDir(edition, directory);
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff())
                .withMediaDirectory(directory);
        var session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                91L,
                new FileSaveStorage(saveDir));
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoomAndClearSplash(session, app);
            app.dispatchFromUi(new GameCommand.OpenCampaignDisk());
            clickScene(app, 120, 16);
            for (char ch : "_09-A.B(2)'".toCharArray()) {
                app.processKeyTyped(ch);
            }
            app.renderCpuFrameForTesting();
            var canvas = app.presenter().canvas();
            int x = 16 + "Save 1".length() * 6;
            assertThat(canvas.pixelAt(x, 71)).isEqualTo(0xFD);
            app.processKeyDown(Input.Keys.ENTER, false);
            assertThat(app.slotLabelStore().customLabel(1)).contains("Save 1_09-A.B(2)'");
            app.dispatchFromUi(new GameCommand.OpenCampaignDisk());
            app.renderCpuFrameForTesting();
            assertThat(canvas.pixelAt(x, 71)).isEqualTo(0xB4);
            clickScene(app, 110, 76);
            app.renderCpuFrameForTesting();
            assertThat(canvas.pixelAt(x, 71)).isEqualTo(0xB1);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName("A saved name underscore occupies the baseline above the blinking cursor")
    void saveNameUnderscore() {
        var canvas = new IndexedCanvas();
        var charset = new CharsetGlyphSheet(false, new byte[320 * 32], "a".repeat(64));
        DesktopCanvasText.renderInlineEditor(canvas, charset, 16, 64, 19, "A_", true);
        assertThat(canvas.pixelAt(23, 71)).isEqualTo(0xFD);
        assertThat(canvas.pixelAt(23, 70)).isEqualTo(0xFC);
        assertThat(canvas.pixelAt(28, 72)).isEqualTo(0xFD);
    }

    @Test
    @DisplayName("Real colony media decodes dual-edition resources and triggers runtime recovery on corruption")
    void realMediaDecodesTextAndRecoversOnCorruption(@TempDir Path tempRoot) throws Exception {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        AdmittedMediaSet admitted = ((MediaAdmissionResult.Admitted)
                        MediaAdmission.admit(floppyDir, MediaManifestLoader.loadDefault()))
                .mediaSet();
        var repo = new MediaRoleRepository();
        assertThat(repo.readTextLines(admitted, DialogueTextAsset.spaceLocalQuestions(6)))
                .isNotEmpty();
        assertThat(repo.readTextLines(admitted, DialogueTextAsset.spaceLocalReplies(6)))
                .isNotEmpty();
        assertThat(repo.readCommanderBios(admitted)).hasSize(12);

        // Copy real media into tempRoot and corrupt GRAFIKA/MAIN.PIC at runtime
        Path copied = tempRoot.resolve("media");
        Files.createDirectories(copied);
        for (var member : admitted.membersByCanonicalPath().values()) {
            Path target = copied.resolve(member.canonicalRelativePath());
            Files.createDirectories(target.getParent());
            Files.write(target, MediaAdmission.readVerifiedBytes(admitted, member));
        }
        var prefs = ApplicationPreferences.defaults().withMediaDirectory(copied);
        var session = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                SaveStorage.unavailable());
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        clickScene(app, 160, 62);
        clickLogical(app, DesktopUiLayout.newGameSetup(1000, 700).nextButton());
        clickScene(app, 240, 100);
        clearHeroSplash(app);
        app.renderCpuFrameForTesting();
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

        // Retained admission snapshot insulates the running session from post-admission disk corruption, while an
        // explicit runtime failure drops to MEDIA_BOOTSTRAP and RetryMedia still validates on-disk files.
        Files.writeString(copied.resolve("GRAFIKA/MAIN.PIC"), "corrupt-main");
        app.renderCpuFrameForTesting();
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

        AdmittedMediaSet admittedCopy = session.admittedMediaSet().orElseThrow();
        var mainMember = admittedCopy.findMember("GRAFIKA/MAIN.PIC").orElseThrow();
        session.reportMediaFailure(
                admittedCopy,
                new MediaRejection(
                        MediaRejectionReason.MEMBER_FORMAT_INVALID,
                        mainMember.role(),
                        mainMember.canonicalRelativePath(),
                        admittedCopy.recipeId(),
                        admittedCopy.recipeRevision(),
                        "Simulated runtime decode failure"));
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);

        var rejectedRetry = app.dispatchFromUi(new GameCommand.RetryMedia());
        assertThat(rejectedRetry.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(rejectedRetry.reason()).isEqualTo(RejectionReason.MEDIA_REJECTED);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);

        // Restore GRAFIKA/MAIN.PIC and retry -> resumes COMMAND_ROOM seamlessly
        Files.write(
                copied.resolve("GRAFIKA/MAIN.PIC"),
                MediaAdmission.readVerifiedBytes(
                        admitted, admitted.findMember("GRAFIKA/MAIN.PIC").orElseThrow()));
        assertThat(app.dispatchFromUi(new GameCommand.RetryMedia()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        app.dispose();
    }

    @Test
    @DisplayName("Discovery modal editor captures D and T into planet name without triggering shortcut keys")
    void discoveryModalCapturesLettersWithoutShortcutLeak() {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forPositionedNoticeTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true),
                99L,
                SaveStorage.unavailable());
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        clickScene(app, 160, 62);
        clickLogical(app, DesktopUiLayout.newGameSetup(1000, 700).nextButton());
        clickScene(app, 240, 100);
        clearHeroSplash(app);
        SessionProjection baseProjection = session.projection();
        var active = (CampaignView.Active) baseProjection.campaign();
        var startDate = active.date();
        var activeWithDiscovery = new CampaignView.Active(
                active.campaignId(),
                active.hero(),
                active.date(),
                active.opportunityCounter(),
                active.resources(),
                active.facilityCount(),
                active.storyGrade(),
                active.elapsedHours(),
                active.lastCommandElapsedHours(),
                active.owedHourPending(),
                active.knownBodies(),
                active.localForces(),
                new PendingNoticeView.DiscoveryPrompt("disc#1", "sol-2", DiscoveryRoute.OBSERVATORY, "NewEarth"),
                active.economy());
        var promptProjection = new SessionProjection(
                baseProjection.sessionId(),
                baseProjection.revision(),
                baseProjection.health(),
                baseProjection.activeScreen(),
                baseProjection.campaignCreated(),
                baseProjection.mediaState(),
                baseProjection.improvementSelections(),
                activeWithDiscovery,
                baseProjection.saveRequestStatus(),
                baseProjection.legalNextCommands());

        // Discovery starts with Stage 1 blocking announcement ("Your observatory found a new planet"),
        // ignoring shortcuts and holding off inline editor until dismissal reveals Stage 2 naming prompt.
        var input = new DesktopInputRouter();
        app.uiState().syncDiscoveryPrompt("disc#1");
        assertThat(app.uiState().discoveryModalStage()).isEqualTo(DesktopUiState.DiscoveryModalStage.ANNOUNCEMENT);
        assertThat(app.uiState().inlineEditorKind()).isEqualTo(DesktopUiState.InlineEditorKind.NONE);
        KeyboardFocusController.handleKeyDown(app, promptProjection, app.uiState(), input, Input.Keys.D, false);
        assertThat(app.uiState().discoveryModalStage()).isEqualTo(DesktopUiState.DiscoveryModalStage.ANNOUNCEMENT);
        assertThat(app.uiState().inlineEditorKind()).isEqualTo(DesktopUiState.InlineEditorKind.NONE);

        // Click dismisses Stage 1 -> Stage 2 without acknowledging discovery yet
        input.activateSyntheticClick(
                app, promptProjection, app.uiState(), PointerButtons.LEFT_BUTTON_BIT, false, 160, 120);
        assertThat(app.uiState().discoveryModalStage()).isEqualTo(DesktopUiState.DiscoveryModalStage.NAMING);
        assertThat(app.uiState().inlineEditorKind()).isEqualTo(DesktopUiState.InlineEditorKind.DISCOVERY_PLANET_NAME);
        assertThat(app.uiState().inlineText()).isEqualTo("NewEarth");

        KeyboardFocusController.handleKeyDown(app, promptProjection, app.uiState(), input, Input.Keys.BACKSPACE, false);
        KeyboardFocusController.handleKeyDown(app, promptProjection, app.uiState(), input, Input.Keys.D, false);
        app.processKeyTyped('D');
        KeyboardFocusController.handleKeyDown(app, promptProjection, app.uiState(), input, Input.Keys.T, false);
        app.processKeyTyped('T');
        KeyboardFocusController.handleKeyDown(app, promptProjection, app.uiState(), input, Input.Keys.ESCAPE, false);

        assertThat(app.uiState().inlineText()).isEqualTo("NewEartDT");
        assertThat(app.uiState().inlineEditorKind()).isEqualTo(DesktopUiState.InlineEditorKind.DISCOVERY_PLANET_NAME);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(((CampaignView.Active) session.projection().campaign()).date())
                .isEqualTo(startDate);
        assertThat(StaffRole.PILOT).isNotNull();
        app.dispose();
    }

    @Test
    @DisplayName(
            "Planet discovery modal plays 'message' SFX on Stage 1 announcement and submits edited name only after Stage 2 Enter")
    void discoveryModalStagesAnnouncementBeforeNamingPrompt(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults().withMediaDirectory(floppyDir);
        var session = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoomAndClearSplash(session, app);
            movePointerAway(app);
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            var base = session.projection();
            var active = (CampaignView.Active) base.campaign();

            // Verify all wire-key Stage 1 texts with real catalogue system IDs.
            assertThat(DesktopModalRenderer.formatDiscoveryAnnouncementLines(
                            catalogue,
                            new PendingNoticeView.DiscoveryPrompt(
                                    "d1", "amnesty.p3", DiscoveryRoute.OBSERVATORY, "Amnesty 3")))
                    .containsExactly("Your observatory found a new planet", "in Amnesty system");
            assertThat(DesktopModalRenderer.formatDiscoveryAnnouncementLines(
                            catalogue,
                            new PendingNoticeView.DiscoveryPrompt(
                                    "d2", "phoenix.p2", DiscoveryRoute.JADE_DEADLINE, "Phoenix 2")))
                    .containsExactly("Your observatory found a new planet", "in Phoenix system");
            assertThat(DesktopModalRenderer.formatDiscoveryAnnouncementLines(
                            catalogue,
                            new PendingNoticeView.DiscoveryPrompt("d3", "mirach.p1", DiscoveryRoute.FLEET, "Mirach 1")))
                    .containsExactly("Your pilots found a new planet", "in Mirach system");
            assertThat(DesktopModalRenderer.formatDiscoveryAnnouncementLines(
                            catalogue,
                            new PendingNoticeView.DiscoveryPrompt(
                                    "d4", "rigel.p2", DiscoveryRoute.MENTAL_RADAR, "Rigel 2")))
                    .containsExactly("Your Psy-radar found a new planet", "in Rigel system");

            // Test full two-stage interaction through real DiscoveryPrompt notice in DesktopApplication
            var discovered = new CampaignView.Active(
                    active.campaignId(),
                    active.hero(),
                    active.date(),
                    active.opportunityCounter(),
                    active.resources(),
                    active.facilityCount(),
                    active.storyGrade(),
                    active.elapsedHours(),
                    active.lastCommandElapsedHours(),
                    active.owedHourPending(),
                    active.knownBodies(),
                    active.localForces(),
                    new PendingNoticeView.DiscoveryPrompt(
                            "disc#live", "amnesty.p3", DiscoveryRoute.OBSERVATORY, "Amnesty 3"),
                    active.economy());
            var discProj = new SessionProjection(
                    base.sessionId(),
                    base.revision(),
                    base.health(),
                    base.activeScreen(),
                    base.campaignCreated(),
                    base.mediaState(),
                    base.improvementSelections(),
                    discovered,
                    base.saveRequestStatus(),
                    base.legalNextCommands());

            // Before UI sync (stage NONE), renderer still falls back to Stage 1 announcement box (35x2 centred
            // border).
            assertThat(app.uiState().discoveryModalStage()).isEqualTo(DesktopUiState.DiscoveryModalStage.NONE);
            String unsyncedKey = DesktopScreenCompositor.renderOriginalFrame(
                    app.presenter(),
                    app.mediaRoles(),
                    admitted,
                    catalogue,
                    discProj,
                    app.uiState(),
                    List.of(),
                    app.slotLabelStore());
            assertThat(unsyncedKey).isNotBlank();
            assertThat(app.uiState().isDiscoveryNamingActive("disc#live")).isFalse();
            assertThat(app.presenter().canvas().pixelAt(52, 112)).isEqualTo(0x04);
            assertThat(app.presenter().canvas().pixelAt(53, 113)).isEqualTo(0x02);

            DesktopAudioController audio = app.audioController();
            audio.clearSfxHistoryForTesting();
            audio.drainVoicesForTesting();
            app.syncDiscoveryPromptForTesting("disc#live", admitted);
            assertThat(app.uiState().discoveryModalStage()).isEqualTo(DesktopUiState.DiscoveryModalStage.ANNOUNCEMENT);
            assertThat(app.uiState().inlineEditorKind()).isEqualTo(DesktopUiState.InlineEditorKind.NONE);
            assertThat(DesktopModalRenderer.hasBlockingModal(app.uiState(), discProj))
                    .isTrue();
            assertThat(audio.sfxHistoryForTesting()).containsExactly("message");

            var beforeSnapshot = app.uiState().visualSnapshot();
            // Repeat sync on same noticeId must NOT replay "message" SFX or regress stage
            app.syncDiscoveryPromptForTesting("disc#live", admitted);
            assertThat(audio.sfxHistoryForTesting()).containsExactly("message");

            // Dismissing Stage 1 via click transitions to Stage 2 naming prompt without dispatching discovery command
            app.inputRouter()
                    .activateSyntheticClick(
                            app, discProj, app.uiState(), PointerButtons.LEFT_BUTTON_BIT, false, 160, 120);
            assertThat(app.uiState().discoveryModalStage()).isEqualTo(DesktopUiState.DiscoveryModalStage.NAMING);
            assertThat(app.uiState().inlineEditorKind())
                    .isEqualTo(DesktopUiState.InlineEditorKind.DISCOVERY_PLANET_NAME);
            assertThat(app.uiState().inlineText()).isEqualTo("Amnesty 3");
            assertThat(app.uiState().visualSnapshot()).isNotEqualTo(beforeSnapshot);
            assertThat(DesktopModalRenderer.hasBlockingModal(app.uiState(), discProj))
                    .isTrue();
        } finally {
            app.dispose();
        }

        // End-to-end discovery submission through Enter in live PlaySession with deterministic seed.
        var liveSession = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                59L,
                new FileSaveStorage(tempDir.resolve("live-discovery")));
        var liveApp = DesktopApplication.forTesting(
                liveSession, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            enterCommandRoomAndClearSplash(liveSession, liveApp);
            String discoveredBodyId = "";
            String defaultName = "";
            for (int step = 0; step < 6_000; step++) {
                var active = (CampaignView.Active) liveSession.projection().campaign();
                if (active.pendingNotice()
                        instanceof
                        PendingNoticeView.DiscoveryPrompt(String _, String bodyId, DiscoveryRoute _, String name)) {
                    discoveredBodyId = bodyId;
                    defaultName = name;
                    break;
                }
                if (!(active.pendingNotice() instanceof PendingNoticeView.None)) {
                    String nid = extractNoticeId(active.pendingNotice());
                    liveSession
                            .gateway()
                            .submit(CommandEnvelope.of(
                                    liveSession.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.AcknowledgeNotice(nid)));
                    continue;
                }
                if (!active.owedHourPending()) {
                    liveSession
                            .gateway()
                            .submit(CommandEnvelope.of(
                                    liveSession.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.BoostClock(OpportunityGate.ClockGesture.LEFT_RELEASED)));
                }
                liveSession
                        .gateway()
                        .submit(CommandEnvelope.of(
                                liveSession.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.AdvanceOpportunity(OpportunityGate.Phase.WAITING)));
            }
            assertThat(discoveredBodyId).isNotEmpty();

            liveApp.processKeyDown(Input.Keys.SHIFT_LEFT, false);
            long revLocked = liveSession.projection().revision();
            assertThat(liveApp.uiState().discoveryModalStage())
                    .isEqualTo(DesktopUiState.DiscoveryModalStage.ANNOUNCEMENT);
            assertThat(liveApp.uiState().inlineEditorKind()).isEqualTo(DesktopUiState.InlineEditorKind.NONE);

            clickScene(liveApp, 160, 120);
            assertThat(liveSession.projection().revision()).isEqualTo(revLocked);
            assertThat(liveApp.uiState().discoveryModalStage()).isEqualTo(DesktopUiState.DiscoveryModalStage.NAMING);
            assertThat(liveApp.uiState().inlineEditorKind())
                    .isEqualTo(DesktopUiState.InlineEditorKind.DISCOVERY_PLANET_NAME);
            assertThat(liveApp.uiState().inlineText()).isEqualTo(defaultName);

            for (int i = 0; i < defaultName.length(); i++) {
                liveApp.processKeyDown(Input.Keys.BACKSPACE, false);
            }
            for (char c : "JadePrime".toCharArray()) {
                liveApp.processKeyTyped(c);
            }
            liveApp.processKeyDown(Input.Keys.ENTER, false);
            assertThat(liveApp.uiState().discoveryModalStage()).isEqualTo(DesktopUiState.DiscoveryModalStage.NONE);
            assertThat(liveApp.uiState().inlineEditorKind()).isEqualTo(DesktopUiState.InlineEditorKind.NONE);

            var after = (CampaignView.Active) liveSession.projection().campaign();
            assertThat(after.pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
            String targetId = discoveredBodyId;
            assertThat(after.knownBodies())
                    .anyMatch(kb -> kb.bodyId().equals(targetId) && "JadePrime".equals(kb.displayName()));
        } finally {
            liveApp.dispose();
        }
    }

    @Test
    @DisplayName("Hero confirmation splash holds for 120 frames (~2s) unless clicked or key-dismissed")
    void heroConfirmationSplashHoldsFor120FramesUnlessClickedOrKeyDismissed() {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var improvements = ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true);

        var timerSession = PlaySession.forSyntheticTesting(
                catalogue, NewGameSeedLoader.loadStandard(catalogue), improvements, 101L, SaveStorage.unavailable());
        var timerApp = DesktopApplication.forTesting(
                timerSession, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            clickScene(timerApp, 160, 62);
            clickLogical(timerApp, DesktopUiLayout.newGameSetup(1000, 700).nextButton());
            clickScene(timerApp, 240, 100);
            assertThat(timerApp.uiState().heroConfirmationSplash()).isEqualTo(HeroId.HERO_ONE);
            assertThat(timerApp.uiState().heroSplashFramesRemaining())
                    .isEqualTo(DesktopUiState.DEFAULT_HERO_SPLASH_FRAMES);

            for (int i = 0; i < DesktopUiState.DEFAULT_HERO_SPLASH_FRAMES - 1; i++) {
                timerApp.stepAnimationFrameForTesting();
            }
            assertThat(timerApp.uiState().heroConfirmationSplash()).isEqualTo(HeroId.HERO_ONE);
            assertThat(timerApp.uiState().heroSplashFramesRemaining()).isEqualTo(1);

            timerApp.stepAnimationFrameForTesting();
            assertThat(timerApp.uiState().heroConfirmationSplash()).isNull();
            assertThat(timerApp.uiState().heroSplashFramesRemaining()).isZero();
        } finally {
            timerApp.dispose();
        }

        var clickSession = PlaySession.forSyntheticTesting(
                catalogue, NewGameSeedLoader.loadStandard(catalogue), improvements, 102L, SaveStorage.unavailable());
        var clickApp = DesktopApplication.forTesting(
                clickSession, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            clickScene(clickApp, 160, 62);
            clickLogical(clickApp, DesktopUiLayout.newGameSetup(1000, 700).nextButton());
            clickScene(clickApp, 80, 100);
            assertThat(clickApp.uiState().heroConfirmationSplash()).isEqualTo(HeroId.HERO_TWO);
            for (int i = 0; i < 10; i++) {
                clickApp.stepAnimationFrameForTesting();
            }
            assertThat(clickApp.uiState().heroConfirmationSplash()).isEqualTo(HeroId.HERO_TWO);

            // Clicking anywhere dismisses the splash without triggering underlying Room hotspots.
            clickScene(clickApp, 150, 175);
            assertThat(clickApp.uiState().heroConfirmationSplash()).isNull();
            assertThat(clickSession.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        } finally {
            clickApp.dispose();
        }

        var keySession = PlaySession.forSyntheticTesting(
                catalogue, NewGameSeedLoader.loadStandard(catalogue), improvements, 103L, SaveStorage.unavailable());
        var keyApp = DesktopApplication.forTesting(
                keySession, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            clickScene(keyApp, 160, 62);
            clickLogical(keyApp, DesktopUiLayout.newGameSetup(1000, 700).nextButton());
            clickScene(keyApp, 240, 100);
            for (int i = 0; i < 5; i++) {
                keyApp.stepAnimationFrameForTesting();
            }
            assertThat(keyApp.uiState().heroConfirmationSplash()).isEqualTo(HeroId.HERO_ONE);

            keyApp.processKeyDown(Input.Keys.SPACE, false);
            assertThat(keyApp.uiState().heroConfirmationSplash()).isNull();
            assertThat(((CampaignView.Active) keySession.projection().campaign()).elapsedHours())
                    .isZero();
        } finally {
            keyApp.dispose();
        }
    }

    @Test
    @DisplayName("Command Room hotspot 7 animates 4 MAINA2 door frames over 16 ticks before entering Commanders")
    void commandRoomHotspotSevenAnimatesFourDoorFramesOverSixteenTicks(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var improvements = ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true);
        var session = PlaySession.forSyntheticTesting(
                catalogue, NewGameSeedLoader.loadStandard(catalogue), improvements, 104L, SaveStorage.unavailable());
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            clickScene(app, 160, 62);
            clickLogical(app, DesktopUiLayout.newGameSetup(1000, 700).nextButton());
            clickScene(app, 240, 100);
            clearHeroSplash(app);

            clickScene(app, 175, 70);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(app.uiState().isCommandRoomDoorAnimating()).isTrue();
            assertThat(app.uiState().commandRoomDoor()).isEqualTo(DesktopUiState.CommandRoomDoor.COMMANDERS);

            int totalTicks = DesktopUiState.COMMAND_ROOM_DOOR_FRAMES * DesktopUiState.COMMAND_ROOM_DOOR_TICKS_PER_FRAME;
            List<Integer> observedFrames = new ArrayList<>(totalTicks);
            for (int t = 0; t < totalTicks; t++) {
                observedFrames.add(app.uiState().commandRoomDoorFrame());
                if (t == 8) {
                    // Pointer clicks and keyboard shortcuts must not interrupt the door slide.
                    clickScene(app, 150, 175);
                    app.processKeyDown(Input.Keys.F4, false);
                    app.processKeyDown(Input.Keys.ESCAPE, false);
                    assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
                    assertThat(app.uiState().isCommandRoomDoorAnimating()).isTrue();
                }
                app.stepAnimationFrameForTesting();
            }

            assertThat(observedFrames).containsExactly(0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.PERSONNEL);
            assertThat(app.uiState().personnelSubscreen())
                    .isEqualTo(DesktopUiState.PersonnelSubscreen.COMMANDERS_HIRING);
            assertThat(app.uiState().isCommandRoomDoorAnimating()).isFalse();
            assertThat(app.uiState().commandRoomDoor()).isEqualTo(DesktopUiState.CommandRoomDoor.NONE);
        } finally {
            app.dispose();
        }

        Path optionalFloppyDir = OriginalMediaTestPaths.existingFloppyDir().orElse(null);
        if (optionalFloppyDir != null) {
            var prefs = ApplicationPreferences.defaults()
                    .withDefaultImprovements(ImprovementSelections.allOff())
                    .withMediaDirectory(optionalFloppyDir);
            var realSession = PlaySession.create(
                    catalogue,
                    NewGameSeedLoader.loadStandard(catalogue),
                    prefs,
                    MediaManifestLoader.loadDefault(),
                    new FileSaveStorage(tempDir));
            var realApp = DesktopApplication.forTesting(realSession, prefs, PreferencesPersistence.ephemeral());
            try {
                realSession
                        .gateway()
                        .submit(CommandEnvelope.of(
                                realSession.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenNewGameSetup()));
                realSession
                        .gateway()
                        .submit(CommandEnvelope.of(
                                realSession.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.AdvanceFromNewGameSetup()));
                realSession
                        .gateway()
                        .submit(CommandEnvelope.of(
                                realSession.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.SelectHero(HeroId.HERO_ONE)));
                AdmittedMediaSet admitted = realSession.admittedMediaSet().orElseThrow();
                IndexedPicture mainA2 = realApp.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.MAINA2);
                IndexedCanvas canvas = realApp.presenter().canvas();

                clickScene(realApp, 175, 70);
                // Move pointer off (172..189, 49..98) so the hardware cursor does not paint over the door strip.
                realApp.uiState().updatePointerLocation(0, 199, 0, 199, true);
                for (int frame = 0; frame < DesktopUiState.COMMAND_ROOM_DOOR_FRAMES; frame++) {
                    realApp.renderCpuFrameForTesting();
                    int sx = frame * 18;
                    for (int dy = 0; dy < 50; dy++) {
                        for (int dx = 0; dx < 18; dx++) {
                            int expected = (mainA2.indexAt(sx + dx, dy) + 0x40) & 0xFF;
                            assertThat(canvas.pixelAt(172 + dx, 49 + dy)).isEqualTo(expected);
                        }
                    }
                    for (int t = 0; t < DesktopUiState.COMMAND_ROOM_DOOR_TICKS_PER_FRAME; t++) {
                        realApp.stepAnimationFrameForTesting();
                    }
                }
                assertThat(realSession.projection().activeScreen()).isEqualTo(NavigationScreen.PERSONNEL);
            } finally {
                realApp.dispose();
            }
        }
    }

    @Test
    @DisplayName(
            "Disk CD tray animates through DISC_INSERTING -> TRAY_CLOSING -> IDLE_CLOSED and TRAY_OPENING -> DISC_EJECTING -> IDLE_OPEN with clean FIRST_FRAME MAIN17 frames")
    void diskCdTrayAnimatesInsertCloseSwapAndEjectWithMain17FirstFrame(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                105L,
                SaveStorage.unavailable());
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            clickScene(app, 160, 90);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_DISK);
            DesktopUiState ui = app.uiState();
            assertThat(ui.diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.IDLE_OPEN);
            assertThat(ui.diskTrayFrameIndex()).isEqualTo(22);
            assertThat(ui.isDiskTrayAnimating()).isFalse();
            assertThat(ui.isDiskDiscSpriteVisible()).isFalse();

            // Button 1 (Music 1): DISC_INSERTING -> TRAY_CLOSING -> IDLE_CLOSED
            clickScene(app, 280, 160);
            assertThat(ui.diskMusicTrack()).isEqualTo(1);
            assertThat(ui.diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.DISC_INSERTING);
            assertThat(ui.diskTrayFrameIndex()).isEqualTo(22);
            assertThat(ui.isDiskDiscSpriteVisible()).isTrue();
            assertThat(ui.diskDiscStep()).isEqualTo(21);
            clickScene(app, 175, 190);
            assertThat(ui.isDiskMusicDspEnabled()).isTrue();
            assertThat(DesktopInputRouter.activeScreenHotspots(app, session.projection(), ui))
                    .extracting(h -> h.logicalId())
                    .doesNotContain(6, 7, 8);

            List<DesktopUiState.DiskTrayPhase> insertPhases = new ArrayList<>();
            insertPhases.add(ui.diskTrayPhase());
            int prevTrayFrame = ui.diskTrayFrameIndex();
            boolean midInsertClicked = false;
            boolean midCloseClicked = false;
            for (int f = 0; f < 200 && ui.isDiskTrayAnimating(); f++) {
                app.stepAnimationFrameForTesting();
                var phase = ui.diskTrayPhase();
                if (insertPhases.getLast() != phase) {
                    insertPhases.add(phase);
                }
                if (phase == DesktopUiState.DiskTrayPhase.DISC_INSERTING) {
                    if (!midInsertClicked) {
                        midInsertClicked = true;
                        clickScene(app, 297, 160);
                        clickScene(app, 290, 175);
                        assertThat(ui.diskMusicTrack()).isEqualTo(1);
                        assertThat(ui.diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.DISC_INSERTING);
                    }
                    assertThat(ui.diskTrayFrameIndex()).isEqualTo(22);
                    assertThat(ui.isDiskDiscSpriteVisible()).isTrue();
                } else if (phase == DesktopUiState.DiskTrayPhase.TRAY_CLOSING) {
                    if (!midCloseClicked && ui.diskTrayFrameIndex() > 0 && ui.diskTrayFrameIndex() < 22) {
                        midCloseClicked = true;
                        int currentBeforeClick = ui.diskTrayFrameIndex();
                        clickScene(app, 297, 160);
                        assertThat(ui.diskMusicTrack()).isEqualTo(1);
                        assertThat(ui.diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.TRAY_CLOSING);
                        assertThat(ui.diskTrayFrameIndex()).isEqualTo(currentBeforeClick);
                    }
                    assertThat(ui.isDiskDiscSpriteVisible()).isFalse();
                    assertThat(ui.diskTrayFrameIndex()).isLessThanOrEqualTo(prevTrayFrame);
                    prevTrayFrame = ui.diskTrayFrameIndex();
                }
            }
            assertThat(midInsertClicked).isTrue();
            assertThat(midCloseClicked).isTrue();
            assertThat(insertPhases)
                    .containsExactly(
                            DesktopUiState.DiskTrayPhase.DISC_INSERTING,
                            DesktopUiState.DiskTrayPhase.TRAY_CLOSING,
                            DesktopUiState.DiskTrayPhase.IDLE_CLOSED);
            assertThat(ui.diskTrayFrameIndex()).isZero();
            assertThat(ui.isDiskTrayAnimating()).isFalse();

            // Button 2 (Music 2) while IDLE_CLOSED: TRAY_OPENING -> DISC_EJECTING -> DISC_INSERTING -> TRAY_CLOSING ->
            // IDLE_CLOSED
            clickScene(app, 297, 160);
            assertThat(ui.diskMusicTrack()).isEqualTo(2);
            assertThat(ui.diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.TRAY_OPENING);
            List<DesktopUiState.DiskTrayPhase> swapPhases = new ArrayList<>();
            swapPhases.add(ui.diskTrayPhase());
            boolean midOpenClicked = false;
            boolean midEjectClicked = false;
            for (int f = 0; f < 300 && ui.isDiskTrayAnimating(); f++) {
                app.stepAnimationFrameForTesting();
                var phase = ui.diskTrayPhase();
                if (swapPhases.getLast() != phase) {
                    swapPhases.add(phase);
                }
                if (phase == DesktopUiState.DiskTrayPhase.TRAY_OPENING
                        && !midOpenClicked
                        && ui.diskTrayFrameIndex() > 0
                        && ui.diskTrayFrameIndex() < 22) {
                    midOpenClicked = true;
                    int currentBeforeClick = ui.diskTrayFrameIndex();
                    clickScene(app, 290, 175);
                    assertThat(ui.diskMusicTrack()).isEqualTo(2);
                    assertThat(ui.diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.TRAY_OPENING);
                    assertThat(ui.diskTrayFrameIndex()).isEqualTo(currentBeforeClick);
                } else if (phase == DesktopUiState.DiskTrayPhase.DISC_EJECTING && !midEjectClicked) {
                    midEjectClicked = true;
                    clickScene(app, 280, 160);
                    assertThat(ui.diskMusicTrack()).isEqualTo(2);
                    assertThat(ui.diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.DISC_EJECTING);
                }
            }
            assertThat(midOpenClicked).isTrue();
            assertThat(midEjectClicked).isTrue();
            assertThat(swapPhases)
                    .containsExactly(
                            DesktopUiState.DiskTrayPhase.TRAY_OPENING,
                            DesktopUiState.DiskTrayPhase.DISC_EJECTING,
                            DesktopUiState.DiskTrayPhase.DISC_INSERTING,
                            DesktopUiState.DiskTrayPhase.TRAY_CLOSING,
                            DesktopUiState.DiskTrayPhase.IDLE_CLOSED);
            assertThat(ui.diskTrayFrameIndex()).isZero();

            // Button 3 (Stop music): TRAY_OPENING -> DISC_EJECTING -> IDLE_OPEN
            clickScene(app, 290, 175);
            assertThat(ui.diskMusicTrack()).isZero();
            assertThat(ui.diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.TRAY_OPENING);
            List<DesktopUiState.DiskTrayPhase> ejectPhases = new ArrayList<>();
            ejectPhases.add(ui.diskTrayPhase());
            for (int f = 0; f < 200 && ui.isDiskTrayAnimating(); f++) {
                app.stepAnimationFrameForTesting();
                var phase = ui.diskTrayPhase();
                if (ejectPhases.getLast() != phase) {
                    ejectPhases.add(phase);
                }
            }
            assertThat(ejectPhases)
                    .containsExactly(
                            DesktopUiState.DiskTrayPhase.TRAY_OPENING,
                            DesktopUiState.DiskTrayPhase.DISC_EJECTING,
                            DesktopUiState.DiskTrayPhase.IDLE_OPEN);
            assertThat(ui.diskTrayFrameIndex()).isEqualTo(22);
            assertThat(ui.isDiskDiscSpriteVisible()).isFalse();
        } finally {
            app.dispose();
        }

        Path optionalFloppyDir = OriginalMediaTestPaths.existingFloppyDir().orElse(null);
        if (optionalFloppyDir != null) {
            var prefs = ApplicationPreferences.defaults()
                    .withDefaultImprovements(ImprovementSelections.allOff())
                    .withMediaDirectory(optionalFloppyDir);
            var realSession = PlaySession.create(
                    catalogue,
                    NewGameSeedLoader.loadStandard(catalogue),
                    prefs,
                    MediaManifestLoader.loadDefault(),
                    new FileSaveStorage(tempDir));
            var realApp = DesktopApplication.forTesting(realSession, prefs, PreferencesPersistence.ephemeral());
            try {
                clickScene(realApp, 160, 90);
                AdmittedMediaSet admitted = realSession.admittedMediaSet().orElseThrow();
                List<IndexedPicture> main17 =
                        realApp.mediaRoles().readAnimFramesFirstFrame(admitted, CommandRoomAnimAsset.of(17));
                assertThat(main17).hasSize(23);
                IndexedPicture diskPic = realApp.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.DISK);
                IndexedCanvas canvas = realApp.presenter().canvas();

                // Audio backend disabled (Gdx.audio == null): button presses animate PressFrame only; tray stays
                // IDLE_OPEN and indicator lamps remain unlit.
                clickScene(realApp, 280, 160);
                assertThat(realApp.uiState().diskPressedButton()).isEqualTo(1);
                assertThat(realApp.uiState().isDiskTrayAnimating()).isFalse();
                assertThat(realApp.uiState().diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.IDLE_OPEN);
                realApp.renderCpuFrameForTesting();

                // Indicator lamp region stays unlit while audio backend is disabled.
                for (int dy = 0; dy < 10; dy++) {
                    for (int dx = 0; dx < 30; dx++) {
                        assertThat(canvas.pixelAt(181 + dx, 112 + dy))
                                .isEqualTo((diskPic.indexAt(181 + dx, 112 - 49 + dy) + 0x40) & 0xFF);
                    }
                }
            } finally {
                realApp.dispose();
            }

            // Audio backend enabled: real MAIN17 tray pixels animate on Stop / Music 1 and indicator lamps light up.
            var enabledApp = DesktopApplication.builder(realSession, prefs, PreferencesPersistence.ephemeral())
                    .directoryChooser(new NativeDirectoryChooser())
                    .pollSystemPointer(true)
                    .initialStatusBanner("")
                    .frameObserver((_, _, _, _, _) -> {})
                    .audioDeviceFactory((_, _) -> new BlockingNoOpAudioDevice())
                    .build();
            try {
                IndexedPicture diskPic = enabledApp
                        .mediaRoles()
                        .readIndexedPicture(realSession.admittedMediaSet().orElseThrow(), UiScreenPictureAsset.DISK);
                IndexedCanvas enabledCanvas = enabledApp.presenter().canvas();

                clickScene(enabledApp, 160, 90);
                assertThat(realSession.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_DISK);
                assertThat(enabledApp.uiState().diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.IDLE_CLOSED);

                clickScene(enabledApp, 290, 175); // Stop music -> IDLE_CLOSED -> TRAY_OPENING -> DISC_EJECTING
                enabledApp.renderCpuFrameForTesting();
                var closedSnap = new int[100 * 49];
                for (int dy = 0; dy < 49; dy++) {
                    for (int dx = 0; dx < 100; dx++) {
                        closedSnap[(dy * 100) + dx] = enabledCanvas.pixelAt(166 + dx, 150 + dy);
                    }
                }
                for (int f = 0; f < 200 && enabledApp.uiState().isDiskTrayAnimating(); f++) {
                    enabledApp.stepAnimationFrameForTesting();
                }
                assertThat(enabledApp.uiState().isDiskTrayAnimating()).isFalse();
                assertThat(enabledApp.uiState().diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.IDLE_OPEN);
                enabledApp.renderCpuFrameForTesting();
                int diffs = 0;
                for (int dy = 0; dy < 49; dy++) {
                    for (int dx = 0; dx < 100; dx++) {
                        if (enabledCanvas.pixelAt(166 + dx, 150 + dy) != closedSnap[(dy * 100) + dx]) {
                            diffs++;
                        }
                    }
                }
                assertThat(diffs).isGreaterThan(100);

                clickScene(enabledApp, 280, 160); // Music 1 -> DISC_INSERTING -> TRAY_CLOSING -> IDLE_CLOSED
                for (int f = 0; f < 200 && enabledApp.uiState().isDiskTrayAnimating(); f++) {
                    enabledApp.stepAnimationFrameForTesting();
                }
                assertThat(enabledApp.uiState().isDiskTrayAnimating()).isFalse();
                assertThat(enabledApp.uiState().diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.IDLE_CLOSED);
                enabledApp.renderCpuFrameForTesting();
                int litLampDiffs = 0;
                for (int dy = 0; dy < 10; dy++) {
                    for (int dx = 0; dx < 30; dx++) {
                        if (enabledCanvas.pixelAt(181 + dx, 112 + dy)
                                != ((diskPic.indexAt(181 + dx, 112 - 49 + dy) + 0x40) & 0xFF)) {
                            litLampDiffs++;
                        }
                    }
                }
                assertThat(litLampDiffs).isGreaterThan(0);
            } finally {
                enabledApp.dispose();
            }
        }
    }

    @Test
    @DisplayName("Campaign Disk switches, stops, and restarts music with matching lamps and saved preferences")
    void campaignDiskSwitchesStopsAndRestartsMusic(@TempDir Path tempDir) throws IOException {
        Path mediaDir = tempDir.resolve("media");
        MediaRecipe recipe = campaignDiskMedia(mediaDir);
        var prefs = ApplicationPreferences.defaults().withMediaDirectory(mediaDir);
        var store = new PreferencesStore(tempDir.resolve("preferences.json"));
        store.save(prefs);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forMediaTesting(
                catalogue, NewGameSeedLoader.loadStandard(catalogue), prefs, recipe, 105L, SaveStorage.unavailable());
        var app = DesktopApplication.builder(session, prefs, store)
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(false)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> new BlockingNoOpAudioDevice())
                .build();
        try {
            enterCommandRoomAndClearSplash(session, app);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            clickScene(app, 304, 16);
            clickScene(app, 168, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            assertThat(app.uiState().diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.IDLE_CLOSED);
            assertThat(app.uiState().diskTrayFrameIndex()).isZero();
            assertDiskMusic(app, store, AudioPreferences.TRACK_ONE, "ANIM/MAIN1.SPD");

            clickScene(app, 297, 160); // Music 2
            assertDiskMusic(app, store, AudioPreferences.TRACK_TWO, "ANIM/MAIN2.SPD");
            assertThat(app.uiState().isDiskTrayAnimating()).isTrue();
            assertThat(DesktopInputRouter.activeScreenHotspots(app, session.projection(), app.uiState()))
                    .extracting(h -> h.logicalId())
                    .doesNotContain(6, 7, 8);
            clickScene(app, 290, 175); // Stop is ignored while changing discs.
            assertDiskMusic(app, store, AudioPreferences.TRACK_TWO, "ANIM/MAIN2.SPD");
            settleDiskTray(app, DesktopUiState.DiskTrayPhase.IDLE_CLOSED);

            clickScene(app, 290, 175); // Stop
            assertDiskMusic(app, store, AudioPreferences.TRACK_STOPPED, "");
            settleDiskTray(app, DesktopUiState.DiskTrayPhase.IDLE_OPEN);

            clickScene(app, 281, 161); // Music 1
            assertDiskMusic(app, store, AudioPreferences.TRACK_ONE, "ANIM/MAIN1.SPD");
            settleDiskTray(app, DesktopUiState.DiskTrayPhase.IDLE_CLOSED);

            clickScene(app, 290, 175); // Stop again after restarting
            assertDiskMusic(app, store, AudioPreferences.TRACK_STOPPED, "");
            settleDiskTray(app, DesktopUiState.DiskTrayPhase.IDLE_OPEN);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Disk FM and MOD buttons toggle format without CD tray animation and render latched vs raised embossed capitals over MAIN17")
    void diskFmAndModButtonsLatchAndRenderWithoutTrayAnimation(@TempDir Path tempDir) throws IOException {
        // 1. Synthetic dual-format test runs unconditionally without external game media.
        Path syntheticMediaDir = tempDir.resolve("synthetic-media");
        MediaRecipe dualRecipe = campaignDiskDualFormatMedia(syntheticMediaDir);
        var syntheticPrefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true))
                .withMediaDirectory(syntheticMediaDir);
        var store = new PreferencesStore(tempDir.resolve("synthetic-prefs.json"));
        store.save(syntheticPrefs);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var syntheticSession = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                syntheticPrefs,
                dualRecipe,
                106L,
                SaveStorage.unavailable());
        var syntheticApp = DesktopApplication.builder(syntheticSession, syntheticPrefs, store)
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(false)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> new BlockingNoOpAudioDevice())
                .build();
        try {
            enterCommandRoomAndClearSplash(syntheticSession, syntheticApp);
            clickScene(syntheticApp, 304, 16);
            clickScene(syntheticApp, 168, 16);
            assertThat(syntheticSession.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            assertThat(syntheticApp.uiState().diskMusicFormat()).isEqualTo(MusicFormat.MOD);
            assertThat(syntheticApp.audioController().activeMusicPath()).isEqualTo("ANIM/MAIN1.SPD");

            IndexedCanvas syntheticCanvas = syntheticApp.presenter().canvas();
            syntheticApp.uiState().updatePointerLocation(0, 199, 0, 199, true);
            syntheticApp.renderCpuFrameForTesting();
            assertDiskButtonColours(syntheticCanvas, 166, 183, true);
            assertDiskButtonColours(syntheticCanvas, 216, 183, false);
            assertDiskButtonColours(syntheticCanvas, 241, 183, true);
            assertThat(syntheticApp.uiState().isDiskMusicDspEnabled()).isTrue();
            assertThat(syntheticCanvas.pixelAt(169, 186)).isEqualTo(0x50);
            assertThat(syntheticCanvas.pixelAt(169, 187)).isEqualTo(0x4F);
            assertThat(syntheticCanvas.pixelAt(219, 186)).isEqualTo(0xB6);
            assertThat(syntheticCanvas.pixelAt(220, 189)).isEqualTo(0x50);
            assertThat(syntheticCanvas.pixelAt(243, 186)).isEqualTo(0x50);
            assertThat(syntheticCanvas.pixelAt(244, 187)).isEqualTo(0x4F);

            clickScene(syntheticApp, 228, 189); // FM
            assertThat(syntheticApp.uiState().diskMusicFormat()).isEqualTo(MusicFormat.FM);
            assertThat(syntheticApp.audioController().activeMusicPath()).isEqualTo("GRWAR/MAIN1.PIC");
            assertThat(syntheticApp.uiState().isDiskTrayAnimating()).isFalse();
            assertThat(syntheticApp.uiState().diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.IDLE_CLOSED);
            assertThat(syntheticApp.uiState().diskTrayFrameIndex()).isZero();
            assertThat(syntheticApp.uiState().diskPressedButton()).isZero();
            assertThat(store.load().audio().musicFormat()).isEqualTo(MusicFormat.FM);

            syntheticApp.uiState().updatePointerLocation(0, 199, 0, 199, true);
            syntheticApp.renderCpuFrameForTesting();
            assertDiskButtonColours(syntheticCanvas, 216, 183, true);
            assertDiskButtonColours(syntheticCanvas, 241, 183, false);
            assertThat(syntheticCanvas.pixelAt(219, 186)).isEqualTo(0x50);
            assertThat(syntheticCanvas.pixelAt(220, 189)).isEqualTo(0x4F);
            assertThat(syntheticCanvas.pixelAt(243, 186)).isEqualTo(0xB6);
            assertThat(syntheticCanvas.pixelAt(244, 187)).isEqualTo(0x50);

            clickScene(syntheticApp, 290, 175); // Stop -> settle to IDLE_OPEN
            settleDiskTray(syntheticApp, DesktopUiState.DiskTrayPhase.IDLE_OPEN);
            assertThat(syntheticApp.uiState().diskTrayFrameIndex()).isEqualTo(22);

            clickScene(syntheticApp, 253, 189); // MOD while stopped
            assertThat(syntheticApp.uiState().diskMusicFormat()).isEqualTo(MusicFormat.MOD);
            assertThat(syntheticApp.audioController().isPlayingMusic()).isFalse();
            assertThat(syntheticApp.uiState().isDiskTrayAnimating()).isFalse();
            assertThat(syntheticApp.uiState().diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.IDLE_OPEN);
            assertThat(syntheticApp.uiState().diskTrayFrameIndex()).isEqualTo(22);
            assertThat(store.load().audio().musicFormat()).isEqualTo(MusicFormat.MOD);

            clickScene(syntheticApp, 228, 189); // FM while stopped, then Music 2 starts GRWAR/MAIN2.PIC
            assertThat(syntheticApp.uiState().diskMusicFormat()).isEqualTo(MusicFormat.FM);
            clickScene(syntheticApp, 297, 160);
            assertThat(syntheticApp.audioController().activeMusicPath()).isEqualTo("GRWAR/MAIN2.PIC");
            settleDiskTray(syntheticApp, DesktopUiState.DiskTrayPhase.IDLE_CLOSED);

            // Keyboard Tab + Enter switches MOD <-> FM via hotspots 7 and 6 without tray animation.
            tabToHotspotAndActivate(syntheticApp, 242, 183, 264, 195);
            assertThat(syntheticApp.uiState().diskMusicFormat()).isEqualTo(MusicFormat.MOD);
            assertThat(syntheticApp.audioController().activeMusicPath()).isEqualTo("ANIM/MAIN2.SPD");
            assertThat(syntheticApp.uiState().isDiskTrayAnimating()).isFalse();

            // Snapshot reserved deck region x=191..215, y=183..196 before toggling DSP to confirm zero bleed.
            int[][] reservedBefore = new int[14][25];
            for (int ry = 0; ry < 14; ry++) {
                for (int rx = 0; rx < 25; rx++) {
                    reservedBefore[ry][rx] = syntheticCanvas.pixelAt(191 + rx, 183 + ry);
                }
            }

            tabToHotspotAndActivate(syntheticApp, 217, 183, 239, 195);
            assertThat(syntheticApp.uiState().diskMusicFormat()).isEqualTo(MusicFormat.FM);
            assertThat(syntheticApp.audioController().activeMusicPath()).isEqualTo("GRWAR/MAIN2.PIC");
            assertThat(syntheticApp.uiState().isDiskTrayAnimating()).isFalse();

            // Clicking and Tab+Enter on Disk DSP toggles DSP state and latched embossed glyph without tray animation.
            clickScene(syntheticApp, 178, 189);
            assertThat(syntheticApp.uiState().isDiskMusicDspEnabled()).isFalse();
            assertThat(syntheticApp.audioController().isMusicDspEnabled()).isFalse();
            assertThat(syntheticApp.uiState().diskMusicFormat()).isEqualTo(MusicFormat.FM);
            assertThat(syntheticApp.uiState().isDiskTrayAnimating()).isFalse();
            assertThat(syntheticApp.uiState().diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.IDLE_CLOSED);
            assertThat(syntheticApp.uiState().diskTrayFrameIndex()).isZero();
            assertThat(store.load().audio().musicDspEnabled()).isFalse();
            syntheticApp.uiState().updatePointerLocation(0, 199, 0, 199, true);
            syntheticApp.renderCpuFrameForTesting();
            assertDiskButtonColours(syntheticCanvas, 166, 183, false);
            assertThat(syntheticCanvas.pixelAt(169, 186)).isEqualTo(0xB6);
            assertThat(syntheticCanvas.pixelAt(169, 187)).isEqualTo(0x50);
            for (int ry = 0; ry < 14; ry++) {
                for (int rx = 0; rx < 25; rx++) {
                    assertThat(syntheticCanvas.pixelAt(191 + rx, 183 + ry))
                            .as("Reserved region pixel (%d, %d)", 191 + rx, 183 + ry)
                            .isEqualTo(reservedBefore[ry][rx]);
                }
            }

            tabToHotspotAndActivate(syntheticApp, 167, 183, 189, 195);
            assertThat(syntheticApp.uiState().isDiskMusicDspEnabled()).isTrue();
            assertThat(syntheticApp.audioController().isMusicDspEnabled()).isTrue();
            assertThat(syntheticApp.uiState().isDiskTrayAnimating()).isFalse();
            assertThat(store.load().audio().musicDspEnabled()).isTrue();
            syntheticApp.uiState().updatePointerLocation(0, 199, 0, 199, true);
            syntheticApp.renderCpuFrameForTesting();
            assertDiskButtonColours(syntheticCanvas, 166, 183, true);
            assertThat(syntheticCanvas.pixelAt(169, 186)).isEqualTo(0x50);
            assertThat(syntheticCanvas.pixelAt(169, 187)).isEqualTo(0x4F);
        } finally {
            syntheticApp.dispose();
        }

        // 2. Real-asset pixel verification over DISK.PIC / DISKBR.PIC / MAIN17.ANI frame 22 when floppy media is
        // available.
        Path optionalFloppyDir = OriginalMediaTestPaths.existingFloppyDir().orElse(null);
        if (optionalFloppyDir != null) {
            var realPrefs = ApplicationPreferences.defaults()
                    .withDefaultImprovements(ImprovementSelections.allOff())
                    .withMediaDirectory(optionalFloppyDir);
            var realSession = PlaySession.create(
                    catalogue,
                    NewGameSeedLoader.loadStandard(catalogue),
                    realPrefs,
                    MediaManifestLoader.loadDefault(),
                    new FileSaveStorage(tempDir.resolve("real-saves")));
            var realApp = DesktopApplication.builder(realSession, realPrefs, PreferencesPersistence.ephemeral())
                    .directoryChooser(new NativeDirectoryChooser())
                    .pollSystemPointer(true)
                    .initialStatusBanner("")
                    .frameObserver((_, _, _, _, _) -> {})
                    .audioDeviceFactory((_, _) -> new BlockingNoOpAudioDevice())
                    .build();
            try {
                clickScene(realApp, 160, 90);
                assertThat(realSession.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_DISK);
                clickScene(realApp, 290, 175); // Stop music -> settle onto MAIN17 frame 22
                settleDiskTray(realApp, DesktopUiState.DiskTrayPhase.IDLE_OPEN);
                assertThat(realApp.uiState().diskTrayFrameIndex()).isEqualTo(22);

                IndexedCanvas canvas = realApp.presenter().canvas();
                realApp.uiState().updatePointerLocation(0, 199, 0, 199, true);
                realApp.renderCpuFrameForTesting();

                // Initially DSP and MOD are latched (sunken top/left shadow 0x40, active bright red 0x4F) and FM is
                // raised (grey bevel 0x8D, unpressed red 0xB6, no 0x4F).
                assertThat(canvas.pixelAt(167, 185)).isEqualTo(0x40);
                assertThat(canvas.pixelAt(217, 185)).isEqualTo(0x8D);
                assertThat(canvas.pixelAt(242, 185)).isEqualTo(0x40);
                assertDiskButtonColours(canvas, 166, 183, true);
                assertDiskButtonColours(canvas, 216, 183, false);
                assertDiskButtonColours(canvas, 241, 183, true);

                clickScene(realApp, 178, 189); // Click DSP over MAIN17 frame 22 -> toggle off
                assertThat(realApp.uiState().isDiskMusicDspEnabled()).isFalse();
                assertThat(realApp.uiState().diskMusicFormat()).isEqualTo(MusicFormat.MOD);
                assertThat(realApp.uiState().isDiskTrayAnimating()).isFalse();
                assertThat(realApp.uiState().diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.IDLE_OPEN);
                assertThat(realApp.uiState().diskTrayFrameIndex()).isEqualTo(22);
                realApp.uiState().updatePointerLocation(0, 199, 0, 199, true);
                realApp.renderCpuFrameForTesting();
                assertThat(canvas.pixelAt(167, 185)).isEqualTo(0x8D);
                assertDiskButtonColours(canvas, 166, 183, false);

                clickScene(realApp, 228, 189); // Click FM over MAIN17 frame 22
                assertThat(realApp.uiState().diskMusicFormat()).isEqualTo(MusicFormat.FM);
                assertThat(realApp.uiState().isDiskTrayAnimating()).isFalse();
                assertThat(realApp.uiState().diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.IDLE_OPEN);
                assertThat(realApp.uiState().diskTrayFrameIndex()).isEqualTo(22);
                assertThat(realApp.uiState().diskPressedButton()).isZero();

                realApp.uiState().updatePointerLocation(0, 199, 0, 199, true);
                realApp.renderCpuFrameForTesting();
                assertThat(canvas.pixelAt(217, 185)).isEqualTo(0x40);
                assertThat(canvas.pixelAt(242, 185)).isEqualTo(0x8D);
                assertDiskButtonColours(canvas, 216, 183, true);
                assertDiskButtonColours(canvas, 241, 183, false);

                clickScene(realApp, 280, 160); // Music 1 -> settles to IDLE_CLOSED, then swap FM -> MOD immediately
                settleDiskTray(realApp, DesktopUiState.DiskTrayPhase.IDLE_CLOSED);
                clickScene(realApp, 253, 189);
                assertThat(realApp.uiState().diskMusicFormat()).isEqualTo(MusicFormat.MOD);
                assertThat(realApp.uiState().isDiskTrayAnimating()).isFalse();
                assertThat(realApp.uiState().diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.IDLE_CLOSED);

                realApp.uiState().updatePointerLocation(0, 199, 0, 199, true);
                realApp.renderCpuFrameForTesting();
                assertDiskButtonColours(canvas, 216, 183, false);
                assertDiskButtonColours(canvas, 241, 183, true);

                clickScene(realApp, 178, 189); // Toggle DSP back on over IDLE_CLOSED tray
                assertThat(realApp.uiState().isDiskMusicDspEnabled()).isTrue();
                assertThat(realApp.uiState().isDiskTrayAnimating()).isFalse();
                assertThat(realApp.uiState().diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.IDLE_CLOSED);
                realApp.uiState().updatePointerLocation(0, 199, 0, 199, true);
                realApp.renderCpuFrameForTesting();
                assertDiskButtonColours(canvas, 166, 183, true);
            } finally {
                realApp.dispose();
            }
        }
    }

    private static void tabToHotspotAndActivate(DesktopApplication app, int x1, int y1, int x2, int y2) {
        List<KeyboardFocusController.FocusTarget> targets = KeyboardFocusController.computeFocusTargets(
                app, app.session().gateway().readProjection(), app.uiState());
        for (int i = 0; i < targets.size() + 2; i++) {
            app.processKeyDown(Input.Keys.TAB, false);
            int curX = app.uiState().pointerSceneX();
            int curY = app.uiState().pointerSceneY();
            if (curX >= x1 && curX <= x2 && curY >= y1 && curY <= y2) {
                app.processKeyDown(Input.Keys.ENTER, false);
                return;
            }
        }
        throw new AssertionError("Focus never reached [" + x1 + ".." + x2 + ", " + y1 + ".." + y2 + "]");
    }

    private static void assertDiskButtonColours(IndexedCanvas canvas, int dstX, int dstY, boolean expectedLatched) {
        Set<Integer> colours = new HashSet<>();
        for (int dy = 2; dy < 12; dy++) {
            for (int dx = 2; dx < 23; dx++) {
                colours.add(canvas.pixelAt(dstX + dx, dstY + dy));
            }
        }
        assertThat(colours).contains(0x50, 0x8D);
        if (expectedLatched) {
            assertThat(colours).contains(0x4F).doesNotContain(0xB6);
        } else {
            assertThat(colours).contains(0xB6).doesNotContain(0x4F);
        }
    }

    private static void assertDiskMusic(DesktopApplication app, PreferencesStore store, int track, String musicPath) {
        boolean playing = track != AudioPreferences.TRACK_STOPPED;
        var audio = app.audioController();
        assertThat(audio.activeTrackNumber()).isEqualTo(track);
        assertThat(audio.activeMusicPath()).isEqualTo(musicPath);
        assertThat(audio.isPlayingMusic()).isEqualTo(playing);
        assertThat(app.uiState().diskMusicTrack()).isEqualTo(track);
        assertThat(store.load().audio().musicTrack()).isEqualTo(track);

        short[] stereoFrame = new short[2];
        audio.mixNextChunkForTesting(stereoFrame, 1);
        int expectedSampleSign = switch (track) {
            case AudioPreferences.TRACK_ONE -> 1;
            case AudioPreferences.TRACK_TWO -> -1;
            default -> 0;
        };
        assertThat(Integer.signum(stereoFrame[0]))
                .as("Mixed music for track %d", track)
                .isEqualTo(expectedSampleSign);

        app.renderCpuFrameForTesting();
        assertThat(app.session().projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
        IndexedCanvas canvas = app.presenter().canvas();
        var admitted = app.session().admittedMediaSet().orElseThrow();
        var deck = app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.DISKBR);
        assertDiskLamp(canvas, deck, 181, 112, 30, 10, playing);
        assertDiskLamp(canvas, deck, 180, 123, 33, 10, !playing);
        assertDiskLamp(canvas, deck, 288, 124, 3, 6, track == AudioPreferences.TRACK_ONE);
        assertDiskLamp(canvas, deck, 294, 124, 5, 6, track == AudioPreferences.TRACK_TWO);
    }

    private static void assertDiskLamp(
            IndexedCanvas canvas, IndexedPicture deck, int x, int y, int width, int height, boolean lit) {
        // The lamp sheet is offset by (137, 88) from the lamp positions on the Disk screen.
        for (int row = y; row < y + height; row++) {
            for (int column = x; column < x + width; column++) {
                int expected = 0x40 + (lit ? deck.indexAt(column - 137, row - 88) : 0);
                assertThat(canvas.pixelAt(column, row))
                        .as("Disk lamp pixel at (%d, %d)", column, row)
                        .isEqualTo(expected);
            }
        }
    }

    private static void settleDiskTray(DesktopApplication app, DesktopUiState.DiskTrayPhase expectedPhase) {
        for (int tick = 0; tick < 180 && app.uiState().isDiskTrayAnimating(); tick++) {
            app.stepAnimationFrameForTesting();
        }
        assertThat(app.uiState().diskTrayPhase()).isEqualTo(expectedPhase);
    }

    private static final int INITIAL_FACILITIES_BYTES = 14_002;

    private static MediaRecipe campaignDiskMedia(Path root) throws IOException {
        return new MediaRecipe(
                "campaign-disk-test",
                1,
                "test",
                16,
                List.of(
                        writeMedia(
                                root,
                                InitialFacilities.ROLE,
                                BinaryDataAsset.INITIAL_FACILITIES.canonicalRelativePath(),
                                new byte[INITIAL_FACILITIES_BYTES]),
                        writeMedia(root, "scene.disk-control", "GRAFIKA/DISK.PIC", blankPic(320, 151)),
                        writeMedia(root, "sprite.disk-deck-controls", "GRAFIKA/DISKBR.PIC", diskControlsPic()),
                        writeMedia(root, "anim.disk-tray", "ANIM/MAIN17.ANI", blankTrayAnimation()),
                        writeMedia(root, "scene.toolbar-frame", "ICON/ICONMAIN.PIC", blankPic(320, 200)),
                        writeMedia(root, "sprite.toolbar-icons", "ICON/ICON.ALL", blankToolbarIcon()),
                        writeMedia(root, "scene.status-bar", "GRAFIKA/TEXT.PIC", blankPic(320, 17)),
                        writeMedia(root, "font.charset-one", "GRAFIKA/CHARSET1.PIC", blankPic(320, 32)),
                        writeMedia(root, "audio.music", "ANIM/MAIN1.SPD", testMusicModule((byte) 32)),
                        writeMedia(root, "audio.music", "ANIM/MAIN2.SPD", testMusicModule((byte) -32))));
    }

    private static MediaRecipe campaignDiskDualFormatMedia(Path root) throws IOException {
        List<MediaRecipe.RequiredMember> baseMembers =
                new ArrayList<>(campaignDiskMedia(root).requiredMembers());
        baseMembers.add(writeMedia(root, "audio.adlib", "GRWAR/MAIN1.PIC", testAdlibTune(49)));
        baseMembers.add(writeMedia(root, "audio.adlib", "GRWAR/MAIN2.PIC", testAdlibTune(61)));
        return new MediaRecipe("campaign-disk-dual-format-test", 1, "test", 32, baseMembers);
    }

    private static byte[] testAdlibTune(int note) {
        int headerBytes = 0x633;
        int patternBytes = 64 * 9 * 2;
        byte[] decoded = new byte[headerBytes + patternBytes];
        decoded[0] = 0;
        decoded[1] = (byte) 0xFF;
        // Program sustained OPL2 FM instrument 0 (table offset 0x033)
        decoded[0x033] = 0x21;
        decoded[0x034] = 0x21;
        decoded[0x035] = 0x04;
        decoded[0x036] = 0x18;
        decoded[0x037] = (byte) 0xF4;
        decoded[0x038] = (byte) 0xF4;
        decoded[0x039] = 0x27;
        decoded[0x03A] = 0x27;
        decoded[0x03B] = 0x04;
        decoded[headerBytes] = (byte) note;
        decoded[headerBytes + 1] = (byte) 0xF0;
        decoded[headerBytes + (9 * 2) + 1] = 0x01;
        int n = decoded.length;
        byte[] obfuscated = new byte[n];
        for (int i = 0; i < n; i++) {
            obfuscated[n - 1 - i] = (byte) ((decoded[i] - 0x2F) & 0xFF);
        }
        return obfuscated;
    }

    private static MediaRecipe.RequiredMember writeMedia(Path root, String role, String relativePath, byte[] bytes)
            throws IOException {
        Path file = root.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.write(file, bytes);
        return new MediaRecipe.RequiredMember(role, relativePath, bytes.length, MediaAdmission.sha256Hex(bytes));
    }

    private static byte[] blankPic(int width, int height) {
        return fixturePic(width, height, new byte[width * height]);
    }

    private static byte[] diskControlsPic() {
        int width = 320;
        int height = 65;
        byte[] pixels = new byte[width * height];
        // Vary both axes so moving or clipping the source crop changes the lamp pixels.
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                pixels[y * width + x] = (byte) (1 + x % 17 + 17 * (y % 10));
            }
        }
        return fixturePic(width, height, pixels);
    }

    private static byte[] fixturePic(int width, int height, byte[] pixels) {
        return ByteBuffer.allocate(12 + pixels.length + 1 + IndexedPicture.PALETTE_BYTES)
                .order(ByteOrder.LITTLE_ENDIAN)
                .put("SpidyGfx".getBytes(StandardCharsets.US_ASCII))
                .putShort((short) width)
                .putShort((short) height)
                .put(pixels)
                .put((byte) 0x0C)
                .array();
    }

    private static byte[] blankTrayAnimation() {
        int pixelCount = 100 * 49;
        return ByteBuffer.allocate(15 + pixelCount)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putShort((short) pixelCount)
                .put("SpidyAnim".getBytes(StandardCharsets.US_ASCII))
                .putShort((short) 100)
                .putShort((short) 49)
                .array();
    }

    private static byte[] blankToolbarIcon() {
        var icons = ByteBuffer.allocate(51).order(ByteOrder.LITTLE_ENDIAN).putShort((short) 49);
        for (int row = 0; row < 24; row++) {
            icons.put((byte) (0xC0 | 40)).put((byte) 0);
        }
        return icons.put((byte) 0x0C).array();
    }

    private static byte[] testMusicModule(byte sampleValue) {
        // A single note loops a constant sample so the two tracks have distinct PCM signs.
        int headerBytes = 1084;
        int sampleOffset = headerBytes + 1024;
        int sampleBytes = 8;
        var module = ByteBuffer.allocate(sampleOffset + sampleBytes);
        module.putShort(42, (short) (sampleBytes / 2)); // Sample 1 length in words
        module.put(45, (byte) 64); // Sample 1 volume
        module.putShort(48, (short) (sampleBytes / 2)); // Loop the whole sample
        module.put(950, (byte) 1);
        module.put(1080, "M.K.".getBytes(StandardCharsets.US_ASCII));
        module.putInt(headerBytes, 0x01AC1000); // C-2 using sample 1
        Arrays.fill(module.array(), sampleOffset, module.capacity(), sampleValue);
        return module.array();
    }

    @Test
    @DisplayName(
            "Dialogue typewriter reveals characters sequentially over frames and completes immediately on click without premature Bar exit")
    void dialogueTypewriterRevealsSequentiallyAndCompletesOnClick(@TempDir Path tempDir) {
        var unitState = new DesktopUiState();
        unitState.syncTypewriter("unit:1", "abcdefg");
        assertThat(unitState.isTypewriterTyping()).isTrue();
        assertThat(unitState.sliceTypewriterLines(List.of("abc", "defg"))).containsExactly("", "");
        for (int f = 0; f < 4; f++) {
            unitState.advanceFrameTimers();
        }
        assertThat(unitState.sliceTypewriterLines(List.of("abc", "defg"))).containsExactly("ab", "");
        for (int f = 0; f < 6; f++) {
            unitState.advanceFrameTimers();
        }
        assertThat(unitState.sliceTypewriterLines(List.of("abc", "defg"))).containsExactly("abc", "de");
        unitState.completeTypewriter();
        assertThat(unitState.isTypewriterTyping()).isFalse();
        assertThat(unitState.sliceTypewriterLines(List.of("abc", "defg"))).containsExactly("abc", "defg");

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
            clickScene(app, 160, 62);
            clickLogical(app, DesktopUiLayout.newGameSetup(1000, 700).nextButton());
            clickScene(app, 240, 100);
            clearHeroSplash(app);

            // Commanders (Descriptor 2): Candidate bio types sequentially and completes on bio CRT click.
            openCommanders(app);
            clickScene(app, 120, 16); // Builders
            clickScene(app, 60, 90); // Arwen
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().isTypewriterTyping()).isTrue();
            for (int f = 0; f < 4; f++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().isTypewriterTyping()).isTrue();
            clickScene(app, 100, 175); // Bio CRT click completes typing immediately
            assertThat(app.uiState().isTypewriterTyping()).isFalse();

            clickScene(app, 160, 90); // Selecting another candidate resets typewriter cleanly
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().isTypewriterTyping()).isTrue();

            // Unaffordable hire stays in Commanders and types bio refusal reply; click bio CRT completes it.
            clickScene(app, 210, 16); // Developers
            clickScene(app, 260, 90); // Candidate 3 (Klaatoo, unaffordable)
            clickScene(app, 260, 16); // Hire Man
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().isTypewriterTyping()).isTrue();
            clickScene(app, 100, 175);
            assertThat(app.uiState().isTypewriterTyping()).isFalse();

            // Hire Arwen (auto-returns to Command Room) and enter Advisor Dialogue (Descriptor 24)
            clickScene(app, 120, 16); // Builders
            clickScene(app, 60, 90); // Arwen
            clickScene(app, 260, 16); // Hire Man -> Command Room
            completeHireAcceptance(app);
            clickScene(app, 215, 115); // Builder seat -> Advisor Dialogue
            long advisorRevision = session.projection().revision();
            clickSceneRelease(app, 160, 98);
            assertThat(app.uiState().advisorHoverRow()).isOne();
            assertThat(session.projection().revision()).isEqualTo(advisorRevision);
            app.renderCpuFrameForTesting();
            assertThat(snapshotRegion(app.presenter().canvas(), 112, 93, 96, 8)).contains(0xFD);
            clickSceneRelease(app, 1, 180);
            assertThat(app.uiState().advisorHoverRow()).isZero();
            clickScenePress(app, 160, 98);
            clickSceneRelease(app, 160, 98);
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().isTypewriterTyping()).isTrue();
            clickScene(app, 100, 65); // Click question/answer box completes typing
            assertThat(app.uiState().isTypewriterTyping()).isFalse();

            // Clicking a new advisor option while typing switches immediately without blocking.
            clickScenePress(app, 160, 107);
            clickSceneRelease(app, 160, 107);
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().isTypewriterTyping()).isTrue();
            String secondQuestion = app.uiState().advisorQuestionLine();
            clickScenePress(app, 160, 116);
            clickSceneRelease(app, 160, 116);
            assertThat(app.uiState().advisorQuestionLine()).isNotEqualTo(secondQuestion);

            // Space Local Bar (Descriptor 25): first click completes typing; second click acknowledges reply.
            clickScene(app, 24, 16);
            clickScene(app, 105, 70); // Space Local
            clickScene(app, 50, 100); // Bartender
            long barRevision = session.projection().revision();
            clickSceneRelease(app, 50, 138);
            assertThat(app.uiState().barHoverRow()).isOne();
            assertThat(session.projection().revision()).isEqualTo(barRevision);
            app.renderCpuFrameForTesting();
            assertThat(snapshotRegion(app.presenter().canvas(), 6, 134, 96, 8)).contains(0xFD);
            clickSceneRelease(app, 1, 180);
            assertThat(app.uiState().barHoverRow()).isZero();
            clickScenePress(app, 50, 138);
            clickSceneRelease(app, 50, 138);
            app.renderCpuFrameForTesting();

            var activeOffer = ((CampaignView.Active) session.projection().campaign())
                    .economy()
                    .spaceLocal()
                    .pendingOffer();
            assertThat(activeOffer).isInstanceOf(SpaceLocalView.PendingOfferView.Active.class);
            assertThat(((SpaceLocalView.PendingOfferView.Active) activeOffer).replied())
                    .isTrue();
            assertThat(app.uiState().isTypewriterTyping()).isTrue();

            clickScene(app, 100, 150);
            assertThat(app.uiState().isTypewriterTyping()).isFalse();
            var pausedOffer = ((CampaignView.Active) session.projection().campaign())
                    .economy()
                    .spaceLocal()
                    .pendingOffer();
            assertThat(pausedOffer).isInstanceOf(SpaceLocalView.PendingOfferView.Active.class);
            assertThat(((SpaceLocalView.PendingOfferView.Active) pausedOffer).replied())
                    .isTrue();

            clickScene(app, 100, 150);
            var advancedOffer = ((CampaignView.Active) session.projection().campaign())
                    .economy()
                    .spaceLocal()
                    .pendingOffer();
            assertThat(advancedOffer).isInstanceOf(SpaceLocalView.PendingOfferView.Active.class);
            var menu5Offer = (SpaceLocalView.PendingOfferView.Active) advancedOffer;
            assertThat(menu5Offer.replied()).isFalse();
            assertThat(menu5Offer.menuIndex()).isEqualTo(5);
            assertThat(menu5Offer.questions()).containsExactly(3, 4);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Colony Surface BUILD guard rejects invalid states with descriptive flashes and blocking hiba modals, and TerrainPolicy preview checks binding rules")
    void surfaceBuildGuardRejectsInvalidStatesAndTerrainPolicyChecksBinding(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                106L,
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            clickScene(app, 160, 62);
            clickLogical(app, DesktopUiLayout.newGameSetup(1000, 700).nextButton());
            clickScene(app, 240, 100);
            clearHeroSplash(app);
            clickScene(app, 150, 175); // Colony Surface

            // 1) Non-manually-buildable facilities show blocking modals when builder is hired, or prompt for builder
            // first.
            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("command-centre"));
            clickScene(app, 20, 56);
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.BROWSE);
            assertThat(app.uiState().localModal()).isNotNull();
            assertThat(app.uiState().localModal().lines()).containsExactly("You have no builder hired!");
            clickScene(app, 160, 120);

            // 2) Missing builder blocks build mode.
            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("housing"));
            clickScene(app, 20, 56);
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.BROWSE);
            assertThat(app.uiState().localModal()).isNotNull();
            assertThat(app.uiState().localModal().lines()).containsExactly("You have no builder hired!");
            clickScene(app, 160, 120);

            // 3) Hire Builder Arwen (rank 1), verify two-cc, miner-station, derrick, unmet facility requirement,
            // and builder rank guard.
            clickScene(app, 24, 16);
            openCommanders(app);
            clickScene(app, 120, 16); // Builders
            clickScene(app, 60, 90); // Arwen (rank 1)
            clickScene(app, 260, 16); // Hire Man -> Command Room
            completeHireAcceptance(app);
            clickScene(app, 150, 175);

            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("command-centre"));
            clickScene(app, 20, 56);
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.BROWSE);
            assertThat(app.uiState().localModal().lines()).containsExactly("You cannot build two command centres!");
            clickScene(app, 160, 120);

            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("miner-station"));
            clickScene(app, 20, 56);
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.BROWSE);
            assertThat(app.uiState().localModal().lines()).containsExactly("You already have a colony here!");
            clickScene(app, 160, 120);

            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("derrick"));
            clickScene(app, 20, 56);
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.BUILD);
            clickScene(app, 20, 56);
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.BROWSE);

            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("vehicle-plant"));
            clickScene(app, 20, 56);
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.BROWSE);
            assertThat(app.uiState().localModal().lines()).containsExactly("Requires a builder plant to construct.");
            clickScene(app, 160, 120);

            long currentCredits = ((CampaignView.Active) session.projection().campaign())
                    .resources()
                    .credits();
            String rankGatedTypeId = null;
            for (var fac : catalogue.facilityTypes()) {
                var guard = DesktopWorldTextCatalogue.describeBuildGuardInfo(
                        catalogue, fac.id().value());
                if (guard.requiredBuilderRank() >= 2
                        && guard.requiredFacilityIds().isEmpty()
                        && fac.cost() <= currentCredits) {
                    rankGatedTypeId = fac.id().value();
                    break;
                }
            }
            assertThat(rankGatedTypeId).isNotNull();
            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal(rankGatedTypeId));
            clickScene(app, 20, 56);
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.BROWSE);
            assertThat(app.uiState().localModal().lines())
                    .containsExactly("Arwen Nielson cannot construct", "this building yet.");
            clickScene(app, 160, 120);

            // 4) Spend credits below University cost (53,000 Cr), then verify Not enough money + credits flash.
            for (int n = 0; n < 2; n++) {
                int[] open =
                        findOpenTile((CampaignView.Active) session.projection().campaign(), 4, 4);
                var placed = session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.PlaceFacility("university", "amnesty.p5", open[0], open[1], false)));
                assertThat(placed.status()).isEqualTo(CommandStatus.APPLIED);
            }
            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("university"));
            clickScene(app, 20, 56);
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.BROWSE);
            assertThat(app.uiState().statusFlashMessage()).isEqualTo("Not enough money");
            assertThat(app.uiState().isCreditsFlashActive()).isTrue();

            // 5) PlaceFacility refusal mapping & TerrainPolicy delegation.
            assertThat(ColonySurfaceInput.mapPlaceFacilityRejection(app.uiState(), "no_builder_hired"))
                    .isEqualTo("Hire a builder");
            assertThat(ColonySurfaceInput.mapPlaceFacilityRejection(app.uiState(), "insufficient_funds"))
                    .isEqualTo("Not enough money");
            assertThat(ColonySurfaceInput.mapPlaceFacilityRejection(app.uiState(), "not_manually_buildable"))
                    .isEqualTo("Can't build this");
            assertThat(ColonySurfaceInput.mapPlaceFacilityRejection(app.uiState(), "prerequisite_not_met"))
                    .isEqualTo("Requirement unmet");
            assertThat(ColonySurfaceInput.mapPlaceFacilityRejection(app.uiState(), "building_limit_reached"))
                    .isEqualTo("Building limit");
            assertThat(ColonySurfaceInput.mapPlaceFacilityRejection(app.uiState(), "occupied"))
                    .isEqualTo("Can't build here");

            for (int tile = 0; tile <= 30; tile++) {
                assertThat(DesktopWorldTextCatalogue.isTerrainTileBlocked(catalogue, 1, tile))
                        .isEqualTo(catalogue.terrainPolicy(1).isBlocked(tile));
            }
        } finally {
            app.dispose();
        }

        Path optionalFloppyDir = OriginalMediaTestPaths.existingFloppyDir().orElse(null);
        if (optionalFloppyDir != null) {
            var prefs = ApplicationPreferences.defaults()
                    .withDefaultImprovements(ImprovementSelections.allOff())
                    .withMediaDirectory(optionalFloppyDir);
            var realSession = PlaySession.create(
                    catalogue,
                    NewGameSeedLoader.loadStandard(catalogue),
                    prefs,
                    MediaManifestLoader.loadDefault(),
                    new FileSaveStorage(tempDir.resolve("real")));
            var realApp = DesktopApplication.forTesting(realSession, prefs, PreferencesPersistence.ephemeral());
            try {
                realSession
                        .gateway()
                        .submit(CommandEnvelope.of(
                                realSession.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenNewGameSetup()));
                realSession
                        .gateway()
                        .submit(CommandEnvelope.of(
                                realSession.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.AdvanceFromNewGameSetup()));
                realSession
                        .gateway()
                        .submit(CommandEnvelope.of(
                                realSession.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.SelectHero(HeroId.HERO_ONE)));
                realSession
                        .gateway()
                        .submit(CommandEnvelope.of(
                                realSession.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenPersonnel()));
                realSession
                        .gateway()
                        .submit(CommandEnvelope.of(
                                realSession.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.HireCandidate("arwen-nielson")));
                realSession
                        .gateway()
                        .submit(CommandEnvelope.of(
                                realSession.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.ReturnToCommandRoom()));
                realSession
                        .gateway()
                        .submit(CommandEnvelope.of(
                                realSession.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenColonySurface()));
                realApp.renderCpuFrameForTesting();

                AdmittedMediaSet admitted = realSession.admittedMediaSet().orElseThrow();
                var desc = DesktopWorldTextCatalogue.describeBodySurface(catalogue, "amnesty.p5");
                PreparedSurfaceMap map = realApp.mediaRoles().readSurfaceMap(admitted, desc.mapAsset());
                var active = (CampaignView.Active) realSession.projection().campaign();
                int[] blockedCell = null;
                int[] openCell = null;
                for (int r = 1; r <= map.height() - 1; r++) {
                    for (int c = 1; c <= map.width() - 1; c++) {
                        boolean anyBlocked = false;
                        boolean allFree = true;
                        for (int dy = 0; dy < 2; dy++) {
                            for (int dx = 0; dx < 2; dx++) {
                                if (DesktopWorldTextCatalogue.isTerrainTileBlocked(
                                        catalogue, desc.terrainBinding(), map.tileAt(c - 1 + dx, r - 1 + dy))) {
                                    anyBlocked = true;
                                }
                                for (var fac : active.economy().facilities()) {
                                    var fp = SurfaceBuildingTiles.forFacility(fac.typeId());
                                    if ("amnesty.p5".equals(fac.bodyId())
                                            && c + dx >= fac.column()
                                            && c + dx < fac.column() + fp.columns()
                                            && r + dy >= fac.row()
                                            && r + dy < fac.row() + fp.rows()) {
                                        allFree = false;
                                    }
                                }
                            }
                        }
                        if (blockedCell == null && anyBlocked) {
                            blockedCell = new int[] {c, r};
                        }
                        if (openCell == null && !anyBlocked && allFree) {
                            openCell = new int[] {c, r};
                        }
                    }
                }
                assertThat(blockedCell).isNotNull();
                assertThat(openCell).isNotNull();

                realApp.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("housing"));
                realApp.uiState().setSurfaceMode(DesktopUiState.SurfaceMode.BUILD);
                IndexedCanvas canvas = realApp.presenter().canvas();

                realApp.uiState().setSurfaceScroll(blockedCell[0] - 1, blockedCell[1] - 1, map.width(), map.height());
                int bx = 93 + ((blockedCell[0] - 1 - realApp.uiState().surfaceScrollX()) * 16);
                int by = 53 + ((blockedCell[1] - 1 - realApp.uiState().surfaceScrollY()) * 16);
                var bVp = new SceneViewport(320, 200, 1000, 700).sceneToViewport(bx + 8.0, by + 8.0);
                realApp.processPointerObservation(0, bVp.x(), bVp.y(), 1000, 700);
                realApp.renderCpuFrameForTesting();
                assertThat(canvas.pixelAt(bx, by)).isEqualTo(0x14);

                realApp.uiState().setSurfaceScroll(openCell[0] - 1, openCell[1] - 1, map.width(), map.height());
                int ox = 93 + ((openCell[0] - 1 - realApp.uiState().surfaceScrollX()) * 16);
                int oy = 53 + ((openCell[1] - 1 - realApp.uiState().surfaceScrollY()) * 16);
                var oVp = new SceneViewport(320, 200, 1000, 700).sceneToViewport(ox + 8.0, oy + 8.0);
                realApp.processPointerObservation(0, oVp.x(), oVp.y(), 1000, 700);
                realApp.renderCpuFrameForTesting();
                assertThat(canvas.pixelAt(ox, oy)).isEqualTo(0x0A);
            } finally {
                realApp.dispose();
            }
        }
    }

    @Test
    @DisplayName("Mine ADD DROIDS flashes descriptive capacity reason when mine slots are full")
    void mineAddDroidsFlashesCapacityReasonWhenMineSlotsFull(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                107L,
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            clickScene(app, 160, 62);
            clickLogical(app, DesktopUiLayout.newGameSetup(1000, 700).nextButton());
            clickScene(app, 240, 100);
            clearHeroSplash(app);

            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenPersonnel()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.HireCandidate("william-forbs")));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToCommandRoom()));
            var minePlace = session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.PlaceFacility("mine", "amnesty.p5", 1, 5, false)));
            assertThat(minePlace.status()).isEqualTo(CommandStatus.APPLIED);

            advanceUntilFinishedMines(session, 1);

            clickScene(app, 150, 175); // Colony Surface
            var mine = ((CampaignView.Active) session.projection().campaign())
                    .economy().facilities().stream()
                            .filter(f -> "amnesty.p5".equals(f.bodyId()) && "mine".equals(f.typeId()))
                            .findFirst()
                            .orElseThrow();
            clickScene(app, 93 + ((mine.column() - 1) * 16) + 8, 53 + ((mine.row() - 1) * 16) + 8);
            assertThat(app.uiState().isSurfaceShowingMine()).isTrue();

            // Standard seed starts amnesty.p5 with 2 deployed droids and 1 miner droid in stock;
            // with 1 finished mine (capacity 1), ADD DROIDS immediately rejects capacity.
            assertThat(((CampaignView.Active) session.projection().campaign())
                            .economy()
                            .body("amnesty.p5")
                            .orElseThrow()
                            .deployedDroids())
                    .isEqualTo(2);
            clickScene(app, 120, 16);
            assertThat(((CampaignView.Active) session.projection().campaign())
                            .economy()
                            .body("amnesty.p5")
                            .orElseThrow()
                            .deployedDroids())
                    .isEqualTo(2);
            assertThat(app.uiState().statusFlashMessage()).isEqualTo("No free mine slot");

            // Exit mine view, clear flash, then finish 2 more mines (capacity 3) to deploy 2 -> 3 droids
            // and verify the following ADD DROIDS click rejects once capacity is full again.
            clickScene(app, 100, 100);
            assertThat(app.uiState().isSurfaceShowingMine()).isFalse();
            for (int f = 0; f < 60; f++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().statusFlashMessage()).isEmpty();

            for (int col : new int[] {4, 7}) {
                var extraMine = session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.PlaceFacility("mine", "amnesty.p5", col, 5, false)));
                assertThat(extraMine.status()).isEqualTo(CommandStatus.APPLIED);
            }
            advanceUntilFinishedMines(session, 3);

            clickScene(app, 93 + ((mine.column() - 1) * 16) + 8, 53 + ((mine.row() - 1) * 16) + 8);
            assertThat(app.uiState().isSurfaceShowingMine()).isTrue();
            int stock = ((CampaignView.Active) session.projection().campaign())
                    .economy()
                    .homeItemStock()
                    .getOrDefault("miner-droid", 0);
            assertThat(stock).isGreaterThanOrEqualTo(1);

            clickScene(app, 120, 16);
            assertThat(((CampaignView.Active) session.projection().campaign())
                            .economy()
                            .body("amnesty.p5")
                            .orElseThrow()
                            .deployedDroids())
                    .isEqualTo(3);
            assertThat(((CampaignView.Active) session.projection().campaign())
                            .economy()
                            .homeItemStock()
                            .getOrDefault("miner-droid", 0))
                    .isEqualTo(stock - 1);

            clickScene(app, 120, 16);
            assertThat(((CampaignView.Active) session.projection().campaign())
                            .economy()
                            .body("amnesty.p5")
                            .orElseThrow()
                            .deployedDroids())
                    .isEqualTo(3);
            assertThat(app.uiState().statusFlashMessage()).isEqualTo("No free mine slot");

            assertThat(ColonySurfaceInput.mapDeployDroidRejection("No free mining slot on body"))
                    .isEqualTo("No free mine slot");
            assertThat(ColonySurfaceInput.mapDeployDroidRejection("Insufficient mining capacity"))
                    .isEqualTo("No free mine slot");
            assertThat(ColonySurfaceInput.mapDeployDroidRejection("No miner droids in stock"))
                    .isEqualTo("No droids in stock");
            assertThat(ColonySurfaceInput.mapDeployDroidRejection("Maximum 9 droids reached"))
                    .isEqualTo("Max 9 droids");
            assertThat(ColonySurfaceInput.mapDeployDroidRejection("Other failure"))
                    .isEqualTo("Cannot deploy");
        } finally {
            app.dispose();
        }
    }

    private static void advanceUntilFinishedMines(PlaySession session, int targetCount) {
        for (int h = 0; h < 300; h++) {
            drainPendingNotices(session);
            var current = (CampaignView.Active) session.projection().campaign();
            if (countFinishedMines(current) >= targetCount) {
                break;
            }
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.BoostClock(OpportunityGate.ClockGesture.LEFT_RELEASED)));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.AdvanceOpportunity(OpportunityGate.Phase.WAITING)));
            drainPendingNotices(session);
        }
        assertThat(countFinishedMines((CampaignView.Active) session.projection().campaign()))
                .isEqualTo(targetCount);
    }

    private static void drainPendingNotices(PlaySession session) {
        for (int guard = 0; guard < 16; guard++) {
            if (!(session.projection().campaign() instanceof CampaignView.Active activeNotice)) {
                return;
            }
            PendingNoticeView notice = activeNotice.pendingNotice();
            String noticeId = extractNoticeId(notice);
            if (noticeId == null) {
                return;
            }
            GameCommand ack = notice instanceof PendingNoticeView.DiscoveryPrompt
                    ? new GameCommand.AcknowledgeDiscoveryNaming(noticeId, "")
                    : new GameCommand.AcknowledgeNotice(noticeId);
            session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, ack));
        }
    }

    private static int countFinishedMines(CampaignView.Active active) {
        return (int) active.economy().facilities().stream()
                .filter(f -> "amnesty.p5".equals(f.bodyId())
                        && f.remainingWork() == 0
                        && ("mine".equals(f.typeId()) || "miner-station".equals(f.typeId())))
                .count();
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

    private static void openCommanders(DesktopApplication app) {
        clickScene(app, 175, 70);
        int totalDoorFrames =
                DesktopUiState.COMMAND_ROOM_DOOR_FRAMES * DesktopUiState.COMMAND_ROOM_DOOR_TICKS_PER_FRAME;
        for (int i = 0; i < totalDoorFrames; i++) {
            app.stepAnimationFrameForTesting();
        }
    }

    private static int[] findOpenTile(CampaignView.Active active, int cols, int rows) {
        for (int r = 1; r <= 10 - rows; r++) {
            for (int c = 1; c <= 15 - cols; c++) {
                boolean overlaps = false;
                for (var fac : active.economy().facilities()) {
                    if (!"amnesty.p5".equals(fac.bodyId())) {
                        continue;
                    }
                    var fp = SurfaceBuildingTiles.forFacility(fac.typeId());
                    boolean xOverlap = c < fac.column() + fp.columns() && c + cols > fac.column();
                    boolean yOverlap = r < fac.row() + fp.rows() && r + rows > fac.row();
                    if (xOverlap && yOverlap) {
                        overlaps = true;
                        break;
                    }
                }
                if (!overlaps) {
                    return new int[] {c, r};
                }
            }
        }
        throw new IllegalStateException("No open tile found in initial viewport for " + cols + "x" + rows);
    }

    private static void clickScene(DesktopApplication app, int sx, int sy) {
        var pt = new SceneViewport(320, 200, 1000, 700).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, pt.x(), pt.y(), 1000, 700);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, pt.x(), pt.y(), 1000, 700);
        app.processPointerObservation(0, pt.x(), pt.y(), 1000, 700);
    }

    private static void clickSceneWithShift(DesktopApplication app, int sx, int sy) {
        var pt = new SceneViewport(320, 200, 1000, 700).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, true, pt.x(), pt.y(), 1000, 700);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, true, pt.x(), pt.y(), 1000, 700);
        app.processPointerObservation(0, true, pt.x(), pt.y(), 1000, 700);
    }

    private static void clickScenePress(DesktopApplication app, int sx, int sy) {
        var pt = new SceneViewport(320, 200, 1000, 700).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, pt.x(), pt.y(), 1000, 700);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, pt.x(), pt.y(), 1000, 700);
    }

    private static void clickSceneRelease(DesktopApplication app, int sx, int sy) {
        var pt = new SceneViewport(320, 200, 1000, 700).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, pt.x(), pt.y(), 1000, 700);
    }

    @Test
    @DisplayName(
            "Under-construction surface buildings map remaining work stages to EPUL tiles 222->221->220 and render stage pixels")
    void underConstructionBuildingsRenderStageTilesUntilCompleted(@TempDir Path tempDir) {
        assertThat(SurfaceBuildingTiles.constructionStage(0)).isEqualTo(0);
        assertThat(SurfaceBuildingTiles.constructionStage(1)).isEqualTo(1);
        assertThat(SurfaceBuildingTiles.constructionStage(40)).isEqualTo(1);
        assertThat(SurfaceBuildingTiles.constructionStage(41)).isEqualTo(2);
        assertThat(SurfaceBuildingTiles.constructionStage(80)).isEqualTo(2);
        assertThat(SurfaceBuildingTiles.constructionStage(81)).isEqualTo(3);
        assertThat(SurfaceBuildingTiles.constructionStage(160)).isEqualTo(3);

        var mineTiles = SurfaceBuildingTiles.forFacility("mine");
        assertThat(mineTiles).isNotNull();
        assertThat(SurfaceBuildingTiles.tileOrdinalForStage(mineTiles, 0, 0, 160))
                .isEqualTo(222);
        assertThat(SurfaceBuildingTiles.tileOrdinalForStage(mineTiles, 2, 2, 81))
                .isEqualTo(222);
        assertThat(SurfaceBuildingTiles.tileOrdinalForStage(mineTiles, 1, 1, 80))
                .isEqualTo(221);
        assertThat(SurfaceBuildingTiles.tileOrdinalForStage(mineTiles, 1, 1, 41))
                .isEqualTo(221);
        assertThat(SurfaceBuildingTiles.tileOrdinalForStage(mineTiles, 1, 1, 40))
                .isEqualTo(220);
        assertThat(SurfaceBuildingTiles.tileOrdinalForStage(mineTiles, 1, 1, 1)).isEqualTo(220);
        assertThat(SurfaceBuildingTiles.tileOrdinalForStage(mineTiles, 0, 0, 0)).isEqualTo(160);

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
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenNewGameSetup()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.AdvanceFromNewGameSetup()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.SelectHero(HeroId.HERO_ONE)));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenPersonnel()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.HireCandidate("william-forbs")));

            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            var desc = DesktopWorldTextCatalogue.describeBodySurface(catalogue, "amnesty.p5");
            PreparedSurfaceMap map = app.mediaRoles().readSurfaceMap(admitted, desc.mapAsset());
            IndexedPicture epulPic = app.mediaRoles().readIndexedPicture(admitted, PlanetPictureAsset.buildings(1));
            var beforeActive = (CampaignView.Active) session.projection().campaign();
            int[] site = findOpenRealMapSite(beforeActive, catalogue, desc.terrainBinding(), map, 3, 3);
            assertThat(site).isNotNull();

            var placedOutcome = session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.PlaceFacility("mine", "amnesty.p5", site[0], site[1], false)));
            assertThat(placedOutcome.status()).isEqualTo(CommandStatus.APPLIED);

            var placedMine = ((CampaignView.Active) session.projection().campaign())
                    .economy().facilities().stream()
                            .filter(f -> "amnesty.p5".equals(f.bodyId())
                                    && "mine".equals(f.typeId())
                                    && f.column() == site[0]
                                    && f.row() == site[1])
                            .findFirst()
                            .orElseThrow();
            assertThat(placedMine.remainingWork()).isGreaterThan(80);

            var finishedCC = ((CampaignView.Active) session.projection().campaign())
                    .economy().facilities().stream()
                            .filter(f -> "amnesty.p5".equals(f.bodyId()) && f.remainingWork() == 0)
                            .findFirst()
                            .orElseThrow();

            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToCommandRoom()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenColonySurface()));
            app.renderCpuFrameForTesting();

            app.uiState().setSurfaceMode(DesktopUiState.SurfaceMode.BROWSE);
            app.uiState().setSurfaceScroll(site[0] - 1, site[1] - 1, map.width(), map.height());
            app.renderCpuFrameForTesting();
            IndexedCanvas canvas = app.presenter().canvas();

            int slabDiffs = 0;
            int finishedDiffsAtNewSite = 0;
            int slabSx = (222 % 20) * 16;
            int slabSy = (222 / 20) * 16;
            for (int dy = 0; dy < 3; dy++) {
                for (int dx = 0; dx < 3; dx++) {
                    int dstX = 93 + (dx * 16);
                    int dstY = 53 + (dy * 16);
                    int finOrd = mineTiles.tileAt(dx, dy);
                    int finSx = (finOrd % 20) * 16;
                    int finSy = (finOrd / 20) * 16;
                    for (int py = 0; py < 16; py++) {
                        for (int px = 0; px < 16; px++) {
                            int actual = canvas.pixelAt(dstX + px, dstY + py);
                            int expectedSlab = (epulPic.indexAt(slabSx + px, slabSy + py) + 0xB0) & 0xFF;
                            int expectedFin = (epulPic.indexAt(finSx + px, finSy + py) + 0xB0) & 0xFF;
                            if (actual != expectedSlab) {
                                slabDiffs++;
                            }
                            if (actual != expectedFin) {
                                finishedDiffsAtNewSite++;
                            }
                        }
                    }
                }
            }
            assertThat(slabDiffs).isZero();
            assertThat(finishedDiffsAtNewSite).isGreaterThan(0);

            var finTiles = SurfaceBuildingTiles.forFacility(finishedCC.typeId());
            assertThat(finTiles).isNotNull();
            app.uiState()
                    .setSurfaceScroll(
                            Math.max(0, finishedCC.column() - 1),
                            Math.max(0, finishedCC.row() - 1),
                            map.width(),
                            map.height());
            app.renderCpuFrameForTesting();
            int vc = (finishedCC.column() - 1) - app.uiState().surfaceScrollX();
            int vr = (finishedCC.row() - 1) - app.uiState().surfaceScrollY();
            int ccOrd = finTiles.tileAt(0, 0);
            int ccSx = (ccOrd % 20) * 16;
            int ccSy = (ccOrd / 20) * 16;
            int ccDiffs = 0;
            for (int py = 0; py < 16; py++) {
                for (int px = 0; px < 16; px++) {
                    int actual = canvas.pixelAt(93 + (vc * 16) + px, 53 + (vr * 16) + py);
                    int expected = (epulPic.indexAt(ccSx + px, ccSy + py) + 0xB0) & 0xFF;
                    if (actual != expected) {
                        ccDiffs++;
                    }
                }
            }
            assertThat(ccDiffs).isZero();
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Commanders successful HIRE MAN returns automatically to Command Room while unaffordable hire stays with Credits flash")
    void commandersSuccessfulHireReturnsToCommandRoomWhileFailureStays(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                108L,
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            clickScene(app, 160, 62);
            clickLogical(app, DesktopUiLayout.newGameSetup(1000, 700).nextButton());
            clickScene(app, 240, 100);
            clearHeroSplash(app);

            openCommanders(app);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.PERSONNEL);
            assertThat(app.uiState().personnelSubscreen())
                    .isEqualTo(DesktopUiState.PersonnelSubscreen.COMMANDERS_HIRING);

            // Switch to BUILDERS (slot 3 = CMD_BUILDERS at x=120, y=16), pick arwen-nielson (slot 1 at x=60, y=90),
            // click HIRE MAN (slot 6 at x=260, y=16) -> types "Gladly. I accept the position." before
            // debiting/returning.
            clickScene(app, 120, 16);
            clickScene(app, 60, 90);
            assertThat(app.uiState().selectedCandidateId()).isEqualTo("arwen-nielson");
            long creditsBeforeHire = ((CampaignView.Active) session.projection().campaign())
                    .resources()
                    .credits();
            clickScene(app, 260, 16);
            assertThat(app.uiState().isHireAcceptancePending()).isTrue();
            assertThat(app.uiState().hireStatusReply()).isEqualTo("Gladly. I accept the position.");
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.PERSONNEL);
            assertThat(((CampaignView.Active) session.projection().campaign())
                            .resources()
                            .credits())
                    .isEqualTo(creditsBeforeHire);
            assertThat(((CampaignView.Active) session.projection().campaign())
                            .economy()
                            .personnel()
                            .appointments())
                    .doesNotContainKey(StaffRole.BUILDER);
            // Overlapping click during acceptance typing is ignored.
            clickScene(app, 24, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.PERSONNEL);
            assertThat(app.uiState().isHireAcceptancePending()).isTrue();

            // Revealing all 30 chars (60 ticks) keeps the final '.' rendered on PERSONNEL for one hold step before
            // commit.
            int revealTicks = app.uiState().hireAcceptanceReply().length() * 2;
            for (int i = 0; i < revealTicks; i++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().isHireAcceptancePending()).isTrue();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.PERSONNEL);
            assertThat(app.uiState().sliceTypewriterLines(List.of(app.uiState().hireAcceptanceReply())))
                    .containsExactly("Gladly. I accept the position.");
            assertThat(((CampaignView.Active) session.projection().campaign())
                            .resources()
                            .credits())
                    .isEqualTo(creditsBeforeHire);
            assertThat(((CampaignView.Active) session.projection().campaign())
                            .economy()
                            .personnel()
                            .appointments())
                    .doesNotContainKey(StaffRole.BUILDER);

            app.stepAnimationFrameForTesting(); // tick 61: '.' remains visible for a full step before completion
            assertThat(app.uiState().isHireAcceptancePending()).isTrue();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.PERSONNEL);

            app.stepAnimationFrameForTesting(); // tick 62: commits hire and returns to Command Room
            assertThat(app.uiState().isHireAcceptancePending()).isFalse();
            assertThat(((CampaignView.Active) session.projection().campaign())
                            .economy()
                            .personnel()
                            .appointments())
                    .containsEntry(StaffRole.BUILDER, "arwen-nielson");
            assertThat(((CampaignView.Active) session.projection().campaign())
                            .resources()
                            .credits())
                    .isEqualTo(creditsBeforeHire - 1_000L);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

            // Re-open Commanders, switch to DEVELOPERS (slot 5 = x=210), pick unaffordable klaatoo (slot 3 at x=260,
            // y=90), click HIRE MAN -> stays on PERSONNEL with Credits flash and refusal bio reply.
            openCommanders(app);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.PERSONNEL);
            clickScene(app, 210, 16);
            clickScene(app, 260, 90);
            assertThat(app.uiState().selectedCandidateId()).isEqualTo("klaatoo");
            clickScene(app, 260, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.PERSONNEL);
            assertThat(app.uiState().isCreditsFlashActive()).isTrue();
            assertThat(app.uiState().hireStatusReply()).isNotEmpty();

            // Upgrade builder to Elanor (rank 2), then attempting to hire inferior-rank Arwen (rank 1) refuses with
            // the localised outclassed reply, stays on PERSONNEL, does not flash credits, and preserves state.
            clickScene(app, 120, 16);
            clickScene(app, 160, 90);
            clickScene(app, 260, 16);
            completeHireAcceptance(app);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

            openCommanders(app);
            clickScene(app, 120, 16);
            clickScene(app, 60, 90);
            long creditsBeforeInferior = ((CampaignView.Active)
                            session.projection().campaign())
                    .resources()
                    .credits();
            clickScene(app, 260, 16);
            assertThat(app.uiState().isHireAcceptancePending()).isFalse();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.PERSONNEL);
            assertThat(app.uiState().isCreditsFlashActive()).isFalse();
            assertThat(app.uiState().hireStatusReply()).isEqualTo("Your current advisor outranks me.");
            assertThat(((CampaignView.Active) session.projection().campaign())
                            .economy()
                            .personnel()
                            .appointments())
                    .containsEntry(StaffRole.BUILDER, "elanor-brady");
            assertThat(((CampaignView.Active) session.projection().campaign())
                            .resources()
                            .credits())
                    .isEqualTo(creditsBeforeInferior);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName("Planet Info attitude uses delivered 0..69 ten-point morale bands and ignores instant tax clicks")
    void planetInfoAttitudeUsesDeliveredMoraleAndCanonicalTenPointBands() {
        assertThat(DesktopWorldTextCatalogue.formatPopulationAttitude(bodyForAttitude(false, false, 0, 50.0, 50)))
                .isEqualTo("Empty planet, ready for colonisation");
        assertThat(DesktopWorldTextCatalogue.formatPopulationAttitude(bodyForAttitude(false, false, 1200, 50.0, 50)))
                .isEqualTo("Unknown");
        assertThat(DesktopWorldTextCatalogue.formatPopulationAttitude(bodyForAttitude(true, false, 0, 50.0, 69)))
                .isEqualTo("No");
        assertThat(DesktopWorldTextCatalogue.formatPopulationAttitude(bodyForAttitude(true, true, 0, 50.0, 69)))
                .isEqualTo("No");

        double[] sampleMorales = {
            0.0,
            9.99,
            10.0,
            19.99,
            20.0,
            29.99,
            30.0,
            39.99,
            40.0,
            49.99,
            50.0,
            59.99,
            60.0,
            69.0,
            -1.0,
            70.0,
            Double.NaN
        };
        String[] expectedOutputs = {
            "30000 revolting men",
            "30000 revolting men",
            "30000 people hate you",
            "30000 people hate you",
            "30000 people don't like you",
            "30000 people don't like you",
            "30000 neutral men",
            "30000 neutral men",
            "30000 people find you sympathetic",
            "30000 people find you sympathetic",
            "30000 people like you",
            "30000 people like you",
            "30000 loyal people",
            "30000 loyal people",
            "30000",
            "30000",
            "30000"
        };
        for (int i = 0; i < sampleMorales.length; i++) {
            double morale = sampleMorales[i];
            int opposingTarget = morale < 40.0 ? 69 : 0;
            assertThat(DesktopWorldTextCatalogue.formatPopulationAttitude(
                            bodyForAttitude(true, true, 30000, morale, opposingTarget)))
                    .as("delivered morale=%s with opposing target=%d", morale, opposingTarget)
                    .isEqualTo(expectedOutputs[i]);
        }

        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults().withMediaDirectory(floppyDir);
        var session = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                SaveStorage.unavailable());
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            clickScene(app, 160, 62);
            clickLogical(app, DesktopUiLayout.newGameSetup(1000, 700).nextButton());
            clickScene(app, 240, 100);
            clearHeroSplash(app);
            app.renderCpuFrameForTesting();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

            // Command Room slot 5 opens Planet Main (COLONY_SURFACE); surface slot 3 opens Planet Info (COLONY_INFO).
            clickScene(app, 216, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);
            clickScene(app, 120, 16);
            app.renderCpuFrameForTesting();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_INFO);
            assertThat(app.uiState().colonyInfoMode()).isZero();

            BodyEconomyView initialBody = homeBody(session);
            assertThat(initialBody.taxRate()).isEqualTo(3);
            assertThat(initialBody.morale()).isEqualTo(50.0);
            assertThat(DesktopWorldTextCatalogue.formatPopulationAttitude(initialBody))
                    .isEqualTo("30000 people like you");

            IndexedCanvas canvas = app.presenter().canvas();
            int[] attitudeBefore = snapshotRegion(canvas, 97, 69, 216, 8);
            int[] taxAtInitial = snapshotRegion(canvas, 97, 85, 210, 8);

            // Increase tax 3 -> 7 (Slot 4: INCREASE TAX at scene x=168, y=16).
            for (int i = 0; i < 4; i++) {
                clickScene(app, 168, 16);
            }
            app.renderCpuFrameForTesting();
            BodyEconomyView atTax7 = homeBody(session);
            assertThat(atTax7.taxRate()).isEqualTo(7);
            assertThat(atTax7.morale()).isEqualTo(50.0);
            assertThat(DesktopWorldTextCatalogue.formatPopulationAttitude(atTax7))
                    .isEqualTo("30000 people like you");
            assertThat(countDiffPixels(canvas, 97, 69, 216, 8, attitudeBefore)).isZero();
            assertThat(countDiffPixels(canvas, 97, 85, 210, 8, taxAtInitial)).isPositive();

            // Decrease tax 7 -> 0 (Slot 5: DECREASE TAX at scene x=216, y=16).
            int[] taxAt7 = snapshotRegion(canvas, 97, 85, 210, 8);
            for (int i = 0; i < 7; i++) {
                clickScene(app, 216, 16);
            }
            app.renderCpuFrameForTesting();
            BodyEconomyView atTax0 = homeBody(session);
            assertThat(atTax0.taxRate()).isZero();
            assertThat(atTax0.morale()).isEqualTo(50.0);
            assertThat(DesktopWorldTextCatalogue.formatPopulationAttitude(atTax0))
                    .isEqualTo("30000 people like you");
            assertThat(countDiffPixels(canvas, 97, 69, 216, 8, attitudeBefore)).isZero();
            assertThat(countDiffPixels(canvas, 97, 85, 210, 8, taxAt7)).isPositive();

            // Restore tax to 7 and advance hours until delivered morale gradually drops below 40.0.
            for (int i = 0; i < 7; i++) {
                clickScene(app, 168, 16);
            }
            assertThat(homeBody(session).taxRate()).isEqualTo(7);
            int elapsedStart = ((CampaignView.Active) session.projection().campaign()).elapsedHours();
            for (int step = 0; step < 5000 && homeBody(session).morale() >= 40.0; step++) {
                acknowledgePendingNotices(app);
                var active = (CampaignView.Active) session.projection().campaign();
                if (!active.owedHourPending() && active.opportunityCounter() < 100) {
                    app.dispatchFromUi(new GameCommand.BoostClock(OpportunityGate.ClockGesture.LEFT_RELEASED));
                }
                app.dispatchFromUi(new GameCommand.AdvanceOpportunity(OpportunityGate.Phase.WAITING));
            }
            acknowledgePendingNotices(app);
            var activeEnd = (CampaignView.Active) session.projection().campaign();
            if (session.projection().activeScreen() != NavigationScreen.COLONY_INFO) {
                app.dispatchFromUi(new GameCommand.OpenColonyInfo());
            }
            app.renderCpuFrameForTesting();
            BodyEconomyView lateBody = homeBody(session);
            assertThat(activeEnd.elapsedHours()).isGreaterThan(elapsedStart);
            assertThat(lateBody.morale()).isBetween(30.0, 39.999_999);
            assertThat(DesktopWorldTextCatalogue.formatPopulationAttitude(lateBody))
                    .isEqualTo(lateBody.population() + " neutral men");
            assertThat(countDiffPixels(canvas, 97, 69, 216, 8, attitudeBefore)).isPositive();
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Restoring an Advisor Dialogue save preserves quoted advisor staff kind and renders exact FACES portrait pixels")
    void restoringAdvisorDialogueSavePreservesQuotedAdvisorPortraitAndStaffKind(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults().withMediaDirectory(floppyDir);
        var storage = new FileSaveStorage(tempDir);
        var session = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                storage);
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            clickScene(app, 160, 62);
            clickLogical(app, DesktopUiLayout.newGameSetup(1000, 700).nextButton());
            clickScene(app, 240, 100);
            clearHeroSplash(app);

            // Hire Builder Arwen Nielson (advisorStaffKind == 2), open Advisor Dialogue, and request course quote.
            openCommanders(app);
            clickScene(app, 120, 16);
            clickScene(app, 54, 90);
            clickScene(app, 260, 16);
            completeHireAcceptance(app);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

            clickScene(app, 220, 130);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.PERSONNEL);
            assertThat(app.uiState().personnelSubscreen())
                    .isEqualTo(DesktopUiState.PersonnelSubscreen.ADVISOR_DIALOGUE);
            assertThat(app.uiState().advisorStaffKind()).isEqualTo(2);

            clickScene(app, 160, 132);
            assertThat(app.uiState().advisorMenuIndex()).isEqualTo(2);
            assertThat(((CampaignView.Active) session.projection().campaign())
                            .economy()
                            .personnel()
                            .activeQuote())
                    .isInstanceOf(PersonnelView.ActiveCourseQuoteView.Quoted.class);

            // Save in-menu to Slot 1 and reload Slot 1 into fresh SessionId.
            var beforeId = session.sessionId();
            clickScene(app, 72, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            clickScene(app, 60, 66);
            clickScene(app, 120, 16);
            app.processKeyDown(Input.Keys.ENTER, false);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.PERSONNEL);

            // Return to Disk and load Slot 1.
            clickScene(app, 72, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            clickScene(app, 60, 66);
            clickScene(app, 72, 16);
            app.renderCpuFrameForTesting();

            assertThat(session.sessionId()).isNotEqualTo(beforeId);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.PERSONNEL);
            assertThat(app.uiState().personnelSubscreen())
                    .isEqualTo(DesktopUiState.PersonnelSubscreen.ADVISOR_DIALOGUE);
            assertThat(app.uiState().advisorStaffKind()).isEqualTo(2);
            assertThat(app.uiState().advisorMenuIndex()).isEqualTo(2);

            // Pixel oracle: portrait at (5, 90, 98, 109) matches FACES2.PIC rank 1 (src x=5, y=1) rather than DUMA.PIC.
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            IndexedPicture faces2 = app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.FACES2);
            IndexedCanvas canvas = app.presenter().canvas();
            for (int r = 0; r < 109; r++) {
                for (int c = 0; c < 98; c++) {
                    assertThat(canvas.pixelAt(5 + c, 90 + r))
                            .as("FACES2 portrait pixel at (%d,%d)", 5 + c, 90 + r)
                            .isEqualTo((faces2.indexAt(5 + c, 1 + r) + 0x40) & 0xFF);
                }
            }
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Entry Disk with AUTOSAVE enabled selects rolling Autosave row 13 and loads it into Command Room, and failed saves keep prior labels")
    void entryDiskLoadsRollingAutosaveRow13AndFailedSavePreservesLabel(@TempDir Path tempDir) throws IOException {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true))
                .withMediaDirectory(floppyDir);
        var storage = new FileSaveStorage(tempDir);

        // Create a campaign and capture QuickSave into autosave.json.
        var setupSession = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                storage);
        var setupApp = DesktopApplication.forTesting(setupSession, prefs, PreferencesPersistence.ephemeral());
        try {
            clickScene(setupApp, 160, 62);
            clickLogical(setupApp, DesktopUiLayout.newGameSetup(1000, 700).nextButton());
            clickScene(setupApp, 240, 100);
            clearHeroSplash(setupApp);
            setupApp.processKeyDown(Input.Keys.F5, false);
            assertThat(Files.exists(tempDir.resolve("autosave.json"))).isTrue();
        } finally {
            setupApp.dispose();
        }

        // Start a fresh pre-campaign session on the same savesDir and load row 13 from ENTRY_DISK (38).
        var entrySession = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                storage);
        var entryApp = DesktopApplication.forTesting(entrySession, prefs, PreferencesPersistence.ephemeral());
        try {
            var initialEntryId = entrySession.sessionId();
            clickScene(entryApp, 160, 90);
            assertThat(entrySession.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_DISK);
            clickScene(entryApp, 60, 170);
            assertThat(entryApp.uiState().diskSelectedSlot()).isEqualTo(13);
            Path autosave = tempDir.resolve("autosave.json");
            byte[] original = Files.readAllBytes(autosave);
            Files.writeString(autosave, "invalid");
            assertDiskHeader(entryApp, "ERROR", "ERROR", 0xFC);
            Files.write(autosave, original);
            var rolling = (SaveSlotSummary.Occupied) entrySession.saveSlotSummaries().stream()
                    .filter(row -> row.slot() instanceof SaveSlot.RollingSlot)
                    .findFirst()
                    .orElseThrow();
            var d = rolling.date();
            assertDiskHeader(
                    entryApp,
                    Long.toString(rolling.credits()),
                    "%d-%d-%d-%d".formatted(d.year(), d.month(), d.day(), d.hour()),
                    0x34);
            clickScene(entryApp, 24, 16);

            assertThat(entrySession.sessionId()).isNotEqualTo(initialEntryId);
            assertThat(entrySession.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        } finally {
            entryApp.dispose();
        }

        // Verify failed Disk save preserves existing custom label in SaveSlotLabelStore, and VALASZ1 next-menu parsing.
        var failedSaveSession = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                62L,
                SaveStorage.unavailable());
        var failedSaveApp = DesktopApplication.forTesting(
                failedSaveSession, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            failedSaveApp.slotLabelStore().setLabel(1, "OriginalTitle");
            clickScene(failedSaveApp, 160, 62);
            clickLogical(failedSaveApp, DesktopUiLayout.newGameSetup(1000, 700).nextButton());
            clickScene(failedSaveApp, 240, 100);
            clearHeroSplash(failedSaveApp);
            failedSaveApp.dispatchFromUi(new GameCommand.OpenCampaignDisk());
            new DesktopInputRouter().commitDiskSave(failedSaveApp, 1, "AttemptedOverwrite");
            assertThat(failedSaveApp.slotLabelStore().customLabel(1)).contains("OriginalTitle");
        } finally {
            failedSaveApp.dispose();
        }

        assertThat(DesktopDialogueTextCatalogue.parseTwoDigitPrefix("00 All right, I'll go.", 1))
                .isZero();
        assertThat(DesktopDialogueTextCatalogue.parseTwoDigitPrefix("01 Fine, thanks.", 1))
                .isEqualTo(1);
    }

    @Test
    @DisplayName(
            "DesktopInputRouter repeat-placement cap enforces standard 1,000 limit and stays unbounded when extended")
    void repeatPlacementCapRespectsStandardAndExtendedFacilityLimits() {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var stdSession = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff().with(Improvement.REPEAT_PLACEMENT, true),
                63L,
                SaveStorage.unavailable());
        stdSession
                .gateway()
                .submit(CommandEnvelope.of(
                        stdSession.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenNewGameSetup()));
        stdSession
                .gateway()
                .submit(CommandEnvelope.of(
                        stdSession.sessionId(), CommandSource.HEADLESS, new GameCommand.AdvanceFromNewGameSetup()));
        stdSession
                .gateway()
                .submit(CommandEnvelope.of(
                        stdSession.sessionId(), CommandSource.HEADLESS, new GameCommand.SelectHero(HeroId.HERO_ONE)));

        SessionProjection baseStd = stdSession.projection();
        var activeStd = (CampaignView.Active) baseStd.campaign();
        var fundedResources = new CampaignResources(1_000_000L, 0L, 0L, 0L, 0L, 0L, 0L, 10);

        assertThat(ColonySurfaceInput.canAffordMoreOf(
                        catalogue,
                        projectionWithCount(baseStd, activeStd, fundedResources, FacilityManager.STANDARD_LIMIT - 1),
                        "housing"))
                .isTrue();
        assertThat(ColonySurfaceInput.canAffordMoreOf(
                        catalogue,
                        projectionWithCount(baseStd, activeStd, fundedResources, FacilityManager.STANDARD_LIMIT),
                        "housing"))
                .isFalse();

        var extPrefs = ImprovementSelections.allOff()
                .with(Improvement.REPEAT_PLACEMENT, true)
                .with(Improvement.EXTENDED_BUILDINGS, true);
        var extProjection = new SessionProjection(
                baseStd.sessionId(),
                baseStd.revision(),
                baseStd.health(),
                baseStd.activeScreen(),
                baseStd.campaignCreated(),
                baseStd.mediaState(),
                extPrefs,
                baseStd.campaign(),
                baseStd.saveRequestStatus(),
                baseStd.legalNextCommands());
        for (int extendedCount : new int[] {FacilityManager.STANDARD_LIMIT, 32_766, 32_767, 100_000}) {
            assertThat(ColonySurfaceInput.canAffordMoreOf(
                            catalogue,
                            projectionWithCount(extProjection, activeStd, fundedResources, extendedCount),
                            "housing"))
                    .isTrue();
        }
        var unfundedResources = new CampaignResources(0L, 0L, 0L, 0L, 0L, 0L, 0L, 10);
        assertThat(ColonySurfaceInput.canAffordMoreOf(
                        catalogue, projectionWithCount(extProjection, activeStd, unfundedResources, 32_767), "housing"))
                .isFalse();
    }

    private static SessionProjection projectionWithCount(
            SessionProjection base, CampaignView.Active active, CampaignResources resources, int facilityCount) {
        var updatedActive = new CampaignView.Active(
                active.campaignId(),
                active.hero(),
                active.date(),
                active.opportunityCounter(),
                resources,
                facilityCount,
                active.storyGrade(),
                active.elapsedHours(),
                active.lastCommandElapsedHours(),
                active.owedHourPending(),
                active.knownBodies(),
                active.localForces(),
                active.pendingNotice(),
                active.economy());
        return new SessionProjection(
                base.sessionId(),
                base.revision(),
                base.health(),
                base.activeScreen(),
                base.campaignCreated(),
                base.mediaState(),
                base.improvementSelections(),
                updatedActive,
                base.saveRequestStatus(),
                base.legalNextCommands());
    }

    private static BodyEconomyView bodyForAttitude(
            boolean ownedByPlayer, boolean founded, int population, double morale, int moraleTarget) {
        return BodyEconomyView.builder("amnesty.p5", new CampaignResources(0L, 0L, 0L, 0L, 0L, 0L, 0L, 0))
                .ownedByPlayer(ownedByPlayer)
                .founded(founded)
                .foundingHoursRemaining(0)
                .population(population)
                .growthRemainder(0)
                .hospitalRemainder(0)
                .development(40)
                .taxRate(3)
                .morale(morale)
                .moraleTarget(moraleTarget)
                .livingCapacity(0)
                .foodCapacity(0)
                .hospitalCapacity(0)
                .foodShortage(false)
                .housingShortage(false)
                .hospitalShortage(false)
                .medicineShortage(false)
                .stadiumShortage(false)
                .universityShortage(false)
                .diseaseActive(false)
                .hazard(ColonyHazardState.NONE)
                .lowMoraleHours(0)
                .episodes(List.of())
                .constructionPower(0)
                .solarSatellites(0)
                .deployedDroids(0)
                .storageCapacityPerOre(0L)
                .storageAlertArmed(false)
                .storageFullOres(Set.of())
                .visibleOwnerOrdinal(ownedByPlayer ? 1 : 0)
                .visibleOwnerDisplayName(
                        ownedByPlayer ? LocalisedText.of(TextKey.FACTION_PLAYER_LABEL) : LocalisedText.NONE)
                .starMapOwnerFlag(ownedByPlayer ? 2 : 0)
                .hasZoomedVisibleBase(ownedByPlayer && founded)
                .build();
    }

    private static void acknowledgePendingNotices(DesktopApplication app) {
        while (app.session().projection().campaign() instanceof CampaignView.Active active
                && !(active.pendingNotice() instanceof PendingNoticeView.None)) {
            app.dispatchFromUi(new GameCommand.AcknowledgeNotice(extractNoticeId(active.pendingNotice())));
        }
    }

    private static BodyEconomyView homeBody(PlaySession session) {
        var active = (CampaignView.Active) session.projection().campaign();
        return active.economy().body("amnesty.p5").orElseThrow();
    }

    private static int[] snapshotRegion(IndexedCanvas canvas, int x0, int y0, int w, int h) {
        int[] pixels = new int[w * h];
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                pixels[(dy * w) + dx] = canvas.pixelAt(x0 + dx, y0 + dy);
            }
        }
        return pixels;
    }

    private static int countDiffPixels(IndexedCanvas canvas, int x0, int y0, int w, int h, int[] baseline) {
        int diffs = 0;
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                if (canvas.pixelAt(x0 + dx, y0 + dy) != baseline[(dy * w) + dx]) {
                    diffs++;
                }
            }
        }
        return diffs;
    }

    private static int[] findOpenRealMapSite(
            CampaignView.Active active,
            DefinitionCatalogue catalogue,
            int terrainBinding,
            PreparedSurfaceMap map,
            int cols,
            int rows) {
        for (int r = 1; r <= map.height() - rows + 1; r++) {
            for (int c = 1; c <= map.width() - cols + 1; c++) {
                boolean anyBlocked = false;
                boolean overlaps = false;
                for (int dy = 0; dy < rows && !anyBlocked; dy++) {
                    for (int dx = 0; dx < cols; dx++) {
                        if (DesktopWorldTextCatalogue.isTerrainTileBlocked(
                                catalogue, terrainBinding, map.tileAt(c - 1 + dx, r - 1 + dy))) {
                            anyBlocked = true;
                            break;
                        }
                        for (var fac : active.economy().facilities()) {
                            var fp = SurfaceBuildingTiles.forFacility(fac.typeId());
                            if ("amnesty.p5".equals(fac.bodyId())
                                    && c + dx >= fac.column()
                                    && c + dx < fac.column() + fp.columns()
                                    && r + dy >= fac.row()
                                    && r + dy < fac.row() + fp.rows()) {
                                overlaps = true;
                            }
                        }
                    }
                }
                if (!anyBlocked && !overlaps) {
                    return new int[] {c, r};
                }
            }
        }
        return null;
    }

    private static void clickLogical(DesktopApplication app, DesktopUiLayout.UiRect rect) {
        app.processPointerObservation(0, rect.centreX(), rect.centreY(), 1000, 700);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, rect.centreX(), rect.centreY(), 1000, 700);
    }

    private static void clearHeroSplash(DesktopApplication app) {
        for (int i = 0; i < DesktopUiState.DEFAULT_HERO_SPLASH_FRAMES; i++) {
            app.stepAnimationFrameForTesting();
        }
    }

    private static void enterCommandRoomAndClearSplash(PlaySession session, DesktopApplication app) {
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenNewGameSetup()));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.AdvanceFromNewGameSetup()));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.SelectHero(HeroId.HERO_ONE)));
        clearHeroSplash(app);
    }

    @Test
    @DisplayName(
            "Space Local Bar composites and advances all nine A1..A9 KOCSMAAN tracks when no patron overlay suppresses them")
    void spaceLocalRendersAndAnimatesAllNineBarTracksWithoutPatronSuppression(@TempDir Path tempDir) {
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
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenNewGameSetup()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.AdvanceFromNewGameSetup()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.SelectHero(HeroId.HERO_ONE)));
            clickScene(app, 100, 70);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_LOCAL);

            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            var base = (CampaignView.Active) session.projection().campaign();
            var baseEco = base.economy();
            var unsuppressedLocal = new SpaceLocalView(
                    Map.of(),
                    List.of(),
                    new SpaceLocalView.PendingOfferView.None(),
                    UnmodifiableEnumSet.empty(SpaceLocalFlag.class));
            var unsuppressedEco = ColonyEconomyView.builder()
                    .selectedBodyId(baseEco.selectedBodyId())
                    .terminalHomeLoss(baseEco.terminalHomeLoss())
                    .treasuryCarry(baseEco.treasuryCarry())
                    .bodies(baseEco.bodies())
                    .facilities(baseEco.facilities())
                    .personnel(baseEco.personnel())
                    .spaceLocal(unsuppressedLocal)
                    .homeItemStock(baseEco.homeItemStock())
                    .build();
            var unsuppressedCampaign = new CampaignView.Active(
                    base.campaignId(),
                    base.hero(),
                    base.date(),
                    base.opportunityCounter(),
                    base.resources(),
                    base.facilityCount(),
                    base.storyGrade(),
                    base.elapsedHours(),
                    base.lastCommandElapsedHours(),
                    base.owedHourPending(),
                    base.knownBodies(),
                    base.localForces(),
                    base.pendingNotice(),
                    unsuppressedEco);

            var canvas = new IndexedCanvas();
            var dac = new VgaDac();
            dac.initialiseSharedChrome(
                    app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.ICON_MAIN),
                    app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.TEXT));
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);
            DesktopUiState ui = app.uiState();

            SpaceLocalAndDiplomacyRenderer.renderSpaceLocal(
                    canvas, dac, app.mediaRoles(), admitted, charset, unsuppressedCampaign, ui);

            List<SheetAnimationDef> defs = DesktopSceneAnimations.SPACE_LOCAL_BAR_ANIMS;
            var entrySnapshots = new int[defs.size()][];
            for (int i = 0; i < defs.size(); i++) {
                var def = defs.get(i);
                int w = i == 1 ? def.grid().width() - 1 : def.grid().width();
                int dstX = def.target().dstX();
                int dstY = def.target().dstY();
                int h = def.grid().height();
                entrySnapshots[i] = new int[w * h];
                for (int dy = 0; dy < h; dy++) {
                    for (int dx = 0; dx < w; dx++) {
                        entrySnapshots[i][(dy * w) + dx] = canvas.pixelAt(dstX + dx, dstY + dy);
                    }
                }
            }

            var firstChangedTick = new int[defs.size()];
            Arrays.fill(firstChangedTick, -1);
            for (int tick = 1; tick <= 65; tick++) {
                ui.advanceFrameTimers();
                SpaceLocalAndDiplomacyRenderer.renderSpaceLocal(
                        canvas, dac, app.mediaRoles(), admitted, charset, unsuppressedCampaign, ui);
                for (int i = 0; i < defs.size(); i++) {
                    if (firstChangedTick[i] >= 0) {
                        continue;
                    }
                    var def = defs.get(i);
                    int w = i == 1 ? def.grid().width() - 1 : def.grid().width();
                    int dstX = def.target().dstX();
                    int dstY = def.target().dstY();
                    int h = def.grid().height();
                    int diffs = 0;
                    for (int dy = 0; dy < h; dy++) {
                        for (int dx = 0; dx < w; dx++) {
                            if (canvas.pixelAt(dstX + dx, dstY + dy) != entrySnapshots[i][(dy * w) + dx]) {
                                diffs++;
                            }
                        }
                    }
                    if (diffs > 0) {
                        firstChangedTick[i] = tick;
                    }
                }
            }

            Set<Integer> distinctTicks = new HashSet<>();
            for (int i = 0; i < defs.size(); i++) {
                assertThat(firstChangedTick[i])
                        .as("Expected Space Local A%d to advance cleanly on real KOCSMAAN.PIC", i + 1)
                        .isPositive();
                distinctTicks.add(firstChangedTick[i]);
            }
            assertThat(distinctTicks.size()).isGreaterThanOrEqualTo(6);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Commanders role buttons play role voices on change or 'x' on re-click, and Hire plays 'x'/'welcome'/'hiba'")
    void commandersRoleAndHireButtonsPlayExactSfx(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults().withMediaDirectory(floppyDir);
        var session = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoomAndClearSplash(session, app);
            openCommanders(app);
            DesktopAudioController audio = app.audioController();
            var personnel = ((CampaignView.Active) session.projection().campaign())
                    .economy()
                    .personnel();

            audio.clearSfxHistoryForTesting();
            audio.drainVoicesForTesting();
            // Clicking any discipline button (including initially active PILOTS) always plays its discipline voiceover
            // and clicking PILOTS preserves an already-selected candidate bio.
            clickScene(app, 72, 16);
            assertThat(audio.sfxHistoryForTesting()).containsExactly("pilots");
            clickScene(app, 55, 100);
            String firstPilot = app.uiState().selectedCandidateId();
            assertThat(firstPilot).isNotEmpty();
            clickScene(app, 72, 16);
            assertThat(app.uiState().selectedCandidateId()).isEqualTo(firstPilot);
            assertThat(audio.sfxHistoryForTesting()).containsExactly("pilots", "pilots");

            // Change roles -> BUILDERS ("builders", repeat "builders"), FIGHTERS ("fighters"), DEVELOPERS ("develope"),
            // PILOTS ("pilots")
            clickScene(app, 120, 16);
            clickScene(app, 120, 16);
            clickScene(app, 168, 16);
            clickScene(app, 216, 16);
            clickScene(app, 72, 16);
            assertThat(audio.sfxHistoryForTesting())
                    .containsExactly("pilots", "pilots", "builders", "builders", "fighters", "develope", "pilots");

            // Hire with no candidate selected -> "x"
            audio.clearSfxHistoryForTesting();
            audio.drainVoicesForTesting();
            clickScene(app, 264, 16);
            assertThat(audio.sfxHistoryForTesting()).containsExactly("x");

            // Hire an affordable builder first -> types acceptance ("kiiro" including final '.'), then fires "welcome"
            // cleanly
            clickScene(app, 120, 16);
            int[] slotCentresX = {55, 160, 265};
            clickScene(app, slotCentresX[0], 100);
            audio.clearSfxHistoryForTesting();
            clickScene(app, 264, 16);
            int revealTicks = app.uiState().hireAcceptanceReply().length() * 2;
            for (int i = 0; i < revealTicks; i++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(audio.sfxHistoryForTesting()).endsWith("kiiro").doesNotContain("welcome");
            audio.clearSfxHistoryForTesting();
            completeHireAcceptance(app);
            assertThat(audio.sfxHistoryForTesting()).containsExactly("welcome");

            // Drain credits below the most expensive developer's hireCost via expensive pilot + developer, or find any
            // candidate whose hireCost exceeds current credits -> Hire -> "hiba".
            openCommanders(app);
            clickScene(app, 72, 16); // switch back to PILOTS
            List<PersonnelView.CandidateView> pilots = personnel.candidates().stream()
                    .filter(c -> c.role() == StaffRole.PILOT)
                    .toList();
            if (!pilots.isEmpty()) {
                int maxPilotIdx = 0;
                for (int i = 1; i < pilots.size() && i < 3; i++) {
                    if (pilots.get(i).hireCost() > pilots.get(maxPilotIdx).hireCost()) {
                        maxPilotIdx = i;
                    }
                }
                clickScene(app, slotCentresX[maxPilotIdx], 100);
                clickScene(app, 264, 16); // spend on expensive pilot
                completeHireAcceptance(app);
            }
            long remCredits = ((CampaignView.Active) session.projection().campaign())
                    .resources()
                    .credits();
            clickScene(app, 216, 16); // DEVELOPERS
            List<PersonnelView.CandidateView> devs = personnel.candidates().stream()
                    .filter(c -> c.role() == StaffRole.DEVELOPER)
                    .toList();
            int overBudgetIdx = -1;
            for (int i = 0; i < devs.size() && i < 3; i++) {
                if (devs.get(i).hireCost() > remCredits) {
                    overBudgetIdx = i;
                    break;
                }
            }
            assertThat(overBudgetIdx).isGreaterThanOrEqualTo(0);
            clickScene(app, slotCentresX[overBudgetIdx], 100);
            audio.clearSfxHistoryForTesting();
            clickScene(app, 264, 16);
            assertThat(audio.sfxHistoryForTesting()).containsExactly("hiba");
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().isTypewriterTyping()).isTrue();
            app.uiState().completeTypewriter();
            assertThat(app.uiState().isTypewriterTyping()).isFalse();

            // Repeating the identical failed hire resets the typewriter so 'kiiro' chirps again.
            clickScene(app, 264, 16);
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().isTypewriterTyping()).isTrue();
            audio.clearSfxHistoryForTesting();
            for (int t = 0; t < 4; t++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(audio.sfxHistoryForTesting()).contains("kiiro");
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Typewriter character reveal plays 'kiiro' only on non-whitespace chars across screens and never floods on click")
    void typewriterRevealsChirpKiiroOnNonWhitespaceAcrossScreensWithoutClickFlood(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults().withMediaDirectory(floppyDir);
        var session = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoomAndClearSplash(session, app);
            DesktopAudioController audio = app.audioController();

            // 1. Commanders bio typewriter ("William Forbs says:" -> 'W' non-space, 'i', ..., ' ' space)
            openCommanders(app);
            clickScene(app, 55, 100);
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().isTypewriterTyping()).isTrue();
            audio.clearSfxHistoryForTesting();
            // Step 2 ticks per char across first ~12 chars ("<First> <Last>...") -> must include both non-space and
            // space
            for (int t = 0; t < 24; t++) {
                app.stepAnimationFrameForTesting();
            }
            long chirpsAfter12 = audio.sfxHistoryForTesting().stream()
                    .filter("kiiro"::equals)
                    .count();
            assertThat(chirpsAfter12).isBetween(8L, 11L);

            // Click typewriter area mid-reveal -> completes immediately with zero chirp flood
            audio.clearSfxHistoryForTesting();
            clickScene(app, 100, 175);
            assertThat(app.uiState().isTypewriterTyping()).isFalse();
            assertThat(audio.sfxHistoryForTesting()).doesNotContain("kiiro");

            // 2. Return & test Space Local reply typewriter -> chirps on reveal, no flood on complete
            clickScene(app, 24, 16);
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenSpaceLocal()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.OpenLocalActor(LocalActor.BARTENDER)));
            var offer = (SpaceLocalView.PendingOfferView.Active)
                    ((CampaignView.Active) session.projection().campaign())
                            .economy()
                            .spaceLocal()
                            .pendingOffer();
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.ChooseLocalQuestion(
                                    offer.questions().getFirst())));
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().isTypewriterTyping()).isTrue();
            audio.clearSfxHistoryForTesting();
            for (int t = 0; t < 8; t++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(audio.sfxHistoryForTesting()).contains("kiiro");

            // 3. Test Advisor dialogue typewriter, repeat identical question reset, width clipping, & Credits
            // typewriter
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.AcknowledgeLocalReply()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.CloseLocalDialogue()));
            clickScene(app, 24, 16); // Back from Space Local -> Command Room
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            openCommanders(app);
            clickScene(app, 120, 16); // Builders
            clickScene(app, 60, 90); // Hire Arwen Nielson -> returns to Command Room
            clickScene(app, 260, 16);
            completeHireAcceptance(app);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            clickScene(app, 210, 130); // Seated Builder -> Advisor Dialogue (24)
            assertThat(app.uiState().personnelSubscreen())
                    .isEqualTo(DesktopUiState.PersonnelSubscreen.ADVISOR_DIALOGUE);
            clickScene(app, 160, 96); // Option 1
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().isTypewriterTyping()).isTrue();
            audio.clearSfxHistoryForTesting();
            for (int t = 0; t < 8; t++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(audio.sfxHistoryForTesting()).contains("kiiro");
            app.uiState().completeTypewriter();
            assertThat(app.uiState().isTypewriterTyping()).isFalse();

            // Repeating identical Advisor question resets typewriter and emits 'kiiro' again.
            clickScene(app, 160, 96);
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().isTypewriterTyping()).isTrue();
            audio.clearSfxHistoryForTesting();
            for (int t = 0; t < 8; t++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(audio.sfxHistoryForTesting()).contains("kiiro");

            // Advisor strings exceeding 52/51 display columns must be truncated before typewriter scheduling.
            app.uiState().setAdvisorExchange("Q".repeat(60), "A".repeat(60), "");
            app.renderCpuFrameForTesting();
            for (int t = 0; t < (52 + 51) * 2; t++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().isTypewriterTyping()).isFalse();

            // Credits typewriter (return from Advisor first so Command 6 GAME CREDITS is exposed on Disk)
            app.dispatchFromUi(new GameCommand.ReturnToCommandRoom());
            app.dispatchFromUi(new GameCommand.OpenCampaignDisk());
            clickScene(app, 168, 16); // GAME CREDITS ("OPEN REUNION")
            app.renderCpuFrameForTesting();
            // First 4 chars of credits.title ("OPEN") are non-whitespace -> 8 ticks chirp 4 times.
            audio.clearSfxHistoryForTesting();
            for (int t = 0; t < 8; t++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(audio.sfxHistoryForTesting()).containsExactly("kiiro", "kiiro", "kiiro", "kiiro");
            // Char 5 (' ') reveals on ticks 9..10 -> must NOT chirp.
            audio.clearSfxHistoryForTesting();
            app.stepAnimationFrameForTesting();
            app.stepAnimationFrameForTesting();
            assertThat(audio.sfxHistoryForTesting()).doesNotContain("kiiro");
            // Char 6 ('R') reveals on ticks 11..12 -> MUST chirp!
            app.stepAnimationFrameForTesting();
            app.stepAnimationFrameForTesting();
            assertThat(audio.sfxHistoryForTesting()).containsExactly("kiiro");
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName("Space Local plays random non-repeating ambient local1..8 when idle and stops on patron click or exit")
    void spaceLocalAmbientWaitsForEntryPlaysLocalPoolStopsOnTalkAndExit(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults().withMediaDirectory(floppyDir);
        var session = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.builder(session, prefs, PreferencesPersistence.ephemeral())
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> new BlockingNoOpAudioDevice())
                .build();
        try {
            enterCommandRoomAndClearSplash(session, app);
            DesktopAudioController audio = app.audioController();
            audio.clearSfxHistoryForTesting();
            audio.drainVoicesForTesting();

            // Click Space Local room hotspot (105, 70) -> plays "local" entry voice
            clickScene(app, 105, 70);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_LOCAL);
            assertThat(audio.sfxHistoryForTesting()).containsExactly("local");

            // While "local" is still active, animation ticks do NOT stack an ambient voice
            app.stepAnimationFrameForTesting();
            assertThat(audio.hasActiveAmbientVoiceForTesting()).isFalse();

            // Once entry SFX drains, ticking Space Local starts random local1..8 ambient
            audio.drainVoicesForTesting();
            app.stepAnimationFrameForTesting();
            assertThat(audio.hasActiveAmbientVoiceForTesting()).isTrue();
            assertThat(audio.sfxHistoryForTesting().getLast()).matches("local[1-8]");

            // Clicking bar patron Bartender (index 6 at (55, 105)) stops ambient and plays "talk"
            clickScene(app, 55, 105);
            assertThat(audio.hasActiveAmbientVoiceForTesting()).isFalse();
            assertThat(audio.sfxHistoryForTesting().getLast()).isEqualTo("talk");

            // Close dialogue back to Space Local bar -> drain -> ambient resumes -> exit stops ambient
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.CloseLocalDialogue()));
            audio.drainVoicesForTesting();
            app.stepAnimationFrameForTesting();
            assertThat(audio.hasActiveAmbientVoiceForTesting()).isTrue();

            clickScene(app, 24, 16); // BACK TO M.SCREEN
            assertThat(audio.hasActiveAmbientVoiceForTesting()).isFalse();
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName("Command Room Info-Buy hotspot plays 'door2', locks input for 24 ticks of MAINA1, and opens Info-Buy")
    void commandRoomInfoBuyDoorLocksOutFor24TicksThenOpensInfoBuy(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults().withMediaDirectory(floppyDir);
        var session = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoomAndClearSplash(session, app);
            DesktopAudioController audio = app.audioController();
            audio.clearSfxHistoryForTesting();
            audio.drainVoicesForTesting();

            clickScene(app, 285, 75);
            assertThat(audio.sfxHistoryForTesting()).containsExactly("door2");
            assertThat(app.uiState().commandRoomDoor()).isEqualTo(DesktopUiState.CommandRoomDoor.INFO_BUY);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

            // During the 24-tick door animation, clicks on toolbar/clock/other hotspots are blocked.
            clickScene(app, 120, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

            for (int t = 0; t < 23; t++) {
                app.stepAnimationFrameForTesting();
                assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            }
            assertThat(app.uiState().commandRoomDoorFrame()).isEqualTo(5);

            app.stepAnimationFrameForTesting();
            assertThat(app.uiState().commandRoomDoor()).isEqualTo(DesktopUiState.CommandRoomDoor.NONE);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.INFO_BUY);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Satellite launch advances 1 step every 2 ticks across 74 steps then holds clean backdrop for 60 ticks")
    void satelliteLaunchUsesTwoTicksPerStepPlus60TickCleanEndHold(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults().withMediaDirectory(floppyDir);
        var session = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoomAndClearSplash(session, app);
            assertThat(SurveyUiState.SATELLITE_TICKS_PER_STEP).isEqualTo(2);
            assertThat(SurveyUiState.SATELLITE_END_HOLD_TICKS).isEqualTo(60);

            // Launch via direct UI state start (full gameplay equivalence is tested in gateway test suite).
            SurveyUiState survey = app.uiState().survey();
            survey.startSatelliteLaunchOverlay("amnesty.p5.m1");
            assertThat(survey.isSatelliteAnimActive()).isTrue();
            assertThat(survey.satelliteAnimStep()).isZero();

            app.stepAnimationFrameForTesting();
            assertThat(survey.satelliteAnimStep()).isZero();
            app.stepAnimationFrameForTesting();
            assertThat(survey.satelliteAnimStep()).isEqualTo(1);

            for (int t = 2; t < 148; t++) {
                assertThat(survey.isSatelliteAnimActive()).isTrue();
                app.stepAnimationFrameForTesting();
            }
            // Hold cleanly at step >= 74 for 60 ticks before auto-dismissing at tick 208.
            for (int hold = 0; hold < 59; hold++) {
                assertThat(survey.isSatelliteAnimActive()).isTrue();
                app.stepAnimationFrameForTesting();
            }
            assertThat(survey.isSatelliteAnimActive()).isTrue();
            app.stepAnimationFrameForTesting();
            assertThat(survey.isSatelliteAnimActive()).isFalse();

            // Clicking skips immediately during flight or hold.
            survey.startSatelliteLaunchOverlay("amnesty.p5.m1");
            clickScene(app, 160, 120);
            assertThat(survey.isSatelliteAnimActive()).isFalse();

            // SAT4.PIC (320x30) composites sprite over SZATELIT.PIC at step 0 and restores clean backdrop during hold
            // (step >= 74).
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            var satCanvas = new IndexedCanvas();
            var satDac = new VgaDac();
            StarMapMessagesAndCreditsRenderer.renderSatelliteLaunchOverlay(
                    satCanvas, satDac, app.mediaRoles(), admitted, 4, 80);
            IndexedPicture szatelit = app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.SZATELIT);
            byte[] holdPixels = satCanvas.pixelsCopy();
            for (int y = 49; y < 200; y++) {
                for (int x = 0; x < 320; x++) {
                    assertThat(satCanvas.pixelAt(x, y)).isEqualTo((szatelit.indexAt(x, y - 49) + 0x40) & 0xFF);
                }
            }
            StarMapMessagesAndCreditsRenderer.renderSatelliteLaunchOverlay(
                    satCanvas, satDac, app.mediaRoles(), admitted, 4, 0);
            assertThat(satCanvas.pixelsCopy()).isNotEqualTo(holdPixels);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Planet Main, Mine, and toolbar page arrow emit exact placement, arrow, error, mine, droid, and icon SFX")
    void planetMainMineAndToolbarTogglePlayExactSfx(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults().withMediaDirectory(floppyDir);
        var session = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoomAndClearSplash(session, app);
            DesktopAudioController audio = app.audioController();

            // Toolbar page toggle arrow (304, 16) on Command Room plays "icon"
            audio.clearSfxHistoryForTesting();
            audio.drainVoicesForTesting();
            clickScene(app, 304, 16);
            assertThat(audio.sfxHistoryForTesting()).containsExactly("icon");
            clickScene(app, 304, 16);

            // CMD_ADD_DROIDS (25) on non-Mine screen plays "x"
            audio.clearSfxHistoryForTesting();
            app.inputRouter()
                    .executeToolbarCommand(app, session.projection(), app.uiState(), ToolbarCommand.ADD_DROIDS);
            assertThat(audio.sfxHistoryForTesting()).containsExactly("x");
            app.uiState().clearLocalModal();

            // Enter Colony Surface without builder -> BUILD click plays "hiba"
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenColonySurface()));
            audio.clearSfxHistoryForTesting();
            clickScene(app, 22, 56);
            assertThat(audio.sfxHistoryForTesting()).containsExactly("hiba");

            // Hire affordable builder so BUILD works
            var personnel = ((CampaignView.Active) session.projection().campaign())
                    .economy()
                    .personnel();
            String affordableBuilder = personnel.candidates().stream()
                    .filter(c -> c.role() == StaffRole.BUILDER && c.hireCost() <= 5_000)
                    .map(PersonnelView.CandidateView::id)
                    .findFirst()
                    .orElseThrow();
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.HireCandidate(affordableBuilder)));

            // Select min kind (command-centre kind 1) -> Invention up (5,80) does NOT change kind & emits NO SFX!
            app.uiState().setSelectedFacilityKind(1);
            audio.clearSfxHistoryForTesting();
            clickScene(app, 5, 80);
            assertThat(audio.sfxHistoryForTesting()).isEmpty();
            // Invention down (5,113) advances kind -> "x"
            clickScene(app, 5, 113);
            assertThat(app.uiState().selectedFacilityKind()).isGreaterThan(1);
            assertThat(audio.sfxHistoryForTesting()).containsExactly("x");

            // Step to BUILDable kind "housing" and enter CATALOGUE_INFO -> arrows (down then up), See surface ("x")
            int housingKind = 1;
            for (int k = 1; k <= 25; k++) {
                if ("housing".equals(DesktopWorldTextCatalogue.facilityTypeIdForKind(k))) {
                    housingKind = k;
                    break;
                }
            }
            app.uiState().setSelectedFacilityKind(housingKind);
            audio.clearSfxHistoryForTesting();
            clickScene(app, 50, 95); // Invention Info -> "x"
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.CATALOGUE_INFO);
            clickScene(app, 5, 113); // steps down to next buildable kind -> "x"
            clickScene(app, 5, 80); // steps back up to housing -> "x"
            clickScene(app, 200, 120); // See surface -> "x"
            assertThat(audio.sfxHistoryForTesting()).containsExactly("x", "x", "x", "x");
            app.uiState().setSelectedFacilityKind(housingKind);

            // Enter BUILD ("build") -> toggle BUILD off ("x") -> toggle DESTROY ("x")
            audio.clearSfxHistoryForTesting();
            clickScene(app, 22, 56);
            clickScene(app, 22, 56);
            clickScene(app, 67, 56);
            assertThat(audio.sfxHistoryForTesting()).containsExactly("build", "x", "x");

            // Occupied tile click in DEMOLISH on Command Centre (REJECTED) -> "x"
            var active = (CampaignView.Active) session.projection().campaign();
            var cmdCentre = active.economy().facilities().stream()
                    .filter(f -> "command-centre".equals(f.typeId()))
                    .findFirst()
                    .orElseThrow();
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            var desc = DesktopWorldTextCatalogue.describeBodySurface(catalogue, "amnesty.p5");
            PreparedSurfaceMap map = app.mediaRoles().readSurfaceMap(admitted, desc.mapAsset());
            app.uiState()
                    .setSurfaceScroll(
                            Math.max(0, cmdCentre.column() - 2),
                            Math.max(0, cmdCentre.row() - 2),
                            map.width(),
                            map.height());
            int cmdSx = 93 + ((cmdCentre.column() - 1 - app.uiState().surfaceScrollX()) * 16) + 8;
            int cmdSy = 53 + ((cmdCentre.row() - 1 - app.uiState().surfaceScrollY()) * 16) + 8;
            audio.clearSfxHistoryForTesting();
            clickScene(app, cmdSx, cmdSy);
            assertThat(audio.sfxHistoryForTesting()).containsExactly("x");

            // Enter BUILD -> click Command Centre occupied tile -> REJECTED -> "hiba"
            clickScene(app, 22, 56);
            audio.clearSfxHistoryForTesting();
            clickScene(app, cmdSx, cmdSy);
            assertThat(audio.sfxHistoryForTesting()).containsExactly("hiba");

            // Click open terrain tile -> APPLIED -> "buildin" (enters INSPECT -> See surface "x")
            int[] openTile = findOpenRealMapSite(active, catalogue, desc.terrainBinding(), map, 2, 2);
            assertThat(openTile).isNotNull();
            app.uiState()
                    .setSurfaceScroll(
                            Math.max(0, openTile[0] - 2), Math.max(0, openTile[1] - 2), map.width(), map.height());
            int openSx = 93 + ((openTile[0] - 1 - app.uiState().surfaceScrollX()) * 16) + 8;
            int openSy = 53 + ((openTile[1] - 1 - app.uiState().surfaceScrollY()) * 16) + 8;
            audio.clearSfxHistoryForTesting();
            clickScene(app, openSx, openSy);
            assertThat(audio.sfxHistoryForTesting()).containsExactly("buildin");
            clickScene(app, 200, 120); // exit INSPECT -> "x"

            // Advance hours until newly placed housing is finished, then browse-click -> "x"
            for (int h = 0; h < 200; h++) {
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.BoostClock(OpportunityGate.ClockGesture.LEFT_RELEASED)));
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.AdvanceOpportunity(OpportunityGate.Phase.WAITING)));
                acknowledgePendingNotices(app);
            }
            clickScene(app, openSx, openSy); // browse finished housing
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.INSPECT);
            assertThat(audio.sfxHistoryForTesting().getLast()).isEqualTo("x");
            clickScene(app, 200, 120); // exit INSPECT

            // DESTROY housing -> "destruct"
            app.uiState()
                    .setSurfaceScroll(
                            Math.max(0, openTile[0] - 2), Math.max(0, openTile[1] - 2), map.width(), map.height());
            openSx = 93 + ((openTile[0] - 1 - app.uiState().surfaceScrollX()) * 16) + 8;
            openSy = 53 + ((openTile[1] - 1 - app.uiState().surfaceScrollY()) * 16) + 8;
            clickScene(app, 67, 56); // enter DESTROY
            audio.clearSfxHistoryForTesting();
            clickScene(app, openSx, openSy);
            assertThat(audio.sfxHistoryForTesting()).containsExactly("destruct");
            clickScene(app, 67, 56); // exit DESTROY

            // Ensure 3 mines are finished (standard seed starts with 2 deployed droids, so capacity 3 lets the stocked
            // miner droid deploy "addroid" before subsequent ADD_DROIDS rejects with "hiba").
            int mineKind = 1;
            for (int k = 1; k <= 25; k++) {
                if ("mine".equals(DesktopWorldTextCatalogue.facilityTypeIdForKind(k))) {
                    mineKind = k;
                    break;
                }
            }
            active = (CampaignView.Active) session.projection().campaign();
            int existingMines = (int) active.economy().facilities().stream()
                    .filter(f -> "amnesty.p5".equals(f.bodyId()) && "mine".equals(f.typeId()))
                    .count();
            for (int needed = existingMines; needed < 3; needed++) {
                active = (CampaignView.Active) session.projection().campaign();
                int[] mineSite = findOpenRealMapSite(active, catalogue, desc.terrainBinding(), map, 2, 2);
                assertThat(mineSite).isNotNull();
                var placeMine = session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.PlaceFacility("mine", "amnesty.p5", mineSite[0], mineSite[1], false)));
                assertThat(placeMine.status()).isEqualTo(CommandStatus.APPLIED);
            }
            app.uiState().setSelectedFacilityKind(mineKind);
            advanceUntilFinishedMines(session, 3);
            acknowledgePendingNotices(app);
            active = (CampaignView.Active) session.projection().campaign();
            var finishedMine = active.economy().facilities().stream()
                    .filter(f -> "mine".equals(f.typeId()) && f.remainingWork() == 0)
                    .findFirst()
                    .orElseThrow();
            app.uiState()
                    .setSurfaceScroll(
                            Math.max(0, finishedMine.column() - 2),
                            Math.max(0, finishedMine.row() - 2),
                            map.width(),
                            map.height());
            int mineSx = 93 + ((finishedMine.column() - 1 - app.uiState().surfaceScrollX()) * 16) + 8;
            int mineSy = 53 + ((finishedMine.row() - 1 - app.uiState().surfaceScrollY()) * 16) + 8;
            audio.clearSfxHistoryForTesting();
            clickScene(app, mineSx, mineSy);
            assertThat(app.uiState().isSurfaceShowingMine()).isTrue();
            assertThat(audio.sfxHistoryForTesting()).containsExactly("mine");

            // Deploy stocked miner droid ("addroid"), then capacity full -> "hiba"
            audio.clearSfxHistoryForTesting();
            while (true) {
                audio.drainVoicesForTesting();
                clickScene(app, 120, 16); // slot 2 CMD_ADD_DROIDS in Mine toolbar [24, 41, 25]
                String last = audio.sfxHistoryForTesting().getLast();
                if ("hiba".equals(last)) {
                    break;
                }
                assertThat(last).isEqualTo("addroid");
            }
            assertThat(audio.sfxHistoryForTesting()).contains("addroid").endsWith("hiba");

            // Click Mine viewport to return to Planet Main -> "surface"
            audio.clearSfxHistoryForTesting();
            clickScene(app, 160, 120);
            assertThat(app.uiState().isSurfaceShowingMine()).isFalse();
            assertThat(audio.sfxHistoryForTesting()).containsExactly("surface");

            // BUILDING_LIMIT_REACHED maps to "x", whereas insufficient funds / blocked site map to "hiba"
            assertThat(ColonySurfaceInput.placeFacilityRejectionSfx("Placement refused: BUILDING_LIMIT_REACHED"))
                    .isEqualTo("x");
            assertThat(ColonySurfaceInput.placeFacilityRejectionSfx("Placement refused: INSUFFICIENT_FUNDS"))
                    .isEqualTo("hiba");
            assertThat(ColonySurfaceInput.placeFacilityRejectionSfx("Placement refused: SITE_BLOCKED"))
                    .isEqualTo("hiba");
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Command Room PLANET MAIN hotspot and toolbar select New Earth while COLONY_INFO PLANET MAIN preserves selected body")
    void commandRoomPlanetMainSelectsNewEarthWhileColonyInfoPreservesSelectedBody() {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                109L,
                SaveStorage.unavailable());
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            enterCommandRoomAndClearSplash(session, app);

            // (a) With Apollo selected while on COMMAND_ROOM, clicking desk Hotspot 12 (150, 175) selects New Earth.
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.SelectBody("amnesty.p5.m1")));
            clickScene(app, 150, 175);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);
            assertThat(((CampaignView.Active) session.projection().campaign())
                            .economy()
                            .selectedBodyId())
                    .isEqualTo("amnesty.p5");

            // (b) Returning to COMMAND_ROOM, selecting Apollo, and clicking Toolbar Slot 5 (216, 16) selects New Earth.
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToCommandRoom()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.SelectBody("amnesty.p5.m1")));
            clickScene(app, 216, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);
            assertThat(((CampaignView.Active) session.projection().campaign())
                            .economy()
                            .selectedBodyId())
                    .isEqualTo("amnesty.p5");

            // (c) On COLONY_INFO with Apollo selected, clicking Toolbar Slot 3 PLANET MAIN (120, 16) preserves Apollo.
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.SelectBody("amnesty.p5.m1")));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenColonyInfo()));
            clickScene(app, 120, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);
            assertThat(((CampaignView.Active) session.projection().campaign())
                            .economy()
                            .selectedBodyId())
                    .isEqualTo("amnesty.p5.m1");
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Command Room Ship Info door plays door3, locks input across MAINA4 phase 1 and MAINA3 phase 2 with Builder overlay, then opens SHIP_INFO")
    void shipInfoDoorAnimatesMainA4ThenMainA3WithDoor3AndBuilderOverlay(@TempDir Path tempDir) {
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
        var app = DesktopApplication.builder(session, prefs, PreferencesPersistence.ephemeral())
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> new BlockingNoOpAudioDevice())
                .build();
        try {
            enterCommandRoomAndClearSplash(session, app);
            movePointerAway(app);
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            IndexedPicture mainA4 = app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.MAINA4);
            IndexedPicture mainA3 = app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.MAINA3);
            IndexedPicture mainFace = app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.MAINFACE);

            DesktopAudioController audio = app.audioController();
            audio.clearSfxHistoryForTesting();
            audio.drainVoicesForTesting();

            // 1) Click Hotspot 11 with no builder hired: door3 SFX + 24 ticks MAINA4 + 20 ticks MAINA3 -> SHIP_INFO.
            clickScene(app, 215, 115);
            assertThat(app.uiState().isCommandRoomDoorAnimating()).isTrue();
            assertThat(app.uiState().commandRoomDoor()).isEqualTo(DesktopUiState.CommandRoomDoor.SHIP_INFO);
            assertThat(app.uiState().isShipInfoDoorPhase2()).isFalse();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(audio.sfxHistoryForTesting()).containsExactly("door3");

            // Clicking Colony Surface hotspot while door is animating must be ignored.
            clickScene(app, 150, 175);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

            IndexedCanvas canvas = app.presenter().canvas();
            for (int tick = 0; tick < 24; tick++) {
                assertThat(app.uiState().isCommandRoomDoorAnimating()).isTrue();
                assertThat(app.uiState().commandRoomDoor()).isEqualTo(DesktopUiState.CommandRoomDoor.SHIP_INFO);
                assertThat(app.uiState().isShipInfoDoorPhase2()).isFalse();
                assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
                if (tick % 4 == 0) {
                    app.renderCpuFrameForTesting();
                    assertPictureRegion(canvas, mainA4, (tick / 4) * 16, 0, 16, 91, 205, 70, 0x40);
                }
                app.stepAnimationFrameForTesting();
            }
            for (int tick = 0; tick < 20; tick++) {
                assertThat(app.uiState().isCommandRoomDoorAnimating()).isTrue();
                assertThat(app.uiState().commandRoomDoor()).isEqualTo(DesktopUiState.CommandRoomDoor.SHIP_INFO);
                assertThat(app.uiState().isShipInfoDoorPhase2()).isTrue();
                assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
                if (tick % 5 == 0) {
                    app.renderCpuFrameForTesting();
                    assertPictureRegion(canvas, mainA3, (tick / 5) * 21, 0, 21, 105, 202, 56, 0x40);
                }
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().isCommandRoomDoorAnimating()).isFalse();
            assertThat(app.uiState().commandRoomDoor()).isEqualTo(DesktopUiState.CommandRoomDoor.NONE);
            assertThat(app.uiState().isShipInfoDoorPhase2()).isFalse();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SHIP_INFO);

            // 2) Hire Builder Arwen (staffKind 2), return to Command Room, click above Builder at (215, 70),
            // and verify Builder portrait remains drawn on top during both Phase 1 (MAINA4) and Phase 2 (MAINA3).
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenPersonnel()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.HireCandidate("arwen-nielson")));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToCommandRoom()));

            audio.clearSfxHistoryForTesting();
            audio.drainVoicesForTesting();
            clickScene(app, 215, 70);
            assertThat(app.uiState().isCommandRoomDoorAnimating()).isTrue();
            assertThat(audio.sfxHistoryForTesting()).containsExactly("door3");
            movePointerAway(app);

            for (int tick = 0; tick < 24; tick++) {
                if (tick == 8) {
                    app.renderCpuFrameForTesting();
                    assertPictureRegion(canvas, mainA4, 2 * 16, 0, 16, 29, 205, 70, 0x40);
                    assertKeyedOverlayOnTop(canvas, mainFace, 175, 100, 46, 65, 200, 100, 0x40);
                }
                app.stepAnimationFrameForTesting();
            }
            for (int tick = 0; tick < 20; tick++) {
                if (tick == 5) {
                    app.renderCpuFrameForTesting();
                    assertPictureRegion(canvas, mainA3, 21, 0, 21, 43, 202, 56, 0x40);
                    assertKeyedOverlayOnTop(canvas, mainFace, 175, 100, 46, 65, 200, 100, 0x40);
                }
                app.stepAnimationFrameForTesting();
            }
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SHIP_INFO);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Surface scroller hides unresearched and unstaffed facilities, opens on a selectable kind, and unlocks after research")
    void surfaceScrollerFiltersByResearchBuilderAndMineabilityAndSanitisesOnEntry(@TempDir Path savesDir)
            throws IOException {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        String rawSeed;
        try (InputStream in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            assertThat(in).isNotNull();
            rawSeed = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        String zeroOres = "\"homeOres\": {\n"
                + "        \"detoxin\": 0,\n"
                + "        \"energon\": 0,\n"
                + "        \"kremir\": 0,\n"
                + "        \"lepitium\": 0,";
        String stockedOres = "\"homeOres\": {\n"
                + "        \"detoxin\": 50,\n"
                + "        \"energon\": 50,\n"
                + "        \"kremir\": 20,\n"
                + "        \"lepitium\": 10,";
        assertThat(rawSeed).contains(zeroOres);
        var seed = NewGameSeedLoader.decode(
                rawSeed.replace(zeroOres, stockedOres).getBytes(StandardCharsets.UTF_8), catalogue);
        var session = PlaySession.forSyntheticTesting(
                catalogue, seed, ImprovementSelections.allOff(), 211L, new FileSaveStorage(savesDir));
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            enterCommandRoomAndClearSplash(session, app);
            clickScene(app, 150, 175); // Colony Surface (amnesty.p5, no builder hired)
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);

            // Cycle both directions before hiring a builder or researching anything.
            Set<String> seenInitial = new HashSet<>();
            seenInitial.add(DesktopWorldTextCatalogue.facilityTypeIdForKind(
                    app.uiState().selectedFacilityKind()));
            for (int i = 0; i < 30; i++) {
                clickScene(app, 5, 113); // Down arrow (x=0..10, y=97..128)
                seenInitial.add(DesktopWorldTextCatalogue.facilityTypeIdForKind(
                        app.uiState().selectedFacilityKind()));
            }
            for (int i = 0; i < 30; i++) {
                clickScene(app, 5, 80); // Up arrow (x=0..10, y=64..95)
                seenInitial.add(DesktopWorldTextCatalogue.facilityTypeIdForKind(
                        app.uiState().selectedFacilityKind()));
            }
            assertThat(seenInitial)
                    .contains("command-centre", "nuclear-generator", "mine", "derrick", "housing")
                    .doesNotContain(
                            "windtrap", "ion-cannon", "radiation-shield", "energy-shield", "miner-station", "stadium");

            // Leaving COMMAND_ROOM with an unselectable kind selected and re-entering COLONY_SURFACE sanitises
            // selection.
            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("ion-cannon"));
            clickScene(app, 24, 16);
            clickScene(app, 150, 175);
            String landedType = DesktopWorldTextCatalogue.facilityTypeIdForKind(
                    app.uiState().selectedFacilityKind());
            assertThat(landedType).isIn(seenInitial);

            // Hire Builder Arwen (exp 10 >= NeedBuilder 2) -> Stadium becomes selectable, while unresearched remain
            // hidden.
            clickScene(app, 24, 16);
            openCommanders(app);
            clickScene(app, 120, 16);
            clickScene(app, 60, 90);
            clickScene(app, 260, 16);
            completeHireAcceptance(app);
            clickScene(app, 150, 175);
            Set<String> seenWithBuilder = new HashSet<>();
            for (int i = 0; i < 30; i++) {
                clickScene(app, 5, 113);
                seenWithBuilder.add(DesktopWorldTextCatalogue.facilityTypeIdForKind(
                        app.uiState().selectedFacilityKind()));
            }
            assertThat(seenWithBuilder)
                    .contains("stadium")
                    .doesNotContain("ion-cannon", "radiation-shield", "energy-shield", "miner-station");

            // Non-mineable body (Vostok: miningReady=false) excludes mine and derrick.
            var activeBeforeSurvey = (CampaignView.Active) session.projection().campaign();
            assertThat(DesktopWorldTextCatalogue.isFacilitySelectableOnBody(
                            catalogue, activeBeforeSurvey, "amnesty.p3.m1", "mine"))
                    .isFalse();
            assertThat(DesktopWorldTextCatalogue.isFacilitySelectableOnBody(
                            catalogue, activeBeforeSurvey, "amnesty.p3.m1", "derrick"))
                    .isFalse();

            // Research satellite then miner-station to DONE -> Miner Station now appears in Surface scroller.
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenPersonnel()))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.HireCandidate("thomas-dempsey")))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenResearch()))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.ToggleResearch("satellite")))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            for (int h = 0; h < 60; h++) {
                drainPendingNotices(session);
                var eco = ((CampaignView.Active) session.projection().campaign()).economy();
                boolean satDone = eco.research().projects().stream()
                        .anyMatch(p -> "satellite".equals(p.inventionId()) && p.knowledge() == ResearchKnowledge.DONE);
                if (satDone) {
                    break;
                }
                advanceOneTestHour(session);
            }
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenInfoBuy()))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.OpenManufacturingEditor("satellite")))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.AdjustManufacturingQuantity(1)))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.ConfirmManufacturingOrder()))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            for (int h = 0; h < 100; h++) {
                drainPendingNotices(session);
                var eco = ((CampaignView.Active) session.projection().campaign()).economy();
                if (eco.homeItemStock().getOrDefault("satellite", 0) >= 1) {
                    break;
                }
                advanceOneTestHour(session);
            }
            assertThat(((CampaignView.Active) session.projection().campaign())
                            .economy()
                            .homeItemStock()
                            .getOrDefault("satellite", 0))
                    .isGreaterThanOrEqualTo(1);
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenStarMap()))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.DeployStockSatellite("amnesty.p5.m1")))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            boolean minerAvailable = false;
            for (int h = 0; h < 240; h++) {
                drainPendingNotices(session);
                var eco = ((CampaignView.Active) session.projection().campaign()).economy();
                minerAvailable = eco.research().projects().stream()
                        .anyMatch(p ->
                                "miner-station".equals(p.inventionId()) && p.knowledge() != ResearchKnowledge.UNKNOWN);
                if (minerAvailable) {
                    break;
                }
                advanceOneTestHour(session);
            }
            assertThat(minerAvailable).isTrue();
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenResearch()))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.ToggleResearch("miner-station")))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            boolean minerDone = false;
            for (int h = 0; h < 120; h++) {
                drainPendingNotices(session);
                var eco = ((CampaignView.Active) session.projection().campaign()).economy();
                minerDone = eco.research().projects().stream()
                        .anyMatch(p ->
                                "miner-station".equals(p.inventionId()) && p.knowledge() == ResearchKnowledge.DONE);
                if (minerDone) {
                    break;
                }
                advanceOneTestHour(session);
            }
            assertThat(minerDone).isTrue();
            drainPendingNotices(session);
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenColonySurface()));
            app.renderCpuFrameForTesting();
            Set<String> seenAfterResearch = new HashSet<>();
            seenAfterResearch.add(DesktopWorldTextCatalogue.facilityTypeIdForKind(
                    app.uiState().selectedFacilityKind()));
            for (int i = 0; i < 30; i++) {
                clickScene(app, 5, 113);
                seenAfterResearch.add(DesktopWorldTextCatalogue.facilityTypeIdForKind(
                        app.uiState().selectedFacilityKind()));
            }
            assertThat(seenAfterResearch)
                    .contains("miner-station")
                    .doesNotContain("ion-cannon", "radiation-shield", "energy-shield");
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName("Surface building info panel uses category row layout and positive kwh units across Mode 3 and Mode 4")
    void surfaceInfoPanelUsesCategoryRowsAndPositiveKwhInBrowseAndInspect(@TempDir Path tempDir) {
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
        var app = DesktopApplication.builder(session, prefs, PreferencesPersistence.ephemeral())
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> new BlockingNoOpAudioDevice())
                .build();
        try {
            enterCommandRoomAndClearSplash(session, app);
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);
            IndexedCanvas canvas = app.presenter().canvas();

            clickScene(app, 150, 175); // COLONY_SURFACE
            movePointerAway(app);

            // Mode 3: Stadium (cat 3: {-1, 1, 2}) -> Cost, Workers, Energy +kwh (no Production, no minus).
            app.uiState().setSurfaceMode(DesktopUiState.SurfaceMode.CATALOGUE_INFO);
            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("stadium"));
            app.renderCpuFrameForTesting();
            assertSurfaceTextDrawn(canvas, charset, 98, 70, 20, "Cost: 36000", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 79, 21, "Workers: 73", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 88, 21, "Energy: 445 kwh", 0xFC);
            assertSurfaceRowHasNoColourPixels(canvas, 98, 97, 21, 0xFC);

            // Mode 3: Nuclear Generator (cat 1: {1, 2, -1}) -> Cost, Output +kwh, Workers (no Energy).
            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("nuclear-generator"));
            app.renderCpuFrameForTesting();
            assertSurfaceTextDrawn(canvas, charset, 98, 70, 20, "Cost: 35000", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 79, 21, "Output: 3000 kwh", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 88, 21, "Workers: 120", 0xFC);
            assertSurfaceRowHasNoColourPixels(canvas, 98, 97, 21, 0xFC);

            // Mode 3: Mine (cat 2: {1, -1, 2}) -> Cost, Production : mine, Energy +kwh (no Workers).
            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("mine"));
            app.renderCpuFrameForTesting();
            assertSurfaceTextDrawn(canvas, charset, 98, 70, 20, "Cost: 6000", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 79, 21, "Production : mine", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 88, 21, "Energy: 1100 kwh", 0xFC);
            assertSurfaceRowHasNoColourPixels(canvas, 98, 97, 21, 0xFC);

            // Mode 3: Ion Cannon (cat 5: {-1, -1, 1}) -> Cost, Energy 730 kwh only.
            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("ion-cannon"));
            app.renderCpuFrameForTesting();
            assertSurfaceTextDrawn(canvas, charset, 98, 70, 20, "Cost: 120000", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 79, 21, "Energy: 730 kwh", 0xFC);
            assertSurfaceRowHasNoColourPixels(canvas, 98, 88, 21, 0xFC);
            assertSurfaceRowHasNoColourPixels(canvas, 98, 97, 21, 0xFC);

            // Mode 3: Park (cat 0: {-1, -1, -1}) -> Cost only.
            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("park"));
            app.renderCpuFrameForTesting();
            assertSurfaceTextDrawn(canvas, charset, 98, 70, 20, "Cost: 8000", 0xFC);
            assertSurfaceRowHasNoColourPixels(canvas, 98, 79, 21, 0xFC);
            assertSurfaceRowHasNoColourPixels(canvas, 98, 88, 21, 0xFC);
            assertSurfaceRowHasNoColourPixels(canvas, 98, 97, 21, 0xFC);

            // Mode 4: Inspect initial Command Centre (cat 8: {1, 2, -1}) -> Active, Production kwh, Workers x/900,
            // Working at row 3 (y=97) with nothing at y=106.
            var active = (CampaignView.Active) session.projection().campaign();
            var cc = active.economy().facilities().stream()
                    .filter(f -> "amnesty.p5".equals(f.bodyId()) && "command-centre".equals(f.typeId()))
                    .findFirst()
                    .orElseThrow();
            app.uiState().setSurfaceMode(DesktopUiState.SurfaceMode.INSPECT);
            app.uiState().setInspectedFacilityId(cc.facilityId());
            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("command-centre"));
            app.renderCpuFrameForTesting();
            int expectedProd = (((cc.output() * 600) / 100) * cc.working()) / 100;
            assertSurfaceTextDrawn(canvas, charset, 98, 70, 21, "Status     : Active", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 79, 21, "Output: " + expectedProd + " kwh", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 88, 21, "Workers: " + cc.workers() + "/900", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 97, 21, "Working: " + cc.working() + "%", 0xFC);
            assertSurfaceRowHasNoColourPixels(canvas, 98, 106, 21, 0xFC);

            // Mode 4: Synthetic passive mine (cat 2: {1, -1, 2}) -> Passive, Production : NONE, Energy : 0 kwh,
            // Working : 0%.
            var syntheticMine =
                    new FacilityView("fac-passive-mine", "mine", "amnesty.p5", 2, 2, 0, 100, false, 0, 1100, 0);
            var modEco = ColonyEconomyView.builder()
                    .selectedBodyId(active.economy().selectedBodyId())
                    .terminalHomeLoss(active.economy().terminalHomeLoss())
                    .treasuryCarry(active.economy().treasuryCarry())
                    .bodies(active.economy().bodies())
                    .facilities(List.of(syntheticMine))
                    .personnel(active.economy().personnel())
                    .spaceLocal(active.economy().spaceLocal())
                    .homeItemStock(active.economy().homeItemStock())
                    .research(active.economy().research())
                    .manufacturing(active.economy().manufacturing())
                    .recon(active.economy().recon())
                    .messages(active.economy().messages())
                    .fleets(active.economy().fleets())
                    .diplomacy(new DiplomacyView(
                            active.economy().diplomacy().contactedFactions(),
                            active.economy().diplomacy().visibleForeignFleets(),
                            new ActiveInteractionView.None(),
                            0))
                    .build();
            SessionProjection base = session.projection();
            var modProj = new SessionProjection(
                    base.sessionId(),
                    base.revision(),
                    base.health(),
                    NavigationScreen.COLONY_SURFACE,
                    base.campaignCreated(),
                    base.mediaState(),
                    base.improvementSelections(),
                    new CampaignView.Active(
                            active.campaignId(),
                            active.hero(),
                            active.date(),
                            active.opportunityCounter(),
                            active.resources(),
                            1,
                            active.storyGrade(),
                            active.elapsedHours(),
                            active.lastCommandElapsedHours(),
                            active.owedHourPending(),
                            active.knownBodies(),
                            active.localForces(),
                            active.pendingNotice(),
                            modEco),
                    base.saveRequestStatus(),
                    base.legalNextCommands());
            app.uiState().setInspectedFacilityId("fac-passive-mine");
            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("mine"));
            DesktopScreenCompositor.renderOriginalFrame(
                    app.presenter(),
                    app.mediaRoles(),
                    admitted,
                    catalogue,
                    modProj,
                    app.uiState(),
                    List.of(),
                    app.slotLabelStore());
            assertSurfaceTextDrawn(canvas, charset, 98, 70, 21, "Status     : Passive", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 79, 21, "Production : NONE", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 88, 21, "Energy: 0 kwh", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 97, 21, "Working: 0%", 0xFC);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName("Surface BUILD button shows blocking hiba modals in exact priority order before allowing placement")
    void surfaceBuildButtonShowsOriginalBlockingModalsInPriorityOrder(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff())
                .withMediaDirectory(floppyDir);
        var storage = new FileSaveStorage(tempDir);
        var session = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                storage);
        var app = DesktopApplication.builder(session, prefs, PreferencesPersistence.ephemeral())
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> new BlockingNoOpAudioDevice())
                .build();
        try {
            enterCommandRoomAndClearSplash(session, app);
            clickScene(app, 150, 175); // COLONY_SURFACE
            movePointerAway(app);
            DesktopAudioController audio = app.audioController();

            // 1) No builder hired -> "You have no builder hired!"
            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("housing"));
            audio.clearSfxHistoryForTesting();
            audio.drainVoicesForTesting();
            clickScene(app, 20, 56);
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.BROWSE);
            assertThat(app.uiState().localModal()).isNotNull();
            assertThat(app.uiState().localModal().lines()).containsExactly("You have no builder hired!");
            assertThat(audio.sfxHistoryForTesting()).containsExactly("hiba");
            clickScene(app, 160, 120); // dismiss modal
            assertThat(app.uiState().localModal()).isNull();

            // Hire Builder Arwen (rank 1, 1,000 Cr)
            clickScene(app, 24, 16);
            openCommanders(app);
            clickScene(app, 120, 16);
            clickScene(app, 60, 90);
            clickScene(app, 260, 16);
            completeHireAcceptance(app);
            clickScene(app, 150, 175);

            // 2) Command Centre -> "You cannot build two command centres!"
            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("command-centre"));
            audio.clearSfxHistoryForTesting();
            clickScene(app, 20, 56);
            assertThat(app.uiState().localModal().lines()).containsExactly("You cannot build two command centres!");
            assertThat(audio.sfxHistoryForTesting()).containsExactly("hiba");
            clickScene(app, 160, 120);

            // 3) Miner Station -> "You already have a colony here!"
            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("miner-station"));
            audio.clearSfxHistoryForTesting();
            clickScene(app, 20, 56);
            assertThat(app.uiState().localModal().lines()).containsExactly("You already have a colony here!");
            assertThat(audio.sfxHistoryForTesting()).containsExactly("hiba");
            clickScene(app, 160, 120);

            // 4) Stadium requires builder-plant then vehicle-plant; demolish starting builder-plant first to test
            // builder-plant gate, then rebuild builder-plant so vehicle-plant gate triggers next.
            var initialBuilderPlant = ((CampaignView.Active)
                            session.projection().campaign())
                    .economy().facilities().stream()
                            .filter(f -> "amnesty.p5".equals(f.bodyId()) && "builder-plant".equals(f.typeId()))
                            .findFirst();
            if (initialBuilderPlant.isPresent()) {
                assertThat(session.gateway()
                                .submit(CommandEnvelope.of(
                                        session.sessionId(),
                                        CommandSource.HEADLESS,
                                        new GameCommand.DemolishFacility(
                                                initialBuilderPlant.get().facilityId(), "amnesty.p5")))
                                .status())
                        .isEqualTo(CommandStatus.APPLIED);
            }
            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("stadium"));
            audio.clearSfxHistoryForTesting();
            clickScene(app, 20, 56);
            assertThat(app.uiState().localModal().lines()).containsExactly("Requires a builder plant to construct.");
            assertThat(audio.sfxHistoryForTesting()).containsExactly("hiba");
            clickScene(app, 160, 120);

            // Build power (nuclear-generator) + builder-plant on legal terrain, finish them so Stadium advances to
            // vehicle-plant.
            placeFacilityOnFirstLegalSpot(session, "nuclear-generator");
            advanceUntilFacilityPowered(session, "nuclear-generator");
            placeFacilityOnFirstLegalSpot(session, "builder-plant");
            advanceUntilFacilityPowered(session, "builder-plant");

            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("stadium"));
            audio.clearSfxHistoryForTesting();
            clickScene(app, 20, 56);
            assertThat(app.uiState().localModal().lines()).containsExactly("Requires a vehicle plant to construct.");
            assertThat(audio.sfxHistoryForTesting()).containsExactly("hiba");
            clickScene(app, 160, 120);

            // Build vehicle-plant, ensure credits >= 36,000, and check Arwen Nielson rank modal.
            placeFacilityOnFirstLegalSpot(session, "vehicle-plant");
            advanceUntilFacilityPowered(session, "vehicle-plant");
            for (int h = 0; h < 200; h++) {
                drainPendingNotices(session);
                var active = (CampaignView.Active) session.projection().campaign();
                if (active.economy().facilities().stream()
                                .anyMatch(f -> "amnesty.p5".equals(f.bodyId())
                                        && "vehicle-plant".equals(f.typeId())
                                        && f.remainingWork() == 0
                                        && f.powered())
                        && active.resources().credits() >= 36_000L
                        && active.resources().credits() < 53_000L) {
                    break;
                }
                if (active.resources().credits() >= 40_000L) {
                    break;
                }
                advanceOneTestHour(session);
            }
            assertThat(((CampaignView.Active) session.projection().campaign())
                            .resources()
                            .credits())
                    .isGreaterThanOrEqualTo(36_000L);

            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("stadium"));
            audio.clearSfxHistoryForTesting();
            clickScene(app, 20, 56);
            assertThat(app.uiState().localModal().lines())
                    .containsExactly("Arwen Nielson cannot construct", "this building yet.");
            assertThat(audio.sfxHistoryForTesting()).containsExactly("hiba");
            clickScene(app, 160, 120);

            // Insufficient credits takes top priority -> "hiba" + credits flash + status text, no blocking modal.
            long creditsNow = ((CampaignView.Active) session.projection().campaign())
                    .resources()
                    .credits();
            String unaffordableTypeId = creditsNow < 120_000L ? "ion-cannon" : "energy-shield";
            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal(unaffordableTypeId));
            audio.clearSfxHistoryForTesting();
            clickScene(app, 20, 56);
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.BROWSE);
            assertThat(app.uiState().localModal()).isNull();
            assertThat(app.uiState().isCreditsFlashActive()).isTrue();
            assertThat(app.uiState().statusFlashMessage()).isEqualTo("Not enough money");
            assertThat(audio.sfxHistoryForTesting()).containsExactly("hiba");

            // Appointed builder whose experience is 0 still triggers "hiba" + "You have no builder hired!".
            loadZeroBuilderExperienceSave(session, storage, catalogue, "arwen-nielson");
            clickScene(app, 150, 175); // COLONY_SURFACE
            movePointerAway(app);
            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("housing"));
            audio.clearSfxHistoryForTesting();
            clickScene(app, 20, 56);
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.BROWSE);
            assertThat(app.uiState().localModal()).isNotNull();
            assertThat(app.uiState().localModal().lines()).containsExactly("You have no builder hired!");
            assertThat(audio.sfxHistoryForTesting()).containsExactly("hiba");
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName("Surface BUILD button blocks with no-builder modal when appointed builder has zero experience")
    void surfaceBuildButtonBlocksWhenAppointedBuilderHasZeroExperience(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var storage = new FileSaveStorage(tempDir);
        var session = PlaySession.forSyntheticTesting(
                catalogue, NewGameSeedLoader.loadStandard(catalogue), ImprovementSelections.allOff(), 109L, storage);
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            clickScene(app, 160, 62);
            clickLogical(app, DesktopUiLayout.newGameSetup(1000, 700).nextButton());
            clickScene(app, 240, 100);
            clearHeroSplash(app);

            openCommanders(app);
            clickScene(app, 120, 16);
            clickScene(app, 60, 90);
            clickScene(app, 260, 16);
            completeHireAcceptance(app);

            loadZeroBuilderExperienceSave(session, storage, catalogue, "arwen-nielson");
            var personnel = ((CampaignView.Active) session.projection().campaign())
                    .economy()
                    .personnel();
            assertThat(personnel.appointments()).containsEntry(StaffRole.BUILDER, "arwen-nielson");
            assertThat(personnel.experience()).containsEntry(StaffRole.BUILDER, 0);

            clickScene(app, 150, 175); // COLONY_SURFACE
            movePointerAway(app);
            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("housing"));
            clickScene(app, 20, 56);
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.BROWSE);
            assertThat(app.uiState().localModal()).isNotNull();
            assertThat(app.uiState().localModal().lines()).containsExactly("You have no builder hired!");
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "All twelve CivilNotice conditions format authentic Original colony warning messages with resolved body name")
    void civilNoticeModalsRenderAuthenticMessagesAcrossAllTwelveConditions(@TempDir Path tempDir) {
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
        var app = DesktopApplication.builder(session, prefs, PreferencesPersistence.ephemeral())
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> new BlockingNoOpAudioDevice())
                .build();
        try {
            enterCommandRoomAndClearSplash(session, app);
            movePointerAway(app);
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);
            IndexedCanvas canvas = app.presenter().canvas();

            String homeLong = "Amnesty system, planet New Earth";
            Map<String, List<String>> expectedByKind = new LinkedHashMap<>();
            expectedByKind.put(
                    "MEDICINE", List.of("Disease outbreak reported;", "build a medicine plant at", homeLong));
            expectedByKind.put(
                    "HOSPITAL", List.of("Poor sanitation threatens health;", "construct a hospital at", homeLong));
            expectedByKind.put("STADIUM", List.of("Colonists request a stadium", "for recreation at", homeLong));
            expectedByKind.put("UNIVERSITY", List.of("Colonists request a university", "for education at", homeLong));
            expectedByKind.put("FOOD", List.of("Severe food shortage reported", "at colony on", homeLong));
            expectedByKind.put("HOUSING", List.of("Housing capacity exceeded;", "expand quarters at", homeLong));
            expectedByKind.put("LOW_MORALE", List.of("Civil unrest is rising", "across your colony at", homeLong));
            expectedByKind.put("RADIATION_HIT", List.of("Lethal radiation exposure is", "claiming lives at", homeLong));
            expectedByKind.put(
                    "METEOR_HARMLESS", List.of("A meteor struck near", homeLong, "with no structural damage."));
            expectedByKind.put(
                    "METEOR_DESTRUCTIVE", List.of("A meteor strike destroyed", "a colony facility at", homeLong));
            expectedByKind.put("COLONY_REVOLTED", List.of("Open rebellion has erupted", "at your colony on", homeLong));
            expectedByKind.put("COLONY_COLLAPSED", List.of("Your colony has collapsed", "and been lost at", homeLong));

            SessionProjection base = session.projection();
            var active = (CampaignView.Active) base.campaign();
            for (var entry : expectedByKind.entrySet()) {
                var notice = new PendingNoticeView.CivilNotice(
                        "civ-" + entry.getKey(),
                        "amnesty.p5",
                        entry.getKey(),
                        LocalisedText.plain(entry.getKey() + " tier 1"),
                        false);
                var modCampaign = new CampaignView.Active(
                        active.campaignId(),
                        active.hero(),
                        active.date(),
                        active.opportunityCounter(),
                        active.resources(),
                        active.facilityCount(),
                        active.storyGrade(),
                        active.elapsedHours(),
                        active.lastCommandElapsedHours(),
                        active.owedHourPending(),
                        active.knownBodies(),
                        active.localForces(),
                        notice,
                        active.economy());
                var modProj = new SessionProjection(
                        base.sessionId(),
                        base.revision(),
                        base.health(),
                        base.activeScreen(),
                        base.campaignCreated(),
                        base.mediaState(),
                        base.improvementSelections(),
                        modCampaign,
                        base.saveRequestStatus(),
                        base.legalNextCommands());
                DesktopScreenCompositor.renderOriginalFrame(
                        app.presenter(),
                        app.mediaRoles(),
                        admitted,
                        catalogue,
                        modProj,
                        app.uiState(),
                        List.of(),
                        app.slotLabelStore());
                assertCanvasMatchesCentredModalLines(canvas, charset, entry.getValue());
            }

            // Moon name resolution check (Apollo = amnesty.p5.m1)
            var moonNotice = new PendingNoticeView.CivilNotice(
                    "civ-moon", "amnesty.p5.m1", "HOSPITAL", LocalisedText.plain("HOSPITAL tier 1"), false);
            var moonProj = new SessionProjection(
                    base.sessionId(),
                    base.revision(),
                    base.health(),
                    base.activeScreen(),
                    base.campaignCreated(),
                    base.mediaState(),
                    base.improvementSelections(),
                    new CampaignView.Active(
                            active.campaignId(),
                            active.hero(),
                            active.date(),
                            active.opportunityCounter(),
                            active.resources(),
                            active.facilityCount(),
                            active.storyGrade(),
                            active.elapsedHours(),
                            active.lastCommandElapsedHours(),
                            active.owedHourPending(),
                            active.knownBodies(),
                            active.localForces(),
                            moonNotice,
                            active.economy()),
                    base.saveRequestStatus(),
                    base.legalNextCommands());
            DesktopScreenCompositor.renderOriginalFrame(
                    app.presenter(),
                    app.mediaRoles(),
                    admitted,
                    catalogue,
                    moonProj,
                    app.uiState(),
                    List.of(),
                    app.slotLabelStore());
            assertCanvasMatchesCentredModalLines(
                    canvas,
                    charset,
                    List.of(
                            "Poor sanitation threatens health;",
                            "construct a hospital at",
                            "Amnesty system, planet New Earth, moon Apollo"));
            assertThat(DesktopModalRenderer.formatNoticeModalLines(
                            app.mediaRoles(), admitted, catalogue, active, moonNotice))
                    .containsExactly(
                            "Poor sanitation threatens health;",
                            "construct a hospital at",
                            "Amnesty system, planet New Earth, moon Apollo");
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Ship Info door honours F5 shortcut and QuickSave blockouts, absent-staff-view, reverse strips from open ambient door, and direct CMD_SHIP_INFO toolbar")
    void shipInfoDoorReversesWhenAmbientOpenHidesAwayBuilderSupportsF5AndToolbarDirect(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
        var prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(floppyDir);
        var storage = new FileSaveStorage(tempDir);
        var session = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                storage);
        var app = DesktopApplication.builder(session, prefs, PreferencesPersistence.ephemeral())
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> new BlockingNoOpAudioDevice())
                .build();
        try {
            clickScene(app, 160, 62);
            clickLogical(app, DesktopUiLayout.newGameSetup(1000, 700).nextButton());
            clickScene(app, 240, 100); // Hero 1 -> starts Hero Confirmation Splash
            app.renderCpuFrameForTesting();

            // 1) F5 during Hero Confirmation Splash dismisses splash rather than triggering QuickSave.
            assertThat(app.uiState().heroConfirmationSplash()).isEqualTo(HeroId.HERO_ONE);
            app.processKeyDown(Input.Keys.F5, false);
            assertThat(app.uiState().heroConfirmationSplash()).isNull();
            assertThat(Files.exists(tempDir.resolve("autosave.json"))).isFalse();

            // 2) Blocking modal suppresses F11 QuickSave even with AUTOSAVE = ON.
            app.uiState().showLocalModal("test:block", List.of(" Blocking modal "));
            app.processKeyDown(Input.Keys.F11, false);
            assertThat(Files.exists(tempDir.resolve("autosave.json"))).isFalse();
            clickScene(app, 160, 120);
            assertThat(app.uiState().localModal()).isNull();

            // 3) F5 in KEYBOARD_INPUT mode starts CommandRoomDoor.SHIP_INFO, and F11 QuickSave is blocked during door
            // animation.
            app.processKeyDown(Input.Keys.F5, false);
            assertThat(app.uiState().isCommandRoomDoorAnimating()).isTrue();
            assertThat(app.uiState().commandRoomDoor()).isEqualTo(DesktopUiState.CommandRoomDoor.SHIP_INFO);
            app.processKeyDown(Input.Keys.F11, false);
            assertThat(Files.exists(tempDir.resolve("autosave.json"))).isFalse();
            for (int t = 0; t < 44; t++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SHIP_INFO);

            // Idle F11 on Command Room succeeds.
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToCommandRoom()));
            app.renderCpuFrameForTesting();
            app.processKeyDown(Input.Keys.F11, false);
            assertThat(Files.exists(tempDir.resolve("autosave.json"))).isTrue();

            // 4) Hire Builder and send away on course -> away staff visibility suppresses Builder overlay across Phase
            // 1 (MAINA4) & Phase 2 (MAINA3).
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenPersonnel()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.HireCandidate("arwen-nielson")));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.RequestCourseQuote(StaffRole.BUILDER, 0)));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ConfirmCourseQuote()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToCommandRoom()));
            movePointerAway(app);

            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            IndexedPicture mainA4 = app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.MAINA4);
            IndexedPicture mainA3 = app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.MAINA3);
            IndexedCanvas canvas = app.presenter().canvas();

            clickScene(app, 215, 70);
            movePointerAway(app);
            assertThat(app.uiState().commandRoomDoor()).isEqualTo(DesktopUiState.CommandRoomDoor.SHIP_INFO);
            for (int tick = 0; tick < 24; tick++) {
                if (tick == 8) {
                    app.renderCpuFrameForTesting();
                    assertPictureRegion(canvas, mainA4, 2 * 16, 0, 16, 91, 205, 70, 0x40);
                }
                app.stepAnimationFrameForTesting();
            }
            for (int tick = 0; tick < 20; tick++) {
                if (tick == 5) {
                    app.renderCpuFrameForTesting();
                    assertPictureRegion(canvas, mainA3, 21, 0, 21, 105, 202, 56, 0x40);
                }
                app.stepAnimationFrameForTesting();
            }
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SHIP_INFO);

            // 5) Opening Ship Info while ambient MAINA4 Builder door is open (frameIndex > 0) sets shipInfoDoorReverse
            // and renders strips 15..10 before Phase 2 MAINA3.
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToCommandRoom()));
            app.renderCpuFrameForTesting();
            movePointerAway(app);
            for (int tick = 0; tick < 126; tick++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().commandRoomBuilderDoorFrame()).isPositive();

            clickScene(app, 215, 70);
            movePointerAway(app);
            assertThat(app.uiState().commandRoomDoor()).isEqualTo(DesktopUiState.CommandRoomDoor.SHIP_INFO);
            assertThat(app.uiState().isShipInfoDoorReverse()).isTrue();
            assertThat(app.uiState().visualSnapshot().toString()).contains("shipInfoDoorReverse=true");
            for (int tick = 0; tick < 24; tick++) {
                if (tick == 0 || tick == 8) {
                    app.renderCpuFrameForTesting();
                    int strip = 15 - (tick / 4);
                    assertPictureRegion(canvas, mainA4, strip * 16, 0, 16, 91, 205, 70, 0x40);
                }
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().isShipInfoDoorReverse()).isFalse();
            assertThat(app.uiState().isShipInfoDoorPhase2()).isTrue();
            for (int tick = 0; tick < 20; tick++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SHIP_INFO);

            // 6) Toolbar CMD_SHIP_INFO slot 3 opens SHIP_INFO directly with "baseeff" SFX and no door animation.
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToCommandRoom()));
            app.renderCpuFrameForTesting();
            DesktopAudioController audio = app.audioController();
            audio.clearSfxHistoryForTesting();
            audio.drainVoicesForTesting();
            clickScene(app, 116, 16); // Toolbar slot 3 (x=96..143)
            assertThat(app.uiState().isCommandRoomDoorAnimating()).isFalse();
            assertThat(audio.sfxHistoryForTesting()).containsExactly("baseeff");
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SHIP_INFO);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Surface Mode 3/4 category layouts 4/6/7/9, mining output/t-ptp, two-stage power scaling, and under-construction Passive status match contract")
    void surfaceInfoCategoriesFourSixSevenNineMiningOutputAndScalingMatchContract(@TempDir Path tempDir) {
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
        var app = DesktopApplication.builder(session, prefs, PreferencesPersistence.ephemeral())
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> new BlockingNoOpAudioDevice())
                .build();
        try {
            enterCommandRoomAndClearSplash(session, app);
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);
            IndexedCanvas canvas = app.presenter().canvas();

            clickScene(app, 150, 175); // COLONY_SURFACE
            movePointerAway(app);

            // Mode 3: Category 4 (radar: {-1, -1, 1})
            app.uiState().setSurfaceMode(DesktopUiState.SurfaceMode.CATALOGUE_INFO);
            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("radar"));
            app.renderCpuFrameForTesting();
            assertSurfaceTextDrawn(canvas, charset, 98, 70, 20, "Cost: 15000", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 79, 21, "Energy: 750 kwh", 0xFC);
            assertSurfaceRowHasNoColourPixels(canvas, 98, 88, 21, 0xFC);

            // Mode 3: Category 6 (builder-plant: {-1, 1, 2})
            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("builder-plant"));
            app.renderCpuFrameForTesting();
            assertSurfaceTextDrawn(canvas, charset, 98, 70, 20, "Cost: 21000", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 79, 21, "Workers: 120", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 88, 21, "Energy: 890 kwh", 0xFC);
            assertSurfaceRowHasNoColourPixels(canvas, 98, 97, 21, 0xFC);

            // Mode 3: Category 7 (housing: {-1, -1, 1})
            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("housing"));
            app.renderCpuFrameForTesting();
            assertSurfaceTextDrawn(canvas, charset, 98, 70, 20, "Cost: 5000", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 79, 21, "Energy: 345 kwh", 0xFC);
            assertSurfaceRowHasNoColourPixels(canvas, 98, 88, 21, 0xFC);

            // Mode 3: Category 9 (miner-station: {1, -1, -1}) and Category 2 (derrick: {1, -1, 2})
            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("miner-station"));
            app.renderCpuFrameForTesting();
            assertSurfaceTextDrawn(canvas, charset, 98, 70, 20, "Cost: 14500", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 79, 21, "Production : mine", 0xFC);
            assertSurfaceRowHasNoColourPixels(canvas, 98, 88, 21, 0xFC);

            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("derrick"));
            app.renderCpuFrameForTesting();
            assertSurfaceTextDrawn(canvas, charset, 98, 70, 20, "Cost: 7000", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 79, 21, "Production : mine", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 88, 21, "Energy: 750 kwh", 0xFC);

            // Mode 4 checks via synthetic facility projections on amnesty.p5 (detoxin=70 -> 7 t/ptp)
            var activeDerrick =
                    new FacilityView("fac-derrick", "derrick", "amnesty.p5", 2, 2, 0, 100, true, 0, 750, 100);
            var scaledCc =
                    new FacilityView("fac-scaled-cc", "command-centre", "amnesty.p5", 10, 10, 0, 80, true, 900, 0, 50);
            var buildingGen = new FacilityView(
                    "fac-building-nuc", "nuclear-generator", "amnesty.p5", 6, 2, 5, 100, false, 0, 0, 0);
            var radarActive = new FacilityView("fac-radar", "radar", "amnesty.p5", 2, 8, 0, 100, true, 0, 750, 100);
            var housingActive =
                    new FacilityView("fac-housing", "housing", "amnesty.p5", 8, 2, 0, 100, true, 0, 345, 100);
            var plantActive =
                    new FacilityView("fac-plant", "builder-plant", "amnesty.p5", 2, 12, 0, 100, true, 120, 890, 100);

            SessionProjection base = session.projection();
            var active = (CampaignView.Active) base.campaign();
            var modEco = ColonyEconomyView.builder()
                    .selectedBodyId(active.economy().selectedBodyId())
                    .terminalHomeLoss(active.economy().terminalHomeLoss())
                    .treasuryCarry(active.economy().treasuryCarry())
                    .bodies(active.economy().bodies())
                    .facilities(List.of(activeDerrick, scaledCc, buildingGen, radarActive, housingActive, plantActive))
                    .personnel(active.economy().personnel())
                    .spaceLocal(active.economy().spaceLocal())
                    .homeItemStock(active.economy().homeItemStock())
                    .research(active.economy().research())
                    .manufacturing(active.economy().manufacturing())
                    .recon(active.economy().recon())
                    .messages(active.economy().messages())
                    .fleets(active.economy().fleets())
                    .diplomacy(new DiplomacyView(
                            active.economy().diplomacy().contactedFactions(),
                            active.economy().diplomacy().visibleForeignFleets(),
                            new ActiveInteractionView.None(),
                            0))
                    .build();
            SessionProjection modProj = withModifiedEconomy(base, active, active.knownBodies(), modEco);

            app.uiState().setSurfaceMode(DesktopUiState.SurfaceMode.INSPECT);
            renderSyntheticSurfaceInspect(app, admitted, catalogue, modProj, "fac-derrick", "derrick");
            assertSurfaceTextDrawn(canvas, charset, 98, 70, 21, "Status     : Active", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 79, 21, "Output: 7 t/ptp", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 88, 21, "Energy: 750 kwh", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 97, 21, "Working: 100%", 0xFC);

            // ((80 * 600) / 100) * 50 / 100 = 240 kwh
            renderSyntheticSurfaceInspect(app, admitted, catalogue, modProj, "fac-scaled-cc", "command-centre");
            assertSurfaceTextDrawn(canvas, charset, 98, 70, 21, "Status     : Active", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 79, 21, "Output: 240 kwh", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 88, 21, "Workers: 900/900", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 97, 21, "Working: 50%", 0xFC);

            // Under-construction unpowered facility shows "Status     : Passive" (never "Building")
            renderSyntheticSurfaceInspect(app, admitted, catalogue, modProj, "fac-building-nuc", "nuclear-generator");
            assertSurfaceTextDrawn(canvas, charset, 98, 70, 21, "Status     : Passive", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 79, 21, "Production : NONE", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 88, 21, "Workers: 0/120", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 97, 21, "Working: 0%", 0xFC);

            renderSyntheticSurfaceInspect(app, admitted, catalogue, modProj, "fac-radar", "radar");
            assertSurfaceTextDrawn(canvas, charset, 98, 79, 21, "Energy: 750 kwh", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 88, 21, "Working: 100%", 0xFC);

            renderSyntheticSurfaceInspect(app, admitted, catalogue, modProj, "fac-housing", "housing");
            assertSurfaceTextDrawn(canvas, charset, 98, 79, 21, "Energy: 345 kwh", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 88, 21, "Working: 100%", 0xFC);

            renderSyntheticSurfaceInspect(app, admitted, catalogue, modProj, "fac-plant", "builder-plant");
            assertSurfaceTextDrawn(canvas, charset, 98, 79, 21, "Workers: 120/120", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 88, 21, "Energy: 890 kwh", 0xFC);
            assertSurfaceTextDrawn(canvas, charset, 98, 97, 21, "Working: 100%", 0xFC);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Surface boundary arrows retain BUILD/DEMOLISH mode, INSPECT ignores arrows, unpowered builder-plant blocks BUILD, and non-miningReady bodies hide mine/derrick and show NO ores")
    void surfaceBoundaryArrowsKeepModeInspectIgnoresArrowsUnpoweredBuilderPlantAndStrictMiningReady(
            @TempDir Path tempDir) {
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
        var app = DesktopApplication.builder(session, prefs, PreferencesPersistence.ephemeral())
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> new BlockingNoOpAudioDevice())
                .build();
        try {
            enterCommandRoomAndClearSplash(session, app);
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);
            IndexedCanvas canvas = app.presenter().canvas();
            DesktopAudioController audio = app.audioController();

            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenPersonnel()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.HireCandidate("arwen-nielson")));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToCommandRoom()));
            clickScene(app, 150, 175); // COLONY_SURFACE
            movePointerAway(app);

            // 1) Boundary up arrow at first selectable kind stays in DEMOLISH with no "x" SFX.
            var activeNow = (CampaignView.Active) session.projection().campaign();
            int firstKind = DesktopWorldTextCatalogue.firstSelectableFacilityKind(catalogue, activeNow, "amnesty.p5");
            int lastKind = firstKind;
            for (int k = 1; k <= DesktopWorldTextCatalogue.FACILITY_KIND_IDS.size(); k++) {
                if (DesktopWorldTextCatalogue.isFacilitySelectableOnBody(
                        catalogue, activeNow, "amnesty.p5", DesktopWorldTextCatalogue.facilityTypeIdForKind(k))) {
                    lastKind = k;
                }
            }
            app.uiState().setSelectedFacilityKind(firstKind);
            clickScene(app, 65, 56); // Enter DEMOLISH
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.DEMOLISH);
            audio.clearSfxHistoryForTesting();
            audio.drainVoicesForTesting();
            clickScene(app, 5, 80); // Boundary up arrow
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.DEMOLISH);
            assertThat(app.uiState().selectedFacilityKind()).isEqualTo(firstKind);
            assertThat(audio.sfxHistoryForTesting()).isEmpty();

            // 2) Boundary down arrow at last selectable kind stays in BUILD and DEMOLISH with no "x" SFX.
            app.uiState().setSurfaceMode(DesktopUiState.SurfaceMode.BROWSE);
            app.uiState().setSelectedFacilityKind(lastKind);
            clickScene(app, 20, 56); // Enter BUILD
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.BUILD);
            audio.clearSfxHistoryForTesting();
            audio.drainVoicesForTesting();
            clickScene(app, 5, 113); // Boundary down arrow
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.BUILD);
            assertThat(app.uiState().selectedFacilityKind()).isEqualTo(lastKind);
            assertThat(audio.sfxHistoryForTesting()).isEmpty();

            clickScene(app, 65, 56); // Enter DEMOLISH
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.DEMOLISH);
            audio.clearSfxHistoryForTesting();
            audio.drainVoicesForTesting();
            clickScene(app, 5, 113); // Boundary down arrow
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.DEMOLISH);
            assertThat(app.uiState().selectedFacilityKind()).isEqualTo(lastKind);
            assertThat(audio.sfxHistoryForTesting()).isEmpty();

            // 3) INSPECT mode ignores hotspots 3 & 4 (no kind step, no "x" SFX).
            app.uiState().setSurfaceMode(DesktopUiState.SurfaceMode.INSPECT);
            app.uiState().setSelectedFacilityKind(firstKind);
            audio.clearSfxHistoryForTesting();
            audio.drainVoicesForTesting();
            clickScene(app, 5, 113);
            clickScene(app, 5, 80);
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.INSPECT);
            assertThat(app.uiState().selectedFacilityKind()).isEqualTo(firstKind);
            assertThat(audio.sfxHistoryForTesting()).isEmpty();
            app.uiState().setSurfaceMode(DesktopUiState.SurfaceMode.BROWSE);

            // 4) Unpowered builder-plant (due to demolishing starting power plants) still blocks BUILD for church.
            var initialGenerators = ((CampaignView.Active) session.projection().campaign())
                    .economy().facilities().stream()
                            .filter(f -> "amnesty.p5".equals(f.bodyId())
                                    && f.remainingWork() == 0
                                    && ("nuclear-generator".equals(f.typeId()) || "windtrap".equals(f.typeId())))
                            .toList();
            for (var gen : initialGenerators) {
                assertThat(session.gateway()
                                .submit(CommandEnvelope.of(
                                        session.sessionId(),
                                        CommandSource.HEADLESS,
                                        new GameCommand.DemolishFacility(gen.facilityId(), "amnesty.p5")))
                                .status())
                        .isEqualTo(CommandStatus.APPLIED);
            }
            var builderPlants = ((CampaignView.Active) session.projection().campaign())
                    .economy().facilities().stream()
                            .filter(f -> "amnesty.p5".equals(f.bodyId()) && "builder-plant".equals(f.typeId()))
                            .toList();
            assertThat(builderPlants).isNotEmpty();
            assertThat(builderPlants).allSatisfy(plant -> {
                assertThat(plant.remainingWork()).isZero();
                assertThat(plant.powered()).isFalse();
            });
            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("church"));
            audio.clearSfxHistoryForTesting();
            audio.drainVoicesForTesting();
            clickScene(app, 20, 56);
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.BROWSE);
            assertThat(app.uiState().localModal()).isNotNull();
            assertThat(app.uiState().localModal().lines()).containsExactly("Requires a builder plant to construct.");
            assertThat(audio.sfxHistoryForTesting()).containsExactly("hiba");
            clickScene(app, 160, 120);

            // 5) Strict isBodyMiningReady excludes mine/derrick and renders "NO " across k=0..5 even if owned or
            // detoxin >= 10.
            var cur = (CampaignView.Active) session.projection().campaign();
            var patchedKnown = new ArrayList<KnownBodyView>(cur.knownBodies().size() + 1);
            for (KnownBodyView kb : cur.knownBodies()) {
                if ("amnesty.p5".equals(kb.bodyId())) {
                    patchedKnown.add(new KnownBodyView(
                            kb.bodyId(), kb.systemId(), kb.displayName(), true, kb.infoLevel(), false, kb.visited()));
                } else {
                    patchedKnown.add(kb);
                }
            }
            var nonMiningActive = new CampaignView.Active(
                    cur.campaignId(),
                    cur.hero(),
                    cur.date(),
                    cur.opportunityCounter(),
                    cur.resources(),
                    cur.facilityCount(),
                    cur.storyGrade(),
                    cur.elapsedHours(),
                    cur.lastCommandElapsedHours(),
                    cur.owedHourPending(),
                    patchedKnown,
                    cur.localForces(),
                    cur.pendingNotice(),
                    cur.economy());
            assertThat(DesktopWorldTextCatalogue.isFacilitySelectableOnBody(
                            catalogue, nonMiningActive, "amnesty.p5", "mine"))
                    .isFalse();
            assertThat(DesktopWorldTextCatalogue.isFacilitySelectableOnBody(
                            catalogue, nonMiningActive, "amnesty.p5", "derrick"))
                    .isFalse();
            assertThat(DesktopWorldTextCatalogue.isFacilitySelectableOnBody(
                            catalogue, nonMiningActive, "amnesty.p7.m4", "mine"))
                    .isFalse();
            assertThat(DesktopWorldTextCatalogue.isFacilitySelectableOnBody(
                            catalogue, nonMiningActive, "amnesty.p7.m4", "derrick"))
                    .isFalse();

            SessionProjection baseProj = session.projection();
            SessionProjection nonMiningProj = withModifiedEconomy(
                    baseProj,
                    nonMiningActive,
                    patchedKnown,
                    ColonyEconomyView.builder()
                            .selectedBodyId("amnesty.p5")
                            .terminalHomeLoss(cur.economy().terminalHomeLoss())
                            .treasuryCarry(cur.economy().treasuryCarry())
                            .bodies(cur.economy().bodies())
                            .facilities(cur.economy().facilities())
                            .personnel(cur.economy().personnel())
                            .spaceLocal(cur.economy().spaceLocal())
                            .homeItemStock(cur.economy().homeItemStock())
                            .research(cur.economy().research())
                            .manufacturing(cur.economy().manufacturing())
                            .recon(cur.economy().recon())
                            .messages(cur.economy().messages())
                            .fleets(cur.economy().fleets())
                            .diplomacy(new DiplomacyView(
                                    cur.economy().diplomacy().contactedFactions(),
                                    cur.economy().diplomacy().visibleForeignFleets(),
                                    new ActiveInteractionView.None(),
                                    0))
                            .build());
            SessionProjection infoProj = new SessionProjection(
                    nonMiningProj.sessionId(),
                    nonMiningProj.revision(),
                    nonMiningProj.health(),
                    NavigationScreen.COLONY_INFO,
                    nonMiningProj.campaignCreated(),
                    nonMiningProj.mediaState(),
                    nonMiningProj.improvementSelections(),
                    nonMiningProj.campaign(),
                    nonMiningProj.saveRequestStatus(),
                    nonMiningProj.legalNextCommands());
            app.uiState().setColonyInfoMode(0);
            DesktopScreenCompositor.renderOriginalFrame(
                    app.presenter(),
                    app.mediaRoles(),
                    admitted,
                    catalogue,
                    infoProj,
                    app.uiState(),
                    List.of(),
                    app.slotLabelStore());
            for (int k = 0; k < 6; k++) {
                assertSurfaceTextDrawn(canvas, charset, 160, 149 + (k * 8), 3, "NO ", 0xF9);
            }
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "CIVIL_NOTICE formatting uses resolved body names with active context and raw bodyId fallback without it, and Planet Info right assets show outpost Miner Stations, Spy Satellite, and Spy Ship")
    void civilNoticeMessageLogAndPlanetInfoOutpostSatelliteAndSpyShipAssetsMatchContract(@TempDir Path tempDir) {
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
        var app = DesktopApplication.builder(session, prefs, PreferencesPersistence.ephemeral())
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> new BlockingNoOpAudioDevice())
                .build();
        try {
            enterCommandRoomAndClearSplash(session, app);
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);
            IndexedCanvas canvas = app.presenter().canvas();

            var active = (CampaignView.Active) session.projection().campaign();
            var planetMsg = new MessageLogEntryView(
                    2927,
                    9,
                    1,
                    12,
                    "CIVIL_NOTICE",
                    "amnesty.p5",
                    "HOSPITAL",
                    LocalisedText.plain("HOSPITAL tier 1"),
                    0);
            var moonMsg = new MessageLogEntryView(
                    2927,
                    9,
                    1,
                    13,
                    "CIVIL_NOTICE",
                    "amnesty.p5.m1",
                    "HOSPITAL",
                    LocalisedText.plain("HOSPITAL tier 1"),
                    0);

            assertThat(DesktopResearchAndLogTextCatalogue.formatMessageLogEntry(
                            app.mediaRoles(), admitted, catalogue, active, planetMsg))
                    .isEqualTo(
                            "2927-9-1: Poor sanitation threatens health; construct a hospital at Amnesty system, planet New Earth");
            assertThat(DesktopResearchAndLogTextCatalogue.formatMessageLogEntry(
                            app.mediaRoles(), admitted, catalogue, active, moonMsg))
                    .isEqualTo(
                            "2927-9-1: Poor sanitation threatens health; construct a hospital at Amnesty system, planet New Earth, moon Apollo");
            // 4-arg fallback with active == null falls back to raw bodyId cleanly (matching formatNoticeModalLines).
            assertThat(DesktopResearchAndLogTextCatalogue.formatMessageLogEntry(
                            app.mediaRoles(), admitted, catalogue, planetMsg))
                    .isEqualTo(
                            "2927-9-1: Poor sanitation threatens health; construct a hospital at Amnesty system, planet amnesty.p5");
            assertThat(DesktopModalRenderer.formatNoticeModalLines(
                            app.mediaRoles(),
                            admitted,
                            catalogue,
                            new PendingNoticeView.CivilNotice(
                                    "c-null", "amnesty.p5", "HOSPITAL", LocalisedText.plain("HOSPITAL tier 1"), false)))
                    .containsExactly(
                            "Poor sanitation threatens health;",
                            "construct a hospital at",
                            "Amnesty system, planet amnesty.p5");

            // Planet Info right-hand asset list checks via custom BodyEconomyView projections
            BodyEconomyView homeTemplate = active.economy().body("amnesty.p5").orElseThrow();

            // 1) Un-founded outpost with 1 droid (and ignored solarSatellites=2) + Satellite -> "Miner Station",
            // "Satellite"
            renderRightAssetBodyScenario(
                    app,
                    admitted,
                    catalogue,
                    session.projection(),
                    active,
                    withAssetFields(homeTemplate, "amnesty.p5.m1", true, false, 2, 1, SatelliteState.REGULAR, 0, false),
                    List.of());
            assertSurfaceTextDrawn(canvas, charset, 194, 149, 20, "Miner Station", 0xF9);
            assertSurfaceTextDrawn(canvas, charset, 194, 157, 20, "Satellite", 0xF9);
            assertSurfaceTextNotDrawn(canvas, charset, 194, 165, 20, "2 Solar Sat", 0xF9);

            // 2) Un-founded outpost with 3 droids + Spy Satellite -> "Miner Station x3", "Spy Satellite"
            renderRightAssetBodyScenario(
                    app,
                    admitted,
                    catalogue,
                    session.projection(),
                    active,
                    withAssetFields(homeTemplate, "amnesty.p5.m1", true, false, 0, 3, SatelliteState.SPY, 0, false),
                    List.of());
            assertSurfaceTextDrawn(canvas, charset, 194, 149, 20, "Miner Station x3", 0xF9);
            assertSurfaceTextDrawn(canvas, charset, 194, 157, 20, "Spy Satellite", 0xF9);

            // 3) Foreign body with Spy Satellite + Spy Ship -> "Spy Satellite", "Spy Ship"
            renderRightAssetBodyScenario(
                    app,
                    admitted,
                    catalogue,
                    session.projection(),
                    active,
                    withAssetFields(homeTemplate, "amnesty.p7", false, false, 0, 0, SatelliteState.SPY, 1, true),
                    List.of());
            assertSurfaceTextDrawn(canvas, charset, 194, 149, 20, "Spy Satellite", 0xF9);
            assertSurfaceTextDrawn(canvas, charset, 194, 157, 20, "Spy Ship", 0xF9);
        } finally {
            app.dispose();
        }
    }

    private static SessionProjection withModifiedEconomy(
            SessionProjection base,
            CampaignView.Active active,
            List<KnownBodyView> knownBodies,
            ColonyEconomyView modEco) {
        var modCampaign = new CampaignView.Active(
                active.campaignId(),
                active.hero(),
                active.date(),
                active.opportunityCounter(),
                active.resources(),
                modEco.facilities().size(),
                active.storyGrade(),
                active.elapsedHours(),
                active.lastCommandElapsedHours(),
                active.owedHourPending(),
                knownBodies,
                active.localForces(),
                active.pendingNotice(),
                modEco);
        return new SessionProjection(
                base.sessionId(),
                base.revision(),
                base.health(),
                base.activeScreen(),
                base.campaignCreated(),
                base.mediaState(),
                base.improvementSelections(),
                modCampaign,
                base.saveRequestStatus(),
                base.legalNextCommands());
    }

    private static void renderSyntheticSurfaceInspect(
            DesktopApplication app,
            AdmittedMediaSet admitted,
            DefinitionCatalogue catalogue,
            SessionProjection baseProj,
            String facilityId,
            String typeId) {
        var surfProj = new SessionProjection(
                baseProj.sessionId(),
                baseProj.revision(),
                baseProj.health(),
                NavigationScreen.COLONY_SURFACE,
                baseProj.campaignCreated(),
                baseProj.mediaState(),
                baseProj.improvementSelections(),
                baseProj.campaign(),
                baseProj.saveRequestStatus(),
                baseProj.legalNextCommands());
        app.uiState().setInspectedFacilityId(facilityId);
        app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal(typeId));
        DesktopScreenCompositor.renderOriginalFrame(
                app.presenter(),
                app.mediaRoles(),
                admitted,
                catalogue,
                surfProj,
                app.uiState(),
                List.of(),
                app.slotLabelStore());
    }

    private static BodyEconomyView withAssetFields(
            BodyEconomyView template,
            String bodyId,
            boolean ownedByPlayer,
            boolean founded,
            int solarSatellites,
            int deployedDroids,
            SatelliteState satellite,
            int spyShips,
            boolean hasAlienSurfaceOverlay) {
        return BodyEconomyView.builder(bodyId, template.ores())
                .ownedByPlayer(ownedByPlayer)
                .founded(founded)
                .foundingHoursRemaining(0)
                .population(template.population())
                .growthRemainder(0)
                .hospitalRemainder(0)
                .development(template.development())
                .taxRate(template.taxRate())
                .morale(template.morale())
                .moraleTarget(template.moraleTarget())
                .livingCapacity(0)
                .foodCapacity(0)
                .hospitalCapacity(0)
                .foodShortage(false)
                .housingShortage(false)
                .hospitalShortage(false)
                .medicineShortage(false)
                .stadiumShortage(false)
                .universityShortage(false)
                .diseaseActive(false)
                .hazard(ColonyHazardState.NONE)
                .lowMoraleHours(0)
                .episodes(List.of())
                .constructionPower(0)
                .solarSatellites(solarSatellites)
                .deployedDroids(deployedDroids)
                .storageCapacityPerOre(template.storageCapacityPerOre())
                .storageAlertArmed(false)
                .storageFullOres(Set.of())
                .cockpitRestrictedArea(false)
                .visibleOwnerOrdinal(ownedByPlayer ? 1 : 2)
                .visibleOwnerDisplayName(
                        ownedByPlayer ? LocalisedText.plain("Humans") : LocalisedText.plain("Jaanosians"))
                .alienColonyVisible(false)
                .alienMinerStationVisible(false)
                .hasAlienSurfaceOverlay(hasAlienSurfaceOverlay)
                .starMapOwnerFlag(ownedByPlayer ? 2 : 1)
                .hasZoomedVisibleBase(false)
                .visibleAlienGarrison(Map.of())
                .satellite(satellite)
                .spyShips(spyShips)
                .hasZoomedAlliedForce(false)
                .build();
    }

    private static void renderRightAssetBodyScenario(
            DesktopApplication app,
            AdmittedMediaSet admitted,
            DefinitionCatalogue catalogue,
            SessionProjection baseProj,
            CampaignView.Active active,
            BodyEconomyView scenarioBody,
            List<FacilityView> facilities) {
        var modEco = ColonyEconomyView.builder()
                .selectedBodyId(scenarioBody.bodyId())
                .terminalHomeLoss(false)
                .treasuryCarry(0)
                .bodies(List.of(scenarioBody))
                .facilities(facilities)
                .personnel(active.economy().personnel())
                .spaceLocal(active.economy().spaceLocal())
                .homeItemStock(active.economy().homeItemStock())
                .research(active.economy().research())
                .manufacturing(active.economy().manufacturing())
                .recon(new ReconSummaryView(
                        false, 0, Map.of(scenarioBody.bodyId(), scenarioBody.satellite()), Map.of()))
                .messages(active.economy().messages())
                .fleets(active.economy().fleets())
                .diplomacy(new DiplomacyView(
                        active.economy().diplomacy().contactedFactions(),
                        active.economy().diplomacy().visibleForeignFleets(),
                        new ActiveInteractionView.None(),
                        0))
                .build();
        SessionProjection infoProj = new SessionProjection(
                baseProj.sessionId(),
                baseProj.revision(),
                baseProj.health(),
                NavigationScreen.COLONY_INFO,
                baseProj.campaignCreated(),
                baseProj.mediaState(),
                baseProj.improvementSelections(),
                withModifiedEconomy(baseProj, active, active.knownBodies(), modEco)
                        .campaign(),
                baseProj.saveRequestStatus(),
                baseProj.legalNextCommands());
        app.uiState().setColonyInfoMode(0);
        DesktopScreenCompositor.renderOriginalFrame(
                app.presenter(),
                app.mediaRoles(),
                admitted,
                catalogue,
                infoProj,
                app.uiState(),
                List.of(),
                app.slotLabelStore());
    }

    private static void movePointerAway(DesktopApplication app) {
        var pt = new SceneViewport(320, 200, 1000, 700).sceneToViewport(128.5, 37.5);
        app.processPointerObservation(0, pt.x(), pt.y(), 1000, 700);
    }

    private static void placeFacilityOnFirstLegalSpot(PlaySession session, String typeId) {
        for (int row = 1; row <= 24; row++) {
            for (int col = 1; col <= 24; col++) {
                var outcome = session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.PlaceFacility(typeId, "amnesty.p5", col, row, false)));
                if (outcome.status() == CommandStatus.APPLIED) {
                    return;
                }
            }
        }
        throw new AssertionError("No legal tile found on amnesty.p5 for " + typeId);
    }

    private static void advanceOneTestHour(PlaySession session) {
        int startHours = ((CampaignView.Active) session.projection().campaign()).elapsedHours();
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(),
                        CommandSource.HEADLESS,
                        new GameCommand.BoostClock(OpportunityGate.ClockGesture.LEFT_RELEASED)));
        for (int i = 0; i < 120; i++) {
            var active = (CampaignView.Active) session.projection().campaign();
            if (active.elapsedHours() > startHours || !(active.pendingNotice() instanceof PendingNoticeView.None)) {
                break;
            }
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.AdvanceOpportunity(OpportunityGate.Phase.WAITING)));
        }
    }

    private static void advanceUntilFacilityPowered(PlaySession session, String typeId) {
        for (int h = 0; h < 200; h++) {
            drainPendingNotices(session);
            var active = (CampaignView.Active) session.projection().campaign();
            boolean ready = active.economy().facilities().stream()
                    .anyMatch(f -> "amnesty.p5".equals(f.bodyId())
                            && typeId.equals(f.typeId())
                            && f.remainingWork() == 0
                            && f.powered());
            if (ready) {
                return;
            }
            advanceOneTestHour(session);
        }
        throw new AssertionError("Facility did not finish and power in time: " + typeId);
    }

    private static void assertPictureRegion(
            IndexedCanvas canvas,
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
                assertThat(canvas.pixelAt(dstX + dx, dstY + dy))
                        .as("Pixel mismatch at (%d,%d)", dstX + dx, dstY + dy)
                        .isEqualTo(expected);
            }
        }
    }

    private static void assertKeyedOverlayOnTop(
            IndexedCanvas canvas,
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
                int raw = pic.indexAt(srcX + dx, srcY + dy);
                if (raw != 0) {
                    assertThat(canvas.pixelAt(dstX + dx, dstY + dy))
                            .as("Keyed overlay mismatch at (%d,%d)", dstX + dx, dstY + dy)
                            .isEqualTo((raw + paletteOffset) & 0xFF);
                }
            }
        }
    }

    private static void assertSurfaceTextDrawn(
            IndexedCanvas actual, CharsetGlyphSheet charset, int x, int y, int widthChars, String text, int colour) {
        var ref = new IndexedCanvas();
        ref.fillRect(x, y, widthChars * 6, 8, 0x00);
        CharsetBlitter.drawText6x8(ref, charset, x, y, widthChars, text, colour);
        for (int dy = 0; dy < 8; dy++) {
            for (int dx = 0; dx < widthChars * 6; dx++) {
                int refPx = ref.pixelAt(x + dx, y + dy);
                if (refPx != 0x00) {
                    assertThat(actual.pixelAt(x + dx, y + dy))
                            .as("Text pixel mismatch at (%d,%d) for '%s'", x + dx, y + dy, text)
                            .isEqualTo(refPx);
                }
            }
        }
    }

    private static void assertSurfaceTextNotDrawn(
            IndexedCanvas actual, CharsetGlyphSheet charset, int x, int y, int widthChars, String text, int colour) {
        var ref = new IndexedCanvas();
        ref.fillRect(x, y, widthChars * 6, 8, 0x00);
        CharsetBlitter.drawText6x8(ref, charset, x, y, widthChars, text, colour);
        int foregroundPixels = 0;
        int matchedPixels = 0;
        for (int dy = 0; dy < 8; dy++) {
            for (int dx = 0; dx < widthChars * 6; dx++) {
                int refPx = ref.pixelAt(x + dx, y + dy);
                if (refPx != 0x00) {
                    foregroundPixels++;
                    if (actual.pixelAt(x + dx, y + dy) == refPx) {
                        matchedPixels++;
                    }
                }
            }
        }
        assertThat(matchedPixels).isLessThan(foregroundPixels);
    }

    private static void assertSurfaceRowHasNoColourPixels(
            IndexedCanvas actual, int x, int y, int widthChars, int colour) {
        for (int dy = 0; dy < 8; dy++) {
            for (int dx = 0; dx < widthChars * 6; dx++) {
                assertThat(actual.pixelAt(x + dx, y + dy))
                        .as("Unexpected text pixel at omitted row (%d,%d)", x + dx, y + dy)
                        .isNotEqualTo(colour);
            }
        }
    }

    private static void assertCanvasMatchesCentredModalLines(
            IndexedCanvas canvas, CharsetGlyphSheet charset, List<String> lines) {
        List<String> clamped = lines.size() > DesktopModalRenderer.MODAL_MAX_LINES
                ? lines.subList(0, DesktopModalRenderer.MODAL_MAX_LINES)
                : lines;
        int maxW = 1;
        for (String line : clamped) {
            maxW = Math.max(maxW, Math.min(DesktopModalRenderer.MODAL_LINE_MAX_CHARS, line.length()));
        }
        int height = clamped.size() * 9;
        int x0 = 160 - ((maxW * 6) / 2);
        int y0 = 124 - (height / 2);
        for (int i = 0; i < clamped.size(); i++) {
            assertSurfaceTextDrawn(canvas, charset, x0, y0 + 1 + (i * 9), maxW, clamped.get(i), 0xF9);
        }
    }

    private static final class BlockingNoOpAudioDevice implements AudioDevice {
        @Override
        public boolean isMono() {
            return false;
        }

        @Override
        public void writeSamples(short[] samples, int offset, int numSamples) {
            try {
                Thread.sleep(60_000L);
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

    private static void completeHireAcceptance(DesktopApplication app) {
        for (int i = 0;
                i < app.uiState().hireAcceptanceFrames() && app.uiState().isHireAcceptancePending();
                i++) {
            app.stepAnimationFrameForTesting();
        }
    }

    private static void loadZeroBuilderExperienceSave(
            PlaySession session, FileSaveStorage storage, DefinitionCatalogue catalogue, String builderCandidateId) {
        if (session.projection().activeScreen() != NavigationScreen.COMMAND_ROOM) {
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToCommandRoom()))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
        }
        assertThat(session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenCampaignDisk()))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.RequestSave(1, "zero-xp-builder")))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        CampaignSnapshot base =
                ((SaveStorage.LoadResult.Loaded) storage.read(new SaveSlot.ManualSlot(1), catalogue)).snapshot();
        RetainedEconomyState eco = base.strategic().economy();
        RetainedEconomyState.PersonnelSnapshot emptyPersonnel = RetainedEconomyState.PersonnelSnapshot.empty();
        var zeroExpPersonnel = new RetainedEconomyState.PersonnelSnapshot(
                Map.of(StaffRole.BUILDER, builderCandidateId),
                emptyPersonnel.currentExperience(),
                emptyPersonnel.currentSkills(),
                List.of(),
                Optional.empty(),
                0);
        RetainedEconomyState patchedEco = eco.toBuilder()
                .starterTasks(List.of())
                .treasuryCarry(eco.treasuryCarry())
                .remoteOres(eco.remoteOres())
                .storageAlertState(eco.storageAlertState())
                .colonyDetails(eco.colonyDetails())
                .personnel(zeroExpPersonnel)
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
                .storyClocks(eco.storyClocks())
                .interaction(eco.interaction())
                .selectedStarMapSystemId(eco.selectedStarMapSystemId())
                .build();
        var patchedStrategic = new StrategicState(
                base.strategic().politics(),
                base.strategic().forces(),
                base.strategic().records(),
                patchedEco);
        var patched = new CampaignSnapshot(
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
                base.inventions(),
                base.noticeAllocatorLastSequence(),
                patchedStrategic);
        storage.write(new SaveSlot.ManualSlot(2), SaveKind.MANUAL, patched);
        assertThat(session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenCampaignDisk()))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.LoadSave(new SaveSlot.ManualSlot(2))))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
    }

    @Test
    @DisplayName(
            "Colony Surface centres on placed Command Centre, falls back to map centre, preserves scroll across Mine Control, and resets stale mode on body switch")
    void colonySurfaceCentresOnCommandCentreFallsBackToMapCentreAndPreservesAcrossMineControl(@TempDir Path savesDir) {
        var smallUi = new DesktopUiState();
        smallUi.centreSurfaceOnMap(10, 6);
        assertThat(smallUi.surfaceScrollX()).isZero();
        assertThat(smallUi.surfaceScrollY()).isZero();
        smallUi.centreSurfaceOnFootprint(1, 1, 4, 4, 10, 6);
        assertThat(smallUi.surfaceScrollX()).isZero();
        assertThat(smallUi.surfaceScrollY()).isZero();

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var storage = new FileSaveStorage(savesDir);
        var session = PlaySession.forSyntheticTesting(
                catalogue, NewGameSeedLoader.loadStandard(catalogue), ImprovementSelections.allOff(), 301L, storage);
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            enterCommandRoomAndClearSplash(session, app);

            // Baseline synthetic New Earth Command Centre is at (1, 1) -> clamps to (0, 0).
            clickScene(app, 150, 175);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);
            assertThat(app.uiState().surfaceScrollX()).isZero();
            assertThat(app.uiState().surfaceScrollY()).isZero();

            // Capture baseline snapshot from Command Room to test mid-map, edge-clamped, unplaced, and alien bodies.
            clickScene(app, 24, 16);
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenCampaignDisk()))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.RequestSave(1, "surface-centre-base")))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            CampaignSnapshot base =
                    ((SaveStorage.LoadResult.Loaded) storage.read(new SaveSlot.ManualSlot(1), catalogue)).snapshot();

            // 1. Mid-map Command Centre at (25, 22) on 48x48 -> scroll (19, 19).
            CampaignSnapshot midCc =
                    withPatchedSurfaceScenario(catalogue, base, "amnesty.p5", 25, 22, 10, false, false);
            loadPatchedSlot(session, storage, 2, midCc, NavigationScreen.COMMAND_ROOM);
            clickScene(app, 150, 175);
            assertThat(app.uiState().surfaceScrollX()).isEqualTo(19);
            assertThat(app.uiState().surfaceScrollY()).isEqualTo(19);

            // Scrolling off-centre, returning to Command Room, and re-entering re-centres to (19, 19).
            clickScene(app, 20, 145);
            assertThat(app.uiState().surfaceScrollX()).isLessThan(19);
            clickScene(app, 24, 16);
            clickScene(app, 150, 175);
            assertThat(app.uiState().surfaceScrollX()).isEqualTo(19);
            assertThat(app.uiState().surfaceScrollY()).isEqualTo(19);

            // Scrolling to (5, 7), opening Mine Control and returning preserves (5, 7) on COLONY_SURFACE.
            app.uiState().setSurfaceScroll(5, 7, 48, 48);
            app.uiState().setSurfaceShowingMine(true);
            app.renderCpuFrameForTesting();
            clickScene(app, 160, 120);
            assertThat(app.uiState().isSurfaceShowingMine()).isFalse();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);
            assertThat(app.uiState().surfaceScrollX()).isEqualTo(5);
            assertThat(app.uiState().surfaceScrollY()).isEqualTo(7);

            // Opening Campaign Disk from COLONY_SURFACE exits back to Command Room; re-entering re-centres to (19, 19).
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenCampaignDisk()))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            clickScene(app, 24, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            clickScene(app, 150, 175);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);
            assertThat(app.uiState().surfaceScrollX()).isEqualTo(19);
            assertThat(app.uiState().surfaceScrollY()).isEqualTo(19);

            // Switching selectedBodyId while ALREADY on COLONY_SURFACE in INSPECT or Mine Control resets stale
            // mode/mine overlay and centres on the new body (amnesty.p5.m1 -> map centre (17, 20)).
            app.uiState().setSurfaceMode(DesktopUiState.SurfaceMode.INSPECT);
            app.uiState().setInspectedFacilityId("stale-facility");
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.SelectBody("amnesty.p5.m1")))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.BROWSE);
            assertThat(app.uiState().isSurfaceShowingMine()).isFalse();
            assertThat(app.uiState().inspectedFacilityId()).isEmpty();
            assertThat(app.uiState().surfaceScrollX()).isEqualTo(17);
            assertThat(app.uiState().surfaceScrollY()).isEqualTo(20);

            // Switching back with surfaceShowingMine active also clears the mine view on body switch.
            app.uiState().setSurfaceShowingMine(true);
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.SelectBody("amnesty.p5")))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().isSurfaceShowingMine()).isFalse();
            assertThat(app.uiState().surfaceScrollX()).isEqualTo(19);
            assertThat(app.uiState().surfaceScrollY()).isEqualTo(19);

            // Switching to an unsurveyed alien body at exact below-threshold (amnesty.p7, infoLevel=19) with an alien
            // CC at (30, 28) falls back to map centre (17, 20) without leaking hidden coordinates.
            CampaignSnapshot alienThresholdUnsurveyed =
                    withPatchedSurfaceScenario(catalogue, base, "amnesty.p7", 30, 28, 19, true, false);
            loadPatchedSlot(session, storage, 6, alienThresholdUnsurveyed, NavigationScreen.COLONY_SURFACE);
            app.renderCpuFrameForTesting();
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.SelectBody("amnesty.p7")))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().surfaceScrollX()).isEqualTo(17);
            assertThat(app.uiState().surfaceScrollY()).isEqualTo(20);

            // 2. Surveyed alien body at exact threshold (amnesty.p7, infoLevel=20) with alien CC at (30, 28)
            // centres at (24, 25).
            CampaignSnapshot surveyedAlien =
                    withPatchedSurfaceScenario(catalogue, base, "amnesty.p7", 30, 28, 20, true, false);
            loadPatchedSlot(session, storage, 3, surveyedAlien, NavigationScreen.COMMAND_ROOM);
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.SelectBody("amnesty.p7")))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenColonySurface()))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().surfaceScrollX()).isEqualTo(24);
            assertThat(app.uiState().surfaceScrollY()).isEqualTo(25);

            // 3. Near-edge Command Centre at (45, 45) clamps to (34, 39) on 48x48.
            CampaignSnapshot edgeCc =
                    withPatchedSurfaceScenario(catalogue, base, "amnesty.p5", 45, 45, 10, false, false);
            loadPatchedSlot(session, storage, 4, edgeCc, NavigationScreen.COLONY_SURFACE);
            app.renderCpuFrameForTesting();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);
            assertThat(app.uiState().surfaceScrollX()).isEqualTo(34);
            assertThat(app.uiState().surfaceScrollY()).isEqualTo(39);

            // 4. Unplaced Command Centre (255, 255) falls back to map centre (17, 20) instead of clamping to (34, 39).
            CampaignSnapshot unplacedCc = withPatchedSurfaceScenario(
                    catalogue,
                    base,
                    "amnesty.p5",
                    SurfaceTerrain.UNPLACED_COORD,
                    SurfaceTerrain.UNPLACED_COORD,
                    10,
                    false,
                    false);
            loadPatchedSlot(session, storage, 5, unplacedCc, NavigationScreen.COLONY_SURFACE);
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().surfaceScrollX()).isEqualTo(17);
            assertThat(app.uiState().surfaceScrollY()).isEqualTo(20);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Clicking owned surface facilities updates left preview kind across INSPECT and Mine Control while DEMOLISH and alien bodies do not")
    void clickingSurfaceFacilityUpdatesLeftPreviewKindForOwnedBuildingsAndIgnoresDemolishOrAlienBodies(
            @TempDir Path savesDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var storage = new FileSaveStorage(savesDir);
        var session = PlaySession.forSyntheticTesting(
                catalogue, NewGameSeedLoader.loadStandard(catalogue), ImprovementSelections.allOff(), 302L, storage);
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            enterCommandRoomAndClearSplash(session, app);
            // Hire Builder so multiple facility kinds are selectable and preview controls are active.
            openCommanders(app);
            clickScene(app, 120, 16);
            clickScene(app, 60, 90);
            clickScene(app, 260, 16);
            completeHireAcceptance(app);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

            // Capture snapshot for later alien-body check, then place an unfinished mine at (1, 5).
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenCampaignDisk()))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.RequestSave(1, "select-kind-base")))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            CampaignSnapshot base =
                    ((SaveStorage.LoadResult.Loaded) storage.read(new SaveSlot.ManualSlot(1), catalogue)).snapshot();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

            var placeMine = session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.PlaceFacility("mine", "amnesty.p5", 1, 5, false)));
            assertThat(placeMine.status()).isEqualTo(CommandStatus.APPLIED);

            // Open Surface (Command Centre at (1, 1) -> scroll (0, 0)), set kind to nuclear-generator (2).
            clickScene(app, 150, 175);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);
            int nuclearKind = DesktopWorldTextCatalogue.facilityKindOrdinal("nuclear-generator");
            int hospitalKind = DesktopWorldTextCatalogue.facilityKindOrdinal("hospital");
            int ccKind = DesktopWorldTextCatalogue.facilityKindOrdinal("command-centre");
            int mineKind = DesktopWorldTextCatalogue.facilityKindOrdinal("mine");
            int stationKind = DesktopWorldTextCatalogue.facilityKindOrdinal("miner-station");
            app.uiState().setSelectedFacilityKind(nuclearKind);

            // 1. Click Hospital at (7, 9) -> enters INSPECT and sets selectedFacilityKind to hospital (15).
            clickScene(app, 93 + (6 * 16) + 8, 53 + (8 * 16) + 8);
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.INSPECT);
            assertThat(app.uiState().selectedFacilityKind()).isEqualTo(hospitalKind);

            // Exit INSPECT -> retains hospital (15).
            clickScene(app, 120, 100);
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.BROWSE);
            assertThat(app.uiState().selectedFacilityKind()).isEqualTo(hospitalKind);

            // 2. Click a non-origin footprint cell (4, 4) of Command Centre at (1, 1) -> enters INSPECT and sets
            // selectedFacilityKind to 1; retains 1 on exit.
            clickScene(app, 93 + (3 * 16) + 8, 53 + (3 * 16) + 8);
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.INSPECT);
            assertThat(app.uiState().selectedFacilityKind()).isEqualTo(ccKind);
            clickScene(app, 120, 100);
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.BROWSE);
            assertThat(app.uiState().selectedFacilityKind()).isEqualTo(ccKind);

            // Clicking an empty terrain tile (6, 5) in BROWSE preserves selectedFacilityKind (1).
            clickScene(app, 93 + (5 * 16) + 8, 53 + (4 * 16) + 8);
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.BROWSE);
            assertThat(app.uiState().selectedFacilityKind()).isEqualTo(ccKind);

            // Invention up at 1 is a boundary no-op; Invention down steps to nuclear-generator (2).
            clickScene(app, 5, 80);
            assertThat(app.uiState().selectedFacilityKind()).isEqualTo(ccKind);
            clickScene(app, 5, 113);
            assertThat(app.uiState().selectedFacilityKind()).isEqualTo(nuclearKind);

            // 3. Click unfinished Mine at (1, 5) -> enters INSPECT (not Mine Control) and sets selectedFacilityKind to
            // 4.
            clickScene(app, 93 + 8, 53 + (4 * 16) + 8);
            assertThat(app.uiState().isSurfaceShowingMine()).isFalse();
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.INSPECT);
            assertThat(app.uiState().selectedFacilityKind()).isEqualTo(mineKind);
            clickScene(app, 120, 100);

            // 4. Finish the Mine, reset kind to nuclear-generator (2), scroll to (1, 0), and click finished Mine
            // -> opens Mine Control, updates kind to mine (4), and preserves both kind (4) and scroll (1, 0) on exit.
            advanceUntilFinishedMines(session, 1);
            app.uiState().setSelectedFacilityKind(nuclearKind);
            app.uiState().setSurfaceScroll(1, 0, 48, 48);
            clickScene(app, 93 + ((1 - 1 - 1 + 1) * 16) + 8, 53 + (4 * 16) + 8); // col 2 of 3x3 mine at (1,5)
            assertThat(app.uiState().isSurfaceShowingMine()).isTrue();
            assertThat(app.uiState().selectedFacilityKind()).isEqualTo(mineKind);
            clickScene(app, 160, 120); // Exit Mine Control
            assertThat(app.uiState().isSurfaceShowingMine()).isFalse();
            assertThat(app.uiState().selectedFacilityKind()).isEqualTo(mineKind);
            assertThat(app.uiState().surfaceScrollX()).isEqualTo(1);
            assertThat(app.uiState().surfaceScrollY()).isZero();

            // 5. Demolish mode does NOT change selectedFacilityKind.
            app.uiState().setSurfaceScroll(0, 0, 48, 48);
            app.uiState().setSelectedFacilityKind(nuclearKind);
            clickScene(app, 65, 56); // Enter DEMOLISH
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.DEMOLISH);
            clickScene(app, 93 + 8, 53 + (8 * 16) + 8); // Demolish food-resources at (1, 9)
            assertThat(app.uiState().selectedFacilityKind()).isEqualTo(nuclearKind);
            clickScene(app, 65, 56); // Exit DEMOLISH

            // 6. Finished owned Miner Station on an outpost opens Mine Control and sets selectedFacilityKind to 25.
            CampaignSnapshot withStation =
                    withPatchedSurfaceScenario(catalogue, base, "amnesty.p5", 1, 1, 10, false, true);
            loadPatchedSlot(session, storage, 2, withStation, NavigationScreen.COLONY_SURFACE);
            app.renderCpuFrameForTesting();
            app.uiState().setSelectedFacilityKind(nuclearKind);
            // Set scroll to (10, 10) so (19, 15) is guaranteed inside the 14x9 viewport regardless of CC position.
            app.uiState().setSurfaceScroll(10, 10, 48, 48);
            clickScene(app, 93 + ((19 - 1 - 10) * 16) + 8, 53 + ((15 - 1 - 10) * 16) + 8);
            assertThat(app.uiState().isSurfaceShowingMine()).isTrue();
            assertThat(app.uiState().selectedFacilityKind()).isEqualTo(stationKind);
            clickScene(app, 160, 120);
            assertThat(app.uiState().isSurfaceShowingMine()).isFalse();
            assertThat(app.uiState().selectedFacilityKind()).isEqualTo(stationKind);

            // 7. Clicking an alien facility on a surveyed non-player body (amnesty.p7) is ignored (no INSPECT, no kind
            // change).
            CampaignSnapshot alienSurveyed =
                    withPatchedSurfaceScenario(catalogue, base, "amnesty.p7", 25, 22, 25, true, false);
            loadPatchedSlot(session, storage, 3, alienSurveyed, NavigationScreen.COMMAND_ROOM);
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.SelectBody("amnesty.p7")))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenColonySurface()))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().surfaceScrollX()).isEqualTo(19);
            assertThat(app.uiState().surfaceScrollY()).isEqualTo(19);
            app.uiState().setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal("housing"));
            clickScene(app, 93 + ((25 - 1 - 19) * 16) + 8, 53 + ((22 - 1 - 19) * 16) + 8);
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.BROWSE);
            assertThat(app.uiState().isSurfaceShowingMine()).isFalse();
            assertThat(app.uiState().selectedFacilityKind())
                    .isEqualTo(DesktopWorldTextCatalogue.facilityKindOrdinal("housing"));
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Real Floppy media centres Colony Surface on Command Centre and redraws left preview panel when clicking a building")
    void realMediaColonySurfaceCentresOnCommandCentreAndUpdatesPreviewPanelOnBuildingClick(@TempDir Path tempDir) {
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
            enterCommandRoomAndClearSplash(session, app);
            clickScene(app, 150, 175);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);

            var active = (CampaignView.Active) session.projection().campaign();
            var cc = active.economy().facilities().stream()
                    .filter(f -> "amnesty.p5".equals(f.bodyId()) && "command-centre".equals(f.typeId()))
                    .findFirst()
                    .orElseThrow();
            int scrollX = app.uiState().surfaceScrollX();
            int scrollY = app.uiState().surfaceScrollY();
            assertThat(cc.column()).isBetween(scrollX + 1, scrollX + 14);
            assertThat(cc.row()).isBetween(scrollY + 1, scrollY + 9);

            var housing = active.economy().facilities().stream()
                    .filter(f -> "amnesty.p5".equals(f.bodyId())
                            && "housing".equals(f.typeId())
                            && f.column() >= scrollX + 1
                            && f.column() <= scrollX + 14
                            && f.row() >= scrollY + 1
                            && f.row() <= scrollY + 9)
                    .findFirst()
                    .orElseThrow();
            app.renderCpuFrameForTesting();
            int kindBefore = app.uiState().selectedFacilityKind();
            assertThat(kindBefore).isNotEqualTo(DesktopWorldTextCatalogue.facilityKindOrdinal("housing"));

            app.audioController().clearSfxHistoryForTesting();
            clickScene(
                    app,
                    93 + ((housing.column() - 1 - scrollX) * 16) + 8,
                    53 + ((housing.row() - 1 - scrollY) * 16) + 8);
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.INSPECT);
            assertThat(app.uiState().selectedFacilityKind())
                    .isEqualTo(DesktopWorldTextCatalogue.facilityKindOrdinal("housing"));
            assertThat(app.audioController().sfxHistoryForTesting()).containsExactly("x");

            app.renderCpuFrameForTesting();
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);
            IndexedCanvas canvas = app.presenter().canvas();
            assertSurfaceLabelDrawn(canvas, charset, "Housing");

            clickScene(app, 120, 100);
            assertThat(app.uiState().surfaceMode()).isEqualTo(DesktopUiState.SurfaceMode.BROWSE);
            app.renderCpuFrameForTesting();
            assertSurfaceLabelDrawn(canvas, charset, "Housing");
        } finally {
            app.dispose();
        }
    }

    private static void assertSurfaceLabelDrawn(IndexedCanvas canvas, CharsetGlyphSheet charset, String text) {
        IndexedCanvas expected = new IndexedCanvas();
        expected.clear(0x40);
        CharsetBlitter.drawText6x8(expected, charset, 3, 130, 14, text, 0xF9);
        for (int dy = 0; dy < 8; dy++) {
            for (int dx = 0; dx < 84; dx++) {
                assertThat(canvas.pixelAt(3 + dx, 130 + dy)).isEqualTo(expected.pixelAt(3 + dx, 130 + dy));
            }
        }
    }

    private static CampaignSnapshot withPatchedSurfaceScenario(
            DefinitionCatalogue catalogue,
            CampaignSnapshot base,
            String targetBodyId,
            int ccColumn,
            int ccRow,
            int targetInfoLevel,
            boolean addAlienCc,
            boolean addFinishedStationAt19_15) {
        var targetBodyRef = base.universe().bodies().stream()
                .filter(b -> targetBodyId.equals(b.body().toBodyId().value()))
                .findFirst()
                .orElseThrow()
                .body();

        var patchedBodies = new ArrayList<CampaignSnapshot.BodyKnowledge>(
                base.universe().bodies().size());
        for (var bk : base.universe().bodies()) {
            if (targetBodyId.equals(bk.body().toBodyId().value())) {
                patchedBodies.add(
                        new CampaignSnapshot.BodyKnowledge(bk.body(), true, targetInfoLevel, bk.miningReady()));
            } else {
                patchedBodies.add(bk);
            }
        }
        var patchedPlanets = new LinkedHashMap<>(base.universe().planets());
        var parentPlanet = targetBodyRef.parentRef().orElseGet(() -> {
            for (var p : patchedPlanets.keySet()) {
                if (p.toBodyId().value().equals(targetBodyId)) {
                    return p;
                }
            }
            throw new IllegalStateException("Expected planet ref for " + targetBodyId);
        });
        patchedPlanets.put(parentPlanet, PlanetKnowledge.EXPLORED);
        var patchedUniverse = new CampaignSnapshot.UniverseKnowledge(
                base.universe().names(), base.universe().systems(), patchedPlanets, patchedBodies);

        var patchedFacilities = new ArrayList<CampaignSnapshot.FacilityEntry>();
        CampaignSnapshot.FacilityEntry ccTemplate = null;
        long maxSeq = base.facilityAllocatorLastSequence();
        for (var entry : base.facilities()) {
            maxSeq = Math.max(maxSeq, entry.sequence());
            if ("command-centre".equals(entry.installation().type().value())
                    && "amnesty.p5"
                            .equals(entry.installation()
                                    .site()
                                    .body()
                                    .toBodyId()
                                    .value())) {
                ccTemplate = entry;
                if (!addAlienCc && "amnesty.p5".equals(targetBodyId)) {
                    var inst = entry.installation();
                    patchedFacilities.add(new CampaignSnapshot.FacilityEntry(
                            entry.sequence(),
                            new FacilityInstallation(
                                    inst.type(),
                                    new FacilityInstallation.Site(inst.site().body(), ccColumn, ccRow),
                                    inst.work(),
                                    inst.operation())));
                    continue;
                }
            }
            patchedFacilities.add(entry);
        }
        if (addAlienCc && ccTemplate != null) {
            var inst = ccTemplate.installation();
            maxSeq++;
            patchedFacilities.add(new CampaignSnapshot.FacilityEntry(
                    maxSeq,
                    new FacilityInstallation(
                            inst.type(),
                            new FacilityInstallation.Site(targetBodyRef, ccColumn, ccRow),
                            inst.work(),
                            inst.operation())));
        }
        if (addFinishedStationAt19_15) {
            var stationTypeId = catalogue.facilityTypes().stream()
                    .filter(f -> "miner-station".equals(f.id().value()))
                    .findFirst()
                    .orElseThrow()
                    .id();
            maxSeq++;
            patchedFacilities.add(new CampaignSnapshot.FacilityEntry(
                    maxSeq,
                    new FacilityInstallation(
                            stationTypeId,
                            new FacilityInstallation.Site(targetBodyRef, 19, 15),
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
                patchedUniverse,
                patchedFacilities,
                maxSeq,
                base.inventions(),
                base.noticeAllocatorLastSequence(),
                base.strategic());
    }

    private static void loadPatchedSlot(
            PlaySession session,
            FileSaveStorage storage,
            int slot,
            CampaignSnapshot snapshot,
            NavigationScreen targetScreen) {
        OpportunityGate.Context targetContext =
                (targetScreen == NavigationScreen.CAMPAIGN_DISK || targetScreen == NavigationScreen.ALIEN_TALK)
                        ? OpportunityGate.Context.DISK
                        : OpportunityGate.Context.RUNNING;
        CampaignSnapshot withScreen = new CampaignSnapshot(
                snapshot.campaignId(),
                snapshot.capturedRevision(),
                snapshot.heroId(),
                snapshot.improvements(),
                snapshot.ruleSetId(),
                snapshot.ruleSetRevision(),
                snapshot.catalogueSetId(),
                snapshot.catalogueFingerprint(),
                snapshot.date(),
                snapshot.opportunityCounter(),
                snapshot.continuation(),
                snapshot.admittedPhase(),
                targetContext,
                targetScreen.name(),
                snapshot.credits(),
                snapshot.homeOres(),
                snapshot.productionRate(),
                snapshot.storyGrade(),
                snapshot.sampledDeadline(),
                snapshot.elapsedHours(),
                snapshot.universe(),
                snapshot.facilities(),
                snapshot.facilityAllocatorLastSequence(),
                snapshot.inventions(),
                snapshot.noticeAllocatorLastSequence(),
                snapshot.strategic());
        assertThat(storage.write(new SaveSlot.ManualSlot(slot), SaveKind.MANUAL, withScreen))
                .isInstanceOf(SaveStorage.WriteResult.Written.class);
        if (session.projection().activeScreen() != NavigationScreen.CAMPAIGN_DISK) {
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenCampaignDisk()))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
        }
        assertThat(session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.LoadSave(new SaveSlot.ManualSlot(slot))))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(session.projection().activeScreen()).isEqualTo(targetScreen);
    }
}
