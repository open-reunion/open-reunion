package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import com.badlogic.gdx.Input;
import com.badlogic.gdx.audio.AudioDevice;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.platform.DirectoryChoice;
import org.openreunion.desktop.settings.GameplayOption;
import org.openreunion.desktop.settings.GameplaySetting;
import org.openreunion.desktop.settings.SettingsOverlayKey;
import org.openreunion.desktop.settings.SettingsTab;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.preferences.PreferencesWriter;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaAdmissionResult;
import org.openreunion.media.asset.UiSfxAsset;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.AudioPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.preferences.MusicFormat;
import org.openreunion.preferences.WindowPreferences;
import org.openreunion.session.PlaySession;
import org.openreunion.testing.OriginalMediaAssumptions;

class GameplayAudioSettingsOverlayTest {
    private static final long TEST_SEED = 12345L;

    @Test
    @DisplayName(
            "F12 Gameplay audio controls persist mixer changes, sync bi-directionally with Disk, and never overwrite untrusted preferences")
    void gameplayAudioControlsPersistAndSyncWithDisk(@TempDir Path tempDir) throws IOException {
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var improvements = ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true);
        Path prefFile = tempDir.resolve("config/preferences.json");
        var store = PreferencesPersistence.forFile(prefFile);
        store.save(ApplicationPreferences.defaults().withIntroSeen(true));

        var session = PlaySession.forSyntheticTesting(
                catalogue, NewGameSeedLoader.loadStandard(catalogue), improvements, 42L, SaveStorage.unavailable());
        var app = DesktopApplication.forTesting(session, store.load(), store);
        try {
            app.processKeyDown(Input.Keys.F12, false);
            app.processKeyDown(Input.Keys.TAB, false);
            assertThat(app.settingsOverlayForTesting().snapshot().activeTab()).isEqualTo(SettingsTab.GAMEPLAY);

            // Row 2: Mute Audio
            app.processKeyDown(Input.Keys.DOWN, false);
            app.processKeyDown(Input.Keys.DOWN, false);
            app.processKeyDown(Input.Keys.ENTER, false);
            assertThat(store.load().audio().muted()).isTrue();
            assertThat(app.audioController().preferences().muted()).isTrue();

            // Row 3: Music Volume (80 -> 75)
            app.processKeyDown(Input.Keys.DOWN, false);
            app.processKeyDown(Input.Keys.LEFT, false);
            assertThat(store.load().audio().musicVolume()).isEqualTo(75);
            assertThat(app.audioController().preferences().musicVolume()).isEqualTo(75);

            // Row 4: Effects Volume (80 -> 85)
            app.processKeyDown(Input.Keys.DOWN, false);
            app.processKeyDown(Input.Keys.RIGHT, false);
            assertThat(store.load().audio().effectsVolume()).isEqualTo(85);
            assertThat(app.audioController().preferences().effectsVolume()).isEqualTo(85);

            // Row 5: Music Format (no-media switches in memory cleanly and updates Disk state)
            app.processKeyDown(Input.Keys.DOWN, false);
            app.processKeyDown(Input.Keys.RIGHT, false);
            assertThat(app.uiState().diskMusicFormat()).isEqualTo(MusicFormat.FM);
            assertThat(app.preferredMusicFormat()).isEqualTo(MusicFormat.FM);

            // Row 6: Music DSP (no-media toggles in memory cleanly and updates Disk state)
            app.processKeyDown(Input.Keys.DOWN, false);
            app.processKeyDown(Input.Keys.ENTER, false);
            assertThat(app.uiState().isDiskMusicDspEnabled()).isFalse();
            assertThat(app.preferredMusicDspEnabled()).isFalse();

            // Bi-directional Disk -> F12 sync via DesktopScreenHost methods.
            app.setInMemoryMusicFormatForNoMedia(MusicFormat.MOD);
            app.setInMemoryMusicDspForNoMedia(true);
            var options = app.settingsOverlayForTesting().snapshot().gameplayOptions();
            assertThat(options.get(5))
                    .isEqualTo(new GameplayOption.Format(GameplaySetting.MUSIC_FORMAT, MusicFormat.MOD));
            assertThat(options.get(6)).isEqualTo(new GameplayOption.Toggle(GameplaySetting.MUSIC_DSP, true));
        } finally {
            app.dispose();
        }

