package org.openreunion.io.save;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.forces.Forces;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.ParsedJsonObject;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.model.OreAmounts;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.CampaignSnapshot.UniverseKnowledge;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.persistence.StrategicState;
import org.openreunion.politics.Politics;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.time.GameDate;
import org.openreunion.time.OpportunityGate.Context;
import org.openreunion.time.OpportunityGate.Phase;

class ProfileCodecMatrixTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "NativeSaveCodec round-trips all 256 eight-Improvement selection bitmasks with stable wire IDs and canonical SHA-256")
    void roundTripsAll256ImprovementSelectionBitmasksWithCanonicalIntegrity() {
        CampaignSnapshot template = baseSnapshot(ImprovementSelections.allOff());
        List<String> expectedWireIds = List.of(
                "improvement.station-expansion",
                "improvement.repeat-placement",
                "improvement.trade-routes",
                "improvement.keyboard-input",
                "improvement.extended-buildings",
                "improvement.autosave",
                "improvement.storage-alerts",
                "improvement.university-courses");

        for (int mask = 0; mask < 256; mask++) {
            ImprovementSelections selections = ImprovementSelections.fromBitmask(mask);
            CampaignSnapshot snapshot = withImprovements(template, selections);
            byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, snapshot);

            NativeSaveEnvelope.Decoded envelope = NativeSaveEnvelope.read(encoded, JsonBudget.NATIVE_SAVE);
            ParsedJsonObject payload = envelope.payload();
            NativeSaveCodec.PayloadDto payloadDto =
                    SaveWireSchema.BINDER.bind(payload, NativeSaveCodec.PayloadDto.class);
            List<String> expectedIdsForMask = new ArrayList<>();
            Improvement[] all = Improvement.values();
            for (int i = 0; i < all.length; i++) {
                if ((mask & (1 << i)) != 0) {
                    assertThat(all[i].stableId()).isEqualTo(expectedWireIds.get(i));
                    expectedIdsForMask.add(all[i].stableId());
                }
            }
            assertThat(payloadDto.improvements()).containsExactlyElementsOf(expectedIdsForMask);

            NativeSaveCodec.DecodedSave decoded = NativeSaveCodec.decode(encoded, CATALOGUE);
            assertThat(decoded.sha256()).isEqualTo(envelope.sha256());
            assertThat(decoded.snapshot()).isEqualTo(snapshot);
            assertThat(decoded.snapshot().improvements().bitmask()).isEqualTo(mask);
        }
    }

    @Test
    @DisplayName(
            "NativeSaveCodec and FileSaveStorage reject unknown switches, duplicate switches, null switches, and changed ruleSet identity or revision while preserving prior valid slots")
    void rejectsUnknownDuplicateSwitchesAndChangedRuleSetWithoutMutatingValidSlot() throws IOException {
        CampaignSnapshot base = baseSnapshot(ImprovementSelections.allOff()
                .with(Improvement.STATION_EXPANSION, true)
                .with(Improvement.AUTOSAVE, true));
        byte[] validBytes = NativeSaveCodec.encode(SaveKind.MANUAL, base);

        var storage = new FileSaveStorage(tempDir);
        var validSlot = new SaveSlot.ManualSlot(1);
        var tamperedSlot = new SaveSlot.ManualSlot(2);
        assertThat(storage.write(validSlot, SaveKind.MANUAL, base)).isInstanceOf(SaveStorage.WriteResult.Written.class);
        Path validPath = tempDir.resolve("slot-01.json");
        byte[] validFileBytes = Files.readAllBytes(validPath);

        String validImprovementsJson = "\"improvements\":[\"improvement.station-expansion\",\"improvement.autosave\"]";
        for (Mutation mutation : List.of(
                new Mutation(
                        validImprovementsJson,
                        "\"improvements\":[\"improvement.station-expansion\",\"improvement.unknown\"]"),
                new Mutation(validImprovementsJson, "\"improvements\":[\"fix.unknown\"]"),
                new Mutation(validImprovementsJson, "\"improvements\":[\"find_jade\"]"),
                new Mutation(
                        validImprovementsJson, "\"improvements\":[\"improvement.autosave\",\"improvement.autosave\"]"),
                new Mutation(validImprovementsJson, "\"improvements\":[null]"),
                new Mutation(
                        "\"ruleSet\":{\"id\":\"open-reunion-rules\",\"revision\":1}",
                        "\"ruleSet\":{\"id\":\"other-rules\",\"revision\":1}"),
                new Mutation(
                        "\"ruleSet\":{\"id\":\"open-reunion-rules\",\"revision\":1}",
                        "\"ruleSet\":{\"id\":\"open-reunion-rules\",\"revision\":0}"),
                new Mutation(
                        "\"ruleSet\":{\"id\":\"open-reunion-rules\",\"revision\":1}",
                        "\"ruleSet\":{\"id\":\"open-reunion-rules\",\"revision\":2}"))) {
            byte[] tamperedBytes = rechecksum(validBytes, mutation);
            assertThatThrownBy(() -> NativeSaveCodec.decode(tamperedBytes, CATALOGUE))
                    .as("Reject profile/rule mutation %s", mutation.to())
                    .isInstanceOf(StrictJsonException.class);

            Files.write(tempDir.resolve("slot-02.json"), tamperedBytes);
            assertThat(storage.read(tamperedSlot, CATALOGUE)).isInstanceOf(SaveStorage.LoadResult.Failed.class);
        }

        assertThat(Files.readAllBytes(validPath)).isEqualTo(validFileBytes);
        assertThat(storage.read(validSlot, CATALOGUE))
                .isInstanceOfSatisfying(
                        SaveStorage.LoadResult.Loaded.class,
                        loaded -> assertThat(loaded.snapshot()).isEqualTo(base));
    }

    private static CampaignSnapshot baseSnapshot(ImprovementSelections improvements) {
        NewGameSeed seed = NewGameSeedLoader.loadStandard(CATALOGUE);
        var universe = new UniverseKnowledge(
                seed.universe().names(),
                seed.universe().systems(),
                seed.universe().planets(),
                seed.universe().bodies());
        Forces forces = seed.forces()
                .instantiate(seed.politics().factions().stream()
                        .map(Politics.Faction::id)
                        .toList());
        return new CampaignSnapshot(
                UUID.randomUUID().toString(),
                17L,
                "hero-1",
                improvements,
                CampaignSnapshot.RULE_SET_ID,
                CampaignSnapshot.RULE_SET_REVISION,
                CATALOGUE.catalogueSetId(),
                CATALOGUE.semanticFingerprint(),
                new GameDate(2927, 8, 13, 23),
                0,
                ContinuationKind.AWAITING_INPUT,
                Phase.WAITING,
                Context.RUNNING,
                "COMMAND_ROOM",
                120_000L,
                new OreAmounts(2, 3, 5, 7, 11, 13),
                10,
                1,
                6123,
                0,
                universe,
                List.of(),
                0L,
                seed.inventions(),
                0L,
                new StrategicState(seed.politics(), forces, seed.records(), RetainedEconomyState.empty()));
    }

    private static CampaignSnapshot withImprovements(CampaignSnapshot base, ImprovementSelections improvements) {
        return new CampaignSnapshot(
                base.campaignId(),
                base.capturedRevision(),
                base.heroId(),
                improvements,
                base.ruleSetId(),
                base.ruleSetRevision(),
                base.catalogueSetId(),
                base.catalogueFingerprint(),
                base.date(),
                base.opportunityCounter(),
                base.continuation(),
                base.admittedPhase(),
                base.admittedContext(),
                base.activeScreen(),
                base.credits(),
                base.homeOres(),
                base.productionRate(),
                base.storyGrade(),
                base.sampledDeadline(),
                base.elapsedHours(),
                base.universe(),
                base.facilities(),
                base.facilityAllocatorLastSequence(),
                base.inventions(),
                base.noticeAllocatorLastSequence(),
                base.strategic());
    }

    private record Mutation(String from, String to) {}

    private static byte[] rechecksum(byte[] original, Mutation mutation) {
        String changed = new String(original, StandardCharsets.UTF_8);
        assertThat(changed).contains(mutation.from());
        changed = changed.replace(mutation.from(), mutation.to());
        int shaIdx = changed.lastIndexOf(",\"sha256\":\"");
        assertThat(shaIdx).isPositive();
        String oldSha = changed.substring(shaIdx + ",\"sha256\":\"".length(), shaIdx + ",\"sha256\":\"".length() + 64);
        String canonicalWithoutSha = changed.substring(0, shaIdx) + "}";
        String newSha;
        try {
            byte[] digest =
                    MessageDigest.getInstance("SHA-256").digest(canonicalWithoutSha.getBytes(StandardCharsets.UTF_8));
            newSha = HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
        return changed.replace(oldSha, newSha).getBytes(StandardCharsets.UTF_8);
    }
}
