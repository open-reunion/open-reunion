package org.openreunion.definitions;

import java.util.Objects;

/**
 * Typed stable key for immutable catalogue definitions.
 *
 * <p>Local definition keys use bare semantic slugs matching {@code [a-z][a-z0-9]*(?:-[a-z0-9]+)*}, while {@link BodyId}
 * uses derived geographic keys matching {@code <system>.p<planet>} or {@code <system>.p<planet>.m<moon>}. Repeated kind
 * prefixes and malformed keys are rejected on construction.
 */
public sealed interface DefinitionKey
        permits DefinitionKey.SystemId,
                DefinitionKey.BodyId,
                DefinitionKey.SurfaceProfileId,
                DefinitionKey.InventionId,
                DefinitionKey.RecipeId,
                DefinitionKey.ItemId,
                DefinitionKey.FacilityTypeId,
                DefinitionKey.FactionId {

    /** Returns the canonical string form of this key. */
    String value();

    /** Returns the catalogue kind represented by this key. */
    DefinitionKind kind();

    /**
     * Parses a tagged {@code {kind, key}} reference requiring {@code kindWireName} to match {@code expectedKind} and
     * returning the corresponding typed {@link DefinitionKey}.
     */
    static DefinitionKey parseTagged(DefinitionKind expectedKind, String kindWireName, String key) {
        Objects.requireNonNull(expectedKind, "expectedKind");
        Objects.requireNonNull(kindWireName, "kindWireName");
        Objects.requireNonNull(key, "key");
        if (!expectedKind.wireName().equals(kindWireName)) {
            throw new IllegalArgumentException(
                    "Expected tagged reference kind '" + expectedKind.wireName() + "' but got '" + kindWireName + "'");
        }
        return switch (expectedKind) {
            case SYSTEM -> new SystemId(key);
            case BODY -> new BodyId(key);
            case SURFACE_PROFILE -> new SurfaceProfileId(key);
            case INVENTION -> new InventionId(key);
            case RECIPE -> new RecipeId(key);
            case ITEM -> new ItemId(key);
            case FACILITY_TYPE -> new FacilityTypeId(key);
            case FACTION -> new FactionId(key);
        };
    }

    /** Stable star-system identifier (for example {@code amnesty}). */
    record SystemId(String value) implements DefinitionKey {
        public SystemId {
            DefinitionKeySyntax.validate(value, DefinitionKind.SYSTEM);
        }

        @Override
        public DefinitionKind kind() {
            return DefinitionKind.SYSTEM;
        }
    }

    /** Stable derived celestial-body identifier (for example {@code amnesty.p5} or {@code amnesty.p5.m1}). */
    record BodyId(String value) implements DefinitionKey {
        /** Checks the ASCII spelling only. Construction also checks that ordinals fit in an int. */
        public static boolean hasCanonicalShape(String value) {
            Objects.requireNonNull(value, "value");
            return DefinitionKeySyntax.bodyShape(value);
        }

        public BodyId {
            DefinitionKeySyntax.validate(value, DefinitionKind.BODY);
        }

        @Override
        public DefinitionKind kind() {
            return DefinitionKind.BODY;
        }
    }

    /** Stable planetary surface-profile identifier (for example {@code earth-like} or {@code unclassified}). */
    record SurfaceProfileId(String value) implements DefinitionKey {
        public SurfaceProfileId {
            DefinitionKeySyntax.validate(value, DefinitionKind.SURFACE_PROFILE);
        }

        @Override
        public DefinitionKind kind() {
            return DefinitionKind.SURFACE_PROFILE;
        }
    }

    /** Stable technology invention identifier (for example {@code satellite}). */
    record InventionId(String value) implements DefinitionKey {
        public InventionId {
            DefinitionKeySyntax.validate(value, DefinitionKind.INVENTION);
        }

        @Override
        public DefinitionKind kind() {
            return DefinitionKind.INVENTION;
        }
    }

    /** Stable manufacturing recipe identifier (for example {@code satellite}). */
    record RecipeId(String value) implements DefinitionKey {
        public RecipeId {
            DefinitionKeySyntax.validate(value, DefinitionKind.RECIPE);
        }

        @Override
        public DefinitionKind kind() {
            return DefinitionKind.RECIPE;
        }
    }

    /** Stable manufactured inventory item identifier (for example {@code satellite}). */
    record ItemId(String value) implements DefinitionKey {
        public ItemId {
            DefinitionKeySyntax.validate(value, DefinitionKind.ITEM);
        }

        @Override
        public DefinitionKind kind() {
            return DefinitionKind.ITEM;
        }
    }

    /** Stable facility-type identifier (for example {@code command-centre}). */
    record FacilityTypeId(String value) implements DefinitionKey {
        public FacilityTypeId {
            DefinitionKeySyntax.validate(value, DefinitionKind.FACILITY_TYPE);
        }

        @Override
        public DefinitionKind kind() {
            return DefinitionKind.FACILITY_TYPE;
        }
    }

    /** Stable foreign-faction identifier (for example {@code jaanosian}). */
    record FactionId(String value) implements DefinitionKey {
        public FactionId {
            DefinitionKeySyntax.validate(value, DefinitionKind.FACTION);
        }

        @Override
        public DefinitionKind kind() {
            return DefinitionKind.FACTION;
        }
    }
}
