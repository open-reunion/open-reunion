package org.openreunion.headless;

import static org.openreunion.headless.HeadlessProjectionSupport.echo;
import static org.openreunion.headless.HeadlessProjectionSupport.toSatelliteDto;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.openreunion.headless.HeadlessProjectionSupport.SatelliteStateDto;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.MainComputerMode;
import org.openreunion.model.OreKind;
import org.openreunion.model.UnitClass;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.BodyEconomyView.EpisodeView;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.ColonisationEditorView;
import org.openreunion.session.projection.ColonisationEditorView.ColonisationSlotView;
import org.openreunion.session.projection.FacilityView;
import org.openreunion.session.projection.MainComputerView;
import org.openreunion.session.projection.ManufacturingView;
import org.openreunion.session.projection.ManufacturingView.ActiveManufacturingEditorView;
import org.openreunion.session.projection.ManufacturingView.ManufacturingEntryView;
import org.openreunion.session.projection.MessageLogEntryView;
import org.openreunion.session.projection.ReconSummaryView;
import org.openreunion.session.projection.ResearchView;

/** Serialises bodies, facilities, research, manufacturing, recon, colonisation editor, Main Computer, and messages. */
final class HeadlessColonyEconomySerialiser {
    private HeadlessColonyEconomySerialiser() {}

    static EpisodeDto toEpisodeDto(EpisodeView episode) {
        return new EpisodeDto(episode.condition().name(), episode.tier(), episode.clearStreak());
    }

    static ColonyHazardDto toHazardDto(ColonyHazardState hazard) {
        return switch (hazard) {
            case ColonyHazardState.None _ -> new ColonyHazardDto("none", null);
            case ColonyHazardState.ActiveDisease(int daysRemaining) ->
                new ColonyHazardDto("active-disease", daysRemaining);
            case ColonyHazardState.MeteorCapable _ -> new ColonyHazardDto("meteor-capable", null);
        };
    }

    static BodyEconomyDto toBodyEconomyDto(BodyEconomyView b) {
        return new BodyEconomyDto(
                b.bodyId(),
                b.ownedByPlayer(),
                b.founded(),
                b.foundingPending(),
                b.foundingHoursRemaining(),
                b.population(),
                b.growthRemainder(),
                b.hospitalRemainder(),
                b.development(),
                b.taxRate(),
                Double.doubleToRawLongBits(b.morale()),
                String.format(Locale.ROOT, "%.2f", b.morale()),
                b.moraleTarget(),
                b.livingCapacity(),
                b.foodCapacity(),
                b.hospitalCapacity(),
                b.foodShortage(),
                b.housingShortage(),
                b.hospitalShortage(),
                b.medicineShortage(),
                b.stadiumShortage(),
                b.universityShortage(),
                b.diseaseActive(),
                toHazardDto(b.hazard()),
                b.lowMoraleHours(),
                b.episodes().stream()
                        .map(HeadlessColonyEconomySerialiser::toEpisodeDto)
                        .toList(),
                b.constructionPower(),
                b.solarSatellites(),
                b.deployedDroids(),
                b.ores(),
                b.storageCapacityPerOre(),
                b.storageAlertArmed(),
                b.storageFullOres(),
                b.cockpitRestrictedArea(),
                b.visibleOwnerOrdinal(),
                echo(b.visibleOwnerDisplayName()),
                b.alienColonyVisible(),
                b.alienMinerStationVisible(),
                b.hasAlienSurfaceOverlay(),
                b.starMapOwnerFlag(),
                b.hasZoomedVisibleBase(),
                b.visibleAlienGarrison(),
                toSatelliteDto(b.satellite()),
                b.spyShips(),
                b.hasZoomedAlliedForce());
    }

    static List<FacilitySummaryDto> toFacilityDtos(List<FacilityView> facilities) {
        return facilities.stream()
                .map(f -> new FacilitySummaryDto(
                        f.facilityId(),
                        f.typeId(),
                        f.bodyId(),
                        f.column(),
                        f.row(),
                        f.remainingWork(),
                        f.output(),
                        f.powered(),
                        f.workers(),
                        f.energy(),
                        f.working()))
                .toList();
    }

    static ResearchDto toResearchDto(ResearchView research) {
        var projects = research.projects().stream()
                .map(p -> new ResearchProjectDto(
                        p.inventionId(),
                        p.knowledge().name(),
                        p.remainingWork(),
                        p.completedPercent(),
                        p.skillShortfall()))
                .toList();
        return new ResearchDto(
                research.activeInventionId(),
                research.developerAwayTimer(),
                research.developerAvailable(),
                research.developerHiredWithExperience(),
                research.deviceRevealed(),
                research.commandRoomHologramCue(),
                research.commandRoomHologramVecOrdinal(),
                projects);
    }

    static ManufacturingDto toManufacturingDto(ManufacturingView manufacturing) {
        ManufacturingEditorDto editorDto = manufacturing.editor() instanceof ActiveManufacturingEditorView.Open open
                ? new ManufacturingEditorDto(
                        open.recipeId(),
                        open.minQuantity(),
                        open.maxQuantity(),
                        open.stagedQuantity(),
                        open.existingQueue(),
                        open.unitPrice(),
                        open.netCreditDelta(),
                        open.creditsExceededOnLastAdjust())
                : null;
        return new ManufacturingDto(manufacturing.productionRate(), manufacturing.entries(), editorDto);
    }

