package org.openreunion.colonies;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.model.CivilCondition;
import org.openreunion.model.ColonyHazardState;

/**
 * Mutable per-body civil simulation state, separating colony-lifetime values from the body-local disease clock.
 *
 * <p>Population remainders, development progress, low-morale exposure, and active notice episodes belong to the current
 * colony lifetime and reset when ownership is lost or purged. Disease incubation and active disease state survive
 * colony loss and re-founding on that physical body.
 */
public final class ColonyState {
    public static final int CARRY_DENOMINATOR = 24;
    public static final int MAX_DEVELOPMENT = 60;
    public static final int MAX_TAX_RATE = 7;
    public static final double MAX_MORALE = 69.0;

    private boolean founded;
    private boolean foundingPending;
    private int foundingHoursRemaining;
    private int population;
    private int growthRemainder;
    private int hospitalRemainder;
    private int development;
    private int developmentHourInWindow;
    private boolean developmentGainedInWindow;
    private int taxRate;
    private double morale;
    private int lowMoraleHours;
    private ColonyHazardState hazard;
    private int diseaseEligibleHours;
    private final EnumMap<CivilCondition, CivilNoticeEpisode> episodes;

    private ColonyState(
            boolean founded,
            boolean foundingPending,
            int foundingHoursRemaining,
            int population,
            int growthRemainder,
            int hospitalRemainder,
            int development,
            int developmentHourInWindow,
            boolean developmentGainedInWindow,
            int taxRate,
            double morale,
            int lowMoraleHours,
            ColonyHazardState hazard,
            int diseaseEligibleHours,
            Map<CivilCondition, CivilNoticeEpisode> episodes) {
        if (founded && foundingPending) {
            throw new IllegalArgumentException("Founded colony cannot simultaneously have foundingPending");
        }
        if (foundingHoursRemaining < 0 || foundingHoursRemaining > 48) {
            throw new IllegalArgumentException("foundingHoursRemaining out of range: " + foundingHoursRemaining);
        }
        if (!foundingPending && foundingHoursRemaining != 0) {
            throw new IllegalArgumentException(
                    "foundingHoursRemaining requires foundingPending: " + foundingHoursRemaining);
        }
        validateRemainder("growthRemainder", growthRemainder);
        validateRemainder("hospitalRemainder", hospitalRemainder);
        if (development < 0 || development > MAX_DEVELOPMENT) {
            throw new IllegalArgumentException("development out of range: " + development);
        }
        if (developmentHourInWindow < 0 || developmentHourInWindow >= CARRY_DENOMINATOR) {
            throw new IllegalArgumentException("developmentHourInWindow out of range: " + developmentHourInWindow);
        }
        validateTaxRate(taxRate);
        if (!Double.isFinite(morale)) {
            throw new IllegalArgumentException("morale must be finite: " + morale);
        }
        if (lowMoraleHours < 0) {
            throw new IllegalArgumentException("lowMoraleHours cannot be negative: " + lowMoraleHours);
        }
        Objects.requireNonNull(hazard, "hazard");
        validateDiseaseEligibleHours(diseaseEligibleHours);
        this.founded = founded;
        this.foundingPending = foundingPending;
        this.foundingHoursRemaining = foundingHoursRemaining;
        this.population = population;
        this.growthRemainder = growthRemainder;
        this.hospitalRemainder = hospitalRemainder;
        this.development = development;
        this.developmentHourInWindow = developmentHourInWindow;
        this.developmentGainedInWindow = developmentGainedInWindow;
        this.taxRate = taxRate;
        this.morale = morale;
        this.lowMoraleHours = lowMoraleHours;
        this.hazard = hazard;
        this.diseaseEligibleHours = diseaseEligibleHours;
        this.episodes = new EnumMap<>(CivilCondition.class);
        episodes.forEach((condition, episode) -> {
            if (!episode.condition().equals(condition)) {
                throw new IllegalArgumentException("Mismatched episode condition key");
            }
            this.episodes.put(condition, episode);
        });
    }

    /** Creates an active founded colony with fresh zero remainders and episode history. */
    public static ColonyState founded(
            int population, int development, int taxRate, double morale, ColonyHazardState hazard) {
        return new ColonyState(
                true, false, 0, population, 0, 0, development, 0, false, taxRate, morale, 0, hazard, 0, Map.of());
    }

    /** Creates an unfounded body holding only its body-local hazard state. */
    public static ColonyState unfounded(ColonyHazardState hazard) {
        return new ColonyState(false, false, 0, 0, 0, 0, 0, 0, false, 0, 0.0, 0, hazard, 0, Map.of());
    }

    /** Restores full persisted colony state including explicit deferred-founding status. */
    public static ColonyState restore(
            boolean founded,
            boolean foundingPending,
            int foundingHoursRemaining,
            int population,
            int growthRemainder,
            int hospitalRemainder,
            int development,
            int developmentHourInWindow,
            boolean developmentGainedInWindow,
            int taxRate,
            double morale,
            int lowMoraleHours,
            ColonyHazardState hazard,
            int diseaseEligibleHours,
            Map<CivilCondition, CivilNoticeEpisode> episodes) {
        return new ColonyState(
                founded,
                foundingPending,
                foundingHoursRemaining,
                population,
                growthRemainder,
                hospitalRemainder,
                development,
                developmentHourInWindow,
                developmentGainedInWindow,
                taxRate,
                morale,
                lowMoraleHours,
                hazard,
                diseaseEligibleHours,
                episodes);
    }

