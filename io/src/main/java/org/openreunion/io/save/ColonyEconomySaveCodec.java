package org.openreunion.io.save;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.openreunion.collections.UnmodifiableEnumSet;
import org.openreunion.colonies.CivilNoticeEpisode;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.StandardCampaignKeys.Facilities;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityId;
import org.openreunion.facilities.ColonySetupTask;
import org.openreunion.facilities.ColonyStarterCatalogue;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.facilities.FacilityManager;
import org.openreunion.facilities.SurfaceTerrain;
import org.openreunion.io.json.Binary64Hex;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.ParsedJsonObject;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.io.save.SaveCodecSupport.HomeOresDto;
import org.openreunion.model.CivilCondition;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.OreKind;
import org.openreunion.model.SatelliteState;
import org.openreunion.persistence.CampaignSnapshot.FacilityEntry;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.OpeningRecords.CandidateMemory;
import org.openreunion.persistence.OpeningRecords.Colony;
import org.openreunion.persistence.OpeningRecords.Deployment;
import org.openreunion.persistence.RetainedEconomyState.ColonyDetail;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.stores.OreStock;
import org.openreunion.stores.StorageAlertState;

/** Codec for colonies, facilities, deployments, starter tasks, stores, manufacturing, and treasury state. */
final class ColonyEconomySaveCodec {
    static final int MAX_FACILITY_INSTANCES = JsonBudget.NATIVE_SAVE.maxContainerEntries();
    private static final int STANDARD_FACILITY_LIMIT = FacilityManager.STANDARD_LIMIT;
    private static final Set<FacilityTypeId> UNPLACED_FACILITY_TYPES = Set.of(
            Facilities.MINER_STATION,
            Facilities.COMMAND_CENTRE,
            Facilities.NUCLEAR_GENERATOR,
            Facilities.WINDTRAP,
            Facilities.BUILDER_PLANT,
            Facilities.MINE,
            Facilities.RADAR,
            Facilities.HOUSING);

    private ColonyEconomySaveCodec() {}

    record ParsedColonies(List<Colony> seedColonies, List<ColonyDetail> colonyDetails) {}

    static List<Colony> parseSeedColonies(
            List<ParsedJsonObject> rawColonies, List<SeedColonyDto> colonies, DefinitionCatalogue catalogue) {
        SaveCodecSupport.required(colonies, "colonies");
        var parsedColonies = new ArrayList<Colony>(colonies.size());
        for (int i = 0; i < colonies.size(); i++) {
            SeedColonyDto row = SaveCodecSupport.required(colonies.get(i), "colony seed");
            BodyRef bodyRef = SaveCodecSupport.required(row.body(), "colony body");
            catalogue.bodyByRef(bodyRef);
            ColonyHazardState hazard = parseHazard(rawColonies.get(i).requireObject("hazard"));
            parsedColonies.add(new Colony(
                    bodyRef.taggedKey(),
                    row.founded(),
                    row.population(),
                    row.development(),
                    row.tax(),
                    row.morale(),
                    hazard,
                    row.foundingDays()));
        }
        return parsedColonies;
    }

    static void validateSeedColonies(List<Colony> parsedColonies, DefinitionCatalogue catalogue) {
        var bodies = new HashSet<BodyRef>();
        for (var row : parsedColonies) {
            if (!bodies.add(SaveCodecSupport.body(catalogue, row.body()))
                    || row.founded() == null
                    || row.population() == null
                    || row.population() < 0
                    || (row.founded() && row.population() <= 0)
                    || row.development() == null
                    || row.tax() == null
                    || row.hazard() == null
                    || row.foundingDays() == null) {
                throw new StrictJsonException("Invalid colony seed facts");
            }
            decodeMorale(SaveCodecSupport.required(row.morale(), "colony morale"));
        }
    }

