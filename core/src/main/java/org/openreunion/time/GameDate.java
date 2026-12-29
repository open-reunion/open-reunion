package org.openreunion.time;

/** An hour on the campaign calendar of twelve 30-day months and unsigned 16-bit years. */
public record GameDate(int year, int month, int day, int hour) {
    public GameDate {
        if (year < 0 || year > 65535 || month < 1 || month > 12 || day < 1 || day > 30 || hour < 0 || hour > 23) {
            throw new IllegalArgumentException("Invalid campaign date");
        }
    }

    /** Advances one calendar hour, including the unsigned year wrap. */
    public GameDate nextHour() {
        if (hour < 23) {
            return new GameDate(year, month, day, hour + 1);
        }
        if (day < 30) {
            return new GameDate(year, month, day + 1, 0);
        }
        if (month < 12) {
            return new GameDate(year, month + 1, 1, 0);
        }
        return new GameDate((year + 1) & 0xffff, 1, 1, 0);
    }
}
