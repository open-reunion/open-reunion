package org.openreunion.desktop;

import java.util.Objects;
import org.openreunion.session.projection.NavigationScreen;

/**
 * Identifies an orbiting Star Map or Destination Picker body tracked by keyboard focus using its screen, star system,
 * zoomed parent planet (empty when unzoomed), and body identifier.
 */
record OrbitFollowTarget(NavigationScreen screen, String systemId, String zoomedPlanetId, String bodyId) {
    OrbitFollowTarget {
        Objects.requireNonNull(screen, "screen");
        Objects.requireNonNull(systemId, "systemId");
        Objects.requireNonNull(zoomedPlanetId, "zoomedPlanetId");
        Objects.requireNonNull(bodyId, "bodyId");
    }
}
