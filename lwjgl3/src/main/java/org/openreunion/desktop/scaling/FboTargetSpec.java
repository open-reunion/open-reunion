package org.openreunion.desktop.scaling;

/** Target framebuffer sizing rule for one pass inside a {@link ShaderPassGraph}. */
public sealed interface FboTargetSpec
        permits FboTargetSpec.FinalViewport,
                FboTargetSpec.SourceRelative,
                FboTargetSpec.ViewportRelative,
                FboTargetSpec.HorizontalViewportVerticalSource {

    /** Resolves target pixel width from the source texture width and final scaled viewport width. */
    int resolveWidth(int texWidth, double viewportWidth);

    /** Resolves target pixel height from the source texture height and final scaled viewport height. */
    int resolveHeight(int texHeight, double viewportHeight);

    /** Draws directly into the caller's active framebuffer across the full backbuffer. */
    record FinalViewport() implements FboTargetSpec {
        @Override
        public int resolveWidth(int texWidth, double viewportWidth) {
            return positiveDimension(viewportWidth, "viewportWidth");
        }

        @Override
        public int resolveHeight(int texHeight, double viewportHeight) {
            return positiveDimension(viewportHeight, "viewportHeight");
        }
    }

    /** Allocates an intermediate FBO sized as a positive multiple of the canonical source texture dimensions. */
    record SourceRelative(double scaleX, double scaleY) implements FboTargetSpec {
        /** Validates finite positive source-relative scale factors. */
        public SourceRelative {
            requirePositiveDouble(scaleX, "scaleX");
            requirePositiveDouble(scaleY, "scaleY");
        }

        @Override
        public int resolveWidth(int texWidth, double viewportWidth) {
            return positiveDimension(requirePositiveInt(texWidth, "texWidth") * scaleX, "resolvedWidth");
        }

        @Override
        public int resolveHeight(int texHeight, double viewportHeight) {
            return positiveDimension(requirePositiveInt(texHeight, "texHeight") * scaleY, "resolvedHeight");
        }
    }

    /**
     * Allocates an intermediate FBO sized relative to the active scaled viewport (used by CRT-Royale/temporal passes).
     */
    record ViewportRelative(double scaleX, double scaleY) implements FboTargetSpec {
        /** Validates finite positive viewport-relative scale factors. */
        public ViewportRelative {
            requirePositiveDouble(scaleX, "scaleX");
            requirePositiveDouble(scaleY, "scaleY");
        }

        @Override
        public int resolveWidth(int texWidth, double viewportWidth) {
            return positiveDimension(requirePositiveDouble(viewportWidth, "viewportWidth") * scaleX, "resolvedWidth");
        }

        @Override
        public int resolveHeight(int texHeight, double viewportHeight) {
            return positiveDimension(
                    requirePositiveDouble(viewportHeight, "viewportHeight") * scaleY, "resolvedHeight");
        }
    }

    /**
     * Allocates an intermediate FBO with viewport width and source height for separable horizontal-then-vertical
     * resampling passes such as 6x6 Lanczos3.
     */
    record HorizontalViewportVerticalSource() implements FboTargetSpec {
        @Override
        public int resolveWidth(int texWidth, double viewportWidth) {
            return positiveDimension(requirePositiveDouble(viewportWidth, "viewportWidth"), "viewportWidth");
        }

        @Override
        public int resolveHeight(int texHeight, double viewportHeight) {
            return requirePositiveInt(texHeight, "texHeight");
        }
    }

    private static double requirePositiveDouble(double value, String name) {
        if (!Double.isFinite(value) || value <= 0.0) {
            throw new IllegalArgumentException(name + " must be finite and positive: " + value);
        }
        return value;
    }

    private static int requirePositiveInt(int value, String name) {
        if (value <= 0) {
            throw new IllegalArgumentException(name + " must be positive: " + value);
        }
        return value;
    }

    private static int positiveDimension(double raw, String name) {
        if (!Double.isFinite(raw) || raw <= 0.0) {
            throw new IllegalArgumentException(name + " must be finite and positive: " + raw);
        }
        return Math.max(1, (int) Math.round(raw));
    }
}
