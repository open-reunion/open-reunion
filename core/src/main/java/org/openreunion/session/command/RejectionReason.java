package org.openreunion.session.command;

/** Machine-readable refusal and failure reasons returned by the command gateway and the headless command runner. */
public enum RejectionReason {
    NONE,
    WRONG_SESSION,
    STALE_REVISION,
    WRONG_PHASE,
    MEDIA_NOT_ADMITTED,
    MEDIA_REJECTED,
    INVALID_TARGET,
    UNKNOWN_COMMAND,
    UNKNOWN_IMPROVEMENT,
    TEST_CONTROL_UNAVAILABLE,
    SAVE_PENDING,
    SAVE_FAILED,
    LOAD_FAILED,
    SPACEPORT_REQUIRED,
    NO_REMOTE_LOCAL_FORCE,
    NO_HYPERDRIVE,
    PILOT_OUT_OF_RANGE,
    NO_FIGHTER,
    FIGHTER_UNSKILLED_FOR_GROUND,
    ASSAULT_NOT_AUTHORISED,
    SESSION_EXITED,
    SESSION_FAULTED
}