    static ParsedColonies parseSavedColonies(
            List<ParsedJsonObject> rawColonies, List<SavedColonyDto> colonyDtos, DefinitionCatalogue catalogue) {
        var seedColonies = new ArrayList<Colony>(colonyDtos.size());
        var colonyDetails = new ArrayList<ColonyDetail>();
        var seenBodies = new HashSet<BodyRef>();
        for (int i = 0; i < colonyDtos.size(); i++) {
            SavedColonyDto row = colonyDtos.get(i);
            SaveCodecSupport.required(row, "colony entry");
            BodyRef body = SaveCodecSupport.required(row.body(), "colony body");
            catalogue.bodyByRef(body);
            ColonyHazardState hazard = parseHazard(rawColonies.get(i).requireObject("hazard"));
            if (!seenBodies.add(body)
                    || row.founded() == null
                    || row.foundingPending() == null
                    || row.population() == null
                    || row.population() < 0
                    || (row.founded() && row.population() <= 0)
                    || (row.foundingPending() && row.population() != 0)
                    || row.development() == null
                    || row.development() < 0
                    || row.development() > 60
                    || row.tax() == null
                    || row.tax() < 0
                    || row.tax() > 7
                    || row.foundingDays() == null
                    || row.foundingDays() < 0
                    || row.foundingDays() > 48
                    || (row.founded() && (row.foundingPending() || row.foundingDays() != 0))
                    || (!row.foundingPending() && row.foundingDays() != 0)
                    || row.growthRemainder() == null
                    || row.hospitalRemainder() == null
                    || row.developmentHourInWindow() == null
                    || row.developmentGainedInWindow() == null
                    || row.lowMoraleHours() == null
                    || row.diseaseEligibleHours() == null
                    || row.episodes() == null) {
                throw new StrictJsonException("Invalid saved colony facts for " + row.body());
            }
            String morale = SaveCodecSupport.required(row.morale(), "colony morale");
            decodeMorale(morale);
            if (!row.founded()
                    && (row.growthRemainder() != 0
                            || row.hospitalRemainder() != 0
                            || row.developmentHourInWindow() != 0
                            || row.developmentGainedInWindow()
                            || row.lowMoraleHours() != 0
                            || !row.episodes().isEmpty())) {
                throw new StrictJsonException(
                        "Unfounded colony cannot carry lifetime remainders or episodes for " + row.body());
            }
            seedColonies.add(new Colony(
                    body.taggedKey(),
                    row.founded(),
                    row.population(),
                    row.development(),
                    row.tax(),
                    morale,
                    hazard,
                    row.foundingDays()));
            var parsedEpisodes =
                    new ArrayList<CivilNoticeEpisode>(row.episodes().size());
            for (EpisodeDto ep : row.episodes()) {
                SaveCodecSupport.required(ep, "civil episode");
                parsedEpisodes.add(new CivilNoticeEpisode(
                        SaveCodecSupport.required(ep.condition(), "episode.condition"),
                        SaveCodecSupport.required(ep.highestReportedTier(), "episode.highestReportedTier"),
                        SaveCodecSupport.required(ep.clearStreak(), "episode.clearStreak")));
            }
            var detail = new ColonyDetail(
                    body,
                    row.growthRemainder(),
                    row.hospitalRemainder(),
                    row.developmentHourInWindow(),
                    row.developmentGainedInWindow(),
                    row.lowMoraleHours(),
                    row.diseaseEligibleHours(),
                    parsedEpisodes,
                    row.foundingPending());
            if (!detail.isDefault()) {
                colonyDetails.add(detail);
            }
        }
        return new ParsedColonies(seedColonies, colonyDetails);
    }

