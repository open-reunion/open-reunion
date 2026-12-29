package org.openreunion.colonies;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.definitions.DefinitionKey.FactionId;
import org.openreunion.definitions.StandardCampaignKeys.Inventions;
import org.openreunion.definitions.universe.BodyDefinition;
import org.openreunion.definitions.universe.BodyRef;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.SatelliteState;
import org.openreunion.politics.Politics;
import org.openreunion.politics.Politics.Faction;
import org.openreunion.politics.Politics.Foreign;
import org.openreunion.politics.Politics.Owner;
import org.openreunion.random.SemanticRandom;
import org.openreunion.technology.TechnologyIdeas;
import org.openreunion.time.GameDate;

/**
 * Authoritative per-body reconnaissance intelligence, fractional {@code /24} remainder accumulation, per-date sample
 * retention, foreign status-zero admission, and satellite marker state.
 *
 * <p>Direct grants modify {@code infoLevel} independently without emitting reconnaissance threshold notices or
 * resetting the accumulated fractional remainder. Normal midnight passes normalise above-60 values down to 60 and step
 * negative off-home satellite markers towards zero without drawing samples.
 */
public final class ReconnaissanceState {
    public static final int CARRY_DENOMINATOR = 24;
    public static final int STANDARD_MAX_INFO = 60;
    public static final int MAX_INFO = 100;

    private static final int SAMPLE_BOUND = 5;

    private final LinkedHashMap<BodyRef, MutableBodyRecon> bodies;

    private ReconnaissanceState(LinkedHashMap<BodyRef, MutableBodyRecon> bodies) {
        this.bodies = Objects.requireNonNull(bodies, "bodies");
    }

    /** Per-date foreign admission latch for bodies held by an uncontacted foreign power ({@code relation == 0}). */
    public sealed interface ForeignAdmission permits ForeignAdmission.None, ForeignAdmission.Evaluated {
        record None() implements ForeignAdmission {}

        record Evaluated(FactionId faction, boolean admitted) implements ForeignAdmission {
            public Evaluated {
                Objects.requireNonNull(faction, "faction");
            }
        }
    }

    /** Per-date retained rate samples and foreign admission latch for one celestial body. */
    public sealed interface DateSamples permits DateSamples.Empty, DateSamples.ForDate {
        record Empty() implements DateSamples {}

        record ForDate(
                int year,
                int month,
                int day,
                int satelliteSample,
                int droidsSample,
                int colonySample,
                ForeignAdmission foreignAdmission)
                implements DateSamples {
            public ForDate {
                if (year < 0 || year > 65535 || month < 1 || month > 12 || day < 1 || day > 30) {
                    throw new IllegalArgumentException("Invalid sample date");
                }
                if (satelliteSample != 0 && (satelliteSample < 2 || satelliteSample > 6)) {
                    throw new IllegalArgumentException("satelliteSample out of range: " + satelliteSample);
                }
                if (droidsSample != 0 && (droidsSample < 3 || droidsSample > 7)) {
                    throw new IllegalArgumentException("droidsSample out of range: " + droidsSample);
                }
                if (colonySample != 0 && (colonySample < 4 || colonySample > 8)) {
                    throw new IllegalArgumentException("colonySample out of range: " + colonySample);
                }
                Objects.requireNonNull(foreignAdmission, "foreignAdmission");
            }
        }
    }

    /** Immutable snapshot of one body's reconnaissance, survey, mining readiness, and satellite state. */
    public record BodyReconRecord(
            BodyRef body,
            boolean surveyed,
            int infoLevel,
            boolean miningReady,
            int infoRemainder,
            SatelliteState satellite,
            DateSamples dateSamples) {
        public BodyReconRecord {
            Objects.requireNonNull(body, "body");
            validateInfoLevel(infoLevel);
            validateInfoRemainder(infoRemainder);
            Objects.requireNonNull(satellite, "satellite");
            Objects.requireNonNull(dateSamples, "dateSamples");
        }

        /** Returns whether an active regular or spy satellite is stationed in orbit. */
        public boolean hasActiveSatellite() {
            return satellite.isActive();
        }

        /** Returns whether the off-home satellite marker is in theft cooldown. */
        public boolean isSatelliteInTheftCooldown() {
            return satellite.isTheftCooldown();
        }
    }

