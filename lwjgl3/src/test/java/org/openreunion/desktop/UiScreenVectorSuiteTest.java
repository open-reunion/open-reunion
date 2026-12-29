package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.badlogic.gdx.Input;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.HeroId;
import org.openreunion.model.LocalActor;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.RetainedEconomyState;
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
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.KnownBodyView;
import org.openreunion.session.projection.ManufacturingView;
import org.openreunion.session.projection.MessageLogEntryView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.session.projection.SpaceLocalView;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.testing.bundled.BundledCampaignFixtures;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.geometry.SceneViewport;
import org.openreunion.ui.hit.PackedHitRect;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.screen.colony.ColonyScreenHotspots;
import org.openreunion.ui.screen.survey.SurveyScreenHotspots;
import org.openreunion.ui.screen.toolbar.ScreenHotspot;
import org.openreunion.ui.screen.toolbar.ScreenHotspotTable;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;
import org.openreunion.ui.screen.toolbar.ToolbarSlots;

class UiScreenVectorSuiteTest {
    private static final int VP_W = 1000;
    private static final int VP_H = 700;
    private static final VectorDocument VECTORS = loadVectors();

    private record RectSpec(String name, int id, int x1, int y1, int x2, int y2, int slot) {}

    private record ScreenSpec(
            String key,
            int descriptor,
            String backdropPath,
            boolean clockLive,
            ToolbarSlots toolbar,
            List<RectSpec> hotspots,
            List<RectSpec> conditionalHotspots,
            List<RectSpec> excludedRegions) {}

    private record VectorDocument(
            List<RectSpec> toolbarSlots,
            RectSpec pageArrow,
            RectSpec clockControl,
            Map<String, ScreenSpec> screensByKey) {}

    static List<Arguments> hotspotCornerArguments() {
        List<Arguments> args = new ArrayList<>();
        for (ScreenSpec screen : VECTORS.screensByKey().values()) {
            for (RectSpec hs : screen.hotspots()) {
                args.add(Arguments.of(screen.key(), hs.id(), hs.name(), hs.x1(), hs.y1(), hs.x2(), hs.y2()));
            }
        }
        return args;
    }

    @ParameterizedTest(name = "{0} hotspot {1} ({2}) corners and 1px misses [{3},{4}]..[{5},{6}]")
    @MethodSource("hotspotCornerArguments")
    @DisplayName("Every screen hotspot satisfies 4 inclusive corners and 4 1px misses")
    void allScreenHotspotsHonourFourCornersAndFourMisses(
            String screenKey, int hotspotId, String label, int x1, int y1, int x2, int y2, @TempDir Path tempDir) {
        if ("ENTRY_MENU".equals(screenKey)) {
            verifyEntryMenuBandCornersAndMisses(hotspotId, x1, y1, x2, y2);
            return;
        }
        if ("HERO_SELECTION".equals(screenKey)) {
            verifyHeroSelectionCornersAndMisses(hotspotId, x1, y1, x2, y2);
            return;
        }

        boolean autosave = ("CAMPAIGN_DISK".equals(screenKey) || "ENTRY_DISK".equals(screenKey)) && hotspotId == 15;
        ImprovementSelections improvements = autosave
                ? ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true)
                : ImprovementSelections.allOff();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        NewGameSeed seed = isFleetVectorScreen(screenKey) || "COLONISATION".equals(screenKey)
                ? seedWithFleetResources(catalogue)
                : NewGameSeedLoader.loadStandard(catalogue);
        var storage = new FileSaveStorage(tempDir);
        var session = PlaySession.forSyntheticTesting(catalogue, seed, improvements, 41L, storage);
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            navigateToVectorScreen(app, session, screenKey, hotspotId, storage);

            String observedCaption = "";
            int[][] corners = {{x1, y1}, {x2, y1}, {x1, y2}, {x2, y2}};
            for (int[] corner : corners) {
                hoverScene(app, corner[0], corner[1]);
                assertThat(app.uiState().pointerSceneX()).isEqualTo(corner[0]);
                assertThat(app.uiState().pointerSceneY()).isEqualTo(corner[1]);
                String cornerCaption = assertHotspotHitAtCorner(app, screenKey, hotspotId, label, corner[0], corner[1]);
                if (!cornerCaption.isEmpty()) {
                    observedCaption = cornerCaption;
                }
            }

