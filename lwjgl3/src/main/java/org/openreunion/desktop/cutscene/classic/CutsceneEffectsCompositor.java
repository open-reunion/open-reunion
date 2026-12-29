package org.openreunion.desktop.cutscene.classic;

import java.util.Arrays;
import java.util.List;
import org.openreunion.desktop.cutscene.CutsceneArtworkOverride;
import org.openreunion.desktop.cutscene.PaletteSpan;
import org.openreunion.desktop.cutscene.TimelineEvent.ShowMode12Slide;
import org.openreunion.media.asset.PictureAsset;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.Mode12Canvas;
import org.openreunion.media.presentation.VgaDac;

/**
 * Owns Mode 13h and Mode 12h pixel staging buffers and performs strip composition, vertical scrolling, parallax flyby,
 * animation frame blitting, and offset-driven screen shake.
 */
final class CutsceneEffectsCompositor {
    static final int MODE12_STRIP_HEIGHT = 100;

    private final Mode12Canvas mode12Canvas = new Mode12Canvas();
    private final byte[] picBuffer = new byte[IndexedCanvas.PIXEL_COUNT];

    void resetBuffers() {
        mode12Canvas.clear();
        Arrays.fill(picBuffer, (byte) 0);
    }

    void clearMode12Canvas() {
        mode12Canvas.clear();
    }

    Mode12Canvas mode12Canvas() {
        return mode12Canvas;
    }

    void loadPicIntoBuffer(IndexedPicture picture) {
        byte[] src = picture.visibleIndices();
        int copyLen = Math.min(src.length, IndexedCanvas.PIXEL_COUNT);
        System.arraycopy(src, 0, picBuffer, 0, copyLen);
        if (copyLen < IndexedCanvas.PIXEL_COUNT) {
            Arrays.fill(picBuffer, copyLen, IndexedCanvas.PIXEL_COUNT, (byte) 0);
        }
    }

    byte[] snapshotPicBuffer() {
        return picBuffer.clone();
    }

    byte[] snapshotStarsForFlyby() {
        return picBuffer.clone();
    }

    void showPicBufferOnCanvas(IndexedCanvas canvas) {
        canvas.restoreRegion(0, 0, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, picBuffer);
    }

    void commitScrollResult(byte[] nextPixels, IndexedCanvas canvas) {
        System.arraycopy(nextPixels, 0, picBuffer, 0, IndexedCanvas.PIXEL_COUNT);
        canvas.restoreRegion(0, 0, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, picBuffer);
    }

    void renderScrollFrame(byte[] oldPixels, byte[] nextPixels, int topLine, IndexedCanvas canvas) {
        int split = topLine * IndexedCanvas.WIDTH;
        int topBytes = IndexedCanvas.PIXEL_COUNT - split;
        byte[] composed = new byte[IndexedCanvas.PIXEL_COUNT];
        System.arraycopy(nextPixels, split, composed, 0, topBytes);
        if (split > 0) {
            System.arraycopy(oldPixels, 0, composed, topBytes, split);
        }
        canvas.restoreRegion(0, 0, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, composed);
    }

    void loadMode12Strips(
            CutsceneAssetSource assets, CutscenePaletteEngine palettes, VgaDac dac, ShowMode12Slide slide) {
        mode12Canvas.clear();
        palettes.setCurrentAndDacBlack(dac, PaletteSpan.ALL);
        palettes.clearTarget();
        List<PictureAsset> stripAssets = slide.stripAssets();
        for (int stripIndex = 0; stripIndex < stripAssets.size(); stripIndex++) {
            IndexedPicture strip = assets.readIndexedPicture(stripAssets.get(stripIndex));
            int dstY = stripIndex * MODE12_STRIP_HEIGHT;
            int maxRows = Math.min(MODE12_STRIP_HEIGHT, Mode12Canvas.HEIGHT - dstY);
            int rows = Math.min(maxRows, strip.height());
            if (rows > 0) {
                mode12Canvas.blitStrip(dstY, rows, strip);
            }
            palettes.mapMode12StripPalette(strip.rawPaletteBytes());
        }
    }

