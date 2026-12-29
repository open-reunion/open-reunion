package org.openreunion.desktop.scaling;

import java.util.Objects;
import org.openreunion.ui.geometry.SceneViewport;

/**
 * Pure-Java CPU reference evaluator mirroring exact {@code NEAREST} and {@code PIXEL_ART} (Sharp-Bilinear) UV sampling
 * for Tier 1 unit proofs and Tier 2 GPU readback verification.
 */
public final class ScalingReferenceEvaluator {
    /** Classification of one physical backbuffer pixel under Sharp-Bilinear evaluation. */
    public sealed interface PixelClass permits PixelClass.Outside, PixelClass.Interior, PixelClass.Seam {
        /** Pixel lies inside a black letterbox or pillarbox margin outside the scaled scene. */
        record Outside() implements PixelClass {}

        /** Pixel hits strictly inside canonical texel {@code (texelX, texelY)} without seam blending. */
        record Interior(int texelX, int texelY) implements PixelClass {}

        /** Pixel straddles the 1-px physical boundary between adjacent texels {@code (x0..x1, y0..y1)}. */
        record Seam(int x0, int y0, int x1, int y1) implements PixelClass {}
    }

    private ScalingReferenceEvaluator() {}

    /** Evaluates exact {@code NEAREST} / {@code INTEGER} RGBA8888 output across {@code fbW x fbH}. */
    public static byte[] evaluateNearest(
            byte[] sourceRgba, int texW, int texH, SceneViewport physicalVp, int fbW, int fbH) {
        validateInputs(sourceRgba, texW, texH, physicalVp, fbW, fbH);
        byte[] out = new byte[fbW * fbH * 4];
        float vx = (float) physicalVp.offsetX();
        float vy = (float) physicalVp.offsetY();
        float vw = (float) physicalVp.scaledWidth();
        float vh = (float) physicalVp.scaledHeight();
        float scale = (float) physicalVp.scale();

        for (int py = 0; py < fbH; py++) {
            float cyCentre = py + 0.5f;
            for (int px = 0; px < fbW; px++) {
                float cxCentre = px + 0.5f;
                int dstOff = ((py * fbW) + px) * 4;
                if (cxCentre < vx || cxCentre >= vx + vw || cyCentre < vy || cyCentre >= vy + vh) {
                    writeBlack(out, dstOff);
                    continue;
                }
                int cx = Math.clamp((int) Math.floor((cxCentre - vx) / scale), 0, texW - 1);
                int cy = Math.clamp((int) Math.floor((cyCentre - vy) / scale), 0, texH - 1);
                int srcOff = ((cy * texW) + cx) * 4;
                out[dstOff] = sourceRgba[srcOff];
                out[dstOff + 1] = sourceRgba[srcOff + 1];
                out[dstOff + 2] = sourceRgba[srcOff + 2];
                out[dstOff + 3] = (byte) 0xFF;
            }
        }
        return out;
    }

    /** Evaluates exact Sharp-Bilinear ({@code PIXEL_ART}) RGBA8888 output across {@code fbW x fbH}. */
    public static byte[] evaluatePixelArt(
            byte[] sourceRgba, int texW, int texH, SceneViewport physicalVp, int fbW, int fbH) {
        validateInputs(sourceRgba, texW, texH, physicalVp, fbW, fbH);
        byte[] out = new byte[fbW * fbH * 4];
        float vx = (float) physicalVp.offsetX();
        float vy = (float) physicalVp.offsetY();
        float vw = (float) physicalVp.scaledWidth();
        float vh = (float) physicalVp.scaledHeight();
        float scale = (float) physicalVp.scale();
        float maxScale = Math.max(scale, 1.0f);

        for (int py = 0; py < fbH; py++) {
            float centreY = py + 0.5f;
            for (int px = 0; px < fbW; px++) {
                float centreX = px + 0.5f;
                int dstOff = ((py * fbW) + px) * 4;
                if (centreX < vx || centreX >= vx + vw || centreY < vy || centreY >= vy + vh) {
                    writeBlack(out, dstOff);
                    continue;
                }
                float[] sample = computeSampleCoords(px, py, vx, vy, scale, maxScale, texW, texH);
                sampleBilinearRgba(sourceRgba, texW, texH, sample[0], sample[1], out, dstOff);
            }
        }
        return out;
    }

