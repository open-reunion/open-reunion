package org.openreunion.session;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.forces.Forces.ForeignForce;
import org.openreunion.forces.PlayerFleet;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.HeroId;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.LocalActor;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.SpaceLocalFlag;
import org.openreunion.model.SpyReportKind;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SettledInteraction;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.persistence.StrategicState;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SpaceLocalView;
import org.openreunion.spacelocal.ActiveLocalJob;
import org.openreunion.spacelocal.SpaceLocalState;
import org.openreunion.testing.CampaignSnapshotFixture;
import org.openreunion.testing.CoreForceBuilders;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.testing.SnapshotSaveStorage;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

class PaidIntelligenceSessionTest {
    private static final String HOME = "amnesty.p5";
    private static final String EXPLORER1 = "mirach.p2.m1";
    private static final String MIRACH_3 = "mirach.p3";

    @Test
    @DisplayName(
            "Phelonian first contact arms Talk 7 timer; q5 caps sale at 10,000, q8 clears negative ore, and q9 halves ore while granting battle-tank")
    void phelonianTradeTalkTimerOreCapSignedClearAndTankBarter() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                CoreTestCatalogues.standardSeed(catalogue),
                ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true),
                41L,
                storage);
        CampaignSnapshot base = seedManualSlot1(session, storage);

        PlayerFleet scout = fleet("Scout 1", FleetKind.ARMY, FleetStatus.IN_TRANSIT, "phoenix.p5", 1, 2, 2);
        CampaignSnapshot arriveReady = CampaignSnapshotFixture.mutate(
                withIntelSnapshot(
                        base,
                        catalogue,
                        100L,
                        10_003,
                        Map.of("phelonian", 0),
                        Map.of(),
                        Map.of("phelonian", Set.of()),
                        List.of(scout),
                        List.of(),
                        StoryClockState.empty(),
                        Map.of(),
                        Map.of("phoenix", 1),
                        List.of("phoenix.p5"),
                        "COMMAND_ROOM"),
                f -> f.setDeployment(HOME, 0, 0, SatelliteState.NONE, 0));
        loadSlot1(session, storage, arriveReady);

        // Next hour finishes travel and raises Phelonian FirstContact -> ACK arms phelonianTalkTimer in 20..39!
        advanceHours(session, 1);
        StoryClockState armed = session.campaignDiagnostics()
                .orElseThrow()
                .strategic()
                .economy()
                .storyClocks();
        assertThat(armed.phelonianTalkTimer()).isBetween(20, 39);
        assertThat(armed.phelonianTalkDone()).isFalse();

        // Advance timer - 1 hours -> still COMMAND_ROOM; final hour -> Talk 7 opens automatically!
        int remaining = armed.phelonianTalkTimer();
        advanceHours(session, remaining - 1);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        advanceHours(session, 1);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
        var talk = (ActiveInteractionView.AlienTalk)
                active(session).economy().diplomacy().interaction();
        assertThat(talk.talkId()).isEqualTo(7);

        // Menu 1 -> 2 -> 3 -> q5 (sells 10,000 of 10,003 energon at 10 = +100,000, leaving 3 energon).
        submit(session, new GameCommand.AnswerAlienTalk(1));
        submit(session, new GameCommand.AcknowledgeAlienTalkReply());
        submit(session, new GameCommand.AnswerAlienTalk(2));
        submit(session, new GameCommand.AcknowledgeAlienTalkReply());
        long preSaleCredits = active(session).resources().credits();
        submit(session, new GameCommand.AnswerAlienTalk(5));
        submit(session, new GameCommand.AcknowledgeAlienTalkReply());
        assertThat(active(session).resources().energon()).isEqualTo(3);
        assertThat(active(session).resources().credits()).isEqualTo(preSaleCredits + 100_000L);

        // Seed Talk 7 Menu 4 with remaining 3 energon -> q8 sells 3 at 12 (+36, 0 left).
        CampaignSnapshot atMenu4 = reopenTalk7(captureSnapshot(session, storage, 2), 3, 4);
        loadSlot1(session, storage, atMenu4);
        long preQ8Credits = active(session).resources().credits();
        submit(session, new GameCommand.AnswerAlienTalk(8));
        submit(session, new GameCommand.AcknowledgeAlienTalkReply());
        assertThat(active(session).resources().energon()).isZero();
        assertThat(active(session).resources().credits()).isEqualTo(preQ8Credits + 36L);

        // Negative home energon (-3) -> q8 brings stock to 0 and debits 36!
        CampaignSnapshot atNegative = reopenTalk7(captureSnapshot(session, storage, 2), 0, 4);
        loadSlot1(session, storage, atNegative);
        session.adjustHomeEnergonForTesting(-3);
        long preNegCredits = active(session).resources().credits();
        submit(session, new GameCommand.AnswerAlienTalk(8));
        submit(session, new GameCommand.AcknowledgeAlienTalkReply());
        assertThat(active(session).resources().energon()).isZero();
        assertThat(active(session).resources().credits()).isEqualTo(preNegCredits - 36L);

        // Home stock 5 -> Talk 7 Menu 5 q9 takes 2 (leaves 3), grants battle-tank DONE with 0 item stock.
        CampaignSnapshot atMenu5 = reopenTalk7(captureSnapshot(session, storage, 2), 5, 5);
        loadSlot1(session, storage, atMenu5);
        long preQ9Credits = active(session).resources().credits();
        submit(session, new GameCommand.AnswerAlienTalk(9));
        submit(session, new GameCommand.AcknowledgeAlienTalkReply());
        assertThat(active(session).resources().energon()).isEqualTo(3);
        assertThat(active(session).resources().credits()).isEqualTo(preQ9Credits);
        assertThat(researchKnowledge(active(session), "battle-tank")).isEqualTo(ResearchKnowledge.DONE);
        assertThat(active(session).economy().homeItemStock().getOrDefault("battle-tank", 0))
                .isZero();
    }

    @Test
    @DisplayName(
            "Spy q3/q4 exit free, q5/q6/q7 charge 30k/40k/50k, q8 sets Mirach -1->0, and Spy-Hunter q4 hides Spy and reveals Mirach after 200h with line 37")
    void spyPaymentsMirachRevealAndSpyHunter200HourAlternative() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(
                catalogue, CoreTestCatalogues.standardSeed(catalogue), ImprovementSelections.allOff(), 7L, storage);
        CampaignSnapshot base = seedManualSlot1(session, storage);

        CampaignSnapshot pubReady = setLocalFlags(
                withIntelSnapshot(
                        base,
                        catalogue,
                        1_000L,
                        0,
                        Map.of(),
                        Map.of(LocalActor.SPY, 2, LocalActor.SPY_HUNTER, 2),
                        Map.of(),
                        List.of(),
                        List.of(),
                        StoryClockState.empty(),
                        Map.of(),
                        Map.of("mirach", -1),
                        List.of(),
                        "COMMAND_ROOM"),
                Set.of(SpaceLocalFlag.BARTENDER_SPY_HINT_GIVEN));
        loadSlot1(session, storage, pubReady);

        // q3 (10,000) exits cleanly without debit; credits remain 1,000.
        submit(session, new GameCommand.OpenSpaceLocal());
        submit(session, new GameCommand.OpenLocalActor(LocalActor.SPY));
        submit(session, new GameCommand.ChooseLocalQuestion(2));
        submit(session, new GameCommand.AcknowledgeLocalReply());
        submit(session, new GameCommand.ChooseLocalQuestion(3));
        submit(session, new GameCommand.AcknowledgeLocalReply());
        assertThat(active(session).resources().credits()).isEqualTo(1_000L);
        assertThat(active(session).economy().starMap().systemKnowledge().get("mirach"))
                .isEqualTo(SystemKnowledge.HIDDEN);

        // q5 (30,000) debits even from 1,000 credits, opens Menu 5 [8], and Mirach stays HIDDEN until q8!
        submit(session, new GameCommand.OpenLocalActor(LocalActor.SPY));
        submit(session, new GameCommand.ChooseLocalQuestion(2));
        submit(session, new GameCommand.AcknowledgeLocalReply());
        submit(session, new GameCommand.ChooseLocalQuestion(5));
        submit(session, new GameCommand.AcknowledgeLocalReply());
        assertThat(active(session).resources().credits()).isEqualTo(-29_000L);
        assertThat(active(session).economy().starMap().systemKnowledge().get("mirach"))
                .isEqualTo(SystemKnowledge.HIDDEN);

        submit(session, new GameCommand.ChooseLocalQuestion(8));
        submit(session, new GameCommand.AcknowledgeLocalReply());
        assertThat(active(session).economy().starMap().systemKnowledge().get("mirach"))
                .isEqualTo(SystemKnowledge.DISCOVERED);

        // Reload fresh pre-report state -> Spy-Hunter q1 -> q2 -> q4 hides Spy (avail=1) and arms 200h timer.
        loadSlot1(session, storage, pubReady);
        assertThat(submit(session, new GameCommand.OpenSpaceLocal()).status()).isEqualTo(CommandStatus.APPLIED);
        var o1 = submit(session, new GameCommand.OpenLocalActor(LocalActor.SPY_HUNTER));
        assertThat(o1.status()).withFailMessage("open1: %s", o1).isEqualTo(CommandStatus.APPLIED);
        var o2 = submit(session, new GameCommand.ChooseLocalQuestion(1));
        assertThat(o2.status()).withFailMessage("q1: %s", o2).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.AcknowledgeLocalReply()).status())
                .isEqualTo(CommandStatus.APPLIED);
        var o3 = submit(session, new GameCommand.OpenLocalActor(LocalActor.SPY_HUNTER));
        assertThat(o3.status()).withFailMessage("open2: %s", o3).isEqualTo(CommandStatus.APPLIED);
        var o4 = submit(session, new GameCommand.ChooseLocalQuestion(2));
        assertThat(o4.status()).withFailMessage("q2: %s", o4).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.AcknowledgeLocalReply()).status())
                .isEqualTo(CommandStatus.APPLIED);
        var o5 = submit(session, new GameCommand.ChooseLocalQuestion(4));
        assertThat(o5.status()).withFailMessage("q4: %s", o5).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.AcknowledgeLocalReply()).status())
                .isEqualTo(CommandStatus.APPLIED);
        var diagAfterHunter = session.campaignDiagnostics().orElseThrow().strategic();
        assertThat(diagAfterHunter.records().localAvailability().get(LocalActor.SPY))
                .isEqualTo(1);
        assertThat(diagAfterHunter.economy().storyClocks().mirachRevealTimer()).isEqualTo(200);
        assertThat(active(session).economy().starMap().systemKnowledge().get("mirach"))
                .isEqualTo(SystemKnowledge.HIDDEN);

        // 199 hours -> timer = 1, Mirach still HIDDEN; 200th hour -> Mirach DISCOVERED BEFORE line 37 notice!
        advanceHours(session, 199);
        assertThat(active(session).economy().starMap().systemKnowledge().get("mirach"))
                .isEqualTo(SystemKnowledge.HIDDEN);
        assertThat(session.campaignDiagnostics()
                        .orElseThrow()
                        .strategic()
                        .economy()
                        .storyClocks()
                        .mirachRevealTimer())
                .isEqualTo(1);

        submit(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        submit(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertThat(active(session).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.StoryMessageLine.class,
                        msg -> assertThat(msg.lineNumber()).isEqualTo(37));
        assertThat(active(session).economy().starMap().systemKnowledge().get("mirach"))
                .isEqualTo(SystemKnowledge.DISCOVERED);
        submit(
                session,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(session).pendingNotice())));
    }

    @Test
    @DisplayName(
            "Spy filters six topics including Earthlings x15, reads live unsigned army, 7-line garrison, and same-line weapons reports, delays level updates past line 39, and runs last in mixed hours")
    void sixTopicsEarthlingsQuotesLiveReturnModalsAndMixedHourOrdering() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(
                catalogue, CoreTestCatalogues.standardSeed(catalogue), ImprovementSelections.allOff(), 13L, storage);
        CampaignSnapshot base = seedManualSlot1(session, storage);

        CampaignSnapshot seeded = setLocalFlags(
                withIntelSnapshot(
                        base,
                        catalogue,
                        1_000_000L,
                        0,
                        Map.of(
                                "morgrul", 2,
                                "kall", 4,
                                "phelonian", 2,
                                "eran", 2,
                                "undorling", 4,
                                "earthling", 2),
                        Map.of(LocalActor.SPY, 2),
                        Map.of("earthling", Set.of("cruiser", "battle-tank")),
                        List.of(),
                        List.of(new GarrisonSeed("sun.p3", true, 57, 12, 3, 1, 9, 4, 2, 0)),
                        StoryClockState.empty(),
                        Map.of(),
                        Map.of("mirach", 1, "sun", 1),
                        List.of("sun.p3"),
                        "COMMAND_ROOM"),
                Set.of(SpaceLocalFlag.SPY_CONTACTED, SpaceLocalFlag.BARTENDER_SPY_HINT_GIVEN));
        loadSlot1(session, storage, seeded);

        // Verify all 6 logical topics admitted: 10(Morgrul), 11(Kall), 12(Phelonian), 13(Eran), 14(League),
        // 26(Earthlings).
        submit(session, new GameCommand.OpenSpaceLocal());
        submit(session, new GameCommand.OpenLocalActor(LocalActor.SPY));
        submit(session, new GameCommand.ChooseLocalQuestion(9));
        submit(session, new GameCommand.AcknowledgeLocalReply());
        var menu6 = (SpaceLocalView.PendingOfferView.Active)
                active(session).economy().spaceLocal().pendingOffer();
        assertThat(menu6.questions()).containsExactly(10, 11, 12, 13, 14, 26);

        // Earthlings (q26) Garrison (q21) -> quote 20,000 * 15 = 300,000; accept q23!
        submit(session, new GameCommand.ChooseLocalQuestion(26));
        submit(session, new GameCommand.AcknowledgeLocalReply());
        submit(session, new GameCommand.ChooseLocalQuestion(21));
        var quoteView = (SpaceLocalView.PendingOfferView.Active)
                active(session).economy().spaceLocal().pendingOffer();
        assertThat(quoteView.offerPrice()).isEqualTo(300_000L);
        submit(session, new GameCommand.AcknowledgeLocalReply());
        submit(session, new GameCommand.ChooseLocalQuestion(23));
        submit(session, new GameCommand.AcknowledgeLocalReply());
        assertThat(active(session).resources().credits()).isEqualTo(700_000L);

        // Spy hidden during active timer!
        assertThat(submit(session, new GameCommand.OpenLocalActor(LocalActor.SPY))
                        .status())
                .isEqualTo(CommandStatus.REJECTED);

        int timerHours = session.campaignDiagnostics()
                .orElseThrow()
                .strategic()
                .economy()
                .spaceLocal()
                .jobs()
                .getFirst()
                .timerHours();
        advanceHours(session, timerHours - 1);
        submit(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        submit(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertThat(active(session).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.LocalJobReturned.class,
                        ev -> assertThat(ev.kind()).isEqualTo("SPY_REPORT_READY"));

        // Line 39 sees timer=0, SpyAssignment intact (target=12, GARRISON), old report level NONE, and non-zero old
        // tick counter (> 0).
        var preReportAckDiag = session.campaignDiagnostics().orElseThrow().strategic();
        assertThat(preReportAckDiag.economy().spaceLocal().jobs())
                .containsExactly(new ActiveLocalJob.SpyAssignment(0, 12, SpyReportKind.GARRISON));
        assertThat(factionReportLevel(preReportAckDiag, "earthling")).isEqualTo(IntelligenceReportLevel.NONE);
        assertThat(active(session).opportunityCounter()).isGreaterThan(0);

        // ACK line 39 -> produces 7-line Earthling garrison report modal (57 hunters on sun.p3), deal STILL
        // un-cleared!
        submit(
                session,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(session).pendingNotice())));
        assertThat(active(session).pendingNotice())
                .isInstanceOfSatisfying(PendingNoticeView.CampaignAlert.class, alert -> {
                    assertThat(alert.kind()).isEqualTo("SPY_REPORT");
                    assertThat(alert.text()).isInstanceOfSatisfying(LocalisedText.Sequence.class, seq -> {
                        // Header + garrison header + 8 unit count lines
                        assertThat(seq.items()).hasSize(10);
                        assertThat(seq.items().getFirst())
                                .isEqualTo(LocalisedText.of(
                                        TextKey.SPY_HEADER,
                                        Map.of("faction", LocalisedText.of(TextKey.FACTION_PLURAL_EARTHLING))));
                        assertThat(seq.items().get(2))
                                .isEqualTo(LocalisedText.of(
                                        TextKey.SPY_UNIT_COUNT_LINE,
                                        Map.of("count", 57, "label", LocalisedText.of(TextKey.SPY_SHIP_LABEL_HUNTER))));
                    });
                });
        assertThat(factionReportLevel(
                        session.campaignDiagnostics().orElseThrow().strategic(), "earthling"))
                .isEqualTo(IntelligenceReportLevel.NONE);

        // ACK garrison report -> NOW Earthling report level = MILITARY, Spy job clears, counter settles to 0!
        submit(
                session,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(session).pendingNotice())));
        assertThat(active(session).pendingNotice()).isInstanceOf(PendingNoticeView.None.class);
        assertThat(active(session).opportunityCounter()).isZero();
        var postReportDiag = session.campaignDiagnostics().orElseThrow().strategic();
        assertThat(postReportDiag.economy().spaceLocal().jobs()).isEmpty();
        assertThat(factionReportLevel(postReportDiag, "earthling")).isEqualTo(IntelligenceReportLevel.MILITARY);

        // Kind 4 (Weapons) on same-line format!
        submit(session, new GameCommand.OpenLocalActor(LocalActor.SPY));
        submit(session, new GameCommand.ChooseLocalQuestion(9));
        submit(session, new GameCommand.AcknowledgeLocalReply());
        submit(session, new GameCommand.ChooseLocalQuestion(26));
        submit(session, new GameCommand.AcknowledgeLocalReply());
        submit(session, new GameCommand.ChooseLocalQuestion(22)); // Weapons = 7_000 * 15 = 105_000
        var weaponQuote = (SpaceLocalView.PendingOfferView.Active)
                active(session).economy().spaceLocal().pendingOffer();
        assertThat(weaponQuote.offerPrice()).isEqualTo(105_000L);
        submit(session, new GameCommand.AcknowledgeLocalReply());
        submit(session, new GameCommand.ChooseLocalQuestion(23));
        submit(session, new GameCommand.AcknowledgeLocalReply());
        int weaponTimer = session.campaignDiagnostics()
                .orElseThrow()
                .strategic()
                .economy()
                .spaceLocal()
                .jobs()
                .getFirst()
                .timerHours();
        advanceHours(session, weaponTimer - 1);
        submit(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        submit(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        submit(
                session,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(session).pendingNotice()))); // line 39
        assertThat(active(session).pendingNotice())
                .isInstanceOfSatisfying(PendingNoticeView.CampaignAlert.class, alert -> {
                    assertThat(alert.text()).isInstanceOfSatisfying(LocalisedText.Sequence.class, seq -> {
                        assertThat(seq.items())
                                .contains(
                                        LocalisedText.of(
                                                TextKey.SPY_HEADER,
                                                Map.of("faction", LocalisedText.of(TextKey.FACTION_PLURAL_EARTHLING))),
                                        LocalisedText.of(TextKey.SPY_WEAPONS_HEADER),
                                        LocalisedText.of(TextKey.SPY_SHIP_LABEL_CRUISER),
                                        LocalisedText.of(TextKey.SPY_GROUND_LABEL_TANK));
                    });
                });
        submit(
                session,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(session).pendingNotice())));

        // Repeat job + unsigned 16-bit army count (40,000 hunters on active mission 1 force; exclude mission 0 force)
        // in mixed hour with foreign arrival + counter 101:
        CampaignSnapshot armyMixedSeed = setLocalFlags(
                withIntelSnapshot(
                        captureSnapshot(session, storage, 2),
                        catalogue,
                        200_000L,
                        0,
                        Map.of("morgrul", 2),
                        Map.of(LocalActor.SPY, 2),
                        Map.of("morgrul", Set.of("cruiser")),
                        List.of(fleet("Home Defence", FleetKind.ARMY, FleetStatus.ORBITING, HOME, 0, 2, 0)),
                        List.of(),
                        StoryClockState.empty(),
                        Map.of(
                                "morgrul",
                                List.of(
                                        foreignForce(HOME, 1, 1, 1, 10_000, 40_000, 0, 0, 0),
                                        foreignForce(MIRACH_3, 0, 1, 2, 0, 99, 0, 0, 0))),
                        Map.of("mirach", 1),
                        List.of(),
                        "COMMAND_ROOM"),
                Set.of(SpaceLocalFlag.SPY_CONTACTED, SpaceLocalFlag.BARTENDER_SPY_HINT_GIVEN));
        loadSlot1(session, storage, armyMixedSeed);
        submit(session, new GameCommand.OpenSpaceLocal());
        submit(session, new GameCommand.OpenLocalActor(LocalActor.SPY));
        submit(session, new GameCommand.ChooseLocalQuestion(9));
        submit(session, new GameCommand.AcknowledgeLocalReply());
        submit(session, new GameCommand.ChooseLocalQuestion(10)); // Morgrul
        submit(session, new GameCommand.AcknowledgeLocalReply());
        submit(session, new GameCommand.ChooseLocalQuestion(20)); // Army = 14_000 * 5 = 70_000
        var armyQuote = (SpaceLocalView.PendingOfferView.Active)
                active(session).economy().spaceLocal().pendingOffer();
        assertThat(armyQuote.offerPrice()).isEqualTo(70_000L);
        submit(session, new GameCommand.AcknowledgeLocalReply());
        submit(session, new GameCommand.ChooseLocalQuestion(23));
        submit(session, new GameCommand.AcknowledgeLocalReply());
        int armyTimer = session.campaignDiagnostics()
                .orElseThrow()
                .strategic()
                .economy()
                .spaceLocal()
                .jobs()
                .getFirst()
                .timerHours();
        advanceHours(session, armyTimer - 1);

        CampaignSnapshot preMixed =
                withMorgrulTravel(withOpportunityCounter(captureSnapshot(session, storage, 2), 100), 1);
        loadSlot1(session, storage, preMixed);
        submit(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        // 1) Foreign attack notice at Home (nextMission now consumed to 0 while mission stays 1).
        assertThat(active(session).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.CampaignAlert.class,
                        a -> assertThat(a.kind()).isEqualTo("FOREIGN_ATTACK"));
        submit(
                session,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(session).pendingNotice())));

        // 2) Next in same mixed hour: Spy line 39 sees consumed nextMission 0, live mission 1, and old counter 101!
        assertThat(active(session).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.LocalJobReturned.class,
                        ev -> assertThat(ev.kind()).isEqualTo("SPY_REPORT_READY"));
        assertThat(active(session).opportunityCounter()).isEqualTo(101);
        ForeignForce preReportForce =
                foreignForce(session.campaignDiagnostics().orElseThrow().strategic(), "morgrul", 1);
        assertThat(preReportForce.nextMission()).isEqualTo(ForeignForceMission.NONE);
        assertThat(preReportForce.mission()).isEqualTo(ForeignForceMission.STATIONED);

        // 3) ACK line 39 -> shows unsigned 40000 in active force 1 (and skips force 2 with mission 0!).
        submit(
                session,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(session).pendingNotice())));
        assertThat(active(session).pendingNotice())
                .isInstanceOfSatisfying(PendingNoticeView.CampaignAlert.class, alert -> {
                    assertThat(alert.text()).isInstanceOfSatisfying(LocalisedText.Sequence.class, seq -> {
                        assertThat(seq.items())
                                .contains(
                                        LocalisedText.of(TextKey.SPY_FLEET_POWER_HEADER, Map.of("number", 1)),
                                        LocalisedText.of(
                                                TextKey.SPY_UNIT_COUNT_LINE,
                                                Map.of(
                                                        "count",
                                                        40_000,
                                                        "label",
                                                        LocalisedText.of(TextKey.SPY_SHIP_LABEL_HUNTER))))
                                .doesNotContain(LocalisedText.of(TextKey.SPY_FLEET_POWER_HEADER, Map.of("number", 2)));
                    });
                });
        submit(
                session,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(session).pendingNotice())));
        // Counter settled to 0, then transitioned cleanly to pending Space Combat!
        assertThat(active(session).opportunityCounter()).isZero();
        assertThat(session.projection().activeScreen())
                .isIn(NavigationScreen.SPACE_COMBAT, NavigationScreen.SPACE_COMBAT_RESULT);
    }

    @Test
    @DisplayName(
            "Explorer 1 docking reveals missile/destroyer via lines 21->36->Scene 4; Theft enters Scene 9; Carrier deploys Sat/SpySat/SpyShip/SolarSat with parent-planet custody and guards")
    void explorer1CarrierDeploymentsTheftScene9GalleonHoldAndAssaultGuards() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(
                catalogue, CoreTestCatalogues.standardSeed(catalogue), ImprovementSelections.allOff(), 21L, storage);
        CampaignSnapshot base = seedManualSlot1(session, storage);

        PlayerFleet galleonAtExplorer1 = fleet("Galleon", FleetKind.TRADE, FleetStatus.ORBITING, EXPLORER1, 0, 2, 1);
        PlayerFleet carrierAtParent = carrierFleet("Carrier A", FleetStatus.ORBITING, "mirach.p2", 0, 1, 1, 1, 0);
        PlayerFleet carrierAtOtherBody = carrierFleet("Carrier B", FleetStatus.ORBITING, HOME, 0, 0, 0, 0, 5);
        PlayerFleet carrierAtForeign = carrierFleet("Carrier C", FleetStatus.ORBITING, "sun.p3", 0, 2, 1, 1, 0);
        PlayerFleet transitCarrier = carrierFleet("Carrier Transit", FleetStatus.IN_TRANSIT, EXPLORER1, 5, 1, 1, 1, 0);

        CampaignSnapshot snap = withBodyInfo(
                withIntelSnapshot(
                        base,
                        catalogue,
                        50_000L,
                        0,
                        Map.of("earthling", 2),
                        Map.of(),
                        Map.of(),
                        List.of(
                                galleonAtExplorer1,
                                carrierAtParent,
                                carrierAtOtherBody,
                                carrierAtForeign,
                                transitCarrier),
                        List.of(new GarrisonSeed("sun.p3", true, 5, 0, 0, 0, 5, 0, 0, 0)),
                        StoryClockState.empty(),
                        Map.of(),
                        Map.of("mirach", 1, "sun", 1),
                        List.of("sun.p3"),
                        "COMMAND_ROOM"),
                "sun.p3",
                29);
        loadSlot1(session, storage, snap);

        // 1) Dock ship at mirach.p2.m1 -> line 21 first with missile & destroyer STILL UNKNOWN!
        submit(session, new GameCommand.OpenFleetControl());
        submit(session, new GameCommand.SelectFleetGroup("1"));
        assertThat(submit(session, new GameCommand.ToggleFleetLaunchOrDock("1")).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(active(session).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.StoryMessageLine.class,
                        m -> assertThat(m.lineNumber()).isEqualTo(21));
        assertThat(researchKnowledge(active(session), "missile")).isEqualTo(ResearchKnowledge.UNKNOWN);
        assertThat(researchKnowledge(active(session), "destroyer")).isEqualTo(ResearchKnowledge.UNKNOWN);

        // ACK line 21 -> BOTH offered FOR_ANALYSIS and line 36 emitted!
        submit(
                session,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(session).pendingNotice())));
        assertThat(researchKnowledge(active(session), "missile")).isEqualTo(ResearchKnowledge.FOR_ANALYSIS);
        assertThat(researchKnowledge(active(session), "destroyer")).isEqualTo(ResearchKnowledge.FOR_ANALYSIS);
        assertThat(active(session).pendingNotice())
                .isInstanceOfSatisfying(
                        PendingNoticeView.StoryMessageLine.class,
                        m -> assertThat(m.lineNumber()).isEqualTo(36));

        // ACK line 36 -> Scene 4!
        submit(
                session,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(session).pendingNotice())));
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_SCENE);
        assertThat(active(session).economy().diplomacy().activeAlienScene()).isEqualTo(4);
        submit(session, new GameCommand.DismissAlienScene());

        // 2) Carried deployments from Star Map:
        // Normal sat on foreign sun.p3 loses contact and does NOT install satellite, but consumes 1 from Carrier C.
        submit(session, new GameCommand.OpenStarMap());
        submit(session, new GameCommand.DeployCarriedSatellite("sun.p3"));
        assertThat(active(session).pendingNotice()).isInstanceOfSatisfying(PendingNoticeView.CampaignAlert.class, a -> {
            assertThat(a.text()).isEqualTo(LocalisedText.of(TextKey.NOTICE_SATELLITE_LOST, Map.of("body", "sun.p3")));
        });
        submit(
                session,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(session).pendingNotice())));
        assertThat(active(session).economy().recon().bodySatellites().getOrDefault("sun.p3", SatelliteState.NONE))
                .isEqualTo(SatelliteState.NONE);

        // Spy Satellite on sun.p3 -> SatelliteState.SPY, preserves Info = 29; Spy Ship refused at Info 29!
        submit(session, new GameCommand.DeploySpySatellite("sun.p3"));
        assertThat(active(session).economy().recon().bodySatellites()).containsEntry("sun.p3", SatelliteState.SPY);
        assertThat(bodyInfo(active(session), "sun.p3")).isEqualTo(29);
        assertThat(submit(session, new GameCommand.DeploySpyShip("sun.p3")).status())
                .isEqualTo(CommandStatus.REJECTED);

        // Solar Satellite on Home -> increases solarSatellites up to cap 5; 6th rejects!
        for (int i = 0; i < 5; i++) {
            var solarOutcome = submit(session, new GameCommand.DeploySolarSatellite("amnesty.p5"));
            assertThat(solarOutcome.status())
                    .withFailMessage("Solar sat deploy #%d rejected: %s", i, solarOutcome.detail())
                    .isEqualTo(CommandStatus.APPLIED);
        }
        assertThat(findBody(active(session), "amnesty.p5").solarSatellites()).isEqualTo(5);
        assertThat(submit(session, new GameCommand.DeploySolarSatellite("amnesty.p5"))
                        .status())
                .isEqualTo(CommandStatus.REJECTED);

        // Same-parent Carrier A on mirach.p2 qualifies to deploy Spy Sat on moon mirach.p2.m1!
        assertThat(submit(session, new GameCommand.DeploySpySatellite("mirach.p2.m1"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(active(session).economy().recon().bodySatellites())
                .containsEntry("mirach.p2.m1", SatelliteState.SPY);

        // 3) Spy Ship admitted at Info 30, refused at duplicate deploy:
        CampaignSnapshot spyShipSnap = withBodyInfo(captureSnapshot(session, storage, 2), "sun.p3", 30);
        loadSlot1(session, storage, spyShipSnap);
        submit(session, new GameCommand.OpenStarMap());
        assertThat(submit(session, new GameCommand.DeploySpyShip("sun.p3")).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(findBody(active(session), "sun.p3").spyShips()).isEqualTo(1);
        assertThat(submit(session, new GameCommand.DeploySpyShip("sun.p3")).status())
                .isEqualTo(CommandStatus.REJECTED);

        // Theft timer 1 -> 0 emits line 1 -> ACK enters Scene 9; Galleon idea holds at 10 when trade-ship != DONE.
        CampaignSnapshot theftAndGalleon = withGalleonAndTheft(snap, 1, 1);
        loadSlot1(session, storage, theftAndGalleon);
        submit(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        submit(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
        assertThat(active(session).pendingNotice()).isInstanceOf(PendingNoticeView.SatelliteTheft.class);
        submit(
                session,
                new GameCommand.AcknowledgeNotice(noticeIdOf(active(session).pendingNotice())));
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_SCENE);
        assertThat(active(session).economy().diplomacy().activeAlienScene()).isEqualTo(9);
        assertThat(researchKnowledge(active(session), "galleon")).isEqualTo(ResearchKnowledge.UNKNOWN);
        assertThat(captureSnapshot(session, storage, 2).inventions().stream()
                        .filter(i -> i.id().value().equals("galleon"))
                        .findFirst()
                        .orElseThrow()
                        .ideaHours())
                .isEqualTo(10);

        // Assault guard re-checks: stationary Army at sun.p3 with Info 39 rejected; Fighter grade 1 rejected;
        // Allied relation 6 rejected; Fighter grade 2 & Info 40 & relation 2 applied!
        loadSlot1(session, storage, withArmyAtSun3(withBodyInfo(snap, "sun.p3", 39), 2, 2));
        submit(session, new GameCommand.OpenStarMap());
        assertThat(submit(session, new GameCommand.InitiateGroundAssault("1", "sun.p3"))
                        .reason())
                .isEqualTo(RejectionReason.ASSAULT_NOT_AUTHORISED);

        loadSlot1(session, storage, withArmyAtSun3(withBodyInfo(snap, "sun.p3", 40), 1, 2));
        submit(session, new GameCommand.OpenStarMap());
        assertThat(submit(session, new GameCommand.InitiateGroundAssault("1", "sun.p3"))
                        .reason())
                .isEqualTo(RejectionReason.FIGHTER_UNSKILLED_FOR_GROUND);

        loadSlot1(session, storage, withArmyAtSun3(withBodyInfo(snap, "sun.p3", 40), 2, 6));
        submit(session, new GameCommand.OpenStarMap());
        assertThat(submit(session, new GameCommand.InitiateGroundAssault("1", "sun.p3"))
                        .reason())
                .isEqualTo(RejectionReason.ASSAULT_NOT_AUTHORISED);

        loadSlot1(session, storage, withArmyAtSun3(withBodyInfo(snap, "sun.p3", 40), 2, 2));
        submit(session, new GameCommand.OpenStarMap());
        assertThat(submit(session, new GameCommand.InitiateGroundAssault("1", "sun.p3"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
    }

    @Test
    @DisplayName("Hourly civil and reconnaissance balancing preserves deployed orbital solar satellites")
    void hourlyBalancePreservesDeployedOrbitalSolarSatellites() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.override(CoreTestCatalogues.campaign())
                .withFacilityEnergyDemand("mine", 3_000)
                .build();
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(
                catalogue, CoreTestCatalogues.standardSeed(catalogue), ImprovementSelections.allOff(), 31L, storage);
        CampaignSnapshot base = seedManualSlot1(session, storage);

        PlayerFleet carrierAtHome = carrierFleet("Solar Carrier", FleetStatus.ORBITING, HOME, 0, 0, 0, 0, 2);
        CampaignSnapshot snap = withHomeFacility(
                withIntelSnapshot(
                        base,
                        catalogue,
                        50_000L,
                        0,
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        List.of(carrierAtHome),
                        List.of(),
                        StoryClockState.empty(),
                        Map.of(),
                        Map.of(),
                        List.of(),
                        "COMMAND_ROOM"),
                "mine",
                12,
                12,
                false);
        loadSlot1(session, storage, snap);

        submit(session, new GameCommand.OpenStarMap());
        assertThat(submit(session, new GameCommand.DeploySolarSatellite(HOME)).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(findBody(active(session), HOME).solarSatellites()).isEqualTo(1);
        assertThat(active(session).economy().facilities().stream()
                        .filter(f -> HOME.equals(f.bodyId()) && "mine".equals(f.typeId()))
                        .findFirst()
                        .orElseThrow()
                        .powered())
                .isTrue();

        advanceHours(session, 1);

        assertThat(findBody(active(session), HOME).solarSatellites()).isEqualTo(1);
        assertThat(active(session).economy().facilities().stream()
                        .filter(f -> HOME.equals(f.bodyId()) && "mine".equals(f.typeId()))
                        .findFirst()
                        .orElseThrow()
                        .powered())
                .isTrue();
    }

    @Test
    @DisplayName(
            "Direct stock satellite deployment rejects Command Room but succeeds from Colony Surface and Fleet Control")
    void deployStockSatelliteAllowsColonySurfaceAndFleetControlWhileRejectingCommandRoom() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(
                catalogue, CoreTestCatalogues.standardSeed(catalogue), ImprovementSelections.allOff(), 53L, storage);
        CampaignSnapshot base = seedManualSlot1(session, storage);

        PlayerFleet escortAtP4 = fleet("Escort", FleetKind.ARMY, FleetStatus.ORBITING, "amnesty.p4", 0, 1, 0);
        CampaignSnapshot snap = withHomeItems(
                withIntelSnapshot(
                        base,
                        catalogue,
                        50_000L,
                        0,
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        List.of(escortAtP4),
                        List.of(),
                        StoryClockState.empty(),
                        Map.of(),
                        Map.of("amnesty", 1),
                        List.of(),
                        "COMMAND_ROOM"),
                Map.of("satellite", 2));
        loadSlot1(session, storage, snap);

        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
        CommandOutcome commandRoomOutcome = submit(session, new GameCommand.DeployStockSatellite("amnesty.p5.m1"));
        assertThat(commandRoomOutcome.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(commandRoomOutcome.reason()).isEqualTo(RejectionReason.WRONG_PHASE);

        assertThat(submit(session, new GameCommand.SelectBody("amnesty.p5.m1")).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.OpenColonySurface()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COLONY_SURFACE);
        assertThat(submit(session, new GameCommand.DeployStockSatellite("amnesty.p5.m1"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(active(session).economy().homeItemStock().getOrDefault("satellite", 0))
                .isEqualTo(1);
        assertThat(active(session).economy().recon().bodySatellites())
                .containsEntry("amnesty.p5.m1", SatelliteState.REGULAR);

        assertThat(submit(session, new GameCommand.OpenFleetControl()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.FLEET_CONTROL);
        assertThat(submit(session, new GameCommand.DeployStockSatellite("amnesty.p4"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(active(session).economy().homeItemStock().getOrDefault("satellite", 0))
                .isZero();
        assertThat(active(session).economy().recon().bodySatellites())
                .containsEntry(
                        "amnesty.p4", new SatelliteState.TheftCooldown(SatelliteState.INITIAL_THEFT_COOLDOWN_POINTS));
    }

    @Test
    @DisplayName(
            "OpenLocalActor accepts hyphenated wire keys (spy-hunter, bounty-hunter, mka-contact) and SpaceLocalView exposes localFlags across Bartender intro")
    void openLocalActorAcceptsHyphenatedWireKeysAndSpaceLocalViewExposesLocalFlags() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(
                catalogue, CoreTestCatalogues.standardSeed(catalogue), ImprovementSelections.allOff(), 53L, storage);
        CampaignSnapshot base = seedManualSlot1(session, storage);

        CampaignSnapshot seeded = withIntelSnapshot(
                base,
                catalogue,
                100_000L,
                4,
                Map.of("morgrul", 2, "kall", 6, "phelonian", 4),
                Map.of(
                        LocalActor.SPY,
                        2,
                        LocalActor.SPY_HUNTER,
                        0,
                        LocalActor.BARTENDER,
                        0,
                        LocalActor.BOUNTY_HUNTER,
                        0,
                        LocalActor.MKA_CONTACT,
                        0),
                Map.of(),
                List.of(),
                List.of(),
                StoryClockState.empty(),
                Map.of(),
                Map.of("mirach", -1),
                List.of(),
                "COMMAND_ROOM");
        loadSlot1(session, storage, seeded);

        assertThat(submit(session, new GameCommand.OpenSpaceLocal()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(active(session).economy().spaceLocal().localFlags()).isEmpty();

        // Hyphenated wire keys sent by DiplomacyAndLocalInput must resolve cleanly alongside enum names.
        var spyHunterOpen = submit(session, new GameCommand.OpenLocalActor(LocalActor.SPY_HUNTER));
        assertThat(spyHunterOpen.status())
                .withFailMessage("OpenLocalActor('spy-hunter'): %s", spyHunterOpen)
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(active(session).economy().spaceLocal().pendingOffer())
                .isInstanceOfSatisfying(
                        SpaceLocalView.PendingOfferView.Active.class,
                        offer -> assertThat(offer.actor()).isEqualTo(LocalActor.SPY_HUNTER));
        assertThat(submit(session, new GameCommand.ChooseLocalQuestion(1)).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.AcknowledgeLocalReply()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(active(session).economy().spaceLocal().hasFlag(SpaceLocalFlag.SPY_HUNTER_INTRODUCED))
                .isTrue();

        var bountyOpen = submit(session, new GameCommand.OpenLocalActor(LocalActor.BOUNTY_HUNTER));
        assertThat(bountyOpen.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.CloseLocalDialogue()).status())
                .isEqualTo(CommandStatus.APPLIED);

        var mkaOpen = submit(session, new GameCommand.OpenLocalActor(LocalActor.MKA_CONTACT));
        assertThat(mkaOpen.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.CloseLocalDialogue()).status())
                .isEqualTo(CommandStatus.APPLIED);

        // Bartender intro (q7 -> q9 -> q10) flips BARTENDER_SPY_HINT_GIVEN and exits to bar.
        assertThat(submit(session, new GameCommand.OpenLocalActor(LocalActor.BARTENDER))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        for (int q : List.of(7, 9, 10)) {
            assertThat(submit(session, new GameCommand.ChooseLocalQuestion(q)).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(submit(session, new GameCommand.AcknowledgeLocalReply()).status())
                    .isEqualTo(CommandStatus.APPLIED);
        }
        assertThat(active(session).economy().spaceLocal().hasFlag(SpaceLocalFlag.BARTENDER_SPY_HINT_GIVEN))
                .isTrue();
    }

    @ParameterizedTest(name = "Jaanosian {0}, Kall {1}, Phelonian {2} give reply {3}")
    @DisplayName("Both bartender drink paths select news from restored faction relations and return to the bar")
    @CsvSource({"0, 0, 0, 7", "0, 6, 4, 7", "-1, 0, 4, 8", "-1, 6, 0, 8", "-1, 6, 4, 3", "4, 2, 4, 3"})
    void bartenderNews(int jaanosian, int kall, int phelonian, int expectedReply) {
        var catalogue = CoreTestCatalogues.campaign();
        var storage = new SnapshotSaveStorage();
        var session = PlaySession.forSyntheticTesting(
                catalogue, CoreTestCatalogues.standardSeed(catalogue), ImprovementSelections.allOff(), 53L, storage);
        var seeded = withIntelSnapshot(
                seedManualSlot1(session, storage),
                catalogue,
                100_000L,
                4,
                Map.of("jaanosian", jaanosian, "kall", kall, "phelonian", phelonian),
                Map.of(LocalActor.BARTENDER, 0),
                Map.of(),
                List.of(),
                List.of(),
                StoryClockState.empty(),
                Map.of(),
                Map.of(),
                List.of(),
                "COMMAND_ROOM");
        loadSlot1(session, storage, seeded);
        assertThat(submit(session, new GameCommand.OpenSpaceLocal()).status()).isEqualTo(CommandStatus.APPLIED);
        var bar = active(session).economy().spaceLocal();
        for (var path : List.of(List.of(1, 3, 6), List.of(2, 15))) {
            assertThat(submit(session, new GameCommand.OpenLocalActor(LocalActor.BARTENDER))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            for (int question : path) {
                assertThat(submit(session, new GameCommand.ChooseLocalQuestion(question))
                                .status())
                        .isEqualTo(CommandStatus.APPLIED);
                if (question == path.getLast()) {
                    var reply = (SpaceLocalView.PendingOfferView.Active)
                            active(session).economy().spaceLocal().pendingOffer();
                    assertThat(reply.replied()).isTrue();
                    assertThat(reply.replyLine()).as("question %s", question).isEqualTo(expectedReply);
                    assertThat(reply.nextMenuIndex()).isZero();
                }
                assertThat(submit(session, new GameCommand.AcknowledgeLocalReply())
                                .status())
                        .isEqualTo(CommandStatus.APPLIED);
            }
            assertThat(active(session).resources().credits()).isEqualTo(100_000L);
            assertThat(active(session).economy().spaceLocal()).isEqualTo(bar);
        }
    }

    private static CampaignSnapshot seedManualSlot1(PlaySession session, SnapshotSaveStorage storage) {
        assertThat(submit(session, new GameCommand.OpenNewGameSetup()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.AdvanceFromNewGameSetup()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.SelectHero(HeroId.HERO_ONE)).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.OpenCampaignDisk()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(session, new GameCommand.RequestSave(1, "seed")).status())
                .isEqualTo(CommandStatus.APPLIED);
        return storage.snapshotOf(new SaveSlot.ManualSlot(1)).orElseThrow();
    }

    private static CampaignSnapshot captureSnapshot(PlaySession session, SnapshotSaveStorage storage, int slotNumber) {
        NavigationScreen before = session.projection().activeScreen();
        if (before != NavigationScreen.CAMPAIGN_DISK) {
            if (before == NavigationScreen.ALIEN_SCENE) {
                submit(session, new GameCommand.DismissAlienScene());
            }
            submit(session, new GameCommand.OpenCampaignDisk());
        }
        assertThat(submit(session, new GameCommand.RequestSave(slotNumber, "snap"))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        CampaignSnapshot snap =
                storage.snapshotOf(new SaveSlot.ManualSlot(slotNumber)).orElseThrow();
        if (before != NavigationScreen.CAMPAIGN_DISK) {
            submit(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(slotNumber)));
        }
        return snap;
    }

    private static void advanceHours(PlaySession session, int hours) {
        for (int h = 0; h < hours; h++) {
            submit(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
            submit(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
            while (active(session).pendingNotice() instanceof PendingNoticeView pn
                    && !(pn instanceof PendingNoticeView.None)) {
                submit(session, new GameCommand.AcknowledgeNotice(noticeIdOf(pn)));
            }
            if (session.projection().activeScreen() == NavigationScreen.ALIEN_SCENE) {
                submit(session, new GameCommand.DismissAlienScene());
            }
        }
    }

    private static void loadSlot1(PlaySession session, SnapshotSaveStorage storage, CampaignSnapshot snapshot) {
        storage.write(new SaveSlot.ManualSlot(1), SaveKind.MANUAL, snapshot);
        if (session.projection().activeScreen() != NavigationScreen.CAMPAIGN_DISK) {
            if (session.projection().activeScreen() == NavigationScreen.ALIEN_SCENE) {
                submit(session, new GameCommand.DismissAlienScene());
            }
            submit(session, new GameCommand.OpenCampaignDisk());
        }
        var outcome = submit(session, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)));
        assertThat(outcome.status())
                .withFailMessage("Load failed: %s / proj=%s", outcome, session.projection())
                .isEqualTo(CommandStatus.APPLIED);
    }

    private static CommandOutcome submit(PlaySession session, GameCommand command) {
        return session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, command));
    }

    private static CampaignView.Active active(PlaySession session) {
        return (CampaignView.Active) session.projection().campaign();
    }

    private static BodyEconomyView findBody(CampaignView.Active active, String bodyId) {
        return active.economy().bodies().stream()
                .filter(b -> b.bodyId().equals(bodyId))
                .findFirst()
                .orElseThrow();
    }

    private static int bodyInfo(CampaignView.Active active, String bodyId) {
        return active.knownBodies().stream()
                .filter(b -> b.bodyId().equals(bodyId))
                .findFirst()
                .orElseThrow()
                .infoLevel();
    }

    private static ResearchKnowledge researchKnowledge(CampaignView.Active active, String inventionId) {
        return active.economy().research().projects().stream()
                .filter(p -> p.inventionId().equals(inventionId))
                .findFirst()
                .orElseThrow()
                .knowledge();
    }

    private static String noticeIdOf(PendingNoticeView notice) {
        return switch (notice) {
            case PendingNoticeView.IdeaReady i -> i.noticeId();
            case PendingNoticeView.StoryMessageLine m -> m.noticeId();
            case PendingNoticeView.LocalJobReturned l -> l.noticeId();
            case PendingNoticeView.CampaignAlert a -> a.noticeId();
            case PendingNoticeView.FirstContact f -> f.noticeId();
            case PendingNoticeView.SatelliteTheft s -> s.noticeId();
            case PendingNoticeView.MoonExploration m -> m.noticeId();
            case PendingNoticeView.DiscoveryPrompt d -> d.noticeId();
            case PendingNoticeView.ResearchCompleted r -> r.noticeId();
            case PendingNoticeView.ResearchAdvisory r -> r.noticeId();
            case PendingNoticeView.ColonyFounded c -> c.noticeId();
            case PendingNoticeView.ReconNotice r -> r.noticeId();
            case PendingNoticeView.CourseCompleted c -> c.noticeId();
            case PendingNoticeView.CivilNotice c -> c.noticeId();
            case PendingNoticeView.None _ -> throw new AssertionError("Expected pending notice, got None");
        };
    }

    private record GarrisonSeed(
            String bodyId, boolean principal, int hunter, int sf, int dest, int cr, int tr, int tn, int ac, int ml) {}

    private static CampaignSnapshot withIntelSnapshot(
            CampaignSnapshot base,
            DefinitionCatalogue catalogue,
            long credits,
            int homeEnergon,
            Map<String, Integer> relations,
            Map<LocalActor, Integer> localAvailabilityOverrides,
            Map<String, Set<String>> factionCapabilityKeys,
            List<PlayerFleet> playerFleets,
            List<GarrisonSeed> garrisonSeeds,
            StoryClockState clocks,
            Map<String, List<ForeignForce>> extraForces,
            Map<String, Integer> systemKnowledgeOverrides,
            List<String> extraFoundedBodies,
            String screenName) {
        return CampaignSnapshotFixture.mutate(base, f -> {
            f.capturedRevision(base.capturedRevision() + 1)
                    .credits(credits)
                    .homeOres(new OreAmounts(0, homeEnergon, 0, 0, 0, 0))
                    .opportunityCounter(0)
                    .continuation(ContinuationKind.AWAITING_INPUT)
                    .admittedPhase(Phase.WAITING)
                    .activeScreenRunning(screenName)
                    .storyClocks(clocks)
                    .interaction(new SettledInteraction.None())
                    .selectedMobileFleet(playerFleets.isEmpty() ? "" : "1")
                    .setFleetAccess(true, List.of(true, true, true, true))
                    .clearPendingForeignLaunch()
                    .clearPlayerFleets()
                    .clearGarrisons()
                    .clearForeignForces()
                    .resetAllFactions(catalogue, FactionRelation.UNCONTACTED, Map.of(), Map.of());
            if (base.strategic().forces().localForces().isEmpty()) {
                f.upsertLocalForce(HOME, Map.of(UnitClass.HUNTER, 2));
            }
            relations.forEach((fid, code) -> {
                var caps = new LinkedHashSet<UnitClass>();
                for (String key : factionCapabilityKeys.getOrDefault(fid, Set.of())) {
                    caps.add(UnitClass.fromKey(key).orElseThrow());
                }
                f.setFactionRelation(fid, "", true, toRelation(code));
                f.setFactionCapabilities(fid, caps);
            });
            f.setPlayerHolding(HOME, true);
            if (relations.containsKey("phelonian")) {
                f.setForeignHolding("phoenix.p5", "phelonian", true);
            }
            for (GarrisonSeed gs : garrisonSeeds) {
                if ("sun.p3".equals(gs.bodyId())) {
                    f.setForeignHolding(gs.bodyId(), "earthling", gs.principal());
                }
                f.upsertGarrison(
                        gs.bodyId(),
                        Map.of(
                                UnitClass.HUNTER, gs.hunter(),
                                UnitClass.STARFIGHTER, gs.sf(),
                                UnitClass.DESTROYER, gs.dest(),
                                UnitClass.CRUISER, gs.cr(),
                                UnitClass.TROOPER, gs.tr(),
                                UnitClass.BATTLE_TANK, gs.tn(),
                                UnitClass.AIRCRAFT, gs.ac(),
                                UnitClass.MISSILE_LAUNCHER, gs.ml()));
            }
            f.replacePlayerFleets(playerFleets);
            extraForces.forEach((fid, rows) -> {
                for (int i = 0; i < rows.size(); i++) {
                    ForeignForce ff = rows.get(i);
                    f.upsertForeignForce(
                            String.valueOf(i + 1),
                            fid,
                            ff.location().map(loc -> loc.taggedKey()).orElse(""),
                            ff.mission(),
                            ff.nextMission(),
                            ff.activity(),
                            ff.travel(),
                            ff.timer(),
                            ff.units().counts());
                }
            });
            if (base.strategic().records().localAvailability().isEmpty()) {
                SpaceLocalState.initial().availabilityMap().forEach(f::setLocalAvailability);
            }
            localAvailabilityOverrides.forEach(f::setLocalAvailability);
            if (base.strategic().records().colonies().stream().noneMatch(c -> HOME.equals(c.body()) && c.founded())) {
                f.setColonyRecord(HOME, true, 10_000, 40, 3, 50.0, ColonyHazardState.NONE, 0);
            }
            for (String extra : extraFoundedBodies) {
                if (base.strategic().records().colonies().stream()
                        .noneMatch(c -> extra.equals(c.body()) && c.founded())) {
                    f.setColonyRecord(extra, true, 10_000, 40, 3, 50.0, ColonyHazardState.NONE, 0);
                }
            }
            systemKnowledgeOverrides.forEach((sysId, code) -> {
                SystemKnowledge sk = code < 0
                        ? SystemKnowledge.HIDDEN
                        : (code == 0 ? SystemKnowledge.DISCOVERED : SystemKnowledge.EXPLORED);
                f.setSystemKnowledge(sysId, sk);
                if (sk.isOpen()) {
                    for (var sys : catalogue.systems()) {
                        if (sysId.equals(sys.id().value())) {
                            for (var p : sys.planets()) {
                                f.revealPlanetIfHidden(p.taggedKey(), PlanetKnowledge.DISCOVERED);
                            }
                        }
                    }
                }
            });
            for (var bd : catalogue.bodies()) {
                boolean exists = base.universe().bodies().stream()
                        .anyMatch(bk -> bk.body().equals(bd.location()));
                if (!exists) {
                    f.setBodyKnowledge(bd.location().taggedKey(), false, 0, false);
                }
            }
        });
    }

    private static PlayerFleet fleet(
            String name, FleetKind kind, FleetStatus status, String bodyId, int leg1, int slot0, int slot1) {
        var counts = new EnumMap<UnitClass, Integer>(UnitClass.class);
        if (slot0 > 0) {
            counts.put(UnitClass.HUNTER, slot0);
        }
        if (slot1 > 0) {
            counts.put(UnitClass.STARFIGHTER, slot1);
        }
        return CoreForceBuilders.fleet(name, kind, status, bodyId, 0, 0, leg1, counts, Map.of());
    }

    private static PlayerFleet carrierFleet(
            String name, FleetStatus status, String bodyId, int leg1, int sat, int spySat, int spyShip, int solar) {
        return CoreForceBuilders.fleet(
                name,
                FleetKind.CARRIER,
                status,
                bodyId,
                0,
                0,
                leg1,
                Map.of(UnitClass.HUNTER, 1),
                Map.of(UnitClass.HUNTER, List.of(sat, spySat, spyShip, solar)));
    }

    private static ForeignForce foreignForce(
            String bodyId,
            int mission,
            int activity,
            int nextMission,
            int travel,
            int hunter,
            int sf,
            int dest,
            int cr) {
        return CoreForceBuilders.foreignForce(
                bodyId,
                ForeignForceMission.values()[mission],
                ForeignForceActivity.values()[activity],
                ForeignForceMission.values()[nextMission],
                0,
                travel,
                Map.of(
                        UnitClass.HUNTER, hunter,
                        UnitClass.STARFIGHTER, sf,
                        UnitClass.DESTROYER, dest,
                        UnitClass.CRUISER, cr));
    }

    private static CampaignSnapshot withMorgrulTravel(CampaignSnapshot snap, int travel) {
        return CampaignSnapshotFixture.mutate(snap, f -> {
            ForeignForce ff = snap.strategic().forces().foreignForces().stream()
                    .filter(e -> "morgrul".equals(e.id().ownerScope()) && e.id().sequence() == 1L)
                    .map(e -> e.value())
                    .findFirst()
                    .orElseThrow();
            f.upsertForeignForce(
                    "1",
                    "morgrul",
                    ff.location().map(loc -> loc.taggedKey()).orElse(""),
                    ForeignForceMission.STATIONED,
                    ForeignForceMission.STATIONED,
                    ForeignForceActivity.STATIONED,
                    0,
                    travel,
                    ff.units().counts());
        });
    }

    private static CampaignSnapshot withOpportunityCounter(CampaignSnapshot snap, int counter) {
        return CampaignSnapshotFixture.mutate(
                snap,
                f -> f.opportunityCounter(counter)
                        .continuation(ContinuationKind.AWAITING_INPUT)
                        .admittedPhase(Phase.WAITING)
                        .activeScreenRunning("COMMAND_ROOM"));
    }

    private static CampaignSnapshot reopenTalk7(CampaignSnapshot cur, int homeEnergon, int menu) {
        return CampaignSnapshotFixture.mutate(
                cur,
                f -> f.interaction(new SettledInteraction.AlienTalk(7, menu, false, 0, 0, 0))
                        .homeOres(new OreAmounts(0, homeEnergon, 0, 0, 0, 0))
                        .activeScreen("ALIEN_TALK", cur.admittedContext()));
    }

    private static CampaignSnapshot setLocalFlags(CampaignSnapshot snap, Set<SpaceLocalFlag> flags) {
        return CampaignSnapshotFixture.mutate(snap, f -> f.setLocalFlags(flags));
    }

    private static CampaignSnapshot withBodyInfo(CampaignSnapshot snap, String bodyId, int infoLevel) {
        return CampaignSnapshotFixture.mutate(snap, f -> f.setBodyKnowledge(bodyId, true, infoLevel, false));
    }

    private static CampaignSnapshot withHomeFacility(
            CampaignSnapshot snap, String facilityTypeId, int column, int row, boolean powered) {
        return CampaignSnapshotFixture.mutate(
                snap, f -> f.addFacility(HOME, facilityTypeId, column, row, 0, 100, powered, 0, 0, powered ? 100 : 0));
    }

    private static CampaignSnapshot withGalleonAndTheft(CampaignSnapshot snap, int theftTimer, int galleonHours) {
        return CampaignSnapshotFixture.mutate(
                snap,
                f -> f.markInvention("galleon", ResearchKnowledge.UNKNOWN, galleonHours)
                        .markInvention("trade-ship", ResearchKnowledge.AVAILABLE, 0)
                        .appointRole(StaffRole.BUILDER, "arwen-nielson", 0)
                        .appointRole(StaffRole.DEVELOPER, "sapphire-fox", 10)
                        .editEconomy(eco -> eco.toBuilder()
                                .satelliteTheftDone(false)
                                .satelliteTheftTimer(theftTimer)
                                .build()));
    }

    private static CampaignSnapshot withArmyAtSun3(CampaignSnapshot snap, int fighterGrade, int earthlingRelation) {
        return CampaignSnapshotFixture.mutate(
                snap,
                f -> f.setFactionRelation("earthling", "", true, toRelation(earthlingRelation))
                        .setForeignHolding("sun.p3", "earthling", true)
                        .clearPlayerFleets()
                        .upsertArmyFleet(
                                "1",
                                "Strike Army",
                                FleetStatus.ORBITING,
                                "sun.p3",
                                0,
                                Map.of(UnitClass.HUNTER, 5, UnitClass.TROOPER, 10))
                        .selectedMobileFleet("1")
                        .appointRole(
                                StaffRole.FIGHTER,
                                fighterGrade >= 2 ? "kyle-douglas" : "michael-james",
                                fighterGrade >= 2 ? 20 : 10));
    }

    private static CampaignSnapshot withHomeItems(CampaignSnapshot snap, Map<String, Integer> items) {
        return CampaignSnapshotFixture.mutate(
                snap,
                f -> f.editOpeningRecords(rec -> rec.toBuilder().items(items).build()));
    }

    private static IntelligenceReportLevel factionReportLevel(StrategicState strategic, String factionId) {
        return strategic.politics().factions().stream()
                .filter(fac -> factionId.equals(fac.id().value()))
                .findFirst()
                .orElseThrow()
                .intelligenceReportLevel();
    }

    private static ForeignForce foreignForce(StrategicState strategic, String factionId, long forceNumber) {
        return strategic.forces().foreignForces().stream()
                .filter(e -> factionId.equals(e.id().ownerScope()) && e.id().sequence() == forceNumber)
                .map(e -> e.value())
                .findFirst()
                .orElseThrow();
    }

    private static FactionRelation toRelation(int code) {
        return switch (code) {
            case -1 -> FactionRelation.ELIMINATED;
            case 0 -> FactionRelation.UNCONTACTED;
            case 1, 2 -> FactionRelation.HOSTILE;
            case 3, 4 -> FactionRelation.NEUTRAL;
            case 6 -> FactionRelation.ALLIED;
            default -> throw new IllegalArgumentException("Unexpected relation code: " + code);
        };
    }
}
