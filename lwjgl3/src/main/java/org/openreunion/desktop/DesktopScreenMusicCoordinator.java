package org.openreunion.desktop;

import java.util.Objects;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.asset.CutsceneMusicAsset;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.preferences.AudioPreferences;
import org.openreunion.preferences.MusicFormat;
import org.openreunion.session.PlaySession;
import org.openreunion.session.projection.ActiveInteractionView;
import org.openreunion.session.projection.CampaignView;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.SessionProjection;

/** Coordinates screen-transition music routing across all desktop screens and interaction overlays. */
final class DesktopScreenMusicCoordinator {
    private final PlaySession session;
    private final MediaRoleRepository mediaRoles;
    private final DesktopAudioController audioController;
    private final DesktopPreferencesCoordinator preferences;
    private NavigationScreen lastMusicScreen;

    DesktopScreenMusicCoordinator(
            PlaySession session,
            MediaRoleRepository mediaRoles,
            DesktopAudioController audioController,
            DesktopPreferencesCoordinator preferences) {
        this.session = Objects.requireNonNull(session, "session");
        this.mediaRoles = Objects.requireNonNull(mediaRoles, "mediaRoles");
        this.audioController = Objects.requireNonNull(audioController, "audioController");
        this.preferences = Objects.requireNonNull(preferences, "preferences");
    }

    void clearLastScreen() {
        lastMusicScreen = null;
    }

    void markBootstrapped() {
        lastMusicScreen = NavigationScreen.MEDIA_BOOTSTRAP;
    }

    /** Routes music for {@code screen}; returns {@code true} if the caller should refresh projection after recovery. */
    boolean syncScreenMusic(NavigationScreen screen, AdmittedMediaSet mediaSet, boolean introActive) {
        return syncScreenMusic(screen, mediaSet, introActive, false);
    }

