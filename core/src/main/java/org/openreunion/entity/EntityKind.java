package org.openreunion.entity;

/** Discriminates runtime entity namespaces so identities and allocators never collide across kinds. */
public enum EntityKind {
    FACILITY(false),
    PLAYER_FLEET(false),
    LOCAL_FORCE(false),
    FOREIGN_FORCE(true),
    NOTICE(false);

    private final boolean ownerScoped;

    EntityKind(boolean ownerScoped) {
        this.ownerScoped = ownerScoped;
    }

    /** Returns {@code true} when identities of this kind require a non-empty owner scope. */
    public boolean isOwnerScoped() {
        return ownerScoped;
    }
}
