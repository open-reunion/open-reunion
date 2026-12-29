package org.openreunion.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.model.HeroId;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.testing.CoreTestCatalogues;
import org.openreunion.testing.SnapshotSaveStorage;
import org.openreunion.time.OpportunityGate.ClockGesture;
import org.openreunion.time.OpportunityGate.Phase;

class PlaySessionLoadEntropyTest {
    private static final DefinitionCatalogue CATALOGUE = CoreTestCatalogues.campaign();
    private static final SaveSlot FIRST_SLOT = new SaveSlot.ManualSlot(1);

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Two synthetic sessions with the same campaign seed produce identical post-load RNG states and hourly outcomes")
    void syntheticSessionsShareDeterministicPostLoadState() {
        var seed = CoreTestCatalogues.standardSeed(CATALOGUE);
        var storage = new SnapshotSaveStorage();
        var writer = PlaySession.forSyntheticTesting(CATALOGUE, seed, ImprovementSelections.allOff(), 99L, storage);
        startCampaign(writer);
        applied(writer, new GameCommand.RequestSave(1, "baseline"));

        var first = PlaySession.forSyntheticTesting(CATALOGUE, seed, ImprovementSelections.allOff(), 17L, storage);
        var second = PlaySession.forSyntheticTesting(CATALOGUE, seed, ImprovementSelections.allOff(), 17L, storage);
        applied(first, new GameCommand.OpenEntryDisk());
        applied(second, new GameCommand.OpenEntryDisk());
        applied(first, new GameCommand.LoadSave(FIRST_SLOT));
        applied(second, new GameCommand.LoadSave(FIRST_SLOT));

        long firstLoadedRng = first.campaignDiagnostics().orElseThrow().randomState();
        long secondLoadedRng = second.campaignDiagnostics().orElseThrow().randomState();
        assertThat(firstLoadedRng).isEqualTo(secondLoadedRng).isNotEqualTo(17L);

        advanceOneHour(first);
        advanceOneHour(second);
        assertThat(first.campaignDiagnostics().orElseThrow().randomState())
                .isEqualTo(second.campaignDiagnostics().orElseThrow().randomState());
        assertThat(first.projection().campaign())
                .usingRecursiveComparison()
                .ignoringFields("campaignId")
                .isEqualTo(second.projection().campaign());
    }

    @Test
    @DisplayName(
            "Consecutive LoadSave calls within one synthetic session advance load entropy deterministically to distinct values")
    void consecutiveSyntheticLoadsAdvanceDeterministicallyToDistinctStates() {
        var seed = CoreTestCatalogues.standardSeed(CATALOGUE);
        var storage = new SnapshotSaveStorage();
        var writer = PlaySession.forSyntheticTesting(CATALOGUE, seed, ImprovementSelections.allOff(), 5L, storage);
        startCampaign(writer);
        applied(writer, new GameCommand.RequestSave(1, "repeat"));

        var sessionA = PlaySession.forSyntheticTesting(CATALOGUE, seed, ImprovementSelections.allOff(), 42L, storage);
        var sessionB = PlaySession.forSyntheticTesting(CATALOGUE, seed, ImprovementSelections.allOff(), 42L, storage);
        List<Long> statesA = loadThreeTimes(sessionA);
        List<Long> statesB = loadThreeTimes(sessionB);

        assertThat(Set.copyOf(statesA)).hasSize(3);
        assertThat(statesA).containsExactlyElementsOf(statesB);
    }

    @Test
    @DisplayName("Production PlaySession.create continues to draw independent host entropy on LoadSave")
    void productionCreateUsesIndependentHostEntropyOnLoad() throws IOException {
        byte[] picture = {1, 2, 3};
        byte[] initData = {4, 5, 6};
        Path mediaRoot = createValidMedia(picture, initData);
        MediaRecipe recipe = customRecipe(picture, initData);
        var prefs = ApplicationPreferences.defaults().withMediaDirectory(mediaRoot);
        var seed = CoreTestCatalogues.standardSeed(CATALOGUE);
        var storage = new SnapshotSaveStorage();

        var writer = PlaySession.forSyntheticTesting(CATALOGUE, seed, ImprovementSelections.allOff(), 3L, storage);
        startCampaign(writer);
        applied(writer, new GameCommand.RequestSave(1, "host-entropy"));

        Set<Long> loadedStates = new HashSet<>();
        for (int i = 0; i < 4; i++) {
            var production = PlaySession.create(CATALOGUE, seed, prefs, recipe, storage);
            applied(production, new GameCommand.OpenEntryDisk());
            applied(production, new GameCommand.LoadSave(FIRST_SLOT));
            loadedStates.add(production.campaignDiagnostics().orElseThrow().randomState());
        }
        assertThat(loadedStates).hasSizeGreaterThan(1);
    }

