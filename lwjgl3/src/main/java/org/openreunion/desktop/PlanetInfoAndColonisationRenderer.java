package org.openreunion.desktop;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.facilities.ColonyStarterCatalogue;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.AlienPictureAsset;
import org.openreunion.media.asset.PlanetPictureAsset;
import org.openreunion.media.asset.RawTextTableAsset;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.UnitClass;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonisationEditorView;
import org.openreunion.session.projection.ColonyEconomyView;
import org.openreunion.session.projection.KnownBodyView;

/**
 * Composites Planet Info ({@code BOLYGO.PIC} / {@code ALIENNFO.PIC} / {@code NAGY<n>.PIC}) and Colonisation
 * ({@code KOLONIZ.PIC}) views into the canonical {@code 320x200} indexed canvas.
 */
final class PlanetInfoAndColonisationRenderer {
    private PlanetInfoAndColonisationRenderer() {}

    /** Renders Planet Info ({@code BOLYGO.PIC} / {@code ALIENNFO.PIC} / {@code NAGY<n>.PIC}). */
    static void renderPlanetInfo(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            CharsetGlyphSheet charset,
            CampaignView.Active active,
            DesktopUiState ui) {
        TextCatalogue textCatalogue = ui.textCatalogue();
        ColonyEconomyView eco = active.economy();
        String bodyId = eco.selectedBodyId();
        var body = eco.body(bodyId).orElse(null);
        var desc = DesktopWorldTextCatalogue.describeBodySurface(catalogue, bodyId);
        int infoLevel = DesktopInputSupport.knownInfoLevel(active, bodyId);

        if (ui.colonyInfoMode() == 3 && infoLevel > 5) {
            IndexedPicture nagyPic =
                    repo.readIndexedPicture(mediaSet, PlanetPictureAsset.largeGlobe(desc.surfaceCode()));
            dac.loadScenePaletteRange(nagyPic, 0x40, 177);
            dac.restoreSceneFontRamps();
            canvas.blitOpaque(nagyPic, 0, 0, 320, 151, 0, 49, 0x40);
            return;
        }

        int ownerOrd = body != null ? body.visibleOwnerOrdinal() : 0;
        if (ui.colonyInfoMode() == 1 && ownerOrd >= 2 && ownerOrd <= 12 && infoLevel > 39) {
            IndexedPicture alienInfoPic = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.ALIENNFO);
            dac.loadScenePaletteRange(alienInfoPic, 0x40, 177);
            canvas.blitOpaque(alienInfoPic, 0, 0, 320, 151, 0, 49, 0x40);
            IndexedPicture alienFace = repo.readIndexedPicture(mediaSet, AlienPictureAsset.portrait(ownerOrd));
            dac.loadScenePaletteRange(alienFace, 0x60, 144);
            dac.restoreSceneFontRamps();
            canvas.blitOpaque(alienFace, 1, 1, 94, 143, 2, 54, 0x60);
            List<String> lore = repo.readRawSlots(mediaSet, RawTextTableAsset.SPECIES_NAMES, 35);
            int base = (ownerOrd - 1) * 12;
            if (base >= 0 && base < lore.size()) {
                CharsetBlitter.drawCp437Text6x8(canvas, charset, 105, 54, 35, lore.get(base), 0xFC);
                for (int k = 1; k < 12 && (base + k) < lore.size(); k++) {
                    CharsetBlitter.drawCp437Text6x8(
                            canvas, charset, 105, 54 + ((k + 1) * 9), 35, lore.get(base + k), 0xF9);
                }
            }
            Map<UnitClass, Integer> garrison = body.visibleAlienGarrison();
            if (!garrison.isEmpty()) {
                List<UnitClass> spaceUnits =
                        List.of(UnitClass.HUNTER, UnitClass.STARFIGHTER, UnitClass.DESTROYER, UnitClass.CRUISER);
                List<UnitClass> groundUnits = List.of(
                        UnitClass.TROOPER, UnitClass.BATTLE_TANK, UnitClass.AIRCRAFT, UnitClass.MISSILE_LAUNCHER);
                for (int k = 0; k < 4; k++) {
                    int y = 156 + (k * 9);
                    UnitClass spaceUnit = spaceUnits.get(k);
                    if (garrison.containsKey(spaceUnit)) {
                        String label = DesktopResearchAndLogTextCatalogue.inventionResearchName(
                                catalogue, spaceUnit.key(), textCatalogue);
                        CharsetBlitter.drawText6x8(canvas, charset, 104, y, 11, label, 0xF9);
                        CharsetBlitter.drawText6x8(canvas, charset, 170, y, 1, ":", 0xF9);
                        CharsetBlitter.drawText6x8(
                                canvas, charset, 176, y, 3, Integer.toString(garrison.get(spaceUnit)), 0xFC);
                    }
                    UnitClass groundUnit = groundUnits.get(k);
                    if (garrison.containsKey(groundUnit)) {
                        String label = DesktopResearchAndLogTextCatalogue.inventionResearchName(
                                catalogue, groundUnit.key(), textCatalogue);
                        CharsetBlitter.drawText6x8(canvas, charset, 197, y, 16, label, 0xF9);
                        CharsetBlitter.drawText6x8(canvas, charset, 293, y, 1, ":", 0xF9);
                        CharsetBlitter.drawText6x8(
                                canvas, charset, 299, y, 3, Integer.toString(garrison.get(groundUnit)), 0xFC);
                    }
                }
            }
            return;
        }

