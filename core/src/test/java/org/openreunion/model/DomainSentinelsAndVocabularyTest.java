package org.openreunion.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class DomainSentinelsAndVocabularyTest {

    @Test
    @DisplayName("FactionRelation exposes ordered standing and diplomatic predicates")
    void factionRelationPredicatesAndOrdering() {
        assertThat(FactionRelation.values())
                .containsExactly(
                        FactionRelation.ELIMINATED,
                        FactionRelation.UNCONTACTED,
                        FactionRelation.HOSTILE,
                        FactionRelation.NEUTRAL,
                        FactionRelation.ALLIED);

        assertThat(FactionRelation.UNCONTACTED.isUncontacted()).isTrue();
        assertThat(FactionRelation.UNCONTACTED.isContacted()).isFalse();
        assertThat(FactionRelation.ELIMINATED.isContacted()).isFalse();
        assertThat(FactionRelation.HOSTILE.isContacted()).isTrue();
        assertThat(FactionRelation.HOSTILE.isHostile()).isTrue();
        assertThat(FactionRelation.NEUTRAL.isNeutral()).isTrue();
        assertThat(FactionRelation.ALLIED.isAllied()).isTrue();
        assertThat(FactionRelation.ALLIED.isAtLeastAllied()).isTrue();
        assertThat(FactionRelation.NEUTRAL.isAtLeastAllied()).isFalse();
        assertThat(FactionRelation.HOSTILE.isAboveHostile()).isFalse();
        assertThat(FactionRelation.NEUTRAL.isAboveHostile()).isTrue();
        assertThat(FactionRelation.ALLIED.isAboveHostile()).isTrue();
        assertThat(FactionRelation.HOSTILE.isActiveForCombat()).isTrue();
        assertThat(FactionRelation.ALLIED.isActiveForCombat()).isTrue();
        assertThat(FactionRelation.NEUTRAL.isActiveForCombat()).isFalse();
        assertThat(FactionRelation.HOSTILE.isActiveDiplomatically()).isTrue();
        assertThat(FactionRelation.NEUTRAL.isActiveDiplomatically()).isTrue();
        assertThat(FactionRelation.ALLIED.isActiveDiplomatically()).isFalse();
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(SystemKnowledge.class)
    @DisplayName("SystemKnowledge opens only when EXPLORED")
    void systemKnowledgeChecksOpen(SystemKnowledge state) {
        assertThat(state.isOpen()).isEqualTo(state == SystemKnowledge.EXPLORED);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(PlanetKnowledge.class)
    @DisplayName("PlanetKnowledge classifies visibility and discovery routes")
    void planetKnowledgeClassifiesRoutes(PlanetKnowledge state) {
        assertThat(state.isKnown()).isEqualTo(state == PlanetKnowledge.DISCOVERED || state == PlanetKnowledge.EXPLORED);
        assertThat(state.isDiscoverableByObservatory())
                .isEqualTo(state == PlanetKnowledge.DISCOVERABLE_OBSERVATORY_OR_FLEET
                        || state == PlanetKnowledge.DISCOVERABLE_OBSERVATORY);
        assertThat(state.isDiscoverableByFleet()).isEqualTo(state == PlanetKnowledge.DISCOVERABLE_OBSERVATORY_OR_FLEET);
        assertThat(state.isDiscoverableByMentalRadar()).isEqualTo(state == PlanetKnowledge.DISCOVERABLE_MENTAL_RADAR);
    }

    @Test
    @DisplayName(
            "SatelliteState models active satellites, decays theft cooldown by 10, and rejects out-of-range points")
    void satelliteStateDecaysAndValidates() {
        assertThat(SatelliteState.NONE.isActive()).isFalse();
        assertThat(SatelliteState.REGULAR.isActive()).isTrue();
        assertThat(SatelliteState.SPY.isActive()).isTrue();
        assertThat(SatelliteState.NONE.decayAtMidnight()).isEqualTo(SatelliteState.NONE);
        assertThat(SatelliteState.REGULAR.decayAtMidnight()).isEqualTo(SatelliteState.REGULAR);
        assertThat(SatelliteState.SPY.decayAtMidnight()).isEqualTo(SatelliteState.SPY);

        SatelliteState cooldown = new SatelliteState.TheftCooldown(SatelliteState.INITIAL_THEFT_COOLDOWN_POINTS);
        assertThat(cooldown.isActive()).isFalse();
        assertThat(cooldown.isTheftCooldown()).isTrue();
        assertThat(cooldown.decayAtMidnight()).isEqualTo(new SatelliteState.TheftCooldown(20));
        assertThat(cooldown.decayAtMidnight().decayAtMidnight()).isEqualTo(new SatelliteState.TheftCooldown(10));
        assertThat(cooldown.decayAtMidnight().decayAtMidnight().decayAtMidnight())
                .isEqualTo(SatelliteState.NONE);
        assertThat(new SatelliteState.TheftCooldown(5).decayAtMidnight()).isEqualTo(SatelliteState.NONE);

        assertThatThrownBy(() -> new SatelliteState.TheftCooldown(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SatelliteState.TheftCooldown(SatelliteState.MAX_THEFT_COOLDOWN_POINTS + 1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("ForeignForceActivity and ForeignForceMission define states and classify mission behaviour")
    void foreignForceEnumsClassifyCodesCorrectly() {
        assertThat(ForeignForceActivity.values())
                .containsExactly(
                        ForeignForceActivity.DORMANT, ForeignForceActivity.STATIONED, ForeignForceActivity.IN_TRANSIT);

        assertThat(ForeignForceMission.NONE.isDeployedMission()).isFalse();
        assertThat(ForeignForceMission.STATIONED.isDeployedMission()).isFalse();
        assertThat(ForeignForceMission.ASSAULT.isDeployedMission()).isTrue();
        assertThat(ForeignForceMission.HIGH_SPACE_ATTACK.isDeployedMission()).isTrue();
        assertThat(ForeignForceMission.HIGH_ASSAULT.isDeployedMission()).isTrue();

        assertThat(ForeignForceMission.STATIONED.triggersGroundAssault()).isFalse();
        assertThat(ForeignForceMission.ASSAULT.triggersGroundAssault()).isTrue();
        assertThat(ForeignForceMission.HIGH_SPACE_ATTACK.triggersGroundAssault())
                .isFalse();
        assertThat(ForeignForceMission.HIGH_ASSAULT.triggersGroundAssault()).isTrue();

        assertThat(ForeignForceMission.ASSAULT.isHighMission()).isFalse();
        assertThat(ForeignForceMission.HIGH_SPACE_ATTACK.isHighMission()).isTrue();
        assertThat(ForeignForceMission.HIGH_ASSAULT.isHighMission()).isTrue();
    }

    @Test
    @DisplayName("SpaceLocalFlag defines all twelve Space Local progression flags")
    void spaceLocalFlagsDefineAllTwelveConstants() {
        assertThat(SpaceLocalFlag.values()).hasSize(12);
    }

    @ParameterizedTest(name = "daysRemaining={0}")
    @ValueSource(ints = {0, 1, 50, 99})
    @DisplayName("ColonyHazardState accepts active disease countdowns in 0..99 and rejects out-of-range values")
    void colonyHazardStateValidatesActiveDiseaseBounds(int days) {
        assertThat(new ColonyHazardState.ActiveDisease(days).daysRemaining()).isEqualTo(days);
    }

    @Test
    @DisplayName("ColonyHazardState rejects disease counts outside 0..99")
    void colonyHazardStateRejectsOutOfRangeDays() {
        assertThatThrownBy(() -> new ColonyHazardState.ActiveDisease(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ColonyHazardState.ActiveDisease(ColonyHazardState.MAX_DISEASE_DAYS_REMAINING + 1))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
