package org.openreunion.session.workflow;

import java.util.Objects;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.i18n.LocalisedText;

/** Package-private ground encounter identity record carried from assignment into tactical resolution and END. */
record PendingGroundEncounter(
        BodyRef.Planet battlePlanet,
        BodyRef battleBody,
        FactionId attackerFaction,
        LocalisedText attackerDisplayName,
        boolean playerAttack) {
    PendingGroundEncounter {
        Objects.requireNonNull(battlePlanet, "battlePlanet");
        Objects.requireNonNull(battleBody, "battleBody");
        BodyRef.Planet bodyParent = battleBody.parentRef().orElseGet(() -> (BodyRef.Planet) battleBody);
        if (!bodyParent.equals(battlePlanet)) {
            throw new IllegalArgumentException(
                    "battleBody must belong to battlePlanet: " + battleBody + " vs " + battlePlanet);
        }
        Objects.requireNonNull(attackerFaction, "attackerFaction");
        Objects.requireNonNull(attackerDisplayName, "attackerDisplayName");
    }
}
