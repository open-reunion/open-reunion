package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class VsyncFallbackMonitorTest {
    @ParameterizedTest(name = "{0} Hz")
    @ValueSource(ints = {60, 75, 120, 144, 165, 240})
    @DisplayName("VsyncFallbackMonitor keeps VSync active when steady swap cadence matches connected display refresh")
    void steadyVsyncCadenceNeverTriggersFallback(int monitorHz) {
        var monitor = new VsyncFallbackMonitor();
        monitor.configureStartupCap(monitorHz);
        double dt = 1.0 / monitorHz;
        int totalFrames = monitorHz * 3;
        for (int i = 0; i < totalFrames; i++) {
            assertThat(monitor.observeFrame(dt, () -> monitorHz)).isEmpty();
        }
        assertThat(monitor.isFallbackApplied()).isFalse();
        assertThat(monitor.activeSafetyCapFps()).isGreaterThanOrEqualTo(VsyncFallbackMonitor.STARTUP_SAFETY_CAP_FPS);
    }

    @Test
    @DisplayName(
            "VsyncFallbackMonitor triggers 60 FPS fallback once after ~1 s of sustained strict VSync excess and stays latched")
    void strictExcessSustainedOneSecondTriggersFallbackOnce() {
        var monitor = new VsyncFallbackMonitor();
        monitor.configureStartupCap(60);

        // Warmup frames (10) at excessive rate must not count towards measurement windows
        double excessDt = 1.0 / 120.0;
        for (int i = 0; i < VsyncFallbackMonitor.WARMUP_FRAMES; i++) {
            assertThat(monitor.observeFrame(excessDt, () -> 60)).isEmpty();
        }

        // First 0.5 s window (60 frames at 120 FPS > 60 * 1.15 = 69 FPS): streak = 1, no fallback yet
        for (int i = 0; i < 60; i++) {
            assertThat(monitor.observeFrame(excessDt, () -> 60)).isEmpty();
        }
        assertThat(monitor.isFallbackApplied()).isFalse();

        // Second 0.5 s window (60 frames at 120 FPS): streak = 2 -> triggers 60 FPS fallback once
        Optional<VsyncFallbackMonitor.CapAdjustment> fallback = Optional.empty();
        for (int i = 0; i < 60; i++) {
            Optional<VsyncFallbackMonitor.CapAdjustment> obs = monitor.observeFrame(excessDt, () -> 60);
            if (obs.isPresent()) {
                assertThat(fallback).isEmpty();
                fallback = obs;
            }
        }
        assertThat(fallback).contains(new VsyncFallbackMonitor.CapAdjustment(VsyncFallbackMonitor.FALLBACK_FPS, true));
        assertThat(monitor.isFallbackApplied()).isTrue();
        assertThat(monitor.activeSafetyCapFps()).isEqualTo(VsyncFallbackMonitor.FALLBACK_FPS);
        assertThat(monitor.lastObservedMonitorHz()).isEqualTo(60);

        // Subsequent excess frames remain latched and do not re-emit fallback
        for (int i = 0; i < 120; i++) {
            assertThat(monitor.observeFrame(excessDt, () -> 60)).isEmpty();
        }
    }

    @Test
    @DisplayName(
            "VsyncFallbackMonitor resets excess streak after a normal window, adapts live to higher-Hz displays, and raises > 240 Hz caps")
    void transientBurstAndLiveMonitorHotplugAdaptAndRaiseCapCleanly() {
        var monitor = new VsyncFallbackMonitor();
        monitor.configureStartupCap(60);
        for (int i = 0; i < VsyncFallbackMonitor.WARMUP_FRAMES; i++) {
            monitor.observeFrame(1.0 / 60.0, () -> 60);
        }

        // Single 0.5 s burst at 120 FPS on 60 Hz monitor -> streak = 1, then normal 60 FPS window resets streak
        for (int i = 0; i < 60; i++) {
            assertThat(monitor.observeFrame(1.0 / 120.0, () -> 60)).isEmpty();
        }
        for (int i = 0; i < 30; i++) {
            assertThat(monitor.observeFrame(1.0 / 60.0, () -> 60)).isEmpty();
        }
        for (int i = 0; i < 60; i++) {
            assertThat(monitor.observeFrame(1.0 / 120.0, () -> 60)).isEmpty();
        }
        assertThat(monitor.isFallbackApplied()).isFalse();

        // User moves window / switches display to 144 Hz right before second consecutive window completes
        var liveHz = new AtomicInteger(144);
        for (int i = 0; i < 72; i++) {
            assertThat(monitor.observeFrame(1.0 / 144.0, liveHz::get)).isEmpty();
        }
        assertThat(monitor.isFallbackApplied()).isFalse();
        assertThat(monitor.lastObservedMonitorHz()).isEqualTo(144);

        // Hot-plugging a 360 Hz display dynamically raises foreground cap from 300 to 420 without fallback
        liveHz.set(360);
        Optional<VsyncFallbackMonitor.CapAdjustment> raised = Optional.empty();
        for (int i = 0; i < 180; i++) {
            Optional<VsyncFallbackMonitor.CapAdjustment> obs = monitor.observeFrame(1.0 / 360.0, liveHz::get);
            if (obs.isPresent()) {
                assertThat(raised).isEmpty();
                raised = obs;
            }
        }
        assertThat(raised).contains(new VsyncFallbackMonitor.CapAdjustment(420, false));
        assertThat(monitor.activeSafetyCapFps()).isEqualTo(420);
        assertThat(monitor.isFallbackApplied()).isFalse();
    }

    @Test
    @DisplayName(
            "VsyncFallbackMonitor handles resize resets, smoke disablement, unreported 0 Hz fallback, startup clamps, and invalid deltas")
    void handlesResizeSmokeUnreportedHzStartupClampsAndInvalidDeltas() {
        var monitor = new VsyncFallbackMonitor();
        assertThat(monitor.configureStartupCap(0)).isEqualTo(VsyncFallbackMonitor.STARTUP_SAFETY_CAP_FPS);
        assertThat(monitor.configureStartupCap(60)).isEqualTo(VsyncFallbackMonitor.STARTUP_SAFETY_CAP_FPS);
        assertThat(monitor.configureStartupCap(240)).isEqualTo(VsyncFallbackMonitor.STARTUP_SAFETY_CAP_FPS);
        assertThat(monitor.configureStartupCap(360)).isEqualTo(420);
        assertThat(monitor.configureStartupCap(600)).isEqualTo(VsyncFallbackMonitor.MAX_SAFETY_CAP_FPS);

        // Reset back to 300 safety cap and test 0 Hz reported monitor -> threshold is 0.90 * 300 = 270 FPS
        monitor.configureStartupCap(0);
        assertThat(monitor.observeFrame(0.0, () -> 0)).isEmpty();
        assertThat(monitor.observeFrame(-0.01, () -> 0)).isEmpty();
        assertThat(monitor.observeFrame(Double.NaN, () -> 0)).isEmpty();
        assertThat(monitor.observeFrame(Double.POSITIVE_INFINITY, () -> 0)).isEmpty();
        assertThatThrownBy(() -> monitor.observeFrame(0.016, null)).isInstanceOf(NullPointerException.class);

        for (int i = 0; i < VsyncFallbackMonitor.WARMUP_FRAMES; i++) {
            assertThat(monitor.observeFrame(1.0 / 300.0, () -> 0)).isEmpty();
        }
        for (int i = 0; i < 150; i++) {
            assertThat(monitor.observeFrame(1.0 / 300.0, () -> 0)).isEmpty();
        }
        // Resize resets streak and warmup cleanly
        monitor.notifyResize();
        assertThat(monitor.isFallbackApplied()).isFalse();

        // Warm up again, then sustain two 0.5 s windows at 300 FPS against 0 Hz display -> triggers 60 FPS
        for (int i = 0; i < VsyncFallbackMonitor.WARMUP_FRAMES; i++) {
            assertThat(monitor.observeFrame(1.0 / 300.0, () -> 0)).isEmpty();
        }
        Optional<VsyncFallbackMonitor.CapAdjustment> triggered = Optional.empty();
        for (int i = 0; i < 305; i++) {
            Optional<VsyncFallbackMonitor.CapAdjustment> obs = monitor.observeFrame(1.0 / 300.0, () -> 0);
            if (obs.isPresent()) {
                triggered = obs;
                break;
            }
        }
        assertThat(triggered).contains(new VsyncFallbackMonitor.CapAdjustment(VsyncFallbackMonitor.FALLBACK_FPS, true));
        assertThat(monitor.isFallbackApplied()).isTrue();

        var smokeMonitor = new VsyncFallbackMonitor();
        smokeMonitor.disableForSmoke();
        assertThat(smokeMonitor.isDisabledForSmoke()).isTrue();
        for (int i = 0; i < 400; i++) {
            assertThat(smokeMonitor.observeFrame(1.0 / 300.0, () -> 60)).isEmpty();
        }
        assertThat(smokeMonitor.isFallbackApplied()).isFalse();
    }
}
