package org.openreunion.spacelocal;

import java.util.List;
import java.util.Objects;
import org.openreunion.definitions.DefinitionKey.ItemId;
import org.openreunion.model.OreKind;
import org.openreunion.time.GameDate;

/**
 * Authored definition of one dated Space Local pirate bargain, specifying rewards, rank gate, success threshold, and
 * relative component offsets.
 */
public record PirateDealDefinition(
        int dealIndex,
        int requirementKind,
        int chancePercent,
        int startYearOffset,
        int startMonthOffset,
        int startDayOffset,
        int startHourOffset,
        int endYearOffset,
        int endMonthOffset,
        int endDayOffset,
        int endHourOffset,
        List<Reward> rewards) {

    /** Typed ore or manufactured item reward granted on successful bargain return. */
    public sealed interface Reward permits OreReward, ItemReward {
        int quantity();
    }

    public record OreReward(OreKind ore, int quantity) implements Reward {
        public OreReward {
            Objects.requireNonNull(ore, "ore");
        }
    }

    public record ItemReward(ItemId item, int quantity) implements Reward {
        public ItemReward {
            Objects.requireNonNull(item, "item");
        }
    }

    public PirateDealDefinition {
        if (dealIndex < 1 || dealIndex > 10) {
            throw new IllegalArgumentException("dealIndex must be 1..10: " + dealIndex);
        }
        rewards = List.copyOf(rewards);
    }

    /**
     * Converts relative start/end component offsets into an activated window relative to {@code activationDate} using
     * the exact single-carry 24-hour, 30-day, and 12-month order.
     */
    public PirateDealWindow activateAt(GameDate activationDate) {
        Objects.requireNonNull(activationDate, "activationDate");
        int[] start = addComponentsSingleCarry(
                activationDate, startYearOffset, startMonthOffset, startDayOffset, startHourOffset);
        int[] end =
                addComponentsSingleCarry(activationDate, endYearOffset, endMonthOffset, endDayOffset, endHourOffset);
        return new PirateDealWindow(start[0], start[1], start[2], start[3], end[0], end[1], end[2], end[3]);
    }

    private static int[] addComponentsSingleCarry(GameDate now, int addYear, int addMonth, int addDay, int addHour) {
        int year = now.year() + addYear;
        int month = now.month() + addMonth;
        int day = now.day() + addDay;
        int hour = now.hour() + addHour;
        if (hour > 23) {
            day += 1;
            hour -= 24;
        }
        if (day > 30) {
            month += 1;
            day -= 30;
        }
        if (month > 12) {
            year += 1;
            month -= 12;
        }
        return new int[] {year, month, day, hour};
    }
}
