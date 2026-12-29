package org.openreunion.desktop;

import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.AnimAsset;
import org.openreunion.media.asset.CombatPictureAsset;
import org.openreunion.media.asset.CommandRoomAnimAsset;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.model.GroundUnitType;
import org.openreunion.model.HeroId;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.GroundCombatView.GroundCombatResultView;
import org.openreunion.session.projection.GroundCombatView.GroundSlotView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundAssignmentView;

/**
 * Pixel renderer for the surrounding ground-battle screens separated from swappable tactical {@code GROUND_COMBAT}
 * rendering: Ground Forces Deployment ({@code GROUND_ASSIGNMENT}), Ground Battle End Summary
 * ({@code GROUND_COMBAT_RESULT}), and Failure / Defeat Ending ({@code DEFEAT_ENDING}).
 */
final class GroundBattleScreensRenderer {
    private static final int CONTENT_TOP_Y = 49;
    private static final int CONTENT_HEIGHT = 151;
    private static final int SCENE_PALETTE_OFFSET = 64;
    private static final int SCENE_PALETTE_COUNT = 177;
    private static final int TEXT_NORMAL_COLOUR = 249;

    private static final int ASSIGNMENT_MAX_SLOTS = 20;
    private static final int ASSIGNMENT_COLUMNS = 4;
    private static final int ASSIGNMENT_COL_PITCH = 77;
    private static final int ASSIGNMENT_ROW_PITCH = 23;
    private static final int SLOT_ICON_OFFSET_X = 10;
    private static final int SLOT_ICON_OFFSET_Y = 7;
    private static final int SLOT_ICON_SIZE = 16;
    private static final int SLOT_COUNT_OFFSET_X = 61;
    private static final int SLOT_STRENGTH_OFFSET_X = 55;
    private static final int SLOT_STRENGTH_OFFSET_Y = 15;
    private static final int POOL_VALUE_MAX_CHARS = 5;

    private static final int LOSS_ANIM_FRAME_STRIDE = 51;
    private static final int LOSS_ANIM_WIDTH = 50;
    private static final int LOSS_ANIM_HEIGHT = 61;
    private static final int LOSS_ANIM_DEST_X = 235;
    private static final int LOSS_ANIM_DEST_Y = 50;
    private static final int CASUALTY_COL_X = 87;
    private static final int PLAYER_CASUALTY_FIRST_Y = 88;
    private static final int HOSTILE_CASUALTY_FIRST_Y = 143;
    private static final int CASUALTY_ROW_PITCH = 9;
    private static final int CASUALTY_VALUE_WIDTH = 4;

    record PoolCounterLayout(TextKey labelKey, int labelX, int rowY, int valueX, int labelMaxChars) {}

    static final Map<GroundUnitType, PoolCounterLayout> POOL_COUNTERS =
            UnmodifiableEnumMap.<GroundUnitType, PoolCounterLayout>builder(GroundUnitType.class)
                    .put(GroundUnitType.TROOPER, new PoolCounterLayout(TextKey.GROUND_ASSIGN_TROOPER, 60, 176, 130, 11))
                    .put(
                            GroundUnitType.BATTLE_TANK,
                            new PoolCounterLayout(TextKey.GROUND_ASSIGN_TANK, 60, 186, 130, 11))
                    .put(
                            GroundUnitType.AIRCRAFT,
                            new PoolCounterLayout(TextKey.GROUND_ASSIGN_AIRCRAFT, 160, 176, 260, 16))
                    .put(
                            GroundUnitType.MISSILE_LAUNCHER,
                            new PoolCounterLayout(TextKey.GROUND_ASSIGN_MISSILE, 160, 186, 260, 16))
                    .build();

    private GroundBattleScreensRenderer() {}

    /** Renders the pre-battle ground unit assignment screen ({@code WAR/GRBEOSZT.PIC}) with localised labels. */
    static void renderGroundAssignment(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            CharsetGlyphSheet charset,
            CampaignView.Active active,
            TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        IndexedPicture backdrop = repo.readIndexedPicture(mediaSet, CombatPictureAsset.GRBEOSZT);
        dac.loadScenePaletteRange(backdrop, SCENE_PALETTE_OFFSET, SCENE_PALETTE_COUNT);
        canvas.blitOpaque(backdrop, 0, 0, IndexedCanvas.WIDTH, CONTENT_HEIGHT, 0, CONTENT_TOP_Y, SCENE_PALETTE_OFFSET);
        dac.restoreSceneFontRamps();

        IndexedPicture unitIcons = repo.readIndexedPicture(mediaSet, CombatPictureAsset.GRICON);
        PendingGroundAssignmentView assignment = active.economy().groundCombat().pendingAssignment();
        List<GroundSlotView> slots = assignment.attackerSlots();
        List<Integer> pool = assignment.attackerPool();

        var forceTotals = new EnumMap<GroundUnitType, Integer>(GroundUnitType.class);
        for (GroundSlotView slot : slots) {
            forceTotals.merge(slot.unitType(), slot.count(), Integer::sum);
        }
        GroundUnitType[] types = GroundUnitType.values();
        for (int typeIdx = 0; typeIdx < types.length && typeIdx < pool.size(); typeIdx++) {
            forceTotals.merge(types[typeIdx], pool.get(typeIdx), Integer::sum);
        }

        renderAssignmentSlots(canvas, charset, unitIcons, slots);
        renderPoolCounters(canvas, charset, forceTotals, pool, textCatalogue);
    }

