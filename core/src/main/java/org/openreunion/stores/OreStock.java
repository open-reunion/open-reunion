package org.openreunion.stores;

import java.util.Objects;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.OreKind;

/**
 * Signed 32-bit six-ore stock vector for a single body.
 *
 * <p>Unlike non-negative catalogue costs in {@link OreAmounts}, active planetary stocks preserve exact 32-bit signed
 * addition semantics during extraction without introducing artificial clamping.
 */
public record OreStock(int detoxin, int energon, int kremir, int lepitium, int raenium, int texon) {
    public static final OreStock ZERO = new OreStock(0, 0, 0, 0, 0, 0);

    /** Converts non-negative catalogue ore amounts into an {@link OreStock}. */
    public static OreStock fromAmounts(OreAmounts amounts) {
        Objects.requireNonNull(amounts, "amounts");
        return new OreStock(
                amounts.detoxin(),
                amounts.energon(),
                amounts.kremir(),
                amounts.lepitium(),
                amounts.raenium(),
                amounts.texon());
    }

    /** Returns the stock quantity for {@code kind}. */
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

    /** Returns a copy with {@code value} assigned to {@code kind}. */
    public OreStock with(OreKind kind, int value) {
        Objects.requireNonNull(kind, "kind");
        return switch (kind) {
            case DETOXIN -> new OreStock(value, energon, kremir, lepitium, raenium, texon);
            case ENERGON -> new OreStock(detoxin, value, kremir, lepitium, raenium, texon);
            case KREMIR -> new OreStock(detoxin, energon, value, lepitium, raenium, texon);
            case LEPITIUM -> new OreStock(detoxin, energon, kremir, value, raenium, texon);
            case RAENIUM -> new OreStock(detoxin, energon, kremir, lepitium, value, texon);
            case TEXON -> new OreStock(detoxin, energon, kremir, lepitium, raenium, value);
        };
    }

    /** Adds {@code delta} to {@code kind} using signed 32-bit integer wrapping. */
    public OreStock withAddedWrapping(OreKind kind, int delta) {
        return with(kind, get(kind) + delta);
    }

    /** Returns non-negative {@link OreAmounts} when all six stocks are non-negative. */
    public OreAmounts toOreAmounts() {
        return new OreAmounts(detoxin, energon, kremir, lepitium, raenium, texon);
    }
}
