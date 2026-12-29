package org.openreunion.session.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.colonies.ColonyState;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityId;
import org.openreunion.entity.EntityIdAllocator;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry;
import org.openreunion.forces.Forces;
import org.openreunion.forces.Forces.ForeignForce;
import org.openreunion.forces.Forces.Garrison;
import org.openreunion.forces.Forces.UnitCounts;
import org.openreunion.forces.PendingForeignLaunch;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.LocalActor;
import org.openreunion.model.SpyReportKind;
import org.openreunion.model.UnitClass;
import org.openreunion.politics.Politics;
import org.openreunion.spacelocal.ActiveLocalJob;
import org.openreunion.spacelocal.SpaceLocalState;
import org.openreunion.testing.CoreTestCatalogues;

class SpyReportDispatcherTest {
    private static final SystemId PHOENIX = new SystemId("phoenix");
    private static final BodyRef.Planet PRINCIPAL_BODY = BodyRef.planet(PHOENIX, 1);
    private static final BodyRef.Planet COLONY_BODY = BodyRef.planet(PHOENIX, 2);
    private static final BodyRef.Planet UNFOUNDED_BODY = BodyRef.planet(PHOENIX, 3);
    private static final FactionId JAANOSIAN = new FactionId("jaanosian");
    private static final FactionId MORGRUL = new FactionId("morgrul");

    @Test
    @DisplayName(
            "Political report kind 1 queues principal and secondary founded colonies, skips unfounded bodies, and upgrades NONE to POLITICAL")
    void kind1QueuesColoniesAndUpgradesReportLevelToPolitical() {
        DefinitionCatalogue catalogue = testCatalogue();
        Politics politics = new Politics(
                List.of(
                        new Politics.Holding(PRINCIPAL_BODY, new Politics.Foreign(MORGRUL), true),
                        new Politics.Holding(COLONY_BODY, new Politics.Foreign(MORGRUL), false),
                        new Politics.Holding(UNFOUNDED_BODY, new Politics.Foreign(MORGRUL), false)),
                List.of(
                        faction(JAANOSIAN, Set.of(), IntelligenceReportLevel.NONE),
                        faction(MORGRUL, Set.of(), IntelligenceReportLevel.NONE)));
        Map<BodyRef, ColonyState> colonies = new LinkedHashMap<>();
        colonies.put(PRINCIPAL_BODY, ColonyState.founded(5_000, 20, 3, 50.0, ColonyHazardState.NONE));
        colonies.put(COLONY_BODY, ColonyState.founded(3_000, 20, 3, 50.0, ColonyHazardState.NONE));
        colonies.put(UNFOUNDED_BODY, ColonyState.unfounded(ColonyHazardState.NONE));
        SpaceLocalState spaceLocal = spyJobState(3, SpyReportKind.POLITICAL);
        var dispatcher = new SpyReportDispatcher();
        var ids = EntityIdAllocator.create(EntityKind.NOTICE);

        Optional<HourSequence.CampaignAlertNotification> first = dispatcher.beginReport(
                3,
                SpyReportKind.POLITICAL,
                catalogue,
                politics,
                colonies,
                null,
                ids,
                body -> new LocalisedText.Plain("Long-" + body.taggedKey()));
        Optional<HourSequence.CampaignAlertNotification> second = dispatcher.pollNextModal();
        Optional<HourSequence.CampaignAlertNotification> third = dispatcher.pollNextModal();

        assertThat(first).isPresent();
        assertThat(first.get().kind()).isEqualTo("SPY_REPORT");
        assertThat(first.get().factionId()).isEqualTo("morgrul");
        assertThat(first.get().targetId()).isEqualTo(PRINCIPAL_BODY.taggedKey());
        assertThat(first.get().localisedText())
                .isEqualTo(LocalisedText.sequence(List.of(
                        LocalisedText.of(
                                TextKey.SPY_HEADER,
                                Map.of("faction", LocalisedText.of(TextKey.FACTION_PLURAL_MORGRUL))),
                        LocalisedText.of(TextKey.SPY_HOMEWORLD, Map.of("longBody", "Long-phoenix.p1")))));
        assertThat(second).isPresent();
        assertThat(second.get().targetId()).isEqualTo(COLONY_BODY.taggedKey());
        assertThat(second.get().localisedText())
                .isEqualTo(LocalisedText.sequence(List.of(
                        LocalisedText.of(
                                TextKey.SPY_HEADER,
                                Map.of("faction", LocalisedText.of(TextKey.FACTION_PLURAL_MORGRUL))),
                        LocalisedText.of(TextKey.SPY_COLONY, Map.of("longBody", "Long-phoenix.p2")))));
        assertThat(third).isEmpty();
        assertThat(politics.faction(MORGRUL).orElseThrow().intelligenceReportLevel())
                .isEqualTo(IntelligenceReportLevel.NONE);
        assertThat(spaceLocal.activeJob(LocalActor.SPY)).isPresent();

        Politics updated = dispatcher.commitFinish(catalogue, politics, spaceLocal);
        assertThat(updated.faction(MORGRUL).orElseThrow().intelligenceReportLevel())
                .isEqualTo(IntelligenceReportLevel.POLITICAL);
        assertThat(spaceLocal.activeJob(LocalActor.SPY)).isEmpty();
    }

