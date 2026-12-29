package org.openreunion.manufacturing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.ItemId;
import org.openreunion.definitions.DefinitionKey.RecipeId;
import org.openreunion.definitions.manufacturing.BuildSite;
import org.openreunion.definitions.manufacturing.ManufacturingRecipe;
import org.openreunion.definitions.technology.InventionDefinition;
import org.openreunion.definitions.technology.ResearchRequirement;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.manufacturing.ManufacturingState.EditorOutcome;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.OreKind;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.stores.OreStock;
import org.openreunion.stores.StorageAlertState;
import org.openreunion.stores.Stores;
import org.openreunion.technology.TechnologyIdeas;
import org.openreunion.treasury.Treasury;

class ManufacturingStateTest {
    private static final BodyRef HOME = BodyRef.parseTaggedKey("amnesty.p5");
    private static final RecipeId SATELLITE_RECIPE = new RecipeId("satellite");
    private static final RecipeId TRANSFER_SHIP_RECIPE = new RecipeId("transfer-ship");
    private static final RecipeId DESTROYER_RECIPE = new RecipeId("destroyer");
    private static final ItemId SATELLITE_ITEM = new ItemId("satellite");
    private static final ItemId SPACE_STATION_ITEM = new ItemId("space-station");

    @Test
    @DisplayName(
            "Quantity editor rejects unknown recipes, unresearched inventions, and space-built warships lacking Space Station stock")
    void refusesIneligibleRecipes() {
        var catalogue = manufacturingCatalogue();
        var tech = new TechnologyIdeas(
                List.of(
                        new InventionId("satellite"),
                        new InventionId("transfer-ship"),
                        new InventionId("space-station"),
                        new InventionId("destroyer")),
                Map.of(
                        new InventionId("satellite"), ResearchKnowledge.AVAILABLE,
                        new InventionId("transfer-ship"), ResearchKnowledge.DONE,
                        new InventionId("space-station"), ResearchKnowledge.DONE,
                        new InventionId("destroyer"), ResearchKnowledge.DONE));
        var state = ManufacturingState.empty(catalogue, 10);
        var treasury = new Treasury(500_000L, 0);
        var stores = new Stores(
                HOME,
                new OreStock(50_000, 50_000, 50_000, 50_000, 50_000, 50_000),
                Map.of(),
                Map.of(),
                new StorageAlertState());

        assertThat(state.openEditor(new RecipeId("unknown-item"), catalogue, tech, treasury, stores))
                .isEqualTo(EditorOutcome.UNKNOWN_RECIPE);
        assertThat(state.openEditor(SATELLITE_RECIPE, catalogue, tech, treasury, stores))
                .isEqualTo(EditorOutcome.NOT_RESEARCHED);
        assertThat(state.openEditor(DESTROYER_RECIPE, catalogue, tech, treasury, stores))
                .isEqualTo(EditorOutcome.NO_SPACE_STATION);
        assertThat(state.isEditorOpen()).isFalse();

        // With 2 Space Stations in home stock, Destroyer editor opens with maxQuantity bounded by 2.
        stores.addItems(SPACE_STATION_ITEM, 2);
        assertThat(state.openEditor(DESTROYER_RECIPE, catalogue, tech, treasury, stores))
                .isEqualTo(EditorOutcome.OPENED);
        assertThat(state.activeEditor().orElseThrow().maxQuantity()).isEqualTo(2);
        assertThat(state.adjustEditor(10)).isTrue();
        assertThat(state.activeEditor().orElseThrow().stagedQuantity()).isEqualTo(2);
        state.cancelEditor();

        // Orbital warships also require the Space Station invention itself to be DONE even if stock exists.
        var unresearchedStationTech = new TechnologyIdeas(
                List.of(
                        new InventionId("satellite"),
                        new InventionId("transfer-ship"),
                        new InventionId("space-station"),
                        new InventionId("destroyer")),
                Map.of(
                        new InventionId("satellite"), ResearchKnowledge.AVAILABLE,
                        new InventionId("transfer-ship"), ResearchKnowledge.DONE,
                        new InventionId("space-station"), ResearchKnowledge.AVAILABLE,
                        new InventionId("destroyer"), ResearchKnowledge.DONE));
        assertThat(state.openEditor(DESTROYER_RECIPE, catalogue, unresearchedStationTech, treasury, stores))
                .isEqualTo(EditorOutcome.NO_SPACE_STATION);
        assertThat(state.isEditorOpen()).isFalse();
    }

