package org.openreunion.politics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.UnitClass;
import org.openreunion.politics.Politics.Faction;
import org.openreunion.politics.Politics.Foreign;
import org.openreunion.politics.Politics.Holding;
import org.openreunion.politics.Politics.Player;

class PoliticsTest {
    private static final FactionId JAANOSIAN = new FactionId("jaanosian");
    private static final FactionId MORGRUL = new FactionId("morgrul");
    private static final SystemId AMNESTY = new SystemId("amnesty");
    private static final BodyRef HOME = BodyRef.planet(AMNESTY, 5);
    private static final BodyRef JADE = BodyRef.planet(AMNESTY, 7);
    private static final BodyRef JADE_M1 = BodyRef.moon(AMNESTY, 7, 1);
    private static final BodyRef MIRACH_HOME = BodyRef.planet(new SystemId("mirach"), 3);

    @Test
    @DisplayName("Faction relation admits every FactionRelation constant and rejects null")
    void admitsValidRelationsAndRejectsNull() {
        for (FactionRelation relation : FactionRelation.values()) {
            var faction = new Faction(
                    JAANOSIAN,
                    Optional.of(JADE),
                    relation != FactionRelation.ELIMINATED,
                    relation,
                    50,
                    Set.of(UnitClass.HUNTER),
                    400_000,
                    IntelligenceReportLevel.NONE);
            assertThat(faction.relation()).isEqualTo(relation);
        }

        assertThatThrownBy(() -> new Faction(
                        JAANOSIAN, Optional.of(JADE), true, null, 50, Set.of(), 0, IntelligenceReportLevel.NONE))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName(
            "withRelation, eliminateFaction, and claimBodyForFaction update holdings and faction metadata atomically")
    void updatesRelationEliminatesAndClaimsBodyCleanly() {
        Politics initial = new Politics(
                List.of(
                        new Holding(HOME, new Player(), true),
                        new Holding(JADE, new Foreign(JAANOSIAN), true),
                        new Holding(JADE_M1, new Foreign(JAANOSIAN), false),
                        new Holding(MIRACH_HOME, new Foreign(MORGRUL), true)),
                List.of(
                        new Faction(
                                JAANOSIAN,
                                Optional.of(JADE),
                                true,
                                FactionRelation.UNCONTACTED,
                                50,
                                Set.of(UnitClass.HUNTER),
                                400_000,
                                IntelligenceReportLevel.NONE),
                        new Faction(
                                MORGRUL,
                                Optional.of(MIRACH_HOME),
                                true,
                                FactionRelation.UNCONTACTED,
                                70,
                                Set.of(UnitClass.HUNTER),
                                400_000,
                                IntelligenceReportLevel.NONE)));

        Politics contacted = initial.withRelation(JAANOSIAN, FactionRelation.NEUTRAL);
        assertThat(contacted.relationOf(JAANOSIAN)).isEqualTo(FactionRelation.NEUTRAL);
        assertThat(contacted.bodiesOwnedBy(JAANOSIAN)).containsExactly(JADE, JADE_M1);

        Politics eliminated = contacted.eliminateFaction(JAANOSIAN);
        Faction deadJaanosian = eliminated.faction(JAANOSIAN).orElseThrow();
        assertThat(deadJaanosian.alive()).isFalse();
        assertThat(deadJaanosian.relation()).isEqualTo(FactionRelation.ELIMINATED);
        assertThat(deadJaanosian.speed()).isZero();
        assertThat(deadJaanosian.credits()).isZero();
        assertThat(deadJaanosian.currentHome()).isEmpty();
        assertThat(eliminated.bodiesOwnedBy(JAANOSIAN)).isEmpty();
        assertThat(eliminated.ownerOf(JADE)).isEmpty();
        assertThat(eliminated.ownerOf(JADE_M1)).isEmpty();
        assertThat(eliminated.isOwnedByPlayer(HOME)).isTrue();

        Politics claimed = eliminated.claimBodyForFaction(JADE, MORGRUL, false);
        assertThat(claimed.ownerOf(JADE)).contains(new Foreign(MORGRUL));
        assertThat(claimed.bodiesOwnedBy(MORGRUL)).containsExactly(MIRACH_HOME, JADE);
    }

    @Test
    @DisplayName(
            "withoutCurrentHome clears home while keeping survival and relation, and dead faction alliance keeps alive=false and empty home")
    void clearsCurrentHomeWithoutEliminationAndPreservesDeadAlliance() {
        FactionId eran = new FactionId("eran");
        FactionId undorling = new FactionId("undorling");
        BodyRef eranHome = BodyRef.planet(new SystemId("antares"), 2);
        BodyRef undorlingHome = BodyRef.planet(new SystemId("lyrae"), 3);

        Politics initial = new Politics(
                List.of(
                        new Holding(eranHome, new Foreign(eran), true),
                        new Holding(undorlingHome, new Foreign(undorling), true)),
                List.of(
                        new Faction(
                                eran,
                                Optional.of(eranHome),
                                true,
                                FactionRelation.ALLIED,
                                10,
                                Set.of(UnitClass.HUNTER),
                                400_000,
                                IntelligenceReportLevel.NONE),
                        new Faction(
                                undorling,
                                Optional.of(undorlingHome),
                                true,
                                FactionRelation.HOSTILE,
                                60,
                                Set.of(UnitClass.HUNTER),
                                400_000,
                                IntelligenceReportLevel.NONE)));

        Politics homeCleared = initial.withoutHolding(eranHome).withoutCurrentHome(eran);
        Faction survivingEran = homeCleared.faction(eran).orElseThrow();
        assertThat(survivingEran.alive()).isTrue();
        assertThat(survivingEran.relation()).isEqualTo(FactionRelation.ALLIED);
        assertThat(survivingEran.currentHome()).isEmpty();
        assertThat(homeCleared.ownerOf(eranHome)).isEmpty();

        Politics deadUndorling = homeCleared.eliminateFaction(undorling);
        Politics alliedAfterDeath = deadUndorling.withRelation(undorling, FactionRelation.ALLIED);
        Faction deadAllied = alliedAfterDeath.faction(undorling).orElseThrow();
        assertThat(deadAllied.alive()).isFalse();
        assertThat(deadAllied.relation()).isEqualTo(FactionRelation.ALLIED);
        assertThat(deadAllied.currentHome()).isEmpty();
    }

    @Test
    @DisplayName(
            "Politics.Faction.capabilities stores an unmodifiable defensive EnumSet in canonical UnitClass order and rejects null elements")
    void politicsFactionCapabilitiesContracts() {
        var emptyFaction = new Faction(
                new FactionId("test-empty"),
                Optional.empty(),
                true,
                FactionRelation.UNCONTACTED,
                1,
                Set.of(),
                0,
                IntelligenceReportLevel.NONE);
        assertThat(emptyFaction.capabilities()).isEmpty();
        assertThatThrownBy(() -> emptyFaction.capabilities().add(UnitClass.HUNTER))
                .isInstanceOf(UnsupportedOperationException.class);

        var source = EnumSet.of(UnitClass.CRUISER, UnitClass.HUNTER);
        var faction = new Faction(
                new FactionId("test-faction"),
                Optional.empty(),
                true,
                FactionRelation.UNCONTACTED,
                1,
                source,
                0,
                IntelligenceReportLevel.NONE);
        source.add(UnitClass.TROOPER);

        assertThat(faction.capabilities()).containsExactly(UnitClass.HUNTER, UnitClass.CRUISER);
        assertThatThrownBy(() -> faction.capabilities().add(UnitClass.STARFIGHTER))
                .isInstanceOf(UnsupportedOperationException.class);

        var withNull = new HashSet<UnitClass>();
        withNull.add(UnitClass.HUNTER);
        withNull.add(null);
        assertThatNullPointerException()
                .isThrownBy(() -> new Faction(
                        new FactionId("test-null"),
                        Optional.empty(),
                        true,
                        FactionRelation.UNCONTACTED,
                        1,
                        withNull,
                        0,
                        IntelligenceReportLevel.NONE));
    }
}
