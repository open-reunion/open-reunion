package org.openreunion.headless.playthrough;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.SplittableRandom;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.facilities.SurfaceTerrain;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.AdmittedMember;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaAdmissionResult;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.media.asset.BinaryDataAsset;
import org.openreunion.media.asset.SurfaceMapAsset;

/**
 * Clean-room deterministic generator producing a procedural {@link MediaRecipe} and admitted directory containing
 * {@code SAVE/INIT} and all {@code 47} {@code 64x40} {@code MAP/*.MAP} files.
 *
 * <p>Uses zero original game bytes or coordinates: New Earth's {@code MAP1_0.MAP} and {@code SAVE/INIT} are
 * co-generated so all {@code 23} starting facilities ({@code 514,500 cr}, including Hour-0 {@code Observatory} and
 * {@code University}) occupy fresh non-overlapping multi-tile footprints on verified unblocked cells, while the
 * remaining {@code 46} maps match biome blocked ratios, obstacle clustering, and contiguous {@code 2x2}/{@code 3x3}/
 * {@code 4x4} placement slot capacities.
 */
public final class ProceduralSyntheticMediaFixture {
    public static final String RECIPE_ID = "procedural-synthetic-ci";
    public static final int FIXTURE_REVISION = 1;
    public static final String EDITION_LABEL = "procedural-synthetic-v1";
    public static final long GENERATOR_SEED = 0x5052_4F43_5359_4E31L;
    public static final int MAP_WIDTH = 64;
    public static final int MAP_HEIGHT = 40;

    private static final int INIT_MAX_RECORDS = 1_000;
    private static final int INIT_RECORD_BYTES = 14;
    private static final int INIT_TABLE_BYTES = Short.BYTES + (INIT_MAX_RECORDS * INIT_RECORD_BYTES);
    private static final String INITIAL_FACILITIES_ROLE = "data.initial-facilities";
    private static final int SCAN_WINDOW_COLS = 42;
    private static final int SCAN_WINDOW_ROWS = 22;
    private static final HexFormat HEX = HexFormat.of();

    // Exact 23-facility New Earth opening counts (514,500 cr) without original coordinates or sample bytes.
    private static final List<String> STARTING_EARTH_FACILITY_IDS = List.of(
            "command-centre",
            "nuclear-generator",
            "nuclear-generator",
            "nuclear-generator",
            "spaceport",
            "university",
            "hospital",
            "leisure-centre",
            "builder-plant",
            "observatory",
            "mine",
            "mine",
            "radar",
            "derrick",
            "housing",
            "housing",
            "housing",
            "housing",
            "church",
            "park",
            "farm",
            "food-resources",
            "medicine-plant");

    private ProceduralSyntheticMediaFixture() {}

    /** Materialised clean-room procedural media root, matching {@link MediaRecipe}, and member digest. */
    public record MaterialisedFixture(Path rootDir, MediaRecipe recipe, String admittedMediaDigest) {
        public MaterialisedFixture {
            Objects.requireNonNull(rootDir, "rootDir");
            Objects.requireNonNull(recipe, "recipe");
            Objects.requireNonNull(admittedMediaDigest, "admittedMediaDigest");
        }
    }

    /** Target terrain-generation statistics and minimum contiguous placement slot capacities for one map asset. */
    public record MapTerrainProfile(
            double targetBlockedRatio,
            int clusterBlobCount,
            int minBlobRadius,
            int maxBlobRadius,
            int minSlots2x2,
            int minSlots3x3,
            int minSlots4x4) {}