    @Test
    @DisplayName(
            "Single Satellite order debits 780 Credits and home ores (37, 31, 12, 5, 0, 0) immediately while clamping each scarce resource independently")
    void satelliteOrderClampingAndImmediateDebit() {
        var catalogue = manufacturingCatalogue();
        var tech = allDoneTech(catalogue);

        // Exact 1-unit Satellite budget: 780 Credits, 37 Detoxin, 31 Energon, 12 Kremir, 5 Lepitium.
        var state = ManufacturingState.empty(catalogue, 10);
        var treasury = new Treasury(780L, 0);
        var stores = new Stores(HOME, new OreStock(37, 31, 12, 5, 0, 0), Map.of(), Map.of(), new StorageAlertState());

        assertThat(state.openEditor(SATELLITE_RECIPE, catalogue, tech, treasury, stores))
                .isEqualTo(EditorOutcome.OPENED);
        assertThat(state.activeEditor().orElseThrow().maxQuantity()).isEqualTo(1);
        state.adjustEditor(1);
        assertThat(state.activeEditor().orElseThrow().stagedQuantity()).isEqualTo(1);

        // Requesting +10 beyond Credit limit sets creditsShort flag and clamps to 1.
        state.adjustEditor(10);
        QuantityEditorSession staged = state.activeEditor().orElseThrow();
        assertThat(staged.stagedQuantity()).isEqualTo(1);
        assertThat(staged.creditsExceededOnLastAdjust()).isTrue();

        // Confirm debits exact Satellite costs immediately with stock still 0.
        assertThat(state.confirmEditor(treasury, stores)).isTrue();
        assertThat(state.isEditorOpen()).isFalse();
        assertThat(treasury.credits()).isZero();
        assertThat(stores.homeOres()).isEqualTo(OreStock.ZERO);
        assertThat(stores.itemCount(SATELLITE_ITEM)).isZero();
        assertThat(state.queue(SATELLITE_RECIPE)).isEqualTo(1);
        assertThat(state.pieceWork(SATELLITE_RECIPE)).isEqualTo(50);

        // Verify each scarce resource clamps individually when Credits are abundant.
        for (OreStock tight : List.of(
                new OreStock(73, 100, 100, 100, 0, 0), // Detoxin caps at 1 (< 74)
                new OreStock(100, 61, 100, 100, 0, 0), // Energon caps at 1 (< 62)
                new OreStock(100, 100, 23, 100, 0, 0), // Kremir caps at 1 (< 24)
                new OreStock(100, 100, 100, 9, 0, 0))) { // Lepitium caps at 1 (< 10)
            var checkState = ManufacturingState.empty(catalogue, 10);
            var abundantCredits = new Treasury(100_000L, 0);
            var tightStores = new Stores(HOME, tight, Map.of(), Map.of(), new StorageAlertState());
            assertThat(checkState.openEditor(SATELLITE_RECIPE, catalogue, tech, abundantCredits, tightStores))
                    .isEqualTo(EditorOutcome.OPENED);
            assertThat(checkState.activeEditor().orElseThrow().maxQuantity()).isEqualTo(1);
            checkState.adjustEditor(5);
            assertThat(checkState.activeEditor().orElseThrow().creditsExceededOnLastAdjust())
                    .isFalse();
            checkState.cancelEditor();
        }
    }

