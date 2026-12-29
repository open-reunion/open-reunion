package org.openreunion.media.presentation;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Extracts viewport cutout masks from admitted {@code 320x151} artwork using iterative 4-connected flood fills, falling
 * back to conservative analytic shapes if artwork is undersized, leaking, or unexpectedly sparse.
 */
public final class PicMaskExtractor {
    private static final int MASK_WIDTH = 320;
    private static final int MASK_HEIGHT = 151;
    private static final int MIN_CUTOUT_PIXELS = 1_000;

    private static final int RADAR_PANE_WIDTH = 160;
    private static final int RADAR_CENTRE_X = 79;
    private static final int RADAR_CENTRE_Y = 75;
    private static final int RADAR_FALLBACK_RADIUS = 65;

    private static final int WINDSCREEN_PRIMARY_SEED_X = 160;
    private static final int WINDSCREEN_PRIMARY_SEED_Y = 35;
    private static final int[][] WINDSCREEN_SEEDS = {
        {160, 35}, {8, 16}, {310, 18}, {21, 76}, {298, 75}, {55, 53}, {262, 53}
    };
    private static final int WINDSCREEN_LEAK_Y = 120;
    private static final int WINDSCREEN_FALLBACK_X = 16;
    private static final int WINDSCREEN_FALLBACK_WIDTH = 288;
    private static final int WINDSCREEN_FALLBACK_TOP_Y = 4;
    private static final int WINDSCREEN_FALLBACK_BOTTOM_Y = 104;

    private PicMaskExtractor() {}

    /**
     * Flood-fills the left-pane circular radar cutout in {@code WAR/SPWAR.PIC} from {@code (79, 75)}.
     *
     * <p>Falls back to an analytic radius-{@code 65} disk when the picture is smaller than {@code 160x151}, the fill
     * touches the left-pane border, or fewer than {@code 1,000} pixels match the centre index.
     */
    public static PicMask extractSpaceCombatRadar(IndexedPicture spwar) {
        Objects.requireNonNull(spwar, "spwar");
        if (spwar.width() < RADAR_PANE_WIDTH || spwar.height() < MASK_HEIGHT) {
            return syntheticRadarCircle();
        }
        int cutoutIndex = spwar.indexAt(RADAR_CENTRE_X, RADAR_CENTRE_Y);
        var visited = new boolean[RADAR_PANE_WIDTH * MASK_HEIGHT];
        var queue = new int[RADAR_PANE_WIDTH * MASK_HEIGHT];
        int head = 0;
        int tail = 0;

        int startIdx = (RADAR_CENTRE_Y * RADAR_PANE_WIDTH) + RADAR_CENTRE_X;
        visited[startIdx] = true;
        queue[tail++] = startIdx;

        while (head < tail) {
            int idx = queue[head++];
            int x = idx % RADAR_PANE_WIDTH;
            int y = idx / RADAR_PANE_WIDTH;
            if (x == 0 || x == RADAR_PANE_WIDTH - 1 || y == 0 || y == MASK_HEIGHT - 1) {
                return syntheticRadarCircle();
            }
            tail = enqueueIfMatch(spwar, cutoutIndex, x - 1, y, RADAR_PANE_WIDTH, visited, queue, tail);
            tail = enqueueIfMatch(spwar, cutoutIndex, x + 1, y, RADAR_PANE_WIDTH, visited, queue, tail);
            tail = enqueueIfMatch(spwar, cutoutIndex, x, y - 1, RADAR_PANE_WIDTH, visited, queue, tail);
            tail = enqueueIfMatch(spwar, cutoutIndex, x, y + 1, RADAR_PANE_WIDTH, visited, queue, tail);
        }

        if (tail < MIN_CUTOUT_PIXELS) {
            return syntheticRadarCircle();
        }
        return new PicMask(MASK_WIDTH, MASK_HEIGHT, buildRowSpans(visited, RADAR_PANE_WIDTH, MASK_HEIGHT), false);
    }

