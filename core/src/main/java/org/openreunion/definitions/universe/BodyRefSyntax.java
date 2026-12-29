package org.openreunion.definitions.universe;

import java.util.Objects;
import org.openreunion.definitions.DefinitionKey;

/** Parses derived tagged celestial body keys ({@code <system>.p<planet>} or {@code <system>.p<planet>.m<moon>}). */
final class BodyRefSyntax {
    private BodyRefSyntax() {}

    static BodyRef parseTaggedKey(String taggedKey) {
        Objects.requireNonNull(taggedKey, "taggedKey");
        if (!DefinitionKey.BodyId.hasCanonicalShape(taggedKey)) {
            throw new IllegalArgumentException("Invalid tagged body key: '" + taggedKey + "'");
        }
        int split = taggedKey.indexOf('.');
        var systemId = new DefinitionKey.SystemId(taggedKey.substring(0, split));
        int moon = taggedKey.indexOf('.', split + 2);
        try {
            int planet = Integer.parseInt(taggedKey, split + 2, moon < 0 ? taggedKey.length() : moon, 10);
            if (moon < 0) {
                return BodyRef.planet(systemId, planet);
            }
            return BodyRef.moon(systemId, planet, Integer.parseInt(taggedKey, moon + 2, taggedKey.length(), 10));
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Ordinal overflow in tagged body key: '" + taggedKey + "'", ex);
        }
    }
}
