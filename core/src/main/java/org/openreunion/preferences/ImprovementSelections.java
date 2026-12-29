package org.openreunion.preferences;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.openreunion.collections.UnmodifiableEnumSet;

/**
 * Immutable selection across all eight independent {@link Improvement} toggles.
 *
 * <p>Covers all 256 possible selections without fixed-rule switches. Once captured by a campaign at creation, this
 * value remains independent of subsequent application preference edits.
 */
public final class ImprovementSelections {
    private static final int ALL_MASK = (1 << Improvement.values().length) - 1;
    private static final ImprovementSelections ALL_OFF =
            new ImprovementSelections(UnmodifiableEnumSet.empty(Improvement.class));
    private static final ImprovementSelections ALL_ON =
            new ImprovementSelections(UnmodifiableEnumSet.allOf(Improvement.class));

    private final UnmodifiableEnumSet<Improvement> enabled;

    private ImprovementSelections(UnmodifiableEnumSet<Improvement> enabled) {
        this.enabled = enabled;
    }

    /** Returns a selection with all eight Improvements disabled. */
    public static ImprovementSelections allOff() {
        return ALL_OFF;
    }

    /** Returns a selection with all eight Improvements enabled. */
    public static ImprovementSelections allOn() {
        return ALL_ON;
    }

    /** Returns a selection enabling exactly the provided {@link Improvement}s. */
    public static ImprovementSelections of(Collection<Improvement> improvements) {
        return new ImprovementSelections(UnmodifiableEnumSet.copyOf(Improvement.class, improvements));
    }

    /** Decodes an eight-bit unsigned selection mask in {@code 0..255} matching enum ordinal bits. */
    public static ImprovementSelections fromBitmask(int bitmask) {
        if (bitmask < 0 || bitmask > ALL_MASK) {
            throw new IllegalArgumentException("Improvement bitmask out of range 0.." + ALL_MASK + ": " + bitmask);
        }
        var builder = UnmodifiableEnumSet.builder(Improvement.class);
        for (var improvement : Improvement.values()) {
            if ((bitmask & (1 << improvement.ordinal())) != 0) {
                builder.add(improvement);
            }
        }
        return new ImprovementSelections(builder.build());
    }

    /** Parses a collection of stable Improvement IDs, rejecting any unknown or unsupported identifiers. */
    public static ImprovementSelections fromStableIds(Collection<String> enabledIds) {
        Objects.requireNonNull(enabledIds, "enabledIds");
        var builder = UnmodifiableEnumSet.builder(Improvement.class);
        var unknown = new ArrayList<String>();
        for (var rawId : enabledIds) {
            Objects.requireNonNull(rawId, "enabledId");
            Improvement.fromId(rawId).ifPresentOrElse(builder::add, () -> unknown.add(rawId));
        }
        if (!unknown.isEmpty()) {
            throw new UnsupportedImprovementException(unknown);
        }
        return new ImprovementSelections(builder.build());
    }

    /** Returns {@code true} if {@code improvement} is enabled in this configuration. */
    public boolean isEnabled(Improvement improvement) {
        Objects.requireNonNull(improvement, "improvement");
        return enabled.contains(improvement);
    }

    /** Returns a new immutable selection with {@code improvement} set to {@code value}. */
    public ImprovementSelections with(Improvement improvement, boolean value) {
        Objects.requireNonNull(improvement, "improvement");
        if (enabled.contains(improvement) == value) {
            return this;
        }
        var next = UnmodifiableEnumSet.builder(Improvement.class).addAll(enabled);
        if (value) {
            next.add(improvement);
        } else {
            next.remove(improvement);
        }
        return new ImprovementSelections(next.build());
    }

    /** Returns an unmodifiable set of enabled Improvements in canonical enum order. */
    public Set<Improvement> enabled() {
        return enabled;
    }

    /** Returns the stable IDs of enabled Improvements in canonical order. */
    public List<String> enabledIds() {
        var ids = new ArrayList<String>(enabled.size());
        for (var improvement : enabled) {
            ids.add(improvement.stableId());
        }
        return List.copyOf(ids);
    }

    /** Encodes this selection into a bitmask in {@code 0..255}. */
    public int bitmask() {
        int mask = 0;
        for (var improvement : enabled) {
            mask |= 1 << improvement.ordinal();
        }
        return mask;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ImprovementSelections that)) {
            return false;
        }
        return enabled.equals(that.enabled);
    }

    @Override
    public int hashCode() {
        return enabled.hashCode();
    }

    @Override
    public String toString() {
        return "ImprovementSelections" + enabledIds();
    }
}
