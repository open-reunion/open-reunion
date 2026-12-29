package org.openreunion.desktop;

import com.badlogic.gdx.backends.lwjgl3.audio.OpenALLwjgl3Audio;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.ALC11;
import org.lwjgl.openal.EXTDisconnect;

/**
 * OpenAL backend wrapper that skips redundant default-device reopens triggered by unrelated enumerated sink churn.
 *
 * <p>libGDX's background device observer calls {@link #switchOutputDevice(String)} with {@code null} whenever the full
 * output-device list changes. On systems that dynamically discover unrelated network or peripheral sinks, reopening the
 * active device interrupts playback even when the OS default device is unchanged and still connected. Disconnect
 * recovery, actual OS default-device changes, and explicit named switches still delegate to {@link OpenALLwjgl3Audio}.
 */
final class DesktopOpenAlAudio extends OpenALLwjgl3Audio {
    record ActiveDeviceState(boolean connected, String currentDevice, String defaultDevice) {}

    DesktopOpenAlAudio() {
        super();
    }

    @Override
    public boolean switchOutputDevice(String deviceIdentifier) {
        // The superclass constructor starts the observer thread before subclass initialisation completes, so this
        // override must rely solely on static logic and live OpenAL queries.
        return handleSwitchOutputDevice(
                deviceIdentifier, DesktopOpenAlAudio::queryActiveDeviceState, super::switchOutputDevice);
    }

    static boolean shouldSkipDefaultReopen(String deviceIdentifier, ActiveDeviceState state) {
        if (deviceIdentifier != null || state == null || !state.connected()) {
            return false;
        }
        String current = state.currentDevice();
        String systemDefault = state.defaultDevice();
        return current != null && !current.isBlank() && current.equals(systemDefault);
    }

    static boolean handleSwitchOutputDevice(
            String deviceIdentifier, Supplier<ActiveDeviceState> stateSupplier, Predicate<String> reopenDelegate) {
        if (deviceIdentifier == null && shouldSkipDefaultReopen(null, stateSupplier.get())) {
            return true;
        }
        return reopenDelegate.test(deviceIdentifier);
    }

    private static ActiveDeviceState queryActiveDeviceState() {
        long context = ALC10.alcGetCurrentContext();
        if (context == 0L) {
            return null;
        }
        long device = ALC10.alcGetContextsDevice(context);
        if (device == 0L) {
            return null;
        }
        boolean connected = !ALC10.alcIsExtensionPresent(device, "ALC_EXT_disconnect")
                || ALC10.alcGetInteger(device, EXTDisconnect.ALC_CONNECTED) != 0;
        boolean enumerateAll = ALC10.alcIsExtensionPresent(0L, "ALC_ENUMERATE_ALL_EXT");
        int deviceEnum = enumerateAll ? ALC11.ALC_ALL_DEVICES_SPECIFIER : ALC10.ALC_DEVICE_SPECIFIER;
        int defaultEnum = enumerateAll ? ALC11.ALC_DEFAULT_ALL_DEVICES_SPECIFIER : ALC10.ALC_DEFAULT_DEVICE_SPECIFIER;
        String currentDevice = ALC10.alcGetString(device, deviceEnum);
        String defaultDevice = ALC10.alcGetString(0L, defaultEnum);
        return new ActiveDeviceState(connected, currentDevice, defaultDevice);
    }
}
