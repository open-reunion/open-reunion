package org.openreunion.desktop;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.forces.FleetEquipmentTables;
import org.openreunion.forces.FleetEquipmentTables.EquipmentSlotSpec;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetKind;
import org.openreunion.model.TradeRoutePhase;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.FleetRosterView;
import org.openreunion.session.projection.FleetRosterView.FleetSlotRowView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.FleetRosterView.TradeRouteAssignment;
import org.openreunion.session.projection.KnownBodyView;

/**
 * Renders the read-only Trade Route Inspector overlay onto {@code GRAFIKA/BEOSZTAS.PIC} using the dark-slate panel
 * chrome ramp ({@code 0x3C..0x3F}) and transparent glyph blitting over panel interiors.
 */
final class TradeRouteInspectorRenderer {
    private static final int SCENE_BAND_TOP_Y = 49;
    private static final int SCENE_BAND_HEIGHT = 151;
    private static final int SCENE_PALETTE_SLOT_COUNT = 177;

    private static final int COLOUR_BACKDROP_CLEAR = 0x40;
    private static final int COLOUR_CYAN_TEXT = 0x34;
    private static final int COLOUR_GREEN_TEXT = 0x38;
    private static final int COLOUR_GREEN_BRIGHT = 0x39;
    private static final int COLOUR_PANEL_INTERIOR = 0x3C;
    private static final int COLOUR_PANEL_HEADER = 0x3D;
    private static final int COLOUR_PANEL_HIGHLIGHT = 0x3E;
    private static final int COLOUR_PANEL_SHADOW = 0x3F;
    private static final int COLOUR_GOLD_TEXT = 0xF9;
    private static final int COLOUR_GOLD_BRIGHT = 0xFA;
    private static final int COLOUR_CRIMSON_TEXT = 0xFC;
    private static final int COLOUR_CRIMSON_BRIGHT = 0xFD;

    private static final int TABLE_X = 8;
    private static final int TABLE_Y = 80;
    private static final int TABLE_WIDTH = 304;
    private static final int TABLE_HEIGHT = 80;
    private static final int TABLE_HEADER_HEIGHT = 13;
    private static final int TABLE_HEADER_TEXT_Y = 84;
    private static final int FIRST_ROW_TOP_Y = 96;
    private static final int ROW_PITCH_Y = 12;
    private static final int MAX_VISIBLE_ROWS = 5;

    private static final int DEPOT_BAR_X = 244;
    private static final int DEPOT_BAR_WIDTH = 16;
    private static final int DEPOT_BAR_FILL_MAX_WIDTH = 14;
    private static final int DEPOT_WARNING_THRESHOLD_PERCENT = 80;
    private static final int DEPOT_CRITICAL_THRESHOLD_PERCENT = 95;

    private static final int FOOTER_X = 2;
    private static final int FOOTER_Y = 162;
    private static final int FOOTER_WIDTH = 316;
    private static final int FOOTER_HEIGHT = 35;
    private static final int FOOTER_HEADER_HEIGHT = 10;
    private static final int FOOTER_HEADER_TEXT_Y = 164;
    private static final int FOOTER_LINE_1_Y = 175;
    private static final int FOOTER_LINE_2_Y = 185;
    private static final int FOOTER_LINE_CHARS = 49;

    private TradeRouteInspectorRenderer() {}

