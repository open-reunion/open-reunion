package org.openreunion.desktop;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.CombatPictureAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.model.BattleSide;
import org.openreunion.model.CardinalDirection;
import org.openreunion.model.GroundCombatEffect;
import org.openreunion.model.GroundUnitType;
import org.openreunion.model.ProjectileHeading;
import org.openreunion.session.projection.GroundCombatView.GroundBaseView;
import org.openreunion.session.projection.GroundCombatView.GroundProjectileView;
import org.openreunion.session.projection.GroundCombatView.GroundUnitView;
import org.openreunion.session.projection.GroundCombatView.PendingGroundEncounterView;
import org.openreunion.ui.input.PointerButtons;

/**
 * Classic {@code 320x200} indexed implementation of {@link GroundCombatPresentation} owning the sidebar portrait
 * player, board-space-to-pixel sprite rendering, and classic two-step arena tile picking.
 */
final class ClassicGroundCombatView implements GroundCombatPresentation {
    sealed interface GroundSelectionTarget permits GroundSelectionTarget.Unit, GroundSelectionTarget.Base {
        boolean attackerSide();

        int slotIndex();

        record Unit(GroundUnitView unit) implements GroundSelectionTarget {
            public Unit {
                Objects.requireNonNull(unit, "unit");
            }

            @Override
            public boolean attackerSide() {
                return unit.side() == BattleSide.ATTACKER;
            }

            @Override
            public int slotIndex() {
                return unit.slotIndex();
            }
        }

        record Base(GroundBaseView base) implements GroundSelectionTarget {
            public Base {
                Objects.requireNonNull(base, "base");
            }

            @Override
            public boolean attackerSide() {
                return base.side() == BattleSide.ATTACKER;
            }

            @Override
            public int slotIndex() {
                return base.slotIndex();
            }
        }
    }

    private static final int ARENA_X = 64;
    private static final int ARENA_TOP_Y = 49;
    private static final int ARENA_ORIGIN_Y = 52;
    private static final int ARENA_WIDTH = 256;
    private static final int ARENA_HEIGHT = 151;
    private static final int TILE_SIZE = 16;
    private static final int GRID_WIDTH = 16;
    private static final int GRID_HEIGHT = 9;
    private static final int BASE_TWO_BY_TWO_CENTRE_OFFSET = 8;

    private static final int SIDEBAR_TEXT_X = 5;
    private static final int SIDEBAR_NAME_Y = 136;
    private static final int SIDEBAR_PRIMARY_STAT_Y = 146;
    private static final int SIDEBAR_SECONDARY_STAT_Y = 156;
    private static final int SIDEBAR_PALETTE_OFFSET = 64;
    private static final int SIDEBAR_PALETTE_COUNT = 177;
    private static final int FIELD_PALETTE_OFFSET = 176;
    private static final int FIELD_PALETTE_COUNT = 64;
    private static final int SPRITE_PALETTE_OFFSET = 64;
    private static final int TEXT_HIGHLIGHT_COLOUR = 252;
    private static final int TEXT_NORMAL_COLOUR = 249;

    private static final int HOTSPOT_ARENA = 1;
    private static final int HOTSPOT_MOVE_MODE = 2;
    private static final int HOTSPOT_ATTACK_MODE = 3;
    private static final int SELECTION_MARKER_FRAME = 15;
    private static final int TARGET_MARKER_FRAME = 16;
    private static final int PROJECTILE_SRC_Y = 16;
    private static final int PROJECTILE_WIDTH = 11;
    private static final int PROJECTILE_HEIGHT = 10;

    private record EffectSpriteSpec(int firstFrame, int sheet, int frameCount) {}

    private static final Map<GroundCombatEffect, EffectSpriteSpec> EFFECT_SPECS = buildEffectSpecs();

