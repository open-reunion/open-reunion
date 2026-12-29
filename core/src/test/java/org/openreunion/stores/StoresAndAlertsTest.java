package org.openreunion.stores;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionKey.ItemId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.OreKind;

class StoresAndAlertsTest {
    private static final BodyRef HOME = BodyRef.planet(new SystemId("amnesty"), 5);
    private static final BodyRef MOON = BodyRef.moon(new SystemId("amnesty"), 5, 1);
    private static final BodyRef REMOTE = BodyRef.planet(new SystemId("amnesty"), 4);

    @Test
    @DisplayName("Stores keep home and remote ore stocks separated by actual body and keyed by ItemId")
    void separatesBodyOresAndItemInventoryByBody() {
        var stores = new Stores(
                HOME,
                OreStock.fromAmounts(new OreAmounts(100, 50, 0, 0, 0, 0)),
                Map.of(MOON, OreStock.fromAmounts(new OreAmounts(10, 20, 0, 0, 0, 0))),
                Map.of(new ItemId("satellite"), 3),
                new StorageAlertState());

        assertThat(stores.oresOn(HOME).get(OreKind.DETOXIN)).isEqualTo(100);
        assertThat(stores.oresOn(MOON).get(OreKind.DETOXIN)).isEqualTo(10);
        assertThat(stores.oresOn(REMOTE)).isEqualTo(OreStock.ZERO);
        assertThat(stores.itemCount(new ItemId("satellite"))).isEqualTo(3);

        stores.addItems(new ItemId("miner-droid"), 2);
        assertThat(stores.itemCount(new ItemId("miner-droid"))).isEqualTo(2);
        assertThat(stores.consumeItems(new ItemId("miner-droid"), 3)).isFalse();
        assertThat(stores.itemCount(new ItemId("miner-droid"))).isEqualTo(2);
        assertThat(stores.consumeItems(new ItemId("miner-droid"), 2)).isTrue();
        assertThat(stores.itemCount(new ItemId("miner-droid"))).isZero();

        assertThat(stores.consumeOres(HOME, new OreAmounts(100, 60, 0, 0, 0, 0)))
                .isFalse();
        assertThat(stores.oresOn(HOME).get(OreKind.DETOXIN)).isEqualTo(100);
        assertThat(stores.consumeOres(HOME, new OreAmounts(25, 10, 0, 0, 0, 0))).isTrue();
        assertThat(stores.oresOn(HOME).get(OreKind.DETOXIN)).isEqualTo(75);
        assertThat(stores.oresOn(HOME).get(OreKind.ENERGON)).isEqualTo(40);
    }

