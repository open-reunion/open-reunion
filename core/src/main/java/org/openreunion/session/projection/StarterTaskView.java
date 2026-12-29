package org.openreunion.session.projection;

import java.util.List;
import java.util.Objects;

/** Player-visible pending or active paid-colony starter setup entry. */
public record StarterTaskView(String bodyId, boolean active, List<Integer> timers) {
    public StarterTaskView {
        Objects.requireNonNull(bodyId, "bodyId");
        Objects.requireNonNull(timers, "timers");
        timers = List.copyOf(timers);
    }
}
