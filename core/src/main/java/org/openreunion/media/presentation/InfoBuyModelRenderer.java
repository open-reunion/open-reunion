package org.openreunion.media.presentation;

import java.util.List;
import org.openreunion.media.presentation.VecPart.Face;
import org.openreunion.media.presentation.VecPart.Point;

/** Projects catalogue parts in painter order and lights their visible faces. All part and face numbers start at one. */
final class InfoBuyModelRenderer {
    private static final int[] SCALE = {
        51, 50, 50, 62, 70, 65, 60, 65, 71, 60, 65, 78, 70, 61, 63, 67, 70, 67, 60, 70, 60, 62, 65, 56, 67, 67, 59, 65,
        65, 53, 69, 67, 70, 55, 60
    };
    private final int product;
    private final int scale;
    private final Spin spin;
    private final double[][] axes = new double[3][3];
    private final double[] horizontal;
    private final double[] vertical;
    private final Layer[] layers;
    private final int[] order;
    private final int[] depths;
    private final int[] x;
    private final int[] y;

    private record Layer(VecPart part, Point pivot, int offset, List<Face> back, List<Face> front) {}

    private record Spin(int initialX, int initialY, int initialZ, int dx, int dy, int dz) {
        Spin(int dx, int dy, int dz) {
            this(0, 0, 300, dx, dy, dz);
        }

        void rotate(double[][] axes, int tick) {
            RotationMatrix3d.computeInto(axes, initialX + dx * tick, initialY + dy * tick, initialZ + dz * tick);
        }
    }

    InfoBuyModelRenderer(List<VecPart> parts, int product) {
        this.product = product;
        scale = SCALE[product - 1];
        spin = switch (product) {
            case 3, 6, 8, 9, 11, 18, 19, 20, 26, 35 -> new Spin(5, 3, 1);
            case 4 -> new Spin(0, 5, 3);
            case 14 -> new Spin(215, 45, 54, 2, 3, 5);
            case 15, 16 -> new Spin(3, 4, 2);
            case 23 -> new Spin(2, 3, 1);
            case 24 -> new Spin(0, 21, 32, 2, 3, 5);
            case 27 -> new Spin(2, 3, 4);
            default -> new Spin(5, 0, 0);
        };
        boolean swap = product == 4 || product == 27;
        horizontal = axes[swap ? 1 : 0];
        vertical = axes[swap ? 0 : 1];
        int count = product == 35 ? 1 : parts.size();
        layers = new Layer[count];
        depths = new int[count];
        order = new int[count];
        int largest = 0;
        for (int i = 0; i < count; i++) {
            layers[i] = prepareLayer(parts, i + 1);
            largest = Math.max(largest, parts.get(i).vertices.size());
        }
        x = new int[largest];
        y = new int[largest];
    }

    private Layer prepareLayer(List<VecPart> parts, int slot) {
        VecPart part = parts.get(slot - 1);
        int source = slot;
        if (product == 32 && parts.size() >= 7 && (slot == 6 || slot == 7)) {
            source = 13 - slot;
        }
        Point centre = pivot(source, parts.get(source - 1).centre);
        boolean twoSided = switch (product) {
            case 7 -> slot == 1;
            case 12 -> slot == 7;
            case 18 -> slot == 5;
            case 26 -> slot == 7 || slot == 9;
            case 27 -> slot == 4;
            default -> false;
        };
        if (!twoSided) {
            return new Layer(part, centre, depthOffset(source), List.of(), part.faces);
        }
        var back =
                part.faces.stream().filter(face -> !hidden(face.number, true)).toList();
        var front =
                part.faces.stream().filter(face -> !hidden(face.number, false)).toList();
        return new Layer(part, centre, depthOffset(source), back, front);
    }

    void draw(VecSpanRasteriser raster, int tick) {
        spin.rotate(axes, tick);
        if (layers.length == 1) {
            drawPart(raster, layers[0]);
            return;
        }
        for (int i = 0; i < layers.length; i++) {
            Layer layer = layers[i];
            order[i] = i;
            depths[i] = layer.pivot().project(axes[2], 64) + layer.offset();
        }
        // Reset to file order each frame. Swapping the farthest part also defines equal-depth ties.
        for (int i = 0; i < order.length; i++) {
            int farthest = i;
            for (int j = i + 1; j < order.length; j++) {
                if (depths[order[j]] > depths[order[farthest]]) {
                    farthest = j;
                }
            }
            int index = order[farthest];
            order[farthest] = order[i];
            order[i] = index;
            drawPart(raster, layers[index]);
        }
    }

    private void drawPart(VecSpanRasteriser raster, Layer layer) {
        var vertices = layer.part().vertices;
        for (int i = 0; i < vertices.size(); i++) {
            Point p = vertices.get(i);
            x[i] = 58 + p.project(horizontal, scale);
            y[i] = 57 + p.project(vertical, scale);
        }
        if (!layer.back().isEmpty()) {
            drawFaces(raster, layer.back(), true);
        }
        drawFaces(raster, layer.front(), false);
    }

