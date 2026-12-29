package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.headless.CampaignLandmark;
import org.openreunion.headless.CampaignPlaythroughPolicy;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.AlienPictureAsset;
import org.openreunion.media.asset.PlanetPictureAsset;
import org.openreunion.media.asset.RawTextTableAsset;
import org.openreunion.media.asset.TextTableAsset;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.PicMask;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.HeroId;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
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
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonyEconomyView;
import org.openreunion.session.projection.DiplomacyView;
import org.openreunion.session.projection.KnownBodyView;
import org.openreunion.session.projection.MessageLogEntryView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.screen.survey.SurveyScreenHotspots;
import org.openreunion.ui.screen.toolbar.ScreenHotspot;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;

class JadeEncounterDesktopUiTest {
    private static final int COCKPIT_VIEWPORT_TOP_Y = 49;

    static List<Arguments> localMediaEditions() {
        return DesktopMediaSupport.localMediaPairs();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName(
            "Zero-preload Jade arrival renders FirstContact and decoded MESSAGE.TXT modal with deduplicated SFX, NAGY5 cockpit, and FIRST_CONTACT log")
    void naturalJadeEncounterRendersNoticesDeduplicatesSfxDisplaysCockpitAndFormatsLog(
            String editionName, Path mediaDir, @TempDir Path tempDir) {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(mediaDir);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                808L,
                storage);
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(app, session);
            advanceNaturalSessionToJadeMoonNotice(session);

            assertThat(active(session).pendingNotice())
                    .isInstanceOfSatisfying(PendingNoticeView.MoonExploration.class, moon -> {
                        assertThat(moon.bodyId()).isEqualTo("amnesty.p7");
                        assertThat(moon.byCarrier()).isFalse();
                    });

            var audio = app.audioController();
            var mediaRoles = new MediaRoleRepository();
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            CharsetGlyphSheet charset = mediaRoles.readCharsetSheet(admitted);

            // Fleet arrival and MoonExploration each play one cue, even when first observed together.
            audio.clearSfxHistoryForTesting();
            app.renderCpuFrameForTesting();
            assertThat(app.uiState().alertFlashStep()).isEqualTo(61);
            assertThat(Collections.frequency(audio.sfxHistoryForTesting(), "message"))
                    .isEqualTo(2);
            app.renderCpuFrameForTesting();
            assertThat(Collections.frequency(audio.sfxHistoryForTesting(), "message"))
                    .isEqualTo(2);

            // Click MoonExploration -> FirstContact arrives with "message" SFX once
            audio.clearSfxHistoryForTesting();
            clickScene(app, 160, 120);
            assertThat(active(session).pendingNotice())
                    .isInstanceOfSatisfying(PendingNoticeView.FirstContact.class, fc -> {
                        assertThat(fc.factionId()).isEqualTo("jaanosian");
                        assertThat(fc.bodyId()).isEqualTo("amnesty.p7");
                    });
            assertThat(Collections.frequency(audio.sfxHistoryForTesting(), "message"))
                    .isEqualTo(1);
            IndexedCanvas fcCanvas = renderCursorParked(app);
            assertThat(Collections.frequency(audio.sfxHistoryForTesting(), "message"))
                    .isEqualTo(1);

            PendingNoticeView.FirstContact firstContact =
                    (PendingNoticeView.FirstContact) active(session).pendingNotice();
            List<String> expectedContactLines = app.uiState().textCatalogue().formatLines(firstContact.text());
            assertCanvasMatchesCentredModalLines(fcCanvas, charset, expectedContactLines);

            // Click FirstContact -> StoryMessageLine(5) arrives with "attentio" SFX once and MESSAGE.TXT line 5 text
            audio.clearSfxHistoryForTesting();
            clickScene(app, 160, 120);
            assertThat(active(session).pendingNotice())
                    .isInstanceOfSatisfying(PendingNoticeView.StoryMessageLine.class, line -> {
                        assertThat(line.lineNumber()).isEqualTo(5);
                        assertThat(line.subjectId()).isEqualTo("jaanosian");
                    });
            assertThat(Collections.frequency(audio.sfxHistoryForTesting(), "attentio"))
                    .isEqualTo(1);
            IndexedCanvas langCanvas = renderCursorParked(app);
            assertThat(Collections.frequency(audio.sfxHistoryForTesting(), "attentio"))
                    .isEqualTo(1);

            List<String> messageFileLines = mediaRoles.readTextLines(admitted, TextTableAsset.MESSAGES);
            List<String> expectedLangLines = DesktopModalRenderer.splitModalLines(messageFileLines.get(4));
            assertCanvasMatchesCentredModalLines(langCanvas, charset, expectedLangLines);

            // Click StoryMessageLine(5) -> settles notice, keeps Communicator pending, logs FIRST_CONTACT
            clickScene(app, 160, 120);
            assertThat(active(session).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
            assertThat(findResearch(session, "communicator").knowledge()).isEqualTo(ResearchKnowledge.UNKNOWN);
            assertThat(active(session).economy().diplomacy().contactedFactions())
                    .singleElement()
                    .satisfies(cf -> {
                        assertThat(cf.factionId()).isEqualTo("jaanosian");
                        assertThat(cf.relation()).isEqualTo(FactionRelation.NEUTRAL);
                        assertThat(cf.alive()).isTrue();
                    });
            var firstContactMsg = active(session).economy().messages().stream()
                    .filter(m -> "FIRST_CONTACT".equals(m.kind()))
                    .findFirst()
                    .orElseThrow();
            String formattedLog = DesktopResearchAndLogTextCatalogue.formatMessageLogEntry(
                    mediaRoles, admitted, catalogue, firstContactMsg);
            assertThat(formattedLog).contains("Jaanosians");

            dispatch(session, new GameCommand.OpenMessagesLog());
            var logCanvas = renderCursorParked(app);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.MESSAGES_LOG);
            var messages = active(session).economy().messages();
            var languageMessage = messages.getLast();
            assertThat(languageMessage.kind()).isEqualTo("MESSAGE_LINE");
            assertThat(languageMessage.messageLine()).isEqualTo(5);
            assertThat(messages.get(messages.size() - 2)).isEqualTo(firstContactMsg);
            String expectedContact = logEntryText(firstContactMsg, String.join(" ", expectedContactLines));
            String expectedLanguage = logEntryText(languageMessage, messageFileLines.get(4));
            assertThat(formattedLog).isEqualTo(expectedContact);
            assertJadeMessagePixels(
                    logCanvas,
                    charset,
                    mediaRoles.readIndexedPicture(admitted, UiScreenPictureAsset.UZENET),
                    expectedLanguage,
                    expectedContact);

            // Dock Trade fleet at Jaanosian Jade -> NAGY5.PIC cockpit viewport (not NAGY12)
            assertThat(FleetDesktopRenderer.resolveCockpitSurfacePic(
                            catalogue, active(session).economy(), "amnesty.p7"))
                    .isEqualTo("PLANETS/NAGY5.PIC");
            String fleetId = active(session).economy().fleets().selectedMobileFleetId();
            assertThat(dispatch(session, new GameCommand.OpenFleetControl()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(dispatch(session, new GameCommand.ToggleFleetLaunchOrDock(fleetId))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            for (int f = 0; f < 130 && app.uiState().fleet().isLaunchDockAnimating(); f++) {
                app.stepAnimationFrameForTesting();
            }
            app.renderCpuFrameForTesting();

            PicMask windscreenMask = mediaRoles.readCockpitWindscreenMask(admitted);
            int[] actualViewport = sampleViewportPixels(app.presenter().canvas(), windscreenMask);
            int[] expectedTropical = samplePicInMask(
                    windscreenMask, mediaRoles.readIndexedPicture(admitted, PlanetPictureAsset.largeGlobe(5)));
            int[] unexpectedRestricted = samplePicInMask(
                    windscreenMask, mediaRoles.readIndexedPicture(admitted, PlanetPictureAsset.largeGlobe(12)));
            assertThat(actualViewport).isEqualTo(expectedTropical);
            assertThat(actualViewport).isNotEqualTo(unexpectedRestricted);
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName(
            "Clicking any Command Room target acknowledges only the active Jade notice and a held press cannot dismiss the next")
    void jadeNoticesConsumePointerBeforeCommandRoomTargets(String editionName, Path mediaDir) {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var seed = NewGameSeedLoader.loadStandard(catalogue);
        var prefs = ApplicationPreferences.defaults().withMediaDirectory(mediaDir);
        // Six toolbar slots, page arrow, clock, Star Map, and Ship Info door.
        int[][] points = {
            {24, 16}, {72, 16}, {120, 16}, {168, 16}, {216, 16}, {264, 16}, {300, 16}, {280, 40}, {40, 60}, {215, 70}
        };
        for (var point : points) {
            int x = point[0];
            int y = point[1];
            PlaySession session = PlaySession.forMediaTesting(
                    catalogue, seed, prefs, MediaManifestLoader.loadDefault(), 808L, SaveStorage.unavailable());
            var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
            try {
                enterCommandRoom(app, session);
                advanceNaturalSessionToJadeMoonNotice(session);

                observeScenePointer(app, x, y, 0);
                pressBlockingNoticeOverCommandRoomTarget(app, session, x, y, PendingNoticeView.FirstContact.class);
                observeScenePointer(app, x, y, 0);
                pressBlockingNoticeOverCommandRoomTarget(app, session, x, y, PendingNoticeView.StoryMessageLine.class);
                assertThat(active(session).pendingNotice())
                        .isInstanceOfSatisfying(
                                PendingNoticeView.StoryMessageLine.class,
                                line -> assertThat(line.lineNumber()).isEqualTo(5));
                var languageBarrier = session.projection();

                observeScenePointer(app, x, y, PointerButtons.LEFT_BUTTON_BIT);
                assertThat(session.projection())
                        .as("Held button at (%s,%s)", x, y)
                        .isEqualTo(languageBarrier);

                observeScenePointer(app, x, y, 0);
                assertThat(session.projection()).as("Release at (%s,%s)", x, y).isEqualTo(languageBarrier);
                pressBlockingNoticeOverCommandRoomTarget(app, session, x, y, PendingNoticeView.None.class);
                observeScenePointer(app, x, y, 0);
            } finally {
                app.dispose();
            }
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName(
            "Alien Planet Info thresholds, Mode 1 lore and garrison stores, SHIPS transition, Colony Surface EPULT10, Star Map foreign fleet tabs, and Morgrul Fall NAGY12 match contract")
    void rendersAlienPlanetInfoMode1ShipsEpultStarMapAndMorgrulFallAcrossEditions(
            String editionName, Path mediaDir, @TempDir Path tempDir) {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(mediaDir);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                808L,
                storage);
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(app, session);
            var mediaRoles = new MediaRoleRepository();
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            CharsetGlyphSheet charset = mediaRoles.readCharsetSheet(admitted);
            IndexedPicture hatter4 = mediaRoles.readIndexedPicture(admitted, PlanetPictureAsset.backdrop(4));
            advanceNaturalSessionToJadeMoonNotice(session, () -> {
                assertThat(active(session).knownBodies())
                        .filteredOn(kb -> "amnesty.p7".equals(kb.bodyId()))
                        .singleElement()
                        .satisfies(kb -> {
                            assertThat(kb.surveyed()).isTrue();
                            assertThat(kb.visited()).isFalse();
                        });
                dispatch(session, new GameCommand.OpenStarMap());
                app.renderCpuFrameForTesting();
                app.uiState().survey().setStarMapZoomedBodyId("amnesty.p7");
                app.renderCpuFrameForTesting();
                assertKeyedRegionDrawn(app.presenter().canvas(), hatter4, 194, 18, 33, 9, 270, 54, 0x40);
                dispatch(session, new GameCommand.ReturnToCommandRoom());
            });
            clickScene(app, 160, 120); // MoonExploration -> FirstContact
            clickScene(app, 160, 120); // FirstContact -> StoryMessageLine(5)
            clickScene(app, 160, 120); // StoryMessageLine(5) -> settled

            dispatch(session, new GameCommand.OpenCampaignDisk());
            assertThat(dispatch(session, new GameCommand.RequestSave(1, "jade-base"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);

            var loadResult = storage.read(new SaveSlot.ManualSlot(1), catalogue);
            assertThat(loadResult).isInstanceOf(SaveStorage.LoadResult.Loaded.class);
            CampaignSnapshot base = ((SaveStorage.LoadResult.Loaded) loadResult).snapshot();

            // 1. InfoLevel 29: FAJ0, No/No/Tropical life supporting, starMapOwnerFlag=0, Mode 1 denied with "x"
            CampaignSnapshot snap29 = withJadeIntelAndFacility(base, 29, false, false, false);
            writeAndLoadSlot(session, storage, 2, snap29);
            assertThat(active(session).economy().body("amnesty.p7")).hasValueSatisfying(b -> {
                assertThat(b.visibleOwnerOrdinal()).isZero();
                assertThat(b.starMapOwnerFlag()).isZero();
            });
            dispatch(session, new GameCommand.SelectBody("amnesty.p7"));
            dispatch(session, new GameCommand.OpenColonyInfo());
            IndexedCanvas c29 = renderCursorParked(app);
            assertTextDrawn(c29, charset, 97, 69, 36, "No", 0xF9);
            assertTextDrawn(c29, charset, 97, 101, 35, "No", 0xF9);
            assertTextDrawn(c29, charset, 97, 117, 36, "Tropical, life supporting", 0xF9);
            assertPictureRegionMatches(
                    c29,
                    mediaRoles.readIndexedPicture(admitted, PlanetPictureAsset.speciesIcon(0)),
                    2,
                    2,
                    53,
                    43,
                    2,
                    51,
                    0x70);

            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, 25, 70);
            assertThat(app.uiState().colonyInfoMode()).isZero();
            assertThat(app.audioController().sfxHistoryForTesting()).contains("x");

            // 2. InfoLevel 30: FAJ13, "ALIEN PLANET: Jade", Unknown/Unknown/enemy movement, starMapOwnerFlag=1
            CampaignSnapshot snap30 = withJadeIntelAndFacility(base, 30, false, false, false);
            writeAndLoadSlot(session, storage, 3, snap30);
            assertThat(active(session).economy().body("amnesty.p7")).hasValueSatisfying(b -> {
                assertThat(b.visibleOwnerOrdinal()).isEqualTo(13);
                assertThat(b.starMapOwnerFlag()).isEqualTo(1);
            });
            dispatch(session, new GameCommand.SelectBody("amnesty.p7"));
            dispatch(session, new GameCommand.OpenColonyInfo());
            IndexedCanvas c30 = renderCursorParked(app);
            assertTextDrawn(c30, charset, 94, 53, 35, "ALIEN PLANET: Jade", 0xF9);
            assertTextDrawn(c30, charset, 97, 69, 36, "Unknown", 0xF9);
            assertTextDrawn(c30, charset, 97, 101, 35, "Unknown", 0xF9);
            assertTextDrawn(c30, charset, 97, 117, 36, "Tropical, enemy movement", 0xF9);
            assertPictureRegionMatches(
                    c30,
                    mediaRoles.readIndexedPicture(admitted, PlanetPictureAsset.speciesIcon(13)),
                    2,
                    2,
                    53,
                    43,
                    2,
                    51,
                    0x70);

            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, 25, 70);
            assertThat(app.uiState().colonyInfoMode()).isZero();
            assertThat(app.audioController().sfxHistoryForTesting()).contains("x");

            // Verify EPULT10 renders alien facility tiles even when infoLevel < 40 (redacted population() == 0)
            CampaignSnapshot snap25Facility = withJadeIntelAndFacility(base, 25, false, true, false);
            writeAndLoadSlot(session, storage, 5, snap25Facility);
            dispatch(session, new GameCommand.SelectBody("amnesty.p7"));
            dispatch(session, new GameCommand.OpenColonySurface());
            IndexedCanvas surfCanvas = renderCursorParked(app);
            SurfaceBuildingTiles.BuildingTiles cmdTiles = SurfaceBuildingTiles.forFacility("command-centre");
            IndexedPicture epult10 = mediaRoles.readIndexedPicture(admitted, PlanetPictureAsset.buildingsNight(10));
            IndexedPicture epul10 = mediaRoles.readIndexedPicture(admitted, PlanetPictureAsset.buildings(10));
            boolean anyDiffFromEpul = false;
            for (int dy = 0; dy < cmdTiles.rows(); dy++) {
                for (int dx = 0; dx < cmdTiles.columns(); dx++) {
                    int ord = SurfaceBuildingTiles.tileOrdinalForStage(cmdTiles, dx, dy, 0);
                    int sx = (ord % 20) * 16;
                    int sy = (ord / 20) * 16;
                    int dstX = 93 + (dx * 16);
                    int dstY = 53 + (dy * 16);
                    assertPictureRegionMatches(surfCanvas, epult10, sx, sy, 16, 16, dstX, dstY, 0xB0);
                    if (!regionEqualsPicture(surfCanvas, epul10, sx, sy, 16, 16, dstX, dstY, 0xB0)) {
                        anyDiffFromEpul = true;
                    }
                }
            }
            assertThat(anyDiffFromEpul).isTrue();

            // 3. InfoLevel 40 + Spy Ship + facility: Mode 0/Mode 1 (ALIEN2, SZ_FAJ, garrison), SHIPS, Star Map
            CampaignSnapshot snap40 = withJadeIntelAndFacility(base, 40, true, true, false);
            writeAndLoadSlot(session, storage, 4, snap40);
            assertThat(active(session).economy().body("amnesty.p7")).hasValueSatisfying(b -> {
                assertThat(b.visibleOwnerOrdinal()).isEqualTo(2);
                assertThat(b.starMapOwnerFlag()).isEqualTo(3);
            });
            dispatch(session, new GameCommand.SelectBody("amnesty.p7"));
            dispatch(session, new GameCommand.OpenColonyInfo());
            IndexedCanvas c40 = renderCursorParked(app);
            assertTextDrawn(c40, charset, 94, 53, 35, "Jaanosians planet: Jade", 0xF9);
            assertTextDrawn(c40, charset, 97, 69, 36, "30000 alien", 0xF9);
            assertTextDrawn(c40, charset, 97, 101, 35, "Enhanced", 0xF9);
            assertTextDrawn(c40, charset, 97, 117, 36, "Tropical, Alien colony", 0xF9);
            assertTextDrawn(c40, charset, 194, 149, 20, "Colony", 0xF9);
            assertPictureRegionMatches(
                    c40,
                    mediaRoles.readIndexedPicture(admitted, PlanetPictureAsset.speciesIcon(2)),
                    2,
                    2,
                    53,
                    43,
                    2,
                    51,
                    0x70);

            // Enter Mode 1 -> ALIEN2.PIC, SZ_FAJ.RAW race-2 slice, garrison stores Hunter: 10 / Trooper: 10
            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, 25, 70);
            assertThat(app.uiState().colonyInfoMode()).isEqualTo(1);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("x");
            IndexedCanvas m1 = renderCursorParked(app);
            assertPictureRegionMatches(
                    m1,
                    mediaRoles.readIndexedPicture(admitted, AlienPictureAsset.portrait(2)),
                    1,
                    1,
                    94,
                    143,
                    2,
                    54,
                    0x60);
            List<String> szFaj = mediaRoles.readRawSlots(admitted, RawTextTableAsset.SPECIES_NAMES, 35);
            assertTextDrawn(m1, charset, 105, 54, 35, szFaj.get(12), 0xFC);
            assertTextDrawn(m1, charset, 105, 72, 35, szFaj.get(13), 0xF9);
            assertTextDrawn(m1, charset, 104, 156, 11, "Hunter", 0xF9);
            assertTextDrawn(m1, charset, 176, 156, 3, "10", 0xFC);
            assertTextDrawn(m1, charset, 197, 156, 16, "Trooper", 0xF9);
            assertTextDrawn(m1, charset, 299, 156, 3, "10", 0xFC);

            // Return Mode 1 -> Mode 0, then click SHIPS (25, 115) -> "baseeff" SFX + SHIP_INFO
            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, 160, 120);
            assertThat(app.uiState().colonyInfoMode()).isZero();
            assertThat(app.audioController().sfxHistoryForTesting()).contains("x");

            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, 25, 115);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.SHIP_INFO);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("baseeff");

            // Zoomed Star Map: flag=3 at centre (144, 108), player fleet slot 1, Jaanosian Fleet 1 odd slot 3 (kind 5)
            dispatch(session, new GameCommand.OpenStarMap());
            app.renderCpuFrameForTesting();
            app.uiState().survey().setStarMapZoomedBodyId("amnesty.p7");
            app.renderCpuFrameForTesting();
            List<StarMapOrbitalTabs.ZoomedFleetTab> tabs =
                    StarMapOrbitalTabs.zoomedOrbitalTabs(catalogue, active(session), "amnesty.p7");
            assertThat(tabs).hasSize(2);
            assertThat(tabs.get(0).slotIndex()).isEqualTo(1);
            assertThat(tabs.get(0).playerFleet()).isNotNull();
            assertThat(tabs.get(1).slotIndex()).isEqualTo(3);
            assertThat(tabs.get(1).kind()).isEqualTo(5);
            assertThat(tabs.get(1).caption()).isEqualTo("Jaanosian Fleet 1");
            assertThat(tabs.get(1).foreignFleet()).isNotNull();

            assertKeyedRegionDrawn(app.presenter().canvas(), hatter4, 17, 34, 7, 7, 144, 108, 0x40);
            assertKeyedRegionDrawn(app.presenter().canvas(), hatter4, 129, 1, 31, 15, 257, 66, 0x40);

            app.audioController().clearSfxHistoryForTesting();
            clickScene(app, 272, 74); // Left-click odd slot 3 (Jaanosian Fleet 1)
            assertThat(app.audioController().sfxHistoryForTesting()).contains("x");
            assertThat(app.uiState().survey().starMapSelectedFleetIdx()).isEqualTo(3);
            assertThat(DesktopToolbarResolver.activeToolbar(session.catalogue(), session.projection(), app.uiState())
                            .contains(ToolbarCommand.MOVE_UNITS))
                    .isFalse();

            app.audioController().clearSfxHistoryForTesting();
            clickSceneRight(app, 272, 74); // Right-click odd slot 3 -> stays on STAR_MAP with "x"
            assertThat(app.audioController().sfxHistoryForTesting()).containsExactly("x");
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.STAR_MAP);

            // Verify catalogue colonisability on Hartmann (icy), Kepler (desert), Apollo (desert), and Swampy bodies
            var hartmannBody = active(session).economy().body("amnesty.p7.m4").orElseThrow();
            var keplerBody = active(session).economy().body("amnesty.p7.m8").orElseThrow();
            var apolloBody = active(session).economy().body("amnesty.p5.m1").orElseThrow();
            var swampyBody = active(session).economy().body("amnesty.p6").orElseThrow();
            assertThat(DesktopWorldTextCatalogue.formatPopulationAttitude(
                            apolloBody,
                            DesktopWorldTextCatalogue.describeBodySurface(catalogue, "amnesty.p5.m1"),
                            30,
                            true))
                    .isEqualTo("Empty planet, ready for colonisation");
            assertThat(DesktopWorldTextCatalogue.formatPopulationAttitude(
                            swampyBody,
                            DesktopWorldTextCatalogue.describeBodySurface(catalogue, "amnesty.p6"),
                            30,
                            true))
                    .isEqualTo("No");
            dispatch(session, new GameCommand.SelectBody("amnesty.p7.m4"));
            dispatch(session, new GameCommand.OpenColonyInfo());
            assertTextDrawn(renderCursorParked(app), charset, 97, 117, 36, "Icy, Alien colony", 0xF9);
            assertThat(hartmannBody.alienColonyVisible()).isTrue();
            dispatch(session, new GameCommand.SelectBody("amnesty.p7.m8"));
            assertTextDrawn(renderCursorParked(app), charset, 97, 117, 36, "Desert, Alien colony", 0xF9);
            assertThat(keplerBody.alienColonyVisible()).isTrue();
            dispatch(session, new GameCommand.ReturnToCommandRoom());

            // 4. Arm Fall timer = 1 -> advance 1 hour -> acknowledge line 11 -> Morgrul-owned Jade -> NAGY12.PIC,
            // plus Morgrul Planet Info Mode 0/1 (FAJ3/ALIEN3/SZ_FAJ) and Star Map flag 4
            CampaignSnapshot fallSnap = withJadeIntelAndFacility(base, 40, false, false, true);
            writeAndLoadSlot(session, storage, 6, fallSnap);
            advanceOneHour(session);
            assertThat(active(session).pendingNotice())
                    .isInstanceOfSatisfying(
                            PendingNoticeView.StoryMessageLine.class,
                            l -> assertThat(l.lineNumber()).isEqualTo(11));
            clickScene(app, 160, 120);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_SCENE);
            clickScene(app, 160, 100);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(FleetDesktopRenderer.resolveCockpitSurfacePic(
                            catalogue, active(session).economy(), "amnesty.p7"))
                    .isEqualTo("PLANETS/NAGY12.PIC");

