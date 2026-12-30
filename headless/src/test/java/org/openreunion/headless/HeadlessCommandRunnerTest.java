package org.openreunion.headless;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.collections.UnmodifiableEnumSet;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.ParsedJsonObject;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NativeSaveCodec;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.media.admission.MediaRejection;
import org.openreunion.media.admission.MediaRejectionReason;
import org.openreunion.model.BattleSide;
import org.openreunion.model.CardinalDirection;
import org.openreunion.model.CivilCondition;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.DestinationPickerMode;
import org.openreunion.model.DiscoveryRoute;
import org.openreunion.model.EranMissionTarget;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.GroundCombatEffect;
import org.openreunion.model.GroundUnitMode;
import org.openreunion.model.GroundUnitType;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.LocalActor;
import org.openreunion.model.MainComputerMode;
import org.openreunion.model.OreKind;
import org.openreunion.model.ProjectileHeading;
import org.openreunion.model.ResearchDiscipline;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.SpaceLocalFlag;
import org.openreunion.model.SpaceUnitType;
import org.openreunion.model.SpyReportKind;
import org.openreunion.model.StaffRole;
import org.openreunion.model.TradeRoutePhase;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.random.DrawTapeEntry;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionId;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.BodyEconomyView.EpisodeView;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.DiplomacyView.ContactedFactionView;
import org.openreunion.session.projection.FleetRosterView;
import org.openreunion.session.projection.FleetRosterView.DestinationPickerView;
import org.openreunion.session.projection.FleetRosterView.NewFleetEditorView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.FleetRosterView.TradeRouteAssignment;
import org.openreunion.session.projection.GroundCombatView.GroundBaseView;
import org.openreunion.session.projection.GroundCombatView.GroundProjectileView;
import org.openreunion.session.projection.GroundCombatView.GroundUnitView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundEncounterView;
import org.openreunion.session.projection.LocalForceView;
import org.openreunion.session.projection.MainComputerView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.PersonnelView;
import org.openreunion.session.projection.PersonnelView.ActiveCourseQuoteView;
import org.openreunion.session.projection.PersonnelView.CandidateView;
import org.openreunion.session.projection.PersonnelView.CourseSlotView;
import org.openreunion.session.projection.ResearchView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.session.projection.SpaceCombatView.PendingSpaceEncounterView;
import org.openreunion.session.projection.SpaceCombatView.SpaceCombatShipView;
import org.openreunion.session.projection.SpaceCombatView.SpaceEncounterGroupView;
import org.openreunion.session.projection.SpaceCombatView.SpaceEncounterSourceKind;
import org.openreunion.session.projection.SpaceLocalView;
import org.openreunion.session.projection.SpaceLocalView.LocalJobView;
import org.openreunion.session.projection.SpaceLocalView.PendingOfferView;
import org.openreunion.session.projection.TerminalOutcome;
import org.openreunion.testing.CampaignSnapshotFixture;
import org.openreunion.testing.bundled.InMemorySaveStorage;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.screen.entry.EntryMenuAction;
import org.openreunion.ui.screen.entry.EntryMenuHotspots;
import org.openreunion.ui.screen.entry.EntryPointerAdapter;

class HeadlessCommandRunnerTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Headless runner enforces media gating, executes full entry script, and rejects invalid/stale inputs cleanly")
    void runsCompleteHeadlessScriptWithNegativeGuards() throws IOException {
        byte[] picBytes = "PIC".getBytes(StandardCharsets.UTF_8);
        byte[] initBytes = "INIT".getBytes(StandardCharsets.UTF_8);
        var recipe = customRecipe(picBytes, initBytes);
        Path mediaRoot = tempDir.resolve("media");
        Files.createDirectories(mediaRoot.resolve("GRAFIKA"));
        Files.createDirectories(mediaRoot.resolve("SAVE"));
        Files.write(mediaRoot.resolve("GRAFIKA/OPTIONS.PIC"), picBytes);
        Files.write(mediaRoot.resolve("SAVE/INIT"), initBytes);

        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("config/preferences.json"));
        var session = PlaySession.create(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                ApplicationPreferences.defaults(),
                recipe,
                SaveStorage.unavailable());

        String script = """
                {"command":"openNewGameSetup"}
                {"command":"selectMediaDirectory","directory":"%s"}
                {"command":"unknownCommand"}
                {"command":"setTestRandomTape"}
                {bad json
                {"command":"openNewGameSetup","sessionId":"%s"}
                {"command":"openNewGameSetup","expectedRevision":999}
                {"command":"openNewGameSetup","expectedRevision":1}
                {"command":"setImprovement","improvement":"fix.unknown","enabled":true}
                {"command":"setImprovement","improvement":"improvement.autosave","enabled":true}
                {"command":"advanceFromNewGameSetup"}
                {"command":"returnToEntryMenu"}
                {"command":"openEntryDisk"}
                {"command":"attemptEntryDiskLoad","slot":1}
                {"command":"requestExit"}
                {"command":"openNewGameSetup"}
                """.formatted(
                mediaRoot.toString().replace("\\", "\\\\"), SessionId.generate().asString());

        var output = new StringWriter();
        int exitCode = HeadlessCommandRunner.run(
                new BufferedReader(new StringReader(script)), new PrintWriter(output), session, prefStore);
        assertThat(exitCode).isZero();

        List<ParsedJsonObject> responses = parseLines(output.toString());
        assertThat(responses).hasSize(16);

        assertThat(responses.get(0).requireString("reason")).isEqualTo("MEDIA_NOT_ADMITTED");
        assertThat(responses.get(0).requireObject("mediaState").requireString("expectedRecipeId"))
                .isEqualTo("test-entry");
        assertThat(responses.get(0).requireObject("mediaState").requireInt("expectedRecipeRevision"))
                .isEqualTo(1);
        assertThat(responses.get(1).requireString("status")).isEqualTo("APPLIED");
        assertThat(responses.get(1).requireString("activeScreen")).isEqualTo("ENTRY_MENU");
        assertThat(responses.get(1).requireObject("mediaState").requireString("status"))
                .isEqualTo("ADMITTED");
        assertThat(responses.get(1).requireObject("mediaState").requireString("recipeId"))
                .isEqualTo("test-entry");
        assertThat(responses.get(1).requireObject("mediaState").requireInt("recipeRevision"))
                .isEqualTo(1);
        assertThat(responses.get(1).requireObject("mediaState").has("rootDirectory"))
                .isFalse();
        assertThat(prefStore.load().mediaDirectory().toString()).contains(mediaRoot.toString());

        assertThat(responses.get(2).requireString("reason")).isEqualTo("UNKNOWN_COMMAND");
        assertThat(responses.get(3).requireString("reason")).isEqualTo("TEST_CONTROL_UNAVAILABLE");
        assertThat(responses.get(4).requireString("reason")).isEqualTo("INVALID_TARGET");
        assertThat(responses.get(5).requireString("reason")).isEqualTo("WRONG_SESSION");
        assertThat(responses.get(6).requireString("reason")).isEqualTo("STALE_REVISION");
        assertThat(responses.get(7).requireString("status")).isEqualTo("APPLIED");
        assertThat(responses.get(7).requireString("activeScreen")).isEqualTo("NEW_GAME_SETUP");
        assertThat(responses.get(8).requireString("reason")).isEqualTo("UNKNOWN_IMPROVEMENT");
        assertThat(responses.get(9).requireString("status")).isEqualTo("APPLIED");
        assertThat(responses.get(9).requireObject("improvements").requireBoolean("improvement.autosave"))
                .isTrue();
        assertThat(responses.get(10).requireString("activeScreen")).isEqualTo("HERO_SELECTION");
        assertThat(responses.get(10).requireBoolean("campaignCreated")).isFalse();
        assertThat(responses.get(11).requireString("activeScreen")).isEqualTo("ENTRY_MENU");
        assertThat(responses.get(12).requireString("activeScreen")).isEqualTo("ENTRY_DISK");
        assertThat(responses.get(13).requireString("reason")).isEqualTo("LOAD_FAILED");
        assertThat(responses.get(14).requireString("status")).isEqualTo("TERMINAL");
        assertThat(responses.get(14).requireString("activeScreen")).isEqualTo("EXITED");
        assertThat(responses.get(15).requireString("reason")).isEqualTo("SESSION_EXITED");
    }

    @Test
    @DisplayName("Scaled pointer clicks and headless JSONL commands produce identical semantic state transitions")
    void pointerAndHeadlessSessionsAgreeOnEverySemanticOutcome() throws IOException {
        var pointerSession = PlaySession.forSyntheticTesting(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                ImprovementSelections.allOff(),
                0L,
                SaveStorage.unavailable());
        var headlessSession = PlaySession.forSyntheticTesting(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                ImprovementSelections.allOff(),
                0L,
                SaveStorage.unavailable());

        var viewport = EntryMenuHotspots.viewport(1250.0, 875.0);
        var adapter = new EntryPointerAdapter();
        adapter.observe(0, 0.0, 0.0, viewport);

        var setupClick = viewport.sceneToViewport(150.5, 60.5);
        var pointerAction1 = adapter.observe(PointerButtons.LEFT_BUTTON_BIT, setupClick.x(), setupClick.y(), viewport)
                .orElseThrow();
        var pOutcome1 = pointerSession
                .gateway()
                .submit(CommandEnvelope.of(
                        pointerSession.sessionId(), CommandSource.POINTER, toEntryMenuCommand(pointerAction1)));

        var pOutcome2 = pointerSession
                .gateway()
                .submit(CommandEnvelope.of(
                        pointerSession.sessionId(),
                        CommandSource.POINTER,
                        new GameCommand.SetImprovement(Improvement.REPEAT_PLACEMENT, true)));
        var pOutcome3 = pointerSession
                .gateway()
                .submit(CommandEnvelope.of(
                        pointerSession.sessionId(), CommandSource.POINTER, new GameCommand.AdvanceFromNewGameSetup()));
        var pOutcome4 = pointerSession
                .gateway()
                .submit(CommandEnvelope.of(
                        pointerSession.sessionId(), CommandSource.POINTER, new GameCommand.ReturnToEntryMenu()));

        adapter.observe(0, 0.0, 0.0, viewport);
        var diskClick = viewport.sceneToViewport(200.5, 90.5);
        var pointerAction5 = adapter.observe(PointerButtons.LEFT_BUTTON_BIT, diskClick.x(), diskClick.y(), viewport)
                .orElseThrow();
        var pOutcome5 = pointerSession
                .gateway()
                .submit(CommandEnvelope.of(
                        pointerSession.sessionId(), CommandSource.POINTER, toEntryMenuCommand(pointerAction5)));

        adapter.observe(0, 0.0, 0.0, viewport);
        var exitClick = viewport.sceneToViewport(100.5, 120.5);
        var pointerAction6 = adapter.observe(PointerButtons.RIGHT_BUTTON_BIT, exitClick.x(), exitClick.y(), viewport)
                .orElseThrow();
        var pOutcome6 = pointerSession
                .gateway()
                .submit(CommandEnvelope.of(
                        pointerSession.sessionId(), CommandSource.POINTER, toEntryMenuCommand(pointerAction6)));

        String script = """
                {"command":"openNewGameSetup"}
                {"command":"setImprovement","improvement":"improvement.repeat-placement","enabled":true}
                {"command":"advanceFromNewGameSetup"}
                {"command":"returnToEntryMenu"}
                {"command":"openEntryDisk"}
                {"command":"requestExit"}
                """;
        var out = new StringWriter();
        HeadlessCommandRunner.run(new BufferedReader(new StringReader(script)), new PrintWriter(out), headlessSession);
        var hNodes = parseLines(out.toString());

        var pointerOutcomes = List.of(pOutcome1, pOutcome2, pOutcome3, pOutcome4, pOutcome5, pOutcome6);
        assertThat(hNodes).hasSize(pointerOutcomes.size());
        for (int i = 0; i < pointerOutcomes.size(); i++) {
            CommandOutcome pointerOutcome = pointerOutcomes.get(i);
            ParsedJsonObject headlessNode = hNodes.get(i);
            assertThat(headlessNode.requireString("status"))
                    .isEqualTo(pointerOutcome.status().name());
            assertThat(headlessNode.requireString("reason"))
                    .isEqualTo(pointerOutcome.reason().name());
            assertThat(headlessNode.requireLong("revision")).isEqualTo(pointerOutcome.revision());
            assertThat(headlessNode.requireString("activeScreen"))
                    .isEqualTo(pointerOutcome.projection().activeScreen().name());
            assertThat(headlessNode.requireBoolean("campaignCreated"))
                    .isEqualTo(pointerOutcome.projection().campaignCreated());
            assertThat(headlessNode.requireObject("improvements").requireBoolean("improvement.repeat-placement"))
                    .isEqualTo(pointerOutcome
                            .projection()
                            .improvementSelections()
                            .isEnabled(Improvement.REPEAT_PLACEMENT));
        }
    }

    @Test
    @DisplayName("Headless CLI rejects removed synthetic flags and malformed inspect or extra properties")
    void rejectsRemovedCliFlagsUnexpectedFieldsAndInvalidInspects() throws IOException {
        assertThat(HeadlessCommandRunner.executeCli(new String[] {"--test-synthetic-media"}))
                .isEqualTo(2);
        assertThat(HeadlessCommandRunner.executeCli(new String[] {"--media-dir", "\u0000bad"}))
                .isEqualTo(2);

        var session = PlaySession.forSyntheticTesting(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                ImprovementSelections.allOff(),
                0L,
                SaveStorage.unavailable());
        String script = """
                {"command":"inspect"}
                {"command":"inspect","sessionId":"%s"}
                {"command":"inspect","expectedRevision":999}
                {"command":"openNewGameSetup","unexpected":1}
                {"command":"selectMediaDirectory","directory":"\\u0000bad"}
                """.formatted(SessionId.generate().asString());
        var out = new StringWriter();
        int exitCode =
                HeadlessCommandRunner.run(new BufferedReader(new StringReader(script)), new PrintWriter(out), session);
        assertThat(exitCode).isZero();
        List<ParsedJsonObject> nodes = parseLines(out.toString());
        assertThat(nodes).hasSize(5);
        assertThat(nodes.get(0).requireString("status")).isEqualTo("APPLIED");
        assertThat(nodes.get(1).requireString("reason")).isEqualTo("WRONG_SESSION");
        assertThat(nodes.get(2).requireString("reason")).isEqualTo("STALE_REVISION");
        assertThat(nodes.get(3).requireString("reason")).isEqualTo("INVALID_TARGET");
        assertThat(nodes.get(4).requireString("reason")).isEqualTo("INVALID_TARGET");

        session.latchSessionFault("Simulated fault");
        var faultOut = new StringWriter();
        HeadlessCommandRunner.run(
                new BufferedReader(new StringReader("{\"command\":\"inspect\"}\n")),
                new PrintWriter(faultOut),
                session);
        List<ParsedJsonObject> faultNodes = parseLines(faultOut.toString());
        assertThat(faultNodes).hasSize(1);
        assertThat(faultNodes.getFirst().requireString("status")).isEqualTo("SESSION_FAULTED");
        assertThat(faultNodes.getFirst().requireString("reason")).isEqualTo("SESSION_FAULTED");
    }

    @Test
    @DisplayName(
            "Headless runner rejects duplicate keys, -0, floating-point scalars, string coercions, explicit nulls, and trailing JSON tokens")
    void rejectsNonStrictJsonCommandLines() throws IOException {
        var session = PlaySession.forSyntheticTesting(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                ImprovementSelections.allOff(),
                0L,
                SaveStorage.unavailable());
        String script = """
                {"command":"inspect","command":"inspect"}
                {"command":"inspect","\\u0063ommand":"inspect"}
                {"command":"openNewGameSetup","expectedRevision":-0}
                {"command":"openNewGameSetup","expectedRevision":1.0}
                {"command":"openNewGameSetup","expectedRevision":"0"}
                {"command":"attemptEntryDiskLoad","slot":"1"}
                {"command":"setImprovement","improvement":"improvement.autosave","enabled":"true"}
                {"command":"selectMediaDirectory","directory":null}
                {"command":"inspect"} {}
                """;
        var out = new StringWriter();
        int exitCode =
                HeadlessCommandRunner.run(new BufferedReader(new StringReader(script)), new PrintWriter(out), session);
        assertThat(exitCode).isZero();

        List<ParsedJsonObject> nodes = parseLines(out.toString());
        assertThat(nodes).hasSize(9);
        for (int i = 0; i < nodes.size(); i++) {
            assertThat(nodes.get(i).requireString("status"))
                    .withFailMessage("Line %d should be REJECTED", i)
                    .isEqualTo("REJECTED");
            assertThat(nodes.get(i).requireString("reason"))
                    .withFailMessage("Line %d should report INVALID_TARGET", i)
                    .isEqualTo("INVALID_TARGET");
        }
    }

    @Test
    @DisplayName(
            "Headless runner rejects oversized JSONL lines with bounded buffering and stays synced for subsequent lines")
    void rejectsOversizedJsonlLinesAndRecoversForFollowingCommands() throws IOException {
        var session = PlaySession.forSyntheticTesting(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                ImprovementSelections.allOff(),
                0L,
                SaveStorage.unavailable());
        String oversizedLine = "{\"command\":\"" + "a".repeat(JsonBudget.COMMAND_LINE.maxBytes() + 1024) + "\"}";
        String script = oversizedLine
                + "\n"
                + "{\"command\":\"inspect\"}\n"
                + oversizedLine
                + "\r\n"
                + "{\"command\":\"inspect\"}\r\n"
                + oversizedLine;
        var out = new StringWriter();
        int exitCode =
                HeadlessCommandRunner.run(new BufferedReader(new StringReader(script)), new PrintWriter(out), session);
        assertThat(exitCode).isZero();

        List<ParsedJsonObject> nodes = parseLines(out.toString());
        assertThat(nodes).hasSize(5);
        assertThat(nodes.get(0).requireString("status")).isEqualTo("REJECTED");
        assertThat(nodes.get(0).requireString("reason")).isEqualTo("INVALID_TARGET");
        assertThat(nodes.get(0).requireString("detail")).contains("maximum budget");
        assertThat(nodes.get(1).requireString("status")).isEqualTo("APPLIED");
        assertThat(nodes.get(2).requireString("status")).isEqualTo("REJECTED");
        assertThat(nodes.get(2).requireString("reason")).isEqualTo("INVALID_TARGET");
        assertThat(nodes.get(3).requireString("status")).isEqualTo("APPLIED");
        assertThat(nodes.get(4).requireString("status")).isEqualTo("REJECTED");
        assertThat(nodes.get(4).requireString("reason")).isEqualTo("INVALID_TARGET");
    }

    @Test
    @DisplayName("Headless runner executes setup, Hero selection, Command Room clock/opportunity, Disk pause, and exit")
    void executesPlayableOpeningThroughTier0Headless() throws IOException {
        var session = PlaySession.forSyntheticTesting(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                ImprovementSelections.allOff(),
                55L,
                SaveStorage.unavailable());
        String script = """
                {"command":"openNewGameSetup"}
                {"command":"setImprovement","improvement":"improvement.keyboard-input","enabled":true}
                {"command":"advanceFromNewGameSetup"}
                {"command":"selectHero","hero":"hero-1"}
                {"command":"boostClock","gesture":"LEFT_RELEASED"}
                {"command":"advanceOpportunity","phase":"WAITING"}
                {"command":"openCampaignDisk"}
                {"command":"returnToCommandRoom"}
                {"command":"acknowledgeNotice","noticeId":"notice#1"}
                {"command":"requestExit"}
                """;
        var output = new StringWriter();
        int exitCode = HeadlessCommandRunner.run(
                new BufferedReader(new StringReader(script)), new PrintWriter(output), session);
        assertThat(exitCode).isZero();

        var responses = parseLines(output.toString());
        assertThat(responses).hasSize(10);
        assertThat(responses.get(2).requireString("activeScreen")).isEqualTo("HERO_SELECTION");
        assertThat(responses.get(2).requireBoolean("campaignCreated")).isFalse();

        assertThat(responses.get(3).requireString("status")).isEqualTo("APPLIED");
        assertThat(responses.get(3).requireString("activeScreen")).isEqualTo("COMMAND_ROOM");
        assertThat(responses.get(3).requireBoolean("campaignCreated")).isTrue();
        var campaign0 = responses.get(3).requireObject("campaign");
        assertThat(campaign0.requireString("hero")).isEqualTo("hero-1");
        assertThat(campaign0.requireLong("credits")).isEqualTo(120_000L);
        assertThat(campaign0.requireObject("date").requireInt("hour")).isEqualTo(23);
        assertThat(campaign0.has("sampledDeadline")).isFalse();
        assertThat(campaign0.has("journal")).isFalse();

        assertThat(responses.get(4).requireObject("campaign").requireInt("opportunityCounter"))
                .isEqualTo(100);
        var campaign1 = responses.get(5).requireObject("campaign");
        assertThat(campaign1.requireInt("opportunityCounter")).isZero();
        assertThat(campaign1.requireInt("elapsedHours")).isEqualTo(1);
        assertThat(campaign1.requireInt("lastCommandElapsedHours")).isEqualTo(1);
        assertThat(campaign1.requireObject("date").requireInt("day")).isEqualTo(14);
        assertThat(campaign1.requireObject("date").requireInt("hour")).isZero();

        assertThat(responses.get(6).requireString("activeScreen")).isEqualTo("CAMPAIGN_DISK");
        assertThat(responses.get(7).requireString("activeScreen")).isEqualTo("COMMAND_ROOM");
        assertThat(responses.get(8).requireString("status")).isEqualTo("REJECTED");
        assertThat(responses.get(8).requireString("reason")).isEqualTo("WRONG_PHASE");
        assertThat(responses.get(9).requireString("status")).isEqualTo("TERMINAL");
        assertThat(responses.get(9).requireString("activeScreen")).isEqualTo("EXITED");
    }

    @Test
    @DisplayName("Headless runner executes manual save, cancelSave, loadSave, and quickSave against FileSaveStorage")
    void executesNativeSaveAndLoadThroughTier0Headless() throws IOException {
        Path saveDir = tempDir.resolve("saves");
        var storage = new FileSaveStorage(saveDir);
        var catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                77L,
                storage);

        String script = """
                {"command":"openNewGameSetup"}
                {"command":"advanceFromNewGameSetup"}
                {"command":"selectHero","hero":"hero-1"}
                {"command":"quickSave"}
                {"command":"openCampaignDisk"}
                {"command":"requestSave","slot":1,"requestId":"s1"}
                {"command":"cancelSave","requestId":"s1"}
                {"command":"openCampaignDisk"}
                {"command":"attemptEntryDiskLoad","slot":1}
                """;
        var output = new StringWriter();
        int exitCode = HeadlessCommandRunner.run(
                new BufferedReader(new StringReader(script)), new PrintWriter(output), session);
        assertThat(exitCode).isZero();

        var responses = parseLines(output.toString());
        assertThat(responses).hasSize(9);
        assertThat(responses.get(5).requireString("activeScreen")).isEqualTo("COMMAND_ROOM");
        assertThat(responses.get(5).requireObject("saveRequestStatus").requireString("status"))
                .isEqualTo("WRITTEN");
        assertThat(responses.get(6).requireObject("saveRequestStatus").requireString("status"))
                .isEqualTo("ALREADY_WRITTEN");
        assertThat(responses.get(3).requireString("status")).isEqualTo("APPLIED");
        assertThat(responses.get(8).requireString("status")).isEqualTo("APPLIED");
        assertThat(responses.get(8).requireString("activeScreen")).isEqualTo("COMMAND_ROOM");
        assertThat(responses.get(8).requireString("sessionId"))
                .isNotEqualTo(responses.get(7).requireString("sessionId"));
        assertThat(saveDir.resolve("autosave.json")).isRegularFile();
        assertThat(saveDir.resolve("slot-01.json")).isRegularFile();
    }

    @Test
    @DisplayName(
            "Bounded headless advance rejects invalid bounds and session attribution and stops at the requested hour")
    void boundedAdvanceHonoursBudgetAndAttribution() throws IOException {
        var session = PlaySession.forSyntheticTesting(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                ImprovementSelections.allOff(),
                0L,
                SaveStorage.unavailable());
        var setup = runLines(session, """
                {"command":"openNewGameSetup"}
                {"command":"advanceFromNewGameSetup"}
                {"command":"selectHero","hero":"hero-1"}
                """);
        var opening = setup.get(2);
        assertThat(opening.requireString("status")).isEqualTo("APPLIED");
        String activeId = opening.requireString("sessionId");
        long activeRevision = opening.requireLong("revision");

        var rejectedResponses = runLines(session, """
                {"command":"advanceHours","phase":"IDLE","hours":2,"opportunities":102}
                {"command":"advanceHours","phase":"WAITING","hours":2,"opportunities":"many"}
                {"command":"advanceHours","phase":"WAITING","hours":25,"opportunities":102}
                {"command":"advanceHours","phase":"WAITING","hours":2,"opportunities":0}
                {"command":"advanceHours","phase":"WAITING","hours":2,"opportunities":102,"sessionId":"00000000-0000-0000-0000-000000000000"}
                {"command":"advanceHours","phase":"WAITING","hours":2,"opportunities":102,"expectedRevision":0}
                """);
        assertThat(rejectedResponses).allSatisfy(response -> {
            assertThat(response.requireString("status")).isEqualTo("REJECTED");
            assertThat(response.requireLong("revision")).isEqualTo(activeRevision);
            assertThat(response.requireObject("campaign").requireInt("opportunityCounter"))
                    .isZero();
        });
        assertThat(rejectedResponses.subList(0, 4))
                .allSatisfy(
                        response -> assertThat(response.requireString("reason")).isEqualTo("INVALID_TARGET"));
        assertThat(rejectedResponses.get(0).requireString("detail"))
                .contains("Unknown opportunity phase")
                .doesNotContain("org.openreunion.");
        assertThat(rejectedResponses.get(4).requireString("reason")).isEqualTo("WRONG_SESSION");
        assertThat(rejectedResponses.get(5).requireString("reason")).isEqualTo("STALE_REVISION");

        var followUp = runLines(session, """
                {"command":"boostClock","gesture":"LEFT_RELEASED"}
                {"command":"advanceHours","phase":"WAITING","hours":2,"opportunities":500,"sessionId":"%s","expectedRevision":%d}
                {"command":"openCampaignDisk"}
                {"command":"advanceHours","phase":"HELD","hours":1,"opportunities":4}
                """.formatted(activeId, activeRevision + 1L));
        var advanced = followUp.get(1);
        assertThat(advanced.requireString("status")).isEqualTo("APPLIED");
        assertThat(advanced.requireString("sessionId")).isEqualTo(activeId);
        assertThat(advanced.requireString("detail")).contains("102 opportunities", "2 hours elapsed", "HOUR_LIMIT");
        assertThat(advanced.requireObject("advance").requireString("stopReason"))
                .isEqualTo("HOUR_LIMIT");
        assertThat(advanced.requireObject("advance").requireInt("elapsedHours")).isEqualTo(2);
        assertThat(advanced.requireObject("advance").requireInt("evaluatedOpportunities"))
                .isEqualTo(102);
        assertThat(advanced.requireObject("campaign").requireInt("opportunityCounter"))
                .isZero();
        assertThat(advanced.requireObject("campaign").requireObject("date").requireInt("hour"))
                .isEqualTo(1);
        var paused = followUp.getLast();
        assertThat(paused.requireObject("advance").requireString("stopReason")).isEqualTo("OPPORTUNITY_LIMIT");
        assertThat(paused.requireObject("advance").requireInt("elapsedHours")).isZero();
        assertThat(paused.requireObject("advance").requireInt("evaluatedOpportunities"))
                .isEqualTo(4);
        assertThat(paused.requireObject("campaign").requireInt("elapsedHours")).isEqualTo(2);
        assertThat(paused.requireObject("campaign").requireInt("opportunityCounter"))
                .isZero();
    }

    @Test
    @DisplayName("Bounded headless advance stops at a production notice and observes an explicit deferred capture")
    void boundedAdvanceWaitsForExplicitAcknowledgement() throws IOException {
        var storage = new FileSaveStorage(tempDir);
        var session = PlaySession.forPositionedNoticeTesting(
                CATALOGUE, NewGameSeedLoader.loadStandard(CATALOGUE), ImprovementSelections.allOff(), 17L, storage);
        var responses = runLines(session, """
                {"command":"openNewGameSetup"}
                {"command":"advanceFromNewGameSetup"}
                {"command":"selectHero","hero":"hero-1"}
                {"command":"boostClock","gesture":"LEFT_RELEASED"}
                {"command":"advanceHours","phase":"WAITING","hours":3,"opportunities":303}
                {"command":"requestSave","slot":1,"requestId":"notice-save"}
                {"command":"requestSave","slot":1,"requestId":"notice-save"}
                {"command":"advanceHours","phase":"WAITING","hours":3,"opportunities":303}
                {"command":"acknowledgeNotice","noticeId":"notice#999"}
                {"command":"acknowledgeNotice","noticeId":"notice#1"}
                """);
        var blocking = responses.get(4);
        assertThat(blocking.requireObject("advance").requireString("stopReason"))
                .isEqualTo("BLOCKING_NOTICE");
        assertThat(blocking.requireObject("advance").requireInt("elapsedHours")).isEqualTo(1);
        assertThat(blocking.requireObject("advance").requireInt("evaluatedOpportunities"))
                .isEqualTo(1);
        assertThat(blocking.requireObject("campaign")
                        .requireObject("pendingNotice")
                        .requireString("inventionId"))
                .isEqualTo("satellite-carrier");
        assertThat(responses.get(5).requireObject("saveRequestStatus").requireString("status"))
                .isEqualTo("DEFERRED");
        assertThat(responses.get(6).requireLong("revision"))
                .isEqualTo(responses.get(5).requireLong("revision"));
        assertThat(responses.get(7).requireObject("advance").requireString("stopReason"))
                .isEqualTo("BLOCKING_NOTICE");
        assertThat(responses.get(7).requireObject("advance").requireInt("evaluatedOpportunities"))
                .isZero();
        assertThat(responses.get(8).requireString("reason")).isEqualTo("INVALID_TARGET");
        assertThat(responses.get(8).requireLong("revision"))
                .isEqualTo(responses.get(5).requireLong("revision"));
        var after = responses.get(9);
        var capture = after.requireObject("saveRequestStatus");
        assertThat(capture.requireString("status")).isEqualTo("WRITTEN");
        assertThat(capture.requireLong("revision")).isEqualTo(after.requireLong("revision"));
        assertThat(after.requireObject("campaign").requireInt("elapsedHours")).isEqualTo(1);
        assertThat(after.requireObject("campaign").has("pendingNotice")).isFalse();
        assertThat(tempDir.resolve("slot-01.json")).exists();
    }

    @Test
    @DisplayName("Headless runner production commands use a separately admitted checked tape and reject wire controls")
    void usesCheckedTapeWithoutAProductionControlCommand() throws IOException {
        var seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var session = PlaySession.forRandomTesting(
                CATALOGUE, seed, List.of(new DrawTapeEntry.Word(400, 37)), new InMemorySaveStorage(), () -> 1L);
        String start = """
                {"command":"openNewGameSetup"}
                {"command":"advanceFromNewGameSetup"}
                {"command":"setTestRandomTape","value":91}
                {"command":"selectHero","hero":"hero-1"}
                """;
        var responses = runLines(session, start);
        assertThat(responses.get(2).requireString("reason")).isEqualTo("TEST_CONTROL_UNAVAILABLE");
        assertThat(responses.get(2).requireLong("revision"))
                .isEqualTo(responses.get(1).requireLong("revision"));
        assertThat(responses.getLast().requireString("status")).isEqualTo("APPLIED");
        var active = responses.getLast().requireObject("campaign");
        assertThat(active.has("sampledDeadline")).isFalse();
        assertThat(active.has("gameplayDraws")).isFalse();
        assertThat(active.has("randomState")).isFalse();
        var diagnostics = session.campaignDiagnostics().orElseThrow();
        assertThat(diagnostics.sampledDeadline()).isEqualTo(6037);
        assertThat(diagnostics.gameplayDraws()).isEqualTo(1);

        for (List<DrawTapeEntry> invalid : List.of(
                List.<DrawTapeEntry>of(),
                List.<DrawTapeEntry>of(new DrawTapeEntry.Word(399, 37)),
                List.<DrawTapeEntry>of(new DrawTapeEntry.Unsigned32(37L)))) {
            var invalidSession =
                    PlaySession.forRandomTesting(CATALOGUE, seed, invalid, new InMemorySaveStorage(), () -> 1L);
            var failure = runLines(invalidSession, start).getLast();
            assertThat(failure.requireString("status")).isEqualTo("SESSION_FAULTED");
            assertThat(failure.requireBoolean("campaignCreated")).isFalse();
            assertThat(invalidSession.campaignDiagnostics()).isEmpty();
        }
    }

    private static List<ParsedJsonObject> runLines(PlaySession session, String commands) throws IOException {
        var output = new StringWriter();
        assertThat(HeadlessCommandRunner.run(
                        new BufferedReader(new StringReader(commands)), new PrintWriter(output), session))
                .isZero();
        return parseLines(output.toString());
    }

    private static GameCommand toEntryMenuCommand(EntryMenuAction action) {
        return switch (action) {
            case OPEN_NEW_GAME_SETUP -> new GameCommand.OpenNewGameSetup();
            case OPEN_ENTRY_DISK -> new GameCommand.OpenEntryDisk();
            case REQUEST_EXIT -> new GameCommand.RequestExit();
            case REPLAY_INTRO -> throw new UnsupportedOperationException("REPLAY_INTRO is handled outside GameCommand");
        };
    }

    private static List<ParsedJsonObject> parseLines(String jsonl) {
        var nodes = new ArrayList<ParsedJsonObject>();
        for (var line : jsonl.split("\\R")) {
            if (!line.isBlank()) {
                nodes.add(StrictJson.parseObject(line, JsonBudget.COMMAND_RESPONSE, NullPolicy.FORBID_ALL));
            }
        }
        return nodes;
    }

    private static byte[] baselineSyntheticInitBytes() {
        record FacilityEntry(String typeId, int col, int row, int workers, int energy) {}
        var entries = List.of(
                new FacilityEntry("command-centre", 1, 1, 1_100, 0),
                new FacilityEntry("nuclear-generator", 7, 1, 120, 0),
                new FacilityEntry("nuclear-generator", 13, 1, 120, 0),
                new FacilityEntry("housing", 19, 1, 0, 1_100),
                new FacilityEntry("housing", 25, 1, 0, 1_100),
                new FacilityEntry("housing", 31, 1, 0, 1_100),
                new FacilityEntry("food-resources", 1, 9, 245, 590),
                new FacilityEntry("hospital", 7, 9, 156, 330),
                new FacilityEntry("storage-bay", 13, 9, 0, 0));
        var buffer = ByteBuffer.allocate(14_002).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putShort((short) entries.size());
        for (FacilityEntry entry : entries) {
            int typeOrdinal = 0;
            for (int i = 0; i < CATALOGUE.facilityTypes().size(); i++) {
                if (CATALOGUE.facilityTypes().get(i).id().value().equals(entry.typeId())) {
                    typeOrdinal = i + 1;
                    break;
                }
            }
            assertThat(typeOrdinal).isPositive();
            buffer.put((byte) typeOrdinal);
            buffer.put((byte) 1); // systemOrdinal: amnesty
            buffer.put((byte) 5); // planetOrdinal: amnesty.p5 (Home)
            buffer.put((byte) 0); // moonOrdinal
            buffer.put((byte) entry.col());
            buffer.put((byte) entry.row());
            buffer.put((byte) 0); // remainingWork
            buffer.put((byte) 100); // output
            buffer.put((byte) 1); // powered
            buffer.putShort((short) entry.workers());
            buffer.putShort((short) entry.energy());
            buffer.put((byte) 100); // working
        }
        return buffer.array();
    }

    private static MediaRecipe customRecipe(byte[] picBytes, byte[] initBytes) {
        return new MediaRecipe(
                "test-entry",
                1,
                "test-edition",
                4096,
                List.of(
                        new MediaRecipe.RequiredMember(
                                "scene.entry-menu",
                                "GRAFIKA/OPTIONS.PIC",
                                picBytes.length,
                                MediaAdmission.sha256Hex(picBytes)),
                        new MediaRecipe.RequiredMember(
                                "data.initial-facilities",
                                "SAVE/INIT",
                                initBytes.length,
                                MediaAdmission.sha256Hex(initBytes))));
    }

    @Test
    @DisplayName(
            "Headless JSONL runner executes research, manufacturing, star map satellite deploy, ship info, and messages log commands with economy DTO parity")
    void executesResearchManufacturingSatelliteAndLogCommandsOverJsonl() throws IOException {
        NewGameSeed seed = seedWithHomeOres100();
        var session = PlaySession.forRandomTesting(CATALOGUE, seed, 3333L, new InMemorySaveStorage(), () -> 3333L);

        var startResponses = runLines(session, """
                {"command":"openNewGameSetup"}
                {"command":"advanceFromNewGameSetup"}
                {"command":"selectHero","hero":"hero-1"}
                {"command":"openPersonnel"}
                {"command":"hireCandidate","candidateId":"thomas-dempsey"}
                {"command":"openResearch"}
                {"command":"toggleResearch","inventionId":"satellite"}
                """);
        var onResearch = startResponses.get(6);
        assertThat(onResearch.requireString("status")).isEqualTo("APPLIED");
        assertThat(onResearch.requireString("activeScreen")).isEqualTo("RESEARCH");
        var researchEco = onResearch
                .requireObject("campaign")
                .requireObject("economy")
                .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class);
        assertThat(researchEco.research().activeInventionId()).isEqualTo("satellite");
        assertThat(researchEco.research().developerHiredWithExperience()).isTrue();
        assertThat(researchEco.research().developerAvailable()).isTrue();
        assertThat(researchEco.research().projects())
                .anySatisfy(p -> assertThat(p.inventionId()).isEqualTo("satellite"));

        // Advance hourly via JSONL until Satellite research finishes and is acknowledged.
        boolean satelliteDone = false;
        for (int i = 0; i < 15 && !satelliteDone; i++) {
            runLines(session, """
                    {"command":"boostClock","gesture":"LEFT_RELEASED"}
                    {"command":"advanceHours","phase":"WAITING","hours":1,"opportunities":150}
                    """);
            var inspected = runLines(session, "{\"command\":\"inspect\"}").getLast();
            var campaign = inspected.requireObject("campaign");
            while (campaign.has("pendingNotice")) {
                var notice = campaign.requireObject("pendingNotice");
                String noticeId = notice.requireString("noticeId");
                String kind = notice.requireString("kind");
                var acked = runLines(session, "{\"command\":\"acknowledgeNotice\",\"noticeId\":\"" + noticeId + "\"}")
                        .getLast();
                if ("RESEARCH_COMPLETED".equals(kind)) {
                    satelliteDone = true;
                }
                campaign = acked.requireObject("campaign");
            }
        }
        assertThat(satelliteDone).isTrue();

        var editorResponses = runLines(session, """
                {"command":"openInfoBuy"}
                {"command":"openManufacturingEditor","recipeId":"satellite"}
                {"command":"adjustManufacturingQuantity","delta":2}
                {"command":"cancelManufacturingOrder"}
                {"command":"openManufacturingEditor","recipeId":"satellite"}
                {"command":"adjustManufacturingQuantity","delta":1}
                {"command":"confirmManufacturingOrder"}
                """);
        assertThat(editorResponses.get(0).requireString("activeScreen")).isEqualTo("INFO_BUY");
        var adjustedMfgNode = editorResponses.get(2).requireObject("campaign").requireObject("economy");
        assertThat(adjustedMfgNode.requireObject("manufacturing").has("editor")).isTrue();
        var adjustedEco = adjustedMfgNode.bind(
                HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class);
        assertThat(adjustedEco.manufacturing().editor().recipeId()).isEqualTo("satellite");
        assertThat(adjustedEco.manufacturing().editor().stagedQuantity()).isEqualTo(2);

        var cancelledNode = editorResponses.get(3).requireObject("campaign").requireObject("economy");
        assertThat(cancelledNode.requireObject("manufacturing").has("editor")).isFalse();

        var confirmedEco = editorResponses
                .get(6)
                .requireObject("campaign")
                .requireObject("economy")
                .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class);
        assertThat(confirmedEco.manufacturing().editor()).isNull();
        assertThat(confirmedEco.manufacturing().entries()).anySatisfy(e -> {
            assertThat(e.recipeId()).isEqualTo("satellite");
            assertThat(e.queue()).isEqualTo(1);
        });

        // Build 1 satellite over 6 hours via JSONL, then deploy from STAR_MAP and inspect SHIP_INFO & MESSAGES_LOG.
        for (int h = 0; h < 6; h++) {
            runLines(session, """
                    {"command":"boostClock","gesture":"LEFT_RELEASED"}
                    {"command":"advanceHours","phase":"WAITING","hours":1,"opportunities":150}
                    """);
            var inspected = runLines(session, "{\"command\":\"inspect\"}").getLast();
            var campaign = inspected.requireObject("campaign");
            while (campaign.has("pendingNotice")) {
                String noticeId = campaign.requireObject("pendingNotice").requireString("noticeId");
                campaign = runLines(session, "{\"command\":\"acknowledgeNotice\",\"noticeId\":\"" + noticeId + "\"}")
                        .getLast()
                        .requireObject("campaign");
            }
        }

        var deployAndScreens = runLines(session, """
                {"command":"openStarMap"}
                {"command":"deployStockSatellite","bodyId":"amnesty.p5.m1"}
                {"command":"openShipInfo"}
                {"command":"openMessagesLog"}
                """);
        assertThat(deployAndScreens.get(0).requireString("activeScreen")).isEqualTo("STAR_MAP");
        assertThat(deployAndScreens.get(1).requireString("status")).isEqualTo("APPLIED");
        var postDeployEco = deployAndScreens
                .get(1)
                .requireObject("campaign")
                .requireObject("economy")
                .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class);
        assertThat(postDeployEco.recon().bodySatellites())
                .containsEntry("amnesty.p5.m1", new HeadlessProjectionSupport.SatelliteStateDto("regular", null));

        assertThat(deployAndScreens.get(2).requireString("activeScreen")).isEqualTo("SHIP_INFO");
        var logResponse = deployAndScreens.get(3);
        assertThat(logResponse.requireString("activeScreen")).isEqualTo("MESSAGES_LOG");
        var finalEco = logResponse
                .requireObject("campaign")
                .requireObject("economy")
                .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class);
        assertThat(finalEco.messages()).anySatisfy(m -> assertThat(m.kind()).isEqualTo("RESEARCH_COMPLETED"));
    }

    @Test
    @DisplayName(
            "Headless JSONL listSaveSlots returns empty, occupied manual/rolling, and corrupt slot summaries with attribution checks")
    void listSaveSlotsReportsSlotStatesAndEnforcesAttribution() throws IOException {
        Path saveDir = tempDir.resolve("slots");
        var storage = new FileSaveStorage(saveDir);
        var session = PlaySession.forSyntheticTesting(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                77L,
                storage);

        var initialSlots = runLines(session, """
                {"command":"listSaveSlots"}
                """).getFirst();
        assertThat(initialSlots.requireString("status")).isEqualTo("APPLIED");
        assertThat(initialSlots.requireObject("mediaState").requireBoolean("syntheticTestAdmission"))
                .isTrue();
        var initialSummaries = initialSlots.requireObjectList("saveSlotSummaries").stream()
                .map(obj -> obj.bind(HeadlessProjectionSerialiser.SaveSlotSummaryDto.class))
                .toList();
        assertThat(initialSummaries).hasSize(SaveSlot.ManualSlot.MAX_SLOT + 1);
        assertThat(initialSummaries).allSatisfy(s -> assertThat(s.status()).isEqualTo("EMPTY"));

        runLines(session, """
                {"command":"openNewGameSetup"}
                {"command":"advanceFromNewGameSetup"}
                {"command":"selectHero","hero":"hero-1"}
                {"command":"requestSave","slot":1,"requestId":"s1"}
                {"command":"quickSave"}
                """);
        Files.writeString(saveDir.resolve("slot-03.json"), "{corrupt", StandardCharsets.UTF_8);

        var inspectSlots = runLines(session, """
                {"command":"listSaveSlots"}
                """).getFirst().requireObjectList("saveSlotSummaries").stream()
                .map(obj -> obj.bind(HeadlessProjectionSerialiser.SaveSlotSummaryDto.class))
                .toList();
        assertThat(inspectSlots).hasSize(13);

        var slot1 = inspectSlots.get(0);
        assertThat(slot1.slotKind()).isEqualTo("MANUAL");
        assertThat(slot1.slotIndex()).isEqualTo(1);
        assertThat(slot1.status()).isEqualTo("OCCUPIED");
        assertThat(slot1.saveKind()).isEqualTo("MANUAL");
        assertThat(slot1.hero()).isEqualTo("hero-1");
        assertThat(slot1.credits()).isEqualTo(120_000L);
        assertThat(slot1.activeScreen()).isEqualTo("COMMAND_ROOM");
        assertThat(slot1.savedDate().year()).isEqualTo(2927);

        var slot3 = inspectSlots.get(2);
        assertThat(slot3.slotKind()).isEqualTo("MANUAL");
        assertThat(slot3.slotIndex()).isEqualTo(3);
        assertThat(slot3.status()).isEqualTo("CORRUPT");
        assertThat(slot3.detail()).isNotBlank();

        var rolling = inspectSlots.getLast();
        assertThat(rolling.slotKind()).isEqualTo("ROLLING");
        assertThat(rolling.slotIndex()).isZero();
        assertThat(rolling.status()).isEqualTo("OCCUPIED");
        assertThat(rolling.saveKind()).isEqualTo("QUICK_SAVE");

        var attributionRejections = runLines(session, """
                {"command":"listSaveSlots","unexpected":"value"}
                {"command":"listSaveSlots","sessionId":"00000000-0000-0000-0000-000000000000"}
                {"command":"listSaveSlots","expectedRevision":0}
                """);
        assertThat(attributionRejections.get(0).requireString("reason")).isEqualTo("INVALID_TARGET");
        assertThat(attributionRejections.get(1).requireString("reason")).isEqualTo("WRONG_SESSION");
        assertThat(attributionRejections.get(2).requireString("reason")).isEqualTo("STALE_REVISION");

        session.latchSessionFault("Simulated fault for listSaveSlots");
        var wrongSessionWhileFaulted = runLines(session, """
                {"command":"inspect","sessionId":"00000000-0000-0000-0000-000000000000"}
                {"command":"listSaveSlots","sessionId":"00000000-0000-0000-0000-000000000000"}
                """);
        assertThat(wrongSessionWhileFaulted.get(0).requireString("status")).isEqualTo("REJECTED");
        assertThat(wrongSessionWhileFaulted.get(0).requireString("reason")).isEqualTo("WRONG_SESSION");
        assertThat(wrongSessionWhileFaulted.get(1).requireString("status")).isEqualTo("REJECTED");
        assertThat(wrongSessionWhileFaulted.get(1).requireString("reason")).isEqualTo("WRONG_SESSION");

        var faulted = runLines(session, """
                {"command":"listSaveSlots"}
                """).getFirst();
        assertThat(faulted.requireString("status")).isEqualTo("SESSION_FAULTED");
        assertThat(faulted.requireString("detail")).contains("Simulated fault for listSaveSlots");
    }

    @Test
    @DisplayName(
            "Headless JSONL economy DTO exposes personnel candidates, all projected bodies, and cross-screen facility metadata")
    void economyDtoExposesCandidatesAllKnownBodiesAndCrossScreenFacilities() throws IOException {
        var session = PlaySession.forSyntheticTesting(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                ImprovementSelections.allOff(),
                123L,
                SaveStorage.unavailable());
        var responses = runLines(session, """
                {"command":"openNewGameSetup"}
                {"command":"advanceFromNewGameSetup"}
                {"command":"selectHero","hero":"hero-1"}
                {"command":"openPersonnel"}
                {"command":"hireCandidate","candidateId":"thomas-dempsey"}
                """);
        var afterHire = responses.getLast();
        assertThat(afterHire.requireString("activeScreen")).isEqualTo("PERSONNEL");
        var eco = afterHire
                .requireObject("campaign")
                .requireObject("economy")
                .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class);

        assertThat(eco.personnel().candidates()).hasSize(12);
        assertThat(eco.personnel().candidates()).anySatisfy(c -> {
            assertThat(c.id()).isEqualTo("thomas-dempsey");
            assertThat(c.role()).isEqualTo("DEVELOPER");
            assertThat(c.grade()).isEqualTo(2);
            assertThat(c.hireCost()).isEqualTo(15_000);
            assertThat(c.hired()).isTrue();
            assertThat(c.away()).isFalse();
        });

        // Exposes both owned New Earth and non-owned known Apollo while excluding hidden bodies.
        assertThat(eco.bodies())
                .extracting(HeadlessColonyEconomySerialiser.BodyEconomyDto::bodyId)
                .contains("amnesty.p5", "amnesty.p5.m1")
                .doesNotContain("amnesty.p7", "phoenix.p1");

        // Facilities are exposed even while on PERSONNEL (not COLONY_SURFACE) with full operational metadata.
        assertThat(eco.facilities()).isNotEmpty().hasSize(9);
        assertThat(eco.totalFacilityCount()).isEqualTo(9);
        assertThat(eco.facilitiesTruncated()).isFalse();
        assertThat(eco.facilities()).anySatisfy(f -> {
            assertThat(f.typeId()).isEqualTo("command-centre");
            assertThat(f.powered()).isTrue();
            assertThat(f.output()).isGreaterThanOrEqualTo(0);
            assertThat(f.workers()).isGreaterThanOrEqualTo(0);
            assertThat(f.energy()).isGreaterThanOrEqualTo(0);
            assertThat(f.working()).isGreaterThanOrEqualTo(0);
        });

        // Placing 40 housing facilities (total 49 > former 48 serialised cap) serialises every facility without
        // truncation and keeps facilitiesTruncated false.
        var baseSeed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var richSeed = new NewGameSeed(
                baseSeed.catalogueSetId(),
                baseSeed.catalogueFingerprint(),
                baseSeed.date(),
                500_000,
                baseSeed.homeOres(),
                baseSeed.productionRate(),
                baseSeed.storyGrade(),
                baseSeed.universe(),
                baseSeed.inventions(),
                baseSeed.politics(),
                baseSeed.forces(),
                baseSeed.records());
        var richSession = PlaySession.forSyntheticTesting(
                CATALOGUE, richSeed, ImprovementSelections.allOff(), 123L, SaveStorage.unavailable());
        runLines(richSession, """
                {"command":"openNewGameSetup"}
                {"command":"advanceFromNewGameSetup"}
                {"command":"selectHero","hero":"hero-1"}
                {"command":"openPersonnel"}
                {"command":"hireCandidate","candidateId":"arwen-nielson"}
                {"command":"openColonySurface"}
                """);
        int placed = 0;
        for (int row = 1; row <= 20 && placed < 40; row += 2) {
            for (int col = 1; col <= 40 && placed < 40; col += 2) {
                var placeResp = runLines(richSession, """
                        {"command":"placeFacility","facilityTypeId":"housing","bodyId":"amnesty.p5","column":%d,"row":%d,"shiftHeld":false}
                        """.formatted(col, row)).getFirst();
                if ("APPLIED".equals(placeResp.requireString("status"))) {
                    placed++;
                }
            }
        }
        assertThat(placed).isEqualTo(40);
        var fullResp = runLines(richSession, """
                {"command":"returnToCommandRoom"}
                """).getFirst();
        var fullEco = fullResp.requireObject("campaign")
                .requireObject("economy")
                .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class);
        assertThat(fullEco.facilities()).hasSize(49);
        assertThat(fullEco.totalFacilityCount()).isEqualTo(49);
        assertThat(fullEco.facilitiesTruncated()).isFalse();
    }

    @Test
    @DisplayName(
            "Headless JSONL runner handles all 20 fleet commands, LocalForce name/weapons, FleetRosterDto, and ResearchAdvisory notice DTO")
    void roundTripsFleetCommandsAndNoticesOverJsonLines() throws IOException {
        String raw;
        try (InputStream in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            assertThat(in).isNotNull();
            raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        String zeroOres = "\"homeOres\": {\n"
                + "        \"detoxin\": 0,\n"
                + "        \"energon\": 0,\n"
                + "        \"kremir\": 0,\n"
                + "        \"lepitium\": 0,\n"
                + "        \"raenium\": 0,\n"
                + "        \"texon\": 0";
        String richOres = "\"homeOres\": {\n"
                + "        \"detoxin\": 5000,\n"
                + "        \"energon\": 5000,\n"
                + "        \"kremir\": 5000,\n"
                + "        \"lepitium\": 5000,\n"
                + "        \"raenium\": 100,\n"
                + "        \"texon\": 100";
        String minerKnown = raw.replace(
                        "\"id\": \"miner-station\",\n          \"knowledge\": \"unknown\"",
                        "\"id\": \"miner-station\",\n          \"knowledge\": \"available\"")
                .replace(zeroOres, richOres);
        assertThat(minerKnown).contains("\"knowledge\": \"available\"");
        NewGameSeed customSeed = NewGameSeedLoader.decode(minerKnown.getBytes(StandardCharsets.UTF_8), CATALOGUE);

        var session = PlaySession.forSyntheticTesting(
                CATALOGUE, customSeed, ImprovementSelections.allOff(), 777L, SaveStorage.unavailable());

        runLines(session, """
                {"command":"openNewGameSetup"}
                {"command":"advanceFromNewGameSetup"}
                {"command":"selectHero","hero":"hero-1"}
                {"command":"openPersonnel"}
                {"command":"hireCandidate","candidateId":"thomas-dempsey"}
                {"command":"hireCandidate","candidateId":"bruce-jordan"}
                {"command":"openResearch"}
                {"command":"toggleResearch","inventionId":"miner-station"}
                {"command":"returnToCommandRoom"}
                """);

        // Advance until Miner Station ResearchCompleted pauses, then test 2-ACK advisory DTO over JSONL.
        for (int h = 0; h < 60; h++) {
            var res = runLines(session, """
                    {"command":"boostClock","gesture":"LEFT_RELEASED"}
                    {"command":"advanceHours","phase":"WAITING","hours":1,"opportunities":200}
                    """);
            var campaign = res.getLast().requireObject("campaign");
            if (campaign.has("pendingNotice")) {
                var pn = campaign.requireObject("pendingNotice");
                if ("RESEARCH_COMPLETED".equals(pn.requireString("kind"))
                        && "miner-station".equals(pn.requireString("inventionId"))) {
                    var ack1 = runLines(session, """
                            {"command":"acknowledgeNotice","noticeId":"%s"}
                            """.formatted(pn.requireString("noticeId")))
                            .getFirst();
                    var advisory = ack1.requireObject("campaign").requireObject("pendingNotice");
                    assertThat(advisory.requireString("kind")).isEqualTo("RESEARCH_ADVISORY");
                    assertThat(advisory.requireString("inventionId")).isEqualTo("miner-station");
                    assertThat(advisory.requireInt("messageLine")).isEqualTo(3);

                    runLines(session, """
                            {"command":"acknowledgeNotice","noticeId":"%s"}
                            """.formatted(advisory.requireString("noticeId")));
                    break;
                }
                runLines(session, """
                        {"command":"acknowledgeNotice","noticeId":"%s"}
                        """.formatted(pn.requireString("noticeId")));
            }
        }

        // Advance until transfer-ship IdeaReady matures, acknowledge, and finish transfer-ship research to unlock
        // Trade.
        boolean transferDone = false;
        for (int h = 0; h < 180 && !transferDone; h++) {
            var res = runLines(session, """
                    {"command":"boostClock","gesture":"LEFT_RELEASED"}
                    {"command":"advanceHours","phase":"WAITING","hours":1,"opportunities":200}
                    """);
            var campaign = res.getLast().requireObject("campaign");
            while (campaign.has("pendingNotice")) {
                var pn = campaign.requireObject("pendingNotice");
                String noticeId = pn.requireString("noticeId");
                String kind = pn.requireString("kind");
                String inv = pn.has("inventionId") ? pn.requireString("inventionId") : "";
                campaign = runLines(session, """
                        {"command":"acknowledgeNotice","noticeId":"%s"}
                        """.formatted(noticeId)).getFirst().requireObject("campaign");
                if ("IDEA_READY".equals(kind) && "transfer-ship".equals(inv)) {
                    runLines(session, """
                            {"command":"openResearch"}
                            {"command":"toggleResearch","inventionId":"transfer-ship"}
                            {"command":"returnToCommandRoom"}
                            """);
                }
                if ("RESEARCH_COMPLETED".equals(kind) && "transfer-ship".equals(inv)) {
                    transferDone = true;
                }
            }
        }
        assertThat(transferDone).isTrue();

        // Manufacture 1 transfer-ship and 1 miner-station over JSONL, then build and command a fleet across all 20
        // cmds.
        runLines(session, """
                {"command":"openInfoBuy"}
                {"command":"openManufacturingEditor","recipeId":"transfer-ship"}
                {"command":"adjustManufacturingQuantity","delta":1}
                {"command":"confirmManufacturingOrder"}
                {"command":"openManufacturingEditor","recipeId":"miner-station"}
                {"command":"adjustManufacturingQuantity","delta":1}
                {"command":"confirmManufacturingOrder"}
                {"command":"returnToCommandRoom"}
                """);
        for (int h = 0; h < 130; h++) {
            var res = runLines(session, """
                    {"command":"boostClock","gesture":"LEFT_RELEASED"}
                    {"command":"advanceHours","phase":"WAITING","hours":1,"opportunities":200}
                    """);
            var campaign = res.getLast().requireObject("campaign");
            while (campaign.has("pendingNotice")) {
                String noticeId = campaign.requireObject("pendingNotice").requireString("noticeId");
                campaign = runLines(session, """
                        {"command":"acknowledgeNotice","noticeId":"%s"}
                        """.formatted(noticeId)).getFirst().requireObject("campaign");
            }
            var stock = campaign.requireObject("economy").requireObject("homeItemStock");
            if (stock.has("transfer-ship")
                    && stock.has("miner-station")
                    && stock.requireInt("transfer-ship") >= 1
                    && stock.requireInt("miner-station") >= 1) {
                break;
            }
        }

        var fleetOps = runLines(session, """
                {"command":"openShipInfo"}
                {"command":"openNewFleetEditor"}
                {"command":"setNewFleetEditorName","name":"Alpha Trade"}
                {"command":"cycleNewFleetEditorKind"}
                {"command":"cancelNewFleetEditor"}
                {"command":"openNewFleetEditor"}
                {"command":"setNewFleetEditorName","name":"Alpha Trade"}
                {"command":"commitNewFleetGroup"}
                {"command":"beginGroupRename"}
                {"command":"endGroupRename"}
                {"command":"renameFleetGroup","fleetId":"1","newName":"Beta Trade 1"}
                {"command":"adjustGroupUnit","fleetId":"1","category":2,"shipSlot":0,"delta":1}
                {"command":"adjustGroupAttachment","fleetId":"1","category":2,"shipSlot":0,"weaponSlot":3,"delta":1}
                {"command":"openFleetControl"}
                {"command":"openCargoManifest"}
                {"command":"openFleetControl"}
                {"command":"selectFleetListMode","listMode":"local"}
                {"command":"selectFleetListMode","listMode":"mobile"}
                {"command":"selectFleetGroup","fleetId":"1"}
                {"command":"toggleFleetLaunchOrDock","fleetId":"1"}
                {"command":"openDestinationPicker"}
                {"command":"cancelDestinationPicker"}
                {"command":"openDestinationPicker"}
                {"command":"orderFleetMove","fleetId":"1","targetBodyId":"amnesty.p4"}
                {"command":"openGroupComposition","planetForceMode":true}
                {"command":"openGroupComposition","planetForceMode":false}
                """);
        assertThat(fleetOps)
                .allSatisfy(obj -> assertThat(obj.requireString("status")).isEqualTo("APPLIED"));
        var inTransitResp = fleetOps.get(fleetOps.size() - 3);
        assertThat(inTransitResp.requireString("activeScreen")).isEqualTo("FLEET_CONTROL");
        var eco = inTransitResp
                .requireObject("campaign")
                .requireObject("economy")
                .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class);
        assertThat(eco.fleets().fleetAccess()).isTrue();
        assertThat(eco.fleets().activeListMode()).isEqualTo(FleetListMode.MOBILE);
        assertThat(eco.mainComputer().mode()).isEqualTo(MainComputerMode.OWNED);
        assertThat(eco.fleets().playerFleets()).singleElement().satisfies(f -> {
            assertThat(f.name()).isEqualTo("Beta Trade 1");
            assertThat(f.kind()).isEqualTo(FleetKind.TRADE);
            assertThat(f.kindNumber()).isEqualTo(2);
            assertThat(f.status()).isEqualTo(FleetStatus.IN_TRANSIT);
            assertThat(f.statusCode()).isEqualTo(4);
            assertThat(f.targetBodyId()).isEqualTo("amnesty.p4");
            assertThat(f.hasFlightCapableShip()).isTrue();
        });
        var newEditorEco = fleetOps.get(1)
                .requireObject("campaign")
                .requireObject("economy")
                .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class);
        assertThat(newEditorEco.fleets().newFleetEditor().kind()).isEqualTo(FleetKind.TRADE);
        var pickerEco = fleetOps.get(20)
                .requireObject("campaign")
                .requireObject("economy")
                .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class);
        assertThat(pickerEco.fleets().destinationPicker().returnScreen()).isEqualTo("FLEET_CONTROL");
        assertThat(pickerEco.fleets().destinationPicker().mode()).isEqualTo(DestinationPickerMode.MANUAL);
        assertThat(inTransitResp.requireObject("campaign").requireObjectList("localForces"))
                .singleElement()
                .satisfies(lf -> assertThat(lf.requireString("name")).isEqualTo("New Earth forces"));

        // Invalid JSONL fleet and main-computer command args cleanly return synthetic REJECTED (INVALID_TARGET) without
        // throwing.
        var rejected = runLines(session, """
                {"command":"selectFleetListMode","listMode":"invalid"}
                {"command":"selectFleetListMode","listMode":"MOBILE"}
                {"command":"selectFleetListMode","listMode":""}
                {"command":"selectFleetListMode","listMode":"   "}
                {"command":"selectFleetListMode","listMode":"mobile "}
                {"command":"selectFleetListMode","listMode":null}
                {"command":"selectMainComputerMode","mode":"invalid"}
                {"command":"selectMainComputerMode","mode":"OWNED"}
                {"command":"selectMainComputerMode","mode":""}
                {"command":"selectMainComputerMode","mode":"   "}
                {"command":"selectMainComputerMode","mode":"owned "}
                {"command":"selectMainComputerMode","mode":null}
                {"command":"adjustGroupUnit","fleetId":"1","category":9,"shipSlot":0,"delta":1}
                """);
        assertThat(rejected).allSatisfy(obj -> {
            assertThat(obj.requireString("status")).isEqualTo("REJECTED");
            assertThat(obj.requireString("reason")).isEqualTo("INVALID_TARGET");
        });
        var mainComputerOps = runLines(session, """
                {"command":"openMainComputer"}
                {"command":"selectMainComputerMode","mode":"useful"}
                {"command":"selectMainComputerMode","mode":"alien"}
                {"command":"selectMainComputerMode","mode":"owned"}
                {"command":"selectMainComputerMode","mode":"OWNED"}
                """);
        assertThat(mainComputerOps.subList(0, 4))
                .allSatisfy(obj -> assertThat(obj.requireString("status")).isEqualTo("APPLIED"));
        assertThat(mainComputerOps.subList(0, 4))
                .extracting(obj -> obj.requireObject("campaign")
                        .requireObject("economy")
                        .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class)
                        .mainComputer()
                        .mode())
                .containsExactly(
                        MainComputerMode.OWNED,
                        MainComputerMode.USEFUL,
                        MainComputerMode.ALIEN,
                        MainComputerMode.OWNED);
        var badMainComputerOnScreen = mainComputerOps.get(4);
        assertThat(badMainComputerOnScreen.requireString("status")).isEqualTo("REJECTED");
        assertThat(badMainComputerOnScreen.requireString("reason")).isEqualTo("INVALID_TARGET");
        assertThat(badMainComputerOnScreen
                        .requireObject("campaign")
                        .requireObject("economy")
                        .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class)
                        .mainComputer()
                        .mode())
                .isEqualTo(MainComputerMode.OWNED);
    }

    @Test
    @DisplayName(
            "Headless JSONL runner serialises FIRST_CONTACT and STORY_MESSAGE_LINE notices, exposes contactedFactions after contact ACK, and redacts private story clocks")
    void serialisesFirstContactStoryMessageLineAndRedactsPrivateStoryState() throws IOException {
        String raw;
        try (InputStream in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            assertThat(in).isNotNull();
            raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        String itemsBefore = "      \"items\": {\n"
                + "        \"miner-droid\": 1,\n"
                + "        \"satellite\": 0,\n"
                + "        \"satellite-carrier\": 0,\n"
                + "        \"miner-station\": 0,\n"
                + "        \"transfer-ship\": 0,";
        String itemsAfter = "      \"items\": {\n"
                + "        \"miner-droid\": 1,\n"
                + "        \"satellite\": 0,\n"
                + "        \"satellite-carrier\": 0,\n"
                + "        \"miner-station\": 0,\n"
                + "        \"transfer-ship\": 1,";
        assertThat(raw)
                .contains("\"id\": \"transfer-ship\",\n          \"knowledge\": \"unknown\"")
                .contains("\"transfer-ship\": 10000,")
                .contains("\"amnesty.p7\": \"discoverable-observatory\",")
                .contains(itemsBefore);
        String patched = raw.replace(
                        "\"id\": \"transfer-ship\",\n          \"knowledge\": \"unknown\"",
                        "\"id\": \"transfer-ship\",\n          \"knowledge\": \"available\"")
                .replace("\"transfer-ship\": 10000,", "\"transfer-ship\": 1,")
                .replace("\"amnesty.p7\": \"discoverable-observatory\",", "\"amnesty.p7\": \"explored\",")
                .replace(itemsBefore, itemsAfter);
        assertThat(patched).isNotEqualTo(raw);
        NewGameSeed jadeReadySeed = NewGameSeedLoader.decode(patched.getBytes(StandardCharsets.UTF_8), CATALOGUE);

        var session = PlaySession.forSyntheticTesting(
                CATALOGUE, jadeReadySeed, ImprovementSelections.allOff(), 808L, SaveStorage.unavailable());

        runLines(session, """
                {"command":"openNewGameSetup"}
                {"command":"advanceFromNewGameSetup"}
                {"command":"selectHero","hero":"hero-1"}
                {"command":"openPersonnel"}
                {"command":"hireCandidate","candidateId":"thomas-dempsey"}
                {"command":"hireCandidate","candidateId":"bruce-jordan"}
                {"command":"openResearch"}
                {"command":"toggleResearch","inventionId":"transfer-ship"}
                {"command":"returnToCommandRoom"}
                """);

        // Advance until Transfer Ship research finishes and unlocks Trade groups.
        boolean transferDone = false;
        for (int h = 0; h < 20 && !transferDone; h++) {
            var res = runLines(session, """
                    {"command":"boostClock","gesture":"LEFT_RELEASED"}
                    {"command":"advanceHours","phase":"WAITING","hours":1,"opportunities":200}
                    """);
            var campaign = res.getLast().requireObject("campaign");
            while (campaign.has("pendingNotice")) {
                var pn = campaign.requireObject("pendingNotice");
                String kind = pn.requireString("kind");
                String inv = pn.has("inventionId") ? pn.requireString("inventionId") : "";
                campaign = runLines(session, """
                        {"command":"acknowledgeNotice","noticeId":"%s"}
                        """.formatted(pn.requireString("noticeId")))
                        .getFirst()
                        .requireObject("campaign");
                if ("RESEARCH_COMPLETED".equals(kind) && "transfer-ship".equals(inv)) {
                    transferDone = true;
                }
            }
        }
        assertThat(transferDone).isTrue();

        // Form Trade group with Transfer Ship, launch, and dispatch to discovered Jade (amnesty.p7).
        runLines(session, """
                {"command":"openShipInfo"}
                {"command":"openNewFleetEditor"}
                {"command":"setNewFleetEditorName","name":"Jade Envoy"}
                {"command":"commitNewFleetGroup"}
                {"command":"adjustGroupUnit","fleetId":"1","category":2,"shipSlot":0,"delta":1}
                {"command":"openFleetControl"}
                {"command":"toggleFleetLaunchOrDock","fleetId":"1"}
                {"command":"openDestinationPicker"}
                {"command":"orderFleetMove","fleetId":"1","targetBodyId":"amnesty.p7"}
                """);

        ParsedJsonObject firstContactNotice = null;
        ParsedJsonObject beforeFirstContactCampaign = null;
        for (int h = 0; h < 80; h++) {
            var res = runLines(session, """
                    {"command":"boostClock","gesture":"LEFT_RELEASED"}
                    {"command":"advanceHours","phase":"WAITING","hours":1,"opportunities":200}
                    """);
            var campaign = res.getLast().requireObject("campaign");
            while (campaign.has("pendingNotice")) {
                var pn = campaign.requireObject("pendingNotice");
                if ("FIRST_CONTACT".equals(pn.requireString("kind"))) {
                    firstContactNotice = pn;
                    beforeFirstContactCampaign = campaign;
                    break;
                }
                campaign = runLines(session, """
                        {"command":"acknowledgeNotice","noticeId":"%s"}
                        """.formatted(pn.requireString("noticeId")))
                        .getFirst()
                        .requireObject("campaign");
            }
            if (firstContactNotice != null) {
                break;
            }
        }
        assertThat(firstContactNotice).isNotNull();
        assertThat(firstContactNotice.requireString("kind")).isEqualTo("FIRST_CONTACT");
        assertThat(firstContactNotice.requireString("factionId")).isEqualTo("jaanosian");
        assertThat(firstContactNotice.requireString("factionName"))
                .isEqualTo(TextCatalogue.keyEcho().format(LocalisedText.of(TextKey.FACTION_PLURAL_JAANOSIAN)));
        assertThat(firstContactNotice.requireString("systemName")).isEqualTo("Amnesty");
        assertThat(firstContactNotice.requireString("bodyId")).isEqualTo("amnesty.p7");
        assertThat(firstContactNotice.requireString("detail")).isNotBlank();
        var preContactEco = beforeFirstContactCampaign
                .requireObject("economy")
                .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class);
        assertThat(preContactEco.contactedFactions()).isEmpty();

        var afterAck1 = runLines(session, """
                {"command":"acknowledgeNotice","noticeId":"%s"}
                """.formatted(firstContactNotice.requireString("noticeId")))
                .getFirst();
        var campaignAfterAck1 = afterAck1.requireObject("campaign");
        var line5Notice = campaignAfterAck1.requireObject("pendingNotice");
        assertThat(line5Notice.requireString("kind")).isEqualTo("STORY_MESSAGE_LINE");
        assertThat(line5Notice.requireInt("messageLine")).isEqualTo(5);
        assertThat(line5Notice.requireString("subjectId")).isEqualTo("jaanosian");
        var midContactEco = campaignAfterAck1
                .requireObject("economy")
                .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class);
        assertThat(midContactEco.contactedFactions()).singleElement().satisfies(cf -> {
            assertThat(cf.factionId()).isEqualTo("jaanosian");
            assertThat(cf.displayName())
                    .isEqualTo(TextCatalogue.keyEcho().format(LocalisedText.of(TextKey.FACTION_PLURAL_JAANOSIAN)));
            assertThat(cf.relation()).isEqualTo(FactionRelation.NEUTRAL);
            assertThat(cf.alive()).isTrue();
        });

        var settledResp = runLines(session, """
                {"command":"acknowledgeNotice","noticeId":"%s"}
                """.formatted(line5Notice.requireString("noticeId")))
                .getFirst();
        var settledCampaign = settledResp.requireObject("campaign");
        assertThat(settledCampaign.has("pendingNotice")).isFalse();
        assertThat(settledCampaign.has("sampledDeadline")).isFalse();
        String settledRawJson = settledCampaign.toString();
        assertThat(settledRawJson)
                .doesNotContain("jaanosianSosTimer")
                .doesNotContain("jaanosianMeeting1Timer")
                .doesNotContain("jaanosianMeeting2Timer")
                .doesNotContain("jaanosianFallTimer")
                .doesNotContain("morgrul");
    }

    @Test
    @DisplayName(
            "Headless JSONL runner parses and validates remote-freight, alien-talk, alien-scene, and star-map-switch commands and serialises extended DTO fields")
    void runnerHandlesRemoteFreightAndDiplomacyJsonlCommands() throws IOException {
        NewGameSeed seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        PlaySession session = PlaySession.forSyntheticTesting(
                CATALOGUE, seed, ImprovementSelections.allOff(), 808L, SaveStorage.unavailable());

        List<ParsedJsonObject> responses = runLines(session, """
                {"command":"openNewGameSetup"}
                {"command":"advanceFromNewGameSetup"}
                {"command":"selectHero","hero":"hero-1"}
                {"command":"deployMinerStation","bodyId":""}
                {"command":"deployMinerStation","bodyId":"amnesty.p5.m1"}
                {"command":"transferCargoOre","fleetId":"1","oreKind":"detoxin","toPlanet":false,"heldLeft":false}
                {"command":"transferCargoItem","fleetId":"1","itemSlotIndex":13,"toPlanet":true}
                {"command":"transferCargoItem","fleetId":"1","itemSlotIndex":0,"toPlanet":true}
                {"command":"answerAlienTalk","questionId":0}
                {"command":"answerAlienTalk","questionId":1}
                {"command":"acknowledgeAlienTalkReply"}
                {"command":"dismissAlienScene"}
                {"command":"switchStarMapSystem","systemId":""}
                {"command":"switchStarMapSystem","systemId":"phoenix"}
                """);

        assertThat(responses).hasSize(14);
        assertThat(responses.get(3).requireString("reason")).isEqualTo("INVALID_TARGET");
        assertThat(responses.get(4).requireString("status")).isEqualTo("REJECTED");
        assertThat(responses.get(5).requireString("status")).isEqualTo("REJECTED");
        assertThat(responses.get(6).requireString("reason")).isEqualTo("INVALID_TARGET");
        assertThat(responses.get(7).requireString("status")).isEqualTo("REJECTED");
        assertThat(responses.get(8).requireString("reason")).isEqualTo("INVALID_TARGET");
        assertThat(responses.get(9).requireString("status")).isEqualTo("REJECTED");
        assertThat(responses.get(10).requireString("status")).isEqualTo("REJECTED");
        assertThat(responses.get(11).requireString("status")).isEqualTo("REJECTED");
        assertThat(responses.get(12).requireString("reason")).isEqualTo("INVALID_TARGET");
        assertThat(responses.get(13).requireString("status")).isEqualTo("REJECTED");

        var eco = responses
                .get(13)
                .requireObject("campaign")
                .requireObject("economy")
                .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class);
        assertThat(eco.selectedStarMapSystemId()).isEqualTo("amnesty");
        assertThat(eco.activeAlienScene()).isZero();
        assertThat(eco.interaction().kind()).isEqualTo("none");
        assertThat(eco.personnel().scientistLoanTimer()).isZero();
        assertThat(eco.research().deviceRevealed()).isFalse();
        assertThat(eco.research().commandRoomHologramCue()).isZero();
        assertThat(eco.research().commandRoomHologramVecOrdinal()).isEqualTo(9);
    }

    @Test
    @DisplayName(
            "Headless runner rejects rolling loadSave with slot, exposes Advisor commands and extended DTOs within budget, and survey/opening policies clear ALIEN_SCENE and ALIEN_TALK")
    void runnerValidatesRollingLoadAdvisorCommandsDtosAndPolicyOverlays() throws IOException {
        NewGameSeed seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        PlaySession session = PlaySession.forSyntheticTesting(
                CATALOGUE, seed, ImprovementSelections.allOff(), 909L, new InMemorySaveStorage());

        List<ParsedJsonObject> responses = runLines(session, """
                {"command":"openNewGameSetup"}
                {"command":"advanceFromNewGameSetup"}
                {"command":"selectHero","hero":"hero-1"}
                {"command":"openPersonnel"}
                {"command":"hireCandidate","candidateId":"thomas-dempsey"}
                {"command":"returnToCommandRoom"}
                {"command":"openAdvisorDialogue","role":"developer"}
                {"command":"selectAdvisorMenu","menuNumber":3}
                {"command":"showAdvisorReply","menuNumber":1,"replyLine":2}
                {"command":"acknowledgeAdvisorReply"}
                {"command":"openCampaignDisk"}
                {"command":"loadSave","slotKind":"rolling","slot":1}
                """);

        assertThat(responses).hasSize(12);
        for (int i = 0; i <= 10; i++) {
            assertThat(responses.get(i).requireString("status")).isEqualTo("APPLIED");
        }
        assertThat(responses.get(11).requireString("status")).isEqualTo("REJECTED");
        assertThat(responses.get(11).requireString("reason")).isEqualTo("INVALID_TARGET");

        var advisorMenu3 = responses
                .get(7)
                .requireObject("campaign")
                .requireObject("economy")
                .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class);
        assertThat(advisorMenu3.interaction().kind()).isEqualTo("advisor");
        assertThat(advisorMenu3.interaction().role()).isEqualTo(StaffRole.DEVELOPER);
        assertThat(advisorMenu3.interaction().menuNumber()).isEqualTo(3);

        var advisorReply = responses
                .get(8)
                .requireObject("campaign")
                .requireObject("economy")
                .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class);
        assertThat(advisorReply.interaction().locked()).isTrue();
        assertThat(advisorReply.interaction().replyLine()).isEqualTo(2);

        var finalEco = responses
                .get(11)
                .requireObject("campaign")
                .requireObject("economy")
                .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class);
        assertThat(finalEco.interaction().locked()).isFalse();
        assertThat(finalEco.knownStarMapSystemIds()).containsExactly("amnesty", "phoenix");
        assertThat(finalEco.visibleForeignFleets()).isEmpty();
        assertThat(finalEco.research().commandRoomHologramVecOrdinal()).isEqualTo(9);
        assertThat(finalEco.bodies()).isNotEmpty();
        assertThat(finalEco.bodies().getFirst().livingCapacity()).isNotNegative();
        assertThat(finalEco.bodies().getFirst().foodCapacity()).isNotNegative();
        assertThat(finalEco.bodies().getFirst().hospitalCapacity()).isNotNegative();

        // OpeningCampaignPolicy & ApolloSurveyPolicy progress cleanly past ALIEN_SCENE and ALIEN_TALK without looping.
        var sceneObsOpening = new OpeningCampaignPolicy.PublicObservation(
                NavigationScreen.ALIEN_SCENE, true, new PendingNoticeView.None(), 0, false, false, List.of());
        assertThat(OpeningCampaignPolicy.decideNext(sceneObsOpening, List.of()))
                .isEqualTo(new GameCommand.DismissAlienScene());

        var unlockedTalkObsOpening = new OpeningCampaignPolicy.PublicObservation(
                NavigationScreen.ALIEN_TALK, true, new PendingNoticeView.None(), 0, false, false, List.of(1, 2));
        assertThat(OpeningCampaignPolicy.decideNext(unlockedTalkObsOpening, List.of()))
                .isEqualTo(new GameCommand.AnswerAlienTalk(1));

        var lockedTalkObsOpening = new OpeningCampaignPolicy.PublicObservation(
                NavigationScreen.ALIEN_TALK, true, new PendingNoticeView.None(), 0, false, true, List.of(1));
        assertThat(OpeningCampaignPolicy.decideNext(lockedTalkObsOpening, List.of()))
                .isEqualTo(new GameCommand.AcknowledgeAlienTalkReply());

        var sceneObsApollo = new ApolloSurveyPolicy.PublicObservation(
                NavigationScreen.ALIEN_SCENE,
                true,
                new PendingNoticeView.None(),
                0,
                false,
                50_000L,
                0L,
                0L,
                0L,
                0L,
                false,
                false,
                false,
                "",
                "UNKNOWN",
                0,
                0,
                false,
                "",
                0,
                0,
                false,
                0,
                1,
                1,
                false,
                List.of());
        assertThat(ApolloSurveyPolicy.decideNext(sceneObsApollo, List.of()))
                .isEqualTo(new GameCommand.DismissAlienScene());

        var unlockedTalkObsApollo = new ApolloSurveyPolicy.PublicObservation(
                NavigationScreen.ALIEN_TALK,
                true,
                new PendingNoticeView.None(),
                0,
                false,
                50_000L,
                0L,
                0L,
                0L,
                0L,
                false,
                false,
                false,
                "",
                "UNKNOWN",
                0,
                0,
                false,
                "",
                0,
                0,
                false,
                0,
                1,
                1,
                false,
                List.of(2, 3));
        assertThat(ApolloSurveyPolicy.decideNext(unlockedTalkObsApollo, List.of()))
                .isEqualTo(new GameCommand.AnswerAlienTalk(2));

        var lockedTalkObsApollo = new ApolloSurveyPolicy.PublicObservation(
                NavigationScreen.ALIEN_TALK,
                true,
                new PendingNoticeView.None(),
                0,
                false,
                50_000L,
                0L,
                0L,
                0L,
                0L,
                false,
                false,
                false,
                "",
                "UNKNOWN",
                0,
                0,
                false,
                "",
                0,
                0,
                false,
                0,
                1,
                1,
                true,
                List.of(2));
        assertThat(ApolloSurveyPolicy.decideNext(lockedTalkObsApollo, List.of()))
                .isEqualTo(new GameCommand.AcknowledgeAlienTalkReply());
    }

    @Test
    @DisplayName(
            "Headless JSONL runner validates and dispatches openColonization, toggleColonizationStarter, confirmColonization, cancelColonization, and extended economy DTOs")
    void runnerHandlesColonisationCommandsAndExtendedDtos() throws IOException {
        NewGameSeed seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        PlaySession session = PlaySession.forSyntheticTesting(
                CATALOGUE, seed, ImprovementSelections.allOff(), 707L, SaveStorage.unavailable());

        List<ParsedJsonObject> responses = runLines(session, """
                {"command":"openNewGameSetup"}
                {"command":"advanceFromNewGameSetup"}
                {"command":"selectHero","hero":"hero-1"}
                {"command":"openColonization","bodyId":""}
                {"command":"openColonization","bodyId":"amnesty.p5"}
                {"command":"toggleColonizationStarter","slotIndex":0}
                {"command":"toggleColonizationStarter","slotIndex":4}
                {"command":"confirmColonization"}
                {"command":"cancelColonization"}
                """);

        assertThat(responses).hasSize(9);
        assertThat(responses.get(3).requireString("reason")).isEqualTo("INVALID_TARGET");
        assertThat(responses.get(4).requireString("reason")).isEqualTo("WRONG_PHASE");
        assertThat(responses.get(5).requireString("reason")).isEqualTo("INVALID_TARGET");
        assertThat(responses.get(6).requireString("reason")).isEqualTo("WRONG_PHASE");
        assertThat(responses.get(7).requireString("reason")).isEqualTo("WRONG_PHASE");
        assertThat(responses.get(8).requireString("reason")).isEqualTo("WRONG_PHASE");

        var eco = responses
                .get(8)
                .requireObject("campaign")
                .requireObject("economy")
                .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class);
        assertThat(eco.bodies().getFirst().foundingPending()).isFalse();
        assertThat(eco.stationExpansionEnabled()).isFalse();
        assertThat(eco.starterTasks()).isEmpty();
        assertThat(eco.colonizationEditor()).isNull();
    }

    @Test
    @DisplayName(
            "Headless JSONL runner dispatches stepSpaceCombat/endSpaceBattle, exposes SpaceCombatResultDto, uses playable-complete CLI recipe, and policies handle SPACE_COMBAT_RESULT")
    void runnerDispatchesSpaceCombatStepsEndChecksDefenceRecipeAndPoliciesHandleResult() throws IOException {
        var openingResultObs = new OpeningCampaignPolicy.PublicObservation(
                NavigationScreen.SPACE_COMBAT_RESULT,
                true,
                new PendingNoticeView.None(),
                0,
                false,
                false,
                List.of(),
                7L,
                11L);
        assertThat(OpeningCampaignPolicy.decideNext(openingResultObs, List.of()))
                .isEqualTo(new GameCommand.EndSpaceBattle(7L, 11L));

        var apolloResultObs = new ApolloSurveyPolicy.PublicObservation(
                NavigationScreen.SPACE_COMBAT_RESULT,
                true,
                new PendingNoticeView.None(),
                0,
                false,
                50_000L,
                0L,
                0L,
                0L,
                0L,
                false,
                false,
                false,
                "",
                "UNKNOWN",
                0,
                0,
                false,
                "",
                0,
                0,
                false,
                0,
                1,
                1,
                false,
                List.of(),
                9L,
                13L);
        assertThat(ApolloSurveyPolicy.decideNext(apolloResultObs, List.of()))
                .isEqualTo(new GameCommand.EndSpaceBattle(9L, 13L));

        // CLI defaults to the loaded playable-complete manifest recipe when bootstrapping without admitted media.
        Path missingMedia = tempDir.resolve("missing-media");
        Path inspectScript = tempDir.resolve("inspect.jsonl");
        Files.writeString(inspectScript, "{\"command\":\"inspect\"}\n", StandardCharsets.UTF_8);
        PrintStream savedOut = System.out;
        var cliCapture = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(cliCapture, true, StandardCharsets.UTF_8));
            int cliExit = HeadlessCommandRunner.executeCli(new String[] {
                "--ephemeral-preferences", "--media-dir", missingMedia.toString(), "--script", inspectScript.toString()
            });
            assertThat(cliExit).isZero();
        } finally {
            System.setOut(savedOut);
        }
        List<ParsedJsonObject> cliNodes = parseLines(cliCapture.toString(StandardCharsets.UTF_8));
        assertThat(cliNodes).hasSize(1);
        assertThat(cliNodes.getFirst().requireObject("mediaState").requireString("expectedRecipeId"))
                .isEqualTo(MediaManifestLoader.loadDefault().recipeId());

        NewGameSeed attackSeed = seedMorgrulAttackControl();
        PlaySession session = PlaySession.forSyntheticTesting(
                CATALOGUE, attackSeed, ImprovementSelections.allOff(), 505L, SaveStorage.unavailable());

        List<ParsedJsonObject> validationRejects = runLines(session, """
                {"command":"openNewGameSetup"}
                {"command":"advanceFromNewGameSetup"}
                {"command":"selectHero","hero":"hero-1"}
                {"command":"stepSpaceCombat"}
                {"command":"stepSpaceCombat","ticks":0}
                {"command":"stepSpaceCombat","ticks":10001}
                {"command":"stepSpaceCombat","ticks":10}
                {"command":"endSpaceBattle","battleId":1}
                {"command":"endSpaceBattle","battleId":0,"resultId":1}
                {"command":"endSpaceBattle","battleId":1,"resultId":1}
                """);
        assertThat(validationRejects).hasSize(10);
        assertThat(validationRejects.get(3).requireString("reason")).isEqualTo("INVALID_TARGET");
        assertThat(validationRejects.get(4).requireString("reason")).isEqualTo("INVALID_TARGET");
        assertThat(validationRejects.get(5).requireString("reason")).isEqualTo("INVALID_TARGET");
        assertThat(validationRejects.get(6).requireString("reason")).isEqualTo("WRONG_PHASE");
        assertThat(validationRejects.get(7).requireString("reason")).isEqualTo("INVALID_TARGET");
        assertThat(validationRejects.get(8).requireString("reason")).isEqualTo("INVALID_TARGET");
        assertThat(validationRejects.get(9).requireString("reason")).isEqualTo("WRONG_PHASE");

        // Advance naturally until the staged Morgrul force enters HOME orbit and triggers FOREIGN_ATTACK.
        String attackNoticeId = advanceToMorgrulAttackNotice(session);

        List<ParsedJsonObject> enterCombat =
                runLines(session, "{\"command\":\"acknowledgeNotice\",\"noticeId\":\"" + attackNoticeId + "\"}\n");
        assertThat(enterCombat).hasSize(1);
        assertThat(enterCombat.getFirst().requireString("activeScreen")).isEqualTo("SPACE_COMBAT");

        List<ParsedJsonObject> stepped = runLines(session, """
                {"command":"stepSpaceCombat","ticks":40}
                {"command":"retreatFromSpaceCombat"}
                """);
        assertThat(stepped).hasSize(2);
        assertThat(stepped.get(1).requireString("activeScreen")).isEqualTo("SPACE_COMBAT_RESULT");
        var resultEco = stepped.get(1)
                .requireObject("campaign")
                .requireObject("economy")
                .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class);
        assertThat(resultEco.spaceCombatResult().active()).isTrue();
        assertThat(resultEco.spaceCombatResult().retreated()).isTrue();
        long battleId = resultEco.spaceCombatResult().battleId();
        long resultId = resultEco.spaceCombatResult().resultId();

        List<ParsedJsonObject> endFlow =
                runLines(session, """
                {"command":"endSpaceBattle","battleId":%d,"resultId":%d}
                {"command":"endSpaceBattle","battleId":%d,"resultId":%d}
                {"command":"endSpaceBattle","battleId":%d,"resultId":%d}
                """.formatted(battleId + 99, resultId, battleId, resultId, battleId, resultId));
        assertThat(endFlow).hasSize(3);
        assertThat(endFlow.get(0).requireString("reason")).isEqualTo("INVALID_TARGET");
        assertThat(endFlow.get(1).requireString("status")).isEqualTo("APPLIED");
        assertThat(endFlow.get(1).requireString("activeScreen")).isEqualTo("GROUND_ASSIGNMENT");
        var settledEco = endFlow.get(1)
                .requireObject("campaign")
                .requireObject("economy")
                .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class);
        assertThat(settledEco.spaceCombatResult().active()).isFalse();
        assertThat(settledEco.pendingGroundAssignment().active()).isTrue();
        assertThat(endFlow.get(2).requireString("reason")).isEqualTo("WRONG_PHASE");
    }

    @Test
    @DisplayName(
            "Headless JSONL runner validates deployed satellite and ground combat commands and exposes ground projection DTOs")
    void runnerDispatchesGroundAndSpySatelliteCommandsAndExposesGroundDtos() throws IOException {
        NewGameSeed attackSeed = seedMorgrulGroundControl();
        PlaySession session = PlaySession.forSyntheticTesting(
                CATALOGUE, attackSeed, ImprovementSelections.allOff(), 606L, SaveStorage.unavailable());

        List<ParsedJsonObject> validationRejects = runLines(session, """
                {"command":"openNewGameSetup"}
                {"command":"advanceFromNewGameSetup"}
                {"command":"selectHero","hero":"hero-1"}
                {"command":"deployCarriedSatellite","bodyId":""}
                {"command":"deploySpySatellite"}
                {"command":"deploySpyShip","bodyId":" "}
                {"command":"deploySolarSatellite","bodyId":"mirach.p3"}
                {"command":"assignGroundUnitSlot","unitType":4}
                {"command":"removeGroundUnitSlot","slotIndex":0}
                {"command":"adjustGroundUnitSlot","slotIndex":1,"delta":2}
                {"command":"stepGroundCombat","ticks":0}
                {"command":"selectGroundUnit","ownSide":true,"slotIndex":22}
                {"command":"issueGroundMoveOrder","slotIndex":1,"targetX":16,"targetY":0}
                {"command":"issueGroundAttackOrder","slotIndex":1,"targetSlotIndex":22}
                {"command":"toggleGroundCombatPause"}
                {"command":"endGroundBattle","battleId":0,"resultId":1}
                """);
        assertThat(validationRejects).hasSize(16);
        for (int i = 3; i < 16; i++) {
            assertThat(validationRejects.get(i).requireString("status")).isEqualTo("REJECTED");
            String expected = (i == 6) ? "WRONG_PHASE" : "INVALID_TARGET";
            assertThat(validationRejects.get(i).requireString("reason"))
                    .as("line %d rejection reason", i)
                    .isEqualTo(expected);
        }

        String attackNoticeId = advanceToMorgrulAttackNotice(session);

        List<ParsedJsonObject> groundEntry = runLines(session, """
                {"command":"acknowledgeNotice","noticeId":"%s"}
                {"command":"retreatFromSpaceCombat"}
                """.formatted(attackNoticeId));
        var encounterEco = groundEntry
                .get(0)
                .requireObject("campaign")
                .requireObject("economy")
                .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class);
        assertThat(encounterEco.pendingSpaceEncounter().active()).isTrue();
        assertThat(encounterEco.pendingSpaceEncounter().groups()).isNotEmpty().allSatisfy(g -> {
            assertThat(g.side()).isIn("ATTACKER", "DEFENDER");
            assertThat(g.sourceKind())
                    .isIn("PLAYER_MOBILE_FLEET", "PLAYER_LOCAL_FORCE", "FOREIGN_FORCE", "BODY_GARRISON");
        });
        assertThat(encounterEco.pendingSpaceEncounter().ships()).isNotEmpty().allSatisfy(s -> {
            assertThat(s.side()).isIn("ATTACKER", "DEFENDER");
            assertThat(s.spaceClassOrdinal()).isBetween(1, 4);
        });
        long spBattleId = groundEntry
                .get(1)
                .requireObject("campaign")
                .requireObject("economy")
                .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class)
                .spaceCombatResult()
                .battleId();
        long spResultId = groundEntry
                .get(1)
                .requireObject("campaign")
                .requireObject("economy")
                .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class)
                .spaceCombatResult()
                .resultId();

        List<ParsedJsonObject> assignmentFlow = runLines(session, """
                {"command":"endSpaceBattle","battleId":%d,"resultId":%d}
                {"command":"cancelGroundAttack"}
                {"command":"removeGroundUnitSlot","slotIndex":1}
                {"command":"assignGroundUnitSlot","unitType":0}
                {"command":"adjustGroundUnitSlot","slotIndex":1,"delta":-1}
                {"command":"startGroundBattle"}
                """.formatted(spBattleId, spResultId));
        var assignEco = assignmentFlow
                .get(0)
                .requireObject("campaign")
                .requireObject("economy")
                .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class);
        assertThat(assignEco.pendingGroundAssignment().attackerSlots()).allSatisfy(slot -> {
            assertThat(slot.unitType()).isBetween(0, 3);
        });
        assertThat(assignmentFlow.get(0).requireString("activeScreen")).isEqualTo("GROUND_ASSIGNMENT");
        assertThat(assignmentFlow.get(1).requireString("reason")).isEqualTo("WRONG_PHASE");
        assertThat(assignmentFlow.get(2).requireString("status")).isEqualTo("APPLIED");
        assertThat(assignmentFlow.get(3).requireString("status")).isEqualTo("APPLIED");
        assertThat(assignmentFlow.get(4).requireString("status")).isEqualTo("APPLIED");
        assertThat(assignmentFlow.get(5).requireString("activeScreen")).isEqualTo("GROUND_COMBAT");

        var combatEco = assignmentFlow
                .get(5)
                .requireObject("campaign")
                .requireObject("economy")
                .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class);
        assertThat(combatEco.pendingGroundEncounter().active()).isTrue();
        assertThat(combatEco.pendingGroundEncounter().bases()).hasSize(2);
        assertThat(combatEco.pendingGroundEncounter().units()).allSatisfy(u -> {
            assertThat(u.slotIndex()).isBetween(1, 20);
            assertThat(u.unitKind()).isNotNull();
            assertThat(u.mode()).isNotNull();
        });
        var firstGroundUnitJson = assignmentFlow
                .get(5)
                .requireObject("campaign")
                .requireObject("economy")
                .requireObject("pendingGroundEncounter")
                .requireObjectList("units")
                .getFirst();
        assertThat(firstGroundUnitJson.has("displayStrength")).isFalse();
        assertThat(firstGroundUnitJson.requireString("unitKind"))
                .isIn("TROOPER", "BATTLE_TANK", "AIRCRAFT", "MISSILE_LAUNCHER");
        assertThat(firstGroundUnitJson.requireString("mode")).isIn("HOLD", "MOVE", "ATTACK");

        List<ParsedJsonObject> combatFlow = runLines(session, """
                {"command":"toggleGroundCombatPause","paused":true}
                {"command":"selectGroundUnit","ownSide":false,"slotIndex":1}
                {"command":"issueGroundMoveOrder","slotIndex":1,"targetX":2,"targetY":2}
                {"command":"issueGroundAttackOrder","slotIndex":1,"targetSlotIndex":1}
                {"command":"stepGroundCombat","ticks":5}
                {"command":"retreatFromGroundCombat"}
                """);
        assertThat(combatFlow.get(0).requireString("status")).isEqualTo("APPLIED");
        assertThat(combatFlow.get(1).requireString("status")).isEqualTo("APPLIED");
        assertThat(combatFlow.get(2).requireString("status")).isEqualTo("APPLIED");
        assertThat(combatFlow.get(3).requireString("status")).isEqualTo("APPLIED");
        assertThat(combatFlow.get(4).requireString("status")).isEqualTo("APPLIED");
        assertThat(combatFlow.get(5).requireString("activeScreen")).isEqualTo("GROUND_COMBAT_RESULT");

        var resultEco = combatFlow
                .get(5)
                .requireObject("campaign")
                .requireObject("economy")
                .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class);
        assertThat(resultEco.groundCombatResult().active()).isTrue();
        long grBattleId = resultEco.groundCombatResult().battleId();
        long grResultId = resultEco.groundCombatResult().resultId();

        List<ParsedJsonObject> endFlow =
                runLines(session, """
                {"command":"endGroundBattle","battleId":%d,"resultId":%d}
                {"command":"endGroundBattle","battleId":%d,"resultId":%d}
                """.formatted(grBattleId + 17, grResultId, grBattleId, grResultId));
        assertThat(endFlow.get(0).requireString("reason")).isEqualTo("INVALID_TARGET");
        assertThat(endFlow.get(1).requireString("status")).isEqualTo("APPLIED");
        assertThat(endFlow.get(1).requireString("activeScreen")).isEqualTo("DEFEAT_ENDING");
        ParsedJsonObject defeatEco = endFlow.get(1).requireObject("campaign").requireObject("economy");
        assertThat(defeatEco.requireString("terminalOutcome")).isEqualTo("defeat");
        assertThat(defeatEco.requireString("terminalCause")).isEqualTo("HOME_COLONY_LOST_GROUND");
        assertThat(defeatEco
                        .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class)
                        .terminalOutcome())
                .isEqualTo("defeat");
        assertThat(defeatEco
                        .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class)
                        .terminalCause())
                .isEqualTo("HOME_COLONY_LOST_GROUND");
    }

    @Test
    @DisplayName(
            "Headless JSONL runner serialises terminalOutcome and terminalCause across none and victory, and handles openMediaSelection, selectMediaDirectory, and retryMedia from VICTORY_ENDING and CAMPAIGN_DISK")
    void runnerExposesTerminalOutcomeAndHandlesTerminalMediaCommandsOverJsonl() throws IOException {
        byte[] picBytes = "PIC".getBytes(StandardCharsets.UTF_8);
        byte[] initBytes = baselineSyntheticInitBytes();
        MediaRecipe mediaRecipe = customRecipe(picBytes, initBytes);

        Path mediaRootA = tempDir.resolve("media-a");
        Path mediaRootB = tempDir.resolve("media-b");
        for (Path root : List.of(mediaRootA, mediaRootB)) {
            Files.createDirectories(root.resolve("GRAFIKA"));
            Files.createDirectories(root.resolve("SAVE"));
            Files.write(root.resolve("GRAFIKA/OPTIONS.PIC"), picBytes);
            Files.write(root.resolve("SAVE/INIT"), initBytes);
        }

        var storage = new InMemorySaveStorage();
        PlaySession session = PlaySession.forMediaTesting(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                ApplicationPreferences.defaults()
                        .withMediaDirectory(mediaRootA)
                        .withDefaultImprovements(ImprovementSelections.allOff()
                                .with(Improvement.AUTOSAVE, true)
                                .with(Improvement.TRADE_ROUTES, true)),
                mediaRecipe,
                808L,
                storage);

        assertThat(session.projection().activeScreen())
                .as("mediaState=%s", session.projection().mediaState())
                .isEqualTo(NavigationScreen.ENTRY_MENU);
        List<ParsedJsonObject> opening = runLines(session, """
                {"command":"openNewGameSetup"}
                {"command":"advanceFromNewGameSetup"}
                {"command":"selectHero","hero":"hero-1"}
                {"command":"inspect"}
                """);
        assertThat(opening.get(2).requireString("status"))
                .as("selectHero response=%s", opening.get(2).toCanonicalString())
                .isEqualTo("APPLIED");
        ParsedJsonObject activeEco = opening.get(3).requireObject("campaign").requireObject("economy");
        assertThat(activeEco.requireString("terminalOutcome")).isEqualTo("none");
        assertThat(activeEco.has("terminalCause")).isFalse();
        assertThat(activeEco.requireBoolean("terminalHomeLoss")).isFalse();

        advanceToEarthVictoryViaSavedFixture(session, storage);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.VICTORY_ENDING);
        assertThat(session.projection().campaign()).isInstanceOfSatisfying(CampaignView.Active.class, active -> {
            assertThat(active.economy().terminalOutcome()).isEqualTo(new TerminalOutcome.Victory("EARTH_LIBERATED"));
        });

        String selectRootBJson = StrictJson.writeCompactJson(
                Map.of("command", "selectMediaDirectory", "directory", mediaRootB.toString()));
        List<ParsedJsonObject> endingMediaFlow = runLines(session, """
                {"command":"inspect"}
                {"command":"returnToCommandRoom"}
                {"command":"openMediaSelection"}
                %s
                """.formatted(selectRootBJson));
        ParsedJsonObject victoryEco =
                endingMediaFlow.get(0).requireObject("campaign").requireObject("economy");
        assertThat(victoryEco.requireString("terminalOutcome")).isEqualTo("victory");
        assertThat(victoryEco.requireString("terminalCause")).isEqualTo("EARTH_LIBERATED");
        assertThat(victoryEco.requireBoolean("terminalHomeLoss")).isFalse();
        assertThat(endingMediaFlow.get(1).requireString("status")).isEqualTo("REJECTED");
        assertThat(endingMediaFlow.get(1).requireString("reason")).isEqualTo("WRONG_PHASE");
        assertThat(endingMediaFlow.get(2).requireString("activeScreen")).isEqualTo("MEDIA_BOOTSTRAP");
        assertThat(endingMediaFlow.get(3).requireString("activeScreen")).isEqualTo("VICTORY_ENDING");
        assertThat(endingMediaFlow.get(3).requireObject("mediaState").requireString("status"))
                .isEqualTo("ADMITTED");
        assertThat(endingMediaFlow.get(3).requireObject("mediaState").has("rootDirectory"))
                .isFalse();
        assertThat(session.admittedMediaSet().orElseThrow().rootDirectory())
                .isEqualTo(mediaRootB.toAbsolutePath().normalize());

        session.reportMediaFailure(
                session.admittedMediaSet().orElseThrow(),
                new MediaRejection(
                        MediaRejectionReason.MEMBER_FORMAT_INVALID,
                        "victory-tx1",
                        "VICTORY/TX1.PIC",
                        mediaRecipe.recipeId(),
                        mediaRecipe.recipeRevision(),
                        "Injected media check on VICTORY_ENDING"));
        List<ParsedJsonObject> retryAndDiskFlow = runLines(session, """
                {"command":"inspect"}
                {"command":"retryMedia"}
                {"command":"openCampaignDisk"}
                {"command":"openMediaSelection"}
                {"command":"cancelMediaSelection"}
                {"command":"returnToCommandRoom"}
                {"command":"returnToCommandRoom"}
                {"command":"requestExit"}
                """);
        assertThat(retryAndDiskFlow.get(0).requireString("activeScreen")).isEqualTo("MEDIA_BOOTSTRAP");
        assertThat(retryAndDiskFlow.get(1).requireString("activeScreen")).isEqualTo("VICTORY_ENDING");
        assertThat(retryAndDiskFlow.get(2).requireString("activeScreen")).isEqualTo("CAMPAIGN_DISK");
        assertThat(retryAndDiskFlow.get(3).requireString("activeScreen")).isEqualTo("MEDIA_BOOTSTRAP");
        assertThat(retryAndDiskFlow.get(4).requireString("activeScreen")).isEqualTo("CAMPAIGN_DISK");
        assertThat(retryAndDiskFlow.get(5).requireString("status")).isEqualTo("APPLIED");
        assertThat(retryAndDiskFlow.get(5).requireString("activeScreen")).isEqualTo("VICTORY_ENDING");
        assertThat(retryAndDiskFlow.get(6).requireString("status")).isEqualTo("REJECTED");
        assertThat(retryAndDiskFlow.get(6).requireString("reason")).isEqualTo("WRONG_PHASE");
        assertThat(retryAndDiskFlow.get(7).requireString("activeScreen")).isEqualTo("EXITED");
    }

    @Test
    @DisplayName(
            "Headless JSONL runner exposes economy.antaresDestroyed false before ACK and true after Antares annihilation and Scene 7")
    @SuppressWarnings("unchecked")
    void runnerExposesAntaresDestroyedInEconomyDtoAndTransitionsViaJsonl() throws IOException {
        var storage = new InMemorySaveStorage();
        PlaySession session = PlaySession.forSyntheticTesting(
                CATALOGUE, NewGameSeedLoader.loadStandard(CATALOGUE), ImprovementSelections.allOff(), 606L, storage);
        List<ParsedJsonObject> start = runLines(session, """
                {"command":"openNewGameSetup"}
                {"command":"advanceFromNewGameSetup"}
                {"command":"selectHero","hero":"hero-1"}
                {"command":"openCampaignDisk"}
                {"command":"requestSave","slot":1,"requestId":"pre-sys4"}
                """);
        var beforeEco = start.get(2)
                .requireObject("campaign")
                .requireObject("economy")
                .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class);
        assertThat(beforeEco.antaresDestroyed()).isFalse();

        var loaded = storage.read(new SaveSlot.ManualSlot(1), CATALOGUE);
        assertThat(loaded).isInstanceOf(SaveStorage.LoadResult.Loaded.class);
        CampaignSnapshot base = ((SaveStorage.LoadResult.Loaded) loaded).snapshot();
        CampaignSnapshot updatedSnap = CampaignSnapshotFixture.mutate(
                base,
                fx -> fx.storyGrade(5)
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
                                .antaresRescueTalkArmed(false)
                                .antaresDestroyed(false)
                                .antaresDestroyTimer(1)
                                .build()));
        storage.write(new SaveSlot.ManualSlot(1), SaveKind.MANUAL, updatedSnap);

        List<ParsedJsonObject> reloaded = runLines(session, """
                {"command":"openCampaignDisk"}
                {"command":"loadSave","slot":1}
                """);
        assertThat(reloaded.get(1).requireString("status")).isEqualTo("APPLIED");

        String line27NoticeId = null;
        for (int step = 0; step < 4 && line27NoticeId == null; step++) {
            List<ParsedJsonObject> adv = runLines(session, """
                    {"command":"boostClock","gesture":"LEFT_RELEASED"}
                    {"command":"advanceHours","phase":"WAITING","hours":1,"opportunities":150}
                    """);
            assertThat(adv.get(0).requireString("status")).isEqualTo("APPLIED");
            assertThat(adv.get(1).requireString("status")).isEqualTo("APPLIED");
            ParsedJsonObject campaign =
                    runLines(session, "{\"command\":\"inspect\"}").getLast().requireObject("campaign");
            while (campaign.has("pendingNotice")) {
                ParsedJsonObject notice = campaign.requireObject("pendingNotice");
                String noticeId = notice.requireString("noticeId");
                String kind = notice.requireString("kind");
                if ("STORY_MESSAGE_LINE".equals(kind) && notice.requireInt("messageLine") == 27) {
                    var preAckEco = campaign.requireObject("economy")
                            .bind(
                                    HeadlessWireSchema.PROJECTION_BINDER,
                                    HeadlessProjectionSerialiser.ColonyEconomyDto.class);
                    assertThat(preAckEco.antaresDestroyed()).isFalse();
                    line27NoticeId = noticeId;
                    break;
                }
                campaign = runLines(session, "{\"command\":\"acknowledgeNotice\",\"noticeId\":\"" + noticeId + "\"}")
                        .getLast()
                        .requireObject("campaign");
            }
        }
        assertThat(line27NoticeId).isNotNull();

        List<ParsedJsonObject> postAck = runLines(session, """
                {"command":"acknowledgeNotice","noticeId":"%s"}
                {"command":"dismissAlienScene"}
                {"command":"inspect"}
                """.formatted(line27NoticeId));
        assertThat(postAck.get(0).requireString("activeScreen")).isEqualTo("ALIEN_SCENE");
        assertThat(postAck.get(1).requireString("activeScreen")).isEqualTo("COMMAND_ROOM");
        var afterEco = postAck.get(2)
                .requireObject("campaign")
                .requireObject("economy")
                .bind(HeadlessWireSchema.PROJECTION_BINDER, HeadlessProjectionSerialiser.ColonyEconomyDto.class);
        assertThat(afterEco.antaresDestroyed()).isTrue();
        assertThat(afterEco.mainComputer().rows()).noneMatch(r -> r.bodyId().startsWith("antares."));
    }

    private static String advanceToMorgrulAttackNotice(PlaySession session) {
        for (int hour = 0; hour < 6; hour++) {
            assertThat(session.gateway()
                            .submit(CommandEnvelope.of(
                                    session.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED)))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            CommandOutcome adv = session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.AdvanceOpportunity(Phase.WAITING)));
            assertThat(adv.status()).isEqualTo(CommandStatus.APPLIED);
            CampaignView.Active active = (CampaignView.Active) adv.projection().campaign();
            if (active.pendingNotice() instanceof PendingNoticeView.CampaignAlert alert
                    && "FOREIGN_ATTACK".equals(alert.kind())) {
                return alert.noticeId();
            }
            if (!(active.pendingNotice() instanceof PendingNoticeView.None)) {
                throw new AssertionError("Unexpected pending notice: " + active.pendingNotice());
            }
        }
        throw new AssertionError("Expected FOREIGN_ATTACK alert within 6 hours");
    }

    private static NewGameSeed seedMorgrulGroundControl() throws IOException {
        String raw;
        try (InputStream in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            assertThat(in).isNotNull();
            raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        // Reuse standard seed patching, stocking 4 troopers + weapons on New Earth forces for ground testing.
        String patched = raw.replaceFirst(
                "(\"faction\": \"morgrul\",\\s*\"mission\": \"assault\",\\s*\"activity\": \"stationed\",\\s*\"nextMission\": )\"none\"(,[^\\}]*\"timer\": )0(,[^\\}]*\"units\": \\{[^\\}]*\\},\\s*\"location\": )\"mirach\\.p3\"",
                "$1\"assault\"$22$3\"amnesty.p5\"");
        String homeTarget = """
                          "body": "amnesty.p5",
                          "name": "New Earth forces",
                          "units": {
                            "hunter": 0,
                """;
        String homeReplacement = """
                          "body": "amnesty.p5",
                          "name": "New Earth forces",
                          "units": {
                            "hunter": 20,
                """;
        String weaponTarget = """
                          "name": "New Earth forces",
                          "units": {
                            "hunter": 20,
                            "starfighter": 0,
                            "destroyer": 0,
                            "cruiser": 0,
                            "trooper": 0,
                            "battle-tank": 0,
                            "aircraft": 0,
                            "missile-launcher": 0
                          },
                          "weapons": {
                            "hunter": [0, 0, 0, 0],
                            "starfighter": [0, 0, 0, 0],
                            "destroyer": [0, 0, 0, 0],
                            "cruiser": [0, 0, 0, 0],
                            "trooper": [0, 0, 0, 0],
                """;
        String weaponReplacement = """
                          "name": "New Earth forces",
                          "units": {
                            "hunter": 20,
                            "starfighter": 0,
                            "destroyer": 0,
                            "cruiser": 0,
                            "trooper": 4,
                            "battle-tank": 0,
                            "aircraft": 0,
                            "missile-launcher": 0
                          },
                          "weapons": {
                            "hunter": [40, 0, 0, 0],
                            "starfighter": [0, 0, 0, 0],
                            "destroyer": [0, 0, 0, 0],
                            "cruiser": [0, 0, 0, 0],
                            "trooper": [4, 4, 4, 0],
                """;
        String withUnits = patched.replace(homeTarget, homeReplacement);
        assertThat(withUnits).contains(weaponTarget);
        String withDefenders = withUnits.replace(weaponTarget, weaponReplacement);
        String morgrulRelTarget = """
                          "id": "morgrul",
                          "currentHome": "mirach.p3",
                          "alive": true,
                          "relation": "uncontacted",
                """;
        String morgrulRelReplacement = """
                          "id": "morgrul",
                          "currentHome": "mirach.p3",
                          "alive": true,
                          "relation": "hostile",
                """;
        assertThat(withDefenders).contains(morgrulRelTarget);
        return NewGameSeedLoader.decode(
                withDefenders.replace(morgrulRelTarget, morgrulRelReplacement).getBytes(StandardCharsets.UTF_8),
                CATALOGUE);
    }

    private static NewGameSeed seedMorgrulAttackControl() throws IOException {
        String raw;
        try (InputStream in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            assertThat(in).isNotNull();
            raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        String patched = raw.replaceFirst(
                "(\"faction\": \"morgrul\",\\s*\"mission\": \"assault\",\\s*\"activity\": \"stationed\",\\s*\"nextMission\": )\"none\"(,[^\\}]*\"timer\": )0(,[^\\}]*\"units\": \\{[^\\}]*\\},\\s*\"location\": )\"mirach\\.p3\"",
                "$1\"assault\"$22$3\"amnesty.p5\"");
        assertThat(patched).isNotEqualTo(raw);
        String homeTarget = """
                          "body": "amnesty.p5",
                          "name": "New Earth forces",
                          "units": {
                            "hunter": 0,
                """;
        String homeReplacement = """
                          "body": "amnesty.p5",
                          "name": "New Earth forces",
                          "units": {
                            "hunter": 20,
                """;
        assertThat(patched).contains(homeTarget);
        String withUnits = patched.replace(homeTarget, homeReplacement);
        String weaponTarget = """
                          "name": "New Earth forces",
                          "units": {
                            "hunter": 20,
                            "starfighter": 0,
                            "destroyer": 0,
                            "cruiser": 0,
                            "trooper": 0,
                            "battle-tank": 0,
                            "aircraft": 0,
                            "missile-launcher": 0
                          },
                          "weapons": {
                            "hunter": [0, 0, 0, 0],
                """;
        String weaponReplacement = """
                          "name": "New Earth forces",
                          "units": {
                            "hunter": 20,
                            "starfighter": 0,
                            "destroyer": 0,
                            "cruiser": 0,
                            "trooper": 0,
                            "battle-tank": 0,
                            "aircraft": 0,
                            "missile-launcher": 0
                          },
                          "weapons": {
                            "hunter": [40, 0, 0, 0],
                """;
        assertThat(withUnits).contains(weaponTarget);
        String withDefenders = withUnits.replace(weaponTarget, weaponReplacement);
        String morgrulRelTarget = """
                          "id": "morgrul",
                          "currentHome": "mirach.p3",
                          "alive": true,
                          "relation": "uncontacted",
                """;
        String morgrulRelReplacement = """
                          "id": "morgrul",
                          "currentHome": "mirach.p3",
                          "alive": true,
                          "relation": "hostile",
                """;
        assertThat(withDefenders).contains(morgrulRelTarget);
        String hostile = withDefenders.replace(morgrulRelTarget, morgrulRelReplacement);
        return NewGameSeedLoader.decode(hostile.getBytes(StandardCharsets.UTF_8), CATALOGUE);
    }

    private static NewGameSeed seedWithHomeOres100() throws IOException {
        String raw;
        try (InputStream in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            assertThat(in).isNotNull();
            raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        String zeroBlock = "\"homeOres\": {\n"
                + "        \"detoxin\": 0,\n"
                + "        \"energon\": 0,\n"
                + "        \"kremir\": 0,\n"
                + "        \"lepitium\": 0,\n"
                + "        \"raenium\": 0,\n"
                + "        \"texon\": 0";
        String stockedBlock = "\"homeOres\": {\n"
                + "        \"detoxin\": 100,\n"
                + "        \"energon\": 100,\n"
                + "        \"kremir\": 100,\n"
                + "        \"lepitium\": 100,\n"
                + "        \"raenium\": 10,\n"
                + "        \"texon\": 10";
        assertThat(raw).contains(zeroBlock);
        return NewGameSeedLoader.decode(
                raw.replace(zeroBlock, stockedBlock).getBytes(StandardCharsets.UTF_8), CATALOGUE);
    }

    @SuppressWarnings("unchecked")
    private static void advanceToEarthVictoryViaSavedFixture(PlaySession session, InMemorySaveStorage storage) {
        if (session.projection().activeScreen() == NavigationScreen.ALIEN_SCENE) {
            applyCommand(session, new GameCommand.DismissAlienScene());
        } else if (session.projection().activeScreen() != NavigationScreen.COMMAND_ROOM) {
            applyCommand(session, new GameCommand.ReturnToCommandRoom());
        }
        applyCommand(session, new GameCommand.OpenCampaignDisk());
        applyCommand(session, new GameCommand.RequestSave(1, "victory-dto-seed"));
        var slot1 = new SaveSlot.ManualSlot(1);
        var loadRes = storage.read(slot1, CATALOGUE);
        assertThat(loadRes).isInstanceOf(SaveStorage.LoadResult.Loaded.class);
        CampaignSnapshot base = ((SaveStorage.LoadResult.Loaded) loadRes).snapshot();
        CampaignSnapshot updatedSnap =
                CampaignSnapshotFixture.mutate(base, HeadlessCommandRunnerTest::patchSnapshotForEarthLiberation);
        byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, updatedSnap);
        storage.write(
                slot1,
                SaveKind.MANUAL,
                NativeSaveCodec.decode(encoded, CATALOGUE).snapshot());
        applyCommand(session, new GameCommand.OpenCampaignDisk());
        applyCommand(session, new GameCommand.LoadSave(slot1));

        applyCommand(session, new GameCommand.OpenStarMap());
        applyCommand(session, new GameCommand.InitiateGroundAssault("1", "sun.p3"));
        for (int i = 0; i < 64 && session.projection().activeScreen() == NavigationScreen.SPACE_COMBAT; i++) {
            applyCommand(session, new GameCommand.StepSpaceCombat(50));
        }
        var spRes = ((CampaignView.Active) session.projection().campaign())
                .economy()
                .spaceCombat()
                .result();
        assertThat(spRes.playerWon()).isTrue();
        applyCommand(session, new GameCommand.EndSpaceBattle(spRes.battleId(), spRes.resultId()));
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.GROUND_ASSIGNMENT);

        applyCommand(session, new GameCommand.StartGroundBattle());
        for (int i = 0; i < 64 && session.projection().activeScreen() == NavigationScreen.GROUND_COMBAT; i++) {
            applyCommand(session, new GameCommand.StepGroundCombat(50));
        }
        var grRes = ((CampaignView.Active) session.projection().campaign())
                .economy()
                .groundCombat()
                .result();
        assertThat(grRes.playerWon()).isTrue();
        applyCommand(session, new GameCommand.EndGroundBattle(grRes.battleId(), grRes.resultId()));
        PendingNoticeView notice = ((CampaignView.Active) session.projection().campaign()).pendingNotice();
        assertThat(notice).isInstanceOfSatisfying(PendingNoticeView.CampaignAlert.class, alert -> {
            assertThat(alert.kind()).isEqualTo("FACTION_ELIMINATED");
            assertThat(alert.factionId()).isEqualTo("earthling");
            assertThat(alert.targetId()).isEqualTo("sun.p3");
        });
        String noticeId = ((PendingNoticeView.CampaignAlert) notice).noticeId();
        applyCommand(session, new GameCommand.AcknowledgeNotice(noticeId));
    }

    private static void patchSnapshotForEarthLiberation(CampaignSnapshotFixture fx) {
        fx.credits(900_000L)
                .storyGrade(6)
                .editStoryClocks(sc -> sc.toBuilder()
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
                        .build())
                .eliminateFactionsExcept(Set.of("eran", "undorling", "syonian", "earthling"))
                .setFactionRelation("eran", "", true, FactionRelation.ALLIED)
                .setFactionRelation("undorling", "lyrae.p3", true, FactionRelation.ALLIED)
                .setFactionRelation("syonian", "rigel.p2", true, FactionRelation.ALLIED)
                .setFactionRelation("earthling", "sun.p3", true, FactionRelation.HOSTILE)
                .removeHoldingsInSystem("antares")
                .clearColoniesInSystem("antares")
                .removeDeploymentsInSystem("antares")
                .removeForeignForcesInSystem("antares")
                .removeForeignForcesForFaction("earthling")
                .removeGarrisonsInSystem("antares")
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
                .markBodyKnown("amnesty.p5", 100)
                .markBodyKnown("sun.p3", 50)
                .markInventionsDone(List.of(
                        "hyperspace-drive",
                        "hunter",
                        "destroyer",
                        "cruiser",
                        "trooper",
                        "battle-tank",
                        "plasma-gun",
                        "missile-launcher"))
                .appointRole(StaffRole.PILOT, "julie-anne-roxford", 40)
                .appointRole(StaffRole.FIGHTER, "mach", 40);
    }

    @Test
    @DisplayName(
            "Headless DTO adapters preserve canonical lowercase/integer/uppercase wire values for fleet, route, main-computer, and space-encounter enums")
    void serialisesTypedFleetAndSpaceDtosWithCanonicalWireValues() {
        var zeroOres = new CampaignResources(0, 0, 0, 0, 0, 0, 0, 0);
        var route = new TradeRouteAssignment.Active(
                List.of("amnesty.p5", "amnesty.p5.m1"), 1, 1, TradeRoutePhase.DOCKED, 3, true);
        var fleet = new PlayerFleetView(
                "1",
                "Trader One",
                FleetKind.TRADE,
                FleetStatus.HYPERSPACE_JUMP,
                "amnesty.p5.m1",
                "amnesty",
                false,
                true,
                10,
                5,
                12,
                27,
                List.of(),
                zeroOres,
                List.of(),
                1_000L,
                0L,
                true,
                false,
                route);
        var roster = new FleetRosterView(
                true,
                List.of(true, true, false, false),
                FleetListMode.LOCAL,
                "1",
                "p1",
                List.of(fleet),
                new NewFleetEditorView.Open("Escort", FleetKind.CARRIER),
                new DestinationPickerView.Open(
                        "1", NavigationScreen.GROUP_COMPOSITION, DestinationPickerMode.TRADE_ROUTE),
                false);

        HeadlessFleetSerialiser.FleetRosterDto rosterDto = HeadlessFleetSerialiser.toFleetRosterDto(roster);
        assertThat(rosterDto.activeListMode()).isEqualTo(FleetListMode.LOCAL);
        assertThat(rosterDto.newFleetEditor().kind()).isEqualTo(FleetKind.CARRIER);
        assertThat(rosterDto.destinationPicker().returnScreen()).isEqualTo("GROUP_COMPOSITION");
        assertThat(rosterDto.destinationPicker().mode()).isEqualTo(DestinationPickerMode.TRADE_ROUTE);
        assertThat(rosterDto.playerFleets()).singleElement().satisfies(pf -> {
            assertThat(pf.kind()).isEqualTo(FleetKind.TRADE);
            assertThat(pf.kindNumber()).isEqualTo(2);
            assertThat(pf.status()).isEqualTo(FleetStatus.HYPERSPACE_JUMP);
            assertThat(pf.statusCode()).isEqualTo(5);
            assertThat(pf.tradeRoute().phase()).isEqualTo("DOCKED");
        });
        assertThat(HeadlessWireSchema.PROJECTION_BINDER.writeCompactJson(rosterDto))
                .contains("\"activeListMode\":\"local\"")
                .contains("\"newFleetEditor\":{\"name\":\"Escort\",\"kind\":\"carrier\"}")
                .contains("\"mode\":\"trade-route\"")
                .contains("\"kind\":\"trade\"")
                .contains("\"status\":\"hyperspace-jump\"");

        assertThat(HeadlessColonyEconomySerialiser.toMainComputerDto(
                                new MainComputerView(MainComputerMode.OWNED, List.of()))
                        .mode())
                .isEqualTo(MainComputerMode.OWNED);
        assertThat(HeadlessColonyEconomySerialiser.toMainComputerDto(
                                new MainComputerView(MainComputerMode.USEFUL, List.of()))
                        .mode())
                .isEqualTo(MainComputerMode.USEFUL);
        assertThat(HeadlessColonyEconomySerialiser.toMainComputerDto(
                                new MainComputerView(MainComputerMode.ALIEN, List.of()))
                        .mode())
                .isEqualTo(MainComputerMode.ALIEN);

        var encounter = new PendingSpaceEncounterView(
                true,
                42L,
                3,
                "amnesty.p5",
                "amnesty.p5",
                "morgrul",
                new LocalisedText.Plain("Morgrul"),
                1,
                false,
                false,
                2,
                2,
                2,
                2,
                2,
                List.of(
                        new SpaceEncounterGroupView(
                                BattleSide.ATTACKER,
                                SpaceEncounterSourceKind.FOREIGN_FORCE,
                                "morgrul#1",
                                UnitClass.HUNTER,
                                2,
                                10,
                                100,
                                false),
                        new SpaceEncounterGroupView(
                                BattleSide.DEFENDER,
                                SpaceEncounterSourceKind.PLAYER_LOCAL_FORCE,
                                "amnesty.p5",
                                UnitClass.CRUISER,
                                1,
                                50,
                                800,
                                true)),
                List.of(
                        new SpaceCombatShipView(1, BattleSide.ATTACKER, SpaceUnitType.HUNTER, 10, 20, true, 0),
                        new SpaceCombatShipView(2, BattleSide.ATTACKER, SpaceUnitType.STARFIGHTER, 15, 25, true, 0),
                        new SpaceCombatShipView(3, BattleSide.DEFENDER, SpaceUnitType.DESTROYER, 30, 40, true, 0),
                        new SpaceCombatShipView(4, BattleSide.DEFENDER, SpaceUnitType.CRUISER, 50, 60, false, 2)));
        HeadlessCombatSerialiser.PendingSpaceEncounterDto encounterDto =
                HeadlessCombatSerialiser.toPendingSpaceEncounterDto(encounter);
        assertThat(encounterDto.groups())
                .extracting(
                        HeadlessCombatSerialiser.SpaceEncounterGroupDto::side,
                        HeadlessCombatSerialiser.SpaceEncounterGroupDto::sourceKind,
                        HeadlessCombatSerialiser.SpaceEncounterGroupDto::unitClassId)
                .containsExactly(
                        tuple("ATTACKER", "FOREIGN_FORCE", "hunter"),
                        tuple("DEFENDER", "PLAYER_LOCAL_FORCE", "cruiser"));
        assertThat(encounterDto.ships())
                .extracting(
                        HeadlessCombatSerialiser.SpaceCombatShipDto::side,
                        HeadlessCombatSerialiser.SpaceCombatShipDto::spaceClassOrdinal)
                .containsExactly(
                        tuple("ATTACKER", 1), tuple("ATTACKER", 2), tuple("DEFENDER", 3), tuple("DEFENDER", 4));
    }

    @Test
    @DisplayName(
            "Headless DTO adapters preserve exact lowercase wireKey and UPPERCASE name casing for personnel, space-local, research, episode, diplomacy, interaction, and notice enums")
    void serialisesTypedCampaignVocabularyDtosWithExactWireCasing() {
        var personnelDto = HeadlessPersonnelAndDiplomacySerialiser.toPersonnelDto(new PersonnelView(
                Map.of(StaffRole.PILOT, "bruce-jordan", StaffRole.DEVELOPER, "julie"),
                Map.of(StaffRole.PILOT, 12),
                Map.of(),
                List.of(new CourseSlotView(StaffRole.BUILDER, 8, 0)),
                new ActiveCourseQuoteView.Quoted(StaffRole.DEVELOPER, 2, 5_000L),
                List.of(new CandidateView("bruce-jordan", StaffRole.PILOT, 1, 4_500, 10, 30, true, false)),
                0));
        assertThat(personnelDto.appointments())
                .containsEntry(StaffRole.PILOT, "bruce-jordan")
                .containsEntry(StaffRole.DEVELOPER, "julie");
        assertThat(personnelDto.experience()).containsEntry(StaffRole.PILOT, 12);
        assertThat(HeadlessWireSchema.PROJECTION_BINDER.writeCompactJson(personnelDto))
                .contains("\"appointments\":{\"pilot\":\"bruce-jordan\",\"developer\":\"julie\"}")
                .contains("\"experience\":{\"pilot\":12}");
        assertThat(personnelDto.courses())
                .singleElement()
                .extracting(HeadlessPersonnelAndDiplomacySerialiser.CourseSlotDto::role)
                .isEqualTo("BUILDER");
        assertThat(personnelDto.activeQuote().role()).isEqualTo("DEVELOPER");
        assertThat(personnelDto.candidates())
                .singleElement()
                .extracting(HeadlessPersonnelAndDiplomacySerialiser.CandidateDto::role)
                .isEqualTo("PILOT");

        var spaceLocalDto = HeadlessPersonnelAndDiplomacySerialiser.toSpaceLocalDto(new SpaceLocalView(
                Map.of(LocalActor.ERAN, 1, LocalActor.BOUNTY_HUNTER, 2),
                List.of(
                        new LocalJobView.EranMission(10, EranMissionTarget.UNDORLING),
                        new LocalJobView.BountyHunt(24),
                        new LocalJobView.PirateDeal(36, 4, true),
                        new LocalJobView.SpyAssignment(48, 12, SpyReportKind.WEAPONS)),
                new PendingOfferView.Active(LocalActor.SPY, 1, List.of(1), false, 0, 0, 0, 0, 1_000L, 0, 0),
                UnmodifiableEnumSet.empty(SpaceLocalFlag.class)));
        assertThat(spaceLocalDto.availability()).containsEntry("ERAN", 1).containsEntry("BOUNTY_HUNTER", 2);
        assertThat(spaceLocalDto.activeJobs())
                .containsExactly(
                        new HeadlessPersonnelAndDiplomacySerialiser.EranMissionJobDto(
                                "eran-mission", "ERAN", 10, EranMissionTarget.UNDORLING),
                        new HeadlessPersonnelAndDiplomacySerialiser.BountyHuntJobDto(
                                "bounty-hunt", "BOUNTY_HUNTER", 24),
                        new HeadlessPersonnelAndDiplomacySerialiser.PirateDealJobDto(
                                "pirate-deal", "PIRATE", 36, 4, true),
                        new HeadlessPersonnelAndDiplomacySerialiser.SpyAssignmentJobDto(
                                "spy-assignment", "SPY", 48, 12, SpyReportKind.WEAPONS));
        assertThat(HeadlessWireSchema.PROJECTION_BINDER.writeCompactJson(spaceLocalDto))
                .contains("\"target\":\"undorling\"")
                .contains("\"reportKind\":\"weapons\"");
        assertThat(spaceLocalDto.pendingOffer().actor()).isEqualTo("SPY");

        var researchDto = HeadlessColonyEconomySerialiser.toResearchDto(new ResearchView(
                "satellite",
                0,
                true,
                true,
                false,
                0,
                9,
                List.of(new ResearchProjectView("satellite", ResearchKnowledge.FOR_ANALYSIS, 10, 50, 0))));
        assertThat(researchDto.projects())
                .singleElement()
                .extracting(HeadlessColonyEconomySerialiser.ResearchProjectDto::knowledge)
                .isEqualTo("FOR_ANALYSIS");

        assertThat(HeadlessColonyEconomySerialiser.toEpisodeDto(new EpisodeView(CivilCondition.LOW_MORALE, 2, 1))
                        .condition())
                .isEqualTo("LOW_MORALE");
        assertThat(HeadlessPersonnelAndDiplomacySerialiser.toContactedFactionDto(new ContactedFactionView(
                                "kall",
                                new LocalisedText.Plain("Kall"),
                                FactionRelation.NEUTRAL,
                                true,
                                IntelligenceReportLevel.MILITARY))
                        .intelligenceReportLevel())
                .isEqualTo("MILITARY");
        assertThat(HeadlessPersonnelAndDiplomacySerialiser.toInteractionViewDto(
                                new ActiveInteractionView.Advisor(StaffRole.FIGHTER, 2, false, 0))
                        .role())
                .isEqualTo(StaffRole.FIGHTER);
        assertThat(HeadlessWireSchema.PROJECTION_BINDER.writeCompactJson(
                        HeadlessPersonnelAndDiplomacySerialiser.toInteractionViewDto(
                                new ActiveInteractionView.Advisor(StaffRole.FIGHTER, 2, false, 0))))
                .contains("\"role\":\"fighter\"");
        assertThat(HeadlessPendingNoticeSerialiser.toPendingNoticeDto(
                                new PendingNoticeView.CourseCompleted("n1", StaffRole.PILOT))
                        .role())
                .isEqualTo("PILOT");
        assertThat(HeadlessPendingNoticeSerialiser.toPendingNoticeDto(new PendingNoticeView.DiscoveryPrompt(
                                "n2", "amnesty.p7", DiscoveryRoute.MENTAL_RADAR, "Jade"))
                        .route())
                .isEqualTo("mental-radar");
    }

    @Test
    @DisplayName(
            "Headless DTO adapters serialise UnitClass, OreKind, and ResearchDiscipline map and set keys using canonical slug keys")
    void serialisesTaxonomyEnumKeysInWireDtos() {
        var forceDto = HeadlessFleetSerialiser.toLocalForceDto(new LocalForceView(
                "lf-1",
                "amnesty.p5",
                "Home",
                10,
                Map.of(UnitClass.HUNTER, 2, UnitClass.TROOPER, 5),
                Map.of(UnitClass.TROOPER, List.of(2, 0, 0, 0)),
                LocalForceView.ZERO_ITEMS));
        assertThat(forceDto.units()).containsEntry(UnitClass.HUNTER, 2).containsEntry(UnitClass.TROOPER, 5);
        assertThat(forceDto.weapons()).containsEntry(UnitClass.TROOPER, List.of(2, 0, 0, 0));
        assertThat(HeadlessWireSchema.PROJECTION_BINDER.writeCompactJson(forceDto))
                .contains("\"hunter\":2")
                .contains("\"trooper\":5")
                .contains("\"weapons\":{\"trooper\":[2,0,0,0]}");

        var bodyDto = HeadlessColonyEconomySerialiser.toBodyEconomyDto(new BodyEconomyView(
                "amnesty.p5",
                true,
                true,
                0,
                1000,
                0,
                0,
                1,
                10,
                50.0,
                50,
                1000,
                1000,
                1000,
                false,
                false,
                false,
                false,
                false,
                false,
                false,
                ColonyHazardState.NONE,
                0,
                List.of(),
                10,
                0,
                0,
                new CampaignResources(0, 0, 0, 0, 0, 0, 0, 0),
                10_000L,
                true,
                Set.of(OreKind.ENERGON, OreKind.DETOXIN),
                false,
                1,
                new LocalisedText.Plain("Player"),
                false,
                false,
                false,
                1,
                false,
                Map.of(UnitClass.CRUISER, 3, UnitClass.MISSILE_LAUNCHER, 4),
                SatelliteState.NONE,
                0,
                false,
                false));
        assertThat(bodyDto.storageFullOres()).containsExactly(OreKind.DETOXIN, OreKind.ENERGON);
        assertThat(bodyDto.visibleAlienGarrison())
                .containsEntry(UnitClass.CRUISER, 3)
                .containsEntry(UnitClass.MISSILE_LAUNCHER, 4);
        assertThat(HeadlessWireSchema.PROJECTION_BINDER.writeCompactJson(bodyDto))
                .contains("\"storageFullOres\":[\"detoxin\",\"energon\"]")
                .contains("\"cruiser\":3")
                .contains("\"missile-launcher\":4");

        var personnelDto = HeadlessPersonnelAndDiplomacySerialiser.toPersonnelDto(new PersonnelView(
                Map.of(),
                Map.of(),
                Map.of(
                        ResearchDiscipline.MATHEMATICS, 3,
                        ResearchDiscipline.ARTIFICIAL_INTELLIGENCE, 2),
                List.of(),
                new ActiveCourseQuoteView.None(),
                List.of(),
                0));
        assertThat(personnelDto.developerSkills())
                .containsEntry(ResearchDiscipline.MATHEMATICS, 3)
                .containsEntry(ResearchDiscipline.ARTIFICIAL_INTELLIGENCE, 2);
        assertThat(HeadlessWireSchema.PROJECTION_BINDER.writeCompactJson(personnelDto))
                .contains("\"mathematics\":3")
                .contains("\"artificialIntelligence\":2");
    }

    @Test
    @DisplayName(
            "Headless ground encounter DTO preserves boolean attackerSide and integer direction codes from BattleSide and CardinalDirection")
    void serialisesGroundCombatSideAndDirectionWireValues() {
        var encounter = new PendingGroundEncounterView(
                true,
                7L,
                "mirach.p3",
                "mirach.p3",
                "morgrul",
                new LocalisedText.Plain("Morgrul"),
                true,
                false,
                1,
                1,
                true,
                List.of(
                        new GroundUnitView(
                                BattleSide.ATTACKER,
                                1,
                                GroundUnitType.TROOPER,
                                4,
                                100,
                                2,
                                4,
                                CardinalDirection.EAST,
                                0,
                                GroundUnitMode.HOLD,
                                0,
                                0,
                                0,
                                0,
                                0,
                                GroundCombatEffect.HIT,
                                0,
                                0,
                                false,
                                8),
                        new GroundUnitView(
                                BattleSide.DEFENDER,
                                1,
                                GroundUnitType.BATTLE_TANK,
                                2,
                                100,
                                12,
                                4,
                                CardinalDirection.NORTH,
                                0,
                                GroundUnitMode.ATTACK,
                                0,
                                0,
                                1,
                                0,
                                0,
                                GroundCombatEffect.NONE,
                                0,
                                0,
                                false,
                                26)),
                List.of(
                        new GroundBaseView(BattleSide.ATTACKER, 21, 0, 4, false),
                        new GroundBaseView(BattleSide.DEFENDER, 21, 14, 4, true)),
                List.of(new GroundProjectileView(
                        BattleSide.DEFENDER, 10, 20, 30, 40, 2, 8, ProjectileHeading.SOUTH_SOUTHWEST, 12)),
                List.of(0, 0, 0, 0));

        HeadlessCombatSerialiser.PendingGroundEncounterDto dto =
                HeadlessCombatSerialiser.toPendingGroundEncounterDto(encounter);
        assertThat(dto.units())
                .extracting(
                        HeadlessCombatSerialiser.GroundUnitDto::attackerSide,
                        HeadlessCombatSerialiser.GroundUnitDto::direction,
                        HeadlessCombatSerialiser.GroundUnitDto::effect)
                .containsExactly(tuple(true, 3, 8), tuple(false, 2, 0));
        assertThat(dto.bases())
                .extracting(
                        HeadlessCombatSerialiser.GroundBaseDto::attackerSide,
                        HeadlessCombatSerialiser.GroundBaseDto::slotIndex)
                .containsExactly(tuple(true, 21), tuple(false, 21));
        assertThat(dto.projectiles())
                .extracting(
                        HeadlessCombatSerialiser.GroundProjectileDto::attackerSide,
                        HeadlessCombatSerialiser.GroundProjectileDto::sprite,
                        HeadlessCombatSerialiser.GroundProjectileDto::damage)
                .containsExactly(tuple(false, 1, 12));
    }

    @Test
    @DisplayName(
            "Headless runner enforces COMMAND_RESPONSE.maxBytes UTF-8 ceiling at exact and oversized boundaries for ASCII and multi-byte text")
    void enforcesCommandResponseByteBudgetAtExactAndOversizedBoundaries() throws IOException {
        int maxBytes = JsonBudget.COMMAND_RESPONSE.maxBytes();
        var baselineSession = PlaySession.forSyntheticTesting(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                ImprovementSelections.allOff(),
                0L,
                SaveStorage.unavailable());
        baselineSession.latchSessionFault("x");
        var baselineOut = new StringWriter();
        assertThat(HeadlessCommandRunner.run(
                        new BufferedReader(new StringReader("{\"command\":\"inspect\"}\n")),
                        new PrintWriter(baselineOut),
                        baselineSession))
                .isZero();
        String baselineLine = baselineOut.toString().stripTrailing();
        int overhead = baselineLine.getBytes(StandardCharsets.UTF_8).length - 1;
        int remaining = maxBytes - overhead;

        // Exact ASCII boundary succeeds.
        var exactAsciiSession = PlaySession.forSyntheticTesting(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                ImprovementSelections.allOff(),
                0L,
                SaveStorage.unavailable());
        exactAsciiSession.latchSessionFault("x".repeat(remaining));
        var exactAsciiOut = new StringWriter();
        assertThat(HeadlessCommandRunner.run(
                        new BufferedReader(new StringReader("{\"command\":\"inspect\"}\n")),
                        new PrintWriter(exactAsciiOut),
                        exactAsciiSession))
                .isZero();
        String exactAsciiLine = exactAsciiOut.toString().stripTrailing();
        assertThat(exactAsciiLine.getBytes(StandardCharsets.UTF_8)).hasSize(maxBytes);
        assertThat(exactAsciiLine).startsWith("{").endsWith("}").contains("SESSION_FAULTED");

        // Oversized ASCII boundary (+1 byte) fails before emitting anything.
        var overAsciiSession = PlaySession.forSyntheticTesting(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                ImprovementSelections.allOff(),
                0L,
                SaveStorage.unavailable());
        overAsciiSession.latchSessionFault("x".repeat(remaining + 1));
        var overAsciiOut = new StringWriter();
        assertThatThrownBy(() -> HeadlessCommandRunner.run(
                        new BufferedReader(new StringReader("{\"command\":\"inspect\"}\n")),
                        new PrintWriter(overAsciiOut),
                        overAsciiSession))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining(String.valueOf(maxBytes + 1))
                .hasMessageContaining(String.valueOf(maxBytes));
        assertThat(overAsciiOut.toString()).isEmpty();

        // Exact 3-byte UTF-8 boundary succeeds even though char length is below maxBytes.
        String exactUtf8Detail = "€".repeat(remaining / 3) + "x".repeat(remaining % 3);
        var exactUtf8Session = PlaySession.forSyntheticTesting(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                ImprovementSelections.allOff(),
                0L,
                SaveStorage.unavailable());
        exactUtf8Session.latchSessionFault(exactUtf8Detail);
        var exactUtf8Out = new StringWriter();
        assertThat(HeadlessCommandRunner.run(
                        new BufferedReader(new StringReader("{\"command\":\"inspect\"}\n")),
                        new PrintWriter(exactUtf8Out),
                        exactUtf8Session))
                .isZero();
        String exactUtf8Line = exactUtf8Out.toString().stripTrailing();
        assertThat(exactUtf8Line.getBytes(StandardCharsets.UTF_8)).hasSize(maxBytes);
        assertThat(exactUtf8Line.length()).isLessThan(maxBytes);

        // Oversized 3-byte UTF-8 boundary (+1 byte) fails even though char length is far below maxBytes.
        String overUtf8Detail = "€".repeat((remaining + 1) / 3) + "x".repeat((remaining + 1) % 3);
        var overUtf8Session = PlaySession.forSyntheticTesting(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                ImprovementSelections.allOff(),
                0L,
                SaveStorage.unavailable());
        overUtf8Session.latchSessionFault(overUtf8Detail);
        var overUtf8Out = new StringWriter();
        assertThat(overUtf8Detail.length() + overhead).isLessThan(maxBytes);
        assertThatThrownBy(() -> HeadlessCommandRunner.run(
                        new BufferedReader(new StringReader("{\"command\":\"inspect\"}\n")),
                        new PrintWriter(overUtf8Out),
                        overUtf8Session))
                .isInstanceOf(StrictJsonException.class)
                .hasMessageContaining(String.valueOf(maxBytes + 1))
                .hasMessageContaining(String.valueOf(maxBytes));
        assertThat(overUtf8Out.toString()).isEmpty();
    }

    @Test
    @DisplayName(
            "Headless attemptEntryDiskLoad alias preserves closed-schema validation, slot bounds 1..12, and LoadSave delegation")
    void attemptEntryDiskLoadAliasValidatesSlotBoundsAndDelegatesToLoadSave() throws IOException {
        var session = PlaySession.forSyntheticTesting(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                ImprovementSelections.allOff(),
                0L,
                SaveStorage.unavailable());
        var responses = runLines(session, """
                {"command":"attemptEntryDiskLoad"}
                {"command":"attemptEntryDiskLoad","slot":null}
                {"command":"attemptEntryDiskLoad","slot":1.0}
                {"command":"attemptEntryDiskLoad","slot":"1"}
                {"command":"attemptEntryDiskLoad","slot":1,"slotKind":"manual"}
                {"command":"attemptEntryDiskLoad","slot":0}
                {"command":"attemptEntryDiskLoad","slot":-1}
                {"command":"attemptEntryDiskLoad","slot":13}
                {"command":"attemptEntryDiskLoad","slot":99}
                {"command":"openNewGameSetup"}
                {"command":"attemptEntryDiskLoad","slot":1}
                {"command":"returnToEntryMenu"}
                {"command":"openEntryDisk"}
                {"command":"attemptEntryDiskLoad","slot":1}
                """);
        assertThat(responses).hasSize(14);
        assertThat(responses.get(0).requireString("status")).isEqualTo("REJECTED");
        assertThat(responses.get(0).requireString("reason")).isEqualTo("INVALID_TARGET");
        assertThat(responses.get(0).requireString("detail")).contains("attemptEntryDiskLoad requires integer 'slot'");
        for (int i = 1; i <= 4; i++) {
            assertThat(responses.get(i).requireString("status")).isEqualTo("REJECTED");
            assertThat(responses.get(i).requireString("reason")).isEqualTo("INVALID_TARGET");
        }

        List<Integer> badSlots = List.of(0, -1, 13, 99);
        for (int i = 0; i < badSlots.size(); i++) {
            ParsedJsonObject response = responses.get(5 + i);
            assertThat(response.requireString("status")).isEqualTo("REJECTED");
            assertThat(response.requireString("reason")).isEqualTo("INVALID_TARGET");
            assertThat(response.requireString("detail"))
                    .contains("Manual save slot must be in 1..12, got " + badSlots.get(i));
        }

        assertThat(responses.get(9).requireString("status")).isEqualTo("APPLIED");
        assertThat(responses.get(10).requireString("status")).isEqualTo("REJECTED");
        assertThat(responses.get(10).requireString("reason")).isEqualTo("WRONG_PHASE");
        assertThat(responses.get(12).requireString("status")).isEqualTo("APPLIED");
        assertThat(responses.get(13).requireString("status")).isEqualTo("REJECTED");
        assertThat(responses.get(13).requireString("reason")).isEqualTo("LOAD_FAILED");

        // Faulted session still admits valid manual slots for LoadSave recovery (returning LOAD_FAILED when absent)
        // and rejects out-of-range slots without clearing the fault.
        session.latchSessionFault("Simulated fault for alias check");
        var faultResponses = runLines(session, """
                {"command":"attemptEntryDiskLoad","slot":99}
                {"command":"attemptEntryDiskLoad","slot":1}
                """);
        assertThat(faultResponses).hasSize(2);
        assertThat(faultResponses.get(0).requireString("status")).isEqualTo("REJECTED");
        assertThat(faultResponses.get(0).requireString("reason")).isEqualTo("INVALID_TARGET");
        assertThat(faultResponses.get(0).requireString("detail")).contains("Manual save slot must be in 1..12, got 99");
        assertThat(faultResponses.get(1).requireString("status")).isEqualTo("REJECTED");
        assertThat(faultResponses.get(1).requireString("reason")).isEqualTo("LOAD_FAILED");
    }

    @Test
    @DisplayName(
            "Headless CLI preserves external JSON wire syntax and rejects invalid tokens with INVALID_TARGET across all typed GameCommand parameter families")
    void preservesCliWireSyntaxAndRejectsInvalidTypedCommandTokens() throws IOException {
        NewGameSeed seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        PlaySession session = PlaySession.forSyntheticTesting(
                CATALOGUE, seed, ImprovementSelections.allOff(), 1234L, new InMemorySaveStorage());

        List<ParsedJsonObject> invalidTokens = runLines(session, """
                {"command":"openNewGameSetup"}
                {"command":"advanceFromNewGameSetup"}
                {"command":"selectHero","hero":"hero-1"}
                {"command":"openAdvisorDialogue","role":"captain"}
                {"command":"openAdvisorDialogue","role":""}
                {"command":"openAdvisorDialogue","role":"   "}
                {"command":"requestCourseQuote","role":"captain","developerCourse":1}
                {"command":"openLocalActor","actor":"ghost"}
                {"command":"openLocalActor","actor":""}
                {"command":"openLocalActor","actor":"   "}
                {"command":"transferCargoOre","fleetId":"1","oreKind":"unobtainium","toPlanet":true,"heldLeft":false}
                {"command":"transferCargoOre","fleetId":"1","oreKind":"","toPlanet":true,"heldLeft":false}
                {"command":"transferCargoOre","fleetId":"1","oreKind":"   ","toPlanet":true,"heldLeft":false}
                {"command":"assignGroundUnitSlot","unitType":-1}
                {"command":"assignGroundUnitSlot","unitType":4}
                {"command":"adjustGroupUnit","fleetId":"1","category":0,"shipSlot":0,"delta":1}
                {"command":"adjustGroupUnit","fleetId":"1","category":5,"shipSlot":0,"delta":1}
                {"command":"adjustGroupAttachment","fleetId":"1","category":0,"shipSlot":0,"weaponSlot":0,"delta":1}
                {"command":"adjustGroupAttachment","fleetId":"1","category":5,"shipSlot":0,"weaponSlot":0,"delta":1}
                """);
        assertThat(invalidTokens).hasSize(19);
        for (int i = 3; i < 19; i++) {
            assertThat(invalidTokens.get(i).requireString("status"))
                    .as("line %d status", i)
                    .isEqualTo("REJECTED");
            assertThat(invalidTokens.get(i).requireString("reason"))
                    .as("line %d reason", i)
                    .isEqualTo("INVALID_TARGET");
        }

        // Valid lowercase, uppercase, trimmed, and wireKey tokens pass dispatcher parsing and reach domain workflow
        // checks.
        List<ParsedJsonObject> validWireTokens = runLines(session, """
                {"command":"openPersonnel"}
                {"command":"hireCandidate","candidateId":"thomas-dempsey"}
                {"command":"returnToCommandRoom"}
                {"command":"openAdvisorDialogue","role":"DEVELOPER"}
                {"command":"returnToCommandRoom"}
                {"command":"openAdvisorDialogue","role":"  developer  "}
                {"command":"returnToCommandRoom"}
                {"command":"requestCourseQuote","role":"developer","developerCourse":1}
                {"command":"cancelCourseQuote"}
                {"command":"openSpaceLocal"}
                {"command":"openLocalActor","actor":"BARTENDER"}
                {"command":"closeLocalDialogue"}
                {"command":"openLocalActor","actor":"  spy-hunter  "}
                {"command":"closeLocalDialogue"}
                {"command":"openLocalActor","actor":"bounty-hunter"}
                {"command":"closeLocalDialogue"}
                {"command":"transferCargoOre","fleetId":"1","oreKind":"DETOXIN","toPlanet":true,"heldLeft":false}
                {"command":"transferCargoOre","fleetId":"1","oreKind":"  detoxin  ","toPlanet":true,"heldLeft":false}
                {"command":"assignGroundUnitSlot","unitType":0}
                {"command":"assignGroundUnitSlot","unitType":3}
                {"command":"adjustGroupUnit","fleetId":"1","category":1,"shipSlot":0,"delta":1}
                {"command":"adjustGroupUnit","fleetId":"1","category":4,"shipSlot":0,"delta":1}
                {"command":"adjustGroupAttachment","fleetId":"1","category":2,"shipSlot":0,"weaponSlot":0,"delta":1}
                """);
        assertThat(validWireTokens.get(3).requireString("status"))
                .as("openAdvisorDialogue DEVELOPER: %s", validWireTokens.get(3).toCanonicalString())
                .isEqualTo("APPLIED");
        assertThat(validWireTokens.get(5).requireString("status"))
                .as(
                        "openAdvisorDialogue trimmed developer: %s",
                        validWireTokens.get(5).toCanonicalString())
                .isEqualTo("APPLIED");
        assertThat(validWireTokens.get(7).requireString("status"))
                .as("requestCourseQuote developer: %s", validWireTokens.get(7).toCanonicalString())
                .isEqualTo("APPLIED");
        assertThat(validWireTokens.get(10).requireString("status"))
                .as("openLocalActor BARTENDER: %s", validWireTokens.get(10).toCanonicalString())
                .isEqualTo("APPLIED");
        assertThat(validWireTokens.get(12).requireString("status"))
                .as(
                        "openLocalActor trimmed spy-hunter: %s",
                        validWireTokens.get(12).toCanonicalString())
                .isEqualTo("APPLIED");
        assertThat(validWireTokens.get(14).requireString("reason"))
                .as("openLocalActor bounty-hunter: %s", validWireTokens.get(14).toCanonicalString())
                .isEqualTo("WRONG_PHASE");
        assertThat(validWireTokens.get(14).requireString("detail")).contains("BOUNTY_HUNTER");
        assertThat(validWireTokens.get(16).requireString("reason"))
                .as("transferCargoOre DETOXIN: %s", validWireTokens.get(16).toCanonicalString())
                .isNotEqualTo("INVALID_TARGET");
        assertThat(validWireTokens.get(17).requireString("reason"))
                .as(
                        "transferCargoOre trimmed detoxin: %s",
                        validWireTokens.get(17).toCanonicalString())
                .isNotEqualTo("INVALID_TARGET");
        for (int idx = 18; idx <= 22; idx++) {
            assertThat(validWireTokens.get(idx).requireString("reason"))
                    .as(
                            "valid numeric token line %d: %s",
                            idx, validWireTokens.get(idx).toCanonicalString())
                    .isEqualTo("WRONG_PHASE");
        }
    }

    @Test
    @DisplayName(
            "Headless runner quarantines invalid regular preferences and persists selectMediaDirectory, while preserving non-regular paths untouched")
    void headlessRunnerQuarantinesInvalidPreferencesAndProtectsNonRegularPaths() throws IOException {
        byte[] picBytes = "PIC".getBytes(StandardCharsets.UTF_8);
        byte[] initBytes = "INIT".getBytes(StandardCharsets.UTF_8);
        var recipe = customRecipe(picBytes, initBytes);
        Path mediaRoot = tempDir.resolve("media-recovery");
        Files.createDirectories(mediaRoot.resolve("GRAFIKA"));
        Files.createDirectories(mediaRoot.resolve("SAVE"));
        Files.write(mediaRoot.resolve("GRAFIKA/OPTIONS.PIC"), picBytes);
        Files.write(mediaRoot.resolve("SAVE/INIT"), initBytes);

        // 1. Regular invalid preferences file (retired keyBindings) is quarantined and saving succeeds.
        Path configDir = tempDir.resolve("config-recovery");
        Files.createDirectories(configDir);
        Path prefFile = configDir.resolve("preferences.json");
        var store = PreferencesPersistence.forFile(prefFile);
        store.save(ApplicationPreferences.defaults());
        String legacy = Files.readString(prefFile, StandardCharsets.UTF_8)
                .replace("\"language\" : \"en\"", "\"keyBindings\" : { },\n  \"language\" : \"en\"");
        Files.writeString(prefFile, legacy, StandardCharsets.UTF_8);

        var session1 = PlaySession.create(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                ApplicationPreferences.defaults(),
                recipe,
                SaveStorage.unavailable());
        String script = """
                {"command":"selectMediaDirectory","directory":"%s"}
                """.formatted(mediaRoot.toString().replace("\\", "\\\\"));
        var out1 = new StringWriter();
        assertThat(HeadlessCommandRunner.run(
                        new BufferedReader(new StringReader(script)), new PrintWriter(out1), session1, store))
                .isZero();
        assertThat(parseLines(out1.toString()).getFirst().requireString("status"))
                .isEqualTo("APPLIED");
        assertThat(store.load().mediaDirectory()).isNotNull();
        try (var children = Files.list(configDir)) {
            var backups = children.filter(p -> p.getFileName().toString().startsWith("preferences.json.invalid-"))
                    .toList();
            assertThat(backups).hasSize(1);
            assertThat(Files.readString(backups.getFirst(), StandardCharsets.UTF_8))
                    .isEqualTo(legacy);
        }

        // 2. Non-regular path (directory) stays untouched and selectMediaDirectory does not overwrite it.
        Path dirPrefs = tempDir.resolve("dir-preferences.json");
        Files.createDirectories(dirPrefs);
        var session2 = PlaySession.create(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                ApplicationPreferences.defaults(),
                recipe,
                SaveStorage.unavailable());
        var out2 = new StringWriter();
        assertThat(HeadlessCommandRunner.run(
                        new BufferedReader(new StringReader(script)),
                        new PrintWriter(out2),
                        session2,
                        PreferencesPersistence.forFile(dirPrefs)))
                .isZero();
        assertThat(parseLines(out2.toString()).getFirst().requireString("status"))
                .isEqualTo("APPLIED");
        assertThat(Files.isDirectory(dirPrefs)).isTrue();
    }

    private static void applyCommand(PlaySession session, GameCommand command) {
        CommandOutcome outcome =
                session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, command));
        assertThat(outcome.status())
                .as("command=%s detail=%s", command, outcome.detail())
                .isEqualTo(CommandStatus.APPLIED);
    }
}
