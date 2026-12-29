package org.openreunion.session.workflow;

import java.util.Objects;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.forces.space.SpaceEncounterRoster;
import org.openreunion.i18n.LocalisedText;

/** Package-private tactical encounter staging record captured upon transitioning into Space Combat. */
record PendingSpaceEncounter(
        BodyRef.Planet battlePlanet,
        BodyRef battleBody,
        FactionId attackerFaction,
        LocalisedText attackerDisplayName,
        int attackerForceNumber,
        boolean groundMode,
        boolean raceMissionHigh,
        boolean playerAttack,
        int fighterGrade,
        SpaceEncounterRoster roster) {
    PendingSpaceEncounter {
        Objects.requireNonNull(battlePlanet, "battlePlanet");
        Objects.requireNonNull(battleBody, "battleBody");
        BodyRef.Planet bodyParent = battleBody.parentRef().orElseGet(() -> (BodyRef.Planet) battleBody);
        if (!bodyParent.equals(battlePlanet)) {
            throw new IllegalArgumentException(
                    "battleBody must belong to battlePlanet: " + battleBody + " vs " + battlePlanet);
        }
        Objects.requireNonNull(attackerFaction, "attackerFaction");
        Objects.requireNonNull(attackerDisplayName, "attackerDisplayName");
        Objects.requireNonNull(roster, "roster");
        if (attackerForceNumber < 0) {
            throw new IllegalArgumentException("attackerForceNumber cannot be negative: " + attackerForceNumber);
        }
        if (fighterGrade < 0 || fighterGrade > 3) {
            throw new IllegalArgumentException("fighterGrade out of range 0..3: " + fighterGrade);
        }
    }
}
