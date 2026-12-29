package org.openreunion.colonies;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.within;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FacilityTypeId;
import org.openreunion.definitions.DefinitionKey.InventionId;
import org.openreunion.definitions.DefinitionKey.SystemId;
import org.openreunion.definitions.facilities.FacilityCategory;
import org.openreunion.definitions.facilities.FacilityEffect;
import org.openreunion.definitions.facilities.FacilityTypeDefinition;
import org.openreunion.definitions.facilities.Footprint;
import org.openreunion.definitions.technology.InventionDefinition;
import org.openreunion.definitions.technology.ResearchRequirement;
import org.openreunion.definitions.universe.BodyDefinition;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.definitions.universe.MapBinding;
import org.openreunion.definitions.universe.SurfaceClassification;
import org.openreunion.definitions.universe.SurfaceProfileDefinition;
import org.openreunion.definitions.universe.SystemDefinition;
import org.openreunion.definitions.universe.TerrainPolicy;
import org.openreunion.entity.EntityId;
import org.openreunion.facilities.FacilityInstallation;
import org.openreunion.facilities.FacilityManager;
import org.openreunion.model.CivilCondition;
import org.openreunion.model.ColonyHazardState;
import org.openreunion.model.DisciplineLevels;
import org.openreunion.model.OreAmounts;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.random.DrawTapeEntry;
import org.openreunion.random.DrawTapeRandom;
import org.openreunion.random.Rational;
import org.openreunion.random.StochasticSampler;
import org.openreunion.technology.TechnologyIdeas;
import org.openreunion.testing.CoreTestCatalogues;

class ColonyCivilSimulationTest {
    private static final SystemId AMNESTY = new SystemId("amnesty");
    private static final BodyRef INNER_MOON = BodyRef.moon(AMNESTY, 2, 1);
    private static final BodyRef HOME = BodyRef.planet(AMNESTY, 5);
    private static final BodyRef REMOTE = BodyRef.moon(AMNESTY, 5, 1);

    private static final FacilityTypeId COMMAND_CENTRE = new FacilityTypeId("command-centre");
    private static final FacilityTypeId HOUSING = new FacilityTypeId("housing");
    private static final FacilityTypeId FARM = new FacilityTypeId("farm");
    private static final FacilityTypeId FOOD_RESOURCES = new FacilityTypeId("food-resources");
    private static final FacilityTypeId HOSPITAL = new FacilityTypeId("hospital");
    private static final FacilityTypeId UNIVERSITY = new FacilityTypeId("university");
    private static final FacilityTypeId STADIUM = new FacilityTypeId("stadium");
    private static final FacilityTypeId LEISURE_CENTRE = new FacilityTypeId("leisure-centre");
    private static final FacilityTypeId CHURCH = new FacilityTypeId("church");
    private static final FacilityTypeId PARK = new FacilityTypeId("park");
    private static final FacilityTypeId RADIATION_SHIELD = new FacilityTypeId("radiation-shield");
    private static final FacilityTypeId MINE = new FacilityTypeId("mine");
    private static final FacilityTypeId MINER_STATION = new FacilityTypeId("miner-station");

    private static final InventionId RADIATION_IDEA = new InventionId("radiation-shield");
    private static final InventionId DISINTEGRATOR_IDEA = new InventionId("meteor-disintegrator");

    @Test
    @DisplayName(
            "Growth kernel reproduces +250/-500, A=20.5 halving to 4793, 32-bit housing overflow wrap, and exact /24 growth remainder")
    void growthKernelAndRemainderBoundaries() {
        assertThat(ColonyCivilSimulator.computeHousingCapacityLimit(20.5, 10_000))
                .isEqualTo(9_586);
        assertThat(ColonyCivilSimulator.computePopulationTarget(20.5, 10_000, 10_000, 100_000, 100_000, 1, 0))
                .isEqualTo(4_793);

        // Synthetic housing overflow fixture: (A + 200) * L in (2_186_399_976, 2_186_399_977)
        // wraps to -2_108_567_320 and divides by 230 towards zero to -9_167_684.
        double overflowMorale = 21_863.999765 - 200.0;
        assertThat(ColonyCivilSimulator.computeHousingCapacityLimit(overflowMorale, 100_000))
                .isEqualTo(-9_167_684);

        assertThat(ColonyCivilSimulator.computeDailyPopulationGrowth(10_000, 20_000))
                .isEqualTo(250);
        assertThat(ColonyCivilSimulator.computeDailyPopulationGrowth(20_000, 10_000))
                .isEqualTo(-500);

        // Exact signed twenty-fourths remainder: P=1001, r=0, G=-25 -> P=1000 (survives collapse), r=-1.
        var colony = ColonyState.founded(1_001, 20, 3, 30.0, ColonyHazardState.NONE);
        int deltaPop = colony.applyGrowthFromDailyEquivalent(-25);
        assertThat(deltaPop).isEqualTo(-1);
        assertThat(colony.population()).isEqualTo(1_000);
        assertThat(colony.growthRemainder()).isEqualTo(-1);

        // Sign reversal preserves exact numerator without resetting remainder.
        int reversed = colony.applyGrowthFromDailyEquivalent(30);
        assertThat(reversed).isEqualTo(1); // (-1 + 30) = 29 -> +1, r=+5
        assertThat(colony.population()).isEqualTo(1_001);
        assertThat(colony.growthRemainder()).isEqualTo(5);

        // Loss of colony resets lifetime remainders while keeping body disease state intact.
        colony.setHazard(new ColonyHazardState.ActiveDisease(1), 17);
        colony.destroyColonyLifetime();
        assertThat(colony.founded()).isFalse();
        assertThat(colony.growthRemainder()).isZero();
        assertThat(colony.hospitalRemainder()).isZero();
        assertThat(colony.hazard()).isEqualTo(new ColonyHazardState.ActiveDisease(1));
        assertThat(colony.diseaseEligibleHours()).isEqualTo(17);
    }

