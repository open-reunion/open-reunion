package org.openreunion.definitions;

import java.util.List;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.ItemId;
import org.openreunion.definitions.DefinitionKey.RecipeId;
import org.openreunion.definitions.DefinitionKey.SurfaceProfileId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.universe.BodyRef;

/**
 * Authoritative typed key and landmark-coordinate constants for the bundled standard campaign catalogue.
 *
 * <p>{@link DefinitionKey} and {@link BodyRef} remain open and data-driven so arbitrary JSON catalogues and synthetic
 * test fixtures continue to construct custom identifiers directly. Production code referencing the standard campaign
 * should use these constants instead of repeating raw literal constructors.
 */
public final class StandardCampaignKeys {
    private StandardCampaignKeys() {}

    /** Star-system identifiers in exact bundled {@code universe.json} order. */
    public static final class Systems {
        public static final SystemId AMNESTY = new SystemId("amnesty");
        public static final SystemId PHOENIX = new SystemId("phoenix");
        public static final SystemId MIRACH = new SystemId("mirach");
        public static final SystemId ANTARES = new SystemId("antares");
        public static final SystemId ORIONIS = new SystemId("orionis");
        public static final SystemId LYRAE = new SystemId("lyrae");
        public static final SystemId RIGEL = new SystemId("rigel");
        public static final SystemId SUN = new SystemId("sun");

        public static final List<SystemId> ALL = List.of(AMNESTY, PHOENIX, MIRACH, ANTARES, ORIONIS, LYRAE, RIGEL, SUN);

        private Systems() {}
    }

    /** Story and campaign landmark celestial coordinates within the bundled standard universe. */
    public static final class Bodies {
        public static final BodyRef.Planet NEW_EARTH = BodyRef.planet(Systems.AMNESTY, 5);
        public static final BodyRef.Planet JADE = BodyRef.planet(Systems.AMNESTY, 7);
        public static final BodyRef.Planet PHOENIX_1 = BodyRef.planet(Systems.PHOENIX, 1);
        public static final BodyRef.Planet PHOENIX_5 = BodyRef.planet(Systems.PHOENIX, 5);
        public static final BodyRef.Moon MIRACH_2_MOON_1 = BodyRef.moon(Systems.MIRACH, 2, 1);
        public static final BodyRef.Planet MIRACH_3 = BodyRef.planet(Systems.MIRACH, 3);
        public static final BodyRef.Planet RIGEL_1 = BodyRef.planet(Systems.RIGEL, 1);
        public static final BodyRef.Planet EARTH = BodyRef.planet(Systems.SUN, 3);

        public static final List<BodyRef> LANDMARKS =
                List.of(NEW_EARTH, JADE, PHOENIX_1, PHOENIX_5, MIRACH_2_MOON_1, MIRACH_3, RIGEL_1, EARTH);

        private Bodies() {}
    }

    /** Planetary surface-profile identifiers in exact bundled {@code surfaces.json} order. */
    public static final class Surfaces {
        public static final SurfaceProfileId EARTH_LIKE = new SurfaceProfileId("earth-like");
        public static final SurfaceProfileId GASEOUS = new SurfaceProfileId("gaseous");
        public static final SurfaceProfileId ICY = new SurfaceProfileId("icy");
        public static final SurfaceProfileId WATERY = new SurfaceProfileId("watery");
        public static final SurfaceProfileId TROPICAL = new SurfaceProfileId("tropical");
        public static final SurfaceProfileId DESERT = new SurfaceProfileId("desert");
        public static final SurfaceProfileId SWAMPY = new SurfaceProfileId("swampy");
        public static final SurfaceProfileId ROCKY = new SurfaceProfileId("rocky");
        public static final SurfaceProfileId TOO_HOT = new SurfaceProfileId("too-hot");
        public static final SurfaceProfileId NO_ATMOSPHERE = new SurfaceProfileId("no-atmosphere");
        public static final SurfaceProfileId UNCLASSIFIED = new SurfaceProfileId("unclassified");

        public static final List<SurfaceProfileId> ALL = List.of(
                EARTH_LIKE,
                GASEOUS,
                ICY,
                WATERY,
                TROPICAL,
                DESERT,
                SWAMPY,
                ROCKY,
                TOO_HOT,
                NO_ATMOSPHERE,
                UNCLASSIFIED);

        private Surfaces() {}
    }