    static List<Map<String, Object>> encodeColonies(List<Colony> colonies, List<ColonyDetail> colonyDetails) {
        var detailByBody = new LinkedHashMap<String, ColonyDetail>();
        for (ColonyDetail detail : colonyDetails) {
            detailByBody.put(detail.body().toBodyId().value(), detail);
        }
        var colonyList = new ArrayList<Map<String, Object>>(colonies.size());
        for (Colony col : colonies) {
            ColonyDetail detail = detailByBody.get(col.body());
            var cMap = new LinkedHashMap<String, Object>();
            cMap.put("body", col.body());
            cMap.put("founded", col.founded());
            cMap.put("population", col.population());
            cMap.put("development", col.development());
            cMap.put("tax", col.tax());
            cMap.put("morale", col.morale());
            cMap.put("hazard", encodeHazard(col.hazard()));
            cMap.put("foundingDays", col.foundingDays());
            cMap.put("foundingPending", detail != null && detail.foundingPending());
            cMap.put("growthRemainder", detail == null ? 0 : detail.growthRemainder());
            cMap.put("hospitalRemainder", detail == null ? 0 : detail.hospitalRemainder());
            cMap.put("developmentHourInWindow", detail == null ? 0 : detail.developmentHourInWindow());
            cMap.put("developmentGainedInWindow", detail != null && detail.developmentGainedInWindow());
            cMap.put("lowMoraleHours", detail == null ? 0 : detail.lowMoraleHours());
            cMap.put("diseaseEligibleHours", detail == null ? 0 : detail.diseaseEligibleHours());
            cMap.put(
                    "episodes",
                    detail == null
                            ? List.of()
                            : detail.episodes().stream()
                                    .map(ep -> Map.of(
                                            "condition",
                                            ep.condition(),
                                            "highestReportedTier",
                                            ep.highestReportedTier(),
                                            "clearStreak",
                                            ep.clearStreak()))
                                    .toList());
            colonyList.add(cMap);
        }
        return colonyList;
    }

    static List<ColonySetupTask> parseStarterTasks(
            List<StarterTaskDto> taskDtos,
            DefinitionCatalogue catalogue,
            List<Colony> seedColonies,
            List<ColonyDetail> colonyDetails) {
        SaveCodecSupport.required(taskDtos, "facilities.starterTasks");
        if (taskDtos.size() > ColonyStarterCatalogue.MAX_PENDING_SETUPS) {
            throw new StrictJsonException(
                    "facilities.starterTasks exceeds maximum of " + ColonyStarterCatalogue.MAX_PENDING_SETUPS);
        }
        var foundedByBody = new LinkedHashMap<BodyRef, Boolean>();
        for (Colony col : seedColonies) {
            foundedByBody.put(BodyRef.parseTaggedKey(col.body()), col.founded());
        }
        var pendingByBody = new LinkedHashMap<BodyRef, Boolean>();
        for (ColonyDetail detail : colonyDetails) {
            pendingByBody.put(detail.body(), detail.foundingPending());
        }
        var seenBodies = new HashSet<BodyRef>();
        var parsed = new ArrayList<ColonySetupTask>(taskDtos.size());
        for (StarterTaskDto dto : taskDtos) {
            SaveCodecSupport.required(dto, "starterTask entry");
            BodyRef body = SaveCodecSupport.required(dto.body(), "starterTask body");
            catalogue.bodyByRef(body);
            if (!seenBodies.add(body)) {
                throw new StrictJsonException("Duplicate facilities.starterTasks body: " + dto.body());
            }
            boolean active = SaveCodecSupport.required(dto.active(), "starterTask.active");
            List<Integer> timers = SaveCodecSupport.required(dto.timers(), "starterTask.timers");
            if (timers.stream().anyMatch(Objects::isNull)) {
                throw new StrictJsonException("starterTask.timers cannot contain null for " + dto.body());
            }
            ColonySetupTask task;
            try {
                task = new ColonySetupTask(body, active, timers);
            } catch (IllegalArgumentException ex) {
                throw new StrictJsonException("Invalid starterTask for " + dto.body() + ": " + ex.getMessage(), ex);
            }
            if (active && !foundedByBody.getOrDefault(body, false)) {
                throw new StrictJsonException("Active starterTask requires founded colony on " + dto.body());
            }
            if (!active && !pendingByBody.getOrDefault(body, false)) {
                throw new StrictJsonException("Inactive starterTask requires foundingPending colony on " + dto.body());
            }
            parsed.add(task);
        }
        for (ColonyDetail detail : colonyDetails) {
            if (detail.foundingPending()
                    && parsed.stream().noneMatch(t -> !t.active() && t.body().equals(detail.body()))) {
                throw new StrictJsonException(
                        "foundingPending colony requires inactive starterTask for " + detail.body());
            }
        }
        return parsed;
    }

