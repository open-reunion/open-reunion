package org.openreunion.persistence;

/** Distinguishes manual and rolling native save capture modes. */
public enum SaveKind {
    MANUAL("manual"),
    AUTOSAVE("autosave"),
    QUICK_SAVE("quick-save");

    private final String wireName;

    SaveKind(String wireName) {
        this.wireName = wireName;
    }

    public String wireName() {
        return wireName;
    }
}