    /** Technology invention identifiers in exact bundled {@code technology.json} order. */
    public static final class Inventions {
        public static final InventionId NUCLEAR_GENERATOR = new InventionId("nuclear-generator");
        public static final InventionId MINER_DROID = new InventionId("miner-droid");
        public static final InventionId SATELLITE = new InventionId("satellite");
        public static final InventionId SATELLITE_CARRIER = new InventionId("satellite-carrier");
        public static final InventionId MINER_STATION = new InventionId("miner-station");
        public static final InventionId TRANSFER_SHIP = new InventionId("transfer-ship");
        public static final InventionId CONTROL_CENTRE = new InventionId("control-centre");
        public static final InventionId COMMUNICATOR = new InventionId("communicator");
        public static final InventionId TRADE_SHIP = new InventionId("trade-ship");
        public static final InventionId HUNTER = new InventionId("hunter");
        public static final InventionId LASER_CANNON = new InventionId("laser-cannon");
        public static final InventionId RADIO = new InventionId("radio");
        public static final InventionId TWIN_LASER_GUN = new InventionId("twin-laser-gun");
        public static final InventionId HYPERSPACE_DRIVE = new InventionId("hyperspace-drive");
        public static final InventionId GALLEON = new InventionId("galleon");
        public static final InventionId STARFIGHTER = new InventionId("starfighter");
        public static final InventionId TROOPER = new InventionId("trooper");
        public static final InventionId TRACTOR_BEAM = new InventionId("tractor-beam");
        public static final InventionId PIRATE_SHIP = new InventionId("pirate-ship");
        public static final InventionId SPY_SATELLITE = new InventionId("spy-satellite");
        public static final InventionId BATTLE_TANK = new InventionId("battle-tank");
        public static final InventionId MISSILE = new InventionId("missile");
        public static final InventionId DESTROYER = new InventionId("destroyer");
        public static final InventionId SPACE_STATION = new InventionId("space-station");
        public static final InventionId SPY_SHIP = new InventionId("spy-ship");
        public static final InventionId AIRCRAFT = new InventionId("aircraft");
        public static final InventionId SOLAR_PLANT = new InventionId("solar-plant");
        public static final InventionId METEOR_DISINTEGRATOR = new InventionId("meteor-disintegrator");
        public static final InventionId ION_CANNON = new InventionId("ion-cannon");
        public static final InventionId RADIATION_SHIELD = new InventionId("radiation-shield");
        public static final InventionId PLASMA_GUN = new InventionId("plasma-gun");
        public static final InventionId MISSILE_LAUNCHER = new InventionId("missile-launcher");
        public static final InventionId CRUISER = new InventionId("cruiser");
        public static final InventionId MENTAL_RADAR = new InventionId("mental-radar");
        public static final InventionId ENERGY_SHIELD = new InventionId("energy-shield");

        public static final List<InventionId> ALL = List.of(
                NUCLEAR_GENERATOR,
                MINER_DROID,
                SATELLITE,
                SATELLITE_CARRIER,
                MINER_STATION,
                TRANSFER_SHIP,
                CONTROL_CENTRE,
                COMMUNICATOR,
                TRADE_SHIP,
                HUNTER,
                LASER_CANNON,
                RADIO,
                TWIN_LASER_GUN,
                HYPERSPACE_DRIVE,
                GALLEON,
                STARFIGHTER,
                TROOPER,
                TRACTOR_BEAM,
                PIRATE_SHIP,
                SPY_SATELLITE,
                BATTLE_TANK,
                MISSILE,
                DESTROYER,
                SPACE_STATION,
                SPY_SHIP,
                AIRCRAFT,
                SOLAR_PLANT,
                METEOR_DISINTEGRATOR,
                ION_CANNON,
                RADIATION_SHIELD,
                PLASMA_GUN,
                MISSILE_LAUNCHER,
                CRUISER,
                MENTAL_RADAR,
                ENERGY_SHIELD);

        private Inventions() {}
    }

