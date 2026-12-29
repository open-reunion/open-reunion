package org.openreunion.headless;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.model.HeroId;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveSlotSummary;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.testing.bundled.InMemorySaveStorage;

class InMemorySaveStorageTest {

    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();

    @Test
    @DisplayName("InMemorySaveStorage matches FileSaveStorage encoded bytes, SHA-256 digest, and decoded snapshot")
    void matchesFileSaveStorageEncodingAndRoundTrip(@TempDir Path tempDir) throws Exception {
        var inMemory = new InMemorySaveStorage();
        var onDisk = new FileSaveStorage(tempDir.resolve("saves"));
        CampaignSnapshot snapshot = captureOpeningSnapshot(true, false);

        var slot = new SaveSlot.ManualSlot(3);
        SaveStorage.WriteResult memWrite = inMemory.write(slot, SaveKind.MANUAL, snapshot);
        SaveStorage.WriteResult diskWrite = onDisk.write(slot, SaveKind.MANUAL, snapshot);

        assertThat(memWrite).isInstanceOf(SaveStorage.WriteResult.Written.class);
        assertThat(diskWrite).isInstanceOf(SaveStorage.WriteResult.Written.class);
        var memWritten = (SaveStorage.WriteResult.Written) memWrite;
        var diskWritten = (SaveStorage.WriteResult.Written) diskWrite;
        assertThat(memWritten.durabilityWarning()).isEmpty();
        assertThat(memWritten.sha256()).isEqualTo(diskWritten.sha256());

        byte[] memBytes = inMemory.rawBytes(slot).orElseThrow();
        byte[] diskBytes = Files.readAllBytes(tempDir.resolve("saves").resolve("slot-03.json"));
        assertThat(memBytes).isEqualTo(diskBytes);

        SaveStorage.LoadResult loaded = inMemory.read(slot, CATALOGUE);
        assertThat(loaded).isInstanceOf(SaveStorage.LoadResult.Loaded.class);
        var decoded = (SaveStorage.LoadResult.Loaded) loaded;
        assertThat(decoded.kind()).isEqualTo(SaveKind.MANUAL);
        assertThat(decoded.sha256()).isEqualTo(memWritten.sha256());
        assertThat(decoded.snapshot()).isEqualTo(snapshot);
    }

    @Test
    @DisplayName(
            "listSummaries returns 1..12 manual slots then rolling slot across Empty, Occupied, and Corrupt states")
    void listsOrderedSummariesAcrossEmptyOccupiedAndCorruptStates() {
        var storage = new InMemorySaveStorage();
        CampaignSnapshot snapshot = captureOpeningSnapshot(true, false);

        List<SaveSlotSummary> initial = storage.listSummaries(CATALOGUE);
        assertThat(initial).hasSize(SaveSlot.ManualSlot.MAX_SLOT + 1);
        for (int i = 0; i < SaveSlot.ManualSlot.MAX_SLOT; i++) {
            assertThat(initial.get(i)).isEqualTo(new SaveSlotSummary.Empty(new SaveSlot.ManualSlot(i + 1)));
        }
        assertThat(initial.getLast()).isEqualTo(new SaveSlotSummary.Empty(new SaveSlot.RollingSlot()));

        var manual2 = new SaveSlot.ManualSlot(2);
        var manual5 = new SaveSlot.ManualSlot(5);
        var rolling = new SaveSlot.RollingSlot();
        assertThat(storage.write(manual2, SaveKind.MANUAL, snapshot))
                .isInstanceOf(SaveStorage.WriteResult.Written.class);
        assertThat(storage.write(rolling, SaveKind.AUTOSAVE, snapshot))
                .isInstanceOf(SaveStorage.WriteResult.Written.class);
        storage.putRawJson(manual5, "{corrupt-json");

        List<SaveSlotSummary> populated = storage.listSummaries(CATALOGUE);
        assertThat(populated.get(1)).isInstanceOfSatisfying(SaveSlotSummary.Occupied.class, occupied -> {
            assertThat(occupied.slot()).isEqualTo(manual2);
            assertThat(occupied.kind()).isEqualTo(SaveKind.MANUAL);
            assertThat(occupied.heroId()).isEqualTo(snapshot.heroId());
            assertThat(occupied.credits()).isEqualTo(snapshot.credits());
            assertThat(occupied.capturedRevision()).isEqualTo(snapshot.capturedRevision());
            assertThat(occupied.activeScreen()).isEqualTo(snapshot.activeScreen());
        });
        assertThat(populated.get(4)).isInstanceOfSatisfying(SaveSlotSummary.Corrupt.class, corrupt -> {
            assertThat(corrupt.slot()).isEqualTo(manual5);
            assertThat(corrupt.detail()).isNotBlank();
        });
        assertThat(populated.getLast()).isInstanceOfSatisfying(SaveSlotSummary.Occupied.class, occupied -> {
            assertThat(occupied.slot()).isEqualTo(rolling);
            assertThat(occupied.kind()).isEqualTo(SaveKind.AUTOSAVE);
        });

        storage.invalidateSummaries();
        storage.remove(manual5);
        assertThat(storage.hasSlot(manual5)).isFalse();
        assertThat(storage.listSummaries(CATALOGUE).get(4)).isEqualTo(new SaveSlotSummary.Empty(manual5));
    }

