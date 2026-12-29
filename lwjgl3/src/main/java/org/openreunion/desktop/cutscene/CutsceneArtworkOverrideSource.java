package org.openreunion.desktop.cutscene;

import java.util.Optional;

/**
 * Lookup seam for user-supplied local cutscene artwork overrides.
 *
 * <p>Open Reunion bundles no original or derivative 1994 cutscene artwork. Users who want to patch cropped panels or
 * retouch individual slides locally may supply RGBA8888 overrides through an implementation of this interface while
 * keeping original media verification, VGA palette fades, and overlays intact.
 *
 * <p>For example, the classic Mode 12h slide {@code "INTROP/3X"} (assembled from {@code INTROP/3X1.PIC} through
 * {@code INTROP/3X5.PIC}) depicts U.N. military tanks where the background tanks' upper domes are flat-cropped at
 * {@code y = 110} (row 10 of {@code INTROP/3X2.PIC}) by the original panel border. Placing a {@code 640x480} PNG at
 * {@code <override-dir>/INTROP/3X.png} — either a full opaque replacement or a transparent patch whose opaque pixels
 * ({@code alpha >= 128}) appear only above {@code y = 110} so localised captions in {@code INTROP/3X5.PIC} remain
 * untouched — overrides that slide at runtime. Single-frame {@code 320x200} stills can likewise be overridden by
 * canonical path (for example {@code <override-dir>/INTRO/ATTACK.png} for {@code "INTRO/ATTACK.PIC"}). Missing or
 * invalid overrides fall back cleanly to the original media asset.
 */
public interface CutsceneArtworkOverrideSource {
    /**
     * Loads an optional override for an illustrated multi-strip narrative slide (for example {@code "INTROP/3X"}),
     * expected to match {@code 640x480} on classic Mode 12h backends.
     */
    Optional<CutsceneArtworkOverride> loadSlideOverride(String slideId);

    /**
     * Loads an optional override for a single-frame cutscene still (for example {@code "INTRO/ATTACK.PIC"}), expected
     * to match {@code 320x200} on classic Mode 13h backends.
     */
    Optional<CutsceneArtworkOverride> loadStillOverride(String canonicalPath);

    /** Returns a no-op source that leaves all original cutscene media untouched. */
    static CutsceneArtworkOverrideSource none() {
        return NoOverrides.INSTANCE;
    }

    /** Singleton empty implementation avoiding allocations when overrides are disabled. */
    final class NoOverrides implements CutsceneArtworkOverrideSource {
        private static final NoOverrides INSTANCE = new NoOverrides();

        private NoOverrides() {}

        @Override
        public Optional<CutsceneArtworkOverride> loadSlideOverride(String slideId) {
            return Optional.empty();
        }

        @Override
        public Optional<CutsceneArtworkOverride> loadStillOverride(String canonicalPath) {
            return Optional.empty();
        }
    }
}
