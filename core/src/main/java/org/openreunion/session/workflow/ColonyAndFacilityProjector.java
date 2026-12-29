package org.openreunion.session.workflow;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.collections.UnmodifiableEnumSet;
import org.openreunion.colonies.ColonyCivilSimulator;
import org.openreunion.colonies.ColonyState;
import org.openreunion.colonies.ColonyStatusReport;
import org.openreunion.colonies.ReconnaissanceState;
import org.openreunion.colonies.ReconnaissanceState.BodyReconRecord;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.StandardCampaignKeys.Bodies;
import org.openreunion.definitions.StandardCampaignKeys.Factions;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.OrderedEntityRegistry;
import org.openreunion.facilities.ColonySetupTask;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.facilities.FacilityManager;
import org.openreunion.forces.BodyCapacityResolver;
import org.openreunion.forces.Forces;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.OreKind;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.model.StaffRole;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.CampaignSnapshot.BodyKnowledge;
import org.openreunion.personnel.PersonnelState;
import org.openreunion.politics.Politics;
import org.openreunion.session.projection.BodyEconomyView;
import org.openreunion.session.projection.BodyEconomyView.EpisodeView;
import org.openreunion.session.projection.CampaignResources;
import org.openreunion.session.projection.ColonisationEditorView;
import org.openreunion.session.projection.ColonisationEditorView.ColonisationSlotView;
import org.openreunion.session.projection.FacilityView;
import org.openreunion.session.projection.ReconSummaryView;
import org.openreunion.session.projection.StarterTaskView;
import org.openreunion.stores.OreStock;
import org.openreunion.stores.StorageAlertState;
import org.openreunion.stores.Stores;
import org.openreunion.technology.TechnologyIdeas;

/** Pure read-only projector for bodies, facilities, starter tasks, colonisation editor, and reconnaissance state. */
final class ColonyAndFacilityProjector {
    private static final String FACILITY_PREFIX = "facility#";
    private static final UnitClass[] UNIT_CLASSES = UnitClass.values();

    private ColonyAndFacilityProjector() {}

    record ProjectedBodies(
            List<BodyEconomyView> bodies,
            LinkedHashSet<BodyRef> orderedBodies,
            LinkedHashSet<BodyRef.Planet> zoomedVisibleBasePlanets,
            Map<BodyRef, String> bodyKeysByRef) {}

