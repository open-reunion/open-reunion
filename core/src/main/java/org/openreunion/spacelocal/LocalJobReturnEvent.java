package org.openreunion.spacelocal;

import java.util.List;
import java.util.Objects;
import org.openreunion.definitions.DefinitionKey.ItemId;
import org.openreunion.model.EranMissionTarget;
import org.openreunion.model.OreKind;
import org.openreunion.model.SpyReportKind;

/** Ordered notification events emitted when hourly Space Local job timers or deal windows fire. */
public sealed interface LocalJobReturnEvent
        permits LocalJobReturnEvent.PirateDealSucceeded,
                LocalJobReturnEvent.PirateDealFailed,
                LocalJobReturnEvent.DealOpened,
                LocalJobReturnEvent.SpyReportReady,
                LocalJobReturnEvent.EranReturned,
                LocalJobReturnEvent.BountyReturned {

    /** Reward line granted in order by a successful Pirate deal return. */
    sealed interface GrantedReward permits GrantedOre, GrantedItem {}

    record GrantedOre(OreKind ore, int amount) implements GrantedReward {
        public GrantedOre {
            Objects.requireNonNull(ore, "ore");
        }
    }

    record GrantedItem(ItemId item, int amount) implements GrantedReward {
        public GrantedItem {
            Objects.requireNonNull(item, "item");
        }
    }

    record PirateDealSucceeded(int dealIndex, boolean halfShare, List<GrantedReward> rewards)
            implements LocalJobReturnEvent {
        public PirateDealSucceeded {
            rewards = List.copyOf(rewards);
        }
    }

    record PirateDealFailed(int dealIndex) implements LocalJobReturnEvent {}

    record DealOpened(int dealIndex) implements LocalJobReturnEvent {}

    record SpyReportReady(int raceIndex, SpyReportKind reportKind) implements LocalJobReturnEvent {
        public SpyReportReady {
            Objects.requireNonNull(reportKind, "reportKind");
        }
    }

    record EranReturned(EranMissionTarget target) implements LocalJobReturnEvent {
        public EranReturned {
            Objects.requireNonNull(target, "target");
        }
    }

    record BountyReturned() implements LocalJobReturnEvent {}
}