        // Untrusted preferences file must never be overwritten by F12 audio changes.
        Path untrustedFile = tempDir.resolve("config/untrusted.json");
        Files.createDirectories(untrustedFile.getParent());
        String sentinel = "{ corrupt-preferences }";
        Files.writeString(untrustedFile, sentinel, StandardCharsets.UTF_8);
        var untrustedSession = PlaySession.forSyntheticTesting(
                catalogue, NewGameSeedLoader.loadStandard(catalogue), improvements, 43L, SaveStorage.unavailable());
        var untrustedApp = DesktopApplication.builder(
                        untrustedSession,
                        ApplicationPreferences.defaults().withIntroSeen(true),
                        PreferencesPersistence.forFile(untrustedFile))
                .preferencesWriter(PreferencesWriter.preservedReadOnly(untrustedFile.getParent()))
                .build();
        try {
            untrustedApp.settingsOverlayForTesting().handleKeyDown(SettingsOverlayKey.TOGGLE_OVERLAY);
            untrustedApp.settingsOverlayForTesting().handleKeyDown(SettingsOverlayKey.NEXT_TAB);
            untrustedApp.settingsOverlayForTesting().handleKeyDown(SettingsOverlayKey.DOWN);
            untrustedApp.settingsOverlayForTesting().handleKeyDown(SettingsOverlayKey.DOWN);
            untrustedApp.settingsOverlayForTesting().handleKeyDown(SettingsOverlayKey.CONFIRM);
            assertThat(untrustedApp.audioController().preferences().muted()).isTrue();
            assertThat(Files.readString(untrustedFile, StandardCharsets.UTF_8)).isEqualTo(sentinel);
        } finally {
            untrustedApp.dispose();
        }
    }

    @Test
    @DisplayName(
            "Admitted-media F12 Gameplay format/DSP toggles switch live playback, persist cleanly, and sync with Disk state")
    void admittedMediaFormatAndDspSwitchLiveAndPersist(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        Path prefFile = tempDir.resolve("config/preferences.json");
        var store = PreferencesPersistence.forFile(prefFile);
        var prefs = ApplicationPreferences.defaults()
                .withMediaDirectory(floppyDir)
                .withIntroSeen(true)
                .withAudio(AudioPreferences.DEFAULTS
                        .withMusicFormat(MusicFormat.MOD)
                        .withMusicDspEnabled(true))
                .withWindow(new WindowPreferences(1000, 700, false, WindowPreferences.DEFAULT_SCALING_MODE));
        store.save(prefs);

        var session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                TEST_SEED,
                new FileSaveStorage(tempDir.resolve("saves")),
                () -> TEST_SEED);
        var app = DesktopApplication.builder(session, prefs, store)
                .directoryChooser((_, _) -> new DirectoryChoice.Cancelled())
                .pollSystemPointer(true)
                .audioDeviceFactory(noOpDeviceFactory())
                .build();
        try {
            assertThat(app.audioController().activeMusicPath()).isEqualTo("ANIM/CHOISE.SPD");
            app.processKeyDown(Input.Keys.F12, false);
            app.processKeyDown(Input.Keys.TAB, false);
            for (int i = 0; i < 5; i++) {
                app.processKeyDown(Input.Keys.DOWN, false);
            }
            app.processKeyDown(Input.Keys.RIGHT, false);
            assertThat(app.audioController().activeMusicPath()).isEqualTo("GRWAR/CHOISE.PIC");
            assertThat(app.uiState().diskMusicFormat()).isEqualTo(MusicFormat.FM);
            assertThat(store.load().audio().musicFormat()).isEqualTo(MusicFormat.FM);

            app.processKeyDown(Input.Keys.DOWN, false);
            app.processKeyDown(Input.Keys.ENTER, false);
            assertThat(app.audioController().isMusicDspEnabled()).isFalse();
            assertThat(app.uiState().isDiskMusicDspEnabled()).isFalse();
            assertThat(store.load().audio().musicDspEnabled()).isFalse();
        } finally {
            app.dispose();
        }
    }

    @Test
    @DisplayName(
            "Muting via applyPreferences zeroes mixed audio and clears active SFX voices while volume scales music output")
    void mutingClearsActiveSfxVoicesAndMixerScalesOutput() {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        var admitted = ((MediaAdmissionResult.Admitted)
                        MediaAdmission.admit(floppyDir, MediaManifestLoader.loadDefault()))
                .mediaSet();
        var audio = DesktopAudioController.forSynchronousMixingTest(new MediaRoleRepository());
        try {
            audio.applyPreferences(AudioPreferences.DEFAULTS
                    .withMusicVolume(100)
                    .withEffectsVolume(100)
                    .withMuted(false));
            assertThat(audio.selectMusicTrack(admitted, 1)).isTrue();
            audio.playSfx(admitted, UiSfxAsset.SELECT1);
            assertThat(audio.activeVoiceCountForTesting()).isEqualTo(1);

            short[] fullPcm = new short[256 * 2];
            audio.mixNextChunkForTesting(fullPcm, 256);
            long fullEnergy = absEnergy(fullPcm);
            assertThat(fullEnergy).isPositive();

            audio.applyPreferences(AudioPreferences.DEFAULTS
                    .withMusicVolume(50)
                    .withEffectsVolume(100)
                    .withMuted(false));
            short[] halfPcm = new short[256 * 2];
            audio.mixNextChunkForTesting(halfPcm, 256);
            assertThat(absEnergy(halfPcm)).isPositive();

            audio.applyPreferences(AudioPreferences.DEFAULTS
                    .withMusicVolume(50)
                    .withEffectsVolume(100)
                    .withMuted(true));
            assertThat(audio.activeVoiceCountForTesting()).isZero();
            short[] mutedPcm = new short[256 * 2];
            audio.mixNextChunkForTesting(mutedPcm, 256);
            assertThat(absEnergy(mutedPcm)).isZero();
        } finally {
            audio.close();
        }
    }

    @Test
    @DisplayName(
            "Disabled audio backend refuses F12 format/DSP changes on admitted media while still persisting mixer preferences")
    void disabledBackendRefusesFormatAndDspButAllowsMixerPreferences(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        Path prefFile = tempDir.resolve("config/preferences.json");
        var store = PreferencesPersistence.forFile(prefFile);
        var prefs = ApplicationPreferences.defaults()
                .withMediaDirectory(floppyDir)
                .withIntroSeen(true)
                .withAudio(AudioPreferences.DEFAULTS
                        .withMusicFormat(MusicFormat.MOD)
                        .withMusicDspEnabled(true));
        store.save(prefs);

        var session = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                TEST_SEED,
                new FileSaveStorage(tempDir.resolve("saves")),
                () -> TEST_SEED);
        String previous = System.getProperty("openreunion.disableAudio");
        System.setProperty("openreunion.disableAudio", "true");
        try {
            var app = DesktopApplication.builder(session, prefs, store)
                    .directoryChooser((_, _) -> new DirectoryChoice.Cancelled())
                    .pollSystemPointer(true)
                    .build();
            try {
                assertThat(app.audioController().isBackendEnabled()).isFalse();
                app.processKeyDown(Input.Keys.F12, false);
                app.processKeyDown(Input.Keys.TAB, false);

                // Row 2: Mute Audio persists even without hardware backend.
                app.processKeyDown(Input.Keys.DOWN, false);
                app.processKeyDown(Input.Keys.DOWN, false);
                app.processKeyDown(Input.Keys.ENTER, false);
                assertThat(store.load().audio().muted()).isTrue();

                // Row 5: Music Format change is refused and snapped back to MOD.
                for (int i = 0; i < 3; i++) {
                    app.processKeyDown(Input.Keys.DOWN, false);
                }
                app.processKeyDown(Input.Keys.RIGHT, false);
                assertThat(store.load().audio().musicFormat()).isEqualTo(MusicFormat.MOD);
                assertThat(app.settingsOverlayForTesting()
                                .snapshot()
                                .gameplayOptions()
                                .get(5))
                        .isEqualTo(new GameplayOption.Format(GameplaySetting.MUSIC_FORMAT, MusicFormat.MOD));

                // Row 6: Music DSP change is refused and snapped back to true.
                app.processKeyDown(Input.Keys.DOWN, false);
                app.processKeyDown(Input.Keys.ENTER, false);
                assertThat(store.load().audio().musicDspEnabled()).isTrue();
                assertThat(app.settingsOverlayForTesting()
                                .snapshot()
                                .gameplayOptions()
                                .get(6))
                        .isEqualTo(new GameplayOption.Toggle(GameplaySetting.MUSIC_DSP, true));
            } finally {
                app.dispose();
            }
        } finally {
            if (previous == null) {
                System.clearProperty("openreunion.disableAudio");
            } else {
                System.setProperty("openreunion.disableAudio", previous);
            }
        }
    }

    private static long absEnergy(short[] pcm) {
        long sum = 0L;
        for (short sample : pcm) {
            sum += Math.abs(sample);
        }
        return sum;
    }

    private static DesktopAudioController.AudioDeviceFactory noOpDeviceFactory() {
        return (_, mono) -> new AudioDevice() {
            @Override
            public boolean isMono() {
                return mono;
            }

            @Override
            public void writeSamples(short[] samples, int offset, int numSamples) {}

            @Override
            public void writeSamples(float[] samples, int offset, int numSamples) {}

            @Override
            public int getLatency() {
                return 0;
            }

            @Override
            public void dispose() {}

            @Override
            public void setVolume(float volume) {}

            @Override
            public void pause() {}

            @Override
            public void resume() {}
        };
    }
}
