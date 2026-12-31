package org.openreunion.desktop.settings.render;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Disposable;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.openreunion.desktop.DesktopUiFont;
import org.openreunion.desktop.scaling.ScalingCategory;
import org.openreunion.desktop.scaling.ScalingFilterDescriptor;
import org.openreunion.desktop.settings.AudioOption;
import org.openreunion.desktop.settings.GameplayOption;
import org.openreunion.desktop.settings.GameplaySubTab;
import org.openreunion.desktop.settings.GraphicsFilterOption;
import org.openreunion.desktop.settings.LanguageOption;
import org.openreunion.desktop.settings.OverlayRect;
import org.openreunion.desktop.settings.SettingsOverlayLayout;
import org.openreunion.desktop.settings.SettingsOverlaySnapshot;
import org.openreunion.desktop.settings.SettingsOverlayView;
import org.openreunion.desktop.settings.SettingsTab;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.preferences.MusicFormat;

/**
 * Translucent OpenGL overlay renderer matching {@code MediaBootstrapRenderer} and {@code NewGameSetupRenderer}.
 *
 * <p>Quarantined inside {@code org.openreunion.desktop.settings.render} and never invoked when the overlay is closed so
 * normal gameplay keeps zero post-blit draw calls.
 */
public final class GlSettingsOverlayRenderer implements SettingsOverlayView, Disposable {
    private static final float TITLE_FONT_LOGICAL_SIZE = 14.0f;
    private static final float DETAIL_FONT_LOGICAL_SIZE = 11.5f;
    static final float FOOTER_TWO_LINE_MIN_HEIGHT = 42.0f;
    private static final float FOOTER_MIN_LINE_PITCH = 16.0f;
    private static final float FOOTER_MIN_TOP_PADDING = 4.0f;

    /** Top-left line-box placement for the one- or two-line settings overlay footer. */
    record FooterTextLayout(float primaryY, boolean showSecondary, float secondaryY) {}

    // 70% opacity (30% see-through background visibility) with light child tints so stacked controls stay translucent.
    private static final Color PANEL_FILL = new Color(0.11f, 0.13f, 0.19f, 0.70f);
    private static final Color PANEL_BORDER = new Color(0.28f, 0.35f, 0.48f, 0.96f);
    private static final Color TAB_ACTIVE_FILL = new Color(0.22f, 0.44f, 0.68f, 0.36f);
    private static final Color SUBTAB_ACTIVE_FILL = new Color(0.20f, 0.40f, 0.56f, 0.36f);
    private static final Color SUBTAB_HOVER_FILL = new Color(0.28f, 0.42f, 0.62f, 0.28f);
    private static final Color SUBTAB_IDLE_FILL = new Color(0.22f, 0.30f, 0.44f, 0.18f);
    private static final Color ROW_FILL = new Color(0.20f, 0.26f, 0.38f, 0.18f);
    private static final Color ROW_HOVER_FILL = new Color(0.26f, 0.38f, 0.54f, 0.28f);
    private static final Color ROW_SELECTED_FILL = new Color(0.20f, 0.42f, 0.56f, 0.34f);
    private static final Color ROW_DISABLED_FILL = new Color(0.14f, 0.18f, 0.26f, 0.12f);
    private static final Color RADIO_WELL_FILL = new Color(0.05f, 0.06f, 0.09f, 0.80f);
    private static final Color VOLUME_BAR_FILL = new Color(0.18f, 0.48f, 0.68f, 0.92f);
    private static final Color VOLUME_BAR_MUTED_FILL = new Color(0.22f, 0.26f, 0.34f, 0.85f);
    private static final Color BUTTON_FILL = new Color(0.24f, 0.34f, 0.50f, 0.30f);
    private static final Color BUTTON_HOVER_FILL = new Color(0.30f, 0.44f, 0.64f, 0.42f);
    private static final Color BUTTON_BORDER = new Color(0.46f, 0.58f, 0.78f, 0.96f);
    private static final Color DISABLED_BORDER = new Color(0.28f, 0.35f, 0.48f, 0.68f);
    private static final Color TEXT_PRIMARY = new Color(0.92f, 0.94f, 0.98f, 1.0f);
    private static final Color TEXT_MUTED = new Color(0.74f, 0.80f, 0.88f, 1.0f);
    private static final Color TEXT_DISABLED = new Color(0.56f, 0.62f, 0.72f, 1.0f);
    private static final Color TEXT_ACCENT = new Color(0.55f, 0.85f, 0.98f, 1.0f);

    /** Supplies native-DPI UI {@link BitmapFont} instances inside the quarantined overlay renderer. */
    @FunctionalInterface
    public interface FontFactory {
        BitmapFont create(float logicalSize, float dpiScale);

