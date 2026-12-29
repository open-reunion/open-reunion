package org.openreunion.forces;

import java.util.Objects;
import java.util.Optional;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetStatus;

/**
 * Immutable snapshot of a player mobile fleet group, preserving kind, operational status, destination target (concrete
 * body or interstellar system star), remaining discrete leg/jump work, unit composition, and cargo hold.
 */
public record PlayerFleet(
        String name,
        FleetKind kind,
        FleetStatus status,
        FleetDestination target,
        int leg1Work,
        int jumpWork,
        int leg2Work,
        FleetComposition composition,
        FleetCargo cargo) {

    public static final int MAX_PLAYER_FLEETS = 32;
    public static final int MAX_CREATE_NAME_LENGTH = 14;
    public static final int MAX_RENAME_LENGTH = 17;
    public static final String DEFAULT_NEW_GROUP_NAME = "New Group";

    public PlayerFleet {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(composition, "composition");
        Objects.requireNonNull(cargo, "cargo");
        validateFleetName(name, MAX_RENAME_LENGTH);
        if (leg1Work < 0
                || leg1Work > Short.MAX_VALUE
                || jumpWork < 0
                || jumpWork > Short.MAX_VALUE
                || leg2Work < 0
                || leg2Work > Short.MAX_VALUE) {
            throw new IllegalArgumentException("Fleet travel legs out of range 0..32767");
        }
        validateStatusAndLegs(status, leg1Work, jumpWork, leg2Work);
        if (!status.isTravelling() && !(target instanceof FleetDestination.Body)) {
            throw new IllegalArgumentException("Stationary fleet requires a concrete body destination");
        }
    }

    /** Convenience constructor accepting a concrete {@link BodyRef} destination. */
    public PlayerFleet(
            String name,
            FleetKind kind,
            FleetStatus status,
            BodyRef targetBody,
            int leg1Work,
            int jumpWork,
            int leg2Work,
            FleetComposition composition,
            FleetCargo cargo) {
        this(
                name,
                kind,
                status,
                new FleetDestination.Body(Objects.requireNonNull(targetBody, "targetBody")),
                leg1Work,
                jumpWork,
                leg2Work,
                composition,
                cargo);
    }

    /** Creates a newly committed empty docked fleet group at {@code homeBody}. */
    public static PlayerFleet newEmptyDocked(String name, FleetKind kind, BodyRef homeBody) {
        validateFleetName(name, MAX_CREATE_NAME_LENGTH);
        return new PlayerFleet(
                name,
                kind,
                FleetStatus.DOCKED,
                new FleetDestination.Body(homeBody),
                0,
                0,
                0,
                FleetComposition.empty(),
                FleetCargo.empty());
    }

    /** Returns the target star system identity regardless of whether the target is a body or system star. */
    public SystemId targetSystem() {
        return target.system();
    }

    /** Returns the concrete target body when targeting a planet or moon, or empty for a system-star destination. */
    public Optional<BodyRef> targetBody() {
        if (target instanceof FleetDestination.Body(BodyRef body)) {
            return Optional.of(body);
        }
        return Optional.empty();
    }

    /** Returns the concrete target body or throws {@link IllegalStateException} when targeting a system star. */
    public BodyRef requireTargetBody() {
        if (target instanceof FleetDestination.Body(BodyRef body)) {
            return body;
        }
        throw new IllegalStateException(
                "Fleet targets system star " + target.system().value());
    }

    /** Returns whether {@code ch} is permitted inside inline fleet/force group names. */
    public static boolean isAllowedNameChar(char ch) {
        return ch == ' ' || (ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9');
    }

    /**
     * Validates that {@code name} is non-empty, at most {@code maxLength}, and uses only spaces, letters, and digits.
     */
    public static void validateFleetName(String name, int maxLength) {
        Objects.requireNonNull(name, "name");
        if (name.isEmpty() || name.length() > maxLength) {
            throw new IllegalArgumentException("Fleet name length must be 1.." + maxLength + ": " + name.length());
        }
        for (int i = 0; i < name.length(); i++) {
            if (!isAllowedNameChar(name.charAt(i))) {
                throw new IllegalArgumentException("Unsupported character in fleet name");
            }
        }
    }

    /** Returns an estimate in hours for remaining travel under {@code pilotExperience}. */
    public int estimatedRemainingHours(int pilotExperience) {
        if (!status.isTravelling()) {
            return 0;
        }
        int step = Math.max(0, pilotExperience) + 1;
        return ((Math.max(0, pilotExperience) + leg1Work + leg2Work) / step) + jumpWork;
    }

    private static void validateStatusAndLegs(FleetStatus status, int leg1, int jump, int leg2) {
        switch (status) {
            case DOCKED, ORBITING -> {
                if (leg1 != 0 || jump != 0 || leg2 != 0) {
                    throw new IllegalArgumentException("Stationary fleet must have zero remaining travel work");
                }
            }
            case IN_TRANSIT -> {
                if (leg1 != 0 || jump != 0 || leg2 <= 0) {
                    throw new IllegalArgumentException("In-transit fleet requires leg1=0, jump=0, leg2>0");
                }
            }
            case HYPERSPACE_JUMP -> {
                if (leg1 != 0 || jump <= 0 || leg2 <= 0) {
                    throw new IllegalArgumentException("Hyperspace-jump fleet requires leg1=0, jump>0, leg2>0");
                }
            }
            case APPROACHING_JUMP -> {
                if (leg1 <= 0 || jump <= 0 || leg2 <= 0) {
                    throw new IllegalArgumentException("Approaching-jump fleet requires leg1>0, jump>0, leg2>0");
                }
            }
        }
    }
}