    public boolean founded() {
        return founded;
    }

    public boolean foundingPending() {
        return foundingPending;
    }

    public int foundingHoursRemaining() {
        return foundingHoursRemaining;
    }

    /** Arms a paid colony founding countdown in {@code 1..48} hours on an unfounded non-pending body. */
    public void startPendingFounding(int hours) {
        if (founded || foundingPending) {
            throw new IllegalStateException("Body already has a founded colony or pending founding");
        }
        if (hours < 1 || hours > 48) {
            throw new IllegalArgumentException("foundingHoursRemaining out of range 1..48: " + hours);
        }
        this.foundingPending = true;
        this.foundingHoursRemaining = hours;
    }

    /** Decrements the active founding countdown if positive; returns {@code true} when founding is due ({@code 0}). */
    public boolean decrementFoundingHour() {
        if (!founded && foundingPending && foundingHoursRemaining > 0) {
            foundingHoursRemaining--;
        }
        return !founded && foundingPending && foundingHoursRemaining == 0;
    }

    /** Clears any pending or due-deferred paid founding without altering the body-local disease clock. */
    public void cancelPendingFounding() {
        this.foundingPending = false;
        this.foundingHoursRemaining = 0;
    }

    public int population() {
        return population;
    }

    public void setPopulation(int population) {
        this.population = population;
    }

    public int growthRemainder() {
        return growthRemainder;
    }

    public int hospitalRemainder() {
        return hospitalRemainder;
    }

    public int development() {
        return development;
    }

    public int developmentHourInWindow() {
        return developmentHourInWindow;
    }

    public boolean developmentGainedInWindow() {
        return developmentGainedInWindow;
    }

    public int taxRate() {
        return taxRate;
    }

    /** Updates future tax setting in {@code 0..7}, throwing on out-of-range inputs. */
    public void setTaxRate(int taxRate) {
        validateTaxRate(taxRate);
        this.taxRate = taxRate;
    }

    public double morale() {
        return morale;
    }

    /** Updates morale after validating finiteness. */
    public void setMorale(double morale) {
        if (!Double.isFinite(morale)) {
            throw new IllegalArgumentException("morale must be finite: " + morale);
        }
        this.morale = morale;
    }

    public int lowMoraleHours() {
        return lowMoraleHours;
    }

    public int diseaseEligibleHours() {
        return diseaseEligibleHours;
    }

    /** Explicitly configures body-local hazard clock state (e.g. for diagnostics/tests). */
    public void setHazard(ColonyHazardState hazard, int eligibleHours) {
        Objects.requireNonNull(hazard, "hazard");
        validateDiseaseEligibleHours(eligibleHours);
        this.hazard = hazard;
        this.diseaseEligibleHours = eligibleHours;
    }

    public Optional<CivilNoticeEpisode> episode(CivilCondition condition) {
        return Optional.ofNullable(episodes.get(Objects.requireNonNull(condition, "condition")));
    }

    public Map<CivilCondition, CivilNoticeEpisode> episodes() {
        return UnmodifiableEnumMap.copyOf(CivilCondition.class, episodes);
    }

    /**
     * Applies one twenty-fourth of {@code dailyGrowth} using exact signed arithmetic towards zero, retaining remainder
     * in {@code -23..23}. Returns the whole population delta committed.
     */
    public int applyGrowthFromDailyEquivalent(int dailyGrowth) {
        long combined = (long) growthRemainder + (long) dailyGrowth;
        long delta = combined / CARRY_DENOMINATOR;
        growthRemainder = (int) (combined - (delta * CARRY_DENOMINATOR));
        population = Math.toIntExact((long) population + delta);
        return Math.toIntExact(delta);
    }

    /**
     * Applies one qualifying hourly hospital pressure penalty of {@code -200/24} people using an independent remainder
     * in {@code -23..0}, returning the whole delta committed.
     */
    public int applyHospitalPressureMortality() {
        int combined = hospitalRemainder - 200;
        int delta = combined / CARRY_DENOMINATOR;
        hospitalRemainder = combined - (delta * CARRY_DENOMINATOR);
        population = Math.toIntExact((long) population + delta);
        return delta;
    }

    /**
     * Advances the body-local disease incubation clock by one eligible health hour after the health evaluation has
     * observed its pre-expiry state.
     */
    public void advanceDiseaseIncubationHour() {
        if (hazard instanceof ColonyHazardState.ActiveDisease(int daysRemaining) && daysRemaining > 0) {
            diseaseEligibleHours++;
            if (diseaseEligibleHours >= CARRY_DENOMINATOR) {
                diseaseEligibleHours = 0;
                hazard = new ColonyHazardState.ActiveDisease(daysRemaining - 1);
            }
        }
    }

