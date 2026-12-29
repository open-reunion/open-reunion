package org.openreunion.desktop;

import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Maps canonical surface facility type identifiers to their {@code PLANETS/EPUL*.PIC} {@code 16x16} tile-sheet ordinals
 * in row-major footprint order ({@code row * columns + col}), plus construction progress tile helpers.
 */
final class SurfaceBuildingTiles {
    static final int SHEET_COLUMNS = 20;
    static final int TILE_PIXELS = 16;
    static final int CONSTRUCTION_TILE_BASE = 219;

    /** Immutable tile footprint sprite mapping for one facility definition. */
    record BuildingTiles(int columns, int rows, int[] tileOrdinals) {
        BuildingTiles {
            if (columns <= 0 || rows <= 0) {
                throw new IllegalArgumentException("Invalid building dimensions: " + columns + "x" + rows);
            }
            Objects.requireNonNull(tileOrdinals, "tileOrdinals");
            if (tileOrdinals.length != columns * rows) {
                throw new IllegalArgumentException(
                        "Expected " + (columns * rows) + " tiles, got " + tileOrdinals.length);
            }
            tileOrdinals = tileOrdinals.clone();
        }

        @Override
        public int[] tileOrdinals() {
            return tileOrdinals.clone();
        }

        int tileAt(int colOffset, int rowOffset) {
            return tileOrdinals[(rowOffset * columns) + colOffset];
        }
    }

    private static final Map<String, BuildingTiles> BY_FACILITY_ID = Map.ofEntries(
            entry("command-centre", 4, 4, 80, 81, 82, 83, 100, 101, 102, 103, 120, 121, 122, 123, 140, 141, 142, 143),
            entry(
                    "nuclear-generator",
                    4,
                    4,
                    212,
                    213,
                    214,
                    215,
                    232,
                    233,
                    234,
                    235,
                    216,
                    217,
                    218,
                    219,
                    236,
                    237,
                    238,
                    239),
            entry("windtrap", 2, 2, 130, 131, 150, 151),
            entry("mine", 3, 3, 160, 161, 162, 180, 181, 182, 200, 201, 202),
            entry("derrick", 3, 2, 166, 167, 168, 186, 187, 188),
            entry("observatory", 3, 3, 169, 170, 171, 189, 190, 191, 209, 210, 211),
            entry("housing", 2, 2, 84, 85, 104, 105),
            entry("leisure-centre", 4, 3, 156, 157, 158, 159, 176, 177, 178, 179, 196, 197, 198, 199),
            entry("stadium", 4, 3, 92, 93, 94, 95, 112, 113, 114, 115, 132, 133, 134, 135),
            entry("church", 2, 2, 126, 127, 146, 147),
            entry("storage-bay", 4, 4, 16, 17, 18, 19, 36, 37, 38, 39, 56, 57, 58, 59, 76, 77, 78, 79),
            entry("spaceport", 4, 4, 4, 5, 6, 7, 24, 25, 26, 27, 44, 45, 46, 47, 64, 65, 66, 67),
            entry("university", 4, 4, 8, 9, 10, 11, 28, 29, 30, 31, 48, 49, 50, 51, 68, 69, 70, 71),
            entry("park", 2, 2, 86, 87, 106, 107),
            entry("hospital", 4, 4, 12, 13, 14, 15, 32, 33, 34, 35, 52, 53, 54, 55, 72, 73, 74, 75),
            entry("farm", 2, 2, 206, 207, 226, 227),
            entry("radar", 3, 3, 163, 164, 165, 183, 184, 185, 203, 204, 205),
            entry("ion-cannon", 2, 2, 228, 229, 230, 231),
            entry("radiation-shield", 2, 2, 223, 224, 225, 208),
            entry("energy-shield", 4, 2, 88, 89, 90, 91, 108, 109, 110, 111),
            entry("food-resources", 2, 2, 124, 125, 144, 145),
            entry("builder-plant", 4, 3, 152, 153, 154, 155, 172, 173, 174, 175, 192, 193, 194, 195),
            entry("vehicle-plant", 4, 3, 96, 97, 98, 99, 116, 117, 118, 119, 136, 137, 138, 139),
            entry("medicine-plant", 2, 2, 128, 129, 148, 149),
            entry("miner-station", 4, 4, 0, 1, 2, 3, 20, 21, 22, 23, 40, 41, 42, 43, 60, 61, 62, 63));

    private SurfaceBuildingTiles() {}

    static BuildingTiles forFacility(String facilityTypeId) {
        Objects.requireNonNull(facilityTypeId, "facilityTypeId");
        return BY_FACILITY_ID.get(facilityTypeId.toLowerCase(Locale.ROOT));
    }

    /**
     * Returns the visual construction stage for {@code remainingWork}: {@code 0} when finished, {@code 1}
     * ({@code 1..40}, heavy scaffolding), {@code 2} ({@code 41..80}, early scaffolding), or {@code 3} ({@code 81+},
     * empty concrete slab).
     */
    static int constructionStage(int remainingWork) {
        if (remainingWork <= 0) {
            return 0;
        }
        return Math.min(3, (remainingWork + 39) / 40);
    }

    /**
     * Returns the {@code PLANETS/EPUL*.PIC} tile ordinal for cell {@code (colOffset, rowOffset)}, substituting the
     * uniform construction stage tile {@code 219 + stage} while {@code remainingWork > 0}.
     */
    static int tileOrdinalForStage(BuildingTiles tiles, int colOffset, int rowOffset, int remainingWork) {
        Objects.requireNonNull(tiles, "tiles");
        int stage = constructionStage(remainingWork);
        if (stage > 0) {
            return CONSTRUCTION_TILE_BASE + stage;
        }
        return tiles.tileAt(colOffset, rowOffset);
    }

    private static Map.Entry<String, BuildingTiles> entry(String id, int columns, int rows, int... ordinals) {
        return Map.entry(id, new BuildingTiles(columns, rows, ordinals));
    }
}
