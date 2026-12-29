package org.openreunion.headless;

import java.util.Locale;
import java.util.Optional;
import org.openreunion.io.json.StrictJsonBinder;
import org.openreunion.model.DestinationPickerMode;
import org.openreunion.model.DiscoveryRoute;
import org.openreunion.model.EranMissionTarget;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.LocalActor;
import org.openreunion.model.MainComputerMode;
import org.openreunion.model.OreKind;
import org.openreunion.model.ResearchDiscipline;
import org.openreunion.model.SpyReportKind;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.UnitClass;

/**
 * Authoritative headless JSON Lines wire-token schema and {@link StrictJsonBinder} instances.
 *
 * <p>Uses explicit exhaustive switches for every lowercase wire token so Java enum refactors cannot silently alter
 * headless CLI input or projection output. Enums serialised in UPPERCASE {@code Enum.name()} form on headless
 * projections ({@code LocalActor}, {@code CivilCondition}, {@code ResearchKnowledge}, {@code IntelligenceReportLevel},
 * {@code TradeRoutePhase}, {@code GroundUnitType}, {@code GroundUnitMode}) are intentionally omitted from
 * {@link #PROJECTION_BINDER}.
 */
final class HeadlessWireSchema {
    static final StrictJsonBinder COMMAND_BINDER = StrictJsonBinder.builder()
            .withEnum(FleetListMode.class, HeadlessWireSchema::wireKey)
            .withEnum(MainComputerMode.class, HeadlessWireSchema::wireKey)
            .build();

    static final StrictJsonBinder PROJECTION_BINDER = StrictJsonBinder.builder()
            .withEnum(DestinationPickerMode.class, HeadlessWireSchema::wireKey)
            .withEnum(DiscoveryRoute.class, HeadlessWireSchema::wireKey)
            .withEnum(EranMissionTarget.class, HeadlessWireSchema::wireKey)
            .withEnum(FactionRelation.class, HeadlessWireSchema::wireKey)
            .withEnum(FleetKind.class, HeadlessWireSchema::wireKey)
            .withEnum(FleetListMode.class, HeadlessWireSchema::wireKey)
            .withEnum(FleetStatus.class, HeadlessWireSchema::wireKey)
            .withEnum(MainComputerMode.class, HeadlessWireSchema::wireKey)
            .withEnum(OreKind.class, HeadlessWireSchema::wireKey)
            .withEnum(ResearchDiscipline.class, HeadlessWireSchema::wireKey)
            .withEnum(SpyReportKind.class, HeadlessWireSchema::wireKey)
            .withEnum(StaffRole.class, HeadlessWireSchema::wireKey)
            .withEnum(SystemKnowledge.class, HeadlessWireSchema::wireKey)
            .withEnum(UnitClass.class, HeadlessWireSchema::wireKey)
            .build();

    private HeadlessWireSchema() {}

    static String wireKey(DestinationPickerMode value) {
        return switch (value) {
            case MANUAL -> "manual";
            case TRADE_ROUTE -> "trade-route";
        };
    }

    static String wireKey(DiscoveryRoute value) {
        return switch (value) {
            case JADE_DEADLINE -> "jade-deadline";
            case OBSERVATORY -> "observatory";
            case FLEET -> "fleet";
            case MENTAL_RADAR -> "mental-radar";
        };
    }

    static String wireKey(EranMissionTarget value) {
        return switch (value) {
            case LISONIAN -> "lisonian";
            case UNDORLING -> "undorling";
        };
    }

    static String wireKey(FactionRelation value) {
        return switch (value) {
            case ELIMINATED -> "eliminated";
            case UNCONTACTED -> "uncontacted";
            case HOSTILE -> "hostile";
            case NEUTRAL -> "neutral";
            case ALLIED -> "allied";
        };
    }

    static String wireKey(FleetKind value) {
        return switch (value) {
            case ARMY -> "army";
            case TRADE -> "trade";
            case PIRATE -> "pirate";
            case CARRIER -> "carrier";
        };
    }

    static String wireKey(FleetListMode value) {
        return switch (value) {
            case MOBILE -> "mobile";
            case LOCAL -> "local";
        };
    }

