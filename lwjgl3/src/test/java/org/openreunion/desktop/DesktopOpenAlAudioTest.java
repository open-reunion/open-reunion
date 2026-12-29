package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.openreunion.desktop.DesktopOpenAlAudio.ActiveDeviceState;

class DesktopOpenAlAudioTest {
    @Test
    @DisplayName("Default device reopen is skipped when the active device is connected and matches the OS default")
    void skipsDefaultReopenWhenConnectedAndMatchingDefault() {
        var delegateCalls = new AtomicInteger();
        var state = new ActiveDeviceState(true, "Built-in Audio Analog Stereo", "Built-in Audio Analog Stereo");

        boolean result = DesktopOpenAlAudio.handleSwitchOutputDevice(null, () -> state, _ -> {
            delegateCalls.incrementAndGet();
            return false;
        });

        assertThat(result).isTrue();
        assertThat(delegateCalls.get()).isZero();
        assertThat(DesktopOpenAlAudio.shouldSkipDefaultReopen(null, state)).isTrue();
    }

    @ParameterizedTest(name = "default switch delegates and returns {0} when OS default changed")
    @CsvSource({"true", "false"})
    @DisplayName("Default device reopen delegates with null target when the OS default device changes")
    void delegatesDefaultReopenWhenDefaultChanges(boolean delegateResult) {
        var delegateCalls = new AtomicInteger();
        var requestedTarget = new AtomicReference<>("unset");
        var state = new ActiveDeviceState(true, "Built-in Audio Analog Stereo", "USB Headset");

        boolean result = DesktopOpenAlAudio.handleSwitchOutputDevice(null, () -> state, target -> {
            delegateCalls.incrementAndGet();
            requestedTarget.set(target);
            return delegateResult;
        });

        assertThat(result).isEqualTo(delegateResult);
        assertThat(delegateCalls.get()).isEqualTo(1);
        assertThat(requestedTarget.get()).isNull();
        assertThat(DesktopOpenAlAudio.shouldSkipDefaultReopen(null, state)).isFalse();
    }

    @Test
    @DisplayName("Default device reopen delegates when the active device is disconnected despite matching name")
    void delegatesDefaultReopenWhenDisconnected() {
        var delegateCalls = new AtomicInteger();
        var state = new ActiveDeviceState(false, "USB Headset", "USB Headset");

        boolean result = DesktopOpenAlAudio.handleSwitchOutputDevice(null, () -> state, _ -> {
            delegateCalls.incrementAndGet();
            return true;
        });

        assertThat(result).isTrue();
        assertThat(delegateCalls.get()).isEqualTo(1);
        assertThat(DesktopOpenAlAudio.shouldSkipDefaultReopen(null, state)).isFalse();
    }

    @ParameterizedTest(name = "explicit switch delegates and returns {0}")
    @CsvSource({"true", "false"})
    @DisplayName("Explicit non-null device switches bypass active-state queries and propagate delegate result")
    void delegatesExplicitDeviceSwitchWithoutQueryingState(boolean delegateResult) {
        var stateQueries = new AtomicInteger();
        var requestedTarget = new AtomicReference<>("");

        boolean result = DesktopOpenAlAudio.handleSwitchOutputDevice(
                "Built-in Audio Analog Stereo",
                () -> {
                    stateQueries.incrementAndGet();
                    return new ActiveDeviceState(true, "Built-in Audio Analog Stereo", "Built-in Audio Analog Stereo");
                },
                target -> {
                    requestedTarget.set(target);
                    return delegateResult;
                });

        assertThat(result).isEqualTo(delegateResult);
        assertThat(stateQueries.get()).isZero();
        assertThat(requestedTarget.get()).isEqualTo("Built-in Audio Analog Stereo");
        assertThat(DesktopOpenAlAudio.shouldSkipDefaultReopen(
                        "Built-in Audio Analog Stereo",
                        new ActiveDeviceState(true, "Built-in Audio Analog Stereo", "Built-in Audio Analog Stereo")))
                .isFalse();
    }

    @Test
    @DisplayName("Default device reopen fails open when active device state is unavailable")
    void failsOpenWhenActiveDeviceStateIsNull() {
        var delegateCalls = new AtomicInteger();

        boolean result = DesktopOpenAlAudio.handleSwitchOutputDevice(null, () -> null, _ -> {
            delegateCalls.incrementAndGet();
            return false;
        });

        assertThat(result).isFalse();
        assertThat(delegateCalls.get()).isEqualTo(1);
        assertThat(DesktopOpenAlAudio.shouldSkipDefaultReopen(null, null)).isFalse();
    }

    @ParameterizedTest(name = "currentDevice=\"{0}\" fails open")
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    @DisplayName("Default device reopen fails open when current device name is null or blank")
    void failsOpenWhenCurrentDeviceNameIsMissing(String currentDevice) {
        var state = new ActiveDeviceState(true, currentDevice, "Built-in Audio Analog Stereo");
        var delegateCalls = new AtomicInteger();

        boolean result = DesktopOpenAlAudio.handleSwitchOutputDevice(null, () -> state, _ -> {
            delegateCalls.incrementAndGet();
            return true;
        });

        assertThat(result).isTrue();
        assertThat(delegateCalls.get()).isEqualTo(1);
        assertThat(DesktopOpenAlAudio.shouldSkipDefaultReopen(null, state)).isFalse();
    }

    @ParameterizedTest(name = "defaultDevice=\"{0}\" fails open")
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    @DisplayName("Default device reopen fails open when OS default device name is null or blank")
    void failsOpenWhenDefaultDeviceNameIsMissing(String defaultDevice) {
        var state = new ActiveDeviceState(true, "Built-in Audio Analog Stereo", defaultDevice);
        var delegateCalls = new AtomicInteger();

        boolean result = DesktopOpenAlAudio.handleSwitchOutputDevice(null, () -> state, _ -> {
            delegateCalls.incrementAndGet();
            return true;
        });

        assertThat(result).isTrue();
        assertThat(delegateCalls.get()).isEqualTo(1);
        assertThat(DesktopOpenAlAudio.shouldSkipDefaultReopen(null, state)).isFalse();
    }
}