    /** Renders the settled ground battle summary ({@code WAR/GRVICT.PIC} / {@code WAR/GRLOST.PIC}). */
    static void renderGroundCombatResult(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            CharsetGlyphSheet charset,
            CampaignView.Active active,
            DesktopUiState ui) {
        GroundCombatResultView result = active.economy().groundCombat().result();
        CombatPictureAsset backdropAsset = result.playerWon() ? CombatPictureAsset.GRVICT : CombatPictureAsset.GRLOST;
        IndexedPicture backdrop = repo.readIndexedPicture(mediaSet, backdropAsset);
        dac.loadScenePaletteRange(backdrop, SCENE_PALETTE_OFFSET, SCENE_PALETTE_COUNT);
        canvas.blitOpaque(backdrop, 0, 0, IndexedCanvas.WIDTH, CONTENT_HEIGHT, 0, CONTENT_TOP_Y, SCENE_PALETTE_OFFSET);
        dac.restoreSceneFontRamps();

        if (!result.playerWon()) {
            IndexedPicture animPic = repo.readIndexedPicture(mediaSet, CombatPictureAsset.GRANIM);
            int frame = Math.clamp(ui.groundLossAnimFrame(), 0, 2);
            canvas.blitOpaque(
                    animPic,
                    frame * LOSS_ANIM_FRAME_STRIDE,
                    0,
                    LOSS_ANIM_WIDTH,
                    LOSS_ANIM_HEIGHT,
                    LOSS_ANIM_DEST_X,
                    LOSS_ANIM_DEST_Y,
                    SCENE_PALETTE_OFFSET);
        }

        renderCasualtyColumn(canvas, charset, result.playerLosses(), PLAYER_CASUALTY_FIRST_Y);
        renderCasualtyColumn(canvas, charset, result.hostileLosses(), HOSTILE_CASUALTY_FIRST_Y);
    }

