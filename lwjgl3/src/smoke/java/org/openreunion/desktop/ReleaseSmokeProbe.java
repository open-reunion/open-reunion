package org.openreunion.desktop;

import com.badlogic.gdx.backends.lwjgl3.Lwjgl3NativesLoader;
import com.badlogic.gdx.graphics.Pixmap;
import java.nio.file.Files;
import java.nio.file.Path;
import org.lwjgl.system.MemoryUtil;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.diagnostics.BuildVersion;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.preferences.ApplicationPreferences;

/**
 * Standalone runtime probe compiled against packaged release JARs and executed on the bundled {@code jlink} runtime.
 *
 * <p>Verifies build-version embedding, logging initialisation and shutdown, bundled campaign definitions, preferences
 * persistence, LWJGL native memory allocation, libGDX native {@link Pixmap} loading, and font atlas rasterisation
 * without requiring a display server or test-classpath dependencies.
 */
public final class ReleaseSmokeProbe {
    private ReleaseSmokeProbe() {}

    /**
     * Runs the packaged-runtime verification checks.
     *
     * @param args two required arguments: {@code <logDir>} and {@code <expectedVersion>}
     * @throws Exception if any runtime check fails
     */
    public static void main(String[] args) throws Exception {
        if (args.length != 2 || args[0].isBlank() || args[1].isBlank()) {
            throw new IllegalArgumentException("Usage: ReleaseSmokeProbe <logDir> <expectedVersion>");
        }
        Path logDir = Path.of(args[0]);
        String expectedVersion = args[1];
        String actualVersion = BuildVersion.current();
        if (!expectedVersion.equals(actualVersion)) {
            throw new AssertionError(
                    "BuildVersion mismatch: expected '" + expectedVersion + "' but got '" + actualVersion + "'");
        }

        Path prefsFile = logDir.resolve("preferences-smoke.json");
        System.setProperty("openreunion.logDir", logDir.toString());
        DesktopLogging.initialise();
        try {
            DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
            if (catalogue.systems().isEmpty()) {
                throw new AssertionError("Empty system catalogue");
            }
            var store = PreferencesPersistence.forFile(prefsFile);
            ApplicationPreferences defaults = ApplicationPreferences.defaults();
            store.save(defaults);
            ApplicationPreferences loaded = store.load();
            if (!defaults.equals(loaded)) {
                throw new AssertionError("PreferencesStore round-trip mismatch");
            }
            long ptr = MemoryUtil.nmemAlloc(64);
            if (ptr == 0L) {
                throw new AssertionError("MemoryUtil allocation returned 0");
            }
            MemoryUtil.nmemFree(ptr);
            Lwjgl3NativesLoader.load();
            Pixmap pixmap = new Pixmap(4, 4, Pixmap.Format.RGBA8888);
            try {
                if (pixmap.getWidth() != 4 || pixmap.getHeight() != 4) {
                    throw new AssertionError("Unexpected Pixmap dimensions");
                }
            } finally {
                pixmap.dispose();
            }
            DesktopUiFont.AtlasData atlas = DesktopUiFont.rasteriseAtlas(16.0f, 1.0f);
            if (atlas.width() <= 0 || atlas.height() <= 0 || atlas.rgbaBytes().length == 0) {
                throw new AssertionError("Empty rasterised font atlas");
            }
        } finally {
            DesktopLogging.shutdown();
        }
        try (var files = Files.list(logDir)) {
            if (files.noneMatch(path -> path.getFileName().toString().equals("open-reunion.log"))) {
                throw new AssertionError("Expected open-reunion.log in " + logDir);
            }
        }
        System.out.println("ReleaseSmokeProbe OK (version " + actualVersion + ")");
    }
}