    private static Map<GroundCombatEffect, EffectSpriteSpec> buildEffectSpecs() {
        return UnmodifiableEnumMap.<GroundCombatEffect, EffectSpriteSpec>builder(GroundCombatEffect.class)
                .put(GroundCombatEffect.TROOPER_FIRE, new EffectSpriteSpec(2, 1, 4))
                .put(GroundCombatEffect.BATTLE_TANK_FIRE, new EffectSpriteSpec(7, 1, 4))
                .put(GroundCombatEffect.AIRCRAFT_FIRE, new EffectSpriteSpec(12, 1, 4))
                .put(GroundCombatEffect.MISSILE_LAUNCHER_FIRE, new EffectSpriteSpec(17, 1, 4))
                .put(GroundCombatEffect.ARTILLERY_LAUNCH, new EffectSpriteSpec(1, 3, 9))
                .put(GroundCombatEffect.DEFENDER_ARTILLERY_LAUNCH, new EffectSpriteSpec(10, 3, 9))
                .put(GroundCombatEffect.DESTROYED, new EffectSpriteSpec(1, 1, 10))
                .put(GroundCombatEffect.HIT, new EffectSpriteSpec(11, 1, 4))
                .build();
    }

    private final GroundCombatPortraitPlayer portraitPlayer;
    private TextCatalogue textCatalogue;

    ClassicGroundCombatView(GroundCombatPortraitPlayer portraitPlayer, TextCatalogue textCatalogue) {
        this.portraitPlayer = Objects.requireNonNull(portraitPlayer, "portraitPlayer");
        this.textCatalogue = Objects.requireNonNull(textCatalogue, "textCatalogue");
    }

    @Override
    public void setTextCatalogue(TextCatalogue textCatalogue) {
        this.textCatalogue = Objects.requireNonNull(textCatalogue, "textCatalogue");
    }

    @Override
    public boolean rendersToIndexedCanvas() {
        return true;
    }

    @Override
    public void syncBattle(PendingGroundEncounterView encounter, MediaRoleRepository repo, AdmittedMediaSet mediaSet) {
        portraitPlayer.syncBattle(encounter, repo, mediaSet);
    }

    @Override
    public void onSimulationTick(
            PendingGroundEncounterView encounter, MediaRoleRepository repo, AdmittedMediaSet mediaSet) {
        portraitPlayer.tick(encounter, repo, mediaSet);
    }

    @Override
    public void renderToIndexedCanvas(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            CharsetGlyphSheet charset,
            PendingGroundEncounterView encounter) {
        IndexedPicture fieldPic = renderBackdropAndTerrain(canvas, dac, repo, mediaSet, encounter.surfaceIndex());
        renderBaseSprites(canvas, fieldPic, encounter.bases());

        IndexedPicture unitIcons = repo.readIndexedPicture(mediaSet, CombatPictureAsset.GRICON);
        IndexedPicture fxIcons = repo.readIndexedPicture(mediaSet, CombatPictureAsset.GRICON2);

        renderCombatUnits(canvas, unitIcons, fxIcons, encounter.units());
        renderSelectionMarkers(canvas, fxIcons, encounter);
        renderProjectiles(canvas, fxIcons, encounter.projectiles());

        portraitPlayer.syncBattle(encounter, repo, mediaSet);
        portraitPlayer.blitToCanvas(canvas);
        renderSelectedUnitCard(canvas, charset, encounter, textCatalogue);
    }

