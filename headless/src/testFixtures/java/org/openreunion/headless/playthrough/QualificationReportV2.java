package org.openreunion.headless.playthrough;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.openreunion.collections.UnmodifiableEnumMap;
import org.openreunion.headless.playthrough.CampaignDiagnosticCollector.DiagnosticSnapshot;
import org.openreunion.headless.playthrough.CampaignDiagnosticCollector.FacilityStatus;
import org.openreunion.headless.playthrough.CampaignDiagnosticCollector.FleetSlotSummary;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.ParsedJsonObject;
import org.openreunion.io.json.StrictJson;
import org.openreunion.model.UnitClass;
import org.openreunion.session.projection.CampaignResources;

/**
 * Structured Qualification Report Schema v2 ({@value #SCHEMA_VERSION}) recording full provenance, non-pooled
 * per-profile unconditional held-out confidence bounds, explicitly labelled survival-conditioned stage exposure, and
 * prose-free per-scenario diagnostics.
 *
 * <p>Never emits offline {@link TriageDisposition} values or absolute host filesystem paths.
 */
public final class QualificationReportV2 {
    public static final int SCHEMA_VERSION = 2;
    public static final String HARNESS_VERSION = "qualification-harness-v2";
    public static final int SAVE_FORMAT_REVISION = 1;
    public static final String SURVIVAL_CONDITIONED_LABEL =
            "Conditioned on policy survival; not an unconditional defect-rate bound";
    public static final String LEGACY_SYNTHETIC_DISCLAIMER =
            "Legacy syntheticServiceBaseline omits 292,500 cr starting facilities (including Hour-0 Observatory and "
                    + "University) and .MAP obstacle clustering; results are not real-media representative.";
    public static final JsonBudget REPORT_JSON_BUDGET = new JsonBudget(32 * 1024 * 1024, 16, 2_000_000, 16_384, 4_096);

    private final int qualificationReportSchemaVersion;
    private final Provenance provenance;
    private final ExecutionSummary execution;
    private final List<ProfileSummary> profileSummaries;
    private final List<ScenarioEntry> scenarios;

    private QualificationReportV2(
            int qualificationReportSchemaVersion,
            Provenance provenance,
            ExecutionSummary execution,
            List<ProfileSummary> profileSummaries,
            List<ScenarioEntry> scenarios) {
        this.qualificationReportSchemaVersion = qualificationReportSchemaVersion;
        this.provenance = Objects.requireNonNull(provenance, "provenance");
        this.execution = Objects.requireNonNull(execution, "execution");
        this.profileSummaries = List.copyOf(profileSummaries);
        this.scenarios = List.copyOf(scenarios);
    }

    /** Complete reproducibility and media provenance block for a Schema v2 cohort run. */
    public record Provenance(
            String gitSha,
            String gitTreeHash,
            boolean gitDirty,
            String javaVersion,
            String osName,
            String osArch,
            String buildVersion,
            int saveFormatRevision,
            String harnessVersion,
            String policyId,
            String policySourceSha256,
            String manifestSha256,
            String samplingProtocol,
            String catalogueFingerprint,
            String mediaMode,
            String mediaDisclaimer,
            String admittedMediaDigest) {
        public Provenance {
            Objects.requireNonNull(gitSha, "gitSha");
            Objects.requireNonNull(gitTreeHash, "gitTreeHash");
            Objects.requireNonNull(javaVersion, "javaVersion");
            Objects.requireNonNull(osName, "osName");
            Objects.requireNonNull(osArch, "osArch");
            Objects.requireNonNull(buildVersion, "buildVersion");
            Objects.requireNonNull(harnessVersion, "harnessVersion");
            Objects.requireNonNull(policyId, "policyId");
            Objects.requireNonNull(policySourceSha256, "policySourceSha256");
            Objects.requireNonNull(manifestSha256, "manifestSha256");
            Objects.requireNonNull(samplingProtocol, "samplingProtocol");
            Objects.requireNonNull(catalogueFingerprint, "catalogueFingerprint");
            Objects.requireNonNull(mediaMode, "mediaMode");
            Objects.requireNonNull(mediaDisclaimer, "mediaDisclaimer");
            Objects.requireNonNull(admittedMediaDigest, "admittedMediaDigest");
        }
    }