    static List<Deployment> parseDeployments(List<ParsedJsonObject> rawDeployments, List<DeploymentDto> dtos) {
        SaveCodecSupport.required(dtos, "deployments");
        var out = new ArrayList<Deployment>(dtos.size());
        for (int i = 0; i < dtos.size(); i++) {
            DeploymentDto row = SaveCodecSupport.required(dtos.get(i), "deployment entry");
            SatelliteState satellite = parseSatellite(rawDeployments.get(i).requireObject("satellite"));
            out.add(new Deployment(
                    SaveCodecSupport.required(row.body(), "deployment body").taggedKey(),
                    row.droids(),
                    row.solar(),
                    satellite,
                    row.spyShips()));
        }
        return out;
    }

    static List<FacilityEntry> parseFacilities(
            ParsedJsonObject payload,
            FacilitiesDto facilitiesDto,
            DefinitionCatalogue catalogue,
            ImprovementSelections improvements,
            long allocatorLast) {
        if (facilitiesDto.instances() == null) {
            throw new StrictJsonException("Missing facilities.instances");
        }
        List<ParsedJsonObject> rawInstances =
                payload.requireObject("facilities").requireObjectList("instances");
        if (rawInstances.size() != facilitiesDto.instances().size()) {
            throw new StrictJsonException("Facility instances count mismatch");
        }
        int limit = improvements.isEnabled(Improvement.EXTENDED_BUILDINGS)
                ? MAX_FACILITY_INSTANCES
                : STANDARD_FACILITY_LIMIT;
        if (facilitiesDto.instances().size() > limit) {
            throw new StrictJsonException("Facility count exceeds active limit " + limit);
        }
        var seenSeq = new HashSet<Long>();
        var result = new ArrayList<FacilityEntry>(facilitiesDto.instances().size());
        for (int i = 0; i < facilitiesDto.instances().size(); i++) {
            FacilityDto f = facilitiesDto.instances().get(i);
            if (!rawInstances.get(i).has("placement")) {
                throw new StrictJsonException("Facility instance missing required placement field");
            }
            if (f == null
                    || f.sequence() == null
                    || f.type() == null
                    || f.body() == null
                    || f.remainingWork() == null
                    || f.output() == null
                    || f.powered() == null
                    || f.workers() == null
                    || f.energy() == null
                    || f.working() == null) {
                throw new StrictJsonException("Facility instance has missing fields");
            }
            int column;
            int row;
            if (f.placement() == null) {
                column = SurfaceTerrain.UNPLACED_COORD;
                row = SurfaceTerrain.UNPLACED_COORD;
            } else {
                column = SaveCodecSupport.required(f.placement().column(), "facility.placement.column");
                row = SaveCodecSupport.required(f.placement().row(), "facility.placement.row");
                if (column < 1
                        || row < 1
                        || column >= SurfaceTerrain.UNPLACED_COORD
                        || row >= SurfaceTerrain.UNPLACED_COORD) {
                    throw new StrictJsonException("Invalid facility placement coordinates");
                }
            }
            long seq = parseEntitySequence(f.sequence(), allocatorLast, "facility");
            if (!seenSeq.add(seq)) {
                throw new StrictJsonException("Duplicate facility entity sequence: " + f.sequence());
            }
            FacilityTypeId typeId = f.type();
            BodyRef bodyRef = f.body();
            try {
                catalogue.facilityType(typeId);
                catalogue.bodyByRef(bodyRef);
            } catch (IllegalArgumentException ex) {
                throw new StrictJsonException("Invalid facility reference: " + ex.getMessage(), ex);
            }
            if (f.placement() == null && !UNPLACED_FACILITY_TYPES.contains(typeId)) {
                throw new StrictJsonException("Facility type does not admit placement:null: " + typeId.value());
            }
            if (f.remainingWork() < 0 || f.remainingWork() > FacilityInstallation.Work.MAX_REMAINING) {
                throw new StrictJsonException(
                        "Facility remainingWork out of range 0.." + FacilityInstallation.Work.MAX_REMAINING);
            }
            var installation = new FacilityInstallation(
                    typeId,
                    new FacilityInstallation.Site(bodyRef, column, row),
                    new FacilityInstallation.Work(f.remainingWork(), f.output()),
                    new FacilityInstallation.Operation(f.powered(), f.workers(), f.energy(), f.working()));
            result.add(new FacilityEntry(seq, installation));
        }
        return List.copyOf(result);
    }

