package org.openreunion.io.save;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.LocalActor;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SpaceLocalFlag;
import org.openreunion.model.SpyReportKind;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.CampaignSnapshot.InventionEntry;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.RetainedEconomyState.PersonnelSnapshot;
import org.openreunion.persistence.RetainedEconomyState.SpaceLocalSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SettledInteraction;
import org.openreunion.persistence.StoryClockState;
import org.openreunion.persistence.StrategicState;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.spacelocal.ActiveLocalJob;
import org.openreunion.spacelocal.PendingLocalOffer;
import org.openreunion.spacelocal.PirateDealCatalogue;
import org.openreunion.spacelocal.PirateDealWindow;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.Context;
import org.openreunion.time.OpportunityGate.Phase;

class RigelToEarthPersistenceTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final SystemId RIGEL = new SystemId("rigel");
    private static final SystemId SUN = new SystemId("sun");
    private static final BodyRef EARTH_BODY = BodyRef.planet(SUN, 3);
    private static final BodyRef AMNESTY_P5 = BodyRef.planet(new SystemId("amnesty"), 5);

    private static final FactionId JAANOSIAN = new FactionId("jaanosian");
    private static final FactionId KALL = new FactionId("kall");
    private static final FactionId MORGRUL = new FactionId("morgrul");
    private static final FactionId PHELONIAN = new FactionId("phelonian");
    private static final FactionId SYONIAN = new FactionId("syonian");
    private static final FactionId ERAN = new FactionId("eran");
    private static final FactionId EARTHLING = new FactionId("earthling");

    private static final InventionId COMMUNICATOR = new InventionId("communicator");
    private static final InventionId HYPERSPACE_DRIVE = new InventionId("hyperspace-drive");
    private static final InventionId HUNTER = new InventionId("hunter");
    private static final InventionId LASER_CANNON = new InventionId("laser-cannon");
    private static final InventionId PIRATE_SHIP = new InventionId("pirate-ship");
    private static final InventionId BATTLE_TANK = new InventionId("battle-tank");
    private static final InventionId STARFIGHTER = new InventionId("starfighter");
    private static final InventionId ENERGY_SHIELD = new InventionId("energy-shield");

    @Test
    @DisplayName(
            "NativeSaveCodec round-trips Syonian Talk 10 choice-ready menus 1..6 and locked replies 2..7 under closed RULE_SET_REVISION 1")
    void roundTripsSyonianTalkTenChoiceReadyAndLockedStates() {
        for (int menu = 1; menu <= 6; menu++) {
            CampaignSnapshot choiceReady = buildSnapshot(
                    basePolitics().withRelation(SYONIAN, FactionRelation.ALLIED),
                    Map.of(),
                    ResearchKnowledge.UNKNOWN,
                    ResearchKnowledge.UNKNOWN,
                    -1,
                    emptySpaceLocal(),
                    new SettledInteraction.AlienTalk(10, menu, false, 0, 0, 0),
                    "ALIEN_TALK",
                    5);
            byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, choiceReady);
            assertThat(new String(encoded, StandardCharsets.UTF_8)).doesNotContain("\"selectedQuestion\"");
            CampaignSnapshot decoded =
                    NativeSaveCodec.decode(encoded, CATALOGUE).snapshot();
            assertThat(decoded).isEqualTo(choiceReady);
            assertThat(decoded.ruleSetRevision()).isEqualTo(1);
        }

        record LockedCase(int menu, int question, int replyLine, int nextMenu) {}
        for (LockedCase c : List.of(
                new LockedCase(1, 1, 2, 2),
                new LockedCase(2, 2, 3, 3),
                new LockedCase(3, 3, 4, 4),
                new LockedCase(4, 4, 5, 5),
                new LockedCase(5, 5, 6, 6))) {
            CampaignSnapshot lockedPreReveal = buildSnapshot(
                    basePolitics().withRelation(SYONIAN, FactionRelation.ALLIED),
                    Map.of(),
                    ResearchKnowledge.UNKNOWN,
                    ResearchKnowledge.UNKNOWN,
                    -1,
                    emptySpaceLocal(),
                    new SettledInteraction.AlienTalk(10, c.menu(), true, c.question(), c.replyLine(), c.nextMenu()),
                    "ALIEN_TALK",
                    6);
            byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, lockedPreReveal);
            assertThat(new String(encoded, StandardCharsets.UTF_8)).contains("\"selectedQuestion\":" + c.question());
            assertThat(NativeSaveCodec.decode(encoded, CATALOGUE).snapshot()).isEqualTo(lockedPreReveal);
        }

        CampaignSnapshot lockedQ6 = buildSnapshot(
                basePolitics()
                        .withRelation(SYONIAN, FactionRelation.ALLIED)
                        .withRelation(EARTHLING, FactionRelation.UNCONTACTED),
                Map.of(LocalActor.BOUNTY_HUNTER, 2),
                ResearchKnowledge.UNKNOWN,
                ResearchKnowledge.DONE,
                0,
                emptySpaceLocal(),
                new SettledInteraction.AlienTalk(10, 6, true, 6, 7, 0),
                "ALIEN_TALK",
                6);
        byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, lockedQ6);
        CampaignSnapshot decoded = NativeSaveCodec.decode(encoded, CATALOGUE).snapshot();
        assertThat(decoded).isEqualTo(lockedQ6);
        assertThat(decoded.universe().systems()).containsEntry(SUN, SystemKnowledge.DISCOVERED);
        assertThat(findInvention(decoded, ENERGY_SHIELD).knowledge()).isEqualTo(ResearchKnowledge.DONE);
        assertThat(decoded.strategic().politics().relationOf(EARTHLING)).isEqualTo(FactionRelation.UNCONTACTED);
        assertThat(decoded.strategic().records().localAvailability()).containsEntry(LocalActor.BOUNTY_HUNTER, 2);
    }

    @Test
    @DisplayName(
            "NativeSaveCodec round-trips Talk 5/9, Bounty Hunter menus and jobs, clamped post-Bounty Earth, MKA exit locks, Spy quotes, and Pirate deals")
    void roundTripsLateSettledInteractionsSpaceLocalAndPostBountyReturn() {
        // Talk 5 locked q4 requires contacted Kall, starfighter != UNKNOWN, and >= 10 starfighter items.
        CampaignSnapshot talk5Base = buildSnapshot(
                basePolitics().withRelation(KALL, FactionRelation.HOSTILE),
                Map.of(),
                ResearchKnowledge.FOR_ANALYSIS,
                ResearchKnowledge.UNKNOWN,
                -1,
                emptySpaceLocal(),
                new SettledInteraction.AlienTalk(5, 4, true, 4, 5, 0),
                "ALIEN_TALK",
                3);
        CampaignSnapshot talk5Locked = customiseSnapshot(
                talk5Base,
                Map.of(),
                Map.of(STARFIGHTER.value(), 10),
                talk5Base.strategic().forces(),
                talk5Base.strategic().economy().personnel(),
                StoryClockState.empty());
        assertThat(NativeSaveCodec.decode(NativeSaveCodec.encode(SaveKind.MANUAL, talk5Locked), CATALOGUE)
                        .snapshot())
                .isEqualTo(talk5Locked);

        // Talk 9 locked q3 requires active antares warning window, eran==6, and ERAN==2.
        StoryClockState talk9Clocks = StoryClockState.builder()
                .antaresWarned(true)
                .antaresRescueTalkArmed(false)
                .antaresDestroyed(false)
                .antaresDestroyTimer(566)
                .build();
        CampaignSnapshot talk9Base = buildSnapshot(
                basePolitics().withRelation(ERAN, FactionRelation.ALLIED),
                Map.of(LocalActor.ERAN, 2),
                ResearchKnowledge.DONE,
                ResearchKnowledge.UNKNOWN,
                0,
                emptySpaceLocal(),
                new SettledInteraction.AlienTalk(9, 3, true, 3, 4, 0),
                "ALIEN_TALK",
                5);
        CampaignSnapshot talk9Locked = customiseSnapshot(
                talk9Base,
                Map.of(),
                Map.of(),
                talk9Base.strategic().forces(),
                talk9Base.strategic().economy().personnel(),
                talk9Clocks);
        assertThat(NativeSaveCodec.decode(NativeSaveCodec.encode(SaveKind.MANUAL, talk9Locked), CATALOGUE)
                        .snapshot())
                .isEqualTo(talk9Locked);

        // BOUNTY_HUNTER menus 1..6 + locked replies 1..7 + busy away + post-return clamped Earth state.
        record BountyCase(
                boolean flag6,
                boolean flag7,
                boolean flag10,
                Optional<ActiveLocalJob> job,
                Optional<PendingLocalOffer> offer) {}
        var job2 = new ActiveLocalJob.BountyHunt(112);
        List<BountyCase> bountyCases = List.of(
                new BountyCase(
                        false,
                        false,
                        false,
                        Optional.empty(),
                        Optional.of(unansweredOffer(LocalActor.BOUNTY_HUNTER, 1, List.of(1)))),
                new BountyCase(
                        false,
                        false,
                        true,
                        Optional.empty(),
                        Optional.of(lockedOffer(LocalActor.BOUNTY_HUNTER, 1, List.of(1), 1, 2, 0))),
                new BountyCase(
                        false,
                        false,
                        true,
                        Optional.empty(),
                        Optional.of(unansweredOffer(LocalActor.BOUNTY_HUNTER, 6, List.of(7)))),
                new BountyCase(
                        false,
                        false,
                        true,
                        Optional.empty(),
                        Optional.of(lockedOffer(LocalActor.BOUNTY_HUNTER, 6, List.of(7), 7, 7, 0))),
                new BountyCase(
                        true,
                        false,
                        true,
                        Optional.empty(),
                        Optional.of(unansweredOffer(LocalActor.BOUNTY_HUNTER, 2, List.of(2)))),
                new BountyCase(
                        true,
                        false,
                        true,
                        Optional.empty(),
                        Optional.of(lockedOffer(LocalActor.BOUNTY_HUNTER, 2, List.of(2), 2, 3, 4))),
                new BountyCase(
                        true,
                        false,
                        true,
                        Optional.empty(),
                        Optional.of(unansweredOffer(LocalActor.BOUNTY_HUNTER, 4, List.of(3)))),
                new BountyCase(
                        true,
                        false,
                        true,
                        Optional.empty(),
                        Optional.of(lockedOffer(LocalActor.BOUNTY_HUNTER, 4, List.of(3), 3, 4, 5))),
                new BountyCase(
                        true,
                        false,
                        true,
                        Optional.empty(),
                        Optional.of(unansweredOffer(LocalActor.BOUNTY_HUNTER, 5, List.of(4, 5)))),
                new BountyCase(
                        true,
                        true,
                        true,
                        Optional.empty(),
                        Optional.of(lockedOffer(LocalActor.BOUNTY_HUNTER, 5, List.of(4, 5), 5, 6, 0))),
                new BountyCase(
                        true,
                        true,
                        true,
                        Optional.empty(),
                        Optional.of(unansweredOffer(LocalActor.BOUNTY_HUNTER, 3, List.of(6)))),
                new BountyCase(
                        true,
                        false,
                        true,
                        Optional.of(job2),
                        Optional.of(lockedOffer(LocalActor.BOUNTY_HUNTER, 5, List.of(4, 5), 4, 5, 0))),
                new BountyCase(
                        true,
                        true,
                        true,
                        Optional.of(job2),
                        Optional.of(lockedOffer(LocalActor.BOUNTY_HUNTER, 3, List.of(6), 6, 5, 0))),
                new BountyCase(true, true, true, Optional.of(job2), Optional.empty()));
        for (BountyCase bc : bountyCases) {
            Set<SpaceLocalFlag> flags = flagsWith(Map.of(
                    SpaceLocalFlag.MKA_CONTACT_DISCLOSED,
                    bc.flag6(),
                    SpaceLocalFlag.BOUNTY_HUNTER_REFUSED,
                    bc.flag7(),
                    SpaceLocalFlag.BOUNTY_HUNTER_MET,
                    bc.flag10()));
            SpaceLocalSnapshot sl =
                    new SpaceLocalSnapshot(bc.job().map(List::of).orElse(List.of()), flags, bc.offer(), List.of());
            String screen = bc.offer().isPresent() ? "SPACE_LOCAL" : "COMMAND_ROOM";
            SettledInteraction interaction = bc.offer()
                    .<SettledInteraction>map(offer -> new SettledInteraction.SpaceLocal(offer.replied()))
                    .orElseGet(SettledInteraction.None::new);
            CampaignSnapshot snap = buildSnapshot(
                    basePolitics().withRelation(EARTHLING, FactionRelation.HOSTILE),
                    Map.of(LocalActor.BOUNTY_HUNTER, 2),
                    ResearchKnowledge.DONE,
                    ResearchKnowledge.DONE,
                    0,
                    sl,
                    interaction,
                    screen,
                    6);
            byte[] bytes = NativeSaveCodec.encode(SaveKind.MANUAL, snap);
            assertThat(NativeSaveCodec.decode(bytes, CATALOGUE).snapshot()).isEqualTo(snap);
        }

        // Post-return clamped Earth garrison + BOUNTY_HUNTER avail 1.
        CampaignSnapshot postBountyBase = buildSnapshot(
                basePolitics().withRelation(EARTHLING, FactionRelation.HOSTILE),
                Map.of(LocalActor.BOUNTY_HUNTER, 1),
                ResearchKnowledge.DONE,
                ResearchKnowledge.DONE,
                0,
                new SpaceLocalSnapshot(
                        List.of(),
                        flagsWith(Map.of(
                                SpaceLocalFlag.MKA_CONTACT_DISCLOSED, true, SpaceLocalFlag.BOUNTY_HUNTER_MET, true)),
                        Optional.empty(),
                        List.of()),
                new SettledInteraction.None(),
                "COMMAND_ROOM",
                6);
        CampaignSnapshot postBounty = withEarthGarrison(postBountyBase, clampedEarthCounts());
        CampaignSnapshot decodedPostBounty = NativeSaveCodec.decode(
                        NativeSaveCodec.encode(SaveKind.MANUAL, postBounty), CATALOGUE)
                .snapshot();
        assertThat(decodedPostBounty).isEqualTo(postBounty);
        assertThat(decodedPostBounty
                        .strategic()
                        .forces()
                        .garrisonAt(EARTH_BODY)
                        .orElseThrow()
                        .units())
                .isEqualTo(clampedEarthCounts());

        // MKA_CONTACT locked q8, q9, q10 (immediately sets avail 1; q9/q10 set flags[6]=true).
        for (int q : List.of(8, 9, 10)) {
            int reply = q - 2;
            SpaceLocalSnapshot mkaSl = new SpaceLocalSnapshot(
                    List.of(),
                    flagsWith(Map.of(SpaceLocalFlag.MKA_CONTACT_DISCLOSED, q != 8)),
                    Optional.of(lockedOffer(LocalActor.MKA_CONTACT, 5, List.of(8, 9, 10), q, reply, 0)),
                    List.of());
            CampaignSnapshot snap = buildSnapshot(
                    basePolitics().withRelation(EARTHLING, FactionRelation.HOSTILE),
                    Map.of(LocalActor.MKA_CONTACT, 1),
                    ResearchKnowledge.DONE,
                    ResearchKnowledge.DONE,
                    0,
                    mkaSl,
                    new SettledInteraction.SpaceLocal(
                            mkaSl.pendingOffer().orElseThrow().replied()),
                    "SPACE_LOCAL",
                    6);
            assertThat(NativeSaveCodec.decode(NativeSaveCodec.encode(SaveKind.MANUAL, snap), CATALOGUE)
                            .snapshot())
                    .isEqualTo(snap);
        }

        // SPY timed job + PIRATE active window & timed job.
        SpaceLocalSnapshot spySl = new SpaceLocalSnapshot(
                List.of(new ActiveLocalJob.SpyAssignment(85, 3, SpyReportKind.POLITICAL)),
                flagsWith(Map.of(SpaceLocalFlag.SPY_CONTACTED, true)),
                Optional.empty(),
                List.of());
        CampaignSnapshot spySnap = buildSnapshot(
                basePolitics(),
                Map.of(LocalActor.SPY, 2),
                ResearchKnowledge.DONE,
                ResearchKnowledge.DONE,
                0,
                spySl,
                new SettledInteraction.None(),
                "COMMAND_ROOM",
                6);
        assertThat(NativeSaveCodec.decode(NativeSaveCodec.encode(SaveKind.MANUAL, spySnap), CATALOGUE)
                        .snapshot())
                .isEqualTo(spySnap);

        List<PirateDealWindow> windows = PirateDealCatalogue.all().stream()
                .map(def -> def.activateAt(new GameDate(2931, 4, 2, 10)))
                .toList();
        SpaceLocalSnapshot pirateSl = new SpaceLocalSnapshot(
                List.of(new ActiveLocalJob.PirateDeal(80, 1, false)),
                flagsWith(Map.of(
                        SpaceLocalFlag.INFORMER_PIRATE_INTRO_PAID,
                        true,
                        SpaceLocalFlag.PIRATE_DEAL_WINDOWS_OPENED,
                        true)),
                Optional.empty(),
                windows);
        CampaignSnapshot pirateSnap = buildSnapshot(
                basePolitics(),
                Map.of(LocalActor.PIRATE, 2),
                ResearchKnowledge.DONE,
                ResearchKnowledge.DONE,
                0,
                pirateSl,
                new SettledInteraction.None(),
                "COMMAND_ROOM",
                6);
        assertThat(NativeSaveCodec.decode(NativeSaveCodec.encode(SaveKind.MANUAL, pirateSnap), CATALOGUE)
                        .snapshot())
                .isEqualTo(pirateSnap);
    }

    @Test
    @DisplayName(
            "NativeSaveCodec rejects forged AlienTalk preconditions, invalid SpaceLocal actor availability/flags/timers, and forged offer replies via StrictJsonException")
    void rejectsForgedLatePreconditionsAndStates() {
        // 1) Talk 10 uncontacted / forged locked q6 / forged selectedQuestion / invalid reply or menu.
        CampaignSnapshot validTalk10Q6 = buildSnapshot(
                basePolitics().withRelation(SYONIAN, FactionRelation.ALLIED),
                Map.of(LocalActor.BOUNTY_HUNTER, 2),
                ResearchKnowledge.DONE,
                ResearchKnowledge.DONE,
                0,
                emptySpaceLocal(),
                new SettledInteraction.AlienTalk(10, 6, true, 6, 7, 0),
                "ALIEN_TALK",
                6);
        byte[] talk10Bytes = NativeSaveCodec.encode(SaveKind.MANUAL, validTalk10Q6);
        for (Mutation m : List.of(
                new Mutation(
                        "\"id\":\"syonian\",\"intelligenceReportLevel\":\"none\",\"relation\":\"allied\"",
                        "\"id\":\"syonian\",\"intelligenceReportLevel\":\"none\",\"relation\":0"),
                new Mutation("\"sun\":\"discovered\"", "\"sun\":\"hidden\""),
                new Mutation(
                        "{\"id\":\"energy-shield\",\"knowledge\":\"done\"}",
                        "{\"id\":\"energy-shield\",\"knowledge\":\"for-analysis\"}"),
                new Mutation("\"bounty-hunter\":2", "\"bounty-hunter\":1"),
                new Mutation("\"bounty-hunter\":2", "\"bounty-hunter\":0"),
                new Mutation(
                        "\"menuNumber\":6,\"nextMenuNumber\":0,\"phase\":\"locked-reply\",\"replyLine\":7,\"selectedQuestion\":6,\"talkId\":10",
                        "\"menuNumber\":6,\"nextMenuNumber\":0,\"phase\":\"locked-reply\",\"replyLine\":7,\"talkId\":10"),
                new Mutation(
                        "\"menuNumber\":6,\"nextMenuNumber\":0,\"phase\":\"locked-reply\",\"replyLine\":7,\"selectedQuestion\":6,\"talkId\":10",
                        "\"menuNumber\":6,\"nextMenuNumber\":0,\"phase\":\"locked-reply\",\"replyLine\":7,\"selectedQuestion\":1,\"talkId\":10"),
                new Mutation(
                        "\"menuNumber\":6,\"nextMenuNumber\":0,\"phase\":\"locked-reply\",\"replyLine\":7,\"selectedQuestion\":6,\"talkId\":10",
                        "\"menuNumber\":6,\"nextMenuNumber\":0,\"phase\":\"locked-reply\",\"replyLine\":7,\"selectedQuestion\":0,\"talkId\":10"),
                new Mutation(
                        "\"menuNumber\":6,\"nextMenuNumber\":0,\"phase\":\"locked-reply\",\"replyLine\":7,\"selectedQuestion\":6,\"talkId\":10",
                        "\"menuNumber\":7,\"nextMenuNumber\":0,\"phase\":\"locked-reply\",\"replyLine\":7,\"selectedQuestion\":6,\"talkId\":10"),
                new Mutation(
                        "\"menuNumber\":6,\"nextMenuNumber\":0,\"phase\":\"locked-reply\",\"replyLine\":7,\"selectedQuestion\":6,\"talkId\":10",
                        "\"menuNumber\":6,\"nextMenuNumber\":0,\"phase\":\"locked-reply\",\"replyLine\":99,\"selectedQuestion\":6,\"talkId\":10"),
                new Mutation(
                        "\"menuNumber\":6,\"nextMenuNumber\":0,\"phase\":\"locked-reply\",\"replyLine\":7,\"selectedQuestion\":6,\"talkId\":10",
                        "\"menuNumber\":6,\"nextMenuNumber\":5,\"phase\":\"locked-reply\",\"replyLine\":7,\"selectedQuestion\":6,\"talkId\":10"))) {
            byte[] invalid = rechecksum(talk10Bytes, m);
            assertThatThrownBy(() -> NativeSaveCodec.decode(invalid, CATALOGUE))
                    .as("Reject invalid Talk 10 mutation %s", m.to())
                    .isInstanceOf(StrictJsonException.class);
        }

        byte[] talk10ChoiceReadyBytes = NativeSaveCodec.encode(
                SaveKind.MANUAL,
                buildSnapshot(
                        basePolitics().withRelation(SYONIAN, FactionRelation.ALLIED),
                        Map.of(),
                        ResearchKnowledge.UNKNOWN,
                        ResearchKnowledge.UNKNOWN,
                        -1,
                        emptySpaceLocal(),
                        new SettledInteraction.AlienTalk(10, 5, false, 0, 0, 0),
                        "ALIEN_TALK",
                        6));
        for (Mutation m : List.of(
                new Mutation(
                        "\"menuNumber\":5,\"phase\":\"choice-ready\",\"talkId\":10",
                        "\"menuNumber\":5,\"phase\":\"choice-ready\",\"selectedQuestion\":5,\"talkId\":10"),
                new Mutation("\"sun\":\"hidden\"", "\"sun\":\"discovered\""),
                new Mutation(
                        "{\"id\":\"energy-shield\",\"knowledge\":\"unknown\"}",
                        "{\"id\":\"energy-shield\",\"knowledge\":\"for-analysis\"}"),
                new Mutation("\"bounty-hunter\":1", "\"bounty-hunter\":2"))) {
            byte[] invalid = rechecksum(talk10ChoiceReadyBytes, m);
            assertThatThrownBy(() -> NativeSaveCodec.decode(invalid, CATALOGUE))
                    .as("Reject premature Talk 10 mutation %s", m.to())
                    .isInstanceOf(StrictJsonException.class);
        }

        // 2) Talk 5 starfighter / stock / KALL relation / question mismatch, Talk 9 clocks / eran / question mismatch.
        CampaignSnapshot talk5Base = buildSnapshot(
                basePolitics().withRelation(KALL, FactionRelation.HOSTILE),
                Map.of(),
                ResearchKnowledge.DONE,
                ResearchKnowledge.UNKNOWN,
                -1,
                emptySpaceLocal(),
                new SettledInteraction.AlienTalk(5, 4, true, 4, 5, 0),
                "ALIEN_TALK",
                3);
        byte[] talk5Bytes = NativeSaveCodec.encode(
                SaveKind.MANUAL,
                customiseSnapshot(
                        talk5Base,
                        Map.of(),
                        Map.of(STARFIGHTER.value(), 10),
                        talk5Base.strategic().forces(),
                        talk5Base.strategic().economy().personnel(),
                        StoryClockState.empty()));
        for (Mutation m : List.of(
                new Mutation(
                        "{\"id\":\"starfighter\",\"knowledge\":\"done\"}",
                        "{\"id\":\"starfighter\",\"knowledge\":\"unknown\"}"),
                new Mutation("\"starfighter\":10", "\"starfighter\":9"),
                new Mutation(
                        "\"id\":\"kall\",\"intelligenceReportLevel\":\"none\",\"relation\":\"hostile\"",
                        "\"id\":\"kall\",\"intelligenceReportLevel\":\"none\",\"relation\":\"uncontacted\""),
                new Mutation("\"selectedQuestion\":4", "\"selectedQuestion\":5"))) {
            byte[] forgedTalk5 = rechecksum(talk5Bytes, m);
            assertThatThrownBy(() -> NativeSaveCodec.decode(forgedTalk5, CATALOGUE))
                    .as("Reject invalid Talk 5 mutation %s", m.to())
                    .isInstanceOf(StrictJsonException.class);
        }

        StoryClockState talk9Clocks = StoryClockState.builder()
                .antaresWarned(true)
                .antaresRescueTalkArmed(false)
                .antaresDestroyed(false)
                .antaresDestroyTimer(566)
                .build();
        CampaignSnapshot talk9Base = buildSnapshot(
                basePolitics().withRelation(ERAN, FactionRelation.ALLIED),
                Map.of(LocalActor.ERAN, 2),
                ResearchKnowledge.DONE,
                ResearchKnowledge.UNKNOWN,
                0,
                emptySpaceLocal(),
                new SettledInteraction.AlienTalk(9, 3, true, 3, 4, 0),
                "ALIEN_TALK",
                5);
        byte[] talk9Bytes = NativeSaveCodec.encode(
                SaveKind.MANUAL,
                customiseSnapshot(
                        talk9Base,
                        Map.of(),
                        Map.of(),
                        talk9Base.strategic().forces(),
                        talk9Base.strategic().economy().personnel(),
                        talk9Clocks));
        for (Mutation m : List.of(
                new Mutation(
                        "\"id\":\"eran\",\"intelligenceReportLevel\":\"none\",\"relation\":\"allied\"",
                        "\"id\":\"eran\",\"intelligenceReportLevel\":\"none\",\"relation\":\"hostile\""),
                new Mutation("\"eran\":2", "\"eran\":1"),
                new Mutation("\"antaresWarned\":true", "\"antaresWarned\":false"),
                new Mutation("\"antaresDestroyTimer\":566", "\"antaresDestroyTimer\":0"),
                new Mutation("\"selectedQuestion\":3", "\"selectedQuestion\":4"))) {
            byte[] forgedTalk9 = rechecksum(talk9Bytes, m);
            assertThatThrownBy(() -> NativeSaveCodec.decode(forgedTalk9, CATALOGUE))
                    .as("Reject invalid Talk 9 mutation %s", m.to())
                    .isInstanceOf(StrictJsonException.class);
        }

        // 3) BOUNTY_HUNTER locked q6 invariants (flags, availability, job presence/variant, forged offer reply).
        SpaceLocalSnapshot validBountyLocked = new SpaceLocalSnapshot(
                List.of(new ActiveLocalJob.BountyHunt(112)),
                flagsWith(Map.of(
                        SpaceLocalFlag.MKA_CONTACT_DISCLOSED,
                        true,
                        SpaceLocalFlag.BOUNTY_HUNTER_REFUSED,
                        true,
                        SpaceLocalFlag.BOUNTY_HUNTER_MET,
                        true)),
                Optional.of(lockedOffer(LocalActor.BOUNTY_HUNTER, 3, List.of(6), 6, 5, 0)),
                List.of());
        byte[] bountyLockedBytes = NativeSaveCodec.encode(
                SaveKind.MANUAL,
                buildSnapshot(
                        basePolitics().withRelation(EARTHLING, FactionRelation.HOSTILE),
                        Map.of(LocalActor.BOUNTY_HUNTER, 2),
                        ResearchKnowledge.DONE,
                        ResearchKnowledge.DONE,
                        0,
                        validBountyLocked,
                        new SettledInteraction.SpaceLocal(
                                validBountyLocked.pendingOffer().orElseThrow().replied()),
                        "SPACE_LOCAL",
                        6));
        for (Mutation m : List.of(
                new Mutation("\"bounty-hunter\":2", "\"bounty-hunter\":1"),
                new Mutation("\"bounty-hunter\":2", "\"bounty-hunter\":3"),
                new Mutation(
                        "\"localFlags\":[\"bounty-hunter-met\",\"bounty-hunter-refused\",\"mka-contact-disclosed\"]",
                        "\"localFlags\":[\"bounty-hunter-met\",\"bounty-hunter-refused\"]"),
                new Mutation(
                        "\"localFlags\":[\"bounty-hunter-met\",\"bounty-hunter-refused\",\"mka-contact-disclosed\"]",
                        "\"localFlags\":[\"bounty-hunter-met\",\"mka-contact-disclosed\"]"),
                new Mutation(
                        "\"localFlags\":[\"bounty-hunter-met\",\"bounty-hunter-refused\",\"mka-contact-disclosed\"]",
                        "\"localFlags\":[\"bounty-hunter-refused\",\"mka-contact-disclosed\"]"),
                new Mutation("\"kind\":\"bounty-hunt\"", "\"kind\":\"eran-mission\""),
                new Mutation("\"jobs\":[{\"kind\":\"bounty-hunt\",\"remainingHours\":112}]", "\"jobs\":[]"),
                new Mutation("\"questions\":[6]", "\"questions\":[4,5]"),
                new Mutation("\"replyLine\":5", "\"replyLine\":99"),
                new Mutation("\"nextMenuIndex\":0", "\"nextMenuIndex\":4"))) {
            byte[] invalid = rechecksum(bountyLockedBytes, m);
            assertThatThrownBy(() -> NativeSaveCodec.decode(invalid, CATALOGUE))
                    .as("Reject invalid Bounty Hunter locked mutation %s", m.to())
                    .isInstanceOf(StrictJsonException.class);
        }

        // Unanswered BOUNTY_HUNTER pendingOffer cannot coexist with timed job or missing flags.
        SpaceLocalSnapshot unansweredBounty = new SpaceLocalSnapshot(
                List.of(),
                flagsWith(Map.of(SpaceLocalFlag.MKA_CONTACT_DISCLOSED, true, SpaceLocalFlag.BOUNTY_HUNTER_MET, true)),
                Optional.of(unansweredOffer(LocalActor.BOUNTY_HUNTER, 2, List.of(2))),
                List.of());
        byte[] unansweredBountyBytes = NativeSaveCodec.encode(
                SaveKind.MANUAL,
                buildSnapshot(
                        basePolitics().withRelation(EARTHLING, FactionRelation.HOSTILE),
                        Map.of(LocalActor.BOUNTY_HUNTER, 2),
                        ResearchKnowledge.DONE,
                        ResearchKnowledge.DONE,
                        0,
                        unansweredBounty,
                        new SettledInteraction.SpaceLocal(
                                unansweredBounty.pendingOffer().orElseThrow().replied()),
                        "SPACE_LOCAL",
                        6));
        for (Mutation m : List.of(
                new Mutation("\"jobs\":[]", "\"jobs\":[{\"kind\":\"bounty-hunt\",\"remainingHours\":112}]"),
                new Mutation(
                        "\"localFlags\":[\"bounty-hunter-met\",\"mka-contact-disclosed\"]",
                        "\"localFlags\":[\"bounty-hunter-met\"]"),
                new Mutation(
                        "\"localFlags\":[\"bounty-hunter-met\",\"mka-contact-disclosed\"]",
                        "\"localFlags\":[\"mka-contact-disclosed\"]"))) {
            byte[] invalid = rechecksum(unansweredBountyBytes, m);
            assertThatThrownBy(() -> NativeSaveCodec.decode(invalid, CATALOGUE))
                    .as("Reject invalid unanswered Bounty mutation %s", m.to())
                    .isInstanceOf(StrictJsonException.class);
        }

        // 4) MKA_CONTACT locked q6 vs locked q9 availability & mka-contact-disclosed validation.
        SpaceLocalSnapshot mkaQ9 = new SpaceLocalSnapshot(
                List.of(),
                flagsWith(Map.of(SpaceLocalFlag.MKA_CONTACT_DISCLOSED, true)),
                Optional.of(lockedOffer(LocalActor.MKA_CONTACT, 5, List.of(8, 9, 10), 9, 7, 0)),
                List.of());
        byte[] mkaQ9Bytes = NativeSaveCodec.encode(
                SaveKind.MANUAL,
                buildSnapshot(
                        basePolitics().withRelation(EARTHLING, FactionRelation.HOSTILE),
                        Map.of(LocalActor.MKA_CONTACT, 1),
                        ResearchKnowledge.DONE,
                        ResearchKnowledge.DONE,
                        0,
                        mkaQ9,
                        new SettledInteraction.SpaceLocal(
                                mkaQ9.pendingOffer().orElseThrow().replied()),
                        "SPACE_LOCAL",
                        6));
        byte[] mkaMissingFlag6 =
                rechecksum(mkaQ9Bytes, new Mutation("\"localFlags\":[\"mka-contact-disclosed\"]", "\"localFlags\":[]"));
        assertThatThrownBy(() -> NativeSaveCodec.decode(mkaMissingFlag6, CATALOGUE))
                .isInstanceOf(StrictJsonException.class);

        byte[] mkaWrongExitAvail = NativeSaveCodec.encode(
                SaveKind.MANUAL,
                buildSnapshot(
                        basePolitics().withRelation(EARTHLING, FactionRelation.HOSTILE),
                        Map.of(LocalActor.MKA_CONTACT, 2),
                        ResearchKnowledge.DONE,
                        ResearchKnowledge.DONE,
                        0,
                        new SpaceLocalSnapshot(
                                List.of(),
                                flagsWith(Map.of()),
                                Optional.of(lockedOffer(LocalActor.MKA_CONTACT, 4, List.of(6, 7), 6, 6, 0)),
                                List.of()),
                        new SettledInteraction.SpaceLocal(true),
                        "SPACE_LOCAL",
                        6));
        byte[] forgedMkaAvail1OnQ6 =
                rechecksum(mkaWrongExitAvail, new Mutation("\"mka-contact\":2", "\"mka-contact\":1"));
        assertThatThrownBy(() -> NativeSaveCodec.decode(forgedMkaAvail1OnQ6, CATALOGUE))
                .isInstanceOf(StrictJsonException.class);

        // Additional BOUNTY_HUNTER flag/menu guards: menu 3 !flag6, menu 1 !replied && flag10,
        // menu 6 && flag6, menu 2 && !replied && flag7.
        byte[] validBountyMenu1Bytes = NativeSaveCodec.encode(
                SaveKind.MANUAL,
                buildSnapshot(
                        basePolitics().withRelation(EARTHLING, FactionRelation.HOSTILE),
                        Map.of(LocalActor.BOUNTY_HUNTER, 2),
                        ResearchKnowledge.DONE,
                        ResearchKnowledge.DONE,
                        0,
                        new SpaceLocalSnapshot(
                                List.of(),
                                flagsWith(Map.of()),
                                Optional.of(unansweredOffer(LocalActor.BOUNTY_HUNTER, 1, List.of(1))),
                                List.of()),
                        new SettledInteraction.SpaceLocal(false),
                        "SPACE_LOCAL",
                        6));
        assertThatThrownBy(() -> NativeSaveCodec.decode(
                        rechecksum(
                                validBountyMenu1Bytes,
                                new Mutation("\"localFlags\":[]", "\"localFlags\":[\"bounty-hunter-met\"]")),
                        CATALOGUE))
                .isInstanceOf(StrictJsonException.class);

        byte[] validBountyMenu6Bytes = NativeSaveCodec.encode(
                SaveKind.MANUAL,
                buildSnapshot(
                        basePolitics().withRelation(EARTHLING, FactionRelation.HOSTILE),
                        Map.of(LocalActor.BOUNTY_HUNTER, 2),
                        ResearchKnowledge.DONE,
                        ResearchKnowledge.DONE,
                        0,
                        new SpaceLocalSnapshot(
                                List.of(),
                                flagsWith(Map.of(SpaceLocalFlag.BOUNTY_HUNTER_MET, true)),
                                Optional.of(unansweredOffer(LocalActor.BOUNTY_HUNTER, 6, List.of(7))),
                                List.of()),
                        new SettledInteraction.SpaceLocal(false),
                        "SPACE_LOCAL",
                        6));
        assertThatThrownBy(() -> NativeSaveCodec.decode(
                        rechecksum(
                                validBountyMenu6Bytes,
                                new Mutation(
                                        "\"localFlags\":[\"bounty-hunter-met\"]",
                                        "\"localFlags\":[\"bounty-hunter-met\",\"mka-contact-disclosed\"]")),
                        CATALOGUE))
                .isInstanceOf(StrictJsonException.class);

        byte[] validBountyMenu3UnansweredBytes = NativeSaveCodec.encode(
                SaveKind.MANUAL,
                buildSnapshot(
                        basePolitics().withRelation(EARTHLING, FactionRelation.HOSTILE),
                        Map.of(LocalActor.BOUNTY_HUNTER, 2),
                        ResearchKnowledge.DONE,
                        ResearchKnowledge.DONE,
                        0,
                        new SpaceLocalSnapshot(
                                List.of(),
                                flagsWith(Map.of(
                                        SpaceLocalFlag.MKA_CONTACT_DISCLOSED,
                                        true,
                                        SpaceLocalFlag.BOUNTY_HUNTER_REFUSED,
                                        true,
                                        SpaceLocalFlag.BOUNTY_HUNTER_MET,
                                        true)),
                                Optional.of(unansweredOffer(LocalActor.BOUNTY_HUNTER, 3, List.of(6))),
                                List.of()),
                        new SettledInteraction.SpaceLocal(false),
                        "SPACE_LOCAL",
                        6));
        assertThatThrownBy(() -> NativeSaveCodec.decode(
                        rechecksum(
                                validBountyMenu3UnansweredBytes,
                                new Mutation(
                                        "\"localFlags\":[\"bounty-hunter-met\",\"bounty-hunter-refused\",\"mka-contact-disclosed\"]",
                                        "\"localFlags\":[\"bounty-hunter-met\",\"bounty-hunter-refused\"]")),
                        CATALOGUE))
                .isInstanceOf(StrictJsonException.class);

        assertThatThrownBy(() -> NativeSaveCodec.decode(
                        rechecksum(
                                unansweredBountyBytes,
                                new Mutation(
                                        "\"localFlags\":[\"bounty-hunter-met\",\"mka-contact-disclosed\"]",
                                        "\"localFlags\":[\"bounty-hunter-met\",\"bounty-hunter-refused\",\"mka-contact-disclosed\"]")),
                        CATALOGUE))
                .isInstanceOf(StrictJsonException.class);

        // Unlock-only Space Local pending dialogues require availability == 2 (reject 0 and 1);
        // base patrons permit availability 0 or 2.
        for (LocalActor unlockOnly : List.of(
                LocalActor.SPY, LocalActor.UNDORLING, LocalActor.ERAN, LocalActor.BOUNTY_HUNTER, LocalActor.PIRATE)) {
            byte[] validMenu1 = NativeSaveCodec.encode(
                    SaveKind.MANUAL,
                    buildSnapshot(
                            basePolitics().withRelation(EARTHLING, FactionRelation.HOSTILE),
                            Map.of(unlockOnly, 2),
                            ResearchKnowledge.DONE,
                            ResearchKnowledge.DONE,
                            0,
                            new SpaceLocalSnapshot(
                                    List.of(),
                                    flagsWith(Map.of()),
                                    Optional.of(unansweredOffer(unlockOnly, 1, List.of(1))),
                                    List.of()),
                            new SettledInteraction.SpaceLocal(false),
                            "SPACE_LOCAL",
                            6));
            for (int forbiddenAvail : List.of(0, 1)) {
                assertThatThrownBy(() -> NativeSaveCodec.decode(
                                rechecksum(
                                        validMenu1,
                                        new Mutation(
                                                "\"" + SaveWireSchema.wireKey(unlockOnly) + "\":2",
                                                "\"" + SaveWireSchema.wireKey(unlockOnly) + "\":" + forbiddenAvail)),
                                CATALOGUE))
                        .as("Reject availability %d for unlock-only %s", forbiddenAvail, unlockOnly)
                        .isInstanceOf(StrictJsonException.class);
            }
        }
        byte[] nonExitMkaBytes = NativeSaveCodec.encode(
                SaveKind.MANUAL,
                buildSnapshot(
                        basePolitics().withRelation(EARTHLING, FactionRelation.HOSTILE),
                        Map.of(LocalActor.MKA_CONTACT, 2),
                        ResearchKnowledge.DONE,
                        ResearchKnowledge.DONE,
                        0,
                        new SpaceLocalSnapshot(
                                List.of(),
                                flagsWith(Map.of()),
                                Optional.of(unansweredOffer(LocalActor.MKA_CONTACT, 4, List.of(6, 7))),
                                List.of()),
                        new SettledInteraction.SpaceLocal(false),
                        "SPACE_LOCAL",
                        6));
        for (int forbiddenAvail : List.of(0, 1)) {
            assertThatThrownBy(() -> NativeSaveCodec.decode(
                            rechecksum(
                                    nonExitMkaBytes,
                                    new Mutation("\"mka-contact\":2", "\"mka-contact\":" + forbiddenAvail)),
                            CATALOGUE))
                    .isInstanceOf(StrictJsonException.class);
        }
        for (LocalActor basePatron : List.of(LocalActor.SPY_HUNTER, LocalActor.INFORMER, LocalActor.BARTENDER)) {
            for (int allowedAvail : List.of(0, 2)) {
                CampaignSnapshot patronSnap = buildSnapshot(
                        basePolitics(),
                        Map.of(basePatron, allowedAvail),
                        ResearchKnowledge.DONE,
                        ResearchKnowledge.DONE,
                        0,
                        new SpaceLocalSnapshot(
                                List.of(),
                                flagsWith(Map.of()),
                                Optional.of(unansweredOffer(
                                        basePatron,
                                        1,
                                        basePatron == LocalActor.BARTENDER ? List.of(1, 2) : List.of(1))),
                                List.of()),
                        new SettledInteraction.SpaceLocal(false),
                        "SPACE_LOCAL",
                        6);
                assertThat(NativeSaveCodec.decode(NativeSaveCodec.encode(SaveKind.MANUAL, patronSnap), CATALOGUE)
                                .snapshot())
                        .isEqualTo(patronSnap);
            }
        }

        // 5) SPY (timed + timerHours == 0 quote carrier + menu flag guards) & PIRATE forged invariants.
        byte[] spyBytes = NativeSaveCodec.encode(
                SaveKind.MANUAL,
                buildSnapshot(
                        basePolitics(),
                        Map.of(LocalActor.SPY, 2),
                        ResearchKnowledge.DONE,
                        ResearchKnowledge.DONE,
                        0,
                        new SpaceLocalSnapshot(
                                List.of(new ActiveLocalJob.SpyAssignment(85, 3, SpyReportKind.POLITICAL)),
                                flagsWith(Map.of(SpaceLocalFlag.SPY_CONTACTED, true)),
                                Optional.empty(),
                                List.of()),
                        new SettledInteraction.None(),
                        "COMMAND_ROOM",
                        6));
        for (Mutation m : List.of(
                new Mutation("\"localFlags\":[\"spy-contacted\"]", "\"localFlags\":[]"),
                new Mutation("\"spy\":2", "\"spy\":1"),
                new Mutation("\"targetFactionOrdinal\":3", "\"targetFactionOrdinal\":1"),
                new Mutation("\"targetFactionOrdinal\":3", "\"targetFactionOrdinal\":11"),
                new Mutation("\"reportKind\":\"political\"", "\"reportKind\":\"invalid\""))) {
            byte[] invalid = rechecksum(spyBytes, m);
            assertThatThrownBy(() -> NativeSaveCodec.decode(invalid, CATALOGUE))
                    .as("Reject invalid Spy mutation %s", m.to())
                    .isInstanceOf(StrictJsonException.class);
        }

        // SPY timerHours == 0 quote carrier on menu 8 locked / menu 9 open + menu flag guards.
        CampaignSnapshot spyQuoteMenu8 = buildSnapshot(
                basePolitics(),
                Map.of(LocalActor.SPY, 2),
                ResearchKnowledge.DONE,
                ResearchKnowledge.DONE,
                0,
                new SpaceLocalSnapshot(
                        List.of(new ActiveLocalJob.SpyAssignment(0, 3, SpyReportKind.POLITICAL)),
                        flagsWith(Map.of(
                                SpaceLocalFlag.SPY_CONTACTED, true, SpaceLocalFlag.BARTENDER_SPY_HINT_GIVEN, true)),
                        Optional.of(new PendingLocalOffer(
                                LocalActor.SPY, 8, List.of(19, 20, 21, 22), true, 19, 10, 9, 3, 24_000L, 1, 0)),
                        List.of()),
                new SettledInteraction.SpaceLocal(true),
                "SPACE_LOCAL",
                6);
        byte[] spyQuoteMenu8Bytes = NativeSaveCodec.encode(SaveKind.MANUAL, spyQuoteMenu8);
        assertThat(NativeSaveCodec.decode(spyQuoteMenu8Bytes, CATALOGUE).snapshot())
                .isEqualTo(spyQuoteMenu8);
        for (Mutation m : List.of(
                new Mutation("\"targetFactionOrdinal\":3", "\"targetFactionOrdinal\":11"),
                new Mutation("\"reportKind\":\"political\"", "\"reportKind\":\"invalid\""),
                new Mutation("\"reportKind\":\"political\"", "\"reportKind\":\"weapons\""),
                new Mutation("\"spy\":2", "\"spy\":1"),
                new Mutation("\"remainingHours\":0", "\"remainingHours\":12"),
                new Mutation(
                        "\"localFlags\":[\"bartender-spy-hint-given\",\"spy-contacted\"]",
                        "\"localFlags\":[\"bartender-spy-hint-given\"]"),
                new Mutation(
                        "\"jobs\":[{\"kind\":\"spy-assignment\",\"remainingHours\":0,\"reportKind\":\"political\",\"targetFactionOrdinal\":3}]",
                        "\"jobs\":[]"))) {
            assertThatThrownBy(() -> NativeSaveCodec.decode(rechecksum(spyQuoteMenu8Bytes, m), CATALOGUE))
                    .isInstanceOf(StrictJsonException.class);
        }

        byte[] spyMenu1Bytes = NativeSaveCodec.encode(
                SaveKind.MANUAL,
                buildSnapshot(
                        basePolitics(),
                        Map.of(LocalActor.SPY, 2),
                        ResearchKnowledge.DONE,
                        ResearchKnowledge.DONE,
                        0,
                        new SpaceLocalSnapshot(
                                List.of(),
                                flagsWith(Map.of()),
                                Optional.of(unansweredOffer(LocalActor.SPY, 1, List.of(1))),
                                List.of()),
                        new SettledInteraction.SpaceLocal(false),
                        "SPACE_LOCAL",
                        6));
        for (Mutation m : List.of(
                new Mutation("\"localFlags\":[]", "\"localFlags\":[\"spy-contacted\"]"),
                new Mutation("\"localFlags\":[]", "\"localFlags\":[\"bartender-spy-hint-given\"]"))) {
            assertThatThrownBy(() -> NativeSaveCodec.decode(rechecksum(spyMenu1Bytes, m), CATALOGUE))
                    .isInstanceOf(StrictJsonException.class);
        }

        byte[] spyMenu5UnansweredBytes = NativeSaveCodec.encode(
                SaveKind.MANUAL,
                buildSnapshot(
                        basePolitics(),
                        Map.of(LocalActor.SPY, 2),
                        ResearchKnowledge.DONE,
                        ResearchKnowledge.DONE,
                        0,
                        new SpaceLocalSnapshot(
                                List.of(),
                                flagsWith(Map.of(SpaceLocalFlag.BARTENDER_SPY_HINT_GIVEN, true)),
                                Optional.of(unansweredOffer(LocalActor.SPY, 5, List.of(8))),
                                List.of()),
                        new SettledInteraction.SpaceLocal(false),
                        "SPACE_LOCAL",
                        6));
        for (Mutation m : List.of(
                new Mutation("\"localFlags\":[\"bartender-spy-hint-given\"]", "\"localFlags\":[]"),
                new Mutation(
                        "\"localFlags\":[\"bartender-spy-hint-given\"]",
                        "\"localFlags\":[\"bartender-spy-hint-given\",\"spy-contacted\"]"))) {
            assertThatThrownBy(() -> NativeSaveCodec.decode(rechecksum(spyMenu5UnansweredBytes, m), CATALOGUE))
                    .isInstanceOf(StrictJsonException.class);
        }

        byte[] spyMenu5LockedBytes = NativeSaveCodec.encode(
                SaveKind.MANUAL,
                buildSnapshot(
                        basePolitics(),
                        Map.of(LocalActor.SPY, 2),
                        ResearchKnowledge.DONE,
                        ResearchKnowledge.DONE,
                        0,
                        new SpaceLocalSnapshot(
                                List.of(),
                                flagsWith(Map.of(
                                        SpaceLocalFlag.SPY_CONTACTED,
                                        true,
                                        SpaceLocalFlag.BARTENDER_SPY_HINT_GIVEN,
                                        true)),
                                Optional.of(lockedOffer(LocalActor.SPY, 5, List.of(8), 8, 6, 0)),
                                List.of()),
                        new SettledInteraction.SpaceLocal(true),
                        "SPACE_LOCAL",
                        6));
        for (Mutation m : List.of(
                new Mutation(
                        "\"localFlags\":[\"bartender-spy-hint-given\",\"spy-contacted\"]",
                        "\"localFlags\":[\"bartender-spy-hint-given\"]"),
                new Mutation(
                        "\"localFlags\":[\"bartender-spy-hint-given\",\"spy-contacted\"]",
                        "\"localFlags\":[\"spy-contacted\"]"))) {
            assertThatThrownBy(() -> NativeSaveCodec.decode(rechecksum(spyMenu5LockedBytes, m), CATALOGUE))
                    .isInstanceOf(StrictJsonException.class);
        }

        List<PirateDealWindow> windows = PirateDealCatalogue.all().stream()
                .map(def -> def.activateAt(new GameDate(2931, 4, 2, 10)))
                .toList();
        byte[] pirateBytes = NativeSaveCodec.encode(
                SaveKind.MANUAL,
                buildSnapshot(
                        basePolitics(),
                        Map.of(LocalActor.PIRATE, 2),
                        ResearchKnowledge.DONE,
                        ResearchKnowledge.DONE,
                        0,
                        new SpaceLocalSnapshot(
                                List.of(new ActiveLocalJob.PirateDeal(80, 1, false)),
                                flagsWith(Map.of(
                                        SpaceLocalFlag.INFORMER_PIRATE_INTRO_PAID,
                                        true,
                                        SpaceLocalFlag.PIRATE_DEAL_WINDOWS_OPENED,
                                        true)),
                                Optional.empty(),
                                windows),
                        new SettledInteraction.None(),
                        "COMMAND_ROOM",
                        6));
        for (Mutation m : List.of(
                new Mutation("\"pirate\":2", "\"pirate\":1"),
                new Mutation(
                        "\"localFlags\":[\"informer-pirate-intro-paid\",\"pirate-deal-windows-opened\"]",
                        "\"localFlags\":[\"pirate-deal-windows-opened\"]"),
                new Mutation(
                        "\"localFlags\":[\"informer-pirate-intro-paid\",\"pirate-deal-windows-opened\"]",
                        "\"localFlags\":[\"informer-pirate-intro-paid\"]"),
                new Mutation("\"dealIndex\":1", "\"dealIndex\":11"))) {
            byte[] invalid = rechecksum(pirateBytes, m);
            assertThatThrownBy(() -> NativeSaveCodec.decode(invalid, CATALOGUE))
                    .as("Reject invalid Pirate mutation %s", m.to())
                    .isInstanceOf(StrictJsonException.class);
        }

        String pirateJson = new String(pirateBytes, StandardCharsets.UTF_8);
        int windowsStart = pirateJson.indexOf("\"windowComponentStamps\":[");
        int windowsEnd = pirateJson.indexOf("}]", windowsStart);
        String windowsArrayFragment = pirateJson.substring(windowsStart, windowsEnd + 2);
        assertThatThrownBy(() -> NativeSaveCodec.decode(
                        rechecksum(pirateBytes, new Mutation(windowsArrayFragment, "\"windowComponentStamps\":[]")),
                        CATALOGUE))
                .isInstanceOf(StrictJsonException.class);

        byte[] pirateMenu2UnansweredBytes = NativeSaveCodec.encode(
                SaveKind.MANUAL,
                buildSnapshot(
                        basePolitics(),
                        Map.of(LocalActor.PIRATE, 2),
                        ResearchKnowledge.DONE,
                        ResearchKnowledge.DONE,
                        0,
                        new SpaceLocalSnapshot(
                                List.of(),
                                flagsWith(Map.of(SpaceLocalFlag.INFORMER_PIRATE_INTRO_PAID, true)),
                                Optional.of(unansweredOffer(LocalActor.PIRATE, 2, List.of(2))),
                                List.of()),
                        new SettledInteraction.SpaceLocal(false),
                        "SPACE_LOCAL",
                        6));
        for (Mutation m : List.of(
                new Mutation("\"localFlags\":[\"informer-pirate-intro-paid\"]", "\"localFlags\":[]"),
                new Mutation(
                        "\"localFlags\":[\"informer-pirate-intro-paid\"]",
                        "\"localFlags\":[\"informer-pirate-intro-paid\",\"pirate-deal-windows-opened\"]"))) {
            assertThatThrownBy(() -> NativeSaveCodec.decode(rechecksum(pirateMenu2UnansweredBytes, m), CATALOGUE))
                    .isInstanceOf(StrictJsonException.class);
        }

        byte[] pirateMenu5AcceptedBytes = NativeSaveCodec.encode(
                SaveKind.MANUAL,
                buildSnapshot(
                        basePolitics(),
                        Map.of(LocalActor.PIRATE, 2),
                        ResearchKnowledge.DONE,
                        ResearchKnowledge.DONE,
                        0,
                        new SpaceLocalSnapshot(
                                List.of(new ActiveLocalJob.PirateDeal(80, 1, false)),
                                flagsWith(Map.of(
                                        SpaceLocalFlag.INFORMER_PIRATE_INTRO_PAID,
                                        true,
                                        SpaceLocalFlag.PIRATE_DEAL_WINDOWS_OPENED,
                                        true)),
                                Optional.of(new PendingLocalOffer(
                                        LocalActor.PIRATE, 5, List.of(5, 6, 7, 8), true, 6, 6, 0, 0, 50_000L, 0, 1)),
                                windows),
                        new SettledInteraction.SpaceLocal(true),
                        "SPACE_LOCAL",
                        6));
        for (Mutation m : List.of(
                new Mutation(
                        "\"jobs\":[{\"dealIndex\":1,\"halfShare\":false,\"kind\":\"pirate-deal\",\"remainingHours\":80}]",
                        "\"jobs\":[]"),
                new Mutation(
                        "\"localFlags\":[\"informer-pirate-intro-paid\",\"pirate-deal-windows-opened\"]",
                        "\"localFlags\":[\"pirate-deal-windows-opened\"]"),
                new Mutation(
                        "\"localFlags\":[\"informer-pirate-intro-paid\",\"pirate-deal-windows-opened\"]",
                        "\"localFlags\":[\"informer-pirate-intro-paid\"]"),
                new Mutation(windowsArrayFragment, "\"windowComponentStamps\":[]"))) {
            assertThatThrownBy(() -> NativeSaveCodec.decode(rechecksum(pirateMenu5AcceptedBytes, m), CATALOGUE))
                    .isInstanceOf(StrictJsonException.class);
        }
    }

    @Test
    @DisplayName(
            "NativeSaveCodec round-trips and enforces prerequisites and selectedQuestion across Talks 2, 3, 4, 6, 7, and pre-q3 Talk 9")
    void roundTripsAndRejectsPreconditionsForTalksTwoThreeFourSixSevenAndNine() {
        CampaignSnapshot base = buildSnapshot(
                basePolitics()
                        .withRelation(JAANOSIAN, FactionRelation.NEUTRAL)
                        .withRelation(PHELONIAN, FactionRelation.NEUTRAL)
                        .withRelation(MORGRUL, FactionRelation.HOSTILE)
                        .withRelation(ERAN, FactionRelation.NEUTRAL),
                Map.of(),
                ResearchKnowledge.UNKNOWN,
                ResearchKnowledge.UNKNOWN,
                -1,
                emptySpaceLocal(),
                new SettledInteraction.AlienTalk(5, 1, false, 0, 0, 0),
                "ALIEN_TALK",
                3);
        PersonnelSnapshot availableDev = new PersonnelSnapshot(
                Map.of(StaffRole.DEVELOPER, "thomas-dempsey"),
                base.strategic().economy().personnel().currentExperience(),
                base.strategic().economy().personnel().currentSkills(),
                List.of(),
                Optional.empty(),
                0);
        PersonnelSnapshot loanedDev = new PersonnelSnapshot(
                Map.of(StaffRole.DEVELOPER, "thomas-dempsey"),
                base.strategic().economy().personnel().currentExperience(),
                base.strategic().economy().personnel().currentSkills(),
                List.of(),
                Optional.empty(),
                300);

        // Talk 2: pre-decision choice-ready, loan accept q4, loan decline q5.
        CampaignSnapshot talk2Choice = customiseSnapshot(
                base,
                Map.of(COMMUNICATOR, ResearchKnowledge.DONE),
                Map.of(),
                base.strategic().forces(),
                availableDev,
                StoryClockState.empty(),
                new SettledInteraction.AlienTalk(2, 1, false, 0, 0, 0));
        byte[] talk2ChoiceBytes = NativeSaveCodec.encode(SaveKind.MANUAL, talk2Choice);
        assertThat(NativeSaveCodec.decode(talk2ChoiceBytes, CATALOGUE).snapshot())
                .isEqualTo(talk2Choice);
        for (Mutation m : List.of(
                new Mutation(
                        "\"id\":\"jaanosian\",\"intelligenceReportLevel\":\"none\",\"relation\":\"neutral\"",
                        "\"id\":\"jaanosian\",\"intelligenceReportLevel\":\"none\",\"relation\":2"),
                new Mutation(
                        "{\"id\":\"communicator\",\"knowledge\":\"done\"}",
                        "{\"id\":\"communicator\",\"knowledge\":\"unknown\"}"),
                new Mutation("\"appointments\":{\"developer\":\"thomas-dempsey\"}", "\"appointments\":{}"),
                new Mutation("\"jaanosianMeeting1Done\":false", "\"jaanosianMeeting1Done\":true"),
                new Mutation(
                        "\"menuNumber\":1,\"phase\":\"choice-ready\",\"talkId\":2",
                        "\"menuNumber\":1,\"phase\":\"choice-ready\",\"selectedQuestion\":1,\"talkId\":2"))) {
            byte[] invalid = rechecksum(talk2ChoiceBytes, m);
            assertThatThrownBy(() -> NativeSaveCodec.decode(invalid, CATALOGUE))
                    .isInstanceOf(StrictJsonException.class);
        }

        CampaignSnapshot talk2Loan = customiseSnapshot(
                base,
                Map.of(COMMUNICATOR, ResearchKnowledge.DONE),
                Map.of(),
                base.strategic().forces(),
                loanedDev,
                StoryClockState.builder().jaanosianMeeting1Done(true).build(),
                new SettledInteraction.AlienTalk(2, 4, true, 4, 5, 0));
        byte[] talk2LoanBytes = NativeSaveCodec.encode(SaveKind.MANUAL, talk2Loan);
        assertThat(NativeSaveCodec.decode(talk2LoanBytes, CATALOGUE).snapshot()).isEqualTo(talk2Loan);
        for (Mutation m : List.of(
                new Mutation("\"jaanosianMeeting1Done\":true", "\"jaanosianMeeting1Done\":false"),
                new Mutation("\"scientistLoanTimer\":300", "\"scientistLoanTimer\":0"))) {
            byte[] invalid = rechecksum(talk2LoanBytes, m);
            assertThatThrownBy(() -> NativeSaveCodec.decode(invalid, CATALOGUE))
                    .isInstanceOf(StrictJsonException.class);
        }

        CampaignSnapshot talk2Declined = customiseSnapshot(
                base,
                Map.of(COMMUNICATOR, ResearchKnowledge.DONE),
                Map.of(),
                base.strategic().forces(),
                availableDev,
                StoryClockState.builder().jaanosianMeeting1Done(true).build(),
                new SettledInteraction.AlienTalk(2, 4, true, 5, 6, 5));
        byte[] talk2DeclinedBytes = NativeSaveCodec.encode(SaveKind.MANUAL, talk2Declined);
        assertThat(NativeSaveCodec.decode(talk2DeclinedBytes, CATALOGUE).snapshot())
                .isEqualTo(talk2Declined);
        assertThatThrownBy(() -> NativeSaveCodec.decode(
                        rechecksum(
                                talk2DeclinedBytes,
                                new Mutation("\"scientistLoanTimer\":0", "\"scientistLoanTimer\":120")),
                        CATALOGUE))
                .isInstanceOf(StrictJsonException.class);

        // Talk 3: Menu 3 q3 vs q4 disambiguation + m4 q6 hyperspace-drive purchase.
        StoryClockState talk3Clocks = StoryClockState.builder()
                .jaanosianMeeting1Done(true)
                .jaanosianMeeting2Done(true)
                .build();
        CampaignSnapshot talk3Q3 = customiseSnapshot(
                base,
                Map.of(COMMUNICATOR, ResearchKnowledge.DONE),
                Map.of(),
                base.strategic().forces(),
                availableDev,
                talk3Clocks,
                new SettledInteraction.AlienTalk(3, 3, true, 3, 5, 0));
        CampaignSnapshot talk3Q4 = customiseSnapshot(
                base,
                Map.of(COMMUNICATOR, ResearchKnowledge.DONE),
                Map.of(),
                base.strategic().forces(),
                availableDev,
                talk3Clocks,
                new SettledInteraction.AlienTalk(3, 3, true, 4, 5, 0));
        byte[] talk3Q3Bytes = NativeSaveCodec.encode(SaveKind.MANUAL, talk3Q3);
        byte[] talk3Q4Bytes = NativeSaveCodec.encode(SaveKind.MANUAL, talk3Q4);
        assertThat(NativeSaveCodec.decode(talk3Q3Bytes, CATALOGUE).snapshot()).isEqualTo(talk3Q3);
        assertThat(NativeSaveCodec.decode(talk3Q4Bytes, CATALOGUE).snapshot()).isEqualTo(talk3Q4);
        for (Mutation m : List.of(
                new Mutation("\"selectedQuestion\":3", "\"selectedQuestion\":5"),
                new Mutation("\"jaanosianMeeting2Done\":true", "\"jaanosianMeeting2Done\":false"),
                new Mutation(
                        "{\"id\":\"hyperspace-drive\",\"knowledge\":\"unknown\"}",
                        "{\"id\":\"hyperspace-drive\",\"knowledge\":\"done\"}"))) {
            assertThatThrownBy(() -> NativeSaveCodec.decode(rechecksum(talk3Q3Bytes, m), CATALOGUE))
                    .isInstanceOf(StrictJsonException.class);
        }

        CampaignSnapshot talk3Buy = customiseSnapshot(
                base,
                Map.of(COMMUNICATOR, ResearchKnowledge.DONE, HYPERSPACE_DRIVE, ResearchKnowledge.DONE),
                Map.of(),
                base.strategic().forces(),
                availableDev,
                talk3Clocks,
                new SettledInteraction.AlienTalk(3, 4, true, 6, 6, 0));
        byte[] talk3BuyBytes = NativeSaveCodec.encode(SaveKind.MANUAL, talk3Buy);
        assertThat(NativeSaveCodec.decode(talk3BuyBytes, CATALOGUE).snapshot()).isEqualTo(talk3Buy);
        assertThatThrownBy(() -> NativeSaveCodec.decode(
                        rechecksum(
                                talk3BuyBytes,
                                new Mutation(
                                        "{\"id\":\"hyperspace-drive\",\"knowledge\":\"done\"}",
                                        "{\"id\":\"hyperspace-drive\",\"knowledge\":\"unknown\"}")),
                        CATALOGUE))
                .isInstanceOf(StrictJsonException.class);

        // Talk 4: pre-help choice-ready and help acceptance locked reply.
        StoryClockState talk4Clocks = StoryClockState.builder()
                .jaanosianSosDone(true)
                .jaanosianFallDone(false)
                .build();
        CampaignSnapshot talk4Pre = customiseSnapshot(
                base,
                Map.of(COMMUNICATOR, ResearchKnowledge.DONE),
                Map.of(),
                base.strategic().forces(),
                availableDev,
                talk4Clocks,
                new SettledInteraction.AlienTalk(4, 1, false, 0, 0, 0));
        byte[] talk4PreBytes = NativeSaveCodec.encode(SaveKind.MANUAL, talk4Pre);
        assertThat(NativeSaveCodec.decode(talk4PreBytes, CATALOGUE).snapshot()).isEqualTo(talk4Pre);
        for (Mutation m : List.of(
                new Mutation("\"jaanosianSosDone\":true", "\"jaanosianSosDone\":false"),
                new Mutation("\"jaanosianFallDone\":false", "\"jaanosianFallDone\":true"),
                new Mutation(
                        "{\"id\":\"hunter\",\"knowledge\":\"unknown\"}",
                        "{\"id\":\"hunter\",\"knowledge\":\"done\"}"))) {
            assertThatThrownBy(() -> NativeSaveCodec.decode(rechecksum(talk4PreBytes, m), CATALOGUE))
                    .isInstanceOf(StrictJsonException.class);
        }

        CampaignSnapshot talk4Accepted = customiseSnapshot(
                base,
                Map.of(
                        COMMUNICATOR,
                        ResearchKnowledge.DONE,
                        HUNTER,
                        ResearchKnowledge.DONE,
                        LASER_CANNON,
                        ResearchKnowledge.DONE),
                Map.of(),
                base.strategic().forces().unlockGroupAccess(true, List.of(0)),
                availableDev,
                talk4Clocks,
                new SettledInteraction.AlienTalk(4, 3, true, 5, 6, 0));
        byte[] talk4AcceptedBytes = NativeSaveCodec.encode(SaveKind.MANUAL, talk4Accepted);
        assertThat(NativeSaveCodec.decode(talk4AcceptedBytes, CATALOGUE).snapshot())
                .isEqualTo(talk4Accepted);
        for (Mutation m : List.of(
                new Mutation(
                        "{\"id\":\"hunter\",\"knowledge\":\"done\"}", "{\"id\":\"hunter\",\"knowledge\":\"unknown\"}"),
                new Mutation(
                        "{\"id\":\"laser-cannon\",\"knowledge\":\"done\"}",
                        "{\"id\":\"laser-cannon\",\"knowledge\":\"unknown\"}"),
                new Mutation(
                        "\"groupKindPermissions\":[true,false,false,false]",
                        "\"groupKindPermissions\":[false,false,false,false]"))) {
            assertThatThrownBy(() -> NativeSaveCodec.decode(rechecksum(talk4AcceptedBytes, m), CATALOGUE))
                    .isInstanceOf(StrictJsonException.class);
        }

        // Talk 6: pre-interrogation, interrogation transition q2, delayed attack q5.
        StoryClockState talk6PreClocks = StoryClockState.builder()
                .driftingShipDone(true)
                .driftingShipArmed(false)
                .morgrulBeaten(false)
                .kallTurnCancelled(false)
                .build();
        CampaignSnapshot talk6Pre = customiseSnapshot(
                base,
                Map.of(PIRATE_SHIP, ResearchKnowledge.DONE),
                Map.of(),
                base.strategic().forces(),
                availableDev,
                talk6PreClocks,
                new SettledInteraction.AlienTalk(6, 1, false, 0, 0, 0));
        byte[] talk6PreBytes = NativeSaveCodec.encode(SaveKind.MANUAL, talk6Pre);
        assertThat(NativeSaveCodec.decode(talk6PreBytes, CATALOGUE).snapshot()).isEqualTo(talk6Pre);
        for (Mutation m : List.of(
                new Mutation("\"driftingShipDone\":true", "\"driftingShipDone\":false"),
                new Mutation("\"morgrulBeaten\":false", "\"morgrulBeaten\":true"),
                new Mutation(
                        "{\"id\":\"pirate-ship\",\"knowledge\":\"done\"}",
                        "{\"id\":\"pirate-ship\",\"knowledge\":\"unknown\"}"),
                new Mutation("\"kallTurnCancelled\":false", "\"kallTurnCancelled\":true"))) {
            assertThatThrownBy(() -> NativeSaveCodec.decode(rechecksum(talk6PreBytes, m), CATALOGUE))
                    .isInstanceOf(StrictJsonException.class);
        }

        StoryClockState talk6DelayedClocks = StoryClockState.builder()
                .driftingShipDone(true)
                .driftingShipArmed(false)
                .morgrulBeaten(false)
                .kallTurnCancelled(true)
                .kallTurnTimer(0)
                .morgrulAttack3Done(false)
                .morgrulAttack3Timer(400)
                .build();
        CampaignSnapshot talk6Q2 = customiseSnapshot(
                base,
                Map.of(PIRATE_SHIP, ResearchKnowledge.DONE),
                Map.of(),
                base.strategic().forces(),
                availableDev,
                talk6DelayedClocks,
                new SettledInteraction.AlienTalk(6, 1, true, 2, 3, 2));
        byte[] talk6Q2Bytes = NativeSaveCodec.encode(SaveKind.MANUAL, talk6Q2);
        assertThat(NativeSaveCodec.decode(talk6Q2Bytes, CATALOGUE).snapshot()).isEqualTo(talk6Q2);
        assertThatThrownBy(() -> NativeSaveCodec.decode(
                        rechecksum(
                                talk6Q2Bytes,
                                new Mutation("\"kallTurnCancelled\":true", "\"kallTurnCancelled\":false")),
                        CATALOGUE))
                .isInstanceOf(StrictJsonException.class);

        CampaignSnapshot talk6Q5 = customiseSnapshot(
                base,
                Map.of(PIRATE_SHIP, ResearchKnowledge.DONE),
                Map.of(),
                base.strategic().forces(),
                availableDev,
                talk6DelayedClocks,
                new SettledInteraction.AlienTalk(6, 3, true, 5, 2, 0));
        byte[] talk6Q5Bytes = NativeSaveCodec.encode(SaveKind.MANUAL, talk6Q5);
        assertThat(NativeSaveCodec.decode(talk6Q5Bytes, CATALOGUE).snapshot()).isEqualTo(talk6Q5);
        assertThatThrownBy(() -> NativeSaveCodec.decode(
                        rechecksum(
                                talk6Q5Bytes,
                                new Mutation("\"morgrulAttack3Timer\":400", "\"morgrulAttack3Timer\":200")),
                        CATALOGUE))
                .isInstanceOf(StrictJsonException.class);

        // Talk 7: pre-barter q5 and barter accepted m5 q9.
        StoryClockState talk7Clocks = StoryClockState.builder()
                .phelonianTalkDone(true)
                .phelonianTalkTimer(0)
                .build();
        CampaignSnapshot talk7Pre = customiseSnapshot(
                base,
                Map.of(),
                Map.of(),
                base.strategic().forces(),
                availableDev,
                talk7Clocks,
                new SettledInteraction.AlienTalk(7, 3, true, 5, 6, 0));
        byte[] talk7PreBytes = NativeSaveCodec.encode(SaveKind.MANUAL, talk7Pre);
        assertThat(NativeSaveCodec.decode(talk7PreBytes, CATALOGUE).snapshot()).isEqualTo(talk7Pre);
        for (Mutation m : List.of(
                new Mutation(
                        "\"id\":\"phelonian\",\"intelligenceReportLevel\":\"none\",\"relation\":\"neutral\"",
                        "\"id\":\"phelonian\",\"intelligenceReportLevel\":\"none\",\"relation\":\"hostile\""),
                new Mutation("\"phelonianTalkDone\":true", "\"phelonianTalkDone\":false"),
                new Mutation(
                        "{\"id\":\"battle-tank\",\"knowledge\":\"unknown\"}",
                        "{\"id\":\"battle-tank\",\"knowledge\":\"done\"}"))) {
            assertThatThrownBy(() -> NativeSaveCodec.decode(rechecksum(talk7PreBytes, m), CATALOGUE))
                    .isInstanceOf(StrictJsonException.class);
        }

        CampaignSnapshot talk7Barter = customiseSnapshot(
                base,
                Map.of(BATTLE_TANK, ResearchKnowledge.DONE),
                Map.of(),
                base.strategic().forces(),
                availableDev,
                talk7Clocks,
                new SettledInteraction.AlienTalk(7, 5, true, 9, 6, 0));
        byte[] talk7BarterBytes = NativeSaveCodec.encode(SaveKind.MANUAL, talk7Barter);
        assertThat(NativeSaveCodec.decode(talk7BarterBytes, CATALOGUE).snapshot())
                .isEqualTo(talk7Barter);
        assertThatThrownBy(() -> NativeSaveCodec.decode(
                        rechecksum(
                                talk7BarterBytes,
                                new Mutation(
                                        "{\"id\":\"battle-tank\",\"knowledge\":\"done\"}",
                                        "{\"id\":\"battle-tank\",\"knowledge\":\"unknown\"}")),
                        CATALOGUE))
                .isInstanceOf(StrictJsonException.class);

        // Talk 9 pre-q3 / declined states (eranRelation < 6, ERAN avail != 2).
        StoryClockState talk9Clocks = StoryClockState.builder()
                .antaresWarned(true)
                .antaresRescueTalkArmed(false)
                .antaresDestroyed(false)
                .antaresDestroyTimer(566)
                .build();
        for (SettledInteraction.AlienTalk preOrDeclined : List.of(
                new SettledInteraction.AlienTalk(9, 1, false, 0, 0, 0),
                new SettledInteraction.AlienTalk(9, 1, true, 1, 2, 2),
                new SettledInteraction.AlienTalk(9, 3, true, 4, 5, 0))) {
            CampaignSnapshot snap = customiseSnapshot(
                    base, Map.of(), Map.of(), base.strategic().forces(), availableDev, talk9Clocks, preOrDeclined);
            byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, snap);
            assertThat(NativeSaveCodec.decode(encoded, CATALOGUE).snapshot()).isEqualTo(snap);
            if (preOrDeclined.selectedQuestion() == 4) {
                assertThatThrownBy(() -> NativeSaveCodec.decode(
                                rechecksum(
                                        encoded,
                                        new Mutation(
                                                "\"id\":\"eran\",\"intelligenceReportLevel\":\"none\",\"relation\":\"neutral\"",
                                                "\"id\":\"eran\",\"intelligenceReportLevel\":\"none\",\"relation\":\"allied\"")),
                                CATALOGUE))
                        .isInstanceOf(StrictJsonException.class);
            }
        }

        // Carrier-arrived Talk 9 opens while ERAN is alive with relation == 0; eliminated ERAN must still reject.
        CampaignSnapshot carrierTalk9 = customiseSnapshot(
                buildSnapshot(
                        basePolitics().withRelation(ERAN, FactionRelation.UNCONTACTED),
                        Map.of(),
                        ResearchKnowledge.UNKNOWN,
                        ResearchKnowledge.UNKNOWN,
                        -1,
                        emptySpaceLocal(),
                        new SettledInteraction.AlienTalk(9, 1, false, 0, 0, 0),
                        "ALIEN_TALK",
                        3),
                Map.of(),
                Map.of(),
                base.strategic().forces(),
                availableDev,
                talk9Clocks,
                new SettledInteraction.AlienTalk(9, 1, false, 0, 0, 0));
        byte[] carrierTalk9Bytes = NativeSaveCodec.encode(SaveKind.MANUAL, carrierTalk9);
        assertThat(NativeSaveCodec.decode(carrierTalk9Bytes, CATALOGUE).snapshot())
                .isEqualTo(carrierTalk9);
        assertThatThrownBy(() -> NativeSaveCodec.decode(
                        rechecksum(
                                carrierTalk9Bytes,
                                new Mutation(
                                        "\"alive\":true,\"capabilities\":[\"hunter\",\"trooper\"],\"credits\":400000,\"currentHome\":\"antares.p2\",\"id\":\"eran\"",
                                        "\"alive\":false,\"capabilities\":[\"hunter\",\"trooper\"],\"credits\":400000,\"currentHome\":null,\"id\":\"eran\"")),
                        CATALOGUE))
                .isInstanceOf(StrictJsonException.class);
    }

    private static CampaignSnapshot customiseSnapshot(
            CampaignSnapshot base,
            Map<InventionId, ResearchKnowledge> extraInventions,
            Map<String, Integer> itemOverrides,
            Forces forces,
            PersonnelSnapshot personnel,
            StoryClockState clocks) {
        return customiseSnapshot(
                base,
                extraInventions,
                itemOverrides,
                forces,
                personnel,
                clocks,
                base.strategic().economy().interaction());
    }

    private static CampaignSnapshot customiseSnapshot(
            CampaignSnapshot base,
            Map<InventionId, ResearchKnowledge> extraInventions,
            Map<String, Integer> itemOverrides,
            Forces forces,
            PersonnelSnapshot personnel,
            StoryClockState clocks,
            SettledInteraction interaction) {
        var inventions = new ArrayList<InventionEntry>(base.inventions().size());
        for (InventionEntry entry : base.inventions()) {
            ResearchKnowledge override = extraInventions.get(entry.id());
            inventions.add(override != null ? new InventionEntry(entry.id(), override, entry.ideaHours()) : entry);
        }
        OpeningRecords baseRecords = base.strategic().records();
        var items = new LinkedHashMap<>(baseRecords.items());
        items.putAll(itemOverrides);
        var updatedRecords = new OpeningRecords(
                baseRecords.colonies(),
                baseRecords.deployments(),
                baseRecords.retainedConstructionPower(),
                baseRecords.candidateMemory(),
                baseRecords.researchWork(),
                baseRecords.queue(),
                baseRecords.pieceWork(),
                items,
                baseRecords.localAvailability());
        RetainedEconomyState baseEco = base.strategic().economy();
        var updatedEco = new RetainedEconomyState(
                baseEco.treasuryCarry(),
                baseEco.remoteOres(),
                baseEco.storageAlertState(),
                baseEco.colonyDetails(),
                personnel,
                baseEco.spaceLocal(),
                baseEco.lastDiscoveryDate(),
                baseEco.selectedBody(),
                baseEco.activeResearchId(),
                baseEco.satelliteTheftDone(),
                baseEco.satelliteTheftTimer(),
                baseEco.reconDetails(),
                baseEco.messages(),
                baseEco.activeFleetListMode(),
                baseEco.selectedMobileFleetId(),
                baseEco.selectedPlanetForceId(),
                clocks,
                interaction,
                baseEco.selectedStarMapSystemId(),
                baseEco.starterTasks());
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
                base.universe(),
                base.facilities(),
                base.facilityAllocatorLastSequence(),
                inventions,
                base.noticeAllocatorLastSequence(),
                new StrategicState(base.strategic().politics(), forces, updatedRecords, updatedEco));
    }

    private static PendingLocalOffer unansweredOffer(LocalActor actor, int menuIndex, List<Integer> questions) {
        return new PendingLocalOffer(actor, menuIndex, questions, false, 0, 0, 0, 0, 0L, 0, 0);
    }

    private static PendingLocalOffer lockedOffer(
            LocalActor actor, int menuIndex, List<Integer> questions, int selected, int replyLine, int nextMenu) {
        return new PendingLocalOffer(actor, menuIndex, questions, true, selected, replyLine, nextMenu, 0, 0L, 0, 0);
    }

    private static SpaceLocalSnapshot emptySpaceLocal() {
        return new SpaceLocalSnapshot(List.of(), flagsWith(Map.of()), Optional.empty(), List.of());
    }

    private static Set<SpaceLocalFlag> flagsWith(Map<SpaceLocalFlag, Boolean> setFlags) {
        var set = EnumSet.noneOf(SpaceLocalFlag.class);
        setFlags.forEach((flag, enabled) -> {
            if (Boolean.TRUE.equals(enabled)) {
                set.add(flag);
            }
        });
        return Set.copyOf(set);
    }

    private static Politics basePolitics() {
        return NewGameSeedLoader.loadStandard(CATALOGUE).politics();
    }

    private static CampaignSnapshot buildSnapshot(
            Politics politics,
            Map<LocalActor, Integer> availOverrides,
            ResearchKnowledge starfighterKnowledge,
            ResearchKnowledge shieldKnowledge,
            int sunKnowledge,
            SpaceLocalSnapshot spaceLocal,
            SettledInteraction interaction,
            String activeScreen,
            int storyGrade) {
        NewGameSeed seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var sysKnow = new LinkedHashMap<>(seed.universe().systems());
        sysKnow.put(RIGEL, SystemKnowledge.EXPLORED);
        sysKnow.put(
                SUN,
                switch (sunKnowledge) {
                    case -1 -> SystemKnowledge.HIDDEN;
                    case 0 -> SystemKnowledge.DISCOVERED;
                    default -> SystemKnowledge.EXPLORED;
                });
        var universe = new UniverseKnowledge(
                seed.universe().names(),
                sysKnow,
                seed.universe().planets(),
                seed.universe().bodies());

        Forces forces = seed.forces()
                .instantiate(seed.politics().factions().stream()
                        .map(Politics.Faction::id)
                        .toList());

        var inventions = new ArrayList<InventionEntry>(seed.inventions().size());
        for (InventionEntry entry : seed.inventions()) {
            if (STARFIGHTER.equals(entry.id())) {
                inventions.add(new InventionEntry(entry.id(), starfighterKnowledge, entry.ideaHours()));
            } else if (ENERGY_SHIELD.equals(entry.id())) {
                inventions.add(new InventionEntry(entry.id(), shieldKnowledge, entry.ideaHours()));
            } else {
                inventions.add(entry);
            }
        }

        var localAvail = new EnumMap<LocalActor, Integer>(LocalActor.class);
        localAvail.putAll(seed.records().localAvailability());
        localAvail.putAll(availOverrides);
        var records = new OpeningRecords(
                seed.records().colonies(),
                seed.records().deployments(),
                seed.records().retainedConstructionPower(),
                seed.records().candidateMemory(),
                seed.records().researchWork(),
                seed.records().queue(),
                seed.records().pieceWork(),
                seed.records().items(),
                localAvail);

        RetainedEconomyState baseEco = RetainedEconomyState.empty();
        RetainedEconomyState eco = new RetainedEconomyState(
                baseEco.treasuryCarry(),
                Map.of(),
                List.of(),
                List.of(),
                baseEco.personnel(),
                spaceLocal,
                Optional.empty(),
                AMNESTY_P5,
                "",
                false,
                0,
                List.of(),
                List.of(),
                FleetListMode.LOCAL,
                "",
                "",
                StoryClockState.empty(),
                interaction,
                "rigel",
                List.of());

        return new CampaignSnapshot(
                UUID.randomUUID().toString(),
                12L,
                "hero-1",
                ImprovementSelections.allOff(),
                CampaignSnapshot.RULE_SET_ID,
                CampaignSnapshot.RULE_SET_REVISION,
                CATALOGUE.catalogueSetId(),
                CATALOGUE.semanticFingerprint(),
                new GameDate(2931, 4, 2, 10),
                0,
                ContinuationKind.AWAITING_INPUT,
                Phase.WAITING,
                ("ALIEN_TALK".equals(activeScreen)
                                || interaction instanceof SettledInteraction.Advisor
                                || interaction instanceof SettledInteraction.SpaceLocal)
                        ? Context.DISK
                        : Context.RUNNING,
                activeScreen,
                250_000L,
                new OreAmounts(100, 100, 100, 100, 100, 100),
                100,
                storyGrade,
                6123,
                1420,
                universe,
                List.of(),
                1L,
                inventions,
                1L,
                new StrategicState(politics, forces, records, eco));
    }

    private static CampaignSnapshot withEarthGarrison(CampaignSnapshot base, UnitCounts counts) {
        Forces updatedForces = base.strategic().forces().replaceGarrison(EARTH_BODY, counts);
        var updatedStrategic = new StrategicState(
                base.strategic().politics(),
                updatedForces,
                base.strategic().records(),
                base.strategic().economy());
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
                base.universe(),
                base.facilities(),
                base.facilityAllocatorLastSequence(),
                base.inventions(),
                base.noticeAllocatorLastSequence(),
                updatedStrategic);
    }

    private static UnitCounts clampedEarthCounts() {
        var counts = new EnumMap<UnitClass, Integer>(UnitClass.class);
        for (UnitClass unit : UnitClass.values()) {
            counts.put(unit, 0);
        }
        counts.put(UnitClass.HUNTER, 2);
        counts.put(UnitClass.STARFIGHTER, 33);
        counts.put(UnitClass.TROOPER, 12);
        counts.put(UnitClass.AIRCRAFT, 5);
        return new UnitCounts(counts);
    }

    private static InventionEntry findInvention(CampaignSnapshot snap, InventionId id) {
        return snap.inventions().stream()
                .filter(e -> id.equals(e.id()))
                .findFirst()
                .orElseThrow();
    }

    private record Mutation(String from, String to) {}

    private static byte[] rechecksum(byte[] original, Mutation... mutations) {
        String changed = new String(original, StandardCharsets.UTF_8);
        for (Mutation mutation : mutations) {
            assertThat(changed).contains(mutation.from());
            changed = changed.replace(mutation.from(), mutation.to());
        }
        var envelope = StrictJson.parseObject(changed, JsonBudget.NATIVE_SAVE, NullPolicy.ALLOW_FIELD_NULLS);
        return changed.replace(envelope.requireString("sha256"), envelope.canonicalSha256Excluding("sha256"))
                .getBytes(StandardCharsets.UTF_8);
    }
}