    static String wireKey(FleetStatus value) {
        return switch (value) {
            case DOCKED -> "docked";
            case ORBITING -> "orbiting";
            case IN_TRANSIT -> "in-transit";
            case HYPERSPACE_JUMP -> "hyperspace-jump";
            case APPROACHING_JUMP -> "approaching-jump";
        };
    }

    static String wireKey(LocalActor value) {
        return switch (value) {
            case SPY_HUNTER -> "spy-hunter";
            case SPY -> "spy";
            case UNDORLING -> "undorling";
            case INFORMER -> "informer";
            case ERAN -> "eran";
            case BARTENDER -> "bartender";
            case BOUNTY_HUNTER -> "bounty-hunter";
            case UNCLASSIFIED_CONTACT -> "unclassified-contact";
            case PIRATE -> "pirate";
            case MKA_CONTACT -> "mka-contact";
        };
    }

    static String wireKey(MainComputerMode value) {
        return switch (value) {
            case OWNED -> "owned";
            case USEFUL -> "useful";
            case ALIEN -> "alien";
        };
    }

    static String wireKey(OreKind value) {
        return switch (value) {
            case DETOXIN -> "detoxin";
            case ENERGON -> "energon";
            case KREMIR -> "kremir";
            case LEPITIUM -> "lepitium";
            case RAENIUM -> "raenium";
            case TEXON -> "texon";
        };
    }

    static String wireKey(ResearchDiscipline value) {
        return switch (value) {
            case MATHEMATICS -> "mathematics";
            case PHYSICS -> "physics";
            case ELECTRONICS -> "electronics";
            case ARTIFICIAL_INTELLIGENCE -> "artificialIntelligence";
        };
    }

    static String wireKey(SpyReportKind value) {
        return switch (value) {
            case POLITICAL -> "political";
            case ARMY -> "army";
            case GARRISON -> "garrison";
            case WEAPONS -> "weapons";
        };
    }

    static String wireKey(StaffRole value) {
        return switch (value) {
            case PILOT -> "pilot";
            case BUILDER -> "builder";
            case FIGHTER -> "fighter";
            case DEVELOPER -> "developer";
        };
    }

    static String wireKey(SystemKnowledge value) {
        return switch (value) {
            case HIDDEN -> "hidden";
            case DISCOVERED -> "discovered";
            case EXPLORED -> "explored";
        };
    }

    static String wireKey(UnitClass value) {
        return switch (value) {
            case HUNTER -> "hunter";
            case STARFIGHTER -> "starfighter";
            case DESTROYER -> "destroyer";
            case CRUISER -> "cruiser";
            case TROOPER -> "trooper";
            case BATTLE_TANK -> "battle-tank";
            case AIRCRAFT -> "aircraft";
            case MISSILE_LAUNCHER -> "missile-launcher";
        };
    }

    /** Parses a case- and whitespace-tolerant CLI staff role token (wire key or enum name). */
    static Optional<StaffRole> parseTolerantStaffRole(String raw) {
        String normalised = raw.trim().toLowerCase(Locale.ROOT);
        for (StaffRole role : StaffRole.values()) {
            if (wireKey(role).equals(normalised)
                    || role.name().toLowerCase(Locale.ROOT).equals(normalised)) {
                return Optional.of(role);
            }
        }
        return Optional.empty();
    }

    /** Parses a case- and whitespace-tolerant CLI Space Local actor token (wire key or enum name). */
    static Optional<LocalActor> parseTolerantLocalActor(String raw) {
        String normalised = raw.trim().toLowerCase(Locale.ROOT);
        for (LocalActor actor : LocalActor.values()) {
            if (wireKey(actor).equals(normalised)
                    || actor.name().toLowerCase(Locale.ROOT).equals(normalised)) {
                return Optional.of(actor);
            }
        }
        return Optional.empty();
    }

    /** Parses a case- and whitespace-tolerant CLI ore kind token (wire key or enum name). */
    static Optional<OreKind> parseTolerantOreKind(String raw) {
        String normalised = raw.trim().toLowerCase(Locale.ROOT);
        for (OreKind ore : OreKind.values()) {
            if (wireKey(ore).equals(normalised)
                    || ore.name().toLowerCase(Locale.ROOT).equals(normalised)) {
                return Optional.of(ore);
            }
        }
        return Optional.empty();
    }
}