    /** Reconnaissance milestone notice produced when integer Info crosses an upward visibility/discovery threshold. */
    public sealed interface ReconMilestone
            permits ReconMilestone.MiningReadiness,
                    ReconMilestone.ColonisationSuitability,
                    ReconMilestone.AlienActivity,
                    ReconMilestone.ForeignColonyFound {
        BodyRef body();

        record MiningReadiness(BodyRef body, boolean miningReady, boolean minerStationIdeaScheduled)
                implements ReconMilestone {
            public MiningReadiness {
                Objects.requireNonNull(body, "body");
            }
        }

        record ColonisationSuitability(BodyRef body, boolean suitable) implements ReconMilestone {
            public ColonisationSuitability {
                Objects.requireNonNull(body, "body");
            }
        }

        record AlienActivity(BodyRef body) implements ReconMilestone {
            public AlienActivity {
                Objects.requireNonNull(body, "body");
            }
        }

        record ForeignColonyFound(BodyRef body, FactionId faction) implements ReconMilestone {
            public ForeignColonyFound {
                Objects.requireNonNull(body, "body");
                Objects.requireNonNull(faction, "faction");
            }
        }
    }

    /** Result of visiting a single body during the hourly reconnaissance pass. */
    public record ReconVisitOutcome(
            int oldInfo,
            int newInfo,
            boolean midnightNormalised,
            boolean surfaceNewlyRevealed,
            List<ReconMilestone> milestones) {
        public ReconVisitOutcome {
            validateInfoLevel(oldInfo);
            validateInfoLevel(newInfo);
            milestones = List.copyOf(milestones);
        }

        static ReconVisitOutcome unchanged(int infoLevel, boolean midnightNormalised) {
            return new ReconVisitOutcome(infoLevel, infoLevel, midnightNormalised, false, List.of());
        }
    }

    private static final class MutableBodyRecon {
        final BodyRef body;
        boolean surveyed;
        int infoLevel;
        boolean miningReady;
        int infoRemainder;
        SatelliteState satellite;
        DateSamples dateSamples;

        MutableBodyRecon(BodyReconRecord record) {
            this.body = record.body();
            this.surveyed = record.surveyed();
            this.infoLevel = record.infoLevel();
            this.miningReady = record.miningReady();
            this.infoRemainder = record.infoRemainder();
            this.satellite = record.satellite();
            this.dateSamples = record.dateSamples();
        }

        BodyReconRecord toRecord() {
            return new BodyReconRecord(body, surveyed, infoLevel, miningReady, infoRemainder, satellite, dateSamples);
        }
    }

    /** Initialises reconnaissance state in canonical catalogue order from per-body seed records. */
    public static ReconnaissanceState initialise(
            DefinitionCatalogue catalogue, Map<BodyRef, BodyReconRecord> seedsByBody) {
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(seedsByBody, "seedsByBody");
        var ordered =
                new LinkedHashMap<BodyRef, MutableBodyRecon>(catalogue.bodies().size());
        for (BodyDefinition def : catalogue.bodies()) {
            BodyRef body = def.location();
            BodyReconRecord seed = seedsByBody.get(body);
            if (seed == null) {
                seed = new BodyReconRecord(body, false, 0, false, 0, SatelliteState.NONE, new DateSamples.Empty());
            } else if (!seed.body().equals(body)) {
                throw new IllegalArgumentException("Mismatched body seed for " + body);
            }
            ordered.put(body, new MutableBodyRecon(seed));
        }
        return new ReconnaissanceState(ordered);
    }

