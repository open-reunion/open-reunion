package org.openreunion.media.presentation;

import java.util.Arrays;
import java.util.Objects;

/**
 * Canonical {@code 320x200} Mode 13h indexed pixel framebuffer ({@code 64,000} bytes) supporting exact chrome, scene,
 * transparent-key sprite, {@code 39x24} toolbar icon, software cursor, and RGBA8888 DAC expansion operations.
 */
public final class IndexedCanvas {
    public static final int WIDTH = 320;
    public static final int HEIGHT = 200;
    public static final int PIXEL_COUNT = WIDTH * HEIGHT;
    public static final int RGBA_BYTE_COUNT = PIXEL_COUNT * 4;
    private static final int CURSOR_CLIP_SIZE = 11;
    private static final int SCROLL_ARROW_EXTENT = 6;

    private final byte[] pixels = new byte[PIXEL_COUNT];
    private final byte[] expandedPalette = new byte[VgaDac.ENTRY_COUNT * 3];

    /** Fills the entire {@code 320x200} framebuffer with palette {@code colourIndex}. */
    public void clear(int colourIndex) {
        Arrays.fill(pixels, (byte) colourIndex);
    }

    /** Returns the unsigned palette index {@code 0..255} at {@code (x, y)}. */
    public int pixelAt(int x, int y) {
        if (x < 0 || x >= WIDTH || y < 0 || y >= HEIGHT) {
            throw new IndexOutOfBoundsException("Canvas coordinate (" + x + ", " + y + ") out of 320x200");
        }
        return pixels[(y * WIDTH) + x] & 0xFF;
    }

    /** Writes palette {@code colourIndex} at {@code (x, y)} when inside {@code 320x200}. */
    public void setPixel(int x, int y, int colourIndex) {
        if (x >= 0 && x < WIDTH && y >= 0 && y < HEIGHT) {
            pixels[(y * WIDTH) + x] = (byte) colourIndex;
        }
    }

    /** Fills a clipped rectangle {@code [x .. x+w-1] x [y .. y+h-1]} with palette {@code colourIndex}. */
    public void fillRect(int x, int y, int width, int height, int colourIndex) {
        if (width <= 0 || height <= 0) {
            return;
        }
        int x0 = Math.max(0, x);
        int y0 = Math.max(0, y);
        int x1 = Math.min(WIDTH, x + width);
        int y1 = Math.min(HEIGHT, y + height);
        byte val = (byte) colourIndex;
        for (int row = y0; row < y1; row++) {
            Arrays.fill(pixels, (row * WIDTH) + x0, (row * WIDTH) + x1, val);
        }
    }

    /** Draws a 1-pixel inclusive 0-based rectangle perimeter {@code (x1, y1)..(x2, y2)}. */
    public void drawRectOutlineZeroBased(int x1, int y1, int x2, int y2, int colourIndex) {
        int minX = Math.min(x1, x2);
        int maxX = Math.max(x1, x2);
        int minY = Math.min(y1, y2);
        int maxY = Math.max(y1, y2);
        drawHorizontalLine(minX, maxX, minY, colourIndex);
        drawHorizontalLine(minX, maxX, maxY, colourIndex);
        for (int y = minY; y <= maxY; y++) {
            setPixel(minX, y, colourIndex);
            setPixel(maxX, y, colourIndex);
        }
    }

    /** Draws a 1-pixel inclusive horizontal segment from {@code x1} to {@code x2} at row {@code y}. */
    public void drawHorizontalLine(int x1, int x2, int y, int colourIndex) {
        if (y < 0 || y >= HEIGHT) {
            return;
        }
        int minX = Math.max(0, Math.min(x1, x2));
        int maxX = Math.min(WIDTH - 1, Math.max(x1, x2));
        if (minX > maxX) {
            return;
        }
        Arrays.fill(pixels, (y * WIDTH) + minX, (y * WIDTH) + maxX + 1, (byte) colourIndex);
    }

    /** Opaquely copies a source rectangle from {@code pic} shifting every pixel index by {@code +indexOffset}. */
    public void blitOpaque(
            IndexedPicture pic, int srcX, int srcY, int width, int height, int dstX, int dstY, int indexOffset) {
        blitInternal(pic, srcX, srcY, width, height, dstX, dstY, indexOffset, -1);
    }

