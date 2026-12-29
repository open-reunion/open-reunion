package org.openreunion.media.presentation;

import java.util.Arrays;
import org.openreunion.media.presentation.VecPart.Face;

/** Fills the two outline chains of a polygon inside the Info-Buy window. */
final class VecSpanRasteriser {
    private static final int WIDTH = VecViewportRenderer.INFO_BUY_VIEWPORT_W;
    private static final int HEIGHT = VecViewportRenderer.INFO_BUY_VIEWPORT_H;
    private final byte[] pixels = new byte[WIDTH * HEIGHT];
    private final int[] first = new int[HEIGHT];
    private final int[] second = new int[HEIGHT];

    void resetEdges() {
        Arrays.fill(first, 0);
        Arrays.fill(second, 0);
    }

    void beginFrame() {
        // Edge-on polygons can reuse the preceding frame's span endpoints.
        Arrays.fill(pixels, (byte) 0x40);
    }

    void present(IndexedCanvas canvas) {
        canvas.restoreRegion(
                VecViewportRenderer.INFO_BUY_VIEWPORT_X,
                VecViewportRenderer.INFO_BUY_VIEWPORT_Y,
                WIDTH,
                HEIGHT,
                pixels);
    }

    void fill(Face face, int[] x, int[] y, int shade) {
        int top = 0, bottom = 0;
        int size = face.size();
        for (int i = size - 1; i > 0; i--) {
            int row = y[face.vertexIndex(i)];
            if (row < y[face.vertexIndex(top)]) {
                top = i;
            }
            if (row > y[face.vertexIndex(bottom)]) {
                bottom = i;
            }
        }
        int start = Math.min(top, bottom), end = Math.max(top, bottom);
        for (int step = 0; step < size; step++) {
            int edge = (start + step) % size;
            int a = face.vertexIndex(edge), b = face.vertexIndex((edge + 1) % size);
            trace(step < end - start ? first : second, x[a], y[a], x[b], y[b]);
        }
        int last = Math.min(y[face.vertexIndex(bottom)], first.length - 1);
        for (int row = Math.max(0, y[face.vertexIndex(top)]); row <= last; row++) {
            int left = Math.min(first[row], second[row]);
            int right = Math.min(WIDTH, Math.max(first[row], second[row]));
            int col = Math.max(0, left);
            int base = row * WIDTH;
            byte bright = (byte) (shade + 1);
            // An odd start gets an extra bright pixel before the even-aligned pairs.
            if ((col & 1) != 0 && col < right) {
                pixels[base + col++] = bright;
            }
            for (; col + 1 < right; col += 2) {
                pixels[base + col] = bright;
                pixels[base + col + 1] = (byte) shade;
            }
            if (col < right) {
                pixels[base + col] = bright;
            }
        }
    }

    private static void trace(int[] chain, int x, int y, int toX, int toY) {
        if (x > toX) {
            trace(chain, toX, toY, x, y);
            return;
        }
        int dx = toX - x, dy = Math.abs(toY - y);
        if (dy == 0 && dx != 0) {
            return;
        }
        int direction = Integer.compare(toY, y);
        int steps = Math.max(dx, dy);
        int increment = 2 * Math.min(dx, dy);
        int error = increment - steps;
        for (int i = 0; i <= steps; i++) {
            if (y >= 0 && y < chain.length) {
                chain[y] = x;
            }
            // Steep edges test the updated error. Shallow edges test the previous one.
            boolean advance = error >= 0;
            error += increment;
            if (advance) {
                error -= 2 * steps;
            }
            if (dx >= dy || error >= 0) {
                x++;
            }
            if (dx < dy || advance) {
                y += direction;
            }
        }
    }
}