    static Map<String, Object> encodeFacilities(
            List<FacilityEntry> facilities,
            List<Deployment> deployments,
            Map<String, Integer> retainedConstructionPower,
            List<ColonySetupTask> starterTasks) {
        var facilityList = new ArrayList<Map<String, Object>>(facilities.size());
        for (FacilityEntry entry : facilities) {
            FacilityInstallation inst = entry.installation();
            var fMap = new LinkedHashMap<String, Object>();
            fMap.put("sequence", Long.toUnsignedString(entry.sequence()));
            fMap.put("type", inst.type());
            fMap.put("body", inst.site().body());
            int column = inst.site().column();
            int row = inst.site().row();
            if (column == SurfaceTerrain.UNPLACED_COORD && row == SurfaceTerrain.UNPLACED_COORD) {
                fMap.put("placement", StrictJson.explicitJsonNull());
            } else if (column == SurfaceTerrain.UNPLACED_COORD || row == SurfaceTerrain.UNPLACED_COORD) {
                throw new StrictJsonException("Partial unplaced coordinates on facility " + entry.sequence());
            } else {
                fMap.put("placement", Map.of("column", column, "row", row));
            }
            fMap.put("remainingWork", inst.work().remaining());
            fMap.put("output", inst.work().output());
            fMap.put("powered", inst.operation().powered());
            fMap.put("workers", inst.operation().workers());
            fMap.put("energy", inst.operation().energy());
            fMap.put("working", inst.operation().working());
            facilityList.add(fMap);
        }
        var starterTaskList = starterTasks.stream()
                .map(task -> {
                    var tMap = new LinkedHashMap<String, Object>();
                    tMap.put("body", task.body());
                    tMap.put("active", task.active());
                    tMap.put("timers", task.timers());
                    return tMap;
                })
                .toList();
        var deploymentList = new ArrayList<Map<String, Object>>(deployments.size());
        for (Deployment dep : deployments) {
            var dMap = new LinkedHashMap<String, Object>();
            dMap.put("body", dep.body());
            dMap.put("droids", dep.droids());
            dMap.put("solar", dep.solar());
            dMap.put("satellite", encodeSatellite(dep.satellite()));
            dMap.put("spyShips", dep.spyShips());
            deploymentList.add(dMap);
        }
        return Map.of(
                "instances",
                facilityList,
                "deployments",
                deploymentList,
                "retainedConstructionPower",
                retainedConstructionPower,
                "starterTasks",
                starterTaskList);
    }

    static Map<BodyRef, OreStock> parseRemoteOres(SavedStoresDto stores, DefinitionCatalogue catalogue) {
        var remoteOres = new LinkedHashMap<BodyRef, OreStock>();
        for (RemoteOreDto remote : SaveCodecSupport.required(stores.remoteOres(), "stores.remoteOres")) {
            SaveCodecSupport.required(remote, "remote ore entry");
            BodyRef body = SaveCodecSupport.required(remote.body(), "remoteOres body");
            catalogue.bodyByRef(body);
            if (remoteOres.containsKey(body)) {
                throw new StrictJsonException("Duplicate remoteOres body: " + remote.body());
            }
            remoteOres.put(body, SaveCodecSupport.parseSignedOreStock(remote.ores()));
        }
        return remoteOres;
    }

