package org.openreunion.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CampaignVocabularyTest {

    @Test
    @DisplayName("StaffRole defines the four canonical command-room specialist roles")
    void staffRoleValues() {
        assertThat(StaffRole.values())
                .containsExactly(StaffRole.PILOT, StaffRole.BUILDER, StaffRole.FIGHTER, StaffRole.DEVELOPER);
    }

    @ParameterizedTest(name = "{0} has actorIndex={1}")
    @CsvSource({
        "SPY_HUNTER, 1",
        "SPY, 2",
        "UNDORLING, 3",
        "INFORMER, 4",
        "ERAN, 5",
        "BARTENDER, 6",
        "BOUNTY_HUNTER, 7",
        "UNCLASSIFIED_CONTACT, 8",
        "PIRATE, 9",
        "MKA_CONTACT, 10"
    })
    @DisplayName("LocalActor maps one-based indices round-trip")
    void localActorIndexRoundTrip(LocalActor expected, int actorIndex) {
        assertThat(expected.actorIndex()).isEqualTo(actorIndex);
        assertThat(LocalActor.fromIndex(actorIndex)).isEqualTo(expected);
    }

    @Test
    @DisplayName("LocalActor rejects out-of-range actor indices")
    void localActorRejections() {
        assertThatIllegalArgumentException().isThrownBy(() -> LocalActor.fromIndex(-1));
        assertThatIllegalArgumentException().isThrownBy(() -> LocalActor.fromIndex(0));
        assertThatIllegalArgumentException().isThrownBy(() -> LocalActor.fromIndex(11));
        assertThatIllegalArgumentException().isThrownBy(() -> LocalActor.fromIndex(Integer.MIN_VALUE));
        assertThatIllegalArgumentException().isThrownBy(() -> LocalActor.fromIndex(Integer.MAX_VALUE));
    }

    @ParameterizedTest(name = "{0} has maxTier={1}")
    @CsvSource({"MEDICINE, 1", "HOSPITAL, 1", "STADIUM, 1", "UNIVERSITY, 1", "FOOD, 1", "HOUSING, 1", "LOW_MORALE, 2"})
    @DisplayName("CivilCondition defines expected maximum escalation tiers")
    void civilConditionMaxTier(CivilCondition expected, int maxTier) {
        assertThat(expected.maxTier()).isEqualTo(maxTier);
    }

    @Test
    @DisplayName("DiscoveryRoute defines the four canonical planet discovery mechanisms")
    void discoveryRouteValues() {
        assertThat(DiscoveryRoute.values())
                .containsExactly(
                        DiscoveryRoute.JADE_DEADLINE,
                        DiscoveryRoute.OBSERVATORY,
                        DiscoveryRoute.FLEET,
                        DiscoveryRoute.MENTAL_RADAR);
    }

    @Test
    @DisplayName("FleetListMode, MainComputerMode, and DestinationPickerMode define exact domain mode sets")
    void modeEnumsDefineExactValues() {
        assertThat(FleetListMode.values()).containsExactly(FleetListMode.MOBILE, FleetListMode.LOCAL);
        assertThat(MainComputerMode.values())
                .containsExactly(MainComputerMode.OWNED, MainComputerMode.USEFUL, MainComputerMode.ALIEN);
        assertThat(DestinationPickerMode.values())
                .containsExactly(DestinationPickerMode.MANUAL, DestinationPickerMode.TRADE_ROUTE);
    }

    @Test
    @DisplayName("EranMissionTarget and SpyReportKind define the canonical Space Local mission vocabularies")
    void spaceLocalMissionVocabularies() {
        assertThat(EranMissionTarget.values()).containsExactly(EranMissionTarget.LISONIAN, EranMissionTarget.UNDORLING);
        assertThat(SpyReportKind.values())
                .containsExactly(
                        SpyReportKind.POLITICAL, SpyReportKind.ARMY, SpyReportKind.GARRISON, SpyReportKind.WEAPONS);
    }

    @Test
    @DisplayName("FleetEquipmentCategory defines the four canonical equipment categories")
    void fleetEquipmentCategoryValues() {
        assertThat(FleetEquipmentCategory.values())
                .containsExactly(
                        FleetEquipmentCategory.SPACE_SHIPS,
                        FleetEquipmentCategory.TRADE_SHIPS,
                        FleetEquipmentCategory.GROUND_UNITS,
                        FleetEquipmentCategory.SATELLITE_CARRIER);
    }

    @Test
    @DisplayName("GroundCombatEffect defines nine effects, maps every GroundUnitType, and rejects null")
    void groundCombatEffectMapping() {
        assertThat(GroundCombatEffect.values()).hasSize(9);
        assertThat(GroundCombatEffect.firingEffectFor(GroundUnitType.TROOPER))
                .isEqualTo(GroundCombatEffect.TROOPER_FIRE);
        assertThat(GroundCombatEffect.firingEffectFor(GroundUnitType.BATTLE_TANK))
                .isEqualTo(GroundCombatEffect.BATTLE_TANK_FIRE);
        assertThat(GroundCombatEffect.firingEffectFor(GroundUnitType.AIRCRAFT))
                .isEqualTo(GroundCombatEffect.AIRCRAFT_FIRE);
        assertThat(GroundCombatEffect.firingEffectFor(GroundUnitType.MISSILE_LAUNCHER))
                .isEqualTo(GroundCombatEffect.MISSILE_LAUNCHER_FIRE);
        assertThatNullPointerException().isThrownBy(() -> GroundCombatEffect.firingEffectFor(null));
    }

    @Test
    @DisplayName("ProjectileHeading rotates clockwise and counter-clockwise around all 16 compass sectors")
    void projectileHeadingRotations() {
        ProjectileHeading[] all = ProjectileHeading.values();
        assertThat(all).hasSize(16);
        assertThat(ProjectileHeading.SOUTH.rotatedClockwise(0)).isEqualTo(ProjectileHeading.SOUTH);
        assertThat(ProjectileHeading.SOUTH.rotatedClockwise(1)).isEqualTo(ProjectileHeading.SOUTH_SOUTHWEST);
        assertThat(ProjectileHeading.SOUTH.rotatedClockwise(16)).isEqualTo(ProjectileHeading.SOUTH);
        assertThat(ProjectileHeading.SOUTH.rotatedClockwise(-1)).isEqualTo(ProjectileHeading.SOUTH_SOUTHEAST);
        assertThat(ProjectileHeading.SOUTH.rotatedClockwise(-16)).isEqualTo(ProjectileHeading.SOUTH);
        assertThat(ProjectileHeading.SOUTH_SOUTHEAST.rotatedClockwise(1)).isEqualTo(ProjectileHeading.SOUTH);
        assertThat(ProjectileHeading.NORTH.rotatedClockwise(4)).isEqualTo(ProjectileHeading.EAST);
        assertThat(ProjectileHeading.WEST.rotatedClockwise(-4)).isEqualTo(ProjectileHeading.SOUTH);
        ProjectileHeading current = ProjectileHeading.SOUTH;
        for (int i = 0; i < 16; i++) {
            assertThat(current).isEqualTo(all[i]);
            current = current.rotatedClockwise(1);
        }
        assertThat(current).isEqualTo(ProjectileHeading.SOUTH);
    }
}
