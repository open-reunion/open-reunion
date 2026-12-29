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
import org.openreunion.media.admission.MediaRejection;
import org.openreunion.session.projection.MediaStateProjection;
import org.openreunion.session.projection.SessionProjection;

/**
 * Isolated pre-campaign renderer for the {@code MEDIA_BOOTSTRAP} directory admission and runtime recovery screen.
 *
 * <p>Holds engine UI primitives ({@link ShapeRenderer}, {@link BitmapFont}) strictly quarantined outside Original
 * {@code 320x200} screen renderers.
 */
final class MediaBootstrapRenderer implements Disposable {
    private static final float UI_FONT_LOGICAL_SIZE = 14.5f;
    private static final Color BG_SLATE = new Color(0.05f, 0.06f, 0.09f, 1.0f);
    private static final Color PANEL_FILL = new Color(0.11f, 0.13f, 0.19f, 1.0f);
    private static final Color PANEL_BORDER = new Color(0.28f, 0.35f, 0.48f, 1.0f);
    private static final Color ROW_FILL = new Color(0.16f, 0.20f, 0.28f, 1.0f);
    private static final Color BUTTON_FILL = new Color(0.19f, 0.25f, 0.36f, 1.0f);
    private static final Color BUTTON_PRIMARY_FILL = new Color(0.18f, 0.36f, 0.56f, 1.0f);
    private static final Color BUTTON_BORDER = new Color(0.46f, 0.58f, 0.78f, 1.0f);
    private static final Color NOTICE_FILL = new Color(0.28f, 0.13f, 0.13f, 1.0f);
    private static final Color NOTICE_BORDER = new Color(0.75f, 0.32f, 0.32f, 1.0f);
    private static final Color TEXT_PRIMARY = new Color(0.92f, 0.94f, 0.98f, 1.0f);
    private static final Color TEXT_MUTED = new Color(0.74f, 0.80f, 0.88f, 1.0f);
    private static final Color TEXT_WARN = new Color(1.0f, 0.75f, 0.65f, 1.0f);

    private TextCatalogue textCatalogue;
    private OrthographicCamera camera;
    private SpriteBatch spriteBatch;
    private ShapeRenderer shapeRenderer;
    private BitmapFont font;
    private int activeFontDpiPercent = -1;
    private String activeFontExtraChars = "";

    MediaBootstrapRenderer(TextCatalogue textCatalogue) {
        this.textCatalogue = Objects.requireNonNull(textCatalogue, "textCatalogue");
    }

    void setTextCatalogue(TextCatalogue textCatalogue) {
        this.textCatalogue = Objects.requireNonNull(textCatalogue, "textCatalogue");
    }

    void render(
            SessionProjection projection,
            String statusBanner,
            boolean chooserPending,
            boolean canRetry,
            int logicalW,
            int logicalH,
            int backBufferH) {
        ensureResources(logicalW, logicalH, backBufferH);
        Gdx.gl.glClearColor(BG_SLATE.r, BG_SLATE.g, BG_SLATE.b, 1.0f);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);

        DesktopUiLayout.MediaBootstrapLayout layout = DesktopUiLayout.mediaBootstrap(logicalW, logicalH);
        DesktopUiLayout.UiRect panel = layout.panel();
        DesktopUiLayout.UiRect messageBox =
                new DesktopUiLayout.UiRect(panel.x() + 28.0f, panel.y() + 106.0f, panel.width() - 56.0f, 184.0f);

        boolean hasRejection = projection.mediaState() instanceof MediaStateProjection.Rejected;
        shapeRenderer.begin(ShapeRenderer.ShapeType.Filled);
        drawFilledRect(panel, PANEL_FILL, logicalH);
        drawFilledRect(messageBox, hasRejection ? NOTICE_FILL : ROW_FILL, logicalH);
        drawFilledRect(layout.selectButton(), BUTTON_PRIMARY_FILL, logicalH);
        drawFilledRect(layout.cancelButton(), BUTTON_FILL, logicalH);
        drawFilledRect(layout.exitButton(), BUTTON_FILL, logicalH);
        shapeRenderer.end();