    @Test
    @DisplayName(
            "Hourly manufacturing respects 11->1 vs 10->0 Satellite boundary, produces at most one piece per visit discarding overshoot, and reloads only while queue remains")
    void hourlyCountdownOvershootAndZeroQueueBehaviour() {
        var catalogue = manufacturingCatalogue();

        // Pair 1: countdown 11 -> 1 at rate 10 keeps queue=1 and stock=0.
        var at11 = ManufacturingState.restore(
                catalogue,
                10,
                zeroRecipeMap(catalogue, SATELLITE_RECIPE, 1),
                zeroRecipeMap(catalogue, SATELLITE_RECIPE, 11));
        var stores11 = new Stores(HOME, OreStock.ZERO, Map.of(), Map.of(), new StorageAlertState());
        assertThat(at11.advanceHour(catalogue, stores11)).isEmpty();
        assertThat(at11.pieceWork(SATELLITE_RECIPE)).isEqualTo(1);
        assertThat(at11.queue(SATELLITE_RECIPE)).isEqualTo(1);
        assertThat(stores11.itemCount(SATELLITE_ITEM)).isZero();

        // Pair 2: countdown 10 -> 0 completes 1 unit, clears queue and pieceWork, zero extra debit.
        var at10 = ManufacturingState.restore(
                catalogue,
                10,
                zeroRecipeMap(catalogue, SATELLITE_RECIPE, 1),
                zeroRecipeMap(catalogue, SATELLITE_RECIPE, 10));
        var stores10 = new Stores(HOME, OreStock.ZERO, Map.of(), Map.of(), new StorageAlertState());
        assertThat(at10.advanceHour(catalogue, stores10)).containsExactly(SATELLITE_RECIPE);
        assertThat(at10.pieceWork(SATELLITE_RECIPE)).isZero();
        assertThat(at10.queue(SATELLITE_RECIPE)).isZero();
        assertThat(stores10.itemCount(SATELLITE_ITEM)).isEqualTo(1);

        // Next hour with queue == 0 makes nothing.
        assertThat(at10.advanceHour(catalogue, stores10)).isEmpty();
        assertThat(stores10.itemCount(SATELLITE_ITEM)).isEqualTo(1);

        // Overshoot check: queue=2, work=5, rate=20, workPerPiece=100 (transfer-ship is 500, let's test custom rate=60,
        // work=5 on Satellite workPerPiece=50 -> completes 1 piece, queue=1, work=50, NOT 45 or 2 pieces!).
        var overshoot = ManufacturingState.restore(
                catalogue,
                60,
                zeroRecipeMap(catalogue, SATELLITE_RECIPE, 2),
                zeroRecipeMap(catalogue, SATELLITE_RECIPE, 5));
        var storesOver = new Stores(HOME, OreStock.ZERO, Map.of(), Map.of(), new StorageAlertState());
        assertThat(overshoot.advanceHour(catalogue, storesOver)).containsExactly(SATELLITE_RECIPE);
        assertThat(storesOver.itemCount(SATELLITE_ITEM)).isEqualTo(1);
        assertThat(overshoot.queue(SATELLITE_RECIPE)).isEqualTo(1);
        assertThat(overshoot.pieceWork(SATELLITE_RECIPE)).isEqualTo(50);
    }

