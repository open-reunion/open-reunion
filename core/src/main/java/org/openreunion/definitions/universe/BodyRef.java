package org.openreunion.definitions.universe;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import org.openreunion.definitions.DefinitionKey;

/**
 * Structured celestial coordinate identifying either a parent planet or one of its moons within a star system.
 *
 * <p>Models parent planets and moons as distinct sealed variants without zero-moon sentinels. Coordinates are fixed
 * geography independent of editable display names, and derive tagged keys such as {@code amnesty.p5} or
 * {@code amnesty.p5.m1}.
 */
public sealed interface BodyRef permits BodyRef.Planet, BodyRef.Moon {
    DefinitionKey.SystemId system();

    int planetOrdinal();

    /** Returns the positive moon ordinal when this reference identifies a moon, or empty for a parent planet. */
    OptionalInt moonOrdinal();

    /** Returns {@code true} when this coordinate identifies a moon rather than a parent planet. */
    boolean isMoon();

    /** Returns the parent planet reference for a moon, or empty for a parent planet. */
    Optional<Planet> parentRef();

    /** Derives the canonical {@link DefinitionKey.BodyId} corresponding to this coordinate tuple. */
    default DefinitionKey.BodyId toBodyId() {
        return new DefinitionKey.BodyId(taggedKey());
    }
    /** Formats the already validated coordinate as a canonical body key. */
    String taggedKey();

    /** Creates a coordinate reference for a parent planet. */
    static Planet planet(DefinitionKey.SystemId system, int planetOrdinal) {
        return new Planet(system, planetOrdinal);
    }

    /** Creates a coordinate reference for a moon orbiting the specified parent planet. */
    static Moon moon(DefinitionKey.SystemId system, int planetOrdinal, int moonOrdinal) {
        return new Moon(system, planetOrdinal, moonOrdinal);
    }

    /**
     * Parses a canonical derived tagged body key ({@code <system>.p<planet>} or {@code <system>.p<planet>.m<moon>}),
     * rejecting zero, leading zeroes, overflow, or non-canonical spellings.
     */
    static BodyRef parseTaggedKey(String taggedKey) {
        return BodyRefSyntax.parseTaggedKey(taggedKey);
    }

    /** Coordinate of a parent planet within {@code system}. */
    record Planet(DefinitionKey.SystemId system, int planetOrdinal) implements BodyRef {
        public Planet {
            Objects.requireNonNull(system, "system");
            if (planetOrdinal < 1) {
                throw new IllegalArgumentException("planetOrdinal must be positive: " + planetOrdinal);
            }
        }

        @Override
        public OptionalInt moonOrdinal() {
            return OptionalInt.empty();
        }

        @Override
        public boolean isMoon() {
            return false;
        }

        @Override
        public Optional<Planet> parentRef() {
            return Optional.empty();
        }

        @Override
        public String taggedKey() {
            return system.value() + ".p" + planetOrdinal;
        }
    }

    /** Coordinate of a moon orbiting planet {@code planetOrdinal} within {@code system}. */
    record Moon(DefinitionKey.SystemId system, int planetOrdinal, int moon) implements BodyRef {
        public Moon {
            Objects.requireNonNull(system, "system");
            if (planetOrdinal < 1) {
                throw new IllegalArgumentException("planetOrdinal must be positive: " + planetOrdinal);
            }
            if (moon < 1) {
                throw new IllegalArgumentException("moon ordinal must be positive: " + moon);
            }
        }

        @Override
        public OptionalInt moonOrdinal() {
            return OptionalInt.of(moon);
        }

        @Override
        public boolean isMoon() {
            return true;
        }

        @Override
        public Optional<Planet> parentRef() {
            return Optional.of(new Planet(system, planetOrdinal));
        }

        @Override
        public String taggedKey() {
            return system.value() + ".p" + planetOrdinal + ".m" + moon;
        }
    }
}