    private void drawFaces(VecSpanRasteriser raster, List<Face> faces, boolean back) {
        for (int i = 0; i < faces.size(); i++) {
            Face face = faces.get(i);
            int z = face.normal.project(axes[2], 64);
            if ((z < 0) != back) {
                continue;
            }
            int nx = face.normal.project(horizontal, 64);
            int light = back ? nx - z : z - nx;
            int shade = 0xC0 + Math.clamp((light + 24) * 4 / 5, 0, 46);
            raster.fill(face, x, y, shade);
        }
    }

    private boolean hidden(int face, boolean back) {
        return switch (product) {
            case 7 -> face == 19 || face == 36 || face == 64 || face == 71 || (back && face == 40);
            case 12 -> face == 27;
            case 18 -> face == 11 || face == 13 || face == 15 || face == 17 || face == 18;
            default -> false;
        };
    }

    private int depthOffset(int slot) {
        return switch (product) {
            case 1, 29 -> slot == 1 ? 1000 : 0;
            case 13 -> slot == 2 || slot == 4 || (slot >= 9 && slot <= 12) ? 100 : 0;
            case 17 ->
                switch (slot) {
                    case 1 -> 1000;
                    case 3 -> -1000;
                    default -> 0;
                };
            case 21 -> slot == 3 ? 1 : 0;
            case 27 -> slot == 2 ? -2 : 0;
            case 32 ->
                switch (slot) {
                    case 3 -> 6;
                    case 5 -> -4;
                    case 7 -> -3;
                    case 8, 9, 10, 11 -> 1000;
                    default -> 0;
                };
            default -> 0;
        };
    }

    // Overlapping components use authored sorting pivots independent of their visible geometry.
    private Point pivot(int slot, Point centre) {
        int x = centre.x(), y = centre.y(), z = centre.z();
        return switch (product) {
            case 6 ->
                new Point(
                        3
                                * switch (slot) {
                                    case 3 -> -4;
                                    case 4 -> 4;
                                    default -> x;
                                },
                        0,
                        slot == 2 ? 42 : 3 * z);
            case 9 ->
                switch (slot) {
                    case 2 -> new Point(x, 1, z);
                    case 3 -> new Point(x, -120, z);
                    case 4, 5 -> new Point(x, 120, 0);
                    default -> centre;
                };
            case 11 -> new Point(x, slot == 2 ? y + 11 : y, z);
            case 12 -> new Point(x, y, slot == 7 ? z + 10 : z);
            case 14 ->
                new Point(
                        switch (slot) {
                            case 2, 4, 5, 6 -> -4;
                            case 3, 12, 13, 14 -> 4;
                            default -> 0;
                        },
                        switch (slot) {
                            case 2, 3 -> -100;
                            case 5, 9, 13 -> 40;
                            case 7, 11 -> -5;
                            default -> 0;
                        },
                        switch (slot) {
                            case 4, 7, 8, 12 -> 20;
                            case 6, 10, 11, 14 -> -20;
                            default -> 0;
                        });
            case 15 ->
                new Point(
                        switch (slot) {
                            case 3 -> -8;
                            case 4 -> 8;
                            default -> x;
                        },
                        slot == 1 ? 100 : -100,
                        0);
            case 16, 26 -> new Point(x, 0, 0);
            case 19 ->
                new Point(
                        slot <= 5 ? 0 : x,
                        switch (slot) {
                            case 1 -> 0;
                            case 2 -> 2;
                            case 3, 4, 5 -> (2 - slot) * 10;
                            case 6, 7 -> 3;
                            default -> y;
                        },
                        slot >= 2 && slot <= 5 ? -50 : 0);
            case 21 ->
                new Point(
                        slot > 2 ? 0 : x,
                        switch (slot) {
                            case 5 -> -5;
                            case 6 -> -10;
                            default -> 0;
                        },
                        0);
            case 23 ->
                switch (slot) {
                    case 2 -> new Point(-5, -9, -7);
                    case 3 -> new Point(-110, 0, 0);
                    case 4 -> new Point(-108, 5, 0);
                    case 5 -> new Point(108, 5, 0);
                    case 6 -> new Point(110, 0, 0);
                    case 7 -> new Point(0, 0, 120);
                    default -> new Point(0, 0, 0);
                };
            case 24 -> {
                if (slot <= 8) {
                    yield new Point(adjustAxis(x) + Integer.signum(x) * 100, adjustAxis(y), z);
                }
                yield new Point(
                        switch (slot) {
                            case 10 -> -120;
                            case 11 -> 120;
                            default -> x;
                        },
                        y,
                        z);
            }
            case 25 -> new Point(x, y, 0);
            case 32 ->
                new Point(
                        switch (slot) {
                            case 1 -> -5;
                            case 2 -> 5;
                            default -> 0;
                        },
                        slot <= 4 ? 0 : y,
                        slot == 3 || (slot >= 5 && slot <= 7) ? -25 : 0);
            default -> centre;
        };
    }

    private static int adjustAxis(int value) {
        return switch (Math.abs(value)) {
            case 33 -> Integer.signum(value) * 5;
            case 67 -> Integer.signum(value) * 20;
            default -> value;
        };
    }
}