    /** Manufacturing recipe identifiers in exact bundled {@code manufacturing.json} order. */
    public static final class Recipes {
        public static final RecipeId MINER_DROID = new RecipeId("miner-droid");
        public static final RecipeId SATELLITE = new RecipeId("satellite");
        public static final RecipeId SATELLITE_CARRIER = new RecipeId("satellite-carrier");
        public static final RecipeId MINER_STATION = new RecipeId("miner-station");
        public static final RecipeId TRANSFER_SHIP = new RecipeId("transfer-ship");
        public static final RecipeId TRADE_SHIP = new RecipeId("trade-ship");
        public static final RecipeId HUNTER = new RecipeId("hunter");
        public static final RecipeId LASER_CANNON = new RecipeId("laser-cannon");
        public static final RecipeId TWIN_LASER_GUN = new RecipeId("twin-laser-gun");
        public static final RecipeId GALLEON = new RecipeId("galleon");
        public static final RecipeId STARFIGHTER = new RecipeId("starfighter");
        public static final RecipeId TROOPER = new RecipeId("trooper");
        public static final RecipeId PIRATE_SHIP = new RecipeId("pirate-ship");
        public static final RecipeId SPY_SATELLITE = new RecipeId("spy-satellite");
        public static final RecipeId BATTLE_TANK = new RecipeId("battle-tank");
        public static final RecipeId MISSILE = new RecipeId("missile");
        public static final RecipeId DESTROYER = new RecipeId("destroyer");
        public static final RecipeId SPACE_STATION = new RecipeId("space-station");
        public static final RecipeId SPY_SHIP = new RecipeId("spy-ship");
        public static final RecipeId AIRCRAFT = new RecipeId("aircraft");
        public static final RecipeId SOLAR_PLANT = new RecipeId("solar-plant");
        public static final RecipeId PLASMA_GUN = new RecipeId("plasma-gun");
        public static final RecipeId MISSILE_LAUNCHER = new RecipeId("missile-launcher");
        public static final RecipeId CRUISER = new RecipeId("cruiser");

        public static final List<RecipeId> ALL = List.of(
                MINER_DROID,
                SATELLITE,
                SATELLITE_CARRIER,
                MINER_STATION,
                TRANSFER_SHIP,
                TRADE_SHIP,
                HUNTER,
                LASER_CANNON,
                TWIN_LASER_GUN,
                GALLEON,
                STARFIGHTER,
                TROOPER,
                PIRATE_SHIP,
                SPY_SATELLITE,
                BATTLE_TANK,
                MISSILE,
                DESTROYER,
                SPACE_STATION,
                SPY_SHIP,
                AIRCRAFT,
                SOLAR_PLANT,
                PLASMA_GUN,
                MISSILE_LAUNCHER,
                CRUISER);

        private Recipes() {}
    }

    /** Manufactured inventory item identifiers in exact bundled {@code manufacturing.json} order. */
    public static final class Items {
        public static final ItemId MINER_DROID = new ItemId("miner-droid");
        public static final ItemId SATELLITE = new ItemId("satellite");
        public static final ItemId SATELLITE_CARRIER = new ItemId("satellite-carrier");
        public static final ItemId MINER_STATION = new ItemId("miner-station");
        public static final ItemId TRANSFER_SHIP = new ItemId("transfer-ship");
        public static final ItemId TRADE_SHIP = new ItemId("trade-ship");
        public static final ItemId HUNTER = new ItemId("hunter");
        public static final ItemId LASER_CANNON = new ItemId("laser-cannon");
        public static final ItemId TWIN_LASER_GUN = new ItemId("twin-laser-gun");
        public static final ItemId GALLEON = new ItemId("galleon");
        public static final ItemId STARFIGHTER = new ItemId("starfighter");
        public static final ItemId TROOPER = new ItemId("trooper");
        public static final ItemId PIRATE_SHIP = new ItemId("pirate-ship");
        public static final ItemId SPY_SATELLITE = new ItemId("spy-satellite");
        public static final ItemId BATTLE_TANK = new ItemId("battle-tank");
        public static final ItemId MISSILE = new ItemId("missile");
        public static final ItemId DESTROYER = new ItemId("destroyer");
        public static final ItemId SPACE_STATION = new ItemId("space-station");
        public static final ItemId SPY_SHIP = new ItemId("spy-ship");
        public static final ItemId AIRCRAFT = new ItemId("aircraft");
        public static final ItemId SOLAR_PLANT = new ItemId("solar-plant");
        public static final ItemId PLASMA_GUN = new ItemId("plasma-gun");
        public static final ItemId MISSILE_LAUNCHER = new ItemId("missile-launcher");
        public static final ItemId CRUISER = new ItemId("cruiser");

        public static final List<ItemId> ALL = List.of(
                MINER_DROID,
                SATELLITE,
                SATELLITE_CARRIER,
                MINER_STATION,
                TRANSFER_SHIP,
                TRADE_SHIP,
                HUNTER,
                LASER_CANNON,
                TWIN_LASER_GUN,
                GALLEON,
                STARFIGHTER,
                TROOPER,
                PIRATE_SHIP,
                SPY_SATELLITE,
                BATTLE_TANK,
                MISSILE,
                DESTROYER,
                SPACE_STATION,
                SPY_SHIP,
                AIRCRAFT,
                SOLAR_PLANT,
                PLASMA_GUN,
                MISSILE_LAUNCHER,
                CRUISER);

        private Items() {}
    }

