package org.openreunion.desktop;

import java.util.Objects;
import java.util.Optional;
import java.util.function.IntSupplier;

/**
 * Monitors measured frame cadence at runtime and adjusts the foreground safety cap if compositor/driver VSync fails to
 * pace swaps across sustained {@code ~1.0 s} measurement windows or if a higher-refresh display connects.
 */
final class VsyncFallbackMonitor {
    /** Updated foreground FPS ceiling emitted when the safety cap rises or when VSync-off fallback engages. */
    record CapAdjustment(int foregroundFps, boolean fallbackTriggered) {}

    static final int STARTUP_SAFETY_CAP_FPS = 300;
    static final int MAX_SAFETY_CAP_FPS = 540;
    static final int FALLBACK_FPS = 60;
    static final int WARMUP_FRAMES = 10;
    static final double WINDOW_SECONDS = 0.5;
    static final int REQUIRED_CONSECUTIVE_WINDOWS = 2;
    static final double STRICT_EXCESS_MULTIPLIER = 1.15;
    static final int MIN_VALID_MONITOR_HZ = 30;
    private static final double UNREPORTED_HZ_CEILING_FACTOR = 0.90;

    private int activeSafetyCapFps = STARTUP_SAFETY_CAP_FPS;
    private boolean disabledForSmoke;
    private boolean fallbackApplied;
    private int warmupRemaining = WARMUP_FRAMES;
    private double windowElapsedSeconds;
    private int windowFrames;
    private int consecutiveExcessWindows;
    private double lastMeasuredFps;
    private int lastObservedMonitorHz;

    /** Disables runtime VSync watchdog checks during deterministic fixed-step smoke execution. */
    void disableForSmoke() {
        disabledForSmoke = true;
    }

    boolean isDisabledForSmoke() {
        return disabledForSmoke;
    }

    boolean isFallbackApplied() {
        return fallbackApplied;
    }

    int activeSafetyCapFps() {
        return activeSafetyCapFps;
    }

    double lastMeasuredFps() {
        return lastMeasuredFps;
    }

    int lastObservedMonitorHz() {
        return lastObservedMonitorHz;
    }

    /** Resets warmup and current measurement streak after resize, resume, or display switch events. */
    void notifyResize() {
        warmupRemaining = WARMUP_FRAMES;
        windowElapsedSeconds = 0.0;
        windowFrames = 0;
        consecutiveExcessWindows = 0;
    }

    /** Computes and records the startup ceiling with headroom above connected displays, clamped cleanly. */
    int configureStartupCap(int maxMonitorHz) {
        activeSafetyCapFps = computeSafetyCap(maxMonitorHz);
        return activeSafetyCapFps;
    }

    /**
     * Records one rendered frame delta and returns a {@link CapAdjustment} when a newly connected {@code > 240 Hz}
     * display requires raising the foreground safety ceiling or when sustained VSync bypass triggers the {@code 60 FPS}
     * fallback.
     */
    Optional<CapAdjustment> observeFrame(double deltaSeconds, IntSupplier liveMaxMonitorHzSupplier) {
        Objects.requireNonNull(liveMaxMonitorHzSupplier, "liveMaxMonitorHzSupplier");
        if (disabledForSmoke || fallbackApplied || !Double.isFinite(deltaSeconds) || deltaSeconds <= 0.0) {
            return Optional.empty();
        }
        if (warmupRemaining > 0) {
            warmupRemaining--;
            return Optional.empty();
        }
        windowElapsedSeconds += deltaSeconds;
        windowFrames++;
        if (windowElapsedSeconds < WINDOW_SECONDS) {
            return Optional.empty();
        }

        double measuredFps = windowFrames / windowElapsedSeconds;
        int maxMonitorHz = liveMaxMonitorHzSupplier.getAsInt();
        lastMeasuredFps = measuredFps;
        lastObservedMonitorHz = maxMonitorHz;
        windowElapsedSeconds = 0.0;
        windowFrames = 0;

        if (maxMonitorHz >= MIN_VALID_MONITOR_HZ) {
            int desiredCap = computeSafetyCap(maxMonitorHz);
            if (desiredCap > activeSafetyCapFps) {
                activeSafetyCapFps = desiredCap;
                consecutiveExcessWindows = 0;
                return Optional.of(new CapAdjustment(desiredCap, false));
            }
        }

        double threshold = maxMonitorHz >= MIN_VALID_MONITOR_HZ
                ? maxMonitorHz * STRICT_EXCESS_MULTIPLIER
                : activeSafetyCapFps * UNREPORTED_HZ_CEILING_FACTOR;
        if (measuredFps > threshold) {
            consecutiveExcessWindows++;
            if (consecutiveExcessWindows >= REQUIRED_CONSECUTIVE_WINDOWS) {
                fallbackApplied = true;
                activeSafetyCapFps = FALLBACK_FPS;
                return Optional.of(new CapAdjustment(FALLBACK_FPS, true));
            }
        } else {
            consecutiveExcessWindows = 0;
        }
        return Optional.empty();
    }

    private static int computeSafetyCap(int maxMonitorHz) {
        int desired = Math.max(STARTUP_SAFETY_CAP_FPS, maxMonitorHz + FALLBACK_FPS);
        return Math.clamp(desired, STARTUP_SAFETY_CAP_FPS, MAX_SAFETY_CAP_FPS);
    }
}