    @Override
    public void handleScreenClick(
            PendingGroundEncounterView encounter,
            GroundCombatUiView ui,
            GroundCombatActions actions,
            int hotspotId,
            int activeButtons,
            int sceneX,
            int sceneY) {
        boolean ownUnitSelected =
                encounter.selectedOwnSide() && findUnit(encounter.units(), true, encounter.selectedSlot()) != null;
        if ((activeButtons & PointerButtons.RIGHT_BUTTON_BIT) != 0 && ui.groundOrderMode() != GroundOrderMode.NONE) {
            ui.setGroundOrderMode(GroundOrderMode.NONE);
            return;
        }
        if (hotspotId == HOTSPOT_MOVE_MODE) {
            ui.setGroundOrderMode(
                    ownUnitSelected && ui.groundOrderMode() != GroundOrderMode.MOVE
                            ? GroundOrderMode.MOVE
                            : GroundOrderMode.NONE);
            return;
        }
        if (hotspotId == HOTSPOT_ATTACK_MODE) {
            ui.setGroundOrderMode(
                    ownUnitSelected && ui.groundOrderMode() != GroundOrderMode.ATTACK
                            ? GroundOrderMode.ATTACK
                            : GroundOrderMode.NONE);
            return;
        }
        if (hotspotId != HOTSPOT_ARENA) {
            return;
        }
        int tileX = sceneToTileX(sceneX);
        int tileY = sceneToTileY(sceneY);
        if (ui.groundOrderMode() == GroundOrderMode.MOVE && ownUnitSelected) {
            actions.issueMoveOrder(encounter.selectedSlot(), tileX, tileY);
            ui.setGroundOrderMode(GroundOrderMode.NONE);
            return;
        }
        if (ui.groundOrderMode() == GroundOrderMode.ATTACK && ownUnitSelected) {
            pickMobileUnitAtTile(encounter, tileX, tileY, false)
                    .ifPresent(target -> actions.issueAttackOrder(encounter.selectedSlot(), target.slotIndex()));
            ui.setGroundOrderMode(GroundOrderMode.NONE);
            return;
        }
        Optional<GroundSelectionTarget> picked = pickTargetAtTile(encounter, tileX, tileY, true)
                .or(() -> pickTargetAtTile(encounter, tileX, tileY, false));
        picked.ifPresentOrElse(
                target -> actions.selectUnit(target.attackerSide(), target.slotIndex()), actions::clearSelection);
    }

    @Override
    public long visualStateStamp() {
        return (((long) portraitPlayer.currentClipId()) << 32) | (portraitPlayer.currentFrameIndex() & 0xFFFFFFFFL);
    }

    @Override
    public void reset() {
        portraitPlayer.reset();
    }

    @Override
    public void dispose() {
        portraitPlayer.reset();
    }

    static int sceneToTileX(int sceneX) {
        return Math.clamp((sceneX - ARENA_X) / TILE_SIZE, 0, GRID_WIDTH - 1);
    }

    static int sceneToTileY(int sceneY) {
        return Math.clamp((sceneY - ARENA_ORIGIN_Y) / TILE_SIZE, 0, GRID_HEIGHT - 1);
    }

    static Optional<GroundSelectionTarget> pickTargetAtTile(
            PendingGroundEncounterView encounter, int tileX, int tileY, boolean attackerSide) {
        Optional<GroundUnitView> unit = pickMobileUnitAtTile(encounter, tileX, tileY, attackerSide);
        if (unit.isPresent()) {
            return Optional.of(new GroundSelectionTarget.Unit(unit.orElseThrow()));
        }
        for (GroundBaseView base : encounter.bases()) {
            if ((base.side() == BattleSide.ATTACKER) == attackerSide && base.occupiesTile(tileX, tileY)) {
                return Optional.of(new GroundSelectionTarget.Base(base));
            }
        }
        return Optional.empty();
    }

    static Optional<GroundUnitView> pickMobileUnitAtTile(
            PendingGroundEncounterView encounter, int tileX, int tileY, boolean attackerSide) {
        for (GroundUnitView unit : encounter.units()) {
            if ((unit.side() == BattleSide.ATTACKER) != attackerSide) {
                continue;
            }
            if (unit.count() > 0
                    && unit.effect() != GroundCombatEffect.DESTROYED
                    && unit.effect() != GroundCombatEffect.HIT
                    && unit.x() == tileX
                    && unit.y() == tileY) {
                return Optional.of(unit);
            }
        }
        return Optional.empty();
    }

    static int effectFrameCount(GroundCombatEffect effect) {
        Objects.requireNonNull(effect, "effect");
        EffectSpriteSpec spec = EFFECT_SPECS.get(effect);
        if (spec == null) {
            throw new IllegalArgumentException("Effect " + effect + " has no animation frames");
        }
        return spec.frameCount();
    }

