package org.openreunion.politics;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;
import org.openreunion.collections.UnmodifiableEnumSet;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.UnitClass;

/** Body ownership and independent foreign faction facts. */
public record Politics(List<Holding> ownership, List<Faction> factions) {
    public Politics {
        ownership = List.copyOf(ownership);
        factions = List.copyOf(factions);
        if (ownership.stream().map(Holding::body).distinct().count() != ownership.size()
                || factions.stream().map(Faction::id).distinct().count() != factions.size()) {
            throw new IllegalArgumentException("Duplicate political ownership or faction");
        }
    }

    /** Returns the holding owner on {@code body}, or empty when unowned. */
    public Optional<Owner> ownerOf(BodyRef body) {
        Objects.requireNonNull(body, "body");
        for (Holding holding : ownership) {
            if (holding.body().equals(body)) {
                return Optional.of(holding.owner());
            }
        }
        return Optional.empty();
    }

    /** Returns whether {@code body} is currently held by the player. */
    public boolean isOwnedByPlayer(BodyRef body) {
        return ownerOf(body).map(Player.class::isInstance).orElse(false);
    }

    /** Returns a copy of politics with any holding on {@code body} cleared (unowned). */
    public Politics withoutHolding(BodyRef body) {
        Objects.requireNonNull(body, "body");
        var updated = ownership.stream().filter(h -> !h.body().equals(body)).toList();
        return new Politics(updated, factions);
    }

    /** Returns the retained record for {@code factionId}, if present. */
    public Optional<Faction> faction(FactionId factionId) {
        Objects.requireNonNull(factionId, "factionId");
        for (Faction faction : factions) {
            if (faction.id().equals(factionId)) {
                return Optional.of(faction);
            }
        }
        return Optional.empty();
    }

    /** Returns the retained relation state for {@code factionId}, rejecting unknown factions. */
    public FactionRelation relationOf(FactionId factionId) {
        return faction(factionId)
                .map(Faction::relation)
                .orElseThrow(() -> new IllegalArgumentException("Unknown faction: " + factionId.value()));
    }

    /** Returns all bodies currently held by {@code factionId} in ownership list order. */
    public List<BodyRef> bodiesOwnedBy(FactionId factionId) {
        Objects.requireNonNull(factionId, "factionId");
        return ownership.stream()
                .filter(h -> h.owner() instanceof Foreign(var heldBy) && heldBy.equals(factionId))
                .map(Holding::body)
                .toList();
    }

    /** Returns a copy with {@code factionId} updated to {@code intelligenceReportLevel}. */
    public Politics withReportLevel(FactionId factionId, IntelligenceReportLevel level) {
        Objects.requireNonNull(level, "level");
        return updateFaction(
                factionId,
                f -> new Faction(
                        f.id(),
                        f.currentHome(),
                        f.alive(),
                        f.relation(),
                        f.speed(),
                        f.capabilities(),
                        f.credits(),
                        level));
    }

    /** Returns a copy with {@code factionId} updated to {@code relation}. */
    public Politics withRelation(FactionId factionId, FactionRelation relation) {
        Objects.requireNonNull(relation, "relation");
        return updateFaction(
                factionId,
                f -> new Faction(
                        f.id(),
                        f.currentHome(),
                        f.alive(),
                        relation,
                        f.speed(),
                        f.capabilities(),
                        f.credits(),
                        f.intelligenceReportLevel()));
    }

    /** Returns a copy with {@code factionId} cleared of its current home while preserving survival and relation. */
    public Politics withoutCurrentHome(FactionId factionId) {
        return updateFaction(
                factionId,
                f -> new Faction(
                        f.id(),
                        Optional.empty(),
                        f.alive(),
                        f.relation(),
                        f.speed(),
                        f.capabilities(),
                        f.credits(),
                        f.intelligenceReportLevel()));
    }