    /** Aggregate suite execution metrics using strictly relativised report paths. */
    public record ExecutionSummary(
            String concurrencySetting,
            int effectiveWorkerCount,
            long wallClockMillis,
            long summedScenarioMillis,
            long parallelSpeedupHundredths,
            String reportRelativeDir,
            String manifestRelativePath) {
        public ExecutionSummary {
            Objects.requireNonNull(concurrencySetting, "concurrencySetting");
            Objects.requireNonNull(reportRelativeDir, "reportRelativeDir");
            Objects.requireNonNull(manifestRelativePath, "manifestRelativePath");
        }

        /** Returns the speedup ratio as a {@code double}. */
        public double parallelSpeedupRatio() {
            return parallelSpeedupHundredths / 100.0;
        }
    }

    /** Survival-conditioned late-game exposure counts explicitly labelled as non-UCB metrics. */
    public record SurvivalConditionedStageExposure(
            String label, long reachedGrade3Plus, long reachedGrade4Plus, long reachedGrade5Plus, long reachedVictory) {
        public SurvivalConditionedStageExposure {
            Objects.requireNonNull(label, "label");
        }
    }

    /** Non-pooled per-profile qualification summary and unconditional fixed held-out 95% UCB. */
    public record ProfileSummary(
            String profile,
            long requested,
            long executed,
            long heldOutCount,
            Map<ExecutionOutcome, Long> outcomeCounts,
            Map<RunAdjudication, Long> adjudicationCounts,
            String unconditionalHeldOutUcb95,
            SurvivalConditionedStageExposure survivalConditionedStageExposure,
            SurvivalConditionedStageExposure heldOutStageExposure) {
        public ProfileSummary {
            Objects.requireNonNull(profile, "profile");
            outcomeCounts = UnmodifiableEnumMap.copyOf(ExecutionOutcome.class, outcomeCounts);
            adjudicationCounts = UnmodifiableEnumMap.copyOf(RunAdjudication.class, adjudicationCounts);
            Objects.requireNonNull(survivalConditionedStageExposure, "survivalConditionedStageExposure");
            Objects.requireNonNull(heldOutStageExposure, "heldOutStageExposure");
        }

        /** Parses {@link #unconditionalHeldOutUcb95()} as a {@code Double}, or {@code null} if absent. */
        public Double unconditionalHeldOutUcb95Value() {
            return unconditionalHeldOutUcb95 != null ? Double.parseDouble(unconditionalHeldOutUcb95) : null;
        }
    }

    /** Structured diagnostic snapshot embedded inside Schema v2 scenario entries without prose parsing. */
    public record DiagnosticSnapshotDto(
            int elapsedHours,
            int storyGrade,
            long credits,
            int homePopulation,
            String homeMorale,
            long homeDetoxin,
            long homeEnergon,
            long homeKremir,
            long homeLepitium,
            long homeRaenium,
            long homeTexon,
            long apolloRaenium,
            boolean observatoryPresent,
            boolean observatoryFinished,
            boolean observatoryPowered,
            boolean universityPresent,
            boolean universityFinished,
            boolean universityPowered,
            List<FleetSlotSummary> vanguardShips,
            List<FleetSlotSummary> strikeShips,
            List<FleetSlotSummary> strikeGroundUnits,
            Map<String, Integer> homeGroundUnits,
            boolean mergedFromPriorBattle,
            int priorBattleHour,
            String priorBattleBodyId) {
        public DiagnosticSnapshotDto {
            Objects.requireNonNull(homeMorale, "homeMorale");
            vanguardShips = List.copyOf(vanguardShips);
            strikeShips = List.copyOf(strikeShips);
            strikeGroundUnits = List.copyOf(strikeGroundUnits);
            homeGroundUnits = Map.copyOf(homeGroundUnits);
            Objects.requireNonNull(priorBattleBodyId, "priorBattleBodyId");
        }

        /** Converts a {@link DiagnosticSnapshot} to its Schema v2 DTO representation. */
        public static DiagnosticSnapshotDto fromSnapshot(DiagnosticSnapshot snap) {
            Objects.requireNonNull(snap, "snap");
            var ground = new TreeMap<String, Integer>();
            for (Map.Entry<UnitClass, Integer> entry : snap.homeGroundUnits().entrySet()) {
                ground.put(entry.getKey().name(), entry.getValue());
            }
            CampaignResources home = snap.homeOres();
            FacilityStatus obs = snap.observatory();
            FacilityStatus uni = snap.university();
            return new DiagnosticSnapshotDto(
                    snap.elapsedHours(),
                    snap.storyGrade(),
                    snap.credits(),
                    snap.homePopulation(),
                    String.format(Locale.ROOT, "%.4f", snap.homeMorale()),
                    home.detoxin(),
                    home.energon(),
                    home.kremir(),
                    home.lepitium(),
                    home.raenium(),
                    home.texon(),
                    snap.apolloOres().raenium(),
                    obs.present(),
                    obs.finished(),
                    obs.powered(),
                    uni.present(),
                    uni.finished(),
                    uni.powered(),
                    snap.vanguardShips(),
                    snap.strikeShips(),
                    snap.strikeGroundUnits(),
                    ground,
                    snap.mergedFromPriorBattle(),
                    snap.priorBattleHour(),
                    snap.priorBattleBodyId());
        }
    }