    private static IndexedPicture renderBackdropAndTerrain(
            IndexedCanvas canvas, VgaDac dac, MediaRoleRepository repo, AdmittedMediaSet mediaSet, int surfaceIndex) {
        IndexedPicture sidebar = repo.readIndexedPicture(mediaSet, CombatPictureAsset.GRWAR);
        dac.loadScenePaletteRange(sidebar, SIDEBAR_PALETTE_OFFSET, SIDEBAR_PALETTE_COUNT);
        canvas.blitOpaque(sidebar, 0, ARENA_TOP_Y, ARENA_X, ARENA_HEIGHT, 0, ARENA_TOP_Y, SIDEBAR_PALETTE_OFFSET);

        CombatPictureAsset fieldAsset = resolveFieldAsset(mediaSet, surfaceIndex);
        IndexedPicture fieldPic = repo.readIndexedPicture(mediaSet, fieldAsset);
        dac.loadScenePaletteRange(fieldPic, FIELD_PALETTE_OFFSET, FIELD_PALETTE_COUNT);
        dac.restoreSceneFontRamps();
        canvas.blitOpaque(
                fieldPic, ARENA_X, ARENA_TOP_Y, ARENA_WIDTH, ARENA_HEIGHT, ARENA_X, ARENA_TOP_Y, FIELD_PALETTE_OFFSET);
        return fieldPic;
    }

    private static CombatPictureAsset resolveFieldAsset(AdmittedMediaSet mediaSet, int surfaceIndex) {
        return CombatPictureAsset.tryGroundField(surfaceIndex)
                .filter(asset -> mediaSet.findMember(asset).isPresent())
                .orElse(CombatPictureAsset.GRF1);
    }

    private static void renderBaseSprites(IndexedCanvas canvas, IndexedPicture fieldPic, List<GroundBaseView> bases) {
        for (GroundBaseView base : bases) {
            int dstX = ARENA_X + (base.x() * TILE_SIZE);
            int dstY = ARENA_ORIGIN_Y + (base.y() * TILE_SIZE);
            if (base.side() == BattleSide.ATTACKER) {
                if (base.twoByTwo()) {
                    canvas.blitOpaque(fieldPic, 64, 0, 32, 32, dstX, dstY, FIELD_PALETTE_OFFSET);
                } else {
                    canvas.blitKeyed(fieldPic, 64, 33, 16, 16, dstX, dstY, FIELD_PALETTE_OFFSET, FIELD_PALETTE_OFFSET);
                }
            } else if (base.twoByTwo()) {
                canvas.blitKeyed(fieldPic, 192, 0, 32, 32, dstX, dstY, FIELD_PALETTE_OFFSET, FIELD_PALETTE_OFFSET);
            } else {
                canvas.blitKeyed(fieldPic, 132, 33, 16, 16, dstX, dstY, FIELD_PALETTE_OFFSET, FIELD_PALETTE_OFFSET);
            }
        }
    }

    private static void renderCombatUnits(
            IndexedCanvas canvas, IndexedPicture unitIcons, IndexedPicture fxIcons, List<GroundUnitView> units) {
        for (GroundUnitView unit : units) {
            if (unit.count() <= 0 && unit.effect() == GroundCombatEffect.NONE) {
                continue;
            }
            CardinalDirection dir = unit.direction();
            int px = unitPixelX(unit);
            int py = unitPixelY(unit);
            int unitSheet = unit.side() == BattleSide.ATTACKER ? 1 : 2;
            int baseFrame = unitBaseFrame(unit.unitKind());
            int frame = baseFrame;
            int fxSheet = unitSheet;
            EffectSpriteSpec spec = EFFECT_SPECS.get(unit.effect());
            if (spec != null) {
                frame = spec.firstFrame() + spec.frameCount() - unit.effectTimer();
                fxSheet = spec.sheet();
                if (unit.side() != BattleSide.ATTACKER) {
                    if (isDirectFireEffect(unit.effect())) {
                        fxSheet++;
                    } else if (unit.effect() == GroundCombatEffect.ARTILLERY_LAUNCH) {
                        frame += 9;
                    }
                }
            }
            if (unit.effect() == GroundCombatEffect.DESTROYED || unit.effect() == GroundCombatEffect.HIT) {
                if (unit.count() > 0 || unit.effectTimer() > 5) {
                    drawUnitSprite(canvas, unitIcons, baseFrame, unitSheet, px, py, dir);
                }
                drawEffectSprite(canvas, fxIcons, frame, fxSheet, px, py);
            } else if (unit.count() > 0) {
                drawUnitSprite(canvas, unitIcons, frame, fxSheet, px, py, dir);
            }
        }
    }

