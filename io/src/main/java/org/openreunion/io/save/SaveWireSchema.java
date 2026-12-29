package org.openreunion.io.save;

import java.util.Optional;
import java.util.function.Function;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.io.json.StrictJsonBinder;
import org.openreunion.io.json.StrictJsonException;
import org.openreunion.model.CivilCondition;
import org.openreunion.model.EranMissionTarget;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.FleetKind;
import org.openreunion.model.FleetListMode;
import org.openreunion.model.FleetStatus;
import org.openreunion.model.ForeignForceActivity;
import org.openreunion.model.ForeignForceMission;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.LocalActor;
import org.openreunion.model.OreKind;
import org.openreunion.model.PlanetKnowledge;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SpaceLocalFlag;
import org.openreunion.model.SpyReportKind;
import org.openreunion.model.StaffRole;
import org.openreunion.model.SystemKnowledge;
import org.openreunion.model.TradeRoutePhase;
import org.openreunion.model.UnitClass;
import org.openreunion.persistence.ContinuationKind;
import org.openreunion.time.OpportunityGate;

/**
 * Authoritative Native Save v1 and New Game seed wire-token schema and {@link StrictJsonBinder}.
 *
 * <p>Uses explicit exhaustive switches rather than reflective {@code Enum.name()} derivation so adding or renaming a
 * Java enum constant cannot silently alter persisted wire tokens.
 */
final class SaveWireSchema {
    static final StrictJsonBinder BINDER = StrictJsonBinder.builder()
            .withEnum(CivilCondition.class, SaveWireSchema::wireKey)
            .withEnum(ContinuationKind.class, SaveWireSchema::wireKey)
            .withEnum(EranMissionTarget.class, SaveWireSchema::wireKey)
            .withEnum(FactionRelation.class, SaveWireSchema::wireKey)
            .withEnum(FleetKind.class, SaveWireSchema::wireKey)
            .withEnum(FleetListMode.class, SaveWireSchema::wireKey)
            .withEnum(FleetStatus.class, SaveWireSchema::wireKey)
            .withEnum(ForeignForceActivity.class, SaveWireSchema::wireKey)
            .withEnum(ForeignForceMission.class, SaveWireSchema::wireKey)
            .withEnum(IntelligenceReportLevel.class, SaveWireSchema::wireKey)
            .withEnum(LocalActor.class, SaveWireSchema::wireKey)
            .withEnum(OpportunityGate.Context.class, SaveWireSchema::wireKey)
            .withEnum(OpportunityGate.Phase.class, SaveWireSchema::wireKey)
            .withEnum(OreKind.class, SaveWireSchema::wireKey)
            .withEnum(PlanetKnowledge.class, SaveWireSchema::wireKey)
            .withEnum(ResearchKnowledge.class, SaveWireSchema::wireKey)
            .withEnum(SpaceLocalFlag.class, SaveWireSchema::wireKey)
            .withEnum(SpyReportKind.class, SaveWireSchema::wireKey)
            .withEnum(StaffRole.class, SaveWireSchema::wireKey)
            .withEnum(SystemKnowledge.class, SaveWireSchema::wireKey)
            .withEnum(TradeRoutePhase.class, SaveWireSchema::wireKey)
            .withEnum(UnitClass.class, SaveWireSchema::wireKey)
            .withStringType(SystemId.class, SystemId::value, parseExact(SystemId::new))
            .withStringType(BodyRef.class, BodyRef::taggedKey, parseExact(BodyRef::parseTaggedKey))
            .withStringType(BodyRef.Planet.class, BodyRef.Planet::taggedKey, SaveWireSchema::parsePlanetRef)
            .withStringType(FactionId.class, FactionId::value, parseExact(FactionId::new))
            .withStringType(InventionId.class, InventionId::value, parseExact(InventionId::new))
            .withStringType(FacilityTypeId.class, FacilityTypeId::value, parseExact(FacilityTypeId::new))
            .build();

    private SaveWireSchema() {}

