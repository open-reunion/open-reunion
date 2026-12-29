package org.openreunion.ui.screen.colony;

import org.openreunion.ui.hit.PackedHitRect;

/** Pure Colony Surface minimap scaling, border outline, viewport box, and click-to-scroll geometry. */
public record SurfaceRadarGeometry(int mapWidth, int mapHeight, int scale, int radarX, int radarY) {
    public SurfaceRadarGeometry {
        if (mapWidth < 14 || mapHeight < 9) {
            throw new IllegalArgumentException("Map must be at least 14x9 tiles, got " + mapWidth + "x" + mapHeight);
        }
        if (scale != 1 && scale != 2) {
            throw new IllegalArgumentException("Radar scale must be 1 or 2: " + scale);
        }
    }

    /** Computes canonical Radar layout for a surface map of {@code mapWidth x mapHeight} tiles. */
    public static SurfaceRadarGeometry forMapSize(int mapWidth, int mapHeight) {
        int scale = (mapWidth < 46 && mapHeight < 31) ? 2 : 1;
        int radarX = ((90 - (mapWidth * scale)) / 2) + 1;
        int radarY = ((60 - (mapHeight * scale)) / 2) + 139;
        return new SurfaceRadarGeometry(mapWidth, mapHeight, scale, radarX, radarY);
    }

    /** Returns the 0-based {@code 0xA0} 1px border outline enclosing the radar pixels. */
    public PackedHitRect borderOutlineZeroBased() {
        return PackedHitRect.of(radarX - 1, radarY - 1, (mapWidth * scale) + 2, (mapHeight * scale) + 2);
    }

    /** Returns the 0-based {@code 0x70} 1px viewport rectangle inside the radar for {@code (scrollX, scrollY)}. */
    public PackedHitRect viewportBoxZeroBased(int scrollX, int scrollY) {
        return PackedHitRect.of(radarX + (scrollX * scale), radarY + (scrollY * scale), 14 * scale, 9 * scale);
    }

    /** Computes clamped top-left viewport scroll X for a Radar click at scene X. */
    public int scrollXForClick(int sceneX) {
        int tileX = ((sceneX - radarX) / scale) - 7;
        return Math.clamp(tileX, 0, Math.max(0, mapWidth - 14));
    }

    /** Computes clamped top-left viewport scroll Y for a Radar click at scene Y. */
    public int scrollYForClick(int sceneY) {
        int tileY = ((sceneY - radarY) / scale) - 4;
        return Math.clamp(tileY, 0, Math.max(0, mapHeight - 9));
    }
}