    /**
     * Routes music for {@code screen}, deferring campaign track hand-off while the classic hero transition runs so
     * {@code CHOISE.SPD} continues in MOD mode and {@code SELECT1..3.SMP} play cleanly in FM mode.
     */
    boolean syncScreenMusic(
            NavigationScreen screen,
            AdmittedMediaSet mediaSet,
            boolean introActive,
            boolean heroTransitionBlockingMusic) {
        if (introActive) {
            lastMusicScreen = null;
            return false;
        }
        if (heroTransitionBlockingMusic) {
            return false;
        }
        if (!audioController.isBackendEnabled()) {
            audioController.stopMusic();
            lastMusicScreen = null;
            return false;
        }
        if (screen == lastMusicScreen) {
            return false;
        }
        NavigationScreen previousScreen = lastMusicScreen;
        lastMusicScreen = screen;

        if (mediaSet == null || screen == NavigationScreen.MEDIA_BOOTSTRAP || screen == NavigationScreen.EXITED) {
            audioController.stopMusic();
            return false;
        }

        int preferredTrack = preferences.preferredMusicTrack();
        MusicFormat preferredFormat = preferences.preferredMusicFormat();
        switch (screen) {
            case ENTRY_MENU, NEW_GAME_SETUP -> {
                if (preferredTrack == AudioPreferences.TRACK_STOPPED
                        || !audioController.playEntryMenuMusic(mediaSet, true)) {
                    audioController.stopMusic();
                }
            }
            case HERO_SELECTION -> {
                if (preferredTrack == AudioPreferences.TRACK_STOPPED
                        || !audioController.playEntryMenuMusic(mediaSet, false)) {
                    audioController.stopMusic();
                }
            }
            case ENTRY_DISK -> applyPreferredCampaignTrack(mediaSet, preferredTrack, preferredFormat);
            case ALIEN_TALK -> {
                if (preferredTrack == AudioPreferences.TRACK_STOPPED
                        || !audioController.playInteractionMusic(mediaSet, "talk")) {
                    audioController.stopMusic();
                }
            }
            case ALIEN_SCENE -> {
                SessionProjection proj = session.gateway().readProjection();
                int sceneNum = proj.campaign() instanceof CampaignView.Active active
                        ? active.economy().diplomacy().activeAlienScene()
                        : 1;
                if (sceneNum >= 7) {
                    break;
                }
                String preferredCue = switch (sceneNum) {
                    case 2, 4 -> "atv5";
                    case 3 -> "atv2";
                    case 5 -> "atv4";
                    case 6 -> "atv3";
                    default -> "atv1";
                };
                boolean hasPreferredCue = DesktopAudioController.resolveTrackAsset(preferredCue, preferredFormat)
                        .flatMap(mediaSet::findMember)
                        .isPresent();
                String resolvedCue = hasPreferredCue ? preferredCue : "atv1";
                if (preferredTrack == AudioPreferences.TRACK_STOPPED
                        || !audioController.playInteractionMusic(mediaSet, resolvedCue)) {
                    audioController.stopMusic();
                }
            }
            case SPACE_COMBAT, SPACE_COMBAT_RESULT -> {
                if (preferredTrack == AudioPreferences.TRACK_STOPPED
                        || !audioController.playInteractionMusic(mediaSet, "space")) {
                    audioController.stopMusic();
                }
            }
            case GROUND_ASSIGNMENT, GROUND_COMBAT, GROUND_COMBAT_RESULT -> {
                if (preferredTrack == AudioPreferences.TRACK_STOPPED
                        || !audioController.playInteractionMusic(mediaSet, "earth")) {
                    audioController.stopMusic();
                }
            }
            case DEFEAT_ENDING -> {
                if (preferredTrack == AudioPreferences.TRACK_STOPPED
                        || !audioController.playInteractionMusic(mediaSet, "failure")) {
                    audioController.stopMusic();
                }
            }
            case VICTORY_ENDING -> {
                if (preferredTrack == AudioPreferences.TRACK_STOPPED) {
                    mediaRoles
                            .openMusicTrack(
                                    mediaSet, CutsceneMusicAsset.VICTORY_ENDSEQ, DesktopAudioController.SAMPLE_RATE_HZ)
                            .stop();
                    audioController.stopMusic();
                } else if (!audioController.playInteractionMusic(mediaSet, "endseq")) {
                    audioController.stopMusic();
                }
            }
            case CAMPAIGN_DISK -> {
                SessionProjection proj = session.gateway().readProjection();
                boolean inAlienTalk = proj.campaign() instanceof CampaignView.Active active
                        && active.economy().diplomacy().interaction() instanceof ActiveInteractionView.AlienTalk;
                if (inAlienTalk && "talk".equals(audioController.activeTrackKey())) {
                    // Preserve TALK continuity across in-interaction Disk operations.
                    break;
                }
                if (previousScreen == null
                        || isPreCampaignMusicScreen(previousScreen)
                        || audioController.isInteractionMusicActive()) {
                    applyPreferredCampaignTrack(mediaSet, preferredTrack, preferredFormat);
                }
            }
            default -> {
                if (previousScreen == null
                        || isPreCampaignMusicScreen(previousScreen)
                        || audioController.isInteractionMusicActive()) {
                    applyPreferredCampaignTrack(mediaSet, preferredTrack, preferredFormat);
                }
            }
        }
        return false;
    }

    private void applyPreferredCampaignTrack(
            AdmittedMediaSet mediaSet, int preferredTrack, MusicFormat preferredFormat) {
        if (preferredTrack == AudioPreferences.TRACK_STOPPED) {
            audioController.stopMusic();
            return;
        }
        boolean alreadyPlayingPreferred = audioController.activeTrackNumber() == preferredTrack
                && audioController.activeMusicFormat() == preferredFormat
                && audioController.isPlayingMusic();
        if (!alreadyPlayingPreferred && !audioController.selectMusicTrack(mediaSet, preferredTrack)) {
            audioController.stopMusic();
        }
    }

    private static boolean isPreCampaignMusicScreen(NavigationScreen screen) {
        return screen == NavigationScreen.MEDIA_BOOTSTRAP
                || screen == NavigationScreen.ENTRY_MENU
                || screen == NavigationScreen.NEW_GAME_SETUP
                || screen == NavigationScreen.HERO_SELECTION
                || screen == NavigationScreen.ENTRY_DISK
                || screen == NavigationScreen.EXITED;
    }
}