    @Test
    @DisplayName(
            "Staged quantity editor keeps provisional refund unspendable, replaces total queue preserving partial work, cancels cleanly, and globally skips manufacturing while open")
    void stagedEditorProvisionalRefundPartialWorkAndGlobalProductionSkip() {
        var catalogue = manufacturingCatalogue();
        var tech = allDoneTech(catalogue);

        // Start with queue=2, pieceWork=35 (partial work underway on Satellite) and settled 800 Credits, 100 each ore.
        var queue = zeroRecipeMap(catalogue, SATELLITE_RECIPE, 2);
        queue.put(TRANSFER_SHIP_RECIPE, 1);
        var work = zeroRecipeMap(catalogue, SATELLITE_RECIPE, 35);
        work.put(TRANSFER_SHIP_RECIPE, 500);
        var state = ManufacturingState.restore(catalogue, 10, queue, work);

        var treasury = new Treasury(800L, 0);
        var oresBefore = new OreStock(100, 100, 100, 100, 10, 10);
        var stores = new Stores(HOME, oresBefore, Map.of(), Map.of(), new StorageAlertState());

        // Opening editor stages notional refund (800 + 2*780 = 2360 Credits -> max affordable 3) without mutating
        // settled Treasury or Stores!
        assertThat(state.openEditor(SATELLITE_RECIPE, catalogue, tech, treasury, stores))
                .isEqualTo(EditorOutcome.OPENED);
        assertThat(treasury.credits()).isEqualTo(800L);
        assertThat(stores.homeOres()).isEqualTo(oresBefore);
        assertThat(state.activeEditor().orElseThrow().minQuantity()).isEqualTo(1); // pieceWork=35 > 0 enforces floor 1!
        assertThat(state.activeEditor().orElseThrow().maxQuantity()).isEqualTo(3);

        // While open, -10 cannot drop below floor 1, and hourly manufacturing globally skips ALL recipes (including
        // Transfer Ship!).
        state.adjustEditor(-10);
        assertThat(state.activeEditor().orElseThrow().stagedQuantity()).isEqualTo(1);
        assertThat(state.advanceHour(catalogue, stores)).isEmpty();
        assertThat(state.pieceWork(SATELLITE_RECIPE)).isEqualTo(35);
        assertThat(state.pieceWork(TRANSFER_SHIP_RECIPE)).isEqualTo(500);

        // Cancel leaves original queue, partial work, settled Credits, and settled ores intact.
        state.adjustEditor(2); // staged = 3
        assertThat(state.cancelEditor()).isTrue();
        assertThat(state.queue(SATELLITE_RECIPE)).isEqualTo(2);
        assertThat(state.pieceWork(SATELLITE_RECIPE)).isEqualTo(35);
        assertThat(treasury.credits()).isEqualTo(800L);
        assertThat(stores.homeOres()).isEqualTo(oresBefore);

        // Reopen, replace queue 2 -> 3, and confirm: charges 1 extra Satellite (780 Cr + 37/31/12/5) and preserves
        // partial pieceWork=35!
        assertThat(state.openEditor(SATELLITE_RECIPE, catalogue, tech, treasury, stores))
                .isEqualTo(EditorOutcome.OPENED);
        state.adjustEditor(1);
        assertThat(state.activeEditor().orElseThrow().stagedQuantity()).isEqualTo(3);
        assertThat(state.confirmEditor(treasury, stores)).isTrue();
        assertThat(state.queue(SATELLITE_RECIPE)).isEqualTo(3);
        assertThat(state.pieceWork(SATELLITE_RECIPE)).isEqualTo(35);
        assertThat(treasury.credits()).isEqualTo(20L);
        assertThat(stores.homeOres()).isEqualTo(new OreStock(63, 69, 88, 95, 10, 10));

        // Now editor closed -> Transfer Ship and Satellite both advance!
        assertThat(state.advanceHour(catalogue, stores)).isEmpty();
        assertThat(state.pieceWork(SATELLITE_RECIPE)).isEqualTo(25);
        assertThat(state.pieceWork(TRANSFER_SHIP_RECIPE)).isEqualTo(490);
    }

