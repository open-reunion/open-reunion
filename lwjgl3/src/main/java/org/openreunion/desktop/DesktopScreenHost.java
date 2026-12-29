package org.openreunion.desktop;

import org.openreunion.i18n.TextCatalogue;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.preferences.MusicFormat;
import org.openreunion.session.PlaySession;
import org.openreunion.session.command.CommandOutcome;
import org.openreunion.session.command.GameCommand;
import org.openreunion.ui.geometry.SceneViewport;

/** Narrow host seam decoupling desktop input handlers and keyboard controllers from {@link DesktopApplication}. */
interface DesktopScreenHost {
    PlaySession session();

    MediaRoleRepository mediaRoles();

    DesktopUiState uiState();

    TextCatalogue textCatalogue();

    DesktopAudioController audioController();

    SaveSlotLabelStore slotLabelStore();

    CommandOutcome dispatchFromUi(GameCommand command);

    SceneViewport activeLogicalViewportFor(int logicalW, int logicalH);

    boolean startOpeningIntro();

    int preferredMusicTrack();

    void persistPreferredMusicTrack(int trackNumber);

    MusicFormat preferredMusicFormat();

    void persistPreferredMusicFormat(MusicFormat format);

    void setInMemoryMusicFormatForNoMedia(MusicFormat format);

    boolean preferredMusicDspEnabled();

    void persistPreferredMusicDspEnabled(boolean enabled);

    void setInMemoryMusicDspForNoMedia(boolean enabled);
}
