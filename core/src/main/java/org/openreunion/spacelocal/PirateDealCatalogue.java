package org.openreunion.spacelocal;

import java.util.List;
import org.openreunion.definitions.StandardCampaignKeys.Items;
import org.openreunion.model.OreKind;
import org.openreunion.spacelocal.PirateDealDefinition.ItemReward;
import org.openreunion.spacelocal.PirateDealDefinition.OreReward;

/** Closed catalogue of the ten authored Pirate deal templates. */
public final class PirateDealCatalogue {
    private static final List<PirateDealDefinition> DEALS = List.of(
            new PirateDealDefinition(
                    1,
                    2,
                    70,
                    0,
                    0,
                    15,
                    2,
                    0,
                    2,
                    1,
                    2,
                    List.of(
                            new OreReward(OreKind.DETOXIN, 31_000),
                            new OreReward(OreKind.ENERGON, 30_500),
                            new OreReward(OreKind.RAENIUM, 20_000),
                            new OreReward(OreKind.TEXON, 10_000))),
            new PirateDealDefinition(2, 3, 90, 0, 3, 1, 0, 0, 3, 12, 12, List.of(new ItemReward(Items.AIRCRAFT, 2))),
            new PirateDealDefinition(
                    3,
                    1,
                    100,
                    0,
                    4,
                    0,
                    0,
                    0,
                    5,
                    0,
                    0,
                    List.of(new OreReward(OreKind.RAENIUM, 10_000), new OreReward(OreKind.TEXON, 16_000))),
            new PirateDealDefinition(
                    4,
                    2,
                    60,
                    0,
                    7,
                    0,
                    0,
                    0,
                    7,
                    20,
                    20,
                    List.of(
                            new OreReward(OreKind.KREMIR, 20_000),
                            new OreReward(OreKind.LEPITIUM, 13_560),
                            new OreReward(OreKind.ENERGON, 12_400))),
            new PirateDealDefinition(5, 3, 40, 0, 8, 0, 0, 0, 8, 15, 0, List.of(new ItemReward(Items.BATTLE_TANK, 30))),
            new PirateDealDefinition(
                    6,
                    2,
                    80,
                    0,
                    11,
                    10,
                    2,
                    0,
                    11,
                    10,
                    29,
                    List.of(
                            new OreReward(OreKind.ENERGON, 36_000),
                            new OreReward(OreKind.KREMIR, 40_000),
                            new OreReward(OreKind.RAENIUM, 20_000))),
            new PirateDealDefinition(
                    7,
                    2,
                    80,
                    1,
                    0,
                    1,
                    0,
                    1,
                    1,
                    1,
                    1,
                    List.of(
                            new OreReward(OreKind.KREMIR, 15_000),
                            new OreReward(OreKind.LEPITIUM, 15_000),
                            new OreReward(OreKind.RAENIUM, 14_000),
                            new OreReward(OreKind.TEXON, 15_500))),
            new PirateDealDefinition(
                    8,
                    2,
                    65,
                    1,
                    4,
                    0,
                    0,
                    1,
                    5,
                    0,
                    0,
                    List.of(new ItemReward(Items.SPY_SHIP, 8), new ItemReward(Items.MISSILE_LAUNCHER, 2))),
            new PirateDealDefinition(
                    9,
                    2,
                    100,
                    1,
                    6,
                    0,
                    0,
                    1,
                    6,
                    0,
                    24,
                    List.of(
                            new OreReward(OreKind.KREMIR, 2_900),
                            new OreReward(OreKind.LEPITIUM, 30_000),
                            new OreReward(OreKind.ENERGON, 25_000),
                            new OreReward(OreKind.TEXON, 19_400))),
            new PirateDealDefinition(
                    10, 3, 60, 2, 4, 0, 0, 2, 6, 0, 0, List.of(new ItemReward(Items.MISSILE_LAUNCHER, 25))));

    private PirateDealCatalogue() {}

    /** Returns all ten authored deal definitions in 1-based ordinal order. */
    public static List<PirateDealDefinition> all() {
        return DEALS;
    }

    /** Returns the deal definition at 1-based index {@code 1..10}. */
    public static PirateDealDefinition byIndex(int dealIndex) {
        if (dealIndex < 1 || dealIndex > DEALS.size()) {
            throw new IllegalArgumentException("Deal index must be 1..10: " + dealIndex);
        }
        return DEALS.get(dealIndex - 1);
    }
}
