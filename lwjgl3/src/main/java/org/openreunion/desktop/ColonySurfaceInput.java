package org.openreunion.desktop;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.facilities.FacilityManager;
import org.openreunion.facilities.SurfaceCoordinates;
import org.openreunion.facilities.SurfaceTerrain;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.io.i18n.TextCatalogueLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.SurfaceMapAsset;
import org.openreunion.media.presentation.PreparedSurfaceMap;
import org.openreunion.model.StaffRole;
import org.openreunion.preferences.Improvement;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonisationEditorView;
import org.openreunion.session.projection.ColonyEconomyView;
import org.openreunion.session.projection.FacilityView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PersonnelView;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.ui.input.PointerButtons;
import org.openreunion.ui.screen.colony.SurfaceRadarGeometry;
import org.openreunion.ui.screen.colony.SurfaceScrollGrid;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;

/** Input handling for Colony Surface, Mine Control, Planet Info, and Colonisation screens. */
final class ColonySurfaceInput {
    static final String HOME_BODY_ID = "amnesty.p5";

    private ColonySurfaceInput() {}

    static void openColonySurface(DesktopScreenHost host, boolean resetToHomeBody) {
        if (resetToHomeBody) {
            host.dispatchFromUi(new GameCommand.SelectBody(HOME_BODY_ID));
        }
        host.dispatchFromUi(new GameCommand.OpenColonySurface());
    }