    @Test
    @DisplayName(
            "read and write enforce negative paths for empty slots, corrupt payloads, byte-budget overflows, and invalid save kinds")
    void enforcesNegativePathsAcrossReadAndWrite() {
        var storage = new InMemorySaveStorage();
        var emptySlot = new SaveSlot.ManualSlot(4);
        assertThat(storage.read(emptySlot, CATALOGUE))
                .isInstanceOfSatisfying(
                        SaveStorage.LoadResult.Failed.class,
                        failed -> assertThat(failed.detail()).contains("Unable to read save slot: empty slot"));

        var corruptSlot = new SaveSlot.ManualSlot(6);
        storage.putRawJson(corruptSlot, "{corrupt-json");
        assertThat(storage.read(corruptSlot, CATALOGUE))
                .isInstanceOfSatisfying(
                        SaveStorage.LoadResult.Failed.class,
                        failed -> assertThat(failed.detail()).contains("Invalid native save:"));

        var oversizedSlot = new SaveSlot.ManualSlot(7);
        storage.putRawBytes(oversizedSlot, new byte[JsonBudget.NATIVE_SAVE.maxBytes() + 1]);
        assertThat(storage.read(oversizedSlot, CATALOGUE))
                .isEqualTo(new SaveStorage.LoadResult.Failed("Unable to read save slot: IOException"));
        assertThat(storage.listSummaries(CATALOGUE).get(6))
                .isEqualTo(new SaveSlotSummary.Corrupt(oversizedSlot, "Unable to read save slot: IOException"));

        CampaignSnapshot autosaveOffSnapshot = captureOpeningSnapshot(false, false);
        assertThat(storage.write(new SaveSlot.RollingSlot(), SaveKind.AUTOSAVE, autosaveOffSnapshot))
                .isInstanceOfSatisfying(
                        SaveStorage.WriteResult.Failed.class,
                        failed -> assertThat(failed.detail()).contains("Failed to encode native save:"));
    }

    @Test
    @DisplayName(
            "listSummaries reuses cached summaries per catalogue and invalidates on write, putRawBytes, remove, invalidateSummaries, or catalogue swap")
    void cachesAndInvalidatesSummariesAcrossMutationsAndCatalogues() {
        var storage = new InMemorySaveStorage();
        CampaignSnapshot initialSnapshot = captureOpeningSnapshot(true, false);
        CampaignSnapshot modifiedSnapshot = captureOpeningSnapshot(true, true);
        var slot1 = new SaveSlot.ManualSlot(1);
        assertThat(storage.write(slot1, SaveKind.MANUAL, initialSnapshot))
                .isInstanceOf(SaveStorage.WriteResult.Written.class);

        SaveSlotSummary first = storage.listSummaries(CATALOGUE).getFirst();
        SaveSlotSummary cached = storage.listSummaries(CATALOGUE).getFirst();
        assertThat(cached).isSameAs(first);

        storage.invalidateSummaries();
        SaveSlotSummary afterInvalidate = storage.listSummaries(CATALOGUE).getFirst();
        assertThat(afterInvalidate).isEqualTo(first).isNotSameAs(first);

        assertThat(storage.write(slot1, SaveKind.MANUAL, modifiedSnapshot))
                .isInstanceOf(SaveStorage.WriteResult.Written.class);
        SaveSlotSummary afterWrite = storage.listSummaries(CATALOGUE).getFirst();
        assertThat(afterWrite).isInstanceOfSatisfying(SaveSlotSummary.Occupied.class, occupied -> {
            assertThat(occupied.credits()).isEqualTo(modifiedSnapshot.credits());
            assertThat(occupied.capturedRevision()).isEqualTo(modifiedSnapshot.capturedRevision());
        });

        DefinitionCatalogue distinctCatalogue = DefinitionCatalogueLoader.loadDefault();
        assertThat(distinctCatalogue).isNotSameAs(CATALOGUE);
        SaveSlotSummary withOtherCatalogue =
                storage.listSummaries(distinctCatalogue).getFirst();
        assertThat(withOtherCatalogue).isEqualTo(afterWrite).isNotSameAs(afterWrite);
        assertThat(storage.listSummaries(distinctCatalogue).getFirst()).isSameAs(withOtherCatalogue);

        storage.putRawJson(slot1, "{corrupt");
        assertThat(storage.listSummaries(distinctCatalogue).getFirst()).isInstanceOf(SaveSlotSummary.Corrupt.class);

        storage.remove(slot1);
        assertThat(storage.listSummaries(distinctCatalogue).getFirst()).isEqualTo(new SaveSlotSummary.Empty(slot1));
    }

