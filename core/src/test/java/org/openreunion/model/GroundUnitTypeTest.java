package org.openreunion.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class GroundUnitTypeTest {

    @ParameterizedTest(name = "{0} maps to unitClass={1} and key={2}")
    @CsvSource({
        "TROOPER, TROOPER, trooper",
        "BATTLE_TANK, BATTLE_TANK, battle-tank",
        "AIRCRAFT, AIRCRAFT, aircraft",
        "MISSILE_LAUNCHER, MISSILE_LAUNCHER, missile-launcher"
    })
    @DisplayName("GroundUnitType maps canonical UnitClass values and slug keys round-trip")
    void roundTripUnitClassesAndKeys(GroundUnitType expected, UnitClass unitClass, String key) {
        assertThat(expected.unitClass()).isEqualTo(unitClass);
        assertThat(expected.key()).isEqualTo(key);
        assertThat(GroundUnitType.fromUnitClass(unitClass)).isEqualTo(expected);
        assertThat(GroundUnitType.fromKey(key)).contains(expected);
    }

    @Test
    @DisplayName("GroundUnitType rejects non-ground UnitClass values, returns empty for unknown keys, and rejects null")
    void rejectsInvalidAndNullInputs() {
        assertThatIllegalArgumentException().isThrownBy(() -> GroundUnitType.fromUnitClass(UnitClass.HUNTER));
        assertThatNullPointerException().isThrownBy(() -> GroundUnitType.fromUnitClass(null));
        assertThat(GroundUnitType.fromKey("unknown")).isEmpty();
        assertThat(GroundUnitType.fromKey("TROOPER")).isEmpty();
        assertThatNullPointerException().isThrownBy(() -> GroundUnitType.fromKey(null));
    }

    @Test
    @DisplayName("CardinalDirection defines exact unit step deltas for all four directions")
    void cardinalDirectionDefinesStepDeltas() {
        assertThat(CardinalDirection.WEST.dx()).isEqualTo(-1);
        assertThat(CardinalDirection.WEST.dy()).isZero();
        assertThat(CardinalDirection.NORTH.dx()).isZero();
        assertThat(CardinalDirection.NORTH.dy()).isEqualTo(-1);
        assertThat(CardinalDirection.EAST.dx()).isEqualTo(1);
        assertThat(CardinalDirection.EAST.dy()).isZero();
        assertThat(CardinalDirection.SOUTH.dx()).isZero();
        assertThat(CardinalDirection.SOUTH.dy()).isEqualTo(1);
    }
}