        /** Supplies a native-DPI UI {@link BitmapFont} including glyphs for {@code extraCharacters}. */
        default BitmapFont create(float logicalSize, float dpiScale, CharSequence extraCharacters) {
            return create(logicalSize, dpiScale);
        }
    }

    private static final FontFactory DEFAULT_FONT_FACTORY = new FontFactory() {
        @Override
        public BitmapFont create(float logicalSize, float dpiScale) {
            return DesktopUiFont.create(logicalSize, dpiScale);
        }

        @Override
        public BitmapFont create(float logicalSize, float dpiScale, CharSequence extraCharacters) {
            return DesktopUiFont.create(logicalSize, dpiScale, extraCharacters);
        }
    };

    private final FontFactory fontFactory;
    private TextCatalogue textCatalogue;
    private OrthographicCamera camera;
    private SpriteBatch spriteBatch;
    private ShapeRenderer shapeRenderer;
    private BitmapFont titleFont;
    private BitmapFont detailFont;
    private int activeFontDpiPercent = -1;
    private String activeFontExtraChars = "";

    /** Creates an overlay renderer backed by {@link DesktopUiFont} and key-echo fallback text. */
    public GlSettingsOverlayRenderer() {
        this(DEFAULT_FONT_FACTORY, TextCatalogue.keyEcho());
    }

    /** Creates an overlay renderer backed by {@link DesktopUiFont} and {@code textCatalogue}. */
    public GlSettingsOverlayRenderer(TextCatalogue textCatalogue) {
        this(DEFAULT_FONT_FACTORY, textCatalogue);
    }

    /** Creates an overlay renderer with an explicit native-DPI font factory and localised {@code textCatalogue}. */
    public GlSettingsOverlayRenderer(FontFactory fontFactory, TextCatalogue textCatalogue) {
        this.fontFactory = Objects.requireNonNull(fontFactory, "fontFactory");
        this.textCatalogue = Objects.requireNonNull(textCatalogue, "textCatalogue");
    }

    @Override
    public void setTextCatalogue(TextCatalogue textCatalogue) {
        this.textCatalogue = Objects.requireNonNull(textCatalogue, "textCatalogue");
    }

