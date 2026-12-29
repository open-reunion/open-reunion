package org.openreunion.technology;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.technology.InventionDefinition;
import org.openreunion.definitions.technology.ResearchRequirement;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.random.DrawTapeEntry;
import org.openreunion.random.DrawTapeRandom;
import org.openreunion.technology.ResearchManager.CompletionFollowOn;
import org.openreunion.technology.ResearchManager.ToggleOutcome;

class ResearchManagerTest {
    private static final InventionId NUCLEAR_GENERATOR = new InventionId("nuclear-generator");
    private static final InventionId MINER_DROID = new InventionId("miner-droid");
    private static final InventionId SATELLITE = new InventionId("satellite");
    private static final InventionId SATELLITE_CARRIER = new InventionId("satellite-carrier");
    private static final InventionId MINER_STATION = new InventionId("miner-station");
    private static final InventionId TRANSFER_SHIP = new InventionId("transfer-ship");
    private static final InventionId TRADE_SHIP = new InventionId("trade-ship");
    private static final InventionId HUNTER = new InventionId("hunter");
    private static final InventionId TWIN_LASER_GUN = new InventionId("twin-laser-gun");
    private static final InventionId HYPERSPACE_DRIVE = new InventionId("hyperspace-drive");
    private static final InventionId GALLEON = new InventionId("galleon");
    private static final InventionId DESTROYER = new InventionId("destroyer");
    private static final InventionId SPACE_STATION = new InventionId("space-station");

