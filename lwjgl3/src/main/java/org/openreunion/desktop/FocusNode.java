package org.openreunion.desktop;

import java.util.Objects;

/** Semantic classification for keyboard-navigable regions across entry, toolbar, colony, and map screens. */
enum FocusRegionKind {
    TOOLBAR_COMMAND,
    TOOLBAR_PAGE_FLIP,
    ENTRY_ACTION,
    HERO_CARD,
    DIALOGUE_OPTION,
    DISK_SLOT,
    DISK_TOGGLE,
    PRODUCT_ROW,
    PLANET_DIRECTORY_CONTROL,
    SURFACE_CELL,
    ORBITING_BODY,
    SCENE_CONTROL
}

/**
 * Immutable keyboard focus stop carrying its semantic region kind, target anchor in {@code 320x200} scene coordinates,
 * and stable semantic identifier.
 */
record FocusNode(FocusRegionKind kind, int anchorX, int anchorY, String semanticTargetId) {
    FocusNode {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(semanticTargetId, "semanticTargetId");
    }
}
