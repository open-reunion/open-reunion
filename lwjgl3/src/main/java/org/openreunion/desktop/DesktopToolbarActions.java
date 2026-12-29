package org.openreunion.desktop;

import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.ui.screen.toolbar.ToolbarCommand;

/** Shared Layer 4 toolbar SFX and satellite/ship deployment command actions. */
final class DesktopToolbarActions {
    private DesktopToolbarActions() {}

    static void playCommandSfx(DesktopAudioController audio, AdmittedMediaSet mediaSet, ToolbarCommand command) {
        command.soundEffect().ifPresent(sfx -> audio.playSfx(mediaSet, sfx));
    }

    static void handleDeployCommand(
            DesktopScreenHost host,
            DesktopAudioController audio,
            AdmittedMediaSet mediaSet,
            SurveyUiState survey,
            String targetBodyId,
            ToolbarCommand command) {
        if (targetBodyId == null || targetBodyId.isBlank()) {
            return;
        }
        GameCommand cmd = switch (command) {
            case ADD_SATELLITE_STOCK -> new GameCommand.DeployStockSatellite(targetBodyId);
            case ADD_SATELLITE -> new GameCommand.DeployCarriedSatellite(targetBodyId);
            case ADD_SPY_SAT -> new GameCommand.DeploySpySatellite(targetBodyId);
            case ADD_SPY_SHIP -> new GameCommand.DeploySpyShip(targetBodyId);
            case ADD_SOLAR_SAT -> new GameCommand.DeploySolarSatellite(targetBodyId);
            default -> null;
        };
        if (cmd == null) {
            return;
        }
        CommandOutcome outcome = host.dispatchFromUi(cmd);
        if (outcome.status() == CommandStatus.APPLIED) {
            playCommandSfx(audio, mediaSet, command);
            int overlayKind = switch (command) {
                case ADD_SPY_SAT -> 2;
                case ADD_SPY_SHIP -> 3;
                case ADD_SOLAR_SAT -> 0;
                default -> 1;
            };
            if (overlayKind > 0 && !survey.isSatelliteAnimActive()) {
                survey.startSatelliteLaunchOverlay(targetBodyId, overlayKind);
            }
        }
    }
}
