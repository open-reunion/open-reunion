package org.openreunion.headless.playthrough;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.headless.playthrough.CampaignPlaythroughStages.NoticePolicy.Decision;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.save.NativeSaveCodec;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.model.DiscoveryRoute;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.HeroId;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.testing.bundled.InMemorySaveStorage;

/** Focused Jade encounter controls for eligibility, discovery fallback, intelligence and opening pressure. */
class JadeEncounterPlaythroughTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();

    @Test
    @DisplayName("Carrier fleet arrival at Jade does not trigger first contact, relation update, or communicator idea")
    void carrierArrivalAtJadeDoesNotTriggerFirstContactOrRelationChange() throws IOException {
        NewGameSeed seed = seedWithFleetUnlock(
                "satellite-carrier",
                10_000,
                "\"amnesty.p7\": \"discoverable-observatory\",",
                "\"amnesty.p7\": \"explored\",",
                false,
                true);
        var carrierSaves = new InMemorySaveStorage();
        PlaySession session =
                PlaySession.forSyntheticTesting(CATALOGUE, seed, ImprovementSelections.allOff(), 808L, carrierSaves);

        CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);
        CampaignPlaythroughStages.hireCandidate(session, "thomas-dempsey");
        CampaignPlaythroughStages.hireCandidate(session, "bruce-jordan");
        CampaignPlaythroughStages.startResearch(session, "satellite-carrier");
        CampaignPlaythroughStages.advanceHoursUntil(
                session,
                20,
                a -> CampaignPlaythroughStages.findResearch(a, "satellite-carrier")
                                        .knowledge()
                                == ResearchKnowledge.DONE
                        && a.pendingNotice() instanceof PendingNoticeView.None,
                (_, _) -> Decision.ACKNOWLEDGE,
                new ArrayList<>());

        CampaignPlaythroughStages.apply(session, new GameCommand.OpenShipInfo());
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenNewFleetEditor());
        CampaignPlaythroughStages.apply(session, new GameCommand.SetNewFleetEditorName("Carrier Envoy"));
        CampaignPlaythroughStages.apply(session, new GameCommand.CycleNewFleetEditorKind());
        CampaignPlaythroughStages.apply(session, new GameCommand.CycleNewFleetEditorKind());
        CampaignPlaythroughStages.apply(session, new GameCommand.CycleNewFleetEditorKind());
        CampaignPlaythroughStages.apply(session, new GameCommand.CommitNewFleetGroup());
        String carrierId = CampaignPlaythroughStages.activeCampaign(session)
                .economy()
                .fleets()
                .selectedMobileFleetId();
        CampaignPlaythroughStages.apply(
                session, new GameCommand.AdjustGroupUnit(carrierId, FleetEquipmentCategory.SATELLITE_CARRIER, 0, 1));
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenFleetControl());
        CampaignPlaythroughStages.apply(session, new GameCommand.ToggleFleetLaunchOrDock(carrierId));
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenDestinationPicker());
        CampaignPlaythroughStages.apply(session, new GameCommand.OrderFleetMove(carrierId, "amnesty.p7"));

        var notices = new ArrayList<PendingNoticeView>();
        CampaignPlaythroughStages.advanceHoursUntil(
                session,
                120,
                a -> a.economy().fleets().playerFleets().getFirst().status() == FleetStatus.ORBITING
                        && a.pendingNotice() instanceof PendingNoticeView.None,
                (_, _) -> Decision.ACKNOWLEDGE,
                notices);

        assertThat(notices)
                .noneMatch(n ->
                        n instanceof PendingNoticeView.FirstContact || n instanceof PendingNoticeView.StoryMessageLine);
        CampaignView.Active settled = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(settled.economy().diplomacy().contactedFactions()).isEmpty();
        assertThat(CampaignPlaythroughStages.findResearch(settled, "communicator")
                        .knowledge())
                .isEqualTo(ResearchKnowledge.UNKNOWN);
        var diag = session.campaignDiagnostics().orElseThrow();
        assertThat(factionById(diag.strategic().politics(), "jaanosian").relation())
                .isEqualTo(FactionRelation.UNCONTACTED);
        CampaignPlaythroughStages.apply(session, new GameCommand.RequestSave(1, "carrier-arrival"));
        var carrierSnap = NativeSaveCodec.decode(
                        carrierSaves.rawBytes(new SaveSlot.ManualSlot(1)).orElseThrow(), CATALOGUE)
                .snapshot();
        assertThat(carrierSnap.inventions().stream()
                        .filter(e -> "communicator".equals(e.id().value()))
                        .findFirst()
                        .orElseThrow()
                        .ideaHours())
                .isEqualTo(-1);
    }

    @Test
    @DisplayName(
            "Selecting Jade in colony view and travelling in transit with a Trade fleet do not trigger contact prior to arrival")
    void selectingJadeAndInTransitTradeFleetDoNotTriggerContact() throws IOException {
        NewGameSeed seed = seedWithFleetUnlock(
                "transfer-ship",
                10_000,
                "\"amnesty.p7\": \"discoverable-observatory\",",
                "\"amnesty.p7\": \"explored\",",
                true,
                false);
        PlaySession session = PlaySession.forSyntheticTesting(
                CATALOGUE, seed, ImprovementSelections.allOff(), 808L, new InMemorySaveStorage());

        CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenStarMap());
        CampaignPlaythroughStages.apply(session, new GameCommand.SelectBody("amnesty.p7"));
        assertThat(CampaignPlaythroughStages.activeCampaign(session).economy().selectedBodyId())
                .isEqualTo("amnesty.p7");
        assertThat(CampaignPlaythroughStages.activeCampaign(session)
                        .economy()
                        .diplomacy()
                        .contactedFactions())
                .isEmpty();

        CampaignPlaythroughStages.hireCandidate(session, "thomas-dempsey");
        CampaignPlaythroughStages.hireCandidate(session, "bruce-jordan");
        CampaignPlaythroughStages.startResearch(session, "transfer-ship");
        CampaignPlaythroughStages.advanceHoursUntil(
                session,
                20,
                a -> CampaignPlaythroughStages.findResearch(a, "transfer-ship").knowledge() == ResearchKnowledge.DONE
                        && a.pendingNotice() instanceof PendingNoticeView.None,
                (_, _) -> Decision.ACKNOWLEDGE,
                new ArrayList<>());

        String fleetId = createEquippedTradeFleet(session, "Transit Only");
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenDestinationPicker());
        CampaignPlaythroughStages.apply(session, new GameCommand.OrderFleetMove(fleetId, "amnesty.p7"));

        var transitNotices = new ArrayList<PendingNoticeView>();
        int startHour = CampaignPlaythroughStages.activeCampaign(session).elapsedHours();
        CampaignPlaythroughStages.advanceHoursUntil(
                session,
                4,
                a -> a.elapsedHours() >= startHour + 2 && a.pendingNotice() instanceof PendingNoticeView.None,
                (_, _) -> Decision.ACKNOWLEDGE,
                transitNotices);

        PlayerFleetView inTransit = CampaignPlaythroughStages.activeCampaign(session)
                .economy()
                .fleets()
                .playerFleets()
                .getFirst();
        assertThat(inTransit.status()).isEqualTo(FleetStatus.IN_TRANSIT);
        assertThat(inTransit.leg2Work()).isPositive();
        assertThat(transitNotices)
                .noneMatch(n ->
                        n instanceof PendingNoticeView.FirstContact || n instanceof PendingNoticeView.StoryMessageLine);
        assertThat(CampaignPlaythroughStages.activeCampaign(session)
                        .economy()
                        .diplomacy()
                        .contactedFactions())
                .isEmpty();
        assertThat(factionById(
                                session.campaignDiagnostics()
                                        .orElseThrow()
                                        .strategic()
                                        .politics(),
                                "jaanosian")
                        .relation())
                .isEqualTo(FactionRelation.UNCONTACTED);
    }

    @Test
    @DisplayName(
            "Due-date Jade discovery fallback operates on 2928-04-01 with zero discovery draws independently of the opening pressure clock")
    void zeroDrawDueDateJadeDiscoveryFallbackStaysDistinctFromPressureDeadline() throws IOException {
        String raw = loadStandardJson();
        String dateBefore = "\"year\": 2927,\n        \"month\": 8,\n        \"day\": 13,\n        \"hour\": 23";
        assertThat(raw).contains(dateBefore);
        String patched = raw.replace(
                dateBefore, "\"year\": 2928,\n        \"month\": 3,\n        \"day\": 30,\n        \"hour\": 23");
        assertThat(patched).isNotEqualTo(raw);
        NewGameSeed eveOfDueDate = NewGameSeedLoader.decode(patched.getBytes(StandardCharsets.UTF_8), CATALOGUE);

        PlaySession session = PlaySession.forSyntheticTesting(
                CATALOGUE, eveOfDueDate, ImprovementSelections.allOff(), 808L, SaveStorage.unavailable());
        CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);
        int deadline = session.campaignDiagnostics().orElseThrow().sampledDeadline();
        assertThat(deadline).isEqualTo(6141);

        var seen = new ArrayList<PendingNoticeView>();
        CampaignPlaythroughStages.advanceHoursUntil(
                session,
                2,
                a -> a.pendingNotice() instanceof PendingNoticeView.DiscoveryPrompt,
                (n, _) ->
                        n instanceof PendingNoticeView.DiscoveryPrompt ? Decision.STOP_AT_NOTICE : Decision.ACKNOWLEDGE,
                seen);

        CampaignView.Active atDuePrompt = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(atDuePrompt.pendingNotice()).isInstanceOfSatisfying(PendingNoticeView.DiscoveryPrompt.class, p -> {
            assertThat(p.bodyId()).isEqualTo("amnesty.p7");
            assertThat(p.route()).isEqualTo(DiscoveryRoute.JADE_DEADLINE);
        });
        // Opening pressure clock remains live and independent from the 2928-04-01 discovery fallback.
        StoryClockState clocks = session.campaignDiagnostics()
                .orElseThrow()
                .strategic()
                .economy()
                .storyClocks();
        assertThat(clocks.jaanosianSosDone()).isFalse();
        assertThat(clocks.jaanosianSosTimer()).isEqualTo(deadline - atDuePrompt.elapsedHours());
        assertThat(clocks.jaanosianFallTimer()).isZero();
        assertThat(atDuePrompt.storyGrade()).isEqualTo(1);
    }

    @Test
    @DisplayName(
            "Missed opening pressure deadline emits StoryMessageLine(6), arms same-hour Fall timer and Morgrul transit, and executes silent Jaanosian Fall")
    void missedOpeningPressureDeadlineFiresLineSixThenSilentJaanosianFall() {
        PlaySession session = PlaySession.forSyntheticTesting(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                ImprovementSelections.allOff(),
                808L,
                SaveStorage.unavailable());
        CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);
        int sampledDeadline = session.campaignDiagnostics().orElseThrow().sampledDeadline();
        assertThat(sampledDeadline).isEqualTo(6141);

        CampaignPlaythroughStages.advanceHoursUntil(
                session,
                sampledDeadline + 5,
                a -> a.pendingNotice() instanceof PendingNoticeView.StoryMessageLine,
                (n, _) -> n instanceof PendingNoticeView.StoryMessageLine
                        ? Decision.STOP_AT_NOTICE
                        : Decision.ACKNOWLEDGE,
                new ArrayList<>());

        CampaignView.Active atLine6 = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(atLine6.elapsedHours()).isEqualTo(sampledDeadline);
        assertThat(atLine6.storyGrade()).isEqualTo(1);
        var line6 = (PendingNoticeView.StoryMessageLine) atLine6.pendingNotice();
        assertThat(line6.lineNumber()).isEqualTo(6);
        assertThat(line6.subjectId()).isEqualTo("jaanosian");

        // Jaanosians are still alive before ACK.
        assertThat(factionById(
                                session.campaignDiagnostics()
                                        .orElseThrow()
                                        .strategic()
                                        .politics(),
                                "jaanosian")
                        .alive())
                .isTrue();

        // Acknowledge line 6: FallTimer ticks down by 1 in the same hour and Morgrul Force 1 retargets to Jade.
        CampaignPlaythroughStages.apply(session, new GameCommand.AcknowledgeNotice(line6.noticeId()));
        CampaignView.Active afterLine6Ack = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(afterLine6Ack.pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        var afterLine6Diag = session.campaignDiagnostics().orElseThrow();
        StoryClockState sosClocks = afterLine6Diag.strategic().economy().storyClocks();
        assertThat(sosClocks.jaanosianSosDone()).isTrue();
        assertThat(sosClocks.jaanosianSosTimer()).isZero();
        assertThat(sosClocks.jaanosianFallDone()).isFalse();
        assertThat(sosClocks.jaanosianFallTimer()).isBetween(199, 248);
        var morgrulMeta = factionById(afterLine6Diag.strategic().politics(), "morgrul");
        assertThat(afterLine6Diag.strategic().forces().foreignForce(morgrulMeta.id(), 1))
                .hasValueSatisfying(force -> {
                    assertThat(force.location())
                            .hasValueSatisfying(
                                    loc -> assertThat(loc.toBodyId().value()).isEqualTo("amnesty.p7"));
                    assertThat(force.activity()).isEqualTo(ForeignForceActivity.IN_TRANSIT);
                    assertThat(force.travel()).isBetween(50, 69);
                });

        // Advance through JaanosianFallTimer == 0 and verify silent Fall without StoryMessageLine(11).
        var fallNotices = new ArrayList<PendingNoticeView>();
        int remainingFallHours = sosClocks.jaanosianFallTimer();
        CampaignPlaythroughStages.advanceHoursUntil(
                session,
                remainingFallHours + 2,
                a -> a.elapsedHours() >= sampledDeadline + remainingFallHours
                        && a.pendingNotice() instanceof PendingNoticeView.None,
                (_, _) -> Decision.ACKNOWLEDGE,
                fallNotices);

        assertThat(fallNotices).noneMatch(n -> n instanceof PendingNoticeView.StoryMessageLine);
        CampaignView.Active postFall = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(postFall.storyGrade()).isEqualTo(2);
        assertThat(postFall.economy().diplomacy().contactedFactions()).isEmpty();
        assertThat(postFall.economy().messages())
                .noneMatch(m -> "MESSAGE_LINE".equals(m.kind()) && m.messageLine() == 11);

        var postFallDiag = session.campaignDiagnostics().orElseThrow();
        Politics postPolitics = postFallDiag.strategic().politics();
        var jaanosianAfter = factionById(postPolitics, "jaanosian");
        assertThat(jaanosianAfter.alive()).isFalse();
        assertThat(jaanosianAfter.relation()).isEqualTo(FactionRelation.ELIMINATED);
        assertThat(jaanosianAfter.currentHome()).isEmpty();
        assertThat(postPolitics.bodiesOwnedBy(jaanosianAfter.id())).isEmpty();
        var jadeHolding = postPolitics.ownership().stream()
                .filter(h -> "amnesty.p7".equals(h.body().toBodyId().value()))
                .findFirst()
                .orElseThrow();
        assertThat(jadeHolding.owner()).isEqualTo(new Politics.Foreign(morgrulMeta.id()));
        assertThat(postFallDiag.strategic().forces().garrisonAt(jadeHolding.body()))
                .isPresent();
        assertThat(postFallDiag.strategic().forces().foreignForces())
                .noneMatch(e -> "jaanosian".equals(e.id().ownerScope()));

        StoryClockState fallClocks = postFallDiag.strategic().economy().storyClocks();
        assertThat(fallClocks.jaanosianFallDone()).isTrue();
        assertThat(fallClocks.jaanosianFallTimer()).isZero();
        assertThat(fallClocks.morgrulAttack1Timer()).isBetween(600, 649);
        assertThat(fallClocks.morgrulAttack2Timer()).isBetween(1800, 1999);
        assertThat(fallClocks.deviceRevealTimer()).isBetween(300, 349);
        assertThat(postFallDiag.sampledDeadline()).isEqualTo(sampledDeadline);
    }

    @Test
    @DisplayName(
            "Jade's owner and colony appear at InfoLevel 40, with exact compatible garrison counts only after military intelligence")
    void highIntelJadeShowsOwnerAndQualifiedGarrison() throws IOException {
        // Constructed scenario: reveal Jade and vary only its intel and faction report.
        String raw = loadStandardJson();
        String jadeIntel = """
                  "body": "amnesty.p7",
                  "surveyed": true,
                  "infoLevel": 0,
        """.stripTrailing();
        String factionReport = """
                  "id": "jaanosian",
                  "currentHome": "amnesty.p7",
                  "alive": true,
                  "relation": "uncontacted",
                  "speed": 20,
                  "capabilities": [
                    "hunter",
                    "trooper"
                  ],
                  "credits": 400000,
                  "intelligenceReportLevel": "none"
        """.stripTrailing();
        assertThat(raw).contains(jadeIntel, factionReport);
        String revealed = raw.replace("\"amnesty.p7\": \"discoverable-observatory\",", "\"amnesty.p7\": \"explored\",");
        String at39 = revealed.replace(jadeIntel, jadeIntel.replace("\"infoLevel\": 0", "\"infoLevel\": 39"));
        String at40 = revealed.replace(jadeIntel, jadeIntel.replace("\"infoLevel\": 0", "\"infoLevel\": 40"));
        String militaryReport = factionReport.replace("\"none\"", "\"military\"");
        var belowThreshold = inspectJadeFromSeed(at39.replace(factionReport, militaryReport), 39);
        assertThat(belowThreshold.visibleOwnerOrdinal()).isEqualTo(13);
        assertThat(belowThreshold.starMapOwnerFlag()).isEqualTo(1);
        assertThat(belowThreshold.visibleAlienGarrison()).isEmpty();

        var noReport = inspectJadeFromSeed(at40, 40);
        assertThat(noReport.alienColonyVisible()).isTrue();
        assertThat(noReport.visibleOwnerOrdinal()).isEqualTo(2);
        assertThat(noReport.visibleOwnerDisplayName()).isEqualTo(LocalisedText.of(TextKey.FACTION_PLURAL_JAANOSIAN));
        assertThat(noReport.starMapOwnerFlag()).isEqualTo(3);
        assertThat(noReport.visibleAlienGarrison()).isEmpty();
        var military = inspectJadeFromSeed(at40.replace(factionReport, militaryReport), 40);
        assertThat(military.alienColonyVisible()).isTrue();
        assertThat(military.hasAlienSurfaceOverlay()).isTrue();
        assertThat(military.visibleOwnerOrdinal()).isEqualTo(2);
        assertThat(military.visibleOwnerDisplayName()).isEqualTo(LocalisedText.of(TextKey.FACTION_PLURAL_JAANOSIAN));
        assertThat(military.starMapOwnerFlag()).isEqualTo(3);
        assertThat(military.visibleAlienGarrison())
                .containsOnly(Map.entry(UnitClass.HUNTER, 10), Map.entry(UnitClass.TROOPER, 10));
    }

    private static BodyEconomyView inspectJadeFromSeed(String json, int infoLevel) {
        var seed = NewGameSeedLoader.decode(json.getBytes(StandardCharsets.UTF_8), CATALOGUE);
        var session = PlaySession.forSyntheticTesting(
                CATALOGUE, seed, ImprovementSelections.allOff(), 808L, SaveStorage.unavailable());
        CampaignPlaythroughStages.startNewCampaign(session, HeroId.HERO_ONE);
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenStarMap());
        CampaignPlaythroughStages.apply(session, new GameCommand.SelectBody("amnesty.p7"));
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenColonyInfo());
        var active = CampaignPlaythroughStages.activeCampaign(session);
        assertThat(CampaignPlaythroughStages.findKnownBody(active, "amnesty.p7").infoLevel())
                .isEqualTo(infoLevel);
        return active.economy().body("amnesty.p7").orElseThrow();
    }

    private static Politics.Faction factionById(Politics politics, String factionId) {
        return politics.factions().stream()
                .filter(f -> factionId.equals(f.id().value()))
                .findFirst()
                .orElseThrow();
    }

    private static String createEquippedTradeFleet(PlaySession session, String name) {
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenShipInfo());
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenNewFleetEditor());
        CampaignPlaythroughStages.apply(session, new GameCommand.SetNewFleetEditorName(name));
        CampaignPlaythroughStages.apply(session, new GameCommand.CommitNewFleetGroup());
        String fleetId = selectedFleetId(session);
        CampaignPlaythroughStages.apply(
                session, new GameCommand.AdjustGroupUnit(fleetId, FleetEquipmentCategory.TRADE_SHIPS, 0, 1));
        CampaignPlaythroughStages.apply(session, new GameCommand.OpenFleetControl());
        CampaignPlaythroughStages.apply(session, new GameCommand.ToggleFleetLaunchOrDock(fleetId));
        return fleetId;
    }

    private static String selectedFleetId(PlaySession session) {
        return CampaignPlaythroughStages.activeCampaign(session)
                .economy()
                .fleets()
                .selectedMobileFleetId();
    }

    private static NewGameSeed seedWithFleetUnlock(
            String inventionId,
            int originalWork,
            String knowledgeFrom,
            String knowledgeTo,
            boolean addTransferShip,
            boolean addSatelliteCarrier)
            throws IOException {
        String raw = loadStandardJson();
        String itemsBefore = "      \"items\": {\n"
                + "        \"miner-droid\": 1,\n"
                + "        \"satellite\": 0,\n"
                + "        \"satellite-carrier\": 0,\n"
                + "        \"miner-station\": 0,\n"
                + "        \"transfer-ship\": 0,";
        String itemsAfter = ("      \"items\": {\n"
                        + "        \"miner-droid\": 1,\n"
                        + "        \"satellite\": 0,\n"
                        + "        \"satellite-carrier\": %d,\n"
                        + "        \"miner-station\": 0,\n"
                        + "        \"transfer-ship\": %d,")
                .formatted(addSatelliteCarrier ? 1 : 0, addTransferShip ? 1 : 0);
        assertThat(raw)
                .contains("\"id\": \"" + inventionId + "\",\n          \"knowledge\": \"unknown\"")
                .contains("\"" + inventionId + "\": " + originalWork + ",")
                .contains(knowledgeFrom)
                .contains(itemsBefore);
        String patched = raw.replace(
                        "\"id\": \"" + inventionId + "\",\n          \"knowledge\": \"unknown\"",
                        "\"id\": \"" + inventionId + "\",\n          \"knowledge\": \"available\"")
                .replace("\"" + inventionId + "\": " + originalWork + ",", "\"" + inventionId + "\": 1,")
                .replace(knowledgeFrom, knowledgeTo)
                .replace(itemsBefore, itemsAfter);
        assertThat(patched).isNotEqualTo(raw);
        return NewGameSeedLoader.decode(patched.getBytes(StandardCharsets.UTF_8), CATALOGUE);
    }

    private static String loadStandardJson() throws IOException {
        try (InputStream in = NewGameSeedLoader.class.getResourceAsStream("/org/openreunion/new-game/standard.json")) {
            assertThat(in).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