    @Override
    public void render(SettingsOverlaySnapshot snapshot, int logicalW, int logicalH, int backBufferH) {
        Objects.requireNonNull(snapshot, "snapshot");
        if (!snapshot.open() || Gdx.gl == null) {
            return;
        }
        int safeLw = Math.max(1, logicalW);
        int safeLh = Math.max(1, logicalH);
        ensureResources(safeLw, safeLh, backBufferH);

        SettingsTab activeTab = snapshot.activeTab();
        List<GraphicsFilterOption> options = snapshot.visibleOptions();
        List<GameplayOption> gameplayOptions = snapshot.gameplayOptions();
        List<AudioOption> audioOptions = snapshot.audioOptions();
        List<LanguageOption> languages = snapshot.languageOptions();
        int rowCount = switch (activeTab) {
            case GAMEPLAY -> gameplayOptions.size();
            case GRAPHICS -> options.size();
            case AUDIO -> audioOptions.size();
            case LANGUAGE -> languages.size();
        };
        int subTabCount = switch (activeTab) {
            case GAMEPLAY -> GameplaySubTab.values().length;
            case GRAPHICS -> ScalingCategory.values().length;
            case AUDIO, LANGUAGE -> 0;
        };
        SettingsOverlayLayout.Layout layout = SettingsOverlayLayout.compute(safeLw, safeLh, rowCount, subTabCount);
        OverlayRect panel = layout.panel();

        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        try {
            shapeRenderer.begin(ShapeRenderer.ShapeType.Filled);
            drawFilledRect(panel, PANEL_FILL, safeLh);

            for (int i = 0; i < layout.topTabs().size(); i++) {
                var topTab = layout.topTabs().get(i);
                Color fill;
                if (topTab.tab() == snapshot.activeTab()) {
                    fill = TAB_ACTIVE_FILL;
                } else if (i == snapshot.hoveredTopTabIndex()) {
                    fill = SUBTAB_HOVER_FILL;
                } else {
                    fill = SUBTAB_IDLE_FILL;
                }
                drawFilledRect(topTab.bounds(), fill, safeLh);
            }
            for (int i = 0; i < layout.subTabs().size(); i++) {
                var subTab = layout.subTabs().get(i);
                Color fill;
                if (isActiveSubTab(snapshot, subTab.index())) {
                    fill = SUBTAB_ACTIVE_FILL;
                } else if (i == snapshot.hoveredSubTabIndex()) {
                    fill = SUBTAB_HOVER_FILL;
                } else {
                    fill = SUBTAB_IDLE_FILL;
                }
                drawFilledRect(subTab.bounds(), fill, safeLh);
            }
            for (int i = 0; i < layout.rows().size(); i++) {
                var row = layout.rows().get(i);
                switch (activeTab) {
                    case GRAPHICS -> {
                        boolean selectable = options.get(i).selectable();
                        boolean selected = isSelectedOption(options.get(i), snapshot);
                        Color rowFill = rowFillColour(selectable, selected, i == snapshot.hoveredRowIndex());
                        drawFilledRect(row.rowBounds(), rowFill, safeLh);
                        drawFilledRadio(row.radioBounds(), selected, safeLh);
                    }
                    case GAMEPLAY -> {
                        GameplayOption option = gameplayOptions.get(i);
                        boolean focused = i == snapshot.focusedGameplayRowIndex();
                        boolean hovered = i == snapshot.hoveredRowIndex();
                        Color rowFill =
                                focused || hovered ? ROW_HOVER_FILL : (option.enabled() ? ROW_SELECTED_FILL : ROW_FILL);
                        drawFilledRect(row.rowBounds(), rowFill, safeLh);
                        drawFilledCheckbox(row.radioBounds(), option.enabled(), safeLh);
                    }
                    case AUDIO -> {
                        AudioOption option = audioOptions.get(i);
                        boolean focused = i == snapshot.focusedAudioRowIndex();
                        boolean hovered = i == snapshot.hoveredRowIndex();
                        switch (option) {
                            case AudioOption.Toggle toggle -> {
                                Color rowFill = focused || hovered
                                        ? ROW_HOVER_FILL
                                        : (toggle.enabled() ? ROW_SELECTED_FILL : ROW_FILL);
                                drawFilledRect(row.rowBounds(), rowFill, safeLh);
                                drawFilledCheckbox(row.radioBounds(), toggle.enabled(), safeLh);
                            }
                            case AudioOption.Volume volume -> {
                                Color rowFill = focused || hovered ? ROW_HOVER_FILL : ROW_FILL;
                                drawFilledRect(row.rowBounds(), rowFill, safeLh);
                                var controls = SettingsOverlayLayout.stepperControls(row.rowBounds());
                                drawFilledRect(controls.minusButton(), BUTTON_FILL, safeLh);
                                drawFilledRect(controls.plusButton(), BUTTON_FILL, safeLh);
                                drawFilledRect(controls.barTrack(), RADIO_WELL_FILL, safeLh);
                                if (volume.percent() > 0) {
                                    float fillW =
                                            Math.max(1.0f, controls.barTrack().width() * (volume.percent() / 100.0f));
                                    var barFill = new OverlayRect(
                                            controls.barTrack().x(),
                                            controls.barTrack().y(),
                                            fillW,
                                            controls.barTrack().height());
                                    drawFilledRect(
                                            barFill, volume.muted() ? VOLUME_BAR_MUTED_FILL : VOLUME_BAR_FILL, safeLh);
                                }
                            }
                            case AudioOption.Format format -> {
                                Color rowFill = focused || hovered ? ROW_HOVER_FILL : ROW_FILL;
                                drawFilledRect(row.rowBounds(), rowFill, safeLh);
                                var controls = SettingsOverlayLayout.formatControls(row.rowBounds());
                                drawFilledRect(
                                        controls.modButton(),
                                        format.activeFormat() == MusicFormat.MOD ? TAB_ACTIVE_FILL : BUTTON_FILL,
                                        safeLh);
                                drawFilledRect(
                                        controls.fmButton(),
                                        format.activeFormat() == MusicFormat.FM ? TAB_ACTIVE_FILL : BUTTON_FILL,
                                        safeLh);
                            }
                        }
                    }
                    case LANGUAGE -> {
                        boolean selected = languages.get(i).localeCode().equals(snapshot.activeLanguage());
                        Color rowFill = rowFillColour(true, selected, i == snapshot.hoveredRowIndex());
                        drawFilledRect(row.rowBounds(), rowFill, safeLh);
                        drawFilledRadio(row.radioBounds(), selected, safeLh);
                    }
                }
            }
            drawFilledRect(layout.closeButton(), snapshot.closeHovered() ? BUTTON_HOVER_FILL : BUTTON_FILL, safeLh);
            shapeRenderer.end();

            shapeRenderer.begin(ShapeRenderer.ShapeType.Line);
            drawRectBorder(panel, PANEL_BORDER, safeLh);
            drawLine(
                    panel.x() + layout.padX(),
                    layout.dividerY(),
                    panel.x() + panel.width() - layout.padX(),
                    layout.dividerY(),
                    PANEL_BORDER,
                    safeLh);
            drawLine(
                    panel.x() + layout.padX(),
                    layout.footerLineY(),
                    panel.x() + panel.width() - layout.padX(),
                    layout.footerLineY(),
                    PANEL_BORDER,
                    safeLh);

            for (var topTab : layout.topTabs()) {
                drawRectBorder(
                        topTab.bounds(), topTab.tab() == snapshot.activeTab() ? BUTTON_BORDER : PANEL_BORDER, safeLh);
            }
            for (var subTab : layout.subTabs()) {
                Color border = isActiveSubTab(snapshot, subTab.index()) ? TEXT_ACCENT : PANEL_BORDER;
                drawRectBorder(subTab.bounds(), border, safeLh);
            }
            for (int i = 0; i < layout.rows().size(); i++) {
                var row = layout.rows().get(i);
                switch (activeTab) {
                    case GRAPHICS -> {
                        boolean selectable = options.get(i).selectable();
                        boolean selected = isSelectedOption(options.get(i), snapshot);
                        drawRectBorder(row.rowBounds(), rowBorderColour(selectable, selected), safeLh);
                        drawRadioBorder(row.radioBounds(), selectable, selected, safeLh);
                    }
                    case GAMEPLAY -> {
                        GameplayOption option = gameplayOptions.get(i);
                        boolean focused = i == snapshot.focusedGameplayRowIndex();
                        drawRectBorder(
                                row.rowBounds(), focused || option.enabled() ? BUTTON_BORDER : PANEL_BORDER, safeLh);
                        drawRectBorder(
                                row.radioBounds(), option.enabled() || focused ? TEXT_ACCENT : BUTTON_BORDER, safeLh);
                    }
                    case AUDIO -> {
                        AudioOption option = audioOptions.get(i);
                        boolean focused = i == snapshot.focusedAudioRowIndex();
                        switch (option) {
                            case AudioOption.Toggle toggle -> {
                                drawRectBorder(
                                        row.rowBounds(),
                                        focused || toggle.enabled() ? BUTTON_BORDER : PANEL_BORDER,
                                        safeLh);
                                drawRectBorder(
                                        row.radioBounds(),
                                        toggle.enabled() || focused ? TEXT_ACCENT : BUTTON_BORDER,
                                        safeLh);
                            }
                            case AudioOption.Volume volume -> {
                                drawRectBorder(row.rowBounds(), focused ? BUTTON_BORDER : PANEL_BORDER, safeLh);
                                var controls = SettingsOverlayLayout.stepperControls(row.rowBounds());
                                Color controlBorder = volume.muted() ? DISABLED_BORDER : BUTTON_BORDER;
                                drawRectBorder(controls.minusButton(), controlBorder, safeLh);
                                drawRectBorder(controls.barTrack(), controlBorder, safeLh);
                                drawRectBorder(controls.plusButton(), controlBorder, safeLh);
                            }
                            case AudioOption.Format format -> {
                                drawRectBorder(row.rowBounds(), focused ? BUTTON_BORDER : PANEL_BORDER, safeLh);
                                var controls = SettingsOverlayLayout.formatControls(row.rowBounds());
                                drawRectBorder(
                                        controls.modButton(),
                                        format.activeFormat() == MusicFormat.MOD ? TEXT_ACCENT : PANEL_BORDER,
                                        safeLh);
                                drawRectBorder(
                                        controls.fmButton(),
                                        format.activeFormat() == MusicFormat.FM ? TEXT_ACCENT : PANEL_BORDER,
                                        safeLh);
                            }
                        }
                    }
                    case LANGUAGE -> {
                        boolean selected = languages.get(i).localeCode().equals(snapshot.activeLanguage());
                        drawRectBorder(row.rowBounds(), rowBorderColour(true, selected), safeLh);
                        drawRadioBorder(row.radioBounds(), true, selected, safeLh);
                    }
                }
            }
            drawRectBorder(layout.closeButton(), BUTTON_BORDER, safeLh);
            shapeRenderer.end();

            spriteBatch.begin();
            float innerX = panel.x() + layout.padX();
            float innerW = Math.max(20.0f, panel.width() - (layout.padX() * 2.0f));
            drawTruncatedLine(
                    titleFont,
                    textCatalogue.get(TextKey.SETTINGS_TITLE),
                    innerX,
                    layout.headerY(),
                    innerW * 0.65f,
                    TEXT_PRIMARY,
                    safeLh);
            drawAlignedLine(
                    detailFont,
                    textCatalogue.get(TextKey.SETTINGS_CLOSE_HINT),
                    innerX + (innerW * 0.5f),
                    layout.headerY() + 2.0f,
                    innerW * 0.5f,
                    Align.right,
                    TEXT_MUTED,
                    safeLh);

            for (var topTab : layout.topTabs()) {
                drawCentredLabel(titleFont, topTab.tab().label(textCatalogue), topTab.bounds(), TEXT_PRIMARY, safeLh);
            }
            for (var subTab : layout.subTabs()) {
                Color textColour = isActiveSubTab(snapshot, subTab.index()) ? TEXT_PRIMARY : TEXT_MUTED;
                drawCentredLabel(
                        detailFont, subTabLabel(activeTab, subTab.index()), subTab.bounds(), textColour, safeLh);
            }

            for (int i = 0; i < layout.rows().size(); i++) {
                var row = layout.rows().get(i);
                float textX = row.radioBounds().x() + row.radioBounds().width() + 10.0f;
                float textW =
                        Math.max(16.0f, (row.rowBounds().x() + row.rowBounds().width()) - textX - 8.0f);
                float textY = row.rowBounds().y()
                        + Math.max(1.0f, (row.rowBounds().height() - detailFont.getLineHeight()) * 0.5f);
                switch (activeTab) {
                    case GRAPHICS -> {
                        GraphicsFilterOption option = options.get(i);
                        boolean selected = isSelectedOption(option, snapshot);
                        Color textColour = rowTextColour(option.selectable(), selected);
                        String name = option.displayName(textCatalogue);
                        String line = row.rowBounds().height() >= 18.0f
                                ? name + " \u2014 " + option.description(textCatalogue)
                                : name;
                        drawTruncatedLine(detailFont, line, textX, textY, textW, textColour, safeLh);
                    }
                    case GAMEPLAY -> {
                        GameplayOption option = gameplayOptions.get(i);
                        boolean focused = i == snapshot.focusedGameplayRowIndex();
                        String name = option.displayName(textCatalogue);
                        Color textColour = option.enabled() || focused ? TEXT_ACCENT : TEXT_PRIMARY;
                        String line = row.rowBounds().height() >= 18.0f
                                ? name + " \u2014 " + option.description(textCatalogue)
                                : name;
                        drawTruncatedLine(detailFont, line, textX, textY, textW, textColour, safeLh);
                    }
                    case AUDIO -> {
                        AudioOption option = audioOptions.get(i);
                        boolean focused = i == snapshot.focusedAudioRowIndex();
                        String name = option.displayName(textCatalogue);
                        switch (option) {
                            case AudioOption.Toggle toggle -> {
                                Color textColour = toggle.enabled() || focused ? TEXT_ACCENT : TEXT_PRIMARY;
                                String line = row.rowBounds().height() >= 18.0f
                                        ? name + " \u2014 " + option.description(textCatalogue)
                                        : name;
                                drawTruncatedLine(detailFont, line, textX, textY, textW, textColour, safeLh);
                            }
                            case AudioOption.Volume volume -> {
                                var controls = SettingsOverlayLayout.stepperControls(row.rowBounds());
                                float labelX = row.rowBounds().x() + 10.0f;
                                float labelW = Math.max(16.0f, controls.labelMaxX() - labelX - 4.0f);
                                Color textColour = volume.muted() ? TEXT_MUTED : (focused ? TEXT_ACCENT : TEXT_PRIMARY);
                                String line = row.rowBounds().height() >= 18.0f
                                        ? name + " \u2014 " + option.description(textCatalogue)
                                        : name;
                                drawTruncatedLine(detailFont, line, labelX, textY, labelW, textColour, safeLh);
                                Color ctrlText = volume.muted() ? TEXT_MUTED : TEXT_PRIMARY;
                                drawControlLabel(detailFont, "-", controls.minusButton(), ctrlText, safeLh);
                                drawControlLabel(detailFont, "+", controls.plusButton(), ctrlText, safeLh);
                                drawControlLabel(
                                        detailFont, volume.percent() + "%", controls.barTrack(), TEXT_PRIMARY, safeLh);
                            }
                            case AudioOption.Format format -> {
                                var controls = SettingsOverlayLayout.formatControls(row.rowBounds());
                                float labelX = row.rowBounds().x() + 10.0f;
                                float labelW = Math.max(16.0f, controls.labelMaxX() - labelX - 4.0f);
                                Color textColour = focused ? TEXT_ACCENT : TEXT_PRIMARY;
                                String line = row.rowBounds().height() >= 18.0f
                                        ? name + " \u2014 " + option.description(textCatalogue)
                                        : name;
                                drawTruncatedLine(detailFont, line, labelX, textY, labelW, textColour, safeLh);
                                drawControlLabel(
                                        detailFont,
                                        textCatalogue.get(TextKey.AUDIO_MUSIC_FORMAT_MOD),
                                        controls.modButton(),
                                        format.activeFormat() == MusicFormat.MOD ? TEXT_ACCENT : TEXT_MUTED,
                                        safeLh);
                                drawControlLabel(
                                        detailFont,
                                        textCatalogue.get(TextKey.AUDIO_MUSIC_FORMAT_FM),
                                        controls.fmButton(),
                                        format.activeFormat() == MusicFormat.FM ? TEXT_ACCENT : TEXT_MUTED,
                                        safeLh);
                            }
                        }
                    }
                    case LANGUAGE -> {
                        LanguageOption language = languages.get(i);
                        boolean selected = language.localeCode().equals(snapshot.activeLanguage());
                        Color textColour = rowTextColour(true, selected);
                        String name = language.displayName(textCatalogue);
                        String line = row.rowBounds().height() >= 18.0f
                                ? name + " \u2014 " + language.description(textCatalogue)
                                : name;
                        drawTruncatedLine(detailFont, line, textX, textY, textW, textColour, safeLh);
                    }
                }
            }

            float footerH = (panel.y() + panel.height()) - layout.footerLineY();
            float footerTextW = Math.max(20.0f, layout.closeButton().x() - innerX - 10.0f);
            FooterTextLayout footerText = footerTextLayout(layout.footerLineY(), footerH, detailFont.getLineHeight());
            String primaryFooter = switch (activeTab) {
                case GAMEPLAY ->
                    snapshot.activeGameplaySubTab() == GameplaySubTab.UI
                            ? textCatalogue.get(TextKey.SETTINGS_GAMEPLAY_UI_STATUS)
                            : textCatalogue.get(TextKey.SETTINGS_GAMEPLAY_STATUS);
                case GRAPHICS ->
                    textCatalogue.format(TextKey.SETTINGS_ACTIVE_LABEL, Map.of("name", snapshot.activeDisplayName()));
                case AUDIO -> textCatalogue.get(TextKey.SETTINGS_AUDIO_STATUS);
                case LANGUAGE ->
                    textCatalogue.format(
                            TextKey.SETTINGS_ACTIVE_LABEL, Map.of("name", snapshot.activeLanguageDisplayName()));
            };
            drawTruncatedLine(
                    detailFont, primaryFooter, innerX, footerText.primaryY(), footerTextW, TEXT_ACCENT, safeLh);
            if (footerText.showSecondary()) {
                TextKey hintKey = switch (activeTab) {
                    case GAMEPLAY -> TextKey.SETTINGS_FOOTER_HINT_GAMEPLAY;
                    case GRAPHICS -> TextKey.SETTINGS_FOOTER_HINT;
                    case AUDIO -> TextKey.SETTINGS_FOOTER_HINT_AUDIO;
                    case LANGUAGE -> TextKey.SETTINGS_FOOTER_HINT_LANGUAGE;
                };
                drawTruncatedLine(
                        detailFont,
                        textCatalogue.get(hintKey),
                        innerX,
                        footerText.secondaryY(),
                        footerTextW,
                        TEXT_MUTED,
                        safeLh);
            }
            drawCentredLabel(
                    detailFont, textCatalogue.get(TextKey.SETTINGS_CLOSE), layout.closeButton(), TEXT_PRIMARY, safeLh);
            spriteBatch.end();
        } finally {
            Gdx.gl.glDisable(GL20.GL_BLEND);
        }
    }