    @Test
    @DisplayName("Political report kind 1 never downgrades a faction whose intelligence report level is MILITARY")
    void kind1DoesNotDowngradeMilitaryLevel() {
        DefinitionCatalogue catalogue = testCatalogue();
        Politics politics = new Politics(
                List.of(),
                List.of(
                        faction(JAANOSIAN, Set.of(), IntelligenceReportLevel.NONE),
                        faction(MORGRUL, Set.of(), IntelligenceReportLevel.MILITARY)));
        SpaceLocalState spaceLocal = spyJobState(3, SpyReportKind.POLITICAL);
        var dispatcher = new SpyReportDispatcher();

        dispatcher.beginReport(
                3,
                SpyReportKind.POLITICAL,
                catalogue,
                politics,
                Map.of(),
                null,
                EntityIdAllocator.create(EntityKind.NOTICE),
                ref -> LocalisedText.plain(ref.taggedKey()));
        Politics updated = dispatcher.commitFinish(catalogue, politics, spaceLocal);

        assertThat(updated.faction(MORGRUL).orElseThrow().intelligenceReportLevel())
                .isEqualTo(IntelligenceReportLevel.MILITARY);
        assertThat(spaceLocal.activeJob(LocalActor.SPY)).isEmpty();
    }

    @Test
    @DisplayName(
            "Army report kind 2 preserves faction slot numbering when skipping inactive or zero-mission forces and leaves report level unchanged")
    void kind2SkipsInactiveOrZeroMissionAndPreservesNumbering() {
        DefinitionCatalogue catalogue = testCatalogue();
        Politics politics = new Politics(
                List.of(),
                List.of(
                        faction(JAANOSIAN, Set.of(), IntelligenceReportLevel.NONE),
                        faction(MORGRUL, Set.of(), IntelligenceReportLevel.POLITICAL)));
        var allocator = EntityIdAllocator.createScoped(EntityKind.FOREIGN_FORCE, "morgrul");
        EntityId id1 = allocator.allocate();
        EntityId id2 = allocator.allocate();
        EntityId id3 = allocator.allocate();
        var activeUnits = unitCounts(12, 3, 1, 0, 45, 6, 2, 0);
        Forces forces = Forces.builder()
                .localForces(List.of())
                .garrisons(List.of())
                .foreignForces(List.of(
                        new OrderedEntityRegistry.Entry<>(
                                id1,
                                new ForeignForce(
                                        Optional.empty(),
                                        ForeignForceMission.ASSAULT,
                                        ForeignForceActivity.DORMANT,
                                        ForeignForceMission.NONE,
                                        0,
                                        0,
                                        UnitCounts.zero())),
                        new OrderedEntityRegistry.Entry<>(
                                id2,
                                new ForeignForce(
                                        Optional.of(PRINCIPAL_BODY),
                                        ForeignForceMission.NONE,
                                        ForeignForceActivity.STATIONED,
                                        ForeignForceMission.NONE,
                                        0,
                                        0,
                                        UnitCounts.zero())),
                        new OrderedEntityRegistry.Entry<>(
                                id3,
                                new ForeignForce(
                                        Optional.of(COLONY_BODY),
                                        ForeignForceMission.ASSAULT,
                                        ForeignForceActivity.STATIONED,
                                        ForeignForceMission.NONE,
                                        0,
                                        0,
                                        activeUnits))))
                .playerFleets(List.of())
                .localAllocator(0L)
                .foreignAllocators(Map.of(MORGRUL, allocator.lastIssuedSequence()))
                .playerFleetAllocator(0L)
                .fleetAccess(false)
                .groupKindPermissions(List.of(false, false, false, false))
                .pendingLaunch(new PendingForeignLaunch.None())
                .build();
        SpaceLocalState spaceLocal = spyJobState(3, SpyReportKind.ARMY);
        var dispatcher = new SpyReportDispatcher();

        Optional<HourSequence.CampaignAlertNotification> modal = dispatcher.beginReport(
                3,
                SpyReportKind.ARMY,
                catalogue,
                politics,
                Map.of(),
                forces,
                EntityIdAllocator.create(EntityKind.NOTICE),
                ref -> LocalisedText.plain(ref.taggedKey()));

        assertThat(modal).isPresent();
        assertThat(modal.get().targetId()).isEqualTo(COLONY_BODY.taggedKey());
        assertThat(modal.get().localisedText())
                .isEqualTo(LocalisedText.sequence(List.of(
                        LocalisedText.of(
                                TextKey.SPY_HEADER,
                                Map.of("faction", LocalisedText.of(TextKey.FACTION_PLURAL_MORGRUL))),
                        LocalisedText.of(TextKey.SPY_FLEET_POWER_HEADER, Map.of("number", 3)),
                        spyUnitLine(12, TextKey.SPY_SHIP_LABEL_HUNTER),
                        spyUnitLine(3, TextKey.SPY_SHIP_LABEL_FIGHTER),
                        spyUnitLine(1, TextKey.SPY_SHIP_LABEL_DESTROYER),
                        spyUnitLine(0, TextKey.SPY_SHIP_LABEL_CRUISER),
                        spyUnitLine(45, TextKey.SPY_GROUND_LABEL_TROOPER),
                        spyUnitLine(6, TextKey.SPY_GROUND_LABEL_TANK),
                        spyUnitLine(2, TextKey.SPY_GROUND_LABEL_AIRCRAFT),
                        spyUnitLine(0, TextKey.SPY_GROUND_LABEL_MISSILE))));
        assertThat(dispatcher.pollNextModal()).isEmpty();

        Politics updated = dispatcher.commitFinish(catalogue, politics, spaceLocal);
        assertThat(updated.faction(MORGRUL).orElseThrow().intelligenceReportLevel())
                .isEqualTo(IntelligenceReportLevel.POLITICAL);
        assertThat(spaceLocal.activeJob(LocalActor.SPY)).isEmpty();
    }

