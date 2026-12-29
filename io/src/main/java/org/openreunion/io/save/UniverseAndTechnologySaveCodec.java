package org.openreunion.io.save;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.openreunion.colonies.ReconnaissanceState.DateSamples;
import org.openreunion.colonies.ReconnaissanceState.ForeignAdmission;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.persistence.CampaignSnapshot.BodyKnowledge;
import org.openreunion.persistence.CampaignSnapshot.InventionEntry;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.RetainedEconomyState.ReconDetail;

/** Codec for universe visibility, reconnaissance windows, and technology research state inside Save v1 and seeds. */
final class UniverseAndTechnologySaveCodec {
    private UniverseAndTechnologySaveCodec() {}

    static UniverseKnowledge parseUniverse(UniverseDto dto, DefinitionCatalogue catalogue) {
        var systems = new LinkedHashMap<SystemId, SystemKnowledge>();
        SaveCodecSupport.required(dto.systemKnowledge(), "system knowledge").forEach((system, state) -> {
            catalogue.system(system);
            systems.put(system, SaveCodecSupport.required(state, "system visibility"));
        });
        var planets = new LinkedHashMap<BodyRef.Planet, PlanetKnowledge>();
        SaveCodecSupport.required(dto.planetKnowledge(), "planet knowledge").forEach((planet, state) -> {
            catalogue.bodyByRef(planet);
            planets.put(planet, SaveCodecSupport.required(state, "planet visibility"));
        });
        var names = new LinkedHashMap<BodyRef, String>();
        SaveCodecSupport.required(dto.names(), "body names").forEach((body, value) -> {
            catalogue.bodyByRef(body);
            names.put(body, SaveCodecSupport.required(value, "body name"));
        });
        var bodies = new ArrayList<BodyKnowledge>();
        for (var entry : SaveCodecSupport.required(dto.bodyKnowledge(), "body knowledge")) {
            SaveCodecSupport.required(entry, "body knowledge entry");
            BodyRef body = SaveCodecSupport.required(entry.body(), "body knowledge body");
            catalogue.bodyByRef(body);
            bodies.add(new BodyKnowledge(
                    body,
                    SaveCodecSupport.required(entry.surveyed(), "surveyed"),
                    SaveCodecSupport.required(entry.infoLevel(), "info level"),
                    SaveCodecSupport.required(entry.miningReady(), "mining readiness")));
        }
        return new UniverseKnowledge(names, systems, planets, bodies);
    }

    static List<ReconDetail> parseReconDetails(List<BodyReconDetailDto> detailDtos, DefinitionCatalogue catalogue) {
        SaveCodecSupport.required(detailDtos, "universe.reconDetails");
        var out = new ArrayList<ReconDetail>(detailDtos.size());
        var seen = new HashSet<BodyRef>();
        for (BodyReconDetailDto dto : detailDtos) {
            SaveCodecSupport.required(dto, "recon detail entry");
            BodyRef body = SaveCodecSupport.required(dto.body(), "recon body");
            catalogue.bodyByRef(body);
            if (!seen.add(body)) {
                throw new StrictJsonException("Duplicate reconDetails body: " + dto.body());
            }
            int remainder = SaveCodecSupport.required(dto.infoRemainder(), "recon.infoRemainder");
            String kind = SaveCodecSupport.required(dto.sampleKind(), "recon.sampleKind");
            int year = SaveCodecSupport.required(dto.sampleYear(), "recon.sampleYear");
            int month = SaveCodecSupport.required(dto.sampleMonth(), "recon.sampleMonth");
            int day = SaveCodecSupport.required(dto.sampleDay(), "recon.sampleDay");
            int sat = SaveCodecSupport.required(dto.satelliteSample(), "recon.satelliteSample");
            int droids = SaveCodecSupport.required(dto.droidsSample(), "recon.droidsSample");
            int colony = SaveCodecSupport.required(dto.colonySample(), "recon.colonySample");
            String factionKey = SaveCodecSupport.required(dto.foreignFaction(), "recon.foreignFaction");
            boolean admitted = SaveCodecSupport.required(dto.foreignAdmitted(), "recon.foreignAdmitted");
            DateSamples dateSamples = switch (kind) {
                case "empty" -> {
                    if (year != 0
                            || month != 0
                            || day != 0
                            || sat != 0
                            || droids != 0
                            || colony != 0
                            || !"none".equals(factionKey)
                            || admitted) {
                        throw new StrictJsonException(
                                "Unexpected fields on empty recon sample window for " + dto.body());
                    }
                    yield new DateSamples.Empty();
                }
                case "for-date" -> {
                    ForeignAdmission admission;
                    if ("none".equals(factionKey)) {
                        if (admitted) {
                            throw new StrictJsonException(
                                    "Unexpected foreignAdmitted=true with foreignFaction=none for " + dto.body());
                        }
                        admission = new ForeignAdmission.None();
                    } else {
                        FactionId fid = new FactionId(factionKey);
                        catalogue.faction(fid);
                        admission = new ForeignAdmission.Evaluated(fid, admitted);
                    }
                    yield new DateSamples.ForDate(year, month, day, sat, droids, colony, admission);
                }
                default -> throw new StrictJsonException("Unsupported recon sampleKind: " + kind);
            };
            out.add(new ReconDetail(body, remainder, dateSamples));
        }
        return out;
    }

