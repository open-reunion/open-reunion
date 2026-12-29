package org.openreunion.forces;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.ItemId;
import org.openreunion.definitions.StandardCampaignKeys.Inventions;
import org.openreunion.definitions.StandardCampaignKeys.Items;
import org.openreunion.i18n.TextKey;
import org.openreunion.model.FleetEquipmentCategory;
import org.openreunion.model.FleetKind;
import org.openreunion.model.OreKind;
import org.openreunion.model.UnitClass;
import org.openreunion.stores.OreStock;

/**
 * Authoritative equipment layouts, weapon capacities, cargo weights, and empty/flight checks for mobile player fleets
 * and stationary local forces.
 */
public final class FleetEquipmentTables {
    /** Metadata describing a unit or attachment slot within a composition category. */
    public record EquipmentSlotSpec(
            ItemId itemId,
            InventionId productId,
            TextKey displayNameKey,
            int remoteStockIndex,
            List<Integer> capacities) {
        public EquipmentSlotSpec {
            Objects.requireNonNull(itemId, "itemId");
            Objects.requireNonNull(productId, "productId");
            Objects.requireNonNull(displayNameKey, "displayNameKey");
            capacities = List.copyOf(capacities);
        }

        /** Convenience constructor for attachment slots without per-ship capacities. */
        public EquipmentSlotSpec(ItemId itemId, InventionId productId, TextKey displayNameKey, int remoteStockIndex) {
            this(itemId, productId, displayNameKey, remoteStockIndex, List.of());
        }
    }

    /** Metadata describing one active generic cargo item slot in {@link FleetCargo#items()} and local force stores. */
    public record CargoItemSlotSpec(
            int slotIndex, ItemId itemId, InventionId productId, TextKey displayNameKey, int spaceTonnes) {
        public CargoItemSlotSpec {
            Objects.requireNonNull(itemId, "itemId");
            Objects.requireNonNull(productId, "productId");
            Objects.requireNonNull(displayNameKey, "displayNameKey");
        }
    }

    private static final List<EquipmentSlotSpec> CATEGORY_1_UNITS = List.of(
            unit(Items.HUNTER, Inventions.HUNTER, TextKey.FLEET_EQUIP_HUNTER, 1, List.of(2, 1, 0, 0)),
            unit(Items.STARFIGHTER, Inventions.STARFIGHTER, TextKey.FLEET_EQUIP_STARFIGHTER, 2, List.of(0, 4, 1, 0)),
            unit(Items.DESTROYER, Inventions.DESTROYER, TextKey.FLEET_EQUIP_DESTROYER, 3, List.of(0, 2, 4, 1)),
            unit(Items.CRUISER, Inventions.CRUISER, TextKey.FLEET_EQUIP_CRUISER, 4, List.of(0, 0, 6, 3)));

    private static final List<EquipmentSlotSpec> CATEGORY_1_WEAPONS = List.of(
            weapon(Items.LASER_CANNON, Inventions.LASER_CANNON, TextKey.FLEET_EQUIP_LASER_CANNON, 9),
            weapon(Items.TWIN_LASER_GUN, Inventions.TWIN_LASER_GUN, TextKey.FLEET_EQUIP_TWIN_LASER_GUN, 10),
            weapon(Items.MISSILE, Inventions.MISSILE, TextKey.FLEET_EQUIP_MISSILE, 11),
            weapon(Items.PLASMA_GUN, Inventions.PLASMA_GUN, TextKey.FLEET_EQUIP_PLASMA_GUN, 10));

