package org.openreunion.desktop;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.facilities.SurfaceTerrain;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.FacilityPictureAsset;
import org.openreunion.media.asset.PlanetPictureAsset;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.PreparedSurfaceMap;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonyEconomyView;
import org.openreunion.session.projection.FacilityView;
import org.openreunion.ui.screen.colony.SurfaceRadarGeometry;

/**
 * Composites Colony Surface ({@code DESIGNER.PIC}) and Mine Control ({@code MINER.PIC}) views into the canonical
 * {@code 320x200} indexed canvas.
 */
final class ColonySurfaceRenderer {
    private static final int[][] DESIGNER_MODE3_BEVELS = {
        {94, 5, 2, 68, 226, 56},
        {97, 5, 2, 68, 314, 56},
        {106, 5, 90, 2, 226, 54},
        {106, 8, 90, 2, 226, 124},
        {100, 5, 2, 65, 94, 129},
        {103, 5, 2, 65, 314, 129},
        {106, 11, 111, 2, 94, 127},
        {106, 14, 111, 2, 205, 127},
        {106, 17, 111, 2, 94, 194},
        {106, 20, 111, 2, 205, 194}
    };

    private ColonySurfaceRenderer() {}

    /**
     * Renders Colony Surface ({@code GRAFIKA/DESIGNER.PIC}, terrain, buildings, radar, preview well, and info modes).
     */
    static void renderColonySurface(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            CharsetGlyphSheet charset,
            CampaignView.Active active,
            DesktopUiState ui) {
        IndexedPicture designerPic = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.DESIGNER);
        dac.loadScenePaletteRange(designerPic, 0x40, 112);
        canvas.blitOpaque(designerPic, 0, 0, 320, 151, 0, 49, 0x40);
        canvas.fillRect(93, 53, 224, 144, 0x40);

        ColonyEconomyView eco = active.economy();
        String bodyId = eco.selectedBodyId();
        var bodyOpt = eco.body(bodyId);
        var desc = DesktopWorldTextCatalogue.describeBodySurface(catalogue, bodyId);
        int tb = desc.terrainBinding();
        boolean ownBody = bodyOpt.map(BodyEconomyView::ownedByPlayer).orElse(false);
        int infoLevel = DesktopInputSupport.knownInfoLevel(active, bodyId);
        boolean surveyed = ownBody || infoLevel >= 20;
        boolean buildable = ownBody && bodyOpt.map(BodyEconomyView::founded).orElse(false);

        PreparedSurfaceMap surfaceMap = repo.readSurfaceMap(mediaSet, desc.mapAsset());
        IndexedPicture felszPic = repo.readIndexedPicture(mediaSet, PlanetPictureAsset.surfaceTiles(tb));
        PlanetPictureAsset epulAsset = (ownBody
                        || !bodyOpt.map(BodyEconomyView::hasAlienSurfaceOverlay).orElse(false))
                ? PlanetPictureAsset.buildings(tb)
                : PlanetPictureAsset.buildingsNight(tb);
        IndexedPicture epulPic = repo.readIndexedPicture(mediaSet, epulAsset);
        IndexedPicture radarPic = repo.readIndexedPicture(mediaSet, PlanetPictureAsset.radar(tb));
        dac.loadScenePaletteRange(felszPic, 0xB0, 64);

        boolean infoMode = ui.surfaceMode() == DesktopUiState.SurfaceMode.CATALOGUE_INFO
                || ui.surfaceMode() == DesktopUiState.SurfaceMode.INSPECT;

        if (surveyed && !infoMode) {
            renderSurfaceMapViewport(canvas, repo, mediaSet, catalogue, eco, ui, tb, surfaceMap, felszPic, epulPic);
        } else if (infoMode) {
            renderSurfaceInfoPanel(canvas, dac, designerPic, repo, mediaSet, catalogue, charset, eco, ui);
        }

        // Left panel controls extracted from hidden DESIGNER.PIC widget atlas
        boolean buildLit = ui.surfaceMode() == DesktopUiState.SurfaceMode.BUILD && ui.isSurfaceBlinkOn();
        boolean destroyLit = ui.surfaceMode() == DesktopUiState.SurfaceMode.DEMOLISH && ui.isSurfaceBlinkOn();
        canvas.blitOpaque(designerPic, buildLit ? 150 : 106, 23, 44, 13, 0, 50, 0x40);
        canvas.blitOpaque(designerPic, destroyLit ? 150 : 106, 36, 44, 13, 45, 50, 0x40);