    /**
     * Flood-fills all seven disconnected cockpit glass panes in {@code PLANETS/MUSZI.PIC} matching the index at
     * {@code (160, 35)}.
     *
     * <p>Falls back to a rectangular upper viewport ({@code x=16..303, y=4..104}) when the picture is smaller than
     * {@code 320x151}, the fill reaches {@code y >= 120} or either upper corner, or fewer than {@code 1,000} pixels are
     * collected.
     */
    public static PicMask extractCockpitWindscreen(IndexedPicture muszi) {
        Objects.requireNonNull(muszi, "muszi");
        if (muszi.width() < MASK_WIDTH || muszi.height() < MASK_HEIGHT) {
            return syntheticCockpitWindscreen();
        }
        int cutoutIndex = muszi.indexAt(WINDSCREEN_PRIMARY_SEED_X, WINDSCREEN_PRIMARY_SEED_Y);
        var visited = new boolean[MASK_WIDTH * MASK_HEIGHT];
        var queue = new int[MASK_WIDTH * MASK_HEIGHT];
        int head = 0;
        int tail = 0;

        for (int[] seed : WINDSCREEN_SEEDS) {
            tail = enqueueIfMatch(muszi, cutoutIndex, seed[0], seed[1], MASK_WIDTH, visited, queue, tail);
        }

        while (head < tail) {
            int idx = queue[head++];
            int x = idx % MASK_WIDTH;
            int y = idx / MASK_WIDTH;
            if (y >= WINDSCREEN_LEAK_Y || (x == 0 && y == 0) || (x == MASK_WIDTH - 1 && y == 0)) {
                return syntheticCockpitWindscreen();
            }
            if (x > 0) {
                tail = enqueueIfMatch(muszi, cutoutIndex, x - 1, y, MASK_WIDTH, visited, queue, tail);
            }
            if (x < MASK_WIDTH - 1) {
                tail = enqueueIfMatch(muszi, cutoutIndex, x + 1, y, MASK_WIDTH, visited, queue, tail);
            }
            if (y > 0) {
                tail = enqueueIfMatch(muszi, cutoutIndex, x, y - 1, MASK_WIDTH, visited, queue, tail);
            }
            if (y < MASK_HEIGHT - 1) {
                tail = enqueueIfMatch(muszi, cutoutIndex, x, y + 1, MASK_WIDTH, visited, queue, tail);
            }
        }

        if (tail < MIN_CUTOUT_PIXELS) {
            return syntheticCockpitWindscreen();
        }
        return new PicMask(MASK_WIDTH, MASK_HEIGHT, buildRowSpans(visited, MASK_WIDTH, MASK_HEIGHT), false);
    }

    private static int enqueueIfMatch(
            IndexedPicture picture,
            int cutoutIndex,
            int x,
            int y,
            int strideWidth,
            boolean[] visited,
            int[] queue,
            int tail) {
        int idx = (y * strideWidth) + x;
        if (visited[idx] || picture.indexAt(x, y) != cutoutIndex) {
            return tail;
        }
        visited[idx] = true;
        queue[tail] = idx;
        return tail + 1;
    }

    private static List<PicMask.RowSpan> buildRowSpans(boolean[] visited, int width, int height) {
        var spans = new ArrayList<PicMask.RowSpan>();
        for (int y = 0; y < height; y++) {
            int rowBase = y * width;
            int x = 0;
            while (x < width) {
                if (!visited[rowBase + x]) {
                    x++;
                    continue;
                }
                int startX = x;
                while (x < width && visited[rowBase + x]) {
                    x++;
                }
                spans.add(new PicMask.RowSpan(y, startX, x - startX));
            }
        }
        return spans;
    }

    private static PicMask syntheticRadarCircle() {
        int radiusSquared = RADAR_FALLBACK_RADIUS * RADAR_FALLBACK_RADIUS;
        var spans = new ArrayList<PicMask.RowSpan>((RADAR_FALLBACK_RADIUS * 2) + 1);
        for (int y = RADAR_CENTRE_Y - RADAR_FALLBACK_RADIUS; y <= RADAR_CENTRE_Y + RADAR_FALLBACK_RADIUS; y++) {
            int dy = y - RADAR_CENTRE_Y;
            int dySquared = dy * dy;
            int dxMax = (int) Math.sqrt(radiusSquared - dySquared);
            while (((dxMax + 1) * (dxMax + 1)) + dySquared <= radiusSquared) {
                dxMax++;
            }
            int startX = RADAR_CENTRE_X - dxMax;
            int spanWidth = (2 * dxMax) + 1;
            spans.add(new PicMask.RowSpan(y, startX, spanWidth));
        }
        return new PicMask(MASK_WIDTH, MASK_HEIGHT, spans, true);
    }

    private static PicMask syntheticCockpitWindscreen() {
        var spans = new ArrayList<PicMask.RowSpan>((WINDSCREEN_FALLBACK_BOTTOM_Y - WINDSCREEN_FALLBACK_TOP_Y) + 1);
        for (int y = WINDSCREEN_FALLBACK_TOP_Y; y <= WINDSCREEN_FALLBACK_BOTTOM_Y; y++) {
            spans.add(new PicMask.RowSpan(y, WINDSCREEN_FALLBACK_X, WINDSCREEN_FALLBACK_WIDTH));
        }
        return new PicMask(MASK_WIDTH, MASK_HEIGHT, spans, true);
    }
}
