package org.openreunion.media.presentation;

import java.util.Objects;
import org.openreunion.media.format.vec.VecModel;
import org.openreunion.media.format.vec.VecRecord;

/**
 * Wireframe projector for {@link PreparedVecModel} sub-meshes rendered into integer {@code 320x200}
 * {@link IndexedCanvas} viewports with exact 2D Cohen-Sutherland bounds clipping.
 */
public final class VecViewportRenderer {
    public static final int INFO_BUY_VIEWPORT_X = 6;
    public static final int INFO_BUY_VIEWPORT_Y = 55;
    public static final int INFO_BUY_VIEWPORT_W = 114;
    public static final int INFO_BUY_VIEWPORT_H = 115;

    public static final int COMMAND_ROOM_HOLO_X = 125;
    public static final int COMMAND_ROOM_HOLO_Y = 49;
    public static final int COMMAND_ROOM_HOLO_W = 78;
    public static final int COMMAND_ROOM_HOLO_H = 65;
    public static final int HOLOGRAM_WIREFRAME_SCALE = 30;
    public static final int HOLOGRAM_INITIAL_ANGLE_Z = 300;
    public static final int HOLOGRAM_SPIN_DELTA_X = 5;
    public static final int HOLOGRAM_ANGLE_PERIOD = 1080;
    public static final int HOLOGRAM_CENTRE_OFFSET_X = 38;
    public static final int HOLOGRAM_CENTRE_OFFSET_Y = 39;
    public static final int HOLOGRAM_WIREFRAME_COLOUR = 0x41;

    private static final double CAMERA_DISTANCE = 3200.0;
    private static final double MODEL_SPAN = 1024.0;
    private static final ThreadLocal<double[][]> HOLOGRAM_ROTATION_BUFFER =
            ThreadLocal.withInitial(() -> new double[3][3]);

    private static final int OUT_INSIDE = 0;
    private static final int OUT_LEFT = 1;
    private static final int OUT_RIGHT = 2;
    private static final int OUT_BOTTOM = 4;
    private static final int OUT_TOP = 8;

    private VecViewportRenderer() {}

    /**
     * Clears {@code (dstX, dstY, width, height)} with {@code bgColourIndex} and renders all wireframe sub-meshes of
     * {@code model} rotated by {@code yawRadians} and {@code pitchRadians}.
     */
    public static void renderWireframe(
            IndexedCanvas canvas,
            PreparedVecModel model,
            int dstX,
            int dstY,
            int width,
            int height,
            double yawRadians,
            double pitchRadians,
            int bgColourIndex,
            int nearColourIndex,
            int midColourIndex,
            int farColourIndex) {
        Objects.requireNonNull(canvas, "canvas");
        Objects.requireNonNull(model, "model");
        renderWireframeInternal(
                canvas,
                model.model(),
                dstX,
                dstY,
                width,
                height,
                yawRadians,
                pitchRadians,
                bgColourIndex,
                nearColourIndex,
                midColourIndex,
                farColourIndex);
    }

