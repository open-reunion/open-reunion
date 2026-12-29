package org.openreunion.initialisation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.technology.InventionDefinition;
import org.openreunion.definitions.technology.ResearchRequirement;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaAdmissionResult;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.HeroId;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.random.ReunionLcg32;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.time.GameDate;

class CampaignInitialiserTest {
    @TempDir
    Path root;

    @Test
    @DisplayName(
            "CampaignInitialiser applies seed defaults, loads SAVE/INIT facilities, and consumes exactly one deadline draw")
    void initialisesCampaignWithExpectedDefaultsAndSingleDraw() throws IOException {
        byte[] initBytes = initBytes(2, 1, 5);
        AdmittedMediaSet media = admitInit(initBytes);
        DefinitionCatalogue catalogue = CoreTestCatalogues.minimal();
        NewGameSeed seed = CoreTestCatalogues.standardSeed(catalogue);
        var improvements = ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true);
        var randomA = new ReunionLcg32(123456L);
        var randomB = new ReunionLcg32(999999L);

        var campaignA = CampaignInitialiser.initialise(catalogue, seed, media, HeroId.HERO_ONE, improvements, randomA);
        var campaignB = CampaignInitialiser.initialise(catalogue, seed, media, HeroId.HERO_TWO, improvements, randomB);

        assertThat(campaignA.campaignId()).isNotEqualTo(campaignB.campaignId());
        assertThat(campaignA.hero()).isEqualTo(HeroId.HERO_ONE);
        assertThat(campaignB.hero()).isEqualTo(HeroId.HERO_TWO);
        assertThat(campaignA.frozenImprovements()).isEqualTo(improvements);
        assertThat(campaignA.initialDate()).isEqualTo(new GameDate(2927, 8, 13, 23));
        assertThat(campaignA.initialCounter()).isZero();
        assertThat(campaignA.credits()).isEqualTo(120_000L);
        assertThat(campaignA.homeOres()).isEqualTo(OreAmounts.ZERO);
        assertThat(campaignA.productionRate()).isEqualTo(10);
        assertThat(campaignA.storyGrade()).isEqualTo(1);
        assertThat(campaignA.facilities().size()).isEqualTo(2);

        assertThat(randomA.drawCount()).isEqualTo(1L);
        assertThat(randomB.drawCount()).isEqualTo(1L);
        assertThat(campaignA.sampledDeadline()).isBetween(6000, 6399);
        assertThat(campaignB.sampledDeadline()).isBetween(6000, 6399);

        assertThat(campaignA.strategic().records().colonies()).isNotEmpty();
        assertThat(campaignA.strategic().politics().ownership()).isNotEmpty();
        assertThat(campaignA.strategic().records().candidateMemory()).isNotEmpty();
        assertThat(campaignA.strategic().economy().storyClocks().jaanosianSosTimer())
                .isEqualTo(campaignA.sampledDeadline());

        var techCatalogue = CoreTestCatalogues.override(CoreTestCatalogues.standard())
                .withInvention(new InventionDefinition(
                        new InventionId("nuclear-generator"),
                        new ResearchRequirement(0, new DisciplineLevels(0, 0, 0, 0))))
                .withInvention(new InventionDefinition(
                        new InventionId("miner-droid"), new ResearchRequirement(200, new DisciplineLevels(0, 1, 1, 0))))
                .withInvention(new InventionDefinition(
                        new InventionId("satellite"), new ResearchRequirement(140, new DisciplineLevels(1, 1, 1, 0))))
                .withInvention(new InventionDefinition(
                        new InventionId("satellite-carrier"),
                        new ResearchRequirement(270, new DisciplineLevels(1, 2, 2, 0))))
                .build();
        var techSeed = CoreTestCatalogues.standardSeed(techCatalogue);
        var techCampaign = CampaignInitialiser.initialiseSeed(
                techCatalogue, techSeed, campaignA.facilities(), HeroId.HERO_ONE, improvements, new ReunionLcg32(77L));
        assertThat(techCampaign.technology().knowledge(new InventionId("nuclear-generator")))
                .isEqualTo(ResearchKnowledge.DONE);
        assertThat(techCampaign.technology().knowledge(new InventionId("miner-droid")))
                .isEqualTo(ResearchKnowledge.FOR_ANALYSIS);
        assertThat(techCampaign.technology().knowledge(new InventionId("satellite")))
                .isEqualTo(ResearchKnowledge.AVAILABLE);
        assertThat(techCampaign.technology().knowledge(new InventionId("satellite-carrier")))
                .isEqualTo(ResearchKnowledge.UNKNOWN);
    }

    @Test
    @DisplayName("CampaignInitialiser rejects null or mismatched NewGameSeed inputs cleanly")
    void rejectsNullOrIncompatibleSeed() throws IOException {
        AdmittedMediaSet media = admitInit(initBytes(1, 1, 5));
        DefinitionCatalogue minimal = CoreTestCatalogues.minimal();
        DefinitionCatalogue other = CoreTestCatalogues.override(minimal)
                .withFingerprint("f".repeat(64))
                .build();
        NewGameSeed otherSeed = CoreTestCatalogues.standardSeed(other);

        assertThatThrownBy(() -> CampaignInitialiser.initialise(
                        minimal, null, media, HeroId.HERO_ONE, ImprovementSelections.allOff(), new ReunionLcg32(1L)))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> CampaignInitialiser.initialise(
                        minimal,
                        otherSeed,
                        media,
                        HeroId.HERO_ONE,
                        ImprovementSelections.allOff(),
                        new ReunionLcg32(1L)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Removing INIT after admission preserves facilities and the seeded random sequence")
    void retainsInit() throws IOException {
        var media = admitInit(initBytes(1, 1, 5));
        DefinitionCatalogue catalogue = CoreTestCatalogues.minimal();
        NewGameSeed seed = CoreTestCatalogues.standardSeed(catalogue);
        var before = new ReunionLcg32(42L);
        var expected = CampaignInitialiser.initialise(
                catalogue, seed, media, HeroId.HERO_ONE, ImprovementSelections.allOff(), before);
        Files.delete(root.resolve("SAVE/INIT"));
        var after = new ReunionLcg32(42L);
        var actual = CampaignInitialiser.initialise(
                catalogue, seed, media, HeroId.HERO_ONE, ImprovementSelections.allOff(), after);
        assertThat(actual.facilities().orderedEntries())
                .isEqualTo(expected.facilities().orderedEntries());
        assertThat(after.drawCount()).isEqualTo(before.drawCount());
    }

    private AdmittedMediaSet admitInit(byte[] bytes) throws IOException {
        Files.createDirectories(root.resolve("SAVE"));
        Files.write(root.resolve("SAVE/INIT"), bytes);
        var spec = new MediaRecipe.RequiredMember(
                "data.initial-facilities", "SAVE/INIT", bytes.length, MediaAdmission.sha256Hex(bytes));
        var recipe = new MediaRecipe("synthetic-init", 1, "test", 10, List.of(spec));
        var admission = (MediaAdmissionResult.Admitted) MediaAdmission.admit(root, recipe);
        return admission.mediaSet();
    }

    private static byte[] initBytes(int count, int type, int planet) {
        var bytes = ByteBuffer.allocate(14_002).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putShort((short) count);
        for (int i = 0; i < count; i++) {
            bytes.put(new byte[] {(byte) type, 1, (byte) planet, (byte) i, 23, 14, 4, (byte) 250, 0});
            bytes.putShort((short) 201).putShort((short) 121).put((byte) 87);
        }
        return bytes.array();
    }
}
