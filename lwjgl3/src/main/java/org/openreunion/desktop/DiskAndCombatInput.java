package org.openreunion.desktop;

import java.util.List;
import java.util.Map;
import org.openreunion.i18n.TextCatalogue;
import org.openreunion.i18n.TextKey;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.AdlibTrackAsset;
import org.openreunion.media.asset.SoundtrackModuleAsset;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveSlotSummary;
import org.openreunion.preferences.AudioPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.MusicFormat;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.ui.input.PointerButtons;

/** Input handling for Disk Operations audio deck, save/load slots, and Ground Battle assignment. */
final class DiskAndCombatInput {
    private DiskAndCombatInput() {}

    static void handleDiskHotspot(
            DesktopScreenHost host, SessionProjection projection, DesktopUiState ui, int hotspotId, int sy) {
        if ((hotspotId >= 1 && hotspotId <= 4) || hotspotId == 6 || hotspotId == 7 || hotspotId == 8) {
            if (hotspotId <= 3 && ui.isDiskTrayAnimating()) {
                return;
            }
            var mediaSet = host.session().admittedMediaSet().orElse(null);
            var audio = host.audioController();
            switch (hotspotId) {
                case 1, 2 -> {
                    audio.playSfx(mediaSet, "x");
                    boolean trackReady = mediaSet == null
                            || (audio.isBackendEnabled()
                                    && (audio.activeTrackNumber() == hotspotId
                                            || audio.selectMusicTrack(mediaSet, hotspotId)));
                    if (trackReady && mediaSet != null) {
                        host.persistPreferredMusicTrack(hotspotId);
                    }
                    if (trackReady) {
                        ui.triggerDiskButton(hotspotId);
                    } else {
                        ui.triggerDiskButtonPressOnly(hotspotId);
                    }
                }
                case 3 -> {
                    audio.playSfx(mediaSet, "x");
                    audio.stopMusic();
                    if (mediaSet == null) {
                        ui.triggerDiskButton(3);
                    } else if (audio.isBackendEnabled() && hasCampaignMusic(mediaSet)) {
                        host.persistPreferredMusicTrack(AudioPreferences.TRACK_STOPPED);
                        ui.triggerDiskButton(3);
                    } else {
                        ui.triggerDiskButtonPressOnly(3);
                    }
                }
                case 4 -> {
                    if (audio.isBackendEnabled()) {
                        if (audio.isSoundFxEnabled()) {
                            audio.playSfx(mediaSet, "x");
                            audio.setSoundFxEnabled(false);
                        } else {
                            audio.setSoundFxEnabled(true);
                            audio.playSfx(mediaSet, "x");
                        }
                    }
                    ui.triggerDiskButton(4);
                }
                case 6, 7 -> {
                    MusicFormat targetFormat = hotspotId == 6 ? MusicFormat.FM : MusicFormat.MOD;
                    audio.playSfx(mediaSet, "x");
                    if (mediaSet == null) {
                        audio.switchMusicFormat(null, targetFormat);
                        host.setInMemoryMusicFormatForNoMedia(targetFormat);
                        ui.setDiskMusicFormat(targetFormat);
                    } else if (audio.isBackendEnabled() && audio.switchMusicFormat(mediaSet, targetFormat)) {
                        host.persistPreferredMusicFormat(targetFormat);
                        ui.setDiskMusicFormat(targetFormat);
                    }
                }
                case 8 -> {
                    boolean targetDsp = !audio.isMusicDspEnabled();
                    audio.playSfx(mediaSet, "x");
                    if (mediaSet == null) {
                        audio.setMusicDspEnabled(targetDsp);
                        host.setInMemoryMusicDspForNoMedia(targetDsp);
                        ui.setDiskMusicDspEnabled(targetDsp);
                    } else if (audio.isBackendEnabled() && audio.setMusicDspEnabled(targetDsp)) {
                        host.persistPreferredMusicDspEnabled(targetDsp);
                        ui.setDiskMusicDspEnabled(targetDsp);
                    }
                }
                default -> {}
            }
            if (mediaSet != null) {
                ui.syncDiskAudioState(
                        audio.isBackendEnabled(),
                        audio.diskSyncTrackState(),
                        audio.isSoundFxEnabled(),
                        host.preferredMusicFormat(),
                        host.preferredMusicDspEnabled());
            } else {
                ui.setDiskAudioBackendEnabled(audio.isBackendEnabled());
            }
            return;
        }
        if (hotspotId == 5) {
            boolean autosave = projection.improvementSelections().isEnabled(Improvement.AUTOSAVE);
            selectDiskSlotAtY(ui, sy, autosave);
            ui.setActiveHold(DesktopUiState.ActiveHold.DISK_SLOT_DRAG);
        }
    }

