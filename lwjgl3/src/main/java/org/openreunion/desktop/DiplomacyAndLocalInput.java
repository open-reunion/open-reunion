package org.openreunion.desktop;

import java.util.List;
import java.util.Optional;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.DialogueTextAsset;
import org.openreunion.model.LocalActor;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.session.projection.SpaceLocalView;

/** Input handling and wrapped dialogue row resolution for Space Local Bar and Alien Talk screens. */
final class DiplomacyAndLocalInput {
    private DiplomacyAndLocalInput() {}

    static boolean handleSpaceLocalHotspot(
            DesktopScreenHost host, CampaignView.Active active, DesktopUiState ui, int hotspotId, int sx, int sy) {
        var local = active.economy().spaceLocal();
        if (local.pendingOffer() instanceof SpaceLocalView.PendingOfferView.Active offer) {
            if (offer.replied()) {
                if (ui.isTypewriterTyping()) {
                    ui.completeTypewriter();
                    return true;
                }
                ui.resetTypewriter();
                host.dispatchFromUi(new GameCommand.AcknowledgeLocalReply());
                return true;
            }
            int row = barHoverRowAt(host, sx, sy, host.session().gateway().readProjection());
            if (row > 0) {
                ui.setBarHoverRow(row);
                ui.setActiveHold(DesktopUiState.ActiveHold.BAR_MENU_DRAG);
            }
            return false;
        }
        if (hotspotId >= 1 && hotspotId <= 10 && hotspotId != 8) {
            host.audioController().stopAmbientSfx();
            host.audioController().playSfx(host.session().admittedMediaSet().orElse(null), "talk");
            LocalActor actor = LocalActor.fromIndex(hotspotId);
            ui.resetTypewriter();
            host.dispatchFromUi(new GameCommand.OpenLocalActor(actor));
            return true;
        }
        return false;
    }

    static boolean handleAlienTalkHotspot(
            DesktopScreenHost host, CampaignView.Active active, DesktopUiState ui, int sx, int sy) {
        if (!(active.economy().diplomacy().interaction() instanceof ActiveInteractionView.AlienTalk talk)) {
            return false;
        }
        if (talk.locked()) {
            if (ui.isTypewriterTyping()) {
                ui.completeTypewriter();
                return true;
            }
            ui.resetTypewriter();
            host.dispatchFromUi(new GameCommand.AcknowledgeAlienTalkReply());
            return true;
        }
        int row = alienTalkHoverRowAt(host, sx, sy, host.session().gateway().readProjection());
        if (row > 0) {
            ui.setAlienTalkHoverRow(row);
            ui.setActiveHold(DesktopUiState.ActiveHold.ALIEN_TALK_MENU_DRAG);
        }
        return false;
    }

    static int wrappedBarQuestionIdAtRow(DesktopScreenHost host, SessionProjection projection, int visualRow1Based) {
        if (visualRow1Based < 1) {
            return -1;
        }
        if (!(projection.campaign() instanceof CampaignView.Active active)
                || !(active.economy().spaceLocal().pendingOffer()
                        instanceof SpaceLocalView.PendingOfferView.Active offer)
                || offer.replied()) {
            return -1;
        }
        List<Integer> questions = offer.questions();
        List<DesktopDialogueTextCatalogue.WrappedOptionRow> wrapped = wrappedBarRowsOrNull(host, offer);
        if (wrapped != null) {
            if (visualRow1Based <= wrapped.size()) {
                int optIdx = wrapped.get(visualRow1Based - 1).optionIndex();
                if (optIdx >= 1 && optIdx <= questions.size()) {
                    return questions.get(optIdx - 1);
                }
            }
            return -1;
        }
        if (visualRow1Based <= Math.min(7, questions.size())) {
            return questions.get(visualRow1Based - 1);
        }
        return -1;
    }

    static int barHoverRowAt(DesktopScreenHost host, int sx, int sy, SessionProjection projection) {
        if (sx < 6 || sx > 216 || sy < 134) {
            return 0;
        }
        if (!(projection.campaign() instanceof CampaignView.Active active)) {
            return 0;
        }
        if (!(active.economy().spaceLocal().pendingOffer() instanceof SpaceLocalView.PendingOfferView.Active offer)
                || offer.replied()) {
            return 0;
        }
        List<DesktopDialogueTextCatalogue.WrappedOptionRow> wrapped = wrappedBarRowsOrNull(host, offer);
        int maxVisualRows =
                wrapped != null ? wrapped.size() : Math.min(7, offer.questions().size());
        int row = (sy - 125) / 9;
        return (row >= 1 && row <= maxVisualRows) ? row : 0;
    }