    static String wireKey(CivilCondition value) {
        return switch (value) {
            case MEDICINE -> "medicine-shortage";
            case HOSPITAL -> "hospital-shortage";
            case STADIUM -> "stadium-shortage";
            case UNIVERSITY -> "university-shortage";
            case FOOD -> "food-shortage";
            case HOUSING -> "housing-shortage";
            case LOW_MORALE -> "low-morale";
        };
    }

    static String wireKey(ContinuationKind value) {
        return switch (value) {
            case AWAITING_INPUT -> "awaiting-input";
            case HOUR_READY -> "hour-ready";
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

    static String wireKey(ForeignForceActivity value) {
        return switch (value) {
            case DORMANT -> "dormant";
            case STATIONED -> "stationed";
            case IN_TRANSIT -> "in-transit";
        };
    }

    static String wireKey(ForeignForceMission value) {
        return switch (value) {
            case NONE -> "none";
            case STATIONED -> "stationed";
            case ASSAULT -> "assault";
            case HIGH_SPACE_ATTACK -> "high-space-attack";
            case HIGH_ASSAULT -> "high-assault";
        };
    }

    static String wireKey(IntelligenceReportLevel value) {
        return switch (value) {
            case NONE -> "none";
            case POLITICAL -> "political";
            case MILITARY -> "military";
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

    static String wireKey(OpportunityGate.Context value) {
        return switch (value) {
            case RUNNING -> "running";
            case DISK -> "disk";
            case PRODUCTION_EDITOR -> "production-editor";
            case SPACE_BATTLE -> "space-battle";
        };
    }

    static String wireKey(OpportunityGate.Phase value) {
        return switch (value) {
            case WAITING -> "waiting";
            case HELD -> "held";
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

    static String wireKey(PlanetKnowledge value) {
        return switch (value) {
            case HIDDEN -> "hidden";
            case DISCOVERABLE_OBSERVATORY_OR_FLEET -> "discoverable-observatory-or-fleet";
            case DISCOVERABLE_OBSERVATORY -> "discoverable-observatory";
            case DISCOVERABLE_MENTAL_RADAR -> "discoverable-mental-radar";
            case DISCOVERED -> "discovered";
            case EXPLORED -> "explored";
        };
    }

    static String wireKey(ResearchKnowledge value) {
        return switch (value) {
            case UNKNOWN -> "unknown";
            case AVAILABLE -> "available";
            case DEVELOPING -> "developing";
            case FOR_ANALYSIS -> "for-analysis";
            case ANALYSING -> "analysing";
            case DONE -> "done";
        };
    }

    static String wireKey(SpaceLocalFlag value) {
        return switch (value) {
            case SPY_HUNTER_INTRODUCED -> "spy-hunter-introduced";
            case SPY_CONTACTED -> "spy-contacted";
            case BARTENDER_SPY_HINT_GIVEN -> "bartender-spy-hint-given";
            case INFORMER_PIRATE_INTRO_PAID -> "informer-pirate-intro-paid";
            case BARTENDER_LEAGUE_TIP_PAID -> "bartender-league-tip-paid";
            case ERAN_LEAGUE_MISSION_ACCEPTED -> "eran-league-mission-accepted";
            case MKA_CONTACT_DISCLOSED -> "mka-contact-disclosed";
            case BOUNTY_HUNTER_REFUSED -> "bounty-hunter-refused";
            case PIRATE_DEAL_WINDOWS_OPENED -> "pirate-deal-windows-opened";
            case BARTENDER_PIRATE_HINT_GIVEN -> "bartender-pirate-hint-given";
            case BOUNTY_HUNTER_MET -> "bounty-hunter-met";
            case UNDORLING_PATRON_SPOKEN -> "undorling-patron-spoken";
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

    static String wireKey(TradeRoutePhase value) {
        return switch (value) {
            case FLYING -> "flying";
            case DOCKED -> "docked";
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

    static ForeignForceMission parseForeignForceMission(String token) {
        return switch (token) {
            case "none" -> ForeignForceMission.NONE;
            case "stationed" -> ForeignForceMission.STATIONED;
            case "assault" -> ForeignForceMission.ASSAULT;
            case "high-space-attack" -> ForeignForceMission.HIGH_SPACE_ATTACK;
            case "high-assault" -> ForeignForceMission.HIGH_ASSAULT;
            default -> throw new StrictJsonException("Unknown foreign force mission: " + token);
        };
    }

    static EranMissionTarget parseEranMissionTarget(String token) {
        return switch (token) {
            case "lisonian" -> EranMissionTarget.LISONIAN;
            case "undorling" -> EranMissionTarget.UNDORLING;
            default -> throw new StrictJsonException("Unknown eran-mission target: " + token);
        };
    }

    static SpyReportKind parseSpyReportKind(String token) {
        return switch (token) {
            case "political" -> SpyReportKind.POLITICAL;
            case "army" -> SpyReportKind.ARMY;
            case "garrison" -> SpyReportKind.GARRISON;
            case "weapons" -> SpyReportKind.WEAPONS;
            default -> throw new StrictJsonException("Unknown spy-assignment reportKind: " + token);
        };
    }

    static String decodeSavedScreen(String wireScreen) {
        return switch (wireScreen) {
            case "command-room" -> "COMMAND_ROOM";
            case "campaign-disk" -> "CAMPAIGN_DISK";
            case "alien-talk" -> "ALIEN_TALK";
            case "colony-surface" -> "COLONY_SURFACE";
            case "colony-info" -> "COLONY_INFO";
            case "personnel" -> "PERSONNEL";
            case "space-local" -> "SPACE_LOCAL";
            case "research" -> "RESEARCH";
            case "info-buy" -> "INFO_BUY";
            case "star-map" -> "STAR_MAP";
            case "ship-info" -> "SHIP_INFO";
            case "messages-log" -> "MESSAGES_LOG";
            case "fleet-control" -> "FLEET_CONTROL";
            case "cargo-manifest" -> "CARGO_MANIFEST";
            case "group-composition" -> "GROUP_COMPOSITION";
            case "main-computer" -> "MAIN_COMPUTER";
            case "trade-route-inspector" -> "TRADE_ROUTE_INSPECTOR";
            case "space-combat",
                    "space-combat-result",
                    "ground-assignment",
                    "ground-combat",
                    "ground-combat-result",
                    "defeat-ending",
                    "victory-ending" -> throw new StrictJsonException("Unsupported saved screen: " + wireScreen);
            default -> throw new StrictJsonException("Unsupported saved screen");
        };
    }

    static String encodeSavedScreen(String activeScreen) {
        return switch (activeScreen) {
            case "COMMAND_ROOM" -> "command-room";
            case "CAMPAIGN_DISK" -> "campaign-disk";
            case "ALIEN_TALK" -> "alien-talk";
            case "COLONY_SURFACE" -> "colony-surface";
            case "COLONY_INFO" -> "colony-info";
            case "PERSONNEL" -> "personnel";
            case "SPACE_LOCAL" -> "space-local";
            case "RESEARCH" -> "research";
            case "INFO_BUY" -> "info-buy";
            case "STAR_MAP" -> "star-map";
            case "SHIP_INFO" -> "ship-info";
            case "MESSAGES_LOG" -> "messages-log";
            case "FLEET_CONTROL" -> "fleet-control";
            case "CARGO_MANIFEST" -> "cargo-manifest";
            case "GROUP_COMPOSITION" -> "group-composition";
            case "MAIN_COMPUTER" -> "main-computer";
            case "TRADE_ROUTE_INSPECTOR" -> "trade-route-inspector";
            default -> throw new StrictJsonException("Unsupported saved screen: " + activeScreen);
        };
    }

    private static Optional<BodyRef.Planet> parsePlanetRef(String raw) {
        try {
            return BodyRef.parseTaggedKey(raw) instanceof BodyRef.Planet planet
                    ? Optional.of(planet)
                    : Optional.empty();
        } catch (IllegalArgumentException _) {
            return Optional.empty();
        }
    }

    private static <T> Function<String, Optional<T>> parseExact(Function<String, T> constructor) {
        return raw -> {
            try {
                return Optional.of(constructor.apply(raw));
            } catch (IllegalArgumentException _) {
                return Optional.empty();
            }
        };
    }
}
