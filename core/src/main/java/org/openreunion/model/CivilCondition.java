package org.openreunion.model;

/** Authoritative civil condition categories tracked as independent per-body, per-lifetime notice episodes. */
public enum CivilCondition {
    MEDICINE(1),
    HOSPITAL(1),
    STADIUM(1),
    UNIVERSITY(1),
    FOOD(1),
    HOUSING(1),
    LOW_MORALE(2);

    private final int maxTier;

    CivilCondition(int maxTier) {
        this.maxTier = maxTier;
    }

    /** Maximum mechanical escalation tier admitted for this condition. */
    public int maxTier() {
        return maxTier;
    }
}
