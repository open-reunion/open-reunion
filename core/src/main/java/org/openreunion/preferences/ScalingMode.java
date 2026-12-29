package org.openreunion.preferences;

import java.util.Objects;

/** Preferred desktop viewport scaling and GPU shader filter persisted in external window preferences. */
public enum ScalingMode {
    /** Raw unfiltered nearest-neighbour uniform scaling. */
    NEAREST("nearest"),
    /** Sharp-Bilinear area-sampled pixel-art scaling with razor-sharp interiors and 1-px seams. */
    PIXEL_ART("pixel-art"),
    /** Strict whole-pixel integer nearest-neighbour scaling with centred black margins. */
    INTEGER("integer"),
    /** Hardware bilinear smooth scaling. */
    BILINEAR("bilinear"),
    /** Separable 4x4 Catmull-Rom bicubic interpolation. */
    BICUBIC("bicubic"),
    /** Circular 4x4 radial EWA Lanczos (Jinc) scaling with local min-max anti-ringing. */
    JINC("jinc"),
    /** Single-pass 12-tap directional edge-adaptive Lanczos upscaling with anti-ringing. */
    EASU("easu"),
    /** Single-pass 3x3 chequerboard de-dithering combined with Sharp-Bilinear area weighting. */
    DEDITHER("dedither"),
    /** Linear-light VGA CRT emulation with luminance-adaptive scanlines and vertical aperture-grille stripes. */
    CRT_GRILLE("crt-grille"),
    /** Linear-light VGA CRT emulation with luminance-adaptive scanlines and staggered shadow-mask triads. */
    CRT_SHADOW("crt-shadow"),
    /** Single-pass 5x5 xBR Level 3 edge-directed vector smoothing across 45-degree and 2:1 slopes. */
    XBR("xbr"),
    /** Two-pass edge-directed diagonal and orthogonal cubic Super-xBR scaler. */
    SUPER_XBR("super-xbr"),
    /** Linear-light VGA CRT emulation with separable two-pass optical halation bloom. */
    CRT_HALATION("crt-halation"),
    /** Four-pass perceptual-metric, corner, junction-resolved ScaleFX vector scaler. */
    SCALEFX("scalefx");

    private final String stableId;

    ScalingMode(String stableId) {
        this.stableId = stableId;
    }

    /** Returns the canonical serialised preference and CLI identifier for this scaling mode. */
    public String stableId() {
        return stableId;
    }

    /** Resolves a {@link ScalingMode} from its exact canonical identifier. */
    public static ScalingMode fromStableId(String stableId) {
        Objects.requireNonNull(stableId, "stableId");
        for (ScalingMode candidate : values()) {
            if (candidate.stableId.equals(stableId)) {
                return candidate;
            }
        }
        throw new IllegalArgumentException("Unsupported scalingMode: '" + stableId + "'");
    }
}