    static ProjectedBodies projectBodies(
            int productionRate,
            DefinitionCatalogue catalogue,
            List<BodyKnowledge> knownBodies,
            Politics politics,
            Map<BodyRef, ColonyState> colonies,
            FacilityManager facilities,
            Forces forces,
            Stores stores,
            Map<BodyRef, Integer> bodyDroids,
            Map<BodyRef, Integer> bodySpyShips,
            Map<BodyRef, Integer> bodySolarSats,
            boolean stationExpansionEnabled,
            ReconnaissanceState reconnaissance) {
        var orderedBodies = new LinkedHashSet<BodyRef>();
        var knownInfoByBody = reconnaissance == null ? new LinkedHashMap<BodyRef, Integer>(knownBodies.size()) : null;
        for (BodyKnowledge kb : knownBodies) {
            orderedBodies.add(kb.body());
            if (knownInfoByBody != null) {
                knownInfoByBody.put(kb.body(), kb.infoLevel());
            }
        }
        // Only reveal player-owned or known bodies; never expose undiscovered foreign colonies.
        for (BodyRef body : colonies.keySet()) {
            if (politics.isOwnedByPlayer(body)) {
                orderedBodies.add(body);
            }
        }

        Set<BodyRef> alliedForceBodies = collectAlliedForceBodies(forces, politics);
        var zoomedVisibleBasePlanets = new LinkedHashSet<BodyRef.Planet>();
        var bodyKeysByRef = HashMap.<BodyRef, String>newHashMap(orderedBodies.size());
        var bodyViews = new ArrayList<BodyEconomyView>(orderedBodies.size());
        Objects.requireNonNull(catalogue, "catalogue");
        boolean hasCatalogueBody = !catalogue.bodies().isEmpty();
        for (BodyRef body : orderedBodies) {
            ColonyState colony = colonies.get(body);
            Politics.Owner rawOwner = politics.ownerOf(body).orElse(null);
            boolean owned = rawOwner instanceof Politics.Player;
            FactionId foreignFaction = rawOwner instanceof Politics.Foreign(var fid) ? fid : null;
            BodyReconRecord reconRecord = reconnaissance != null ? reconnaissance.body(body) : null;
            int infoLevel = reconRecord != null ? reconRecord.infoLevel() : knownInfoByBody.getOrDefault(body, 0);
            ColonyStatusReport report = (colony != null && hasCatalogueBody)
                    ? ColonyCivilSimulator.inspectStatus(body, catalogue, facilities, colony)
                    : fallbackStatus(body, colony);

            int droidsOnBody = bodyDroids.getOrDefault(body, 0);
            int spyShipsOnBody = bodySpyShips.getOrDefault(body, 0);
            boolean pendingFounding = owned && colony != null && colony.foundingPending();
            long storageCap = hasCatalogueBody
                    ? BodyCapacityResolver.resolveCapacityTonnes(
                            body,
                            forces,
                            owned,
                            report.founded(),
                            pendingFounding,
                            droidsOnBody,
                            stationExpansionEnabled)
                    : 0L;
            StorageAlertState.Entry alertEntry =
                    owned ? stores.alerts().entries().get(body) : null;
            boolean alertArmed = alertEntry == null || alertEntry.armed();
            Set<OreKind> fullOres =
                    alertEntry == null ? UnmodifiableEnumSet.empty(OreKind.class) : alertEntry.fullOres();

            OreStock oreStock = owned ? stores.oresOn(body) : OreStock.ZERO;
            var bodyRes = new CampaignResources(
                    0L,
                    oreStock.detoxin(),
                    oreStock.energon(),
                    oreStock.kremir(),
                    oreStock.lepitium(),
                    oreStock.raenium(),
                    oreStock.texon(),
                    productionRate);

            int solarCount = owned
                    ? (facilities.countFinished(body, CampaignState.SOLAR_PLANT_FACILITY, true)
                            + bodySolarSats.getOrDefault(body, 0))
                    : 0;
            List<EpisodeView> episodeViews = owned && !report.activeEpisodes().isEmpty()
                    ? report.activeEpisodes().stream()
                            .map(ep -> new EpisodeView(ep.condition(), ep.highestReportedTier(), ep.clearStreak()))
                            .toList()
                    : List.of();

            boolean cockpitRestrictedArea =
                    Bodies.JADE.equals(body) && !owned && !Factions.JAANOSIAN.equals(foreignFaction);
            int foreignOrdinal =
                    foreignFaction != null ? FactionPresentationCatalogue.ordinalOf(catalogue, foreignFaction) : 0;
            Politics.Faction foreignMeta =
                    foreignFaction != null ? politics.faction(foreignFaction).orElse(null) : null;
            FactionRelation foreignRelation =
                    foreignMeta != null ? foreignMeta.relation() : FactionRelation.UNCONTACTED;
            int visibleOwnerOrdinal = resolveVisibleOwnerOrdinal(owned, foreignFaction, infoLevel, foreignOrdinal);
            LocalisedText visibleOwnerDisplayName = resolveVisibleOwnerDisplayName(owned, foreignFaction, infoLevel);
            boolean alienColonyVisible = foreignFaction != null && report.founded() && infoLevel > 30;
            boolean alienMinerStationVisible =
                    foreignFaction != null && !report.founded() && droidsOnBody > 0 && infoLevel > 40;
            boolean hasAlienSurfaceOverlay = foreignFaction != null;
            int starMapOwnerFlag = resolveStarMapOwnerFlag(owned, foreignFaction, infoLevel, foreignOrdinal);
            boolean hasZoomedVisibleBase = (owned && (report.founded() || droidsOnBody > 0))
                    || (foreignFaction != null && report.founded() && foreignRelation.isAllied())
                    || spyShipsOnBody > 0;
            if (hasZoomedVisibleBase) {
                zoomedVisibleBasePlanets.add(parentPlanetOf(body));
            }
            Map<UnitClass, Integer> visibleAlienGarrison =
                    projectVisibleAlienGarrison(body, foreignMeta, foreignFaction, infoLevel, spyShipsOnBody, forces);
            SatelliteState satellite = reconRecord != null ? reconRecord.satellite() : SatelliteState.NONE;
            boolean hasZoomedAlliedForce = alliedForceBodies.contains(body);

            boolean exposedFounded = owned ? report.founded() : (infoLevel > 30 && report.founded());
            boolean exposeForeignStats = owned || infoLevel >= 40;
            String bodyKey = body.taggedKey();
            bodyKeysByRef.put(body, bodyKey);
            bodyViews.add(new BodyEconomyView(
                    bodyKey,
                    owned,
                    exposedFounded,
                    owned && colony != null ? colony.foundingHoursRemaining() : 0,
                    exposeForeignStats ? report.population() : 0,
                    owned ? report.growthRemainder() : 0,
                    owned ? report.hospitalRemainder() : 0,
                    exposeForeignStats ? report.development() : 0,
                    owned ? report.taxRate() : 0,
                    owned ? report.morale() : 0.0,
                    owned ? report.targetMorale() : 0,
                    owned ? report.housingCapacity() : 0,
                    owned ? report.foodCapacity() : 0,
                    owned ? report.hospitalCapacity() : 0,
                    owned && report.foodShortage(),
                    owned && report.housingShortage(),
                    owned && report.hospitalPressure(),
                    owned && report.medicineShortage(),
                    owned && report.stadiumShortage(),
                    owned && report.universityShortage(),
                    owned && report.diseaseActive(),
                    owned && colony != null ? colony.hazard() : ColonyHazardState.NONE,
                    owned ? report.lowMoraleHours() : 0,
                    episodeViews,
                    owned ? facilities.constructionPower(body) : 0,
                    solarCount,
                    owned ? droidsOnBody : 0,
                    bodyRes,
                    storageCap,
                    alertArmed,
                    fullOres,
                    cockpitRestrictedArea,
                    visibleOwnerOrdinal,
                    visibleOwnerDisplayName,
                    alienColonyVisible,
                    alienMinerStationVisible,
                    hasAlienSurfaceOverlay,
                    starMapOwnerFlag,
                    hasZoomedVisibleBase,
                    visibleAlienGarrison,
                    satellite,
                    spyShipsOnBody,
                    hasZoomedAlliedForce,
                    owned && colony != null && colony.foundingPending()));
        }
        return new ProjectedBodies(bodyViews, orderedBodies, zoomedVisibleBasePlanets, bodyKeysByRef);
    }

