package org.openreunion.media.asset;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Validated handle for a planetary surface grid ({@code MAP/MAP<surfaceCode>_<variant>.MAP}). */
public record SurfaceMapAsset(int surfaceCode, int variant) implements MediaAssetPath {
    public static final int MIN_SURFACE_CODE = 1;
    public static final int MAX_SURFACE_CODE = 11;

    private static final int[] VARIANT_COUNTS = {0, 10, 2, 10, 2, 9, 3, 1, 2, 2, 2, 4};
    private static final List<SurfaceMapAsset> ALL = buildAll();

    public SurfaceMapAsset {
        if (!isValid(surfaceCode, variant)) {
            throw new IllegalArgumentException(
                    "Unsupported surface map coordinates: surfaceCode=" + surfaceCode + ", variant=" + variant);
        }
    }

    /** Returns the validated surface map asset for {@code (surfaceCode, variant)}. */
    public static SurfaceMapAsset of(int surfaceCode, int variant) {
        return new SurfaceMapAsset(surfaceCode, variant);
    }

    /** Returns the surface map asset for {@code (surfaceCode, variant)} when admitted, or empty otherwise. */
    public static Optional<SurfaceMapAsset> tryOf(int surfaceCode, int variant) {
        if (!isValid(surfaceCode, variant)) {
            return Optional.empty();
        }
        return Optional.of(new SurfaceMapAsset(surfaceCode, variant));
    }

    /** Returns the number of admitted variants for {@code surfaceCode}, or {@code 0} when out of range. */
    public static int variantCount(int surfaceCode) {
        if (surfaceCode < MIN_SURFACE_CODE || surfaceCode > MAX_SURFACE_CODE) {
            return 0;
        }
        return VARIANT_COUNTS[surfaceCode];
    }

    /** Returns all 47 admitted surface map assets in surface-code and variant order. */
    public static List<SurfaceMapAsset> all() {
        return ALL;
    }

    @Override
    public String canonicalRelativePath() {
        return "MAP/MAP" + surfaceCode + "_" + variant + ".MAP";
    }

    private static boolean isValid(int surfaceCode, int variant) {
        return surfaceCode >= MIN_SURFACE_CODE
                && surfaceCode <= MAX_SURFACE_CODE
                && variant >= 0
                && variant < VARIANT_COUNTS[surfaceCode];
    }

    private static List<SurfaceMapAsset> buildAll() {
        var list = new ArrayList<SurfaceMapAsset>(47);
        for (int code = MIN_SURFACE_CODE; code <= MAX_SURFACE_CODE; code++) {
            for (int variant = 0; variant < VARIANT_COUNTS[code]; variant++) {
                list.add(new SurfaceMapAsset(code, variant));
            }
        }
        return List.copyOf(list);
    }
}