    @Test
    @DisplayName(
            "Garrison report kind 3 formats unsigned 16-bit unit counts including 40000 and upgrades faction report level to MILITARY")
    void kind3FormatsUnsignedCountsAndUpgradesToMilitary() {
        DefinitionCatalogue catalogue = testCatalogue();
        Politics politics = new Politics(
                List.of(new Politics.Holding(PRINCIPAL_BODY, new Politics.Foreign(MORGRUL), true)),
                List.of(
                        faction(JAANOSIAN, Set.of(), IntelligenceReportLevel.NONE),
                        faction(MORGRUL, Set.of(), IntelligenceReportLevel.POLITICAL)));
        Map<BodyRef, ColonyState> colonies =
                Map.of(PRINCIPAL_BODY, ColonyState.founded(4_000, 20, 3, 50.0, ColonyHazardState.NONE));
        Forces forces = Forces.builder()
                .localForces(List.of())
                .garrisons(List.of(new Garrison(PRINCIPAL_BODY, unitCounts(40_000, 1, 2, 3, 40_000, 5, 6, 7))))
                .foreignForces(List.of())
                .playerFleets(List.of())
                .localAllocator(0L)
                .foreignAllocators(Map.of())
                .playerFleetAllocator(0L)
                .fleetAccess(false)
                .groupKindPermissions(List.of(false, false, false, false))
                .pendingLaunch(new PendingForeignLaunch.None())
                .build();
        SpaceLocalState spaceLocal = spyJobState(3, SpyReportKind.GARRISON);
        var dispatcher = new SpyReportDispatcher();

        Optional<HourSequence.CampaignAlertNotification> modal = dispatcher.beginReport(
                3,
                SpyReportKind.GARRISON,
                catalogue,
                politics,
                colonies,
                forces,
                EntityIdAllocator.create(EntityKind.NOTICE),
                _ -> new LocalisedText.Plain("Phoenix One"));

        assertThat(modal).isPresent();
        assertThat(modal.get().localisedText())
                .isEqualTo(LocalisedText.sequence(List.of(
                        LocalisedText.of(
                                TextKey.SPY_HEADER,
                                Map.of("faction", LocalisedText.of(TextKey.FACTION_PLURAL_MORGRUL))),
                        LocalisedText.of(TextKey.SPY_GARRISON_HEADER, Map.of("longBody", "Phoenix One")),
                        spyUnitLine(40_000, TextKey.SPY_SHIP_LABEL_HUNTER),
                        spyUnitLine(1, TextKey.SPY_SHIP_LABEL_FIGHTER),
                        spyUnitLine(2, TextKey.SPY_SHIP_LABEL_DESTROYER),
                        spyUnitLine(3, TextKey.SPY_SHIP_LABEL_CRUISER),
                        spyUnitLine(40_000, TextKey.SPY_GROUND_LABEL_TROOPER),
                        spyUnitLine(5, TextKey.SPY_GROUND_LABEL_TANK),
                        spyUnitLine(6, TextKey.SPY_GROUND_LABEL_AIRCRAFT),
                        spyUnitLine(7, TextKey.SPY_GROUND_LABEL_MISSILE))));

        Politics updated = dispatcher.commitFinish(catalogue, politics, spaceLocal);
        assertThat(updated.faction(MORGRUL).orElseThrow().intelligenceReportLevel())
                .isEqualTo(IntelligenceReportLevel.MILITARY);
        assertThat(spaceLocal.activeJob(LocalActor.SPY)).isEmpty();
    }