    private static int unitBaseFrame(GroundUnitType unitType) {
        return switch (unitType) {
            case TROOPER -> 1;
            case BATTLE_TANK -> 6;
            case AIRCRAFT -> 11;
            case MISSILE_LAUNCHER -> 16;
        };
    }

    private static int projectileSpriteColumn(ProjectileHeading heading) {
        return switch (heading) {
            case SOUTH -> 0;
            case SOUTH_SOUTHWEST -> 1;
            case SOUTHWEST -> 2;
            case WEST_SOUTHWEST -> 3;
            case WEST -> 4;
            case WEST_NORTHWEST -> 5;
            case NORTHWEST -> 6;
            case NORTH_NORTHWEST -> 7;
            case NORTH -> 8;
            case NORTH_NORTHEAST -> 9;
            case NORTHEAST -> 10;
            case EAST_NORTHEAST -> 11;
            case EAST -> 12;
            case EAST_SOUTHEAST -> 13;
            case SOUTHEAST -> 14;
            case SOUTH_SOUTHEAST -> 15;
        };
    }

    private static boolean isDirectFireEffect(GroundCombatEffect effect) {
        return switch (effect) {
            case TROOPER_FIRE, BATTLE_TANK_FIRE, AIRCRAFT_FIRE, MISSILE_LAUNCHER_FIRE -> true;
            case NONE, ARTILLERY_LAUNCH, DEFENDER_ARTILLERY_LAUNCH, DESTROYED, HIT -> false;
        };
    }

    private static void renderSelectionMarkers(
            IndexedCanvas canvas, IndexedPicture fxIcons, PendingGroundEncounterView encounter) {
        int selected = encounter.selectedSlot();
        if (selected <= 0) {
            return;
        }
        int fxSheet = encounter.selectedOwnSide() ? 1 : 2;
        GroundBaseView selectedBase = findBase(encounter.bases(), encounter.selectedOwnSide(), selected);
        if (selectedBase != null) {
            int offset = selectedBase.twoByTwo() ? BASE_TWO_BY_TWO_CENTRE_OFFSET : 0;
            drawEffectSprite(
                    canvas,
                    fxIcons,
                    SELECTION_MARKER_FRAME,
                    fxSheet,
                    (selectedBase.x() * TILE_SIZE) + ARENA_X + offset,
                    (selectedBase.y() * TILE_SIZE) + ARENA_ORIGIN_Y + offset);
            return;
        }
        GroundUnitView selectedUnit = findUnit(encounter.units(), encounter.selectedOwnSide(), selected);
        if (selectedUnit == null) {
            return;
        }
        drawEffectSprite(
                canvas, fxIcons, SELECTION_MARKER_FRAME, fxSheet, unitPixelX(selectedUnit), unitPixelY(selectedUnit));
        if (!encounter.selectedOwnSide()) {
            return;
        }
        switch (selectedUnit.mode()) {
            case MOVE ->
                drawEffectSprite(
                        canvas,
                        fxIcons,
                        TARGET_MARKER_FRAME,
                        2,
                        (selectedUnit.targetX() * TILE_SIZE) + ARENA_X,
                        (selectedUnit.targetY() * TILE_SIZE) + ARENA_ORIGIN_Y);
            case ATTACK -> {
                GroundUnitView target = findUnit(encounter.units(), false, selectedUnit.targetSlot());
                if (target != null) {
                    drawEffectSprite(canvas, fxIcons, TARGET_MARKER_FRAME, 1, unitPixelX(target), unitPixelY(target));
                }
            }
            case HOLD -> {}
        }
    }

