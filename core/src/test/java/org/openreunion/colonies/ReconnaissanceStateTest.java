package org.openreunion.colonies;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.colonies.ReconnaissanceState.BodyReconRecord;
import org.openreunion.colonies.ReconnaissanceState.DateSamples;
import org.openreunion.colonies.ReconnaissanceState.ForeignAdmission;
import org.openreunion.colonies.ReconnaissanceState.ReconMilestone;
import org.openreunion.colonies.ReconnaissanceState.ReconVisitOutcome;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.SurfaceProfileId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.forces.FactionDefinition;
import org.openreunion.definitions.universe.BodyDefinition;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.definitions.universe.MapBinding;
import org.openreunion.definitions.universe.SurfaceClassification;
import org.openreunion.definitions.universe.SurfaceProfileDefinition;
import org.openreunion.definitions.universe.SystemDefinition;
import org.openreunion.definitions.universe.TerrainPolicy;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.IntelligenceReportLevel;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.politics.Politics;
import org.openreunion.politics.Politics.Faction;
import org.openreunion.politics.Politics.Foreign;
import org.openreunion.politics.Politics.Holding;
import org.openreunion.politics.Politics.Player;
import org.openreunion.random.DrawTapeEntry;
import org.openreunion.random.DrawTapeRandom;
import org.openreunion.technology.TechnologyIdeas;
import org.openreunion.time.GameDate;

class ReconnaissanceStateTest {
    private static final SystemId AMNESTY = new SystemId("amnesty");
    private static final BodyRef.Planet NEW_EARTH = BodyRef.planet(AMNESTY, 1);
    private static final BodyRef.Moon APOLLO = BodyRef.moon(AMNESTY, 1, 1);
    private static final BodyRef.Planet RIGEL = BodyRef.planet(AMNESTY, 2);
    private static final InventionId MINER_STATION = new InventionId("miner-station");
    private static final FactionId MORGUL = new FactionId("morgul");