    static boolean handleHotspot(
            DesktopScreenHost host,
            SessionProjection projection,
            CampaignView.Active active,
            DesktopUiState ui,
            int hotspotId,
            int activeButtons,
            boolean shiftHeld,
            int sx,
            int sy) {
        var mediaSet = host.session().admittedMediaSet().orElse(null);
        var audio = host.audioController();
        if (ui.isSurfaceShowingMine()) {
            audio.playSfx(mediaSet, "surface");
            ui.setSurfaceShowingMine(false);
            return true;
        }
        if (ui.surfaceMode() == DesktopUiState.SurfaceMode.CATALOGUE_INFO
                || ui.surfaceMode() == DesktopUiState.SurfaceMode.INSPECT) {
            switch (hotspotId) {
                case 1, 2 -> {
                    audio.playSfx(mediaSet, "x");
                    ui.setSurfaceMode(DesktopUiState.SurfaceMode.BROWSE);
                    ui.setInspectedFacilityId("");
                    return true;
                }
                case 3 -> {
                    if (ui.surfaceMode() == DesktopUiState.SurfaceMode.CATALOGUE_INFO
                            && stepBuildableFacilityKind(
                                    host.session().catalogue(),
                                    active,
                                    active.economy().selectedBodyId(),
                                    ui,
                                    -1)) {
                        audio.playSfx(mediaSet, "x");
                    }
                }
                case 4 -> {
                    if (ui.surfaceMode() == DesktopUiState.SurfaceMode.CATALOGUE_INFO
                            && stepBuildableFacilityKind(
                                    host.session().catalogue(),
                                    active,
                                    active.economy().selectedBodyId(),
                                    ui,
                                    +1)) {
                        audio.playSfx(mediaSet, "x");
                    }
                }
                default -> {}
            }
            return false;
        }

        int[] mapDim = mapDimensions(host, projection);
        ColonyEconomyView eco = active.economy();
        String bodyId = eco.selectedBodyId();
        boolean buildable = isSelectedBodyBuildable(eco);

        switch (hotspotId) {
            case 1 -> {
                if ((activeButtons & PointerButtons.RIGHT_BUTTON_BIT) != 0) {
                    ui.setActiveHold(DesktopUiState.ActiveHold.SURFACE_RIGHT_DRAG);
                    var delta = SurfaceScrollGrid.deltaForDirection(SurfaceScrollGrid.directionCodeAt(sx, sy));
                    ui.scrollSurfaceBy(delta.dx(), delta.dy(), mapDim[0], mapDim[1]);
                    return false;
                }
                int col = SurfaceCoordinates.validationColumn(sx, ui.surfaceScrollX(), mapDim[0]);
                int row = SurfaceCoordinates.validationRow(sy, ui.surfaceScrollY(), mapDim[1]);
                return handleSurfaceTerrainLeftClick(host, projection, eco, ui, bodyId, col, row, shiftHeld);
            }
            case 2 -> {
                ui.setActiveHold(DesktopUiState.ActiveHold.SURFACE_RADAR_DRAG);
                centreRadarScroll(ui, sx, sy, mapDim[0], mapDim[1]);
            }
            case 3 -> {
                if (buildable && stepBuildableFacilityKind(host.session().catalogue(), active, bodyId, ui, -1)) {
                    ui.setSurfaceMode(DesktopUiState.SurfaceMode.BROWSE);
                    audio.playSfx(mediaSet, "x");
                }
            }
            case 4 -> {
                if (buildable && stepBuildableFacilityKind(host.session().catalogue(), active, bodyId, ui, +1)) {
                    ui.setSurfaceMode(DesktopUiState.SurfaceMode.BROWSE);
                    audio.playSfx(mediaSet, "x");
                }
            }
            case 5 -> {
                if (buildable) {
                    audio.playSfx(mediaSet, "x");
                    ui.setSurfaceMode(DesktopUiState.SurfaceMode.CATALOGUE_INFO);
                    return true;
                }
            }
            case 6 -> {
                ui.setActiveHold(DesktopUiState.ActiveHold.SURFACE_EDGE_LEFT);
                ui.scrollSurfaceBy(-1, 0, mapDim[0], mapDim[1]);
            }
            case 7 -> {
                ui.setActiveHold(DesktopUiState.ActiveHold.SURFACE_EDGE_RIGHT);
                ui.scrollSurfaceBy(1, 0, mapDim[0], mapDim[1]);
            }
            case 8 -> {
                ui.setActiveHold(DesktopUiState.ActiveHold.SURFACE_EDGE_UP);
                ui.scrollSurfaceBy(0, -1, mapDim[0], mapDim[1]);
            }
            case 9 -> {
                ui.setActiveHold(DesktopUiState.ActiveHold.SURFACE_EDGE_DOWN);
                ui.scrollSurfaceBy(0, 1, mapDim[0], mapDim[1]);
            }
            case 10 -> {
                if (buildable) {
                    if (ui.surfaceMode() == DesktopUiState.SurfaceMode.BUILD) {
                        audio.playSfx(mediaSet, "x");
                        ui.setSurfaceMode(DesktopUiState.SurfaceMode.BROWSE);
                    } else {
                        tryEnterSurfaceBuildMode(host.session().catalogue(), active, ui, audio, mediaSet, bodyId);
                    }
                }
            }
            case 11 -> {
                if (buildable) {
                    audio.playSfx(mediaSet, "x");
                    ui.setSurfaceMode(
                            ui.surfaceMode() == DesktopUiState.SurfaceMode.DEMOLISH
                                    ? DesktopUiState.SurfaceMode.BROWSE
                                    : DesktopUiState.SurfaceMode.DEMOLISH);
                }
            }
            default -> {}
        }
        return false;
    }

    static boolean handleColonyInfoHotspot(
            DesktopScreenHost host, CampaignView.Active active, DesktopUiState ui, int hotspotId) {
        var mediaSet = host.session().admittedMediaSet().orElse(null);
        var audio = host.audioController();
        if (ui.colonyInfoMode() == 1 || ui.colonyInfoMode() == 3) {
            audio.playSfx(mediaSet, "x");
            ui.setColonyInfoMode(0);
            return true;
        }
        String bodyId = active.economy().selectedBodyId();
        var bodyOpt = active.economy().body(bodyId);
        boolean own = bodyOpt.map(BodyEconomyView::ownedByPlayer).orElse(false);
        int infoLevel = active.knownBodies().stream()
                .filter(k -> k.bodyId().equals(bodyId))
                .mapToInt(k -> k.infoLevel())
                .findFirst()
                .orElse(own ? 100 : 0);
        switch (hotspotId) {
            case 1 -> {
                audio.playSfx(mediaSet, "x");
                boolean alienOwnerKnown = bodyOpt.map(
                                b -> b.visibleOwnerOrdinal() >= 2 && b.visibleOwnerOrdinal() <= 12)
                        .orElse(false);
                if (alienOwnerKnown && infoLevel > 39) {
                    ui.setColonyInfoMode(1);
                    return true;
                }
            }
            case 2 -> {
                ToolbarCommand.SHIP_INFO.soundEffect().ifPresent(sfx -> audio.playSfx(mediaSet, sfx));
                host.dispatchFromUi(new GameCommand.OpenShipInfo());
                return true;
            }
            case 3 -> {
                audio.playSfx(mediaSet, "x");
                if (own || infoLevel > 5) {
                    ui.setColonyInfoMode(3);
                    return true;
                }
            }
            default -> {}
        }
        return false;
    }

