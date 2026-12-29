package org.openreunion.session.workflow;

import java.util.Locale;
import java.util.Map;
import org.openreunion.colonies.CivilNoticeEvent;
import org.openreunion.entity.EntityId;
import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextKey;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.spacelocal.LocalJobReturnEvent;

/** Pure read-only projector converting pending {@link HourSequence} notifications into {@link PendingNoticeView}. */
final class PendingNoticeProjector {
    private PendingNoticeProjector() {}

    static PendingNoticeView projectPendingNotice(HourSequence hourSequence) {
        return hourSequence
                .pendingNotification()
                .<PendingNoticeView>map(notification -> switch (notification) {
                    case HourSequence.IdeaReadyNotification(var id, var invention) ->
                        new PendingNoticeView.IdeaReady(CampaignState.formatNoticeId(id), invention.value());
                    case HourSequence.CourseNotification(var id, var role) ->
                        new PendingNoticeView.CourseCompleted(CampaignState.formatNoticeId(id), role);
                    case HourSequence.CivilNotification(var id, CivilNoticeEvent ev) ->
                        toCivilNoticeView(id, ev, hourSequence.formatBodyLongName(ev.body()));
                    case HourSequence.DiscoveryNotification(var id, var body, var route, var currentName) ->
                        new PendingNoticeView.DiscoveryPrompt(
                                CampaignState.formatNoticeId(id), body.taggedKey(), route, currentName);
                    case HourSequence.LocalJobNotification(var id, LocalJobReturnEvent ev) -> toLocalJobView(id, ev);
                    case HourSequence.ResearchCompletedNotification(var id, var invention) ->
                        new PendingNoticeView.ResearchCompleted(CampaignState.formatNoticeId(id), invention.value());
                    case HourSequence.ResearchAdvisoryNotification(var id, var invention, int line) ->
                        new PendingNoticeView.ResearchAdvisory(
                                CampaignState.formatNoticeId(id), invention.value(), line);
                    case HourSequence.MoonExplorationNotification(var id, var body, boolean byCarrier, var bodyName) ->
                        new PendingNoticeView.MoonExploration(
                                CampaignState.formatNoticeId(id), body.taggedKey(), byCarrier, bodyName);
                    case HourSequence.ReconNotification(var id, var milestone, var bodyName) -> {
                        LocalisedText localised = HourSequence.reconLocalised(milestone, bodyName);
                        yield new PendingNoticeView.ReconNotice(
                                CampaignState.formatNoticeId(id),
                                milestone.body().taggedKey(),
                                HourSequence.reconMessageKind(milestone),
                                localised,
                                HourSequence.reconSubject(milestone));
                    }
                    case HourSequence.SatelliteTheftNotification(var id, var detail) ->
                        new PendingNoticeView.SatelliteTheft(CampaignState.formatNoticeId(id), detail);
                    case HourSequence.FirstContactNotification(
                            var id,
                            var factionId,
                            var factionName,
                            var systemName,
                            var body,
                            var text) ->
                        new PendingNoticeView.FirstContact(
                                CampaignState.formatNoticeId(id),
                                factionId.value(),
                                factionName,
                                systemName,
                                body.taggedKey(),
                                text);
                    case HourSequence.StoryMessageLineNotification(var id, int lineNumber, var subjectId) ->
                        new PendingNoticeView.StoryMessageLine(CampaignState.formatNoticeId(id), lineNumber, subjectId);
                    case HourSequence.ColonyFoundedNotification(var id, var body, String bodyName) ->
                        new PendingNoticeView.ColonyFounded(
                                CampaignState.formatNoticeId(id), body.taggedKey(), bodyName);
                    case HourSequence.CampaignAlertNotification alert ->
                        new PendingNoticeView.CampaignAlert(
                                CampaignState.formatNoticeId(alert.id()),
                                alert.kind(),
                                alert.factionId(),
                                alert.targetId(),
                                alert.localisedText());
                })
                .orElseGet(PendingNoticeView.None::new);
    }

    static String civilNoticeKind(CivilNoticeEvent ev) {
        return switch (ev) {
            case CivilNoticeEvent.ConditionTriggered ct -> ct.condition().name();
            case CivilNoticeEvent.RadiationHit _ -> "RADIATION_HIT";
            case CivilNoticeEvent.MeteorHarmless _ -> "METEOR_HARMLESS";
            case CivilNoticeEvent.MeteorDestructive _ -> "METEOR_DESTRUCTIVE";
            case CivilNoticeEvent.ColonyRevolted _ -> "COLONY_REVOLTED";
            case CivilNoticeEvent.ColonyCollapsed _ -> "COLONY_COLLAPSED";
        };
    }