    @Test
    @DisplayName("Fractional /24 remainder accumulates across hours and completes exact 24-hour daily gain")
    void fractionalRemainderAccumulationAndExactDailyGain() {
        DefinitionCatalogue catalogue = testCatalogue();
        var state = initialRecon(catalogue, Map.of(APOLLO, SatelliteState.REGULAR));
        var politics = playerOnNewEarthOnly();
        var tech = initialIdeas(ResearchKnowledge.UNKNOWN);

        // First hour draws satellite bound=5 -> word=3 -> rate = 2 + 3 = 5.
        var rng = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(5, 3)));
        ReconVisitOutcome first =
                state.visitBody(APOLLO, new GameDate(2927, 1, 1, 1), true, politics, 0, false, catalogue, tech, rng);
        assertThat(rng.drawCount()).isEqualTo(1);
        assertThat(first.oldInfo()).isZero();
        assertThat(first.newInfo()).isZero();
        assertThat(state.body(APOLLO).infoRemainder()).isEqualTo(5);

        // Hours 2..4 add +5 each without whole gain (10, 15, 20), consuming 0 extra draws.
        for (int hour = 2; hour <= 4; hour++) {
            state.visitBody(APOLLO, new GameDate(2927, 1, 1, hour), true, politics, 0, false, catalogue, tech, rng);
        }
        assertThat(rng.drawCount()).isEqualTo(1);
        assertThat(state.body(APOLLO).infoLevel()).isZero();
        assertThat(state.body(APOLLO).infoRemainder()).isEqualTo(20);

        // Hour 5 crosses 24 -> 25 = 1 whole point with remainder 1.
        ReconVisitOutcome fifth =
                state.visitBody(APOLLO, new GameDate(2927, 1, 1, 5), true, politics, 0, false, catalogue, tech, rng);
        assertThat(fifth.newInfo()).isEqualTo(1);
        assertThat(state.body(APOLLO).infoRemainder()).isEqualTo(1);

        // Remaining 19 hours on date 1 bring total to 24 hours * 5 / 24 = exact +5 and remainder 0.
        for (int hour = 6; hour <= 23; hour++) {
            state.visitBody(APOLLO, new GameDate(2927, 1, 1, hour), true, politics, 0, false, catalogue, tech, rng);
        }
        // Plus one more hour on day 2 with rate 5 completes the 24th hour at rate 5.
        var day2Rng = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(5, 3)));
        state.visitBody(APOLLO, new GameDate(2927, 1, 2, 0), true, politics, 0, false, catalogue, tech, day2Rng);
        assertThat(day2Rng.drawCount()).isEqualTo(1);
        assertThat(state.body(APOLLO).infoLevel()).isEqualTo(5);
        assertThat(state.body(APOLLO).infoRemainder()).isZero();
    }

    @Test
    @DisplayName(
            "All active sources draw once in satellite->droids->colony order and colony/droids overwrite earlier rates regardless of value")
    void drawOrderAndOverwritePrecedence() {
        DefinitionCatalogue catalogue = testCatalogue();
        var state = initialRecon(catalogue, Map.of(NEW_EARTH, SatelliteState.REGULAR));
        var politics = playerOnNewEarthOnly();
        var tech = initialIdeas(ResearchKnowledge.UNKNOWN);

        // Sat draws highest possible (4 -> 6), droids draws lowest (0 -> 3), colony draws lowest (0 -> 4).
        // Colony=4 must win over Sat=6 and Droids=3, and all 3 must be drawn in exact order.
        var rng = new DrawTapeRandom(
                List.of(new DrawTapeEntry.Word(5, 4), new DrawTapeEntry.Word(5, 0), new DrawTapeEntry.Word(5, 0)));
        state.visitBody(NEW_EARTH, new GameDate(2927, 1, 1, 2), true, politics, 3, true, catalogue, tech, rng);
        assertThat(rng.drawCount()).isEqualTo(3);
        assertThat(state.body(NEW_EARTH).infoRemainder()).isEqualTo(4);
        assertThat(state.body(NEW_EARTH).dateSamples())
                .isEqualTo(new DateSamples.ForDate(2927, 1, 1, 6, 3, 4, new ForeignAdmission.None()));

        // Same day: dropping colony falls back to cached droids=3 (0 draws, remainder 4 + 3 = 7).
        state.visitBody(NEW_EARTH, new GameDate(2927, 1, 1, 3), true, politics, 3, false, catalogue, tech, rng);
        assertThat(rng.drawCount()).isEqualTo(3);
        assertThat(state.body(NEW_EARTH).infoRemainder()).isEqualTo(7);

        // Dropping droids too falls back to cached satellite=6 (0 draws, remainder 7 + 6 = 13).
        state.visitBody(NEW_EARTH, new GameDate(2927, 1, 1, 4), true, politics, 0, false, catalogue, tech, rng);
        assertThat(rng.drawCount()).isEqualTo(3);
        assertThat(state.body(NEW_EARTH).infoRemainder()).isEqualTo(13);

        // Date rollover expires cached samples while keeping fractional remainder 13.
        var nextDayRng = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(5, 2)));
        state.visitBody(NEW_EARTH, new GameDate(2927, 1, 2, 0), true, politics, 0, false, catalogue, tech, nextDayRng);
        assertThat(nextDayRng.drawCount()).isEqualTo(1);
        assertThat(state.body(NEW_EARTH).infoRemainder()).isEqualTo(13 + 4);
    }

    @Test
    @DisplayName("Normal Info 60 saturation clears fractional remainder and suppresses further draws")
    void saturationAtSixtyClearsRemainderAndStopsDraws() {
        DefinitionCatalogue catalogue = testCatalogue();
        var state = ReconnaissanceState.restore(
                catalogue,
                List.of(
                        new BodyReconRecord(
                                NEW_EARTH, true, 100, true, 0, SatelliteState.NONE, new DateSamples.Empty()),
                        new BodyReconRecord(
                                APOLLO, true, 59, true, 20, SatelliteState.REGULAR, new DateSamples.Empty()),
                        new BodyReconRecord(RIGEL, false, 0, false, 0, SatelliteState.NONE, new DateSamples.Empty())));
        var politics = playerOnNewEarthOnly();
        var tech = initialIdeas(ResearchKnowledge.DONE);

        var rng = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(5, 4))); // sat=6 -> 20+6=26 -> 59+1=60
        ReconVisitOutcome reachedSixty =
                state.visitBody(APOLLO, new GameDate(2927, 1, 1, 5), true, politics, 0, false, catalogue, tech, rng);
        assertThat(reachedSixty.newInfo()).isEqualTo(60);
        assertThat(state.body(APOLLO).infoRemainder()).isZero();
        assertThat(rng.drawCount()).isEqualTo(1);

        // Subsequent hour even with newly introduced droids on the same or new date consumes zero draws.
        var zeroRng = new DrawTapeRandom(List.of());
        state.visitBody(APOLLO, new GameDate(2927, 1, 2, 1), true, politics, 5, false, catalogue, tech, zeroRng);
        assertThat(zeroRng.drawCount()).isZero();
        assertThat(state.body(APOLLO).infoLevel()).isEqualTo(60);
        assertThat(state.body(APOLLO).infoRemainder()).isZero();
    }

    @Test
    @DisplayName(
            "Foreign owner with relation zero admits below 31 for the date with overshoot allowed and reevaluates on contact or ownership change")
    void foreignStatusZeroAdmissionOvershootAndReevaluation() {
        DefinitionCatalogue catalogue = testCatalogue();
        var state = ReconnaissanceState.restore(
                catalogue,
                List.of(
                        new BodyReconRecord(NEW_EARTH, true, 60, true, 0, SatelliteState.NONE, new DateSamples.Empty()),
                        new BodyReconRecord(
                                APOLLO, false, 30, false, 20, SatelliteState.REGULAR, new DateSamples.Empty()),
                        new BodyReconRecord(
                                RIGEL, false, 35, false, 0, SatelliteState.REGULAR, new DateSamples.Empty())));

        Politics zeroRelationPolitics = new Politics(
                List.of(
                        new Holding(NEW_EARTH, new Player(), true),
                        new Holding(APOLLO, new Foreign(MORGUL), false),
                        new Holding(RIGEL, new Foreign(MORGUL), true)),
                List.of(new Faction(
                        MORGUL,
                        Optional.of(RIGEL),
                        true,
                        FactionRelation.UNCONTACTED,
                        1,
                        Set.of(),
                        0,
                        IntelligenceReportLevel.NONE)));
        var tech = initialIdeas(ResearchKnowledge.UNKNOWN);

        // Rigel at 35 >= 31 under relation=0 is denied immediately with 0 draws.
        var emptyRng = new DrawTapeRandom(List.of());
        state.visitBody(
                RIGEL, new GameDate(2927, 1, 1, 1), true, zeroRelationPolitics, 0, false, catalogue, tech, emptyRng);
        assertThat(emptyRng.drawCount()).isZero();
        assertThat(state.body(RIGEL).infoLevel()).isEqualTo(35);

        // Apollo starts at 30 < 31 on date 1 -> admitted; hour 1 overshoots to 31.
        var apolloRng = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(5, 4))); // sat=6 -> 20+6=26 -> +1 -> 31
        state.visitBody(
                APOLLO, new GameDate(2927, 1, 1, 1), true, zeroRelationPolitics, 0, false, catalogue, tech, apolloRng);
        assertThat(state.body(APOLLO).infoLevel()).isEqualTo(31);

        // Same date after overshooting to 31: still admitted for date 1 and reaches 32 after 4 more hours.
        for (int hour = 2; hour <= 5; hour++) {
            state.visitBody(
                    APOLLO,
                    new GameDate(2927, 1, 1, hour),
                    true,
                    zeroRelationPolitics,
                    0,
                    false,
                    catalogue,
                    tech,
                    apolloRng);
        }
        assertThat(state.body(APOLLO).infoLevel()).isEqualTo(32);

        // Next date (date 2): expired admission reevaluates 32 >= 31 -> denied with 0 draws.
        state.visitBody(
                APOLLO, new GameDate(2927, 1, 2, 0), true, zeroRelationPolitics, 0, false, catalogue, tech, emptyRng);
        assertThat(state.body(APOLLO).infoLevel()).isEqualTo(32);
        assertThat(emptyRng.drawCount()).isZero();

        // Mid-date contact/relation change UNCONTACTED -> HOSTILE reevaluates admission on Rigel without waiting for
        // midnight.
        Politics contactedPolitics = new Politics(
                zeroRelationPolitics.ownership(),
                List.of(new Faction(
                        MORGUL,
                        Optional.of(RIGEL),
                        true,
                        FactionRelation.HOSTILE,
                        1,
                        Set.of(),
                        0,
                        IntelligenceReportLevel.POLITICAL)));
        var rigelRng = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(5, 4)));
        state.visitBody(
                RIGEL, new GameDate(2927, 1, 1, 2), true, contactedPolitics, 0, false, catalogue, tech, rigelRng);
        assertThat(rigelRng.drawCount()).isEqualTo(1);
        assertThat(state.body(RIGEL).infoRemainder()).isEqualTo(6);
    }

    @Test
    @DisplayName(
            "Midnight normalises Info above 60 with zero draws and advances negative satellites towards zero only in open systems")
    void midnightNormalisationAndNegativeSatelliteProgression() {
        DefinitionCatalogue catalogue = testCatalogue();
        var state = ReconnaissanceState.restore(
                catalogue,
                List.of(
                        new BodyReconRecord(
                                NEW_EARTH, true, 100, true, 0, SatelliteState.NONE, new DateSamples.Empty()),
                        new BodyReconRecord(
                                APOLLO,
                                false,
                                65,
                                true,
                                12,
                                new SatelliteState.TheftCooldown(30),
                                new DateSamples.Empty()),
                        new BodyReconRecord(
                                RIGEL,
                                false,
                                80,
                                false,
                                0,
                                new SatelliteState.TheftCooldown(30),
                                new DateSamples.Empty())));
        var politics = new Politics(
                List.of(new Holding(NEW_EARTH, new Player(), true), new Holding(RIGEL, new Foreign(MORGUL), true)),
                List.of(new Faction(
                        MORGUL,
                        Optional.of(RIGEL),
                        true,
                        FactionRelation.UNCONTACTED,
                        1,
                        Set.of(),
                        0,
                        IntelligenceReportLevel.NONE)));
        var tech = initialIdeas(ResearchKnowledge.UNKNOWN);
        var rng = new DrawTapeRandom(List.of());

        // Ordinary non-midnight hour preserves seeded 100 and TheftCooldown(30) without draws.
        state.visitBody(NEW_EARTH, new GameDate(2927, 1, 1, 5), true, politics, 0, false, catalogue, tech, rng);
        state.visitBody(APOLLO, new GameDate(2927, 1, 1, 5), true, politics, 0, false, catalogue, tech, rng);
        assertThat(state.body(NEW_EARTH).infoLevel()).isEqualTo(100);
        assertThat(state.body(APOLLO).infoLevel()).isEqualTo(65);
        assertThat(state.body(APOLLO).satellite()).isEqualTo(new SatelliteState.TheftCooldown(30));

        // Closed system at midnight does NOT normalise Info or advance TheftCooldown(30).
        state.visitBody(RIGEL, new GameDate(2927, 1, 2, 0), false, politics, 0, false, catalogue, tech, rng);
        assertThat(state.body(RIGEL).infoLevel()).isEqualTo(80);
        assertThat(state.body(RIGEL).satellite()).isEqualTo(new SatelliteState.TheftCooldown(30));

        // Open system at midnight normalises New Earth 100->60 and Rigel 80->60 (even under foreign denial) with 0
        // draws.
        ReconVisitOutcome earthNormalise =
                state.visitBody(NEW_EARTH, new GameDate(2927, 1, 2, 0), true, politics, 0, false, catalogue, tech, rng);
        assertThat(earthNormalise.oldInfo()).isEqualTo(100);
        assertThat(earthNormalise.newInfo()).isEqualTo(60);
        assertThat(earthNormalise.midnightNormalised()).isTrue();
        state.visitBody(RIGEL, new GameDate(2927, 1, 2, 0), true, politics, 0, false, catalogue, tech, rng);
        assertThat(rng.drawCount()).isZero();
        assertThat(state.body(NEW_EARTH).infoLevel()).isEqualTo(60);
        assertThat(state.body(RIGEL).infoLevel()).isEqualTo(60);
        assertThat(state.body(RIGEL).satellite()).isEqualTo(new SatelliteState.TheftCooldown(20));

        // Apollo cooldown steps 30 -> 20 -> 10 -> NONE across three midnights without ever acting active.
        state.visitBody(APOLLO, new GameDate(2927, 1, 2, 0), true, politics, 0, false, catalogue, tech, rng);
        assertThat(state.body(APOLLO).satellite()).isEqualTo(new SatelliteState.TheftCooldown(20));
        assertThat(state.body(APOLLO).infoLevel()).isEqualTo(60);
        assertThat(state.body(APOLLO).infoRemainder()).isZero();
        state.visitBody(APOLLO, new GameDate(2927, 1, 3, 0), true, politics, 0, false, catalogue, tech, rng);
        assertThat(state.body(APOLLO).satellite()).isEqualTo(new SatelliteState.TheftCooldown(10));
        state.visitBody(APOLLO, new GameDate(2927, 1, 4, 0), true, politics, 0, false, catalogue, tech, rng);
        assertThat(state.body(APOLLO).satellite()).isEqualTo(SatelliteState.NONE);
        state.visitBody(APOLLO, new GameDate(2927, 1, 5, 0), true, politics, 0, false, catalogue, tech, rng);
        assertThat(state.body(APOLLO).satellite()).isEqualTo(SatelliteState.NONE);
        assertThat(rng.drawCount()).isZero();
    }

    @Test
    @DisplayName(
            "Crossing thresholds emit 6-surface flag, 10-mining & guarded 20+word(40) Miner Station idea, 30-colonisability/alien-activity, and 40-foreign-colony notices")
    void crossingThresholdsAndGuardedMinerStationIdea() {
        DefinitionCatalogue catalogue = testCatalogue();
        var state = ReconnaissanceState.restore(
                catalogue,
                List.of(
                        new BodyReconRecord(
                                NEW_EARTH, true, 5, true, 22, SatelliteState.REGULAR, new DateSamples.Empty()),
                        new BodyReconRecord(APOLLO, true, 9, true, 22, SatelliteState.REGULAR, new DateSamples.Empty()),
                        new BodyReconRecord(
                                RIGEL, false, 29, false, 22, SatelliteState.REGULAR, new DateSamples.Empty())));
        var politics = new Politics(
                List.of(new Holding(NEW_EARTH, new Player(), true), new Holding(RIGEL, new Foreign(MORGUL), true)),
                List.of(new Faction(
                        MORGUL,
                        Optional.of(RIGEL),
                        true,
                        FactionRelation.HOSTILE,
                        1,
                        Set.of(),
                        0,
                        IntelligenceReportLevel.NONE)));
        var tech = initialIdeas(ResearchKnowledge.UNKNOWN);

        // New Earth crosses 5 -> 6: sets surfaceNewlyRevealed without milestone notices.
        var rng = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(5, 0))); // rate=2 -> 22+2=24 -> +1 -> 6
        ReconVisitOutcome crossSix =
                state.visitBody(NEW_EARTH, new GameDate(2927, 1, 1, 1), true, politics, 0, false, catalogue, tech, rng);
        assertThat(crossSix.surfaceNewlyRevealed()).isTrue();
        assertThat(crossSix.milestones()).isEmpty();

        // Apollo crosses 9 -> 10 with miningReady=true and miner-station UNKNOWN (-1): emits MiningReadiness and
        // schedules 20+word(40).
        var apolloRng = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(5, 0), new DrawTapeEntry.Word(40, 17)));
        ReconVisitOutcome crossTen = state.visitBody(
                APOLLO, new GameDate(2927, 1, 1, 1), true, politics, 0, false, catalogue, tech, apolloRng);
        assertThat(apolloRng.drawCount()).isEqualTo(2);
        assertThat(crossTen.milestones()).containsExactly(new ReconMilestone.MiningReadiness(APOLLO, true, true));
        assertThat(tech.ideaHours(MINER_STATION)).isEqualTo(37);

        // With miner-station already scheduled/known, crossing 9 -> 10 on another unowned/player body consumes 0 idea
        // draws.
        var unminableState = ReconnaissanceState.restore(
                catalogue,
                List.of(
                        new BodyReconRecord(
                                NEW_EARTH, true, 9, false, 22, SatelliteState.REGULAR, new DateSamples.Empty()),
                        new BodyReconRecord(APOLLO, true, 9, true, 22, SatelliteState.REGULAR, new DateSamples.Empty()),
                        new BodyReconRecord(RIGEL, false, 0, false, 0, SatelliteState.NONE, new DateSamples.Empty())));
        var noIdeaDrawRng = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(5, 0), new DrawTapeEntry.Word(5, 0)));
        ReconVisitOutcome unminableCrossTen = unminableState.visitBody(
                NEW_EARTH,
                new GameDate(2927, 1, 1, 1),
                true,
                politics,
                0,
                false,
                catalogue,
                initialIdeas(ResearchKnowledge.UNKNOWN),
                noIdeaDrawRng);
        assertThat(unminableCrossTen.milestones())
                .containsExactly(new ReconMilestone.MiningReadiness(NEW_EARTH, false, false));
        ReconVisitOutcome alreadyScheduledCrossTen = unminableState.visitBody(
                APOLLO, new GameDate(2927, 1, 1, 1), true, politics, 0, false, catalogue, tech, noIdeaDrawRng);
        assertThat(alreadyScheduledCrossTen.milestones())
                .containsExactly(new ReconMilestone.MiningReadiness(APOLLO, true, false));
        assertThat(noIdeaDrawRng.drawCount()).isEqualTo(2);

        // Foreign Rigel crosses 29 -> 30 (alien activity) and later 39 -> 40 (foreign colony found).
        var rigelRng = new DrawTapeRandom(List.of(new DrawTapeEntry.Word(5, 0)));
        ReconVisitOutcome crossThirtyForeign = state.visitBody(
                RIGEL, new GameDate(2927, 1, 1, 1), true, politics, 0, false, catalogue, tech, rigelRng);
        assertThat(crossThirtyForeign.milestones()).containsExactly(new ReconMilestone.AlienActivity(RIGEL));

        // Direct grant never emits recon milestone notices and retains fractional remainder.
        state.grantInfoCapped(RIGEL, 9, 60); // 30 -> 39 without notice, remainder remains 0
        assertThat(state.body(RIGEL).infoLevel()).isEqualTo(39);
        var stateWithForty = ReconnaissanceState.restore(
                catalogue,
                List.of(
                        new BodyReconRecord(
                                NEW_EARTH, true, 29, true, 22, SatelliteState.REGULAR, new DateSamples.Empty()),
                        new BodyReconRecord(APOLLO, true, 45, true, 15, SatelliteState.NONE, new DateSamples.Empty()),
                        new BodyReconRecord(
                                RIGEL, false, 39, false, 22, SatelliteState.REGULAR, new DateSamples.Empty())));
        var colonyCrossThirty = stateWithForty.visitBody(
                NEW_EARTH,
                new GameDate(2927, 1, 1, 1),
                true,
                politics,
                0,
                false,
                catalogue,
                tech,
                new DrawTapeRandom(List.of(new DrawTapeEntry.Word(5, 0))));
        assertThat(colonyCrossThirty.milestones())
                .containsExactly(new ReconMilestone.ColonisationSuitability(NEW_EARTH, true));

        var foreignCrossForty = stateWithForty.visitBody(
                RIGEL,
                new GameDate(2927, 1, 1, 1),
                true,
                politics,
                0,
                false,
                catalogue,
                tech,
                new DrawTapeRandom(List.of(new DrawTapeEntry.Word(5, 0))));
        assertThat(foreignCrossForty.milestones())
                .containsExactly(new ReconMilestone.ForeignColonyFound(RIGEL, MORGUL));

        // Direct +10 capped at 60 and uncapped +10 (for guarded outpost idea branch) preserve remainder and skip
        // notices.
        stateWithForty.grantInfoCapped(APOLLO, 10, 60);
        assertThat(stateWithForty.body(APOLLO).infoLevel()).isEqualTo(55);
        assertThat(stateWithForty.body(APOLLO).infoRemainder()).isEqualTo(15);
        stateWithForty.grantInfoCapped(APOLLO, 10, 60);
        assertThat(stateWithForty.body(APOLLO).infoLevel()).isEqualTo(60);
        stateWithForty.grantInfoUncapped(APOLLO, 10);
        assertThat(stateWithForty.body(APOLLO).infoLevel()).isEqualTo(70);
        // Capped grant does not lower above-60 values.
        stateWithForty.grantInfoCapped(APOLLO, 10, 60);
        assertThat(stateWithForty.body(APOLLO).infoLevel()).isEqualTo(70);
    }

    @Test
    @DisplayName("Restore validates invariants and resumes cached same-date samples with zero resampling draws")
    void restorePreservesSamplesWithoutResampling() {
        DefinitionCatalogue catalogue = testCatalogue();
        var cached = new DateSamples.ForDate(2927, 3, 14, 5, 0, 0, new ForeignAdmission.None());
        var restored = ReconnaissanceState.restore(
                catalogue,
                List.of(
                        new BodyReconRecord(
                                NEW_EARTH, true, 100, true, 0, SatelliteState.NONE, new DateSamples.Empty()),
                        new BodyReconRecord(APOLLO, true, 12, true, 21, SatelliteState.REGULAR, cached),
                        new BodyReconRecord(RIGEL, false, 0, false, 0, SatelliteState.NONE, new DateSamples.Empty())));
        var rng = new DrawTapeRandom(List.of());
        ReconVisitOutcome visit = restored.visitBody(
                APOLLO,
                new GameDate(2927, 3, 14, 8),
                true,
                playerOnNewEarthOnly(),
                0,
                false,
                catalogue,
                initialIdeas(ResearchKnowledge.DONE),
                rng);
        assertThat(rng.drawCount()).isZero();
        assertThat(visit.newInfo()).isEqualTo(13);
        assertThat(restored.body(APOLLO).infoRemainder()).isEqualTo(2);

        assertThatThrownBy(() -> new DateSamples.ForDate(2927, 1, 1, 9, 0, 0, new ForeignAdmission.None()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static ReconnaissanceState initialRecon(
            DefinitionCatalogue catalogue, Map<BodyRef, SatelliteState> satellites) {
        return ReconnaissanceState.restore(
                catalogue,
                List.of(
                        new BodyReconRecord(
                                NEW_EARTH,
                                true,
                                0,
                                true,
                                0,
                                satellites.getOrDefault(NEW_EARTH, SatelliteState.NONE),
                                new DateSamples.Empty()),
                        new BodyReconRecord(
                                APOLLO,
                                true,
                                0,
                                true,
                                0,
                                satellites.getOrDefault(APOLLO, SatelliteState.NONE),
                                new DateSamples.Empty()),
                        new BodyReconRecord(
                                RIGEL,
                                false,
                                0,
                                false,
                                0,
                                satellites.getOrDefault(RIGEL, SatelliteState.NONE),
                                new DateSamples.Empty())));
    }

    private static Politics playerOnNewEarthOnly() {
        return new Politics(List.of(new Holding(NEW_EARTH, new Player(), true)), List.of());
    }

    private static TechnologyIdeas initialIdeas(ResearchKnowledge minerStationState) {
        return new TechnologyIdeas(List.of(MINER_STATION), Map.of(MINER_STATION, minerStationState));
    }

    private static DefinitionCatalogue testCatalogue() {
        var earthLike = new SurfaceProfileDefinition(
                new SurfaceProfileId("earth-like"), 1, SurfaceClassification.CLASSIFIED, true, 1, Map.of());
        var desert = new SurfaceProfileDefinition(
                new SurfaceProfileId("desert"), 6, SurfaceClassification.CLASSIFIED, false, 2, Map.of());
        return DefinitionCatalogue.builder()
                .systems(List.of(new SystemDefinition(AMNESTY, List.of(NEW_EARTH, RIGEL))))
                .bodies(List.of(
                        BodyDefinition.builder()
                                .location(NEW_EARTH)
                                .surfaceProfile(earthLike.id())
                                .mapBinding(MapBinding.ofSurface(1, 0))
                                .oreRichness(OreAmounts.ZERO)
                                .build(),
                        BodyDefinition.builder()
                                .location(APOLLO)
                                .surfaceProfile(desert.id())
                                .mapBinding(MapBinding.ofSurface(6, 0))
                                .oreRichness(OreAmounts.ZERO)
                                .build(),
                        BodyDefinition.builder()
                                .location(RIGEL)
                                .surfaceProfile(desert.id())
                                .mapBinding(MapBinding.ofSurface(6, 0))
                                .oreRichness(OreAmounts.ZERO)
                                .build()))
                .surfaceProfiles(List.of(earthLike, desert))
                .terrainPolicies(List.of(
                        new TerrainPolicy(1, new boolean[TerrainPolicy.TILE_COUNT]),
                        new TerrainPolicy(2, new boolean[TerrainPolicy.TILE_COUNT])))
                .factions(List.of(new FactionDefinition(MORGUL)))
                .semanticFingerprint("0".repeat(64))
                .build();
    }
}
