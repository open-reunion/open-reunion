package org.openreunion.desktop;

import java.util.Locale;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.CombatPictureAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.PicMask;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.model.BattleSide;
import org.openreunion.model.SpaceUnitType;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.SpaceCombatView;

/**
 * Renders the space-combat tactical radar screen ({@code WAR/SPWAR.PIC}, {@code WAR/SPHATTER.PIC},
 * {@code WAR/SPANTS.PIC}, {@code WAR/SPFACE<grade>.PIC}, and weapon cinema) and post-battle casualty summary
 * ({@code WAR/SPVICT.PIC} / {@code WAR/SPLOST.PIC}).
 */
final class SpaceCombatRadarRenderer {
    private static final int VIEWPORT_TOP_Y = 49;
    private static final int VIEWPORT_HEIGHT = 151;
    private static final int PALETTE_BASE = 0x40;
    private static final int PALETTE_COUNT = 177;
    private static final int RADAR_WIDTH = 160;
    private static final int RADAR_HEIGHT = 151;
    private static final int RADAR_VERTICAL_OFFSET = 9;
    private static final int SPRITE_CELL_SIZE = 8;
    private static final int EXPLOSION_SIZE = 7;

    private static final int FACE_WIDTH = 80;
    private static final int FACE_HEIGHT = 56;
    private static final int FACE_DST_X = 42;
    private static final int FACE_DST_Y = 144;

    private static final int LOSS_X = 87;
    private static final int PLAYER_LOSS_START_Y = 88;
    private static final int HOSTILE_LOSS_START_Y = 143;
    private static final int ROW_PITCH_Y = 9;
    private static final int LOSS_TEXT_COLOUR = 0xF9;

    private SpaceCombatRadarRenderer() {}

    /** Renders the live space-combat tactical radar, fighter portrait, and right-pane weapon cinema. */
    static void renderSpaceCombat(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            CampaignView.Active active,
            DesktopUiState ui) {
        IndexedPicture spwar = repo.readIndexedPicture(mediaSet, CombatPictureAsset.SPWAR);
        dac.loadScenePaletteRange(spwar, PALETTE_BASE, PALETTE_COUNT);
        canvas.blitOpaque(spwar, 0, 0, IndexedCanvas.WIDTH, VIEWPORT_HEIGHT, 0, VIEWPORT_TOP_Y, PALETTE_BASE);

        IndexedPicture sphatter = repo.readIndexedPicture(mediaSet, CombatPictureAsset.SPHATTER);
        var radarBuffer = new byte[RADAR_HEIGHT][RADAR_WIDTH];
        for (int y = 0; y < RADAR_HEIGHT; y++) {
            for (int x = 0; x < RADAR_WIDTH; x++) {
                if (x < sphatter.width() && y < sphatter.height()) {
                    radarBuffer[y][x] = (byte) ((sphatter.indexAt(x, y) + PALETTE_BASE) & 0xFF);
                }
            }
        }

        IndexedPicture spants = repo.readIndexedPicture(mediaSet, CombatPictureAsset.SPANTS);
        SpaceCombatView.PendingSpaceEncounterView encounter =
                active.economy().spaceCombat().pendingEncounter();
        if (encounter.active()) {
            for (SpaceCombatView.SpaceCombatShipView ship : encounter.ships()) {
                if (!ship.alive()) {
                    continue;
                }
                int baseY = ship.side() == BattleSide.DEFENDER ? 9 : 1;
                drawSpaceShipDot(radarBuffer, spants, baseY, ship.x(), ship.y(), ship.unitType());
            }
            for (SpaceCombatView.SpaceCombatShipView ship : encounter.ships()) {
                if (ship.alive() || ship.explosionFrame() < 1 || ship.explosionFrame() > 4) {
                    continue;
                }
                int srcX = 1 + ((ship.explosionFrame() - 1) * SPRITE_CELL_SIZE);
                int srcY = explosionRowY(ship.unitType());
                drawSpaceExplosion(radarBuffer, spants, srcX, srcY, ship.x() + 1, ship.y());
            }
        }

        PicMask radarMask = repo.readSpaceCombatRadarMask(mediaSet);
        for (PicMask.RowSpan span : radarMask.rowSpans()) {
            int screenY = VIEWPORT_TOP_Y + span.y();
            int radarY = span.y() + RADAR_VERTICAL_OFFSET;
            if (radarY < 0 || radarY >= RADAR_HEIGHT) {
                continue;
            }
            byte[] radarRow = radarBuffer[radarY];
            for (int col = 0; col < span.width(); col++) {
                int x = span.x() + col;
                if (x >= 0 && x < RADAR_WIDTH) {
                    canvas.setPixel(x, screenY, radarRow[x] & 0xFF);
                }
            }
        }

        int grade = Math.clamp(encounter.fighterGrade(), 0, 3);
        IndexedPicture spface = repo.readIndexedPicture(mediaSet, CombatPictureAsset.spaceFace(grade));
        canvas.blitKeyed(spface, 0, 0, FACE_WIDTH, FACE_HEIGHT, FACE_DST_X, FACE_DST_Y, PALETTE_BASE, PALETTE_BASE);

        ui.spaceCombatCinema().blitToCanvas(canvas);
        dac.restoreSceneFontRamps();
    }

