package org.openreunion.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SpaceUnitTypeTest {

    @ParameterizedTest(name = "{0} maps to unitClass={1} and key={2}")
    @CsvSource({
        "HUNTER, HUNTER, hunter",
        "STARFIGHTER, STARFIGHTER, starfighter",
        "DESTROYER, DESTROYER, destroyer",
        "CRUISER, CRUISER, cruiser"
    })
    @DisplayName("SpaceUnitType maps canonical UnitClass values and slug keys round-trip")
    void roundTripUnitClassesAndKeys(SpaceUnitType expected, UnitClass unitClass, String key) {
        assertThat(expected.unitClass()).isEqualTo(unitClass);
        assertThat(expected.key()).isEqualTo(key);
        assertThat(SpaceUnitType.fromUnitClass(unitClass)).isEqualTo(expected);
        assertThat(SpaceUnitType.fromKey(key)).contains(expected);
    }

    @Test
    @DisplayName("SpaceUnitType rejects non-space UnitClass values, returns empty for unknown keys, and rejects null")
    void rejectsInvalidAndNullInputs() {
        assertThatIllegalArgumentException().isThrownBy(() -> SpaceUnitType.fromUnitClass(UnitClass.TROOPER));
        assertThatNullPointerException().isThrownBy(() -> SpaceUnitType.fromUnitClass(null));
        assertThat(SpaceUnitType.fromKey("unknown")).isEmpty();
        assertThat(SpaceUnitType.fromKey("HUNTER")).isEmpty();
        assertThatNullPointerException().isThrownBy(() -> SpaceUnitType.fromKey(null));
    }
}
