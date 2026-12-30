package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.badlogic.gdx.Input;
import com.badlogic.gdx.audio.AudioDevice;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.platform.NativeDirectoryChooser;
import org.openreunion.i18n.TextCatalogue;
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
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.PicMask;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.HeroId;
import org.openreunion.model.MainComputerMode;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.OreKind;
import org.openreunion.model.SpaceUnitType;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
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
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.LocalForceView;
import org.openreunion.session.projection.MainComputerView.MainComputerRowKind;
import org.openreunion.session.projection.MainComputerView.MainComputerRowView;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.testing.bundled.BundledCampaignFixtures;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

class WarPrepDesktopUiTest {
    private static final int COCKPIT_VIEWPORT_TOP_Y = 49;
    private static final long LOAD_SEED = 2_901L;

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "Main Computer [74] entry, [75..77] tabs, COLINFO.PIC rendering, two-row moons, scrollbar drag, and 1x14 keyboard focus hold across Floppy and CD")
    void mainComputerFiltersScrollFocusAndMoonsAcrossEditions(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = desktopPrefs(mediaDir);
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = createWarSession(catalogue, prefs, storage, 901L);
        var app = newEntryApp(session, prefs, prefStore);
        try {
            enterCommandRoom(app, session);
            revealAmnestyCatalogueViaSave(session, storage, catalogue);

            // Command Room Page 2 slot 3 is [74] MAIN_COMPUTER.
            clickScene(app, 295, 16);
            assertThat(app.uiState().toolbarPage()).isEqualTo(1);
            clickScene(app, 120, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.MAIN_COMPUTER);

            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            IndexedCanvas canvas = app.presenter().canvas();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);
            IndexedPicture colinfo = app.mediaRoles().readIndexedPicture(admitted, UiScreenPictureAsset.COLINFO);

            app.renderCpuFrameForTesting();
            assertThat(active(session).economy().mainComputer().mode()).isEqualTo(MainComputerMode.OWNED);
            assertPictureRegionMatches(canvas, colinfo, 0, 0, 300, 8, 0, 49, 0x40);
            assertThat(active(session).economy().mainComputer().rows())
                    .anySatisfy(row -> assertThat(row.bodyId()).isEqualTo("amnesty.p5"));

            // Switch to [76] USEFUL_PLANETS to verify > 15 rows, two-row moon entries, scrollbar drag & 1x14 focus.
            clickScene(app, 120, 16);
            app.renderCpuFrameForTesting();
            assertThat(active(session).economy().mainComputer().mode()).isEqualTo(MainComputerMode.USEFUL);
            assertThat(active(session).economy().mainComputer().rows().size()).isGreaterThan(15);
            assertThat(active(session).economy().mainComputer().rows()).anySatisfy(row -> {
                assertThat(row.bodyId()).isEqualTo("amnesty.p5.m1");
                assertThat(row.moon()).isTrue();
            });
            MainComputerRowView firstRow =
                    active(session).economy().mainComputer().rows().getFirst();
            TextCatalogue textCatalogue = app.uiState().textCatalogue();
            String firstPrefix = textCatalogue.format(firstRow.prefix());
            String firstBodyName = textCatalogue.format(firstRow.bodyName());
            if (!firstPrefix.isEmpty()) {
                assertTextDrawn(canvas, charset, 10, 57, firstPrefix.length(), firstPrefix, 0xFC);
            }
            int firstX = (firstPrefix.length() * 6) + 10;
            int firstMaxChars = Math.max(0, (0x133 - firstX) / 6);
            String firstExpected = firstBodyName.substring(0, Math.min(firstMaxChars, firstBodyName.length()));
            assertTextDrawn(canvas, charset, firstX, 57, firstMaxChars, firstExpected, 0xF9);

            int moonRowIndex = -1;
            List<MainComputerRowView> allRows =
                    active(session).economy().mainComputer().rows();
            assertThat(allRows).anySatisfy(row -> assertThat(row.bodyId()).isEqualTo("amnesty.p5.m1"));
            for (int i = 0; i < Math.min(15, allRows.size()); i++) {
                if (allRows.get(i).moon()) {
                    moonRowIndex = i;
                    break;
                }
            }
            assertThat(moonRowIndex).isGreaterThan(0);
            MainComputerRowView moonRow = allRows.get(moonRowIndex);
            String moonPrefix = textCatalogue.format(moonRow.prefix());
            String moonBodyName = textCatalogue.format(moonRow.bodyName());
            int moonX = (moonPrefix.length() * 6) + 10;
            int moonY = ((moonRowIndex + 1) * 9) + 48;
            int moonMaxChars = Math.max(0, (0x133 - moonX) / 6);
            String moonExpected = moonBodyName.substring(0, Math.min(moonMaxChars, moonBodyName.length()));
            assertTextDrawn(canvas, charset, moonX, moonY, moonMaxChars, moonExpected, 0xF9);

            // Switch filter tabs [77] ALIEN_PLANETS and [75] YOUR_PLANETS, then back to [76] USEFUL_PLANETS.
            clickScene(app, 168, 16);
            assertThat(active(session).economy().mainComputer().mode()).isEqualTo(MainComputerMode.ALIEN);

            clickScene(app, 72, 16);
            assertThat(active(session).economy().mainComputer().mode()).isEqualTo(MainComputerMode.OWNED);
            assertThat(active(session).economy().mainComputer().rows())
                    .allSatisfy(r -> assertThat(r.kind())
                            .isIn(MainComputerRowKind.OWNED_COLONY, MainComputerRowKind.OWNED_MINER_STATION));

            clickScene(app, 120, 16);
            app.renderCpuFrameForTesting();

            // Test scrollbar drag & 1x14 keyboard focus grid on USEFUL (> 15 rows).
            int rowCount = active(session).economy().mainComputer().rows().size();
            assertThat(rowCount).isGreaterThan(15);
            dragScene(app, 314, 65, 314, 185);
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().mainComputerTopIndex()).isPositive();

            app.processKeyDown(Input.Keys.HOME, false);
            for (int step = 0; step < 6; step++) {
                app.processKeyDown(Input.Keys.TAB, false);
                if (app.uiState().pointerSceneX() == 314) {
                    break;
                }
            }
            assertThat(app.uiState().pointerSceneX()).isEqualTo(314);
            assertThat(app.uiState().pointerSceneY()).isEqualTo(62);
            int topBeforeDown = app.uiState().mainComputerTopIndex();
            app.processKeyDown(Input.Keys.DOWN, false);
            assertThat(app.uiState().pointerSceneY()).isEqualTo(62);
            assertThat(app.uiState().mainComputerTopIndex()).isGreaterThan(topBeforeDown);
            app.processKeyDown(Input.Keys.TAB, false);
            assertThat(app.uiState().pointerSceneY()).isEqualTo(125);
            app.processKeyDown(Input.Keys.TAB, false);
            assertThat(app.uiState().pointerSceneY()).isEqualTo(187);
            app.processKeyDown(Input.Keys.ENTER, false);
            assertThat(app.uiState().mainComputerTopIndex()).isPositive();
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "Destination Picker enforces hyperdrive and pilot range refusals with hiba SFX, hotspot 19 jumps to Phoenix with hiper SFX, and renders Phoenix system labels across Floppy and CD")
    void interstellarPickerRefusalsJumpHiperSfxAndSystemLabelAcrossEditions(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = desktopPrefs(mediaDir);
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = createWarSession(catalogue, prefs, storage, 902L);
        var app = newEntryApp(session, prefs, prefStore);
        try {
            enterCommandRoom(app, session);
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            IndexedCanvas canvas = app.presenter().canvas();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);

            // Phase 1: Army group WITHOUT Destroyer -> Phoenix tab shows missing-hyperdrive modal + "hiba".
            armInterstellarSave(session, storage, catalogue, false, "bruce-jordan", false);
            assertThat(dispatch(session, new GameCommand.OpenShipInfo()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenFleetControl()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenDestinationPicker())
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);

            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, 280, 76); // Phoenix system tab (k=1 -> y=68..86)
            assertThat(app.audioController().sfxHistoryForTesting()).contains("hiba");
            assertThat(app.uiState().localModal()).isNotNull();
            assertThat(app.uiState().localModal().lines()).containsExactly("This group lacks a hyperdrive.");
            app.renderCpuFrameForTesting();
            assertNoticeModalDrawn(canvas, charset, app.uiState().localModal().lines());
            clickScene(app, 160, 120);
            assertThat(app.uiState().localModal()).isNull();

            // Exit DESTINATION_PICKER via [57] ABORT (Slot 1) before reloading Phase 2 snapshot.
            clickScene(app, 20, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.FLEET_CONTROL);

            // Phase 2: Army group WITH Destroyer, Pilot grade 1 (bruce-jordan) -> Pilot range modal + "hiba".
            armInterstellarSave(session, storage, catalogue, true, "bruce-jordan", false);
            assertThat(dispatch(session, new GameCommand.OpenShipInfo()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenFleetControl()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenDestinationPicker())
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);

            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, 280, 76);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("hiba");
            assertThat(app.uiState().localModal()).isNotNull();
            assertThat(app.uiState().localModal().lines())
                    .containsExactly("Destination exceeds your pilot's", "navigation range.");
            clickScene(app, 160, 120);

            // Phase 3: Pilot grade 2 (jack-benson) selects Phoenix tab -> Hotspot 19 jumps with "moveship" & "hiper".
            assertThat(dispatch(session, new GameCommand.HireCandidate("jack-benson"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, 280, 76);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("x");
            assertThat(app.uiState().survey().starMapSystemId()).isEqualTo("phoenix");

            hoverScene(app, 160, 120);
            assertThat(app.uiState().hoverCaption()).isEqualTo("Phoenix");
            assertThat(app.uiState().cursorId()).isEqualTo(5);

            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, 160, 120);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("moveship");
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.FLEET_CONTROL);
            PlayerFleetView transitFleet =
                    active(session).economy().fleets().playerFleets().getFirst();
            assertThat(transitFleet.systemStarTarget()).isTrue();
            assertThat(transitFleet.targetSystemId()).isEqualTo("phoenix");

            // A star destination has a full system row and no planet.
            assertThat(dispatch(session, new GameCommand.OpenShipInfo()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            assertTextDrawn(canvas, charset, 202, 70, 12, "Destination:", 0xF9);
            assertTextDrawn(canvas, charset, 202, 79, 19, "System: Phoenix", 0xF9);

            assertThat(dispatch(session, new GameCommand.OpenGroupComposition(false))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();
            assertTextDrawn(canvas, charset, 12, 67, 49, "In transit to Phoenix system", 0xF9);

            // Return to FLEET_CONTROL: Move on a SystemStar fleet opens Destination Picker on its targetSystemId.
            assertThat(dispatch(session, new GameCommand.OpenFleetControl()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            clickScene(app, 160, 165);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.DESTINATION_PICKER);
            assertThat(app.uiState().survey().starMapSystemId()).isEqualTo("phoenix");
            assertThat(app.uiState().survey().starMapZoomedBodyId()).isEmpty();
            clickScene(app, 20, 16); // [57] ABORT back to FLEET_CONTROL
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.FLEET_CONTROL);

            // Step hours until jump executes -> plays "hiper" once at leg1 -> 0 (not again on jump 1 -> 0).
            app.audioController().clearSfxHistoryForTesting();
            int hiperPlays = 0;
            boolean sawHiperOnJump1To0 = false;
            boolean exploredPhoenix = false;
            for (int h = 0; h < 200; h++) {
                if (session.projection().activeScreen() == NavigationScreen.ALIEN_SCENE) {
                    app.dispatchFromUi(new GameCommand.DismissAlienScene());
                }
                if (!(active(session).pendingNotice() instanceof PendingNoticeView.None)) {
                    String nid = noticeId(active(session).pendingNotice());
                    dispatch(session, new GameCommand.AcknowledgeNotice(nid));
                    if (session.projection().activeScreen() != NavigationScreen.FLEET_CONTROL) {
                        dispatch(session, new GameCommand.OpenShipInfo());
                        dispatch(session, new GameCommand.OpenFleetControl());
                    }
                }
                PlayerFleetView beforeHourFleet =
                        active(session).economy().fleets().playerFleets().getFirst();
                boolean jumpWas1To0 = beforeHourFleet.leg1Work() == 0 && beforeHourFleet.jumpWork() == 1;
                if (active(session)
                                .economy()
                                .starMap()
                                .systemKnowledge()
                                .getOrDefault("phoenix", SystemKnowledge.HIDDEN)
                        == SystemKnowledge.EXPLORED) {
                    exploredPhoenix = true;
                    break;
                }
                app.audioController().clearSfxHistoryForTesting();
                dispatch(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
                dispatch(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
                app.renderCpuFrameForTesting();
                if (app.audioController().sfxHistoryForTesting().contains("hiper")) {
                    hiperPlays++;
                    if (jumpWas1To0) {
                        sawHiperOnJump1To0 = true;
                    }
                }
            }
            assertThat(hiperPlays).isEqualTo(1);
            assertThat(sawHiperOnJump1To0).isFalse();
            assertThat(exploredPhoenix).isTrue();

            // Negative "hiper" gates: suppressed on SHIP_INFO and when viewing an unselected fleet on FLEET_CONTROL.
            for (int clear = 0; clear < 10; clear++) {
                if (session.projection().activeScreen() == NavigationScreen.ALIEN_SCENE) {
                    app.dispatchFromUi(new GameCommand.DismissAlienScene());
                } else if (!(active(session).pendingNotice() instanceof PendingNoticeView.None)) {
                    dispatch(
                            session,
                            new GameCommand.AcknowledgeNotice(
                                    noticeId(active(session).pendingNotice())));
                } else {
                    break;
                }
            }
            if (session.projection().activeScreen() != NavigationScreen.COMMAND_ROOM) {
                dispatch(session, new GameCommand.ReturnToCommandRoom());
            }
            BundledCampaignFixtures.mutateAndReloadSlot1(
                    session,
                    storage,
                    catalogue,
                    "hiper-neg",
                    fx -> fx.clearPlayerFleets()
                            .upsertFleetToSystem(
                                    "1",
                                    "Jump 1",
                                    FleetKind.ARMY,
                                    FleetStatus.APPROACHING_JUMP,
                                    "phoenix",
                                    1,
                                    5,
                                    20,
                                    Map.of(UnitClass.DESTROYER, 2))
                            .upsertArmyFleet(
                                    "2", "Stay 2", FleetStatus.ORBITING, "amnesty.p5", 0, Map.of(UnitClass.HUNTER, 2))
                            .unlockAllFleetAccess(2L, "1")
                            .appointRole(StaffRole.PILOT, "jack-benson", 20)
                            .editStoryClocks(
                                    sc -> sc.toBuilder().firstJumpSeen(true).build()));
            assertThat(dispatch(session, new GameCommand.OpenShipInfo()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.audioController().clearSfxHistoryForTesting();
            advanceOneHourStopAtNotice(session);
            app.renderCpuFrameForTesting();
            assertThat(app.audioController().sfxHistoryForTesting()).doesNotContain("hiper");

            assertThat(dispatch(session, new GameCommand.OpenCampaignDisk()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenShipInfo()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.SelectFleetGroup("2")).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenFleetControl()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.audioController().clearSfxHistoryForTesting();
            advanceOneHourStopAtNotice(session);
            app.renderCpuFrameForTesting();
            assertThat(app.audioController().sfxHistoryForTesting()).doesNotContain("hiper");
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "COLONY_SURFACE [66] Planet Forces hides prev/next arrows and fits Status 7 ground slots on founded colonies across Floppy and CD")
    void planetForcesModeHidesArrowsAndFitsStatus7OnFoundedColonyAcrossEditions(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = desktopPrefs(mediaDir);
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = createWarSession(catalogue, prefs, storage, 903L);
        var app = newEntryApp(session, prefs, prefStore);
        try {
            enterCommandRoom(app, session);
            armInterstellarSave(session, storage, catalogue, false, "bruce-jordan", true);

            // Open Colony Surface on Earth (amnesty.p5) and click [66] PLANET_FORCES at slot 5 (216, 16).
            assertThat(dispatch(session, new GameCommand.OpenColonySurface()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            clickScene(app, 216, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUP_COMPOSITION);
            assertThat(active(session).economy().fleets().activeListMode()).isEqualTo(FleetListMode.LOCAL);

            // Prev/Next group arrows (logicalId 2 & 3) must be absent in planet-force composition mode.
            var hotspots = DesktopInputRouter.activeScreenHotspots(app, session.projection(), app.uiState());
            assertThat(hotspots).noneMatch(h -> h.logicalId() == 2 || h.logicalId() == 3);
            hoverScene(app, 14, 58);
            assertThat(app.uiState().hoverCaption()).isEmpty();
            hoverScene(app, 135, 58);
            assertThat(app.uiState().hoverCaption()).isEmpty();

            // Switch to Ground category (3) via Page Down hotspot 6 (305, 138).
            clickScene(app, 305, 138);
            assertThat(app.uiState().fleet().compositionCategory()).isEqualTo(FleetEquipmentCategory.GROUND_UNITS);

            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            IndexedCanvas canvas = app.presenter().canvas();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);
            app.renderCpuFrameForTesting();

            // Status 7 slot fitting: add Trooper (row 0, id=8 at 118,112) and mount Laser Cannon (col 0, id=13 at
            // 159,112).
            LocalForceView beforeForce = active(session).localForces().getFirst();
            int trooperBefore = beforeForce.units().getOrDefault(UnitClass.TROOPER, 0);
            clickScene(app, 118, 112);
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            LocalForceView afterUnit = active(session).localForces().getFirst();
            int trooperAfter = afterUnit.units().getOrDefault(UnitClass.TROOPER, 0);
            assertThat(trooperAfter).isEqualTo(trooperBefore + 1);
            assertTextDrawn(canvas, charset, 109, 109, 3, String.format(Locale.ROOT, "%3d", trooperAfter), 0xFC);

            clickScene(app, 159, 112);
            app.renderCpuFrameForTesting();
            assertThat(active(session)
                            .localForces()
                            .getFirst()
                            .weapons()
                            .getOrDefault(UnitClass.TROOPER, List.of())
                            .getFirst())
                    .isEqualTo(1);
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "Kall Talk 5 renders SZEK4/ALIEN4/KERDES5/VALASZ5, zoomed STAR_MAP [55]/[71] handles attack/hiba refusals, and SPACE_COMBAT renders WAR assets and Retreat notice across Floppy and CD")
    void kallTalk5ZoomedCombatButtonsAndSpaceCombatRetreatAcrossEditions(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = desktopPrefs(mediaDir);
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = createWarSession(catalogue, prefs, storage, 904L);
        var app = newEntryApp(session, prefs, prefStore);
        try {
            enterCommandRoom(app, session);
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            IndexedCanvas canvas = app.presenter().canvas();
            CharsetGlyphSheet charset = app.mediaRoles().readCharsetSheet(admitted);

            // 1. Arm Kall contact + Jade Morgrul encounter scenario (without Fighter first to test [55] refusal).
            armKallAndCombatSave(session, storage, catalogue, false);
            advanceOneHourStopAtNotice(session);
            if (active(session).pendingNotice() instanceof PendingNoticeView.FirstContact fc) {
                assertThat(fc.factionId()).isEqualTo("kall");
                app.renderCpuFrameForTesting();
                clickScene(app, 160, 120);
            }
            assertThat(active(session).pendingNotice()).isInstanceOf(PendingNoticeView.StoryMessageLine.class);
            var line15 = (PendingNoticeView.StoryMessageLine) active(session).pendingNotice();
            assertThat(line15.lineNumber()).isEqualTo(15);
            app.renderCpuFrameForTesting();

            clickScene(app, 160, 120); // Dismiss line 15 -> Talk 5
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
            assertThat(active(session).economy().diplomacy().interaction())
                    .isEqualTo(new ActiveInteractionView.AlienTalk(5, 1, List.of(1), false, 0, 0));

            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            assertThat(app.audioController().activeMusicPath()).isEqualTo("ANIM/TALK.SPD");
            assertPictureRegionMatches(
                    canvas,
                    app.mediaRoles().readIndexedPicture(admitted, DiplomacyScenePictureAsset.SZEK4),
                    1,
                    1,
                    106,
                    80,
                    115,
                    50,
                    0x40);
            assertPictureRegionMatches(
                    canvas,
                    app.mediaRoles().readIndexedPicture(admitted, AlienPictureAsset.portrait(4)),
                    2,
                    1,
                    95,
                    149,
                    224,
                    50,
                    0xB0);

            // Drive Talk 5 gift path via UI clicks (q1 -> q2 -> q4 -> exits to COMMAND_ROOM).
            clickTalkOption(app, session, 1);
            app.renderCpuFrameForTesting();
            clickScene(app, 80, 160);
            clickScene(app, 80, 160);
            clickTalkOption(app, session, 2);
            app.renderCpuFrameForTesting();
            clickScene(app, 80, 160);
            clickScene(app, 80, 160);
            clickTalkOption(app, session, 4);
            app.renderCpuFrameForTesting();
            clickScene(app, 80, 160);
            clickScene(app, 80, 160);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

            // 2. Open zoomed STAR_MAP on Jade ("amnesty.p7"): test [71] & [55] refusal modals ("hiba" SFX).
            assertThat(dispatch(session, new GameCommand.OpenStarMap()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.uiState().survey().setStarMapSystemId("amnesty");
            app.uiState().survey().setStarMapZoomedBodyId("amnesty.p7");
            app.uiState().survey().setStarMapSelectedFleetIdx(1); // Player Trade/Ground fleet
            app.renderCpuFrameForTesting();

            int groundSlot = toolbarSlotForCommand(app, ToolbarCommand.GROUND_WAR);
            assertThat(groundSlot).isPositive();
            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, ((groundSlot - 1) * 48) + 20, 16);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("hiba");
            assertThat(app.uiState().localModal()).isNotNull();
            assertThat(app.uiState().localModal().key()).isEqualTo("combat:ground");
            clickScene(app, 160, 120);

            // Select Morgrul orbital tab (row 2 col 1 = slot 3, because foreign races start on an odd slot -> (273,
            // 74)), click [55] w/o Fighter.
            clickScene(app, 273, 74);
            assertThat(app.uiState().survey().starMapSelectedFleetIdx()).isEqualTo(3);
            app.renderCpuFrameForTesting();
            int attackSlot = toolbarSlotForCommand(app, ToolbarCommand.ATTACK);
            assertThat(attackSlot).isPositive();
            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, ((attackSlot - 1) * 48) + 20, 16);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("hiba");
            assertThat(app.uiState().localModal()).isNotNull();
            assertThat(app.uiState().localModal().key()).isEqualTo("combat:attack");
            clickScene(app, 160, 120);

            // 3. Hire Fighter kyle-douglas, re-click [55] -> plays "attack" SFX and enters SPACE_COMBAT!
            assertThat(dispatch(session, new GameCommand.HireCandidate("kyle-douglas"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, ((attackSlot - 1) * 48) + 20, 16);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("attack");
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT);

            // 4. Verify Descriptor 29 rendering (SPWAR, left radar wedge SPHATTER/SPANTS, SPFACE<grade>),
            // ANIM/SPACE.SPD,
            // paused clock.
            hoverScene(app, 260, 40);
            assertThat(app.uiState().hoverCaption()).isEmpty();
            assertThat(DesktopInputRouter.isClockLiveScreen(session.projection(), app.uiState()))
                    .isFalse();
            app.renderCpuFrameForTesting();
            assertThat(app.audioController().activeMusicPath()).isEqualTo("ANIM/SPACE.SPD");

            IndexedPicture spwar = app.mediaRoles().readIndexedPicture(admitted, CombatPictureAsset.SPWAR);
            IndexedPicture sphatter = app.mediaRoles().readIndexedPicture(admitted, CombatPictureAsset.SPHATTER);
            IndexedPicture splost = app.mediaRoles().readIndexedPicture(admitted, CombatPictureAsset.SPLOST);
            int grade = Math.clamp(
                    active(session).economy().spaceCombat().pendingEncounter().fighterGrade(), 0, 3);
            IndexedPicture spface = app.mediaRoles().readIndexedPicture(admitted, CombatPictureAsset.spaceFace(grade));
            assertPictureRegionMatches(canvas, spwar, 0, 0, 14, 151, 0, 49, 0x40);
            assertPictureRegionMatches(canvas, spwar, 160, 0, 40, 40, 160, 49, 0x40);
            assertPictureKeyedMatches(canvas, spface, 0, 0, 80, 56, 42, 144, 0x40, 0x40);
            int shipMatchCount = 0;
            for (var ship :
                    active(session).economy().spaceCombat().pendingEncounter().ships()) {
                int px = ship.x() + (ship.unitType() == SpaceUnitType.HUNTER ? 0 : 1);
                int py = ship.y() + 40;
                if (py >= 59 && py < 144 && px >= 15 && px <= 143) {
                    if (canvas.pixelAt(px, py) != ((sphatter.indexAt(px, py - 40) + 0x40) & 0xFF)) {
                        shipMatchCount++;
                    }
                }
            }
            assertThat(shipMatchCount).isPositive();

            int hoursPaused = active(session).elapsedHours();
            app.processKeyDown(Input.Keys.H, false);
            assertThat(active(session).elapsedHours()).isEqualTo(hoursPaused);

            // 5. Click [62] RETREAT -> plays "retreat" SFX, enters Descriptor 30 SPACE_COMBAT_RESULT (WAR/SPLOST.PIC).
            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, 20, 16);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("retreat");
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
            var retreatResult = active(session).economy().spaceCombat().result();
            assertThat(retreatResult.retreated()).isTrue();
            assertThat(retreatResult.playerWon()).isFalse();
            hoverScene(app, 0, 199);
            app.renderCpuFrameForTesting();
            assertPictureRegionMatches(canvas, splost, 0, 0, 60, 40, 0, 49, 0x40);
            assertTextDrawn(
                    canvas,
                    charset,
                    0x57,
                    9 + 0x4F,
                    4,
                    String.format(
                            Locale.ROOT, "%4d", retreatResult.playerLosses().getFirst()),
                    0xF9);
            assertTextDrawn(
                    canvas,
                    charset,
                    0x57,
                    9 + 0x86,
                    4,
                    String.format(
                            Locale.ROOT, "%4d", retreatResult.hostileLosses().getFirst()),
                    0xF9);

            // Click [65] END BATTLE -> plays "endbattl" SFX and settles cleanly to zoomed battle planet on STAR_MAP.
            app.uiState().survey().setStarMapSelectedFleetIdx(1);
            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, 20, 16);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("endbattl");
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
            assertThat(app.uiState().survey().starMapZoomedBodyId()).isEqualTo("amnesty.p7");
            assertThat(app.uiState().survey().starMapSelectedFleetIdx()).isZero();
            assertThat(active(session).economy().spaceCombat().result().active())
                    .isFalse();
        } finally {
            app.dispose();
        }
    }

    private static PlaySession createWarSession(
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

    private static void revealAmnestyCatalogueViaSave(
            PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue) {
        BundledCampaignFixtures.mutateAndReloadSlot1(session, storage, catalogue, "mc-seed", fx -> {
            for (String sys : List.of("amnesty", "phoenix", "mirach", "antares")) {
                fx.setSystemKnowledge(sys, SystemKnowledge.EXPLORED);
            }
            fx.revealAllBodiesMinInfo(45, Map.of("amnesty.p7", 45, "amnesty.p5.m1", 100), true)
                    .activeScreenRunning("COMMAND_ROOM");
        });
    }

    private static void armInterstellarSave(
            PlaySession session,
            SaveStorage storage,
            DefinitionCatalogue catalogue,
            boolean withDestroyer,
            String pilotId,
            boolean stockGroundItems) {
        int pilotExp = switch (pilotId) {
            case "julie-anne-roxford" -> 40;
            case "jack-benson" -> 20;
            default -> 10;
        };
        Map<String, Integer> itemsToAdd = stockGroundItems
                ? Map.of("trooper", 5, "laser-cannon", 5, "missile", 5, "twin-laser-gun", 5)
                : Map.of();
        BundledCampaignFixtures.mutateAndReloadSlot1(
                session,
                storage,
                catalogue,
                "war-seed",
                fx -> fx.markInventionsDone(List.of(
                                "hyperspace-drive",
                                "hunter",
                                "destroyer",
                                "trooper",
                                "laser-cannon",
                                "missile",
                                "twin-laser-gun"))
                        .clearPlayerFleets()
                        .upsertArmyFleet(
                                "1",
                                "Jump 1",
                                FleetStatus.ORBITING,
                                "amnesty.p5",
                                0,
                                Map.of(UnitClass.HUNTER, 2, UnitClass.DESTROYER, withDestroyer ? 2 : 0))
                        .unlockAllFleetAccess(1L, "1")
                        .appointRole(StaffRole.PILOT, pilotId, pilotExp)
                        .stockHomeItems(itemsToAdd));
    }

    private static void armKallAndCombatSave(
            PlaySession session, SaveStorage storage, DefinitionCatalogue catalogue, boolean withFighter) {
        BundledCampaignFixtures.mutateAndReloadSlot1(session, storage, catalogue, "kall-combat", fx -> {
            fx.setFactionRelation("morgrul", "amnesty.p7", true, FactionRelation.HOSTILE)
                    .setFactionRelation("kall", "phoenix.p3", true, FactionRelation.UNCONTACTED)
                    .upsertForeignForce(
                            "1",
                            "morgrul",
                            "amnesty.p7",
                            ForeignForceMission.ASSAULT,
                            ForeignForceActivity.STATIONED,
                            4)
                    .clearPlayerFleets()
                    .upsertArmyFleet(
                            "1", "Strike 1", FleetStatus.ORBITING, "amnesty.p7", 0, Map.of(UnitClass.HUNTER, 4))
                    .upsertArmyFleet(
                            "2", "Contact 2", FleetStatus.IN_TRANSIT, "phoenix.p3", 1, Map.of(UnitClass.HUNTER, 2))
                    .unlockAllFleetAccess(2L, "1")
                    .markBodyKnown("amnesty.p7", 45)
                    .markBodyKnown("phoenix.p3", 45)
                    .markInventionsDone(List.of("communicator"));
            if (withFighter) {
                fx.appointRole(StaffRole.FIGHTER, "kyle-douglas", 20);
            }
            fx.editStoryClocks(sc -> sc.toBuilder().jaanosianSosDone(true).build())
                    .credits(200_000L);
        });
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
                .as("Expected Talk 5 visual row for question line %d", targetQuestionLine)
                .isGreaterThan(0);
        int sy = 134 + ((matchedRow - 1) * 9) + 4;
        clickScene(app, 40, sy);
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

    private static String noticeId(PendingNoticeView notice) {
        return switch (notice) {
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
            case PendingNoticeView.ColonyFounded n -> n.noticeId();
            case PendingNoticeView.CampaignAlert n -> n.noticeId();
            case PendingNoticeView.None() -> "";
        };
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "Hyperspace jump renders stretched stars, deduplicates hiper, freezes behind notice, plays Scene 2 PIC2/MAIN14/ATV5, and flashes 0x70..0x84 white on subsequent exit across Floppy and CD")
    void hyperspaceStretchedStarsSingleHiperScene2AndSubsequentExitFlashAcrossEditions(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = desktopPrefs(mediaDir);
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = createWarSession(catalogue, prefs, storage, 902L);
        var app = newEntryApp(session, prefs, prefStore);
        try {
            enterCommandRoom(app, session);
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            PicMask windscreenMask = app.mediaRoles().readCockpitWindscreenMask(admitted);
            IndexedCanvas canvas = app.presenter().canvas();

            armInterstellarSave(session, storage, catalogue, true, "jack-benson", false);
            assertThat(dispatch(session, new GameCommand.OpenShipInfo()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenFleetControl()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenDestinationPicker())
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            clickScene(app, 280, 76);
            clickScene(app, 160, 120);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.FLEET_CONTROL);

            for (int i = 0; i < 300 && app.uiState().fleet().isLaunchDockAnimating(); i++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().fleet().isLaunchDockAnimating()).isFalse();
            app.stepAnimationFrameForTesting();
            app.renderCpuFrameForTesting();
            int normalViewportStars = countViewportPixelsNotColour(canvas, windscreenMask, 200, 0x7F);
            int normalUpperStars = countViewportPixelsNotColour(canvas, windscreenMask, 98, 0x7F);
            assertThat(normalViewportStars).isPositive().isLessThanOrEqualTo(FleetUiState.STAR_COUNT);

            int hiperCount = 0;
            for (int hour = 0; hour < 60; hour++) {
                PlayerFleetView fleet =
                        active(session).economy().fleets().playerFleets().getFirst();
                if (fleet.status() == FleetStatus.HYPERSPACE_JUMP) {
                    break;
                }
                if (!(active(session).pendingNotice() instanceof PendingNoticeView.None)) {
                    assertThat(dispatch(
                                            session,
                                            new GameCommand.AcknowledgeNotice(
                                                    noticeId(active(session).pendingNotice())))
                                    .status())
                            .isEqualTo(CommandStatus.APPLIED);
                }
                app.audioController().clearSfxHistoryForTesting();
                advanceOneHourStopAtNotice(session);
                app.renderCpuFrameForTesting();
                hiperCount += Collections.frequency(app.audioController().sfxHistoryForTesting(), "hiper");
            }
            PlayerFleetView jumpFleet =
                    active(session).economy().fleets().playerFleets().getFirst();
            assertThat(jumpFleet.status()).isEqualTo(FleetStatus.HYPERSPACE_JUMP);
            assertThat(hiperCount).isEqualTo(1);

            // Same-hour revision bump must not replay "hiper".
            int jumpHour = active(session).elapsedHours();
            app.audioController().clearSfxHistoryForTesting();
            assertThat(dispatch(session, new GameCommand.AdvanceOpportunity(Phase.WAITING))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(active(session).elapsedHours()).isEqualTo(jumpHour);
            app.stepAnimationFrameForTesting();
            app.renderCpuFrameForTesting();
            assertThat(app.audioController().sfxHistoryForTesting()).doesNotContain("hiper");

            // Stretched radial trails accumulate in persistent buffer while statusCode == 5.
            for (int i = 0; i < 30; i++) {
                app.stepAnimationFrameForTesting();
            }
            app.renderCpuFrameForTesting();
            int stretchedViewportStars = countViewportPixelsNotColour(canvas, windscreenMask, 200, 0x7F);
            assertThat(stretchedViewportStars).isGreaterThan(FleetUiState.STAR_COUNT + 500);

            // Wait for jump exit -> first-jump StoryMessageLine(34) opens with frozen trails and no duplicate "hiper".
            PendingNoticeView.StoryMessageLine firstJumpNotice = null;
            for (int hour = 0; hour < 10; hour++) {
                app.audioController().clearSfxHistoryForTesting();
                advanceOneHourStopAtNotice(session);
                app.renderCpuFrameForTesting();
                assertThat(app.audioController().sfxHistoryForTesting()).doesNotContain("hiper");
                if (active(session).pendingNotice() instanceof PendingNoticeView.StoryMessageLine msg) {
                    firstJumpNotice = msg;
                    break;
                }
                if (!(active(session).pendingNotice() instanceof PendingNoticeView.None)) {
                    assertThat(dispatch(
                                            session,
                                            new GameCommand.AcknowledgeNotice(
                                                    noticeId(active(session).pendingNotice())))
                                    .status())
                            .isEqualTo(CommandStatus.APPLIED);
                }
            }
            assertThat(firstJumpNotice).isNotNull();
            assertThat(firstJumpNotice.lineNumber()).isEqualTo(34);
            assertThat(app.uiState().fleet().isHyperspaceExitFlashing()).isFalse();

            int[] frozenTrails = snapshotViewportPixels(canvas, windscreenMask, 98);
            assertThat(countViewportPixelsNotColour(canvas, windscreenMask, 98, 0x7F))
                    .isGreaterThan(normalUpperStars + 200);
            for (int i = 0; i < 30; i++) {
                app.stepAnimationFrameForTesting();
            }
            app.renderCpuFrameForTesting();
            assertThat(snapshotViewportPixels(canvas, windscreenMask, 98)).containsExactly(frozenTrails);

            // Dismissing StoryMessageLine(34) enters ALIEN_SCENE 2: PIC2.PIC + 71-frame MAIN14.ANI + ATV5.SPD.
            clickScene(app, 160, 120);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_SCENE);
            assertThat(active(session).economy().diplomacy().activeAlienScene()).isEqualTo(2);

            List<IndexedPicture> main14 = app.mediaRoles().readAnimFrames(admitted, CommandRoomAnimAsset.of(14));
            assertThat(main14).hasSize(71);
            IndexedPicture pic2 = app.mediaRoles().readIndexedPicture(admitted, DiplomacyScenePictureAsset.PIC2);
            assertThat(pic2.width()).isEqualTo(320);
            assertThat(pic2.height()).isEqualTo(200);

            app.renderCpuFrameForTesting();
            assertThat(app.audioController().activeMusicPath()).isEqualTo("ANIM/ATV5.SPD");
            assertThat(app.uiState().alienSceneFrame()).isEqualTo(0);
            assertPictureRegionMatches(canvas, main14.get(0), 0, 0, 150, 200, 0, 0, 0x40);
            assertPictureRegionMatches(canvas, main14.get(0), 190, 0, 130, 200, 190, 0, 0x40);

            for (int i = 0; i < 19; i++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().alienSceneFrame()).isEqualTo(0);

            app.stepAnimationFrameForTesting();
            assertThat(app.uiState().alienSceneFrame()).isEqualTo(1);
            app.renderCpuFrameForTesting();
            assertPictureRegionMatches(canvas, main14.get(1), 0, 0, 150, 200, 0, 0, 0x40);
            assertPictureRegionMatches(canvas, main14.get(1), 190, 0, 130, 200, 190, 0, 0x40);

            for (int i = 0; i < 5; i++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().alienSceneFrame()).isEqualTo(1);
            app.stepAnimationFrameForTesting();
            assertThat(app.uiState().alienSceneFrame()).isEqualTo(2);

            for (int i = 0; i < ((70 - 2) * 6) + 30; i++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().alienSceneFrame()).isEqualTo(70);
            app.renderCpuFrameForTesting();
            assertPictureRegionMatches(canvas, main14.get(70), 0, 0, 150, 200, 0, 0, 0x40);
            assertPictureRegionMatches(canvas, main14.get(70), 190, 0, 130, 200, 190, 0, 0x40);

            // Clicking dismisses Scene 2 to COMMAND_ROOM, and reopening FLEET_CONTROL shows clean un-streaked stars.
            clickScene(app, 160, 100);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(dispatch(session, new GameCommand.OpenShipInfo()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenFleetControl()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.FLEET_CONTROL);
            app.renderCpuFrameForTesting();
            assertThat(countViewportPixelsNotColour(canvas, windscreenMask, 200, 0x7F))
                    .isLessThanOrEqualTo(FleetUiState.STAR_COUNT);

            // Subsequent hyperspace exit (firstJumpSeen == true): fades 0x70..0x84 to white, clears buffer, fades back.
            BundledCampaignFixtures.mutateAndReloadSlot1(
                    session,
                    storage,
                    catalogue,
                    "second-jump",
                    fx -> fx.clearPlayerFleets()
                            .upsertFleet(
                                    "1",
                                    "Jump 2",
                                    FleetKind.ARMY,
                                    FleetStatus.APPROACHING_JUMP,
                                    "phoenix.p3",
                                    1,
                                    1,
                                    2,
                                    Map.of(UnitClass.DESTROYER, 2))
                            .unlockAllFleetAccess(1L, "1")
                            .appointRole(StaffRole.PILOT, "jack-benson", 20)
                            .editStoryClocks(sc -> sc.toBuilder()
                                    .firstJumpSeen(true)
                                    .jaanosianSosDone(true)
                                    .build()));
            assertThat(dispatch(session, new GameCommand.OpenShipInfo()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.OpenFleetControl()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            app.renderCpuFrameForTesting();

            advanceOneHourStopAtNotice(session);
            app.renderCpuFrameForTesting();
            assertThat(active(session)
                            .economy()
                            .fleets()
                            .playerFleets()
                            .getFirst()
                            .status())
                    .isEqualTo(FleetStatus.HYPERSPACE_JUMP);
            for (int i = 0; i < 30; i++) {
                app.stepAnimationFrameForTesting();
            }
            app.renderCpuFrameForTesting();
            assertThat(countViewportPixelsNotColour(canvas, windscreenMask, 200, 0x7F))
                    .isGreaterThan(FleetUiState.STAR_COUNT + 500);

            advanceOneHourStopAtNotice(session);
            assertThat(active(session).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
            assertThat(active(session)
                            .economy()
                            .fleets()
                            .playerFleets()
                            .getFirst()
                            .status())
                    .isEqualTo(FleetStatus.IN_TRANSIT);
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().fleet().isHyperspaceExitFlashing()).isTrue();

            for (int i = 0; i < 14; i++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(app.uiState().fleet().hyperspaceExitWhitenLevel()).isEqualTo(0);
            app.renderCpuFrameForTesting();
            for (int slot = 0x70; slot <= 0x84; slot++) {
                assertThat(app.presenter().dac().packedRgb24(slot))
                        .as("DAC slot 0x%02X should be white at peak flash", slot)
                        .isEqualTo(0xFFFFFF);
            }

            // Midpoint clear wipes streaks at step 16.
            app.stepAnimationFrameForTesting();
            app.renderCpuFrameForTesting();
            assertThat(countViewportPixelsNotColour(canvas, windscreenMask, 200, 0x7F))
                    .isLessThanOrEqualTo(FleetUiState.STAR_COUNT);

            // Flash completes cleanly after step 31.
            for (int i = 0; i < 20; i++) {
                app.stepAnimationFrameForTesting();
            }
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().fleet().isHyperspaceExitFlashing()).isFalse();
            assertThat(app.uiState().fleet().hyperspaceExitWhitenLevel()).isEqualTo(15);
            assertThat(app.presenter().dac().packedRgb24(0x7F)).isNotEqualTo(0xFFFFFF);
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("org.openreunion.desktop.DesktopMediaSupport#localMediaEditions")
    @DisplayName(
            "Info-Buy displays lacking ore in static 0xF4 on Info view and flashes strictly the lacking ore in 0xF4 for 8 ticks on Buy editor increment across Floppy and CD")
    void infoBuyStaticRedAndBuyEditorEightTickShortOreFlashAcrossEditions(
            String editionName, Path mediaDir, boolean ignoredIsCd, int ignoredCharsetBytes, @TempDir Path tempDir)
            throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = desktopPrefs(mediaDir);
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        prefStore.save(prefs);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = createWarSession(catalogue, prefs, storage, 903L);
        var app = newEntryApp(session, prefs, prefStore);
        try {
            enterCommandRoom(app, session);
            IndexedCanvas canvas = app.presenter().canvas();

            // Two Troopers cost 2 * (1000 Dt, 970 En, 60 Kr, 335 Lp, 130 Rn, 236 Tx); leaving 500 Energon (< 970).
            BundledCampaignFixtures.mutateAndReloadSlot1(
                    session,
                    storage,
                    catalogue,
                    "trooper-ore-flash",
                    fx -> fx.markInventionsDone(List.of("trooper"))
                            .credits(100_000L)
                            .homeOres(new OreAmounts(5_000, 2_440, 5_000, 5_000, 5_000, 5_000)));

            assertThat(dispatch(session, new GameCommand.OpenInfoBuy()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.INFO_BUY);

            // Navigate to Trooper using slot 6 (Project Down) and queue 2 units via Buy editor.
            for (int step = 0; step < 30; step++) {
                var unlocked = SurveyUiState.unlockedEntries(active(session).economy());
                int idx = app.uiState().survey().infoBuySelectedIndex();
                if ("trooper".equals(unlocked.get(idx).recipeId())) {
                    break;
                }
                clickScene(app, 242, 16);
            }
            assertThat(SurveyUiState.unlockedEntries(active(session).economy())
                            .get(app.uiState().survey().infoBuySelectedIndex())
                            .recipeId())
                    .isEqualTo("trooper");

            clickScene(app, 100, 16); // Slot 3: BUY ITEM
            clickScene(app, 55, 16); // Slot 2: +1 (staged = 1)
            clickScene(app, 55, 16); // Slot 2: +1 (staged = 2)
            clickScene(app, 200, 16); // Slot 5: OK,BUY (Picture shown, 500 Energon left)
            assertThat(active(session).resources().energon()).isEqualTo(500);

            // Toggle right panel from Picture -> Info mode: Energon (< 970) renders static red 0xF4, others 0xF1.
            clickScene(app, 200, 100);
            app.renderCpuFrameForTesting();
            assertThat(regionContainsPixelIndex(canvas, 142, 151, 78, 8, 0xF4)).isTrue();
            assertThat(regionContainsPixelIndex(canvas, 142, 151, 78, 8, 0xF1)).isFalse();
            assertThat(regionContainsPixelIndex(canvas, 142, 142, 78, 8, 0xF1)).isTrue();
            assertThat(regionContainsPixelIndex(canvas, 142, 142, 78, 8, 0xF4)).isFalse();

            // Enter Buy editor: all 6 ore cells render in yellow 0xF1 without red highlight.
            clickScene(app, 100, 16); // Slot 3: BUY ITEM
            app.renderCpuFrameForTesting();
            assertAllSixOreCellsAreYellow(canvas);

            // Click +1 at ore ceiling (2 -> clamped to 2): Energon flashes 0xF4 while all other 5 ores remain 0xF1.
            clickScene(app, 55, 16);
            var openAfterAdd = (ActiveManufacturingEditorView.Open)
                    active(session).economy().manufacturing().editor();
            assertThat(openAfterAdd.stagedQuantity()).isEqualTo(2);
            assertThat(openAfterAdd.shortOresOnLastAdjust()).isEqualTo(Set.of(OreKind.ENERGON));

            app.renderCpuFrameForTesting();
            assertOnlyEnergonCellIsRed(canvas);

            // Holds 0xF4 across 7 frames and restores 0xF1 on tick 8.
            for (int tick = 0; tick < 7; tick++) {
                app.stepAnimationFrameForTesting();
            }
            app.renderCpuFrameForTesting();
            assertOnlyEnergonCellIsRed(canvas);

            app.stepAnimationFrameForTesting();
            app.renderCpuFrameForTesting();
            assertAllSixOreCellsAreYellow(canvas);

            // Clicking +1 retriggers red flash on Energon; clicking -1 (2 -> 1) clears flash immediately.
            clickScene(app, 55, 16);
            app.renderCpuFrameForTesting();
            assertOnlyEnergonCellIsRed(canvas);

            clickScene(app, 100, 16); // Slot 3: -1
            var openAfterDec = (ActiveManufacturingEditorView.Open)
                    active(session).economy().manufacturing().editor();
            assertThat(openAfterDec.stagedQuantity()).isEqualTo(1);
            assertThat(openAfterDec.shortOresOnLastAdjust()).isEmpty();
            app.renderCpuFrameForTesting();
            assertAllSixOreCellsAreYellow(canvas);
        } finally {
            app.dispose();
        }
    }

    private static void assertAllSixOreCellsAreYellow(IndexedCanvas canvas) {
        int[][] cells = {
            {142, 142, 78},
            {142, 151, 78},
            {142, 160, 78},
            {225, 142, 84},
            {225, 151, 84},
            {225, 160, 84}
        };
        for (int[] cell : cells) {
            assertThat(regionContainsPixelIndex(canvas, cell[0], cell[1], cell[2], 8, 0xF1))
                    .isTrue();
            assertThat(regionContainsPixelIndex(canvas, cell[0], cell[1], cell[2], 8, 0xF4))
                    .isFalse();
        }
    }

    private static void assertOnlyEnergonCellIsRed(IndexedCanvas canvas) {
        int[][] yellowCells = {
            {142, 142, 78},
            {142, 160, 78},
            {225, 142, 84},
            {225, 151, 84},
            {225, 160, 84}
        };
        assertThat(regionContainsPixelIndex(canvas, 142, 151, 78, 8, 0xF4)).isTrue();
        assertThat(regionContainsPixelIndex(canvas, 142, 151, 78, 8, 0xF1)).isFalse();
        for (int[] cell : yellowCells) {
            assertThat(regionContainsPixelIndex(canvas, cell[0], cell[1], cell[2], 8, 0xF1))
                    .isTrue();
            assertThat(regionContainsPixelIndex(canvas, cell[0], cell[1], cell[2], 8, 0xF4))
                    .isFalse();
        }
    }

    private static boolean regionContainsPixelIndex(
            IndexedCanvas canvas, int x0, int y0, int w, int h, int targetIndex) {
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                if (canvas.pixelAt(x0 + dx, y0 + dy) == targetIndex) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int countViewportPixelsNotColour(
            IndexedCanvas canvas, PicMask mask, int maxYInclusive, int bgColour) {
        int count = 0;
        for (PicMask.RowSpan span : mask.rowSpans()) {
            int y = COCKPIT_VIEWPORT_TOP_Y + span.y();
            if (y > maxYInclusive) {
                continue;
            }
            for (int dx = 0; dx < span.width(); dx++) {
                if (canvas.pixelAt(span.x() + dx, y) != bgColour) {
                    count++;
                }
            }
        }
        return count;
    }

    private static int[] snapshotViewportPixels(IndexedCanvas canvas, PicMask mask, int maxYInclusive) {
        var pixels = new ArrayList<Integer>();
        for (PicMask.RowSpan span : mask.rowSpans()) {
            int y = COCKPIT_VIEWPORT_TOP_Y + span.y();
            if (y > maxYInclusive) {
                continue;
            }
            for (int dx = 0; dx < span.width(); dx++) {
                pixels.add(canvas.pixelAt(span.x() + dx, y));
            }
        }
        return pixels.stream().mapToInt(Integer::intValue).toArray();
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

    private static void dragScene(DesktopApplication app, int startX, int startY, int endX, int endY) {
        var startVp = new SceneViewport(320, 200, 1280, 800).sceneToViewport(startX + 0.5, startY + 0.5);
        var endVp = new SceneViewport(320, 200, 1280, 800).sceneToViewport(endX + 0.5, endY + 0.5);
        app.processPointerObservation(0, startVp.x(), startVp.y(), 1280, 800);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, startVp.x(), startVp.y(), 1280, 800);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, endVp.x(), endVp.y(), 1280, 800);
        app.processPointerObservation(0, endVp.x(), endVp.y(), 1280, 800);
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