    /**
     * Materialises the deterministic procedural-synthetic media tree under {@code rootDir}, verifies it through
     * {@link MediaAdmission#admit}, and returns the matching recipe and digest.
     */
    public static MaterialisedFixture materialise(Path rootDir, DefinitionCatalogue catalogue) {
        Objects.requireNonNull(rootDir, "rootDir");
        Objects.requireNonNull(catalogue, "catalogue");

        try {
            Files.createDirectories(rootDir);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed creating procedural media directory " + rootDir, ex);
        }

        List<MediaRecipe.RequiredMember> requiredMembers = new ArrayList<>(48);
        SurfaceMapAsset earthAsset = SurfaceMapAsset.of(1, 0);
        SurfaceTerrain earthTerrain = null;
        byte[] earthMapBytes = null;

        for (SurfaceMapAsset asset : SurfaceMapAsset.all()) {
            boolean isEarth = asset.equals(earthAsset);
            byte[] mapBytes = generateMapBytes(catalogue, asset, isEarth);
            writeRelative(rootDir, asset.canonicalRelativePath(), mapBytes);
            String role = isEarth
                    ? "map.surface-earth"
                    : "map.surface.map" + asset.surfaceCode() + "_" + asset.variant() + "-map";
            requiredMembers.add(new MediaRecipe.RequiredMember(
                    role, asset.canonicalRelativePath(), mapBytes.length, sha256Hex(mapBytes)));
            if (isEarth) {
                earthMapBytes = mapBytes;
                earthTerrain = SurfaceTerrain.fromMapBytes(mapBytes);
            }
        }

        if (earthTerrain == null || earthMapBytes == null) {
            throw new IllegalStateException("Earth surface map MAP1_0.MAP was not generated");
        }
        byte[] initBytes = generateInitialFacilitiesBytes(catalogue, earthTerrain);
        writeRelative(rootDir, BinaryDataAsset.INITIAL_FACILITIES.canonicalRelativePath(), initBytes);
        requiredMembers.add(new MediaRecipe.RequiredMember(
                INITIAL_FACILITIES_ROLE,
                BinaryDataAsset.INITIAL_FACILITIES.canonicalRelativePath(),
                initBytes.length,
                sha256Hex(initBytes)));

        var recipe = new MediaRecipe(
                RECIPE_ID, FIXTURE_REVISION, EDITION_LABEL, MediaRecipe.MAX_TRAVERSAL_ENTRIES, requiredMembers);
        MediaAdmissionResult admission = MediaAdmission.admit(rootDir, recipe);
        if (!(admission instanceof MediaAdmissionResult.Admitted(AdmittedMediaSet mediaSet))) {
            throw new IllegalStateException("Procedural-synthetic fixture failed MediaAdmission: " + admission);
        }
        return new MaterialisedFixture(rootDir, recipe, computeAdmittedMediaDigest(mediaSet));
    }

    /**
     * Computes a deterministic lowercase SHA-256 digest over sorted {@code path|sizeBytes|sha256} member descriptors
     * without including local filesystem paths or proprietary bytes.
     */
    public static String computeAdmittedMediaDigest(AdmittedMediaSet admitted) {
        Objects.requireNonNull(admitted, "admitted");
        List<AdmittedMember> sorted = admitted.membersByCanonicalPath().values().stream()
                .sorted(Comparator.comparing(AdmittedMember::canonicalRelativePath))
                .toList();
        var canonical = new StringBuilder();
        for (AdmittedMember member : sorted) {
            canonical
                    .append(member.canonicalRelativePath())
                    .append('|')
                    .append(member.sizeBytes())
                    .append('|')
                    .append(member.sha256())
                    .append('\n');
        }
        return sha256Hex(canonical.toString().getBytes(StandardCharsets.UTF_8));
    }

    /** Returns the deterministic target terrain profile for {@code asset}. */
    public static MapTerrainProfile profileFor(SurfaceMapAsset asset) {
        Objects.requireNonNull(asset, "asset");
        int code = asset.surfaceCode();
        int variant = asset.variant();
        return switch (code) {
            case 1 -> new MapTerrainProfile(0.24 + (variant % 3) * 0.03, 9 + (variant % 3), 2, 5, 900, 500, 260);
            case 2 -> new MapTerrainProfile(0.45 + (variant % 2) * 0.05, 14, 3, 6, 400, 180, 70);
            case 3 -> new MapTerrainProfile(0.32 + (variant % 3) * 0.03, 12, 2, 5, 700, 350, 160);
            case 4 -> new MapTerrainProfile(0.42 + (variant % 2) * 0.04, 13, 3, 6, 450, 200, 80);
            case 5 -> new MapTerrainProfile(0.28 + (variant % 3) * 0.03, 11, 2, 5, 800, 420, 200);
            case 6 -> new MapTerrainProfile(0.26 + (variant % 3) * 0.03, 10, 2, 5, 850, 450, 220);
            case 7 -> new MapTerrainProfile(0.38, 12, 3, 6, 550, 260, 110);
            case 8 -> new MapTerrainProfile(0.34 + (variant % 2) * 0.04, 12, 2, 5, 650, 320, 140);
            case 9 -> new MapTerrainProfile(0.40 + (variant % 2) * 0.04, 13, 3, 6, 500, 220, 90);
            case 10 -> new MapTerrainProfile(0.35 + (variant % 2) * 0.04, 12, 2, 5, 620, 300, 130);
            case 11 -> new MapTerrainProfile(0.36 + (variant % 2) * 0.03, 12, 2, 5, 600, 280, 120);
            default -> throw new IllegalArgumentException("Unexpected surfaceCode: " + code);
        };
    }