    /** Structured per-scenario Schema v2 entry containing zero offline triage attribution. */
    public record ScenarioEntry(
            String scenarioId,
            String profile,
            String cohortRole,
            int entryIndex,
            long seed,
            String seedHex,
            ExecutionOutcome outcome,
            RunAdjudication adjudication,
            long commandsExecuted,
            long elapsedMillis,
            int elapsedHours,
            int highestStoryGrade,
            String highestMilestone,
            String terminalOutcome,
            long invariantsChecked,
            List<String> invariantsVerified,
            List<SessionInvariantObserver.InvariantViolation> invariantViolations,
            int loadSaveRoundTripsVerified,
            long unexpectedRejectionCount,
            String rngStateHex,
            long rngDraws,
            DiagnosticSnapshotDto diagnostics,
            List<String> milestoneAndBattleEvents,
            List<String> trailingCommands) {
        public ScenarioEntry {
            Objects.requireNonNull(scenarioId, "scenarioId");
            Objects.requireNonNull(profile, "profile");
            Objects.requireNonNull(cohortRole, "cohortRole");
            Objects.requireNonNull(seedHex, "seedHex");
            Objects.requireNonNull(outcome, "outcome");
            Objects.requireNonNull(adjudication, "adjudication");
            PlaythroughScenarioResult.validatePair(outcome, adjudication);
            Objects.requireNonNull(highestMilestone, "highestMilestone");
            Objects.requireNonNull(terminalOutcome, "terminalOutcome");
            invariantsVerified = List.copyOf(invariantsVerified);
            invariantViolations = List.copyOf(invariantViolations);
            Objects.requireNonNull(rngStateHex, "rngStateHex");
            milestoneAndBattleEvents = List.copyOf(milestoneAndBattleEvents);
            trailingCommands = List.copyOf(trailingCommands);
            if (trailingCommands.size() > 64) {
                throw new IllegalArgumentException(
                        "trailingCommands must contain <= 64 entries, got " + trailingCommands.size());
            }
        }
    }

    /** Builds a Schema v2 report computing separate non-pooled per-profile summaries and unconditional UCB95s. */
    public static QualificationReportV2 build(
            Provenance provenance, ExecutionSummary execution, List<ScenarioEntry> scenarios) {
        Objects.requireNonNull(provenance, "provenance");
        Objects.requireNonNull(execution, "execution");
        Objects.requireNonNull(scenarios, "scenarios");
        List<ScenarioEntry> ordered = scenarios.stream()
                .sorted((a, b) -> a.scenarioId().compareTo(b.scenarioId()))
                .toList();
        var byProfile = new LinkedHashMap<String, List<ScenarioEntry>>();
        for (ScenarioEntry entry : ordered) {
            byProfile.computeIfAbsent(entry.profile(), _ -> new ArrayList<>()).add(entry);
        }
        List<ProfileSummary> summaries = new ArrayList<>(byProfile.size());
        for (Map.Entry<String, List<ScenarioEntry>> group : byProfile.entrySet()) {
            summaries.add(summariseProfile(group.getKey(), group.getValue()));
        }
        return new QualificationReportV2(SCHEMA_VERSION, provenance, execution, summaries, ordered);
    }

    /** Maps internal {@link PlaythroughMediaMode} to the Schema v2 provenance token. */
    public static String schemaMediaMode(PlaythroughMediaMode mode) {
        Objects.requireNonNull(mode, "mode");
        return switch (mode) {
            case ENGLISH_CD -> "ENGLISH_CD";
            case FLOPPY -> "ENGLISH_FLOPPY";
            case PROCEDURAL_SYNTHETIC -> "PROCEDURAL_SYNTHETIC";
            case SYNTHETIC -> "LEGACY_SYNTHETIC";
            case DUAL_EDITION -> "DUAL_EDITION";
        };
    }

