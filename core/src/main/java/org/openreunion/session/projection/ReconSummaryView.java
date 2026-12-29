package org.openreunion.session.projection;

import java.util.Map;
import java.util.Objects;
import org.openreunion.model.SatelliteState;

/** Player-visible satellite deployment, theft status, and body reconnaissance state summary. */
public record ReconSummaryView(
        boolean satelliteTheftDone,
        int satelliteTheftTimer,
        Map<String, SatelliteState> bodySatellites,
        Map<String, Integer> bodyInfoRemainders) {

    public ReconSummaryView {
        Objects.requireNonNull(bodySatellites, "bodySatellites");
        Objects.requireNonNull(bodyInfoRemainders, "bodyInfoRemainders");
        bodySatellites = Map.copyOf(bodySatellites);
        bodyInfoRemainders = Map.copyOf(bodyInfoRemainders);
    }

    /** Returns an empty reconnaissance projection with no deployed satellites or remainders. */
    public static ReconSummaryView empty() {
        return new ReconSummaryView(false, 0, Map.of(), Map.of());
    }
}
