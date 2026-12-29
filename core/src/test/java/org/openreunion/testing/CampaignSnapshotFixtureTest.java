package org.openreunion.testing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.BodyId;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.forces.Forces;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SpaceLocalFlag;
import org.openreunion.model.StaffRole;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveSlotSummary;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.persistence.StrategicState;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.time.OpportunityGate;

class CampaignSnapshotFixtureTest {
    @Test
    @DisplayName("CoreTestCatalogues provides validated minimal, standard, and edge-case overridden catalogues")
    void coreTestCataloguesAndOverrides() {
        DefinitionCatalogue minimal = CoreTestCatalogues.minimal();
        assertThat(minimal.systems()).hasSize(1);
        assertThat(minimal.bodies()).hasSize(6);

        DefinitionCatalogue standard = CoreTestCatalogues.standard();
        assertThat(standard.systems()).hasSize(8);
        assertThat(standard.factions()).hasSize(11);
        assertThat(standard.inventions()).hasSize(30);

        DefinitionCatalogue overridden = CoreTestCatalogues.override(standard)
                .withBodyOreRichness("phoenix.p1", new OreAmounts(10, 200, 0, 0, 0, 0))
                .withFacilityEnergyDemand("energy-shield", 2_500)
                .build();
        assertThat(overridden.body(new BodyId("phoenix.p1")).oreRichness().energon())
                .isEqualTo(200);
        assertThat(overridden.facilityType(new FacilityTypeId("energy-shield")).energyDemand())
                .isEqualTo(2_500);
        // Original standard catalogue remains immutable and unchanged.
        assertThat(standard.body(new BodyId("phoenix.p1")).oreRichness().energon())
                .isEqualTo(255);
    }

    @Test
    @DisplayName("CampaignSnapshotFixture preserves base defaults and applies typed mutations immutably")
    void fixtureAppliesTypedMutationsWithoutMutatingBase() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.standard();
        CampaignSnapshot base = baseSnapshot(catalogue);

        CampaignSnapshot mutated = CampaignSnapshotFixture.mutate(
                base,
                fx -> fx.credits(450_000L)
                        .homeOresUniform(5_000)
                        .markBodyKnown("antares.p2", 40, true)
                        .markInventionsDone(List.of("satellite", "hunter"))
                        .appointRole(StaffRole.PILOT, "bruce-jordan", 3)
                        .setLocalFlags(Set.of(SpaceLocalFlag.BARTENDER_LEAGUE_TIP_PAID))
                        .setFactionRelation("morgrul", "mirach.p3", true, FactionRelation.HOSTILE)
                        .setFactionIntelligence("morgrul", IntelligenceReportLevel.MILITARY)
                        .unlockAllFleetAccess(1L, "1")
                        .upsertArmyFleet(
                                "1", "Strike", FleetStatus.ORBITING, "amnesty.p5", 0, Map.of(UnitClass.HUNTER, 12))
                        .upsertForeignForce(
                                "1",
                                "morgrul",
                                "mirach.p3",
                                ForeignForceMission.STATIONED,
                                ForeignForceActivity.STATIONED,
                                8)
                        .stockHomeItems(Map.of("satellite", 3))
                        .addHomeFacility("mine", 20, 20));

        assertThat(base.credits()).isEqualTo(120_000L);
        assertThat(base.strategic().forces().playerFleets()).isEmpty();
        assertThat(base.strategic().forces().foreignForces()).isEmpty();