    @Test
    @DisplayName("Public InMemorySaveStorage methods reject null arguments explicitly")
    void rejectsNullArgumentsExplicitly() {
        var storage = new InMemorySaveStorage();
        CampaignSnapshot snapshot = captureOpeningSnapshot(true, false);
        var slot = new SaveSlot.ManualSlot(1);

        assertThatNullPointerException().isThrownBy(() -> storage.write(null, SaveKind.MANUAL, snapshot));
        assertThatNullPointerException().isThrownBy(() -> storage.write(slot, null, snapshot));
        assertThatNullPointerException().isThrownBy(() -> storage.write(slot, SaveKind.MANUAL, null));
        assertThatNullPointerException().isThrownBy(() -> storage.read(null, CATALOGUE));
        assertThatNullPointerException().isThrownBy(() -> storage.read(slot, null));
        assertThatNullPointerException().isThrownBy(() -> storage.listSummaries(null));
        assertThatNullPointerException().isThrownBy(() -> storage.rawBytes(null));
        assertThatNullPointerException().isThrownBy(() -> storage.rawJson(null));
        assertThatNullPointerException().isThrownBy(() -> storage.hasSlot(null));
        assertThatNullPointerException().isThrownBy(() -> storage.putRawBytes(null, new byte[0]));
        assertThatNullPointerException().isThrownBy(() -> storage.putRawBytes(slot, null));
        assertThatNullPointerException().isThrownBy(() -> storage.putRawJson(null, "{}"));
        assertThatNullPointerException().isThrownBy(() -> storage.putRawJson(slot, null));
        assertThatNullPointerException().isThrownBy(() -> storage.remove(null));
    }

    @Test
    @DisplayName("rawBytes, putRawBytes, and copy isolate stored slot byte arrays from caller mutation")
    void enforcesDefensiveCopiesAcrossRawBytesAndCopy() {
        var source = new InMemorySaveStorage();
        CampaignSnapshot snapshot = captureOpeningSnapshot(true, false);
        var slot1 = new SaveSlot.ManualSlot(1);
        var slot2 = new SaveSlot.ManualSlot(2);
        source.write(slot1, SaveKind.MANUAL, snapshot);

        byte[] leaked = source.rawBytes(slot1).orElseThrow();
        String expectedJson = source.rawJson(slot1).orElseThrow();
        leaked[0] = 'X';
        assertThat(source.rawJson(slot1)).contains(expectedJson);

        byte[] injected = expectedJson.getBytes(StandardCharsets.UTF_8);
        source.putRawBytes(slot2, injected);
        injected[0] = 'Z';
        assertThat(source.read(slot2, CATALOGUE)).isInstanceOf(SaveStorage.LoadResult.Loaded.class);

        InMemorySaveStorage clone = source.copy();
        source.remove(slot1);
        source.putRawJson(slot2, "{corrupt");

        assertThat(clone.hasSlot(slot1)).isTrue();
        assertThat(clone.read(slot1, CATALOGUE)).isInstanceOf(SaveStorage.LoadResult.Loaded.class);
        assertThat(clone.read(slot2, CATALOGUE)).isInstanceOf(SaveStorage.LoadResult.Loaded.class);
    }