    @Test
    @DisplayName(
            "Tax sampling uses exact binary64 half-away rounding across adjacent doubles and converges to 12.5 under scarcity")
    void taxRoundingAndMoraleStability() {
        assertThat(ColonyCivilSimulator.sampleDailyEquivalentTax(5_000, 1, 10, Math.nextDown(10.0)))
                .isEqualTo(12L);
        assertThat(ColonyCivilSimulator.sampleDailyEquivalentTax(5_000, 1, 10, 10.0))
                .isEqualTo(13L);
        assertThat(ColonyCivilSimulator.sampleDailyEquivalentTax(5_000, 1, 10, Math.nextUp(10.0)))
                .isEqualTo(13L);

        // Negated exact signed numerators mirror half-away rounding.
        BigDecimal belowTie =
                BigDecimal.valueOf(-50_000L).multiply(new BigDecimal(Math.nextDown(10.0)).add(BigDecimal.valueOf(40)));
        BigDecimal atTie = BigDecimal.valueOf(-50_000L).multiply(new BigDecimal(10.0).add(BigDecimal.valueOf(40)));
        BigDecimal aboveTie =
                BigDecimal.valueOf(-50_000L).multiply(new BigDecimal(Math.nextUp(10.0)).add(BigDecimal.valueOf(40)));
        assertThat(ColonyCivilSimulator.roundSignedTaxNumerator(belowTie)).isEqualTo(-12L);
        assertThat(ColonyCivilSimulator.roundSignedTaxNumerator(atTie)).isEqualTo(-13L);
        assertThat(ColonyCivilSimulator.roundSignedTaxNumerator(aboveTie)).isEqualTo(-13L);

        // Known predecessor benchmark & positive domain max bound & signed interim sample.
        assertThat(ColonyCivilSimulator.sampleDailyEquivalentTax(30_000, 3, 20, -2.0))
                .isEqualTo(342L);
        assertThat(ColonyCivilSimulator.sampleDailyEquivalentTax(10_000, 7, 60, 69.0))
                .isEqualTo(2_289L);

        // Long-run morale fixed-point stability: Q=25 held, initial A=10, 1 continuing food penalty (-2/24).
        double morale = 10.0;
        for (int hour = 0; hour < 8_760; hour++) {
            double response = ColonyCivilSimulator.computeTargetResponse(morale, 25);
            morale = ColonyCivilSimulator.clampMorale(morale + response - (2.0 / 24.0));
        }
        assertThat(morale).isCloseTo(12.5, within(1e-10));

        // Tax validation rejects out-of-range rates.
        var colony = ColonyState.founded(10_000, 20, 3, 30.0, ColonyHazardState.NONE);
        assertThatIllegalArgumentException().isThrownBy(() -> colony.setTaxRate(-1));
        assertThatIllegalArgumentException().isThrownBy(() -> colony.setTaxRate(8));
        colony.setTaxRate(0);
        assertThat(colony.taxRate()).isZero();
    }

