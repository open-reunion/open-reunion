package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.headless.HeadlessCommandRunner;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.ParsedJsonObject;
import org.openreunion.io.json.StrictJson;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.model.HeroId;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveSlotSummary;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.preferences.MediaDirectoryPreference;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionHealth;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.command.RejectionReason;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.SaveRequestStatus;
import org.openreunion.testing.OriginalMediaTestPaths;

/**
 * Fast cross-OS verification in {@code :lwjgl3:test} covering headless CLI subprocess hygiene, CLI {@code --save-dir}
 * integration, OS path/CRLF handling, and {@link PlaySession} integration with {@link FileSaveStorage} across Linux,
 * Windows, and macOS CI runners.
 */
class CrossPlatformSessionAndCliParityTest {
    private static final DefinitionCatalogue CATALOGUE = DefinitionCatalogueLoader.loadDefault();

    @TempDir
    Path tempDir;

    @Test
    @DisplayName(
            "Headless CLI subprocess emits strict JSONL without stderr noise, rejects removed flags, and redacts user paths on all OSes")
    void headlessCliSubprocessEmitsCleanJsonlWithoutStderrOrUserPathDisclosure() throws Exception {
        Path missingMedia = tempDir.resolve("absent-media-dir");
        Path configDir = tempDir.resolve("config");
        Path saveDir = tempDir.resolve("saves");
        Path script = tempDir.resolve("commands.jsonl");
        Files.writeString(script, """
                {"command":"inspect"}
                {"command":"requestExit"}
                """, StandardCharsets.UTF_8);

        ProcessResult bootstrapRun = runHeadlessSubprocess(
                "bootstrap",
                List.of(
                        "--media-dir",
                        missingMedia.toString(),
                        "--config-dir",
                        configDir.toString(),
                        "--save-dir",
                        saveDir.toString(),
                        "--script",
                        script.toString()));

        assertThat(bootstrapRun.exitCode()).isZero();
        assertThat(bootstrapRun.stderr()).isEmpty();
        assertNoUserSpecificDisclosure(bootstrapRun.stdout());

        List<ParsedJsonObject> lines = parseJsonLines(bootstrapRun.stdout());
        assertThat(lines).hasSize(2);
        assertThat(lines.get(0).requireObject("mediaState").requireString("expectedRecipeId"))
                .isEqualTo(MediaManifestLoader.loadDefault().recipeId());
        assertThat(lines.get(1).requireString("activeScreen")).isEqualTo("EXITED");

        ProcessResult rejectedFlagRun = runHeadlessSubprocess("badflag", List.of("--test-synthetic-media"));
        assertThat(rejectedFlagRun.exitCode()).isEqualTo(2);
    }