    void renderFlybyFrame(
            byte[] starsPixels,
            byte[] planetPixels,
            byte[] shipPixels,
            byte[] compose,
            int stepIndex,
            IndexedCanvas canvas) {
        int starScrollX = ((stepIndex * 2) % IndexedCanvas.WIDTH) + 1;
        int planetWidth = Math.min(IndexedCanvas.WIDTH, Math.max((((stepIndex * 2) - 80) * 5) / 4, 0));
        int shipWidth = Math.min(IndexedCanvas.WIDTH, Math.max(((stepIndex * 2) - 176) * 2, 0));
        for (int y = 0; y < IndexedCanvas.HEIGHT; y++) {
            int rowBase = y * IndexedCanvas.WIDTH;
            System.arraycopy(starsPixels, rowBase + IndexedCanvas.WIDTH - starScrollX, compose, rowBase, starScrollX);
            System.arraycopy(starsPixels, rowBase, compose, rowBase + starScrollX, IndexedCanvas.WIDTH - starScrollX);
        }
        if (planetWidth > 0) {
            blitKeyedRightEdgeStrip(compose, planetPixels, planetWidth);
        }
        if (shipWidth > 0) {
            blitKeyedRightEdgeStrip(compose, shipPixels, shipWidth);
        }
        canvas.restoreRegion(0, 0, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, compose);
    }

    void blitAnimFrame(IndexedPicture frame, IndexedCanvas canvas) {
        byte[] pixels = frame.visibleIndices();
        if (pixels.length == IndexedCanvas.PIXEL_COUNT) {
            canvas.restoreRegion(0, 0, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, pixels);
        } else {
            canvas.clear(0);
            canvas.blitOpaque(frame, 0, 0, frame.width(), frame.height(), 0, 0, 0);
        }
    }

    void applyShakeOffset(int amplitude, int offsetX, int offsetY, IndexedCanvas canvas) {
        if (amplitude <= 0 || amplitude >= IndexedCanvas.HEIGHT) {
            return;
        }
        int dx = Math.clamp(offsetX, 0, amplitude - 1);
        int dy = Math.clamp(offsetY, 0, amplitude - 1);
        int dstOrigin = amplitude / 2;
        byte[] screen = canvas.pixelsCopy();
        int copyW = IndexedCanvas.WIDTH - amplitude;
        int copyH = IndexedCanvas.HEIGHT - amplitude;
        for (int y = 0; y < copyH; y++) {
            int srcOffset = ((y + dy) * IndexedCanvas.WIDTH) + dx;
            int dstOffset = ((y + dstOrigin) * IndexedCanvas.WIDTH) + dstOrigin;
            System.arraycopy(picBuffer, srcOffset, screen, dstOffset, copyW);
        }
        canvas.restoreRegion(0, 0, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, screen);
    }

    boolean applyMode12Override(CutsceneArtworkOverride override, byte[] targetSixBitPalette) {
        if (override == null
                || targetSixBitPalette == null
                || override.width() != Mode12Canvas.WIDTH
                || override.height() != Mode12Canvas.HEIGHT
                || targetSixBitPalette.length != IndexedPicture.PALETTE_BYTES) {
            return false;
        }
        int[] paletteR = new int[16];
        int[] paletteG = new int[16];
        int[] paletteB = new int[16];
        for (int colour = 0; colour < 16; colour++) {
            int slot = Mode12Canvas.mappedDacSlot(colour);
            int base = slot * 3;
            paletteR[colour] = expandSixBitToRgb8(targetSixBitPalette[base]);
            paletteG[colour] = expandSixBitToRgb8(targetSixBitPalette[base + 1]);
            paletteB[colour] = expandSixBitToRgb8(targetSixBitPalette[base + 2]);
        }
        byte[] rgba = override.rgba8888();
        byte[] composed = new byte[Mode12Canvas.PIXEL_COUNT];
        for (int y = 0; y < Mode12Canvas.HEIGHT; y++) {
            int rowBase = y * Mode12Canvas.WIDTH;
            for (int x = 0; x < Mode12Canvas.WIDTH; x++) {
                int pixelIndex = rowBase + x;
                int offset = pixelIndex * 4;
                int alpha = rgba[offset + 3] & 0xFF;
                if (alpha < 128) {
                    composed[pixelIndex] = (byte) mode12Canvas.pixelAt(x, y);
                } else {
                    composed[pixelIndex] = (byte) nearestPaletteIndex(
                            rgba[offset] & 0xFF,
                            rgba[offset + 1] & 0xFF,
                            rgba[offset + 2] & 0xFF,
                            paletteR,
                            paletteG,
                            paletteB);
                }
            }
        }
        mode12Canvas.blitStrip(
                0,
                Mode12Canvas.HEIGHT,
                new IndexedPicture(
                        Mode12Canvas.WIDTH,
                        Mode12Canvas.HEIGHT,
                        composed,
                        new byte[IndexedPicture.PALETTE_BYTES],
                        "override"));
        return true;
    }