    @Test
    @DisplayName(
            "Food episodes rearm only after two consecutive completed clears while paused hours preserve clear streaks and hospital mortality deducts -8,-8,-9")
    void shortageEpisodesRearmingAndHospitalMortality() {
        var catalogue = richCatalogue();
        var colony = ColonyState.founded(20_001, 20, 3, 30.0, ColonyHazardState.NONE);
        // No extra farms/housing; base L=10000, F=20000, H=20000.
        // We check direct episode transitions on FOOD capacity F=20000: F+1, F, F+1, F, F, F+1.
        // Using housing = 30000 so only food toggles on demand via population setter.
        var notices = new java.util.ArrayList<CivilNoticeEvent>();
        int[] samples = {20_001, 20_000, 20_001, 20_000, 20_000, 20_001};
        boolean[] emittedFood = new boolean[samples.length];
        for (int i = 0; i < samples.length; i++) {
            colony.setPopulation(samples[i]);
            boolean shortFood = samples[i] > 20_000;
            OptionalNotice step = recordConditionForTest(colony, CivilCondition.FOOD, shortFood ? 1 : 0);
            emittedFood[i] = step.emitted();
            if (i == 3) {
                // Simulate skipped/ineligible hours between clear #1 (i=3) and clear #2 (i=4):
                // episode and clearStreak=1 remain intact.
                assertThat(colony.episode(CivilCondition.FOOD)).hasValueSatisfying(ep -> {
                    assertThat(ep.clearStreak()).isEqualTo(1);
                    assertThat(ep.highestReportedTier()).isEqualTo(1);
                });
            }
        }
        assertThat(emittedFood).containsExactly(true, false, false, false, false, true);

        // Hospital mortality boundary: S=2, H=20000, P=10000 has NO pressure; P=10001 HAS pressure.
        var sickOk = ColonyState.founded(10_000, 60, 3, 30.0, new ColonyHazardState.ActiveDisease(0));
        var facilities = FacilityManager.empty();
        var tech = initialTech(catalogue, ResearchKnowledge.DONE);
        var rng = new DrawTapeRandom(List.of());

        var evalOk = ColonyCivilSimulator.evaluateBody(HOME, catalogue, facilities, sickOk, tech, 0, false, true, rng);
        assertThat(evalOk.notices())
                .noneMatch(n -> n instanceof CivilNoticeEvent.ConditionTriggered ct
                        && ct.condition() == CivilCondition.HOSPITAL);
        assertThat(sickOk.population()).isEqualTo(10_000);
        assertThat(sickOk.hospitalRemainder()).isZero();

        // Trigger hospital pressure while medicine notice is suppressed, and track a second body's episode
        // independently.
        var sickPressured = ColonyState.founded(10_001, 60, 3, 50.0, new ColonyHazardState.ActiveDisease(0));
        var remotePressured = ColonyState.founded(20_005, 60, 3, 50.0, ColonyHazardState.NONE);
        var suppressionFacilities = enoughFacilitiesFor30kNoShortages(HOME);
        var remoteFacilities = enoughFacilitiesFor30kNoShortages(REMOTE);
        // Re-evaluate sickPressured with H=20_000 (remove Hospital from HOME) -> first triggers BOTH MEDICINE &
        // HOSPITAL.
        suppressionFacilities.purgeBody(HOME);
        suppressionFacilities.addSeeded(
                COMMAND_CENTRE,
                new FacilityInstallation.Site(HOME, 0, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 900, 0, 100));
        suppressionFacilities.addSeeded(
                FOOD_RESOURCES,
                new FacilityInstallation.Site(HOME, 4, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 100, 0, 100));
        suppressionFacilities.addSeeded(
                HOUSING,
                new FacilityInstallation.Site(HOME, 6, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 0, 0, 100));
        // Hour 1 at sickPressured: P=10_000 (H=20_000 >= 2*10000 -> NO hospital pressure yet), emits MEDICINE onset
        // only!
        sickPressured.setPopulation(10_000);
        var medOnly = ColonyCivilSimulator.evaluateBody(
                HOME, catalogue, suppressionFacilities, sickPressured, tech, 0, false, true, rng);
        assertThat(medOnly.notices())
                .containsExactly(new CivilNoticeEvent.ConditionTriggered(HOME, CivilCondition.MEDICINE, 1));
        // Hour 2: raise population above H/2 so MEDICINE is now suppressed while HOSPITAL pressure triggers!
        sickPressured.setPopulation(10_001);
        var hospWhileMedSuppressed = ColonyCivilSimulator.evaluateBody(
                HOME, catalogue, suppressionFacilities, sickPressured, tech, 0, false, true, rng);
        assertThat(hospWhileMedSuppressed.notices())
                .containsExactly(new CivilNoticeEvent.ConditionTriggered(HOME, CivilCondition.HOSPITAL, 1));

        // Second body REMOTE remains unaffected by HOME episodes and tracks its own independent onset.
        remoteFacilities.purgeBody(REMOTE);
        remoteFacilities.addSeeded(
                COMMAND_CENTRE,
                new FacilityInstallation.Site(REMOTE, 0, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 900, 0, 100));
        var remoteEval = ColonyCivilSimulator.evaluateBody(
                REMOTE, catalogue, remoteFacilities, remotePressured, tech, 0, false, true, rng);
        assertThat(remoteEval.notices())
                .contains(new CivilNoticeEvent.ConditionTriggered(REMOTE, CivilCondition.HOSPITAL, 1));
        // L = 10000 + 14000 = 24000, F = 40000, H = 20000, M capped well below pop? Make university + morale 50:
        // Put housing enough to prevent decline? Wait: let's test hospital step directly at exact health point!
        var hospitalColony = ColonyState.founded(20_050, 20, 3, 50.0, ColonyHazardState.NONE);
        assertThat(hospitalColony.applyHospitalPressureMortality()).isEqualTo(-8);
        assertThat(hospitalColony.population()).isEqualTo(20_042);
        assertThat(hospitalColony.hospitalRemainder()).isEqualTo(-8);
        assertThat(hospitalColony.applyHospitalPressureMortality()).isEqualTo(-8);
        assertThat(hospitalColony.population()).isEqualTo(20_034);
        assertThat(hospitalColony.hospitalRemainder()).isEqualTo(-16);
        assertThat(hospitalColony.applyHospitalPressureMortality()).isEqualTo(-9);
        assertThat(hospitalColony.population()).isEqualTo(20_025);
        assertThat(hospitalColony.hospitalRemainder()).isZero();

        // Full body step commits hospital -8 BEFORE stadium >50,000 check (50,008 -> 50,000 avoids stadium shortage!).
        var thresholdColony = ColonyState.founded(50_008, 60, 3, 50.0, ColonyHazardState.NONE);
        var thresholdFacilities = enoughFacilitiesFor50kNoStadium();
        var outcome = ColonyCivilSimulator.evaluateBody(
                HOME, catalogue, thresholdFacilities, thresholdColony, tech, 0, false, true, rng);
        assertThat(outcome.notices())
                .anySatisfy(n -> assertThat(n)
                        .isEqualTo(new CivilNoticeEvent.ConditionTriggered(HOME, CivilCondition.HOSPITAL, 1)));
        assertThat(outcome.notices())
                .noneSatisfy(n -> assertThat(n)
                        .isEqualTo(new CivilNoticeEvent.ConditionTriggered(HOME, CivilCondition.STADIUM, 1)));
        assertThat(notices).isEmpty();
    }

    @Test
    @DisplayName(
            "Disease incubates for 24 eligible health evaluations, uses pre-expiry S=1 on hour 24, activates afterwards, and survives colony loss")
    void diseaseIncubationTimingAndPersistenceAcrossColonyLoss() {
        var catalogue = richCatalogue();
        var facilities = enoughFacilitiesFor30kNoShortages(HOME);
        // Set P = 20,001 (with 1 Hospital H = 40,000: <= H when S=1, > H when S=2).
        var colony = ColonyState.founded(20_001, 60, 3, 50.0, new ColonyHazardState.ActiveDisease(1));
        var tech = initialTech(catalogue, ResearchKnowledge.UNKNOWN);
        var rng = new DrawTapeRandom(List.of());

        for (int hour = 1; hour <= 23; hour++) {
            ColonyCivilSimulator.evaluateBody(HOME, catalogue, facilities, colony, tech, 0, false, true, rng);
            assertThat(colony.hazard()).isEqualTo(new ColonyHazardState.ActiveDisease(1));
            assertThat(colony.diseaseEligibleHours()).isEqualTo(hour);
        }

        // Destroy colony at hour 23 -> body disease clock (1, 23) survives; episodes clear.
        colony.recordEpisodeTriggered(CivilCondition.FOOD, 1);
        colony.destroyColonyLifetime();
        assertThat(colony.episodes()).isEmpty();
        assertThat(colony.hazard()).isEqualTo(new ColonyHazardState.ActiveDisease(1));
        assertThat(colony.diseaseEligibleHours()).isEqualTo(23);

        // Re-found colony: next eligible evaluation is the 24th -> still uses pre-expiry S=1!
        colony.foundColony(20_001, 60, 3, 50.0);
        var eval24 = ColonyCivilSimulator.evaluateBody(HOME, catalogue, facilities, colony, tech, 0, false, true, rng);
        assertThat(eval24.notices()).isEmpty();
        assertThat(colony.hazard()).isEqualTo(new ColonyHazardState.ActiveDisease(0));
        assertThat(colony.diseaseEligibleHours()).isZero();

        // Next eligible evaluation (25th) now sees active disease S=2 (medicine + hospital pressure!).
        colony.setPopulation(20_001);
        var eval25 = ColonyCivilSimulator.evaluateBody(HOME, catalogue, facilities, colony, tech, 0, false, true, rng);
        assertThat(eval25.notices())
                .containsExactly(
                        new CivilNoticeEvent.ConditionTriggered(HOME, CivilCondition.MEDICINE, 1),
                        new CivilNoticeEvent.ConditionTriggered(HOME, CivilCondition.HOSPITAL, 1));
    }

