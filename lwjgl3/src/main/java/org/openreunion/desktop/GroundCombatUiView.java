package org.openreunion.desktop;

/**
 * Minimal UI-state contract consumed by {@link GroundCombatPresentation} without coupling to {@link DesktopUiState}.
 */
interface GroundCombatUiView {
    GroundOrderMode groundOrderMode();

    void setGroundOrderMode(GroundOrderMode mode);
}