    /** Renders full-screen Defeat Ending slides without chrome. */
    static void renderDefeatEnding(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            CampaignView campaign,
            DesktopUiState ui) {
        int slide = ui.defeatEndingSlide();
        HeroId hero = campaign instanceof CampaignView.Active active ? active.hero() : HeroId.HERO_ONE;
        if (slide <= 0) {
            UiScreenPictureAsset capAsset =
                    ui.defeatCameFromGround() ? UiScreenPictureAsset.DEATHSZ1 : UiScreenPictureAsset.DEATHSZ2;
            IndexedPicture capPic = repo.readIndexedPicture(mediaSet, capAsset);
            dac.loadFullScreenPalette(capPic);
            canvas.blitOpaque(capPic, 0, 0, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, 0, 0, 0);
            return;
        }
        if (slide == 1) {
            UiScreenPictureAsset heroDeathAsset =
                    hero == HeroId.HERO_TWO ? UiScreenPictureAsset.DEATH2 : UiScreenPictureAsset.DEATH1;
            IndexedPicture deathHero = repo.readIndexedPicture(mediaSet, heroDeathAsset);
            dac.loadScenePaletteRange(deathHero, SCENE_PALETTE_OFFSET, SCENE_PALETTE_COUNT);
            canvas.blitOpaque(deathHero, 0, 0, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, 0, 0, SCENE_PALETTE_OFFSET);
            if (hero == HeroId.HERO_TWO) {
                blitOptionalAnimFrame(canvas, repo, mediaSet, CommandRoomAnimAsset.of(15), ui.defeatAnimFrame());
            }
            return;
        }
        IndexedPicture deathBg = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.DEATH);
        dac.loadScenePaletteRange(deathBg, SCENE_PALETTE_OFFSET, SCENE_PALETTE_COUNT);
        canvas.blitOpaque(deathBg, 0, 0, IndexedCanvas.WIDTH, IndexedCanvas.HEIGHT, 0, 0, SCENE_PALETTE_OFFSET);
        blitOptionalAnimFrame(canvas, repo, mediaSet, CommandRoomAnimAsset.of(16), ui.defeatAnimFrame());
    }

    static void renderAssignmentSlots(
            IndexedCanvas canvas, CharsetGlyphSheet charset, IndexedPicture unitIcons, List<GroundSlotView> slots) {
        for (int index = 0; index < ASSIGNMENT_MAX_SLOTS; index++) {
            int colX = (index % ASSIGNMENT_COLUMNS) * ASSIGNMENT_COL_PITCH;
            int rowY = ((index / ASSIGNMENT_COLUMNS) * ASSIGNMENT_ROW_PITCH) + CONTENT_TOP_Y;
            if (index < slots.size()) {
                GroundSlotView slot = slots.get(index);
                canvas.blitOpaque(
                        unitIcons,
                        slotIconSrcX(slot.unitType()),
                        0,
                        SLOT_ICON_SIZE,
                        SLOT_ICON_SIZE,
                        colX + SLOT_ICON_OFFSET_X,
                        rowY + SLOT_ICON_OFFSET_Y,
                        SCENE_PALETTE_OFFSET);
                CharsetBlitter.drawText6x8(
                        canvas,
                        charset,
                        colX + SLOT_COUNT_OFFSET_X,
                        rowY + SLOT_ICON_OFFSET_Y,
                        3,
                        String.format(Locale.ROOT, "%3d", slot.count()),
                        TEXT_NORMAL_COLOUR);
                int strength = slot.displayStrength();
                CharsetBlitter.drawText6x8(
                        canvas,
                        charset,
                        colX + SLOT_STRENGTH_OFFSET_X,
                        rowY + SLOT_STRENGTH_OFFSET_Y,
                        4,
                        String.format(Locale.ROOT, "%4d", strength),
                        TEXT_NORMAL_COLOUR);
            } else {
                canvas.fillRect(
                        colX + SLOT_ICON_OFFSET_X,
                        rowY + SLOT_ICON_OFFSET_Y,
                        SLOT_ICON_SIZE,
                        SLOT_ICON_SIZE,
                        SCENE_PALETTE_OFFSET);
            }
        }
    }

    private static int slotIconSrcX(GroundUnitType unitType) {
        return switch (unitType) {
            case TROOPER -> 0;
            case BATTLE_TANK -> SLOT_ICON_SIZE;
            case AIRCRAFT -> 2 * SLOT_ICON_SIZE;
            case MISSILE_LAUNCHER -> 3 * SLOT_ICON_SIZE;
        };
    }

    static void renderPoolCounters(
            IndexedCanvas canvas,
            CharsetGlyphSheet charset,
            Map<GroundUnitType, Integer> forceTotals,
            List<Integer> pool,
            TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        Objects.requireNonNull(forceTotals, "forceTotals");
        GroundUnitType[] types = GroundUnitType.values();
        for (int typeIdx = 0; typeIdx < types.length; typeIdx++) {
            GroundUnitType type = types[typeIdx];
            if (forceTotals.getOrDefault(type, 0) <= 0) {
                continue;
            }
            PoolCounterLayout layout = POOL_COUNTERS.get(type);
            int available = typeIdx < pool.size() ? pool.get(typeIdx) : 0;
            CharsetBlitter.drawText6x8(
                    canvas,
                    charset,
                    layout.labelX(),
                    layout.rowY(),
                    layout.labelMaxChars(),
                    textCatalogue.get(layout.labelKey()),
                    TEXT_NORMAL_COLOUR);
            CharsetBlitter.drawText6x8(
                    canvas,
                    charset,
                    layout.valueX(),
                    layout.rowY(),
                    POOL_VALUE_MAX_CHARS,
                    Integer.toString(Math.max(0, available)),
                    TEXT_NORMAL_COLOUR);
        }
    }

    static void renderCasualtyColumn(
            IndexedCanvas canvas, CharsetGlyphSheet charset, List<Integer> losses, int firstRowY) {
        int rowCount = GroundUnitType.values().length;
        for (int idx = 0; idx < rowCount; idx++) {
            int lost = idx < losses.size() ? losses.get(idx) : 0;
            CharsetBlitter.drawText6x8(
                    canvas,
                    charset,
                    CASUALTY_COL_X,
                    firstRowY + (idx * CASUALTY_ROW_PITCH),
                    CASUALTY_VALUE_WIDTH,
                    String.format(Locale.ROOT, "%4d", Math.max(0, lost)),
                    TEXT_NORMAL_COLOUR);
        }
    }

    private static void blitOptionalAnimFrame(
            IndexedCanvas canvas,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            AnimAsset animAsset,
            int frameIndex) {
        if (mediaSet.findMember(animAsset).isEmpty()) {
            return;
        }
        List<IndexedPicture> frames = repo.readAnimFrames(mediaSet, animAsset);
        if (frames.isEmpty()) {
            return;
        }
        IndexedPicture frame = frames.get(Math.clamp(frameIndex, 0, frames.size() - 1));
        canvas.blitOpaque(
                frame,
                0,
                0,
                Math.min(frame.width(), IndexedCanvas.WIDTH),
                Math.min(frame.height(), IndexedCanvas.HEIGHT),
                0,
                0,
                SCENE_PALETTE_OFFSET);
    }
}
