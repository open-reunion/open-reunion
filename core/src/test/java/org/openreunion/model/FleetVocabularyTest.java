package org.openreunion.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class FleetVocabularyTest {

    @ParameterizedTest(name = "{0} has kindNumber={1}, permissionIndex={2}, key={3}")
    @CsvSource({"ARMY, 1, 0, army", "TRADE, 2, 1, trade", "PIRATE, 3, 2, pirate", "CARRIER, 4, 3, carrier"})
    @DisplayName("FleetKind maps canonical numbers, permission indices, and keys case-insensitively round-trip")
    void fleetKindRoundTrip(FleetKind expected, int kindNumber, int permissionIndex, String key) {
        assertThat(expected.kindNumber()).isEqualTo(kindNumber);
        assertThat(expected.permissionIndex()).isEqualTo(permissionIndex);
        assertThat(expected.key()).isEqualTo(key);
        assertThat(FleetKind.fromKindNumber(kindNumber)).contains(expected);
        assertThat(FleetKind.fromKey(key)).contains(expected);
        assertThat(FleetKind.fromKey(expected.name())).contains(expected);
    }

    @Test
    @DisplayName("FleetKind returns empty for unrecognised keys/numbers and rejects null keys")
    void fleetKindRejectsInvalidAndNull() {
        assertThat(FleetKind.fromKindNumber(0)).isEmpty();
        assertThat(FleetKind.fromKindNumber(5)).isEmpty();
        assertThat(FleetKind.fromKey("scout")).isEmpty();
        assertThatNullPointerException().isThrownBy(() -> FleetKind.fromKey(null));
    }

    @ParameterizedTest(name = "{0} has statusCode={1}, key={2}, travelling={3}")
    @CsvSource({
        "DOCKED, 1, docked, false",
        "ORBITING, 2, orbiting, false",
        "IN_TRANSIT, 4, in-transit, true",
        "HYPERSPACE_JUMP, 5, hyperspace-jump, true",
        "APPROACHING_JUMP, 6, approaching-jump, true"
    })
    @DisplayName("FleetStatus maps canonical codes, keys, and travelling predicate round-trip")
    void fleetStatusRoundTrip(FleetStatus expected, int statusCode, String key, boolean travelling) {
        assertThat(expected.statusCode()).isEqualTo(statusCode);
        assertThat(expected.key()).isEqualTo(key);
        assertThat(expected.isTravelling()).isEqualTo(travelling);
        assertThat(FleetStatus.fromStatusCode(statusCode)).contains(expected);
        assertThat(FleetStatus.fromKey(key)).contains(expected);
        assertThat(FleetStatus.fromKey(key.toUpperCase(Locale.ROOT))).contains(expected);
    }

    @Test
    @DisplayName("FleetStatus returns empty for unrecognised codes/keys and rejects null keys")
    void fleetStatusRejectsInvalidAndNull() {
        assertThat(FleetStatus.fromStatusCode(0)).isEmpty();
        assertThat(FleetStatus.fromStatusCode(3)).isEmpty();
        assertThat(FleetStatus.fromStatusCode(7)).isEmpty();
        assertThat(FleetStatus.fromKey("landed")).isEmpty();
        assertThatNullPointerException().isThrownBy(() -> FleetStatus.fromKey(null));
    }
}