    @Override
    public void dispose() {
        SpriteBatch batch = spriteBatch;
        ShapeRenderer shapes = shapeRenderer;
        BitmapFont tFont = titleFont;
        BitmapFont dFont = detailFont;
        camera = null;
        spriteBatch = null;
        shapeRenderer = null;
        titleFont = null;
        detailFont = null;
        activeFontDpiPercent = -1;
        activeFontExtraChars = "";
        disposeQuietly(batch, shapes, tFont, dFont);
    }

    private void ensureResources(int logicalW, int logicalH, int backBufferH) {
        if (camera == null) {
            camera = new OrthographicCamera();
        }
        try {
            if (spriteBatch == null) {
                spriteBatch = new SpriteBatch();
            }
            if (shapeRenderer == null) {
                shapeRenderer = new ShapeRenderer();
            }
        } catch (RuntimeException | Error ex) {
            disposeQuietly(spriteBatch, shapeRenderer);
            spriteBatch = null;
            shapeRenderer = null;
            throw ex;
        }
        camera.setToOrtho(false, logicalW, logicalH);
        camera.update();
        spriteBatch.setProjectionMatrix(camera.combined);
        shapeRenderer.setProjectionMatrix(camera.combined);

        float dpiScale = Math.clamp((float) backBufferH / (float) Math.max(1, logicalH), 1.0f, 4.0f);
        int dpiPercent = Math.round(dpiScale * 100.0f);
        String extraChars = textCatalogue.uniqueCharacters();
        if (titleFont == null
                || detailFont == null
                || dpiPercent != activeFontDpiPercent
                || !extraChars.equals(activeFontExtraChars)) {
            BitmapFont oldTitle = titleFont;
            BitmapFont oldDetail = detailFont;
            titleFont = null;
            detailFont = null;
            disposeQuietly(oldTitle, oldDetail);
            float scale = dpiPercent / 100.0f;
            titleFont = fontFactory.create(TITLE_FONT_LOGICAL_SIZE, scale, extraChars);
            detailFont = fontFactory.create(DETAIL_FONT_LOGICAL_SIZE, scale, extraChars);
            activeFontDpiPercent = dpiPercent;
            activeFontExtraChars = extraChars;
        }
    }