    static List<StorageAlertState.Entry> parseStorageAlerts(SavedStoresDto stores, DefinitionCatalogue catalogue) {
        var storageAlerts = new ArrayList<StorageAlertState.Entry>();
        for (StorageAlertDto alert :
                SaveCodecSupport.required(stores.storageAlertState(), "stores.storageAlertState")) {
            SaveCodecSupport.required(alert, "storage alert entry");
            BodyRef body = SaveCodecSupport.required(alert.body(), "storageAlert body");
            catalogue.bodyByRef(body);
            List<OreKind> rawFullOres = SaveCodecSupport.required(alert.fullOres(), "storageAlert.fullOres");
            var fullOres = UnmodifiableEnumSet.builder(OreKind.class);
            for (OreKind ore : rawFullOres) {
                if (ore == null) {
                    throw new StrictJsonException("storageAlert.fullOres cannot contain null for " + alert.body());
                }
                if (fullOres.contains(ore)) {
                    throw new StrictJsonException("Duplicate ore '" + SaveWireSchema.wireKey(ore)
                            + "' in storageAlert.fullOres for " + alert.body());
                }
                fullOres.add(ore);
            }
            storageAlerts.add(new StorageAlertState.Entry(
                    body, fullOres.build(), SaveCodecSupport.required(alert.armed(), "storageAlert.armed")));
        }
        return storageAlerts;
    }

    static Map<String, Object> encodeStores(
            OreAmounts homeOres,
            Map<BodyRef, OreStock> remoteOres,
            Map<String, Integer> items,
            List<StorageAlertState.Entry> storageAlertState) {
        var remoteOreList = new ArrayList<Map<String, Object>>(remoteOres.size());
        remoteOres.forEach((body, stock) ->
                remoteOreList.add(Map.of("body", body, "ores", SaveCodecSupport.encodeOreStock(stock))));
        var alertList = storageAlertState.stream()
                .map(entry -> Map.<String, Object>of(
                        "body", entry.body(), "fullOres", List.copyOf(entry.fullOres()), "armed", entry.armed()))
                .toList();
        return Map.of(
                "homeOres",
                SaveCodecSupport.encodeHomeOres(homeOres),
                "remoteOres",
                remoteOreList,
                "items",
                items,
                "storageAlertState",
                alertList);
    }

    static Map<String, Object> encodeManufacturing(
            int productionRate, Map<String, Integer> queue, Map<String, Integer> pieceWork) {
        return Map.of("rate", productionRate, "queue", queue, "pieceWork", pieceWork);
    }

    static Map<String, Object> encodeTreasury(long credits, int treasuryCarry) {
        var treasuryMap = new LinkedHashMap<String, Object>();
        treasuryMap.put("credits", credits);
        treasuryMap.put("carry", treasuryCarry);
        return treasuryMap;
    }

    static OpeningRecords validateCommonOpeningRecords(OpeningRecords records, DefinitionCatalogue catalogue) {
        var bodies = new HashSet<BodyRef>();
        for (var row : records.deployments()) {
            if (!bodies.add(SaveCodecSupport.body(catalogue, row.body()))
                    || row.droids() == null
                    || row.solar() == null
                    || row.satellite() == null
                    || row.spyShips() == null) {
                throw new StrictJsonException("Missing or duplicate deployment values");
            }
            if (row.droids() < 0 || row.solar() < 0 || row.spyShips() < 0) {
                throw new StrictJsonException("Negative deployment count for " + row.body());
            }
        }
        if (records.candidateMemory().stream()
                        .map(CandidateMemory::candidate)
                        .distinct()
                        .count()
                != records.candidateMemory().size()) {
            throw new StrictJsonException("Duplicate candidate memory");
        }
        for (var row : records.candidateMemory()) {
            if (row.candidate() == null
                    || !row.candidate().matches("[a-z][a-z0-9]*(?:-[a-z0-9]+)*")
                    || row.experience() == null
                    || row.experience() < 0) {
                throw new StrictJsonException("Invalid candidate memory");
            }
        }
        records.retainedConstructionPower().keySet().forEach(key -> SaveCodecSupport.body(catalogue, key));
        records.researchWork().keySet().forEach(key -> catalogue.invention(new InventionId(key)));
        var recipes = catalogue.recipes();
        for (var quantities : List.of(records.queue(), records.pieceWork())) {
            if (!recipes.stream()
                    .map(recipe -> recipe.id().value())
                    .collect(Collectors.toSet())
                    .containsAll(quantities.keySet())) {
                throw new StrictJsonException("Unknown manufacturing recipe");
            }
        }
        for (var recipe : recipes) {
            int q = records.queue().getOrDefault(recipe.id().value(), 0);
            int pw = records.pieceWork().getOrDefault(recipe.id().value(), 0);
            if (q < 0 || pw < 0 || (q == 0 && pw > 0)) {
                throw new StrictJsonException("Invalid manufacturing queue or pieceWork for "
                        + recipe.id().value());
            }
        }
        if (!recipes.stream()
                .map(recipe -> recipe.item().value())
                .collect(Collectors.toSet())
                .containsAll(records.items().keySet())) {
            throw new StrictJsonException("Unknown manufactured item");
        }
        return records;
    }