    @Test
    @DisplayName(
            "Start, pause, resume, and switch active projects while retaining remaining work and refusing unknown, unacknowledged ideas, and Done items")
    void startPauseSwitchAndRefuseIneligibleStates() {
        var catalogue = openingCatalogue();
        var ideas = defaultIdeas(catalogue);
        var tape = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(10, 4)));
        assertThat(ideas.schedule(SATELLITE_CARRIER, 10, 10, tape)).isTrue();
        // Decrement once to 13 -> still pending idea (not yet ready / not announced).
        assertThat(ideas.visit(SATELLITE_CARRIER)).isEqualTo(TechnologyIdeas.Visit.CONTINUE);

        var manager = ResearchManager.restore(ideas, initialWorkMap(catalogue));

        // Refuses unknown, unacknowledged pending idea, and Done without changing state or work.
        assertThat(manager.toggleProject(MINER_STATION)).isEqualTo(ToggleOutcome.UNAVAILABLE);
        assertThat(manager.toggleProject(SATELLITE_CARRIER)).isEqualTo(ToggleOutcome.UNAVAILABLE);
        assertThat(manager.toggleProject(NUCLEAR_GENERATOR)).isEqualTo(ToggleOutcome.ALREADY_DONE);

        // Start Satellite (AVAILABLE -> DEVELOPING)
        assertThat(manager.toggleProject(SATELLITE)).isEqualTo(ToggleOutcome.STARTED);
        assertThat(ideas.knowledge(SATELLITE)).isEqualTo(ResearchKnowledge.DEVELOPING);
        assertThat(manager.activeResearch()).contains(SATELLITE);

        // Advance one hour with Thomas Dempsey (exp=20, skills=3/3/4/2 -> decrement 1428 -> 8572).
        var completed = manager.advanceHour(catalogue, 20, new DisciplineLevels(3, 3, 4, 2), false);
        assertThat(completed).isEmpty();
        assertThat(manager.remainingWork(SATELLITE)).isEqualTo(8_572);

        // Pause Satellite (DEVELOPING -> AVAILABLE) retains remaining work 8572 and clears active selection.
        assertThat(manager.toggleProject(SATELLITE)).isEqualTo(ToggleOutcome.PAUSED);
        assertThat(ideas.knowledge(SATELLITE)).isEqualTo(ResearchKnowledge.AVAILABLE);
        assertThat(manager.activeResearch()).isEmpty();
        assertThat(manager.remainingWork(SATELLITE)).isEqualTo(8_572);

        // Switching to Miner Droid (FOR_ANALYSIS -> ANALYSING) while Satellite is resumed pauses Satellite cleanly.
        assertThat(manager.toggleProject(SATELLITE)).isEqualTo(ToggleOutcome.STARTED);
        assertThat(manager.toggleProject(MINER_DROID)).isEqualTo(ToggleOutcome.STARTED);
        assertThat(ideas.knowledge(SATELLITE)).isEqualTo(ResearchKnowledge.AVAILABLE);
        assertThat(ideas.knowledge(MINER_DROID)).isEqualTo(ResearchKnowledge.ANALYSING);
        assertThat(manager.activeResearch()).contains(MINER_DROID);
        assertThat(manager.remainingWork(SATELLITE)).isEqualTo(8_572);
    }

    @Test
    @DisplayName(
            "Thomas Dempsey advances Satellite by 1428 per hour through 1429->1 vs 1428->0 boundary and clears active selection before notification")
    void thomasSatelliteDecrementTrajectoryAndCompletionBoundary() {
        var catalogue = openingCatalogue();
        var ideas = defaultIdeas(catalogue);
        var manager = ResearchManager.restore(ideas, initialWorkMap(catalogue));
        assertThat(manager.toggleProject(SATELLITE)).isEqualTo(ToggleOutcome.STARTED);

        var thomasSkills = new DisciplineLevels(3, 3, 4, 2);
        int[] expectedRemainingAfterHour = {8_572, 7_144, 5_716, 4_288, 2_860, 1_432, 4};
        for (int expected : expectedRemainingAfterHour) {
            assertThat(manager.advanceHour(catalogue, 20, thomasSkills, false)).isEmpty();
            assertThat(manager.remainingWork(SATELLITE)).isEqualTo(expected);
            assertThat(ideas.knowledge(SATELLITE)).isEqualTo(ResearchKnowledge.DEVELOPING);
            assertThat(manager.activeResearch()).contains(SATELLITE);
        }

        // Eighth hour brings remaining from 4 to 0, marks DONE, and clears activeResearch immediately.
        var completions = manager.advanceHour(catalogue, 20, thomasSkills, false);
        assertThat(completions).containsExactly(SATELLITE);
        assertThat(manager.remainingWork(SATELLITE)).isZero();
        assertThat(ideas.knowledge(SATELLITE)).isEqualTo(ResearchKnowledge.DONE);
        assertThat(manager.activeResearch()).isEmpty();

        // Discriminating boundary pair: 1429 -> 1 (remains active) vs 1428 -> 0 (completes Done).
        var workAt1429 = initialWorkMap(catalogue);
        workAt1429.put(SATELLITE, 1_429);
        var pairA = ResearchManager.restore(defaultIdeas(catalogue), workAt1429);
        pairA.toggleProject(SATELLITE);
        assertThat(pairA.advanceHour(catalogue, 20, thomasSkills, false)).isEmpty();
        assertThat(pairA.remainingWork(SATELLITE)).isEqualTo(1);
        assertThat(pairA.technology().knowledge(SATELLITE)).isEqualTo(ResearchKnowledge.DEVELOPING);
        assertThat(pairA.activeResearch()).contains(SATELLITE);

        var workAt1428 = initialWorkMap(catalogue);
        workAt1428.put(SATELLITE, 1_428);
        var pairB = ResearchManager.restore(defaultIdeas(catalogue), workAt1428);
        pairB.toggleProject(SATELLITE);
        assertThat(pairB.advanceHour(catalogue, 20, thomasSkills, false)).containsExactly(SATELLITE);
        assertThat(pairB.remainingWork(SATELLITE)).isZero();
        assertThat(pairB.technology().knowledge(SATELLITE)).isEqualTo(ResearchKnowledge.DONE);
        assertThat(pairB.activeResearch()).isEmpty();
    }

    @Test
    @DisplayName(
            "Shortfall floor allows overshoot without clamping before stalling, and loan absence, university course, or unhired developer halt all research")
    void shortfallFloorOvershootAndSharedGuards() {
        var catalogue = openingCatalogue();
        var zeroSkills = DisciplineLevels.ZERO; // Satellite skills 1/1/1/0 -> shortfall D = 3, floor B = 7500.

        var work = initialWorkMap(catalogue);
        work.put(SATELLITE, 7_501);
        var manager = ResearchManager.restore(defaultIdeas(catalogue), work);
        manager.toggleProject(SATELLITE);

        // Developer away on University course or loan blocks progress completely.
        assertThat(manager.advanceHour(catalogue, 20, zeroSkills, true)).isEmpty();
        assertThat(manager.remainingWork(SATELLITE)).isEqualTo(7_501);

        // Unhired / zero-experience developer stops progress completely.
        assertThat(manager.advanceHour(catalogue, 0, zeroSkills, false)).isEmpty();
        assertThat(manager.remainingWork(SATELLITE)).isEqualTo(7_501);

        // Eligible hour at 7501 overshoots floor 7500 directly to 6073 (not clamped to 7500).
        assertThat(manager.advanceHour(catalogue, 20, zeroSkills, false)).isEmpty();
        assertThat(manager.remainingWork(SATELLITE)).isEqualTo(6_073);

        // Subsequent hour at 6073 <= 7500 stalls cleanly.
        assertThat(manager.advanceHour(catalogue, 20, zeroSkills, false)).isEmpty();
        assertThat(manager.remainingWork(SATELLITE)).isEqualTo(6_073);

        // Exact floor boundary 7500 stalls immediately.
        var atFloor = initialWorkMap(catalogue);
        atFloor.put(SATELLITE, 7_500);
        var stalled = ResearchManager.restore(defaultIdeas(catalogue), atFloor);
        stalled.toggleProject(SATELLITE);
        assertThat(stalled.advanceHour(catalogue, 20, zeroSkills, false)).isEmpty();
        assertThat(stalled.remainingWork(SATELLITE)).isEqualTo(7_500);
    }

    @Test
    @DisplayName(
            "All 35 inventions progress in ascending catalogue order regardless of active selector, guarding non-positive baseTime")
    void advancesMultipleActiveInventionsInAscendingOrderAndGuardsZeroBaseTime() {
        var catalogue = openingCatalogue();
        var ideasMap = new LinkedHashMap<InventionId, ResearchKnowledge>();
        var workMap = new LinkedHashMap<InventionId, Integer>();
        for (InventionDefinition def : catalogue.inventions()) {
            ResearchKnowledge state = switch (def.id().value()) {
                case "nuclear-generator" -> ResearchKnowledge.DEVELOPING; // baseTime == 0 guard!
                case "miner-droid", "satellite" -> ResearchKnowledge.DEVELOPING;
                default -> ResearchKnowledge.UNKNOWN;
            };
            ideasMap.put(def.id(), state);
            workMap.put(def.id(), def.id().equals(NUCLEAR_GENERATOR) ? 0 : 1_000);
        }
        var ideas = new TechnologyIdeas(
                catalogue.inventions().stream().map(InventionDefinition::id).toList(), ideasMap);
        var manager = ResearchManager.restoreActive(ideas, workMap, SATELLITE);

        // Experience 20, Satellite baseTime 140 -> 1428; Miner Droid baseTime 200 -> 1000. Both reach 0 in catalogue
        // order!
        var completed = manager.advanceHour(catalogue, 20, new DisciplineLevels(3, 3, 4, 2), false);
        assertThat(completed).containsExactly(NUCLEAR_GENERATOR, MINER_DROID, SATELLITE);
        assertThat(manager.activeResearch()).isEmpty();
        assertThat(manager.remainingWork(MINER_DROID)).isZero();
        assertThat(manager.remainingWork(SATELLITE)).isZero();
    }

    @Test
    @DisplayName(
            "Completion follow-ons run only after completion acknowledgement and direct grants bypass completion schedules and permissions")
    void completionFollowOnsVsDirectGrant() {
        var catalogue = openingCatalogue();
        var ideas = defaultIdeas(catalogue);
        var manager = ResearchManager.restore(ideas, initialWorkMap(catalogue));

        // Satellite and Miner Droid produce empty follow-ons.
        var emptyTape = new DrawTapeRandom(List.of());
        assertThat(manager.applyCompletionFollowOn(SATELLITE, emptyTape)).isEqualTo(CompletionFollowOn.NONE);
        assertThat(manager.applyCompletionFollowOn(MINER_DROID, emptyTape)).isEqualTo(CompletionFollowOn.NONE);
        assertThat(emptyTape.drawCount()).isZero();

        // Miner Station completion schedules Transfer Ship at 30 + word(10) and message line 3.
        var minerTape = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(10, 7)));
        CompletionFollowOn minerFollowOn = manager.applyCompletionFollowOn(MINER_STATION, minerTape);
        assertThat(minerFollowOn.scheduledIdeas()).containsExactly(TRANSFER_SHIP);
        assertThat(minerFollowOn.messageLineNumbers()).containsExactly(3);
        assertThat(ideas.ideaHours(TRANSFER_SHIP)).isEqualTo(37);
        assertThat(ideas.knowledge(TRANSFER_SHIP)).isEqualTo(ResearchKnowledge.UNKNOWN);

        // Satellite Carrier unlocks fleet access and carrier group kind 3.
        CompletionFollowOn carrierFollowOn = manager.applyCompletionFollowOn(SATELLITE_CARRIER, emptyTape);
        assertThat(carrierFollowOn.enableFleetAccess()).isTrue();
        assertThat(carrierFollowOn.unlockedGroupKindIndices()).containsExactly(3);

        // Transfer Ship unlocks fleet access and trade group kind 1; Hunter unlocks fighter kind 0.
        assertThat(manager.applyCompletionFollowOn(TRANSFER_SHIP, emptyTape).unlockedGroupKindIndices())
                .containsExactly(1);
        assertThat(manager.applyCompletionFollowOn(HUNTER, emptyTape).unlockedGroupKindIndices())
                .containsExactly(0);

        // Hyperspace Drive (50 + word(70)) schedules Galleon + message 12; Twin Laser Gun ignored if Galleon already
        // scheduled!
        var driveTape = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(70, 19)));
        CompletionFollowOn driveFollowOn = manager.applyCompletionFollowOn(HYPERSPACE_DRIVE, driveTape);
        assertThat(driveFollowOn.scheduledIdeas()).containsExactly(GALLEON);
        assertThat(driveFollowOn.messageLineNumbers()).containsExactly(12);
        assertThat(ideas.ideaHours(GALLEON)).isEqualTo(69);

        var twinTape = new DrawTapeRandom(List.of());
        assertThat(manager.applyCompletionFollowOn(TWIN_LASER_GUN, twinTape).scheduledIdeas())
                .isEmpty();
        assertThat(twinTape.drawCount()).isZero();

        // Destroyer schedules Space Station (50 + word(70)) + message 22.
        var destroyerTape = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(70, 12)));
        CompletionFollowOn destroyerFollowOn = manager.applyCompletionFollowOn(DESTROYER, destroyerTape);
        assertThat(destroyerFollowOn.scheduledIdeas()).containsExactly(SPACE_STATION);
        assertThat(destroyerFollowOn.messageLineNumbers()).containsExactly(22);
        assertThat(ideas.ideaHours(SPACE_STATION)).isEqualTo(62);

        // Direct grant marks trade-ship DONE with remaining work 0 and executes NO completion follow-ons or RNG draws.
        assertThat(manager.grantDirectly(TRADE_SHIP)).isTrue();
        assertThat(ideas.knowledge(TRADE_SHIP)).isEqualTo(ResearchKnowledge.DONE);
        assertThat(manager.remainingWork(TRADE_SHIP)).isZero();
        assertThat(manager.grantDirectly(TRADE_SHIP)).isFalse();
    }

    @Test
    @DisplayName(
            "Idea countdown rules hold Galleon at 10 until Trade Ship is Done and emit Mental Radar warning at 50 hours remaining")
    void ideaCountdownGalleonHoldAndMentalRadarMidpoint() {
        var catalogue = openingCatalogue();
        var ideas = defaultIdeas(catalogue);
        var tape = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(70, 0), new DrawTapeEntry.Word(20, 0)));
        // Galleon at 50 hours (simulated by scheduling with base=50, bound=70 -> 50)
        assertThat(ideas.schedule(GALLEON, 50, 70, tape)).isTrue();
        // Mental Radar at 100 hours (base=100, bound=20 -> 100)
        assertThat(ideas.schedule(new InventionId("mental-radar"), 100, 20, tape))
                .isTrue();

        for (int i = 0; i < 49; i++) {
            assertThat(ideas.visit(GALLEON)).isEqualTo(TechnologyIdeas.Visit.CONTINUE);
        }
        // 50th visit hits 0 while Trade Ship != DONE -> resets timer to 10 without becoming IDEA_READY!
        assertThat(ideas.visit(GALLEON)).isEqualTo(TechnologyIdeas.Visit.CONTINUE);
        assertThat(ideas.ideaHours(GALLEON)).isEqualTo(10);

        // Grant Trade Ship directly, then 10 more visits mature Galleon cleanly.
        var manager = ResearchManager.restore(ideas, initialWorkMap(catalogue));
        assertThat(manager.grantDirectly(TRADE_SHIP)).isTrue();
        for (int i = 0; i < 9; i++) {
            assertThat(ideas.visit(GALLEON)).isEqualTo(TechnologyIdeas.Visit.CONTINUE);
        }
        assertThat(ideas.visit(GALLEON)).isEqualTo(TechnologyIdeas.Visit.IDEA_READY);

        // Mental Radar reaches 50 -> reports MIDPOINT_WARNING (message line 33) on 50th visit while remaining UNKNOWN.
        var radar = new InventionId("mental-radar");
        for (int i = 0; i < 49; i++) {
            assertThat(ideas.visit(radar)).isEqualTo(TechnologyIdeas.Visit.CONTINUE);
        }
        assertThat(ideas.visit(radar)).isEqualTo(TechnologyIdeas.Visit.MIDPOINT_WARNING);
        assertThat(ideas.knowledge(radar)).isEqualTo(ResearchKnowledge.UNKNOWN);
        assertThat(ideas.ideaHours(radar)).isEqualTo(50);
    }

    @Test
    @DisplayName("Invalid restore maps or out-of-range active research selection fail fast")
    void rejectsInvalidRestoreState() {
        var catalogue = openingCatalogue();
        var ideas = defaultIdeas(catalogue);
        var incompleteWork = initialWorkMap(catalogue);
        incompleteWork.remove(SATELLITE);

        assertThatThrownBy(() -> ResearchManager.restore(ideas, incompleteWork))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ResearchManager.restoreActive(ideas, initialWorkMap(catalogue), MINER_STATION))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName(
            "Completed percentage truncates true completion upwards and clamps out-of-range remaining work cleanly")
    void completedPercentBoundariesAndClamping() {
        assertThat(ResearchManager.completedPercent(10_000)).isZero();
        assertThat(ResearchManager.completedPercent(12_500)).isZero();
        assertThat(ResearchManager.completedPercent(8_572)).isEqualTo(14);
        assertThat(ResearchManager.completedPercent(7_501)).isEqualTo(24);
        assertThat(ResearchManager.completedPercent(7_500)).isEqualTo(25);
        assertThat(ResearchManager.completedPercent(1_429)).isEqualTo(85);
        assertThat(ResearchManager.completedPercent(1_428)).isEqualTo(85);
        assertThat(ResearchManager.completedPercent(4)).isEqualTo(99);
        assertThat(ResearchManager.completedPercent(1)).isEqualTo(99);
        assertThat(ResearchManager.completedPercent(0)).isEqualTo(100);
        assertThat(ResearchManager.completedPercent(-250)).isEqualTo(100);
    }

    @Test
    @DisplayName(
            "Direct invention grant succeeds only from UNKNOWN state and refuses FOR_ANALYSIS, AVAILABLE, DEVELOPING, and DONE")
    void grantDirectlyAdmitsOnlyUnknownState() {
        var catalogue = openingCatalogue();
        var ideas = defaultIdeas(catalogue);
        var manager = ResearchManager.restore(ideas, initialWorkMap(catalogue));

        // AVAILABLE ('satellite') and FOR_ANALYSIS ('miner-droid') and DONE ('nuclear-generator') must be refused.
        assertThat(manager.grantDirectly(SATELLITE)).isFalse();
        assertThat(ideas.knowledge(SATELLITE)).isEqualTo(ResearchKnowledge.AVAILABLE);
        assertThat(manager.grantDirectly(MINER_DROID)).isFalse();
        assertThat(ideas.knowledge(MINER_DROID)).isEqualTo(ResearchKnowledge.FOR_ANALYSIS);
        assertThat(manager.grantDirectly(NUCLEAR_GENERATOR)).isFalse();

        // DEVELOPING ('satellite' after start) must also be refused.
        assertThat(manager.toggleProject(SATELLITE)).isEqualTo(ToggleOutcome.STARTED);
        assertThat(ideas.knowledge(SATELLITE)).isEqualTo(ResearchKnowledge.DEVELOPING);
        assertThat(manager.grantDirectly(SATELLITE)).isFalse();
        assertThat(ideas.knowledge(SATELLITE)).isEqualTo(ResearchKnowledge.DEVELOPING);

        // UNKNOWN ('trade-ship') succeeds and leaves remaining work at 0.
        assertThat(manager.grantDirectly(TRADE_SHIP)).isTrue();
        assertThat(ideas.knowledge(TRADE_SHIP)).isEqualTo(ResearchKnowledge.DONE);
        assertThat(manager.remainingWork(TRADE_SHIP)).isZero();
    }

    private static DefinitionCatalogue openingCatalogue() {
        List<InventionDefinition> defs = List.of(
                inv("nuclear-generator", 0, 0, 0, 0, 0),
                inv("miner-droid", 200, 0, 1, 1, 0),
                inv("satellite", 140, 1, 1, 1, 0),
                inv("satellite-carrier", 270, 1, 2, 2, 0),
                inv("miner-station", 550, 0, 2, 2, 1),
                inv("transfer-ship", 2180, 2, 2, 3, 0),
                inv("control-centre", 1550, 0, 4, 2, 0),
                inv("communicator", 1100, 1, 0, 1, 2),
                inv("trade-ship", 1900, 3, 4, 3, 0),
                inv("hunter", 3300, 3, 3, 3, 0),
                inv("laser-cannon", 1100, 1, 3, 1, 0),
                inv("radio", 1000, 1, 2, 0, 0),
                inv("twin-laser-gun", 200, 2, 3, 2, 0),
                inv("hyperspace-drive", 6500, 5, 5, 3, 0),
                inv("galleon", 4600, 5, 5, 4, 0),
                inv("destroyer", 9500, 6, 6, 5, 0),
                inv("space-station", 7100, 7, 5, 7, 0),
                inv("mental-radar", 10000, 8, 5, 8, 9));
        return DefinitionCatalogue.builder()
                .inventions(defs)
                .semanticFingerprint("0".repeat(64))
                .build();
    }

    private static InventionDefinition inv(String slug, int baseTime, int m, int p, int e, int ai) {
        return new InventionDefinition(
                new InventionId(slug), new ResearchRequirement(baseTime, new DisciplineLevels(m, p, e, ai)));
    }

    private static TechnologyIdeas defaultIdeas(DefinitionCatalogue catalogue) {
        var order = catalogue.inventions().stream().map(InventionDefinition::id).toList();
        var knowledge = new LinkedHashMap<InventionId, ResearchKnowledge>(order.size());
        for (InventionId id : order) {
            ResearchKnowledge k = switch (id.value()) {
                case "nuclear-generator" -> ResearchKnowledge.DONE;
                case "miner-droid" -> ResearchKnowledge.FOR_ANALYSIS;
                case "satellite" -> ResearchKnowledge.AVAILABLE;
                default -> ResearchKnowledge.UNKNOWN;
            };
            knowledge.put(id, k);
        }
        return new TechnologyIdeas(order, knowledge);
    }

    private static LinkedHashMap<InventionId, Integer> initialWorkMap(DefinitionCatalogue catalogue) {
        var work = new LinkedHashMap<InventionId, Integer>();
        for (InventionDefinition def : catalogue.inventions()) {
            work.put(def.id(), def.id().equals(NUCLEAR_GENERATOR) ? 0 : ResearchManager.INITIAL_WORK);
        }
        return work;
    }
}