    private void drawFilledRect(OverlayRect rect, Color colour, float viewportH) {
        shapeRenderer.setColor(colour);
        shapeRenderer.rect(rect.x(), rect.bottomUpY(viewportH), rect.width(), rect.height());
    }

    private void drawRectBorder(OverlayRect rect, Color colour, float viewportH) {
        shapeRenderer.setColor(colour);
        shapeRenderer.rect(rect.x(), rect.bottomUpY(viewportH), rect.width(), rect.height());
    }

    private void drawLine(float x1, float y1, float x2, float y2, Color colour, float viewportH) {
        shapeRenderer.setColor(colour);
        shapeRenderer.line(x1, viewportH - y1, x2, viewportH - y2);
    }

    private void drawFilledRadio(OverlayRect radio, boolean selected, float viewportH) {
        float radius = Math.min(radio.width(), radio.height()) * 0.5f;
        float cx = radio.centreX();
        float cy = viewportH - radio.centreY();
        shapeRenderer.setColor(RADIO_WELL_FILL);
        shapeRenderer.circle(cx, cy, radius, 18);
        if (selected) {
            shapeRenderer.setColor(TEXT_ACCENT);
            shapeRenderer.circle(cx, cy, Math.max(1.5f, radius * 0.52f), 16);
        }
    }

