package org.openreunion.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.model.FleetListMode;
import org.openreunion.persistence.RetainedEconomyState.PersonnelSnapshot;
import org.openreunion.persistence.RetainedEconomyState.SpaceLocalSnapshot;
import org.openreunion.time.GameDate;

class RetainedEconomyStateTest {

    @Test
    @DisplayName("RetainedEconomyState defaults activeFleetListMode to MOBILE and rejects null mode")
    void defaultsAndRejectsNullFleetListMode() {
        assertThat(RetainedEconomyState.empty().activeFleetListMode()).isEqualTo(FleetListMode.MOBILE);
        assertThatNullPointerException()
                .isThrownBy(() -> RetainedEconomyState.builder()
                        .treasuryCarry(0)
                        .remoteOres(Map.of())
                        .storageAlertState(List.of())
                        .colonyDetails(List.of())
                        .personnel(PersonnelSnapshot.empty())
                        .spaceLocal(SpaceLocalSnapshot.empty())
                        .selectedBody(RetainedEconomyState.HOME_BODY)
                        .activeResearchId("")
                        .satelliteTheftDone(false)
                        .satelliteTheftTimer(0)
                        .reconDetails(List.of())
                        .messages(List.of())
                        .activeFleetListMode(null)
                        .selectedMobileFleetId("")
                        .selectedPlanetForceId("")
                        .build());
    }

    @Test
    @DisplayName("RetainedEconomyState builder round-trips via toBuilder and clears lastDiscoveryDate cleanly")
    void builderRoundTripsAndClearsLastDiscoveryDate() {
        var discovered = new GameDate(2928, 4, 1, 0);
        var withDate = RetainedEconomyState.builder()
                .lastDiscoveryDate(discovered)
                .treasuryCarry(11)
                .build();
        assertThat(withDate.lastDiscoveryDate()).contains(discovered);
        assertThat(withDate.toBuilder().build()).isEqualTo(withDate);
        assertThat(withDate.toBuilder().clearLastDiscoveryDate().build().lastDiscoveryDate())
                .isEmpty();
        assertThatNullPointerException()
                .isThrownBy(() -> RetainedEconomyState.builder().lastDiscoveryDate(null));
    }
}
