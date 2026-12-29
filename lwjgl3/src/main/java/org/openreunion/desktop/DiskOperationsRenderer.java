package org.openreunion.desktop;

import java.util.List;
import java.util.Objects;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.CommandRoomAnimAsset;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveSlotSummary;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.MusicFormat;
import org.openreunion.session.projection.SessionProjection;

/**
 * Renders the disk operations and audio-deck screen ({@code GRAFIKA/DISK.PIC}, {@code GRAFIKA/DISKBR.PIC},
 * {@code ANIM/MAIN17.ANI}, {@code DSP}/{@code FM}/{@code MOD} toggles, and save-slot list).
 */
final class DiskOperationsRenderer {
    static final int DISK_TRAY_STEP_TICKS = DesktopSceneAnimations.DISK_TRAY_STEP_TICKS;
    static final SheetAnimationDef DISK_FLYING_DISC_DEF = DesktopSceneAnimations.DISK_FLYING_DISC_DEF;

    private static final int VIEWPORT_TOP_Y = 49;
    private static final int VIEWPORT_HEIGHT = 151;
    private static final int PALETTE_BASE = 0x40;
    private static final int PALETTE_COUNT = 176;

    private static final int DISK_FORMAT_BUTTON_WIDTH = 25;
    private static final int DISK_FORMAT_BUTTON_HEIGHT = 14;
    private static final int DISK_FORMAT_BUTTON_Y = 183;
    private static final int DISK_FORMAT_DSP_X = 166;
    private static final int DISK_FORMAT_FM_X = 216;
    private static final int DISK_FORMAT_MOD_X = 241;
    private static final int DISK_FORMAT_INK_RAISED_OUTER = 0xB6;
    private static final int DISK_FORMAT_INK_RAISED_INNER = 0x50;
    private static final int DISK_FORMAT_INK_ACTIVE_OUTER = 0x50;
    private static final int DISK_FORMAT_INK_ACTIVE_INNER = 0x4F;
    private static final int DISK_FORMAT_EMBOSS_EDGE = 0x8D;
    private static final int DISK_FORMAT_EMBOSS_CORNER = 0x8C;

    private static final int SLOT_LEFT_X = 16;
    private static final int SLOT_WIDTH_CHARS = 19;
    private static final int SLOT_ROW_PITCH_Y = 9;
    private static final int SLOT_START_Y_AUTOSAVE = 58;
    private static final int SLOT_START_Y_MANUAL = 64;
    private static final int SLOT_COUNT_AUTOSAVE = 13;
    private static final int SLOT_COLOUR_SELECTED = 0xB3;
    private static final int SLOT_COLOUR_NORMAL = 0xB0;

    private static final String[] DISK_GLYPH_DSP = {
        "####...####..#####.",
        "##..#.##..##.##..##",
        "##..#.##.....##..##",
        "##..#..####..#####.",
        "##..#.....##.##....",
        "##..#.##..##.##....",
        "####...####..##...."
    };

    private static final String[] DISK_GLYPH_FM = {
        "#######..##.....##",
        "##.......###...###",
        "##.......####.####",
        "######...##.###.##",
        "##.......##..#..##",
        "##.......##.....##",
        "##.......##.....##"
    };

    private static final String[] DISK_GLYPH_MOD = {
        "##...##..####..####.",
        "###.###.##..##.##..#",
        "#######.##..##.##..#",
        "##.#.##.##..##.##..#",
        "##...##.##..##.##..#",
        "##...##.##..##.##..#",
        "##...##..####..####."
    };

    @FunctionalInterface
    interface AutosaveDateFormatter {
        String format(int year, int month, int day);
    }

    /** Caller-supplied localised labels for the rolling autosave row. */
    record AutosaveLabels(String corruptLabel, AutosaveDateFormatter dateFormatter) {
        AutosaveLabels {
            Objects.requireNonNull(corruptLabel, "corruptLabel");
            Objects.requireNonNull(dateFormatter, "dateFormatter");
        }
    }