    static List<FacilityView> projectFacilities(FacilityManager facilities) {
        var result = new ArrayList<FacilityView>(facilities.count());
        for (var entry : facilities.entries()) {
            FacilityInstallation f = entry.value();
            result.add(new FacilityView(
                    FACILITY_PREFIX + entry.id().sequenceDecimal(),
                    f.type().value(),
                    f.site().body().taggedKey(),
                    f.site().column(),
                    f.site().row(),
                    f.work().remaining(),
                    f.work().output(),
                    f.operation().powered(),
                    f.operation().workers(),
                    f.operation().energy(),
                    f.operation().working()));
        }
        return result;
    }

    static List<StarterTaskView> projectStarterTasks(FacilityManager facilities) {
        var starterTaskViews =
                new ArrayList<StarterTaskView>(facilities.starterTasks().size());
        for (ColonySetupTask task : facilities.starterTasks()) {
            starterTaskViews.add(new StarterTaskView(task.body().taggedKey(), task.active(), task.timers()));
        }
        return starterTaskViews;
    }

    static ColonisationEditorView projectColonisationEditor(
            boolean open,
            BodyRef body,
            boolean[] selectedSlots,
            long totalCost,
            DefinitionCatalogue catalogue,
            TechnologyIdeas technology,
            PersonnelState personnel) {
        Objects.requireNonNull(catalogue, "catalogue");
        if (!open || body == null || technology == null || personnel == null) {
            return ColonisationEditorView.closed();
        }
        List<FacilityManager.StarterSlotSpec> specs = FacilityManager.starterSlotSpecs(
                catalogue,
                body,
                id -> technology.inventionOrder().contains(id) && technology.knowledge(id) == ResearchKnowledge.DONE,
                personnel.experience(StaffRole.BUILDER));
        var slots = new ArrayList<ColonisationSlotView>(specs.size());
        for (FacilityManager.StarterSlotSpec spec : specs) {
            boolean selected = selectedSlots != null && selectedSlots[spec.slotIndex() - 1];
            slots.add(new ColonisationSlotView(
                    spec.slotIndex(), spec.facilityTypeId().value(), spec.cost(), spec.available(), selected));
        }
        return new ColonisationEditorView(true, body.taggedKey(), totalCost, slots);
    }

    static ReconSummaryView projectReconSummary(
            LinkedHashSet<BodyRef> orderedBodies,
            ReconnaissanceState reconnaissance,
            boolean satelliteTheftDone,
            int satelliteTheftTimer) {
        if (reconnaissance == null) {
            return new ReconSummaryView(satelliteTheftDone, satelliteTheftTimer, Map.of(), Map.of());
        }
        var satellites = new LinkedHashMap<String, SatelliteState>();
        var remainders = new LinkedHashMap<String, Integer>();
        for (BodyRef body : orderedBodies) {
            BodyReconRecord record = reconnaissance.body(body);
            String key = body.taggedKey();
            satellites.put(key, record.satellite());
            remainders.put(key, record.infoRemainder());
        }
        return new ReconSummaryView(satelliteTheftDone, satelliteTheftTimer, satellites, remainders);
    }

