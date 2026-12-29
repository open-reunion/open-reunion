package org.openreunion.colonies;

import java.util.Objects;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.model.CivilCondition;

/** Closed set of blocking civil notices produced during an eligible colony's hourly civil evaluation. */
public sealed interface CivilNoticeEvent
        permits CivilNoticeEvent.ConditionTriggered,
                CivilNoticeEvent.RadiationHit,
                CivilNoticeEvent.MeteorHarmless,
                CivilNoticeEvent.MeteorDestructive,
                CivilNoticeEvent.ColonyRevolted,
                CivilNoticeEvent.ColonyCollapsed {

    /** Body affected by this civil notice. */
    BodyRef body();

    /** Episode onset or escalation warning for a continuing civil condition. */
    record ConditionTriggered(BodyRef body, CivilCondition condition, int tier) implements CivilNoticeEvent {
        public ConditionTriggered {
            Objects.requireNonNull(body, "body");
            Objects.requireNonNull(condition, "condition");
            if (tier < 1 || tier > condition.maxTier()) {
                throw new IllegalArgumentException("Invalid notice tier " + tier + " for " + condition);
            }
        }
    }

    /** Radiation incident causing population casualties on an unshielded inner body. */
    record RadiationHit(BodyRef body, int casualties) implements CivilNoticeEvent {
        public RadiationHit {
            Objects.requireNonNull(body, "body");
        }
    }

    /** Harmless meteorite event reducing this hour's event morale target without damage. */
    record MeteorHarmless(BodyRef body) implements CivilNoticeEvent {
        public MeteorHarmless {
            Objects.requireNonNull(body, "body");
        }
    }

    /** Destructive meteorite impact removing a facility, causing casualties, and applying immediate morale shock. */
    record MeteorDestructive(BodyRef body, FacilityTypeId destroyedFacility, int casualties, boolean droidLost)
            implements CivilNoticeEvent {
        public MeteorDestructive {
            Objects.requireNonNull(body, "body");
            Objects.requireNonNull(destroyedFacility, "destroyedFacility");
        }
    }

    /** Revolt destroyed the colony after a failed revolt trial. */
    record ColonyRevolted(BodyRef body, boolean homeLost) implements CivilNoticeEvent {
        public ColonyRevolted {
            Objects.requireNonNull(body, "body");
        }
    }

    /** Terminal population collapse below 1,000 destroyed the colony prior to revolt evaluation. */
    record ColonyCollapsed(BodyRef body, boolean homeLost) implements CivilNoticeEvent {
        public ColonyCollapsed {
            Objects.requireNonNull(body, "body");
        }
    }
}