    @Test
    @DisplayName("Mining deposits permit one under-cap addition with signed 32-bit wrapping and isolate bodies")
    void miningDepositPermitsUnderCapAdditionWithoutPositiveClamp() {
        var stores = new Stores(
                HOME,
                new OreStock(9_999, 0, 0, 0, 0, 0),
                Map.of(MOON, OreStock.ZERO),
                Map.of(),
                new StorageAlertState());

        boolean mined = stores.addMinedIfBelowCapacity(HOME, OreKind.DETOXIN, 9, 10_000L);
        assertThat(mined).isTrue();
        assertThat(stores.oresOn(HOME).get(OreKind.DETOXIN)).isEqualTo(10_008);
        assertThat(stores.oresOn(MOON).get(OreKind.DETOXIN)).isZero();

        boolean refused = stores.addMinedIfBelowCapacity(HOME, OreKind.DETOXIN, 9, 10_000L);
        assertThat(refused).isFalse();
        assertThat(stores.oresOn(HOME).get(OreKind.DETOXIN)).isEqualTo(10_008);

        stores.addMinedIfBelowCapacity(MOON, OreKind.ENERGON, -51, 10_000L);
        assertThat(stores.oresOn(MOON).get(OreKind.ENERGON)).isEqualTo(-51);
        assertThatThrownBy(() -> stores.oresOn(MOON).toOreAmounts()).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName(
            "StorageAlertState fires once per full transition across ores on a body and re-arms only below capacity")
    void storageAlertLatchesAndRearmsPerBody() {
        var alerts = new StorageAlertState();

        // Crossing capacity on ore 1 triggers one alert and consumes the body's armed flag.
        assertThat(alerts.evaluateProduction(HOME, OreKind.DETOXIN, 10_000, 10_000L, true))
                .isTrue();
        // Repeated full checks or a second full ore while disarmed do not re-alert.
        assertThat(alerts.evaluateProduction(HOME, OreKind.DETOXIN, 10_000, 10_000L, true))
                .isFalse();
        assertThat(alerts.evaluateProduction(HOME, OreKind.ENERGON, 10_000, 10_000L, true))
                .isFalse();
        assertThat(alerts.entries().get(HOME))
                .isEqualTo(new StorageAlertState.Entry(HOME, EnumSet.of(OreKind.DETOXIN, OreKind.ENERGON), false));
        // Other bodies maintain independent alert latches.
        assertThat(alerts.evaluateProduction(MOON, OreKind.ENERGON, 10_000, 10_000L, true))
                .isTrue();

        // Clearing one tracked ore below capacity re-arms the body even while another tracked ore stays full.
        assertThat(alerts.evaluateProduction(HOME, OreKind.DETOXIN, 9_999, 10_000L, true))
                .isFalse();
        assertThat(alerts.entries().get(HOME))
                .isEqualTo(new StorageAlertState.Entry(HOME, EnumSet.of(OreKind.ENERGON), true));
        assertThat(alerts.evaluateProduction(HOME, OreKind.KREMIR, 10_000, 10_000L, true))
                .isTrue();
        assertThat(alerts.entries().get(HOME))
                .isEqualTo(new StorageAlertState.Entry(HOME, EnumSet.of(OreKind.ENERGON, OreKind.KREMIR), false));

        // When alerts are disabled, reaching capacity while armed still consumes arming without returning true.
        assertThat(alerts.evaluateProduction(HOME, OreKind.KREMIR, 9_999, 10_000L, false))
                .isFalse();
        assertThat(alerts.evaluateProduction(HOME, OreKind.KREMIR, 10_000, 10_000L, false))
                .isFalse();
        assertThat(alerts.evaluateProduction(HOME, OreKind.KREMIR, 10_000, 10_000L, true))
                .isFalse();
        assertThat(alerts.evaluateProduction(HOME, OreKind.TEXON, 10_000, 10_000L, true))
                .isFalse();

        // Untouched body reaching capacity with alerts disabled starts disarmed and does not alert later.
        assertThat(alerts.evaluateProduction(REMOTE, OreKind.DETOXIN, 10_000, 10_000L, false))
                .isFalse();
        assertThat(alerts.evaluateProduction(REMOTE, OreKind.DETOXIN, 10_000, 10_000L, true))
                .isFalse();
        assertThat(alerts.evaluateProduction(REMOTE, OreKind.ENERGON, 10_000, 10_000L, true))
                .isFalse();
    }

    @Test
    @DisplayName(
            "Disarmed empty fullOres entry persists across below-capacity checks until a fill-then-drain cycle re-arms it")
    void disarmedEmptyFullOresRequiresFillThenDrainToRearm() {
        var alerts = new StorageAlertState(List.of(new StorageAlertState.Entry(HOME, Set.of(), false)));

        assertThat(alerts.entries()).containsEntry(HOME, new StorageAlertState.Entry(HOME, Set.of(), false));

        // Below capacity on an untracked ore does not re-arm.
        assertThat(alerts.evaluateProduction(HOME, OreKind.DETOXIN, 5_000, 10_000L, true))
                .isFalse();
        assertThat(alerts.entries().get(HOME).armed()).isFalse();

        // Filling adds the ore while staying disarmed with no alert.
        assertThat(alerts.evaluateProduction(HOME, OreKind.DETOXIN, 10_000, 10_000L, true))
                .isFalse();
        assertThat(alerts.entries().get(HOME))
                .isEqualTo(new StorageAlertState.Entry(HOME, EnumSet.of(OreKind.DETOXIN), false));

        // Draining that tracked ore below capacity re-arms; filling again triggers one alert.
        assertThat(alerts.evaluateProduction(HOME, OreKind.DETOXIN, 9_999, 10_000L, true))
                .isFalse();
        assertThat(alerts.entries()).doesNotContainKey(HOME);
        assertThat(alerts.evaluateProduction(HOME, OreKind.DETOXIN, 10_000, 10_000L, true))
                .isTrue();
    }

    @Test
    @DisplayName("StorageAlertState Entry copies fullOres into an unmodifiable set in canonical OreKind order")
    void entryCopiesAndOrdersFullOresUnmodifiably() {
        var source = new LinkedHashSet<OreKind>();
        source.add(OreKind.TEXON);
        source.add(OreKind.DETOXIN);
        source.add(OreKind.KREMIR);

        var entry = new StorageAlertState.Entry(HOME, source, false);
        source.add(OreKind.RAENIUM);

        assertThat(List.copyOf(entry.fullOres())).containsExactly(OreKind.DETOXIN, OreKind.KREMIR, OreKind.TEXON);
        assertThatThrownBy(() -> entry.fullOres().add(OreKind.ENERGON))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(new StorageAlertState.Entry(HOME, Set.of(), true).fullOres()).isEmpty();

        var nullElementSet = new LinkedHashSet<>(Arrays.asList(OreKind.DETOXIN, null));
        assertThatThrownBy(() -> new StorageAlertState.Entry(HOME, nullElementSet, false))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new StorageAlertState.Entry(HOME, null, false))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new StorageAlertState.Entry(null, Set.of(), false))
                .isInstanceOf(NullPointerException.class);