    @Test
    @DisplayName(
            "Weapon capabilities report kind 4 lists unlocked ship and ground classes and leaves report level unchanged")
    void kind4FormatsCapabilitiesInCanonicalOrder() {
        DefinitionCatalogue catalogue = testCatalogue();
        Politics politics = new Politics(
                List.of(),
                List.of(
                        faction(JAANOSIAN, Set.of(), IntelligenceReportLevel.NONE),
                        faction(
                                MORGRUL,
                                Set.of(UnitClass.CRUISER, UnitClass.HUNTER, UnitClass.AIRCRAFT, UnitClass.TROOPER),
                                IntelligenceReportLevel.NONE)));
        SpaceLocalState spaceLocal = spyJobState(3, SpyReportKind.WEAPONS);
        var dispatcher = new SpyReportDispatcher();

        Optional<HourSequence.CampaignAlertNotification> modal = dispatcher.beginReport(
                3,
                SpyReportKind.WEAPONS,
                catalogue,
                politics,
                Map.of(),
                null,
                EntityIdAllocator.create(EntityKind.NOTICE),
                ref -> LocalisedText.plain(ref.taggedKey()));

        assertThat(modal).isPresent();
        assertThat(modal.get().targetId()).isEqualTo("morgrul");
        assertThat(modal.get().localisedText())
                .isEqualTo(LocalisedText.sequence(List.of(
                        LocalisedText.of(
                                TextKey.SPY_HEADER,
                                Map.of("faction", LocalisedText.of(TextKey.FACTION_PLURAL_MORGRUL))),
                        LocalisedText.of(TextKey.SPY_WEAPONS_HEADER),
                        LocalisedText.of(TextKey.SPY_SHIP_LABEL_HUNTER),
                        LocalisedText.of(TextKey.SPY_SHIP_LABEL_CRUISER),
                        LocalisedText.of(TextKey.SPY_GROUND_LABEL_TROOPER),
                        LocalisedText.of(TextKey.SPY_GROUND_LABEL_AIRCRAFT))));

        Politics updated = dispatcher.commitFinish(catalogue, politics, spaceLocal);
        assertThat(updated.faction(MORGRUL).orElseThrow().intelligenceReportLevel())
                .isEqualTo(IntelligenceReportLevel.NONE);
        assertThat(spaceLocal.activeJob(LocalActor.SPY)).isEmpty();
    }

