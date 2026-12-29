package org.openreunion.desktop;

import java.util.List;
import java.util.Map;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.model.StaffRole;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.PersonnelView;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.ui.screen.toolbar.ScreenHotspot;

/** Input handling for Command Room navigation, Commanders hiring, and Advisor Dialogue menus. */
final class PersonnelAndCommandRoomInput {
    private PersonnelAndCommandRoomInput() {}

    static boolean handleCommandRoomHotspot(DesktopScreenHost host, DesktopUiState ui, ScreenHotspot hotspot) {
        int id = hotspot.logicalId();
        var mediaSet = host.session().admittedMediaSet().orElse(null);
        var audio = host.audioController();
        if (id >= 1 && id <= 4) {
            StaffRole role = DesktopDialogueTextCatalogue.staffRoleForKind(id);
            CommandOutcome outcome = host.dispatchFromUi(new GameCommand.OpenAdvisorDialogue(role));
            if (outcome.status() == CommandStatus.APPLIED) {
                String staffSfx = switch (id) {
                    case 1 -> "pilots";
                    case 2 -> "builders";
                    case 3 -> "fighters";
                    default -> "develope";
                };
                audio.playSfx(mediaSet, staffSfx);
                ui.enterAdvisorFromRoom(id);
            }
            return true;
        }
        return switch (id) {
            case 5 -> {
                audio.playSfx(mediaSet, "research");
                host.dispatchFromUi(new GameCommand.OpenResearch());
                yield true;
            }
            case 6 -> {
                audio.playSfx(mediaSet, "messages");
                host.dispatchFromUi(new GameCommand.OpenMessagesLog());
                yield true;
            }
            case 7 -> {
                audio.playSfx(mediaSet, "door1");
                ui.startCommandRoomDoor(DesktopUiState.CommandRoomDoor.COMMANDERS);
                yield true;
            }
            case 8 -> {
                audio.playSfx(mediaSet, "door2");
                ui.survey().setInfoBuyListMode(false);
                ui.survey().setInfoBuyShowPicture(false);
                ui.startCommandRoomDoor(DesktopUiState.CommandRoomDoor.INFO_BUY);
                yield true;
            }
            case 9 -> {
                audio.playSfx(mediaSet, "starmap");
                ui.survey().setStarMapZoomedBodyId("");
                host.dispatchFromUi(new GameCommand.OpenStarMap());
                yield true;
            }
            case 10 -> {
                audio.playSfx(mediaSet, "local");
                host.dispatchFromUi(new GameCommand.OpenSpaceLocal());
                yield true;
            }
            case 12 -> {
                audio.playSfx(mediaSet, "surface");
                ui.setSurfaceShowingMine(false);
                ColonySurfaceInput.openColonySurface(host, true);
                yield true;
            }
            case 11 -> {
                audio.playSfx(mediaSet, "door3");
                ui.startCommandRoomDoor(DesktopUiState.CommandRoomDoor.SHIP_INFO);
                yield true;
            }
            default -> false;
        };
    }

    static void handleCommandersHotspot(PersonnelView personnel, DesktopUiState ui, int candidateOneToThree) {
        int idx = candidateOneToThree - 1;
        StaffRole role = ui.selectedHireRole();
        int current = 0;
        for (var c : personnel.candidates()) {
            if (c.role() == role) {
                if (current == idx) {
                    ui.setSelectedCandidateId(c.id());
                    return;
                }
                current++;
            }
        }
    }

    static boolean handleHireCandidate(DesktopScreenHost host, SessionProjection projection, DesktopUiState ui) {
        var mediaSet = host.session().admittedMediaSet().orElse(null);
        var audio = host.audioController();
        String candidateId = ui.selectedCandidateId();
        if (candidateId.isEmpty()) {
            audio.playSfx(mediaSet, "x");
            return false;
        }
        if (ui.isHireAcceptancePending() || !(projection.campaign() instanceof CampaignView.Active active)) {
            return false;
        }
        if (isEligibleAndAffordableCandidate(active, candidateId)) {
            ui.startHireAcceptance(candidateId);
            return true;
        }
        CommandOutcome outcome = host.dispatchFromUi(new GameCommand.HireCandidate(candidateId));
        if (outcome.status() == CommandStatus.APPLIED) {
            audio.playSfx(mediaSet, "welcome");
            host.dispatchFromUi(new GameCommand.ReturnToCommandRoom());
            return true;
        }
        audio.playSfx(mediaSet, "hiba");
        if (DesktopInputSupport.hasLocalisedKey(outcome.localisedDetail(), TextKey.REJECT_HIRE_CREDITS)) {
            ui.triggerCreditsFlash();
        }
        String detail = DesktopInputSupport.formatOutcomeDetail(outcome, ui.textCatalogue());
        String msg = detail.length() > 50 ? detail.substring(0, 50) : detail;
        ui.setHireStatusReply(msg);
        return false;
    }

    static void switchHireRole(
            DesktopAudioController audio,
            AdmittedMediaSet mediaSet,
            DesktopUiState ui,
            StaffRole targetRole,
            String roleSfx) {
        if (ui.selectedHireRole() != targetRole) {
            ui.setSelectedHireRole(targetRole);
        }
        audio.playSfx(mediaSet, roleSfx);
    }

    static List<String> namesForHireRole(PersonnelView personnel, StaffRole role, TextCatalogue textCatalogue) {
        return personnel.candidates().stream()
                .filter(c -> c.role() == role)
                .map(c -> DesktopDialogueTextCatalogue.candidateDisplayName(c.id(), textCatalogue))
                .toList();
    }