    /** Resolves the catalogue terrain binding ordinal for {@code asset.surfaceCode()}. */
    public static int terrainBindingFor(DefinitionCatalogue catalogue, SurfaceMapAsset asset) {
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(asset, "asset");
        for (var profile : catalogue.surfaceProfiles()) {
            if (profile.surfaceCode() == asset.surfaceCode()) {
                return profile.terrainBinding();
            }
        }
        throw new IllegalArgumentException("No surface profile for surfaceCode=" + asset.surfaceCode());
    }

    /** Computes the fraction of blocked tiles in {@code terrain} for {@code binding}. */
    public static double blockedRatio(DefinitionCatalogue catalogue, SurfaceTerrain terrain, int binding) {
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(terrain, "terrain");
        var policy = catalogue.terrainPolicy(binding);
        int blocked = 0;
        for (int r = 0; r < MAP_HEIGHT; r++) {
            for (int c = 0; c < MAP_WIDTH; c++) {
                if (policy.isBlocked(terrain.tileAt(c, r))) {
                    blocked++;
                }
            }
        }
        return (double) blocked / (MAP_WIDTH * MAP_HEIGHT);
    }

    /** Computes the 4-neighbour same-state fraction measuring obstacle clustering for {@code binding}. */
    public static double neighbourClustering(DefinitionCatalogue catalogue, SurfaceTerrain terrain, int binding) {
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(terrain, "terrain");
        var policy = catalogue.terrainPolicy(binding);
        int same = 0;
        int pairs = 0;
        for (int r = 0; r < MAP_HEIGHT; r++) {
            for (int c = 0; c < MAP_WIDTH; c++) {
                boolean b = policy.isBlocked(terrain.tileAt(c, r));
                if (c + 1 < MAP_WIDTH) {
                    pairs++;
                    if (b == policy.isBlocked(terrain.tileAt(c + 1, r))) {
                        same++;
                    }
                }
                if (r + 1 < MAP_HEIGHT) {
                    pairs++;
                    if (b == policy.isBlocked(terrain.tileAt(c, r + 1))) {
                        same++;
                    }
                }
            }
        }
        return pairs == 0 ? 1.0 : (double) same / pairs;
    }

    /** Counts valid unblocked non-overlapping positions for a {@code width x height} footprint within the window. */
    public static int countFreeSlots(
            DefinitionCatalogue catalogue,
            SurfaceTerrain terrain,
            int binding,
            List<SurfaceTerrain.OccupiedFootprint> occupied,
            int footprintCols,
            int footprintRows,
            int windowCols,
            int windowRows) {
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(terrain, "terrain");
        Objects.requireNonNull(occupied, "occupied");
        var policy = catalogue.terrainPolicy(binding);
        boolean[][] unavailable = new boolean[MAP_HEIGHT][MAP_WIDTH];
        for (int r = 0; r < MAP_HEIGHT; r++) {
            for (int c = 0; c < MAP_WIDTH; c++) {
                unavailable[r][c] = policy.isBlocked(terrain.tileAt(c, r));
            }
        }
        for (SurfaceTerrain.OccupiedFootprint occ : occupied) {
            for (int dy = 0; dy < occ.footprint().rows(); dy++) {
                for (int dx = 0; dx < occ.footprint().columns(); dx++) {
                    int c = occ.column() - 1 + dx;
                    int r = occ.row() - 1 + dy;
                    if (c >= 0 && c < MAP_WIDTH && r >= 0 && r < MAP_HEIGHT) {
                        unavailable[r][c] = true;
                    }
                }
            }
        }
        int maxCol = Math.min(windowCols, MAP_WIDTH) - footprintCols;
        int maxRow = Math.min(windowRows, MAP_HEIGHT) - footprintRows;
        int count = 0;
        for (int r = 0; r <= maxRow; r++) {
            for (int c = 0; c <= maxCol; c++) {
                if (isBlockClear(unavailable, c, r, footprintCols, footprintRows)) {
                    count++;
                }
            }
        }
        return count;
    }