    /**
     * Loads {@code GRAFIKA/BEOSZTAS.PIC} and {@code GRAFIKA/BENYIL.PIC} from {@code repo} and renders the Trade Route
     * Inspector onto {@code canvas}.
     */
    static void render(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            CharsetGlyphSheet charset,
            CampaignView.Active active,
            TextCatalogue textCatalogue) {
        Objects.requireNonNull(repo, "repo");
        Objects.requireNonNull(mediaSet, "mediaSet");
        IndexedPicture backdrop = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.BEOSZTAS);
        IndexedPicture arrows = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.BENYIL);
        renderWithPictures(canvas, dac, backdrop, arrows, catalogue, charset, active, textCatalogue);
    }

    /** Renders the Trade Route Inspector using preloaded backdrop and selector-arrow pictures without touching disk. */
    static void renderWithPictures(
            IndexedCanvas canvas,
            VgaDac dac,
            IndexedPicture backdrop,
            IndexedPicture arrows,
            DefinitionCatalogue catalogue,
            CharsetGlyphSheet charset,
            CampaignView.Active active,
            TextCatalogue textCatalogue) {
        Objects.requireNonNull(canvas, "canvas");
        Objects.requireNonNull(dac, "dac");
        Objects.requireNonNull(backdrop, "backdrop");
        Objects.requireNonNull(arrows, "arrows");
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(charset, "charset");
        Objects.requireNonNull(active, "active");
        Objects.requireNonNull(textCatalogue, "textCatalogue");

        dac.loadScenePaletteRange(backdrop, COLOUR_BACKDROP_CLEAR, SCENE_PALETTE_SLOT_COUNT);
        dac.restoreSceneFontRamps();
        dac.loadGreenAccentRamp();
        dac.loadPanelChromeRamp();

        canvas.blitOpaque(
                backdrop, 0, 0, IndexedCanvas.WIDTH, SCENE_BAND_HEIGHT, 0, SCENE_BAND_TOP_Y, COLOUR_BACKDROP_CLEAR);
        canvas.fillRect(146, 55, 166, 10, COLOUR_BACKDROP_CLEAR);
        canvas.fillRect(12, 66, 300, 10, COLOUR_BACKDROP_CLEAR);

        FleetRosterView fleets = active.economy().fleets();
        FleetDesktopRenderer.TradeFleetSelection selection = FleetDesktopRenderer.resolveTradeFleetSelection(fleets);
        drawSelectorArrows(canvas, arrows, selection.hasPrevious(), selection.hasNext());
        drawTablePanel(canvas, charset, textCatalogue);
        drawFooterChrome(canvas, charset, textCatalogue);

        if (!(selection instanceof FleetDesktopRenderer.TradeFleetSelection.Selected selectedEntry)) {
            CharsetBlitter.drawText6x8(
                    canvas, charset, 24, 56, 18, textCatalogue.get(TextKey.ROUTE_NO_GROUPS), COLOUR_CRIMSON_TEXT);
            CharsetBlitter.drawTransparentText6x8(
                    canvas,
                    charset,
                    12,
                    FOOTER_LINE_1_Y,
                    FOOTER_LINE_CHARS,
                    textCatalogue.get(TextKey.ROUTE_NO_ROUTE_LINE1),
                    COLOUR_GOLD_TEXT);
            return;
        }

        PlayerFleetView selectedFleet = selectedEntry.fleet();
        CharsetBlitter.drawText6x8(canvas, charset, 24, 56, 17, selectedFleet.name(), COLOUR_CRIMSON_TEXT);
        CharsetBlitter.drawText6x8(
                canvas, charset, 148, 56, 27, formatTradeFleetSummary(selectedFleet, textCatalogue), COLOUR_GOLD_TEXT);
        CharsetBlitter.drawText6x8(
                canvas,
                charset,
                12,
                67,
                FOOTER_LINE_CHARS,
                formatLocationAndHold(catalogue, active, selectedFleet, textCatalogue),
                COLOUR_GOLD_TEXT);

        if (!(selectedFleet.tradeRoute() instanceof TradeRouteAssignment.Active route)) {
            CharsetBlitter.drawTransparentText6x8(
                    canvas,
                    charset,
                    12,
                    FOOTER_LINE_1_Y,
                    FOOTER_LINE_CHARS,
                    textCatalogue.get(TextKey.ROUTE_NO_ROUTE_LINE1),
                    COLOUR_GOLD_TEXT);
            CharsetBlitter.drawTransparentText6x8(
                    canvas,
                    charset,
                    12,
                    FOOTER_LINE_2_Y,
                    FOOTER_LINE_CHARS,
                    textCatalogue.get(TextKey.ROUTE_NO_ROUTE_LINE2),
                    COLOUR_GOLD_TEXT);
            return;
        }

        List<String> stops = route.stopBodyIds();
        boolean hubFull = !route.hubFullAlertArmed();
        var systemChain = new StringBuilder();
        String hubName = "";
        for (int rowIndex = 0; rowIndex < stops.size(); rowIndex++) {
            String stopId = stops.get(rowIndex);
            String systemName = DesktopWorldTextCatalogue.resolveSystemDisplayName(catalogue, stopId);
            if (rowIndex > 0) {
                systemChain.append('/');
            }
            systemChain.append(systemName);
            if (rowIndex < MAX_VISIBLE_ROWS) {
                String bodyName = resolveBodyDisplayName(active, stopId);
                if (rowIndex == 0) {
                    hubName = bodyName;
                }
                drawStopRow(
                        canvas, charset, active, route, rowIndex, stopId, systemName, bodyName, hubFull, textCatalogue);
            }
        }

        String footerTop = textCatalogue.format(
                TextKey.ROUTE_LOOP_HEADER, Map.of("count", stops.size(), "systems", systemChain.toString()));
        CharsetBlitter.drawTransparentText6x8(
                canvas, charset, 12, FOOTER_LINE_1_Y, FOOTER_LINE_CHARS, footerTop, COLOUR_GOLD_TEXT);

        drawFooterStatusDetail(canvas, charset, selectedFleet, route, hubName, hubFull, textCatalogue);
    }

    private static void drawSelectorArrows(
            IndexedCanvas canvas, IndexedPicture arrows, boolean hasPrevious, boolean hasNext) {
        if (hasPrevious) {
            canvas.blitOpaque(arrows, 36, 0, 10, 12, 9, 53, COLOUR_BACKDROP_CLEAR);
        } else {
            canvas.fillRect(9, 53, 10, 12, COLOUR_BACKDROP_CLEAR);
        }
        if (hasNext) {
            canvas.blitOpaque(arrows, 47, 0, 10, 12, 131, 53, COLOUR_BACKDROP_CLEAR);
        } else {
            canvas.fillRect(131, 53, 10, 12, COLOUR_BACKDROP_CLEAR);
        }
    }

    private static void drawTablePanel(IndexedCanvas canvas, CharsetGlyphSheet charset, TextCatalogue textCatalogue) {
        drawBevelledPanel(canvas, TABLE_X, TABLE_Y, TABLE_WIDTH, TABLE_HEIGHT, TABLE_HEADER_HEIGHT);
        CharsetBlitter.drawTransparentText6x8(
                canvas,
                charset,
                16,
                TABLE_HEADER_TEXT_Y,
                2,
                textCatalogue.get(TextKey.ROUTE_HEADER_INDEX),
                COLOUR_CYAN_TEXT);
        CharsetBlitter.drawTransparentText6x8(
                canvas,
                charset,
                30,
                TABLE_HEADER_TEXT_Y,
                4,
                textCatalogue.get(TextKey.ROUTE_HEADER_ROLE),
                COLOUR_CYAN_TEXT);
        CharsetBlitter.drawTransparentText6x8(
                canvas,
                charset,
                62,
                TABLE_HEADER_TEXT_Y,
                11,
                textCatalogue.get(TextKey.ROUTE_HEADER_DESTINATION),
                COLOUR_CYAN_TEXT);
        CharsetBlitter.drawTransparentText6x8(
                canvas,
                charset,
                DEPOT_BAR_X,
                TABLE_HEADER_TEXT_Y,
                5,
                textCatalogue.get(TextKey.ROUTE_HEADER_DEPOT),
                COLOUR_CYAN_TEXT);
        for (int rowIndex = 0; rowIndex < MAX_VISIBLE_ROWS - 1; rowIndex++) {
            int dividerY = FIRST_ROW_TOP_Y + (rowIndex * ROW_PITCH_Y) + (ROW_PITCH_Y - 1);
            canvas.drawHorizontalLine(TABLE_X + 2, TABLE_X + TABLE_WIDTH - 3, dividerY, COLOUR_PANEL_HEADER);
        }
    }

    private static void drawFooterChrome(IndexedCanvas canvas, CharsetGlyphSheet charset, TextCatalogue textCatalogue) {
        drawBevelledPanel(canvas, FOOTER_X, FOOTER_Y, FOOTER_WIDTH, FOOTER_HEIGHT, FOOTER_HEADER_HEIGHT);
        CharsetBlitter.drawTransparentText6x8(
                canvas,
                charset,
                8,
                FOOTER_HEADER_TEXT_Y,
                FOOTER_LINE_CHARS,
                textCatalogue.get(TextKey.ROUTE_HEADER_STATUS),
                COLOUR_CYAN_TEXT);
    }

    private static void drawBevelledPanel(IndexedCanvas canvas, int x, int y, int width, int height, int headerHeight) {
        int right = x + width - 1;
        int bottom = y + height - 1;
        canvas.drawHorizontalLine(x, right, y, COLOUR_PANEL_HIGHLIGHT);
        drawVerticalLine(canvas, x, y, bottom - 1, COLOUR_PANEL_HIGHLIGHT);
        canvas.drawHorizontalLine(x, right, bottom, COLOUR_PANEL_SHADOW);
        drawVerticalLine(canvas, right, y + 1, bottom, COLOUR_PANEL_SHADOW);

        canvas.fillRect(x + 1, y + 1, width - 2, headerHeight, COLOUR_PANEL_HEADER);
        int dividerY = y + 1 + headerHeight;
        canvas.drawHorizontalLine(x + 1, right - 1, dividerY, COLOUR_PANEL_SHADOW);
        int bodyY = dividerY + 1;
        canvas.fillRect(x + 1, bodyY, width - 2, bottom - bodyY, COLOUR_PANEL_INTERIOR);
    }

    private static void drawVerticalLine(IndexedCanvas canvas, int x, int startY, int endY, int colourIndex) {
        for (int y = startY; y <= endY; y++) {
            canvas.setPixel(x, y, colourIndex);
        }
    }

    private static void drawStopRow(
            IndexedCanvas canvas,
            CharsetGlyphSheet charset,
            CampaignView.Active active,
            TradeRouteAssignment.Active route,
            int rowIndex,
            String stopId,
            String systemName,
            String bodyName,
            boolean hubFull,
            TextCatalogue textCatalogue) {
        int rowTopY = FIRST_ROW_TOP_Y + (rowIndex * ROW_PITCH_Y);
        int textY = rowTopY + 2;
        BodyEconomyView stopBody = active.economy().body(stopId).orElse(null);
        int fillPercent = computeDepotFillPercent(stopBody);
        boolean isCurrentStop = rowIndex == route.currentStopIndex();
        boolean isCritical = (rowIndex == 0 && hubFull) || fillPercent >= DEPOT_CRITICAL_THRESHOLD_PERCENT;

        int indicatorColour = resolveIndicatorColour(isCritical, isCurrentStop);
        canvas.fillRect(11, rowTopY + 1, 2, 9, indicatorColour);

        int ordinalColour = isCurrentStop ? COLOUR_CRIMSON_TEXT : COLOUR_GOLD_TEXT;
        CharsetBlitter.drawTransparentText6x8(
                canvas, charset, 16, textY, 1, Integer.toString(rowIndex + 1), ordinalColour);

        String roleLabel =
                rowIndex == 0 ? textCatalogue.get(TextKey.ROUTE_TAG_HUB) : textCatalogue.get(TextKey.ROUTE_TAG_LOAD);
        int roleColour = rowIndex == 0 ? COLOUR_CYAN_TEXT : COLOUR_GREEN_TEXT;
        CharsetBlitter.drawTransparentText6x8(canvas, charset, 30, textY, 3, roleLabel, roleColour);

        int destinationColour = (rowIndex == 0 && hubFull) ? COLOUR_CRIMSON_TEXT : COLOUR_GOLD_TEXT;
        CharsetBlitter.drawTransparentText6x8(
                canvas, charset, 62, textY, 29, systemName + ": " + bodyName, destinationColour);

        drawDepotMiniBar(canvas, rowTopY + 3, fillPercent);

        TextKey percentKey =
                fillPercent >= DEPOT_CRITICAL_THRESHOLD_PERCENT ? TextKey.ROUTE_PCT_FULL : TextKey.ROUTE_PCT_NORMAL;
        String percentText = textCatalogue.format(percentKey, Map.of("percent", fillPercent));
        int percentColour = fillPercent >= DEPOT_CRITICAL_THRESHOLD_PERCENT ? COLOUR_CRIMSON_TEXT : COLOUR_GOLD_TEXT;
        CharsetBlitter.drawTransparentText6x8(canvas, charset, 264, textY, 6, percentText, percentColour);
    }

    private static void drawDepotMiniBar(IndexedCanvas canvas, int barTopY, int fillPercent) {
        int barRightX = DEPOT_BAR_X + DEPOT_BAR_WIDTH - 1;
        canvas.drawRectOutlineZeroBased(DEPOT_BAR_X, barTopY, barRightX, barTopY + 4, COLOUR_PANEL_SHADOW);
        canvas.fillRect(DEPOT_BAR_X + 1, barTopY + 1, DEPOT_BAR_FILL_MAX_WIDTH, 3, COLOUR_BACKDROP_CLEAR);
        if (fillPercent > 0) {
            int fillWidth = Math.clamp((fillPercent * DEPOT_BAR_FILL_MAX_WIDTH) / 100, 1, DEPOT_BAR_FILL_MAX_WIDTH);
            canvas.fillRect(DEPOT_BAR_X + 1, barTopY + 1, fillWidth, 3, depotBarFillColour(fillPercent));
        }
    }

    private static int resolveIndicatorColour(boolean critical, boolean currentStop) {
        if (critical) {
            return COLOUR_CRIMSON_BRIGHT;
        }
        if (currentStop) {
            return COLOUR_GREEN_BRIGHT;
        }
        return COLOUR_PANEL_HEADER;
    }

    private static int depotBarFillColour(int fillPercent) {
        if (fillPercent >= DEPOT_CRITICAL_THRESHOLD_PERCENT) {
            return COLOUR_CRIMSON_BRIGHT;
        }
        if (fillPercent >= DEPOT_WARNING_THRESHOLD_PERCENT) {
            return COLOUR_GOLD_BRIGHT;
        }
        return COLOUR_GREEN_BRIGHT;
    }

    private static void drawFooterStatusDetail(
            IndexedCanvas canvas,
            CharsetGlyphSheet charset,
            PlayerFleetView fleet,
            TradeRouteAssignment.Active route,
            String hubName,
            boolean hubFull,
            TextCatalogue textCatalogue) {
        String detailLine;
        int detailColour = COLOUR_GOLD_TEXT;
        if (route.phase() == TradeRoutePhase.DOCKED) {
            if (route.currentStopIndex() == 0) {
                detailLine = textCatalogue.format(TextKey.ROUTE_UNLOADING, Map.of("hours", route.dwellHours()));
            } else {
                detailLine = textCatalogue.format(
                        TextKey.ROUTE_LOADING,
                        Map.of("stop", route.currentStopIndex() + 1, "hours", route.dwellHours()));
            }
        } else if (hubFull) {
            detailLine = textCatalogue.format(TextKey.ROUTE_CIRCLING_FULL, Map.of("body", hubName));
            detailColour = COLOUR_CRIMSON_TEXT;
        } else {
            detailLine = textCatalogue.format(
                    TextKey.ROUTE_FLYING,
                    Map.of(
                            "stop", route.currentStopIndex() + 1,
                            "total", route.stopBodyIds().size(),
                            "hours", fleet.estimatedRemainingHours()));
        }
        CharsetBlitter.drawTransparentText6x8(
                canvas, charset, 12, FOOTER_LINE_2_Y, FOOTER_LINE_CHARS, detailLine, detailColour);
    }

    private static int computeDepotFillPercent(BodyEconomyView body) {
        if (body == null) {
            return 0;
        }
        CampaignResources ores = body.ores();
        long maxOre = Math.max(
                ores.detoxin(),
                Math.max(
                        ores.energon(),
                        Math.max(ores.kremir(), Math.max(ores.lepitium(), Math.max(ores.raenium(), ores.texon())))));
        long capacity = body.storageCapacityPerOre();
        if (capacity <= 0L) {
            return maxOre > 0L ? 100 : 0;
        }
        long percentage = (maxOre * 100L) / capacity;
        return (int) Math.clamp(percentage, 0L, 100L);
    }

    private static String formatTradeFleetSummary(PlayerFleetView fleet, TextCatalogue textCatalogue) {
        List<EquipmentSlotSpec> units = FleetEquipmentTables.unitSlots(FleetEquipmentCategory.TRADE_SHIPS);
        int physicalRow = FleetEquipmentTables.physicalRow(FleetKind.TRADE, FleetEquipmentCategory.TRADE_SHIPS);
        var ships = new StringBuilder();
        for (int slotIndex = 0; slotIndex < units.size(); slotIndex++) {
            FleetSlotRowView row = findSlotRow(fleet, physicalRow, slotIndex);
            int count = row != null ? row.count() : 0;
            if (count > 0) {
                if (!ships.isEmpty()) {
                    ships.append(' ');
                }
                ships.append(count)
                        .append(' ')
                        .append(textCatalogue.get(units.get(slotIndex).displayNameKey()));
            }
        }
        long capacity = fleet.cargoCapacityTonnes();
        String capacityText =
                (capacity >= 1000L && (capacity % 1000L) == 0L) ? (capacity / 1000L) + "kt" : capacity + "t";
        if (ships.isEmpty()) {
            return textCatalogue.format(TextKey.ROUTE_EMPTY_SUMMARY, Map.of("cap", capacityText));
        }
        String joined = ships + " " + capacityText;
        if (joined.length() <= 27) {
            return joined;
        }
        int keep = Math.max(1, 27 - capacityText.length() - 1);
        return ships.substring(0, keep) + " " + capacityText;
    }

    private static String formatLocationAndHold(
            DefinitionCatalogue catalogue,
            CampaignView.Active active,
            PlayerFleetView fleet,
            TextCatalogue textCatalogue) {
        String systemKey = fleet.systemStarTarget() ? fleet.targetSystemId() : fleet.targetBodyId();
        String systemName = DesktopWorldTextCatalogue.resolveSystemDisplayName(catalogue, systemKey);
        String location = fleet.systemStarTarget()
                ? systemName
                : systemName + ": " + resolveBodyDisplayName(active, fleet.targetBodyId());
        TextKey locationKey = fleet.status().isTravelling() ? TextKey.ROUTE_TO_LOC : TextKey.ROUTE_AT_LOC;
        String formattedLocation = textCatalogue.format(locationKey, Map.of("location", location));
        String hold = textCatalogue.format(
                TextKey.ROUTE_HOLD_SUMMARY,
                Map.of("used", fleet.usedCargoSpaceTonnes(), "cap", fleet.cargoCapacityTonnes()));
        String full = formattedLocation + "  " + hold;
        if (full.length() <= FOOTER_LINE_CHARS) {
            return full;
        }
        int maxLocationLength = Math.max(4, FOOTER_LINE_CHARS - 1 - hold.length());
        String clipped = formattedLocation.length() > maxLocationLength
                ? formattedLocation.substring(0, maxLocationLength)
                : formattedLocation;
        return clipped + " " + hold;
    }

    private static String resolveBodyDisplayName(CampaignView.Active active, String bodyId) {
        KnownBodyView knownBody = DesktopInputSupport.findKnownBody(active, bodyId);
        return knownBody != null ? knownBody.displayName() : bodyId;
    }

    private static FleetSlotRowView findSlotRow(PlayerFleetView fleet, int row, int slotIndex) {
        for (FleetSlotRowView slotRow : fleet.slots()) {
            if (slotRow.row() == row && slotRow.slotIndex() == slotIndex) {
                return slotRow;
            }
        }
        return null;
    }
}