    @Test
    @DisplayName("Opening a second concurrent editor fails and invalid negative restore quantities are rejected")
    void preventsConcurrentEditorsAndRejectsNegativeRestore() {
        var catalogue = manufacturingCatalogue();
        var tech = allDoneTech(catalogue);
        var state = ManufacturingState.empty(catalogue, 10);
        var treasury = new Treasury(10_000L, 0);
        var stores = new Stores(
                HOME, new OreStock(500, 500, 500, 500, 500, 500), Map.of(), Map.of(), new StorageAlertState());

        assertThat(state.openEditor(SATELLITE_RECIPE, catalogue, tech, treasury, stores))
                .isEqualTo(EditorOutcome.OPENED);
        assertThat(state.openEditor(TRANSFER_SHIP_RECIPE, catalogue, tech, treasury, stores))
                .isEqualTo(EditorOutcome.ALREADY_OPEN);

        var badQueue = zeroRecipeMap(catalogue, SATELLITE_RECIPE, -1);
        assertThatThrownBy(() -> ManufacturingState.restore(
                        catalogue, 10, badQueue, zeroRecipeMap(catalogue, SATELLITE_RECIPE, 0)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName(
            "ManufacturingState rejects zero queue with nonzero piece work on restore and permits reducing existing orbital orders without Space Station stock")
    void rejectsZeroQueuePieceWorkAndAllowsReducingOrphanOrbitalQueue() {
        var catalogue = manufacturingCatalogue();
        var tech = allDoneTech(catalogue);
        var treasury = new Treasury(10_000L, 0);
        var stores = new Stores(
                HOME, new OreStock(500, 500, 500, 500, 500, 500), Map.of(), Map.of(), new StorageAlertState());

        assertThatThrownBy(() -> ManufacturingState.restore(
                        catalogue,
                        10,
                        zeroRecipeMap(catalogue, SATELLITE_RECIPE, 0),
                        zeroRecipeMap(catalogue, SATELLITE_RECIPE, 10)))
                .isInstanceOf(IllegalArgumentException.class);

        // Existing orbital queue (2) with partial pieceWork (100) and zero Space Station stock can open and reduce
        // 2 -> 1.
        var orphaned = ManufacturingState.restore(
                catalogue,
                10,
                zeroRecipeMap(catalogue, DESTROYER_RECIPE, 2),
                zeroRecipeMap(catalogue, DESTROYER_RECIPE, 100));
        assertThat(orphaned.openEditor(DESTROYER_RECIPE, catalogue, tech, treasury, stores))
                .isEqualTo(EditorOutcome.OPENED);
        var editor = orphaned.activeEditor().orElseThrow();
        assertThat(editor.minQuantity()).isEqualTo(1);
        assertThat(editor.maxQuantity()).isEqualTo(2);
        assertThat(editor.stagedQuantity()).isEqualTo(2);

        orphaned.adjustEditor(+1);
        assertThat(orphaned.activeEditor().orElseThrow().stagedQuantity()).isEqualTo(2);
        assertThat(orphaned.adjustEditor(-1)).isTrue();
        assertThat(orphaned.activeEditor().orElseThrow().stagedQuantity()).isEqualTo(1);
        assertThat(orphaned.confirmEditor(treasury, stores)).isTrue();
        assertThat(orphaned.queue(DESTROYER_RECIPE)).isEqualTo(1);
        assertThat(treasury.credits()).isEqualTo(10_000L + 38_000L);
        assertThat(stores.homeOres().detoxin()).isEqualTo(500 + 7_500);

        // Existing orbital queue (2) with zero pieceWork and unresearched Space Station can cancel down to 0.
        var unstartedTreasury = new Treasury(10_000L, 0);
        var unstartedStores = new Stores(
                HOME, new OreStock(500, 500, 500, 500, 500, 500), Map.of(), Map.of(), new StorageAlertState());
        var unstartedOrphan = ManufacturingState.restore(
                catalogue,
                10,
                zeroRecipeMap(catalogue, DESTROYER_RECIPE, 2),
                zeroRecipeMap(catalogue, DESTROYER_RECIPE, 0));
        var noStationTech = new TechnologyIdeas(
                catalogue.inventions().stream().map(InventionDefinition::id).toList(),
                Map.of(
                        new InventionId("satellite"), ResearchKnowledge.DONE,
                        new InventionId("transfer-ship"), ResearchKnowledge.DONE,
                        new InventionId("space-station"), ResearchKnowledge.UNKNOWN,
                        new InventionId("destroyer"), ResearchKnowledge.DONE));
        assertThat(unstartedOrphan.openEditor(
                        DESTROYER_RECIPE, catalogue, noStationTech, unstartedTreasury, unstartedStores))
                .isEqualTo(EditorOutcome.OPENED);
        assertThat(unstartedOrphan.adjustEditor(-2)).isTrue();
        assertThat(unstartedOrphan.confirmEditor(unstartedTreasury, unstartedStores))
                .isTrue();
        assertThat(unstartedOrphan.queue(DESTROYER_RECIPE)).isZero();
        assertThat(unstartedTreasury.credits()).isEqualTo(10_000L + 76_000L);
    }

    @Test
    @DisplayName(
            "Quantity editor reports shortOresOnLastAdjust strictly when incremented past ore stock without exceeding credit/station limits")
    void tracksShortOresOnLastAdjustAcrossClampsAndDecrements() {
        var catalogue = manufacturingCatalogue();
        var tech = allDoneTech(catalogue);
        var abundantCredits = new Treasury(100_000L, 0);

        // 1. At ore ceiling (existingQueue = 2, Energon allows 2 not 3) -> +1 stays at 2 and flags only ENERGON.
        var atCeilingQueue = zeroRecipeMap(catalogue, TRANSFER_SHIP_RECIPE, 2);
        var atCeilingWork = zeroRecipeMap(catalogue, TRANSFER_SHIP_RECIPE, 500);
        var atCeilingState = ManufacturingState.restore(catalogue, 10, atCeilingQueue, atCeilingWork);
        var energonTightStores = new Stores(
                HOME, new OreStock(10_000, 200, 10_000, 10_000, 0, 0), Map.of(), Map.of(), new StorageAlertState());
        assertThat(atCeilingState.openEditor(
                        TRANSFER_SHIP_RECIPE, catalogue, tech, abundantCredits, energonTightStores))
                .isEqualTo(EditorOutcome.OPENED);
        assertThat(atCeilingState.adjustEditor(1)).isTrue();
        var ceilingEditor = atCeilingState.activeEditor().orElseThrow();
        assertThat(ceilingEditor.stagedQuantity()).isEqualTo(2);
        assertThat(ceilingEditor.shortOresOnLastAdjust()).containsExactly(OreKind.ENERGON);
        atCeilingState.cancelEditor();

        // 2. Stepping onto ore ceiling (1 -> 2 where 3 lacks Energon) -> flags ENERGON.
        var stepState = ManufacturingState.empty(catalogue, 10);
        var stepStores = new Stores(
                HOME, new OreStock(10_000, 1242, 10_000, 10_000, 0, 0), Map.of(), Map.of(), new StorageAlertState());
        assertThat(stepState.openEditor(TRANSFER_SHIP_RECIPE, catalogue, tech, abundantCredits, stepStores))
                .isEqualTo(EditorOutcome.OPENED);
        assertThat(stepState.adjustEditor(1)).isTrue();
        assertThat(stepState.activeEditor().orElseThrow().stagedQuantity()).isEqualTo(1);
        assertThat(stepState.activeEditor().orElseThrow().shortOresOnLastAdjust())
                .isEmpty();
        assertThat(stepState.adjustEditor(1)).isTrue();
        assertThat(stepState.activeEditor().orElseThrow().stagedQuantity()).isEqualTo(2);
        assertThat(stepState.activeEditor().orElseThrow().shortOresOnLastAdjust())
                .containsExactly(OreKind.ENERGON);
        stepState.cancelEditor();

        // 3. Multiple short ores (DETOXIN and ENERGON) -> both reported, others excluded.
        var multiState = ManufacturingState.empty(catalogue, 10);
        var multiStores =
                new Stores(HOME, new OreStock(50, 40, 100, 100, 0, 0), Map.of(), Map.of(), new StorageAlertState());
        assertThat(multiState.openEditor(SATELLITE_RECIPE, catalogue, tech, abundantCredits, multiStores))
                .isEqualTo(EditorOutcome.OPENED);
        assertThat(multiState.adjustEditor(2)).isTrue();
        assertThat(multiState.activeEditor().orElseThrow().stagedQuantity()).isEqualTo(1);
        assertThat(multiState.activeEditor().orElseThrow().shortOresOnLastAdjust())
                .containsExactlyInAnyOrder(OreKind.DETOXIN, OreKind.ENERGON);
        multiState.cancelEditor();

        // 4. stagedQuantity == 0 lacking ore for 1 -> +1 stays at 0 and reports lacking ore(s).
        var zeroState = ManufacturingState.empty(catalogue, 10);
        var zeroStores =
                new Stores(HOME, new OreStock(36, 100, 100, 100, 0, 0), Map.of(), Map.of(), new StorageAlertState());
        assertThat(zeroState.openEditor(SATELLITE_RECIPE, catalogue, tech, abundantCredits, zeroStores))
                .isEqualTo(EditorOutcome.OPENED);
        assertThat(zeroState.adjustEditor(1)).isTrue();
        assertThat(zeroState.activeEditor().orElseThrow().stagedQuantity()).isZero();
        assertThat(zeroState.activeEditor().orElseThrow().shortOresOnLastAdjust())
                .containsExactly(OreKind.DETOXIN);
        zeroState.cancelEditor();

        // 5a. Credit-limited at current quantity (creditLimit == stagedQuantity) -> credits exceeded only, no short
        // ores.
        var creditCapState = ManufacturingState.empty(catalogue, 10);
        var creditCapTreasury = new Treasury(780L, 0);
        var tightBothStores =
                new Stores(HOME, new OreStock(40, 40, 20, 10, 0, 0), Map.of(), Map.of(), new StorageAlertState());
        assertThat(creditCapState.openEditor(SATELLITE_RECIPE, catalogue, tech, creditCapTreasury, tightBothStores))
                .isEqualTo(EditorOutcome.OPENED);
        assertThat(creditCapState.adjustEditor(1)).isTrue();
        assertThat(creditCapState.adjustEditor(1)).isTrue();
        var atCreditCap = creditCapState.activeEditor().orElseThrow();
        assertThat(atCreditCap.stagedQuantity()).isEqualTo(1);
        assertThat(atCreditCap.creditsExceededOnLastAdjust()).isTrue();
        assertThat(atCreditCap.shortOresOnLastAdjust()).isEmpty();
        creditCapState.cancelEditor();

        // 5b. creditLimit > stagedQuantity with +10 exceeding both credits and Detoxin -> flags both.
        var bothState = ManufacturingState.empty(catalogue, 10);
        var twoUnitCredits = new Treasury(1_560L, 0);
        var oneUnitDetoxinStores =
                new Stores(HOME, new OreStock(40, 100, 100, 100, 0, 0), Map.of(), Map.of(), new StorageAlertState());
        assertThat(bothState.openEditor(SATELLITE_RECIPE, catalogue, tech, twoUnitCredits, oneUnitDetoxinStores))
                .isEqualTo(EditorOutcome.OPENED);
        assertThat(bothState.adjustEditor(10)).isTrue();
        var exceededBoth = bothState.activeEditor().orElseThrow();
        assertThat(exceededBoth.stagedQuantity()).isEqualTo(1);
        assertThat(exceededBoth.creditsExceededOnLastAdjust()).isTrue();
        assertThat(exceededBoth.shortOresOnLastAdjust()).containsExactly(OreKind.DETOXIN);
        bothState.cancelEditor();

        // 6. Space-station-limited (stationLimit == stagedQuantity) -> does not flag short ores.
        var stationState = ManufacturingState.empty(catalogue, 10);
        var stationTreasury = new Treasury(1_000_000L, 0);
        var oneStationLowEnergon = new Stores(
                HOME,
                new OreStock(50_000, 20_000, 50_000, 50_000, 50_000, 50_000),
                Map.of(),
                Map.of(),
                new StorageAlertState());
        oneStationLowEnergon.addItems(SPACE_STATION_ITEM, 1);
        assertThat(stationState.openEditor(DESTROYER_RECIPE, catalogue, tech, stationTreasury, oneStationLowEnergon))
                .isEqualTo(EditorOutcome.OPENED);
        assertThat(stationState.adjustEditor(1)).isTrue();
        assertThat(stationState.adjustEditor(1)).isTrue();
        var stationCapped = stationState.activeEditor().orElseThrow();
        assertThat(stationCapped.stagedQuantity()).isEqualTo(1);
        assertThat(stationCapped.shortOresOnLastAdjust()).isEmpty();
        stationState.cancelEditor();

        // 7. Decrement (2 -> 1 where 2 is affordable) -> shortOresOnLastAdjust is empty.
        var decQueue = zeroRecipeMap(catalogue, SATELLITE_RECIPE, 2);
        var decWork = zeroRecipeMap(catalogue, SATELLITE_RECIPE, 50);
        var decState = ManufacturingState.restore(catalogue, 10, decQueue, decWork);
        var decStores =
                new Stores(HOME, new OreStock(100, 100, 100, 100, 0, 0), Map.of(), Map.of(), new StorageAlertState());
        assertThat(decState.openEditor(SATELLITE_RECIPE, catalogue, tech, abundantCredits, decStores))
                .isEqualTo(EditorOutcome.OPENED);
        assertThat(decState.adjustEditor(-1)).isTrue();
        assertThat(decState.activeEditor().orElseThrow().stagedQuantity()).isEqualTo(1);
        assertThat(decState.activeEditor().orElseThrow().shortOresOnLastAdjust())
                .isEmpty();
    }

    private static DefinitionCatalogue manufacturingCatalogue() {
        var invs = List.of(
                new InventionDefinition(
                        new InventionId("satellite"), new ResearchRequirement(140, new DisciplineLevels(1, 1, 1, 0))),
                new InventionDefinition(
                        new InventionId("transfer-ship"),
                        new ResearchRequirement(2180, new DisciplineLevels(2, 2, 3, 0))),
                new InventionDefinition(
                        new InventionId("space-station"),
                        new ResearchRequirement(7100, new DisciplineLevels(7, 5, 7, 0))),
                new InventionDefinition(
                        new InventionId("destroyer"), new ResearchRequirement(9500, new DisciplineLevels(6, 6, 5, 0))));
        var recipes = List.of(
                new ManufacturingRecipe(
                        SATELLITE_RECIPE,
                        SATELLITE_ITEM,
                        new InventionId("satellite"),
                        780,
                        50,
                        new OreAmounts(37, 31, 12, 5, 0, 0),
                        BuildSite.HOME),
                new ManufacturingRecipe(
                        TRANSFER_SHIP_RECIPE,
                        new ItemId("transfer-ship"),
                        new InventionId("transfer-ship"),
                        3800,
                        500,
                        new OreAmounts(223, 521, 451, 56, 0, 0),
                        BuildSite.HOME),
                new ManufacturingRecipe(
                        DESTROYER_RECIPE,
                        new ItemId("destroyer"),
                        new InventionId("destroyer"),
                        38000,
                        670,
                        new OreAmounts(7500, 13500, 2056, 8000, 2000, 1530),
                        BuildSite.ORBITAL_STATION));
        return DefinitionCatalogue.builder()
                .inventions(invs)
                .recipes(recipes)
                .semanticFingerprint("0".repeat(64))
                .build();
    }

    private static TechnologyIdeas allDoneTech(DefinitionCatalogue catalogue) {
        var order = catalogue.inventions().stream().map(InventionDefinition::id).toList();
        var knowledge = new LinkedHashMap<InventionId, ResearchKnowledge>(order.size());
        for (InventionId id : order) {
            knowledge.put(id, ResearchKnowledge.DONE);
        }
        return new TechnologyIdeas(order, knowledge);
    }

    private static LinkedHashMap<RecipeId, Integer> zeroRecipeMap(
            DefinitionCatalogue catalogue, RecipeId target, int val) {
        var map = new LinkedHashMap<RecipeId, Integer>();
        for (ManufacturingRecipe recipe : catalogue.recipes()) {
            map.put(recipe.id(), recipe.id().equals(target) ? val : 0);
        }
        return map;
    }
}