    private void drawRadioBorder(OverlayRect radio, boolean selectable, boolean selected, float viewportH) {
        float radius = Math.min(radio.width(), radio.height()) * 0.5f;
        float cx = radio.centreX();
        float cy = viewportH - radio.centreY();
        shapeRenderer.setColor(radioBorderColour(selectable, selected));
        shapeRenderer.circle(cx, cy, radius, 18);
    }

    private void drawControlLabel(BitmapFont font, String label, OverlayRect rect, Color colour, float viewportH) {
        if (rect.width() < 8.0f || rect.height() < 8.0f) {
            return;
        }
        font.setColor(colour);
        float capHeight = Math.max(8.0f, font.getCapHeight());
        float baselineTop = viewportH - (rect.y() + ((rect.height() - capHeight) * 0.5f));
        String sanitised = sanitise(font, label);
        font.draw(
                spriteBatch,
                sanitised,
                rect.x(),
                baselineTop,
                0,
                sanitised.length(),
                rect.width(),
                Align.center,
                false,
                "");
    }

    private void drawFilledCheckbox(OverlayRect box, boolean checked, float viewportH) {
        drawFilledRect(box, RADIO_WELL_FILL, viewportH);
        if (checked) {
            float inset = Math.max(2.0f, Math.min(box.width(), box.height()) * 0.24f);
            var inner = new OverlayRect(
                    box.x() + inset,
                    box.y() + inset,
                    Math.max(1.5f, box.width() - (inset * 2.0f)),
                    Math.max(1.5f, box.height() - (inset * 2.0f)));
            drawFilledRect(inner, TEXT_ACCENT, viewportH);
        }
    }