    @Test
    @DisplayName(
            "Out-of-range raceIndex emits no modals, leaves politics unchanged, and still clears the active spy job")
    void outOfRangeRaceIndexIsNoOpExceptClearingSpyJob() {
        DefinitionCatalogue catalogue = testCatalogue();
        Politics politics = new Politics(
                List.of(),
                List.of(
                        faction(JAANOSIAN, Set.of(), IntelligenceReportLevel.NONE),
                        faction(MORGRUL, Set.of(), IntelligenceReportLevel.POLITICAL)));
        SpaceLocalState spaceLocal = spyJobState(3, SpyReportKind.GARRISON);
        var dispatcher = new SpyReportDispatcher();

        Optional<HourSequence.CampaignAlertNotification> modal = dispatcher.beginReport(
                99,
                SpyReportKind.GARRISON,
                catalogue,
                politics,
                Map.of(),
                null,
                EntityIdAllocator.create(EntityKind.NOTICE),
                ref -> LocalisedText.plain(ref.taggedKey()));
        Politics updated = dispatcher.commitFinish(catalogue, politics, spaceLocal);

        assertThat(modal).isEmpty();
        assertThat(updated).isEqualTo(politics);
        assertThat(spaceLocal.activeJob(LocalActor.SPY)).isEmpty();
    }

    @Test
    @DisplayName("clear discards queued modals and pending finish so commitFinish leaves state untouched")
    void clearDiscardsPendingState() {
        DefinitionCatalogue catalogue = testCatalogue();
        Politics politics = new Politics(
                List.of(new Politics.Holding(PRINCIPAL_BODY, new Politics.Foreign(MORGRUL), true)),
                List.of(
                        faction(JAANOSIAN, Set.of(), IntelligenceReportLevel.NONE),
                        faction(MORGRUL, Set.of(), IntelligenceReportLevel.NONE)));
        SpaceLocalState spaceLocal = spyJobState(3, SpyReportKind.GARRISON);
        var dispatcher = new SpyReportDispatcher();

        dispatcher.beginReport(
                3,
                SpyReportKind.GARRISON,
                catalogue,
                politics,
                Map.of(PRINCIPAL_BODY, ColonyState.founded(2_000, 20, 3, 50.0, ColonyHazardState.NONE)),
                null,
                EntityIdAllocator.create(EntityKind.NOTICE),
                ref -> LocalisedText.plain(ref.taggedKey()));
        dispatcher.clear();

        assertThat(dispatcher.pollNextModal()).isEmpty();
        assertThat(dispatcher.commitFinish(catalogue, politics, spaceLocal)).isEqualTo(politics);
        assertThat(spaceLocal.activeJob(LocalActor.SPY)).isPresent();
    }

    private static Politics.Faction faction(FactionId id, Set<UnitClass> caps, IntelligenceReportLevel level) {
        return new Politics.Faction(id, Optional.empty(), true, FactionRelation.HOSTILE, 10, caps, 0, level);
    }

    private static SpaceLocalState spyJobState(int raceIndex, SpyReportKind reportKind) {
        SpaceLocalState base = SpaceLocalState.initial();
        Map<LocalActor, Integer> avail = new EnumMap<>(LocalActor.class);
        for (LocalActor actor : LocalActor.values()) {
            avail.put(actor, base.availability(actor));
        }
        return SpaceLocalState.restore(
                avail,
                base.localFlags(),
                List.of(new ActiveLocalJob.SpyAssignment(1, raceIndex, reportKind)),
                base.windowComponentStamps(),
                Optional.empty());
    }

    private static UnitCounts unitCounts(
            int hunter, int fighter, int destroyer, int cruiser, int trooper, int tank, int aircraft, int missile) {
        var map = new EnumMap<UnitClass, Integer>(UnitClass.class);
        map.put(UnitClass.HUNTER, hunter);
        map.put(UnitClass.STARFIGHTER, fighter);
        map.put(UnitClass.DESTROYER, destroyer);
        map.put(UnitClass.CRUISER, cruiser);
        map.put(UnitClass.TROOPER, trooper);
        map.put(UnitClass.BATTLE_TANK, tank);
        map.put(UnitClass.AIRCRAFT, aircraft);
        map.put(UnitClass.MISSILE_LAUNCHER, missile);
        return new UnitCounts(map);
    }

    private static LocalisedText spyUnitLine(int count, TextKey labelKey) {
        return LocalisedText.of(
                TextKey.SPY_UNIT_COUNT_LINE, Map.of("count", count, "label", LocalisedText.of(labelKey)));
    }

    private static DefinitionCatalogue testCatalogue() {
        return CoreTestCatalogues.standard();
    }
}