    static void renderProjectiles(
            IndexedCanvas canvas, IndexedPicture fxIcons, List<GroundProjectileView> projectiles) {
        for (GroundProjectileView projectile : projectiles) {
            int total = Math.max(1, projectile.totalSteps());
            int px = ARENA_X + projectile.x0() + (((projectile.x1() - projectile.x0()) * projectile.step()) / total);
            int py = ARENA_ORIGIN_Y
                    + projectile.y0()
                    + (((projectile.y1() - projectile.y0()) * projectile.step()) / total);
            drawProjectileSprite(canvas, fxIcons, px, py, projectile.sprite());
        }
    }

    static void renderSelectedUnitCard(
            IndexedCanvas canvas,
            CharsetGlyphSheet charset,
            PendingGroundEncounterView encounter,
            TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        if (encounter.selectedSlot() <= 0) {
            return;
        }
        GroundBaseView selectedBase =
                findBase(encounter.bases(), encounter.selectedOwnSide(), encounter.selectedSlot());
        if (selectedBase != null) {
            TextKey labelKey = selectedBase.twoByTwo() ? TextKey.GROUND_COMBAT_COLONY : TextKey.GROUND_COMBAT_BASE;
            CharsetBlitter.drawText6x8(
                    canvas,
                    charset,
                    SIDEBAR_TEXT_X,
                    SIDEBAR_NAME_Y,
                    8,
                    textCatalogue.get(labelKey),
                    TEXT_HIGHLIGHT_COLOUR);
            CharsetBlitter.drawText6x8(
                    canvas,
                    charset,
                    SIDEBAR_TEXT_X,
                    SIDEBAR_PRIMARY_STAT_Y,
                    9,
                    textCatalogue.get(TextKey.GROUND_COMBAT_DMG_NONE),
                    TEXT_NORMAL_COLOUR);
            return;
        }
        GroundUnitView selected = findUnit(encounter.units(), encounter.selectedOwnSide(), encounter.selectedSlot());
        if (selected == null) {
            return;
        }
        String label = switch (selected.unitKind()) {
            case TROOPER -> textCatalogue.get(TextKey.GROUND_COMBAT_TROOPER);
            case BATTLE_TANK -> textCatalogue.get(TextKey.GROUND_COMBAT_TANK);
            case AIRCRAFT -> textCatalogue.get(TextKey.GROUND_COMBAT_AIRCRAFT);
            case MISSILE_LAUNCHER -> textCatalogue.get(TextKey.GROUND_COMBAT_MISSILE);
        };
        CharsetBlitter.drawText6x8(canvas, charset, SIDEBAR_TEXT_X, SIDEBAR_NAME_Y, 8, label, TEXT_HIGHLIGHT_COLOUR);
        CharsetBlitter.drawText6x8(
                canvas,
                charset,
                SIDEBAR_TEXT_X,
                SIDEBAR_PRIMARY_STAT_Y,
                9,
                textCatalogue.format(TextKey.GROUND_COMBAT_PCS_COUNT, Map.of("count", selected.count())),
                TEXT_NORMAL_COLOUR);
        int strength = selected.displayStrength();
        CharsetBlitter.drawText6x8(
                canvas,
                charset,
                SIDEBAR_TEXT_X,
                SIDEBAR_SECONDARY_STAT_Y,
                9,
                textCatalogue.format(TextKey.GROUND_COMBAT_STR_VALUE, Map.of("count", strength)),
                TEXT_NORMAL_COLOUR);
    }