    static void handleColonisationToolbar(
            DesktopScreenHost host, SessionProjection projection, DesktopUiState ui, ToolbarCommand command) {
        var mediaSet = host.session().admittedMediaSet().orElse(null);
        var audio = host.audioController();
        if (command == ToolbarCommand.OK_BUILD_IT) {
            if (projection.campaign() instanceof CampaignView.Active active
                    && active.resources().credits()
                            < active.economy().colonisationEditor().totalCost()) {
                audio.playSfx(mediaSet, "hiba");
                ui.triggerCreditsFlash();
                return;
            }
            CommandOutcome outcome = host.dispatchFromUi(new GameCommand.ConfirmColonisation());
            if (outcome.status() == CommandStatus.APPLIED) {
                audio.playSfx(mediaSet, "buildcol");
                ui.setSurfaceMode(DesktopUiState.SurfaceMode.BROWSE);
                ui.setSurfaceShowingMine(false);
            } else {
                audio.playSfx(mediaSet, "hiba");
                ui.triggerCreditsFlash();
            }
        } else if (command == ToolbarCommand.ABORT) {
            CommandOutcome outcome = host.dispatchFromUi(new GameCommand.CancelColonisation());
            if (outcome.status() == CommandStatus.APPLIED) {
                audio.playSfx(mediaSet, "abort");
                ui.setSurfaceMode(DesktopUiState.SurfaceMode.BROWSE);
                ui.setSurfaceShowingMine(false);
            }
        }
    }

    static void handleColonisationHotspot(
            DesktopScreenHost host, CampaignView.Active active, DesktopUiState ui, int hotspotId) {
        if (hotspotId < 4 || hotspotId > 9) {
            return;
        }
        int slotIndex = hotspotId - 3;
        ColonisationEditorView editor = active.economy().colonisationEditor();
        ColonisationEditorView.ColonisationSlotView target = null;
        for (ColonisationEditorView.ColonisationSlotView slot : editor.slots()) {
            if (slot.slotIndex() == slotIndex) {
                target = slot;
                break;
            }
        }
        if (target == null || !target.available()) {
            return;
        }
        var mediaSet = host.session().admittedMediaSet().orElse(null);
        var audio = host.audioController();
        if (!target.selected() && active.resources().credits() < editor.totalCost() + target.cost()) {
            audio.playSfx(mediaSet, "hiba");
            ui.triggerCreditsFlash();
            return;
        }
        CommandOutcome outcome = host.dispatchFromUi(new GameCommand.ToggleColonisationStarter(slotIndex));
        if (outcome.status() == CommandStatus.APPLIED) {
            audio.playSfx(mediaSet, "x");
        }
    }

