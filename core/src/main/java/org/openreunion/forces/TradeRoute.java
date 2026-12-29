package org.openreunion.forces;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityId;
import org.openreunion.entity.EntityKind;
import org.openreunion.model.FleetKind;
import org.openreunion.model.TradeRoutePhase;

/**
 * Automated multi-stop ore loop assigned exclusively to one mobile {@link FleetKind#TRADE} player fleet.
 *
 * <p>Stop {@code 0} acts as the unload hub while stops {@code 1..N-1} act as pickup stops ({@code 2..5} unique bodies).
 */
public record TradeRoute(
        EntityId fleetId,
        List<BodyRef> stops,
        int currentStopIndex,
        int resumePickupIndex,
        TradeRoutePhase phase,
        int dwellHours,
        boolean hubFullAlertArmed) {

    public static final int MIN_STOPS = 2;
    public static final int MAX_STOPS = 5;
    public static final int DOCK_DWELL_HOURS = 5;

    public TradeRoute {
        Objects.requireNonNull(fleetId, "fleetId");
        Objects.requireNonNull(stops, "stops");
        Objects.requireNonNull(phase, "phase");
        if (fleetId.kind() != EntityKind.PLAYER_FLEET) {
            throw new IllegalArgumentException("Trade route fleetId must reference a player fleet: " + fleetId);
        }
        stops = List.copyOf(stops);
        if (stops.size() < MIN_STOPS || stops.size() > MAX_STOPS) {
            throw new IllegalArgumentException(
                    "Trade route requires " + MIN_STOPS + ".." + MAX_STOPS + " stops, got " + stops.size());
        }
        var uniqueStops = new HashSet<BodyRef>(stops.size());
        for (BodyRef stop : stops) {
            Objects.requireNonNull(stop, "stop");
            if (!uniqueStops.add(stop)) {
                throw new IllegalArgumentException("Duplicate stop in trade route: " + stop);
            }
        }
        if (currentStopIndex < 0 || currentStopIndex >= stops.size()) {
            throw new IllegalArgumentException(
                    "currentStopIndex out of range 0.." + (stops.size() - 1) + ": " + currentStopIndex);
        }
        if (resumePickupIndex < 1 || resumePickupIndex >= stops.size()) {
            throw new IllegalArgumentException(
                    "resumePickupIndex out of range 1.." + (stops.size() - 1) + ": " + resumePickupIndex);
        }
        if (phase == TradeRoutePhase.FLYING && dwellHours != 0) {
            throw new IllegalArgumentException("FLYING trade route requires dwellHours == 0, got " + dwellHours);
        }
        if (phase == TradeRoutePhase.DOCKED && (dwellHours < 1 || dwellHours > DOCK_DWELL_HOURS)) {
            throw new IllegalArgumentException(
                    "DOCKED trade route requires dwellHours in 1.." + DOCK_DWELL_HOURS + ", got " + dwellHours);
        }
    }

    /** Returns the unload hub body ({@code Stop 1}, index {@code 0}). */
    public BodyRef hubBody() {
        return stops.getFirst();
    }

    /** Returns the current destination or docked stop body. */
    public BodyRef currentTarget() {
        return stops.get(currentStopIndex);
    }

    /** Returns whether this route is currently targeting or docked at the unload hub ({@code Stop 1}). */
    public boolean isHeadingToHub() {
        return currentStopIndex == 0;
    }

    /** Returns the next pickup index in {@code 1..stops.size()-1} wrapping from the last pickup back to {@code 1}. */
    public int nextPickupIndexAfter(int pickupIndex) {
        if (pickupIndex < 1 || pickupIndex >= stops.size()) {
            throw new IllegalArgumentException(
                    "pickupIndex out of range 1.." + (stops.size() - 1) + ": " + pickupIndex);
        }
        return pickupIndex >= stops.size() - 1 ? 1 : pickupIndex + 1;
    }

    /** Transitions this route into its 5-hour docked dwell at {@link #currentTarget()}. */
    public TradeRoute withStartedDocking() {
        return new TradeRoute(
                fleetId,
                stops,
                currentStopIndex,
                resumePickupIndex,
                TradeRoutePhase.DOCKED,
                DOCK_DWELL_HOURS,
                hubFullAlertArmed);
    }

    /** Decrements the remaining docked dwell hours by {@code 1} while still dwelling ({@code dwellHours > 1}). */
    public TradeRoute withDecrementedDwell() {
        if (phase != TradeRoutePhase.DOCKED || dwellHours <= 1) {
            throw new IllegalStateException("Cannot decrement dwell from phase " + phase + " hours " + dwellHours);
        }
        return new TradeRoute(
                fleetId,
                stops,
                currentStopIndex,
                resumePickupIndex,
                TradeRoutePhase.DOCKED,
                dwellHours - 1,
                hubFullAlertArmed);
    }

    /** Advances this route into flight towards {@code nextTargetIndex} with updated resume cursor and alert arming. */
    public TradeRoute withNextLeg(int nextTargetIndex, int nextResumePickupIndex, boolean nextAlertArmed) {
        return new TradeRoute(
                fleetId, stops, nextTargetIndex, nextResumePickupIndex, TradeRoutePhase.FLYING, 0, nextAlertArmed);
    }
}