            dispatch(session, new GameCommand.OpenCampaignDisk());
            assertThat(dispatch(session, new GameCommand.RequestSave(7, "post-fall"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            CampaignSnapshot postFallBase =
                    ((SaveStorage.LoadResult.Loaded) storage.read(new SaveSlot.ManualSlot(7), catalogue)).snapshot();
            CampaignSnapshot postFallSpy = withJadeIntelAndFacility(postFallBase, 40, true, false, false);
            writeAndLoadSlot(session, storage, 8, postFallSpy);
            var morgrulJade = active(session).economy().body("amnesty.p7").orElseThrow();
            assertThat(morgrulJade.visibleOwnerOrdinal()).isEqualTo(3);
            assertThat(morgrulJade.starMapOwnerFlag()).isEqualTo(4);
            dispatch(session, new GameCommand.SelectBody("amnesty.p7"));
            dispatch(session, new GameCommand.OpenColonyInfo());
            IndexedCanvas morgrulM0 = renderCursorParked(app);
            assertTextDrawn(morgrulM0, charset, 94, 53, 35, "The Morgruls planet: Jade", 0xF9);
            assertPictureRegionMatches(
                    morgrulM0,
                    mediaRoles.readIndexedPicture(admitted, PlanetPictureAsset.speciesIcon(3)),
                    2,
                    2,
                    53,
                    43,
                    2,
                    51,
                    0x70);
            clickScene(app, 25, 70);
            assertThat(app.uiState().colonyInfoMode()).isEqualTo(1);
            IndexedCanvas morgrulM1 = renderCursorParked(app);
            assertPictureRegionMatches(
                    morgrulM1,
                    mediaRoles.readIndexedPicture(admitted, AlienPictureAsset.portrait(3)),
                    1,
                    1,
                    94,
                    143,
                    2,
                    54,
                    0x60);
            assertTextDrawn(morgrulM1, charset, 105, 54, 35, szFaj.get(24), 0xFC);
            assertTextDrawn(
                    morgrulM1,
                    charset,
                    176,
                    156,
                    3,
                    Integer.toString(morgrulJade.visibleAlienGarrison().getOrDefault(UnitClass.HUNTER, 0)),
                    0xFC);
            dispatch(session, new GameCommand.OpenStarMap());
            app.renderCpuFrameForTesting();
            app.uiState().survey().setStarMapZoomedBodyId("amnesty.p7");
            app.renderCpuFrameForTesting();
            assertKeyedRegionDrawn(app.presenter().canvas(), hatter4, 25, 34, 7, 7, 144, 108, 0x40);
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Star Map zoomed planet sets hasZoomedGroups and suppresses NONE when allied relation-6 force is active at mission <= 1 without clickable tabs")
    void starMapZoomedViewSuppressesNoneWhenAlliedForcePresentWithoutTabs(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ImprovementSelections improvements = ImprovementSelections.allOff()
                .with(Improvement.KEYBOARD_INPUT, true)
                .with(Improvement.AUTOSAVE, true);
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(floppyDir);
        var storage = new FileSaveStorage(tempDir.resolve("saves"));
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                811L,
                storage);
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(app, session);
            SessionProjection baseProj = session.projection();
            var baseActive = (CampaignView.Active) baseProj.campaign();
            var patchedBodies =
                    new ArrayList<BodyEconomyView>(baseActive.economy().bodies().size());
            for (var b : baseActive.economy().bodies()) {
                if ("amnesty.p4".equals(b.bodyId())) {
                    patchedBodies.add(BodyEconomyView.builder(b.bodyId(), b.ores())
                            .ownedByPlayer(false)
                            .founded(false)
                            .foundingHoursRemaining(0)
                            .population(0)
                            .growthRemainder(0)
                            .hospitalRemainder(0)
                            .development(0)
                            .taxRate(0)
                            .morale(0.0)
                            .moraleTarget(0)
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
                            .cockpitRestrictedArea(false)
                            .visibleOwnerOrdinal(0)
                            .visibleOwnerDisplayName(LocalisedText.NONE)
                            .alienColonyVisible(false)
                            .alienMinerStationVisible(false)
                            .hasAlienSurfaceOverlay(false)
                            .starMapOwnerFlag(0)
                            .hasZoomedVisibleBase(false)
                            .visibleAlienGarrison(Map.of())
                            .satellite(SatelliteState.NONE)
                            .spyShips(0)
                            .hasZoomedAlliedForce(true)
                            .build());
                } else {
                    patchedBodies.add(b);
                }
            }
            var patchedKnown =
                    new ArrayList<KnownBodyView>(baseActive.knownBodies().size());
            for (var kb : baseActive.knownBodies()) {
                if ("amnesty.p4".equals(kb.bodyId())) {
                    patchedKnown.add(new KnownBodyView(
                            kb.bodyId(),
                            kb.systemId(),
                            kb.displayName(),
                            kb.surveyed(),
                            kb.infoLevel(),
                            kb.miningReady(),
                            true));
                } else {
                    patchedKnown.add(kb);
                }
            }
            var modEco = ColonyEconomyView.builder()
                    .selectedBodyId("amnesty.p4")
                    .terminalHomeLoss(baseActive.economy().terminalHomeLoss())
                    .treasuryCarry(baseActive.economy().treasuryCarry())
                    .bodies(patchedBodies)
                    .facilities(baseActive.economy().facilities())
                    .personnel(baseActive.economy().personnel())
                    .spaceLocal(baseActive.economy().spaceLocal())
                    .homeItemStock(baseActive.economy().homeItemStock())
                    .research(baseActive.economy().research())
                    .manufacturing(baseActive.economy().manufacturing())
                    .recon(baseActive.economy().recon())
                    .messages(baseActive.economy().messages())
                    .fleets(baseActive.economy().fleets())
                    .diplomacy(new DiplomacyView(
                            List.of(new DiplomacyView.ContactedFactionView(
                                    "kall",
                                    LocalisedText.of(TextKey.FACTION_PLURAL_KALL),
                                    FactionRelation.ALLIED,
                                    true,
                                    IntelligenceReportLevel.NONE)),
                            List.of(),
                            new ActiveInteractionView.None(),
                            0))
                    .build();
            var modActive = new CampaignView.Active(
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
                    patchedKnown,
                    baseActive.localForces(),
                    baseActive.pendingNotice(),
                    modEco);
            var targetView = modActive.economy().body("amnesty.p4").orElseThrow();
            assertThat(targetView.hasZoomedVisibleBase()).isFalse();
            assertThat(targetView.hasZoomedAlliedForce()).isTrue();
            assertThat(StarMapOrbitalTabs.zoomedOrbitalTabs(catalogue, modActive, "amnesty.p4"))
                    .isEmpty();

            var modProj = new SessionProjection(
                    baseProj.sessionId(),
                    baseProj.revision(),
                    baseProj.health(),
                    NavigationScreen.STAR_MAP,
                    baseProj.campaignCreated(),
                    baseProj.mediaState(),
                    baseProj.improvementSelections(),
                    modActive,
                    baseProj.saveRequestStatus(),
                    baseProj.legalNextCommands());
            app.uiState().syncScreenTransition(modProj.sessionId(), NavigationScreen.STAR_MAP);
            app.uiState().survey().setStarMapZoomedBodyId("amnesty.p4");
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            DesktopScreenCompositor.renderOriginalFrame(
                    app.presenter(),
                    app.mediaRoles(),
                    admitted,
                    catalogue,
                    modProj,
                    app.uiState(),
                    List.of(),
                    app.slotLabelStore());
            IndexedCanvas canvas = app.presenter().canvas();
            IndexedPicture hatter4 = app.mediaRoles().readIndexedPicture(admitted, PlanetPictureAsset.backdrop(4));
            // With hasZoomedAlliedForce=true and visited=true, neither UNVISITED nor NONE indicator is blitted.
            assertThat(regionEqualsPicture(canvas, hatter4, 194, 28, 33, 9, 270, 54, 0x40))
                    .isFalse();
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Zoomed unvisited planets hide moons and moon hotspots in Star Map and Destination Picker until fleet visit sets visited=true")
    void zoomedUnvisitedPlanetsHideMoonsAndHotspotsUntilVisited(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();

        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff())
                .withMediaDirectory(floppyDir);
        PlaySession session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                815L,
                new FileSaveStorage(tempDir.resolve("saves")));
        var app = DesktopApplication.forTesting(session, prefs, PreferencesPersistence.ephemeral());
        try {
            enterCommandRoom(app, session);
            var mediaRoles = new MediaRoleRepository();
            AdmittedMediaSet admitted = session.admittedMediaSet().orElseThrow();
            IndexedPicture hatter2 = mediaRoles.readIndexedPicture(admitted, PlanetPictureAsset.backdrop(2));
            IndexedPicture hatter4 = mediaRoles.readIndexedPicture(admitted, PlanetPictureAsset.backdrop(4));

            // 1) Klatoo (amnesty.p2) at game start is known (visited=false): no moons or moon hotspots.
            assertUnvisitedZoomedPlanetHidesMoons(app, session, catalogue, hatter2, hatter4, "amnesty.p2");

            // 2) Newly discovered Jade (amnesty.p7) before any fleet arrives (visited=false): no moons or hotspots.
            advanceNaturalSessionToJadeMoonNotice(session, () -> {
                assertUnvisitedZoomedPlanetHidesMoons(app, session, catalogue, hatter2, hatter4, "amnesty.p7");
                dispatch(session, new GameCommand.ReturnToCommandRoom());
            });
            clickScene(app, 160, 120); // MoonExploration -> FirstContact
            clickScene(app, 160, 120); // FirstContact -> StoryMessageLine(5)
            clickScene(app, 160, 120); // StoryMessageLine(5) -> settled

            // 3) After fleet arrival sets visited=true, all 8 moons of Jade render and expose hotspots 20..27.
            CampaignView.Active visitedActive = active(session);
            assertThat(visitedActive.knownBodies())
                    .filteredOn(kb -> "amnesty.p7".equals(kb.bodyId()))
                    .singleElement()
                    .satisfies(kb -> assertThat(kb.visited()).isTrue());

            dispatch(session, new GameCommand.OpenStarMap());
            app.renderCpuFrameForTesting();
            app.uiState().survey().setStarMapZoomedBodyId("amnesty.p7");
            List<SurveyScreenHotspots.StarMapBodyPlacement> visitedPlacements =
                    StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                            catalogue, visitedActive, app.uiState().survey());
            assertThat(visitedPlacements).hasSize(9);
            assertThat(visitedPlacements.stream()
                            .map(SurveyScreenHotspots.StarMapBodyPlacement::logicalId)
                            .toList())
                    .containsExactlyInAnyOrder(19, 20, 21, 22, 23, 24, 25, 26, 27);
            assertThat(
                            SurveyDesktopInput.resolveScreenHotspots(
                                            catalogue, visitedActive, NavigationScreen.STAR_MAP, app.uiState())
                                    .stream()
                                    .map(ScreenHotspot::logicalId)
                                    .filter(id -> id >= 19)
                                    .toList())
                    .containsExactlyInAnyOrder(19, 20, 21, 22, 23, 24, 25, 26, 27);
            assertThat(FleetDesktopInput.resolveScreenHotspots(
                                    catalogue, visitedActive, NavigationScreen.DESTINATION_PICKER, app.uiState())
                            .stream()
                            .map(ScreenHotspot::logicalId)
                            .filter(id -> id >= 19)
                            .toList())
                    .containsExactlyInAnyOrder(19, 20, 21, 22, 23, 24, 25, 26, 27);

            IndexedCanvas visitedCanvas = renderCursorParked(app);
            assertThat(countOrbitalViewportNonBackdropPixels(visitedCanvas, hatter2))
                    .isPositive();
        } finally {
            app.dispose();
        }
    }