    static int spaceLocalVisualRowCount(DesktopScreenHost host, SpaceLocalView.PendingOfferView.Active offer) {
        List<DesktopDialogueTextCatalogue.WrappedOptionRow> wrapped = wrappedBarRowsOrNull(host, offer);
        return wrapped != null ? wrapped.size() : Math.min(7, offer.questions().size());
    }

    static int alienTalkVisualRowCount(DesktopScreenHost host, ActiveInteractionView.AlienTalk talk) {
        List<DesktopDialogueTextCatalogue.WrappedOptionRow> wrapped = wrappedAlienTalkRowsOrNull(host, talk);
        return wrapped != null ? wrapped.size() : Math.min(7, talk.questions().size());
    }

    static int wrappedAlienTalkQuestionLineAtRow(
            DesktopScreenHost host, SessionProjection projection, int visualRow1Based) {
        if (visualRow1Based < 1
                || !(projection.campaign() instanceof CampaignView.Active active)
                || !(active.economy().diplomacy().interaction() instanceof ActiveInteractionView.AlienTalk talk)
                || talk.locked()) {
            return -1;
        }
        List<Integer> questions = talk.questions();
        List<DesktopDialogueTextCatalogue.WrappedOptionRow> wrapped = wrappedAlienTalkRowsOrNull(host, talk);
        if (wrapped != null) {
            if (visualRow1Based <= wrapped.size()) {
                int optIdx = wrapped.get(visualRow1Based - 1).optionIndex();
                if (optIdx >= 1 && optIdx <= questions.size()) {
                    return questions.get(optIdx - 1);
                }
            }
            return -1;
        }
        if (visualRow1Based <= Math.min(7, questions.size())) {
            return questions.get(visualRow1Based - 1);
        }
        return -1;
    }

    static int alienTalkHoverRowAt(DesktopScreenHost host, int sx, int sy, SessionProjection projection) {
        if (sx < 6 || sx > 216 || sy < 134) {
            return 0;
        }
        if (!(projection.campaign() instanceof CampaignView.Active active)
                || !(active.economy().diplomacy().interaction() instanceof ActiveInteractionView.AlienTalk talk)
                || talk.locked()) {
            return 0;
        }
        List<DesktopDialogueTextCatalogue.WrappedOptionRow> wrapped = wrappedAlienTalkRowsOrNull(host, talk);
        int maxVisualRows =
                wrapped != null ? wrapped.size() : Math.min(7, talk.questions().size());
        int row = (sy - 125) / 9;
        return (row >= 1 && row <= maxVisualRows) ? row : 0;
    }

    private static List<DesktopDialogueTextCatalogue.WrappedOptionRow> wrappedBarRowsOrNull(
            DesktopScreenHost host, SpaceLocalView.PendingOfferView.Active offer) {
        if (host == null || host.session().admittedMediaSet().isEmpty()) {
            return null;
        }
        AdmittedMediaSet mediaSet = host.session().admittedMediaSet().orElseThrow();
        LocalActor actor = offer.actor();
        Optional<DialogueTextAsset> questionsAsset =
                DialogueTextAsset.trySpaceLocalQuestions(Math.clamp(actor.actorIndex(), 1, 10));
        if (questionsAsset.flatMap(mediaSet::findMember).isEmpty()) {
            return null;
        }
        List<String> texts = DesktopDialogueTextCatalogue.readLocalMenuOptionTexts(
                host.mediaRoles(), mediaSet, actor.actorIndex(), offer.questions());
        return DesktopDialogueTextCatalogue.wrapOptionRows(texts, 36, 7);
    }

    private static List<DesktopDialogueTextCatalogue.WrappedOptionRow> wrappedAlienTalkRowsOrNull(
            DesktopScreenHost host, ActiveInteractionView.AlienTalk talk) {
        if (host == null || host.session().admittedMediaSet().isEmpty()) {
            return null;
        }
        AdmittedMediaSet mediaSet = host.session().admittedMediaSet().orElseThrow();
        Optional<DialogueTextAsset> questionsAsset = DialogueTextAsset.tryAlienTalkQuestions(talk.talkId());
        if (questionsAsset.flatMap(mediaSet::findMember).isEmpty()) {
            return null;
        }
        List<String> texts = DesktopDialogueTextCatalogue.readAlienTalkMenuOptionTexts(
                host.mediaRoles(), mediaSet, talk.talkId(), talk.questions());
        return DesktopDialogueTextCatalogue.wrapOptionRows(texts, 36, 7);
    }
}