    static void adjustColonyTax(DesktopScreenHost host, SessionProjection projection, int delta) {
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            return;
        }
        String bodyId = active.economy().selectedBodyId();
        var body = active.economy().body(bodyId).orElse(null);
        if (body == null || !body.ownedByPlayer()) {
            return;
        }
        int nextTax = Math.clamp(body.taxRate() + delta, 0, 7);
        if (nextTax != body.taxRate()) {
            host.dispatchFromUi(new GameCommand.SetColonyTax(bodyId, nextTax));
        }
    }

    static void centreRadarScroll(DesktopUiState ui, int sx, int sy, int mapW, int mapH) {
        var geom = SurfaceRadarGeometry.forMapSize(mapW, mapH);
        ui.setSurfaceScroll(geom.scrollXForClick(sx), geom.scrollYForClick(sy), mapW, mapH);
    }

    static int[] mapDimensions(DesktopScreenHost host, SessionProjection projection) {
        AdmittedMediaSet mediaSet = host.session().admittedMediaSet().orElse(null);
        if (mediaSet == null || !(projection.campaign() instanceof CampaignView.Active active)) {
            return new int[] {48, 48};
        }
        var desc = DesktopWorldTextCatalogue.describeBodySurface(
                host.session().catalogue(), active.economy().selectedBodyId());
        SurfaceMapAsset mapAsset = desc.mapAsset();
        if (mediaSet.findMember(mapAsset).isEmpty()) {
            return new int[] {48, 48};
        }
        PreparedSurfaceMap map = host.mediaRoles().readSurfaceMap(mediaSet, mapAsset);
        return new int[] {map.width(), map.height()};
    }

    static boolean isSurfaceMapMode(SessionProjection projection, DesktopUiState ui) {
        return projection.activeScreen() == NavigationScreen.COLONY_SURFACE
                && !ui.isSurfaceShowingMine()
                && (ui.surfaceMode() == DesktopUiState.SurfaceMode.BROWSE
                        || ui.surfaceMode() == DesktopUiState.SurfaceMode.BUILD
                        || ui.surfaceMode() == DesktopUiState.SurfaceMode.DEMOLISH);
    }

    static boolean isSelectedBodyBuildable(ColonyEconomyView eco) {
        return eco.body(eco.selectedBodyId())
                .map(b -> b.ownedByPlayer() && b.founded())
                .orElse(false);
    }

    static boolean canAffordMoreOf(DefinitionCatalogue catalogue, SessionProjection projection, String typeId) {
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            return false;
        }
        boolean withinFacilityLimit = projection.improvementSelections().isEnabled(Improvement.EXTENDED_BUILDINGS)
                || active.facilityCount() < FacilityManager.STANDARD_LIMIT;
        int cost = DesktopWorldTextCatalogue.describeFacility(catalogue, typeId).cost();
        return cost > 0 && active.resources().credits() >= cost && withinFacilityLimit;
    }

    static String placeFacilityRejectionSfx(String detail) {
        String lower = detail == null ? "" : detail.toLowerCase(Locale.ROOT);
        return lower.contains("building_limit_reached") ? "x" : "hiba";
    }

    static String mapPlaceFacilityRejection(DesktopUiState ui, String detail) {
        return mapPlaceFacilityRejection(ui, detail, ui.textCatalogue());
    }

    static String mapPlaceFacilityRejection(DesktopUiState ui, String detail, TextCatalogue textCatalogue) {
        String lower = detail == null ? "" : detail.toLowerCase(Locale.ROOT);
        if (lower.contains("no_builder_hired")) {
            return textCatalogue.get(TextKey.SURFACE_FLASH_HIRE_BUILDER);
        }
        if (lower.contains("insufficient_funds")) {
            ui.triggerCreditsFlash();
            return textCatalogue.get(TextKey.SURFACE_FLASH_NOT_ENOUGH_MONEY);
        }
        if (lower.contains("not_manually_buildable")) {
            return textCatalogue.get(TextKey.SURFACE_FLASH_CANT_BUILD_THIS);
        }
        if (lower.contains("prerequisite_not_met")) {
            return textCatalogue.get(TextKey.SURFACE_FLASH_REQ_UNMET);
        }
        if (lower.contains("building_limit_reached")) {
            return textCatalogue.get(TextKey.SURFACE_FLASH_BUILDING_LIMIT);
        }
        return textCatalogue.get(TextKey.SURFACE_FLASH_CANT_BUILD_HERE);
    }

    static String mapDeployDroidRejection(CommandOutcome outcome, TextCatalogue textCatalogue) {
        LocalisedText localised = outcome.localisedDetail();
        if (DesktopInputSupport.hasLocalisedKey(localised, TextKey.REJECT_DROID_NO_SLOT)) {
            return textCatalogue.get(TextKey.SURFACE_FLASH_NO_MINE_SLOT);
        }
        if (DesktopInputSupport.hasLocalisedKey(localised, TextKey.REJECT_DROID_NO_STOCK)) {
            return textCatalogue.get(TextKey.SURFACE_FLASH_NO_DROIDS);
        }
        if (DesktopInputSupport.hasLocalisedKey(localised, TextKey.REJECT_DROID_LIMIT)) {
            return textCatalogue.get(TextKey.SURFACE_FLASH_MAX_DROIDS);
        }
        return mapDeployDroidRejection(outcome.detail(), textCatalogue);
    }

    static String mapDeployDroidRejection(String detail) {
        return mapDeployDroidRejection(detail, TextCatalogueLoader.loadEnglish());
    }

    static String mapDeployDroidRejection(String detail, TextCatalogue textCatalogue) {
        String lower = detail == null ? "" : detail.toLowerCase(Locale.ROOT);
        if (lower.contains("no free mining slot") || lower.contains("capacity")) {
            return textCatalogue.get(TextKey.SURFACE_FLASH_NO_MINE_SLOT);
        }
        if (lower.contains("stock") || lower.contains("available")) {
            return textCatalogue.get(TextKey.SURFACE_FLASH_NO_DROIDS);
        }
        if (lower.contains("9") || lower.contains("maximum") || lower.contains("limit")) {
            return textCatalogue.get(TextKey.SURFACE_FLASH_MAX_DROIDS);
        }
        return textCatalogue.get(TextKey.SURFACE_FLASH_CANT_DEPLOY);
    }

    private static boolean handleSurfaceTerrainLeftClick(
            DesktopScreenHost host,
            SessionProjection projection,
            ColonyEconomyView eco,
            DesktopUiState ui,
            String bodyId,
            int col1Based,
            int row1Based,
            boolean shiftHeld) {
        var mediaSet = host.session().admittedMediaSet().orElse(null);
        var audio = host.audioController();
        switch (ui.surfaceMode()) {
            case BUILD -> {
                String typeId = DesktopWorldTextCatalogue.facilityTypeIdForKind(ui.selectedFacilityKind());
                CommandOutcome outcome = host.dispatchFromUi(
                        new GameCommand.PlaceFacility(typeId, bodyId, col1Based, row1Based, shiftHeld));
                if (outcome.status() == CommandStatus.APPLIED) {
                    audio.playSfx(mediaSet, "buildin");
                    boolean repeatOn = projection.improvementSelections().isEnabled(Improvement.REPEAT_PLACEMENT)
                            && shiftHeld
                            && canAffordMoreOf(host.session().catalogue(), outcome.projection(), typeId);
                    if (repeatOn) {
                        ui.setSurfaceMode(DesktopUiState.SurfaceMode.BUILD);
                    } else {
                        FacilityView newlyPlaced =
                                findNewestFacilityAt(outcome.projection(), bodyId, col1Based, row1Based);
                        if (newlyPlaced != null) {
                            ui.setInspectedFacilityId(newlyPlaced.facilityId());
                            ui.setSurfaceMode(DesktopUiState.SurfaceMode.INSPECT);
                            return true;
                        } else {
                            ui.setSurfaceMode(DesktopUiState.SurfaceMode.BROWSE);
                        }
                    }
                } else {
                    String detail = outcome.detail();
                    audio.playSfx(mediaSet, placeFacilityRejectionSfx(detail));
                    ui.triggerStatusMessage(mapPlaceFacilityRejection(ui, detail), 40);
                }
            }
            case DEMOLISH -> {
                var target = findFacilityAt(eco, bodyId, col1Based, row1Based);
                if (target != null) {
                    CommandOutcome outcome =
                            host.dispatchFromUi(new GameCommand.DemolishFacility(target.facilityId(), bodyId));
                    if (outcome.status() == CommandStatus.APPLIED) {
                        audio.playSfx(mediaSet, "destruct");
                    } else {
                        audio.playSfx(mediaSet, "x");
                        if (DesktopInputSupport.hasLocalisedKey(outcome.localisedDetail(), TextKey.REJECT_HIRE_CREDITS)
                                || outcome.detail().contains("INSUFFICIENT_FUNDS")) {
                            ui.triggerCreditsFlash();
                        }
                    }
                }
            }
            case BROWSE -> {
                boolean ownBody =
                        eco.body(bodyId).map(BodyEconomyView::ownedByPlayer).orElse(false);
                if (!ownBody) {
                    return false;
                }
                var target = findFacilityAt(eco, bodyId, col1Based, row1Based);
                if (target != null) {
                    ui.setSelectedFacilityKind(DesktopWorldTextCatalogue.facilityKindOrdinal(target.typeId()));
                    if (target.remainingWork() == 0
                            && ("mine".equals(target.typeId()) || "miner-station".equals(target.typeId()))) {
                        audio.playSfx(mediaSet, "mine");
                        ui.setSurfaceShowingMine(true);
                        return true;
                    } else {
                        audio.playSfx(mediaSet, "x");
                        ui.setInspectedFacilityId(target.facilityId());
                        ui.setSurfaceMode(DesktopUiState.SurfaceMode.INSPECT);
                        return true;
                    }
                }
            }
            default -> {}
        }
        return false;
    }

    private static FacilityView findFacilityAt(ColonyEconomyView eco, String bodyId, int col1Based, int row1Based) {
        for (var f : eco.facilities()) {
            if (!f.bodyId().equals(bodyId)
                    || f.column() == SurfaceTerrain.UNPLACED_COORD
                    || f.row() == SurfaceTerrain.UNPLACED_COORD) {
                continue;
            }
            var tiles = SurfaceBuildingTiles.forFacility(f.typeId());
            int w = tiles != null ? tiles.columns() : 2;
            int h = tiles != null ? tiles.rows() : 2;
            if (col1Based >= f.column()
                    && col1Based < f.column() + w
                    && row1Based >= f.row()
                    && row1Based < f.row() + h) {
                return f;
            }
        }
        return null;
    }

    private static FacilityView findNewestFacilityAt(
            SessionProjection projection, String bodyId, int col1Based, int row1Based) {
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            return null;
        }
        FacilityView found = null;
        for (var f : active.economy().facilities()) {
            if (f.bodyId().equals(bodyId) && f.column() == col1Based && f.row() == row1Based) {
                found = f;
            }
        }
        return found;
    }

    private static boolean stepBuildableFacilityKind(
            DefinitionCatalogue catalogue, CampaignView.Active active, String bodyId, DesktopUiState ui, int delta) {
        int start = ui.selectedFacilityKind();
        int candidate = start + delta;
        while (candidate >= 1 && candidate <= 25) {
            String typeId = DesktopWorldTextCatalogue.facilityTypeIdForKind(candidate);
            if (DesktopWorldTextCatalogue.isFacilitySelectableOnBody(catalogue, active, bodyId, typeId)) {
                ui.setSelectedFacilityKind(candidate);
                return candidate != start;
            }
            candidate += delta;
        }
        return false;
    }

    private static void tryEnterSurfaceBuildMode(
            DefinitionCatalogue catalogue,
            CampaignView.Active active,
            DesktopUiState ui,
            DesktopAudioController audio,
            AdmittedMediaSet mediaSet,
            String bodyId) {
        TextCatalogue textCatalogue = ui.textCatalogue();
        ColonyEconomyView eco = active.economy();
        String typeId = DesktopWorldTextCatalogue.facilityTypeIdForKind(ui.selectedFacilityKind());
        var facInfo = DesktopWorldTextCatalogue.describeFacility(catalogue, typeId);
        if (active.resources().credits() < facInfo.cost()) {
            audio.playSfx(mediaSet, "hiba");
            ui.triggerCreditsFlash();
            ui.triggerStatusMessage(textCatalogue.get(TextKey.SURFACE_FLASH_NOT_ENOUGH_MONEY), 40);
            return;
        }
        String builderId = eco.personnel().appointments().get(StaffRole.BUILDER);
        int builderExp = eco.personnel().experience().getOrDefault(StaffRole.BUILDER, 0);
        if (builderId == null || builderExp <= 0) {
            audio.playSfx(mediaSet, "hiba");
            ui.showLocalModal("surface:build:nobuilder", List.of(textCatalogue.get(TextKey.SURFACE_BUILD_NO_BUILDER)));
            return;
        }
        if ("command-centre".equals(typeId)) {
            audio.playSfx(mediaSet, "hiba");
            ui.showLocalModal("surface:build:twocc", List.of(textCatalogue.get(TextKey.SURFACE_BUILD_TWO_CC)));
            return;
        }
        if ("miner-station".equals(typeId)) {
            audio.playSfx(mediaSet, "hiba");
            ui.showLocalModal("surface:build:colony", List.of(textCatalogue.get(TextKey.SURFACE_BUILD_ALREADY_COLONY)));
            return;
        }
        var guardInfo = DesktopWorldTextCatalogue.describeBuildGuardInfo(catalogue, typeId);
        if (guardInfo.requiredFacilityIds().contains("builder-plant")
                && !hasFinishedPoweredFacility(eco, bodyId, "builder-plant")) {
            audio.playSfx(mediaSet, "hiba");
            ui.showLocalModal(
                    "surface:build:needbuilderplant",
                    List.of(textCatalogue.get(TextKey.SURFACE_BUILD_NEED_BUILDER_PLANT)));
            return;
        }
        if (guardInfo.requiredFacilityIds().contains("vehicle-plant")
                && !hasFinishedPoweredFacility(eco, bodyId, "vehicle-plant")) {
            audio.playSfx(mediaSet, "hiba");
            ui.showLocalModal(
                    "surface:build:needvehicleplant",
                    List.of(textCatalogue.get(TextKey.SURFACE_BUILD_NEED_VEHICLE_PLANT)));
            return;
        }
        for (String reqFacilityId : guardInfo.requiredFacilityIds()) {
            if (!hasFinishedPoweredFacility(eco, bodyId, reqFacilityId)) {
                audio.playSfx(mediaSet, "hiba");
                ui.showLocalModal(
                        "surface:build:req:" + reqFacilityId,
                        List.of(textCatalogue.get(TextKey.SURFACE_BUILD_REQ_UNMET)));
                return;
            }
        }
        int builderRank = findCandidateGrade(eco.personnel(), builderId);
        if (builderRank < guardInfo.requiredBuilderRank()) {
            String builderName = DesktopDialogueTextCatalogue.candidateDisplayName(builderId, textCatalogue);
            audio.playSfx(mediaSet, "hiba");
            ui.showLocalModal(
                    "surface:build:rank",
                    textCatalogue.formatLines(TextKey.SURFACE_BUILD_RANK_TOO_LOW, Map.of("advisor", builderName)));
            return;
        }
        if (!DesktopWorldTextCatalogue.isFacilitySelectableOnBody(catalogue, active, bodyId, typeId)) {
            audio.playSfx(mediaSet, "hiba");
            ui.showLocalModal("surface:build:locked", List.of(textCatalogue.get(TextKey.SURFACE_BUILD_LOCKED)));
            return;
        }
        audio.playSfx(mediaSet, "build");
        ui.setSurfaceMode(DesktopUiState.SurfaceMode.BUILD);
    }

    private static boolean hasFinishedPoweredFacility(ColonyEconomyView eco, String bodyId, String reqFacilityId) {
        return eco.facilities().stream()
                .anyMatch(f -> f.bodyId().equals(bodyId)
                        && f.typeId().equals(reqFacilityId)
                        && f.remainingWork() == 0
                        && f.powered());
    }

    private static int findCandidateGrade(PersonnelView personnel, String candidateId) {
        for (var candidate : personnel.candidates()) {
            if (candidate.id().equals(candidateId)) {
                return candidate.grade();
            }
        }
        return 0;
    }
}
