package org.openreunion.io.platform;

import java.util.Locale;
import java.util.Objects;

/** Classifies the host operating system family for platform-specific paths and desktop integrations. */
public enum OperatingSystem {
    WINDOWS,
    MACOS,
    UNIX;

    private static final String OS_NAME_PROPERTY = "os.name";

    /** Returns the operating system family reported by the active JVM's {@code os.name} property. */
    public static OperatingSystem current() {
        return fromOsName(System.getProperty(OS_NAME_PROPERTY, ""));
    }

    /** Classifies an operating system name using host-neutral platform matching rules. */
    public static OperatingSystem fromOsName(String osName) {
        Objects.requireNonNull(osName, "osName");
        String lower = osName.toLowerCase(Locale.ROOT);
        if (lower.startsWith("windows")) {
            return WINDOWS;
        }
        if (lower.contains("mac") || lower.contains("darwin")) {
            return MACOS;
        }
        return UNIX;
    }
}
