package org.openreunion.io.save;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.colonies.ReconnaissanceState.DateSamples;
import org.openreunion.colonies.ReconnaissanceState.ForeignAdmission;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.entity.EntityKind;
import org.openreunion.entity.OrderedEntityRegistry;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.ParsedJsonObject;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.CampaignSnapshot.FacilityEntry;
import org.openreunion.persistence.CampaignSnapshot.InventionEntry;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.persistence.OpeningRecords;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.RetainedEconomyState.MessageLogEntry;
import org.openreunion.persistence.RetainedEconomyState.PersonnelSnapshot;
import org.openreunion.persistence.RetainedEconomyState.ReconDetail;
import org.openreunion.persistence.RetainedEconomyState.SpaceLocalSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.StrategicState;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.Context;
import org.openreunion.time.OpportunityGate.Phase;

class NativeSaveCodecResearchAndSurveyTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();

    @Test
    @DisplayName(
            "NativeSaveCodec round-trips research selector, manufacturing work, satellite theft state, recon samples/remainders, messages, and new screens")
    void roundTripsResearchManufacturingSurveyAndNewScreens() {
        NewGameSeed seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        FactionId firstFaction = CATALOGUE.factions().get(0).id();
        BodyRef home = BodyRef.parseTaggedKey("amnesty.p5");
        BodyRef apollo = BodyRef.parseTaggedKey("amnesty.p5.m1");
        BodyRef offHome = BodyRef.parseTaggedKey("amnesty.p3.m3");

        var inventions = new ArrayList<InventionEntry>(seed.inventions().size());
        for (InventionEntry entry : seed.inventions()) {
            if ("satellite".equals(entry.id().value())) {
                inventions.add(new InventionEntry(entry.id(), ResearchKnowledge.DEVELOPING, entry.ideaHours()));
            } else {
                inventions.add(entry);
            }
        }
        var work = new LinkedHashMap<>(seed.records().researchWork());
        work.put("satellite", 7144);
        var queue = new LinkedHashMap<>(seed.records().queue());
        queue.put("satellite", 2);
        var pieceWork = new LinkedHashMap<>(seed.records().pieceWork());
        pieceWork.put("satellite", 30);
        var deployments = RetainedEconomyState.exportDeployments(
                seed.records().deployments(),
                Map.of(home, 0),
                Map.of(apollo, SatelliteState.REGULAR, offHome, new SatelliteState.TheftCooldown(30)));

        var retainedPower = new LinkedHashMap<>(seed.records().retainedConstructionPower());
        retainedPower.put("amnesty.p5", -265);
        var updatedRecords = new OpeningRecords(
                seed.records().colonies(),
                deployments,
                retainedPower,
                seed.records().candidateMemory(),
                work,
                queue,
                pieceWork,
                seed.records().items(),
                seed.records().localAvailability());

        var reconDetails = List.of(
                new ReconDetail(apollo, 19, new DateSamples.ForDate(2927, 8, 13, 5, 0, 0, new ForeignAdmission.None())),
                new ReconDetail(
                        offHome,
                        4,
                        new DateSamples.ForDate(
                                2927, 8, 13, 6, 3, 4, new ForeignAdmission.Evaluated(firstFaction, true))));

        var messages = List.of(
                new MessageLogEntry(
                        2927,
                        8,
                        13,
                        20,
                        "RESEARCH_COMPLETED",
                        "",
                        "satellite",
                        new LocalisedText.Plain("Research completed: satellite"),
                        0),
                new MessageLogEntry(
                        2927,
                        8,
                        13,
                        21,
                        "MINING_READY",
                        "amnesty.p5.m1",
                        "",
                        new LocalisedText.Plain("Apollo is ready for mining"),
                        0),
                new MessageLogEntry(
                        2927,
                        8,
                        13,
                        22,
                        "SATELLITE_THEFT",
                        "",
                        "satellite-carrier",
                        new LocalisedText.Plain("An orbital satellite has been intercepted"),
                        0));

        var emptyPersonnel = PersonnelSnapshot.empty();
        var economy = RetainedEconomyState.builder()
                .treasuryCarry(0)
                .remoteOres(Map.of())
                .storageAlertState(List.of())
                .colonyDetails(List.of())
                .personnel(new PersonnelSnapshot(
                        emptyPersonnel.appointments(),
                        emptyPersonnel.currentExperience(),
                        emptyPersonnel.currentSkills(),
                        emptyPersonnel.courses(),
                        emptyPersonnel.activeQuote(),
                        14))
                .spaceLocal(SpaceLocalSnapshot.empty())
                .selectedBody(apollo)
                .activeResearchId("satellite")
                .satelliteTheftDone(true)
                .satelliteTheftTimer(7)
                .reconDetails(reconDetails)
                .messages(messages)
                .build();

        var forces = seed.forces()
                .instantiate(seed.politics().factions().stream()
                        .map(Politics.Faction::id)
                        .toList());
        for (String screen : List.of("RESEARCH", "INFO_BUY", "STAR_MAP", "SHIP_INFO", "MESSAGES_LOG")) {
            var snapshot = new CampaignSnapshot(
                    UUID.nameUUIDFromBytes(("save-" + screen).getBytes(StandardCharsets.UTF_8))
                            .toString(),
                    12L,
                    "hero-1",
                    ImprovementSelections.allOff(),
                    CampaignSnapshot.RULE_SET_ID,
                    CampaignSnapshot.RULE_SET_REVISION,
                    CATALOGUE.catalogueSetId(),
                    CATALOGUE.semanticFingerprint(),
                    new GameDate(2927, 8, 13, 22),
                    42,
                    ContinuationKind.AWAITING_INPUT,
                    Phase.WAITING,
                    Context.RUNNING,
                    screen,
                    seed.credits(),
                    seed.homeOres(),
                    seed.productionRate(),
                    seed.storyGrade(),
                    6123,
                    25,
                    seed.universe(),
                    List.<FacilityEntry>of(),
                    0L,
                    inventions,
                    0L,
                    new StrategicState(seed.politics(), forces, updatedRecords, economy));
            byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, snapshot);
            NativeSaveCodec.DecodedSave decoded = NativeSaveCodec.decode(encoded, CATALOGUE);
            assertThat(decoded.snapshot()).isEqualTo(snapshot);
        }

        // Verify NewGameSeedLoader still decodes the untouched bundled standard seed cleanly.
        assertThat(NewGameSeedLoader.loadStandard(CATALOGUE).credits()).isEqualTo(120_000);
    }

    @Test
    @DisplayName(
            "NativeSaveCodec rejects inconsistent active research, negative timers, invalid recon samples, duplicate bodies, and over-limit message logs")
    void rejectsInvalidResearchAndSurveyPersistenceState() {
        NewGameSeed seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var forces = seed.forces()
                .instantiate(seed.politics().factions().stream()
                        .map(Politics.Faction::id)
                        .toList());
        var reg = OrderedEntityRegistry.<FacilityInstallation>create(EntityKind.FACILITY);
        var baseline = new CampaignSnapshot(
                UUID.nameUUIDFromBytes("reject-test".getBytes(StandardCharsets.UTF_8))
                        .toString(),
                1L,
                "hero-1",
                ImprovementSelections.allOff(),
                CampaignSnapshot.RULE_SET_ID,
                CampaignSnapshot.RULE_SET_REVISION,
                CATALOGUE.catalogueSetId(),
                CATALOGUE.semanticFingerprint(),
                seed.date(),
                0,
                ContinuationKind.AWAITING_INPUT,
                Phase.WAITING,
                Context.RUNNING,
                "RESEARCH",
                seed.credits(),
                seed.homeOres(),
                seed.productionRate(),
                seed.storyGrade(),
                6100,
                0,
                seed.universe(),
                reg.orderedEntries().stream()
                        .map(e -> new FacilityEntry(e.id().sequence(), e.value()))
                        .toList(),
                reg.lastIssuedSequence(),
                seed.inventions(),
                0L,
                new StrategicState(
                        seed.politics(),
                        forces,
                        seed.records(),
                        RetainedEconomyState.builder()
                                .treasuryCarry(0)
                                .remoteOres(Map.of())
                                .storageAlertState(List.of())
                                .colonyDetails(List.of())
                                .personnel(PersonnelSnapshot.empty())
                                .spaceLocal(SpaceLocalSnapshot.empty())
                                .selectedBody(BodyRef.parseTaggedKey("amnesty.p5"))
                                .activeResearchId("")
                                .satelliteTheftDone(false)
                                .satelliteTheftTimer(0)
                                .reconDetails(List.of())
                                .messages(List.of())
                                .build()));
        byte[] cleanBytes = NativeSaveCodec.encode(SaveKind.MANUAL, baseline);

        String validMsgJson =
                "{\"bodyId\":\"\",\"day\":1,\"detail\":{\"kind\":\"plain\",\"text\":\"ok\"},\"hour\":1,\"kind\":\"EVENT\",\"messageLine\":0,\"month\":1,\"subjectId\":\"\",\"year\":2927}";
        String tooManyMessages = "\"messages\":[" + String.join(",", Collections.nCopies(101, validMsgJson)) + "]";
        for (var pair : List.of(
                new String[] {"\"activeResearch\":\"\"", "\"activeResearch\":\"satellite\""},
                new String[] {"\"activeResearch\":\"\"", "\"activeResearch\":\"unknown-invention\""},
                new String[] {"\"scientistLoanTimer\":0", "\"scientistLoanTimer\":-1"},
                new String[] {"\"scientistLoanTimer\":0", "\"scientistLoanTimer\":32768"},
                new String[] {"\"satelliteTheftTimer\":0", "\"satelliteTheftTimer\":-2"},
                new String[] {
                    "\"reconDetails\":[]",
                    "\"reconDetails\":[{\"body\":\"amnesty.p5\",\"colonySample\":0,\"droidsSample\":0,\"foreignAdmitted\":false,\"foreignFaction\":\"none\",\"infoRemainder\":24,\"sampleDay\":0,\"sampleKind\":\"empty\",\"sampleMonth\":0,\"sampleYear\":0,\"satelliteSample\":0}]"
                },
                new String[] {
                    "\"reconDetails\":[]",
                    "\"reconDetails\":[{\"body\":\"amnesty.p5\",\"colonySample\":0,\"droidsSample\":0,\"foreignAdmitted\":false,\"foreignFaction\":\"none\",\"infoRemainder\":0,\"sampleDay\":1,\"sampleKind\":\"for-date\",\"sampleMonth\":1,\"sampleYear\":2927,\"satelliteSample\":7}]"
                },
                new String[] {
                    "\"reconDetails\":[]",
                    "\"reconDetails\":[{\"body\":\"amnesty.p5\",\"colonySample\":0,\"droidsSample\":0,\"foreignAdmitted\":false,\"foreignFaction\":\"none\",\"infoRemainder\":1,\"sampleDay\":0,\"sampleKind\":\"empty\",\"sampleMonth\":0,\"sampleYear\":1,\"satelliteSample\":0}]"
                },
                new String[] {
                    "\"reconDetails\":[]",
                    "\"reconDetails\":[{\"body\":\"amnesty.p5\",\"colonySample\":0,\"droidsSample\":0,\"foreignAdmitted\":false,\"foreignFaction\":\"none\",\"infoRemainder\":1,\"sampleDay\":0,\"sampleKind\":\"empty\",\"sampleMonth\":0,\"sampleYear\":0,\"satelliteSample\":0},{\"body\":\"amnesty.p5\",\"colonySample\":0,\"droidsSample\":0,\"foreignAdmitted\":false,\"foreignFaction\":\"none\",\"infoRemainder\":2,\"sampleDay\":0,\"sampleKind\":\"empty\",\"sampleMonth\":0,\"sampleYear\":0,\"satelliteSample\":0}]"
                },
                new String[] {"\"messages\":[]", tooManyMessages},
                new String[] {
                    "\"messages\":[]",
                    "\"messages\":[{\"bodyId\":\"\",\"day\":1,\"detail\":{\"kind\":\"plain\",\"text\":\"ok\"},\"hour\":1,\"kind\":\"   \",\"messageLine\":0,\"month\":1,\"subjectId\":\"\",\"year\":2927}]"
                },
                new String[] {
                    "\"messages\":[]",
                    "\"messages\":[{\"bodyId\":\"\",\"day\":1,\"detail\":{\"kind\":\"plain\",\"text\":\"ok\"},\"hour\":1,\"kind\":\"EVENT\",\"messageLine\":0,\"month\":13,\"subjectId\":\"\",\"year\":2927}]"
                },
                new String[] {"\"queue\":{\"aircraft\":0", "\"queue\":{\"aircraft\":-1"},
                new String[] {"\"pieceWork\":{\"aircraft\":0", "\"pieceWork\":{\"aircraft\":-1"},
                new String[] {"\"pieceWork\":{\"aircraft\":0", "\"pieceWork\":{\"aircraft\":10"},
                new String[] {"\"work\":{\"aircraft\":10000", "\"work\":{\"aircraft\":-1"},
                new String[] {"\"items\":{\"aircraft\":0", "\"items\":{\"aircraft\":-1"},
                new String[] {"\"body\":\"amnesty.p5\",\"droids\":2,", "\"body\":\"amnesty.p5\",\"droids\":-1,"},
                new String[] {
                    "\"body\":\"amnesty.p5\",\"droids\":2,\"satellite\":{\"kind\":\"none\"},",
                    "\"body\":\"amnesty.p5\",\"droids\":2,\"satellite\":{\"kind\":\"theft-cooldown\",\"remainingPoints\":129},"
                },
                new String[] {
                    "\"body\":\"amnesty.p5\",\"droids\":2,\"satellite\":{\"kind\":\"none\"},",
                    "\"body\":\"amnesty.p5\",\"droids\":2,\"satellite\":128,"
                },
                new String[] {
                    "\"retainedConstructionPower\":{\"amnesty.p1\":0,",
                    "\"retainedConstructionPower\":{\"amnesty.p1\":-32769,"
                },
                new String[] {
                    "\"retainedConstructionPower\":{\"amnesty.p1\":0,",
                    "\"retainedConstructionPower\":{\"amnesty.p1\":32768,"
                },
                new String[] {"\"screen\":\"research\"", "\"screen\":\"not-a-screen\""})) {
            byte[] mutated = rechecksum(cleanBytes, pair[0], pair[1]);
            assertThatThrownBy(() -> NativeSaveCodec.decode(mutated, CATALOGUE))
                    .isInstanceOf(StrictJsonException.class);
        }
    }

    private static byte[] rechecksum(byte[] cleanBytes, String target, String replacement) {
        String changed = new String(cleanBytes, StandardCharsets.UTF_8);
        assertThat(changed).contains(target);
        changed = changed.replace(target, replacement);
        ParsedJsonObject envelope =
                StrictJson.parseObject(changed, JsonBudget.NATIVE_SAVE, NullPolicy.ALLOW_FIELD_NULLS);
        return changed.replace(envelope.requireString("sha256"), envelope.canonicalSha256Excluding("sha256"))
                .getBytes(StandardCharsets.UTF_8);
    }
}