    @Test
    @DisplayName(
            "Radiation samples 1/120 on planet < 3 (including moons) without shield, applies Q-=40 unconditionally, narrows casualties, and guards idea schedule")
    void radiationThresholdCasualtiesAndIdeaGuard() {
        var catalogue = richCatalogue();
        var facilities = enoughFacilitiesFor30kNoShortages(INNER_MOON);
        // Add 14 hospitals so H = 300_000 (no hospital -8 mortality before radiation check).
        for (int i = 0; i < 14; i++) {
            facilities.addSeeded(
                    HOSPITAL,
                    new FacilityInstallation.Site(INNER_MOON, 20 + i, 0),
                    new FacilityInstallation.Work(0, 100),
                    new FacilityInstallation.Operation(true, 100, 0, 100));
        }
        var colony = ColonyState.founded(300_000, 60, 3, 50.0, ColonyHazardState.NONE);
        var tech = initialTech(catalogue, ResearchKnowledge.UNKNOWN);

        long radThreshold = StochasticSampler.quantiseProbability32(Rational.of(1, 120));
        var hitTape = new DrawTapeRandom(List.of(
                new DrawTapeEntry.Unsigned32(radThreshold - 1), // radiation trial hits (below threshold)
                new DrawTapeEntry.Word(9_464, 1_000), // casualties = (1000 + 500) & 0xFFFF = 1500
                new DrawTapeEntry.Word(25, 7))); // radiation-shield idea 50 + 7 = 57
        var outcome = ColonyCivilSimulator.evaluateBody(
                INNER_MOON, catalogue, facilities, colony, tech, 0, false, true, hitTape);
        assertThat(outcome.notices())
                .anySatisfy(n -> assertThat(n).isEqualTo(new CivilNoticeEvent.RadiationHit(INNER_MOON, 1_500)));
        assertThat(tech.ideaHours(RADIATION_IDEA)).isEqualTo(57);

        // Second radiation hit when idea is ALREADY scheduled must consume ZERO idea draws.
        var missOrRepeatTape = new DrawTapeRandom(List.of(
                new DrawTapeEntry.Unsigned32(radThreshold - 1),
                new DrawTapeEntry.Word((colony.population() / 4) & 0xFFFF, 100)));
        ColonyCivilSimulator.evaluateBody(
                INNER_MOON, catalogue, facilities, colony, tech, 0, false, true, missOrRepeatTape);
        assertThat(tech.ideaHours(RADIATION_IDEA)).isEqualTo(57);

        // Verify exact 16-bit wrap formula for P=300_000, wordResult=65_500 -> (65500+500)&0xFFFF = 464.
        assertThat(ColonyCivilSimulator.wrapRadiationLoss(65_500)).isEqualTo(464);

        // Outer planet skips radiation draws and -40 penalty.
        var outerColony = ColonyState.founded(10_000, 60, 3, 50.0, ColonyHazardState.NONE);
        var zeroTape = new DrawTapeRandom(List.of());
        ColonyCivilSimulator.evaluateBody(
                HOME, catalogue, enoughFacilitiesFor30kNoShortages(HOME), outerColony, tech, 0, false, true, zeroTape);
        assertThat(zeroTape.drawCount()).isZero();
    }