        int selKind = ui.selectedFacilityKind();
        int upArrowCol = selKind <= 1 ? 0 : 1;
        int downArrowCol = selKind >= 25 ? 2 : 3;
        canvas.blitOpaque(designerPic, 106 + (upArrowCol * 12), 50, 12, 32, 0, 64, 0x40);
        canvas.blitOpaque(designerPic, 106 + (downArrowCol * 12), 50, 12, 32, 0, 97, 0x40);

        dac.restoreSceneFontRamps();
        if (surveyed && buildable) {
            renderSurfacePreviewWell(canvas, felszPic, epulPic, selKind);
            CharsetBlitter.drawText6x8(
                    canvas,
                    charset,
                    3,
                    130,
                    14,
                    DesktopWorldTextCatalogue.facilityDisplayName(selKind, ui.textCatalogue()),
                    0xF9);
        } else {
            canvas.fillRect(12, 64, 77, 64, 0x40);
            canvas.fillRect(3, 130, 84, 8, 0x40);
        }

        if (surveyed) {
            renderSurfaceRadar(
                    canvas, eco, bodyId, surfaceMap, radarPic, epulPic, ui.surfaceScrollX(), ui.surfaceScrollY());
        }
    }

    /** Renders Mine Control ({@code GRAFIKA/MINER.PIC}, {@code SZAMOK.PIC}, droids, and 6 mineral rows). */
    static void renderMineControl(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            CharsetGlyphSheet charset,
            CampaignView.Active active) {
        IndexedPicture minerPic = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.MINER);
        dac.loadScenePaletteRange(minerPic, 0x40, 177);
        canvas.blitOpaque(minerPic, 0, 0, 320, 151, 0, 49, 0x40);

        IndexedPicture szamokPic = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.SZAMOK);
        dac.loadScenePaletteRange(szamokPic, 0x40, 176);
        dac.restoreSceneFontRamps();

        ColonyEconomyView eco = active.economy();
        String bodyId = eco.selectedBodyId();
        var body = eco.body(bodyId).orElse(null);
        var desc = DesktopWorldTextCatalogue.describeBodySurface(catalogue, bodyId);
        int activeDroids = Math.clamp(body != null ? body.deployedDroids() : 0, 0, 9);
        int rawStock;
        if ("amnesty.p5".equals(bodyId)) {
            rawStock = eco.homeItemStock().getOrDefault("miner-droid", 0);
        } else {
            rawStock = active.localForces().stream()
                    .filter(lf -> lf.bodyId().equals(bodyId))
                    .findFirst()
                    .map(lf -> lf.items().size() > 12 ? lf.items().get(12) : 0)
                    .orElse(0);
        }
        int stock = Math.clamp(rawStock, 0, 99);
        int capacity = Math.clamp(countMiningBuildings(eco, bodyId), 0, 99);

        canvas.blitOpaque(szamokPic, (activeDroids % 5) * 64, (activeDroids / 5) * 35, 48, 35, 34, 144, 0x40);
        canvas.blitOpaque(szamokPic, (stock / 10) * 16, 70, 16, 35, 112, 144, 0x40);
        canvas.blitOpaque(szamokPic, (stock % 10) * 16, 70, 16, 35, 128, 144, 0x40);
        canvas.blitOpaque(szamokPic, 163 + ((capacity / 10) * 13), 71, 13, 9, 113, 113, 0x40);
        canvas.blitOpaque(szamokPic, 163 + ((capacity % 10) * 13), 71, 13, 9, 126, 113, 0x40);

        CampaignResources stores = body != null ? body.ores() : active.resources();
        long[] oreAmounts = {
            stores.detoxin(), stores.energon(), stores.kremir(), stores.lepitium(), stores.raenium(), stores.texon()
        };
        boolean canExtract = body != null
                && body.ownedByPlayer()
                && (body.founded() || DesktopInputSupport.isBodyMiningReady(active, bodyId) || activeDroids > 0);
        for (int k = 0; k < 6; k++) {
            int y = 57 + (k * 8);
            String amtText = oreAmounts[k] == 0
                    ? "     -"
                    : String.format(Locale.ROOT, "%6d", Math.min(999_999L, oreAmounts[k]));
            CharsetBlitter.drawText6x8(canvas, charset, 59, y, 6, amtText, 0xF9);
            if (canExtract) {
                String rateText;
                if (k == 0) {
                    // Detoxin extraction rate remains "--" in Original presentation.
                    rateText = "--";
                } else {
                    int dep = desc.deposit(k);
                    rateText = dep < 10 ? " -" : String.format(Locale.ROOT, "%2d", (dep * activeDroids) / 10);
                }
                CharsetBlitter.drawText6x8(canvas, charset, 113, y, 2, rateText, 0xF9);
            }
        }
    }

    private static void renderSurfaceMapViewport(
            IndexedCanvas canvas,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            ColonyEconomyView eco,
            DesktopUiState ui,
            int terrainBinding,
            PreparedSurfaceMap map,
            IndexedPicture felszPic,
            IndexedPicture epulPic) {
        IndexedPicture fanimPic = PlanetPictureAsset.trySurfaceAnimation(terrainBinding)
                .filter(asset -> mediaSet.findMember(asset).isPresent())
                .map(asset -> repo.readIndexedPicture(mediaSet, asset))
                .orElse(null);
        int staticTiles = (felszPic.width() / 16) * (felszPic.height() / 16);
        int animFrame = ui.surfaceTerrainFrameIndex();

        int scrollX = ui.surfaceScrollX();
        int scrollY = ui.surfaceScrollY();
        for (int r = 0; r < 9; r++) {
            int mr = scrollY + r;
            if (mr >= map.height()) {
                continue;
            }
            for (int c = 0; c < 14; c++) {
                int mc = scrollX + c;
                if (mc >= map.width()) {
                    continue;
                }
                int tile = map.tileAt(mc, mr);
                int dstX = 93 + (c * 16);
                int dstY = 53 + (r * 16);
                if (tile < staticTiles || fanimPic == null) {
                    int clamped = Math.min(tile, Math.max(0, staticTiles - 1));
                    canvas.blitOpaque(felszPic, (clamped % 20) * 16, (clamped / 20) * 16, 16, 16, dstX, dstY, 0xB0);
                } else {
                    blitSurfaceAnimTile(canvas, fanimPic, tile - staticTiles, animFrame, dstX, dstY);
                }
            }
        }

        String selectedBody = eco.selectedBodyId();
        boolean blinkOn = ui.isSurfaceBlinkOn();
        for (var f : eco.facilities()) {
            if (!f.bodyId().equals(selectedBody)
                    || f.column() == SurfaceTerrain.UNPLACED_COORD
                    || f.row() == SurfaceTerrain.UNPLACED_COORD) {
                continue;
            }
            SurfaceBuildingTiles.BuildingTiles tiles = SurfaceBuildingTiles.forFacility(f.typeId());
            if (tiles == null) {
                continue;
            }
            boolean unfinished = f.remainingWork() > 0;
            for (int dy = 0; dy < tiles.rows(); dy++) {
                int vr = (f.row() - 1 + dy) - scrollY;
                if (vr < 0 || vr >= 9) {
                    continue;
                }
                for (int dx = 0; dx < tiles.columns(); dx++) {
                    int vc = (f.column() - 1 + dx) - scrollX;
                    if (vc < 0 || vc >= 14) {
                        continue;
                    }
                    int ord = SurfaceBuildingTiles.tileOrdinalForStage(tiles, dx, dy, f.remainingWork());
                    int sx = (ord % 20) * 16;
                    int sy = (ord / 20) * 16;
                    int dstX = 93 + (vc * 16);
                    int dstY = 53 + (vr * 16);
                    if (sx + 16 <= epulPic.width() && sy + 16 <= epulPic.height()) {
                        canvas.blitOpaque(epulPic, sx, sy, 16, 16, dstX, dstY, 0xB0);
                    }
                    if (!unfinished && !f.powered() && blinkOn) {
                        canvas.drawRectOutlineZeroBased(dstX + 4, dstY + 4, dstX + 11, dstY + 11, 0x11);
                        canvas.drawRectOutlineZeroBased(dstX + 5, dstY + 5, dstX + 10, dstY + 10, 0x14);
                        canvas.drawRectOutlineZeroBased(dstX + 6, dstY + 6, dstX + 9, dstY + 9, 0x11);
                    }
                }
            }
        }

        // Mode 2 placement cursor preview and footprint outline (0x0A clear if legal tile fit, else 0x14 red)
        if (ui.surfaceMode() == DesktopUiState.SurfaceMode.BUILD
                && ui.pointerSceneX() >= 93
                && ui.pointerSceneX() <= 316
                && ui.pointerSceneY() >= 53
                && ui.pointerSceneY() <= 196) {
            int vc = (ui.pointerSceneX() - 93) / 16;
            int vr = (ui.pointerSceneY() - 53) / 16;
            String typeId = DesktopWorldTextCatalogue.facilityTypeIdForKind(ui.selectedFacilityKind());
            SurfaceBuildingTiles.BuildingTiles previewTiles = SurfaceBuildingTiles.forFacility(typeId);
            if (previewTiles != null) {
                int w = previewTiles.columns();
                int h = previewTiles.rows();
                boolean allCellsClear = true;
                for (int dy = 0; dy < h && allCellsClear; dy++) {
                    for (int dx = 0; dx < w; dx++) {
                        int mc = scrollX + vc + dx + 1;
                        int mr = scrollY + vr + dy + 1;
                        if (vc + dx >= 14
                                || vr + dy >= 9
                                || mc < 1
                                || mr < 1
                                || mc > map.width()
                                || mr > map.height()
                                || DesktopWorldTextCatalogue.isTerrainTileBlocked(
                                        catalogue, terrainBinding, map.tileAt(mc - 1, mr - 1))
                                || !isPlacementCellOpen(eco, selectedBody, mc, mr, map)) {
                            allCellsClear = false;
                            break;
                        }
                    }
                }
                int frameColour = allCellsClear ? 0x0A : 0x14;
                for (int dy = 0; dy < h; dy++) {
                    if (vr + dy >= 9) {
                        continue;
                    }
                    for (int dx = 0; dx < w; dx++) {
                        if (vc + dx >= 14) {
                            continue;
                        }
                        int gx = 93 + ((vc + dx) * 16);
                        int gy = 53 + ((vr + dy) * 16);
                        int ord = previewTiles.tileAt(dx, dy);
                        int sx = (ord % 20) * 16;
                        int sy = (ord / 20) * 16;
                        if (sx + 15 <= epulPic.width() && sy + 15 <= epulPic.height()) {
                            canvas.blitOpaque(epulPic, sx + 1, sy + 1, 14, 14, gx + 1, gy + 1, 0xB0);
                        }
                        canvas.drawRectOutlineZeroBased(gx, gy, gx + 15, gy + 15, frameColour);
                    }
                }
            }
        }
    }

    private static void renderSurfaceInfoPanel(
            IndexedCanvas canvas,
            VgaDac dac,
            IndexedPicture designerPic,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            CharsetGlyphSheet charset,
            ColonyEconomyView eco,
            DesktopUiState ui) {
        canvas.fillRect(93, 53, 224, 144, 0x40);
        for (int[] s : DESIGNER_MODE3_BEVELS) {
            canvas.blitOpaque(designerPic, s[0], s[1], s[2], s[3], s[4], s[5], 0x40);
        }
        int kind = ui.selectedFacilityKind();
        FacilityView inspected = findInspectedFacility(eco, ui.inspectedFacilityId());
        if (ui.surfaceMode() == DesktopUiState.SurfaceMode.INSPECT && inspected != null) {
            kind = DesktopWorldTextCatalogue.facilityKindOrdinal(inspected.typeId());
        }
        IndexedPicture epuletPic = repo.readIndexedPicture(mediaSet, FacilityPictureAsset.of(kind));
        dac.loadScenePaletteRange(epuletPic, 0x40, 112);
        dac.restoreSceneFontRamps();
        canvas.blitOpaque(epuletPic, 2, 2, 86, 68, 228, 56, 0x40);

        TextCatalogue textCatalogue = ui.textCatalogue();
        String typeId = DesktopWorldTextCatalogue.facilityTypeIdForKind(kind);
        var info = DesktopWorldTextCatalogue.describeFacility(catalogue, typeId);
        CharsetBlitter.drawText6x8(
                canvas, charset, 117, 59, 18, DesktopWorldTextCatalogue.facilityDisplayName(kind, textCatalogue), 0xF9);

        int category = DesktopWorldTextCatalogue.facilityCategoryOrdinal(typeId);
        int[] rows = DesktopWorldTextCatalogue.surfaceCategoryRows(category);
        if (ui.surfaceMode() == DesktopUiState.SurfaceMode.INSPECT && inspected != null) {
            String status = inspected.powered()
                    ? textCatalogue.get(TextKey.SURFACE_INFO_STATUS_ACTIVE)
                    : textCatalogue.get(TextKey.SURFACE_INFO_STATUS_PASSIVE);
            CharsetBlitter.drawText6x8(canvas, charset, 98, 70, 21, status, 0xFC);

            int prodRow = rows[0];
            if (prodRow > 0) {
                String prodText;
                if (!inspected.powered()) {
                    prodText = textCatalogue.get(TextKey.SURFACE_INFO_PROD_NONE);
                } else if (category == 2) {
                    int detoxin = DesktopWorldTextCatalogue.describeBodySurface(catalogue, eco.selectedBodyId())
                            .deposit(0);
                    prodText = detoxin < 10
                            ? textCatalogue.get(TextKey.SURFACE_INFO_PROD_NONE)
                            : textCatalogue.format(TextKey.SURFACE_INFO_PROD_TONNES, Map.of("count", detoxin / 10));
                } else {
                    int scaled = ((inspected.output() * info.powerGeneration()) / 100);
                    int actual = (scaled * Math.max(0, inspected.working())) / 100;
                    prodText = textCatalogue.format(TextKey.SURFACE_INFO_PROD_KWH, Map.of("count", actual));
                }
                CharsetBlitter.drawText6x8(canvas, charset, 98, 70 + (prodRow * 9), 21, prodText, 0xFC);
            }

            int workersRow = rows[1];
            if (workersRow > 0) {
                int activeWorkers = inspected.powered() ? inspected.workers() : 0;
                CharsetBlitter.drawText6x8(
                        canvas,
                        charset,
                        98,
                        70 + (workersRow * 9),
                        21,
                        textCatalogue.format(
                                TextKey.SURFACE_INFO_WORKERS_RATIO,
                                Map.of("count", activeWorkers, "total", info.workerDemand())),
                        0xFC);
            }

            int energyRow = rows[2];
            if (energyRow > 0) {
                int activeEnergy = inspected.powered() ? inspected.energy() : 0;
                CharsetBlitter.drawText6x8(
                        canvas,
                        charset,
                        98,
                        70 + (energyRow * 9),
                        21,
                        textCatalogue.format(TextKey.SURFACE_INFO_ENERGY, Map.of("count", activeEnergy)),
                        0xFC);
            }

            int lastRow = 0;
            if (energyRow > 0) {
                lastRow = energyRow;
            } else if (workersRow > 0) {
                lastRow = workersRow;
            } else if (prodRow > 0) {
                lastRow = prodRow;
            }
            int activeWorking = inspected.powered() ? inspected.working() : 0;
            CharsetBlitter.drawText6x8(
                    canvas,
                    charset,
                    98,
                    70 + ((lastRow + 1) * 9),
                    21,
                    textCatalogue.format(TextKey.SURFACE_INFO_WORKING, Map.of("percent", activeWorking)),
                    0xFC);
        } else {
            CharsetBlitter.drawText6x8(
                    canvas,
                    charset,
                    98,
                    70,
                    20,
                    textCatalogue.format(TextKey.SURFACE_INFO_COST, Map.of("price", info.cost())),
                    0xFC);

            int prodRow = rows[0];
            if (prodRow > 0) {
                String prodText = (category == 2 || category == 9)
                        ? textCatalogue.get(TextKey.SURFACE_INFO_PROD_MINE)
                        : textCatalogue.format(TextKey.SURFACE_INFO_PROD_KWH, Map.of("count", info.powerGeneration()));
                CharsetBlitter.drawText6x8(canvas, charset, 98, 70 + (prodRow * 9), 21, prodText, 0xFC);
            }

            int workersRow = rows[1];
            if (workersRow > 0) {
                CharsetBlitter.drawText6x8(
                        canvas,
                        charset,
                        98,
                        70 + (workersRow * 9),
                        21,
                        textCatalogue.format(TextKey.SURFACE_INFO_WORKERS_DEMAND, Map.of("count", info.workerDemand())),
                        0xFC);
            }

            int energyRow = rows[2];
            if (energyRow > 0) {
                CharsetBlitter.drawText6x8(
                        canvas,
                        charset,
                        98,
                        70 + (energyRow * 9),
                        21,
                        textCatalogue.format(TextKey.SURFACE_INFO_ENERGY, Map.of("count", info.energyDemand())),
                        0xFC);
            }
        }

        List<String> lore = DesktopDialogueTextCatalogue.facilityLoreLines(repo, mediaSet, kind);
        if (!lore.isEmpty()) {
            CharsetBlitter.drawCp437Text6x8(canvas, charset, 100, 134, 35, lore.get(0), 0xFC);
            for (int i = 1; i < lore.size() && i < 6; i++) {
                CharsetBlitter.drawCp437Text6x8(canvas, charset, 100, 139 + (i * 9), 35, lore.get(i), 0xF9);
            }
        }
    }

    private static void renderSurfacePreviewWell(
            IndexedCanvas canvas, IndexedPicture felszPic, IndexedPicture epulPic, int kind) {
        canvas.fillRect(12, 64, 77, 64, 0xB0);
        for (int ry = 0; ry < 4; ry++) {
            for (int cx = 0; cx < 5; cx++) {
                int w = cx == 4 ? 13 : 16;
                canvas.blitOpaque(felszPic, 0, 0, w, 16, 12 + (cx * 16), 64 + (ry * 16), 0xB0);
            }
        }
        String typeId = DesktopWorldTextCatalogue.facilityTypeIdForKind(kind);
        SurfaceBuildingTiles.BuildingTiles tiles = SurfaceBuildingTiles.forFacility(typeId);
        if (tiles == null) {
            return;
        }
        int totalW = tiles.columns() * 16;
        int totalH = tiles.rows() * 16;
        int startX = 12 + ((77 - totalW) / 2);
        int startY = 64 + ((64 - totalH) / 2);
        for (int dy = 0; dy < tiles.rows(); dy++) {
            for (int dx = 0; dx < tiles.columns(); dx++) {
                int ord = tiles.tileAt(dx, dy);
                int sx = (ord % 20) * 16;
                int sy = (ord / 20) * 16;
                if (sx + 16 <= epulPic.width() && sy + 16 <= epulPic.height()) {
                    canvas.blitOpaque(epulPic, sx, sy, 16, 16, startX + (dx * 16), startY + (dy * 16), 0xB0);
                }
            }
        }
    }

    private static void renderSurfaceRadar(
            IndexedCanvas canvas,
            ColonyEconomyView eco,
            String bodyId,
            PreparedSurfaceMap map,
            IndexedPicture radarPic,
            IndexedPicture epulPic,
            int scrollX,
            int scrollY) {
        var geom = SurfaceRadarGeometry.forMapSize(map.width(), map.height());
        boolean hasRadar = eco.facilities().stream()
                .anyMatch(f -> f.bodyId().equals(bodyId)
                        && "radar".equals(f.typeId())
                        && f.remainingWork() == 0
                        && f.powered());
        int scale = geom.scale();
        if (!hasRadar) {
            canvas.fillRect(geom.radarX(), geom.radarY(), map.width() * scale, map.height() * scale, 0x40);
        } else {
            int maxRadarTiles = (radarPic.width() / 4) * 4;
            for (int my = 0; my < map.height(); my++) {
                for (int mx = 0; mx < map.width(); mx++) {
                    int tile = Math.min(map.tileAt(mx, my), Math.max(0, maxRadarTiles - 1));
                    int rx = (tile % 20) * 4;
                    int ry = (tile / 20) * 4;
                    for (int dy = 0; dy < scale; dy++) {
                        for (int dx = 0; dx < scale; dx++) {
                            int px = radarPic.indexAt(rx + 1 + dx, ry + 1 + dy);
                            canvas.setPixel(
                                    geom.radarX() + (mx * scale) + dx,
                                    geom.radarY() + (my * scale) + dy,
                                    (px + 0xB0) & 0xFF);
                        }
                    }
                }
            }
            for (var f : eco.facilities()) {
                if (!f.bodyId().equals(bodyId)
                        || f.column() == SurfaceTerrain.UNPLACED_COORD
                        || f.row() == SurfaceTerrain.UNPLACED_COORD
                        || f.column() > map.width()
                        || f.row() > map.height()) {
                    continue;
                }
                var tiles = SurfaceBuildingTiles.forFacility(f.typeId());
                if (tiles == null) {
                    continue;
                }
                for (int dy = 0; dy < tiles.rows(); dy++) {
                    for (int dx = 0; dx < tiles.columns(); dx++) {
                        int ord = SurfaceBuildingTiles.tileOrdinalForStage(tiles, dx, dy, f.remainingWork());
                        int sx = ((ord % 20) * 16) + 8;
                        int sy = ((ord / 20) * 16) + 8;
                        int px = (sx < epulPic.width() && sy < epulPic.height())
                                ? ((epulPic.indexAt(sx, sy) + 0xB0) & 0xFF)
                                : 0xD0;
                        int tx = f.column() - 1 + dx;
                        int ty = f.row() - 1 + dy;
                        if (tx >= 0 && tx < map.width() && ty >= 0 && ty < map.height()) {
                            canvas.fillRect(
                                    geom.radarX() + (tx * scale), geom.radarY() + (ty * scale), scale, scale, px);
                        }
                    }
                }
            }
        }
        var border = geom.borderOutlineZeroBased();
        canvas.drawRectOutlineZeroBased(
                border.x(), border.y(), border.inclusiveRight(), border.inclusiveBottom(), 0xA0);
        var view = geom.viewportBoxZeroBased(scrollX, scrollY);
        canvas.drawRectOutlineZeroBased(view.x(), view.y(), view.inclusiveRight(), view.inclusiveBottom(), 0x70);
    }

    private static void blitSurfaceAnimTile(
            IndexedCanvas canvas, IndexedPicture fanimPic, int localTileIndex, int animFrame, int dstX, int dstY) {
        if (localTileIndex < 0) {
            return;
        }
        int tilesPerRow = fanimPic.width() / 16;
        int bandHeight = fanimPic.height() / DesktopSceneAnimations.SURFACE_TERRAIN_FRAMES;
        if (tilesPerRow <= 0 || bandHeight < 16) {
            return;
        }
        int sx = (localTileIndex % tilesPerRow) * 16;
        int bandSy = (localTileIndex / tilesPerRow) * 16;
        int sy = (animFrame * bandHeight) + bandSy;
        if (sx + 16 <= fanimPic.width() && bandSy + 16 <= bandHeight && sy + 16 <= fanimPic.height()) {
            canvas.blitOpaque(fanimPic, sx, sy, 16, 16, dstX, dstY, 0xB0);
        }
    }

    private static int countMiningBuildings(ColonyEconomyView eco, String bodyId) {
        int count = 0;
        for (var f : eco.facilities()) {
            if (f.bodyId().equals(bodyId) && ("mine".equals(f.typeId()) || "miner-station".equals(f.typeId()))) {
                count++;
            }
        }
        return count;
    }

    private static FacilityView findInspectedFacility(ColonyEconomyView eco, String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        for (var f : eco.facilities()) {
            if (f.facilityId().equals(id)) {
                return f;
            }
        }
        return null;
    }

    private static boolean isPlacementCellOpen(
            ColonyEconomyView eco, String bodyId, int col1Based, int row1Based, PreparedSurfaceMap map) {
        if (col1Based < 1 || row1Based < 1 || col1Based > map.width() || row1Based > map.height()) {
            return false;
        }
        for (var f : eco.facilities()) {
            if (!f.bodyId().equals(bodyId)) {
                continue;
            }
            var tiles = SurfaceBuildingTiles.forFacility(f.typeId());
            int w = tiles != null ? tiles.columns() : 2;
            int h = tiles != null ? tiles.rows() : 2;
            if (col1Based >= f.column()
                    && col1Based < f.column() + w
                    && row1Based >= f.row()
                    && row1Based < f.row() + h) {
                return false;
            }
        }
        return true;
    }
}