            int[][] misses = {{x1 - 1, y1}, {x2 + 1, y1}, {x1, y1 - 1}, {x1, y2 + 1}};
            for (int[] miss : misses) {
                if (miss[0] < 0 || miss[0] >= 320 || miss[1] < 0 || miss[1] >= 200) {
                    var mapped = new SceneViewport(320, 200, VP_W, VP_H).sceneToViewport(miss[0] + 0.5, miss[1] + 0.5);
                    assertThat(new SceneViewport(320, 200, VP_W, VP_H).viewportToScene(mapped.x(), mapped.y()))
                            .isEmpty();
                    continue;
                }
                hoverScene(app, miss[0], miss[1]);
                assertMissLeavesHotspotInactive(app, screenKey, hotspotId, observedCaption, miss[0], miss[1]);
            }
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName("Shared chrome toolbar slots 1..6, page arrow 13, and clock 14 match corners, misses, and priority")
    void sharedChromeSlotsArrowAndClockMatchVectors() {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                42L,
                SaveStorage.unavailable());
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);
            // Hire all four advisors first so we also check advisor vs room priority, then enter Command Room.
            hoverScene(app, 0, 32);
            assertThat(app.uiState().hoverCaption()).isEqualTo("INFO-BUY");

            // Check 4 corners of each toolbar slot 1..6 across Command Room Page 1
            String[] expectedPage1Captions = {
                "INFO-BUY", "RESEARCH-DESIGN", "SHIP INFO", "GALACTIC MAP", "PLANET MAIN", "MESSAGES"
            };
            for (int i = 0; i < VECTORS.toolbarSlots().size(); i++) {
                RectSpec slot = VECTORS.toolbarSlots().get(i);
                int[][] corners = {
                    {slot.x1(), slot.y1()},
                    {slot.x2(), slot.y1()},
                    {slot.x1(), slot.y2()},
                    {slot.x2(), slot.y2()}
                };
                for (int[] c : corners) {
                    hoverScene(app, c[0], c[1]);
                    assertThat(app.uiState().hoverCaption()).isEqualToIgnoringCase(expectedPage1Captions[i]);
                }
            }

            // Seam y=32 (toolbar slot 1) vs y=33 (below toolbar, outside clock)
            hoverScene(app, 20, 32);
            assertThat(app.uiState().hoverCaption()).isEqualTo("INFO-BUY");
            hoverScene(app, 20, 33);
            assertThat(app.uiState().hoverCaption()).isEmpty();
            SessionProjection seamProj = session.gateway().readProjection();
            assertThat(resolvePriorityAt(
                            app.session().catalogue(),
                            seamProj,
                            app.uiState(),
                            DesktopInputRouter.activeScreenHotspots(app, seamProj, app.uiState()),
                            20,
                            33))
                    .isInstanceOf(ScreenHotspotTable.HotspotResult.Miss.class);

            // Seam x=287 (slot 6 MESSAGES) vs x=288 (Page Arrow 13)
            hoverScene(app, 287, 16);
            assertThat(app.uiState().hoverCaption()).isEqualTo("MESSAGES");
            RectSpec arrow = VECTORS.pageArrow();
            int[][] arrowCorners = {
                {arrow.x1(), arrow.y1()},
                {arrow.x2(), arrow.y1()},
                {arrow.x1(), arrow.y2()},
                {arrow.x2(), arrow.y2()}
            };
            for (int[] c : arrowCorners) {
                hoverScene(app, c[0], c[1]);
                assertThat(app.uiState().hoverCaption()).isEmpty();
            }
            clickScene(app, 288, 32);
            assertThat(app.uiState().toolbarPage()).isEqualTo(1);
            hoverScene(app, 0, 0);
            assertThat(app.uiState().hoverCaption()).isEqualTo("COMMANDERS");
            hoverScene(app, 200, 16);
            assertThat(app.uiState().hoverCaption()).isEmpty();

            // Return to Page 1 via bottom-right corner of Page Arrow, then verify Clock 14 4 corners & misses
            clickScene(app, 319, 32);
            assertThat(app.uiState().toolbarPage()).isEqualTo(0);

            RectSpec clock = VECTORS.clockControl();
            int[][] clockCorners = {
                {clock.x1(), clock.y1()},
                {clock.x2(), clock.y1()},
                {clock.x1(), clock.y2()},
                {clock.x2(), clock.y2()}
            };
            for (int[] c : clockCorners) {
                hoverScene(app, c[0], c[1]);
                assertThat(app.uiState().hoverCaption()).isEqualTo(clock.name());
            }
            int[][] clockMisses = {
                {clock.x1() - 1, clock.y1()},
                {clock.x1(), clock.y1() - 1},
                {clock.x1(), clock.y2() + 1}
            };
            for (int[] miss : clockMisses) {
                hoverScene(app, miss[0], miss[1]);
                assertThat(app.uiState().hoverCaption()).isNotEqualTo("Game date");
                SessionProjection missProj = session.gateway().readProjection();
                assertThat(resolvePriorityAt(
                                app.session().catalogue(),
                                missProj,
                                app.uiState(),
                                DesktopInputRouter.activeScreenHotspots(app, missProj, app.uiState()),
                                miss[0],
                                miss[1]))
                        .isInstanceOf(ScreenHotspotTable.HotspotResult.Miss.class);
            }
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "All 12-slot contextual toolbars and live-clock gating match expected command tables across all screens")
    void allContextualToolbarsAndClockGatingMatchExpectedTables(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var entrySession = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                43L,
                new FileSaveStorage(tempDir.resolve("entry")));
        var entryApp = DesktopApplication.forTesting(
                entrySession, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            navigateToVectorScreen(entryApp, entrySession, "ENTRY_DISK", 0);
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, entrySession.projection(), entryApp.uiState()))
                    .isEqualTo(VECTORS.screensByKey().get("ENTRY_DISK").toolbar());
            hoverScene(entryApp, 260, 40);
            assertThat(entryApp.uiState().hoverCaption()).isEmpty();
        } finally {
            entryApp.dispose();
        }

        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                43L,
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            List<String> toolbarScreens = List.of(
                    "COMMAND_ROOM",
                    "PERSONNEL_COMMANDERS",
                    "PERSONNEL_ADVISOR",
                    "COLONY_SURFACE_MAP",
                    "COLONY_SURFACE_INFO",
                    "COLONY_SURFACE_INSPECT",
                    "COLONY_SURFACE_MINE",
                    "COLONY_INFO_MODE0",
                    "COLONY_INFO_WITH_SATELLITE",
                    "SPACE_LOCAL_BAR",
                    "SPACE_LOCAL_TALK",
                    "CAMPAIGN_DISK",
                    "RESEARCH",
                    "INFO_BUY",
                    "INFO_BUY_SELECT",
                    "BUY_EDITOR",
                    "STAR_MAP",
                    "STAR_MAP_ZOOMED",
                    "MAIN_COMPUTER",
                    "MESSAGES_LOG",
                    "GAME_CREDITS");
            for (String key : toolbarScreens) {
                navigateToVectorScreen(app, session, key, 1);
                ToolbarSlots actual =
                        DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState());
                assertThat(actual).isEqualTo(VECTORS.screensByKey().get(key).toolbar());
            }
            for (ScreenSpec screen : VECTORS.screensByKey().values()) {
                if ("ENTRY_MENU".equals(screen.key())
                        || "HERO_SELECTION".equals(screen.key())
                        || "ENTRY_DISK".equals(screen.key())
                        || "SPACE_COMBAT".equals(screen.key())
                        || "SPACE_COMBAT_RESULT".equals(screen.key())
                        || "GROUND_ASSIGNMENT".equals(screen.key())
                        || "GROUND_COMBAT".equals(screen.key())
                        || "GROUND_COMBAT_RESULT".equals(screen.key())
                        || "DEFEAT_ENDING".equals(screen.key())
                        || "VICTORY_ENDING".equals(screen.key())
                        || isFleetVectorScreen(screen.key())) {
                    continue;
                }
                navigateToVectorScreen(app, session, screen.key(), 1);
                hoverScene(app, 260, 40);
                assertThat(app.uiState().hoverCaption())
                        .as("clockLive on screen %s", screen.key())
                        .isEqualTo(screen.clockLive() ? "Game date" : "");
            }

            var fleetSession = PlaySession.forSyntheticTesting(
                    catalogue,
                    seedWithFleetResources(catalogue),
                    ImprovementSelections.allOff(),
                    430L,
                    new FileSaveStorage(tempDir.resolve("fleet-toolbars")));
            var fleetApp = DesktopApplication.forTesting(
                    fleetSession, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
            try {
                List<String> fleetKeys = List.of(
                        "SHIP_INFO",
                        "FLEET_CONTROL",
                        "CARGO_MANIFEST",
                        "NEW_FLEET_GROUP",
                        "GROUP_COMPOSITION",
                        "CARGO_MANIFEST_ORBIT",
                        "DESTINATION_PICKER",
                        "DESTINATION_PICKER_ZOOMED");
                for (String key : fleetKeys) {
                    navigateToVectorScreen(fleetApp, fleetSession, key, 1);
                    ToolbarSlots actual = DesktopToolbarResolver.activeToolbar(
                            catalogue, fleetSession.projection(), fleetApp.uiState());
                    assertThat(actual)
                            .as("toolbar on fleet screen %s", key)
                            .isEqualTo(VECTORS.screensByKey().get(key).toolbar());
                    hoverScene(fleetApp, 260, 40);
                    assertThat(fleetApp.uiState().hoverCaption())
                            .as("clockLive on screen %s", key)
                            .isEqualTo(VECTORS.screensByKey().get(key).clockLive() ? "Game date" : "");
                }
            } finally {
                fleetApp.dispose();
            }

            var spaceStorage = new FileSaveStorage(tempDir.resolve("space-combat-toolbar"));
            var spaceSession = PlaySession.forSyntheticTesting(
                    catalogue,
                    NewGameSeedLoader.loadStandard(catalogue),
                    ImprovementSelections.allOff(),
                    431L,
                    spaceStorage);
            var spaceApp = DesktopApplication.forTesting(
                    spaceSession, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
            try {
                enterSpaceCombat(spaceSession, spaceStorage);
                ScreenSpec spaceSpec = VECTORS.screensByKey().get("SPACE_COMBAT");
                assertThat(DesktopToolbarResolver.activeToolbar(
                                catalogue, spaceSession.projection(), spaceApp.uiState()))
                        .isEqualTo(spaceSpec.toolbar());
                hoverScene(spaceApp, 260, 40);
                assertThat(spaceApp.uiState().hoverCaption()).isEmpty();
            } finally {
                spaceApp.dispose();
            }

            List<String> groundKeys = List.of(
                    "GROUND_ASSIGNMENT", "GROUND_COMBAT", "GROUND_COMBAT_RESULT", "DEFEAT_ENDING", "VICTORY_ENDING");
            for (String key : groundKeys) {
                var groundStorage = new FileSaveStorage(tempDir.resolve("toolbar-" + key));
                var groundSession = PlaySession.forSyntheticTesting(
                        catalogue,
                        NewGameSeedLoader.loadStandard(catalogue),
                        ImprovementSelections.allOff(),
                        432L,
                        groundStorage);
                var groundApp = DesktopApplication.forTesting(
                        groundSession, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
                try {
                    navigateToVectorScreen(groundApp, groundSession, key, 1, groundStorage);
                    ScreenSpec groundSpec = VECTORS.screensByKey().get(key);
                    assertThat(DesktopToolbarResolver.activeToolbar(
                                    catalogue, groundSession.projection(), groundApp.uiState()))
                            .as("toolbar on screen %s", key)
                            .isEqualTo(groundSpec.toolbar());
                    hoverScene(groundApp, 260, 40);
                    assertThat(groundApp.uiState().hoverCaption()).isEmpty();
                } finally {
                    groundApp.dispose();
                }
            }
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Dead and excluded regions remain non-acting and Command Room advisors prioritise overlapping consoles")
    void deadExcludedRegionsAndAdvisorPriorityHold(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                44L,
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            // Check excluded regions on every screen that defines them
            for (ScreenSpec spec : VECTORS.screensByKey().values()) {
                if ("ENTRY_MENU".equals(spec.key())
                        || spec.excludedRegions().isEmpty()
                        || isFleetVectorScreen(spec.key())) {
                    continue;
                }
                navigateToVectorScreen(app, session, spec.key(), 1);
                long revBefore = session.projection().revision();
                for (RectSpec dead : spec.excludedRegions()) {
                    int testX = "DEAD_PATRON_8".equals(dead.name()) ? 150 : (dead.x1() + dead.x2()) / 2;
                    int testY = "DEAD_PATRON_8".equals(dead.name()) ? 125 : (dead.y1() + dead.y2()) / 2;
                    hoverScene(app, testX, testY);
                    assertThat(app.uiState().hoverCaption()).isEmpty();
                    clickScene(app, testX, testY);
                    assertThat(session.projection().revision()).isEqualTo(revBefore);
                    if (!"DEAD_PATRON_8".equals(dead.name())) {
                        hoverScene(app, dead.x1(), dead.y1());
                        assertThat(app.uiState().hoverCaption()).isEmpty();
                    }
                }
            }

            // Conditional Space Local patrons remain non-acting until their story flags activate
            navigateToVectorScreen(app, session, "SPACE_LOCAL_BAR", 1);
            long barRev = session.projection().revision();
            ScreenSpec barSpec = VECTORS.screensByKey().get("SPACE_LOCAL_BAR");
            for (RectSpec cond : barSpec.conditionalHotspots()) {
                int[] probe = probeConditionalPoint(cond);
                hoverScene(app, probe[0], probe[1]);
                assertThat(app.uiState().hoverCaption()).isEmpty();
                clickScene(app, probe[0], probe[1]);
                assertThat(session.projection().revision()).isEqualTo(barRev);
            }

            // Priority in Space Local Bar: Informer (4) overlaps Bartender (6) at (45, 135) -> Informer wins
            navigateToVectorScreen(app, session, "SPACE_LOCAL_BAR", 1);
            hoverScene(app, 45, 135);
            assertThat(app.uiState().hoverCaption()).isEqualTo("Informer");
            hoverScene(app, 45, 100);
            assertThat(app.uiState().hoverCaption()).isEqualTo("Bartender");

            // Command Room priority: while Builder is unhired, (215, 115) hits SHIP INFO (hotspot 11)
            enterCommandRoom(session);
            app.uiState().setSelectedCandidateId("");
            hoverScene(app, 215, 115);
            assertThat(app.uiState().hoverCaption()).isEqualTo("SHIP INFO");

            // Personnel Commanders hover shows exact candidate display name, then hiring prioritises "Arwen Nielson"
            navigateToVectorScreen(app, session, "PERSONNEL_COMMANDERS", 1);
            hoverScene(app, 60, 90);
            assertThat(app.uiState().hoverCaption()).isEqualTo("Bruce Jordan");
            clickScene(app, 120, 16);
            hoverScene(app, 60, 90);
            assertThat(app.uiState().hoverCaption()).isEqualTo("Arwen Nielson");

            enterCommandRoom(session);
            hireFirstCandidate(session, StaffRole.BUILDER);
            hoverScene(app, 215, 115);
            assertThat(app.uiState().hoverCaption()).isEqualTo("Arwen Nielson");
            clickScene(app, 215, 115);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.PERSONNEL);
            assertThat(app.uiState().personnelSubscreen())
                    .isEqualTo(DesktopUiState.PersonnelSubscreen.ADVISOR_DIALOGUE);

            var fleetExSession = PlaySession.forSyntheticTesting(
                    catalogue,
                    seedWithFleetResources(catalogue),
                    ImprovementSelections.allOff(),
                    440L,
                    new FileSaveStorage(tempDir.resolve("fleet-excluded")));
            var fleetExApp = DesktopApplication.forTesting(
                    fleetExSession, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
            try {
                for (String key :
                        List.of("SHIP_INFO", "NEW_FLEET_GROUP", "GROUP_COMPOSITION", "CARGO_MANIFEST_ORBIT")) {
                    ScreenSpec spec = VECTORS.screensByKey().get(key);
                    navigateToVectorScreen(fleetExApp, fleetExSession, key, 1);
                    long revBefore = fleetExSession.projection().revision();
                    for (RectSpec dead : spec.excludedRegions()) {
                        int testX = (dead.x1() + dead.x2()) / 2;
                        int testY = (dead.y1() + dead.y2()) / 2;
                        hoverScene(fleetExApp, testX, testY);
                        assertThat(fleetExApp.uiState().hoverCaption()).isEmpty();
                        clickScene(fleetExApp, testX, testY);
                        assertThat(fleetExSession.projection().revision()).isEqualTo(revBefore);
                        hoverScene(fleetExApp, dead.x1(), dead.y1());
                        assertThat(fleetExApp.uiState().hoverCaption()).isEmpty();
                    }
                }
            } finally {
                fleetExApp.dispose();
            }
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName("Admitted real media loads expected backdrop PIC role on every implemented screen")
    void realMediaResolvesBackdropsAcrossImplementedScreens(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff())
                .withMediaDirectory(floppyDir);
        var session = PlaySession.forMediaTesting(
                catalogue,
                seedWithFleetResources(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                45L,
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            var admitted = session.admittedMediaSet().orElseThrow();
            List<String> orderedKeys = new ArrayList<>(VECTORS.screensByKey().size());
            for (ScreenSpec spec : VECTORS.screensByKey().values()) {
                if (!"CARGO_MANIFEST_ORBIT".equals(spec.key())
                        && !"DESTINATION_PICKER".equals(spec.key())
                        && !"DESTINATION_PICKER_ZOOMED".equals(spec.key())
                        && !"SPACE_COMBAT".equals(spec.key())
                        && !"SPACE_COMBAT_RESULT".equals(spec.key())
                        && !"GROUND_ASSIGNMENT".equals(spec.key())
                        && !"GROUND_COMBAT".equals(spec.key())
                        && !"GROUND_COMBAT_RESULT".equals(spec.key())
                        && !"DEFEAT_ENDING".equals(spec.key())
                        && !"VICTORY_ENDING".equals(spec.key())) {
                    orderedKeys.add(spec.key());
                }
            }
            orderedKeys.add("CARGO_MANIFEST_ORBIT");
            orderedKeys.add("DESTINATION_PICKER");
            orderedKeys.add("DESTINATION_PICKER_ZOOMED");
            orderedKeys.add("SPACE_COMBAT");
            orderedKeys.add("SPACE_COMBAT_RESULT");
            orderedKeys.add("GROUND_ASSIGNMENT");
            orderedKeys.add("GROUND_COMBAT");
            orderedKeys.add("GROUND_COMBAT_RESULT");
            orderedKeys.add("DEFEAT_ENDING");
            orderedKeys.add("VICTORY_ENDING");
            for (String key : orderedKeys) {
                ScreenSpec spec = VECTORS.screensByKey().get(key);
                if (!spec.backdropPath().isEmpty()) {
                    assertThat(admitted.findMember(spec.backdropPath())).isPresent();
                }
                if ("ENTRY_MENU".equals(spec.key())
                        || "HERO_SELECTION".equals(spec.key())
                        || "ENTRY_DISK".equals(spec.key())) {
                    var preSession = PlaySession.create(
                            catalogue,
                            NewGameSeedLoader.loadStandard(catalogue),
                            prefs,
                            MediaManifestLoader.loadDefault(),
                            new FileSaveStorage(tempDir.resolve(spec.key())));
                    var preApp = DesktopApplication.forTesting(preSession, prefs, PreferencesPersistence.ephemeral());
                    try {
                        navigateToVectorScreen(preApp, preSession, spec.key(), 1);
                        preApp.renderCpuFrameForTesting();
                        assertThat(preSession.projection().activeScreen())
                                .isNotEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);
                    } finally {
                        preApp.dispose();
                    }
                    continue;
                }
                if ("SPACE_COMBAT".equals(spec.key()) || "SPACE_COMBAT_RESULT".equals(spec.key())) {
                    var spaceStorage = new FileSaveStorage(tempDir.resolve(spec.key()));
                    var spaceSession = PlaySession.forMediaTesting(
                            catalogue,
                            NewGameSeedLoader.loadStandard(catalogue),
                            prefs,
                            MediaManifestLoader.loadDefault(),
                            450L,
                            spaceStorage);
                    var spaceApp =
                            DesktopApplication.forTesting(spaceSession, prefs, PreferencesPersistence.ephemeral());
                    try {
                        enterSpaceCombat(spaceSession, spaceStorage);
                        if ("SPACE_COMBAT_RESULT".equals(spec.key())) {
                            spaceSession
                                    .gateway()
                                    .submit(CommandEnvelope.of(
                                            spaceSession.sessionId(),
                                            CommandSource.HEADLESS,
                                            new GameCommand.RetreatFromSpaceCombat()));
                            spaceApp.renderCpuFrameForTesting();
                            assertThat(spaceSession.projection().activeScreen())
                                    .isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
                        } else {
                            spaceApp.renderCpuFrameForTesting();
                            assertThat(spaceSession.projection().activeScreen())
                                    .isEqualTo(NavigationScreen.SPACE_COMBAT);
                        }
                    } finally {
                        spaceApp.dispose();
                    }
                    continue;
                }
                if ("GROUND_ASSIGNMENT".equals(spec.key())
                        || "GROUND_COMBAT".equals(spec.key())
                        || "GROUND_COMBAT_RESULT".equals(spec.key())
                        || "DEFEAT_ENDING".equals(spec.key())
                        || "VICTORY_ENDING".equals(spec.key())) {
                    var groundStorage = new FileSaveStorage(tempDir.resolve(spec.key()));
                    var groundSession = PlaySession.forMediaTesting(
                            catalogue,
                            NewGameSeedLoader.loadStandard(catalogue),
                            prefs,
                            MediaManifestLoader.loadDefault(),
                            451L,
                            groundStorage);
                    var groundApp =
                            DesktopApplication.forTesting(groundSession, prefs, PreferencesPersistence.ephemeral());
                    try {
                        navigateToVectorScreen(groundApp, groundSession, spec.key(), 1, groundStorage);
                        groundApp.renderCpuFrameForTesting();
                        assertThat(groundSession.projection().activeScreen())
                                .isEqualTo(NavigationScreen.valueOf(spec.key()));
                    } finally {
                        groundApp.dispose();
                    }
                    continue;
                }
                navigateToVectorScreen(app, session, spec.key(), 1);
                app.renderCpuFrameForTesting();
                assertThat(session.projection().activeScreen()).isNotEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);
            }
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Star Map centre planet hotspot, system tabs geometry, and direct stock satellite button route accurately")
    void starMapHitboxesSystemTabsAndSatelliteToolbarRouteAccurately() {
        List<ScreenHotspot> tabs =
                SurveyScreenHotspots.starMapSystemTabs(List.of("AMNESTY", "PHOENIX", "MIRACH", "ANTARES", "ORIONIS"));
        assertThat(tabs).hasSize(5);
        assertThat(tabs.get(0).bounds()).isEqualTo(PackedHitRect.of(256, 49, 64, 19));
        assertThat(tabs.get(4).bounds()).isEqualTo(PackedHitRect.of(256, 125, 64, 19));

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                49L,
                SaveStorage.unavailable());
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenStarMap()));
            app.uiState().survey().setStarMapZoomedBodyId("amnesty.p5");
            // Top-left corner of centre anchor (144, 108) misses Apollo orbit and identifies New Earth with cursor 5.
            hoverScene(app, 144, 108);
            assertThat(app.uiState().hoverCaption()).isEqualTo("New Earth");
            assertThat(app.uiState().cursorId()).isEqualTo(5);
            // Left click on centre planet opens Colony Surface.
            clickScene(app, 144, 108);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Survey edge cases enforce moon parent map zoom, UNKNOWN slot 14, away-dev pause, Credits/SZATELIT focus/quicksave guards, scroll hold, and 100-entry message ring")
    void surveyRedTeamEdgeCasesAndStateGuardsHold(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var improvements = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
        var session = PlaySession.forSyntheticTesting(
                catalogue, NewGameSeedLoader.loadStandard(catalogue), improvements, 51L, new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);

            // 1. CMD_BODY_GALACTIC_MAP (46) from COLONY_INFO on Apollo moon zooms parent New Earth.
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.SelectBody("amnesty.p5.m1")));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenColonyInfo()));
            clickScene(app, 70, 16); // Toolbar slot 2: CMD_BODY_GALACTIC_MAP (46)
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);
            assertThat(app.uiState().survey().starMapZoomedBodyId()).isEqualTo("amnesty.p5");

            // 2. RESEARCH UNKNOWN slots (including unrevealed slot 14) ignore clicks without changing selection.
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenResearch()));
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().survey().researchSelectedSlot()).isZero();
            app.uiState().survey().setResearchSelectedSlot(3);
            hoverScene(app, 130, 90); // slot 15 (col 4, row 2): unknown -> no hover caption
            assertThat(app.uiState().hoverCaption()).isEmpty();
            clickScene(app, 130, 90);
            assertThat(app.uiState().survey().researchSelectedSlot()).isEqualTo(3);
            hoverScene(app, 100, 90); // slot 14 (col 3, row 2): unrevealed -> "Unknown"
            assertThat(app.uiState().hoverCaption()).isEqualTo("Unknown");
            clickScene(app, 100, 90);
            assertThat(app.uiState().survey().researchSelectedSlot()).isEqualTo(3);
            assertThat(((CampaignView.Active) session.projection().campaign())
                            .economy()
                            .research()
                            .activeInventionId())
                    .isEmpty();

            // 3. Away developer pauses CD spin animation across ticks while hired (isolated session).
            var awaySession = PlaySession.forSyntheticTesting(
                    catalogue, NewGameSeedLoader.loadStandard(catalogue), improvements, 52L, SaveStorage.unavailable());
            var awayApp = DesktopApplication.forTesting(
                    awaySession, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
            try {
                enterCommandRoom(awaySession);
                awaySession
                        .gateway()
                        .submit(CommandEnvelope.of(
                                awaySession.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.HireCandidate("thomas-dempsey")));
                awaySession
                        .gateway()
                        .submit(CommandEnvelope.of(
                                awaySession.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenResearch()));
                awaySession
                        .gateway()
                        .submit(CommandEnvelope.of(
                                awaySession.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.ToggleResearch("satellite")));
                awaySession
                        .gateway()
                        .submit(CommandEnvelope.of(
                                awaySession.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenPersonnel()));
                awaySession
                        .gateway()
                        .submit(CommandEnvelope.of(
                                awaySession.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.RequestCourseQuote(StaffRole.DEVELOPER, 1)));
                awaySession
                        .gateway()
                        .submit(CommandEnvelope.of(
                                awaySession.sessionId(), CommandSource.HEADLESS, new GameCommand.ConfirmCourseQuote()));
                awaySession
                        .gateway()
                        .submit(CommandEnvelope.of(
                                awaySession.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenResearch()));
                var ecoAway = ((CampaignView.Active) awaySession.projection().campaign()).economy();
                assertThat(ecoAway.research().developerHiredWithExperience()).isTrue();
                assertThat(ecoAway.research().developerAvailable()).isFalse();
                awayApp.renderCpuFrameForTesting();
                int initialSpin = awayApp.uiState().survey().researchSpinFrameIndex();
                for (int t = 0; t < 10; t++) {
                    awayApp.stepAnimationFrameForTesting();
                }
                assertThat(awayApp.uiState().survey().researchSpinFrameIndex()).isEqualTo(initialSpin);
            } finally {
                awayApp.dispose();
            }

            // 4. Credits subscreen suppresses Disk focus targets; OK_BUY outside editor does not flip picture mode.
            app.uiState().survey().setInfoBuyShowPicture(false);
            SurveyDesktopInput.handleToolbarCommand(
                    app, app.uiState(), NavigationScreen.INFO_BUY, ToolbarCommand.OK_BUY);
            assertThat(app.uiState().survey().isInfoBuyShowPicture()).isFalse();
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenCampaignDisk()));
            app.uiState().survey().setCreditsSubscreenActive(true);
            assertThat(KeyboardFocusController.computeFocusTargets(app, session.projection(), app.uiState()))
                    .hasSize(1);
            app.uiState().survey().setCreditsSubscreenActive(false);

            // 5. INFO_BUY Select scroll arrow hold updates listTop smoothly via stepContinuousPointerHold.
            app.uiState().survey().setInfoBuyListMode(true);
            app.uiState().survey().beginInfoBuyScrollHold(1, 20);
            assertThat(app.uiState().survey().infoBuyListTop()).isEqualTo(1);
            for (int i = 0; i < 6; i++) {
                app.uiState().survey().stepInfoBuyScrollHold(1, 20);
            }
            assertThat(app.uiState().survey().infoBuyListTop()).isEqualTo(2);

            // 6. SZATELIT overlay blocks F5/F11 quick-save even with AUTOSAVE active and dismisses instead.
            enterCommandRoom(session);
            ensureSatelliteInStock(session);
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.SelectBody("amnesty.p5.m1")));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenColonyInfo()));
            clickScene(app, 160, 16); // Launch satellite -> SZATELIT active
            assertThat(app.uiState().survey().isSatelliteAnimActive()).isTrue();
            long revBeforeF11 = session.projection().revision();
            app.processKeyDown(Input.Keys.F11, false);
            assertThat(app.uiState().survey().isSatelliteAnimActive()).isFalse();
            assertThat(session.projection().revision()).isEqualTo(revBeforeF11);

            // 7. Messages Log 100-entry eviction ring preserves unread count on new tail additions + F7 exit commits.
            var fullRing = new ArrayList<MessageLogEntryView>(100);
            for (int i = 0; i < 100; i++) {
                fullRing.add(new MessageLogEntryView(
                        2927, 1, 1 + (i / 24), i % 24, "EVENT", "", "", LocalisedText.plain("Msg-" + i), 0));
            }
            app.uiState().recordMessagesViewed(fullRing);
            app.uiState().commitViewedMessages();
            var rotatedRing = new ArrayList<MessageLogEntryView>(100);
            rotatedRing.addAll(fullRing.subList(2, 100));
            rotatedRing.add(new MessageLogEntryView(2927, 1, 6, 0, "EVENT", "", "", LocalisedText.plain("Msg-100"), 0));
            rotatedRing.add(new MessageLogEntryView(2927, 1, 6, 1, "EVENT", "", "", LocalisedText.plain("Msg-101"), 0));
            assertThat(app.uiState().messagesReadCutoff(rotatedRing)).isEqualTo(98);

            // Live F7 exit from MESSAGES_LOG commits real messages cleanly via syncScreenTransition.
            app.uiState().resetMessagesReadHistory();
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenMessagesLog()));
            app.renderCpuFrameForTesting();
            var liveMsgs = ((CampaignView.Active) session.projection().campaign())
                    .economy()
                    .messages();
            assertThat(app.uiState().messagesReadCutoff(liveMsgs)).isZero();
            app.processKeyDown(Input.Keys.F7, false); // Switch away to Research via F7
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.RESEARCH);
            assertThat(app.uiState().messagesReadCutoff(liveMsgs)).isEqualTo(liveMsgs.size());

            // 8. Star Map near-to-far overlap ordering prioritises larger-Y frontmost body hotspot.
            var zoomedOutPlacements = StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                    catalogue,
                    (CampaignView.Active) session.projection().campaign(),
                    app.uiState().survey());
            assertThat(zoomedOutPlacements).isNotEmpty();
            // Confirm hotspot insertion matches reverse Z-order of placements when multiple placements exist.
            var starHotspots = SurveyDesktopInput.resolveScreenHotspots(
                    catalogue,
                    (CampaignView.Active) session.projection().campaign(),
                    NavigationScreen.STAR_MAP,
                    app.uiState());
            int lastPlacementLogicalId =
                    zoomedOutPlacements.get(zoomedOutPlacements.size() - 1).logicalId();
            assertThat(starHotspots.get(0).logicalId()).isEqualTo(lastPlacementLogicalId);

            // 9. Buy Qty Editor admits 1..6 shortcuts and Escape cancel while suppressing H clock hold.
            for (int h = 0; h < 600; h++) {
                var act = (CampaignView.Active) session.projection().campaign();
                if (act.resources().credits() >= 780L
                        && act.resources().detoxin() >= 37L
                        && act.resources().energon() >= 31L
                        && act.resources().kremir() >= 12L
                        && act.resources().lepitium() >= 5L) {
                    break;
                }
                advanceOneGameHour(session);
            }
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenInfoBuy()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.OpenManufacturingEditor("satellite")));
            var edBeforeKey = (ManufacturingView.ActiveManufacturingEditorView.Open)
                    ((CampaignView.Active) session.projection().campaign())
                            .economy()
                            .manufacturing()
                            .editor();
            assertThat(edBeforeKey.maxQuantity()).isGreaterThanOrEqualTo(1);
            int counterBeforeKeys = ((CampaignView.Active) session.projection().campaign()).opportunityCounter();
            app.processKeyDown(Input.Keys.H, false);
            assertThat(((CampaignView.Active) session.projection().campaign()).opportunityCounter())
                    .isEqualTo(counterBeforeKeys);
            app.processKeyDown(Input.Keys.NUM_2, false); // Slot 2: ADD ONE
            var edAfterKey = (ManufacturingView.ActiveManufacturingEditorView.Open)
                    ((CampaignView.Active) session.projection().campaign())
                            .economy()
                            .manufacturing()
                            .editor();
            assertThat(edAfterKey.stagedQuantity()).isEqualTo(1);
            app.processKeyDown(Input.Keys.ESCAPE, false); // CMD_CANCEL_BUY (32)
            assertThat(((CampaignView.Active) session.projection().campaign())
                            .economy()
                            .manufacturing()
                            .editor())
                    .isInstanceOf(ManufacturingView.ActiveManufacturingEditorView.None.class);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Star Map skips unknown systems while keeping 1..8 Y slots, Messages Log row 1 starts at y=57, AlienTalk/AlienScene hotspots and toolbars match contract, and in-interaction Disk omits Game Credits")
    void knownSystemsMessagesYAlienTalkSceneAndSuspendedDiskVectorsHold(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();

        // 1. Star Map tabs skip unknown systems while preserving 1..8 vertical alignment.
        List<ScreenHotspot> filteredTabs = SurveyScreenHotspots.starMapSystemTabs(List.of("AMNESTY", "", "MIRACH"));
        assertThat(filteredTabs).hasSize(2);
        assertThat(filteredTabs.get(0).logicalId()).isEqualTo(1);
        assertThat(filteredTabs.get(0).bounds()).isEqualTo(PackedHitRect.of(256, 49, 64, 19));
        assertThat(filteredTabs.get(1).logicalId()).isEqualTo(3);
        assertThat(filteredTabs.get(1).bounds()).isEqualTo(PackedHitRect.of(256, 87, 64, 19));

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var storage = new FileSaveStorage(tempDir.resolve("diplomacy-vectors"));
        var prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true))
                .withMediaDirectory(floppyDir);
        var session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                47L,
                storage);
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);

            // 2. Ensure at least one Messages Log entry exists, then verify Descriptor 11 row 1 renders at y = 57 while
            // clearing y = 48 border.
            ensureSatelliteResearched(session);
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenMessagesLog()));
            app.renderCpuFrameForTesting();
            IndexedCanvas msgCanvas = app.presenter().canvas();
            boolean row48Clean = true;
            for (int x = 10; x < 310; x++) {
                int px = msgCanvas.pixelAt(x, 48);
                if (px == 0xFC || px == 0xF9) {
                    row48Clean = false;
                    break;
                }
            }
            assertThat(row48Clean).isTrue();
            boolean row57HasGlyph = false;
            for (int y = 57; y < 65 && !row57HasGlyph; y++) {
                for (int x = 10; x < 310; x++) {
                    if (msgCanvas.pixelAt(x, y) == 0xFC) {
                        row57HasGlyph = true;
                        break;
                    }
                }
            }
            assertThat(row57HasGlyph).isTrue();
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToCommandRoom()));

            // 3. Seed Meeting 1 (Kalls Talk 2) + PHOENIX & AMNESTY discovered + deviceRevealed=true for Star Map
            // switch.
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.HireCandidate("thomas-dempsey")));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenCampaignDisk()));
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.RequestSave(1, "vector-base")))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            CampaignSnapshot base =
                    ((SaveStorage.LoadResult.Loaded) storage.read(new SaveSlot.ManualSlot(1), catalogue)).snapshot();

            CampaignSnapshot talkSnap = patchDiplomacySnapshot(
                    base,
                    true,
                    true,
                    true,
                    StoryClockState.builder()
                            .jaanosianMeeting1Timer(1)
                            .jaanosianMeeting2Timer(100)
                            .jaanosianSosTimer(200)
                            .jaanosianFallTimer(300)
                            .deviceRevealed(true)
                            .build());
            storage.write(new SaveSlot.ManualSlot(2), SaveKind.MANUAL, talkSnap);
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenCampaignDisk()));
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.LoadSave(new SaveSlot.ManualSlot(2))))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);

            // SwitchStarMapSystem works via Phoenix tab at y=68..86.
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenStarMap()));
            hoverScene(app, 280, 77);
            assertThat(app.uiState().hoverCaption()).isEqualTo("PHOENIX");
            clickScene(app, 280, 77);
            assertThat(((CampaignView.Active) session.projection().campaign())
                            .economy()
                            .starMap()
                            .selectedSystemId())
                    .isEqualTo("phoenix");
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToCommandRoom()));

            // Advance 1 hour -> Meeting 1 enters ALIEN_TALK(2) directly when Communicator is DONE & Developer hired.
            advanceOneGameHour(session);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);

            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState()))
                    .isEqualTo(ToolbarSlots.of(ToolbarCommand.DISK_OPERATIONS));
            hoverScene(app, 260, 40);
            assertThat(app.uiState().hoverCaption()).isEmpty();
            for (int[] c : new int[][] {{6, 134}, {215, 134}, {6, 196}, {215, 196}}) {
                hoverScene(app, c[0], c[1]);
                assertThat(app.uiState().hoverCaption()).isEqualTo("Talking");
            }
            for (int[] m : new int[][] {{5, 134}, {216, 134}, {6, 133}, {6, 197}}) {
                hoverScene(app, m[0], m[1]);
                assertThat(app.uiState().hoverCaption()).isEmpty();
            }

            // 4. Slot 1 opens in-interaction Disk 12 with toolbar [24, 47, 48, 0, 73] & Esc from SAVE stays on Disk 12.
            clickScene(app, 20, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState()))
                    .isEqualTo(ColonyScreenHotspots.diskToolbar(true, true));
            clickScene(app, 168, 16); // Slot 4 disabled
            assertThat(app.uiState().survey().isCreditsSubscreenActive()).isFalse();
            clickScene(app, 120, 16); // Slot 3 SAVE -> Esc stays on Disk 12
            assertThat(app.uiState().inlineEditorKind()).isEqualTo(DesktopUiState.InlineEditorKind.DISK_SAVE_NAME);
            app.processKeyDown(Input.Keys.ESCAPE, false);
            assertThat(app.uiState().inlineEditorKind()).isEqualTo(DesktopUiState.InlineEditorKind.NONE);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            clickScene(app, 20, 16); // Slot 1 exits back to suspended ALIEN_TALK
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);

            // 5. Trigger ALIEN_SCENE(1) via Morgrul Fall line 11 -> empty toolbar, full-screen hotspot, click
            // dismissal.
            CampaignSnapshot fallSnap = patchDiplomacySnapshot(
                    base,
                    true,
                    false,
                    false,
                    StoryClockState.builder()
                            .jaanosianMeeting1Done(true)
                            .jaanosianMeeting2Done(true)
                            .jaanosianSosDone(true)
                            .jaanosianFallTimer(1)
                            .build());
            storage.write(new SaveSlot.ManualSlot(3), SaveKind.MANUAL, fallSnap);
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenCampaignDisk()));
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.LoadSave(new SaveSlot.ManualSlot(3))))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            advanceOneGameHour(session);
            acknowledgePendingNotice(session);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_SCENE);
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState()))
                    .isEqualTo(ToolbarSlots.empty());
            hoverScene(app, 260, 40);
            assertThat(app.uiState().hoverCaption()).isEmpty();
            assertThat(ColonyScreenHotspots.alienSceneHotspots().getFirst().bounds())
                    .isEqualTo(PackedHitRect.of(0, 0, 320, 200));
            clickScene(app, 160, 100);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        } finally {
            app.dispose();
        }
    }

    private static CampaignSnapshot patchDiplomacySnapshot(
            CampaignSnapshot base,
            boolean communicatorDone,
            boolean hyperspaceDriveDone,
            boolean discoverPhoenix,
            StoryClockState clocks) {
        var inventions =
                new ArrayList<CampaignSnapshot.InventionEntry>(base.inventions().size());
        for (var inv : base.inventions()) {
            if (communicatorDone && "communicator".equals(inv.id().value())) {
                inventions.add(new CampaignSnapshot.InventionEntry(inv.id(), ResearchKnowledge.DONE, -1));
            } else if (hyperspaceDriveDone && "hyperspace-drive".equals(inv.id().value())) {
                inventions.add(new CampaignSnapshot.InventionEntry(inv.id(), ResearchKnowledge.DONE, -1));
            } else {
                inventions.add(inv);
            }
        }
        var systems = new LinkedHashMap<>(base.universe().systems());
        if (discoverPhoenix) {
            var phoenixId = base.universe().systems().keySet().stream()
                    .filter(s -> "phoenix".equals(s.value()))
                    .findFirst()
                    .orElseThrow();
            systems.put(phoenixId, SystemKnowledge.EXPLORED);
        }
        var universe = new CampaignSnapshot.UniverseKnowledge(
                base.universe().names(),
                systems,
                base.universe().planets(),
                base.universe().bodies());
        RetainedEconomyState eco = base.strategic().economy();
        RetainedEconomyState patchedEco = eco.toBuilder()
                .interaction(new SettledInteraction.None())
                .selectedStarMapSystemId("amnesty")
                .starterTasks(List.of())
                .treasuryCarry(eco.treasuryCarry())
                .remoteOres(eco.remoteOres())
                .storageAlertState(eco.storageAlertState())
                .colonyDetails(eco.colonyDetails())
                .personnel(eco.personnel())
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
                .storyClocks(clocks)
                .build();
        OpeningRecords recs = base.strategic().records();
        var jaanosianId = base.strategic().politics().factions().stream()
                .map(f -> f.id())
                .filter(id -> "jaanosian".equals(id.value()))
                .findFirst()
                .orElseThrow();
        var politics = base.strategic().politics().withRelation(jaanosianId, FactionRelation.NEUTRAL);
        var strategic = new StrategicState(politics, base.strategic().forces(), recs, patchedEco);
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
                base.facilities(),
                base.facilityAllocatorLastSequence(),
                inventions,
                base.noticeAllocatorLastSequence(),
                strategic);
    }

    private static void verifyEntryMenuBandCornersAndMisses(int bandId, int x1, int y1, int x2, int y2) {
        int[][] corners = {{x1, y1}, {x2, y1}, {x1, y2}, {x2, y2}};
        NavigationScreen expected = switch (bandId) {
            case 1 -> NavigationScreen.NEW_GAME_SETUP;
            case 2 -> NavigationScreen.ENTRY_DISK;
            case 3 -> NavigationScreen.EXITED;
            default -> throw new IllegalArgumentException("Unexpected band: " + bandId);
        };
        for (int[] c : corners) {
            var app = newMenuApp();
            try {
                clickScene(app, c[0], c[1]);
                assertThat(app.session().projection().activeScreen()).isEqualTo(expected);
            } finally {
                app.dispose();
            }
        }
        int[][] misses = {{x1 - 1, y1}, {x2 + 1, y1}, {x1, y1 - 1}, {x1, y2 + 1}};
        for (int[] miss : misses) {
            var app = newMenuApp();
            try {
                clickScene(app, miss[0], miss[1]);
                assertThat(app.session().projection().activeScreen()).isNotEqualTo(expected);
                boolean inOtherBand = false;
                for (RectSpec other : VECTORS.screensByKey().get("ENTRY_MENU").hotspots()) {
                    if (other.id() != bandId
                            && miss[0] >= other.x1()
                            && miss[0] <= other.x2()
                            && miss[1] >= other.y1()
                            && miss[1] <= other.y2()) {
                        inOtherBand = true;
                    }
                }
                if (!inOtherBand) {
                    assertThat(app.session().projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);
                }
            } finally {
                app.dispose();
            }
        }
    }

    private static void verifyHeroSelectionCornersAndMisses(int halfId, int x1, int y1, int x2, int y2) {
        HeroId expectedHero = halfId == 1 ? HeroId.HERO_TWO : HeroId.HERO_ONE;
        int[][] corners = {{x1, y1}, {x2, y1}, {x1, y2}, {x2, y2}};
        for (int[] c : corners) {
            var session = newHeroSession();
            var app = DesktopApplication.forTesting(
                    session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
            try {
                clickScene(app, c[0], c[1]);
                assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
                assertThat(((CampaignView.Active) session.projection().campaign()).hero())
                        .isEqualTo(expectedHero);
            } finally {
                app.dispose();
            }
        }
        int[][] misses = {{x1 - 1, y1}, {x2 + 1, y1}, {x1, y1 - 1}, {x1, y2 + 1}};
        for (int[] miss : misses) {
            var vp = new SceneViewport(320, 200, VP_W, VP_H);
            if (miss[0] < 0 || miss[0] >= 320 || miss[1] < 0 || miss[1] >= 200) {
                var mapped = vp.sceneToViewport(miss[0] + 0.5, miss[1] + 0.5);
                assertThat(vp.viewportToScene(mapped.x(), mapped.y())).isEmpty();
                continue;
            }
            var session = newHeroSession();
            var app = DesktopApplication.forTesting(
                    session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
            try {
                clickScene(app, miss[0], miss[1]);
                assertThat(((CampaignView.Active) session.projection().campaign()).hero())
                        .isNotEqualTo(expectedHero);
            } finally {
                app.dispose();
            }
        }
    }

    private static String assertHotspotHitAtCorner(
            DesktopApplication app, String screenKey, int hotspotId, String label, int sx, int sy) {
        SessionProjection projection = app.session().gateway().readProjection();
        DesktopUiState ui = app.uiState();
        List<ScreenHotspot> activeHotspots = DesktopInputRouter.activeScreenHotspots(app, projection, ui);
        ScreenHotspotTable.HotspotResult resolved =
                resolvePriorityAt(app.session().catalogue(), projection, ui, activeHotspots, sx, sy);
        assertThat(resolved)
                .as("Corner (%d,%d) on %s hotspot %d must resolve to a Screen hotspot", sx, sy, screenKey, hotspotId)
                .isInstanceOf(ScreenHotspotTable.HotspotResult.Screen.class);
        int hitIdx = ((ScreenHotspotTable.HotspotResult.Screen) resolved).index();
        int expectedLogicalId;
        if (("CAMPAIGN_DISK".equals(screenKey) || "ENTRY_DISK".equals(screenKey)) && hotspotId == 15) {
            expectedLogicalId = 5;
        } else if ("SPACE_LOCAL_BAR".equals(screenKey) && hotspotId == 6 && sx <= 72 && sy >= 129) {
            expectedLogicalId = 4;
        } else if ("COMMAND_ROOM".equals(screenKey) && hotspotId == 2 && sx >= 245 && sy >= 103) {
            // Pilot (1, x=245..294, y=103..199) shares column 245 with Builder (2) and wins by lower index.
            expectedLogicalId = 1;
        } else if ("COMMAND_ROOM".equals(screenKey) && hotspotId == 4 && sx >= 77 && sy <= 170) {
            // Fighter (3, x=77..133, y=87..170) overlaps Developer (4, x=43..91, y=105..199) and wins by lower index.
            expectedLogicalId = 3;
        } else if ("RESEARCH".equals(screenKey) && ((hotspotId - 1) % 5) == 1 && sx <= 31) {
            // Leftmost col 0 slots [0..31] overlap col 1 [30..61] by 2 pixels in priority order.
            expectedLogicalId = hotspotId - 1;
        } else if ("INFO_BUY_SELECT".equals(screenKey) && (hotspotId == 4 || hotspotId == 6) && sx <= 115) {
            // List panel hotspot 2 [12..115] takes priority over right-side scroll corners [114..125].
            expectedLogicalId = 2;
        } else if ("SHIP_INFO".equals(screenKey) && hotspotId == 4 && sy == 76) {
            expectedLogicalId = 3;
        } else if ("SHIP_INFO".equals(screenKey) && hotspotId == 35 && sx == 48) {
            expectedLogicalId = 11;
        } else {
            expectedLogicalId = hotspotId;
        }
        assertThat(activeHotspots.get(hitIdx).logicalId())
                .as("Corner (%d,%d) on %s expected logicalId %d", sx, sy, screenKey, expectedLogicalId)
                .isEqualTo(expectedLogicalId);

        String actual = ui.hoverCaption();
        switch (screenKey) {
            case "PERSONNEL_COMMANDERS" -> {
                List<String> expectedNames = ((CampaignView.Active) projection.campaign())
                        .economy().personnel().candidates().stream()
                                .filter(c -> c.role() == ui.selectedHireRole())
                                .map(c -> DesktopDialogueTextCatalogue.candidateDisplayName(c.id()))
                                .toList();
                assertThat(actual).isEqualTo(expectedNames.get(hotspotId - 1));
            }
            case "COLONY_SURFACE_MAP" -> {
                assertThat(actual.trim()).isEqualToIgnoringCase(label.trim());
                int expectedCursor = switch (hotspotId) {
                    case 6 -> 1;
                    case 7 -> 2;
                    case 8 -> 3;
                    case 9 -> 4;
                    default -> 0;
                };
                assertThat(ui.cursorId()).isEqualTo(expectedCursor);
            }
            case "CAMPAIGN_DISK", "ENTRY_DISK" -> {
                if (hotspotId == 5 || hotspotId == 15) {
                    clickScene(app, sx, sy);
                    boolean autosave =
                            ("CAMPAIGN_DISK".equals(screenKey) || "ENTRY_DISK".equals(screenKey)) && hotspotId == 15;
                    int expectedRow = Math.clamp((sy - (autosave ? 58 : 64)) / 9 + 1, 1, autosave ? 13 : 12);
                    assertThat(ui.diskSelectedSlot()).isEqualTo(expectedRow);
                } else {
                    assertThat(actual).isEqualToIgnoringCase(label);
                }
            }
            case "COMMAND_ROOM" -> {
                if (expectedLogicalId <= 4) {
                    StaffRole role = DesktopDialogueTextCatalogue.staffRoleForKind(expectedLogicalId);
                    String appointedId = ((CampaignView.Active) projection.campaign())
                            .economy()
                            .personnel()
                            .appointments()
                            .get(role);
                    assertThat(appointedId).isNotNull();
                    assertThat(actual).isEqualTo(DesktopDialogueTextCatalogue.candidateDisplayName(appointedId));
                } else {
                    assertThat(actual).isEqualToIgnoringCase(label);
                }
            }
            case "SPACE_LOCAL_BAR" -> {
                // Informer (4, [0,129,72,199]) overlaps Bartender (6, [31,77,85,145]) and wins by lower index
                String expectedLabel = (hotspotId == 6 && sx <= 72 && sy >= 129) ? "Informer" : label;
                assertThat(actual).isEqualToIgnoringCase(expectedLabel);
            }
            case "RESEARCH" -> {
                var projects = ((CampaignView.Active) projection.campaign())
                        .economy()
                        .research()
                        .projects();
                var proj = expectedLogicalId - 1 < projects.size() ? projects.get(expectedLogicalId - 1) : null;
                String expectedLabel = (proj == null || proj.knowledge() == ResearchKnowledge.UNKNOWN)
                        ? (expectedLogicalId == 14 ? "Unknown" : "")
                        : DesktopResearchAndLogTextCatalogue.inventionResearchName(
                                app.session().catalogue(), proj.inventionId());
                assertThat(actual).isEqualToIgnoringCase(expectedLabel);
            }
            case "INFO_BUY_SELECT" -> {
                String expectedLabel = expectedLogicalId == 2 ? "" : label;
                assertThat(actual).isEqualToIgnoringCase(expectedLabel);
            }
            case "SHIP_INFO" -> {
                String expectedLabel = switch (expectedLogicalId) {
                    case 3, 35 -> "Amnesty Trade";
                    case 11 -> "";
                    default -> label;
                };
                assertThat(actual).isEqualToIgnoringCase(expectedLabel);
            }
            default -> assertThat(actual).isEqualToIgnoringCase(label);
        }
        return actual;
    }

    private static void assertMissLeavesHotspotInactive(
            DesktopApplication app, String screenKey, int hotspotId, String actualInsideCaption, int mx, int my) {
        if ("COLONY_SURFACE_MAP".equals(screenKey)) {
            int expectedCursor = switch (hotspotId) {
                case 6 -> 1;
                case 7 -> 2;
                case 8 -> 3;
                case 9 -> 4;
                default -> 0;
            };
            if (expectedCursor != 0) {
                assertThat(app.uiState().cursorId()).isNotEqualTo(expectedCursor);
            }
        }
        SessionProjection projection = app.session().gateway().readProjection();
        DesktopUiState ui = app.uiState();
        List<ScreenHotspot> activeHotspots = DesktopInputRouter.activeScreenHotspots(app, projection, ui);
        ScreenHotspotTable.HotspotResult resolved =
                resolvePriorityAt(app.session().catalogue(), projection, ui, activeHotspots, mx, my);
        int testedLogicalId = (("CAMPAIGN_DISK".equals(screenKey) || "ENTRY_DISK".equals(screenKey)) && hotspotId == 15)
                ? 5
                : hotspotId;
        if (resolved instanceof ScreenHotspotTable.HotspotResult.Screen(int hitIdx)) {
            assertThat(activeHotspots.get(hitIdx).logicalId())
                    .as("Miss point (%d,%d) on %s must not hit tested hotspot %d", mx, my, screenKey, hotspotId)
                    .isNotEqualTo(testedLogicalId);
        }

        ScreenSpec screen = VECTORS.screensByKey().get(screenKey);
        boolean hitsOtherVector = false;
        for (RectSpec other : screen.hotspots()) {
            boolean sameSlotFamily = other.id() == hotspotId
                    || (hotspotId == 5 && other.id() == 15)
                    || (hotspotId == 15 && other.id() == 5);
            if (!sameSlotFamily && mx >= other.x1() && mx <= other.x2() && my >= other.y1() && my <= other.y2()) {
                hitsOtherVector = true;
                break;
            }
        }
        boolean hitsChrome = my <= 32 || (mx >= 218 && mx <= 319 && my >= 34 && my <= 45);
        boolean hitsShipInfoLedGrid =
                "SHIP_INFO".equals(screenKey) && (mx % 48) < 16 && mx >= 0 && mx < 192 && my >= 60 && my <= 188;
        if (!hitsOtherVector && !hitsShipInfoLedGrid && !hitsChrome) {
            assertThat(resolved)
                    .as(
                            "Unclaimed miss point (%d,%d) on %s hotspot %d must resolve to HotspotResult.Miss",
                            mx, my, screenKey, hotspotId)
                    .isInstanceOf(ScreenHotspotTable.HotspotResult.Miss.class);
            if ("CAMPAIGN_DISK".equals(screenKey) || "ENTRY_DISK".equals(screenKey)) {
                int before = ui.diskSelectedSlot();
                clickScene(app, mx, my);
                assertThat(ui.hoverCaption()).isEmpty();
                assertThat(ui.diskSelectedSlot()).isEqualTo(before);
            } else {
                assertThat(ui.hoverCaption()).isEmpty();
                if (!actualInsideCaption.isEmpty()) {
                    assertThat(ui.hoverCaption()).isNotEqualToIgnoringCase(actualInsideCaption);
                }
            }
        }
    }

    private static ScreenHotspotTable.HotspotResult resolvePriorityAt(
            DefinitionCatalogue catalogue,
            SessionProjection projection,
            DesktopUiState ui,
            List<ScreenHotspot> activeHotspots,
            int sx,
            int sy) {
        ToolbarSlots toolbarCmds = DesktopToolbarResolver.activeToolbar(catalogue, projection, ui);
        boolean hasSecondPage = toolbarCmds.hasPageTwo();
        NavigationScreen screen = projection.activeScreen();
        boolean clockLive = screen != NavigationScreen.ENTRY_DISK
                && screen != NavigationScreen.CAMPAIGN_DISK
                && screen != NavigationScreen.COLONISATION
                && screen != NavigationScreen.DESTINATION_PICKER
                && screen != NavigationScreen.NEW_FLEET_GROUP
                && screen != NavigationScreen.ALIEN_TALK
                && screen != NavigationScreen.ALIEN_SCENE
                && screen != NavigationScreen.SPACE_COMBAT
                && screen != NavigationScreen.SPACE_COMBAT_RESULT
                && screen != NavigationScreen.GROUND_ASSIGNMENT
                && screen != NavigationScreen.GROUND_COMBAT
                && screen != NavigationScreen.GROUND_COMBAT_RESULT
                && screen != NavigationScreen.DEFEAT_ENDING
                && screen != NavigationScreen.VICTORY_ENDING
                && !(screen == NavigationScreen.PERSONNEL
                        && ui.personnelSubscreen() == DesktopUiState.PersonnelSubscreen.ADVISOR_DIALOGUE)
                && !(screen == NavigationScreen.SPACE_LOCAL
                        && projection.campaign() instanceof CampaignView.Active active
                        && active.economy().spaceLocal().pendingOffer()
                                instanceof SpaceLocalView.PendingOfferView.Active)
                && projection.campaign() instanceof CampaignView.Active;
        List<PackedHitRect> rects =
                activeHotspots.stream().map(ScreenHotspot::bounds).toList();
        return ScreenHotspotTable.resolvePriority(sx, sy, ui.toolbarPage() + 1, hasSecondPage, clockLive, rects);
    }

    private static void navigateToVectorScreen(
            DesktopApplication app, PlaySession session, String screenKey, int hotspotId) {
        navigateToVectorScreen(app, session, screenKey, hotspotId, null);
    }

    private static void navigateToVectorScreen(
            DesktopApplication app, PlaySession session, String screenKey, int hotspotId, SaveStorage storage) {
        if ("GROUND_ASSIGNMENT".equals(screenKey)) {
            enterGroundAssignment(session, storage);
            return;
        }
        if ("GROUND_COMBAT".equals(screenKey)) {
            enterGroundCombat(session, storage);
            return;
        }
        if ("GROUND_COMBAT_RESULT".equals(screenKey)) {
            enterGroundCombatResult(session, storage);
            return;
        }
        if ("DEFEAT_ENDING".equals(screenKey)) {
            enterDefeatEnding(session, storage);
            return;
        }
        if ("VICTORY_ENDING".equals(screenKey)) {
            enterVictoryEnding(session, storage);
            return;
        }
        if ("ENTRY_MENU".equals(screenKey)) {
            return;
        }
        if ("ENTRY_DISK".equals(screenKey)) {
            clickScene(app, 160, 90);
            return;
        }
        if ("HERO_SELECTION".equals(screenKey)) {
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenNewGameSetup()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.AdvanceFromNewGameSetup()));
            return;
        }
        enterCommandRoom(session);
        app.uiState().survey().resetAll();
        switch (screenKey) {
            case "COMMAND_ROOM" -> {
                if (hotspotId <= 4) {
                    hireFirstCandidate(session, StaffRole.PILOT);
                    hireFirstCandidate(session, StaffRole.BUILDER);
                    hireFirstCandidate(session, StaffRole.FIGHTER);
                    hireFirstCandidate(session, StaffRole.DEVELOPER);
                }
            }
            case "PERSONNEL_COMMANDERS" -> {
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenPersonnel()));
                app.uiState().enterCommandersFromRoom();
            }
            case "PERSONNEL_ADVISOR" -> {
                hireFirstCandidate(session, StaffRole.BUILDER);
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenPersonnel()));
                app.uiState().enterAdvisorFromRoom(2);
            }
            case "COLONY_SURFACE_MAP" -> {
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenColonySurface()));
                app.uiState().setSurfaceShowingMine(false);
                app.uiState().setSurfaceMode(DesktopUiState.SurfaceMode.BROWSE);
            }
            case "COLONY_SURFACE_INFO" -> {
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenColonySurface()));
                app.uiState().setSurfaceShowingMine(false);
                app.uiState().setSurfaceMode(DesktopUiState.SurfaceMode.CATALOGUE_INFO);
            }
            case "COLONY_SURFACE_INSPECT" -> {
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenColonySurface()));
                app.uiState().setSurfaceShowingMine(false);
                app.uiState().setSurfaceMode(DesktopUiState.SurfaceMode.INSPECT);
                if (session.projection().campaign() instanceof CampaignView.Active active
                        && !active.economy().facilities().isEmpty()) {
                    app.uiState()
                            .setInspectedFacilityId(
                                    active.economy().facilities().getFirst().facilityId());
                }
            }
            case "COLONY_SURFACE_MINE" -> {
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenColonySurface()));
                app.uiState().setSurfaceShowingMine(true);
            }
            case "COLONY_INFO_MODE0" -> {
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenColonyInfo()));
                app.uiState().setColonyInfoMode(0);
            }
            case "COLONY_INFO_OVERLAY" -> {
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenColonyInfo()));
                app.uiState().setColonyInfoMode(3);
            }
            case "SPACE_LOCAL_BAR" -> {
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenSpaceLocal()));
            }
            case "SPACE_LOCAL_TALK" -> {
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenSpaceLocal()));
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.OpenLocalActor(LocalActor.BARTENDER)));
            }
            case "CAMPAIGN_DISK" -> {
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenCampaignDisk()));
            }
            case "RESEARCH" -> {
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenResearch()));
            }
            case "INFO_BUY" -> {
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenInfoBuy()));
            }
            case "INFO_BUY_SELECT" -> {
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenInfoBuy()));
                app.uiState().survey().setInfoBuyListMode(true);
            }
            case "BUY_EDITOR" -> {
                ensureSatelliteResearched(session);
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenInfoBuy()));
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.OpenManufacturingEditor("satellite")));
            }
            case "STAR_MAP" -> {
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenStarMap()));
            }
            case "STAR_MAP_ZOOMED" -> {
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenStarMap()));
                app.uiState().survey().setStarMapZoomedBodyId("amnesty.p5");
            }
            case "COLONY_INFO_WITH_SATELLITE" -> {
                ensureSatelliteInStock(session);
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.SelectBody("amnesty.p5.m1")));
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenColonyInfo()));
            }
            case "COLONISATION" -> {
                ensureColonisationReady(session);
            }
            case "MAIN_COMPUTER" -> {
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenMainComputer()));
            }
            case "MESSAGES_LOG" -> {
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenMessagesLog()));
            }
            case "GAME_CREDITS" -> {
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenCampaignDisk()));
                app.uiState().survey().setCreditsSubscreenActive(true);
            }
            case "SHIP_INFO" -> {
                ensureTradeFleetReady(session, false);
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenShipInfo()));
            }
            case "FLEET_CONTROL" -> {
                ensureTradeFleetReady(session, false);
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenShipInfo()));
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenFleetControl()));
            }
            case "CARGO_MANIFEST" -> {
                ensureTradeFleetReady(session, false);
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenShipInfo()));
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenCargoManifest()));
            }
            case "CARGO_MANIFEST_ORBIT" -> {
                ensureTradeFleetReady(session, true);
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenShipInfo()));
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenCargoManifest()));
            }
            case "DESTINATION_PICKER" -> {
                ensureTradeFleetReady(session, true);
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenShipInfo()));
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenFleetControl()));
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenDestinationPicker()));
            }
            case "DESTINATION_PICKER_ZOOMED" -> {
                ensureTradeFleetReady(session, true);
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenShipInfo()));
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenFleetControl()));
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenDestinationPicker()));
                app.uiState().survey().setStarMapZoomedBodyId("amnesty.p5");
            }
            case "NEW_FLEET_GROUP" -> {
                ensureTradeFleetReady(session, false);
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenShipInfo()));
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenNewFleetEditor()));
            }
            case "GROUP_COMPOSITION" -> {
                ensureTradeFleetReady(session, false);
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenShipInfo()));
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.OpenGroupComposition(false)));
            }
            default -> throw new IllegalArgumentException("Unknown vector key: " + screenKey);
        }
        app.uiState()
                .setDiskSelectedSlot(
                        1, session.projection().improvementSelections().isEnabled(Improvement.AUTOSAVE));
    }

    private static boolean isFleetVectorScreen(String screenKey) {
        return switch (screenKey) {
            case "SHIP_INFO",
                    "FLEET_CONTROL",
                    "CARGO_MANIFEST",
                    "CARGO_MANIFEST_ORBIT",
                    "DESTINATION_PICKER",
                    "DESTINATION_PICKER_ZOOMED",
                    "NEW_FLEET_GROUP",
                    "GROUP_COMPOSITION" -> true;
            default -> false;
        };
    }

    private static NewGameSeed seedWithFleetResources(DefinitionCatalogue catalogue) {
        try (InputStream in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            Objects.requireNonNull(in, "Missing standard.json seed");
            String raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            raw = raw.replaceFirst("\"credits\":\\s*\\d+", "\"credits\": 120000");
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
                            "raenium": 5000,
                            "texon": 5000""";
            raw = raw.replace(zeroOres, stockedOres);
            return NewGameSeedLoader.decode(raw.getBytes(StandardCharsets.UTF_8), catalogue);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to build stocked fleet vector seed", ex);
        }
    }

    private static void ensureTradeFleetReady(PlaySession session, boolean orbitInSpace) {
        var active = (CampaignView.Active) session.projection().campaign();
        if (active.economy().fleets().playerFleets().isEmpty()) {
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.HireCandidate("thomas-dempsey")));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.HireCandidate("bruce-jordan")));
            ensureSatelliteResearched(session);
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenInfoBuy()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.OpenManufacturingEditor("satellite")));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.AdjustManufacturingQuantity(1)));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ConfirmManufacturingOrder()));
            for (int h = 0; h < 20; h++) {
                acknowledgePendingNotice(session);
                if (((CampaignView.Active) session.projection().campaign())
                                .economy()
                                .homeItemStock()
                                .getOrDefault("satellite", 0)
                        >= 1) {
                    break;
                }
                advanceOneGameHour(session);
            }
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenStarMap()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.DeployStockSatellite("amnesty.p5.m1")));
            for (int h = 0; h < 240; h++) {
                acknowledgePendingNotice(session);
                var proj = ((CampaignView.Active) session.projection().campaign())
                        .economy().research().projects().stream()
                                .filter(p -> "miner-station".equals(p.inventionId()))
                                .findFirst()
                                .orElseThrow();
                if (proj.knowledge() != ResearchKnowledge.UNKNOWN) {
                    break;
                }
                advanceOneGameHour(session);
            }
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenResearch()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.ToggleResearch("miner-station")));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToCommandRoom()));
            for (int h = 0; h < 80; h++) {
                acknowledgePendingNotice(session);
                var proj = ((CampaignView.Active) session.projection().campaign())
                        .economy().research().projects().stream()
                                .filter(p -> "miner-station".equals(p.inventionId()))
                                .findFirst()
                                .orElseThrow();
                if (proj.knowledge() == ResearchKnowledge.DONE) {
                    break;
                }
                advanceOneGameHour(session);
            }
            for (int h = 0; h < 80; h++) {
                acknowledgePendingNotice(session);
                var proj = ((CampaignView.Active) session.projection().campaign())
                        .economy().research().projects().stream()
                                .filter(p -> "transfer-ship".equals(p.inventionId()))
                                .findFirst()
                                .orElseThrow();
                if (proj.knowledge() != ResearchKnowledge.UNKNOWN) {
                    break;
                }
                advanceOneGameHour(session);
            }
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenResearch()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.ToggleResearch("transfer-ship")));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToCommandRoom()));
            for (int h = 0; h < 200; h++) {
                acknowledgePendingNotice(session);
                var proj = ((CampaignView.Active) session.projection().campaign())
                        .economy().research().projects().stream()
                                .filter(p -> "transfer-ship".equals(p.inventionId()))
                                .findFirst()
                                .orElseThrow();
                if (proj.knowledge() == ResearchKnowledge.DONE) {
                    break;
                }
                advanceOneGameHour(session);
            }
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenInfoBuy()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.OpenManufacturingEditor("transfer-ship")));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.AdjustManufacturingQuantity(1)));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ConfirmManufacturingOrder()));
            for (int h = 0; h < 160; h++) {
                acknowledgePendingNotice(session);
                if (((CampaignView.Active) session.projection().campaign())
                                .economy()
                                .homeItemStock()
                                .getOrDefault("transfer-ship", 0)
                        >= 1) {
                    break;
                }
                advanceOneGameHour(session);
            }
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenShipInfo()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenNewFleetEditor()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.SetNewFleetEditorName("Amnesty Trade")));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.CommitNewFleetGroup()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToCommandRoom()));
        }
        active = (CampaignView.Active) session.projection().campaign();
        var fleet = active.economy().fleets().playerFleets().getFirst();
        if (orbitInSpace && fleet.status() == FleetStatus.DOCKED) {
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenShipInfo()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenGroupComposition(false)));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.AdjustGroupUnit(fleet.id(), FleetEquipmentCategory.TRADE_SHIPS, 0, 1)));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenFleetControl()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.ToggleFleetLaunchOrDock(fleet.id())));
            assertThat(((CampaignView.Active) session.projection().campaign())
                            .economy()
                            .fleets()
                            .playerFleets()
                            .getFirst()
                            .status())
                    .isEqualTo(FleetStatus.ORBITING);
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToCommandRoom()));
        }
    }

    private static void enterCommandRoom(PlaySession session) {
        if (session.projection().campaign() instanceof CampaignView.Active active) {
            if (active.economy().manufacturing().editor()
                    instanceof ManufacturingView.ActiveManufacturingEditorView.Open) {
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.CancelManufacturingOrder()));
            }
            if (session.projection().activeScreen() == NavigationScreen.NEW_FLEET_GROUP) {
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.CancelNewFleetEditor()));
            } else if (session.projection().activeScreen() == NavigationScreen.DESTINATION_PICKER) {
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.CancelDestinationPicker()));
            } else if (session.projection().activeScreen() == NavigationScreen.COLONISATION) {
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.CancelColonisation()));
            }
            acknowledgePendingNotice(session);
            if (session.projection().activeScreen() != NavigationScreen.COMMAND_ROOM) {
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToCommandRoom()));
            }
            return;
        }
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenNewGameSetup()));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.AdvanceFromNewGameSetup()));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.SelectHero(HeroId.HERO_ONE)));
    }

    private static void ensureColonisationReady(PlaySession session) {
        String targetBodyId = "amnesty.p5.m1";
        CampaignView.Active active = (CampaignView.Active) session.projection().campaign();
        boolean controlCentreDone = active.economy().research().projects().stream()
                .anyMatch(p -> "control-centre".equals(p.inventionId()) && p.knowledge() == ResearchKnowledge.DONE);
        if (!controlCentreDone) {
            ensureTradeFleetReady(session, false);
            active = (CampaignView.Active) session.projection().campaign();
            boolean apolloHasStation = active.economy()
                    .body(targetBodyId)
                    .map(b -> b.deployedDroids() > 0)
                    .orElse(false);
            if (!apolloHasStation) {
                PlayerFleetView fleet = active.economy().fleets().playerFleets().getFirst();
                boolean hasAttachedStation = !fleet.slots().isEmpty()
                        && fleet.slots().getFirst().row() == 0
                        && fleet.slots().getFirst().attachments().size() > 3
                        && fleet.slots().getFirst().attachments().get(3) > 0;
                if (!hasAttachedStation) {
                    if (active.economy().homeItemStock().getOrDefault("miner-station", 0) < 1) {
                        for (int h = 0; h < 800; h++) {
                            var res =
                                    ((CampaignView.Active) session.projection().campaign()).resources();
                            if (res.detoxin() >= 1500
                                    && res.energon() >= 1024
                                    && res.kremir() >= 333
                                    && res.lepitium() >= 212) {
                                break;
                            }
                            advanceOneGameHour(session);
                        }
                        session.gateway()
                                .submit(CommandEnvelope.of(
                                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenInfoBuy()));
                        session.gateway()
                                .submit(CommandEnvelope.of(
                                        session.sessionId(),
                                        CommandSource.HEADLESS,
                                        new GameCommand.OpenManufacturingEditor("miner-station")));
                        session.gateway()
                                .submit(CommandEnvelope.of(
                                        session.sessionId(),
                                        CommandSource.HEADLESS,
                                        new GameCommand.AdjustManufacturingQuantity(1)));
                        session.gateway()
                                .submit(CommandEnvelope.of(
                                        session.sessionId(),
                                        CommandSource.HEADLESS,
                                        new GameCommand.ConfirmManufacturingOrder()));
                        session.gateway()
                                .submit(CommandEnvelope.of(
                                        session.sessionId(),
                                        CommandSource.HEADLESS,
                                        new GameCommand.ReturnToCommandRoom()));
                        for (int h = 0; h < 200; h++) {
                            acknowledgePendingNotice(session);
                            if (((CampaignView.Active) session.projection().campaign())
                                            .economy()
                                            .homeItemStock()
                                            .getOrDefault("miner-station", 0)
                                    >= 1) {
                                break;
                            }
                            advanceOneGameHour(session);
                        }
                    }
                    fleet = ((CampaignView.Active) session.projection().campaign())
                            .economy()
                            .fleets()
                            .playerFleets()
                            .getFirst();
                    if (!"amnesty.p5".equals(fleet.targetBodyId())) {
                        if (fleet.status() == FleetStatus.DOCKED) {
                            session.gateway()
                                    .submit(CommandEnvelope.of(
                                            session.sessionId(),
                                            CommandSource.HEADLESS,
                                            new GameCommand.ToggleFleetLaunchOrDock(fleet.id())));
                        }
                        session.gateway()
                                .submit(CommandEnvelope.of(
                                        session.sessionId(),
                                        CommandSource.HEADLESS,
                                        new GameCommand.OpenDestinationPicker()));
                        session.gateway()
                                .submit(CommandEnvelope.of(
                                        session.sessionId(),
                                        CommandSource.HEADLESS,
                                        new GameCommand.OrderFleetMove(fleet.id(), "amnesty.p5")));
                        session.gateway()
                                .submit(CommandEnvelope.of(
                                        session.sessionId(),
                                        CommandSource.HEADLESS,
                                        new GameCommand.ReturnToCommandRoom()));
                        for (int h = 0; h < 30; h++) {
                            acknowledgePendingNotice(session);
                            fleet = ((CampaignView.Active) session.projection().campaign())
                                    .economy()
                                    .fleets()
                                    .playerFleets()
                                    .getFirst();
                            if (fleet.status() == FleetStatus.ORBITING && "amnesty.p5".equals(fleet.targetBodyId())) {
                                break;
                            }
                            advanceOneGameHour(session);
                        }
                    }
                    if (fleet.status() != FleetStatus.DOCKED) {
                        session.gateway()
                                .submit(CommandEnvelope.of(
                                        session.sessionId(),
                                        CommandSource.HEADLESS,
                                        new GameCommand.OpenFleetControl()));
                        session.gateway()
                                .submit(CommandEnvelope.of(
                                        session.sessionId(),
                                        CommandSource.HEADLESS,
                                        new GameCommand.ToggleFleetLaunchOrDock(fleet.id())));
                    }
                    session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenShipInfo()));
                    session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.OpenGroupComposition(false)));
                    boolean hasTransferShip =
                            !fleet.slots().isEmpty() && fleet.slots().getFirst().count() > 0;
                    if (!hasTransferShip) {
                        session.gateway()
                                .submit(CommandEnvelope.of(
                                        session.sessionId(),
                                        CommandSource.HEADLESS,
                                        new GameCommand.AdjustGroupUnit(
                                                fleet.id(), FleetEquipmentCategory.TRADE_SHIPS, 0, 1)));
                    }
                    session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.AdjustGroupAttachment(
                                            fleet.id(), FleetEquipmentCategory.TRADE_SHIPS, 0, 3, 1)));
                    session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.ReturnToCommandRoom()));
                }
                fleet = ((CampaignView.Active) session.projection().campaign())
                        .economy()
                        .fleets()
                        .playerFleets()
                        .getFirst();
                if (fleet.status() == FleetStatus.DOCKED) {
                    session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenFleetControl()));
                    session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.ToggleFleetLaunchOrDock(fleet.id())));
                }
                if (!targetBodyId.equals(fleet.targetBodyId())) {
                    session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.OpenDestinationPicker()));
                    session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.OrderFleetMove(fleet.id(), targetBodyId)));
                    session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.ReturnToCommandRoom()));
                    for (int h = 0; h < 30; h++) {
                        acknowledgePendingNotice(session);
                        fleet = ((CampaignView.Active) session.projection().campaign())
                                .economy()
                                .fleets()
                                .playerFleets()
                                .getFirst();
                        if (fleet.status() == FleetStatus.DOCKED && targetBodyId.equals(fleet.targetBodyId())) {
                            break;
                        }
                        advanceOneGameHour(session);
                    }
                }
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.SelectBody(targetBodyId)));
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenColonyInfo()));
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.DeployMinerStation(targetBodyId)));
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToCommandRoom()));
            }
            for (int h = 0; h < 80; h++) {
                acknowledgePendingNotice(session);
                var cc = ((CampaignView.Active) session.projection().campaign())
                        .economy().research().projects().stream()
                                .filter(p -> "control-centre".equals(p.inventionId()))
                                .findFirst()
                                .orElseThrow();
                if (cc.knowledge() != ResearchKnowledge.UNKNOWN) {
                    break;
                }
                advanceOneGameHour(session);
            }
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenPersonnel()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.RequestCourseQuote(StaffRole.DEVELOPER, 2)));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ConfirmCourseQuote()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToCommandRoom()));
            for (int h = 0; h < 80; h++) {
                acknowledgePendingNotice(session);
                boolean away = ((CampaignView.Active) session.projection().campaign())
                        .economy().personnel().candidates().stream()
                                .filter(c -> "thomas-dempsey".equals(c.id()))
                                .findFirst()
                                .orElseThrow()
                                .away();
                if (!away) {
                    break;
                }
                advanceOneGameHour(session);
            }
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenResearch()));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.ToggleResearch("control-centre")));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToCommandRoom()));
            for (int h = 0; h < 200; h++) {
                acknowledgePendingNotice(session);
                var cc = ((CampaignView.Active) session.projection().campaign())
                        .economy().research().projects().stream()
                                .filter(p -> "control-centre".equals(p.inventionId()))
                                .findFirst()
                                .orElseThrow();
                if (cc.knowledge() == ResearchKnowledge.DONE) {
                    break;
                }
                advanceOneGameHour(session);
            }
        }
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.HireCandidate("elanor-brady")));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.SelectBody(targetBodyId)));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenColonisation(targetBodyId)));
    }

    private static void ensureSatelliteResearched(PlaySession session) {
        if (session.projection().campaign() instanceof CampaignView.Active active) {
            boolean done = active.economy().research().projects().stream()
                    .anyMatch(p -> "satellite".equals(p.inventionId()) && p.knowledge() == ResearchKnowledge.DONE);
            if (done) {
                return;
            }
        }
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.HireCandidate("thomas-dempsey")));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenResearch()));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.ToggleResearch("satellite")));
        for (int step = 0; step < 32; step++) {
            advanceOneGameHour(session);
            if (session.projection().campaign() instanceof CampaignView.Active active) {
                boolean done = active.economy().research().projects().stream()
                        .anyMatch(p -> "satellite".equals(p.inventionId()) && p.knowledge() == ResearchKnowledge.DONE);
                if (done) {
                    session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.ReturnToCommandRoom()));
                    return;
                }
            }
        }
        throw new IllegalStateException("Satellite research did not finish within 32 hours");
    }

    private static void ensureSatelliteInStock(PlaySession session) {
        ensureSatelliteResearched(session);
        if (session.projection().campaign() instanceof CampaignView.Active active
                && active.economy().homeItemStock().getOrDefault("satellite", 0) > 0) {
            return;
        }
        if (session.projection().campaign() instanceof CampaignView.Active active
                && active.economy().facilities().stream()
                        .noneMatch(f -> "amnesty.p5".equals(f.bodyId()) && "derrick".equals(f.typeId()))) {
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.HireCandidate("arwen-nielson")));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenColonySurface()));
            outer:
            for (int r = 1; r <= 7; r++) {
                for (int c = 1; c <= 12; c++) {
                    var res = session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.PlaceFacility("derrick", "amnesty.p5", c, r, false)));
                    if (res.status() == CommandStatus.APPLIED) {
                        break outer;
                    }
                }
            }
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToCommandRoom()));
        }
        for (int hour = 0; hour < 600; hour++) {
            advanceOneGameHour(session);
            if (session.projection().campaign() instanceof CampaignView.Active active
                    && active.resources().detoxin() >= 37
                    && active.resources().energon() >= 31
                    && active.resources().kremir() >= 12
                    && active.resources().lepitium() >= 5) {
                break;
            }
        }
        var openRes = session.gateway()
                .submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenInfoBuy()));
        var edRes = session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(),
                        CommandSource.HEADLESS,
                        new GameCommand.OpenManufacturingEditor("satellite")));
        var adjRes = session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.AdjustManufacturingQuantity(1)));
        var confRes = session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.ConfirmManufacturingOrder()));
        var backRes = session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToCommandRoom()));
        for (int hour = 0; hour < 300; hour++) {
            advanceOneGameHour(session);
            if (session.projection().campaign() instanceof CampaignView.Active active
                    && active.economy().homeItemStock().getOrDefault("satellite", 0) > 0) {
                return;
            }
        }
        var act = (CampaignView.Active) session.projection().campaign();
        throw new IllegalStateException("Satellite mfg stuck: open="
                + openRes.status()
                + ", ed="
                + edRes.status()
                + "("
                + edRes.detail()
                + "), adj="
                + adjRes.status()
                + "("
                + adjRes.detail()
                + "), conf="
                + confRes.status()
                + ", back="
                + backRes.status()
                + ", hours="
                + act.elapsedHours()
                + ", prodRate="
                + act.economy().manufacturing().productionRate()
                + ", res="
                + act.resources()
                + ", stock="
                + act.economy().homeItemStock().getOrDefault("satellite", 0));
    }

    private static void advanceOneGameHour(PlaySession session) {
        int currentHour = ((CampaignView.Active) session.projection().campaign()).elapsedHours();
        for (int guard = 0; guard < 12; guard++) {
            acknowledgePendingNotice(session);
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED)));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.AdvanceOpportunity(Phase.WAITING)));
            acknowledgePendingNotice(session);
            if (((CampaignView.Active) session.projection().campaign()).elapsedHours() > currentHour) {
                return;
            }
        }
    }

    private static void acknowledgePendingNotice(PlaySession session) {
        for (int guard = 0; guard < 12; guard++) {
            if (!(session.projection().campaign() instanceof CampaignView.Active active)) {
                return;
            }
            PendingNoticeView pn = active.pendingNotice();
            if (pn instanceof PendingNoticeView.DiscoveryPrompt dp) {
                session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.AcknowledgeDiscoveryNaming(dp.noticeId(), dp.currentName())));
                continue;
            }
            String noticeId = switch (pn) {
                case PendingNoticeView.IdeaReady n -> n.noticeId();
                case PendingNoticeView.CourseCompleted n -> n.noticeId();
                case PendingNoticeView.LocalJobReturned n -> n.noticeId();
                case PendingNoticeView.CivilNotice n -> n.noticeId();
                case PendingNoticeView.ResearchCompleted n -> n.noticeId();
                case PendingNoticeView.ResearchAdvisory n -> n.noticeId();
                case PendingNoticeView.MoonExploration n -> n.noticeId();
                case PendingNoticeView.ReconNotice n -> n.noticeId();
                case PendingNoticeView.SatelliteTheft n -> n.noticeId();
                case PendingNoticeView.FirstContact n -> n.noticeId();
                case PendingNoticeView.StoryMessageLine n -> n.noticeId();
                case PendingNoticeView.ColonyFounded founded -> founded.noticeId();
                case PendingNoticeView.CampaignAlert alert -> alert.noticeId();
                case PendingNoticeView.DiscoveryPrompt _ -> null;
                case PendingNoticeView.None _ -> null;
            };
            if (noticeId == null) {
                return;
            }
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.AcknowledgeNotice(noticeId)));
        }
    }

    private static void hireFirstCandidate(PlaySession session, StaffRole role) {
        if (!(session.projection().campaign() instanceof CampaignView.Active active)) {
            return;
        }
        String candidateId = active.economy().personnel().candidates().stream()
                .filter(c -> c.role() == role)
                .findFirst()
                .orElseThrow()
                .id();
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.HireCandidate(candidateId)));
    }

    @Test
    @DisplayName("An empty Info-Buy view stays still until research unlocks a product")
    void emptyInfoBuyDoesNotAnimate(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults().withMediaDirectory(floppyDir);
        var session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                91L,
                new FileSaveStorage(tempDir));
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);
            app.dispatchFromUi(new GameCommand.OpenInfoBuy());
            app.renderCpuFrameForTesting();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.INFO_BUY);
            var survey = app.uiState().survey();
            var empty = survey.snapshot(false);
            for (int i = 0; i < 60; i++) {
                app.stepAnimationFrameForTesting();
            }
            assertThat(survey.snapshot(false)).isEqualTo(empty);
            enterCommandRoom(session);
            ensureSatelliteResearched(session);
            app.dispatchFromUi(new GameCommand.OpenInfoBuy());
            app.renderCpuFrameForTesting();
            int initial = survey.vecSpinTick();
            app.stepAnimationFrameForTesting();
            assertThat(survey.vecSpinTick()).isEqualTo(initial + 1);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName("Command Room hotspot 8 starts Info-Buy door lockout for 24 ticks before opening INFO_BUY")
    void commandRoomInfoBuyHotspotLocksOutFor24TicksThenOpensInfoBuy(@TempDir Path tempDir) {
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
            enterCommandRoom(session);
            ensureSatelliteResearched(session);
            clickScene(app, 285, 75);
            assertThat(app.uiState().commandRoomDoor()).isEqualTo(DesktopUiState.CommandRoomDoor.INFO_BUY);
            for (int t = 0; t < 23; t++) {
                app.stepAnimationFrameForTesting();
                assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            }
            app.stepAnimationFrameForTesting();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.INFO_BUY);
            app.renderCpuFrameForTesting();
            var canvas = app.presenter().canvas();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.INFO_BUY);
            assertThat(app.uiState().survey().isInfoBuyListMode()).isFalse();
            byte[] solid = canvas.snapshotRegion(6, 55, 114, 115);
            int shaded = 0;
            for (byte pixel : solid) {
                if (Byte.toUnsignedInt(pixel) >= 0xC0 && Byte.toUnsignedInt(pixel) <= 0xEF) {
                    shaded++;
                }
            }
            assertThat(shaded).isGreaterThan(100);
            assertThat(app.presenter().dac().sixBitChannel(0xEF, 2)).isEqualTo(49);
            app.uiState().survey().setWireframe(true);
            app.renderCpuFrameForTesting();
            assertThat(canvas.snapshotRegion(6, 55, 114, 115))
                    .containsOnly((byte) 0x40, (byte) 0x42, (byte) 0x44, (byte) 0x46)
                    .isNotEqualTo(solid);
            app.uiState().survey().setWireframe(false);
            app.renderCpuFrameForTesting();
            assertThat(canvas.snapshotRegion(6, 55, 114, 115)).isEqualTo(solid);
            for (int tick = 0; tick < 12; tick++) {
                app.stepAnimationFrameForTesting();
            }
            app.renderCpuFrameForTesting();
            assertThat(canvas.snapshotRegion(6, 55, 114, 115)).isNotEqualTo(solid);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName("Zoomed Star Map keeps centre planet ahead of occluded far moons in hotspot click priority")
    void starMapZoomedPlacementOrderKeepsCentreAndNearBodiesAheadOfOccludedFarBodies() {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        PlaySession session = newHeroSession();
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);
            CampaignView.Active baseActive =
                    (CampaignView.Active) session.projection().campaign();
            var knownWithKlatooMoons = List.of(
                    new KnownBodyView("amnesty.p2", "amnesty", "Klatoo", false, 0, false, true),
                    new KnownBodyView("amnesty.p2.m1", "amnesty", "Klatoo I", false, 0, false, true),
                    new KnownBodyView("amnesty.p2.m2", "amnesty", "Klatoo II", false, 0, false, true),
                    new KnownBodyView("amnesty.p5", "amnesty", "New Earth", true, 100, true, true));
            var activeWithMoons = new CampaignView.Active(
                    baseActive.campaignId(),
                    baseActive.hero(),
                    baseActive.date(),
                    baseActive.opportunityCounter(),
                    baseActive.resources(),
                    baseActive.facilityCount(),
                    baseActive.storyGrade(),
                    baseActive.elapsedHours(),
                    baseActive.lastCommandElapsedHours(),
                    baseActive.owedHourPending(),
                    knownWithKlatooMoons,
                    baseActive.localForces(),
                    baseActive.pendingNotice(),
                    baseActive.economy());
            SurveyUiState survey = app.uiState().survey();
            survey.setStarMapZoomedBodyId("amnesty.p2");

            boolean verifiedOcclusionPriority = false;
            for (int tick = 0; tick < 2_000 && !verifiedOcclusionPriority; tick++) {
                survey.advanceOneTick(false, false, true);
                List<SurveyScreenHotspots.StarMapBodyPlacement> placements =
                        StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(catalogue, activeWithMoons, survey);
                SurveyScreenHotspots.StarMapBodyPlacement centre = placements.stream()
                        .filter(p -> p.logicalId() == 19)
                        .findFirst()
                        .orElseThrow();
                SurveyScreenHotspots.StarMapBodyPlacement m1 = placements.stream()
                        .filter(p -> "amnesty.p2.m1".equals(p.bodyId()))
                        .findFirst()
                        .orElseThrow();
                int ox1 = Math.max(centre.x(), m1.x());
                int ox2 = Math.min(centre.x() + centre.size() - 1, m1.x() + m1.size() - 1);
                int oy1 = Math.max(centre.y(), m1.y());
                int oy2 = Math.min(centre.y() + centre.size() - 1, m1.y() + m1.size() - 1);
                if (m1.farPass() && ox1 <= ox2 && oy1 <= oy2) {
                    int hitX = (ox1 + ox2) / 2;
                    int hitY = (oy1 + oy2) / 2;
                    var hotspots = SurveyDesktopInput.resolveScreenHotspots(
                            catalogue, activeWithMoons, NavigationScreen.STAR_MAP, app.uiState());
                    List<PackedHitRect> rects =
                            hotspots.stream().map(ScreenHotspot::bounds).toList();
                    var res = ScreenHotspotTable.resolvePriority(hitX, hitY, 1, false, true, rects);
                    assertThat(res).isInstanceOf(ScreenHotspotTable.HotspotResult.Screen.class);
                    int matchedIdx = ((ScreenHotspotTable.HotspotResult.Screen) res).index();
                    assertThat(hotspots.get(matchedIdx).logicalId()).isEqualTo(19);
                    verifiedOcclusionPriority = true;
                }
            }
            assertThat(verifiedOcclusionPriority).isTrue();
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Colonisation Screen 28 vector, catalogue-aware CMD_COLONISATION toolbar, and Talk 4 in-interaction Disk vectors hold")
    void colonisationToolbarAndTalk4InInteractionDiskVectorsHold(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var storage = new FileSaveStorage(tempDir.resolve("colonisation-talk4-vectors"));
        var prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff())
                .withMediaDirectory(floppyDir);
        var session = PlaySession.forMediaTesting(
                catalogue, seedWithFleetResources(catalogue), prefs, MediaManifestLoader.loadDefault(), 48L, storage);
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);
            // Before control-centre DONE, CMD_COLONISATION (5) is hidden across Info, Surface, and Fleet Control.
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.SelectBody("amnesty.p5.m1")));
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenColonyInfo()));
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState())
                            .contains(ToolbarCommand.COLONISATION))
                    .isFalse();
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToCommandRoom()));

            // After colonisation prerequisites settle, CMD_COLONISATION appears on Info, Surface, and Fleet Control.
            ensureColonisationReady(session);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONISATION);
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState()))
                    .isEqualTo(VECTORS.screensByKey().get("COLONISATION").toolbar());
            assertThat(DesktopInputRouter.isClockLiveScreen(session.projection(), app.uiState()))
                    .isFalse();
            CommandOutcome pausedBoost = session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED)));
            assertThat(pausedBoost.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(pausedBoost.reason()).isEqualTo(RejectionReason.WRONG_PHASE);
            int hoursOnScreen28 = ((CampaignView.Active) session.projection().campaign()).elapsedHours();
            CommandOutcome pausedAdvance = session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.AdvanceOpportunity(Phase.WAITING)));
            assertThat(pausedAdvance.status()).isEqualTo(CommandStatus.APPLIED);
            assertThat(((CampaignView.Active) session.projection().campaign()).elapsedHours())
                    .isEqualTo(hoursOnScreen28);

            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.CancelColonisation()));
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState())
                            .contains(ToolbarCommand.COLONISATION))
                    .isTrue();
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenColonyInfo()));
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState())
                            .contains(ToolbarCommand.COLONISATION))
                    .isTrue();
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenFleetControl()));
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState())
                            .contains(ToolbarCommand.COLONISATION))
                    .isTrue();
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.ReturnToCommandRoom()));

            // Trigger Jaanosian Distress Talk 4 (Communicator DONE + Phoenix & Jaanosian relation 4) and verify Talk 4
            // plus suspended in-interaction CAMPAIGN_DISK vectors.
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenCampaignDisk()));
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.RequestSave(1, "talk4-base")))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            CampaignSnapshot base =
                    ((SaveStorage.LoadResult.Loaded) storage.read(new SaveSlot.ManualSlot(1), catalogue)).snapshot();
            var commDone = new ArrayList<>(base.inventions());
            for (int i = 0; i < commDone.size(); i++) {
                var inv = commDone.get(i);
                if ("communicator".equals(inv.id().value())) {
                    commDone.set(i, new CampaignSnapshot.InventionEntry(inv.id(), ResearchKnowledge.DONE, -1));
                }
            }
            CampaignSnapshot withComm = new CampaignSnapshot(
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
                    commDone,
                    base.noticeAllocatorLastSequence(),
                    base.strategic());
            CampaignSnapshot talk4Armed = patchDiplomacySnapshot(
                    withComm,
                    true,
                    true,
                    true,
                    StoryClockState.builder()
                            .jaanosianMeeting1Timer(100)
                            .jaanosianMeeting2Done(true)
                            .jaanosianMeeting2Timer(100)
                            .jaanosianSosTimer(1)
                            .jaanosianFallTimer(300)
                            .deviceRevealed(true)
                            .build());
            storage.write(new SaveSlot.ManualSlot(2), SaveKind.MANUAL, talk4Armed);
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenCampaignDisk()));
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.LoadSave(new SaveSlot.ManualSlot(2))))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            advanceOneGameHour(session);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState()))
                    .isEqualTo(ColonyScreenHotspots.alienTalkToolbar(true));
            assertThat(DesktopInputRouter.isClockLiveScreen(session.projection(), app.uiState()))
                    .isFalse();
            assertThat(DesktopInputRouter.activeScreenHotspots(app, session.projection(), app.uiState()))
                    .hasSize(ColonyScreenHotspots.alienTalkHotspots(false).size());

            // Enter Campaign Disk while suspended in Talk 4: omits Game Credits (slot 1), preserves slot 0 exit.
            clickScene(app, 20, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState()))
                    .isEqualTo(ColonyScreenHotspots.diskToolbar(true, true));
            clickScene(app, 20, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName("Main Computer (Descriptor 37) and Space Combat (Descriptor 29) honour toolbar, clock, and hotspots")
    void mainComputerAndSpaceCombatMatchDesktopVectors(@TempDir Path tempDir) {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var storage = new FileSaveStorage(tempDir);
        var session = PlaySession.forSyntheticTesting(
                catalogue, NewGameSeedLoader.loadStandard(catalogue), ImprovementSelections.allOff(), 49L, storage);
        var app = DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(session);
            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenMainComputer()));
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.MAIN_COMPUTER);
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState()))
                    .isEqualTo(VECTORS.screensByKey().get("MAIN_COMPUTER").toolbar());
            assertThat(DesktopInputRouter.isClockLiveScreen(session.projection(), app.uiState()))
                    .isTrue();
            assertThat(DesktopInputRouter.activeScreenHotspots(app, session.projection(), app.uiState()))
                    .hasSize(1);

            enterSpaceCombat(session, storage);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT);
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState()))
                    .isEqualTo(VECTORS.screensByKey().get("SPACE_COMBAT").toolbar());
            assertThat(DesktopInputRouter.isClockLiveScreen(session.projection(), app.uiState()))
                    .isFalse();
            assertThat(DesktopInputRouter.activeScreenHotspots(app, session.projection(), app.uiState()))
                    .isEmpty();
            CommandOutcome pausedBoost = session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED)));
            assertThat(pausedBoost.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(pausedBoost.reason()).isEqualTo(RejectionReason.WRONG_PHASE);

            app.dispatchFromUi(new GameCommand.RetreatFromSpaceCombat());
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SPACE_COMBAT_RESULT);
            assertThat(DesktopToolbarResolver.activeToolbar(catalogue, session.projection(), app.uiState()))
                    .isEqualTo(VECTORS.screensByKey().get("SPACE_COMBAT_RESULT").toolbar());
            assertThat(DesktopInputRouter.isClockLiveScreen(session.projection(), app.uiState()))
                    .isFalse();
            assertThat(DesktopInputRouter.activeScreenHotspots(app, session.projection(), app.uiState()))
                    .isEmpty();
            CommandOutcome resultPausedBoost = session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED)));
            assertThat(resultPausedBoost.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(resultPausedBoost.reason()).isEqualTo(RejectionReason.WRONG_PHASE);
        } finally {
            app.dispose();
        }
    }

    private static void enterSpaceCombat(PlaySession session, SaveStorage storage) {
        enterCommandRoom(session);
        hireFirstCandidate(session, StaffRole.FIGHTER);
        BundledCampaignFixtures.mutateAndReloadSlot1(
                session,
                storage,
                session.catalogue(),
                "vector-space-seed",
                fx -> fx.setFactionRelation("morgrul", "amnesty.p7", true, FactionRelation.HOSTILE)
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
                        .unlockAllFleetAccess(1L, "1")
                        .markBodyKnown("amnesty.p7", 45));
        assertThat(session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenStarMap()))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(session.gateway()
                        .submit(CommandEnvelope.of(
                                session.sessionId(),
                                CommandSource.HEADLESS,
                                new GameCommand.InitiateSpaceAttack("amnesty.p7", "morgrul", 1)))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
    }

    private static void enterGroundAssignment(PlaySession session, SaveStorage storage) {
        Objects.requireNonNull(storage, "storage required for ground vector setup");
        enterCommandRoom(session);
        BundledCampaignFixtures.mutateAndReloadSlot1(
                session,
                storage,
                session.catalogue(),
                "vector-ground-assign",
                fx -> fx.setFactionRelation("morgrul", "amnesty.p7", true, FactionRelation.HOSTILE)
                        .setForeignHolding("amnesty.p7", "morgrul", false)
                        .upsertGarrison("amnesty.p7", Map.of(UnitClass.TROOPER, 6))
                        .clearPlayerFleets()
                        .upsertArmyFleet(
                                "1",
                                "Ground 1",
                                FleetStatus.ORBITING,
                                "amnesty.p7",
                                0,
                                Map.of(
                                        UnitClass.HUNTER, 4,
                                        UnitClass.TROOPER, 4,
                                        UnitClass.BATTLE_TANK, 2,
                                        UnitClass.AIRCRAFT, 2,
                                        UnitClass.MISSILE_LAUNCHER, 1))
                        .upsertFleetSlotAttachments("1", UnitClass.HUNTER, 4, 0, 0, 0)
                        .unlockAllFleetAccess(1L, "1")
                        .markBodyKnown("amnesty.p7", 45)
                        .appointRole(StaffRole.FIGHTER, "kyle-douglas", 120));
        BundledCampaignFixtures.dispatchApplied(session, new GameCommand.OpenStarMap());
        BundledCampaignFixtures.dispatchApplied(session, new GameCommand.InitiateGroundAssault("1", "amnesty.p7"));
        for (int i = 0; i < 64 && session.projection().activeScreen() == NavigationScreen.SPACE_COMBAT; i++) {
            BundledCampaignFixtures.dispatchApplied(session, new GameCommand.StepSpaceCombat(50));
        }
        SessionProjection postAssault = session.gateway().readProjection();
        if (postAssault.activeScreen() == NavigationScreen.SPACE_COMBAT_RESULT
                && postAssault.campaign() instanceof CampaignView.Active active) {
            var spRes = active.economy().spaceCombat().result();
            BundledCampaignFixtures.dispatchApplied(
                    session, new GameCommand.EndSpaceBattle(spRes.battleId(), spRes.resultId()));
        }
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);
    }

    private static void enterGroundCombat(PlaySession session, SaveStorage storage) {
        enterGroundAssignment(session, storage);
        BundledCampaignFixtures.dispatchApplied(session, new GameCommand.StartGroundBattle());
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_COMBAT);
    }

    private static void enterGroundCombatResult(PlaySession session, SaveStorage storage) {
        enterGroundCombat(session, storage);
        BundledCampaignFixtures.dispatchApplied(session, new GameCommand.RetreatFromGroundCombat());
    }

    private static void enterDefeatEnding(PlaySession session, SaveStorage storage) {
        Objects.requireNonNull(storage, "storage required for defeat vector setup");
        enterCommandRoom(session);
        BundledCampaignFixtures.mutateAndReloadSlot1(
                session,
                storage,
                session.catalogue(),
                "vector-defeat-seed",
                fx -> fx.setFactionRelation("morgrul", "amnesty.p7", true, FactionRelation.HOSTILE)
                        .clearLocalForceUnits()
                        .upsertForeignForce(
                                "1",
                                "morgrul",
                                "amnesty.p5",
                                ForeignForceMission.STATIONED,
                                ForeignForceMission.ASSAULT,
                                ForeignForceActivity.STATIONED,
                                0,
                                1,
                                Map.of(UnitClass.HUNTER, 4, UnitClass.TROOPER, 6))
                        .markBodyKnown("amnesty.p5", 100));
        for (int step = 0; step < 60 && session.projection().activeScreen() != NavigationScreen.DEFEAT_ENDING; step++) {
            SessionProjection proj = session.gateway().readProjection();
            if (proj.campaign() instanceof CampaignView.Active active
                    && !(active.pendingNotice() instanceof PendingNoticeView.None)) {
                String noticeId = DesktopInputSupport.noticeIdOf(active.pendingNotice());
                if (!noticeId.isEmpty()) {
                    BundledCampaignFixtures.dispatchApplied(session, new GameCommand.AcknowledgeNotice(noticeId));
                    continue;
                }
            }
            switch (proj.activeScreen()) {
                case COMMAND_ROOM -> {
                    if (proj.campaign() instanceof CampaignView.Active active
                            && (active.owedHourPending() || active.opportunityCounter() >= 100)) {
                        BundledCampaignFixtures.dispatchApplied(
                                session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
                    } else {
                        BundledCampaignFixtures.dispatchApplied(
                                session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
                    }
                }
                case ALIEN_SCENE ->
                    BundledCampaignFixtures.dispatchApplied(session, new GameCommand.DismissAlienScene());
                case SPACE_COMBAT ->
                    BundledCampaignFixtures.dispatchApplied(session, new GameCommand.RetreatFromSpaceCombat());
                case SPACE_COMBAT_RESULT -> {
                    var res = ((CampaignView.Active) proj.campaign())
                            .economy()
                            .spaceCombat()
                            .result();
                    BundledCampaignFixtures.dispatchApplied(
                            session, new GameCommand.EndSpaceBattle(res.battleId(), res.resultId()));
                }
                case GROUND_ASSIGNMENT ->
                    BundledCampaignFixtures.dispatchApplied(session, new GameCommand.StartGroundBattle());
                case GROUND_COMBAT ->
                    BundledCampaignFixtures.dispatchApplied(session, new GameCommand.RetreatFromGroundCombat());
                case GROUND_COMBAT_RESULT -> {
                    var res = ((CampaignView.Active) proj.campaign())
                            .economy()
                            .groundCombat()
                            .result();
                    BundledCampaignFixtures.dispatchApplied(
                            session, new GameCommand.EndGroundBattle(res.battleId(), res.resultId()));
                }
                default -> BundledCampaignFixtures.dispatchApplied(session, new GameCommand.ReturnToCommandRoom());
            }
        }
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.DEFEAT_ENDING);
    }

    private static void enterVictoryEnding(PlaySession session, SaveStorage storage) {
        Objects.requireNonNull(storage, "storage required for victory vector setup");
        enterCommandRoom(session);
        BundledCampaignFixtures.mutateAndReloadSlot1(
                session,
                storage,
                session.catalogue(),
                "vector-victory-seed",
                fx -> fx.storyGrade(6)
                        .setFactionRelation("earthling", "sun.p3", true, FactionRelation.HOSTILE)
                        .removeForeignForcesForFaction("earthling")
                        .upsertGarrison("sun.p3", Map.of(UnitClass.HUNTER, 1, UnitClass.TROOPER, 2))
                        .clearPlayerFleets()
                        .upsertArmyFleet(
                                "1",
                                "Liberator",
                                FleetStatus.ORBITING,
                                "sun.p3",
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
                        .markBodyKnown("sun.p3", 50)
                        .markInventionsDone(List.of(
                                "hyperspace-drive", "hunter", "destroyer", "trooper", "battle-tank", "plasma-gun"))
                        .appointRole(StaffRole.PILOT, "julie-anne-roxford", 40)
                        .appointRole(StaffRole.FIGHTER, "mach", 40));
        BundledCampaignFixtures.dispatchApplied(session, new GameCommand.OpenStarMap());
        BundledCampaignFixtures.dispatchApplied(session, new GameCommand.InitiateGroundAssault("1", "sun.p3"));
        for (int i = 0; i < 64 && session.projection().activeScreen() == NavigationScreen.SPACE_COMBAT; i++) {
            BundledCampaignFixtures.dispatchApplied(session, new GameCommand.StepSpaceCombat(50));
        }
        SessionProjection postSpace = session.gateway().readProjection();
        var spRes = ((CampaignView.Active) postSpace.campaign())
                .economy()
                .spaceCombat()
                .result();
        BundledCampaignFixtures.dispatchApplied(
                session, new GameCommand.EndSpaceBattle(spRes.battleId(), spRes.resultId()));
        BundledCampaignFixtures.dispatchApplied(session, new GameCommand.StartGroundBattle());
        for (int i = 0; i < 64 && session.projection().activeScreen() == NavigationScreen.GROUND_COMBAT; i++) {
            BundledCampaignFixtures.dispatchApplied(session, new GameCommand.StepGroundCombat(50));
        }
        SessionProjection postGround = session.gateway().readProjection();
        var grRes = ((CampaignView.Active) postGround.campaign())
                .economy()
                .groundCombat()
                .result();
        BundledCampaignFixtures.dispatchApplied(
                session, new GameCommand.EndGroundBattle(grRes.battleId(), grRes.resultId()));
        PendingNoticeView notice =
                ((CampaignView.Active) session.gateway().readProjection().campaign()).pendingNotice();
        String noticeId = DesktopInputSupport.noticeIdOf(notice);
        BundledCampaignFixtures.dispatchApplied(session, new GameCommand.AcknowledgeNotice(noticeId));
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.VICTORY_ENDING);
    }

    private static DesktopApplication newMenuApp() {
        var session = PlaySession.forSyntheticTesting(
                DefinitionCatalogueLoader.loadDefault(),
                NewGameSeedLoader.loadStandard(DefinitionCatalogueLoader.loadDefault()),
                ImprovementSelections.allOff(),
                45L,
                SaveStorage.unavailable());
        return DesktopApplication.forTesting(
                session, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral());
    }

    private static PlaySession newHeroSession() {
        var session = PlaySession.forSyntheticTesting(
                DefinitionCatalogueLoader.loadDefault(),
                NewGameSeedLoader.loadStandard(DefinitionCatalogueLoader.loadDefault()),
                ImprovementSelections.allOff(),
                46L,
                SaveStorage.unavailable());
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenNewGameSetup()));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.AdvanceFromNewGameSetup()));
        return session;
    }

    private static void hoverScene(DesktopApplication app, int sx, int sy) {
        var vp = new SceneViewport(320, 200, VP_W, VP_H).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), VP_W, VP_H);
    }

    private static void clickScene(DesktopApplication app, int sx, int sy) {
        var vp = new SceneViewport(320, 200, VP_W, VP_H).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), VP_W, VP_H);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, vp.x(), vp.y(), VP_W, VP_H);
        app.processPointerObservation(0, vp.x(), vp.y(), VP_W, VP_H);
    }

    @SuppressWarnings("unchecked")
    private static VectorDocument loadVectors() {
        String raw;
        try (InputStream in =
                UiScreenVectorSuiteTest.class.getResourceAsStream("/org/openreunion/desktop/ui-screen-vectors.json")) {
            Objects.requireNonNull(in, "Missing ui-screen-vectors.json resource");
            raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to load ui-screen-vectors.json", ex);
        }
        Map<String, Object> root = (Map<String, Object>) new SimpleJsonParser(raw).parseValue();
        Map<String, Object> chrome = (Map<String, Object>) root.get("sharedChrome");
        List<RectSpec> slots = new ArrayList<>();
        for (Object item : (List<Object>) chrome.get("toolbarSlots")) {
            slots.add(parseRect((Map<String, Object>) item));
        }
        RectSpec arrow = parseRect((Map<String, Object>) chrome.get("pageArrow"));
        RectSpec clock = parseRect((Map<String, Object>) chrome.get("clockControl"));

        Map<String, ScreenSpec> screens = new LinkedHashMap<>();
        for (Object item : (List<Object>) root.get("screens")) {
            Map<String, Object> obj = (Map<String, Object>) item;
            String key = (String) obj.get("key");
            int desc = ((Number) obj.get("descriptor")).intValue();
            String backdropPath = (String) obj.get("backdropPath");
            boolean clockLive = (Boolean) obj.get("clockLive");
            List<Object> tbRaw = (List<Object>) obj.get("toolbar");
            if (tbRaw.size() != ToolbarSlots.SLOT_COUNT) {
                throw new IllegalArgumentException(
                        "Expected " + ToolbarSlots.SLOT_COUNT + " toolbar slots for " + key + ", got " + tbRaw.size());
            }
            ToolbarSlots.Builder toolbarBuilder = ToolbarSlots.builder();
            for (int i = 0; i < ToolbarSlots.SLOT_COUNT; i++) {
                String name = (String) tbRaw.get(i);
                if (!name.isEmpty()) {
                    toolbarBuilder.set(i, ToolbarCommand.valueOf(name));
                }
            }
            ToolbarSlots toolbar = toolbarBuilder.build();
            List<RectSpec> hotspots = new ArrayList<>();
            for (Object hs : (List<Object>) obj.get("hotspots")) {
                hotspots.add(parseRect((Map<String, Object>) hs));
            }
            List<RectSpec> conditional = new ArrayList<>();
            Object rawCond = obj.get("conditionalHotspots");
            if (rawCond instanceof List<?> condList) {
                for (Object ch : condList) {
                    conditional.add(parseRect((Map<String, Object>) ch));
                }
            }
            List<RectSpec> excluded = new ArrayList<>();
            for (Object exItem : (List<Object>) obj.get("excludedRegions")) {
                excluded.add(parseRect((Map<String, Object>) exItem));
            }
            screens.put(
                    key, new ScreenSpec(key, desc, backdropPath, clockLive, toolbar, hotspots, conditional, excluded));
        }
        return new VectorDocument(slots, arrow, clock, screens);
    }

    private static int[] probeConditionalPoint(RectSpec cond) {
        return switch (cond.id()) {
            case 2 -> new int[] {250, 135};
            case 3 -> new int[] {270, 75};
            case 5 -> new int[] {120, 165};
            case 7 -> new int[] {195, 140};
            case 9 -> new int[] {125, 80};
            case 10 -> new int[] {218, 65};
            default -> new int[] {(cond.x1() + cond.x2()) / 2, (cond.y1() + cond.y2()) / 2};
        };
    }

    private static RectSpec parseRect(Map<String, Object> map) {
        String name = "";
        if (map.containsKey("name")) {
            name = (String) map.get("name");
        } else if (map.containsKey("caption")) {
            name = (String) map.get("caption");
        }
        int id = map.containsKey("id") ? ((Number) map.get("id")).intValue() : 0;
        int slot = map.containsKey("slot") ? ((Number) map.get("slot")).intValue() : 0;
        return new RectSpec(
                name,
                id,
                ((Number) map.get("x1")).intValue(),
                ((Number) map.get("y1")).intValue(),
                ((Number) map.get("x2")).intValue(),
                ((Number) map.get("y2")).intValue(),
                slot);
    }

    private static final class SimpleJsonParser {
        private final String src;
        private int pos;

        SimpleJsonParser(String src) {
            this.src = src;
        }

        Object parseValue() {
            skipWs();
            char ch = src.charAt(pos);
            if (ch == '{') {
                return parseObject();
            }
            if (ch == '[') {
                return parseArray();
            }
            if (ch == '"') {
                return parseString();
            }
            if (ch == 't' || ch == 'f') {
                return parseBoolean();
            }
            return parseNumber();
        }

        private Map<String, Object> parseObject() {
            pos++;
            Map<String, Object> map = new LinkedHashMap<>();
            skipWs();
            if (src.charAt(pos) == '}') {
                pos++;
                return map;
            }
            while (true) {
                skipWs();
                String key = parseString();
                skipWs();
                if (src.charAt(pos++) != ':') {
                    throw new IllegalArgumentException("Expected ':' at " + pos);
                }
                Object val = parseValue();
                map.put(key, val);
                skipWs();
                char next = src.charAt(pos++);
                if (next == '}') {
                    return map;
                }
                if (next != ',') {
                    throw new IllegalArgumentException("Expected ',' at " + pos);
                }
            }
        }

        private List<Object> parseArray() {
            pos++;
            List<Object> list = new ArrayList<>();
            skipWs();
            if (src.charAt(pos) == ']') {
                pos++;
                return list;
            }
            while (true) {
                list.add(parseValue());
                skipWs();
                char next = src.charAt(pos++);
                if (next == ']') {
                    return list;
                }
                if (next != ',') {
                    throw new IllegalArgumentException("Expected ',' at " + pos);
                }
            }
        }

        private String parseString() {
            pos++;
            StringBuilder sb = new StringBuilder();
            while (pos < src.length()) {
                char c = src.charAt(pos++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c == '\\') {
                    char esc = src.charAt(pos++);
                    switch (esc) {
                        case '"', '\\', '/' -> sb.append(esc);
                        case 'n' -> sb.append('\n');
                        case 't' -> sb.append('\t');
                        default -> throw new IllegalArgumentException("Unsupported escape: \\" + esc);
                    }
                } else {
                    sb.append(c);
                }
            }
            throw new IllegalArgumentException("Unterminated string");
        }

        private Boolean parseBoolean() {
            if (src.startsWith("true", pos)) {
                pos += 4;
                return Boolean.TRUE;
            }
            if (src.startsWith("false", pos)) {
                pos += 5;
                return Boolean.FALSE;
            }
            throw new IllegalArgumentException("Expected boolean at " + pos);
        }

        private Number parseNumber() {
            int start = pos;
            if (src.charAt(pos) == '-') {
                pos++;
            }
            while (pos < src.length() && Character.isDigit(src.charAt(pos))) {
                pos++;
            }
            return Integer.parseInt(src.substring(start, pos));
        }

        private void skipWs() {
            while (pos < src.length() && Character.isWhitespace(src.charAt(pos))) {
                pos++;
            }
        }
    }
}
