package org.openreunion.model;

/** Discovery and exploration state of a star system. */
public enum SystemKnowledge {
    HIDDEN,
    DISCOVERED,
    EXPLORED;

    /** Returns whether the system is open for reconnaissance, discovery, and ordinary display. */
    public boolean isOpen() {
        return this == EXPLORED;
    }
}
