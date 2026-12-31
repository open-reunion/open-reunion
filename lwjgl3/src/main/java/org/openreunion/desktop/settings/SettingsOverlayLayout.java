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
    private static final int DEFAULT_SUB_TAB_COUNT = ScalingCategory.values().length;

    private SettingsOverlayLayout() {}

    /** Bounding rectangle paired with a top-level horizontal settings tab. */
    public record TopTabRect(SettingsTab tab, OverlayRect bounds) {}

    /** Bounding rectangle paired with a zero-based horizontal sub-tab slot. */
    public record SubTabRect(int index, OverlayRect bounds) {}

    /** Row hitbox and radio indicator geometry for one entry in the visible filter list. */
    public record FilterRowRect(OverlayRect rowBounds, OverlayRect radioBounds) {}

    /** Right-aligned stepper/bar geometry for volume rows in the {@code Audio} tab. */
    public record StepperControlRects(
            OverlayRect minusButton, OverlayRect barTrack, OverlayRect plusButton, float labelMaxX) {}

    /** Right-aligned dual-pill geometry for the {@code MOD}/{@code FM} music format row. */
    public record FormatControlRects(OverlayRect modButton, OverlayRect fmButton, float labelMaxX) {}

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
        return compute(viewportWidth, viewportHeight, rowCount, DEFAULT_SUB_TAB_COUNT);
    }

    /**
     * Computes non-overlapping overlay bounds for {@code viewportWidth x viewportHeight} and {@code rowCount} rows,
     * optionally omitting the secondary sub-tab bar (for tabs such as {@link SettingsTab#LANGUAGE}).
     */
    public static Layout compute(float viewportWidth, float viewportHeight, int rowCount, boolean includeSubTabs) {
        return compute(viewportWidth, viewportHeight, rowCount, includeSubTabs ? DEFAULT_SUB_TAB_COUNT : 0);
    }

    /**
     * Computes non-overlapping overlay bounds for {@code viewportWidth x viewportHeight}, {@code rowCount} rows, and
     * {@code subTabCount} horizontal sub-tabs (omitting the sub-tab bar when {@code subTabCount == 0}).
     */
    public static Layout compute(float viewportWidth, float viewportHeight, int rowCount, int subTabCount) {
        if (rowCount < 0) {
            throw new IllegalArgumentException("rowCount must be non-negative: " + rowCount);
        }
        if (subTabCount < 0) {
            throw new IllegalArgumentException("subTabCount must be non-negative: " + subTabCount);
        }
        boolean includeSubTabs = subTabCount > 0;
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
        float topTabGap = Math.min(8.0f, innerW * 0.02f);
        int topCount = SETTINGS_TABS.length;
        float topTabW = Math.min(116.0f, (innerW - (topTabGap * (topCount - 1))) / (float) topCount);
        topTabW = Math.max(12.0f, topTabW);
        for (int i = 0; i < topCount; i++) {
            float tx = innerX + (i * (topTabW + topTabGap));
            topTabs.add(new TopTabRect(SETTINGS_TABS[i], new OverlayRect(tx, topTabY, topTabW, topTabH)));
        }

        List<SubTabRect> subTabs;
        if (includeSubTabs) {
            var built = new ArrayList<SubTabRect>(subTabCount);
            float subTabGap = Math.min(8.0f, innerW * 0.02f);
            float subTabW = Math.min(118.0f, (innerW - (subTabGap * (subTabCount - 1))) / subTabCount);
            subTabW = Math.max(20.0f, subTabW);
            for (int i = 0; i < subTabCount; i++) {
                float sx = innerX + (i * (subTabW + subTabGap));
                built.add(new SubTabRect(i, new OverlayRect(sx, subTabY, subTabW, subTabH)));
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

    /** Computes non-overlapping right-aligned {@code [-]}, volume bar, and {@code [+]} bounds inside {@code row}. */
    public static StepperControlRects stepperControls(OverlayRect row) {
        float padR = Math.min(8.0f, row.width() * 0.03f);
        float groupW = Math.max(12.0f, Math.min(188.0f, row.width() * 0.36f));
        float groupX = row.x() + row.width() - padR - groupW;
        float btnH = Math.max(1.0f, Math.min(22.0f, row.height() * 0.72f));
        float btnY = row.y() + ((row.height() - btnH) * 0.5f);
        float gap = Math.min(6.0f, groupW * 0.04f);
        float btnW = Math.max(2.0f, Math.min(24.0f, (groupW - (gap * 2.0f)) * 0.20f));
        float barX = groupX + btnW + gap;
        float barW = Math.max(2.0f, groupW - ((btnW + gap) * 2.0f));
        float barH = Math.max(1.0f, Math.min(14.0f, btnH * 0.65f));
        float barY = row.y() + ((row.height() - barH) * 0.5f);
        var minus = new OverlayRect(groupX, btnY, btnW, btnH);
        var track = new OverlayRect(barX, barY, barW, barH);
        var plus = new OverlayRect(barX + barW + gap, btnY, btnW, btnH);
        return new StepperControlRects(minus, track, plus, Math.max(row.x(), groupX - gap));
    }

    /** Computes non-overlapping right-aligned {@code MOD} and {@code FM} pill bounds inside {@code row}. */
    public static FormatControlRects formatControls(OverlayRect row) {
        float padR = Math.min(8.0f, row.width() * 0.03f);
        float groupW = Math.max(10.0f, Math.min(116.0f, row.width() * 0.26f));
        float groupX = row.x() + row.width() - padR - groupW;
        float gap = Math.min(6.0f, groupW * 0.06f);
        float pillW = Math.max(2.0f, (groupW - gap) * 0.5f);
        float pillH = Math.max(1.0f, Math.min(22.0f, row.height() * 0.72f));
        float pillY = row.y() + ((row.height() - pillH) * 0.5f);
        var mod = new OverlayRect(groupX, pillY, pillW, pillH);
        var fm = new OverlayRect(groupX + pillW + gap, pillY, pillW, pillH);
        return new FormatControlRects(mod, fm, Math.max(row.x(), groupX - gap));
    }
}
