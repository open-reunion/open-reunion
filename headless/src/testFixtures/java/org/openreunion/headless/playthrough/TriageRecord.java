package org.openreunion.headless.playthrough;

import java.util.Objects;
import org.openreunion.io.json.JsonBudget;
import org.openreunion.io.json.NullPolicy;
import org.openreunion.io.json.ParsedJsonObject;
import org.openreunion.io.json.StrictJson;

/**
 * Offline human-triage record stored in {@code triage.json} alongside cited evidence.
 *
 * <p>Never emitted automatically by {@link PlaythroughSuiteRunner} or {@link PlaythroughAssessmentReport}.
 */
public record TriageRecord(
        String scenarioId,
        long seed,
        TriageDisposition disposition,
        String evidence,
        String reviewer,
        String reviewedAtUtc) {
    public TriageRecord {
        Objects.requireNonNull(scenarioId, "scenarioId");
        Objects.requireNonNull(disposition, "disposition");
        Objects.requireNonNull(evidence, "evidence");
        Objects.requireNonNull(reviewer, "reviewer");
        Objects.requireNonNull(reviewedAtUtc, "reviewedAtUtc");
        if (scenarioId.isBlank()) {
            throw new IllegalArgumentException("scenarioId must not be blank");
        }
        if (evidence.isBlank()) {
            throw new IllegalArgumentException("evidence must not be blank");
        }
        if (reviewer.isBlank()) {
            throw new IllegalArgumentException("reviewer must not be blank");
        }
        if (reviewedAtUtc.isBlank()) {
            throw new IllegalArgumentException("reviewedAtUtc must not be blank");
        }
    }

    /** Serialises this offline triage record as compact canonical JSON. */
    public String toJson() {
        return StrictJson.writeCompactJson(
                new TriageDto(scenarioId, seed, disposition.name(), evidence, reviewer, reviewedAtUtc));
    }

    /** Parses an offline triage record from strict JSON. */
    public static TriageRecord fromJson(String json) {
        Objects.requireNonNull(json, "json");
        ParsedJsonObject obj = StrictJson.parseObject(json, JsonBudget.COMMAND_RESPONSE, NullPolicy.FORBID_ALL);
        return new TriageRecord(
                obj.requireString("scenarioId"),
                obj.requireLong("seed"),
                TriageDisposition.valueOf(obj.requireString("disposition")),
                obj.requireString("evidence"),
                obj.requireString("reviewer"),
                obj.requireString("reviewedAtUtc"));
    }

    private record TriageDto(
            String scenarioId, long seed, String disposition, String evidence, String reviewer, String reviewedAtUtc) {}
}
