package org.openreunion.testing.bundled;

import java.util.Objects;
import java.util.function.Consumer;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.save.NativeSaveCodec;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.testing.CampaignSnapshotFixture;

/**
 * Shared test entrypoints over bundled Open Reunion definitions and {@link NewGameSeed}, replacing raw JSON map
 * patchers with typed {@link CampaignSnapshotFixture} mutations round-tripped through {@link NativeSaveCodec}.
 */
public final class BundledCampaignFixtures {
    private static final DefinitionCatalogue DEFAULT_CATALOGUE = DefinitionCatalogueLoader.loadDefault();
    private static final NewGameSeed DEFAULT_SEED = NewGameSeedLoader.loadStandard(DEFAULT_CATALOGUE);

    private BundledCampaignFixtures() {}

    /** Returns the cached immutable default {@link DefinitionCatalogue}. */
    public static DefinitionCatalogue catalogue() {
        return DEFAULT_CATALOGUE;
    }

    /** Returns the cached immutable standard {@link NewGameSeed}. */
    public static NewGameSeed standardSeed() {
        return DEFAULT_SEED;
    }

    /** Saves to slot 1, mutates the decoded snapshot via {@link CampaignSnapshotFixture}, re-encodes, and reloads. */
    public static void mutateAndReloadSlot1(
            PlaySession session, SaveStorage storage, String requestId, Consumer<CampaignSnapshotFixture> mutator) {
        mutateAndReloadSlot1(session, storage, DEFAULT_CATALOGUE, requestId, mutator);
    }

    /**
     * Saves to slot 1, mutates the decoded snapshot via {@link CampaignSnapshotFixture}, verifies a full
     * {@link NativeSaveCodec} round-trip, writes slot 1, and reloads it into {@code session}.
     */
    public static void mutateAndReloadSlot1(
            PlaySession session,
            SaveStorage storage,
            DefinitionCatalogue catalogue,
            String requestId,
            Consumer<CampaignSnapshotFixture> mutator) {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(storage, "storage");
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(requestId, "requestId");
        Objects.requireNonNull(mutator, "mutator");

        var slot1 = new SaveSlot.ManualSlot(1);
        dispatchApplied(session, new GameCommand.OpenCampaignDisk());
        dispatchApplied(session, new GameCommand.RequestSave(1, requestId));
        SaveStorage.LoadResult loadResult = storage.read(slot1, catalogue);
        if (!(loadResult instanceof SaveStorage.LoadResult.Loaded loaded)) {
            throw new AssertionError("Expected slot 1 to be readable after RequestSave, got " + loadResult);
        }
        CampaignSnapshot mutated = CampaignSnapshotFixture.mutate(loaded.snapshot(), mutator);
        byte[] encoded = NativeSaveCodec.encode(SaveKind.MANUAL, mutated);
        CampaignSnapshot roundTripped =
                NativeSaveCodec.decode(encoded, catalogue).snapshot();
        SaveStorage.WriteResult writeResult = storage.write(slot1, SaveKind.MANUAL, roundTripped);
        if (!(writeResult instanceof SaveStorage.WriteResult.Written)) {
            throw new AssertionError("Expected slot 1 write to succeed, got " + writeResult);
        }
        dispatchApplied(session, new GameCommand.OpenCampaignDisk());
        dispatchApplied(session, new GameCommand.LoadSave(slot1));
    }

    /** Dispatches {@code command} against {@code session} and throws if its status is not {@code APPLIED}. */
    public static CommandOutcome dispatchApplied(PlaySession session, GameCommand command) {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(command, "command");
        CommandOutcome outcome =
                session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, command));
        if (outcome.status() != CommandStatus.APPLIED) {
            throw new AssertionError(
                    "Expected APPLIED for " + command + ", got " + outcome.status() + ": " + outcome.detail());
        }
        return outcome;
    }
}
