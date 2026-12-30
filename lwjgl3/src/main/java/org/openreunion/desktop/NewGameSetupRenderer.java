package org.openreunion.desktop;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Disposable;
import java.util.Map;
import java.util.Objects;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.preferences.Improvement;
import org.openreunion.session.projection.SessionProjection;

/**
 * Isolated pre-campaign renderer for the static {@code NEW_GAME_SETUP} eight-Improvement toggle screen.
 *
 * <p>Holds engine UI primitives ({@link ShapeRenderer}, {@link BitmapFont}) strictly quarantined outside Original
 * {@code 320x200} screen renderers.
 */
final class NewGameSetupRenderer implements Disposable {
    private static final float UI_FONT_LOGICAL_SIZE = 14.5f;
    private static final Color BG_SLATE = new Color(0.05f, 0.06f, 0.09f, 1.0f);
    private static final Color PANEL_FILL = new Color(0.11f, 0.13f, 0.19f, 1.0f);
    private static final Color PANEL_BORDER = new Color(0.28f, 0.35f, 0.48f, 1.0f);
    private static final Color ROW_FILL = new Color(0.16f, 0.20f, 0.28f, 1.0f);
    private static final Color ROW_CHECKED_FILL = new Color(0.16f, 0.28f, 0.35f, 1.0f);
    private static final Color BUTTON_FILL = new Color(0.19f, 0.25f, 0.36f, 1.0f);
    private static final Color BUTTON_PRIMARY_FILL = new Color(0.18f, 0.36f, 0.56f, 1.0f);
    private static final Color BUTTON_BORDER = new Color(0.46f, 0.58f, 0.78f, 1.0f);
    private static final Color TEXT_PRIMARY = new Color(0.92f, 0.94f, 0.98f, 1.0f);
    private static final Color TEXT_MUTED = new Color(0.74f, 0.80f, 0.88f, 1.0f);
    private static final Color TEXT_ACCENT = new Color(0.55f, 0.85f, 0.98f, 1.0f);

    private TextCatalogue textCatalogue;
    private OrthographicCamera camera;
    private SpriteBatch spriteBatch;
    private ShapeRenderer shapeRenderer;
    private BitmapFont font;
    private int activeFontDpiPercent = -1;
    private String activeFontExtraChars = "";

    NewGameSetupRenderer(TextCatalogue textCatalogue) {
        this.textCatalogue = Objects.requireNonNull(textCatalogue, "textCatalogue");
    }

    void setTextCatalogue(TextCatalogue textCatalogue) {
        this.textCatalogue = Objects.requireNonNull(textCatalogue, "textCatalogue");
    }

    void render(SessionProjection projection, int logicalW, int logicalH, int backBufferH) {
        ensureResources(logicalW, logicalH, backBufferH);
        Gdx.gl.glClearColor(BG_SLATE.r, BG_SLATE.g, BG_SLATE.b, 1.0f);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);

        DesktopUiLayout.NewGameSetupLayout layout = DesktopUiLayout.newGameSetup(logicalW, logicalH);
        DesktopUiLayout.UiRect panel = layout.panel();

        shapeRenderer.begin(ShapeRenderer.ShapeType.Filled);
        drawFilledRect(panel, PANEL_FILL, logicalH);
        for (DesktopUiLayout.ImprovementRow row : layout.rows()) {
            boolean checked = projection.improvementSelections().isEnabled(row.improvement());
            drawFilledRect(row.rowRect(), checked ? ROW_CHECKED_FILL : ROW_FILL, logicalH);
            drawFilledRect(row.checkboxRect(), checked ? TEXT_ACCENT : BG_SLATE, logicalH);
        }
        drawFilledRect(layout.backButton(), BUTTON_FILL, logicalH);
        drawFilledRect(layout.nextButton(), BUTTON_PRIMARY_FILL, logicalH);
        shapeRenderer.end();

        shapeRenderer.begin(ShapeRenderer.ShapeType.Line);
        drawRectBorder(panel, PANEL_BORDER, logicalH);
        for (DesktopUiLayout.ImprovementRow row : layout.rows()) {
            drawRectBorder(row.rowRect(), PANEL_BORDER, logicalH);
            drawRectBorder(row.checkboxRect(), BUTTON_BORDER, logicalH);
        }
        drawRectBorder(layout.backButton(), BUTTON_BORDER, logicalH);
        drawRectBorder(layout.nextButton(), BUTTON_BORDER, logicalH);
        shapeRenderer.end();

        spriteBatch.begin();
        drawWrappedText(
                textCatalogue.get(TextKey.SETUP_TITLE),
                panel.x() + 28.0f,
                panel.y() + 24.0f,
                panel.width() - 56.0f,
                TEXT_PRIMARY,
                logicalH);
        drawWrappedText(
                textCatalogue.get(TextKey.SETUP_SUBTITLE),
                panel.x() + 28.0f,
                panel.y() + 46.0f,
                panel.width() - 56.0f,
                TEXT_MUTED,
                logicalH);