    private static void assertUnvisitedZoomedPlanetHidesMoons(
            DesktopApplication app,
            PlaySession session,
            DefinitionCatalogue catalogue,
            IndexedPicture hatter2,
            IndexedPicture hatter4,
            String planetId) {
        CampaignView.Active current = active(session);
        assertThat(current.knownBodies())
                .filteredOn(kb -> planetId.equals(kb.bodyId()))
                .singleElement()
                .satisfies(kb -> assertThat(kb.visited()).isFalse());

        dispatch(session, new GameCommand.OpenStarMap());
        app.renderCpuFrameForTesting();
        app.uiState().survey().setStarMapZoomedBodyId(planetId);
        List<SurveyScreenHotspots.StarMapBodyPlacement> placements =
                StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(
                        catalogue, current, app.uiState().survey());
        assertThat(placements).singleElement().satisfies(p -> {
            assertThat(p.logicalId()).isEqualTo(19);
            assertThat(p.bodyId()).isEqualTo(planetId);
        });
        assertThat(
                        SurveyDesktopInput.resolveScreenHotspots(
                                        catalogue, current, NavigationScreen.STAR_MAP, app.uiState())
                                .stream()
                                .map(ScreenHotspot::logicalId)
                                .filter(id -> id >= 19)
                                .toList())
                .containsExactly(19);
        assertThat(
                        FleetDesktopInput.resolveScreenHotspots(
                                        catalogue, current, NavigationScreen.DESTINATION_PICKER, app.uiState())
                                .stream()
                                .map(ScreenHotspot::logicalId)
                                .filter(id -> id >= 19)
                                .toList())
                .containsExactly(19);

        IndexedCanvas canvas = renderCursorParked(app);
        assertKeyedRegionDrawn(canvas, hatter4, 194, 18, 33, 9, 270, 54, 0x40);
        assertThat(countOrbitalViewportNonBackdropPixels(canvas, hatter2)).isZero();
    }