    @Test
    @DisplayName(
            "Headless runner handles OS backslash path escaping, NUL-byte InvalidPathException, PreferencesPersistence persistence, and CRLF oversized-line recovery")
    void headlessRunnerHandlesOsPathEscapingNullPathsAndCrlfFraming() throws IOException {
        byte[] picBytes = "PIC".getBytes(StandardCharsets.UTF_8);
        byte[] initBytes = "INIT".getBytes(StandardCharsets.UTF_8);
        MediaRecipe recipe = new MediaRecipe(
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
        Path mediaRoot = tempDir.resolve("nested").resolve("media");
        Files.createDirectories(mediaRoot.resolve("GRAFIKA"));
        Files.createDirectories(mediaRoot.resolve("SAVE"));
        Files.write(mediaRoot.resolve("GRAFIKA/OPTIONS.PIC"), picBytes);
        Files.write(mediaRoot.resolve("SAVE/INIT"), initBytes);

        Path missingMedia = tempDir.resolve("missing").resolve("media");
        var prefStore = PreferencesPersistence.forFile(tempDir.resolve("prefs/preferences.json"));
        PlaySession session = PlaySession.create(
                CATALOGUE,
                NewGameSeedLoader.loadStandard(CATALOGUE),
                ApplicationPreferences.defaults(),
                recipe,
                SaveStorage.unavailable());

        String oversizedLine = "{\"command\":\"" + "a".repeat(JsonBudget.COMMAND_LINE.maxBytes() + 1024) + "\"}";
        String script = """
                {"command":"selectMediaDirectory","directory":"\\u0000bad"}\r
                {"command":"selectMediaDirectory","directory":"%s"}\r
                {"command":"selectMediaDirectory","directory":"%s"}\r
                %s\r
                {"command":"inspect"}\r
                {"command":"requestExit"}\r
                """.formatted(
                        missingMedia.toString().replace("\\", "\\\\"),
                        mediaRoot.toString().replace("\\", "\\\\"),
                        oversizedLine);

        var out = new StringWriter();
        int exitCode = HeadlessCommandRunner.run(
                new BufferedReader(new StringReader(script)), new PrintWriter(out), session, prefStore);
        assertThat(exitCode).isZero();

        List<ParsedJsonObject> responses = parseJsonLines(out.toString());
        assertThat(responses).hasSize(6);
        assertThat(responses.get(0).requireString("status")).isEqualTo("REJECTED");
        assertThat(responses.get(0).requireString("reason")).isEqualTo("INVALID_TARGET");
        assertThat(responses.get(1).requireString("status")).isEqualTo("REJECTED");
        assertThat(responses.get(1).requireString("reason")).isEqualTo("MEDIA_REJECTED");
        assertThat(responses.get(2).requireString("status")).isEqualTo("APPLIED");
        assertThat(responses.get(2).requireString("activeScreen")).isEqualTo("ENTRY_MENU");
        assertThat(prefStore.load().mediaDirectory())
                .isEqualTo(new MediaDirectoryPreference.Remembered(
                        mediaRoot.toAbsolutePath().normalize()));
        assertThat(responses.get(3).requireString("status")).isEqualTo("REJECTED");
        assertThat(responses.get(3).requireString("reason")).isEqualTo("INVALID_TARGET");
        assertThat(responses.get(3).requireString("detail")).contains("maximum budget");
        assertThat(responses.get(4).requireString("status")).isEqualTo("APPLIED");
        assertThat(responses.get(5).requireString("activeScreen")).isEqualTo("EXITED");
    }

    @Test
    @DisplayName(
            "PlaySession with FileSaveStorage persists manual/quick saves on disk, enumerates summaries, reloads cleanly, and isolates corrupt, symlink, and failed/unverified writes")
    void playSessionWithFileSaveStorageHandlesDiskSavesReloadCorruptAndSymlinkContainment() throws IOException {
        Path saveDir = tempDir.resolve("saves");
        var storage = new ControllableDiskStorage(saveDir);
        ImprovementSelections improvements = ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true);
        PlaySession source = PlaySession.forSyntheticTesting(
                CATALOGUE, NewGameSeedLoader.loadStandard(CATALOGUE), improvements, 77L, storage);

        assertThat(submit(source, new GameCommand.OpenNewGameSetup()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(source, new GameCommand.AdvanceFromNewGameSetup()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(source, new GameCommand.SelectHero(HeroId.HERO_ONE)).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(source, new GameCommand.QuickSave()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(source, new GameCommand.OpenCampaignDisk()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(source, new GameCommand.RequestSave(1, "s1")).status())
                .isEqualTo(CommandStatus.APPLIED);

        Path autosaveFile = saveDir.resolve("autosave.json");
        Path slot1File = saveDir.resolve("slot-01.json");
        assertThat(autosaveFile).isRegularFile();
        assertThat(slot1File).isRegularFile();
        byte[] originalSlot1Bytes = Files.readAllBytes(slot1File);

        assertThat(submit(source, new GameCommand.OpenCampaignDisk()).status()).isEqualTo(CommandStatus.APPLIED);
        storage.setNextMode(ControllableDiskStorage.Mode.FAIL);
        CommandOutcome failedWrite = submit(source, new GameCommand.RequestSave(1, "fail-req"));
        assertThat(failedWrite.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(failedWrite.reason()).isEqualTo(RejectionReason.SAVE_FAILED);
        assertThat(failedWrite.projection().saveRequestStatus())
                .isInstanceOfSatisfying(
                        SaveRequestStatus.Failed.class,
                        failed -> assertThat(failed.requestId()).isEqualTo("fail-req"));
        assertThat(failedWrite.projection().health()).isEqualTo(SessionHealth.HEALTHY);
        assertThat(Files.readAllBytes(slot1File)).isEqualTo(originalSlot1Bytes);

        storage.setNextMode(ControllableDiskStorage.Mode.UNVERIFIED);
        CommandOutcome unverifiedWrite = submit(source, new GameCommand.RequestSave(1, "unverified-req"));
        assertThat(unverifiedWrite.status()).isEqualTo(CommandStatus.REJECTED);
        assertThat(unverifiedWrite.reason()).isEqualTo(RejectionReason.SAVE_FAILED);
        assertThat(unverifiedWrite.projection().saveRequestStatus())
                .isInstanceOfSatisfying(
                        SaveRequestStatus.Failed.class,
                        failed -> assertThat(failed.requestId()).isEqualTo("unverified-req"));
        assertThat(unverifiedWrite.projection().health()).isEqualTo(SessionHealth.HEALTHY);
        assertThat(Files.readAllBytes(slot1File)).isEqualTo(originalSlot1Bytes);

        List<SaveSlotSummary> summaries = storage.listSummaries(CATALOGUE);
        assertThat(summaries).hasSize(SaveSlot.ManualSlot.MAX_SLOT + 1);
        assertThat(summaries.getFirst()).isInstanceOfSatisfying(SaveSlotSummary.Occupied.class, occupied -> {
            assertThat(occupied.kind()).isEqualTo(SaveKind.MANUAL);
            assertThat(occupied.heroId()).isEqualTo(HeroId.HERO_ONE.stableId());
        });
        assertThat(summaries.getLast()).isInstanceOfSatisfying(SaveSlotSummary.Occupied.class, occupied -> {
            assertThat(occupied.kind()).isEqualTo(SaveKind.QUICK_SAVE);
            assertThat(occupied.heroId()).isEqualTo(HeroId.HERO_ONE.stableId());
        });

        PlaySession reloaded = PlaySession.forSyntheticTesting(
                CATALOGUE, NewGameSeedLoader.loadStandard(CATALOGUE), improvements, 88L, storage);
        assertThat(submit(reloaded, new GameCommand.OpenEntryDisk()).status()).isEqualTo(CommandStatus.APPLIED);
        CommandOutcome loadedOutcome = submit(reloaded, new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)));
        assertThat(loadedOutcome.status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(loadedOutcome.projection().health()).isEqualTo(SessionHealth.HEALTHY);
        assertThat(loadedOutcome.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);

        Files.writeString(saveDir.resolve("slot-02.json"), "{corrupt-json", StandardCharsets.UTF_8);
        var badSlots = new ArrayList<Integer>(List.of(2));
        try {
            Files.createSymbolicLink(saveDir.resolve("slot-03.json"), slot1File);
            badSlots.add(3);
        } catch (UnsupportedOperationException | IOException _) {
            // Filesystems without unprivileged symlink permission skip symlink slot checks cleanly.
        }

        storage.invalidateSummaries();
        List<SaveSlotSummary> postMutation = storage.listSummaries(CATALOGUE);
        assertThat(submit(reloaded, new GameCommand.OpenCampaignDisk()).status())
                .isEqualTo(CommandStatus.APPLIED);
        for (int badSlot : badSlots) {
            assertThat(postMutation.get(badSlot - 1)).isInstanceOf(SaveSlotSummary.Corrupt.class);
            CommandOutcome badLoad = submit(reloaded, new GameCommand.LoadSave(new SaveSlot.ManualSlot(badSlot)));
            assertThat(badLoad.status()).isEqualTo(CommandStatus.REJECTED);
            assertThat(badLoad.reason()).isEqualTo(RejectionReason.LOAD_FAILED);
            assertThat(badLoad.projection().health()).isEqualTo(SessionHealth.HEALTHY);
        }
    }

    @Test
    @DisplayName(
            "Headless CLI subprocess wired with --save-dir lists occupied, corrupt, symlink, and rolling FileSaveStorage slots cleanly")
    void headlessCliSubprocessInspectsSaveDirAndSlotSummariesOnDisk() throws Exception {
        Path saveDir = tempDir.resolve("cli-saves");
        var storage = new FileSaveStorage(saveDir);
        ImprovementSelections improvements = ImprovementSelections.allOff().with(Improvement.AUTOSAVE, true);
        PlaySession seeder = PlaySession.forSyntheticTesting(
                CATALOGUE, NewGameSeedLoader.loadStandard(CATALOGUE), improvements, 77L, storage);
        assertThat(submit(seeder, new GameCommand.OpenNewGameSetup()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(seeder, new GameCommand.AdvanceFromNewGameSetup()).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(seeder, new GameCommand.SelectHero(HeroId.HERO_ONE)).status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(seeder, new GameCommand.QuickSave()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(seeder, new GameCommand.OpenCampaignDisk()).status()).isEqualTo(CommandStatus.APPLIED);
        assertThat(submit(seeder, new GameCommand.RequestSave(1, "cli-seed")).status())
                .isEqualTo(CommandStatus.APPLIED);

        Files.writeString(saveDir.resolve("slot-02.json"), "{corrupt-cli", StandardCharsets.UTF_8);
        boolean symlinkCreated = false;
        try {
            Files.createSymbolicLink(saveDir.resolve("slot-03.json"), saveDir.resolve("slot-01.json"));
            symlinkCreated = true;
        } catch (UnsupportedOperationException | IOException _) {
            // Filesystems without unprivileged symlink permission leave slot 3 empty.
        }

        Path missingMedia = tempDir.resolve("cli-absent-media");
        Path configDir = tempDir.resolve("cli-config");
        Path script = tempDir.resolve("cli-saves-commands.jsonl");
        Files.writeString(script, """
                {"command":"inspect"}
                {"command":"listSaveSlots"}
                {"command":"requestExit"}
                """, StandardCharsets.UTF_8);

        ProcessResult cliResult = runHeadlessSubprocess(
                "cli-savedir",
                List.of(
                        "--media-dir",
                        missingMedia.toString(),
                        "--config-dir",
                        configDir.toString(),
                        "--save-dir",
                        saveDir.toString(),
                        "--script",
                        script.toString()));

        assertThat(cliResult.exitCode()).isZero();
        assertThat(cliResult.stderr()).isEmpty();
        assertNoUserSpecificDisclosure(cliResult.stdout());

        List<ParsedJsonObject> lines = parseJsonLines(cliResult.stdout());
        assertThat(lines).hasSize(3);
        assertThat(lines.get(0).requireObject("mediaState").requireString("expectedRecipeId"))
                .isEqualTo(MediaManifestLoader.loadDefault().recipeId());

        ParsedJsonObject listed = lines.get(1);
        assertThat(listed.requireString("status")).isEqualTo("APPLIED");
        List<ParsedJsonObject> summaries = listed.requireObjectList("saveSlotSummaries");
        assertThat(summaries).hasSize(SaveSlot.ManualSlot.MAX_SLOT + 1);

        ParsedJsonObject slot1 = summaries.get(0);
        assertThat(slot1.requireString("slotKind")).isEqualTo("MANUAL");
        assertThat(slot1.requireInt("slotIndex")).isEqualTo(1);
        assertThat(slot1.requireString("status")).isEqualTo("OCCUPIED");
        assertThat(slot1.requireString("saveKind")).isEqualTo("MANUAL");
        assertThat(slot1.requireString("hero")).isEqualTo("hero-1");
        assertThat(slot1.requireLong("credits")).isEqualTo(120_000L);
        assertThat(slot1.requireString("activeScreen")).isEqualTo("CAMPAIGN_DISK");

        ParsedJsonObject slot2 = summaries.get(1);
        assertThat(slot2.requireString("status")).isEqualTo("CORRUPT");
        assertThat(slot2.requireString("detail")).isNotBlank();

        String expectedSlot3Status = symlinkCreated ? "CORRUPT" : "EMPTY";
        assertThat(summaries.get(2).requireString("status")).isEqualTo(expectedSlot3Status);

        ParsedJsonObject rolling = summaries.getLast();
        assertThat(rolling.requireString("slotKind")).isEqualTo("ROLLING");
        assertThat(rolling.requireString("status")).isEqualTo("OCCUPIED");
        assertThat(rolling.requireString("saveKind")).isEqualTo("QUICK_SAVE");
        assertThat(rolling.requireString("hero")).isEqualTo("hero-1");

        assertThat(lines.get(2).requireString("activeScreen")).isEqualTo("EXITED");

        Optional<Path> realMediaDir = OriginalMediaTestPaths.existingFloppyDir();
        if (realMediaDir.isPresent()) {
            Path realSaveDir = tempDir.resolve("cli-real-saves");
            Path realScript = tempDir.resolve("cli-real-commands.jsonl");
            Files.writeString(realScript, """
                    {"command":"openNewGameSetup"}
                    {"command":"advanceFromNewGameSetup"}
                    {"command":"selectHero","hero":"hero-1"}
                    {"command":"openCampaignDisk"}
                    {"command":"requestSave","slot":1,"requestId":"cli-s1"}
                    {"command":"openCampaignDisk"}
                    {"command":"loadSave","slot":1,"slotKind":"manual"}
                    {"command":"listSaveSlots"}
                    {"command":"requestExit"}
                    """, StandardCharsets.UTF_8);

            ProcessResult realRun = runHeadlessSubprocess(
                    "cli-real-savedir",
                    List.of(
                            "--ephemeral-preferences",
                            "--media-dir",
                            realMediaDir.get().toString(),
                            "--save-dir",
                            realSaveDir.toString(),
                            "--script",
                            realScript.toString()));

            assertThat(realRun.exitCode()).isZero();
            assertThat(realRun.stderr()).isEmpty();
            assertNoUserSpecificDisclosure(realRun.stdout());
            assertThat(realSaveDir.resolve("slot-01.json")).isRegularFile();

            List<ParsedJsonObject> realLines = parseJsonLines(realRun.stdout());
            assertThat(realLines).hasSize(9);
            assertThat(realLines.get(4).requireString("status")).isEqualTo("APPLIED");
            assertThat(realLines.get(6).requireString("status")).isEqualTo("APPLIED");
            assertThat(realLines.get(6).requireString("activeScreen")).isEqualTo("COMMAND_ROOM");
            assertThat(realLines
                            .get(7)
                            .requireObjectList("saveSlotSummaries")
                            .get(0)
                            .requireString("status"))
                    .isEqualTo("OCCUPIED");
            assertThat(realLines.get(8).requireString("activeScreen")).isEqualTo("EXITED");
        }
    }

    private ProcessResult runHeadlessSubprocess(String label, List<String> args) throws Exception {
        Path stdoutFile = tempDir.resolve(label + "-stdout.txt");
        Path stderrFile = tempDir.resolve(label + "-stderr.txt");
        Path logDir = Files.createDirectories(tempDir.resolve(label + "-logs"));
        String classpath = System.getProperty("openreunion.testClasspath", System.getProperty("java.class.path"));

        var command = new ArrayList<String>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        command.add("-Dopenreunion.logDir=" + logDir);
        command.add("-cp");
        command.add(classpath);
        command.add(HeadlessCommandRunner.class.getName());
        command.addAll(args);

        Process process = new ProcessBuilder(command)
                .redirectOutput(stdoutFile.toFile())
                .redirectError(stderrFile.toFile())
                .start();
        boolean finished = process.waitFor(30, TimeUnit.SECONDS);
        assertThat(finished).isTrue();
        return new ProcessResult(
                process.exitValue(),
                Files.readString(stdoutFile, StandardCharsets.UTF_8),
                Files.readString(stderrFile, StandardCharsets.UTF_8));
    }

    private static void assertNoUserSpecificDisclosure(String output) {
        String userName = System.getProperty("user.name");
        String userHome = System.getProperty("user.home");
        if (userName != null && userName.length() >= 4) {
            assertThat(output).doesNotContain(userName);
        }
        if (userHome != null && !userHome.isBlank()) {
            assertThat(output).doesNotContain(userHome);
        }
    }

    private static List<ParsedJsonObject> parseJsonLines(String stdout) {
        var out = new ArrayList<ParsedJsonObject>();
        for (String line : stdout.split("\\R")) {
            if (!line.isEmpty()) {
                out.add(StrictJson.parseObject(line));
            }
        }
        return out;
    }

    private static CommandOutcome submit(PlaySession session, GameCommand command) {
        return session.gateway().submit(CommandEnvelope.of(session.sessionId(), CommandSource.HEADLESS, command));
    }

    private record ProcessResult(int exitCode, String stdout, String stderr) {}

    private static final class ControllableDiskStorage implements SaveStorage {
        enum Mode {
            NORMAL,
            FAIL,
            UNVERIFIED
        }

        private final FileSaveStorage delegate;
        private Mode nextMode = Mode.NORMAL;

        private ControllableDiskStorage(Path saveDir) {
            this.delegate = new FileSaveStorage(saveDir);
        }

        void setNextMode(Mode mode) {
            this.nextMode = mode;
        }

        @Override
        public WriteResult write(SaveSlot slot, SaveKind kind, CampaignSnapshot snapshot) {
            Mode mode = nextMode;
            nextMode = Mode.NORMAL;
            return switch (mode) {
                case NORMAL -> delegate.write(slot, kind, snapshot);
                case FAIL -> new WriteResult.Failed("Injected write failure before replacement");
                case UNVERIFIED -> new WriteResult.Unverified("Injected unverified disk replacement");
            };
        }

        @Override
        public LoadResult read(SaveSlot slot, DefinitionCatalogue catalogue) {
            return delegate.read(slot, catalogue);
        }

        @Override
        public List<SaveSlotSummary> listSummaries(DefinitionCatalogue catalogue) {
            return delegate.listSummaries(catalogue);
        }

        @Override
        public void invalidateSummaries() {
            delegate.invalidateSummaries();
        }
    }
}
