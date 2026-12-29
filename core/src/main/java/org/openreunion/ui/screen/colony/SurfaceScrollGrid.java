package org.openreunion.ui.screen.colony;

/**
 * Canonical {@code 9x14} Colony Surface right-drag directional scroll grid over viewport {@code (93, 53)-(316, 196)}.
 */
public final class SurfaceScrollGrid {
    public static final int VIEWPORT_X = 93;
    public static final int VIEWPORT_Y = 53;
    public static final int TILE_SIZE = 16;

    /** Cardinal and diagonal delta vector returned for one right-drag cell. */
    public record ScrollDelta(int dx, int dy) {}

    private static final int[][] GRID = {
        {5, 5, 5, 1, 1, 1, 1, 1, 1, 1, 1, 6, 6, 6},
        {5, 5, 5, 1, 1, 1, 1, 1, 1, 1, 1, 6, 6, 6},
        {3, 3, 3, 0, 0, 0, 0, 0, 0, 0, 0, 4, 4, 4},
        {3, 3, 3, 0, 0, 0, 0, 0, 0, 0, 0, 4, 4, 4},
        {3, 3, 3, 0, 0, 0, 0, 0, 0, 0, 0, 4, 4, 4},
        {3, 3, 3, 0, 0, 0, 0, 0, 0, 0, 0, 4, 4, 4},
        {3, 3, 3, 0, 0, 0, 0, 0, 0, 0, 0, 4, 4, 4},
        {7, 7, 7, 2, 2, 2, 2, 2, 2, 2, 2, 8, 8, 8},
        {7, 7, 7, 2, 2, 2, 2, 2, 2, 2, 2, 8, 8, 8}
    };

    private SurfaceScrollGrid() {}

    /**
     * Resolves scroll direction code {@code 0..8} from canonical scene coordinates inside {@code (93, 53)-(316, 196)}.
     */
    public static int directionCodeAt(int sceneX, int sceneY) {
        if (sceneX < VIEWPORT_X || sceneX > 316 || sceneY < VIEWPORT_Y || sceneY > 196) {
            return 0;
        }
        int col = (sceneX - VIEWPORT_X) / TILE_SIZE;
        int row = (sceneY - VIEWPORT_Y) / TILE_SIZE;
        return GRID[row][col];
    }

    /**
     * Converts direction code {@code 0..8} ({@code 5,1,6} up; {@code 7,2,8} down; {@code 5,3,7} left; {@code 6,4,8}
     * right) to tile delta.
     */
    public static ScrollDelta deltaForDirection(int directionCode) {
        return switch (directionCode) {
            case 1 -> new ScrollDelta(0, -1);
            case 2 -> new ScrollDelta(0, 1);
            case 3 -> new ScrollDelta(-1, 0);
            case 4 -> new ScrollDelta(1, 0);
            case 5 -> new ScrollDelta(-1, -1);
            case 6 -> new ScrollDelta(1, -1);
            case 7 -> new ScrollDelta(-1, 1);
            case 8 -> new ScrollDelta(1, 1);
            default -> new ScrollDelta(0, 0);
        };
    }
}