    /** Restores reconnaissance state requiring an exact 1:1 cover of {@code catalogue.bodies()}. */
    public static ReconnaissanceState restore(DefinitionCatalogue catalogue, List<BodyReconRecord> records) {
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(records, "records");
        var byBody = new LinkedHashMap<BodyRef, BodyReconRecord>(records.size());
        for (BodyReconRecord record : records) {
            Objects.requireNonNull(record, "record");
            if (byBody.putIfAbsent(record.body(), record) != null) {
                throw new IllegalArgumentException("Duplicate body recon record: " + record.body());
            }
        }
        var ordered =
                new LinkedHashMap<BodyRef, MutableBodyRecon>(catalogue.bodies().size());
        for (BodyDefinition def : catalogue.bodies()) {
            BodyRef body = def.location();
            BodyReconRecord record = byBody.remove(body);
            if (record == null) {
                throw new IllegalArgumentException("Missing body recon record for " + body);
            }
            ordered.put(body, new MutableBodyRecon(record));
        }
        if (!byBody.isEmpty()) {
            throw new IllegalArgumentException("Unknown bodies in recon state: " + byBody.keySet());
        }
        return new ReconnaissanceState(ordered);
    }

    /** Returns an immutable snapshot of {@code body}'s current reconnaissance state. */
    public BodyReconRecord body(BodyRef body) {
        return requireBody(body).toRecord();
    }

    /** Returns immutable snapshots of every configured body in canonical catalogue order. */
    public List<BodyReconRecord> records() {
        var out = new ArrayList<BodyReconRecord>(bodies.size());
        for (MutableBodyRecon entry : bodies.values()) {
            out.add(entry.toRecord());
        }
        return List.copyOf(out);
    }

    /** Returns current satellite states keyed by body in canonical order. */
    public Map<BodyRef, SatelliteState> satellitesByBody() {
        var out = new LinkedHashMap<BodyRef, SatelliteState>(bodies.size());
        for (MutableBodyRecon entry : bodies.values()) {
            out.put(entry.body, entry.satellite);
        }
        return Map.copyOf(out);
    }

    public void setSatellite(BodyRef body, SatelliteState satellite) {
        Objects.requireNonNull(satellite, "satellite");
        requireBody(body).satellite = satellite;
    }

    /**
     * Grants direct command Info (such as Miner Station deployment or colony purchase) capped at {@code cap} when below
     * {@code cap}, leaving values already at or above {@code cap}, fractional remainder, and milestone notices
     * untouched.
     */
    public void grantInfoCapped(BodyRef body, int delta, int cap) {
        if (delta < 0 || cap < 0 || cap > MAX_INFO) {
            throw new IllegalArgumentException("Invalid direct grant delta/cap: " + delta + "/" + cap);
        }
        MutableBodyRecon entry = requireBody(body);
        if (entry.infoLevel < cap) {
            entry.infoLevel = Math.min(cap, entry.infoLevel + delta);
        }
    }

    /**
     * Grants direct command Info without the standard 60 cap (clamped only to {@link #MAX_INFO}), leaving fractional
     * remainder and milestone notices untouched.
     */
    public void grantInfoUncapped(BodyRef body, int delta) {
        if (delta < 0) {
            throw new IllegalArgumentException("delta cannot be negative: " + delta);
        }
        MutableBodyRecon entry = requireBody(body);
        entry.infoLevel = Math.min(MAX_INFO, entry.infoLevel + delta);
    }

    /** Evaluates one hourly reconnaissance visit for {@code body}. */
    public ReconVisitOutcome visitBody(
            BodyRef body,
            GameDate currentDate,
            boolean systemOpen,
            Politics politics,
            int playerDroidsOnBody,
            boolean hasFoundedPlayerColony,
            DefinitionCatalogue catalogue,
            TechnologyIdeas technology,
            SemanticRandom random) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(currentDate, "currentDate");
        Objects.requireNonNull(politics, "politics");
        Objects.requireNonNull(catalogue, "catalogue");
        Objects.requireNonNull(technology, "technology");
        Objects.requireNonNull(random, "random");
        if (playerDroidsOnBody < 0) {
            throw new IllegalArgumentException("playerDroidsOnBody cannot be negative: " + playerDroidsOnBody);
        }

