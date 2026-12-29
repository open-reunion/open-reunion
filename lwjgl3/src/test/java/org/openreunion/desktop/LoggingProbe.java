package org.openreunion.desktop;

import java.io.IOException;
import org.slf4j.LoggerFactory;

/** Separate process so logging initialisation, stdout routing and shutdown are exercised as deployed. */
final class LoggingProbe {
    public static void main(String[] args) {
        DesktopLogging.initialise();
        var log = LoggerFactory.getLogger(LoggingProbe.class);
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