    private static Color rowFillColour(boolean selectable, boolean selected, boolean hovered) {
        if (!selectable) {
            return ROW_DISABLED_FILL;
        }
        if (selected) {
            return ROW_SELECTED_FILL;
        }
        return hovered ? ROW_HOVER_FILL : ROW_FILL;
    }

    private static Color rowBorderColour(boolean selectable, boolean selected) {
        if (!selectable) {
            return DISABLED_BORDER;
        }
        return selected ? BUTTON_BORDER : PANEL_BORDER;
    }

    private static Color rowTextColour(boolean selectable, boolean selected) {
        if (!selectable) {
            return TEXT_DISABLED;
        }
        return selected ? TEXT_ACCENT : TEXT_PRIMARY;
    }

    private static Color radioBorderColour(boolean selectable, boolean selected) {
        if (!selectable) {
            return DISABLED_BORDER;
        }
        return selected ? TEXT_ACCENT : BUTTON_BORDER;
    }

    private void drawTruncatedLine(
            BitmapFont font, String text, float topLeftX, float topLeftY, float width, Color colour, float viewportH) {
        font.setColor(colour);
        String sanitised = sanitise(font, text);
        font.draw(
                spriteBatch,
                sanitised,
                topLeftX,
                viewportH - topLeftY,
                0,
                sanitised.length(),
                width,
                Align.left,
                false,
                "...");
    }