    static Map<String, Integer> requireQuantities(Map<String, Integer> quantities, String field) {
        SaveCodecSupport.required(quantities, field);
        if (quantities.values().stream().anyMatch(v -> v == null || v < 0)) {
            throw new StrictJsonException("Missing or negative numeric value in " + field);
        }
        return quantities;
    }

    static Map<String, Integer> requireSignedShortValues(Map<String, Integer> values, String field) {
        SaveCodecSupport.required(values, field);
        if (values.values().stream().anyMatch(v -> v == null || v < Short.MIN_VALUE || v > Short.MAX_VALUE)) {
            throw new StrictJsonException("Missing or out-of-range signed 16-bit value in " + field);
        }
        return values;
    }

    private static long parseEntitySequence(String decimal, long allocatorLast, String label) {
        if (decimal == null) {
            throw new StrictJsonException("Missing entity sequence for " + label);
        }
        long seq;
        try {
            seq = EntityId.parseSequence(decimal);
        } catch (IllegalArgumentException ex) {
            throw new StrictJsonException("Invalid entity sequence for " + label, ex);
        }
        if (allocatorLast == 0L || Long.compareUnsigned(seq, allocatorLast) > 0) {
            throw new StrictJsonException("Entity sequence " + decimal + " exceeds allocator sequence for " + label);
        }
        return seq;
    }

    private static ColonyHazardState parseHazard(ParsedJsonObject object) {
        String kind = object.requireString("kind");
        return switch (kind) {
            case "none" -> {
                object.requireFields(Set.of("kind"));
                yield ColonyHazardState.NONE;
            }
            case "active-disease" -> {
                object.requireFields(Set.of("kind", "daysRemaining"));
                int days = object.requireInt("daysRemaining");
                if (days < 0 || days > ColonyHazardState.MAX_DISEASE_DAYS_REMAINING) {
                    throw new StrictJsonException("Invalid colony hazard daysRemaining: " + days);
                }
                yield new ColonyHazardState.ActiveDisease(days);
            }
            case "meteor-capable" -> {
                object.requireFields(Set.of("kind"));
                yield ColonyHazardState.METEOR_CAPABLE;
            }
            default -> throw new StrictJsonException("Unsupported colony hazard kind: " + kind);
        };
    }

    private static Map<String, Object> encodeHazard(ColonyHazardState hazard) {
        return switch (hazard) {
            case ColonyHazardState.None _ -> Map.of("kind", "none");
            case ColonyHazardState.ActiveDisease(int daysRemaining) -> {
                var map = new LinkedHashMap<String, Object>();
                map.put("kind", "active-disease");
                map.put("daysRemaining", daysRemaining);
                yield map;
            }
            case ColonyHazardState.MeteorCapable _ -> Map.of("kind", "meteor-capable");
        };
    }

    private static SatelliteState parseSatellite(ParsedJsonObject object) {
        String kind = object.requireString("kind");
        return switch (kind) {
            case "none" -> {
                object.requireFields(Set.of("kind"));
                yield SatelliteState.NONE;
            }
            case "regular" -> {
                object.requireFields(Set.of("kind"));
                yield SatelliteState.REGULAR;
            }
            case "spy" -> {
                object.requireFields(Set.of("kind"));
                yield SatelliteState.SPY;
            }
            case "theft-cooldown" -> {
                object.requireFields(Set.of("kind", "remainingPoints"));
                int remaining = object.requireInt("remainingPoints");
                if (remaining < 1 || remaining > SatelliteState.MAX_THEFT_COOLDOWN_POINTS) {
                    throw new StrictJsonException("Invalid satellite remainingPoints: " + remaining);
                }
                yield new SatelliteState.TheftCooldown(remaining);
            }
            default -> throw new StrictJsonException("Unsupported satellite kind: " + kind);
        };
    }