        MutableBodyRecon entry = requireBody(body);
        if (!systemOpen) {
            return ReconVisitOutcome.unchanged(entry.infoLevel, false);
        }

        // Expire any stale per-date sample window when the calendar date advances, preserving infoRemainder.
        DateSamples.ForDate forDate = asForCurrentDateOrEmpty(entry.dateSamples, currentDate);
        if (forDate == null) {
            entry.dateSamples = new DateSamples.Empty();
        }

        boolean midnight = currentDate.hour() == 0;
        boolean midnightNormalised = false;
        int initialInfoBeforeVisit = entry.infoLevel;
        if (midnight) {
            entry.satellite = entry.satellite.decayAtMidnight();
            if (entry.infoLevel > STANDARD_MAX_INFO) {
                entry.infoLevel = STANDARD_MAX_INFO;
                entry.infoRemainder = 0;
                midnightNormalised = true;
            }
        }

        Owner owner = politics.ownerOf(body).orElse(null);
        FactionId foreignFaction = owner instanceof Foreign foreign ? foreign.faction() : null;
        boolean foreignStatusZero = foreignFaction != null
                && findFactionRelation(politics, foreignFaction).isUncontacted();

        boolean foreignDenied = false;
        if (foreignStatusZero) {
            ForeignAdmission currentAdmission =
                    forDate != null ? forDate.foreignAdmission() : new ForeignAdmission.None();
            boolean admittedToday;
            if (currentAdmission instanceof ForeignAdmission.Evaluated eval
                    && eval.faction().equals(foreignFaction)) {
                admittedToday = eval.admitted();
            } else {
                admittedToday = entry.infoLevel < 31;
                forDate = ensureDateWindow(forDate, currentDate);
                forDate = withForeignAdmission(forDate, new ForeignAdmission.Evaluated(foreignFaction, admittedToday));
                entry.dateSamples = forDate;
            }
            if (!admittedToday) {
                foreignDenied = true;
            }
        } else if (forDate != null && !(forDate.foreignAdmission() instanceof ForeignAdmission.None)) {
            forDate = withForeignAdmission(forDate, new ForeignAdmission.None());
            entry.dateSamples = forDate;
        }

        if (foreignDenied || entry.infoLevel >= STANDARD_MAX_INFO) {
            return new ReconVisitOutcome(initialInfoBeforeVisit, entry.infoLevel, midnightNormalised, false, List.of());
        }

        boolean ownedByPlayer = owner instanceof Politics.Player;
        boolean satActive = entry.satellite.isActive();
        boolean droidsActive = ownedByPlayer && playerDroidsOnBody > 0;
        boolean colonyActive = ownedByPlayer && hasFoundedPlayerColony;
        if (!satActive && !droidsActive && !colonyActive) {
            return new ReconVisitOutcome(initialInfoBeforeVisit, entry.infoLevel, midnightNormalised, false, List.of());
        }

        forDate = ensureDateWindow(forDate, currentDate);
        int satSample = forDate.satelliteSample();
        int droidsSample = forDate.droidsSample();
        int colonySample = forDate.colonySample();
        if (satActive && satSample == 0) {
            satSample = 2 + random.nextWord(SAMPLE_BOUND);
        }
        if (droidsActive && droidsSample == 0) {
            droidsSample = 3 + random.nextWord(SAMPLE_BOUND);
        }
        if (colonyActive && colonySample == 0) {
            colonySample = 4 + random.nextWord(SAMPLE_BOUND);
        }
        entry.dateSamples = new DateSamples.ForDate(
                forDate.year(),
                forDate.month(),
                forDate.day(),
                satSample,
                droidsSample,
                colonySample,
                forDate.foreignAdmission());

        int winningRate;
        if (colonyActive) {
            winningRate = colonySample;
        } else if (droidsActive) {
            winningRate = droidsSample;
        } else {
            winningRate = satSample;
        }