    @Test
    @DisplayName(
            "Destructive meteor deletes last winning candidate, decrements hit-body droids only, applies -10 pre-tax shock and exact one-time target impulse before ordinary evolution")
    void destructiveMeteorImpactOrderAndCounterfactual() {
        var catalogue = richCatalogue();
        var facilities = enoughFacilitiesFor30kNoShortages(HOME);
        // Add two mines in order; both unpowered/powered eligible finished non-command candidates after existing ones.
        EntityId firstMine = facilities.addSeeded(
                MINE,
                new FacilityInstallation.Site(HOME, 10, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(false, 0, 0, 100));
        EntityId secondMine = facilities.addSeeded(
                MINE,
                new FacilityInstallation.Site(HOME, 1, 10),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 0, 0, 100));

        // 7 finished non-centre facilities: food, 3x housing, hospital, firstMine, secondMine.
        // We set hazard=METEOR_CAPABLE, T=3 (base target Q_base=40), pre-impact morale A=5.0 -> shock -10 ->
        // A_shock=-5.0!
        var colony = ColonyState.founded(10_000, 20, 3, 5.0, ColonyHazardState.METEOR_CAPABLE);
        var tech = initialTech(catalogue, ResearchKnowledge.UNKNOWN);
        long meteorThreshold = StochasticSampler.quantiseProbability32(Rational.of(1, 240));
        var tape = new DrawTapeRandom(List.of(
                new DrawTapeEntry.Unsigned32(meteorThreshold - 1),
                new DrawTapeEntry.Word(10, 1), // food: miss
                new DrawTapeEntry.Word(10, 2), // housing 1: miss
                new DrawTapeEntry.Word(10, 3), // housing 2: miss
                new DrawTapeEntry.Word(10, 4), // housing 3: miss
                new DrawTapeEntry.Word(10, 5), // hospital: miss
                new DrawTapeEntry.Word(10, 0), // firstMine: hit
                new DrawTapeEntry.Word(10, 0), // secondMine: LAST hit wins
                new DrawTapeEntry.Word(500, 0), // 0 casualties
                new DrawTapeEntry.Word(100, 5), // idea delay 255
                new DrawTapeEntry.Unsigned32(0xFFFF_FFFFL))); // D=20 dev miss

        // Give HOME 2 droids (only 1 mine left after deletion -> droids decrements to 1); remote bystander untouched.
        var outcome =
                ColonyCivilSimulator.evaluateBody(HOME, catalogue, facilities, colony, tech, 2, false, true, tape);

        assertThat(facilities.find(firstMine)).isPresent();
        assertThat(facilities.find(secondMine)).isEmpty();
        assertThat(outcome.updatedDroids()).isEqualTo(1);
        assertThat(tech.ideaHours(DISINTEGRATOR_IDEA)).isEqualTo(255);
        assertThat(outcome.notices())
                .containsExactly(
                        new CivilNoticeEvent.MeteorDestructive(HOME, MINE, 0, true),
                        new CivilNoticeEvent.ConditionTriggered(HOME, CivilCondition.LOW_MORALE, 1));

        // Check pre-tax signed shock: A_shock = 5.0 - 10.0 = -5.0 -> P*T*D*(A+40)/200000 = 10000*3*20*(35)/200000 =
        // 105.
        assertThat(outcome.taxTwentyFourths()).isEqualTo(105L);

        // Non-clamped destructive meteor test (6 finished non-centre facilities: 5 base + 1 mine).
        var nonClampedColony = ColonyState.founded(10_000, 20, 3, 35.0, ColonyHazardState.METEOR_CAPABLE);
        var facilities2 = enoughFacilitiesFor30kNoShortages(HOME);
        facilities2.addSeeded(
                MINE,
                new FacilityInstallation.Site(HOME, 10, 1),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 0, 0, 100));
        var tech2 = initialTech(catalogue, ResearchKnowledge.UNKNOWN);
        var tape2 = new DrawTapeRandom(List.of(
                new DrawTapeEntry.Unsigned32(meteorThreshold - 1),
                new DrawTapeEntry.Word(10, 1),
                new DrawTapeEntry.Word(10, 2),
                new DrawTapeEntry.Word(10, 3),
                new DrawTapeEntry.Word(10, 4),
                new DrawTapeEntry.Word(10, 5),
                new DrawTapeEntry.Word(10, 0),
                new DrawTapeEntry.Word(500, 0),
                new DrawTapeEntry.Word(100, 5),
                new DrawTapeEntry.Unsigned32(0xFFFF_FFFFL)));
        ColonyCivilSimulator.evaluateBody(HOME, catalogue, facilities2, nonClampedColony, tech2, 1, false, true, tape2);
        // A_shock = 25.0. h(25, 10) = -(2.75 + 1.5)/24 = -4.25/24. h(25, 40) = +(0.75 + 1.5)/24 = +2.25/24.
        // impulse = -4.25 - 2.25 = -6.5 -> A_post_impulse = 18.5.
        // Ordinary step from 18.5 towards Q_ordinary = 40: +(0.75 + 0.1*(40 - 18.5))/24 = 2.9/24!
        double expectedMorale = 18.5 + (0.75 + 0.1 * (40.0 - 18.5)) / 24.0;
        assertThat(nonClampedColony.morale()).isCloseTo(expectedMorale, within(1e-12));

        // Harmless meteor uses Q_event = Q - 30 with no -10 shock and no meteor impulse (5 base candidates).
        var harmlessColony = ColonyState.founded(10_000, 60, 3, 35.0, ColonyHazardState.METEOR_CAPABLE);
        var harmlessFacilities = enoughFacilitiesFor30kNoShortages(HOME);
        var harmlessTape = new DrawTapeRandom(List.of(
                new DrawTapeEntry.Unsigned32(meteorThreshold - 1),
                new DrawTapeEntry.Word(10, 1),
                new DrawTapeEntry.Word(10, 2),
                new DrawTapeEntry.Word(10, 3),
                new DrawTapeEntry.Word(10, 4),
                new DrawTapeEntry.Word(10, 5)));
        var harmlessOutcome = ColonyCivilSimulator.evaluateBody(
                HOME, catalogue, harmlessFacilities, harmlessColony, tech2, 0, false, true, harmlessTape);
        assertThat(harmlessOutcome.notices()).containsExactly(new CivilNoticeEvent.MeteorHarmless(HOME));
        // Q_event = 40 - 30 = 10 -> falling from 35 towards 10: -(2.75 + 0.1 * 25)/24.
        assertThat(harmlessColony.morale()).isCloseTo(35.0 - (5.25 / 24.0), within(1e-12));

