package org.openreunion.desktop;

import org.openreunion.i18n.LocalisedText;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.ColonyEconomyView;
import org.openreunion.session.projection.KnownBodyView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.PendingNoticeView;
import org.openreunion.session.projection.SpaceLocalView;

/** Shared pure helpers for desktop input handlers, toolbar resolution, and notice/interaction inspection. */
final class DesktopInputSupport {
    private DesktopInputSupport() {}

    static boolean hasLocalisedKey(LocalisedText text, TextKey expected) {
        if (text == null || expected == null) {
            return false;
        }
        return switch (text) {
            case LocalisedText.Entry entry -> entry.key() == expected;
            case LocalisedText.Sequence sequence -> {
                for (LocalisedText item : sequence.items()) {
                    if (hasLocalisedKey(item, expected)) {
                        yield true;
                    }
                }
                yield false;
            }
            case LocalisedText.None _, LocalisedText.Plain _, LocalisedText.Plural _ -> false;
        };
    }

    static String formatOutcomeDetail(CommandOutcome outcome, TextCatalogue textCatalogue) {
        LocalisedText localised = outcome.localisedDetail();
        if (!(localised instanceof LocalisedText.None)) {
            return textCatalogue.format(localised);
        }
        return outcome.detail();
    }

    static String noticeIdOf(PendingNoticeView notice) {
        return switch (notice) {
            case PendingNoticeView.IdeaReady idea -> idea.noticeId();
            case PendingNoticeView.CourseCompleted course -> course.noticeId();
            case PendingNoticeView.LocalJobReturned job -> job.noticeId();
            case PendingNoticeView.CivilNotice civil -> civil.noticeId();
            case PendingNoticeView.DiscoveryPrompt prompt -> prompt.noticeId();
            case PendingNoticeView.ResearchCompleted research -> research.noticeId();
            case PendingNoticeView.ResearchAdvisory advisory -> advisory.noticeId();
            case PendingNoticeView.MoonExploration moon -> moon.noticeId();
            case PendingNoticeView.ReconNotice recon -> recon.noticeId();
            case PendingNoticeView.SatelliteTheft theft -> theft.noticeId();
            case PendingNoticeView.FirstContact contact -> contact.noticeId();
            case PendingNoticeView.StoryMessageLine storyMsg -> storyMsg.noticeId();
            case PendingNoticeView.ColonyFounded founded -> founded.noticeId();
            case PendingNoticeView.CampaignAlert alert -> alert.noticeId();
            case PendingNoticeView.None _ -> null;
        };
    }

    static boolean isSuspendedInteraction(ColonyEconomyView eco) {
        return !(eco.diplomacy().interaction() instanceof ActiveInteractionView.None)
                || eco.spaceLocal().pendingOffer() instanceof SpaceLocalView.PendingOfferView.Active;
    }

    static boolean isSelectedBodyOwnColony(ColonyEconomyView eco) {
        return eco.body(eco.selectedBodyId())
                .map(b -> b.ownedByPlayer() && b.founded())
                .orElse(false);
    }

    static int knownInfoLevel(CampaignView.Active active, String bodyId) {
        for (KnownBodyView kb : active.knownBodies()) {
            if (kb.bodyId().equals(bodyId)) {
                return kb.infoLevel();
            }
        }
        return active.economy()
                .body(bodyId)
                .map(b -> b.ownedByPlayer() ? 100 : 0)
                .orElse(0);
    }

    static String knownDisplayName(CampaignView.Active active, String bodyId) {
        for (KnownBodyView kb : active.knownBodies()) {
            if (kb.bodyId().equals(bodyId)) {
                return kb.displayName();
            }
        }
        return bodyId;
    }

    static KnownBodyView findKnownBody(CampaignView.Active active, String bodyId) {
        if (bodyId == null || bodyId.isBlank()) {
            return null;
        }
        for (KnownBodyView kb : active.knownBodies()) {
            if (kb.bodyId().equals(bodyId)) {
                return kb;
            }
        }
        return null;
    }

    static boolean isBodyMiningReady(CampaignView.Active active, String bodyId) {
        KnownBodyView kb = findKnownBody(active, bodyId);
        return kb != null && kb.miningReady();
    }

    static boolean isFleetScreen(NavigationScreen screen) {
        return screen == NavigationScreen.SHIP_INFO
                || screen == NavigationScreen.FLEET_CONTROL
                || screen == NavigationScreen.CARGO_MANIFEST
                || screen == NavigationScreen.GROUP_COMPOSITION
                || screen == NavigationScreen.TRADE_ROUTE_INSPECTOR;
    }
}