    static ReconSummaryDto toReconSummaryDto(ReconSummaryView recon) {
        var bodySatellites = new LinkedHashMap<String, SatelliteStateDto>(
                recon.bodySatellites().size());
        recon.bodySatellites().forEach((body, sat) -> bodySatellites.put(body, toSatelliteDto(sat)));
        return new ReconSummaryDto(
                recon.satelliteTheftDone(), recon.satelliteTheftTimer(), bodySatellites, recon.bodyInfoRemainders());
    }

    static ColonisationEditorDto toColonisationEditorDto(ColonisationEditorView editor) {
        return editor.open() ? new ColonisationEditorDto(editor.bodyId(), editor.totalCost(), editor.slots()) : null;
    }

    static MainComputerDto toMainComputerDto(MainComputerView view) {
        var rows = view.rows().stream()
                .map(r -> new MainComputerRowDto(
                        r.kind().name(), echo(r.prefix()), r.bodyId(), echo(r.bodyName()), r.moon()))
                .toList();
        return new MainComputerDto(view.mode(), rows);
    }

    static List<MessageLogEntryDto> toMessageDtos(List<MessageLogEntryView> messages) {
        return messages.stream()
                .map(m -> new MessageLogEntryDto(
                        m.year(),
                        m.month(),
                        m.day(),
                        m.hour(),
                        m.kind(),
                        m.bodyId(),
                        m.subjectId(),
                        echo(m.detail()),
                        m.messageLine()))
                .toList();
    }

    record MessageLogEntryDto(
            int year,
            int month,
            int day,
            int hour,
            String kind,
            String bodyId,
            String subjectId,
            String detail,
            int messageLine) {}

    record MainComputerRowDto(String kind, String prefix, String bodyId, String bodyName, boolean moon) {}

    record MainComputerDto(MainComputerMode mode, List<MainComputerRowDto> rows) {}

    record ColonisationEditorDto(String bodyId, long totalCost, List<ColonisationSlotView> slots) {}

    record ResearchProjectDto(
            String inventionId, String knowledge, int remainingWork, int completedPercent, int skillShortfall) {}

    record ResearchDto(
            String activeInventionId,
            int developerAwayTimer,
            boolean developerAvailable,
            boolean developerHiredWithExperience,
            boolean deviceRevealed,
            int commandRoomHologramCue,
            int commandRoomHologramVecOrdinal,
            List<ResearchProjectDto> projects) {}

    record ManufacturingDto(int productionRate, List<ManufacturingEntryView> entries, ManufacturingEditorDto editor) {}

    record ManufacturingEditorDto(
            String recipeId,
            int minQuantity,
            int maxQuantity,
            int stagedQuantity,
            int existingQueue,
            long unitPrice,
            long netCreditDelta,
            boolean creditsExceededOnLastAdjust) {}

    record FacilitySummaryDto(
            String facilityId,
            String typeId,
            String bodyId,
            int column,
            int row,
            int remainingWork,
            int output,
            boolean powered,
            int workers,
            int energy,
            int working) {}

    record BodyEconomyDto(
            String bodyId,
            boolean ownedByPlayer,
            boolean founded,
            boolean foundingPending,
            int foundingHoursRemaining,
            int population,
            int growthRemainder,
            int hospitalRemainder,
            int development,
            int taxRate,
            long moraleBits,
            String moraleDisplay,
            int moraleTarget,
            int livingCapacity,
            int foodCapacity,
            int hospitalCapacity,
            boolean foodShortage,
            boolean housingShortage,
            boolean hospitalShortage,
            boolean medicineShortage,
            boolean stadiumShortage,
            boolean universityShortage,
            boolean diseaseActive,
            ColonyHazardDto hazard,
            int lowMoraleHours,
            List<EpisodeDto> episodes,
            int constructionPower,
            int solarSatellites,
            int deployedDroids,
            CampaignResources ores,
            long storageCapacityPerOre,
            boolean storageAlertArmed,
            Set<OreKind> storageFullOres,
            boolean cockpitRestrictedArea,
            int visibleOwnerOrdinal,
            String visibleOwnerDisplayName,
            boolean alienColonyVisible,
            boolean alienMinerStationVisible,
            boolean hasAlienSurfaceOverlay,
            int starMapOwnerFlag,
            boolean hasZoomedVisibleBase,
            Map<UnitClass, Integer> visibleAlienGarrison,
            SatelliteStateDto satellite,
            int spyShips,
            boolean hasZoomedAlliedForce) {}

    record ColonyHazardDto(String kind, Integer daysRemaining) {}

    record ReconSummaryDto(
            boolean satelliteTheftDone,
            int satelliteTheftTimer,
            Map<String, SatelliteStateDto> bodySatellites,
            Map<String, Integer> bodyInfoRemainders) {}

    record EpisodeDto(String condition, int tier, int clearStreak) {}
}