        IndexedPicture bolygoPic = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.BOLYGO);
        dac.loadScenePaletteRange(bolygoPic, 0x40, 177);
        canvas.blitOpaque(bolygoPic, 0, 0, 320, 151, 0, 49, 0x40);

        boolean ownBody = body != null && body.ownedByPlayer();
        int fajIdx = ownerOrd;
        IndexedPicture fajPic = repo.readIndexedPicture(mediaSet, PlanetPictureAsset.speciesIcon(fajIdx));
        dac.loadScenePaletteRange(fajPic, 0x70, 16);
        canvas.blitOpaque(fajPic, 2, 2, 53, 43, 2, 51, 0x70);

        int planetPreviewCode = (ownBody || infoLevel >= 6) ? desc.surfaceCode() : 0;
        IndexedPicture planetPic =
                repo.readIndexedPicture(mediaSet, PlanetPictureAsset.orbitPreview(planetPreviewCode));
        dac.loadScenePaletteRange(planetPic, 0x50, 32);
        canvas.blitOpaque(planetPic, 2, 2, 92, 51, 2, 147, 0x50);

        IndexedPicture naprPic = repo.readIndexedPicture(mediaSet, PlanetPictureAsset.starSystem(desc.systemOrdinal()));
        dac.loadScenePaletteRange(naprPic, 0x80, 112);
        if (desc.moon()) {
            int mIdx = Math.max(0, desc.moonSystemOrdinal() - 1);
            int mx = 66 + ((mIdx % 14) * 17);
            int my = 34 + ((mIdx / 14) * 17);
            canvas.blitKeyed(naprPic, mx, my, 16, 16, 21, 113, 0x80, 0x80);
        } else {
            int px = ((Math.max(1, desc.planetOrdinal()) - 1) * 32) + 64;
            canvas.blitKeyed(naprPic, px, 1, 32, 32, 13, 105, 0x80, 0x80);
        }
        dac.restoreSceneFontRamps();

        boolean surveyed = ownBody
                || active.knownBodies().stream()
                        .filter(k -> k.bodyId().equals(bodyId))
                        .map(KnownBodyView::surveyed)
                        .findFirst()
                        .orElse(false);
        String displayName = DesktopInputSupport.knownDisplayName(active, bodyId);
        String title;
        if (fajIdx == 1) {
            TextKey key = desc.moon() ? TextKey.PLANET_INFO_HEADER_YOUR_MOON : TextKey.PLANET_INFO_HEADER_YOUR_PLANET;
            title = textCatalogue.format(key, Map.of("body", displayName));
        } else if (fajIdx == 13) {
            TextKey key = desc.moon() ? TextKey.PLANET_INFO_HEADER_ALIEN_MOON : TextKey.PLANET_INFO_HEADER_ALIEN_PLANET;
            title = textCatalogue.format(key, Map.of("body", displayName));
        } else if (fajIdx >= 2
                && fajIdx <= 12
                && body != null
                && !(body.visibleOwnerDisplayName() instanceof LocalisedText.None)) {
            TextKey key = desc.moon() ? TextKey.PLANET_INFO_HEADER_OWNER_MOON : TextKey.PLANET_INFO_HEADER_OWNER_PLANET;
            String ownerLabel = textCatalogue.format(body.visibleOwnerDisplayName());
            if (!body.ownedByPlayer() && body.visibleOwnerOrdinal() >= 2) {
                ownerLabel = DesktopWorldTextCatalogue.resolveFactionPluralByOrdinal(
                        catalogue, body.visibleOwnerOrdinal(), ownerLabel, textCatalogue);
            }
            title = textCatalogue.format(key, Map.of("faction", ownerLabel, "body", displayName));
        } else {
            TextKey key = desc.moon() ? TextKey.PLANET_INFO_HEADER_MOON : TextKey.PLANET_INFO_HEADER_PLANET;
            title = textCatalogue.format(key, Map.of("body", displayName));
        }
        CharsetBlitter.drawText6x8(canvas, charset, 94, 53, 35, title, 0xF9);
        if (body != null) {
            CharsetBlitter.drawText6x8(
                    canvas,
                    charset,
                    97,
                    69,
                    36,
                    DesktopWorldTextCatalogue.formatPopulationAttitude(body, desc, infoLevel, surveyed, textCatalogue),
                    0xF9);
            CharsetBlitter.drawText6x8(
                    canvas,
                    charset,
                    97,
                    85,
                    35,
                    DesktopWorldTextCatalogue.formatTaxRateName(body.taxRate(), ownBody, textCatalogue),
                    0xF9);
            CharsetBlitter.drawText6x8(
                    canvas,
                    charset,
                    97,
                    101,
                    35,
                    DesktopWorldTextCatalogue.formatDevelopmentLabel(body, infoLevel, textCatalogue),
                    0xF9);
            CharsetBlitter.drawText6x8(
                    canvas,
                    charset,
                    97,
                    117,
                    36,
                    DesktopWorldTextCatalogue.formatSurfaceTypeSummary(desc, body, infoLevel, surveyed, textCatalogue),
                    0xF9);
            CharsetBlitter.drawText6x8(
                    canvas,
                    charset,
                    124,
                    133,
                    6,
                    DesktopWorldTextCatalogue.formatDiameter(infoLevel, desc, textCatalogue),
                    0xF9);
            CharsetBlitter.drawText6x8(
                    canvas,
                    charset,
                    272,
                    133,
                    4,
                    DesktopWorldTextCatalogue.formatTemperature(infoLevel, desc.surfaceCode(), textCatalogue),
                    0xF9);
            boolean mineable = DesktopInputSupport.isBodyMiningReady(active, bodyId);
            for (int k = 0; k < 6; k++) {
                String oreVal;
                if (!ownBody && infoLevel < 10) {
                    oreVal = textCatalogue.get(TextKey.PLANET_INFO_MINERAL_UNKNOWN);
                } else if (!mineable || desc.deposit(k) < 10) {
                    oreVal = textCatalogue.get(TextKey.PLANET_INFO_MINERAL_NO);
                } else {
                    oreVal = textCatalogue.get(TextKey.PLANET_INFO_MINERAL_YES);
                }
                CharsetBlitter.drawText6x8(canvas, charset, 160, 149 + (k * 8), 3, oreVal, 0xF9);
            }
            List<String> assets = formatRightAssetList(eco, body, bodyId, infoLevel, textCatalogue);
            for (int k = 0; k < 6; k++) {
                String line = k < assets.size() ? assets.get(k) : "";
                CharsetBlitter.drawText6x8(canvas, charset, 194, 149 + (k * 8), 20, line, 0xF9);
            }
        }
    }

    /**
     * Renders the Colonisation screen ({@code GRAFIKA/KOLONIZ.PIC}, six starter slots from {@code PLANETS/EPUL*.PIC},
     * chequerboard dithering on unselected slots, and F9 cost labels).
     */
    static void renderColonisation(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            CharsetGlyphSheet charset,
            CampaignView.Active active,
            TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        ColonisationEditorView editor = active.economy().colonisationEditor();
        if (!editor.open() || editor.bodyId().isEmpty()) {
            canvas.fillRect(0, 49, IndexedCanvas.WIDTH, 151, 0x40);
            return;
        }
        IndexedPicture kolonizPic = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.KOLONIZ);
        dac.loadScenePaletteRange(kolonizPic, 0x40, 176);
        canvas.blitOpaque(kolonizPic, 0, 0, IndexedCanvas.WIDTH, 151, 0, 49, 0x40);

        int tb = DesktopWorldTextCatalogue.describeBodySurface(catalogue, editor.bodyId())
                .terrainBinding();
        IndexedPicture epulPic = repo.readIndexedPicture(mediaSet, PlanetPictureAsset.buildings(tb));
        dac.loadScenePaletteRange(epulPic, 0x90, 64);

        for (ColonisationEditorView.ColonisationSlotView slot : editor.slots()) {
            ColonyStarterCatalogue.Entry entry = ColonyStarterCatalogue.slot(slot.slotIndex());
            SurfaceBuildingTiles.BuildingTiles tiles = SurfaceBuildingTiles.forFacility(slot.facilityTypeId());
            if (tiles != null) {
                for (int dy = 0; dy < tiles.rows(); dy++) {
                    for (int dx = 0; dx < tiles.columns(); dx++) {
                        int ord = tiles.tileAt(dx, dy);
                        int sx = (ord % SurfaceBuildingTiles.SHEET_COLUMNS) * SurfaceBuildingTiles.TILE_PIXELS;
                        int sy = (ord / SurfaceBuildingTiles.SHEET_COLUMNS) * SurfaceBuildingTiles.TILE_PIXELS;
                        if (sx + SurfaceBuildingTiles.TILE_PIXELS <= epulPic.width()
                                && sy + SurfaceBuildingTiles.TILE_PIXELS <= epulPic.height()) {
                            canvas.blitOpaque(
                                    epulPic,
                                    sx,
                                    sy,
                                    SurfaceBuildingTiles.TILE_PIXELS,
                                    SurfaceBuildingTiles.TILE_PIXELS,
                                    entry.screenX() + (dx * SurfaceBuildingTiles.TILE_PIXELS),
                                    entry.screenY() + (dy * SurfaceBuildingTiles.TILE_PIXELS),
                                    0x90);
                        }
                    }
                }
                if (!slot.selected()) {
                    int widthPx = tiles.columns() * SurfaceBuildingTiles.TILE_PIXELS;
                    int heightPx = tiles.rows() * SurfaceBuildingTiles.TILE_PIXELS;
                    for (int y = entry.screenY(); y < entry.screenY() + heightPx; y++) {
                        for (int x = entry.screenX(); x < entry.screenX() + widthPx; x++) {
                            if (((x + y) & 1) == 0) {
                                canvas.setPixel(x, y, 0x40);
                            }
                        }
                    }
                }
            }
        }
        dac.restoreSceneFontRamps();
        for (ColonisationEditorView.ColonisationSlotView slot : editor.slots()) {
            ColonyStarterCatalogue.Entry entry = ColonyStarterCatalogue.slot(slot.slotIndex());
            String label = slot.available()
                    ? Integer.toString(slot.cost())
                    : textCatalogue.get(TextKey.SURFACE_COLONISATION_SORRY);
            CharsetBlitter.drawText6x8(canvas, charset, entry.screenX() + 2, entry.screenY() - 11, 5, label, 0xF9);
        }
        CharsetBlitter.drawText6x8(
                canvas, charset, 180, 185, 15, textCatalogue.get(TextKey.SURFACE_COLONISATION_COST_LABEL), 0xF9);
        CharsetBlitter.drawText6x8(canvas, charset, 276, 185, 6, Long.toString(editor.totalCost()), 0xF9);
    }

    private static List<String> formatRightAssetList(
            ColonyEconomyView eco, BodyEconomyView body, String bodyId, int infoLevel, TextCatalogue textCatalogue) {
        var list = new ArrayList<String>(6);
        if (body.ownedByPlayer()) {
            if (body.founded()) {
                list.add(textCatalogue.get(TextKey.PLANET_INFO_RIGHT_COLONY));
            }
            int shields = countFacilityType(eco, bodyId, "energy-shield");
            if (shields > 0) {
                list.add(textCatalogue.get(TextKey.PLANET_INFO_RIGHT_ENERGY_SHIELD));
            }
            int mines = countFacilityType(eco, bodyId, "mine");
            if (mines > 0) {
                list.add(textCatalogue.formatPlural(
                        TextKey.PLANET_INFO_RIGHT_MINE_ONE, TextKey.PLANET_INFO_RIGHT_MINE_OTHER, mines));
            }
            int droids = body.deployedDroids();
            int stations = countFacilityType(eco, bodyId, "miner-station");
            if (!body.founded()) {
                int outpostStations = droids > 0 ? droids : stations;
                if (outpostStations > 0) {
                    list.add(textCatalogue.formatPlural(
                            TextKey.PLANET_INFO_RIGHT_MINER_STATION_ONE,
                            TextKey.PLANET_INFO_RIGHT_MINER_STATION_OTHER,
                            outpostStations));
                }
            } else {
                if (stations > 0) {
                    list.add(textCatalogue.formatPlural(
                            TextKey.PLANET_INFO_RIGHT_MINER_STATION_ONE,
                            TextKey.PLANET_INFO_RIGHT_MINER_STATION_OTHER,
                            stations));
                }
                if (droids > 0) {
                    list.add(textCatalogue.formatPlural(
                            TextKey.PLANET_INFO_RIGHT_MINER_DROID_ONE,
                            TextKey.PLANET_INFO_RIGHT_MINER_DROID_OTHER,
                            droids));
                }
                if (body.solarSatellites() > 0) {
                    list.add(textCatalogue.formatPlural(
                            TextKey.PLANET_INFO_RIGHT_SOLAR_SAT_ONE,
                            TextKey.PLANET_INFO_RIGHT_SOLAR_SAT_OTHER,
                            body.solarSatellites()));
                }
            }
        } else if (body.hasAlienSurfaceOverlay()) {
            if (body.alienColonyVisible()) {
                list.add(textCatalogue.get(TextKey.PLANET_INFO_RIGHT_COLONY));
            }
            if (body.alienMinerStationVisible()) {
                list.add(textCatalogue.get(TextKey.PLANET_INFO_RIGHT_MINER_STATION_ONE));
            }
            if (infoLevel > 40 && countFacilityType(eco, bodyId, "energy-shield") > 0) {
                list.add(textCatalogue.get(TextKey.PLANET_INFO_RIGHT_ENERGY_SHIELD));
            }
        }
        SatelliteState bodySat = body.satellite();
        SatelliteState reconSat = eco.recon().bodySatellites().getOrDefault(bodyId, SatelliteState.NONE);
        SatelliteState effectiveSat;
        if (bodySat instanceof SatelliteState.Spy || reconSat instanceof SatelliteState.Spy) {
            effectiveSat = SatelliteState.SPY;
        } else if (bodySat instanceof SatelliteState.Regular || reconSat instanceof SatelliteState.Regular) {
            effectiveSat = SatelliteState.REGULAR;
        } else {
            effectiveSat = SatelliteState.NONE;
        }
        if (effectiveSat instanceof SatelliteState.Regular) {
            list.add(textCatalogue.get(TextKey.PLANET_INFO_RIGHT_SATELLITE));
        } else if (effectiveSat instanceof SatelliteState.Spy) {
            list.add(textCatalogue.get(TextKey.PLANET_INFO_RIGHT_SPY_SATELLITE));
        }
        if (!body.ownedByPlayer() && body.hasAlienSurfaceOverlay() && body.spyShips() > 0) {
            list.add(textCatalogue.get(TextKey.PLANET_INFO_RIGHT_SPY_SHIP));
        }
        return list;
    }

    private static int countFacilityType(ColonyEconomyView eco, String bodyId, String typeId) {
        int count = 0;
        for (var f : eco.facilities()) {
            if (f.bodyId().equals(bodyId) && f.typeId().equals(typeId)) {
                count++;
            }
        }
        return count;
    }
}