        for (DesktopUiLayout.ImprovementRow row : layout.rows()) {
            boolean checked = projection.improvementSelections().isEnabled(row.improvement());
            float labelX = row.checkboxRect().x() + row.checkboxRect().width() + 12.0f;
            float labelW = row.rowRect().x() + row.rowRect().width() - labelX - 10.0f;
            String line = formatImprovementRow(textCatalogue, row.improvement());
            drawWrappedText(
                    line, labelX, row.rowRect().y() + 8.0f, labelW, checked ? TEXT_PRIMARY : TEXT_MUTED, logicalH);
        }

        drawCentredButtonText(textCatalogue.get(TextKey.SETUP_BACK), layout.backButton(), logicalH);
        drawCentredButtonText(textCatalogue.get(TextKey.SETUP_NEXT), layout.nextButton(), logicalH);
        spriteBatch.end();
    }

    static String formatImprovementRow(TextCatalogue textCatalogue, Improvement improvement) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        Objects.requireNonNull(improvement, "improvement");
        return textCatalogue.format(
                TextKey.SETUP_ROW_FORMAT,
                Map.of(
                        "name", textCatalogue.get(improvement.displayNameKey()),
                        "description", textCatalogue.get(improvement.descriptionKey())));
    }

    @Override
    public void dispose() {
        SpriteBatch batch = spriteBatch;
        ShapeRenderer shapes = shapeRenderer;
        BitmapFont uiFont = font;
        spriteBatch = null;
        shapeRenderer = null;
        font = null;
        activeFontDpiPercent = -1;
        activeFontExtraChars = "";
        DesktopResources.dispose(batch, shapes, uiFont);
    }

    private void ensureResources(int logicalW, int logicalH, int backBufferH) {
        if (camera == null) {
            camera = new OrthographicCamera();
            spriteBatch = new SpriteBatch();
            shapeRenderer = new ShapeRenderer();
        }
        camera.setToOrtho(false, logicalW, logicalH);
        camera.update();
        spriteBatch.setProjectionMatrix(camera.combined);
        shapeRenderer.setProjectionMatrix(camera.combined);

        float dpiScale = Math.clamp((float) backBufferH / (float) Math.max(1, logicalH), 1.0f, 4.0f);
        int dpiPercent = Math.round(dpiScale * 100.0f);
        String extraChars = textCatalogue.uniqueCharacters();
        if (font == null || dpiPercent != activeFontDpiPercent || !extraChars.equals(activeFontExtraChars)) {
            BitmapFont previous = font;
            font = null;
            if (previous != null) {
                DesktopResources.dispose(previous);
            }
            font = DesktopUiFont.create(UI_FONT_LOGICAL_SIZE, dpiPercent / 100.0f, extraChars);
            font.setColor(TEXT_PRIMARY);
            activeFontDpiPercent = dpiPercent;
            activeFontExtraChars = extraChars;
        }
    }

    private void drawFilledRect(DesktopUiLayout.UiRect rect, Color colour, float viewportH) {
        shapeRenderer.setColor(colour);
        shapeRenderer.rect(rect.x(), rect.bottomUpY(viewportH), rect.width(), rect.height());
    }

    private void drawRectBorder(DesktopUiLayout.UiRect rect, Color colour, float viewportH) {
        shapeRenderer.setColor(colour);
        shapeRenderer.rect(rect.x(), rect.bottomUpY(viewportH), rect.width(), rect.height());
    }

    private void drawWrappedText(
            String text, float topLeftX, float topLeftY, float targetWidth, Color colour, float viewportH) {
        font.setColor(colour);
        font.draw(spriteBatch, sanitiseUiText(text), topLeftX, viewportH - topLeftY, targetWidth, Align.left, true);
    }

    private void drawCentredButtonText(String label, DesktopUiLayout.UiRect button, float viewportH) {
        font.setColor(TEXT_PRIMARY);
        float capHeight = Math.max(10.0f, font.getCapHeight());
        float baselineTop = viewportH - (button.y() + ((button.height() - capHeight) * 0.5f));
        font.draw(
                spriteBatch,
                sanitiseUiText(label),
                button.x() + 8.0f,
                baselineTop,
                button.width() - 16.0f,
                Align.center,
                false);
    }

    private String sanitiseUiText(String text) {
        if (text.isEmpty()) {
            return text;
        }
        BitmapFont.BitmapFontData data = font != null ? font.getData() : null;
        StringBuilder out = null;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '\r') {
                if (out == null) {
                    out = new StringBuilder(text.length()).append(text, 0, i);
                }
                if (i + 1 >= text.length() || text.charAt(i + 1) != '\n') {
                    out.append('\n');
                }
                continue;
            }
            char replacement;
            if (ch == '\n') {
                replacement = '\n';
            } else if (ch == '\t') {
                replacement = ' ';
            } else if (Character.isISOControl(ch) || Character.isSurrogate(ch)) {
                replacement = '?';
            } else if (data != null && data.getGlyph(ch) != null) {
                replacement = ch;
            } else if (data == null && ch >= 32 && ch <= 126) {
                replacement = ch;
            } else if (ch == '\u2014' || ch == '\u2013') {
                replacement = '-';
            } else {
                replacement = '?';
            }
            if (replacement != ch) {
                if (out == null) {
                    out = new StringBuilder(text.length()).append(text, 0, i);
                }
                out.append(replacement);
            } else if (out != null) {
                out.append(ch);
            }
        }
        return out != null ? out.toString() : text;
    }
}