    /** Returns the explicit media disclaimer for {@code mode}. */
    public static String mediaDisclaimerFor(PlaythroughMediaMode mode) {
        Objects.requireNonNull(mode, "mode");
        return mode == PlaythroughMediaMode.SYNTHETIC ? LEGACY_SYNTHETIC_DISCLAIMER : "";
    }

    private static ProfileSummary summariseProfile(String profile, List<ScenarioEntry> entries) {
        var outcomes = new EnumMap<ExecutionOutcome, Long>(ExecutionOutcome.class);
        var adjudications = new EnumMap<RunAdjudication, Long>(RunAdjudication.class);
        for (ExecutionOutcome o : ExecutionOutcome.values()) {
            outcomes.put(o, 0L);
        }
        for (RunAdjudication a : RunAdjudication.values()) {
            adjudications.put(a, 0L);
        }
        long executed = 0L;
        long heldOutCount = 0L;
        long heldOutFailures = 0L;
        long grade3Plus = 0L;
        long grade4Plus = 0L;
        long grade5Plus = 0L;
        long victories = 0L;
        long heldOutGrade3Plus = 0L;
        long heldOutGrade4Plus = 0L;
        long heldOutGrade5Plus = 0L;
        long heldOutVictories = 0L;
        for (ScenarioEntry entry : entries) {
            outcomes.merge(entry.outcome(), 1L, Long::sum);
            adjudications.merge(entry.adjudication(), 1L, Long::sum);
            if (entry.outcome() != ExecutionOutcome.SKIPPED) {
                executed++;
            }
            boolean isVerifiedVictory = entry.adjudication() == RunAdjudication.VERIFIED_VICTORY;
            if (entry.highestStoryGrade() >= 3) {
                grade3Plus++;
            }
            if (entry.highestStoryGrade() >= 4) {
                grade4Plus++;
            }
            if (entry.highestStoryGrade() >= 5) {
                grade5Plus++;
            }
            if (isVerifiedVictory) {
                victories++;
            }
            if ("HELDOUT".equals(entry.cohortRole())) {
                heldOutCount++;
                if (entry.highestStoryGrade() >= 3) {
                    heldOutGrade3Plus++;
                }
                if (entry.highestStoryGrade() >= 4) {
                    heldOutGrade4Plus++;
                }
                if (entry.highestStoryGrade() >= 5) {
                    heldOutGrade5Plus++;
                }
                if (isVerifiedVictory) {
                    heldOutVictories++;
                }
                if (entry.adjudication() == RunAdjudication.ENGINE_DEFECT
                        || entry.adjudication() == RunAdjudication.INFRASTRUCTURE_BLOCKED
                        || entry.adjudication() == RunAdjudication.UNADJUDICATED_ANOMALY) {
                    heldOutFailures++;
                }
            }
        }
        // Unconditional 95% one-sided binomial UCB applies strictly to fixed held-out n with zero defects/anomalies.
        String ucb95 = heldOutCount > 0L && heldOutFailures == 0L
                ? String.format(Locale.ROOT, "%.6f", 1.0 - Math.pow(0.05, 1.0 / heldOutCount))
                : null;
        return new ProfileSummary(
                profile,
                entries.size(),
                executed,
                heldOutCount,
                UnmodifiableEnumMap.copyOf(ExecutionOutcome.class, outcomes),
                UnmodifiableEnumMap.copyOf(RunAdjudication.class, adjudications),
                ucb95,
                new SurvivalConditionedStageExposure(
                        SURVIVAL_CONDITIONED_LABEL, grade3Plus, grade4Plus, grade5Plus, victories),
                new SurvivalConditionedStageExposure(
                        SURVIVAL_CONDITIONED_LABEL,
                        heldOutGrade3Plus,
                        heldOutGrade4Plus,
                        heldOutGrade5Plus,
                        heldOutVictories));
    }

    public int qualificationReportSchemaVersion() {
        return qualificationReportSchemaVersion;
    }

    public Provenance provenance() {
        return provenance;
    }

    public ExecutionSummary execution() {
        return execution;
    }

    public List<ProfileSummary> profileSummaries() {
        return profileSummaries;
    }