    @Test
    @DisplayName(
            "Concurrent writers, readers, raw injectors, cloners, and summary listers maintain snapshot consistency across slots")
    void supportsConcurrentReadsWritesAndSummaries() throws Exception {
        var storage = new InMemorySaveStorage();
        CampaignSnapshot snapshotA = captureOpeningSnapshot(true, false);
        CampaignSnapshot snapshotB = captureOpeningSnapshot(true, true);
        assertThat(snapshotB.credits()).isLessThan(snapshotA.credits());
        assertThat(snapshotB.capturedRevision()).isGreaterThan(snapshotA.capturedRevision());

        var slot1 = new SaveSlot.ManualSlot(1);
        var slot2 = new SaveSlot.ManualSlot(2);
        var slot3 = new SaveSlot.ManualSlot(3);
        var rolling = new SaveSlot.RollingSlot();
        storage.write(slot1, SaveKind.MANUAL, snapshotA);
        storage.write(slot2, SaveKind.MANUAL, snapshotB);
        storage.write(rolling, SaveKind.AUTOSAVE, snapshotA);
        byte[] encodedA = storage.rawBytes(slot1).orElseThrow();

        int threads = 8;
        int iterations = 30;
        var ready = new CountDownLatch(threads);
        var start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                int worker = t;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    for (int i = 0; i < iterations; i++) {
                        int role = worker % 4;
                        if (role == 0) {
                            CampaignSnapshot chosen = (i % 2 == 0) ? snapshotA : snapshotB;
                            SaveSlot target = switch (i % 3) {
                                case 0 -> slot1;
                                case 1 -> slot2;
                                default -> rolling;
                            };
                            SaveKind kind =
                                    target instanceof SaveSlot.RollingSlot ? SaveKind.AUTOSAVE : SaveKind.MANUAL;
                            assertThat(storage.write(target, kind, chosen))
                                    .isInstanceOf(SaveStorage.WriteResult.Written.class);
                        } else if (role == 1) {
                            SaveSlot target = (i % 2 == 0) ? slot1 : slot2;
                            SaveStorage.LoadResult loaded = storage.read(target, CATALOGUE);
                            assertThat(loaded).isInstanceOfSatisfying(SaveStorage.LoadResult.Loaded.class, res -> {
                                assertThat(res.snapshot()).isIn(snapshotA, snapshotB);
                            });
                        } else if (role == 2) {
                            if (i % 5 == 0) {
                                storage.invalidateSummaries();
                            }
                            List<SaveSlotSummary> summaries = storage.listSummaries(CATALOGUE);
                            assertThat(summaries).hasSize(SaveSlot.ManualSlot.MAX_SLOT + 1);
                            assertThat(summaries.get(0)).isInstanceOfSatisfying(SaveSlotSummary.Occupied.class, occ -> {
                                CampaignSnapshot expected =
                                        occ.credits() == snapshotA.credits() ? snapshotA : snapshotB;
                                assertThat(occ.capturedRevision()).isEqualTo(expected.capturedRevision());
                                assertThat(occ.kind()).isEqualTo(SaveKind.MANUAL);
                            });
                            assertThat(summaries.getLast())
                                    .isInstanceOfSatisfying(SaveSlotSummary.Occupied.class, occ -> {
                                        CampaignSnapshot expected =
                                                occ.credits() == snapshotA.credits() ? snapshotA : snapshotB;
                                        assertThat(occ.capturedRevision()).isEqualTo(expected.capturedRevision());
                                        assertThat(occ.kind()).isEqualTo(SaveKind.AUTOSAVE);
                                    });
                        } else {
                            if (i % 3 == 0) {
                                storage.putRawBytes(slot3, encodedA);
                            } else if (i % 3 == 1) {
                                storage.putRawJson(slot3, "{corrupt");
                            } else {
                                storage.remove(slot3);
                            }
                            InMemorySaveStorage snapshotCopy = storage.copy();
                            assertThat(snapshotCopy.listSummaries(CATALOGUE)).hasSize(SaveSlot.ManualSlot.MAX_SLOT + 1);
                        }
                    }
                    return null;
                }));
            }
            ready.await();
            start.countDown();
            for (Future<?> future : futures) {
                future.get();
            }
        }
    }

    private static CampaignSnapshot captureOpeningSnapshot(boolean autosaveEnabled, boolean hireDeveloper) {
        var captureStorage = new InMemorySaveStorage();
        ImprovementSelections improvements = autosaveEnabled
                ? ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true)
                : ImprovementSelections.allOff();
        PlaySession session = PlaySession.forSyntheticTesting(
                CATALOGUE, NewGameSeedLoader.loadStandard(CATALOGUE), improvements, 77L, captureStorage);
        submit(session, new GameCommand.OpenNewGameSetup());
        submit(session, new GameCommand.AdvanceFromNewGameSetup());
        submit(session, new GameCommand.SelectHero(HeroId.HERO_ONE));
        if (hireDeveloper) {
            submit(session, new GameCommand.OpenPersonnel());
            submit(session, new GameCommand.HireCandidate("thomas-dempsey"));
        }
        submit(session, new GameCommand.OpenCampaignDisk());
        submit(session, new GameCommand.RequestSave(SaveSlot.ManualSlot.MAX_SLOT, "capture"));
        var read = captureStorage.read(new SaveSlot.ManualSlot(SaveSlot.ManualSlot.MAX_SLOT), CATALOGUE);
        assertThat(read).isInstanceOf(SaveStorage.LoadResult.Loaded.class);
        return ((SaveStorage.LoadResult.Loaded) read).snapshot();
    }

    private static void submit(PlaySession session, GameCommand command) {
        var outcome =
                session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, command));
        assertThat(outcome.status()).isEqualTo(CommandStatus.APPLIED);
    }
}
