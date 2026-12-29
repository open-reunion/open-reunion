package org.openreunion.session.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.colonies.ReconnaissanceState;
import org.openreunion.colonies.ReconnaissanceState.ReconMilestone;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityId;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry;
import org.openreunion.facilities.FacilityManager;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.initialisation.CampaignInitialiser;
import org.openreunion.initialisation.CampaignInitialiser.InitialisedCampaign;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.manufacturing.ManufacturingState;
import org.openreunion.model.HeroId;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.persistence.CampaignSnapshot.InventionEntry;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.random.DrawTapeEntry;
import org.openreunion.random.DrawTapeRandom;
import org.openreunion.random.ReunionLcg32;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.technology.ResearchManager;
import org.openreunion.technology.TechnologyIdeas;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Context;
import org.openreunion.time.OpportunityGate.Phase;
import org.openreunion.treasury.Treasury;

class HourSequenceTest {
    private static final InventionId SATELLITE_CARRIER = new InventionId("satellite-carrier");
    private static final InventionId MINER_STATION = new InventionId("miner-station");

    @Test
    @DisplayName(
            "Simultaneous idea expiries hold separate acknowledgements in invention order within one midnight hour")
    void resumesWithoutRepeatingWork() {
        var catalogue = CoreTestCatalogues.standard();
        var technology = technologyForAllCatalogueInventions(catalogue);
        var scheduleRandom = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(0, 0), new DrawTapeEntry.Word(1, 0)));
        assertThat(technology.schedule(SATELLITE_CARRIER, 1, 0, scheduleRandom)).isTrue();
        assertThat(technology.schedule(SATELLITE_CARRIER, 190, 1, scheduleRandom))
                .isFalse();
        assertThat(technology.schedule(MINER_STATION, 1, 1, scheduleRandom)).isTrue();
        var start = new GameDate(2927, 8, 13, 23);
        var hour = fullHourSequence(start, 100, technology, catalogue);
        var hourRandom = new ReunionLcg32(101L);

        assertThat(hour.opportunity(Phase.WAITING, Context.RUNNING, true, hourRandom))
                .isEqualTo(1);
        var first =
                (HourSequence.IdeaReadyNotification) hour.pendingNotification().orElseThrow();
        assertThat(first.invention()).isEqualTo(MINER_STATION);
        assertThat(technology.knowledge(MINER_STATION)).isEqualTo(ResearchKnowledge.UNKNOWN);
        assertThat(hour.date()).isEqualTo(start.nextHour());
        assertThat(hour.counter()).isEqualTo(101);
        assertThat(hour.noticeAllocatorLastSequence()).isEqualTo(1L);
        assertThat(hour.opportunity(Phase.WAITING, Context.RUNNING, true, hourRandom))
                .isZero();
        assertThat(hour.boostClock(ClockGesture.LEFT_RELEASED)).isFalse();
        assertThat(hour.acknowledge(EntityId.of(EntityKind.NOTICE, 12), hourRandom))
                .isFalse();

        assertThat(hour.acknowledge(first.id(), hourRandom)).isTrue();
        assertThat(technology.knowledge(MINER_STATION)).isEqualTo(ResearchKnowledge.AVAILABLE);
        var second =
                (HourSequence.IdeaReadyNotification) hour.pendingNotification().orElseThrow();
        assertThat(second.invention()).isEqualTo(SATELLITE_CARRIER);
        assertThat(second.id()).isNotEqualTo(first.id());
        assertThat(hour.acknowledge(first.id(), hourRandom)).isFalse();
        assertThat(technology.knowledge(SATELLITE_CARRIER)).isEqualTo(ResearchKnowledge.UNKNOWN);
        assertThat(hour.acknowledge(second.id(), hourRandom)).isTrue();

        assertThat(hour.pendingNotification()).isEmpty();
        assertThat(hour.noticeAllocatorLastSequence()).isEqualTo(2L);
        assertThat(hour.date()).isEqualTo(start.nextHour());
        assertThat(hour.counter()).isZero();
        assertThat(scheduleRandom.drawCount()).isEqualTo(2);
        assertThat(technology.schedule(SATELLITE_CARRIER, 1, 0, scheduleRandom)).isFalse();
        assertThat(hour.acknowledge(second.id(), hourRandom)).isFalse();
    }

    @Test
    @DisplayName(
            "A Disk midnight continued in the room preserves the notice and matches uninterrupted state and RNG across ACK")
    void resumesOwedHourWithNoticeAndNoDraw() {
        var catalogue = CoreTestCatalogues.standard();
        var initialRandom = new ReunionLcg32(29L);
        var seed = withIdea(catalogue, CoreTestCatalogues.standardSeed(catalogue), SATELLITE_CARRIER, 1, 0);
        var initialised = CampaignInitialiser.initialiseSeed(
                catalogue,
                seed,
                SessionSetupCommandHandler.syntheticServiceBaseline(catalogue),
                HeroId.HERO_ONE,
                ImprovementSelections.allOff(),
                initialRandom);
        var lock = new SessionLock();
        var storage = SaveStorage.unavailable();
        lock.runLocked(() -> {
            var seedState = new CampaignState(lock, initialised, catalogue);
            var dueSnapshot = seedState
                    .toSnapshot(
                            0L,
                            catalogue,
                            NavigationScreen.CAMPAIGN_DISK,
                            ContinuationKind.AWAITING_INPUT,
                            Phase.HELD,
                            Context.DISK)
                    .toBuilder()
                    .opportunityCounter(101)
                    .build();
            var uninterrupted = CampaignState.restore(
                    lock, dueSnapshot, catalogue, new ReunionLcg32(initialRandom.stateUnsigned()));
            uninterrupted.enableWorkingDeveloperForTesting();
            uninterrupted.advanceOpportunity(
                    Phase.HELD, Context.DISK, catalogue, 1, NavigationScreen.CAMPAIGN_DISK, storage);
            var pending = uninterrupted.toPublicView();
            assertThat(uninterrupted.hasPendingNotice()).isTrue();

            var candidate = uninterrupted.rollingCandidate().orElseThrow();
            assertThat(candidate.continuation()).isEqualTo(ContinuationKind.HOUR_READY);
            var freshRandom = new ReunionLcg32(initialRandom.stateUnsigned());
            long start = freshRandom.stateUnsigned();
            var restored = CampaignState.restore(lock, candidate, catalogue, freshRandom);
            restored.enableWorkingDeveloperForTesting();
            restored.initialiseRollingCandidate(2, catalogue, NavigationScreen.CAMPAIGN_DISK);
            assertThat(restored.rollingCandidate().orElseThrow().admittedContext())
                    .isEqualTo(Context.DISK);
            assertThat(restored.date()).isEqualTo(candidate.date());
            assertThat(restored.drawCount()).isZero();
            assertThat(restored.advanceOpportunity(
                            Phase.WAITING, Context.RUNNING, catalogue, 2, NavigationScreen.COMMAND_ROOM, storage))
                    .isEqualTo(1);
            assertThat(restored.lastInputPhase()).isEqualTo(Phase.HELD);
            assertThat(restored.toPublicView()).isEqualTo(pending);
            assertThat(restored.opportunityCounter()).isEqualTo(101);
            assertThat(restored.drawCount()).isZero();
            assertThat(freshRandom.stateUnsigned()).isEqualTo(start);

            var notice = EntityId.of(EntityKind.NOTICE, 1);
            assertThat(restored.acknowledgeNotice(notice, storage)).isTrue();
            assertThat(uninterrupted.acknowledgeNotice(notice, storage)).isTrue();
            assertThat(restored.acknowledgeNotice(notice, storage)).isFalse();
            assertThat(restored.toPublicView()).isEqualTo(uninterrupted.toPublicView());
            assertThat(restored.opportunityCounter()).isZero();
            assertThat(restored.random().stateUnsigned())
                    .isEqualTo(uninterrupted.random().stateUnsigned());
        });
    }

    @Test
    @DisplayName("Only working-developer hours mature ideas and the sixteenth ACK keeps monotonic notice sequences")
    void preservesIdeaEligibilityAndMonotonicNoticeSequences() {
        var inventions = IntStream.rangeClosed(1, 16)
                .mapToObj(index -> new InventionId("device-" + index))
                .toList();
        var catalogue = CoreTestCatalogues.withZeroReqInventions(CoreTestCatalogues.standard(), inventions);
        var technology = technologyForAllCatalogueInventions(catalogue);
        var tape = new DrawTapeRandom(inventions.stream()
                .<DrawTapeEntry>map(_ -> new DrawTapeEntry.Word(0, 0))
                .toList());
        for (var invention : inventions) {
            assertThat(technology.schedule(invention, 1, 0, tape)).isTrue();
        }
        var hour = fullHourSequence(new GameDate(2927, 8, 13, 23), 100, technology, catalogue);
        var hourRandom = new ReunionLcg32(202L);
        assertThat(hour.opportunity(Phase.WAITING, Context.RUNNING, false, hourRandom))
                .isEqualTo(1);
        assertThat(hour.pendingNotification()).isEmpty();
        assertThat(hour.noticeAllocatorLastSequence()).isZero();
        assertThat(hour.boostClock(ClockGesture.LEFT_RELEASED)).isTrue();
        assertThat(hour.opportunity(Phase.WAITING, Context.RUNNING, true, hourRandom))
                .isEqualTo(1);
        for (var invention : inventions) {
            var notice = (HourSequence.IdeaReadyNotification)
                    hour.pendingNotification().orElseThrow();
            assertThat(notice.invention()).isEqualTo(invention);
            assertThat(hour.acknowledge(notice.id(), hourRandom)).isTrue();
        }
        assertThat(hour.pendingNotification()).isEmpty();
        assertThat(hour.noticeAllocatorLastSequence()).isEqualTo(inventions.size());
        assertThat(hour.acknowledge(EntityId.of(EntityKind.NOTICE, 1), hourRandom))
                .isFalse();
        assertThat(hour.date()).isEqualTo(new GameDate(2927, 8, 14, 1));
        assertThat(tape.remaining()).isZero();
    }

    @Test
    @DisplayName("Controlled post-restore streams match an equal seed and diverge on a distinct next-draw seed")
    void controlledPostRestoreStreamsMatchAndDivergeAsSeeded() {
        var catalogue = CoreTestCatalogues.standard();
        var seed = CoreTestCatalogues.standardSeed(catalogue);
        var initialRandom = new ReunionLcg32(42L);
        InitialisedCampaign initialised = CampaignInitialiser.initialiseSeed(
                catalogue,
                seed,
                OrderedEntityRegistry.create(EntityKind.FACILITY),
                HeroId.HERO_ONE,
                ImprovementSelections.allOff(),
                initialRandom);
        var lock = new SessionLock();
        var storage = SaveStorage.unavailable();
        long divergedSeed = 0L;
        int uninterruptedPreview = new ReunionLcg32(initialRandom.stateUnsigned()).nextWord(20);
        for (long candidate = 1L; candidate < 10_000L; candidate++) {
            if (new ReunionLcg32(candidate).nextWord(20) != uninterruptedPreview) {
                divergedSeed = candidate;
                break;
            }
        }
        assertThat(divergedSeed).isPositive();
        final long chosenDivergedSeed = divergedSeed;

        lock.runLocked(() -> {
            var uninterrupted = new CampaignState(lock, initialised, catalogue);
            uninterrupted.enableWorkingDeveloperForTesting();
            var snapshot = uninterrupted.toSnapshot(
                    1L,
                    catalogue,
                    NavigationScreen.COMMAND_ROOM,
                    ContinuationKind.AWAITING_INPUT,
                    Phase.WAITING,
                    Context.RUNNING);

            var matched =
                    CampaignState.restore(lock, snapshot, catalogue, new ReunionLcg32(initialRandom.stateUnsigned()));
            var diverged = CampaignState.restore(lock, snapshot, catalogue, new ReunionLcg32(chosenDivergedSeed));
            matched.enableWorkingDeveloperForTesting();
            diverged.enableWorkingDeveloperForTesting();

            assertThat(matched.drawCount()).isZero();
            assertThat(diverged.drawCount()).isZero();
            assertThat(matched.sampledDeadline()).isEqualTo(uninterrupted.sampledDeadline());
            assertThat(diverged.sampledDeadline()).isEqualTo(uninterrupted.sampledDeadline());

            assertThat(uninterrupted.technology().schedule(SATELLITE_CARRIER, 1, 20, uninterrupted.random()))
                    .isTrue();
            assertThat(matched.technology().schedule(SATELLITE_CARRIER, 1, 20, matched.random()))
                    .isTrue();
            assertThat(diverged.technology().schedule(SATELLITE_CARRIER, 1, 20, diverged.random()))
                    .isTrue();

            assertThat(matched.technology().ideaHours(SATELLITE_CARRIER))
                    .isEqualTo(uninterrupted.technology().ideaHours(SATELLITE_CARRIER));
            assertThat(diverged.technology().ideaHours(SATELLITE_CARRIER))
                    .isNotEqualTo(uninterrupted.technology().ideaHours(SATELLITE_CARRIER));

            int targetHours = uninterrupted.technology().ideaHours(SATELLITE_CARRIER);
            for (int h = 0; h < targetHours; h++) {
                uninterrupted.boostClock(ClockGesture.LEFT_RELEASED);
                uninterrupted.advanceOpportunity(
                        Phase.WAITING, Context.RUNNING, catalogue, h + 1L, NavigationScreen.COMMAND_ROOM, storage);
                matched.boostClock(ClockGesture.LEFT_RELEASED);
                matched.advanceOpportunity(
                        Phase.WAITING, Context.RUNNING, catalogue, h + 1L, NavigationScreen.COMMAND_ROOM, storage);
                diverged.boostClock(ClockGesture.LEFT_RELEASED);
                diverged.advanceOpportunity(
                        Phase.WAITING, Context.RUNNING, catalogue, h + 1L, NavigationScreen.COMMAND_ROOM, storage);
            }

            assertThat(uninterrupted.hasPendingNotice()).isTrue();
            assertThat(matched.hasPendingNotice()).isTrue();
            assertThat(matched.toPublicView()).isEqualTo(uninterrupted.toPublicView());
            assertThat(matched.random().stateUnsigned())
                    .isEqualTo(uninterrupted.random().stateUnsigned());
            assertThat(diverged.hasPendingNotice())
                    .isEqualTo(diverged.technology().ideaHours(SATELLITE_CARRIER) == 0);
            assertThat(diverged.toPublicView()).isNotEqualTo(uninterrupted.toPublicView());
        });
    }

    @Test
    @DisplayName(
            "Foreign colony reconnaissance notices format faction display names while preserving faction subject IDs")
    void foreignColonyReconNoticeUsesFactionPluralDisplayNameAndPreservesSubjectId() {
        var mirachColony =
                new ReconMilestone.ForeignColonyFound(BodyRef.parseTaggedKey("mirach.p3"), new FactionId("morgrul"));
        var phoenixColony =
                new ReconMilestone.ForeignColonyFound(BodyRef.parseTaggedKey("phoenix.p5"), new FactionId("phelonian"));

        assertThat(HourSequence.reconLocalised(mirachColony, "Mirach 3"))
                .isEqualTo(LocalisedText.of(
                        TextKey.NOTICE_RECON_FOREIGN_COLONY,
                        Map.of("body", "Mirach 3", "faction", LocalisedText.of(TextKey.FACTION_PLURAL_MORGRUL))));
        assertThat(HourSequence.reconSubject(mirachColony)).isEqualTo("morgrul");

        assertThat(HourSequence.reconLocalised(phoenixColony, "Phoenix 5"))
                .isEqualTo(LocalisedText.of(
                        TextKey.NOTICE_RECON_FOREIGN_COLONY,
                        Map.of("body", "Phoenix 5", "faction", LocalisedText.of(TextKey.FACTION_PLURAL_PHELONIAN))));
        assertThat(HourSequence.reconSubject(phoenixColony)).isEqualTo("phelonian");
    }

    @Test
    @DisplayName("HourSequence builder rejects null catalogue and missing required owners")
    void hourSequenceBuilderRejectsMissingRequiredOwners() {
        var technology =
                new TechnologyIdeas(List.of(SATELLITE_CARRIER), Map.of(SATELLITE_CARRIER, ResearchKnowledge.UNKNOWN));
        var catalogue = CoreTestCatalogues.standard();
        var date = new GameDate(2927, 8, 13, 23);

        assertThatThrownBy(() -> HourSequence.builder(date, 0, technology, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() ->
                        HourSequence.builder(date, 0, technology, catalogue).build())
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("treasury");
        assertThatThrownBy(() ->
                        HourSequence.builder(date, 0, technology, catalogue).treasury(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("treasury");
    }

    private static TechnologyIdeas technologyForAllCatalogueInventions(DefinitionCatalogue catalogue) {
        var order = catalogue.inventions().stream().map(inv -> inv.id()).toList();
        var knowledge = order.stream().collect(Collectors.toMap(Function.identity(), _ -> ResearchKnowledge.UNKNOWN));
        return new TechnologyIdeas(order, knowledge);
    }

    private static HourSequence fullHourSequence(
            GameDate date, int counter, TechnologyIdeas technology, DefinitionCatalogue catalogue) {
        var seed = CoreTestCatalogues.standardSeed(catalogue);
        var baselineFacilities = SessionSetupCommandHandler.syntheticServiceBaseline(catalogue);
        var state = CampaignInitialiser.initialiseSeed(
                        catalogue,
                        seed,
                        baselineFacilities,
                        HeroId.HERO_ONE,
                        ImprovementSelections.allOff(),
                        new ReunionLcg32(99L))
                .strategic();
        var eco = state.economy();
        var rec = state.records();
        var manufacturingZeros = catalogue.recipes().stream().collect(Collectors.toMap(r -> r.id(), _ -> 0));
        var remainingWork = technology.inventionOrder().stream()
                .collect(Collectors.toMap(
                        Function.identity(),
                        id -> catalogue.invention(id).research().baseTime()));
        return HourSequence.builder(date, counter, technology, catalogue)
                .treasury(new Treasury(120_000L, 0))
                .stores(eco.toStores(OreAmounts.ZERO, rec.items()))
                .personnel(eco.toPersonnelState(rec.candidateMemory()))
                .facilities(FacilityManager.restore(
                        baselineFacilities.lastIssuedSequence(),
                        baselineFacilities.orderedEntries(),
                        Map.of(),
                        List.of()))
                .forces(state.forces())
                .politics(state.politics())
                .colonies(new LinkedHashMap<>(eco.toColonyStates(rec.colonies())))
                .spaceLocal(eco.toSpaceLocalState(rec.localAvailability()))
                .systemKnowledge(new LinkedHashMap<>(seed.universe().systems()))
                .planetKnowledge(new LinkedHashMap<>(seed.universe().planets()))
                .bodyDroids(new LinkedHashMap<>())
                .stationExpansionEnabled(false)
                .storageAlertsEnabled(false)
                .extendedBuildingsEnabled(false)
                .tradeRoutesEnabled(false)
                .bodyNameLookup(Function.identity())
                .researchManager(ResearchManager.restore(technology, remainingWork))
                .manufacturing(ManufacturingState.restore(catalogue, 10, manufacturingZeros, manufacturingZeros))
                .reconnaissance(ReconnaissanceState.initialise(catalogue, Map.of()))
                .build();
    }

    private static NewGameSeed withIdea(
            DefinitionCatalogue catalogue, NewGameSeed seed, InventionId id, int baseHours, int bound) {
        var updated = seed.inventions().stream()
                .map(entry -> entry.id().equals(id)
                        ? new InventionEntry(
                                id,
                                ResearchKnowledge.UNKNOWN,
                                baseHours + (bound == 0 ? 0 : new ReunionLcg32(1L).nextWord(bound)))
                        : entry)
                .toList();
        return seed.toBuilder().inventions(updated).build();
    }
}