    private static int countOrbitalViewportNonBackdropPixels(IndexedCanvas canvas, IndexedPicture hatter2) {
        int diff = 0;
        for (int y = 49; y < 200; y++) {
            for (int x = 0; x < 256; x++) {
                if (x >= 144 && x < 176 && y >= 108 && y < 140) {
                    continue;
                }
                int expected = (hatter2.indexAt(x, y - 49) + 0x40) & 0xFF;
                if (canvas.pixelAt(x, y) != expected) {
                    diff++;
                }
            }
        }
        return diff;
    }

    private static void writeAndLoadSlot(
            PlaySession session, FileSaveStorage storage, int slotIndex, CampaignSnapshot snapshot) {
        var slot = new SaveSlot.ManualSlot(slotIndex);
        storage.write(slot, SaveKind.MANUAL, snapshot);
        assertThat(dispatch(session, new GameCommand.OpenCampaignDisk()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(dispatch(session, new GameCommand.LoadSave(slot)).status()).isEqualTo(CommandStatus.APPLIED);
    }

    private static CampaignSnapshot withJadeIntelAndFacility(
            CampaignSnapshot base,
            int infoLevel,
            boolean addSpyShip,
            boolean addCommandCentre,
            boolean armImmediateFall) {
        var jadePlanet = base.universe().planets().keySet().stream()
                .filter(p -> "amnesty.p7".equals(p.toBodyId().value()))
                .findFirst()
                .orElseThrow();
        var updatedBodies = new ArrayList<CampaignSnapshot.BodyKnowledge>(
                base.universe().bodies().size());
        boolean foundJade = false;
        for (CampaignSnapshot.BodyKnowledge bk : base.universe().bodies()) {
            String bodyKey = bk.body().toBodyId().value();
            if ("amnesty.p7".equals(bodyKey) || "amnesty.p7.m4".equals(bodyKey) || "amnesty.p7.m8".equals(bodyKey)) {
                updatedBodies.add(new CampaignSnapshot.BodyKnowledge(bk.body(), true, infoLevel, bk.miningReady()));
                if ("amnesty.p7".equals(bodyKey)) {
                    foundJade = true;
                }
            } else {
                updatedBodies.add(bk);
            }
        }
        if (!foundJade) {
            updatedBodies.add(new CampaignSnapshot.BodyKnowledge(jadePlanet, true, infoLevel, true));
        }
        var updatedPlanets = new LinkedHashMap<>(base.universe().planets());
        updatedPlanets.put(jadePlanet, infoLevel >= 40 ? PlanetKnowledge.EXPLORED : PlanetKnowledge.DISCOVERED);
        var updatedUniverse = new CampaignSnapshot.UniverseKnowledge(
                base.universe().names(), base.universe().systems(), updatedPlanets, updatedBodies);

        OpeningRecords recs = base.strategic().records();
        var updatedDeps =
                new ArrayList<OpeningRecords.Deployment>(recs.deployments().size());
        for (OpeningRecords.Deployment dep : recs.deployments()) {
            if ("amnesty.p7".equals(dep.body())) {
                updatedDeps.add(new OpeningRecords.Deployment(
                        dep.body(), dep.droids(), dep.solar(), dep.satellite(), addSpyShip ? 1 : dep.spyShips()));
            } else {
                updatedDeps.add(dep);
            }
        }
        var updatedRecs = new OpeningRecords(
                recs.colonies(),
                updatedDeps,
                recs.retainedConstructionPower(),
                recs.candidateMemory(),
                recs.researchWork(),
                recs.queue(),
                recs.pieceWork(),
                recs.items(),
                recs.localAvailability());

        RetainedEconomyState eco = base.strategic().economy();
        StoryClockState clocks = eco.storyClocks();
        StoryClockState updatedClocks = armImmediateFall
                ? StoryClockState.builder()
                        .jaanosianMeeting1Done(clocks.jaanosianMeeting1Done())
                        .jaanosianMeeting1Timer(clocks.jaanosianMeeting1Timer())
                        .jaanosianMeeting2Done(clocks.jaanosianMeeting2Done())
                        .jaanosianMeeting2Timer(clocks.jaanosianMeeting2Timer())
                        .jaanosianSosDone(true)
                        .jaanosianFallTimer(1)
                        .morgrulAttack1Done(clocks.morgrulAttack1Done())
                        .morgrulAttack1Timer(clocks.morgrulAttack1Timer())
                        .morgrulAttack2Done(clocks.morgrulAttack2Done())
                        .morgrulAttack2Timer(clocks.morgrulAttack2Timer())
                        .deviceRevealed(clocks.deviceRevealed())
                        .deviceRevealTimer(clocks.deviceRevealTimer())
                        .build()
                : clocks;
        RetainedEconomyState updatedEco = eco.toBuilder()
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
                .storyClocks(updatedClocks)
                .build();
        var updatedStrategic =
                new StrategicState(base.strategic().politics(), base.strategic().forces(), updatedRecs, updatedEco);

        var updatedFacilities = new ArrayList<CampaignSnapshot.FacilityEntry>(base.facilities());
        long nextSeq = base.facilityAllocatorLastSequence();
        if (addCommandCentre) {
            var ccType = base.facilities().stream()
                    .map(f -> f.installation().type())
                    .filter(t -> "command-centre".equals(t.value()))
                    .findFirst()
                    .orElseThrow();
            nextSeq++;
            updatedFacilities.add(new CampaignSnapshot.FacilityEntry(
                    nextSeq,
                    new FacilityInstallation(
                            ccType,
                            new FacilityInstallation.Site(jadePlanet, 1, 1),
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
                updatedUniverse,
                updatedFacilities,
                nextSeq,
                base.inventions(),
                base.noticeAllocatorLastSequence(),
                updatedStrategic);
    }

    private static void advanceNaturalSessionToJadeMoonNotice(PlaySession session) {
        advanceNaturalSessionToJadeMoonNotice(session, () -> {});
    }

    private static void advanceNaturalSessionToJadeMoonNotice(PlaySession session, Runnable beforeJadeLaunch) {
        var policy = new CampaignPlaythroughPolicy();
        var discovery = policy.advanceTo(session, CampaignLandmark.JADE_DISCOVERED, 30_000);
        assertThat(discovery.stopped()).as(discovery.detail()).isTrue();
        beforeJadeLaunch.run();
        var arrival = policy.advanceUntil(
                session,
                CampaignLandmark.JADE_FIRST_CONTACT,
                p -> p.campaign() instanceof CampaignView.Active active
                        && active.pendingNotice() instanceof PendingNoticeView.MoonExploration moon
                        && "amnesty.p7".equals(moon.bodyId()),
                30_000);
        assertThat(arrival.stopped()).as(arrival.detail()).isTrue();
        assertThat(active(session).pendingNotice()).isInstanceOf(PendingNoticeView.MoonExploration.class);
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

    private static ResearchProjectView findResearch(PlaySession session, String inventionId) {
        return active(session).economy().research().projects().stream()
                .filter(p -> inventionId.equals(p.inventionId()))
                .findFirst()
                .orElseThrow();
    }

    private static void enterCommandRoom(DesktopApplication app, PlaySession session) {
        dispatch(session, new GameCommand.OpenNewGameSetup());
        dispatch(session, new GameCommand.AdvanceFromNewGameSetup());
        dispatch(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        clickScene(app, 160, 100);
    }

    private static CampaignView.Active active(PlaySession session) {
        return (CampaignView.Active) session.projection().campaign();
    }

    private static CommandOutcome dispatch(PlaySession session, GameCommand cmd) {
        return session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, cmd));
    }

    private static void pressBlockingNoticeOverCommandRoomTarget(
            DesktopApplication app, PlaySession session, int x, int y, Class<? extends PendingNoticeView> nextNotice) {
        var before = session.projection();
        var campaign = active(session);
        int page = app.uiState().toolbarPage();
        app.uiState().setHoverCaption("Previous hotspot");
        app.uiState().setCursorId(1);

        observeScenePointer(app, x, y, PointerButtons.LEFT_BUTTON_BIT);

        assertThat(session.projection().revision())
                .as("Command count at (%s,%s)", x, y)
                .isEqualTo(before.revision() + 1);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        assertThat(active(session).pendingNotice()).isInstanceOf(nextNotice);
        assertThat(active(session).elapsedHours()).isEqualTo(campaign.elapsedHours());
        // Final ACK completes the suspended hour and clears its counter without another Clock opportunity.
        int expectedCounter = nextNotice == PendingNoticeView.None.class ? 0 : campaign.opportunityCounter();
        assertThat(active(session).opportunityCounter())
                .as("Opportunity counter after advancing to %s at (%s,%s)", nextNotice.getSimpleName(), x, y)
                .isEqualTo(expectedCounter);
        assertThat(app.uiState().toolbarPage()).isEqualTo(page);
        assertThat(app.uiState().isCommandRoomDoorAnimating()).isFalse();
        assertThat(app.uiState().activeHold()).isEqualTo(DesktopUiState.ActiveHold.NONE);
        assertThat(app.uiState().hoverCaption()).isEmpty();
        assertThat(app.uiState().cursorId()).isZero();
    }

    private static String logEntryText(MessageLogEntryView entry, String mediaText) {
        return "%d-%d-%d: %s"
                .formatted(
                        entry.year(),
                        entry.month(),
                        entry.day(),
                        mediaText.replace('|', ' ').replaceAll("\\s+", " ").strip());
    }

    private static void assertJadeMessagePixels(
            IndexedCanvas actual,
            CharsetGlyphSheet charset,
            IndexedPicture background,
            String language,
            String contact) {
        var expected = new IndexedCanvas();
        expected.blitOpaque(background, 0, 0, 320, 151, 0, 49, 0x40);
        var rows = new ArrayList<String>(15);
        appendExpectedLogRows(rows, language);
        appendExpectedLogRows(rows, contact);
        for (int row = 0; row < rows.size(); row++) {
            String text = rows.get(row);
            for (int column = 0; column < 50; column++) {
                var glyph = charset.glyphRegionFor(column < text.length() ? text.charAt(column) : ' ');
                for (int dy = 0; dy < 8; dy++) {
                    for (int dx = 0; dx < 6; dx++) {
                        int raw = charset.rawPixelAt(glyph.srcX() + dx, glyph.srcY() + dy);
                        expected.setPixel(10 + column * 6 + dx, 57 + row * 9 + dy, (raw + 0xFC) & 0xFF);
                    }
                }
            }
        }
        // Row zero starts at y=57 to clear the bottom chrome border at y=48.
        int lastGlyphEnd = 57 + 9 * (rows.size() - 1) + 8;
        for (int y = 57; y < lastGlyphEnd; y++) {
            for (int x = 10; x < 310; x++) {
                assertThat(actual.pixelAt(x, y))
                        .as("Messages Log pixel at %s,%s", x, y)
                        .isEqualTo(expected.pixelAt(x, y));
            }
        }
    }

    private static void appendExpectedLogRows(List<String> rows, String text) {
        var row = new StringBuilder(50);
        for (String word : text.split(" ")) {
            if (!row.isEmpty() && row.length() + 1 + word.length() > 50) {
                rows.add(row.toString());
                row.setLength(0);
            }
            if (rows.size() == 15) {
                return;
            }
            // The admitted contact entries contain ordinary words that fit in a single row.
            assertThat(word.length()).isLessThanOrEqualTo(50);
            if (!row.isEmpty()) {
                row.append(' ');
            }
            row.append(word);
        }
        if (!row.isEmpty() && rows.size() < 15) {
            rows.add(row.toString());
        }
    }

    private static IndexedCanvas renderCursorParked(DesktopApplication app) {
        var vp = OriginalCanvasPresenter.logicalViewport(1000, 700).sceneToViewport(315.5, 195.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1000, 700);
        app.renderCpuFrameForTesting();
        return app.presenter().canvas();
    }

    private static void clickScene(DesktopApplication app, int sx, int sy) {
        observeScenePointer(app, sx, sy, 0);
        observeScenePointer(app, sx, sy, PointerButtons.LEFT_BUTTON_BIT);
        observeScenePointer(app, sx, sy, 0);
    }

    private static void observeScenePointer(DesktopApplication app, int sx, int sy, int buttons) {
        var vp = OriginalCanvasPresenter.logicalViewport(1000, 700).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(buttons, vp.x(), vp.y(), 1000, 700);
    }

    private static void clickSceneRight(DesktopApplication app, int sx, int sy) {
        var vp = OriginalCanvasPresenter.logicalViewport(1000, 700).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, vp.x(), vp.y(), 1000, 700);
        app.processPointerObservation(PointerButtons.RIGHT_BUTTON_BIT, vp.x(), vp.y(), 1000, 700);
        app.processPointerObservation(0, vp.x(), vp.y(), 1000, 700);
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

    private static int[] samplePicInMask(PicMask mask, IndexedPicture pic) {
        var canvas = new IndexedCanvas();
        for (PicMask.RowSpan span : mask.rowSpans()) {
            canvas.blitOpaque(
                    pic, span.x(), span.y() + 43, span.width(), 1, span.x(), COCKPIT_VIEWPORT_TOP_Y + span.y(), 0x80);
        }
        return sampleViewportPixels(canvas, mask);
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
            assertTextDrawn(canvas, charset, x0, y0 + 1 + (i * 9), maxW, clamped.get(i), 0xF9);
        }
    }

    private static void assertTextDrawn(
            IndexedCanvas actual, CharsetGlyphSheet charset, int x, int y, int widthChars, String text, int colour) {
        var ref = new IndexedCanvas();
        ref.fillRect(x, y, widthChars * 6, 8, 0x00);
        CharsetBlitter.drawText6x8(ref, charset, x, y, widthChars, text, colour);
        for (int dy = 0; dy < 8; dy++) {
            for (int dx = 0; dx < widthChars * 6; dx++) {
                int refPx = ref.pixelAt(x + dx, y + dy);
                if (refPx != 0x00) {
                    assertThat(actual.pixelAt(x + dx, y + dy))
                            .as("Pixel mismatch at (%d,%d) for '%s'", x + dx, y + dy, text)
                            .isEqualTo(refPx);
                }
            }
        }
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
        assertThat(regionEqualsPicture(actual, pic, srcX, srcY, w, h, dstX, dstY, paletteOffset))
                .as("Expected region (%d,%d,%d,%d) to match reference picture", dstX, dstY, w, h)
                .isTrue();
    }

    private static boolean regionEqualsPicture(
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

    private static void assertKeyedRegionDrawn(
            IndexedCanvas actual,
            IndexedPicture pic,
            int srcX,
            int srcY,
            int w,
            int h,
            int dstX,
            int dstY,
            int paletteOffset) {
        int nonKeyMatched = 0;
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                int raw = pic.indexAt(srcX + dx, srcY + dy);
                int expected = (raw + paletteOffset) & 0xFF;
                if (expected != paletteOffset) {
                    assertThat(actual.pixelAt(dstX + dx, dstY + dy))
                            .as("Keyed pixel (%d,%d)", dstX + dx, dstY + dy)
                            .isEqualTo(expected);
                    nonKeyMatched++;
                }
            }
        }
        assertThat(nonKeyMatched).isPositive();
    }
}