        var duplicateEntry = new StorageAlertState.Entry(HOME, Set.of(OreKind.DETOXIN), false);
        assertThatThrownBy(() -> new StorageAlertState(List.of(entry, duplicateEntry)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("StorageAlertState clearBody resets tracking and copy isolates subsequent mutations")
    void clearBodyAndCopyIsolateAlertState() {
        var original = new StorageAlertState();
        assertThat(original.evaluateProduction(HOME, OreKind.DETOXIN, 10_000, 10_000L, true))
                .isTrue();
        StorageAlertState clone = original.copy();

        original.clearBody(HOME);
        assertThat(original.entries()).doesNotContainKey(HOME);
        assertThat(original.evaluateProduction(HOME, OreKind.DETOXIN, 10_000, 10_000L, true))
                .isTrue();

        assertThat(clone.entries().get(HOME))
                .isEqualTo(new StorageAlertState.Entry(HOME, EnumSet.of(OreKind.DETOXIN), false));
        assertThat(clone.evaluateProduction(HOME, OreKind.DETOXIN, 10_000, 10_000L, true))
                .isFalse();
    }

    @Test
    @DisplayName(
            "StorageAlertState preserves deterministic canonical body order across opposite insertion orders and copy clones")
    void storageAlertEntriesPreserveCanonicalBodyOrderAcrossInsertionOrdersAndCopy() {
        BodyRef earlier = BodyRef.moon(new SystemId("amnesty"), 4, 4);
        BodyRef later = MOON;

        var firstOrder = new StorageAlertState();
        firstOrder.evaluateProduction(later, OreKind.ENERGON, 10_000, 10_000L, true);
        firstOrder.evaluateProduction(earlier, OreKind.DETOXIN, 10_000, 10_000L, true);

        var secondOrder = new StorageAlertState();
        secondOrder.evaluateProduction(earlier, OreKind.DETOXIN, 10_000, 10_000L, true);
        secondOrder.evaluateProduction(later, OreKind.ENERGON, 10_000, 10_000L, true);

        assertThat(List.copyOf(firstOrder.entries().values()))
                .containsExactlyElementsOf(List.copyOf(secondOrder.entries().values()))
                .extracting(StorageAlertState.Entry::body)
                .containsExactly(earlier, later);

        assertThat(List.copyOf(firstOrder.copy().entries().values()))
                .isEqualTo(List.copyOf(secondOrder.copy().entries().values()));
    }
}