        assertThat(mutated.credits()).isEqualTo(450_000L);
        assertThat(mutated.homeOres().detoxin()).isEqualTo(5_000);
        assertThat(mutated.strategic().economy().personnel().appointments())
                .containsEntry(StaffRole.PILOT, "bruce-jordan");
        assertThat(mutated.strategic().economy().spaceLocal().localFlags())
                .containsExactly(SpaceLocalFlag.BARTENDER_LEAGUE_TIP_PAID);
        assertThat(mutated.strategic().forces().playerFleets()).hasSize(1);
        assertThat(mutated.strategic().forces().foreignForces()).hasSize(1);
        assertThat(mutated.strategic().records().items()).containsEntry("satellite", 3);
        assertThat(mutated.facilities()).hasSize(base.facilities().size() + 1);
        assertThat(mutated.inventions())
                .filteredOn(i -> "satellite".equals(i.id().value()))
                .singleElement()
                .satisfies(i -> assertThat(i.knowledge()).isEqualTo(ResearchKnowledge.DONE));
    }

    @Test
    @DisplayName("CampaignSnapshotFixture rejects invalid body keys, blank IDs, and out-of-range invariants")
    void fixtureRejectsInvalidOverrides() {
        CampaignSnapshot base = baseSnapshot(CoreTestCatalogues.standard());

        assertThatThrownBy(() -> CampaignSnapshotFixture.from(base).markBodyKnown("not-a-body", 10))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CampaignSnapshotFixture.from(base)
                        .setPlanetKnowledge("amnesty.p5.m1", PlanetKnowledge.EXPLORED))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        CampaignSnapshotFixture.from(base).sampledDeadline(5000).build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CampaignSnapshotFixture.from(base)
                        .activeScreen("ALIEN_TALK", OpportunityGate.Context.RUNNING)
                        .build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CampaignSnapshotFixture.from(base).heroId(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("SnapshotSaveStorage writes, summarises, counts writes, copies, and removes slots cleanly")
    void snapshotSaveStorageRoundTripsAndTracksCounts() {
        DefinitionCatalogue catalogue = CoreTestCatalogues.standard();
        CampaignSnapshot snap = baseSnapshot(catalogue);
        var storage = new SnapshotSaveStorage();
        var slot1 = new SaveSlot.ManualSlot(1);

        assertThat(storage.hasSlot(slot1)).isFalse();
        assertThat(storage.write(slot1, SaveKind.MANUAL, snap)).isInstanceOf(SaveStorage.WriteResult.Written.class);
        assertThat(storage.writeCount(slot1)).isEqualTo(1);
        assertThat(storage.read(slot1, catalogue)).isInstanceOf(SaveStorage.LoadResult.Loaded.class);
        assertThat(storage.listSummaries(catalogue).getFirst()).isInstanceOf(SaveSlotSummary.Occupied.class);

        SnapshotSaveStorage copy = storage.copy();
        storage.remove(slot1);
        assertThat(storage.hasSlot(slot1)).isFalse();
        assertThat(copy.hasSlot(slot1)).isTrue();
        storage.invalidateSummaries();
        assertThat(storage.invalidations()).isEqualTo(1);
    }

    @Test
    @DisplayName("CampaignSnapshotFixture preserves foreign force ordinal order across inserts and in-place updates")
    void upsertForeignForcePreservesInsertionOrder() {
        CampaignSnapshot base = baseSnapshot(CoreTestCatalogues.standard());

        CampaignSnapshot inserted = CampaignSnapshotFixture.mutate(
                base,
                fx -> fx.upsertForeignForce(
                                "1",
                                "kall",
                                "mirach.p3",
                                ForeignForceMission.STATIONED,
                                ForeignForceActivity.STATIONED,
                                5)
                        .upsertForeignForce(
                                "2",
                                "kall",
                                "phoenix.p5",
                                ForeignForceMission.STATIONED,
                                ForeignForceActivity.STATIONED,
                                9));

        assertThat(inserted.strategic().forces().foreignForces())
                .extracting(e -> e.id().ownerScope() + ":" + e.id().sequence())
                .containsExactly("kall:1", "kall:2");

        CampaignSnapshot updated = CampaignSnapshotFixture.mutate(
                inserted,
                fx -> fx.upsertForeignForce(
                        "1", "kall", "amnesty.p5", ForeignForceMission.STATIONED, ForeignForceActivity.STATIONED, 12));

        assertThat(updated.strategic().forces().foreignForces())
                .extracting(e -> e.id().ownerScope() + ":" + e.id().sequence())
                .containsExactly("kall:1", "kall:2");
        assertThat(updated.strategic()
                        .forces()
                        .foreignForces()
                        .getFirst()
                        .value()
                        .units()
                        .counts()
                        .get(UnitClass.HUNTER))
                .isEqualTo(12);
    }

    @Test
    @DisplayName("setFactionCapabilities preserves faction speed and rejects missing factions")
    void setFactionCapabilitiesPreservesSpeedAndRejectsMissingFaction() {
        CampaignSnapshot base = CampaignSnapshotFixture.mutate(
                baseSnapshot(CoreTestCatalogues.standard()),
                fx -> fx.resetAllFactions(
                        CoreTestCatalogues.standard(),
                        FactionRelation.UNCONTACTED,
                        Map.of("morgrul", FactionRelation.HOSTILE),
                        Map.of("morgrul", "phoenix.p5")));

        CampaignSnapshot withSpeed42 = CampaignSnapshotFixture.mutate(
                base,
                fx -> fx.editPolitics(p -> {
                    var updated = p.factions().stream()
                            .map(f -> "morgrul".equals(f.id().value())
                                    ? new Politics.Faction(
                                            f.id(),
                                            f.currentHome(),
                                            f.alive(),
                                            f.relation(),
                                            42,
                                            f.capabilities(),
                                            f.credits(),
                                            f.intelligenceReportLevel())
                                    : f)
                            .toList();
                    return new Politics(p.ownership(), updated);
                }));

        CampaignSnapshot updated = CampaignSnapshotFixture.mutate(
                withSpeed42, fx -> fx.setFactionCapabilities("morgrul", Set.of(UnitClass.HUNTER)));
        var morgrul = updated.strategic().politics().factions().stream()
                .filter(f -> "morgrul".equals(f.id().value()))
                .findFirst()
                .orElseThrow();
        assertThat(morgrul.speed()).isEqualTo(42);
        assertThat(morgrul.capabilities()).containsExactly(UnitClass.HUNTER);

        assertThatThrownBy(() -> CampaignSnapshotFixture.from(updated)
                        .setFactionCapabilities("nonexistent", Set.of(UnitClass.HUNTER)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("setColonyRecord manages ColonyDetail strictly for founded player-owned bodies")
    void setColonyRecordIsolatesForeignBodiesAndClearsUnfounded() {
        CampaignSnapshot base = baseSnapshot(CoreTestCatalogues.standard());

        CampaignSnapshot foreignFounded = CampaignSnapshotFixture.mutate(
                base,
                fx -> fx.setForeignHolding("sun.p3", "earthling", true)
                        .setColonyRecord("sun.p3", true, 5_000, 10, 3, 32.0, ColonyHazardState.NONE, 0));
        assertThat(foreignFounded.strategic().economy().colonyDetails())
                .noneMatch(d -> "sun.p3".equals(d.body().taggedKey()));

        CampaignSnapshot playerFounded = CampaignSnapshotFixture.mutate(
                foreignFounded,
                fx -> fx.setPlayerHolding("mirach.p3", false)
                        .setColonyRecord("mirach.p3", true, 1_500, 10, 3, 32.0, ColonyHazardState.NONE, 0));
        assertThat(playerFounded.strategic().economy().colonyDetails())
                .anyMatch(d -> "mirach.p3".equals(d.body().taggedKey()));

        CampaignSnapshot playerUnfounded = CampaignSnapshotFixture.mutate(
                playerFounded, fx -> fx.setColonyRecord("mirach.p3", false, 0, 0, 0, 0.0, ColonyHazardState.NONE, 0));
        assertThat(playerUnfounded.strategic().economy().colonyDetails())
                .noneMatch(d -> "mirach.p3".equals(d.body().taggedKey()));
    }

    @Test
    @DisplayName("revealPlanetIfHidden reveals absent or HIDDEN planets without downgrading EXPLORED planets")
    void revealPlanetIfHiddenPreservesKnownPlanets() {
        CampaignSnapshot base = baseSnapshot(CoreTestCatalogues.standard());
        CampaignSnapshot revealed = CampaignSnapshotFixture.mutate(
                base,
                fx -> fx.revealPlanetIfHidden("amnesty.p5", PlanetKnowledge.DISCOVERED)
                        .revealPlanetIfHidden("mirach.p3", PlanetKnowledge.DISCOVERED)
                        .revealPlanetIfHidden("phoenix.p1", PlanetKnowledge.DISCOVERED));

        assertThat(revealed.universe().planets().get(BodyRef.parseTaggedKey("amnesty.p5")))
                .isEqualTo(PlanetKnowledge.EXPLORED);
        assertThat(revealed.universe().planets().get(BodyRef.parseTaggedKey("mirach.p3")))
                .isEqualTo(PlanetKnowledge.DISCOVERED);
        assertThat(revealed.universe().planets().get(BodyRef.parseTaggedKey("phoenix.p1")))
                .isEqualTo(PlanetKnowledge.DISCOVERED);
    }

    private static CampaignSnapshot baseSnapshot(DefinitionCatalogue catalogue) {
        NewGameSeed seed = CoreTestCatalogues.standardSeed(catalogue);
        var strategic = new StrategicState(
                seed.politics(), Forces.builder().build(), seed.records(), RetainedEconomyState.empty());
        return new CampaignSnapshot(
                "fixture-campaign",
                0L,
                "hero-one",
                ImprovementSelections.allOff(),
                CampaignSnapshot.RULE_SET_ID,
                CampaignSnapshot.RULE_SET_REVISION,
                catalogue.catalogueSetId(),
                catalogue.semanticFingerprint(),
                seed.date(),
                0,
                ContinuationKind.AWAITING_INPUT,
                OpportunityGate.Phase.WAITING,
                OpportunityGate.Context.RUNNING,
                "COMMAND_ROOM",
                seed.credits(),
                seed.homeOres(),
                seed.productionRate(),
                seed.storyGrade(),
                6100,
                0,
                seed.universe(),
                List.of(),
                0L,
                seed.inventions(),
                0L,
                strategic);
    }
}