    private static Map<String, Object> encodeSatellite(SatelliteState satellite) {
        return switch (satellite) {
            case SatelliteState.None _ -> Map.of("kind", "none");
            case SatelliteState.Regular _ -> Map.of("kind", "regular");
            case SatelliteState.Spy _ -> Map.of("kind", "spy");
            case SatelliteState.TheftCooldown(int remainingPoints) -> {
                var map = new LinkedHashMap<String, Object>();
                map.put("kind", "theft-cooldown");
                map.put("remainingPoints", remainingPoints);
                yield map;
            }
        };
    }

    private static double decodeMorale(String morale) {
        double decoded;
        try {
            decoded = Binary64Hex.decode(morale);
        } catch (IllegalArgumentException ex) {
            throw new StrictJsonException("Invalid colony morale bits: " + ex.getMessage(), ex);
        }
        if (decoded < 0 || decoded > 69) {
            throw new StrictJsonException("Invalid colony morale");
        }
        return decoded;
    }

    record SeedColonyDto(
            BodyRef body,
            Boolean founded,
            Integer population,
            Integer development,
            Integer tax,
            String morale,
            // Bound here for FAIL_ON_UNKNOWN_PROPERTIES; decoded from rawColonies via parseHazard.
            Map<String, Object> hazard,
            Integer foundingDays) {}

    record DeploymentDto(
            BodyRef body,
            Integer droids,
            Integer solar,
            // Bound here for FAIL_ON_UNKNOWN_PROPERTIES; decoded from rawDeployments via parseSatellite.
            Map<String, Object> satellite,
            Integer spyShips) {}

    record SavedColonyDto(
            BodyRef body,
            Boolean founded,
            Integer population,
            Integer development,
            Integer tax,
            String morale,
            // Bound here for FAIL_ON_UNKNOWN_PROPERTIES; decoded from rawColonies via parseHazard.
            Map<String, Object> hazard,
            Integer foundingDays,
            Boolean foundingPending,
            Integer growthRemainder,
            Integer hospitalRemainder,
            Integer developmentHourInWindow,
            Boolean developmentGainedInWindow,
            Integer lowMoraleHours,
            Integer diseaseEligibleHours,
            List<EpisodeDto> episodes) {}

    record EpisodeDto(CivilCondition condition, Integer highestReportedTier, Integer clearStreak) {}

    record TreasuryDto(Long credits, Integer carry) {}

    record StoresDto(HomeOresDto homeOres, List<?> remoteOres, Map<String, Integer> items, List<?> storageAlertState) {}

    record SavedStoresDto(
            HomeOresDto homeOres,
            List<RemoteOreDto> remoteOres,
            Map<String, Integer> items,
            List<StorageAlertDto> storageAlertState) {}

    record RemoteOreDto(BodyRef body, HomeOresDto ores) {}

    record StorageAlertDto(BodyRef body, List<OreKind> fullOres, Boolean armed) {}

    record ManufacturingDto(Integer rate, Map<String, Integer> queue, Map<String, Integer> pieceWork) {}

    record FacilitiesDto(
            List<FacilityDto> instances,
            List<DeploymentDto> deployments,
            Map<String, Integer> retainedConstructionPower,
            List<StarterTaskDto> starterTasks) {}

    record StarterTaskDto(BodyRef body, Boolean active, List<Integer> timers) {}

    record FacilityDto(
            String sequence,
            FacilityTypeId type,
            BodyRef body,
            PlacementDto placement,
            Integer remainingWork,
            Integer output,
            Boolean powered,
            Integer workers,
            Integer energy,
            Integer working) {}

    record PlacementDto(Integer column, Integer row) {}
}