    private DiskOperationsRenderer() {}

    /** Renders the disk save/load screen, animated drive tray, audio controls, and slot directory. */
    static void renderDiskScreen(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            CharsetGlyphSheet charset,
            SessionProjection projection,
            DesktopUiState ui,
            List<SaveSlotSummary> summaries,
            SaveSlotLabelStore labelStore,
            boolean inGame,
            AutosaveLabels autosaveLabels) {
        Objects.requireNonNull(autosaveLabels, "autosaveLabels");
        IndexedPicture diskPic = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.DISK);
        dac.loadScenePaletteRange(diskPic, PALETTE_BASE, PALETTE_COUNT);
        dac.restoreSceneFontRamps();
        canvas.blitOpaque(diskPic, 0, 0, IndexedCanvas.WIDTH, VIEWPORT_HEIGHT, 0, VIEWPORT_TOP_Y, PALETTE_BASE);

        IndexedPicture diskBrPic = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.DISKBR);
        List<IndexedPicture> trayFrames = repo.readAnimFramesFirstFrame(mediaSet, CommandRoomAnimAsset.of(17));
        if (!trayFrames.isEmpty()) {
            IndexedPicture trayFrame = ui.diskTrayAniPlayer().selectFrame(trayFrames);
            if (trayFrame.width() >= 100 && trayFrame.height() >= 49) {
                canvas.blitOpaque(trayFrame, 0, 0, 100, 49, 166, 150, PALETTE_BASE);
            }
        }

        if (ui.isDiskAudioBackendEnabled()) {
            int track = ui.diskMusicTrack();
            if (track >= 1) {
                canvas.blitOpaque(diskBrPic, 44, 24, 30, 10, 181, 112, PALETTE_BASE);
            } else {
                canvas.blitOpaque(diskBrPic, 43, 35, 33, 10, 180, 123, PALETTE_BASE);
            }
            if (ui.diskSoundFxState() == 2) {
                canvas.blitOpaque(diskBrPic, 115, 25, 47, 6, 252, 113, PALETTE_BASE);
            }
            canvas.blitOpaque(diskBrPic, 115, 36, 32, 6, 252, 124, PALETTE_BASE);
            if (track == 1) {
                canvas.blitOpaque(diskBrPic, 151, 36, 3, 6, 288, 124, PALETTE_BASE);
            } else if (track == 2) {
                canvas.blitOpaque(diskBrPic, 157, 36, 5, 6, 294, 124, PALETTE_BASE);
            }
        }

        if (!ui.isDiskTrayAnimating()) {
            renderDiskFormatButtons(canvas, diskPic, diskBrPic, ui.diskMusicFormat(), ui.isDiskMusicDspEnabled());
        }

        switch (ui.diskPressedButton()) {
            case 1 -> canvas.blitOpaque(diskBrPic, 0, 21, 18, 15, 272, 154, PALETTE_BASE);
            case 2 -> canvas.blitOpaque(diskBrPic, 18, 21, 18, 15, 290, 154, PALETTE_BASE);
            case 3 -> canvas.blitOpaque(diskBrPic, 0, 36, 36, 14, 272, 169, PALETTE_BASE);
            case 4 -> canvas.blitOpaque(diskBrPic, 0, 50, 36, 14, 272, 183, PALETTE_BASE);
            default -> {}
        }

        if (ui.isDiskDiscSpriteVisible()) {
            DISK_FLYING_DISC_DEF.blitFrameAt(canvas, diskBrPic, ui.diskDiscFrameIndex(), 176, ui.diskDiscDstY());
        }

        boolean autosave = projection.improvementSelections().isEnabled(Improvement.AUTOSAVE);
        int startY = autosave ? SLOT_START_Y_AUTOSAVE : SLOT_START_Y_MANUAL;
        int rowCount = autosave ? SLOT_COUNT_AUTOSAVE : SaveSlot.ManualSlot.MAX_SLOT;
        boolean editingSaveName = inGame && ui.inlineEditorKind() == DesktopUiState.InlineEditorKind.DISK_SAVE_NAME;

        for (int slot = 1; slot <= rowCount; slot++) {
            int y = startY + ((slot - 1) * SLOT_ROW_PITCH_Y);
            if (editingSaveName && ui.inlineEditSlot() == slot) {
                DesktopCanvasText.renderInlineEditor(
                        canvas, charset, SLOT_LEFT_X, y, SLOT_WIDTH_CHARS, ui.inlineText(), ui.isInlineUnderlineLit());
                continue;
            }
            int colour = ui.diskSelectedSlot() == slot ? SLOT_COLOUR_SELECTED : SLOT_COLOUR_NORMAL;
            String text;
            if (slot <= SaveSlot.ManualSlot.MAX_SLOT) {
                SaveSlotSummary summary = findManualSummary(summaries, slot);
                text = labelStore.labelFor(slot, summary);
            } else {
                text = formatRollingAutosaveLabel(summaries, autosaveLabels, labelStore.emptySlotLabel());
            }
            DesktopCanvasText.drawLabel(canvas, charset, SLOT_LEFT_X, y, SLOT_WIDTH_CHARS, text, colour);
        }
    }

    static String formatRollingAutosaveLabel(
            List<SaveSlotSummary> summaries, AutosaveLabels autosaveLabels, String emptyLabel) {
        Objects.requireNonNull(summaries, "summaries");
        Objects.requireNonNull(autosaveLabels, "autosaveLabels");
        Objects.requireNonNull(emptyLabel, "emptyLabel");
        for (SaveSlotSummary summary : summaries) {
            if (summary.slot() instanceof SaveSlot.RollingSlot && summary instanceof SaveSlotSummary.Corrupt) {
                return autosaveLabels.corruptLabel();
            }
            if (summary.slot() instanceof SaveSlot.RollingSlot && summary instanceof SaveSlotSummary.Occupied occ) {
                var date = occ.date();
                return autosaveLabels.dateFormatter().format(date.year(), date.month(), date.day());
            }
        }
        return emptyLabel;
    }

    private static SaveSlotSummary findManualSummary(List<SaveSlotSummary> summaries, int slot1To12) {
        for (SaveSlotSummary summary : summaries) {
            if (summary.slot() instanceof SaveSlot.ManualSlot(int idx) && idx == slot1To12) {
                return summary;
            }
        }
        return null;
    }

    private static void renderDiskFormatButtons(
            IndexedCanvas canvas,
            IndexedPicture diskPic,
            IndexedPicture diskBrPic,
            MusicFormat activeFormat,
            boolean dspEnabled) {
        drawDiskFormatButton(
                canvas, diskPic, diskBrPic, DISK_FORMAT_DSP_X, DISK_FORMAT_BUTTON_Y, dspEnabled, DISK_GLYPH_DSP);
        boolean fmActive = activeFormat == MusicFormat.FM;
        drawDiskFormatButton(
                canvas, diskPic, diskBrPic, DISK_FORMAT_FM_X, DISK_FORMAT_BUTTON_Y, fmActive, DISK_GLYPH_FM);
        drawDiskFormatButton(
                canvas, diskPic, diskBrPic, DISK_FORMAT_MOD_X, DISK_FORMAT_BUTTON_Y, !fmActive, DISK_GLYPH_MOD);
    }

    private static void drawDiskFormatButton(
            IndexedCanvas canvas,
            IndexedPicture diskPic,
            IndexedPicture diskBrPic,
            int dstX,
            int dstY,
            boolean latched,
            String[] glyph) {
        if (latched && diskBrPic.width() >= 36 && diskBrPic.height() >= 64) {
            canvas.blitOpaque(diskBrPic, 0, 50, 3, DISK_FORMAT_BUTTON_HEIGHT, dstX, dstY, PALETTE_BASE);
            for (int col = 3; col < DISK_FORMAT_BUTTON_WIDTH - 3; col++) {
                canvas.blitOpaque(diskBrPic, 3, 50, 1, DISK_FORMAT_BUTTON_HEIGHT, dstX + col, dstY, PALETTE_BASE);
            }
            canvas.blitOpaque(
                    diskBrPic,
                    33,
                    50,
                    3,
                    DISK_FORMAT_BUTTON_HEIGHT,
                    dstX + DISK_FORMAT_BUTTON_WIDTH - 3,
                    dstY,
                    PALETTE_BASE);
        } else if (!latched && diskPic.width() >= 308 && diskPic.height() >= 148) {
            canvas.blitOpaque(diskPic, 272, 134, 3, DISK_FORMAT_BUTTON_HEIGHT, dstX, dstY, PALETTE_BASE);
            for (int col = 3; col < DISK_FORMAT_BUTTON_WIDTH - 3; col++) {
                canvas.blitOpaque(diskPic, 275, 134, 1, DISK_FORMAT_BUTTON_HEIGHT, dstX + col, dstY, PALETTE_BASE);
            }
            canvas.blitOpaque(
                    diskPic,
                    305,
                    134,
                    3,
                    DISK_FORMAT_BUTTON_HEIGHT,
                    dstX + DISK_FORMAT_BUTTON_WIDTH - 3,
                    dstY,
                    PALETTE_BASE);
        } else {
            canvas.fillRect(dstX, dstY, DISK_FORMAT_BUTTON_WIDTH, DISK_FORMAT_BUTTON_HEIGHT, 0x8E);
            int topBevel = latched ? PALETTE_BASE : DISK_FORMAT_EMBOSS_EDGE;
            int bottomBevel = latched ? DISK_FORMAT_EMBOSS_EDGE : PALETTE_BASE;
            canvas.drawHorizontalLine(dstX + 1, dstX + DISK_FORMAT_BUTTON_WIDTH - 2, dstY + 1, topBevel);
            canvas.drawHorizontalLine(
                    dstX + 1, dstX + DISK_FORMAT_BUTTON_WIDTH - 2, dstY + DISK_FORMAT_BUTTON_HEIGHT - 2, bottomBevel);
        }

        int glyphCols = glyph[0].length();
        int glyphRows = glyph.length;
        int originX = dstX + 2 + ((21 - (glyphCols + 1)) / 2);
        int originY = dstY + 3;
        int outerInk = latched ? DISK_FORMAT_INK_ACTIVE_OUTER : DISK_FORMAT_INK_RAISED_OUTER;
        int innerInk = latched ? DISK_FORMAT_INK_ACTIVE_INNER : DISK_FORMAT_INK_RAISED_INNER;
        for (int row = 0; row <= glyphRows; row++) {
            for (int col = 0; col <= glyphCols; col++) {
                boolean on = isGlyphPixel(glyph, col, row);
                if (on) {
                    int colour = (row == 0 || !isGlyphPixel(glyph, col - 1, row)) ? outerInk : innerInk;
                    canvas.setPixel(originX + col, originY + row, colour);
                } else if (isGlyphPixel(glyph, col, row - 1) || isGlyphPixel(glyph, col - 1, row)) {
                    canvas.setPixel(originX + col, originY + row, DISK_FORMAT_EMBOSS_EDGE);
                } else if (isGlyphPixel(glyph, col - 1, row - 1)) {
                    canvas.setPixel(originX + col, originY + row, DISK_FORMAT_EMBOSS_CORNER);
                }
            }
        }
    }

    private static boolean isGlyphPixel(String[] glyph, int col, int row) {
        if (row < 0 || row >= glyph.length) {
            return false;
        }
        String line = glyph[row];
        return col >= 0 && col < line.length() && line.charAt(col) == '#';
    }
}
