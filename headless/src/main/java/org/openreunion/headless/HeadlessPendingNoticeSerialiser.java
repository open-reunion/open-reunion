package org.openreunion.headless;

import static org.openreunion.headless.HeadlessProjectionSupport.echo;

import org.openreunion.i18n.LocalisedText;
import org.openreunion.model.DiscoveryRoute;
import org.openreunion.model.StaffRole;
import org.openreunion.session.projection.PendingNoticeView;

/** Serialises {@link PendingNoticeView} variants into headless JSONL DTOs preserving exact field ordering. */
final class HeadlessPendingNoticeSerialiser {
    private HeadlessPendingNoticeSerialiser() {}

    static PendingNoticeDto toPendingNoticeDto(PendingNoticeView notice) {
        return switch (notice) {
            case PendingNoticeView.None() -> null;
            case PendingNoticeView.IdeaReady(String noticeId, String inventionId) ->
                new PendingNoticeDto(
                        "IDEA_READY",
                        noticeId,
                        inventionId,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null);
            case PendingNoticeView.CourseCompleted(String noticeId, StaffRole role) ->
                new PendingNoticeDto(
                        "COURSE_COMPLETED",
                        noticeId,
                        null,
                        role.name(),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null);
            case PendingNoticeView.CivilNotice(
                    String noticeId,
                    String bodyId,
                    String kind,
                    LocalisedText detail,
                    boolean homeLost) ->
                new PendingNoticeDto(
                        "CIVIL_NOTICE",
                        noticeId,
                        null,
                        null,
                        bodyId,
                        echo(detail),
                        kind,
                        null,
                        homeLost,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null);
            case PendingNoticeView.DiscoveryPrompt(
                    String noticeId,
                    String bodyId,
                    DiscoveryRoute route,
                    String currentName) ->
                new PendingNoticeDto(
                        "DISCOVERY_PROMPT",
                        noticeId,
                        null,
                        null,
                        bodyId,
                        null,
                        HeadlessWireSchema.wireKey(route),
                        currentName,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null);
            case PendingNoticeView.LocalJobReturned(String noticeId, String kind, LocalisedText detail) ->
                new PendingNoticeDto(
                        "LOCAL_JOB_RETURNED",
                        noticeId,
                        null,
                        null,
                        null,
                        echo(detail),
                        kind,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null);
            case PendingNoticeView.ResearchCompleted(String noticeId, String inventionId) ->
                new PendingNoticeDto(
                        "RESEARCH_COMPLETED",
                        noticeId,
                        inventionId,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null);
            case PendingNoticeView.ResearchAdvisory(String noticeId, String inventionId, int messageLine) ->
                new PendingNoticeDto(
                        "RESEARCH_ADVISORY",
                        noticeId,
                        inventionId,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        messageLine,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null);
            case PendingNoticeView.MoonExploration(
                    String noticeId,
                    String bodyId,
                    boolean byCarrier,
                    String bodyName) ->
                new PendingNoticeDto(
                        "MOON_EXPLORATION",
                        noticeId,
                        null,
                        null,
                        bodyId,
                        null,
                        null,
                        null,
                        null,
                        null,
                        byCarrier,
                        bodyName,
                        null,
                        null,
                        null,
                        null);
            case PendingNoticeView.ReconNotice(
                    String noticeId,
                    String bodyId,
                    String kind,
                    LocalisedText detail,
                    String factionId) ->
                new PendingNoticeDto(
                        "RECON_" + kind,
                        noticeId,
                        null,
                        factionId.isEmpty() ? null : factionId,
                        bodyId,
                        echo(detail),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null);
            case PendingNoticeView.SatelliteTheft(String noticeId, LocalisedText detail) ->
                new PendingNoticeDto(
                        "SATELLITE_THEFT",
                        noticeId,
                        null,
                        null,
                        null,
                        echo(detail),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null);
            case PendingNoticeView.FirstContact(
                    String noticeId,
                    String factionId,
                    LocalisedText factionName,
                    String systemName,
                    String bodyId,
                    LocalisedText text) ->
                new PendingNoticeDto(
                        "FIRST_CONTACT",
                        noticeId,
                        null,
                        null,
                        bodyId,
                        echo(text),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        factionId,
                        echo(factionName),
                        systemName,
                        null);
            case PendingNoticeView.StoryMessageLine(String noticeId, int lineNumber, String subjectId) ->
                new PendingNoticeDto(
                        "STORY_MESSAGE_LINE",
                        noticeId,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        lineNumber,
                        null,
                        null,
                        null,
                        null,
                        null,
                        subjectId.isEmpty() ? null : subjectId);
            case PendingNoticeView.ColonyFounded(String noticeId, String bodyId, String bodyName) ->
                new PendingNoticeDto(
                        "COLONY_FOUNDED",
                        noticeId,
                        null,
                        null,
                        bodyId,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        bodyName,
                        null,
                        null,
                        null,
                        null);
            case PendingNoticeView.CampaignAlert(
                    String noticeId,
                    String kind,
                    String factionId,
                    String targetId,
                    LocalisedText text) ->
                new PendingNoticeDto(
                        "CAMPAIGN_ALERT_" + kind,
                        noticeId,
                        null,
                        null,
                        targetId.isEmpty() ? null : targetId,
                        echo(text),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        factionId.isEmpty() ? null : factionId,
                        null,
                        null,
                        null);
        };
    }

    record PendingNoticeDto(
            String kind,
            String noticeId,
            String inventionId,
            String role,
            String bodyId,
            String detail,
            String route,
            String currentName,
            Boolean homeLost,
            Integer messageLine,
            Boolean byCarrier,
            String bodyName,
            String factionId,
            String factionName,
            String systemName,
            String subjectId) {}
}