    private static boolean isBlockClear(boolean[][] unavailable, int col0, int row0, int w, int h) {
        for (int dy = 0; dy < h; dy++) {
            for (int dx = 0; dx < w; dx++) {
                if (unavailable[row0 + dy][col0 + dx]) {
                    return false;
                }
            }
        }
        return true;
    }

    private static byte[] generateMapBytes(DefinitionCatalogue catalogue, SurfaceMapAsset asset, boolean isEarth) {
        int binding = terrainBindingFor(catalogue, asset);
        int passableTile = firstMatchingTile(catalogue, binding, false);
        int blockedTile = firstMatchingTile(catalogue, binding, true);
        MapTerrainProfile target = profileFor(asset);

        long mapSeed = GENERATOR_SEED ^ (asset.surfaceCode() * 0x9E37_79B9L) ^ (asset.variant() * 0x517C_C1B7L);
        var rng = new SplittableRandom(mapSeed);
        boolean[][] blocked = new boolean[MAP_HEIGHT][MAP_WIDTH];

        // Seed irregular elliptical obstacle blobs away from the core opening rectangle on New Earth so the
        // 23 starting buildings and policy placement window always have realistic pockets plus clean build space.
        for (int i = 0; i < target.clusterBlobCount(); i++) {
            int cx = rng.nextInt(MAP_WIDTH);
            int cy = rng.nextInt(MAP_HEIGHT);
            int rx = target.minBlobRadius() + rng.nextInt(target.maxBlobRadius() - target.minBlobRadius() + 1);
            int ry = target.minBlobRadius() + rng.nextInt(target.maxBlobRadius() - target.minBlobRadius() + 1);
            if (isEarth && cx >= 4 && cx <= 38 && cy >= 4 && cy <= 20) {
                cy = Math.min(MAP_HEIGHT - 4, cy + 20);
            }
            stampBlob(blocked, cx, cy, rx, ry, rng);
        }

        // Two passes of cellular-automata smoothing create realistic clustered obstacles matching .MAP topology.
        blocked = smooth(blocked);
        blocked = smooth(blocked);

        // Nudge toward target blocked ratio by growing or eroding obstacle edges deterministically.
        adjustToTargetRatio(blocked, target.targetBlockedRatio(), isEarth, rng);

        byte[] bytes = new byte[2 + (MAP_WIDTH * MAP_HEIGHT)];
        bytes[0] = (byte) MAP_WIDTH;
        bytes[1] = (byte) MAP_HEIGHT;
        for (int r = 0; r < MAP_HEIGHT; r++) {
            for (int c = 0; c < MAP_WIDTH; c++) {
                bytes[2 + (r * MAP_WIDTH) + c] = (byte) (blocked[r][c] ? blockedTile : passableTile);
            }
        }
        return bytes;
    }

    private static void stampBlob(boolean[][] blocked, int cx, int cy, int rx, int ry, SplittableRandom rng) {
        for (int r = Math.max(0, cy - ry); r <= Math.min(MAP_HEIGHT - 1, cy + ry); r++) {
            for (int c = Math.max(0, cx - rx); c <= Math.min(MAP_WIDTH - 1, cx + rx); c++) {
                double nx = (double) (c - cx) / Math.max(1, rx);
                double ny = (double) (r - cy) / Math.max(1, ry);
                double distSq = (nx * nx) + (ny * ny);
                if (distSq <= 0.85 + (rng.nextDouble() * 0.35)) {
                    blocked[r][c] = true;
                }
            }
        }
    }