    /** Advances the 24-eligible-hour development window, committing at most one level increase per window. */
    void recordDevelopmentCheck(boolean succeeded) {
        if (development >= MAX_DEVELOPMENT) {
            developmentHourInWindow = 0;
            developmentGainedInWindow = false;
            return;
        }
        int nextHour = developmentHourInWindow + 1;
        if (succeeded && !developmentGainedInWindow) {
            development++;
            developmentGainedInWindow = true;
        }
        if (nextHour >= CARRY_DENOMINATOR) {
            developmentHourInWindow = 0;
            developmentGainedInWindow = false;
        } else {
            developmentHourInWindow = nextHour;
        }
    }

    int incrementLowMoraleHours() {
        lowMoraleHours++;
        return lowMoraleHours;
    }

    void resetLowMoraleHours() {
        lowMoraleHours = 0;
    }

    /**
     * Records a triggering evaluation for {@code condition} at {@code tier}. Returns {@code true} if a notice should be
     * emitted (new onset or strictly higher tier than previously reported in the active episode).
     */
    boolean recordEpisodeTriggered(CivilCondition condition, int tier) {
        CivilNoticeEpisode existing = episodes.get(condition);
        if (existing == null) {
            episodes.put(condition, new CivilNoticeEpisode(condition, tier, 0));
            return true;
        }
        boolean escalated = tier > existing.highestReportedTier();
        episodes.put(condition, existing.onPresent(tier));
        return escalated;
    }

    /**
     * Records one completed eligible evaluation with {@code condition} absent, closing after two consecutive clears.
     */
    void recordEpisodeClearEvaluation(CivilCondition condition) {
        CivilNoticeEpisode existing = episodes.get(condition);
        if (existing == null) {
            return;
        }
        Optional<CivilNoticeEpisode> updated = existing.onClear();
        if (updated.isPresent()) {
            episodes.put(condition, updated.get());
        } else {
            episodes.remove(condition);
        }
    }

    /** Initialises a newly founded colony lifetime on this body while keeping its body-local disease clock intact. */
    public void foundColony(int initialPopulation, int initialDevelopment, int initialTaxRate, double initialMorale) {
        validateTaxRate(initialTaxRate);
        if (initialDevelopment < 0 || initialDevelopment > MAX_DEVELOPMENT) {
            throw new IllegalArgumentException("development out of range: " + initialDevelopment);
        }
        if (!Double.isFinite(initialMorale)) {
            throw new IllegalArgumentException("morale must be finite: " + initialMorale);
        }
        this.founded = true;
        this.foundingPending = false;
        this.foundingHoursRemaining = 0;
        this.population = initialPopulation;
        this.growthRemainder = 0;
        this.hospitalRemainder = 0;
        this.development = initialDevelopment;
        this.developmentHourInWindow = 0;
        this.developmentGainedInWindow = false;
        this.taxRate = initialTaxRate;
        this.morale = initialMorale;
        this.lowMoraleHours = 0;
        this.episodes.clear();
    }

    /** Terminates the current colony lifetime and resets colony-scoped counters while retaining body disease state. */
    public void destroyColonyLifetime() {
        this.founded = false;
        this.foundingPending = false;
        this.foundingHoursRemaining = 0;
        this.population = 0;
        this.growthRemainder = 0;
        this.hospitalRemainder = 0;
        this.development = 0;
        this.developmentHourInWindow = 0;
        this.developmentGainedInWindow = false;
        this.taxRate = 0;
        this.morale = 0.0;
        this.lowMoraleHours = 0;
        this.episodes.clear();
    }

    /** Returns the body's current disease or meteor hazard state. */
    public ColonyHazardState hazard() {
        return hazard;
    }

    /** Returns whether an active outbreak has reached zero days remaining. */
    public boolean isDiseaseActive() {
        return hazard instanceof ColonyHazardState.ActiveDisease(int daysRemaining) && daysRemaining == 0;
    }

    /** Returns whether neither disease nor meteor-capable hazard status is active. */
    public boolean isDiseaseClear() {
        return hazard instanceof ColonyHazardState.None;
    }

    /** Returns whether the body is eligible for meteor strikes. */
    public boolean isMeteorCapable() {
        return hazard instanceof ColonyHazardState.MeteorCapable;
    }

    private static void validateRemainder(String field, int value) {
        if (value <= -CARRY_DENOMINATOR || value >= CARRY_DENOMINATOR) {
            throw new IllegalArgumentException(field + " out of range (-23..23): " + value);
        }
    }

    private static void validateTaxRate(int value) {
        if (value < 0 || value > MAX_TAX_RATE) {
            throw new IllegalArgumentException("taxRate must be within 0..7: " + value);
        }
    }

    private static void validateDiseaseEligibleHours(int eligibleHours) {
        if (eligibleHours < 0 || eligibleHours >= CARRY_DENOMINATOR) {
            throw new IllegalArgumentException("diseaseEligibleHours out of range: " + eligibleHours);
        }
    }
}
