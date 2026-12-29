package org.openreunion.desktop.settings;

import java.util.ArrayList;
import java.util.List;
import org.openreunion.desktop.scaling.ScalingCategory;

/**
 * Pure logical-viewport geometry calculator for the translucent {@code F12} Settings overlay.
 *
 * <p>Centres a compact {@code 640x416} panel with generous outer margins ({@code 180 px} left/right and {@code 192 px}
 * top at {@code 1000x700}) so the full {@code 320x49} top chrome and live scene edges remain unobstructed while fitting
 * up to {@code 8} rows inside the {@code Experimental} sub-tab without clipping.
 */
public final class SettingsOverlayLayout {
    private static final float OUTER_MARGIN = 24.0f;
    private static final float MAX_PANEL_WIDTH = 640.0f;
    private static final float MAX_PANEL_HEIGHT = 416.0f;
    private static final float TOP_CHROME_CLEARANCE_BIAS = 50.0f;
    private static final float CHROME_BIAS_MIN_VIEWPORT_H = 480.0f;
    private static final int MAX_ROW_SLOTS = 8;
    private static final SettingsTab[] SETTINGS_TABS = SettingsTab.values();
    private static final ScalingCategory[] SCALING_CATEGORIES = ScalingCategory.values();

    private SettingsOverlayLayout() {}

    /** Bounding rectangle paired with a top-level horizontal settings tab. */
    public record TopTabRect(SettingsTab tab, OverlayRect bounds) {}

    /** Bounding rectangle paired with a horizontal scaling-category sub-tab. */
    public record SubTabRect(ScalingCategory category, OverlayRect bounds) {}

    /** Row hitbox and radio indicator geometry for one entry in the visible filter list. */
    public record FilterRowRect(OverlayRect rowBounds, OverlayRect radioBounds) {}

    /** Complete non-overlapping logical viewport layout computed for one Settings overlay frame. */
    public record Layout(
            OverlayRect panel,
            float padX,
            float headerY,
            float dividerY,
            float footerLineY,
            List<TopTabRect> topTabs,
            List<SubTabRect> subTabs,
            List<FilterRowRect> rows,
            OverlayRect closeButton) {}

    /** Computes non-overlapping overlay bounds for {@code viewportWidth x viewportHeight} including sub-tabs. */
    public static Layout compute(float viewportWidth, float viewportHeight, int rowCount) {
        return compute(viewportWidth, viewportHeight, rowCount, true);
    }

