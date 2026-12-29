package org.openreunion.desktop;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.forces.FleetEquipmentTables;
import org.openreunion.forces.FleetEquipmentTables.EquipmentSlotSpec;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.io.i18n.TextCatalogueLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.PlanetPictureAsset;
import org.openreunion.media.asset.UiScreenPictureAsset;
import org.openreunion.media.presentation.CharsetBlitter;
import org.openreunion.media.presentation.CharsetGlyphSheet;
import org.openreunion.media.presentation.IndexedCanvas;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.media.presentation.PicMask;
import org.openreunion.media.presentation.VgaDac;
import org.openreunion.model.DestinationPickerMode;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.TradeRoutePhase;
import org.openreunion.model.UnitClass;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonyEconomyView;
import org.openreunion.session.projection.FacilityView;
import org.openreunion.session.projection.FleetRosterView;
import org.openreunion.session.projection.FleetRosterView.DestinationPickerView;
import org.openreunion.session.projection.FleetRosterView.FleetSlotRowView;
import org.openreunion.session.projection.FleetRosterView.NewFleetEditorView;
import org.openreunion.session.projection.FleetRosterView.PlayerFleetView;
import org.openreunion.session.projection.FleetRosterView.TradeRouteAssignment;
import org.openreunion.session.projection.KnownBodyView;
import org.openreunion.session.projection.LocalForceView;
import org.openreunion.session.projection.ResearchView.ResearchProjectView;
import org.openreunion.ui.screen.fleet.FleetInlineTextFilter;
import org.openreunion.ui.screen.fleet.FleetScreenHotspots;
import org.openreunion.ui.screen.survey.SurveyScreenHotspots;

/**
 * Composites all fleet management and local-flight screens onto {@link IndexedCanvas}: Ship Info, Fleet Control
 * cockpit, Cargo Manifest, Destination Picker, New Fleet Group, and Group Composition.
 */
final class FleetDesktopRenderer {
    private static final int SCENE_BAND_HEIGHT = 151;
    private static final int VIEWPORT_TOP_Y = 49;
    private static final int[] LIGHT_X = {0, 6, 13, 20, 28, 37};
    private static final int[] LIGHT_Y = {0, 1, 2, 4, 5, 7};
    private static final int[] LIGHT_W = {6, 6, 6, 7, 7, 8};

    private static final TextKey[] ORE_NAME_KEYS = {
        TextKey.FLEET_ORE_DETOXIN,
        TextKey.FLEET_ORE_ENERGON,
        TextKey.FLEET_ORE_KREMIR,
        TextKey.FLEET_ORE_LEPITIUM,
        TextKey.FLEET_ORE_RAENIUM,
        TextKey.FLEET_ORE_TEXON
    };

    private static final int[] CARGO_ACTIVE_SLOT_INDICES = {0, 4, 5, 6, 7, 8, 9, 10, 11, 12};
    private static final String[] CARGO_ACTIVE_ITEM_SLUGS = {
        "hunter",
        "trooper",
        "battle-tank",
        "aircraft",
        "missile-launcher",
        "laser-cannon",
        "twin-laser-gun",
        "missile",
        "plasma-gun",
        "miner-droid"
    };
    private static final TextKey[] CARGO_ACTIVE_ITEM_KEYS = {
        TextKey.FLEET_CARGO_ITEM_HUNTER,
        TextKey.FLEET_CARGO_ITEM_TROOPER,
        TextKey.FLEET_CARGO_ITEM_BATTLE_TANK,
        TextKey.FLEET_CARGO_ITEM_AIRCRAFT,
        TextKey.FLEET_CARGO_ITEM_MISSILE_LAUNCHER,
        TextKey.FLEET_CARGO_ITEM_LASER_CANNON,
        TextKey.FLEET_CARGO_ITEM_TWIN_LASER_GUN,
        TextKey.FLEET_CARGO_ITEM_MISSILE,
        TextKey.FLEET_CARGO_ITEM_PLASMA_GUN,
        TextKey.FLEET_CARGO_ITEM_MINER_DROID
    };

    private FleetDesktopRenderer() {}

    static List<Integer> activeCargoSlotIndices(ColonyEconomyView eco) {
        Map<String, ResearchKnowledge> knowledge = researchKnowledgeMap(eco);
        var out = new ArrayList<Integer>(CARGO_ACTIVE_SLOT_INDICES.length);
        for (int i = 0; i < CARGO_ACTIVE_SLOT_INDICES.length; i++) {
            if (knowledge.getOrDefault(CARGO_ACTIVE_ITEM_SLUGS[i], ResearchKnowledge.UNKNOWN)
                    == ResearchKnowledge.DONE) {
                out.add(CARGO_ACTIVE_SLOT_INDICES[i]);
            }
        }
        return List.copyOf(out);
    }

    static void renderShipInfo(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            CharsetGlyphSheet charset,
            CampaignView.Active active,
            TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        FleetRosterView fleets = active.economy().fleets();
        boolean mobileMode = fleets.activeListMode() == FleetListMode.MOBILE;
        UiScreenPictureAsset bgAsset = mobileMode ? UiScreenPictureAsset.SHIP1 : UiScreenPictureAsset.SHIP2;
        IndexedPicture bg = repo.readIndexedPicture(mediaSet, bgAsset);
        dac.loadScenePaletteRange(bg, 0x40, 177);
        dac.restoreSceneFontRamps();
        dac.loadGreenAccentRamp();
        canvas.blitOpaque(bg, 0, 0, IndexedCanvas.WIDTH, SCENE_BAND_HEIGHT, 0, 49, 0x40);

        IndexedPicture ship3 = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.SHIP3);
        canvas.fillRect(199, 55, 114, 137, 0x40);

