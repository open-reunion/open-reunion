package org.openreunion.facilities;

import java.util.List;
import java.util.Objects;
import org.openreunion.definitions.universe.BodyRef;

/**
 * Retained starter-building package for a paid colony setup, either waiting inactive until founding or counting down
 * six hourly starter timers after founding.
 */
public record ColonySetupTask(BodyRef body, boolean active, List<Integer> timers) {

    public ColonySetupTask {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(timers, "timers");
        if (timers.size() != ColonyStarterCatalogue.SLOT_COUNT) {
            throw new IllegalArgumentException(
                    "Expected " + ColonyStarterCatalogue.SLOT_COUNT + " starter timers, got " + timers.size());
        }
        for (int i = 0; i < timers.size(); i++) {
            Integer timer = timers.get(i);
            if (timer == null || timer < 0 || timer > Short.MAX_VALUE) {
                throw new IllegalArgumentException("Starter timer out of range 0..32767 at slot " + (i + 1));
            }
            if (!active && timer > 1) {
                throw new IllegalArgumentException("Inactive starter task can only carry flags 0 or 1, got " + timer);
            }
        }
        timers = List.copyOf(timers);
    }

    /** Creates an inactive starter-setup record with selected flags mapped to {@code 1} or {@code 0}. */
    public static ColonySetupTask inactive(BodyRef body, List<Boolean> selectedSlots) {
        Objects.requireNonNull(selectedSlots, "selectedSlots");
        if (selectedSlots.size() != ColonyStarterCatalogue.SLOT_COUNT) {
            throw new IllegalArgumentException(
                    "Expected " + ColonyStarterCatalogue.SLOT_COUNT + " starter flags, got " + selectedSlots.size());
        }
        var mapped = selectedSlots.stream()
                .map(selected -> Boolean.TRUE.equals(selected) ? 1 : 0)
                .toList();
        return new ColonySetupTask(body, false, mapped);
    }

    /** Returns {@code true} when every starter slot timer is zero. */
    public boolean isCompleted() {
        for (int timer : timers) {
            if (timer > 0) {
                return false;
            }
        }
        return true;
    }
}
