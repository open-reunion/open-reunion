package org.openreunion.forces;

/**
 * Immutable hull/unit count and four per-slot attachment/weapon counts ({@code 0..65535}) for a single unit row slot in
 * a fleet or local force.
 */
public record FleetUnitSlot(int count, int attachment0, int attachment1, int attachment2, int attachment3) {
    public static final int MAX_WORD_VALUE = 65_535;
    public static final int MAX_MANUAL_ASSIGNMENT = 1_000;
    public static final int ATTACHMENT_SLOTS = 4;
    public static final FleetUnitSlot ZERO = new FleetUnitSlot(0, 0, 0, 0, 0);

    public FleetUnitSlot {
        checkWord(count, "count");
        checkWord(attachment0, "attachment0");
        checkWord(attachment1, "attachment1");
        checkWord(attachment2, "attachment2");
        checkWord(attachment3, "attachment3");
    }

    /** Returns the count stored in attachment slot {@code index} ({@code 0..3}). */
    public int attachment(int index) {
        return switch (index) {
            case 0 -> attachment0;
            case 1 -> attachment1;
            case 2 -> attachment2;
            case 3 -> attachment3;
            default -> throw new IllegalArgumentException("Attachment slot out of range 0..3: " + index);
        };
    }

    /** Returns the total count across all four attachment slots. */
    public int totalAttachments() {
        return attachment0 + attachment1 + attachment2 + attachment3;
    }

    /** Returns a copy with hull/unit {@code count} replaced. */
    public FleetUnitSlot withCount(int updatedCount) {
        return new FleetUnitSlot(updatedCount, attachment0, attachment1, attachment2, attachment3);
    }

    /** Returns a copy with attachment slot {@code index} ({@code 0..3}) set to {@code updatedValue}. */
    public FleetUnitSlot withAttachment(int index, int updatedValue) {
        return switch (index) {
            case 0 -> new FleetUnitSlot(count, updatedValue, attachment1, attachment2, attachment3);
            case 1 -> new FleetUnitSlot(count, attachment0, updatedValue, attachment2, attachment3);
            case 2 -> new FleetUnitSlot(count, attachment0, attachment1, updatedValue, attachment3);
            case 3 -> new FleetUnitSlot(count, attachment0, attachment1, attachment2, updatedValue);
            default -> throw new IllegalArgumentException("Attachment slot out of range 0..3: " + index);
        };
    }

    private static void checkWord(int value, String label) {
        if (value < 0 || value > MAX_WORD_VALUE) {
            throw new IllegalArgumentException(label + " out of range 0..65535: " + value);
        }
    }
}
