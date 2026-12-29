package org.openreunion.session.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.LocalActor;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.spacelocal.SpaceLocalState;

@DisplayName("Typed GameCommand validation and EnumMap local availability invariants")
class TypedCommandAndAvailabilityContractsTest {
    @Test
    @DisplayName("Typed GameCommand records reject null enum parameters immediately at construction")
    void typedGameCommandsRejectNullEnums() {
        assertThatNullPointerException().isThrownBy(() -> new GameCommand.OpenAdvisorDialogue(null));
        assertThatNullPointerException().isThrownBy(() -> new GameCommand.RequestCourseQuote(null, 0));
        assertThatNullPointerException().isThrownBy(() -> new GameCommand.OpenLocalActor(null));
        assertThatNullPointerException().isThrownBy(() -> new GameCommand.TransferCargoOre("1", null, true, false));
        assertThatNullPointerException().isThrownBy(() -> new GameCommand.AssignGroundUnitSlot(null));
        assertThatNullPointerException().isThrownBy(() -> new GameCommand.AdjustGroupUnit("1", null, 0, 1));
        assertThatNullPointerException().isThrownBy(() -> new GameCommand.AdjustGroupAttachment("1", null, 0, 0, 1));
    }

    @Test
    @DisplayName("FleetEquipmentCategory is accepted by AdjustGroupUnit and AdjustGroupAttachment")
    void typedFleetEquipmentCategoryAccepted() {
        var unit = new GameCommand.AdjustGroupUnit("1", FleetEquipmentCategory.TRADE_SHIPS, 0, 1);
        var att = new GameCommand.AdjustGroupAttachment("1", FleetEquipmentCategory.SATELLITE_CARRIER, 0, 2, -1);
        assertThat(unit.category()).isEqualTo(FleetEquipmentCategory.TRADE_SHIPS);
        assertThat(att.category()).isEqualTo(FleetEquipmentCategory.SATELLITE_CARRIER);
    }

    @Test
    @DisplayName(
            "OpeningRecords.localAvailability stores an unmodifiable defensive EnumMap in canonical LocalActor order and accepts empty maps")
    void openingRecordsLocalAvailabilityContracts() {
        var empty = new OpeningRecords(
                List.of(), List.of(), Map.of(), List.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of());
        assertThat(empty.localAvailability()).isEmpty();
        assertThatThrownBy(() -> empty.localAvailability().put(LocalActor.SPY, 1))
                .isInstanceOf(UnsupportedOperationException.class);

        var source = new EnumMap<LocalActor, Integer>(LocalActor.class);
        source.put(LocalActor.MKA_CONTACT, 2);
        source.put(LocalActor.SPY_HUNTER, 0);
        source.put(LocalActor.ERAN, 1);
        var records = new OpeningRecords(
                List.of(), List.of(), Map.of(), List.of(), Map.of(), Map.of(), Map.of(), Map.of(), source);
        source.put(LocalActor.BARTENDER, 2);

        assertThat(records.localAvailability().keySet())
                .containsExactly(LocalActor.SPY_HUNTER, LocalActor.ERAN, LocalActor.MKA_CONTACT);
        assertThat(records.localAvailability()).doesNotContainKey(LocalActor.BARTENDER);
        assertThatThrownBy(() -> records.localAvailability().put(LocalActor.PIRATE, 1))
                .isInstanceOf(UnsupportedOperationException.class);

        var nullKey = new HashMap<LocalActor, Integer>();
        nullKey.put(null, 1);
        assertThatNullPointerException()
                .isThrownBy(() -> new OpeningRecords(
                        List.of(), List.of(), Map.of(), List.of(), Map.of(), Map.of(), Map.of(), Map.of(), nullKey));

        var nullValue = new HashMap<LocalActor, Integer>();
        nullValue.put(LocalActor.SPY, null);
        assertThatNullPointerException()
                .isThrownBy(() -> new OpeningRecords(
                        List.of(), List.of(), Map.of(), List.of(), Map.of(), Map.of(), Map.of(), Map.of(), nullValue));
    }

    @Test
    @DisplayName("SpaceLocalState.availabilityMap returns an unmodifiable EnumMap in canonical LocalActor order")
    void spaceLocalAvailabilityMapIsUnmodifiableCanonicalOrder() {
        SpaceLocalState state = SpaceLocalState.initial();
        Map<LocalActor, Integer> avail = state.availabilityMap();
        assertThat(avail.keySet()).containsExactly(LocalActor.values());
        assertThatThrownBy(() -> avail.put(LocalActor.SPY, 2)).isInstanceOf(UnsupportedOperationException.class);
        state.setAvailability(LocalActor.SPY, 2);
        assertThat(avail.get(LocalActor.SPY)).isNotEqualTo(2);
    }
}