    static int advisorHoverRowAt(int sx, int sy, DesktopUiState ui) {
        if (sx < 112 || sx > 208) {
            return 0;
        }
        int count = switch (ui.advisorMenuIndex()) {
            case 2 -> 2;
            case 3 -> 4;
            default -> 5;
        };
        if (sy < 93) {
            return 0;
        }
        int row = (sy - 84) / 9;
        return (row >= 1 && row <= count) ? row : 0;
    }

    static boolean executeAdvisorMenuChoice(DesktopScreenHost host, DesktopUiState ui, int row1Based) {
        AdmittedMediaSet mediaSet = host.session().admittedMediaSet().orElse(null);
        int menu = ui.advisorMenuIndex();
        StaffRole role = DesktopDialogueTextCatalogue.staffRoleForKind(ui.advisorStaffKind());
        TextCatalogue textCatalogue = ui.textCatalogue();
        if (menu == 1) {
            if (row1Based >= 1 && row1Based <= 4) {
                if (mediaSet != null) {
                    var exchange = DesktopDialogueTextCatalogue.readAdvisorStaticExchange(
                            host.mediaRoles(), mediaSet, row1Based);
                    if (exchange.nextMenu() == 0) {
                        host.dispatchFromUi(new GameCommand.ReturnToCommandRoom());
                        return true;
                    }
                    host.dispatchFromUi(new GameCommand.ShowAdvisorReply(1, exchange.replyLine()));
                    ui.setAdvisorExchange(exchange.question(), exchange.answer1(), exchange.answer2(), true);
                } else {
                    host.dispatchFromUi(new GameCommand.ShowAdvisorReply(1, row1Based));
                    ui.setAdvisorExchange(
                            textCatalogue.format(TextKey.ADVISOR_SYNTH_Q, Map.of("number", row1Based)),
                            textCatalogue.get(TextKey.ADVISOR_SYNTH_A),
                            "",
                            false);
                }
                return false;
            }
            if (row1Based == 5) {
                if (role == StaffRole.DEVELOPER) {
                    host.dispatchFromUi(new GameCommand.SelectAdvisorMenu(3));
                    ui.setAdvisorMenuIndex(3);
                    ui.setAdvisorExchange(
                            textCatalogue.get(TextKey.ADVISOR_COURSE_CONFIRM),
                            textCatalogue.get(TextKey.ADVISOR_COURSE_SELECT_SPEC),
                            "",
                            false);
                    return false;
                }
                requestAdvisorQuote(host, ui, role, 0);
            }
            return false;
        }
        if (menu == 2) {
            if (row1Based == 1) {
                CommandOutcome outcome = host.dispatchFromUi(new GameCommand.ConfirmCourseQuote());
                if (outcome.status() == CommandStatus.APPLIED) {
                    host.dispatchFromUi(new GameCommand.ReturnToCommandRoom());
                    return true;
                }
                ui.triggerCreditsFlash();
                ui.setAdvisorMenuIndex(1);
                ui.setAdvisorExchange(
                        textCatalogue.get(TextKey.ADVISOR_COURSE_PAY),
                        DesktopInputSupport.formatOutcomeDetail(outcome, textCatalogue),
                        "",
                        false);
            } else {
                host.dispatchFromUi(new GameCommand.CancelCourseQuote());
                ui.setAdvisorMenuIndex(1);
                ui.setAdvisorExchange(
                        textCatalogue.get(TextKey.ADVISOR_COURSE_DECLINE),
                        textCatalogue.get(TextKey.ADVISOR_COURSE_STAY),
                        "",
                        false);
            }
            return false;
        }
        if (menu == 3) {
            requestAdvisorQuote(host, ui, StaffRole.DEVELOPER, Math.clamp(row1Based, 1, 4));
        }
        return false;
    }

    private static void requestAdvisorQuote(DesktopScreenHost host, DesktopUiState ui, StaffRole role, int devCourse) {
        TextCatalogue textCatalogue = ui.textCatalogue();
        CommandOutcome outcome = host.dispatchFromUi(new GameCommand.RequestCourseQuote(role, devCourse));
        if (outcome.status() == CommandStatus.APPLIED
                && outcome.projection().campaign() instanceof CampaignView.Active active
                && active.economy().personnel().activeQuote()
                        instanceof PersonnelView.ActiveCourseQuoteView.Quoted quoted) {
            ui.setAdvisorMenuIndex(2);
            ui.setAdvisorExchange(
                    textCatalogue.get(TextKey.ADVISOR_COURSE_CONFIRM),
                    textCatalogue.format(TextKey.ADVISOR_COURSE_PRICE, Map.of("price", quoted.price())),
                    "",
                    false);
        } else {
            ui.setAdvisorMenuIndex(1);
            ui.setAdvisorExchange(
                    textCatalogue.get(TextKey.ADVISOR_COURSE_CONFIRM),
                    DesktopInputSupport.formatOutcomeDetail(outcome, textCatalogue),
                    "",
                    false);
        }
    }

    private static boolean isEligibleAndAffordableCandidate(CampaignView.Active active, String candidateId) {
        PersonnelView personnel = active.economy().personnel();
        PersonnelView.CandidateView incoming = null;
        for (var candidate : personnel.candidates()) {
            if (candidate.id().equals(candidateId)) {
                incoming = candidate;
                break;
            }
        }
        if (incoming == null) {
            return false;
        }
        String incumbentId = personnel.appointments().get(incoming.role());
        if (incumbentId != null) {
            if (incumbentId.equals(candidateId)) {
                return false;
            }
            for (var candidate : personnel.candidates()) {
                if (candidate.id().equals(incumbentId)) {
                    if (incoming.grade() <= candidate.grade()) {
                        return false;
                    }
                    break;
                }
            }
        }
        return active.resources().credits() >= incoming.hireCost();
    }
}