    /**
     * Copies a source rectangle from {@code pic} shifting every pixel index by {@code +indexOffset}, skipping any pixel
     * whose shifted value equals {@code transparentShiftedIndex}.
     */
    public void blitKeyed(
            IndexedPicture pic,
            int srcX,
            int srcY,
            int width,
            int height,
            int dstX,
            int dstY,
            int indexOffset,
            int transparentShiftedIndex) {
        blitInternal(pic, srcX, srcY, width, height, dstX, dstY, indexOffset, transparentShiftedIndex & 0xFF);
    }

    /** Blits a cropped {@code 39x24} {@link IndexedIcon} at toolbar slot {@code slotColumn} ({@code 0..5}). */
    public void blitToolbarIcon(IndexedIcon icon, int slotColumn) {
        Objects.requireNonNull(icon, "icon");
        if (slotColumn < 0 || slotColumn > 5) {
            throw new IllegalArgumentException("Toolbar slotColumn must be in 0..5: " + slotColumn);
        }
        int dstX = (slotColumn * 48) + 4;
        int dstY = 4;
        for (int row = 0; row < IndexedIcon.HEIGHT; row++) {
            int canvasRowBase = ((dstY + row) * WIDTH) + dstX;
            for (int col = 0; col < IndexedIcon.WIDTH; col++) {
                pixels[canvasRowBase + col] = (byte) icon.indexAt(col, row);
            }
        }
    }

    /**
     * Composites one of the 6 {@code 11x11} hardware-clipped mouse cursors ({@code 0..5}) from
     * {@code ICON/ICONMAIN.PIC} at {@code (mouseX, mouseY)}, converting shifted index {@code 2} to transparent.
     *
     * <p>Right ({@code 2}) and down ({@code 4}) edge-scroll arrows clamp their {@code 6}-pixel span inside the right
     * and bottom screen edges so all directional ink remains visible within {@code 320x200}.
     */
    public void blitCursor(IndexedPicture iconMain, int cursorId, int mouseX, int mouseY) {
        Objects.requireNonNull(iconMain, "iconMain");
        if (cursorId < 0 || cursorId > 5) {
            throw new IllegalArgumentException("cursorId must be in 0..5: " + cursorId);
        }
        if (mouseX >= WIDTH || mouseY >= HEIGHT || mouseX <= -CURSOR_CLIP_SIZE || mouseY <= -CURSOR_CLIP_SIZE) {
            return;
        }
        int drawX = cursorId == 2 ? Math.min(mouseX, WIDTH - SCROLL_ARROW_EXTENT) : mouseX;
        int drawY = cursorId == 4 ? Math.min(mouseY, HEIGHT - SCROLL_ARROW_EXTENT) : mouseY;
        int srcBaseX = 144 + (cursorId * 16);
        int srcBaseY = 1;
        for (int dy = 0; dy < CURSOR_CLIP_SIZE; dy++) {
            int py = drawY + dy;
            if (py < 0 || py >= HEIGHT) {
                continue;
            }
            int rowBase = py * WIDTH;
            for (int dx = 0; dx < CURSOR_CLIP_SIZE; dx++) {
                int px = drawX + dx;
                if (px < 0 || px >= WIDTH) {
                    continue;
                }
                int shifted = (iconMain.indexAt(srcBaseX + dx, srcBaseY + dy) + 2) & 0xFF;
                if (shifted != 2) {
                    pixels[rowBase + px] = (byte) shifted;
                }
            }
        }
    }

    /** Captures a rectangular region of raw palette indices from the canvas. */
    public byte[] snapshotRegion(int x, int y, int width, int height) {
        if (width < 1 || height < 1 || x < 0 || y < 0 || x + width > WIDTH || y + height > HEIGHT) {
            throw new IllegalArgumentException("Invalid snapshot region: " + x + "," + y + " " + width + "x" + height);
        }
        byte[] copy = new byte[width * height];
        for (int row = 0; row < height; row++) {
            System.arraycopy(pixels, ((y + row) * WIDTH) + x, copy, row * width, width);
        }
        return copy;
    }

    /** Restores a previously captured rectangular region of raw palette indices back onto the canvas. */
    public void restoreRegion(int x, int y, int width, int height, byte[] snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        if (snapshot.length != width * height || x < 0 || y < 0 || x + width > WIDTH || y + height > HEIGHT) {
            throw new IllegalArgumentException("Invalid snapshot restore geometry");
        }
        for (int row = 0; row < height; row++) {
            System.arraycopy(snapshot, row * width, pixels, ((y + row) * WIDTH) + x, width);
        }
    }