    /**
     * Renders all wireframe sub-meshes of {@code model} into the Command Room hologram panel without clearing its
     * underlying frame, using integer 1/3-degree angles modulo {@value #HOLOGRAM_ANGLE_PERIOD}.
     */
    public static void renderHologramWireframe(
            IndexedCanvas canvas,
            PreparedVecModel model,
            int angleXThirdDeg,
            int angleYThirdDeg,
            int angleZThirdDeg,
            int lineColourIndex) {
        Objects.requireNonNull(canvas, "canvas");
        Objects.requireNonNull(model, "model");
        double[][] rotationMatrix = HOLOGRAM_ROTATION_BUFFER.get();
        RotationMatrix3d.computeInto(rotationMatrix, angleXThirdDeg, angleYThirdDeg, angleZThirdDeg);

        int minClipX = COMMAND_ROOM_HOLO_X;
        int minClipY = COMMAND_ROOM_HOLO_Y;
        int maxClipX = COMMAND_ROOM_HOLO_X + COMMAND_ROOM_HOLO_W - 1;
        int maxClipY = COMMAND_ROOM_HOLO_Y + COMMAND_ROOM_HOLO_H - 1;
        int originX = COMMAND_ROOM_HOLO_X + HOLOGRAM_CENTRE_OFFSET_X;
        int originY = COMMAND_ROOM_HOLO_Y + HOLOGRAM_CENTRE_OFFSET_Y;
        double vertexScale = HOLOGRAM_WIREFRAME_SCALE * RotationMatrix3d.PROJECTION_UNIT_SCALE;

        for (VecRecord record : model.model().records()) {
            int nVerts = record.vertexCount();
            double[] projX = new double[nVerts];
            double[] projY = new double[nVerts];
            for (int v = 0; v < nVerts; v++) {
                byte sx = (byte) (record.vertexX(v) / 10);
                byte sy = (byte) (record.vertexY(v) / 10);
                byte sz = (byte) (record.vertexZ(v) / 10);
                double x = (sx * rotationMatrix[0][0]) + (sy * rotationMatrix[0][1]) + (sz * rotationMatrix[0][2]);
                double y = (sx * rotationMatrix[1][0]) + (sy * rotationMatrix[1][1]) + (sz * rotationMatrix[1][2]);
                projX[v] = originX + (x * vertexScale);
                projY[v] = originY + (y * vertexScale);
            }
            int nEdges = record.edgeCount();
            for (int e = 0; e < nEdges; e++) {
                int a = record.edgeFrom(e) - 1;
                int b = record.edgeTo(e) - 1;
                drawClippedSegment(
                        canvas,
                        projX[a],
                        projY[a],
                        projX[b],
                        projY[b],
                        minClipX,
                        minClipY,
                        maxClipX,
                        maxClipY,
                        lineColourIndex);
            }
        }
    }

    static void renderWireframeInternal(
            IndexedCanvas canvas,
            VecModel model,
            int dstX,
            int dstY,
            int width,
            int height,
            double yawRadians,
            double pitchRadians,
            int bgColourIndex,
            int nearColourIndex,
            int midColourIndex,
            int farColourIndex) {
        if (width <= 0 || height <= 0) {
            return;
        }
        int minClipX = Math.max(0, dstX);
        int minClipY = Math.max(0, dstY);
        int maxClipX = Math.min(IndexedCanvas.WIDTH - 1, dstX + width - 1);
        int maxClipY = Math.min(IndexedCanvas.HEIGHT - 1, dstY + height - 1);
        if (minClipX > maxClipX || minClipY > maxClipY) {
            return;
        }

        canvas.fillRect(minClipX, minClipY, (maxClipX - minClipX) + 1, (maxClipY - minClipY) + 1, bgColourIndex);

        double cosYaw = Math.cos(yawRadians);
        double sinYaw = Math.sin(yawRadians);
        double cosPitch = Math.cos(pitchRadians);
        double sinPitch = Math.sin(pitchRadians);
        double cx = dstX + (width * 0.5);
        double cy = dstY + (height * 0.5);
        double focalScale = (Math.min(width, height) * 0.38 * CAMERA_DISTANCE) / MODEL_SPAN;

        for (VecRecord record : model.records()) {
            int nVerts = record.vertexCount();
            double[] projX = new double[nVerts];
            double[] projY = new double[nVerts];
            double[] rotatedZ = new double[nVerts];
            for (int v = 0; v < nVerts; v++) {
                double x = record.vertexX(v);
                double y = record.vertexY(v);
                double z = record.vertexZ(v);

                double x1 = (x * cosYaw) - (z * sinYaw);
                double z1 = (x * sinYaw) + (z * cosYaw);
                double y2 = (y * cosPitch) - (z1 * sinPitch);
                double z2 = (y * sinPitch) + (z1 * cosPitch);

                double denom = Math.max(400.0, CAMERA_DISTANCE + z2);
                projX[v] = cx + ((x1 * focalScale) / denom);
                projY[v] = cy - ((y2 * focalScale) / denom);
                rotatedZ[v] = z2;
            }

            int nEdges = record.edgeCount();
            for (int e = 0; e < nEdges; e++) {
                int a = record.edgeFrom(e) - 1;
                int b = record.edgeTo(e) - 1;
                double avgZ = 0.5 * (rotatedZ[a] + rotatedZ[b]);
                int ink;
                if (avgZ < -260.0) {
                    ink = nearColourIndex;
                } else if (avgZ < 260.0) {
                    ink = midColourIndex;
                } else {
                    ink = farColourIndex;
                }
                drawClippedSegment(
                        canvas, projX[a], projY[a], projX[b], projY[b], minClipX, minClipY, maxClipX, maxClipY, ink);
            }
        }
    }