    private static final List<EquipmentSlotSpec> CATEGORY_2_UNITS = List.of(
            unit(
                    Items.TRANSFER_SHIP,
                    Inventions.TRANSFER_SHIP,
                    TextKey.FLEET_EQUIP_TRANSFER_SHIP,
                    0,
                    List.of(0, 0, 0, 1)),
            unit(Items.TRADE_SHIP, Inventions.TRADE_SHIP, TextKey.FLEET_EQUIP_TRADE_SHIP, 0, List.of(0, 0, 0, 2)),
            unit(Items.PIRATE_SHIP, Inventions.PIRATE_SHIP, TextKey.FLEET_EQUIP_PIRATE_SHIP, 0, List.of(2, 2, 1, 0)),
            unit(Items.GALLEON, Inventions.GALLEON, TextKey.FLEET_EQUIP_GALLEON, 0, List.of(1, 0, 0, 5)));

    private static final List<EquipmentSlotSpec> CATEGORY_2_WEAPONS = List.of(
            weapon(Items.LASER_CANNON, Inventions.LASER_CANNON, TextKey.FLEET_EQUIP_LASER_CANNON, 9),
            weapon(Items.TWIN_LASER_GUN, Inventions.TWIN_LASER_GUN, TextKey.FLEET_EQUIP_TWIN_LASER_GUN, 10),
            weapon(Items.MISSILE, Inventions.MISSILE, TextKey.FLEET_EQUIP_MISSILE, 11),
            weapon(Items.MINER_STATION, Inventions.MINER_STATION, TextKey.FLEET_EQUIP_MINER_STATION, 0));

    private static final List<EquipmentSlotSpec> CATEGORY_3_UNITS = List.of(
            unit(Items.TROOPER, Inventions.TROOPER, TextKey.FLEET_EQUIP_TROOPER, 5, List.of(1, 0, 0, 0)),
            unit(Items.BATTLE_TANK, Inventions.BATTLE_TANK, TextKey.FLEET_EQUIP_BATTLE_TANK, 6, List.of(3, 1, 0, 0)),
            unit(Items.AIRCRAFT, Inventions.AIRCRAFT, TextKey.FLEET_EQUIP_AIRCRAFT, 7, List.of(0, 4, 1, 0)),
            unit(
                    Items.MISSILE_LAUNCHER,
                    Inventions.MISSILE_LAUNCHER,
                    TextKey.FLEET_EQUIP_MISSILE_LAUNCHER,
                    8,
                    List.of(0, 0, 5, 0)));

    private static final List<EquipmentSlotSpec> CATEGORY_3_WEAPONS = List.of(
            weapon(Items.LASER_CANNON, Inventions.LASER_CANNON, TextKey.FLEET_EQUIP_LASER_CANNON, 9),
            weapon(Items.TWIN_LASER_GUN, Inventions.TWIN_LASER_GUN, TextKey.FLEET_EQUIP_TWIN_LASER_GUN, 10),
            weapon(Items.MISSILE, Inventions.MISSILE, TextKey.FLEET_EQUIP_MISSILE, 11));

    private static final List<EquipmentSlotSpec> CATEGORY_4_UNITS = List.of(unit(
            Items.SATELLITE_CARRIER,
            Inventions.SATELLITE_CARRIER,
            TextKey.FLEET_EQUIP_SATELLITE_CARRIER,
            0,
            List.of(1, 1, 1, 1)));

    private static final List<EquipmentSlotSpec> CATEGORY_4_WEAPONS = List.of(
            weapon(Items.SATELLITE, Inventions.SATELLITE, TextKey.FLEET_EQUIP_SATELLITE, 0),
            weapon(Items.SPY_SATELLITE, Inventions.SPY_SATELLITE, TextKey.FLEET_EQUIP_SPY_SATELLITE, 0),
            weapon(Items.SPY_SHIP, Inventions.SPY_SHIP, TextKey.FLEET_EQUIP_SPY_SHIP, 0),
            weapon(Items.SOLAR_PLANT, Inventions.SOLAR_PLANT, TextKey.FLEET_EQUIP_SOLAR_PLANT, 0));

    private static final List<UnitClass> SPACE_CLASSES =
            List.of(UnitClass.HUNTER, UnitClass.STARFIGHTER, UnitClass.DESTROYER, UnitClass.CRUISER);