    /**
     * Computes non-overlapping overlay bounds for {@code viewportWidth x viewportHeight} and {@code rowCount} rows,
     * optionally omitting the secondary sub-tab bar (for tabs such as {@link SettingsTab#LANGUAGE}).
     */
    public static Layout compute(float viewportWidth, float viewportHeight, int rowCount, boolean includeSubTabs) {
        if (rowCount < 0) {
            throw new IllegalArgumentException("rowCount must be non-negative: " + rowCount);
        }
        float safeW = Math.max(80.0f, Float.isFinite(viewportWidth) ? viewportWidth : 320.0f);
        float safeH = Math.max(80.0f, Float.isFinite(viewportHeight) ? viewportHeight : 200.0f);
        float marginX = Math.min(OUTER_MARGIN, Math.max(4.0f, safeW * 0.04f));
        float marginY = Math.min(OUTER_MARGIN, Math.max(4.0f, safeH * 0.04f));
        float w = Math.min(MAX_PANEL_WIDTH, safeW - (marginX * 2.0f));
        float h = Math.min(MAX_PANEL_HEIGHT, safeH - (marginY * 2.0f));
        float x = (safeW - w) * 0.5f;
        float centredY = (safeH - h) * 0.5f;
        float yBias = safeH >= CHROME_BIAS_MIN_VIEWPORT_H ? TOP_CHROME_CLEARANCE_BIAS : 0.0f;
        float maxY = Math.max(marginY, safeH - marginY - h);
        float y = Math.min(maxY, Math.max(marginY, centredY + yBias));
        var panel = new OverlayRect(x, y, w, h);

        float padX = Math.min(20.0f, w * 0.05f);
        float innerX = x + padX;
        float innerW = Math.max(40.0f, w - (padX * 2.0f));

        float scaleY = h / MAX_PANEL_HEIGHT;
        float headerY = y + Math.max(4.0f, 12.0f * scaleY);
        float topTabY = Math.max(headerY + 14.0f, y + (38.0f * scaleY));
        float topTabH = Math.max(12.0f, 26.0f * scaleY);
        float dividerY = Math.max(topTabY + topTabH + 2.0f, y + (69.0f * scaleY));
        float subTabY = Math.max(dividerY + 2.0f, y + (75.0f * scaleY));
        float subTabH = Math.max(12.0f, 24.0f * scaleY);
        float rowsTopY = includeSubTabs
                ? Math.max(subTabY + subTabH + 3.0f, y + (105.0f * scaleY))
                : Math.max(dividerY + 6.0f, y + (78.0f * scaleY));
        float footerH = Math.max(22.0f, 48.0f * scaleY);
        float footerLineY = (y + h) - footerH;

        var topTabs = new ArrayList<TopTabRect>(SETTINGS_TABS.length);
        float topTabGap = 8.0f;
        float topTabW =
                Math.min(116.0f, (innerW - (topTabGap * (SETTINGS_TABS.length - 1))) / (float) SETTINGS_TABS.length);
        topTabW = Math.max(36.0f, topTabW);
        for (int i = 0; i < SETTINGS_TABS.length; i++) {
            float tx = innerX + (i * (topTabW + topTabGap));
            topTabs.add(new TopTabRect(SETTINGS_TABS[i], new OverlayRect(tx, topTabY, topTabW, topTabH)));
        }

        List<SubTabRect> subTabs;
        if (includeSubTabs) {
            var built = new ArrayList<SubTabRect>(SCALING_CATEGORIES.length);
            float subTabGap = Math.min(8.0f, innerW * 0.02f);
            int subCount = SCALING_CATEGORIES.length;
            float subTabW = Math.min(118.0f, (innerW - (subTabGap * (subCount - 1))) / subCount);
            subTabW = Math.max(20.0f, subTabW);
            for (int i = 0; i < subCount; i++) {
                float sx = innerX + (i * (subTabW + subTabGap));
                built.add(new SubTabRect(SCALING_CATEGORIES[i], new OverlayRect(sx, subTabY, subTabW, subTabH)));
            }
            subTabs = List.copyOf(built);
        } else {
            subTabs = List.of();
        }

        float availableRowsH = Math.max(18.0f, (footerLineY - (8.0f * scaleY)) - rowsTopY);
        float rowGap = Math.max(2.0f, 4.0f * scaleY);
        int slotDivisor = Math.max(MAX_ROW_SLOTS, rowCount);
        float rowH = Math.max(1.5f, (availableRowsH - (rowGap * (slotDivisor - 1))) / slotDivisor);
        var rows = new ArrayList<FilterRowRect>(rowCount);
        for (int i = 0; i < rowCount; i++) {
            float ry = rowsTopY + (i * (rowH + rowGap));
            float radioSize = Math.max(1.0f, Math.min(14.0f, rowH * 0.55f));
            float rx = innerX + Math.min(10.0f, innerW * 0.04f);
            float radioY = ry + ((rowH - radioSize) * 0.5f);
            rows.add(new FilterRowRect(
                    new OverlayRect(innerX, ry, innerW, rowH), new OverlayRect(rx, radioY, radioSize, radioSize)));
        }

        float closeW = Math.max(36.0f, Math.min(100.0f, innerW * 0.25f));
        float closeH = Math.max(12.0f, Math.min(28.0f, footerH - (10.0f * scaleY)));
        float closeX = x + w - padX - closeW;
        float closeY = footerLineY + ((footerH - closeH) * 0.5f);
        var closeButton = new OverlayRect(closeX, closeY, closeW, closeH);

        return new Layout(
                panel,
                padX,
                headerY,
                dividerY,
                footerLineY,
                List.copyOf(topTabs),
                List.copyOf(subTabs),
                List.copyOf(rows),
                closeButton);
    }
}
