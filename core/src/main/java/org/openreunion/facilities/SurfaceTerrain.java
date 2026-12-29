package org.openreunion.facilities;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.openreunion.definitions.facilities.Footprint;
import org.openreunion.definitions.universe.TerrainPolicy;

/** Terrain tile grid and rectangular footprint admission helpers for one celestial body surface. */
public final class SurfaceTerrain {
    public static final int UNPLACED_COORD = 255;

    /** Positioned rectangular footprint belonging to an existing facility installation on the same body. */
    public record OccupiedFootprint(int column, int row, Footprint footprint) {
        public OccupiedFootprint {
            Objects.requireNonNull(footprint, "footprint");
        }

        public boolean isPlacedWithin(int mapWidth, int mapHeight) {
            return column != UNPLACED_COORD
                    && row != UNPLACED_COORD
                    && column >= 1
                    && row >= 1
                    && column <= mapWidth
                    && row <= mapHeight;
        }
    }

    /** Outcome of validating a rectangular placement site against map bounds, terrain blocking, and occupancy. */
    public enum FitResult {
        FITS,
        BLOCKED,
        OCCUPIED
    }

    private final int width;
    private final int height;
    private final byte[] tiles;

    private SurfaceTerrain(int width, int height, byte[] tiles) {
        this.width = width;
        this.height = height;
        this.tiles = tiles;
    }

    /** Creates an immutable surface terrain view from row-major tile ordinal bytes. */
    public static SurfaceTerrain fromGrid(int width, int height, byte[] tiles) {
        Objects.requireNonNull(tiles, "tiles");
        if (width < 1 || height < 1 || width > 255 || height > 255) {
            throw new IllegalArgumentException("Invalid surface terrain dimensions: " + width + "x" + height);
        }
        if (tiles.length != width * height) {
            throw new IllegalArgumentException("Expected " + (width * height) + " tile bytes, got " + tiles.length);
        }
        return new SurfaceTerrain(width, height, tiles.clone());
    }

    /** Decodes a canonical {@code .MAP} byte payload ({@code [width, height, tiles...]}) into surface terrain. */
    public static SurfaceTerrain fromMapBytes(byte[] mapBytes) {
        Objects.requireNonNull(mapBytes, "mapBytes");
        if (mapBytes.length < 2) {
            throw new IllegalArgumentException("Truncated surface map header: " + mapBytes.length + " bytes");
        }
        int width = mapBytes[0] & 0xFF;
        int height = mapBytes[1] & 0xFF;
        if (width < 1 || height < 1 || mapBytes.length != 2 + (width * height)) {
            throw new IllegalArgumentException(
                    "Surface map length " + mapBytes.length + " does not match " + width + "x" + height);
        }
        return new SurfaceTerrain(width, height, Arrays.copyOfRange(mapBytes, 2, mapBytes.length));
    }

    /** Creates a flat passable grid of {@code width x height} zero-ordinal tiles. */
    public static SurfaceTerrain openGrid(int width, int height) {
        if (width < 1 || height < 1 || width > 255 || height > 255) {
            throw new IllegalArgumentException("Invalid surface terrain dimensions: " + width + "x" + height);
        }
        return new SurfaceTerrain(width, height, new byte[width * height]);
    }

    /** Returns a defensive copy of all row-major tile ordinals. */
    public byte[] tiles() {
        return tiles.clone();
    }

    /** Returns the unsigned tile ordinal ({@code 0..255}) at zero-based {@code (col, row)}. */
    public int tileAt(int col, int row) {
        return tiles[(row * width) + col] & 0xFF;
    }