    /** Copies one full {@code 320}-pixel row from {@code srcRows} at {@code srcRow} into canvas row {@code dstRow}. */
    public void restoreRow(byte[] srcRows, int srcRow, int dstRow) {
        Objects.requireNonNull(srcRows, "srcRows");
        int srcOffset = srcRow * WIDTH;
        if (srcRow < 0 || srcOffset + WIDTH > srcRows.length || dstRow < 0 || dstRow >= HEIGHT) {
            throw new IndexOutOfBoundsException("Invalid row copy: srcRow=" + srcRow + " dstRow=" + dstRow);
        }
        System.arraycopy(srcRows, srcOffset, pixels, dstRow * WIDTH, WIDTH);
    }

    /** Copies all {@code 64,000} indexed framebuffer bytes into {@code dst} without allocating. */
    public void copyPixelsTo(byte[] dst) {
        Objects.requireNonNull(dst, "dst");
        if (dst.length != PIXEL_COUNT) {
            throw new IllegalArgumentException("Expected " + PIXEL_COUNT + " pixels, got " + dst.length);
        }
        System.arraycopy(pixels, 0, dst, 0, PIXEL_COUNT);
    }

    /**
     * Restores {@code rowCount} consecutive full rows from a {@code 64,000}-byte canvas snapshot at {@code startRow}.
     */
    public void restoreRows(byte[] srcFullCanvas, int startRow, int rowCount) {
        Objects.requireNonNull(srcFullCanvas, "srcFullCanvas");
        if (srcFullCanvas.length != PIXEL_COUNT) {
            throw new IllegalArgumentException("Expected " + PIXEL_COUNT + " pixels, got " + srcFullCanvas.length);
        }
        if (startRow < 0 || rowCount < 0 || startRow + rowCount > HEIGHT) {
            throw new IndexOutOfBoundsException("Invalid row range: startRow=" + startRow + " rowCount=" + rowCount);
        }
        if (rowCount == 0) {
            return;
        }
        int offset = startRow * WIDTH;
        System.arraycopy(srcFullCanvas, offset, pixels, offset, rowCount * WIDTH);
    }

    /** Returns a defensive copy of all {@code 64,000} indexed framebuffer bytes. */
    public byte[] pixelsCopy() {
        return pixels.clone();
    }

    /** Expands the entire {@code 320x200} indexed canvas through {@code dac} into top-to-bottom RGBA8888 bytes. */
    public void expandToRgba8888(VgaDac dac, byte[] dstRgba) {
        Objects.requireNonNull(dac, "dac");
        Objects.requireNonNull(dstRgba, "dstRgba");
        if (dstRgba.length != RGBA_BYTE_COUNT) {
            throw new IllegalArgumentException("Expected " + RGBA_BYTE_COUNT + " RGBA bytes, got " + dstRgba.length);
        }
        dac.expandAllRgb8(expandedPalette);
        for (int i = 0; i < PIXEL_COUNT; i++) {
            int slotBase = (pixels[i] & 0xFF) * 3;
            int out = i * 4;
            dstRgba[out] = expandedPalette[slotBase];
            dstRgba[out + 1] = expandedPalette[slotBase + 1];
            dstRgba[out + 2] = expandedPalette[slotBase + 2];
            dstRgba[out + 3] = (byte) 0xFF;
        }
    }

    private void blitInternal(
            IndexedPicture pic,
            int srcX,
            int srcY,
            int width,
            int height,
            int dstX,
            int dstY,
            int indexOffset,
            int transparentShiftedIndex) {
        Objects.requireNonNull(pic, "pic");
        if (width <= 0 || height <= 0) {
            return;
        }
        if (srcX < 0 || srcY < 0 || srcX + width > pic.width() || srcY + height > pic.height()) {
            throw new IllegalArgumentException("Source rect " + srcX + "," + srcY + " " + width + "x" + height
                    + " exceeds " + pic.width() + "x" + pic.height());
        }
        for (int row = 0; row < height; row++) {
            int py = dstY + row;
            if (py < 0 || py >= HEIGHT) {
                continue;
            }
            int dstRowBase = py * WIDTH;
            for (int col = 0; col < width; col++) {
                int px = dstX + col;
                if (px < 0 || px >= WIDTH) {
                    continue;
                }
                int shifted = (pic.indexAt(srcX + col, srcY + row) + indexOffset) & 0xFF;
                if (shifted != transparentShiftedIndex) {
                    pixels[dstRowBase + px] = (byte) shifted;
                }
            }
        }
    }
}
