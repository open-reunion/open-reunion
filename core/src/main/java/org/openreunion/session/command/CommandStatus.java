package org.openreunion.session.command;

/** Structured execution outcome status for commands submitted through the command gateway. */
public enum CommandStatus {
    APPLIED,
    REJECTED,
    TERMINAL,
    SESSION_FAULTED
}
