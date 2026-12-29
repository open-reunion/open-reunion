package org.openreunion.desktop;

import java.util.List;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.MainComputerView;

/**
 * Renders the Ship's Main Computer planet and moon directory ({@code GRAFIKA/COLINFO.PIC}), clipping rows before the
 * scrollbar track and drawing a proportional vertical scrollbar thumb.
 */
final class MainComputerRenderer {
    private static final int VIEWPORT_TOP_Y = 49;
    private static final int VIEWPORT_HEIGHT = 151;
    private static final int PALETTE_BASE = 0x40;
    private static final int PALETTE_COUNT = 177;

    private static final int VISIBLE_ROWS = 15;
    private static final int FIRST_ROW_Y = 57;
    private static final int ROW_PITCH_Y = 9;
    private static final int TEXT_LEFT_X = 10;
    private static final int TEXT_RIGHT_CLIP_X = 307;
    private static final int CLEAR_LEFT_X = 7;
    private static final int CLEAR_WIDTH = 288;
    private static final int CLEAR_BOTTOM_Y = 195;

    private static final int SCROLL_TRACK_X = 311;
    private static final int SCROLL_TRACK_Y = 56;
    private static final int SCROLL_TRACK_WIDTH = 3;
    private static final int SCROLL_TRACK_HEIGHT = 139;
    private static final int SCROLL_TRACK_BG_COLOUR = 0x40;
    private static final int SCROLL_THUMB_COLOUR = 0x54;
    private static final int MIN_THUMB_HEIGHT = 4;

    private static final int PREFIX_COLOUR = 0xFC;
    private static final int BODY_NAME_COLOUR = 0xF9;
    private static final int GLYPH_ADVANCE_X = 6;
    private static final int GLYPH_HEIGHT = 8;

    private MainComputerRenderer() {}

    /** Renders the 15-row sorted Main Computer directory and proportional scrollbar. */
    static void renderMainComputer(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            CharsetGlyphSheet charset,
            CampaignView.Active active,
            DesktopUiState ui) {
        IndexedPicture bg = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.COLINFO);
        dac.loadScenePaletteRange(bg, PALETTE_BASE, PALETTE_COUNT);
        dac.restoreSceneFontRamps();
        canvas.blitOpaque(bg, 0, 0, IndexedCanvas.WIDTH, VIEWPORT_HEIGHT, 0, VIEWPORT_TOP_Y, PALETTE_BASE);

        List<MainComputerView.MainComputerRowView> rows =
                active.economy().mainComputer().rows();
        int count = rows.size();
        int maxTop = Math.max(0, count - VISIBLE_ROWS);
        int top = Math.clamp(ui.mainComputerTopIndex(), 0, maxTop);
        int shown = Math.min(VISIBLE_ROWS, Math.max(0, count - top));

        TextCatalogue catalogue = ui.textCatalogue();
        for (int r = 0; r < shown; r++) {
            MainComputerView.MainComputerRowView row = rows.get(top + r);
            int y = FIRST_ROW_Y + (r * ROW_PITCH_Y);
            String prefix = catalogue.format(row.prefix());
            String bodyName = catalogue.format(row.bodyName());
            int prefixLen = prefix.length();
            int nameX = TEXT_LEFT_X + (prefixLen * GLYPH_ADVANCE_X);
            int maxNameChars = Math.max(0, (TEXT_RIGHT_CLIP_X - nameX) / GLYPH_ADVANCE_X);
            if (!row.moon()) {
                if (prefixLen > 0) {
                    CharsetBlitter.drawText6x8(canvas, charset, TEXT_LEFT_X, y, prefixLen, prefix, PREFIX_COLOUR);
                }
                CharsetBlitter.drawText6x8(canvas, charset, nameX, y, maxNameChars, bodyName, BODY_NAME_COLOUR);
            } else {
                if (prefixLen > 0) {
                    int blankWidth = Math.max(1, (prefixLen * GLYPH_ADVANCE_X) - 1);
                    canvas.fillRect(TEXT_LEFT_X, y, blankWidth, GLYPH_HEIGHT, SCROLL_TRACK_BG_COLOUR);
                }
                CharsetBlitter.drawText6x8(canvas, charset, nameX, y, maxNameChars, bodyName, BODY_NAME_COLOUR);
            }
        }

        int clearY = FIRST_ROW_Y + (shown * ROW_PITCH_Y);
        int clearHeight = Math.max(0, CLEAR_BOTTOM_Y - clearY);
        if (clearHeight > 0) {
            canvas.fillRect(CLEAR_LEFT_X, clearY, CLEAR_WIDTH, clearHeight, SCROLL_TRACK_BG_COLOUR);
        }

        canvas.fillRect(
                SCROLL_TRACK_X, SCROLL_TRACK_Y, SCROLL_TRACK_WIDTH, SCROLL_TRACK_HEIGHT, SCROLL_TRACK_BG_COLOUR);
        int thumbOffset;
        int thumbHeight;
        if (count <= VISIBLE_ROWS) {
            thumbOffset = 0;
            thumbHeight = SCROLL_TRACK_HEIGHT;
        } else {
            thumbHeight =
                    Math.clamp((SCROLL_TRACK_HEIGHT * VISIBLE_ROWS) / count, MIN_THUMB_HEIGHT, SCROLL_TRACK_HEIGHT);
            thumbOffset = (top * (SCROLL_TRACK_HEIGHT - thumbHeight)) / maxTop;
        }
        canvas.fillRect(
                SCROLL_TRACK_X, SCROLL_TRACK_Y + thumbOffset, SCROLL_TRACK_WIDTH, thumbHeight, SCROLL_THUMB_COLOUR);
    }
}
