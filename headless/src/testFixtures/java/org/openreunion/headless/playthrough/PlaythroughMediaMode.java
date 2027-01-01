package org.openreunion.headless.playthrough;

/** Media admission mode requested by a headless playthrough scenario. */
public enum PlaythroughMediaMode {
    /** Resource-free deterministic synthetic fixture session. */
    SYNTHETIC,
    /** Clean-room procedural-synthetic {@code MediaRecipe} exercising admission, INIT, and 47 procedural MAPs. */
    PROCEDURAL_SYNTHETIC,
    /** Original Floppy media directory admission. */
    FLOPPY,
    /** Official English CD media directory admission. */
    ENGLISH_CD,
    /** Requires both Floppy and Official English CD media directories to execute dual-edition parity checks. */
    DUAL_EDITION
}