    /** Renders {@code WAR/SPVICT.PIC} or {@code WAR/SPLOST.PIC} with player and hostile class casualty counts. */
    static void renderSpaceCombatResult(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            CharsetGlyphSheet charset,
            CampaignView.Active active) {
        SpaceCombatView.SpaceCombatResultView result =
                active.economy().spaceCombat().result();
        CombatPictureAsset backdropAsset = result.playerWon() ? CombatPictureAsset.SPVICT : CombatPictureAsset.SPLOST;
        IndexedPicture backdrop = repo.readIndexedPicture(mediaSet, backdropAsset);
        dac.loadScenePaletteRange(backdrop, PALETTE_BASE, PALETTE_COUNT);
        canvas.blitOpaque(backdrop, 0, 0, IndexedCanvas.WIDTH, VIEWPORT_HEIGHT, 0, VIEWPORT_TOP_Y, PALETTE_BASE);
        dac.restoreSceneFontRamps();

        for (int c = 1; c <= 4; c++) {
            int playerLost =
                    c <= result.playerLosses().size() ? result.playerLosses().get(c - 1) : 0;
            String formatted = String.format(Locale.ROOT, "%4d", Math.max(0, playerLost));
            int y = PLAYER_LOSS_START_Y + ((c - 1) * ROW_PITCH_Y);
            CharsetBlitter.drawText6x8(canvas, charset, LOSS_X, y, 4, formatted, LOSS_TEXT_COLOUR);
        }
        for (int c = 1; c <= 4; c++) {
            int hostileLost =
                    c <= result.hostileLosses().size() ? result.hostileLosses().get(c - 1) : 0;
            String formatted = String.format(Locale.ROOT, "%4d", Math.max(0, hostileLost));
            int y = HOSTILE_LOSS_START_Y + ((c - 1) * ROW_PITCH_Y);
            CharsetBlitter.drawText6x8(canvas, charset, LOSS_X, y, 4, formatted, LOSS_TEXT_COLOUR);
        }
    }

    private static void drawSpaceShipDot(
            byte[][] radarBuffer, IndexedPicture spants, int baseY, int dstX, int dstY, SpaceUnitType unitType) {
        switch (unitType) {
            case HUNTER -> blitOpaqueSpan(radarBuffer, spants, 1, baseY, dstX, dstY, 1);
            case STARFIGHTER -> blitOpaqueSpan(radarBuffer, spants, 9, baseY, dstX, dstY, 2);
            case DESTROYER -> {
                blitOpaqueSpan(radarBuffer, spants, 18, baseY, dstX + 1, dstY, 2);
                blitOpaqueSpan(radarBuffer, spants, 17, baseY + 1, dstX, dstY + 1, 4);
                blitOpaqueSpan(radarBuffer, spants, 18, baseY + 2, dstX + 1, dstY + 2, 2);
            }
            case CRUISER -> {
                blitOpaqueSpan(radarBuffer, spants, 26, baseY, dstX + 1, dstY, 4);
                blitOpaqueSpan(radarBuffer, spants, 25, baseY + 1, dstX, dstY + 1, 6);
                blitOpaqueSpan(radarBuffer, spants, 26, baseY + 2, dstX + 1, dstY + 2, 4);
            }
        }
    }

    private static void blitOpaqueSpan(
            byte[][] radarBuffer, IndexedPicture spants, int srcX, int srcY, int dstX, int dstY, int width) {
        if (dstY < 0 || dstY >= RADAR_HEIGHT || srcY < 0 || srcY >= spants.height()) {
            return;
        }
        for (int col = 0; col < width; col++) {
            int sx = srcX + col;
            int dx = dstX + col;
            if (sx >= 0 && sx < spants.width() && dx >= 0 && dx < RADAR_WIDTH) {
                radarBuffer[dstY][dx] = (byte) ((spants.indexAt(sx, srcY) + PALETTE_BASE) & 0xFF);
            }
        }
    }

    private static int explosionRowY(SpaceUnitType unitType) {
        int row = switch (unitType) {
            case HUNTER -> 1;
            case STARFIGHTER -> 2;
            case DESTROYER -> 3;
            case CRUISER -> 4;
        };
        return 9 + (row * SPRITE_CELL_SIZE);
    }

    private static void drawSpaceExplosion(
            byte[][] radarBuffer, IndexedPicture spants, int srcX, int srcY, int dstX, int dstY) {
        for (int row = 0; row < EXPLOSION_SIZE; row++) {
            int sy = srcY + row;
            int dy = dstY + row;
            if (sy < 0 || sy >= spants.height() || dy < 0 || dy >= RADAR_HEIGHT) {
                continue;
            }
            for (int col = 0; col < EXPLOSION_SIZE; col++) {
                int sx = srcX + col;
                int dx = dstX + col;
                if (sx < 0 || sx >= spants.width() || dx < 0 || dx >= RADAR_WIDTH) {
                    continue;
                }
                int raw = spants.indexAt(sx, sy);
                if (raw != 0) {
                    radarBuffer[dy][dx] = (byte) ((raw + PALETTE_BASE) & 0xFF);
                }
            }
        }
    }
}