    private static void drawUnitSprite(
            IndexedCanvas canvas,
            IndexedPicture unitIcons,
            int frameOneBased,
            int sheetOneBased,
            int dstX,
            int dstY,
            CardinalDirection direction) {
        int sx0 = (Math.clamp(frameOneBased, 1, 20) - 1) * TILE_SIZE;
        int sy0 = (Math.clamp(sheetOneBased, 1, 3) - 1) * TILE_SIZE;
        for (int y = 0; y < TILE_SIZE; y++) {
            for (int x = 0; x < TILE_SIZE; x++) {
                int raw = unitIcons.indexAt(sx0 + x, sy0 + y);
                if (raw == 0) {
                    continue;
                }
                int shifted = (raw + SPRITE_PALETTE_OFFSET) & 0xFF;
                int tx = switch (direction) {
                    case NORTH -> y;
                    case EAST -> 15 - x;
                    case SOUTH -> 15 - y;
                    case WEST -> x;
                };
                int ty = switch (direction) {
                    case NORTH -> x;
                    case EAST -> 15 - y;
                    case SOUTH -> 15 - x;
                    case WEST -> y;
                };
                blitFieldClippedPixel(canvas, dstX + tx, dstY + ty, shifted);
            }
        }
    }

    private static void drawEffectSprite(
            IndexedCanvas canvas, IndexedPicture fxIcons, int frameOneBased, int sheetOneBased, int dstX, int dstY) {
        int sx0 = (Math.clamp(frameOneBased, 1, 20) - 1) * TILE_SIZE;
        int sy0 = (Math.clamp(sheetOneBased, 1, 2) - 1) * TILE_SIZE;
        for (int y = 0; y < TILE_SIZE; y++) {
            for (int x = 0; x < TILE_SIZE; x++) {
                int raw = fxIcons.indexAt(sx0 + x, sy0 + y);
                if (raw != 0) {
                    blitFieldClippedPixel(canvas, dstX + x, dstY + y, (raw + SPRITE_PALETTE_OFFSET) & 0xFF);
                }
            }
        }
    }

    private static void drawProjectileSprite(
            IndexedCanvas canvas, IndexedPicture fxIcons, int dstX, int dstY, ProjectileHeading heading) {
        int sx0 = (projectileSpriteColumn(heading) * PROJECTILE_WIDTH) + 1;
        for (int y = 0; y < PROJECTILE_HEIGHT; y++) {
            for (int x = 0; x < PROJECTILE_WIDTH; x++) {
                int sx = sx0 + x;
                if (sx >= fxIcons.width()) {
                    continue;
                }
                int raw = fxIcons.indexAt(sx, PROJECTILE_SRC_Y + y);
                if (raw != 0) {
                    blitFieldClippedPixel(canvas, dstX + x, dstY + y, (raw + SPRITE_PALETTE_OFFSET) & 0xFF);
                }
            }
        }
    }

    private static GroundBaseView findBase(List<GroundBaseView> bases, boolean attackerSide, int slotIndex) {
        for (GroundBaseView base : bases) {
            if ((base.side() == BattleSide.ATTACKER) == attackerSide && base.slotIndex() == slotIndex) {
                return base;
            }
        }
        return null;
    }

    private static GroundUnitView findUnit(List<GroundUnitView> units, boolean attackerSide, int slotIndex) {
        for (GroundUnitView unit : units) {
            if ((unit.side() == BattleSide.ATTACKER) == attackerSide && unit.slotIndex() == slotIndex) {
                return unit;
            }
        }
        return null;
    }

    private static int unitPixelX(GroundUnitView unit) {
        return (unit.x() * TILE_SIZE) + (unit.step() * unit.direction().dx()) + ARENA_X;
    }

    private static int unitPixelY(GroundUnitView unit) {
        return (unit.y() * TILE_SIZE) + (unit.step() * unit.direction().dy()) + ARENA_ORIGIN_Y;
    }

    private static void blitFieldClippedPixel(IndexedCanvas canvas, int x, int y, int colourIndex) {
        if (x >= ARENA_X && x < ARENA_X + ARENA_WIDTH && y >= ARENA_TOP_Y && y < ARENA_TOP_Y + ARENA_HEIGHT) {
            canvas.setPixel(x, y, colourIndex);
        }
    }
}