    /**
     * Facility-type identifiers in exact bundled {@code facilities.json} order.
     *
     * <p>{@code solar-plant} is deliberately omitted here because bundled {@code facilities.json} defines no surface
     * solar-plant facility (it exists only in {@link Inventions}, {@link Recipes}, and {@link Items}). Callers that
     * retain compatibility with custom or synthetic catalogues declaring a {@code solar-plant} facility construct that
     * {@link FacilityTypeId} separately.
     */
    public static final class Facilities {
        public static final FacilityTypeId COMMAND_CENTRE = new FacilityTypeId("command-centre");
        public static final FacilityTypeId NUCLEAR_GENERATOR = new FacilityTypeId("nuclear-generator");
        public static final FacilityTypeId WINDTRAP = new FacilityTypeId("windtrap");
        public static final FacilityTypeId MINE = new FacilityTypeId("mine");
        public static final FacilityTypeId DERRICK = new FacilityTypeId("derrick");
        public static final FacilityTypeId OBSERVATORY = new FacilityTypeId("observatory");
        public static final FacilityTypeId HOUSING = new FacilityTypeId("housing");
        public static final FacilityTypeId LEISURE_CENTRE = new FacilityTypeId("leisure-centre");
        public static final FacilityTypeId STADIUM = new FacilityTypeId("stadium");
        public static final FacilityTypeId CHURCH = new FacilityTypeId("church");
        public static final FacilityTypeId STORAGE_BAY = new FacilityTypeId("storage-bay");
        public static final FacilityTypeId SPACEPORT = new FacilityTypeId("spaceport");
        public static final FacilityTypeId UNIVERSITY = new FacilityTypeId("university");
        public static final FacilityTypeId PARK = new FacilityTypeId("park");
        public static final FacilityTypeId HOSPITAL = new FacilityTypeId("hospital");
        public static final FacilityTypeId FARM = new FacilityTypeId("farm");
        public static final FacilityTypeId RADAR = new FacilityTypeId("radar");
        public static final FacilityTypeId ION_CANNON = new FacilityTypeId("ion-cannon");
        public static final FacilityTypeId RADIATION_SHIELD = new FacilityTypeId("radiation-shield");
        public static final FacilityTypeId ENERGY_SHIELD = new FacilityTypeId("energy-shield");
        public static final FacilityTypeId FOOD_RESOURCES = new FacilityTypeId("food-resources");
        public static final FacilityTypeId BUILDER_PLANT = new FacilityTypeId("builder-plant");
        public static final FacilityTypeId VEHICLE_PLANT = new FacilityTypeId("vehicle-plant");
        public static final FacilityTypeId MEDICINE_PLANT = new FacilityTypeId("medicine-plant");
        public static final FacilityTypeId MINER_STATION = new FacilityTypeId("miner-station");

        public static final List<FacilityTypeId> ALL = List.of(
                COMMAND_CENTRE,
                NUCLEAR_GENERATOR,
                WINDTRAP,
                MINE,
                DERRICK,
                OBSERVATORY,
                HOUSING,
                LEISURE_CENTRE,
                STADIUM,
                CHURCH,
                STORAGE_BAY,
                SPACEPORT,
                UNIVERSITY,
                PARK,
                HOSPITAL,
                FARM,
                RADAR,
                ION_CANNON,
                RADIATION_SHIELD,
                ENERGY_SHIELD,
                FOOD_RESOURCES,
                BUILDER_PLANT,
                VEHICLE_PLANT,
                MEDICINE_PLANT,
                MINER_STATION);

        private Facilities() {}
    }

    /** Faction identifiers in exact bundled {@code forces.json} order. */
    public static final class Factions {
        public static final FactionId JAANOSIAN = new FactionId("jaanosian");
        public static final FactionId MORGRUL = new FactionId("morgrul");
        public static final FactionId KALL = new FactionId("kall");
        public static final FactionId PHELONIAN = new FactionId("phelonian");
        public static final FactionId ERAN = new FactionId("eran");
        public static final FactionId LISONIAN = new FactionId("lisonian");
        public static final FactionId UNDORLING = new FactionId("undorling");
        public static final FactionId HIRACHI = new FactionId("hirachi");
        public static final FactionId DRUEDIAN = new FactionId("druedian");
        public static final FactionId SYONIAN = new FactionId("syonian");
        public static final FactionId EARTHLING = new FactionId("earthling");

        public static final List<FactionId> ALL = List.of(
                JAANOSIAN, MORGRUL, KALL, PHELONIAN, ERAN, LISONIAN, UNDORLING, HIRACHI, DRUEDIAN, SYONIAN, EARTHLING);

        private Factions() {}
    }
}