    static BodyRef.Planet parentPlanetOf(BodyRef body) {
        return switch (body) {
            case BodyRef.Planet planet -> planet;
            case BodyRef.Moon moon -> new BodyRef.Planet(moon.system(), moon.planetOrdinal());
        };
    }

    private static int resolveVisibleOwnerOrdinal(
            boolean owned, FactionId foreignFaction, int infoLevel, int foreignOrdinal) {
        if (owned) {
            return 1;
        }
        if (foreignFaction == null || infoLevel < 30) {
            return 0;
        }
        if (infoLevel < 40) {
            return 13;
        }
        return foreignOrdinal;
    }

    private static LocalisedText resolveVisibleOwnerDisplayName(
            boolean owned, FactionId foreignFaction, int infoLevel) {
        if (owned) {
            return LocalisedText.of(TextKey.FACTION_PLAYER_LABEL);
        }
        if (foreignFaction != null && infoLevel >= 40) {
            return LocalisedText.of(FactionPresentationCatalogue.pluralNameKey(foreignFaction));
        }
        return LocalisedText.NONE;
    }

    private static int resolveStarMapOwnerFlag(
            boolean owned, FactionId foreignFaction, int infoLevel, int foreignOrdinal) {
        if (owned) {
            return 2;
        }
        if (foreignFaction == null || infoLevel <= 29) {
            return 0;
        }
        if (infoLevel > 39) {
            return foreignOrdinal + 1;
        }
        return 1;
    }

    private static Map<UnitClass, Integer> projectVisibleAlienGarrison(
            BodyRef body,
            Politics.Faction foreignMeta,
            FactionId foreignFaction,
            int infoLevel,
            int spyShipsOnBody,
            Forces forces) {
        if (foreignFaction == null || foreignMeta == null || infoLevel < 40 || forces == null) {
            return UnmodifiableEnumMap.empty(UnitClass.class);
        }
        boolean revealed =
                spyShipsOnBody > 0 || foreignMeta.intelligenceReportLevel() == IntelligenceReportLevel.MILITARY;
        if (!revealed) {
            return UnmodifiableEnumMap.empty(UnitClass.class);
        }
        var garrisonOpt = forces.garrisonAt(body);
        if (garrisonOpt.isEmpty()) {
            return UnmodifiableEnumMap.empty(UnitClass.class);
        }
        var counts = garrisonOpt.get().units().counts();
        var visible = UnmodifiableEnumMap.<UnitClass, Integer>builder(UnitClass.class);
        for (UnitClass unitClass : UNIT_CLASSES) {
            if (foreignMeta.capabilities().contains(unitClass)) {
                visible.put(unitClass, counts.getOrDefault(unitClass, 0));
            }
        }
        return visible.build();
    }

    private static Set<BodyRef> collectAlliedForceBodies(Forces forces, Politics politics) {
        if (forces == null || politics == null || forces.foreignForces().isEmpty()) {
            return Set.of();
        }
        Set<String> alliedScopes = null;
        for (Politics.Faction faction : politics.factions()) {
            if (faction.relation().isAllied()) {
                if (alliedScopes == null) {
                    alliedScopes = new HashSet<>();
                }
                alliedScopes.add(faction.id().value());
            }
        }
        if (alliedScopes == null) {
            return Set.of();
        }
        Set<BodyRef> bodies = null;
        for (OrderedEntityRegistry.Entry<Forces.ForeignForce> entry : forces.foreignForces()) {
            Forces.ForeignForce ff = entry.value();
            if (ff.activity() == ForeignForceActivity.STATIONED
                    && ff.location().isPresent()
                    && alliedScopes.contains(entry.id().ownerScope())) {
                if (bodies == null) {
                    bodies = new HashSet<>();
                }
                bodies.add(ff.location().get());
            }
        }
        return bodies != null ? bodies : Set.of();
    }

    private static ColonyStatusReport fallbackStatus(BodyRef body, ColonyState colony) {
        if (colony == null || !colony.founded()) {
            return new ColonyStatusReport(
                    body, false, 0, 0, 0, 0, 0, 0.0, 0, 0, 0, 0, false, false, false, false, false, false, false, 0,
                    List.of());
        }
        return new ColonyStatusReport(
                body,
                true,
                colony.population(),
                colony.growthRemainder(),
                colony.hospitalRemainder(),
                colony.development(),
                colony.taxRate(),
                colony.morale(),
                (ColonyState.MAX_TAX_RATE - colony.taxRate()) * 10,
                0,
                0,
                0,
                colony.isDiseaseActive(),
                false,
                false,
                false,
                false,
                false,
                false,
                colony.lowMoraleHours(),
                List.copyOf(colony.episodes().values()));
    }
}