    private static boolean[][] smooth(boolean[][] src) {
        boolean[][] next = new boolean[MAP_HEIGHT][MAP_WIDTH];
        for (int r = 0; r < MAP_HEIGHT; r++) {
            for (int c = 0; c < MAP_WIDTH; c++) {
                int blockedNeighbours = 0;
                for (int dr = -1; dr <= 1; dr++) {
                    for (int dc = -1; dc <= 1; dc++) {
                        int nr = r + dr;
                        int nc = c + dc;
                        if (nr < 0 || nr >= MAP_HEIGHT || nc < 0 || nc >= MAP_WIDTH) {
                            continue;
                        }
                        if (src[nr][nc]) {
                            blockedNeighbours++;
                        }
                    }
                }
                next[r][c] = blockedNeighbours >= 5;
            }
        }
        return next;
    }

    private static void adjustToTargetRatio(
            boolean[][] blocked, double targetRatio, boolean isEarth, SplittableRandom rng) {
        int desired = (int) Math.round(targetRatio * MAP_WIDTH * MAP_HEIGHT);
        int current = countBlocked(blocked);
        int guard = 0;
        while (Math.abs(current - desired) > 40 && guard < 10_000) {
            guard++;
            boolean needMore = current < desired;
            int r = rng.nextInt(MAP_HEIGHT);
            int c = rng.nextInt(MAP_WIDTH);
            if (isEarth && needMore && c >= 4 && c <= 38 && r >= 4 && r <= 20) {
                continue;
            }
            if (blocked[r][c] == needMore) {
                continue;
            }
            int matchingNeighbours = countMatchingNeighbours(blocked, c, r, needMore);
            if (matchingNeighbours >= 2) {
                blocked[r][c] = needMore;
                current += needMore ? 1 : -1;
            }
        }
    }

    private static int countBlocked(boolean[][] blocked) {
        int count = 0;
        for (int r = 0; r < MAP_HEIGHT; r++) {
            for (int c = 0; c < MAP_WIDTH; c++) {
                if (blocked[r][c]) {
                    count++;
                }
            }
        }
        return count;
    }

    private static int countMatchingNeighbours(boolean[][] blocked, int c, int r, boolean value) {
        int count = 0;
        for (int dr = -1; dr <= 1; dr++) {
            for (int dc = -1; dc <= 1; dc++) {
                if (dr == 0 && dc == 0) {
                    continue;
                }
                int nr = r + dr;
                int nc = c + dc;
                if (nr >= 0 && nr < MAP_HEIGHT && nc >= 0 && nc < MAP_WIDTH && blocked[nr][nc] == value) {
                    count++;
                }
            }
        }
        return count;
    }

    private static int firstMatchingTile(DefinitionCatalogue catalogue, int binding, boolean wantBlocked) {
        var policy = catalogue.terrainPolicy(binding);
        for (int tile = 0; tile < 256; tile++) {
            if (policy.isBlocked(tile) == wantBlocked) {
                return tile;
            }
        }
        throw new IllegalStateException("Terrain policy has no tile with blocked=" + wantBlocked);
    }