    @Test
    @DisplayName(
            "Unsigned 32-bit boundary seeds and synthetic forPositionedNoticeTesting remain deterministic across LoadSave")
    void boundarySeedsAndPositionedNoticeSyntheticTestingAreDeterministic() {
        var seed = CoreTestCatalogues.standardSeed(CATALOGUE);
        var storage = new SnapshotSaveStorage();
        var writer = PlaySession.forSyntheticTesting(CATALOGUE, seed, ImprovementSelections.allOff(), 1L, storage);
        startCampaign(writer);
        applied(writer, new GameCommand.RequestSave(1, "boundary"));

        for (long boundarySeed : List.of(0L, 0xFFFF_FFFFL)) {
            var a = PlaySession.forPositionedNoticeTesting(
                    CATALOGUE, seed, ImprovementSelections.allOff(), boundarySeed, storage);
            var b = PlaySession.forPositionedNoticeTesting(
                    CATALOGUE, seed, ImprovementSelections.allOff(), boundarySeed, storage);
            applied(a, new GameCommand.OpenEntryDisk());
            applied(b, new GameCommand.OpenEntryDisk());
            applied(a, new GameCommand.LoadSave(FIRST_SLOT));
            applied(b, new GameCommand.LoadSave(FIRST_SLOT));
            assertThat(a.campaignDiagnostics().orElseThrow().randomState())
                    .isEqualTo(b.campaignDiagnostics().orElseThrow().randomState());
        }
    }

    @Test
    @DisplayName("forSyntheticTesting rejects campaign seeds outside the unsigned 32-bit range")
    void syntheticTestingRejectsOutOfRangeCampaignSeeds() {
        var seed = CoreTestCatalogues.standardSeed(CATALOGUE);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> PlaySession.forSyntheticTesting(
                        CATALOGUE, seed, ImprovementSelections.allOff(), -1L, SaveStorage.unavailable()));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> PlaySession.forSyntheticTesting(
                        CATALOGUE, seed, ImprovementSelections.allOff(), 0x1_0000_0000L, SaveStorage.unavailable()));
    }

    private static List<Long> loadThreeTimes(PlaySession session) {
        List<Long> states = new ArrayList<>();
        applied(session, new GameCommand.OpenEntryDisk());
        applied(session, new GameCommand.LoadSave(FIRST_SLOT));
        states.add(session.campaignDiagnostics().orElseThrow().randomState());
        for (int i = 0; i < 2; i++) {
            applied(session, new GameCommand.OpenCampaignDisk());
            applied(session, new GameCommand.LoadSave(FIRST_SLOT));
            states.add(session.campaignDiagnostics().orElseThrow().randomState());
        }
        return states;
    }

    private static void startCampaign(PlaySession session) {
        applied(session, new GameCommand.OpenNewGameSetup());
        applied(session, new GameCommand.AdvanceFromNewGameSetup());
        applied(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
    }

    private static void advanceOneHour(PlaySession session) {
        applied(session, new GameCommand.BoostClock(ClockGesture.LEFT_RELEASED));
        applied(session, new GameCommand.AdvanceOpportunity(Phase.WAITING));
    }

    private static CommandOutcome applied(PlaySession session, GameCommand command) {
        var outcome =
                session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, command));
        assertThat(outcome.status())
                .as("command=%s reason=%s detail=%s", command, outcome.reason(), outcome.detail())
                .isEqualTo(CommandStatus.APPLIED);
        return outcome;
    }

    private Path createValidMedia(byte[] picBytes, byte[] initBytes) throws IOException {
        Path root = tempDir.resolve("media");
        Files.createDirectories(root.resolve("GRAFIKA"));
        Files.createDirectories(root.resolve("SAVE"));
        Files.write(root.resolve("GRAFIKA/OPTIONS.PIC"), picBytes);
        Files.write(root.resolve("SAVE/INIT"), initBytes);
        return root;
    }

    private static MediaRecipe customRecipe(byte[] picBytes, byte[] initBytes) {
        return new MediaRecipe(
                "test-entry",
                1,
                "test-edition",
                4096,
                List.of(
                        new MediaRecipe.RequiredMember(
                                "scene.entry-menu",
                                "GRAFIKA/OPTIONS.PIC",
                                picBytes.length,
                                MediaAdmission.sha256Hex(picBytes)),
                        new MediaRecipe.RequiredMember(
                                "data.initial-facilities",
                                "SAVE/INIT",
                                initBytes.length,
                                MediaAdmission.sha256Hex(initBytes))));
    }
}