    public List<ScenarioEntry> scenarios() {
        return scenarios;
    }

    /** Encodes this Schema v2 report as compact canonical JSON via {@link StrictJson}. */
    public String toJson() {
        List<ProfileSummaryDto> profileDtos = profileSummaries.stream()
                .map(p -> {
                    var outcomeMap = new LinkedHashMap<String, Long>();
                    p.outcomeCounts().forEach((k, v) -> outcomeMap.put(k.name(), v));
                    var adjMap = new LinkedHashMap<String, Long>();
                    p.adjudicationCounts().forEach((k, v) -> adjMap.put(k.name(), v));
                    return new ProfileSummaryDto(
                            p.profile(),
                            p.requested(),
                            p.executed(),
                            p.heldOutCount(),
                            outcomeMap,
                            adjMap,
                            p.unconditionalHeldOutUcb95(),
                            p.survivalConditionedStageExposure(),
                            p.heldOutStageExposure());
                })
                .toList();
        var dto = new ReportV2Dto(qualificationReportSchemaVersion, provenance, execution, profileDtos, scenarios);
        return StrictJson.writeCompactJson(dto);
    }

    /** Renders a concise Markdown summary suitable for human review and CI artefacts. */
    public String toMarkdown() {
        var sb = new StringBuilder();
        sb.append("## Gate C Qualification Report (Schema v")
                .append(qualificationReportSchemaVersion)
                .append(")\n\n");
        sb.append("- Git: `")
                .append(provenance.gitSha())
                .append("` (tree=`")
                .append(provenance.gitTreeHash())
                .append("`, dirty=")
                .append(provenance.gitDirty())
                .append(")\n");
        sb.append("- Runtime: JDK `")
                .append(provenance.javaVersion())
                .append("`, ")
                .append(provenance.osName())
                .append('/')
                .append(provenance.osArch())
                .append(", build=`")
                .append(provenance.buildVersion())
                .append("`, saveFormatRevision=")
                .append(provenance.saveFormatRevision())
                .append(", harness=`")
                .append(provenance.harnessVersion())
                .append("`\n");
        sb.append("- Policy: `")
                .append(provenance.policyId())
                .append("` (`policySourceSha256=")
                .append(provenance.policySourceSha256())
                .append("`)\n");
        sb.append("- Manifest: `")
                .append(execution.manifestRelativePath())
                .append("` (`manifestSha256=")
                .append(provenance.manifestSha256())
                .append("`, protocol=`")
                .append(provenance.samplingProtocol())
                .append("`)\n");
        sb.append("- Catalogue fingerprint: `")
                .append(provenance.catalogueFingerprint())
                .append("`\n");
        sb.append("- Media mode: `")
                .append(provenance.mediaMode())
                .append("` (`admittedMediaDigest=")
                .append(provenance.admittedMediaDigest())
                .append("`)\n");
        if (!provenance.mediaDisclaimer().isEmpty()) {
            sb.append("- **Media disclaimer:** ")
                    .append(provenance.mediaDisclaimer())
                    .append('\n');
        }
        sb.append("- Execution: `")
                .append(execution.concurrencySetting())
                .append("` (workers=")
                .append(execution.effectiveWorkerCount())
                .append("), wall=")
                .append(execution.wallClockMillis())
                .append("ms, summed=")
                .append(execution.summedScenarioMillis())
                .append("ms, speedup=")
                .append(String.format(Locale.ROOT, "%.2fx", execution.parallelSpeedupRatio()))
                .append("\n\n");
        sb.append(
                "| Profile | Requested | Executed | Held-Out n | Verified Victory | Clean Defeat | Engine Defect | Anomaly | Infra Blocked | Unconditional Held-Out UCB95 | Held-Out G3+ | Held-Out G4+ | Held-Out G5+ | Held-Out Verified Victory | All G5+ | All Verified Victory |\n");
        sb.append(
                "| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |\n");
        for (ProfileSummary p : profileSummaries) {
            Double ucbVal = p.unconditionalHeldOutUcb95Value();
            String ucb = ucbVal != null ? String.format(Locale.ROOT, "%.2f%%", ucbVal * 100.0) : "n/a";
            var exp = p.survivalConditionedStageExposure();
            var held = p.heldOutStageExposure();
            sb.append(String.format(
                    Locale.ROOT,
                    "| %s | %d | %d | %d | %d | %d | %d | %d | %d | %s | %d | %d | %d | %d | %d | %d |\n",
                    p.profile(),
                    p.requested(),
                    p.executed(),
                    p.heldOutCount(),
                    p.adjudicationCounts().getOrDefault(RunAdjudication.VERIFIED_VICTORY, 0L),
                    p.adjudicationCounts().getOrDefault(RunAdjudication.INVARIANT_CLEAN_DEFEAT, 0L),
                    p.adjudicationCounts().getOrDefault(RunAdjudication.ENGINE_DEFECT, 0L),
                    p.adjudicationCounts().getOrDefault(RunAdjudication.UNADJUDICATED_ANOMALY, 0L),
                    p.adjudicationCounts().getOrDefault(RunAdjudication.INFRASTRUCTURE_BLOCKED, 0L),
                    ucb,
                    held.reachedGrade3Plus(),
                    held.reachedGrade4Plus(),
                    held.reachedGrade5Plus(),
                    held.reachedVictory(),
                    exp.reachedGrade5Plus(),
                    exp.reachedVictory()));
        }
        sb.append("\n> Stage exposure note: ")
                .append(SURVIVAL_CONDITIONED_LABEL)
                .append(".\n");
        sb.append("> Paired `CLASSIC` and `ENHANCED` profiles share seeds and are never pooled into one UCB95.\n");
        return sb.toString();
    }

