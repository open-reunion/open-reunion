package org.openreunion.facilities;

/**
 * Maps screen-space pointer coordinates inside the planetary surface viewport onto 16-pixel tile indices using signed
 * 16-bit arithmetic.
 *
 * <p>Validation coordinates reduce the scrolled zero-based tile index modulo the map dimension before adding {@code 1}
 * (yielding {@code 1..mapSize} for non-negative indices), whereas registration coordinates add {@code 1} before
 * applying the remainder so the final tile wraps to {@code 0}.
 */
public final class SurfaceCoordinates {
    public static final int VIEWPORT_ORIGIN_X = 93;
    public static final int VIEWPORT_ORIGIN_Y = 53;
    public static final int CELL_SIZE_PIXELS = 16;

    private SurfaceCoordinates() {}

    /** Returns signed 16-bit X offset relative to the surface viewport origin ({@code clickX - 93}). */
    public static int deltaX(int clickX) {
        return (short) (clickX - VIEWPORT_ORIGIN_X);
    }

    /** Returns signed 16-bit Y offset relative to the surface viewport origin ({@code clickY - 53}). */
    public static int deltaY(int clickY) {
        return (short) (clickY - VIEWPORT_ORIGIN_Y);
    }

    /**
     * Maps a click coordinate to a validation cell by reducing {@code (delta / CELL_SIZE_PIXELS) + scroll} modulo
     * {@code mapSize} and then adding {@code 1}, narrowing to signed 16 bits at each step.
     */
    public static int validationCell(int click, int origin, int scroll, int mapSize) {
        if (mapSize <= 0) {
            throw new IllegalArgumentException("mapSize must be positive: " + mapSize);
        }
        int delta = (short) (click - origin);
        int cellIndex = (short) (delta / CELL_SIZE_PIXELS + scroll);
        return (short) ((cellIndex % mapSize) + 1);
    }

    /**
     * Maps a click coordinate to a registration cell by adding {@code 1} to {@code (delta / CELL_SIZE_PIXELS) + scroll}
     * before reducing modulo {@code mapSize} (wrapping {@code mapSize} to {@code 0}), narrowing to signed 16 bits at
     * each step.
     */
    public static int registrationCell(int click, int origin, int scroll, int mapSize) {
        if (mapSize <= 0) {
            throw new IllegalArgumentException("mapSize must be positive: " + mapSize);
        }
        int delta = (short) (click - origin);
        int cellIndex = (short) (delta / CELL_SIZE_PIXELS + 1 + scroll);
        return (short) (cellIndex % mapSize);
    }

    /** Convenience wrapper for 1-based horizontal validation cell inside a surface viewport. */
    public static int validationColumn(int clickX, int scrollX, int mapWidth) {
        return validationCell(clickX, VIEWPORT_ORIGIN_X, scrollX, mapWidth);
    }

    /** Convenience wrapper for 1-based vertical validation cell inside a surface viewport. */
    public static int validationRow(int clickY, int scrollY, int mapHeight) {
        return validationCell(clickY, VIEWPORT_ORIGIN_Y, scrollY, mapHeight);
    }
}