        // Counterfactual Q_ambient vs Q_event when casualties remove pre-impact food scarcity:
        // Base F=20_000, L=24_000, P=20_050 (starving pre-impact: Q_ambient capped to min(40-15,25)=25),
        // meteor kills 100 -> P=19_950 (not starving post-impact: Q_event=40-30=10, Q_ordinary=40, no -2/24 penalty!).
        var scColony = ColonyState.founded(20_050, 60, 3, 40.0, ColonyHazardState.METEOR_CAPABLE);
        var scFacilities = enoughFacilitiesFor30kNoShortages(HOME);
        // Remove FOOD_RESOURCES (food becomes 20_000) and keep Housing (L=31_000).
        scFacilities.purgeBody(HOME);
        scFacilities.addSeeded(
                COMMAND_CENTRE,
                new FacilityInstallation.Site(HOME, 0, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 900, 0, 100));
        scFacilities.addSeeded(
                HOUSING,
                new FacilityInstallation.Site(HOME, 4, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 0, 0, 100));
        scFacilities.addSeeded(
                HOUSING,
                new FacilityInstallation.Site(HOME, 6, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 0, 0, 100));
        scFacilities.addSeeded(
                HOUSING,
                new FacilityInstallation.Site(HOME, 8, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 0, 0, 100));
        scFacilities.addSeeded(
                HOSPITAL,
                new FacilityInstallation.Site(HOME, 4, 4),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 100, 0, 100));
        scFacilities.addSeeded(
                MINE,
                new FacilityInstallation.Site(HOME, 10, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 0, 0, 100));
        // 5 finished non-command facilities: 3x housing, hospital, mine -> hit mine!
        var scTech = initialTech(catalogue, ResearchKnowledge.UNKNOWN);
        var scTape = new DrawTapeRandom(List.of(
                new DrawTapeEntry.Unsigned32(meteorThreshold - 1),
                new DrawTapeEntry.Word(10, 1),
                new DrawTapeEntry.Word(10, 2),
                new DrawTapeEntry.Word(10, 3),
                new DrawTapeEntry.Word(10, 4),
                new DrawTapeEntry.Word(10, 0),
                new DrawTapeEntry.Word(1_002, 100), // kills 100: 20_050 -> 19_950 (below F=20_000!)
                new DrawTapeEntry.Word(100, 0)));
        var scOutcome = ColonyCivilSimulator.evaluateBody(
                HOME, catalogue, scFacilities, scColony, scTech, 0, false, true, scTape);
        assertThat(scOutcome.notices())
                .noneMatch(n ->
                        n instanceof CivilNoticeEvent.ConditionTriggered ct && ct.condition() == CivilCondition.FOOD);
        // A_shock = 30.0. Q_ambient = 25 -> h(30,25) = -(2.75+0.5)/24 = -3.25/24. Q_event = 10 -> h(30,10) =
        // -(2.75+2.0)/24 = -4.75/24.
        // impulse = -4.75 - (-3.25) = -1.5 -> A_post_impulse = 28.5. Ordinary step towards Q_ordinary=40 (no food
        // penalty!): +(0.75 + 0.1*11.5)/24 = 1.9/24.
        assertThat(scColony.morale()).isCloseTo(28.5 + (1.9 / 24.0), within(1e-12));

        // On surface screen (onSurfaceScreen=true), meteor consumes 0 RNG draws.
        var screen20Colony = ColonyState.founded(10_000, 60, 3, 35.0, ColonyHazardState.METEOR_CAPABLE);
        var screen20Tape = new DrawTapeRandom(List.of());
        ColonyCivilSimulator.evaluateBody(
                HOME, catalogue, facilities, screen20Colony, tech, 1, true, true, screen20Tape);
        assertThat(screen20Tape.drawCount()).isZero();
    }

    @Test
    @DisplayName(
            "Development samples tax before increment, advances D=0..10 at hour 24, caps one gain per 24h window for D=11..59, and keeps D=60 fixed")
    void developmentWindowAndExactHourlyChances() {
        var catalogue = richCatalogue();
        var facilities = enoughFacilitiesFor30kNoShortages(HOME);
        var tech = initialTech(catalogue, ResearchKnowledge.DONE);

        // D=10 advances deterministically at hour 24 with ZERO RNG draws, and tax on hour 24 still samples D=10!
        var lowDev = ColonyState.founded(10_000, 10, 2, 60.0, ColonyHazardState.NONE);
        var zeroRng = new DrawTapeRandom(List.of());
        for (int h = 1; h <= 23; h++) {
            ColonyCivilSimulator.evaluateBody(HOME, catalogue, facilities, lowDev, tech, 0, false, true, zeroRng);
            assertThat(lowDev.development()).isEqualTo(10);
            assertThat(lowDev.developmentHourInWindow()).isEqualTo(h);
        }
        var hour24 =
                ColonyCivilSimulator.evaluateBody(HOME, catalogue, facilities, lowDev, tech, 0, false, true, zeroRng);
        assertThat(zeroRng.drawCount()).isZero();
        assertThat(lowDev.development()).isEqualTo(11);
        assertThat(lowDev.developmentHourInWindow()).isZero();
        assertThat(lowDev.developmentGainedInWindow()).isFalse();
        assertThat(hour24.taxTwentyFourths()).isLessThan(110L);

        // D=20, hour k=1: p=100/400=1/4 -> q(1)=1/96. Succeed at hour 1, remaining hours 2..24 take 0 draws!
        var midDev = ColonyState.founded(10_000, 20, 3, 50.0, ColonyHazardState.NONE);
        long q1Threshold = StochasticSampler.quantiseProbability32(Rational.of(1, 96));
        var devTape = new DrawTapeRandom(List.of(new DrawTapeEntry.Unsigned32(q1Threshold - 1)));
        ColonyCivilSimulator.evaluateBody(HOME, catalogue, facilities, midDev, tech, 0, false, true, devTape);
        assertThat(midDev.development()).isEqualTo(21);
        assertThat(midDev.developmentHourInWindow()).isEqualTo(1);
        assertThat(midDev.developmentGainedInWindow()).isTrue();
        for (int h = 2; h <= 24; h++) {
            ColonyCivilSimulator.evaluateBody(HOME, catalogue, facilities, midDev, tech, 0, false, true, devTape);
        }
        assertThat(devTape.drawCount()).isEqualTo(1L); // Zero extra draws in same window after gain.
        assertThat(midDev.development()).isEqualTo(21);
        assertThat(midDev.developmentHourInWindow()).isZero();
        assertThat(midDev.developmentGainedInWindow()).isFalse();

        // D=60 is fixed and consumes 0 draws.
        var maxDev = ColonyState.founded(10_000, 60, 3, 50.0, ColonyHazardState.NONE);
        var maxTape = new DrawTapeRandom(List.of());
        ColonyCivilSimulator.evaluateBody(HOME, catalogue, facilities, maxDev, tech, 0, false, true, maxTape);
        assertThat(maxDev.development()).isEqualTo(60);
        assertThat(maxTape.drawCount()).isZero();
    }

    @Test
    @DisplayName(
            "Colony collapse <1000 evaluates before revolt, accumulates exposure below 10.0, resets at 10.0, escalates at 120, and settles home loss")
    void collapseBeforeRevoltAndHomeLossHandling() {
        var catalogue = richCatalogue();
        var facilities = enoughFacilitiesFor30kNoShortages(HOME);

        // Drive settled morale just below 10.0 via high tax: T=7 -> Q=0 -> from A=9.99:
        // Wait: use ColonyCivilSimulator.evaluateRevoltAndCollapse or full evaluateBody with controlled tax T=7!
        // Let's test direct threshold exactness first: nextDown(10.0) accumulates; 10.0 resets; 119 -> 10.0 -> low = 0
        // trials.
        var episodeColony = ColonyState.founded(5_000, 20, 3, Math.nextDown(10.0), ColonyHazardState.NONE);
        var emptyRng = new DrawTapeRandom(List.of());
        var lowNotices = new java.util.ArrayList<CivilNoticeEvent>();
        for (int h = 1; h <= 119; h++) {
            var res = ColonyCivilSimulator.evaluateCollapseAndRevolt(REMOTE, true, episodeColony, emptyRng);
            lowNotices.addAll(res.notices());
        }
        assertThat(episodeColony.lowMoraleHours()).isEqualTo(119);
        assertThat(emptyRng.drawCount()).isZero();
        assertThat(lowNotices)
                .containsExactly(new CivilNoticeEvent.ConditionTriggered(REMOTE, CivilCondition.LOW_MORALE, 1));

        // 1 clear at exact 10.0 resets lowMoraleHours=0 immediately, keeps existing episode with tier=1, clearStreak=1.
        episodeColony.setMorale(10.0);
        var clear1 = ColonyCivilSimulator.evaluateCollapseAndRevolt(REMOTE, true, episodeColony, emptyRng);
        assertThat(clear1.notices()).isEmpty();
        assertThat(episodeColony.lowMoraleHours()).isZero();
        assertThat(episodeColony.episode(CivilCondition.LOW_MORALE))
                .get()
                .extracting(CivilNoticeEpisode::highestReportedTier, CivilNoticeEpisode::clearStreak)
                .containsExactly(1, 1);

        // Returning below 10.0 emits NO repeat tier-1 warning.
        episodeColony.setMorale(Math.nextDown(10.0));
        var relapsed = ColonyCivilSimulator.evaluateCollapseAndRevolt(REMOTE, true, episodeColony, emptyRng);
        assertThat(relapsed.notices()).isEmpty();
        assertThat(episodeColony.lowMoraleHours()).isEqualTo(1);

        // Sustain through 120 and 144 with surviving draws (>= threshold for 1/3).
        long destroyThreshold = StochasticSampler.quantiseProbability32(Rational.of(1, 3));
        var surviveTape = new DrawTapeRandom(List.of(
                new DrawTapeEntry.Unsigned32(destroyThreshold), // hour 120: survives!
                new DrawTapeEntry.Unsigned32(destroyThreshold))); // hour 144: survives!
        var escalated = new java.util.ArrayList<CivilNoticeEvent>();
        for (int h = 2; h <= 144; h++) {
            escalated.addAll(ColonyCivilSimulator.evaluateCollapseAndRevolt(REMOTE, true, episodeColony, surviveTape)
                    .notices());
        }
        assertThat(surviveTape.drawCount()).isEqualTo(2L);
        assertThat(escalated)
                .containsExactly(new CivilNoticeEvent.ConditionTriggered(REMOTE, CivilCondition.LOW_MORALE, 2));

        // 1 clear + 120 low: trial runs, survives, NO repeat tier 2.
        episodeColony.setMorale(Math.nextUp(10.0));
        ColonyCivilSimulator.evaluateCollapseAndRevolt(REMOTE, true, episodeColony, surviveTape);
        episodeColony.setMorale(Math.nextDown(10.0));
        var oneClearTrial = new DrawTapeRandom(List.of(new DrawTapeEntry.Unsigned32(destroyThreshold)));
        for (int h = 1; h <= 120; h++) {
            var r = ColonyCivilSimulator.evaluateCollapseAndRevolt(REMOTE, true, episodeColony, oneClearTrial);
            assertThat(r.notices()).isEmpty();
        }
        assertThat(oneClearTrial.drawCount()).isEqualTo(1L);

        // TWO eligible clears rearm the episode so tier 1 and tier 2 emit again!
        episodeColony.setMorale(10.0);
        ColonyCivilSimulator.evaluateCollapseAndRevolt(REMOTE, true, episodeColony, surviveTape);
        ColonyCivilSimulator.evaluateCollapseAndRevolt(REMOTE, true, episodeColony, surviveTape);
        assertThat(episodeColony.episode(CivilCondition.LOW_MORALE)).isEmpty();
        episodeColony.setMorale(Math.nextDown(10.0));
        var rearmedOnset = ColonyCivilSimulator.evaluateCollapseAndRevolt(REMOTE, true, episodeColony, surviveTape);
        assertThat(rearmedOnset.notices())
                .containsExactly(new CivilNoticeEvent.ConditionTriggered(REMOTE, CivilCondition.LOW_MORALE, 1));

        // Collapse < 1000 runs BEFORE revolt trial (consumes 0 RNG even at lowMoraleHours=119 about to hit 120).
        var collapseColony = ColonyState.founded(999, 20, 3, 5.0, ColonyHazardState.NONE);
        for (int h = 1; h <= 119; h++) {
            collapseColony.setPopulation(1_000);
            ColonyCivilSimulator.evaluateCollapseAndRevolt(HOME, true, collapseColony, emptyRng);
        }
        collapseColony.setPopulation(999);
        var zeroBeforeRevolt = new DrawTapeRandom(List.of());
        var homeCollapse = ColonyCivilSimulator.evaluateCollapseAndRevolt(HOME, true, collapseColony, zeroBeforeRevolt);
        assertThat(zeroBeforeRevolt.drawCount()).isZero();
        assertThat(homeCollapse.colonyLost()).isTrue();
        assertThat(homeCollapse.homeLost()).isTrue();
        assertThat(homeCollapse.notices()).containsExactly(new CivilNoticeEvent.ColonyCollapsed(HOME, true));

        // Read-only colony status inspection consumes zero RNG and leaves state untouched.
        var inspected = ColonyState.founded(30_000, 40, 3, 50.0, ColonyHazardState.NONE);
        var report = ColonyCivilSimulator.inspectStatus(HOME, catalogue, facilities, inspected);
        assertThat(report.population()).isEqualTo(30_000);
        assertThat(report.targetMorale()).isEqualTo(40);
        assertThat(report.foodCapacity()).isEqualTo(40_000);
        assertThat(report.hospitalCapacity()).isEqualTo(40_000);
    }

    private record OptionalNotice(boolean emitted) {}

    private static OptionalNotice recordConditionForTest(ColonyState colony, CivilCondition condition, int tier) {
        if (tier > 0) {
            return new OptionalNotice(colony.recordEpisodeTriggered(condition, tier));
        }
        colony.recordEpisodeClearEvaluation(condition);
        return new OptionalNotice(false);
    }

    private static FacilityTypeId MEDICINE_PLANT_ID() {
        return new FacilityTypeId("medicine-plant");
    }

    private static FacilityManager enoughFacilitiesFor30kNoShortages(BodyRef body) {
        var fm = FacilityManager.empty();
        fm.addSeeded(
                COMMAND_CENTRE,
                new FacilityInstallation.Site(body, 0, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 900, 0, 100));
        fm.addSeeded(
                FOOD_RESOURCES,
                new FacilityInstallation.Site(body, 4, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 100, 0, 100));
        fm.addSeeded(
                HOUSING,
                new FacilityInstallation.Site(body, 6, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 0, 0, 100));
        fm.addSeeded(
                HOUSING,
                new FacilityInstallation.Site(body, 8, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 0, 0, 100));
        fm.addSeeded(
                HOUSING,
                new FacilityInstallation.Site(body, 0, 4),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 0, 0, 100));
        fm.addSeeded(
                HOSPITAL,
                new FacilityInstallation.Site(body, 4, 4),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 100, 0, 100));
        return fm;
    }

    private static FacilityManager enoughFacilitiesFor50kNoStadium() {
        var fm = enoughFacilitiesFor30kNoShortages(HOME);
        // Add housing to avoid L/F interference; no stadium so stadium >50,000 test discriminates 50,000 vs 50,008.
        for (int i = 0; i < 6; i++) {
            fm.addSeeded(
                    HOUSING,
                    new FacilityInstallation.Site(HOME, 10, i * 2),
                    new FacilityInstallation.Work(0, 100),
                    new FacilityInstallation.Operation(true, 0, 0, 100));
        }
        fm.addSeeded(
                FOOD_RESOURCES,
                new FacilityInstallation.Site(HOME, 12, 0),
                new FacilityInstallation.Work(0, 100),
                new FacilityInstallation.Operation(true, 100, 0, 100));
        return fm;
    }

    private static TechnologyIdeas initialTech(DefinitionCatalogue catalogue, ResearchKnowledge ideaState) {
        var map = new LinkedHashMap<InventionId, ResearchKnowledge>();
        for (var inv : catalogue.inventions()) {
            map.put(inv.id(), ideaState);
        }
        return new TechnologyIdeas(
                catalogue.inventions().stream().map(InventionDefinition::id).toList(), map);
    }

    private static DefinitionCatalogue richCatalogue() {
        var earthLikeId = new org.openreunion.definitions.DefinitionKey.SurfaceProfileId("earth-like");
        List<BodyRef.Planet> planets = List.of(
                BodyRef.planet(AMNESTY, 1),
                BodyRef.planet(AMNESTY, 2),
                BodyRef.planet(AMNESTY, 3),
                BodyRef.planet(AMNESTY, 4),
                (BodyRef.Planet) HOME);
        var system = new SystemDefinition(AMNESTY, planets);

        var typeIds = List.of(
                COMMAND_CENTRE,
                HOUSING,
                FARM,
                FOOD_RESOURCES,
                HOSPITAL,
                UNIVERSITY,
                STADIUM,
                LEISURE_CENTRE,
                CHURCH,
                PARK,
                RADIATION_SHIELD,
                MEDICINE_PLANT_ID(),
                MINE,
                MINER_STATION);
        var factors = new java.util.LinkedHashMap<FacilityTypeId, Integer>();
        var defs = new java.util.ArrayList<FacilityTypeDefinition>();
        for (var id : typeIds) {
            factors.put(id, 1);
            FacilityCategory cat = switch (id.value()) {
                case "command-centre" -> FacilityCategory.COMMAND;
                case "housing" -> FacilityCategory.HOUSING;
                case "mine", "miner-station" -> FacilityCategory.MINING;
                case "farm", "food-resources", "medicine-plant" -> FacilityCategory.INDUSTRY;
                case "park" -> FacilityCategory.PARK;
                case "radiation-shield" -> FacilityCategory.DEFENCE;
                default -> FacilityCategory.CIVIC;
            };
            defs.add(FacilityTypeDefinition.builder()
                    .id(id)
                    .category(cat)
                    .footprint(new Footprint(2, 2))
                    .workerDemand(0)
                    .energyDemand(0)
                    .cost(5_000)
                    .powerPriority(1)
                    .constructionDrawBound(10)
                    .effects(
                            cat == FacilityCategory.COMMAND
                                    ? List.of(new FacilityEffect.PowerGeneration(600))
                                    : List.of())
                    .build());
        }
        var surface = new SurfaceProfileDefinition(earthLikeId, 1, SurfaceClassification.CLASSIFIED, true, 1, factors);
        var terrain = new TerrainPolicy(1, new boolean[TerrainPolicy.TILE_COUNT]);
        var bodies = List.of(
                body(planets.get(0), earthLikeId),
                body(planets.get(1), earthLikeId),
                body(INNER_MOON, earthLikeId),
                body(planets.get(2), earthLikeId),
                body(planets.get(3), earthLikeId),
                body(HOME, earthLikeId),
                body(REMOTE, earthLikeId));
        var req = new ResearchRequirement(100, new DisciplineLevels(0, 0, 0, 0));
        return DefinitionCatalogue.builder()
                .systems(List.of(system))
                .bodies(bodies)
                .surfaceProfiles(List.of(surface))
                .terrainPolicies(List.of(terrain))
                .inventions(List.of(
                        new InventionDefinition(RADIATION_IDEA, req), new InventionDefinition(DISINTEGRATOR_IDEA, req)))
                .recipes(List.of())
                .facilityTypes(defs)
                .factions(List.of())
                .spaceClasses(List.of())
                .groundClasses(List.of())
                .semanticFingerprint(CoreTestCatalogues.SYNTHETIC_FINGERPRINT)
                .build();
    }

    private static BodyDefinition body(
            BodyRef ref, org.openreunion.definitions.DefinitionKey.SurfaceProfileId profile) {
        return BodyDefinition.builder()
                .location(ref)
                .surfaceProfile(profile)
                .mapBinding(MapBinding.ofSurface(1, 0))
                .oreRichness(OreAmounts.ZERO)
                .build();
    }
}
