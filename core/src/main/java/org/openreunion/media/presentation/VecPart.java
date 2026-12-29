package org.openreunion.media.presentation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.openreunion.media.format.vec.VecRecord;

/** One component of a solid model, prepared once in model coordinates. */
final class VecPart {
    record Point(int x, int y, int z) {
        int project(double[] axis, int scale) {
            double scaled = (((byte) x * axis[0]) + ((byte) y * axis[1]) + ((byte) z * axis[2]))
                    * scale
                    * RotationMatrix3d.PROJECTION_UNIT_SCALE;
            long magnitude = Math.round(Math.abs(scaled));
            return (int) (scaled < 0.0 ? -magnitude : magnitude);
        }

        private Point minus(Point p) {
            return new Point(x - p.x, y - p.y, z - p.z);
        }

        private Point cross(Point p) {
            return new Point(y * p.z - z * p.y, z * p.x - x * p.z, x * p.y - y * p.x);
        }

        private long dot(Point p) {
            return (long) x * p.x + (long) y * p.y + (long) z * p.z;
        }

        private Point dividedBy(double divisor) {
            return new Point(nearest(x / divisor), nearest(y / divisor), nearest(z / divisor));
        }

        private static int nearest(double value) {
            return (int) Math.copySign(Math.round(Math.abs(value)), value);
        }
    }

    static final class Face {
        final int number;
        final Point normal;
        private final int[] indices;

        private Face(int number, int[] vertices, int count, Point normal) {
            this.number = number;
            this.normal = normal;
            indices = Arrays.copyOf(vertices, count);
        }

        int size() {
            return indices.length;
        }

        int vertexIndex(int corner) {
            return indices[corner];
        }
    }

    final Point centre;
    final List<Point> vertices;
    final List<Face> faces;

    VecPart(VecRecord record) {
        var points = new ArrayList<Point>();
        int x = 0, y = 0, z = 0;
        for (int i = 0; i < record.vertexCount(); i++) {
            var p = new Point(record.vertexX(i) / 10, record.vertexY(i) / 10, record.vertexZ(i) / 10);
            points.add(p);
            x += p.x;
            y += p.y;
            z += p.z;
        }
        vertices = List.copyOf(points);
        Point total = new Point(x, y, z);
        centre = total.dividedBy(vertices.size());
        var polygons = new ArrayList<Face>();
        int[] indices = new int[VecRecord.OPAQUE_ROW_BYTES - 1];
        byte[] rows = record.opaqueRows();
        for (int i = 0; i < record.opaqueRowCount(); i++) {
            int count = 0;
            // The twentieth byte is never a vertex, even on rows without a terminator.
            for (int j = 0; j < VecRecord.OPAQUE_ROW_BYTES - 1; j++) {
                int index = Byte.toUnsignedInt(rows[i * VecRecord.OPAQUE_ROW_BYTES + j]);
                if (index == 255) {
                    break;
                }
                if (index < 1 || index > vertices.size()) {
                    throw new IllegalArgumentException("Invalid polygon vertex");
                }
                indices[count++] = index - 1;
            }
            if (count < 3) {
                throw new IllegalArgumentException("Incomplete polygon");
            }
            polygons.add(new Face(i + 1, indices, count, normal(indices, total)));
        }
        faces = List.copyOf(polygons);
    }

    private Point normal(int[] indices, Point total) {
        Point origin = vertices.get(indices[0]);
        Point a = vertices.get(indices[1]).minus(origin);
        Point b = vertices.get(indices[2]).minus(origin);
        Point n = a.cross(b);
        // Orient towards the unrounded centroid. Drawing-order corrections apply only to sorting.
        boolean flip = n.dot(total) < n.dot(origin) * vertices.size();
        double length = Math.sqrt(n.dot(n));
        return length == 0 ? n : n.dividedBy(length / (flip ? -50 : 50));
    }
}
