package org.openreunion.diagnostics;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * Exposes the build version generated from {@code -PreleaseVersion} or the repository Git tag.
 *
 * <p>Reads the deterministic {@code build-info.properties} resource first (so version resolution works identically in
 * packaged distributions, {@code :lwjgl3:run}, and unit tests), then falls back to the JAR manifest
 * {@code Implementation-Version}, and finally to {@value #FALLBACK}.
 */
public final class BuildVersion {
    public static final String FALLBACK = "dev";
    private static final String RESOURCE_PATH = "/org/openreunion/diagnostics/build-info.properties";
    private static final String GENERIC_DEV_VERSION = "0.0.0-dev";
    private static final String VERSION_KEY = "version";
    private static final String CURRENT = loadCurrent();

    private BuildVersion() {}

    /** Returns the resolved build version string (for example {@code 1.0.0-rc5} or {@code 1.0.0-rc4-dev+ba0fcc3}). */
    public static String current() {
        return CURRENT;
    }

    /** Returns the compact version label suitable for display on the Entry Menu. */
    public static String displayLabel() {
        return normaliseDisplayLabel(CURRENT);
    }

    static String normaliseDisplayLabel(String version) {
        String sanitised = sanitise(version);
        if (sanitised == null || GENERIC_DEV_VERSION.equals(sanitised)) {
            return FALLBACK;
        }
        return sanitised;
    }

    static String resolve(InputStream resourceStream, String manifestVersion) {
        String fromResource = readVersionProperty(resourceStream);
        if (fromResource != null) {
            return fromResource;
        }
        String fromManifest = sanitise(manifestVersion);
        return fromManifest != null ? fromManifest : FALLBACK;
    }

    private static String loadCurrent() {
        Package pkg = BuildVersion.class.getPackage();
        String manifestVersion = pkg != null ? pkg.getImplementationVersion() : null;
        try (InputStream stream = BuildVersion.class.getResourceAsStream(RESOURCE_PATH)) {
            return resolve(stream, manifestVersion);
        } catch (IOException _) {
            String fromManifest = sanitise(manifestVersion);
            return fromManifest != null ? fromManifest : FALLBACK;
        }
    }

    private static String readVersionProperty(InputStream resourceStream) {
        if (resourceStream == null) {
            return null;
        }
        var properties = new Properties();
        try (var reader = new InputStreamReader(resourceStream, StandardCharsets.UTF_8)) {
            properties.load(reader);
            return sanitise(properties.getProperty(VERSION_KEY));
        } catch (IOException | IllegalArgumentException _) {
            return null;
        }
    }

    private static String sanitise(String candidate) {
        if (candidate == null) {
            return null;
        }
        // Check before trim(): String.trim() silently strips control characters <= 0x20 (such as trailing \u0007).
        for (int i = 0; i < candidate.length(); i++) {
            if (Character.isISOControl(candidate.charAt(i))) {
                return null;
            }
        }
        String trimmed = candidate.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