    static boolean handleDiskLoad(DesktopScreenHost host, SessionProjection projection, DesktopUiState ui) {
        boolean autosave = projection.improvementSelections().isEnabled(Improvement.AUTOSAVE);
        int selected = ui.diskSelectedSlot();
        if (selected == 13 && autosave) {
            boolean hasRolling = host.session().saveSlotSummaries().stream()
                    .anyMatch(s -> s.slot() instanceof SaveSlot.RollingSlot && s instanceof SaveSlotSummary.Occupied);
            if (hasRolling) {
                host.dispatchFromUi(new GameCommand.LoadSave(new SaveSlot.RollingSlot()));
                return true;
            }
            return false;
        }
        if (selected >= SaveSlot.ManualSlot.MIN_SLOT && selected <= SaveSlot.ManualSlot.MAX_SLOT) {
            boolean occupied = host.session().saveSlotSummaries().stream()
                    .anyMatch(s -> s.slot() instanceof SaveSlot.ManualSlot(int idx)
                            && idx == selected
                            && s instanceof SaveSlotSummary.Occupied);
            if (!occupied) {
                return false;
            }
            host.dispatchFromUi(new GameCommand.LoadSave(new SaveSlot.ManualSlot(selected)));
            return true;
        }
        return false;
    }

    static void beginDiskSavePrompt(DesktopScreenHost host, SessionProjection projection, DesktopUiState ui) {
        if (projection.activeScreen() != NavigationScreen.CAMPAIGN_DISK) {
            return;
        }
        int selected = ui.diskSelectedSlot();
        TextCatalogue textCatalogue = ui.textCatalogue();
        if (selected == 13) {
            ui.showLocalModal("autosave:ro", List.of(textCatalogue.get(TextKey.DISK_AUTOSAVE_READONLY)));
            return;
        }
        String initial = host.slotLabelStore()
                .customLabel(selected)
                .filter(s -> !s.isBlank())
                .orElseGet(() -> textCatalogue.format(TextKey.DISK_SAVE_SLOT, Map.of("slot", selected)));
        ui.beginDiskSaveEditor(selected, initial);
    }

    static void commitDiskSave(DesktopScreenHost host, int slot1To12, String labelText) {
        SessionProjection projection = host.session().gateway().readProjection();
        CommandOutcome outcome = host.dispatchFromUi(
                new GameCommand.RequestSave(slot1To12, "desktop-slot-" + slot1To12 + "-" + projection.revision()));
        if (outcome.status() == CommandStatus.APPLIED) {
            host.slotLabelStore().setLabel(slot1To12, labelText);
            host.uiState().triggerStatusMessage(host.textCatalogue().get(TextKey.DISK_QUICK_SAVED), 60);
        } else {
            host.uiState().triggerStatusMessage(host.textCatalogue().get(TextKey.DISK_QUICK_SAVE_UNAVAILABLE), 60);
        }
    }

    static void selectDiskSlotAtY(DesktopUiState ui, int sy, boolean autosave) {
        int startY = autosave ? 58 : 64;
        int slot = ((sy - startY) / 9) + 1;
        ui.setDiskSelectedSlot(slot, autosave);
    }

    static boolean handleGroundAssignmentHotspot(DesktopScreenHost host, int hotspotId, int activeButtons) {
        var mediaSet = host.session().admittedMediaSet().orElse(null);
        var audio = host.audioController();
        if (hotspotId >= 1 && hotspotId <= 20) {
            CommandOutcome outcome = host.dispatchFromUi(new GameCommand.RemoveGroundUnitSlot(hotspotId));
            if (outcome.status() == CommandStatus.APPLIED) {
                audio.playSfx(mediaSet, "click-ok");
                return true;
            }
            return false;
        }
        if (hotspotId >= 21 && hotspotId <= 40) {
            int delta = (activeButtons & PointerButtons.RIGHT_BUTTON_BIT) != 0 ? -1 : 1;
            CommandOutcome outcome = host.dispatchFromUi(new GameCommand.AdjustGroundUnitSlot(hotspotId - 20, delta));
            if (outcome.status() != CommandStatus.APPLIED) {
                audio.playSfx(mediaSet, "hiba");
            }
        }
        return false;
    }

    private static boolean hasCampaignMusic(AdmittedMediaSet mediaSet) {
        return mediaSet.findMember(SoundtrackModuleAsset.MAIN1).isPresent()
                || mediaSet.findMember(SoundtrackModuleAsset.MAIN2).isPresent()
                || mediaSet.findMember(AdlibTrackAsset.MAIN1).isPresent()
                || mediaSet.findMember(AdlibTrackAsset.MAIN2).isPresent();
    }
}