    private static final List<UnitClass> GROUND_CLASSES =
            List.of(UnitClass.TROOPER, UnitClass.BATTLE_TANK, UnitClass.AIRCRAFT, UnitClass.MISSILE_LAUNCHER);

    private static final int[] CARGO_UNIT_SPACE = {500, 2000, 1000, 8000};
    private static final int[] CARGO_ITEM_SPACE = {18000, 0, 0, 0, 3000, 7000, 4000, 10000, 20, 50, 100, 70, 500};

    private static final List<CargoItemSlotSpec> ACTIVE_CARGO_ITEMS = List.of(
            cargoItem(0, Items.HUNTER, Inventions.HUNTER, TextKey.FLEET_CARGO_ITEM_HUNTER, 18000),
            cargoItem(4, Items.TROOPER, Inventions.TROOPER, TextKey.FLEET_CARGO_ITEM_TROOPER, 3000),
            cargoItem(5, Items.BATTLE_TANK, Inventions.BATTLE_TANK, TextKey.FLEET_CARGO_ITEM_BATTLE_TANK, 7000),
            cargoItem(6, Items.AIRCRAFT, Inventions.AIRCRAFT, TextKey.FLEET_CARGO_ITEM_AIRCRAFT, 4000),
            cargoItem(
                    7,
                    Items.MISSILE_LAUNCHER,
                    Inventions.MISSILE_LAUNCHER,
                    TextKey.FLEET_CARGO_ITEM_MISSILE_LAUNCHER,
                    10000),
            cargoItem(8, Items.LASER_CANNON, Inventions.LASER_CANNON, TextKey.FLEET_CARGO_ITEM_LASER_CANNON, 20),
            cargoItem(9, Items.TWIN_LASER_GUN, Inventions.TWIN_LASER_GUN, TextKey.FLEET_CARGO_ITEM_TWIN_LASER_GUN, 50),
            cargoItem(10, Items.MISSILE, Inventions.MISSILE, TextKey.FLEET_CARGO_ITEM_MISSILE, 100),
            cargoItem(11, Items.PLASMA_GUN, Inventions.PLASMA_GUN, TextKey.FLEET_CARGO_ITEM_PLASMA_GUN, 70),
            cargoItem(12, Items.MINER_DROID, Inventions.MINER_DROID, TextKey.FLEET_CARGO_ITEM_MINER_DROID, 500));

    private FleetEquipmentTables() {}