    private static byte[] generateInitialFacilitiesBytes(DefinitionCatalogue catalogue, SurfaceTerrain earthTerrain) {
        var typeIndexById = new LinkedHashMap<String, Integer>();
        var types = catalogue.facilityTypes();
        for (int i = 0; i < types.size(); i++) {
            typeIndexById.put(types.get(i).id().value(), i);
        }

        // Place largest footprints first inside the clean band (col 2..60, row 2..20) leaving generous open 2x2/3x3/4x4
        // build slots across the policy placement scan window (1..42 x 1..22).
        List<String> sortedIds = new ArrayList<>(STARTING_EARTH_FACILITY_IDS);
        sortedIds.sort((a, b) -> {
            var fa = types.get(typeIndexById.get(a)).footprint();
            var fb = types.get(typeIndexById.get(b)).footprint();
            return Integer.compare(fb.columns() * fb.rows(), fa.columns() * fa.rows());
        });

        var earthPolicy = catalogue.terrainPolicy(terrainBindingFor(catalogue, SurfaceMapAsset.of(1, 0)));
        var occupied = new ArrayList<SurfaceTerrain.OccupiedFootprint>();
        var out = ByteBuffer.allocate(INIT_TABLE_BYTES).order(ByteOrder.LITTLE_ENDIAN);
        out.putShort((short) sortedIds.size());

        // Start placement near the lower-right / outer ring so the central 42x22 window retains abundant free space.
        var rng = new SplittableRandom(GENERATOR_SEED ^ 0x494E_4954L);
        List<int[]> candidates = buildProceduralCandidateOrder(rng);

        for (String facId : sortedIds) {
            int idx = typeIndexById.get(facId);
            var def = types.get(idx);
            var footprint = def.footprint();
            int[] placed = null;
            for (int[] site : candidates) {
                if (earthTerrain.evaluateFit(earthPolicy, occupied, footprint, site[0], site[1])
                        == SurfaceTerrain.FitResult.FITS) {
                    placed = site;
                    break;
                }
            }
            if (placed == null) {
                throw new IllegalStateException(
                        "Failed placing procedural New Earth starting facility " + facId + " (" + footprint + ")");
            }
            occupied.add(new SurfaceTerrain.OccupiedFootprint(placed[0], placed[1], footprint));

            // 1-based ordinals matching InitDecoder & InitialFacilities: amnesty=1, planet=5 (New Earth), moon=0.
            // Use neutral nominal output=100 (no artificial power surplus): 9,600 supply vs 10,227 demand stays
            // non-shedding (2 * 9,600 >= 10,227) so all 23 Hour-0 facilities remain powered on Hour 1.
            out.put((byte) (idx + 1));
            out.put((byte) 1);
            out.put((byte) 5);
            out.put((byte) 0);
            out.put((byte) placed[0]);
            out.put((byte) placed[1]);
            out.put((byte) 0); // remainingWork = 0 (finished at Hour 0)
            out.put((byte) 100);
            out.put((byte) 1); // powered = true
            out.putShort((short) def.workerDemand());
            out.putShort((short) def.energyDemand());
            out.put((byte) 100); // working = 100%
        }
        return out.array();
    }

    private static List<int[]> buildProceduralCandidateOrder(SplittableRandom rng) {
        // Prefer coordinates outside the dense early-game scan window first, then inside the scan window.
        var outer = new ArrayList<int[]>();
        var inner = new ArrayList<int[]>();
        for (int row = 2; row <= MAP_HEIGHT - 1; row++) {
            for (int col = 2; col <= MAP_WIDTH - 1; col++) {
                boolean insideScan = col <= SCAN_WINDOW_COLS && row <= SCAN_WINDOW_ROWS;
                if (insideScan) {
                    inner.add(new int[] {col, row});
                } else {
                    outer.add(new int[] {col, row});
                }
            }
        }
        shuffle(outer, rng);
        shuffle(inner, rng);
        outer.addAll(inner);
        return outer;
    }

    private static void shuffle(List<int[]> list, SplittableRandom rng) {
        for (int i = list.size() - 1; i > 0; i--) {
            int j = rng.nextInt(i + 1);
            int[] tmp = list.get(i);
            list.set(i, list.get(j));
            list.set(j, tmp);
        }
    }

    private static void writeRelative(Path root, String relativePath, byte[] bytes) {
        Path target = root.resolve(relativePath).normalize();
        if (!target.startsWith(root.normalize())) {
            throw new IllegalArgumentException("Refusing to write outside procedural root: " + relativePath);
        }
        try {
            Path parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path temp = Files.createTempFile(parent, target.getFileName().toString() + ".", ".tmp");
            try {
                Files.write(temp, bytes);
                try {
                    Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException _) {
                    Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException | RuntimeException ex) {
                Files.deleteIfExists(temp);
                throw ex;
            }
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed writing procedural media member " + relativePath, ex);
        }
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HEX.formatHex(digest.digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 MessageDigest unavailable", ex);
        }
    }
}
