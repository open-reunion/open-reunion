package org.openreunion.desktop;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.preferences.ApplicationPreferences;
import org.slf4j.LoggerFactory;

/** Separate process so logging initialisation, stdout routing and shutdown are exercised as deployed. */
final class LoggingProbe {
    public static void main(String[] args) throws IOException {
        DesktopLogging.initialise();
        var log = LoggerFactory.getLogger(LoggingProbe.class);
        if (args.length > 0 && args[0].equals("prefs-quarantine")) {
            Path configDir = Path.of(args[1]);
            Path prefFile = configDir.resolve("preferences.json");
            var store = PreferencesPersistence.forFile(prefFile);
            store.save(ApplicationPreferences.defaults());
            String legacyJson = Files.readString(prefFile, StandardCharsets.UTF_8)
                    .replace("\"language\" : \"en\"", "\"keyBindings\" : { },\n  \"language\" : \"en\"");
            Files.writeString(prefFile, legacyJson, StandardCharsets.UTF_8);
            DesktopLauncher.loadBasePreferences(store);
            DesktopLogging.shutdown();
            return;
        }
        log.info("Operational probe ready");
        var primary = new IllegalStateException("primary operation", new IllegalArgumentException("original cause"));
        primary.addSuppressed(new IOException("cleanup evidence"));
        new DesktopFailures().fail("injected operation", primary, () -> {}, () -> {});
        if (args.length > 0 && args[0].equals("rotate")) {
            String message = "rotation payload ".repeat(40);
            for (int i = 0; i < 12000; i++) {
                log.info("{} {}", i, message);
            }
        }
        DesktopLogging.shutdown();
    }
}
