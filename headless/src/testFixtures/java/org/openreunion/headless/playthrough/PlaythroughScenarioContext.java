package org.openreunion.headless.playthrough;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.LongSupplier;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.initialisation.NewGameSeed;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.session.PlaySession;

/**
 * Isolated per-scenario execution context supplied to each worker thread.
 *
 * <p>Holds shared immutable campaign definitions alongside scenario-private save and scratch directories so concurrent
 * scenarios never contend on save slots, preferences, or filesystem paths.
 */
public record PlaythroughScenarioContext(
        DefinitionCatalogue catalogue,
        NewGameSeed seed,
        Path scenarioWorkDir,
        Path saveDir,
        MediaBinding mediaBinding) {

    /** Admitted media source bound to a scenario context. */
    public sealed interface MediaBinding
            permits MediaBinding.Synthetic, MediaBinding.AdmittedDirectory, MediaBinding.DualDirectories {
        /** Resource-free synthetic testing mode. */
        record Synthetic() implements MediaBinding {}

        /** Read-only original media root for the requested single edition. */
        record AdmittedDirectory(Path root, PlaythroughMediaMode mode) implements MediaBinding {
            public AdmittedDirectory {
                Objects.requireNonNull(root, "root");
                Objects.requireNonNull(mode, "mode");
                if (mode == PlaythroughMediaMode.SYNTHETIC || mode == PlaythroughMediaMode.DUAL_EDITION) {
                    throw new IllegalArgumentException("AdmittedDirectory requires FLOPPY or ENGLISH_CD, got " + mode);
                }
            }
        }

        /** Read-only Floppy and Official English CD directories bound together for dual-edition parity checks. */
        record DualDirectories(Path floppyRoot, Path englishCdRoot) implements MediaBinding {
            public DualDirectories {
                Objects.requireNonNull(floppyRoot, "floppyRoot");
                Objects.requireNonNull(englishCdRoot, "englishCdRoot");
            }
        }
    }

    public PlaythroughScenarioContext {
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(seed, "seed");
        Objects.requireNonNull(scenarioWorkDir, "scenarioWorkDir");
        Objects.requireNonNull(saveDir, "saveDir");
        Objects.requireNonNull(mediaBinding, "mediaBinding");
    }

    /** Creates a synthetic resource-free {@link PlaySession} bound to {@code campaignSeed} and {@code saveStorage}. */
    public PlaySession createSyntheticSession(
            ImprovementSelections improvements, long campaignSeed, SaveStorage saveStorage) {
        Objects.requireNonNull(improvements, "improvements");
        Objects.requireNonNull(saveStorage, "saveStorage");
        return PlaySession.forSyntheticTesting(catalogue, seed, improvements, campaignSeed, saveStorage);
    }

    /**
     * Creates a synthetic resource-free {@link PlaySession} with controlled {@code loadEntropy} for deterministic
     * save-differential verification.
     */
    public PlaySession createSyntheticLoadSession(
            long campaignSeed, SaveStorage saveStorage, LongSupplier loadEntropy) {
        Objects.requireNonNull(saveStorage, "saveStorage");
        Objects.requireNonNull(loadEntropy, "loadEntropy");
        return PlaySession.forRandomTesting(catalogue, seed, campaignSeed, saveStorage, loadEntropy);
    }

    /**
     * Creates a real-media {@link PlaySession} bound to {@code recipe}, {@code campaignSeed}, and {@code loadEntropy}.
     *
     * @throws IllegalStateException when this context is not bound to a single-edition
     *     {@link MediaBinding.AdmittedDirectory}
     */
    public PlaySession createMediaSession(
            ImprovementSelections improvements,
            MediaRecipe recipe,
            long campaignSeed,
            SaveStorage saveStorage,
            LongSupplier loadEntropy) {
        if (!(mediaBinding instanceof MediaBinding.AdmittedDirectory(Path root, PlaythroughMediaMode _))) {
            throw new IllegalStateException(
                    "Single-edition real-media session requires AdmittedDirectory binding, got " + mediaBinding);
        }
        return createMediaSessionForRoot(root, improvements, recipe, campaignSeed, saveStorage, loadEntropy);
    }

    /**
     * Creates a real-media {@link PlaySession} bound to an explicit {@code mediaRoot}, {@code recipe},
     * {@code campaignSeed}, and {@code loadEntropy}, suitable for {@link MediaBinding.DualDirectories} checks.
     */
    public PlaySession createMediaSessionForRoot(
            Path mediaRoot,
            ImprovementSelections improvements,
            MediaRecipe recipe,
            long campaignSeed,
            SaveStorage saveStorage,
            LongSupplier loadEntropy) {
        Objects.requireNonNull(mediaRoot, "mediaRoot");
        Objects.requireNonNull(improvements, "improvements");
        Objects.requireNonNull(recipe, "recipe");
        Objects.requireNonNull(saveStorage, "saveStorage");
        Objects.requireNonNull(loadEntropy, "loadEntropy");
        ApplicationPreferences prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(improvements)
                .withMediaDirectory(mediaRoot);
        return PlaySession.forMediaTesting(catalogue, seed, prefs, recipe, campaignSeed, saveStorage, loadEntropy);
    }

    /** Creates an isolated subdirectory under {@link #scenarioWorkDir()} for scratch files. */
    public Path createIsolatedDir(String label) {
        Path dir = scenarioWorkDir.resolve(sanitiseSegment(label));
        try {
            Files.createDirectories(dir);
            return dir;
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed creating isolated directory " + dir, ex);
        }
    }

    /** Creates an isolated {@link FileSaveStorage} under {@link #saveDir()} for {@code label}. */
    public FileSaveStorage createIsolatedSaveStorage(String label) {
        Path dir = saveDir.resolve(sanitiseSegment(label));
        try {
            Files.createDirectories(dir);
            return new FileSaveStorage(dir);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed creating isolated save storage " + dir, ex);
        }
    }

    static String sanitiseSegment(String raw) {
        Objects.requireNonNull(raw, "raw");
        String sanitised = raw.replaceAll("[^A-Za-z0-9._-]", "_");
        if (sanitised.isBlank() || ".".equals(sanitised) || "..".equals(sanitised)) {
            throw new IllegalArgumentException("Invalid directory label: " + raw);
        }
        return sanitised;
    }
}