        int oldInfo = entry.infoLevel;
        int total = entry.infoRemainder + winningRate;
        int gain = total / CARRY_DENOMINATOR;
        int nextRem = total % CARRY_DENOMINATOR;
        int newInfo = oldInfo + gain;
        if (newInfo >= STANDARD_MAX_INFO) {
            newInfo = STANDARD_MAX_INFO;
            nextRem = 0;
        }
        entry.infoLevel = newInfo;
        entry.infoRemainder = nextRem;

        if (newInfo <= oldInfo) {
            return ReconVisitOutcome.unchanged(oldInfo, midnightNormalised);
        }

        boolean surfaceRevealed = oldInfo < 6 && newInfo >= 6;
        boolean isForeign = foreignFaction != null;
        var milestones = new ArrayList<ReconMilestone>();
        if (oldInfo < 10 && newInfo >= 10 && !isForeign) {
            boolean scheduledIdea = false;
            if (entry.miningReady
                    && technology.knowledge(Inventions.MINER_STATION) == ResearchKnowledge.UNKNOWN
                    && technology.ideaHours(Inventions.MINER_STATION) == -1) {
                technology.schedule(Inventions.MINER_STATION, 20, 40, random);
                scheduledIdea = true;
            }
            milestones.add(new ReconMilestone.MiningReadiness(body, entry.miningReady, scheduledIdea));
        }
        if (oldInfo < 30 && newInfo >= 30) {
            if (!isForeign) {
                boolean colonisableSurface = catalogue
                        .surfaceProfile(catalogue.bodyByRef(body).surfaceProfile())
                        .colonisable();
                boolean suitable = entry.surveyed && colonisableSurface;
                milestones.add(new ReconMilestone.ColonisationSuitability(body, suitable));
            } else {
                milestones.add(new ReconMilestone.AlienActivity(body));
            }
        }
        if (oldInfo < 40 && newInfo >= 40 && isForeign) {
            milestones.add(new ReconMilestone.ForeignColonyFound(body, foreignFaction));
        }
        return new ReconVisitOutcome(oldInfo, newInfo, midnightNormalised, surfaceRevealed, milestones);
    }

    private MutableBodyRecon requireBody(BodyRef body) {
        Objects.requireNonNull(body, "body");
        MutableBodyRecon entry = bodies.get(body);
        if (entry == null) {
            throw new IllegalArgumentException("Unknown body in reconnaissance state: " + body);
        }
        return entry;
    }

    private static DateSamples.ForDate asForCurrentDateOrEmpty(DateSamples samples, GameDate date) {
        if (samples instanceof DateSamples.ForDate fd
                && fd.year() == date.year()
                && fd.month() == date.month()
                && fd.day() == date.day()) {
            return fd;
        }
        return null;
    }

    private static DateSamples.ForDate ensureDateWindow(DateSamples.ForDate current, GameDate date) {
        if (current != null) {
            return current;
        }
        return new DateSamples.ForDate(date.year(), date.month(), date.day(), 0, 0, 0, new ForeignAdmission.None());
    }

    private static DateSamples.ForDate withForeignAdmission(DateSamples.ForDate current, ForeignAdmission admission) {
        return new DateSamples.ForDate(
                current.year(),
                current.month(),
                current.day(),
                current.satelliteSample(),
                current.droidsSample(),
                current.colonySample(),
                admission);
    }

    private static FactionRelation findFactionRelation(Politics politics, FactionId factionId) {
        for (Faction faction : politics.factions()) {
            if (faction.id().equals(factionId)) {
                return faction.relation();
            }
        }
        return FactionRelation.UNCONTACTED;
    }

    private static void validateInfoLevel(int infoLevel) {
        if (infoLevel < 0 || infoLevel > MAX_INFO) {
            throw new IllegalArgumentException("infoLevel out of range: " + infoLevel);
        }
    }

    private static void validateInfoRemainder(int infoRemainder) {
        if (infoRemainder < 0 || infoRemainder >= CARRY_DENOMINATOR) {
            throw new IllegalArgumentException("infoRemainder out of range: " + infoRemainder);
        }
    }
}