    boolean applyMode13Override(CutsceneArtworkOverride override, byte[] targetSixBitPalette) {
        return applyMode13OverrideToBuffer(picBuffer, override, targetSixBitPalette);
    }

    boolean applyMode13OverrideToBuffer(
            byte[] dstPixels, CutsceneArtworkOverride override, byte[] targetSixBitPalette) {
        if (override == null
                || dstPixels == null
                || targetSixBitPalette == null
                || override.width() != IndexedCanvas.WIDTH
                || override.height() != IndexedCanvas.HEIGHT
                || dstPixels.length != IndexedCanvas.PIXEL_COUNT
                || targetSixBitPalette.length != IndexedPicture.PALETTE_BYTES) {
            return false;
        }
        int[] paletteR = new int[VgaDac.ENTRY_COUNT];
        int[] paletteG = new int[VgaDac.ENTRY_COUNT];
        int[] paletteB = new int[VgaDac.ENTRY_COUNT];
        for (int colour = 0; colour < VgaDac.ENTRY_COUNT; colour++) {
            int base = colour * 3;
            paletteR[colour] = expandSixBitToRgb8(targetSixBitPalette[base]);
            paletteG[colour] = expandSixBitToRgb8(targetSixBitPalette[base + 1]);
            paletteB[colour] = expandSixBitToRgb8(targetSixBitPalette[base + 2]);
        }
        byte[] rgba = override.rgba8888();
        for (int i = 0; i < IndexedCanvas.PIXEL_COUNT; i++) {
            int offset = i * 4;
            if ((rgba[offset + 3] & 0xFF) >= 128) {
                dstPixels[i] = (byte) nearestPaletteIndex(
                        rgba[offset] & 0xFF,
                        rgba[offset + 1] & 0xFF,
                        rgba[offset + 2] & 0xFF,
                        paletteR,
                        paletteG,
                        paletteB);
            }
        }
        return true;
    }

    private static int expandSixBitToRgb8(byte sixBitChannel) {
        int q = sixBitChannel & 0x3F;
        return (q << 2) | (q >>> 4);
    }

    private static int nearestPaletteIndex(int r, int g, int b, int[] paletteR, int[] paletteG, int[] paletteB) {
        int bestIndex = 0;
        int bestDistance = Integer.MAX_VALUE;
        for (int i = 0; i < paletteR.length; i++) {
            int dr = r - paletteR[i];
            int dg = g - paletteG[i];
            int db = b - paletteB[i];
            int distance = (dr * dr) + (dg * dg) + (db * db);
            if (distance < bestDistance) {
                bestDistance = distance;
                bestIndex = i;
                if (distance == 0) {
                    break;
                }
            }
        }
        return bestIndex;
    }

    private static void blitKeyedRightEdgeStrip(byte[] dst, byte[] src, int copyWidth) {
        int srcStartX = IndexedCanvas.WIDTH - copyWidth;
        for (int y = 0; y < IndexedCanvas.HEIGHT; y++) {
            int rowBase = y * IndexedCanvas.WIDTH;
            for (int col = 0; col < copyWidth; col++) {
                byte px = src[rowBase + srcStartX + col];
                if (px != 0) {
                    dst[rowBase + col] = px;
                }
            }
        }
    }
}