    /**
     * Classifies physical pixel {@code (px, py)} under {@code PIXEL_ART} as outside letterbox, strictly interior
     * (snap-exact to one canonical texel), or a 1-px seam straddling adjacent texels.
     */
    public static PixelClass classifyPixelArtPixel(int px, int py, SceneViewport physicalVp, int texW, int texH) {
        Objects.requireNonNull(physicalVp, "physicalVp");
        float vx = (float) physicalVp.offsetX();
        float vy = (float) physicalVp.offsetY();
        float vw = (float) physicalVp.scaledWidth();
        float vh = (float) physicalVp.scaledHeight();
        float scale = (float) physicalVp.scale();
        float maxScale = Math.max(scale, 1.0f);

        float centreX = px + 0.5f;
        float centreY = py + 0.5f;
        if (centreX < vx || centreX >= vx + vw || centreY < vy || centreY >= vy + vh) {
            return new PixelClass.Outside();
        }
        float[] sample = computeSampleCoords(px, py, vx, vy, scale, maxScale, texW, texH);
        float ux = sample[0] - 0.5f;
        float uy = sample[1] - 0.5f;
        int x0 = Math.clamp((int) Math.floor(ux), 0, texW - 1);
        int y0 = Math.clamp((int) Math.floor(uy), 0, texH - 1);
        int x1 = Math.min(x0 + 1, texW - 1);
        int y1 = Math.min(y0 + 1, texH - 1);
        float wx = ux - x0;
        float wy = uy - y0;

        boolean snapX = wx <= 1e-4f || wx >= 1.0f - 1e-4f || x0 == x1;
        boolean snapY = wy <= 1e-4f || wy >= 1.0f - 1e-4f || y0 == y1;
        if (snapX && snapY) {
            int exactX = wx >= 0.5f ? x1 : x0;
            int exactY = wy >= 0.5f ? y1 : y0;
            return new PixelClass.Interior(exactX, exactY);
        }
        return new PixelClass.Seam(x0, y0, x1, y1);
    }

    private static float[] computeSampleCoords(
            int px, int py, float vx, float vy, float scale, float maxScale, int texW, int texH) {
        float centreX = px + 0.5f;
        float centreY = py + 0.5f;
        float texelX = (centreX - vx) / scale;
        float texelY = (centreY - vy) / scale;
        float shiftedX = texelX - 0.5f;
        float shiftedY = texelY - 0.5f;
        float baseX = (float) Math.floor(shiftedX);
        float baseY = (float) Math.floor(shiftedY);
        float fracX = shiftedX - baseX;
        float fracY = shiftedY - baseY;
        float blendX = Math.clamp((fracX - 0.5f) * maxScale + 0.5f, 0.0f, 1.0f);
        float blendY = Math.clamp((fracY - 0.5f) * maxScale + 0.5f, 0.0f, 1.0f);
        return new float[] {
            Math.clamp(baseX + 0.5f + blendX, 0.5f, texW - 0.5f), Math.clamp(baseY + 0.5f + blendY, 0.5f, texH - 0.5f)
        };
    }

    private static void sampleBilinearRgba(
            byte[] sourceRgba, int texW, int texH, float sampleX, float sampleY, byte[] out, int dstOff) {
        float ux = sampleX - 0.5f;
        float uy = sampleY - 0.5f;
        int x0 = Math.clamp((int) Math.floor(ux), 0, texW - 1);
        int y0 = Math.clamp((int) Math.floor(uy), 0, texH - 1);
        int x1 = Math.min(x0 + 1, texW - 1);
        int y1 = Math.min(y0 + 1, texH - 1);
        float wx = ux - x0;
        float wy = uy - y0;

        int o00 = ((y0 * texW) + x0) * 4;
        int o10 = ((y0 * texW) + x1) * 4;
        int o01 = ((y1 * texW) + x0) * 4;
        int o11 = ((y1 * texW) + x1) * 4;

        for (int ch = 0; ch < 3; ch++) {
            float c00 = sourceRgba[o00 + ch] & 0xFF;
            float c10 = sourceRgba[o10 + ch] & 0xFF;
            float c01 = sourceRgba[o01 + ch] & 0xFF;
            float c11 = sourceRgba[o11 + ch] & 0xFF;
            float top = c00 + (c10 - c00) * wx;
            float bot = c01 + (c11 - c01) * wx;
            float val = top + (bot - top) * wy;
            out[dstOff + ch] = (byte) Math.clamp(Math.round(val), 0, 255);
        }
        out[dstOff + 3] = (byte) 0xFF;
    }

    private static void writeBlack(byte[] out, int dstOff) {
        out[dstOff] = 0;
        out[dstOff + 1] = 0;
        out[dstOff + 2] = 0;
        out[dstOff + 3] = (byte) 0xFF;
    }

    private static void validateInputs(
            byte[] sourceRgba, int texW, int texH, SceneViewport physicalVp, int fbW, int fbH) {
        Objects.requireNonNull(sourceRgba, "sourceRgba");
        Objects.requireNonNull(physicalVp, "physicalVp");
        if (texW < 1 || texH < 1 || fbW < 1 || fbH < 1) {
            throw new IllegalArgumentException("Texture and framebuffer dimensions must be positive");
        }
        if (sourceRgba.length < texW * texH * 4) {
            throw new IllegalArgumentException("sourceRgba buffer too small for " + texW + "x" + texH);
        }
    }
}
