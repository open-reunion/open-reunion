package org.openreunion.media.asset;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/** Validated handle for a Command Room animation ({@code ANIM/MAIN1..6.ANI}, {@code ANIM/MAIN8..17.ANI}). */
public record CommandRoomAnimAsset(int index) implements AnimAsset {
    private static final int[] VALID_INDICES = {1, 2, 3, 4, 5, 6, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17};
    private static final List<CommandRoomAnimAsset> ALL =
            Arrays.stream(VALID_INDICES).mapToObj(CommandRoomAnimAsset::new).toList();

    public CommandRoomAnimAsset {
        if (!isValid(index)) {
            throw new IllegalArgumentException("Unsupported command-room animation index: " + index);
        }
    }

    /** Returns the Command Room animation asset for an admitted {@code index}. */
    public static CommandRoomAnimAsset of(int index) {
        return new CommandRoomAnimAsset(index);
    }

    /** Returns the Command Room animation asset when {@code index} is admitted, or empty otherwise. */
    public static Optional<CommandRoomAnimAsset> tryOf(int index) {
        if (!isValid(index)) {
            return Optional.empty();
        }
        return Optional.of(new CommandRoomAnimAsset(index));
    }

    /** Returns all 16 admitted Command Room animation assets in ascending index order. */
    public static List<CommandRoomAnimAsset> all() {
        return ALL;
    }

    @Override
    public String canonicalRelativePath() {
        return "ANIM/MAIN" + index + ".ANI";
    }

    private static boolean isValid(int index) {
        return (index >= 1 && index <= 6) || (index >= 8 && index <= 17);
    }
}