    /** Writes {@code <baseName>.json} and {@code <baseName>.md} into {@code reportDir}. */
    public void writeTo(Path reportDir, String baseName) {
        Objects.requireNonNull(reportDir, "reportDir");
        Objects.requireNonNull(baseName, "baseName");
        try {
            Files.createDirectories(reportDir);
            Files.writeString(reportDir.resolve(baseName + ".json"), toJson(), StandardCharsets.UTF_8);
            Files.writeString(reportDir.resolve(baseName + ".md"), toMarkdown(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed writing Schema v2 report to " + reportDir, ex);
        }
    }

    /** Parses a Schema v2 report from strict JSON without prose parsing. */
    public static QualificationReportV2 fromJson(String json) {
        Objects.requireNonNull(json, "json");
        ParsedJsonObject obj = StrictJson.parseObject(json, REPORT_JSON_BUDGET, NullPolicy.FORBID_ALL);
        ReportV2Dto dto = obj.bind(ReportV2Dto.class);
        if (dto.qualificationReportSchemaVersion() != SCHEMA_VERSION) {
            throw new IllegalArgumentException("Expected qualificationReportSchemaVersion=" + SCHEMA_VERSION + ", got "
                    + dto.qualificationReportSchemaVersion());
        }
        List<ProfileSummary> profiles = new ArrayList<>();
        for (ProfileSummaryDto po : dto.profileSummaries()) {
            var outcomes = new EnumMap<ExecutionOutcome, Long>(ExecutionOutcome.class);
            for (ExecutionOutcome o : ExecutionOutcome.values()) {
                outcomes.put(o, po.outcomeCounts().getOrDefault(o.name(), 0L));
            }
            var adjs = new EnumMap<RunAdjudication, Long>(RunAdjudication.class);
            for (RunAdjudication a : RunAdjudication.values()) {
                adjs.put(a, po.adjudicationCounts().getOrDefault(a.name(), 0L));
            }
            profiles.add(new ProfileSummary(
                    po.profile(),
                    po.requested(),
                    po.executed(),
                    po.heldOutCount(),
                    outcomes,
                    adjs,
                    po.unconditionalHeldOutUcb95(),
                    po.survivalConditionedStageExposure(),
                    po.heldOutStageExposure()));
        }
        return new QualificationReportV2(
                dto.qualificationReportSchemaVersion(), dto.provenance(), dto.execution(), profiles, dto.scenarios());
    }

    private record ProfileSummaryDto(
            String profile,
            long requested,
            long executed,
            long heldOutCount,
            Map<String, Long> outcomeCounts,
            Map<String, Long> adjudicationCounts,
            String unconditionalHeldOutUcb95,
            SurvivalConditionedStageExposure survivalConditionedStageExposure,
            SurvivalConditionedStageExposure heldOutStageExposure) {}

    private record ReportV2Dto(
            int qualificationReportSchemaVersion,
            Provenance provenance,
            ExecutionSummary execution,
            List<ProfileSummaryDto> profileSummaries,
            List<ScenarioEntry> scenarios) {}
}