        shapeRenderer.begin(ShapeRenderer.ShapeType.Line);
        drawRectBorder(panel, PANEL_BORDER, logicalH);
        drawRectBorder(messageBox, hasRejection ? NOTICE_BORDER : PANEL_BORDER, logicalH);
        drawRectBorder(layout.selectButton(), BUTTON_BORDER, logicalH);
        drawRectBorder(layout.cancelButton(), BUTTON_BORDER, logicalH);
        drawRectBorder(layout.exitButton(), BUTTON_BORDER, logicalH);
        shapeRenderer.end();

        spriteBatch.begin();
        drawWrappedText(
                textCatalogue.get(TextKey.BOOTSTRAP_TITLE),
                panel.x() + 28.0f,
                panel.y() + 28.0f,
                panel.width() - 56.0f,
                TEXT_PRIMARY,
                logicalH);
        drawWrappedText(
                textCatalogue.get(TextKey.BOOTSTRAP_SUBTITLE),
                panel.x() + 28.0f,
                panel.y() + 56.0f,
                panel.width() - 56.0f,
                TEXT_MUTED,
                logicalH);

        String stateMessage = describeMediaState(projection.mediaState(), textCatalogue);
        boolean duplicatesRejection = projection.mediaState() instanceof MediaStateProjection.Rejected rejected
                && statusBanner.equals(rejected.rejection().detail());
        if (!statusBanner.isBlank() && !duplicatesRejection) {
            stateMessage = stateMessage + "\n\n" + statusBanner;
        }
        drawWrappedText(
                stateMessage,
                messageBox.x() + 14.0f,
                messageBox.y() + 18.0f,
                messageBox.width() - 28.0f,
                hasRejection ? TEXT_WARN : TEXT_PRIMARY,
                logicalH);

        String selectLabel = chooserPending
                ? textCatalogue.get(TextKey.BOOTSTRAP_SELECTING_DIR)
                : textCatalogue.get(TextKey.BOOTSTRAP_SELECT_DIR);
        drawCentredButtonText(selectLabel, layout.selectButton(), logicalH);
        drawCentredButtonText(
                canRetry ? textCatalogue.get(TextKey.BOOTSTRAP_RETRY) : textCatalogue.get(TextKey.BOOTSTRAP_CANCEL),
                layout.cancelButton(),
                logicalH);
        drawCentredButtonText(textCatalogue.get(TextKey.BOOTSTRAP_EXIT), layout.exitButton(), logicalH);
        spriteBatch.end();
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

    private static String describeMediaState(MediaStateProjection mediaState, TextCatalogue textCatalogue) {
        return switch (mediaState) {
            case MediaStateProjection.NotSelected(String expectedRecipeId, int expectedRecipeRevision) ->
                textCatalogue.format(
                        TextKey.BOOTSTRAP_STATUS_NOT_SELECTED,
                        Map.of("recipe", expectedRecipeId, "revision", expectedRecipeRevision));
            case MediaStateProjection.Rejected(MediaRejection rejection) -> {
                if (rejection.relativePath().isBlank()) {
                    yield textCatalogue.format(
                            TextKey.BOOTSTRAP_STATUS_REJECTED,
                            Map.of("reason", rejection.reason(), "detail", rejection.detail()));
                }
                yield textCatalogue.format(
                        TextKey.BOOTSTRAP_STATUS_REJECTED_AT,
                        Map.of(
                                "reason", rejection.reason(),
                                "path", rejection.relativePath(),
                                "detail", rejection.detail()));
            }
            case MediaStateProjection.Admitted(
                    String recipeId,
                    int recipeRevision,
                    String editionLabel,
                    var _,
                    int walkedEntryCount,
                    boolean _) ->
                textCatalogue.format(
                        TextKey.BOOTSTRAP_STATUS_ADMITTED,
                        Map.of(
                                "edition", editionLabel,
                                "recipe", recipeId,
                                "revision", recipeRevision,
                                "count", walkedEntryCount));
        };
    }
}