    /**
     * Returns the physical composition row index ({@code 0} or {@code 1}) backing {@code category} for {@code kind}.
     */
    public static int physicalRow(FleetKind kind, FleetEquipmentCategory category) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(category, "category");
        if (!kind.usesCategory(category)) {
            throw new IllegalArgumentException("Category " + category + " is not valid for kind " + kind);
        }
        return switch (kind) {
            case ARMY -> category == FleetEquipmentCategory.SPACE_SHIPS ? 0 : 1;
            case TRADE -> 0;
            case PIRATE -> category == FleetEquipmentCategory.SPACE_SHIPS ? 0 : 1;
            case CARRIER -> 0;
        };
    }

    /** Returns the physical unit row index ({@code 0} space or {@code 1} ground) for a local planet force. */
    public static int planetForceRow(FleetEquipmentCategory category) {
        Objects.requireNonNull(category, "category");
        return switch (category) {
            case SPACE_SHIPS -> 0;
            case GROUND_UNITS -> 1;
            case TRADE_SHIPS, SATELLITE_CARRIER ->
                throw new IllegalArgumentException(
                        "Planet force supports only SPACE_SHIPS and GROUND_UNITS, got " + category);
        };
    }

    /** Returns the unit slots defined for composition {@code category}. */
    public static List<EquipmentSlotSpec> unitSlots(FleetEquipmentCategory category) {
        Objects.requireNonNull(category, "category");
        return switch (category) {
            case SPACE_SHIPS -> CATEGORY_1_UNITS;
            case TRADE_SHIPS -> CATEGORY_2_UNITS;
            case GROUND_UNITS -> CATEGORY_3_UNITS;
            case SATELLITE_CARRIER -> CATEGORY_4_UNITS;
        };
    }

    /** Returns the attachment/weapon columns exposed in {@code category} for mobile kind {@code kind}. */
    public static List<EquipmentSlotSpec> attachmentSlots(FleetKind kind, FleetEquipmentCategory category) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(category, "category");
        if (!kind.usesCategory(category)) {
            throw new IllegalArgumentException("Category " + category + " is not valid for kind " + kind);
        }
        return switch (category) {
            case SPACE_SHIPS -> CATEGORY_1_WEAPONS;
            case TRADE_SHIPS -> kind == FleetKind.PIRATE ? CATEGORY_2_WEAPONS.subList(0, 3) : CATEGORY_2_WEAPONS;
            case GROUND_UNITS -> CATEGORY_3_WEAPONS;
            case SATELLITE_CARRIER -> CATEGORY_4_WEAPONS;
        };
    }

    /** Returns the attachment/weapon columns exposed in {@code category} for local forces. */
    public static List<EquipmentSlotSpec> planetForceAttachmentSlots(FleetEquipmentCategory category) {
        Objects.requireNonNull(category, "category");
        return switch (category) {
            case SPACE_SHIPS -> CATEGORY_1_WEAPONS;
            case GROUND_UNITS -> CATEGORY_3_WEAPONS;
            case TRADE_SHIPS, SATELLITE_CARRIER ->
                throw new IllegalArgumentException("Unsupported planet-force category: " + category);
        };
    }

    /** Returns the maximum number of attachment {@code weaponSlot} per single ship of {@code shipSlot}. */
    public static int perUnitCapacity(FleetEquipmentCategory category, int shipSlot, int weaponSlot) {
        List<EquipmentSlotSpec> units = unitSlots(category);
        if (shipSlot < 0 || shipSlot >= units.size()) {
            throw new IllegalArgumentException("Ship slot out of bounds: " + shipSlot);
        }
        List<Integer> caps = units.get(shipSlot).capacities();
        if (weaponSlot < 0 || weaponSlot >= caps.size()) {
            throw new IllegalArgumentException("Weapon slot out of bounds: " + weaponSlot);
        }
        return caps.get(weaponSlot);
    }

    /** Returns the ordered {@link UnitClass} list mapped to Category 1 space slots {@code 0..3}. */
    public static List<UnitClass> spaceClasses() {
        return SPACE_CLASSES;
    }

    /** Returns the ordered {@link UnitClass} list mapped to Category 3 ground slots {@code 0..3}. */
    public static List<UnitClass> groundClasses() {
        return GROUND_CLASSES;
    }

    /**
     * Returns whether {@code fleet} has at least one eligible space/flight ship required for launching, docking, or
     * movement orders. Ground units alone do not satisfy this test for army groups.
     */
    public static boolean hasFlightCapableShip(PlayerFleet fleet) {
        Objects.requireNonNull(fleet, "fleet");
        FleetComposition comp = fleet.composition();
        return switch (fleet.kind()) {
            case ARMY -> !comp.rowCountsEmpty(0);
            case TRADE -> !comp.rowCountsEmpty(0);
            case PIRATE -> !comp.rowCountsEmpty(0) || !comp.rowCountsEmpty(1);
            case CARRIER -> comp.slot(0, 0).count() > 0;
        };
    }

    /** Returns whether every ship and ground unit hull count active for {@code fleet}'s kind is zero. */
    public static boolean hasEmptyUnitHulls(PlayerFleet fleet) {
        Objects.requireNonNull(fleet, "fleet");
        FleetComposition comp = fleet.composition();
        return switch (fleet.kind()) {
            case ARMY, PIRATE -> comp.rowCountsEmpty(0) && comp.rowCountsEmpty(1);
            case TRADE -> comp.rowCountsEmpty(0);
            case CARRIER -> comp.slot(0, 0).count() == 0;
        };
    }

    /** Returns whether every active attachment/weapon slot for {@code fleet}'s kind is zero. */
    public static boolean hasEmptyAttachments(PlayerFleet fleet) {
        Objects.requireNonNull(fleet, "fleet");
        FleetComposition comp = fleet.composition();
        return switch (fleet.kind()) {
            case ARMY, PIRATE -> {
                for (int r = 0; r < FleetComposition.ROW_COUNT; r++) {
                    for (int s = 0; s < FleetComposition.SLOTS_PER_ROW; s++) {
                        if (comp.slot(r, s).totalAttachments() != 0) {
                            yield false;
                        }
                    }
                }
                yield true;
            }
            case TRADE -> {
                for (int s = 0; s < FleetComposition.SLOTS_PER_ROW; s++) {
                    if (comp.slot(0, s).totalAttachments() != 0) {
                        yield false;
                    }
                }
                yield true;
            }
            case CARRIER -> comp.slot(0, 0).totalAttachments() == 0;
        };
    }

    /** Returns the generic cargo item slot specification for {@code slotIndex}, or empty when unused/out of range. */
    public static Optional<CargoItemSlotSpec> cargoItemSlot(int slotIndex) {
        for (CargoItemSlotSpec spec : ACTIVE_CARGO_ITEMS) {
            if (spec.slotIndex() == slotIndex) {
                return Optional.of(spec);
            }
        }
        return Optional.empty();
    }

    /**
     * Returns the signed 32-bit wrapped total cargo capacity in tonnes across row 0 ships, independent of local body
     * storage.
     */
    public static long shipCargoCapacityTonnes(PlayerFleet fleet) {
        Objects.requireNonNull(fleet, "fleet");
        FleetComposition comp = fleet.composition();
        int sum = 0;
        for (int s = 0; s < CARGO_UNIT_SPACE.length; s++) {
            sum += comp.slot(0, s).count() * CARGO_UNIT_SPACE[s];
        }
        return sum;
    }

    /** Returns signed 32-bit wrapped total cargo hold space used in tonnes by ores and carried cargo items. */
    public static long usedCargoSpaceTonnes(PlayerFleet fleet) {
        Objects.requireNonNull(fleet, "fleet");
        FleetCargo cargo = fleet.cargo();
        OreStock ores = cargo.ores();
        int used = 0;
        for (OreKind oreKind : OreKind.values()) {
            used += ores.get(oreKind);
        }
        List<Integer> items = cargo.items();
        for (int i = 0; i < FleetCargo.ITEM_SLOT_COUNT; i++) {
            used += items.get(i) * CARGO_ITEM_SPACE[i];
        }
        return used;
    }

    /** Returns signed 32-bit wrapped available cargo room ({@code shipCap - shipUsed}), which may be negative. */
    public static int availableCargoRoomTonnes(PlayerFleet fleet) {
        int cap = (int) shipCargoCapacityTonnes(fleet);
        int used = (int) usedCargoSpaceTonnes(fleet);
        return cap - used;
    }

    private static CargoItemSlotSpec cargoItem(
            int slotIndex, ItemId itemId, InventionId productId, TextKey displayNameKey, int spaceTonnes) {
        return new CargoItemSlotSpec(slotIndex, itemId, productId, displayNameKey, spaceTonnes);
    }

    private static EquipmentSlotSpec unit(
            ItemId itemId,
            InventionId productId,
            TextKey displayNameKey,
            int remoteStockIndex,
            List<Integer> capacities) {
        return new EquipmentSlotSpec(itemId, productId, displayNameKey, remoteStockIndex, capacities);
    }

    private static EquipmentSlotSpec weapon(
            ItemId itemId, InventionId productId, TextKey displayNameKey, int remoteStockIndex) {
        return new EquipmentSlotSpec(itemId, productId, displayNameKey, remoteStockIndex);
    }
}
