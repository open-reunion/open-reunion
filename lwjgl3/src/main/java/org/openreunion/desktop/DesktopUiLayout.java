package org.openreunion.desktop;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.openreunion.preferences.Improvement;

/**
 * Logical-viewport panel geometry strictly for the two non-original pre-campaign Open Reunion screens
 * ({@code MEDIA_BOOTSTRAP} and {@code NEW_GAME_SETUP}).
 *
 * <p>All Original gameplay screens composite strictly inside the {@code 320x200} indexed canvas and use
 * {@code org.openreunion.ui} coordinate tables rather than logical-window panel rectangles.
 */
final class DesktopUiLayout {
    private static final float OUTER_MARGIN = 24.0f;

    private DesktopUiLayout() {}

    /** Axis-aligned UI rectangle in top-left logical viewport coordinates. */
    record UiRect(float x, float y, float width, float height) {
        UiRect {
            if (!Float.isFinite(x)
                    || !Float.isFinite(y)
                    || !Float.isFinite(width)
                    || !Float.isFinite(height)
                    || width <= 0.0f
                    || height <= 0.0f) {
                throw new IllegalArgumentException(
                        "Invalid rectangle: (" + x + ", " + y + ", " + width + ", " + height + ")");
            }
        }

        /** Returns {@code true} when {@code (px, py)} falls within this half-open top-left rectangle. */
        boolean contains(double px, double py) {
            return px >= x && px < x + width && py >= y && py < y + height;
        }

        /** Returns {@code true} when this rectangle overlaps {@code other} with strictly positive area. */
        boolean intersects(UiRect other) {
            Objects.requireNonNull(other, "other");
            return x < other.x + other.width
                    && x + width > other.x
                    && y < other.y + other.height
                    && y + height > other.y;
        }

        /** Returns the rectangle's centre X in top-left logical coordinates. */
        float centreX() {
            return x + (width * 0.5f);
        }

        /** Returns the rectangle's centre Y in top-left logical coordinates. */
        float centreY() {
            return y + (height * 0.5f);
        }

        /** Converts top-left {@code y} into bottom-up OpenGL viewport Y for rendering with height {@code height}. */
        float bottomUpY(float viewportHeight) {
            return viewportHeight - y - height;
        }
    }

    /** Layout of the original-media bootstrap and recovery screen. */
    record MediaBootstrapLayout(UiRect panel, UiRect selectButton, UiRect cancelButton, UiRect exitButton) {}

    /** Clickable Improvement row on the static New Game setup screen. */
    record ImprovementRow(Improvement improvement, UiRect rowRect, UiRect checkboxRect) {}

    /** Layout of the static New Game Improvements setup screen. */
    record NewGameSetupLayout(UiRect panel, List<ImprovementRow> rows, UiRect backButton, UiRect nextButton) {}

    static MediaBootstrapLayout mediaBootstrap(float viewportWidth, float viewportHeight) {
        UiRect panel = centredPanel(viewportWidth, viewportHeight, 740.0f, 430.0f);
        float buttonHeight = 42.0f;
        float buttonY = panel.y() + panel.height() - 68.0f;
        float gap = 14.0f;
        float selectW = Math.min(240.0f, (panel.width() - 56.0f - (gap * 2.0f)) * 0.48f);
        float secondaryW = Math.min(130.0f, (panel.width() - 56.0f - selectW - (gap * 2.0f)) * 0.5f);
        float totalW = selectW + gap + secondaryW + gap + secondaryW;
        float startX = panel.x() + ((panel.width() - totalW) * 0.5f);

        UiRect select = new UiRect(startX, buttonY, selectW, buttonHeight);
        UiRect cancel = new UiRect(select.x() + selectW + gap, buttonY, secondaryW, buttonHeight);
        UiRect exit = new UiRect(cancel.x() + secondaryW + gap, buttonY, secondaryW, buttonHeight);
        return new MediaBootstrapLayout(panel, select, cancel, exit);
    }

    static NewGameSetupLayout newGameSetup(float viewportWidth, float viewportHeight) {
        UiRect panel = centredPanel(viewportWidth, viewportHeight, 800.0f, 580.0f);
        float padX = 28.0f;
        float headerH = 68.0f;
        float footerH = 74.0f;
        float rowsAreaH = Math.max(240.0f, panel.height() - headerH - footerH);
        Improvement[] values = Improvement.values();
        float rowGap = 4.0f;
        float rowHeight = (rowsAreaH - (rowGap * (values.length - 1))) / values.length;
        float rowX = panel.x() + padX;
        float rowW = panel.width() - (padX * 2.0f);

        var rows = new ArrayList<ImprovementRow>(values.length);
        for (int i = 0; i < values.length; i++) {
            float ry = panel.y() + headerH + (i * (rowHeight + rowGap));
            float checkSize = Math.min(20.0f, rowHeight - 10.0f);
            float checkX = rowX + 12.0f;
            float checkY = ry + ((rowHeight - checkSize) * 0.5f);
            rows.add(new ImprovementRow(
                    values[i],
                    new UiRect(rowX, ry, rowW, rowHeight),
                    new UiRect(checkX, checkY, checkSize, checkSize)));
        }

        float buttonY = panel.y() + panel.height() - 58.0f;
        float buttonH = 38.0f;
        float buttonW = 156.0f;
        UiRect back = new UiRect(rowX, buttonY, buttonW, buttonH);
        UiRect next = new UiRect(panel.x() + panel.width() - padX - buttonW, buttonY, buttonW, buttonH);
        return new NewGameSetupLayout(panel, List.copyOf(rows), back, next);
    }

    private static UiRect centredPanel(float viewportWidth, float viewportHeight, float maxWidth, float maxHeight) {
        float safeW = Math.max(320.0f, viewportWidth);
        float safeH = Math.max(240.0f, viewportHeight);
        float w = Math.min(maxWidth, safeW - (OUTER_MARGIN * 2.0f));
        float h = Math.min(maxHeight, safeH - (OUTER_MARGIN * 2.0f));
        float x = (safeW - w) * 0.5f;
        float y = (safeH - h) * 0.5f;
        return new UiRect(x, y, w, h);
    }
}