    /** Evaluates whether {@code footprint} fits at 1-based {@code (column, row)} on this surface. */
    public FitResult evaluateFit(
            TerrainPolicy policy, List<OccupiedFootprint> existingOnBody, Footprint footprint, int column, int row) {
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(existingOnBody, "existingOnBody");
        Objects.requireNonNull(footprint, "footprint");
        int w = footprint.columns();
        int h = footprint.rows();
        if (column < 1 || row < 1 || (column + w - 1) > width || (row + h - 1) > height) {
            return FitResult.BLOCKED;
        }
        for (int dx = 0; dx < w; dx++) {
            for (int dy = 0; dy < h; dy++) {
                int tile = tileAt(column + dx - 1, row + dy - 1);
                if (policy.isBlocked(tile)) {
                    return FitResult.BLOCKED;
                }
            }
        }
        for (OccupiedFootprint existing : existingOnBody) {
            if (!existing.isPlacedWithin(width, height)) {
                continue;
            }
            if (rectanglesOverlap(
                    column,
                    row,
                    w,
                    h,
                    existing.column(),
                    existing.row(),
                    existing.footprint().columns(),
                    existing.footprint().rows())) {
                return FitResult.OCCUPIED;
            }
        }
        return FitResult.FITS;
    }

    /**
     * Searches outwards in concentric square rings ({@code radius = 0} through {@code centreColumn - 1}) around
     * {@code (centreColumn, centreRow)}, where {@code centreColumn = (width + 1 - footprint.columns()) / 2} and
     * {@code centreRow = (height + 1 - footprint.rows()) / 2}. Within each ring, steps columns left-to-right probing
     * {@code (column, topRow)} then {@code (column, bottomRow)} (skipping the duplicate row when {@code radius == 0}),
     * then steps interior rows top-to-bottom probing {@code (leftColumn, row)} then {@code (rightColumn, row)}. Returns
     * the first 1-based {@code [column, row]} where {@code footprint} fits, or empty when no checked site fits or
     * {@code centreColumn <= 0}.
     */
    public Optional<int[]> findBuildSpot(
            TerrainPolicy policy, List<OccupiedFootprint> existingOnBody, Footprint footprint) {
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(existingOnBody, "existingOnBody");
        Objects.requireNonNull(footprint, "footprint");
        int centreColumn = (width + 1 - footprint.columns()) / 2;
        int centreRow = (height + 1 - footprint.rows()) / 2;
        for (int radius = 0; radius < centreColumn; radius++) {
            Optional<int[]> match = searchRing(policy, existingOnBody, footprint, centreColumn, centreRow, radius);
            if (match.isPresent()) {
                return match;
            }
        }
        return Optional.empty();
    }

    private Optional<int[]> searchRing(
            TerrainPolicy policy,
            List<OccupiedFootprint> existingOnBody,
            Footprint footprint,
            int centreColumn,
            int centreRow,
            int radius) {
        int topRow = centreRow - radius;
        int bottomRow = centreRow + radius;
        int leftColumn = centreColumn - radius;
        int rightColumn = centreColumn + radius;

        for (int column = leftColumn; column <= rightColumn; column++) {
            if (siteFits(policy, existingOnBody, footprint, column, topRow)) {
                return Optional.of(new int[] {column, topRow});
            }
            if (topRow != bottomRow && siteFits(policy, existingOnBody, footprint, column, bottomRow)) {
                return Optional.of(new int[] {column, bottomRow});
            }
        }
        for (int row = topRow + 1; row < bottomRow; row++) {
            if (siteFits(policy, existingOnBody, footprint, leftColumn, row)) {
                return Optional.of(new int[] {leftColumn, row});
            }
            if (siteFits(policy, existingOnBody, footprint, rightColumn, row)) {
                return Optional.of(new int[] {rightColumn, row});
            }
        }
        return Optional.empty();
    }

    private boolean siteFits(
            TerrainPolicy policy, List<OccupiedFootprint> existingOnBody, Footprint footprint, int column, int row) {
        return evaluateFit(policy, existingOnBody, footprint, column, row) == FitResult.FITS;
    }

    private static boolean rectanglesOverlap(int ax, int ay, int aw, int ah, int bx, int by, int bw, int bh) {
        return ax < bx + bw && ax + aw > bx && ay < by + bh && ay + ah > by;
    }
}