    static FooterTextLayout footerTextLayout(float footerLineY, float footerH, float lineHeight) {
        float safeLineHeight = Math.max(10.0f, lineHeight);
        if (footerH >= FOOTER_TWO_LINE_MIN_HEIGHT) {
            float pitch = Math.max(FOOTER_MIN_LINE_PITCH, safeLineHeight);
            float blockHeight = pitch + safeLineHeight;
            float topPad = Math.max(FOOTER_MIN_TOP_PADDING, (footerH - blockHeight) * 0.5f);
            float primaryY = footerLineY + topPad;
            return new FooterTextLayout(primaryY, true, primaryY + pitch);
        }
        float topPad = Math.max(FOOTER_MIN_TOP_PADDING, (footerH - safeLineHeight) * 0.5f);
        float primaryY = footerLineY + topPad;
        return new FooterTextLayout(primaryY, false, primaryY);
    }

    private void drawAlignedLine(
            BitmapFont font,
            String text,
            float topLeftX,
            float topLeftY,
            float width,
            int align,
            Color colour,
            float viewportH) {
        font.setColor(colour);
        font.draw(spriteBatch, sanitise(font, text), topLeftX, viewportH - topLeftY, width, align, false);
    }

    private void drawCentredLabel(BitmapFont font, String label, OverlayRect rect, Color colour, float viewportH) {
        font.setColor(colour);
        float capHeight = Math.max(8.0f, font.getCapHeight());
        float baselineTop = viewportH - (rect.y() + ((rect.height() - capHeight) * 0.5f));
        String sanitised = sanitise(font, label);
        font.draw(
                spriteBatch,
                sanitised,
                rect.x() + 6.0f,
                baselineTop,
                0,
                sanitised.length(),
                Math.max(4.0f, rect.width() - 12.0f),
                Align.center,
                false,
                "...");
    }

    private static String sanitise(BitmapFont font, String text) {
        if (text.isEmpty()) {
            return text;
        }
        BitmapFont.BitmapFontData data = font.getData();
        StringBuilder out = null;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '\r') {
                if (out == null) {
                    out = new StringBuilder(text.length()).append(text, 0, i);
                }
                if (i + 1 >= text.length() || text.charAt(i + 1) != '\n') {
                    out.append(' ');
                }
                continue;
            }
            char replacement;
            if (ch == '\n' || ch == '\t') {
                replacement = ' ';
            } else if (Character.isISOControl(ch) || Character.isSurrogate(ch)) {
                replacement = '?';
            } else if (data.getGlyph(ch) != null) {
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

    private static boolean isActiveSubTab(SettingsOverlaySnapshot snapshot, int index) {
        return switch (snapshot.activeTab()) {
            case GAMEPLAY -> snapshot.activeGameplaySubTab().ordinal() == index;
            case GRAPHICS -> snapshot.activeSubTab().ordinal() == index;
            case AUDIO, LANGUAGE -> false;
        };
    }

    private String subTabLabel(SettingsTab activeTab, int index) {
        return switch (activeTab) {
            case GAMEPLAY -> GameplaySubTab.values()[index].label(textCatalogue);
            case GRAPHICS -> ScalingCategory.values()[index].label(textCatalogue);
            case AUDIO, LANGUAGE -> "";
        };
    }

    private static boolean isSelectedOption(GraphicsFilterOption option, SettingsOverlaySnapshot snapshot) {
        return option instanceof GraphicsFilterOption.Implemented(ScalingFilterDescriptor descriptor)
                && descriptor.mode() == snapshot.activeMode();
    }

    private static void disposeQuietly(Disposable... resources) {
        Throwable failure = null;
        for (var resource : resources) {
            if (resource == null) {
                continue;
            }
            try {
                resource.dispose();
            } catch (RuntimeException | Error ex) {
                if (failure == null) {
                    failure = ex;
                } else if (failure != ex) {
                    failure.addSuppressed(ex);
                }
            }
        }
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
        if (failure instanceof Error error) {
            throw error;
        }
    }
}