    /**
     * Clips segment against {@code [minX..maxX] x [minY..maxY]} via Cohen-Sutherland before Bresenham rasterisation.
     */
    static void drawClippedSegment(
            IndexedCanvas canvas,
            double x0,
            double y0,
            double x1,
            double y1,
            int minX,
            int minY,
            int maxX,
            int maxY,
            int colourIndex) {
        if (!Double.isFinite(x0) || !Double.isFinite(y0) || !Double.isFinite(x1) || !Double.isFinite(y1)) {
            return;
        }
        double fx0 = x0;
        double fy0 = y0;
        double fx1 = x1;
        double fy1 = y1;
        int code0 = outCode(fx0, fy0, minX, minY, maxX, maxY);
        int code1 = outCode(fx1, fy1, minX, minY, maxX, maxY);

        for (int iter = 0; iter < 8; iter++) {
            if ((code0 | code1) == OUT_INSIDE) {
                int ix0 = Math.clamp((int) Math.round(fx0), minX, maxX);
                int iy0 = Math.clamp((int) Math.round(fy0), minY, maxY);
                int ix1 = Math.clamp((int) Math.round(fx1), minX, maxX);
                int iy1 = Math.clamp((int) Math.round(fy1), minY, maxY);
                rasteriseLine(canvas, ix0, iy0, ix1, iy1, colourIndex);
                return;
            }
            if ((code0 & code1) != 0) {
                return;
            }
            int codeOut = code0 != OUT_INSIDE ? code0 : code1;
            double nx;
            double ny;
            double dx = fx1 - fx0;
            double dy = fy1 - fy0;
            if ((codeOut & OUT_TOP) != 0) {
                nx = dy == 0.0 ? fx0 : fx0 + ((dx * (maxY - fy0)) / dy);
                ny = maxY;
            } else if ((codeOut & OUT_BOTTOM) != 0) {
                nx = dy == 0.0 ? fx0 : fx0 + ((dx * (minY - fy0)) / dy);
                ny = minY;
            } else if ((codeOut & OUT_RIGHT) != 0) {
                ny = dx == 0.0 ? fy0 : fy0 + ((dy * (maxX - fx0)) / dx);
                nx = maxX;
            } else {
                ny = dx == 0.0 ? fy0 : fy0 + ((dy * (minX - fx0)) / dx);
                nx = minX;
            }
            if (codeOut == code0) {
                fx0 = nx;
                fy0 = ny;
                code0 = outCode(fx0, fy0, minX, minY, maxX, maxY);
            } else {
                fx1 = nx;
                fy1 = ny;
                code1 = outCode(fx1, fy1, minX, minY, maxX, maxY);
            }
        }
    }

    private static int outCode(double x, double y, int minX, int minY, int maxX, int maxY) {
        int code = OUT_INSIDE;
        if (x < minX) {
            code |= OUT_LEFT;
        } else if (x > maxX) {
            code |= OUT_RIGHT;
        }
        if (y < minY) {
            code |= OUT_BOTTOM;
        } else if (y > maxY) {
            code |= OUT_TOP;
        }
        return code;
    }

    private static void rasteriseLine(IndexedCanvas canvas, int x0, int y0, int x1, int y1, int colourIndex) {
        int dx = Math.abs(x1 - x0);
        int dy = Math.abs(y1 - y0);
        int sx = x0 < x1 ? 1 : -1;
        int sy = y0 < y1 ? 1 : -1;
        int err = dx - dy;
        int cx = x0;
        int cy = y0;
        while (true) {
            canvas.setPixel(cx, cy, colourIndex);
            if (cx == x1 && cy == y1) {
                break;
            }
            int e2 = 2 * err;
            if (e2 > -dy) {
                err -= dy;
                cx += sx;
            }
            if (e2 < dx) {
                err += dx;
                cy += sy;
            }
        }
    }
}
