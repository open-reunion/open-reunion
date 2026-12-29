package org.openreunion.session;

/** Runtime execution health latch governing command admission. */
public enum SessionHealth {
    HEALTHY,
    SESSION_FAULTED
}
