package org.openreunion.definitions;

/** Classifies closed-catalogue definition domains so keys cannot be confused across resource kinds. */
public enum DefinitionKind {
    SYSTEM("system"),
    BODY("body"),
    SURFACE_PROFILE("surface"),
    INVENTION("invention"),
    RECIPE("recipe"),
    ITEM("item"),
    FACILITY_TYPE("facility"),
    FACTION("faction");

    private final String wireName;

    DefinitionKind(String wireName) {
        this.wireName = wireName;
    }

    /** Returns the canonical wire kind name used in tagged references. */
    public String wireName() {
        return wireName;
    }
}