    static LocalisedText civilNoticeLocalised(CivilNoticeEvent ev, LocalisedText longBody) {
        TextKey key = switch (ev) {
            case CivilNoticeEvent.ConditionTriggered ct ->
                switch (ct.condition()) {
                    case MEDICINE -> TextKey.NOTICE_CIVIL_MEDICINE;
                    case HOSPITAL -> TextKey.NOTICE_CIVIL_HOSPITAL;
                    case STADIUM -> TextKey.NOTICE_CIVIL_STADIUM;
                    case UNIVERSITY -> TextKey.NOTICE_CIVIL_UNIVERSITY;
                    case FOOD -> TextKey.NOTICE_CIVIL_FOOD;
                    case HOUSING -> TextKey.NOTICE_CIVIL_HOUSING;
                    case LOW_MORALE -> TextKey.NOTICE_CIVIL_LOW_MORALE;
                };
            case CivilNoticeEvent.RadiationHit _ -> TextKey.NOTICE_CIVIL_RADIATION_HIT;
            case CivilNoticeEvent.MeteorHarmless _ -> TextKey.NOTICE_CIVIL_METEOR_HARMLESS;
            case CivilNoticeEvent.MeteorDestructive _ -> TextKey.NOTICE_CIVIL_METEOR_DESTRUCTIVE;
            case CivilNoticeEvent.ColonyRevolted _ -> TextKey.NOTICE_CIVIL_COLONY_REVOLTED;
            case CivilNoticeEvent.ColonyCollapsed _ -> TextKey.NOTICE_CIVIL_COLONY_COLLAPSED;
        };
        return LocalisedText.of(key, Map.of("longBody", longBody));
    }

    private static PendingNoticeView.CivilNotice toCivilNoticeView(
            EntityId id, CivilNoticeEvent ev, LocalisedText longBody) {
        String noticeId = CampaignState.formatNoticeId(id);
        String bodyId = ev.body().taggedKey();
        boolean homeLost = switch (ev) {
            case CivilNoticeEvent.ColonyRevolted cr -> cr.homeLost();
            case CivilNoticeEvent.ColonyCollapsed cc -> cc.homeLost();
            default -> false;
        };
        LocalisedText localised = civilNoticeLocalised(ev, longBody);
        return new PendingNoticeView.CivilNotice(noticeId, bodyId, civilNoticeKind(ev), localised, homeLost);
    }

    private static PendingNoticeView.LocalJobReturned toLocalJobView(EntityId id, LocalJobReturnEvent ev) {
        String noticeId = CampaignState.formatNoticeId(id);
        String kind;
        String detailCode;
        switch (ev) {
            case LocalJobReturnEvent.PirateDealSucceeded s -> {
                kind = "PIRATE_DEAL_SUCCEEDED";
                detailCode = s.dealIndex() + ":" + s.rewards().size();
            }
            case LocalJobReturnEvent.PirateDealFailed f -> {
                kind = "PIRATE_DEAL_FAILED";
                detailCode = Integer.toString(f.dealIndex());
            }
            case LocalJobReturnEvent.DealOpened d -> {
                kind = "DEAL_OPENED";
                detailCode = Integer.toString(d.dealIndex());
            }
            case LocalJobReturnEvent.SpyReportReady s -> {
                kind = "SPY_REPORT_READY";
                detailCode = s.raceIndex() + ":" + s.reportKind().name().toLowerCase(Locale.ROOT);
            }
            case LocalJobReturnEvent.EranReturned e -> {
                kind = "ERAN_RETURNED";
                detailCode = e.target().name().toLowerCase(Locale.ROOT);
            }
            case LocalJobReturnEvent.BountyReturned _ -> {
                kind = "BOUNTY_RETURNED";
                detailCode = "";
            }
        }
        LocalisedText localised =
                LocalisedText.of(TextKey.NOTICE_LOCAL_JOB_FALLBACK, Map.of("kind", kind, "detail", detailCode));
        return new PendingNoticeView.LocalJobReturned(noticeId, kind, localised);
    }
}