        if (mobileMode) {
            List<PlayerFleetView> list = fleets.playerFleets();
            PlayerFleetView selected = FleetUiState.findSelectedMobileFleet(fleets);
            String selectedId = selected != null ? selected.id() : "";
            int count = Math.min(32, list.size());
            for (int slot = 1; slot <= count; slot++) {
                PlayerFleetView f = list.get(slot - 1);
                int col = (slot - 1) / 8;
                int row = (slot - 1) % 8;
                int statusCode = f.status().statusCode();
                int sheetCol = statusCode < 7 ? (statusCode - 1) : 6;
                int sheetRow = statusCode < 7 ? (f.kind().kindNumber() - 1) : 0;
                drawGroupSlotIconAndLed(
                        canvas,
                        ship3,
                        col,
                        row,
                        sheetCol,
                        sheetRow,
                        f.id().equals(selectedId),
                        f.tradeRoute() instanceof TradeRouteAssignment.Active);
            }
            if (selected != null) {
                renderShipInfoDetailCardForMobile(canvas, catalogue, charset, active, selected, textCatalogue);
            }
        } else {
            List<LocalForceView> list = active.localForces();
            LocalForceView selected = FleetUiState.findSelectedLocalForce(active);
            String selectedId = selected != null ? selected.id() : "";
            int count = Math.min(32, list.size());
            for (int slot = 1; slot <= count; slot++) {
                LocalForceView lf = list.get(slot - 1);
                int col = (slot - 1) / 8;
                int row = (slot - 1) % 8;
                drawGroupSlotIconAndLed(canvas, ship3, col, row, 6, 0, lf.id().equals(selectedId), false);
            }
            if (selected != null) {
                renderShipInfoDetailCardForLocal(canvas, catalogue, charset, active, selected, textCatalogue);
            }
        }
    }

    static void renderFleetControl(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            CampaignView.Active active,
            DesktopUiState ui) {
        IndexedPicture cockpitBg = repo.readIndexedPicture(mediaSet, PlanetPictureAsset.COCKPIT_FRAME);
        dac.loadScenePaletteRange(cockpitBg, 0x40, 177);
        dac.restoreSceneFontRamps();
        canvas.blitOpaque(cockpitBg, 0, 0, IndexedCanvas.WIDTH, SCENE_BAND_HEIGHT, 0, 49, 0x40);

        PlayerFleetView fleet =
                FleetUiState.findSelectedMobileFleet(active.economy().fleets());
        int statusCode = fleet != null ? fleet.status().statusCode() : FleetScreenHotspots.STATUS_ORBITING;
        FleetUiState fleetUi = ui.fleet();

        PicMask windscreenMask = repo.readCockpitWindscreenMask(mediaSet);
        if (fleetUi.isLaunchDockAnimating()) {
            FleetUiState.LaunchDockFrame animFrame = fleetUi.launchDockFrame();
            if (animFrame.cockpitWhitenLevel() < 15) {
                dac.whitenSceneRange(0x40, 0x7F, animFrame.cockpitWhitenLevel());
            }
            IndexedPicture viewPic = repo.readIndexedPicture(mediaSet, animFrame.viewportPic());
            dac.loadScenePaletteRange(viewPic, 0x80, 112);
            if (animFrame.viewportWhitenLevel() < 15) {
                dac.whitenSceneRange(0x80, 0xEF, animFrame.viewportWhitenLevel());
            }
            dac.restoreSceneFontRamps();
            int yOffset = animFrame.rowOffset();
            for (PicMask.RowSpan span : windscreenMask.rowSpans()) {
                canvas.blitOpaque(
                        viewPic,
                        span.x(),
                        span.y() + yOffset,
                        span.width(),
                        1,
                        span.x(),
                        VIEWPORT_TOP_Y + span.y(),
                        0x80);
            }
        } else if (statusCode <= FleetScreenHotspots.STATUS_ORBITING) {
            PlanetPictureAsset viewportPic = resolveCockpitViewportAsset(catalogue, active.economy(), fleet);
            IndexedPicture viewPic = repo.readIndexedPicture(mediaSet, viewportPic);
            dac.loadScenePaletteRange(viewPic, 0x80, 112);
            dac.restoreSceneFontRamps();
            int yOffset = statusCode == FleetScreenHotspots.STATUS_DOCKED ? 43 : 0;
            for (PicMask.RowSpan span : windscreenMask.rowSpans()) {
                canvas.blitOpaque(
                        viewPic,
                        span.x(),
                        span.y() + yOffset,
                        span.width(),
                        1,
                        span.x(),
                        VIEWPORT_TOP_Y + span.y(),
                        0x80);
            }
        } else {
            for (PicMask.RowSpan span : windscreenMask.rowSpans()) {
                int y = VIEWPORT_TOP_Y + span.y();
                for (int dx = 0; dx < span.width(); dx++) {
                    int relX = span.x() + dx;
                    canvas.setPixel(relX, y, fleetUi.starfieldPixel(relX, span.y()));
                }
            }
            if (fleetUi.isHyperspaceExitFlashing()) {
                dac.whitenSceneRange(0x70, 0x84, fleetUi.hyperspaceExitWhitenLevel());
            }
        }

        IndexedPicture animSheet = repo.readIndexedPicture(mediaSet, PlanetPictureAsset.COCKPIT_ANIM);
        // Right navigation blink display
        int blinkFrame = fleetUi.blinkLightFrame();
        canvas.blitOpaque(animSheet, 135 + (blinkFrame * 26), 46, 24, 17, 201, 183, 0x40);
        // Right spinner gauge
        int spinnerFrame = fleetUi.spinnerFrameIndex();
        canvas.blitOpaque(animSheet, 89 + (spinnerFrame * 11), 54, 10, 16, 193, 151, 0x40);
        // Six cockpit status indicator LEDs
        for (int i = 0; i < 6; i++) {
            int baseY = fleetUi.isStatusLightOn(i) ? 32 : 43;
            canvas.blitOpaque(
                    animSheet,
                    89 + LIGHT_X[i],
                    baseY + LIGHT_Y[i],
                    LIGHT_W[i],
                    3,
                    201 + LIGHT_X[i],
                    127 + LIGHT_Y[i],
                    0x40);
        }
        // Triggered centre Move button animation (4 frames)
        int moveFrame = fleetUi.moveGaugeFrame();
        if (moveFrame >= 1 && moveFrame <= 4) {
            canvas.blitOpaque(animSheet, 1 + ((moveFrame - 1) * 22), 32, 21, 39, 151, 161, 0x40);
        }
        // Triggered left Launch/Dock animation (4 frames)
        int dockFrame = fleetUi.dockDoorFrame();
        if (dockFrame >= 1 && dockFrame <= 4) {
            canvas.blitOpaque(animSheet, 1 + ((dockFrame - 1) * 48), 73, 47, 43, 15, 157, 0x40);
        }
    }

    static void renderCargoManifest(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            CharsetGlyphSheet charset,
            CampaignView.Active active,
            DesktopUiState ui) {
        IndexedPicture bg = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.TRANSFER);
        dac.loadScenePaletteRange(bg, 0x40, 177);
        dac.restoreSceneFontRamps();
        canvas.blitOpaque(bg, 0, 0, IndexedCanvas.WIDTH, SCENE_BAND_HEIGHT, 0, 49, 0x40);

        ColonyEconomyView eco = active.economy();
        PlayerFleetView fleet = FleetUiState.findSelectedMobileFleet(eco.fleets());
        if (fleet == null) {
            return;
        }
        String bodyId = fleet.targetBodyId();
        BodyEconomyView body = eco.body(bodyId).orElse(null);
        boolean ownBody = body != null && body.ownedByPlayer();
        boolean colonyOrDroids = body != null && (body.founded() || body.deployedDroids() > 0);
        boolean planetStoreVisible =
                FleetScreenHotspots.isPlanetStoreVisible(fleet.status().statusCode(), ownBody, colonyOrDroids);
        boolean hasPlanetForce = "amnesty.p5".equals(bodyId)
                || active.localForces().stream().anyMatch(lf -> lf.bodyId().equals(bodyId));
        boolean itemPlanetVisible = fleet.status().statusCode() == FleetScreenHotspots.STATUS_DOCKED
                && body != null
                && body.ownedByPlayer()
                && body.founded()
                && hasFinishedSpaceport(eco, bodyId)
                && hasPlanetForce;

        int flashRow = ui.fleet().snapshot().cargoFlashRow();
        CampaignResources bodyOres = body != null ? body.ores() : new CampaignResources(0L, 0L, 0L, 0L, 0L, 0L, 0L, 0);
        long[] bodyOreValues = {
            bodyOres.detoxin(), bodyOres.energon(), bodyOres.kremir(),
            bodyOres.lepitium(), bodyOres.raenium(), bodyOres.texon()
        };
        CampaignResources shipOres = fleet.cargoOres();
        long[] shipOreValues = {
            shipOres.detoxin(), shipOres.energon(), shipOres.kremir(),
            shipOres.lepitium(), shipOres.raenium(), shipOres.texon()
        };

        TextCatalogue textCatalogue = ui.textCatalogue();
        for (int i = 0; i < 6; i++) {
            int y = ((i + 1) * 8) + 53;
            int row1Based = i + 1;
            if (planetStoreVisible) {
                CharsetBlitter.drawText6x8(
                        canvas, charset, 12, y, 6, String.format(Locale.ROOT, "%6d", bodyOreValues[i]), 0xF9);
            }
            int nameColour = flashRow == row1Based ? 0xFC : 0xF9;
            CharsetBlitter.drawText6x8(canvas, charset, 112, y, 16, textCatalogue.get(ORE_NAME_KEYS[i]), nameColour);
            CharsetBlitter.drawText6x8(
                    canvas, charset, 270, y, 6, String.format(Locale.ROOT, "%6d", shipOreValues[i]), 0xF9);
        }

        List<Integer> activeSlots = activeCargoSlotIndices(eco);
        Map<String, Integer> bodyItemStock = resolveBodyItemStock(active, bodyId);
        for (int idx = 0; idx < activeSlots.size(); idx++) {
            int slotIndex = activeSlots.get(idx);
            String slug = cargoSlugForSlot(slotIndex);
            int y = ((idx + 1) * 8) + 101;
            int row1Based = 7 + idx;
            if (itemPlanetVisible) {
                int stockCount = bodyItemStock.getOrDefault(slug, 0);
                CharsetBlitter.drawText6x8(
                        canvas, charset, 12, y, 6, String.format(Locale.ROOT, "%6d", stockCount), 0xF9);
            }
            int nameColour = flashRow == row1Based ? 0xFC : 0xF9;
            CharsetBlitter.drawText6x8(
                    canvas, charset, 112, y, 16, cargoLabelForSlot(slotIndex, textCatalogue), nameColour);
            int shipItemCount =
                    slotIndex < fleet.cargoItems().size() ? fleet.cargoItems().get(slotIndex) : 0;
            CharsetBlitter.drawText6x8(
                    canvas, charset, 270, y, 6, String.format(Locale.ROOT, "%6d", shipItemCount), 0xF9);
        }

        String shipSpace = textCatalogue.format(
                TextKey.FLEET_CARGO_SPACE,
                Map.of(
                        "used", String.format(Locale.ROOT, "%6d", fleet.usedCargoSpaceTonnes()),
                        "cap", fleet.cargoCapacityTonnes()));
        CharsetBlitter.drawText6x8(canvas, charset, 5, 193, 25, shipSpace, 0xF9);
        long planetCap = body != null ? body.storageCapacityPerOre() : 0L;
        CharsetBlitter.drawText6x8(
                canvas,
                charset,
                128,
                193,
                31,
                textCatalogue.format(TextKey.FLEET_CARGO_PLANET_CAP, Map.of("cap", planetCap)),
                0xF9);
    }

    static void renderNewFleetGroup(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            CharsetGlyphSheet charset,
            CampaignView.Active active,
            DesktopUiState ui) {
        IndexedPicture bg = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.BEOSZT);
        dac.loadScenePaletteRange(bg, 0x40, 177);
        dac.restoreSceneFontRamps();
        canvas.blitOpaque(bg, 0, 0, IndexedCanvas.WIDTH, SCENE_BAND_HEIGHT, 0, 49, 0x40);

        String draftName = ui.fleet().newGroupDraftName();
        if (ui.fleet().isNewGroupNameEditing()) {
            DesktopCanvasText.renderInlineEditor(
                    canvas,
                    charset,
                    135,
                    94,
                    FleetInlineTextFilter.MAX_CREATE_LENGTH,
                    draftName,
                    ui.isInlineUnderlineLit());
        } else {
            CharsetBlitter.drawText6x8(
                    canvas, charset, 135, 94, FleetInlineTextFilter.MAX_CREATE_LENGTH, draftName, 0xFC);
        }

        TextCatalogue textCatalogue = ui.textCatalogue();
        String kindLabel = textCatalogue.get(kindDisplayNameKey(FleetKind.ARMY));
        if (active.economy().fleets().newFleetEditor() instanceof NewFleetEditorView.Open open) {
            kindLabel = formatKindDisplayName(open.kind(), textCatalogue);
        }
        CharsetBlitter.drawText6x8(canvas, charset, 135, 119, 13, kindLabel, 0xFC);
    }

    static void renderGroupComposition(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            CharsetGlyphSheet charset,
            CampaignView.Active active,
            DesktopUiState ui) {
        IndexedPicture bg = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.BEOSZTAS);
        dac.loadScenePaletteRange(bg, 0x40, 177);
        dac.restoreSceneFontRamps();
        canvas.blitOpaque(bg, 0, 0, IndexedCanvas.WIDTH, SCENE_BAND_HEIGHT, 0, 49, 0x40);

        IndexedPicture benyil = repo.readIndexedPicture(mediaSet, UiScreenPictureAsset.BENYIL);
        ColonyEconomyView eco = active.economy();
        FleetRosterView fleets = eco.fleets();
        boolean localMode = fleets.activeListMode() == FleetListMode.LOCAL;
        PlayerFleetView mobile = !localMode ? FleetUiState.findSelectedMobileFleet(fleets) : null;
        LocalForceView local = localMode ? FleetUiState.findSelectedLocalForce(active) : null;
        if (mobile == null && local == null) {
            return;
        }

        FleetEquipmentCategory category = ui.fleet().compositionCategory();
        List<FleetEquipmentCategory> allowedCategories = FleetUiState.allowedCategoriesForSelection(active);
        int catPos = allowedCategories.indexOf(category);
        if (catPos > 0) {
            canvas.blitOpaque(benyil, 0, 0, 17, 28, 294, 87, 0x40);
        } else {
            canvas.fillRect(294, 87, 17, 28, 0x40);
        }
        if (catPos >= 0 && catPos < allowedCategories.size() - 1) {
            canvas.blitOpaque(benyil, 18, 0, 17, 28, 294, 124, 0x40);
        } else {
            canvas.fillRect(294, 124, 17, 28, 0x40);
        }

        if (ui.fleet().isPlanetForceMode()) {
            canvas.fillRect(9, 53, 10, 12, 0x40);
            canvas.fillRect(131, 53, 10, 12, 0x40);
        } else {
            boolean hasPrev = hasPreviousNavigableGroup(active);
            boolean hasNext = hasNextNavigableGroup(active);
            if (hasPrev) {
                canvas.blitOpaque(benyil, 36, 0, 10, 12, 9, 53, 0x40);
            } else {
                canvas.fillRect(9, 53, 10, 12, 0x40);
            }
            if (hasNext) {
                canvas.blitOpaque(benyil, 47, 0, 10, 12, 131, 53, 0x40);
            } else {
                canvas.fillRect(131, 53, 10, 12, 0x40);
            }
        }

        String groupName = local != null ? local.name() : mobile.name();
        if (ui.fleet().isGroupRenameActive()) {
            DesktopCanvasText.renderInlineEditor(
                    canvas,
                    charset,
                    24,
                    56,
                    FleetInlineTextFilter.MAX_RENAME_LENGTH,
                    ui.fleet().groupRenameDraftName(),
                    ui.isInlineUnderlineLit());
        } else {
            CharsetBlitter.drawText6x8(
                    canvas, charset, 24, 56, FleetInlineTextFilter.MAX_RENAME_LENGTH, groupName, 0xFC);
        }
        TextCatalogue textCatalogue = ui.textCatalogue();
        String kindLabel = local != null
                ? textCatalogue.get(TextKey.FLEET_KIND_LOCAL)
                : formatKindDisplayName(mobile.kind(), textCatalogue);
        CharsetBlitter.drawText6x8(canvas, charset, 223, 56, 13, kindLabel, 0xF9);

        String bodyId = local != null ? local.bodyId() : mobile.targetBodyId();
        String bodyLocation = (local == null && mobile.systemStarTarget())
                ? textCatalogue.format(
                        TextKey.FLEET_LOC_SYSTEM,
                        Map.of(
                                "system",
                                DesktopWorldTextCatalogue.resolveSystemDisplayName(catalogue, mobile.targetSystemId())))
                : formatBodyFullLocation(catalogue, active, bodyId, textCatalogue);
        String locationLine;
        if (mobile == null) {
            locationLine = bodyLocation;
        } else {
            TextKey locKey = switch (mobile.status()) {
                case DOCKED -> TextKey.FLEET_LOC_DOCK;
                case ORBITING -> TextKey.FLEET_LOC_ORBIT;
                default -> TextKey.FLEET_LOC_FLY;
            };
            locationLine = textCatalogue.format(locKey, Map.of("location", bodyLocation));
        }
        CharsetBlitter.drawText6x8(canvas, charset, 12, 67, 49, locationLine, 0xF9);

        // Clear grid + bottom stock bar
        for (int w = 1; w <= 4; w++) {
            CharsetBlitter.drawText6x8(canvas, charset, ((w - 1) * 38) + 144, 99, 5, "", 0xF9);
        }
        for (int s = 1; s <= 4; s++) {
            canvas.fillRect(21, ((s - 1) * 10) + 109, 66, 8, 0x40);
            canvas.fillRect(109, ((s - 1) * 10) + 109, 18, 8, 0x40);
            for (int w = 1; w <= 4; w++) {
                canvas.fillRect(((w - 1) * 38) + 146, ((s - 1) * 10) + 109, 24, 8, 0x40);
            }
        }
        canvas.fillRect(8, 175, 303, 9, 0x40);
        canvas.fillRect(8, 185, 303, 9, 0x40);

        BodyEconomyView body = eco.body(bodyId).orElse(null);
        boolean atHomePlanet = "amnesty.p5".equals(bodyId);
        boolean canChangeSlots = body != null
                && body.ownedByPlayer()
                && body.founded()
                && (local != null || mobile.status().statusCode() == FleetScreenHotspots.STATUS_DOCKED);
        Map<String, ResearchKnowledge> knowledge = researchKnowledgeMap(eco);
        Map<String, Integer> bodyStock = resolveBodyItemStock(active, bodyId);

        List<EquipmentSlotSpec> units = FleetEquipmentTables.unitSlots(category);
        List<EquipmentSlotSpec> weapons = local != null
                ? FleetEquipmentTables.planetForceAttachmentSlots(category)
                : FleetEquipmentTables.attachmentSlots(mobile.kind(), category);
        int physicalRow = local != null
                ? FleetEquipmentTables.planetForceRow(category)
                : FleetEquipmentTables.physicalRow(mobile.kind(), category);

        for (int w = 0; w < weapons.size(); w++) {
            EquipmentSlotSpec weapon = weapons.get(w);
            if (knowledge.getOrDefault(weapon.productId().value(), ResearchKnowledge.UNKNOWN)
                    == ResearchKnowledge.UNKNOWN) {
                continue;
            }
            CharsetBlitter.drawText6x8(
                    canvas, charset, (w * 38) + 144, 99, 5, textCatalogue.get(weapon.displayNameKey()), 0xF9);
        }

        for (int s = 0; s < units.size(); s++) {
            EquipmentSlotSpec ship = units.get(s);
            if (knowledge.getOrDefault(ship.productId().value(), ResearchKnowledge.UNKNOWN)
                    == ResearchKnowledge.UNKNOWN) {
                continue;
            }
            int rowY = (s * 10) + 109;
            CharsetBlitter.drawText6x8(canvas, charset, 21, rowY, 11, textCatalogue.get(ship.displayNameKey()), 0xF9);

            int shipCount;
            List<Integer> shipAttachments;
            if (local != null) {
                Optional<UnitClass> unitClass = UnitClass.fromKey(ship.itemId().value());
                shipCount =
                        unitClass.map(uc -> local.units().getOrDefault(uc, 0)).orElse(0);
                shipAttachments = unitClass
                        .map(uc -> local.weapons().getOrDefault(uc, List.of(0, 0, 0, 0)))
                        .orElse(List.of(0, 0, 0, 0));
            } else {
                FleetSlotRowView rowView = findSlotRow(mobile, physicalRow, s);
                shipCount = rowView != null ? rowView.count() : 0;
                shipAttachments = rowView != null ? rowView.attachments() : List.of(0, 0, 0, 0);
            }
            boolean shipEditable = canChangeSlots && (atHomePlanet || ship.remoteStockIndex() > 0);
            CharsetBlitter.drawText6x8(
                    canvas,
                    charset,
                    109,
                    rowY,
                    3,
                    String.format(Locale.ROOT, "%3d", shipCount),
                    shipEditable ? 0xFC : 0xF9);

            for (int w = 0; w < weapons.size(); w++) {
                EquipmentSlotSpec weapon = weapons.get(w);
                if (knowledge.getOrDefault(weapon.productId().value(), ResearchKnowledge.UNKNOWN)
                        == ResearchKnowledge.UNKNOWN) {
                    continue;
                }
                int cap = FleetEquipmentTables.perUnitCapacity(category, s, w);
                String cellText;
                if (cap == 0) {
                    cellText = "   -";
                } else {
                    int attCount = w < shipAttachments.size() ? shipAttachments.get(w) : 0;
                    cellText = String.format(Locale.ROOT, "%4d", attCount);
                }
                boolean weaponEditable = canChangeSlots && (atHomePlanet || weapon.remoteStockIndex() > 0);
                CharsetBlitter.drawText6x8(
                        canvas, charset, (w * 38) + 146, rowY, 4, cellText, weaponEditable ? 0xFC : 0xF9);
            }
        }

        if (canChangeSlots) {
            renderCompositionStockFooter(
                    canvas, charset, category, units, weapons, knowledge, bodyStock, atHomePlanet, textCatalogue);
        }
    }

    static void renderDestinationPicker(
            IndexedCanvas canvas,
            VgaDac dac,
            MediaRoleRepository repo,
            AdmittedMediaSet mediaSet,
            DefinitionCatalogue catalogue,
            CharsetGlyphSheet charset,
            CampaignView.Active active,
            DesktopUiState ui) {
        StarMapMessagesAndCreditsRenderer.renderStarMap(canvas, dac, repo, mediaSet, catalogue, active, ui);
        dac.loadGreenAccentRamp();

        SurveyUiState survey = ui.survey();
        String zoomBodyId = survey.starMapZoomedBodyId();
        IndexedPicture hatter4 = repo.readIndexedPicture(mediaSet, PlanetPictureAsset.backdrop(4));

        PlayerFleetView selectedFleet =
                FleetUiState.findSelectedMobileFleet(active.economy().fleets());
        if (!zoomBodyId.isEmpty() && selectedFleet != null) {
            String fleetBody = selectedFleet.targetBodyId();
            if (fleetBody.equals(zoomBodyId)) {
                canvas.blitKeyed(hatter4, 105, 34, 7, 7, 144, 137, 0x40, 0x40);
            } else {
                List<SurveyScreenHotspots.StarMapBodyPlacement> placements =
                        StarMapMessagesAndCreditsRenderer.computeStarMapPlacements(catalogue, active, survey);
                for (SurveyScreenHotspots.StarMapBodyPlacement p : placements) {
                    if (p.bodyId().equals(fleetBody) && p.logicalId() > 19) {
                        int mx = Math.clamp(p.x() - 3, 0, 249);
                        int my = Math.min(193, p.y() + Math.max(1, p.size()) - 3);
                        canvas.blitKeyed(hatter4, 105, 34, 7, 7, mx, my, 0x40, 0x40);
                        break;
                    }
                }
            }
        }

        boolean routeBuilderMode =
                active.economy().fleets().destinationPicker() instanceof DestinationPickerView.Open open
                        && open.mode() == DestinationPickerMode.TRADE_ROUTE;
        TextCatalogue textCatalogue = ui.textCatalogue();
        if (routeBuilderMode) {
            List<String> draftStops = ui.fleet().tradeRouteDraftStops();
            for (int i = 0; i < draftStops.size() && i < 5; i++) {
                String stopId = draftStops.get(i);
                String bodyName = resolveBodyDisplayName(active, stopId);
                String line = i == 0
                        ? textCatalogue.format(TextKey.ROUTE_BUILDER_STOP_UNLOAD, Map.of("body", bodyName))
                        : textCatalogue.format(
                                TextKey.ROUTE_BUILDER_STOP_LOAD, Map.of("stop", i + 1, "body", bodyName));
                CharsetBlitter.drawText6x8(canvas, charset, 4, 52 + (i * 9), 18, line, i == 0 ? 0x34 : 0x38);
            }
            if (ui.fleet().isDestinationBlinkBarsVisible()) {
                CharsetBlitter.drawText6x8(
                        canvas, charset, 10, 188, 18, textCatalogue.get(TextKey.ROUTE_BUILDER_BANNER), 0xFC);
            }
        } else if (ui.fleet().isDestinationBlinkBarsVisible()) {
            canvas.blitKeyed(hatter4, 263, 26, 57, 5, 10, 188, 0x40, 0x40);
            canvas.blitKeyed(hatter4, 262, 32, 57, 5, 67, 188, 0x40, 0x40);
        }
        dac.restoreSceneFontRamps();
    }

    sealed interface TradeFleetSelection permits TradeFleetSelection.Empty, TradeFleetSelection.Selected {
        Empty EMPTY = new Empty();

        default boolean hasPrevious() {
            return false;
        }

        default boolean hasNext() {
            return false;
        }

        record Empty() implements TradeFleetSelection {}

        record Selected(PlayerFleetView fleet, String previousFleetId, String nextFleetId)
                implements TradeFleetSelection {
            public Selected {
                Objects.requireNonNull(fleet, "fleet");
                Objects.requireNonNull(previousFleetId, "previousFleetId");
                Objects.requireNonNull(nextFleetId, "nextFleetId");
            }

            @Override
            public boolean hasPrevious() {
                return !previousFleetId.isEmpty();
            }

            @Override
            public boolean hasNext() {
                return !nextFleetId.isEmpty();
            }
        }
    }

    static TradeFleetSelection resolveTradeFleetSelection(FleetRosterView fleets) {
        Objects.requireNonNull(fleets, "fleets");
        String selectedId = fleets.selectedMobileFleetId();
        PlayerFleetView firstTrade = null;
        String secondTradeId = "";
        PlayerFleetView prevTrade = null;
        PlayerFleetView matched = null;
        String prevForMatch = "";
        String nextForMatch = "";
        for (PlayerFleetView pf : fleets.playerFleets()) {
            if (pf.kind() != FleetKind.TRADE) {
                continue;
            }
            if (firstTrade == null) {
                firstTrade = pf;
            } else if (secondTradeId.isEmpty()) {
                secondTradeId = pf.id();
            }
            if (matched != null) {
                nextForMatch = pf.id();
                break;
            }
            if (pf.id().equals(selectedId)) {
                matched = pf;
                prevForMatch = prevTrade != null ? prevTrade.id() : "";
                continue;
            }
            prevTrade = pf;
        }
        if (firstTrade == null) {
            return TradeFleetSelection.EMPTY;
        }
        if (matched != null) {
            return new TradeFleetSelection.Selected(matched, prevForMatch, nextForMatch);
        }
        return new TradeFleetSelection.Selected(firstTrade, "", secondTradeId);
    }

    static boolean hasPreviousNavigableGroup(CampaignView.Active active) {
        FleetRosterView fleets = active.economy().fleets();
        if (fleets.activeListMode() == FleetListMode.LOCAL) {
            LocalForceView selected = FleetUiState.findSelectedLocalForce(active);
            int idx = selected != null ? active.localForces().indexOf(selected) : -1;
            return idx > 0 || !fleets.playerFleets().isEmpty();
        }
        PlayerFleetView selected = FleetUiState.findSelectedMobileFleet(fleets);
        int idx = selected != null ? fleets.playerFleets().indexOf(selected) : -1;
        return idx > 0;
    }

    static boolean hasNextNavigableGroup(CampaignView.Active active) {
        FleetRosterView fleets = active.economy().fleets();
        if (fleets.activeListMode() == FleetListMode.MOBILE) {
            PlayerFleetView selected = FleetUiState.findSelectedMobileFleet(fleets);
            int idx = selected != null ? fleets.playerFleets().indexOf(selected) : -1;
            return (idx >= 0 && idx < fleets.playerFleets().size() - 1)
                    || !active.localForces().isEmpty();
        }
        LocalForceView selected = FleetUiState.findSelectedLocalForce(active);
        int idx = selected != null ? active.localForces().indexOf(selected) : -1;
        return idx >= 0 && idx < active.localForces().size() - 1;
    }

    static Map<String, Integer> resolveBodyItemStock(CampaignView.Active active, String bodyId) {
        if ("amnesty.p5".equals(bodyId)) {
            return active.economy().homeItemStock();
        }
        for (LocalForceView lf : active.localForces()) {
            if (lf.bodyId().equals(bodyId)) {
                var out = new HashMap<String, Integer>();
                List<Integer> items = lf.items();
                for (FleetEquipmentCategory category : FleetEquipmentCategory.values()) {
                    for (EquipmentSlotSpec unit : FleetEquipmentTables.unitSlots(category)) {
                        int count = unit.remoteStockIndex() > 0 && unit.remoteStockIndex() - 1 < items.size()
                                ? items.get(unit.remoteStockIndex() - 1)
                                : 0;
                        out.put(unit.itemId().value(), count);
                    }
                    FleetKind attachmentKind = switch (category) {
                        case TRADE_SHIPS -> FleetKind.TRADE;
                        case SATELLITE_CARRIER -> FleetKind.CARRIER;
                        case SPACE_SHIPS, GROUND_UNITS -> FleetKind.ARMY;
                    };
                    for (EquipmentSlotSpec weapon : FleetEquipmentTables.attachmentSlots(attachmentKind, category)) {
                        int count = weapon.remoteStockIndex() > 0 && weapon.remoteStockIndex() - 1 < items.size()
                                ? items.get(weapon.remoteStockIndex() - 1)
                                : 0;
                        out.put(weapon.itemId().value(), count);
                    }
                }
                if (items.size() > 12) {
                    out.put("miner-droid", items.get(12));
                }
                return out;
            }
        }
        return Map.of();
    }

    static boolean hasFinishedSpaceport(ColonyEconomyView eco, String bodyId) {
        for (FacilityView fac : eco.facilities()) {
            if (fac.bodyId().equals(bodyId) && "spaceport".equals(fac.typeId()) && fac.remainingWork() == 0) {
                return true;
            }
        }
        return false;
    }

    static TextKey kindDisplayNameKey(FleetKind kind) {
        Objects.requireNonNull(kind, "kind");
        return switch (kind) {
            case ARMY -> TextKey.FLEET_KIND_ARMY;
            case TRADE -> TextKey.FLEET_KIND_TRADE;
            case PIRATE -> TextKey.FLEET_KIND_PIRATE;
            case CARRIER -> TextKey.FLEET_KIND_CARRIER;
        };
    }

    static String formatKindDisplayName(FleetKind kind, TextCatalogue textCatalogue) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        return textCatalogue.get(kindDisplayNameKey(kind));
    }

    static String formatBodyFullLocation(
            DefinitionCatalogue catalogue, CampaignView.Active active, String bodyId, TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        if (bodyId == null || bodyId.isEmpty()) {
            return "";
        }
        String sysName = DesktopWorldTextCatalogue.resolveSystemDisplayName(catalogue, bodyId);
        var desc = DesktopWorldTextCatalogue.describeBodySurface(catalogue, bodyId);
        if (desc.moon()) {
            String parentId = DesktopWorldTextCatalogue.resolveZoomPlanetId(catalogue, bodyId);
            String parentName = resolveBodyDisplayName(active, parentId);
            String moonName = resolveBodyDisplayName(active, bodyId);
            return textCatalogue.format(
                    TextKey.FLEET_LOC_MOON, Map.of("system", sysName, "planet", parentName, "moon", moonName));
        }
        return textCatalogue.format(
                TextKey.FLEET_LOC_BODY, Map.of("system", sysName, "body", resolveBodyDisplayName(active, bodyId)));
    }

    private static void renderCompositionStockFooter(
            IndexedCanvas canvas,
            CharsetGlyphSheet charset,
            FleetEquipmentCategory category,
            List<EquipmentSlotSpec> units,
            List<EquipmentSlotSpec> weapons,
            Map<String, ResearchKnowledge> knowledge,
            Map<String, Integer> stockMap,
            boolean atHomePlanet,
            TextCatalogue textCatalogue) {
        for (int s = 0; s < units.size(); s++) {
            EquipmentSlotSpec ship = units.get(s);
            if (knowledge.getOrDefault(ship.productId().value(), ResearchKnowledge.UNKNOWN)
                    == ResearchKnowledge.UNKNOWN) {
                continue;
            }
            int[] pos = footerUnitCoordinates(category, s);
            CharsetBlitter.drawText6x8(
                    canvas, charset, pos[0], pos[1], pos[2], textCatalogue.get(ship.displayNameKey()), 0xF9);
            if (atHomePlanet || ship.remoteStockIndex() > 0) {
                int stock = stockMap.getOrDefault(ship.itemId().value(), 0);
                CharsetBlitter.drawText6x8(canvas, charset, pos[3], pos[1], 4, Integer.toString(stock), 0xF9);
            }
        }
        for (int w = 0; w < weapons.size(); w++) {
            EquipmentSlotSpec weapon = weapons.get(w);
            if (knowledge.getOrDefault(weapon.productId().value(), ResearchKnowledge.UNKNOWN)
                    == ResearchKnowledge.UNKNOWN) {
                continue;
            }
            int[] pos = footerWeaponCoordinates(category, w);
            CharsetBlitter.drawText6x8(
                    canvas, charset, pos[0], pos[1], 5, textCatalogue.get(weapon.displayNameKey()), 0xF9);
            if (atHomePlanet || weapon.remoteStockIndex() > 0) {
                int stock = stockMap.getOrDefault(weapon.itemId().value(), 0);
                CharsetBlitter.drawText6x8(canvas, charset, pos[2], pos[1], 4, Integer.toString(stock), 0xF9);
            }
        }
    }

    private static int[] footerUnitCoordinates(FleetEquipmentCategory category, int shipSlot) {
        return switch (category) {
            case TRADE_SHIPS ->
                switch (shipSlot) {
                    case 0 -> new int[] {16, 176, 5, 62};
                    case 1 -> new int[] {88, 176, 10, 158};
                    case 2 -> new int[] {88, 186, 11, 158};
                    default -> new int[] {16, 186, 7, 62};
                };
            case SATELLITE_CARRIER -> new int[] {16, 176, 8, 67};
            case SPACE_SHIPS, GROUND_UNITS ->
                switch (shipSlot) {
                    case 0 -> new int[] {16, 176, 8, 62};
                    case 1 -> new int[] {16, 186, 8, 62};
                    case 2 -> new int[] {88, 176, 9, 146};
                    default -> new int[] {88, 186, 9, 146};
                };
        };
    }

    private static int[] footerWeaponCoordinates(FleetEquipmentCategory category, int weaponSlot) {
        if (category == FleetEquipmentCategory.SATELLITE_CARRIER) {
            return switch (weaponSlot) {
                case 0 -> new int[] {99, 176, 132};
                case 1 -> new int[] {99, 186, 132};
                case 2 -> new int[] {161, 176, 194};
                default -> new int[] {161, 186, 194};
            };
        }
        return switch (weaponSlot) {
            case 0 -> new int[] {188, 176, 222};
            case 1 -> new int[] {188, 186, 222};
            case 2 -> new int[] {248, 176, 282};
            default -> new int[] {248, 186, 282};
        };
    }

    private static void drawGroupSlotIconAndLed(
            IndexedCanvas canvas,
            IndexedPicture ship3,
            int col,
            int row,
            int sheetCol,
            int sheetRow,
            boolean selected,
            boolean hasActiveRoute) {
        int dstX = (col * 48) + 17;
        int dstY = (row * 16) + 61;
        int srcX = 1 + (sheetCol * 32);
        int srcY = 1 + (sheetRow * 16);
        canvas.blitKeyed(ship3, srcX, srcY, 31, 14, dstX, dstY, 0x40, 0x40);
        int ledX = (col * 48) + 5;
        int ledY = (row * 16) + 65;
        if (selected) {
            canvas.blitKeyed(ship3, 213, 22, 7, 6, ledX, ledY, 0x40, 0x40);
        } else if (hasActiveRoute) {
            canvas.fillRect(ledX, ledY, 7, 6, 0x3B);
            canvas.fillRect(ledX + 1, ledY + 1, 5, 4, 0x3A);
            canvas.fillRect(ledX + 2, ledY + 2, 3, 2, 0x39);
        } else {
            canvas.blitKeyed(ship3, 197, 22, 7, 6, ledX, ledY, 0x40, 0x40);
        }
    }

    static void renderShipInfoDetailCardForMobile(
            IndexedCanvas canvas,
            DefinitionCatalogue catalogue,
            CharsetGlyphSheet charset,
            CampaignView.Active active,
            PlayerFleetView fleet) {
        renderShipInfoDetailCardForMobile(canvas, catalogue, charset, active, fleet, TextCatalogueLoader.loadEnglish());
    }

    static void renderShipInfoDetailCardForMobile(
            IndexedCanvas canvas,
            DefinitionCatalogue catalogue,
            CharsetGlyphSheet charset,
            CampaignView.Active active,
            PlayerFleetView fleet,
            TextCatalogue textCatalogue) {
        Objects.requireNonNull(textCatalogue, "textCatalogue");
        ColonyEconomyView eco = active.economy();
        CharsetBlitter.drawText6x8(canvas, charset, 202, 60, 18, fleet.name(), 0xFC);
        String sysKey = fleet.systemStarTarget() ? fleet.targetSystemId() : fleet.targetBodyId();
        boolean travelling = fleet.status().isTravelling();
        TradeRouteAssignment.Active activeRoute =
                fleet.tradeRoute() instanceof TradeRouteAssignment.Active route ? route : null;
        boolean dockedStopover = !travelling && activeRoute != null && activeRoute.phase() == TradeRoutePhase.DOCKED;
        boolean showTimeRemaining = travelling || dockedStopover;
        String heading = travelling
                ? textCatalogue.get(TextKey.FLEET_SHIP_INFO_DEST)
                : textCatalogue.get(TextKey.FLEET_SHIP_INFO_CURRENT);
        List<String> bodies = fleet.systemStarTarget() ? List.of() : bodyNames(catalogue, active, fleet.targetBodyId());
        drawLocation(
                canvas,
                charset,
                locationRows(
                        heading,
                        DesktopWorldTextCatalogue.resolveSystemDisplayName(catalogue, sysKey),
                        bodies,
                        textCatalogue),
                showTimeRemaining);
        if (travelling) {
            CharsetBlitter.drawText6x8(
                    canvas,
                    charset,
                    202,
                    100,
                    19,
                    textCatalogue.format(
                            TextKey.FLEET_SHIP_INFO_TIME_REMAINING, Map.of("hours", fleet.estimatedRemainingHours())),
                    0xF9);
        } else if (dockedStopover) {
            CharsetBlitter.drawText6x8(
                    canvas,
                    charset,
                    202,
                    100,
                    19,
                    textCatalogue.format(
                            TextKey.FLEET_SHIP_INFO_TIME_REMAINING, Map.of("hours", activeRoute.dwellHours())),
                    0xF9);
        }
        if (activeRoute != null) {
            boolean hubFull = !activeRoute.hubFullAlertArmed() && activeRoute.phase() != TradeRoutePhase.DOCKED;
            CharsetBlitter.drawText6x8(
                    canvas,
                    charset,
                    202,
                    108,
                    19,
                    formatShipInfoRouteStatus(activeRoute, textCatalogue),
                    hubFull ? 0xFC : 0xF9);
        }

        Map<String, ResearchKnowledge> knowledge = researchKnowledgeMap(eco);
        FleetKind kind = fleet.kind();
        List<FleetEquipmentCategory> cats = kind.categories();
        int y = 116;
        for (FleetEquipmentCategory cat : cats) {
            List<EquipmentSlotSpec> units = FleetEquipmentTables.unitSlots(cat);
            int physicalRow = FleetEquipmentTables.physicalRow(kind, cat);
            int nameX = (cat == FleetEquipmentCategory.SPACE_SHIPS || cat == FleetEquipmentCategory.TRADE_SHIPS)
                    ? 204
                    : 208;
            for (int s = 0; s < units.size() && y <= 183; s++) {
                EquipmentSlotSpec unit = units.get(s);
                if (knowledge.getOrDefault(unit.productId().value(), ResearchKnowledge.UNKNOWN)
                        == ResearchKnowledge.UNKNOWN) {
                    continue;
                }
                FleetSlotRowView rowView = findSlotRow(fleet, physicalRow, s);
                int count = rowView != null ? rowView.count() : 0;
                if (count > 0) {
                    drawShipInfoUnitRow(canvas, charset, nameX, y, textCatalogue.get(unit.displayNameKey()), count);
                    y += 9;
                }
            }
            y += 3;
        }
        if (kind == FleetKind.CARRIER) {
            FleetSlotRowView carrierSlot = findSlotRow(
                    fleet,
                    FleetEquipmentTables.physicalRow(FleetKind.CARRIER, FleetEquipmentCategory.SATELLITE_CARRIER),
                    0);
            List<EquipmentSlotSpec> sats =
                    FleetEquipmentTables.attachmentSlots(FleetKind.CARRIER, FleetEquipmentCategory.SATELLITE_CARRIER);
            if (carrierSlot != null) {
                for (int w = 0; w < sats.size() && w < carrierSlot.attachments().size() && y <= 183; w++) {
                    int count = carrierSlot.attachments().get(w);
                    if (count > 0) {
                        drawShipInfoUnitRow(
                                canvas,
                                charset,
                                208,
                                y,
                                textCatalogue.get(sats.get(w).displayNameKey()),
                                count);
                        y += 9;
                    }
                }
            }
        }
        y += 3;
        if (kind == FleetKind.TRADE && y <= 183) {
            int miners = 0;
            for (FleetSlotRowView rowView : fleet.slots()) {
                if (rowView.row() == 0 && rowView.attachments().size() > 3) {
                    miners += rowView.attachments().get(3);
                }
            }
            if (miners > 0) {
                drawShipInfoUnitRow(canvas, charset, 208, y, textCatalogue.get(TextKey.FLEET_MINER_STAT), miners);
            }
        }
    }

    private static void renderShipInfoDetailCardForLocal(
            IndexedCanvas canvas,
            DefinitionCatalogue catalogue,
            CharsetGlyphSheet charset,
            CampaignView.Active active,
            LocalForceView force,
            TextCatalogue textCatalogue) {
        ColonyEconomyView eco = active.economy();
        CharsetBlitter.drawText6x8(canvas, charset, 202, 60, 18, force.name(), 0xFC);
        String sysName = DesktopWorldTextCatalogue.resolveSystemDisplayName(catalogue, force.bodyId());
        drawLocation(
                canvas,
                charset,
                locationRows(
                        textCatalogue.get(TextKey.FLEET_SHIP_INFO_BASE_ON),
                        sysName,
                        bodyNames(catalogue, active, force.bodyId()),
                        textCatalogue),
                false);

        Map<String, ResearchKnowledge> knowledge = researchKnowledgeMap(eco);
        int y = 116;
        for (FleetEquipmentCategory cat :
                List.of(FleetEquipmentCategory.SPACE_SHIPS, FleetEquipmentCategory.GROUND_UNITS)) {
            List<EquipmentSlotSpec> units = FleetEquipmentTables.unitSlots(cat);
            int nameX = cat == FleetEquipmentCategory.SPACE_SHIPS ? 204 : 208;
            for (EquipmentSlotSpec unit : units) {
                if (y > 183
                        || knowledge.getOrDefault(unit.productId().value(), ResearchKnowledge.UNKNOWN)
                                == ResearchKnowledge.UNKNOWN) {
                    continue;
                }
                int count = UnitClass.fromKey(unit.itemId().value())
                        .map(uc -> force.units().getOrDefault(uc, 0))
                        .orElse(0);
                if (count > 0) {
                    drawShipInfoUnitRow(canvas, charset, nameX, y, textCatalogue.get(unit.displayNameKey()), count);
                    y += 9;
                }
            }
            y += 3;
        }
    }

    private static List<String> bodyNames(DefinitionCatalogue catalogue, CampaignView.Active active, String bodyId) {
        String name = resolveBodyDisplayName(active, bodyId);
        if (DesktopWorldTextCatalogue.describeBodySurface(catalogue, bodyId).moon()) {
            String parentId = DesktopWorldTextCatalogue.resolveZoomPlanetId(catalogue, bodyId);
            return List.of(resolveBodyDisplayName(active, parentId), name);
        }
        return List.of(name);
    }

    private static List<String> locationRows(
            String heading, String system, List<String> bodies, TextCatalogue textCatalogue) {
        var lines = new ArrayList<String>();
        lines.add(heading);
        lines.add(textCatalogue.format(TextKey.FLEET_SHIP_INFO_SYSTEM, Map.of("system", system)));
        if (!bodies.isEmpty()) {
            lines.add(textCatalogue.format(TextKey.FLEET_SHIP_INFO_PLANET, Map.of("body", bodies.getFirst())));
        }
        if (bodies.size() == 2) {
            lines.add(textCatalogue.format(TextKey.FLEET_SHIP_INFO_MOON, Map.of("moon", bodies.getLast())));
        }
        return List.copyOf(lines);
    }

    private static final int[] LOCATION_ROWS = {70, 79, 89, 99};

    private static void drawLocation(
            IndexedCanvas canvas, CharsetGlyphSheet charset, List<String> rows, boolean hasTimerRow) {
        // Four 8-pixel rows fit above Time remaining: without colliding with row y=100.
        boolean compact = hasTimerRow && rows.size() == 4;
        for (int i = 0; i < rows.size(); i++) {
            int y = compact ? 68 + 8 * i : LOCATION_ROWS[i];
            CharsetBlitter.drawText6x8(canvas, charset, 202, y, 19, rows.get(i), 0xF9);
        }
    }

    private static void drawShipInfoUnitRow(
            IndexedCanvas canvas, CharsetGlyphSheet charset, int nameX, int y, String name, int count) {
        CharsetBlitter.drawText6x8(canvas, charset, nameX, y, 11, name, 0xF9);
        CharsetBlitter.drawText6x8(canvas, charset, 274, y, 1, ":", 0xF9);
        CharsetBlitter.drawText6x8(canvas, charset, 280, y, 4, String.format(Locale.ROOT, "%3d", count), 0xFC);
    }

    static PlanetPictureAsset resolveCockpitViewportAsset(
            DefinitionCatalogue catalogue, ColonyEconomyView eco, PlayerFleetView fleet) {
        if (fleet == null || fleet.status() != FleetStatus.DOCKED) {
            return PlanetPictureAsset.largeGlobe(0);
        }
        return DesktopWorldTextCatalogue.resolveCockpitSurfaceAsset(catalogue, eco, fleet.targetBodyId());
    }

    static String resolveCockpitViewportPic(
            DefinitionCatalogue catalogue, ColonyEconomyView eco, PlayerFleetView fleet) {
        return resolveCockpitViewportAsset(catalogue, eco, fleet).canonicalRelativePath();
    }

    static String resolveCockpitSurfacePic(DefinitionCatalogue catalogue, ColonyEconomyView eco, String bodyId) {
        return DesktopWorldTextCatalogue.resolveCockpitSurfaceAsset(catalogue, eco, bodyId)
                .canonicalRelativePath();
    }

    private static String formatShipInfoRouteStatus(TradeRouteAssignment.Active route, TextCatalogue textCatalogue) {
        if (route.phase() == TradeRoutePhase.DOCKED) {
            if (route.currentStopIndex() == 0) {
                return textCatalogue.get(TextKey.FLEET_SHIP_INFO_ROUTE_OFFLOADING);
            }
            return textCatalogue.format(
                    TextKey.FLEET_SHIP_INFO_ROUTE_LOADING,
                    Map.of(
                            "stop",
                            route.currentStopIndex() + 1,
                            "total",
                            route.stopBodyIds().size()));
        }
        if (!route.hubFullAlertArmed()) {
            return textCatalogue.get(TextKey.FLEET_SHIP_INFO_ROUTE_HUB_FULL);
        }
        if (route.currentStopIndex() == 0) {
            return textCatalogue.get(TextKey.FLEET_SHIP_INFO_ROUTE_TO_HUB);
        }
        return textCatalogue.format(
                TextKey.FLEET_SHIP_INFO_ROUTE_TO_STOP,
                Map.of(
                        "stop",
                        route.currentStopIndex() + 1,
                        "total",
                        route.stopBodyIds().size()));
    }

    private static String resolveBodyDisplayName(CampaignView.Active active, String bodyId) {
        KnownBodyView kb = DesktopInputSupport.findKnownBody(active, bodyId);
        return kb != null ? kb.displayName() : bodyId;
    }

    private static Map<String, ResearchKnowledge> researchKnowledgeMap(ColonyEconomyView eco) {
        var map =
                new HashMap<String, ResearchKnowledge>(eco.research().projects().size());
        for (ResearchProjectView proj : eco.research().projects()) {
            map.put(proj.inventionId(), proj.knowledge());
        }
        return map;
    }

    private static FleetSlotRowView findSlotRow(PlayerFleetView fleet, int row, int slotIndex) {
        for (FleetSlotRowView r : fleet.slots()) {
            if (r.row() == row && r.slotIndex() == slotIndex) {
                return r;
            }
        }
        return null;
    }

    static String cargoSlugForSlot(int slotIndex) {
        for (int i = 0; i < CARGO_ACTIVE_SLOT_INDICES.length; i++) {
            if (CARGO_ACTIVE_SLOT_INDICES[i] == slotIndex) {
                return CARGO_ACTIVE_ITEM_SLUGS[i];
            }
        }
        return "";
    }

    private static String cargoLabelForSlot(int slotIndex, TextCatalogue textCatalogue) {
        for (int i = 0; i < CARGO_ACTIVE_SLOT_INDICES.length; i++) {
            if (CARGO_ACTIVE_SLOT_INDICES[i] == slotIndex) {
                return textCatalogue.get(CARGO_ACTIVE_ITEM_KEYS[i]);
            }
        }
        return "";
    }
}
