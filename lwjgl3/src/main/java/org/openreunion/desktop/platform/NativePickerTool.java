package org.openreunion.desktop.platform;

/** External OS chooser tools and their exit-code cancellation semantics. */
enum NativePickerTool {
    KDIALOG("kdialog", "kdialog", true),
    ZENITY("zenity", "zenity", true),
    // macOS osascript catches user cancel (-128) cleanly and exits 0 with empty stdout; exit 1 is an error.
    OSASCRIPT("osascript", "osascript", false),
    POWERSHELL("powershell", "powershell.exe", true);

    private final String toolName;
    private final String executableName;
    private final boolean treatsExitCodeOneAsCancel;

    NativePickerTool(String toolName, String executableName, boolean treatsExitCodeOneAsCancel) {
        this.toolName = toolName;
        this.executableName = executableName;
        this.treatsExitCodeOneAsCancel = treatsExitCodeOneAsCancel;
    }

    String toolName() {
        return toolName;
    }

    String executableName() {
        return executableName;
    }

    boolean isCancelExitCode(int exitCode) {
        return exitCode == 1 && treatsExitCodeOneAsCancel;
    }
}
