package org.openreunion.session.projection;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.openreunion.model.SystemKnowledge;

/** Player-visible Star Map selection, discovered systems, per-system knowledge, and Antares destruction state. */
public record StarMapView(
        String selectedSystemId,
        List<String> knownSystemIds,
        Map<String, SystemKnowledge> systemKnowledge,
        boolean antaresDestroyed) {

    public StarMapView {
        Objects.requireNonNull(selectedSystemId, "selectedSystemId");
        Objects.requireNonNull(knownSystemIds, "knownSystemIds");
        Objects.requireNonNull(systemKnowledge, "systemKnowledge");
        knownSystemIds = List.copyOf(knownSystemIds);
        systemKnowledge = Map.copyOf(systemKnowledge);
    }

    /** Returns the default opening Star Map projection focused on the explored {@code amnesty} system. */
    public static StarMapView empty() {
        return new StarMapView("amnesty", List.of("amnesty"), Map.of("amnesty", SystemKnowledge.EXPLORED), false);
    }
}