    static SavedUniverseDto encodeUniverse(UniverseKnowledge universe, List<ReconDetail> reconDetails) {
        var reconDetailDtos = reconDetails.stream()
                .map(detail -> switch (detail.dateSamples()) {
                    case DateSamples.Empty() ->
                        new BodyReconDetailDto(
                                detail.body(), detail.infoRemainder(), "empty", 0, 0, 0, 0, 0, 0, "none", false);
                    case DateSamples.ForDate fd -> {
                        String fFaction = fd.foreignAdmission() instanceof ForeignAdmission.Evaluated eval
                                ? eval.faction().value()
                                : "none";
                        boolean fAdmitted =
                                fd.foreignAdmission() instanceof ForeignAdmission.Evaluated eval && eval.admitted();
                        yield new BodyReconDetailDto(
                                detail.body(),
                                detail.infoRemainder(),
                                "for-date",
                                fd.year(),
                                fd.month(),
                                fd.day(),
                                fd.satelliteSample(),
                                fd.droidsSample(),
                                fd.colonySample(),
                                fFaction,
                                fAdmitted);
                    }
                })
                .toList();
        return new SavedUniverseDto(
                universe.names(),
                universe.systems(),
                universe.planets(),
                universe.bodies().stream()
                        .map(entry -> new BodyKnowledgeDto(
                                entry.body(), entry.surveyed(), entry.infoLevel(), entry.miningReady()))
                        .toList(),
                reconDetailDtos);
    }

    static List<InventionEntry> parseTechnology(TechnologyDto techDto, DefinitionCatalogue catalogue) {
        var states = techDto.states();
        var ideas = techDto.ideas();
        var expectedOrder = catalogue.inventions();
        if (states == null
                || ideas == null
                || states.size() != expectedOrder.size()
                || ideas.size() != expectedOrder.size()) {
            throw new StrictJsonException("Technology states and ideas must cover the invention catalogue");
        }
        var result = new ArrayList<InventionEntry>(expectedOrder.size());
        for (int i = 0; i < expectedOrder.size(); i++) {
            var state = states.get(i);
            InventionId expectedId = expectedOrder.get(i).id();
            if (state == null || !expectedId.equals(state.id()) || state.knowledge() == null) {
                throw new StrictJsonException("Invalid technology state at catalogue index " + i);
            }
            ResearchKnowledge knowledge = state.knowledge();
            Integer hours = ideas.get(expectedId);
            if (hours == null
                    || hours < -1
                    || hours > Short.MAX_VALUE
                    || (hours == 0 && knowledge == ResearchKnowledge.UNKNOWN)) {
                throw new StrictJsonException("Missing or invalid idea countdown for " + expectedId.value());
            }
            result.add(new InventionEntry(expectedId, knowledge, hours));
        }
        return List.copyOf(result);
    }

    static String validateActiveResearch(SavedTechnologyDto technology, List<InventionEntry> parsedInventions) {
        String activeResearch = SaveCodecSupport.required(technology.activeResearch(), "technology.activeResearch");
        if (!activeResearch.isEmpty()) {
            InventionId activeId = new InventionId(activeResearch);
            InventionEntry match = parsedInventions.stream()
                    .filter(e -> e.id().equals(activeId))
                    .findFirst()
                    .orElseThrow(() -> new StrictJsonException("Unknown activeResearch invention: " + activeResearch));
            if (match.knowledge() != ResearchKnowledge.DEVELOPING && match.knowledge() != ResearchKnowledge.ANALYSING) {
                throw new StrictJsonException(
                        "activeResearch requires DEVELOPING or ANALYSING knowledge: " + activeResearch);
            }
        }
        return activeResearch;
    }

    static Map<String, Object> encodeTechnology(
            List<InventionEntry> inventions, Map<String, Integer> researchWork, String activeResearchId) {
        var states = new ArrayList<Map<String, Object>>(inventions.size());
        var ideas = new LinkedHashMap<InventionId, Integer>();
        for (InventionEntry inv : inventions) {
            states.add(Map.of("id", inv.id(), "knowledge", inv.knowledge()));
            ideas.put(inv.id(), inv.ideaHours());
        }
        var techMap = new LinkedHashMap<String, Object>();
        techMap.put("states", states);
        techMap.put("work", researchWork);
        techMap.put("ideas", ideas);
        techMap.put("activeResearch", activeResearchId);
        return techMap;
    }

    record UniverseDto(
            Map<BodyRef, String> names,
            Map<SystemId, SystemKnowledge> systemKnowledge,
            Map<BodyRef.Planet, PlanetKnowledge> planetKnowledge,
            List<BodyKnowledgeDto> bodyKnowledge) {}

    record SavedUniverseDto(
            Map<BodyRef, String> names,
            Map<SystemId, SystemKnowledge> systemKnowledge,
            Map<BodyRef.Planet, PlanetKnowledge> planetKnowledge,
            List<BodyKnowledgeDto> bodyKnowledge,
            List<BodyReconDetailDto> reconDetails) {}

    record BodyReconDetailDto(
            BodyRef body,
            Integer infoRemainder,
            String sampleKind,
            Integer sampleYear,
            Integer sampleMonth,
            Integer sampleDay,
            Integer satelliteSample,
            Integer droidsSample,
            Integer colonySample,
            String foreignFaction,
            Boolean foreignAdmitted) {}

    record BodyKnowledgeDto(BodyRef body, Boolean surveyed, Integer infoLevel, Boolean miningReady) {}

    record TechnologyDto(List<InventionStateDto> states, Map<String, Integer> work, Map<InventionId, Integer> ideas) {}

    record SavedTechnologyDto(
            List<InventionStateDto> states,
            Map<String, Integer> work,
            Map<InventionId, Integer> ideas,
            String activeResearch) {}

    record InventionStateDto(InventionId id, ResearchKnowledge knowledge) {}
}
