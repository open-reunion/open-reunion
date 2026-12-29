package org.openreunion.model;

import java.util.Objects;

/** Immutable six-ore quantity vector keyed by {@link OreKind}. */
public record OreAmounts(int detoxin, int energon, int kremir, int lepitium, int raenium, int texon) {
    public static final OreAmounts ZERO = new OreAmounts(0, 0, 0, 0, 0, 0);

    public OreAmounts {
        if (detoxin < 0 || energon < 0 || kremir < 0 || lepitium < 0 || raenium < 0 || texon < 0) {
            throw new IllegalArgumentException("Ore amounts cannot be negative");
        }
    }

    /** Returns the amount for the requested ore kind. */
    public int get(OreKind kind) {
        Objects.requireNonNull(kind, "kind");
        return switch (kind) {
            case DETOXIN -> detoxin;
            case ENERGON -> energon;
            case KREMIR -> kremir;
            case LEPITIUM -> lepitium;
            case RAENIUM -> raenium;
            case TEXON -> texon;
        };
    }
}