    /**
     * Marks {@code factionId} as eliminated ({@code alive = false}, {@code relation = ELIMINATED}, {@code speed = 0},
     * {@code credits = 0}, cleared home) and removes every holding owned by that faction.
     */
    public Politics eliminateFaction(FactionId factionId) {
        Objects.requireNonNull(factionId, "factionId");
        var remainingOwnership = ownership.stream()
                .filter(h -> !(h.owner() instanceof Foreign(var heldBy) && heldBy.equals(factionId)))
                .toList();
        Politics withoutHoldings = new Politics(remainingOwnership, factions);
        return withoutHoldings.updateFaction(
                factionId,
                f -> new Faction(
                        f.id(),
                        Optional.empty(),
                        false,
                        FactionRelation.ELIMINATED,
                        0,
                        f.capabilities(),
                        0,
                        f.intelligenceReportLevel()));
    }

    /** Replaces or creates a holding on {@code body} owned by the player. */
    public Politics claimBodyForPlayer(BodyRef body, boolean principal) {
        Objects.requireNonNull(body, "body");
        var updated = new ArrayList<Holding>(ownership.size() + 1);
        for (Holding existing : ownership) {
            if (!existing.body().equals(body)) {
                updated.add(existing);
            }
        }
        updated.add(new Holding(body, new Player(), principal));
        return new Politics(updated, factions);
    }

    /** Replaces or creates a holding on {@code body} owned by {@code factionId}. */
    public Politics claimBodyForFaction(BodyRef body, FactionId factionId, boolean principal) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(factionId, "factionId");
        if (faction(factionId).isEmpty()) {
            throw new IllegalArgumentException("Unknown faction: " + factionId.value());
        }
        var updated = new ArrayList<Holding>(ownership.size() + 1);
        for (Holding existing : ownership) {
            if (!existing.body().equals(body)) {
                updated.add(existing);
            }
        }
        updated.add(new Holding(body, new Foreign(factionId), principal));
        return new Politics(updated, factions);
    }

    private Politics updateFaction(FactionId factionId, UnaryOperator<Faction> updater) {
        Objects.requireNonNull(factionId, "factionId");
        Objects.requireNonNull(updater, "updater");
        boolean found = false;
        var updated = new ArrayList<Faction>(factions.size());
        for (Faction faction : factions) {
            if (faction.id().equals(factionId)) {
                updated.add(Objects.requireNonNull(updater.apply(faction), "updatedFaction"));
                found = true;
            } else {
                updated.add(faction);
            }
        }
        if (!found) {
            throw new IllegalArgumentException("Unknown faction: " + factionId.value());
        }
        return new Politics(ownership, updated);
    }

    /** Unlisted bodies are unowned. */
    public sealed interface Owner permits Player, Foreign {}

    public record Player() implements Owner {}

    public record Foreign(FactionId faction) implements Owner {
        public Foreign {
            Objects.requireNonNull(faction, "faction");
        }
    }

    /** The principal flag belongs to this holding and is independent of faction current home. */
    public record Holding(BodyRef body, Owner owner, boolean principal) {
        public Holding {
            Objects.requireNonNull(body, "body");
            Objects.requireNonNull(owner, "owner");
        }
    }

    /** Retained diplomacy, current home and military capability for one faction. */
    public record Faction(
            FactionId id,
            Optional<BodyRef> currentHome,
            boolean alive,
            FactionRelation relation,
            int speed,
            Set<UnitClass> capabilities,
            int credits,
            IntelligenceReportLevel intelligenceReportLevel) {
        public Faction {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(currentHome, "currentHome");
            Objects.requireNonNull(relation, "relation");
            Objects.requireNonNull(intelligenceReportLevel, "intelligenceReportLevel");
            capabilities = UnmodifiableEnumSet.copyOf(UnitClass.class, capabilities);
            if (speed < 0 || speed > 255) {
                throw new IllegalArgumentException("Invalid faction speed");
            }
        }
    }
}
