package org.openreunion.desktop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.badlogic.gdx.audio.AudioDevice;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.openreunion.definitions.DefinitionCatalogue;
import org.openreunion.desktop.platform.NativeDirectoryChooser;
import org.openreunion.initialisation.InitialFacilities;
import org.openreunion.io.catalogue.DefinitionCatalogueLoader;
import org.openreunion.io.media.MediaManifestLoader;
import org.openreunion.io.preferences.PreferencesPersistence;
import org.openreunion.io.preferences.PreferencesStore;
import org.openreunion.io.save.FileSaveStorage;
import org.openreunion.io.save.NewGameSeedLoader;
import org.openreunion.media.admission.AdmittedMediaSet;
import org.openreunion.media.admission.MediaAdmission;
import org.openreunion.media.admission.MediaAdmissionResult;
import org.openreunion.media.admission.MediaRecipe;
import org.openreunion.media.admission.MediaVerificationException;
import org.openreunion.media.asset.BinaryDataAsset;
import org.openreunion.media.asset.CutsceneMusicAsset;
import org.openreunion.media.asset.MediaAssetPaths;
import org.openreunion.media.asset.MusicAsset;
import org.openreunion.media.asset.SfxAsset;
import org.openreunion.media.presentation.IndexedPicture;
import org.openreunion.media.presentation.MediaRoleRepository;
import org.openreunion.model.FactionRelation;
import org.openreunion.model.HeroId;
import org.openreunion.model.ResearchKnowledge;
import org.openreunion.model.StaffRole;
import org.openreunion.persistence.CampaignSnapshot;
import org.openreunion.persistence.CampaignSnapshot.InventionEntry;
import org.openreunion.persistence.RetainedEconomyState;
import org.openreunion.persistence.RetainedEconomyState.PersonnelSnapshot;
import org.openreunion.persistence.SaveKind;
import org.openreunion.persistence.SaveSlot;
import org.openreunion.persistence.SaveStorage;
import org.openreunion.persistence.SettledInteraction;
import org.openreunion.persistence.StrategicState;
import org.openreunion.preferences.ApplicationPreferences;
import org.openreunion.preferences.AudioPreferences;
import org.openreunion.preferences.Improvement;
import org.openreunion.preferences.ImprovementSelections;
import org.openreunion.preferences.MusicFormat;
import org.openreunion.session.PlaySession;
import org.openreunion.session.SessionHealth;
import org.openreunion.session.command.CommandEnvelope;
import org.openreunion.session.command.CommandSource;
import org.openreunion.session.command.CommandStatus;
import org.openreunion.session.command.GameCommand;
import org.openreunion.session.projection.NavigationScreen;
import org.openreunion.session.projection.SessionProjection;
import org.openreunion.testing.OriginalMediaAssumptions;
import org.openreunion.time.OpportunityGate;
import org.openreunion.ui.input.PointerButtons;

class DesktopAudioControllerTest {

    static Stream<Arguments> localMediaEditions() {
        return DesktopMediaSupport.localMediaPairs().stream();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName("Pure-Java audio mixer streams MAIN1/MAIN2 modules and mixes resampled SMP effects deterministically")
    void mixesMusicTracksAndSmpEffectsDeterministicallyAcrossEditions(String editionName, Path mediaDir) {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        MediaAdmissionResult admission = MediaAdmission.admit(mediaDir, MediaManifestLoader.loadDefault());
        assertThat(admission).isInstanceOf(MediaAdmissionResult.Admitted.class);
        AdmittedMediaSet mediaSet = ((MediaAdmissionResult.Admitted) admission).mediaSet();

        var repo = new MediaRoleRepository();
        // Keep mixing strictly synchronous in mixNextChunkForTesting without spawning background audio hardware writes.
        var controller = DesktopAudioController.forSynchronousMixingTest(repo);
        try {
            controller.applyPreferences(AudioPreferences.builder()
                    .musicVolume(80)
                    .effectsVolume(100)
                    .muted(false)
                    .build());
            assertThat(controller.selectMusicTrack(mediaSet, 1)).isTrue();
            assertThat(controller.activeTrackNumber()).isEqualTo(1);
            assertThat(controller.isPlayingMusic()).isTrue();
            assertThat(controller.isBackendEnabled()).isFalse();

            short[] trackOnePcm = new short[512 * 2];
            assertThat(controller.mixNextChunkForTesting(trackOnePcm, 512)).isEqualTo(512);
            assertThat(nonZeroSampleCount(trackOnePcm)).isPositive();

            assertThat(controller.selectMusicTrack(mediaSet, 2)).isTrue();
            assertThat(controller.activeTrackNumber()).isEqualTo(2);
            assertThat(controller.isPlayingMusic()).isTrue();
            short[] trackTwoPcm = new short[512 * 2];
            assertThat(controller.mixNextChunkForTesting(trackTwoPcm, 512)).isEqualTo(512);
            assertThat(nonZeroSampleCount(trackTwoPcm)).isPositive();
            assertThat(trackTwoPcm).isNotEqualTo(trackOnePcm);

            // Simultaneous music + SFX mixes cleanly, and repeated playSfx hits resample cache.
            controller.playSfx(mediaSet, "sat1");
            short[] musicPlusSfxPcm = new short[512 * 2];
            assertThat(controller.mixNextChunkForTesting(musicPlusSfxPcm, 512)).isEqualTo(512);
            assertThat(nonZeroSampleCount(musicPlusSfxPcm)).isPositive();

            // Stop music and verify silence once SAT1 voice (~53k frames at 44.1 kHz) finishes draining.
            controller.stopMusic();
            assertThat(controller.activeTrackNumber()).isZero();
            assertThat(controller.isPlayingMusic()).isFalse();
            short[] drain = new short[4096 * 2];
            for (int i = 0; i < 16; i++) {
                controller.mixNextChunkForTesting(drain, 4096);
            }
            short[] silent = new short[256 * 2];
            controller.mixNextChunkForTesting(silent, 256);
            assertThat(nonZeroSampleCount(silent)).isZero();

            controller.playSfx(mediaSet, "sat1");
            short[] sfxPcm = new short[512 * 2];
            controller.mixNextChunkForTesting(sfxPcm, 512);
            assertThat(nonZeroSampleCount(sfxPcm)).isPositive();

            // Disabling effects suppresses subsequent SFX triggers.
            for (int i = 0; i < 6; i++) {
                controller.mixNextChunkForTesting(drain, 4096);
            }
            controller.setSoundFxEnabled(false);
            controller.playSfx(mediaSet, "research");
            short[] suppressed = new short[256 * 2];
            controller.mixNextChunkForTesting(suppressed, 256);
            assertThat(nonZeroSampleCount(suppressed)).isZero();

            // Re-enable SFX, start music, and confirm AudioPreferences muted zeros output while preserving active
            // track.
            controller.setSoundFxEnabled(true);
            assertThat(controller.selectMusicTrack(mediaSet, 1)).isTrue();
            controller.applyPreferences(AudioPreferences.builder()
                    .musicVolume(100)
                    .effectsVolume(100)
                    .muted(true)
                    .build());
            assertThat(controller.activeTrackNumber()).isEqualTo(1);
            assertThat(controller.isPlayingMusic()).isTrue();
            short[] mutedChunk = new short[256 * 2];
            controller.mixNextChunkForTesting(mutedChunk, 256);
            assertThat(nonZeroSampleCount(mutedChunk)).isZero();

            // Unmuting resumes non-zero music playback immediately.
            controller.applyPreferences(AudioPreferences.builder()
                    .musicVolume(100)
                    .effectsVolume(100)
                    .muted(false)
                    .build());
            short[] resumedChunk = new short[512 * 2];
            controller.mixNextChunkForTesting(resumedChunk, 512);
            assertThat(nonZeroSampleCount(resumedChunk)).isPositive();

            assertThatThrownBy(() -> controller.mixNextChunkForTesting(new short[10], 8))
                    .isInstanceOf(IllegalArgumentException.class);
        } finally {
            controller.close();
        }
    }

    @Test
    @DisplayName(
            "Audio device thread streams PCM and recoverable write failures mute backend without altering campaign projection")
    void recoverableAudioWriteFailureMutesBackendWithoutImpactingCampaignProjection() throws Exception {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var session = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                77L,
                SaveStorage.unavailable());
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenNewGameSetup()));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.AdvanceFromNewGameSetup()));
        session.gateway()
                .submit(CommandEnvelope.of(
                        session.sessionId(), CommandSource.HEADLESS, new GameCommand.SelectHero(HeroId.HERO_ONE)));
        SessionProjection baselineProjection = session.projection();

        MediaAdmissionResult admission = MediaAdmission.admit(floppyDir, MediaManifestLoader.loadDefault());
        AdmittedMediaSet mediaSet = ((MediaAdmissionResult.Admitted) admission).mediaSet();

        var writesObserved = new AtomicInteger();
        var disposedCalled = new AtomicBoolean();
        var firstWriteDone = new CountDownLatch(1);
        var fakeDevice = new AudioDevice() {
            @Override
            public boolean isMono() {
                return false;
            }

            @Override
            public void writeSamples(short[] samples, int offset, int numSamples) {
                int count = writesObserved.incrementAndGet();
                firstWriteDone.countDown();
                if (count >= 2) {
                    throw new IllegalStateException("Simulated ALSA device disconnect");
                }
            }

            @Override
            public void writeSamples(float[] samples, int offset, int numSamples) {}

            @Override
            public int getLatency() {
                return 1024;
            }

            @Override
            public void dispose() {
                disposedCalled.set(true);
            }

            @Override
            public void setVolume(float volume) {}

            @Override
            public void pause() {}

            @Override
            public void resume() {}
        };

        var controller = new DesktopAudioController(new MediaRoleRepository(), (rateHz, isMono) -> {
            assertThat(rateHz).isEqualTo(DesktopAudioController.SAMPLE_RATE_HZ);
            assertThat(isMono).isFalse();
            return fakeDevice;
        });
        try {
            controller.selectMusicTrack(mediaSet, 1);
            assertThat(firstWriteDone.await(3, TimeUnit.SECONDS)).isTrue();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while ((controller.isBackendEnabled() || controller.isAudioLoopRunningForTesting())
                    && System.nanoTime() < deadline) {
                Thread.sleep(10L);
            }
            assertThat(controller.isBackendEnabled()).isFalse();
            assertThat(controller.isAudioLoopRunningForTesting()).isFalse();
            assertThat(writesObserved.get()).isGreaterThanOrEqualTo(2);

            // Campaign projection and session health remain completely untouched by audio hardware fault.
            SessionProjection afterFault = session.projection();
            assertThat(afterFault.revision()).isEqualTo(baselineProjection.revision());
            assertThat(afterFault.health()).isEqualTo(SessionHealth.HEALTHY);
            assertThat(afterFault).isEqualTo(baselineProjection);
        } finally {
            controller.close();
        }
        assertThat(disposedCalled.get()).isTrue();
    }

    @Test
    @DisplayName("Audio controller ignores non-audio colony/opening media recipes safely without rejecting gameplay")
    void incompleteMediaRecipeSafelyNoOpsAudioPlayback() {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        MediaAdmissionResult opening = MediaAdmission.admit(floppyDir, withoutAudio());
        AdmittedMediaSet colonySet = ((MediaAdmissionResult.Admitted) opening).mediaSet();

        var controller = new DesktopAudioController(new MediaRoleRepository(), (_, _) -> {
            throw new AssertionError("Should not allocate hardware device when track is absent");
        });
        try {
            assertThat(controller.selectMusicTrack(colonySet, 1)).isFalse();
            controller.playSfx(colonySet, "research");
            assertThat(controller.activeTrackNumber()).isZero();
            assertThat(controller.isPlayingMusic()).isFalse();
        } finally {
            controller.close();
        }
    }

    @Test
    @DisplayName("playTypewriterChirp loads KIIRO.SMP on a single-voice channel without evicting regular SFX")
    void playTypewriterChirpUsesSingleVoiceKiiroAndPreservesRegularSfx() {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        var admission = MediaAdmission.admit(floppyDir, MediaManifestLoader.loadDefault());
        AdmittedMediaSet mediaSet = ((MediaAdmissionResult.Admitted) admission).mediaSet();
        var controller = DesktopAudioController.forSynchronousMixingTest(new MediaRoleRepository());
        try {
            controller.applyPreferences(AudioPreferences.builder()
                    .musicVolume(80)
                    .effectsVolume(100)
                    .muted(false)
                    .build());
            controller.playSfx(mediaSet, "welcome");
            controller.playTypewriterChirp(mediaSet);
            controller.playTypewriterChirp(mediaSet);

            assertThat(controller.hasActiveTypewriterVoiceForTesting()).isTrue();
            assertThat(controller.sfxHistoryForTesting()).containsExactly("welcome", "kiiro", "kiiro");
            // One regular voice + one replaced typewriter voice (single-voice restart without stacking)
            assertThat(controller.activeVoiceCountForTesting()).isEqualTo(2);
        } finally {
            controller.close();
        }
    }

    @Test
    @DisplayName("tickSpaceLocalAmbient waits while SFX is active, avoids consecutive repeats, and stops cleanly")
    void spaceLocalAmbientWaitsForIdlePlaysNonRepeatingLocalSamplesAndStopsCleanly() {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        var admission = MediaAdmission.admit(floppyDir, MediaManifestLoader.loadDefault());
        AdmittedMediaSet mediaSet = ((MediaAdmissionResult.Admitted) admission).mediaSet();
        var controller = DesktopAudioController.forSynchronousMixingTest(new MediaRoleRepository());
        try {
            // Missing LOCAL*.SMP on audio-stripped recipe leaves lastPubAmbientIndex unmodified.
            AdmittedMediaSet colonyOnly =
                    ((MediaAdmissionResult.Admitted) MediaAdmission.admit(floppyDir, withoutAudio())).mediaSet();
            controller.applyPreferences(AudioPreferences.builder()
                    .musicVolume(80)
                    .effectsVolume(100)
                    .muted(false)
                    .build());
            controller.tickSpaceLocalAmbient(colonyOnly);
            assertThat(controller.lastPubAmbientIndexForTesting()).isZero();
            assertThat(controller.sfxHistoryForTesting()).isEmpty();

            controller.playSfx(mediaSet, "local");
            controller.tickSpaceLocalAmbient(mediaSet);
            assertThat(controller.hasActiveAmbientVoiceForTesting()).isFalse();
            assertThat(controller.sfxHistoryForTesting()).containsExactly("local");

            controller.clearSfxHistoryForTesting();
            String previous = "";
            Set<String> seen = new HashSet<>();
            for (int i = 0; i < 12; i++) {
                controller.drainVoicesForTesting();
                controller.tickSpaceLocalAmbient(mediaSet);
                assertThat(controller.hasActiveAmbientVoiceForTesting()).isTrue();
                List<String> history = controller.sfxHistoryForTesting();
                assertThat(history).hasSize(i + 1);
                String picked = history.getLast();
                assertThat(picked).matches("local[1-8]");
                assertThat(picked).isNotEqualTo(previous);
                previous = picked;
                seen.add(picked);
            }
            assertThat(seen.size()).isGreaterThanOrEqualTo(2);

            controller.playSfx(mediaSet, "talk");
            controller.stopAmbientSfx();
            assertThat(controller.hasActiveAmbientVoiceForTesting()).isFalse();
            assertThat(controller.activeVoiceCountForTesting()).isEqualTo(1);

            // Disabling effects mid-playback must still advance and drain active voices instead of trapping them.
            controller.setSoundFxEnabled(false);
            short[] sfxOffChunk = new short[4096 * 2];
            for (int i = 0; i < 20 && controller.activeVoiceCountForTesting() > 0; i++) {
                controller.mixNextChunkForTesting(sfxOffChunk, 4096);
            }
            assertThat(controller.activeVoiceCountForTesting()).isZero();
            assertThat(nonZeroSampleCount(sfxOffChunk)).isZero();
        } finally {
            controller.close();
        }
    }

    @Test
    @DisplayName(
            "Entry Menu plays CHOISE.SPD with hero voice held, Hero Selection unmutes voice, New Game plays Track 1, and ReturnToEntryMenu restores CHOISE.SPD")
    void entryMenuPlaysChoiseAndCampaignStartsTrackOne(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults()
                .withDefaultImprovements(ImprovementSelections.allOff())
                .withMediaDirectory(floppyDir);
        var session = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                new FileSaveStorage(tempDir));
        AudioDevice noOpDevice = new NoOpAudioDevice();
        var app = DesktopApplication.builder(session, prefs, PreferencesPersistence.ephemeral())
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> noOpDevice)
                .build();
        try {
            assertThat(app.audioController().isBackendEnabled()).isTrue();
            assertThat(app.audioController().activeTrackNumber()).isZero();
            assertThat(app.audioController().activeMusicPath()).isEqualTo(DesktopAudioController.ENTRY_MENU_MUSIC_PATH);
            assertThat(app.audioController().isPlayingMusic()).isTrue();
            assertThat(app.audioController().isHeroVoiceHeld()).isTrue();

            // Opening Entry Disk switches from CHOISE.SPD to persisted Music 1 (tray closed); returning to Entry Menu
            // restores CHOISE.SPD with hero voice held.
            var setupClick = DesktopUiLayout.newGameSetup(1000, 700).nextButton();
            clickSceneForTest(app, 160, 96);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_DISK);
            assertThat(app.audioController().activeTrackNumber()).isEqualTo(1);
            assertThat(app.audioController().activeMusicPath()).isEqualTo("ANIM/MAIN1.SPD");
            assertThat(app.uiState().diskMusicTrack()).isEqualTo(1);
            app.dispatchFromUi(new GameCommand.ReturnToEntryMenu());
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);
            assertThat(app.audioController().activeTrackNumber()).isZero();
            assertThat(app.audioController().activeMusicPath()).isEqualTo(DesktopAudioController.ENTRY_MENU_MUSIC_PATH);
            assertThat(app.audioController().isPlayingMusic()).isTrue();
            assertThat(app.audioController().isHeroVoiceHeld()).isTrue();

            // Start New Game -> Setup keeps CHOISE.SPD seamless; Hero Selection unmutes sample 6; Hero 1 starts Track
            // 1.
            short[] advanceChoise = new short[2048 * 2];
            app.audioController().mixNextChunkForTesting(advanceChoise, 2048);
            clickSceneForTest(app, 160, 62);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.NEW_GAME_SETUP);
            assertThat(app.audioController().activeMusicPath()).isEqualTo(DesktopAudioController.ENTRY_MENU_MUSIC_PATH);
            assertThat(app.audioController().isHeroVoiceHeld()).isTrue();

            app.processPointerObservation(
                    PointerButtons.LEFT_BUTTON_BIT, false, setupClick.centreX(), setupClick.centreY(), 1000, 700);
            app.processPointerObservation(0, false, setupClick.centreX(), setupClick.centreY(), 1000, 700);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.HERO_SELECTION);
            assertThat(app.audioController().activeTrackNumber()).isZero();
            assertThat(app.audioController().activeMusicPath()).isEqualTo(DesktopAudioController.ENTRY_MENU_MUSIC_PATH);
            assertThat(app.audioController().isPlayingMusic()).isTrue();
            assertThat(app.audioController().isHeroVoiceHeld()).isFalse();

            clickSceneForTest(app, 240, 100);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(app.audioController().activeTrackNumber()).isEqualTo(1);
            assertThat(app.audioController().activeMusicPath()).isEqualTo("ANIM/MAIN1.SPD");
            assertThat(app.audioController().isPlayingMusic()).isTrue();
            assertThat(app.uiState().diskMusicTrack()).isEqualTo(1);

            // Dismiss hero confirmation splash before opening Campaign Disk via top chrome.
            clickSceneForTest(app, 160, 100);
            assertThat(app.uiState().heroConfirmationSplash()).isNull();

            // Entering Campaign Disk immediately shows Music Track 1 lit with tray closed (frame 0).
            clickSceneForTest(app, 304, 16);
            clickSceneForTest(app, 168, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            assertThat(app.uiState().diskMusicTrack()).isEqualTo(1);
            assertThat(app.uiState().diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.IDLE_CLOSED);
            assertThat(app.uiState().isDiskTrayAnimating()).isFalse();
            assertThat(app.uiState().diskTrayFrameIndex()).isZero();

            // Stopping music keeps music off across Command Room navigation.
            clickSceneForTest(app, 290, 175);
            assertThat(app.audioController().activeTrackNumber()).isZero();
            for (int t = 0; t < 200 && app.uiState().isDiskTrayAnimating(); t++) {
                app.stepAnimationFrameForTesting();
            }
            clickSceneForTest(app, 24, 16);
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(app.audioController().activeTrackNumber()).isZero();
            clickSceneForTest(app, 168, 16);
            assertThat(app.uiState().diskMusicTrack()).isZero();
            assertThat(app.uiState().diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.IDLE_OPEN);

            // Re-enable Music 1, verify re-clicking already-active Music 1 emits "x" + button press WITHOUT resetting
            // stream or reopening tray.
            clickSceneForTest(app, 281, 161);
            for (int t = 0; t < 200 && app.uiState().isDiskTrayAnimating(); t++) {
                app.stepAnimationFrameForTesting();
            }
            short[] advancePcm = new short[2048 * 2];
            app.audioController().mixNextChunkForTesting(advancePcm, 2048);
            var expectedNextController = new DesktopAudioController(new MediaRoleRepository(), (_, _) -> noOpDevice);
            // Measure track identity continuity and ensure re-click preserves live playback without restarting:
            app.audioController().clearSfxHistoryForTesting();
            clickSceneForTest(app, 281, 161);
            assertThat(app.audioController().sfxHistoryForTesting()).contains("x");
            assertThat(app.uiState().diskPressedButton()).isEqualTo(1);
            assertThat(app.uiState().isDiskTrayAnimating()).isFalse();
            assertThat(app.uiState().diskMusicTrack()).isEqualTo(1);
            // Stream continued from frame 2048 rather than restarting at beat 0:
            short[] freshStartPcm = new short[256 * 2];
            short[] continuedPcm = new short[256 * 2];
            expectedNextController.selectMusicTrack(
                    ((MediaAdmissionResult.Admitted) MediaAdmission.admit(floppyDir, MediaManifestLoader.loadDefault()))
                            .mediaSet(),
                    1);
            expectedNextController.mixNextChunkForTesting(freshStartPcm, 256);
            app.audioController().mixNextChunkForTesting(continuedPcm, 256);
            expectedNextController.close();
            assertThat(continuedPcm).isNotEqualTo(freshStartPcm);

            // Save slot 1 so Entry Disk Load tests below have an occupied manual slot.
            var saveOut =
                    app.dispatchFromUi(new GameCommand.RequestSave(SaveSlot.ManualSlot.MIN_SLOT, "audio-test-save-1"));
            assertThat(saveOut.status()).isEqualTo(CommandStatus.APPLIED);
            app.dispatchFromUi(new GameCommand.ReturnToCommandRoom());
        } finally {
            app.dispose();
        }

        // Loading a saved campaign from Entry Disk (Descriptor 38) starts Music Track 1 by default unless stopped.
        var loadSession = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs.withDefaultImprovements(ImprovementSelections.allOff().with(Improvement.KEYBOARD_INPUT, true)),
                MediaManifestLoader.loadDefault(),
                new FileSaveStorage(tempDir));
        var loadApp = DesktopApplication.builder(loadSession, prefs, PreferencesPersistence.ephemeral())
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> noOpDevice)
                .build();
        try {
            clickSceneForTest(loadApp, 160, 96);
            assertThat(loadSession.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_DISK);
            clickSceneForTest(loadApp, 16, 67); // select slot 1
            loadApp.dispatchFromUi(new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)));
            assertThat(loadSession.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(loadApp.audioController().activeTrackNumber()).isEqualTo(1);
            assertThat(loadApp.uiState().diskMusicTrack()).isEqualTo(1);
        } finally {
            loadApp.dispose();
        }

        // If the player explicitly clicked Stop music on Entry Disk before Load, respect Track 0.
        var stoppedSession = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                new FileSaveStorage(tempDir));
        var stoppedApp = DesktopApplication.builder(stoppedSession, prefs, PreferencesPersistence.ephemeral())
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> noOpDevice)
                .build();
        try {
            clickSceneForTest(stoppedApp, 160, 96);
            assertThat(stoppedSession.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_DISK);
            assertThat(stoppedApp.audioController().activeTrackNumber()).isEqualTo(1);
            clickSceneForTest(stoppedApp, 290, 175); // explicit Stop on Entry Disk
            assertThat(stoppedApp.preferredMusicTrack()).isZero();
            stoppedApp.dispatchFromUi(new GameCommand.LoadSave(new SaveSlot.ManualSlot(1)));
            assertThat(stoppedSession.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(stoppedApp.audioController().activeTrackNumber()).isZero();
            assertThat(stoppedApp.audioController().isPlayingMusic()).isFalse();
        } finally {
            stoppedApp.dispose();
        }

        // Starting under an audio-stripped recipe (no ANIM/CHOISE.SPD or MAIN1.SPD) must keep track 0 without failing
        // or saving.
        var colonySession = PlaySession.create(
                catalogue, NewGameSeedLoader.loadStandard(catalogue), prefs, withoutAudio(), SaveStorage.unavailable());
        var colonyApp = DesktopApplication.builder(colonySession, prefs, PreferencesPersistence.ephemeral())
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> noOpDevice)
                .build();
        try {
            assertThat(colonyApp.audioController().isPlayingMusic()).isFalse();
            clickSceneForTest(colonyApp, 160, 62);
            var colonySetup = DesktopUiLayout.newGameSetup(1000, 700).nextButton();
            colonyApp.processPointerObservation(
                    PointerButtons.LEFT_BUTTON_BIT, false, colonySetup.centreX(), colonySetup.centreY(), 1000, 700);
            colonyApp.processPointerObservation(0, false, colonySetup.centreX(), colonySetup.centreY(), 1000, 700);
            clickSceneForTest(colonyApp, 240, 100);
            assertThat(colonySession.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(colonyApp.audioController().activeTrackNumber()).isZero();
            assertThat(colonyApp.uiState().diskMusicTrack()).isZero();

            // Open Campaign Disk fallback check on audio-stripped recipe
            clickSceneForTest(colonyApp, 160, 100); // dismiss hero splash
            clickSceneForTest(colonyApp, 304, 16);
            clickSceneForTest(colonyApp, 168, 16);
            assertThat(colonySession.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            colonyApp.audioController().clearSfxHistoryForTesting();
            clickSceneForTest(colonyApp, 281, 161);
            assertThat(colonyApp.audioController().sfxHistoryForTesting()).isEmpty();
            assertThat(colonyApp.uiState().diskPressedButton()).isEqualTo(1);
            assertThat(colonyApp.audioController().activeTrackNumber()).isZero();
            assertThat(colonyApp.uiState().diskMusicTrack()).isZero();
            assertThat(colonyApp.preferredMusicTrack()).isEqualTo(AudioPreferences.TRACK_ONE);
            clickSceneForTest(colonyApp, 290, 175);
            assertThat(colonyApp.preferredMusicTrack()).isEqualTo(AudioPreferences.TRACK_ONE);
        } finally {
            colonyApp.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName(
            "Chosen campaign music track persists in preferences.json across restarts, Entry Disk loads, and new games without clobbering on Entry Menu")
    void chosenMusicTrackPersistsInPreferencesAcrossRestartsLoadsAndNewGames(
            String editionName, Path mediaDir, @TempDir Path tempDir) {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        Path prefFile = tempDir.resolve("config/preferences.json");
        var store = new PreferencesStore(prefFile);
        Path savesDir = tempDir.resolve("saves");
        ApplicationPreferences initialPrefs = ApplicationPreferences.defaults().withMediaDirectory(mediaDir);
        store.save(initialPrefs);
        AudioDevice noOpDevice = new NoOpAudioDevice();

        // Session 1: Create save slot 1 and select Music 2 -> persists schemaVersion 1 & musicTrack 2 on disk.
        var session1 = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                store.load(),
                MediaManifestLoader.loadDefault(),
                new FileSaveStorage(savesDir));
        var app1 = DesktopApplication.builder(session1, store.load(), store)
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> noOpDevice)
                .build();
        try {
            assertThat(app1.audioController().activeMusicPath())
                    .isEqualTo(DesktopAudioController.ENTRY_MENU_MUSIC_PATH);
            assertThat(app1.audioController().isHeroVoiceHeld()).isTrue();
            clickSceneForTest(app1, 160, 62);
            var nextBtn = DesktopUiLayout.newGameSetup(1000, 700).nextButton();
            app1.processPointerObservation(
                    PointerButtons.LEFT_BUTTON_BIT, false, nextBtn.centreX(), nextBtn.centreY(), 1000, 700);
            app1.processPointerObservation(0, false, nextBtn.centreX(), nextBtn.centreY(), 1000, 700);
            assertThat(app1.audioController().activeMusicPath())
                    .isEqualTo(DesktopAudioController.ENTRY_MENU_MUSIC_PATH);
            assertThat(app1.audioController().isHeroVoiceHeld()).isFalse();

            clickSceneForTest(app1, 240, 100);
            clickSceneForTest(app1, 160, 100);
            clickSceneForTest(app1, 304, 16);
            clickSceneForTest(app1, 168, 16);
            clickSceneForTest(app1, 297, 160); // Music 2
            assertThat(app1.audioController().activeTrackNumber()).isEqualTo(2);
            assertThat(store.load().audio().musicTrack()).isEqualTo(2);
            var saveOut = app1.dispatchFromUi(new GameCommand.RequestSave(1, "track2-save"));
            assertThat(saveOut.status()).isEqualTo(CommandStatus.APPLIED);
        } finally {
            app1.dispose();
        }

        // Session 2 (cold restart): Entry Menu plays CHOISE.SPD, Entry Disk + ReturnToEntryMenu + New Game restore
        // Music 2 without clobbering preferences.json.
        ApplicationPreferences restartedPrefs = store.load();
        assertThat(restartedPrefs.audio().musicTrack()).isEqualTo(2);
        var session2 = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                restartedPrefs,
                MediaManifestLoader.loadDefault(),
                new FileSaveStorage(savesDir));
        var app2 = DesktopApplication.builder(session2, restartedPrefs, store)
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> noOpDevice)
                .build();
        try {
            assertThat(app2.audioController().activeMusicPath())
                    .isEqualTo(DesktopAudioController.ENTRY_MENU_MUSIC_PATH);
            assertThat(app2.audioController().isPlayingMusic()).isTrue();
            assertThat(app2.audioController().isHeroVoiceHeld()).isTrue();

            clickSceneForTest(app2, 160, 96);
            assertThat(session2.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_DISK);
            assertThat(app2.audioController().activeTrackNumber()).isEqualTo(2);
            assertThat(app2.audioController().activeMusicPath()).isEqualTo("ANIM/MAIN2.SPD");
            assertThat(app2.uiState().diskMusicTrack()).isEqualTo(2);
            assertThat(app2.uiState().diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.IDLE_CLOSED);

            // Returning from Entry Disk restores CHOISE.SPD while preserving musicTrack == 2 on disk.
            app2.dispatchFromUi(new GameCommand.ReturnToEntryMenu());
            assertThat(session2.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);
            assertThat(app2.audioController().activeMusicPath())
                    .isEqualTo(DesktopAudioController.ENTRY_MENU_MUSIC_PATH);
            assertThat(app2.audioController().isHeroVoiceHeld()).isTrue();
            assertThat(store.load().audio().musicTrack()).isEqualTo(2);

            // Starting a New Game starts Music 2 automatically.
            clickSceneForTest(app2, 160, 62);
            var nextBtn = DesktopUiLayout.newGameSetup(1000, 700).nextButton();
            app2.processPointerObservation(
                    PointerButtons.LEFT_BUTTON_BIT, false, nextBtn.centreX(), nextBtn.centreY(), 1000, 700);
            app2.processPointerObservation(0, false, nextBtn.centreX(), nextBtn.centreY(), 1000, 700);
            assertThat(app2.audioController().activeMusicPath())
                    .isEqualTo(DesktopAudioController.ENTRY_MENU_MUSIC_PATH);
            assertThat(app2.audioController().isHeroVoiceHeld()).isFalse();
            clickSceneForTest(app2, 240, 100);
            assertThat(session2.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(app2.audioController().activeTrackNumber()).isEqualTo(2);
            assertThat(app2.audioController().activeMusicPath()).isEqualTo("ANIM/MAIN2.SPD");
        } finally {
            app2.dispose();
        }

        // Session 2b (cold restart): Entry Disk -> Advance stream -> LoadSave continues MAIN2.SPD
        // seamlessly without restarting, then Stop music persists 0.
        var session2b = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                store.load(),
                MediaManifestLoader.loadDefault(),
                new FileSaveStorage(savesDir));
        var app2b = DesktopApplication.builder(session2b, store.load(), store)
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> noOpDevice)
                .build();
        try {
            clickSceneForTest(app2b, 160, 96);
            assertThat(session2b.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_DISK);
            assertThat(app2b.audioController().activeTrackNumber()).isEqualTo(2);
            short[] advancePcm = new short[2048 * 2];
            app2b.audioController().mixNextChunkForTesting(advancePcm, 2048);

            clickSceneForTest(app2b, 60, 66);
            clickSceneForTest(app2b, 24, 16);
            assertThat(session2b.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(app2b.audioController().activeTrackNumber()).isEqualTo(2);
            assertThat(app2b.audioController().activeMusicPath()).isEqualTo("ANIM/MAIN2.SPD");

            var refFresh = new DesktopAudioController(new MediaRoleRepository(), (_, _) -> noOpDevice);
            AdmittedMediaSet mediaSet2 = session2b.admittedMediaSet().orElseThrow();
            refFresh.selectMusicTrack(mediaSet2, 2);
            short[] freshPcm = new short[256 * 2];
            short[] continuedPcm = new short[256 * 2];
            refFresh.mixNextChunkForTesting(freshPcm, 256);
            app2b.audioController().mixNextChunkForTesting(continuedPcm, 256);
            refFresh.close();
            assertThat(continuedPcm).isNotEqualTo(freshPcm);

            clickSceneForTest(app2b, 160, 100);
            clickSceneForTest(app2b, 304, 16);
            clickSceneForTest(app2b, 168, 16);
            clickSceneForTest(app2b, 290, 175);
            assertThat(store.load().audio().musicTrack()).isZero();
        } finally {
            app2b.dispose();
        }

        // Session 3 (cold restart after Stop music): Entry Menu, Entry Disk (IDLE_OPEN), and Load remain silent
        // cleanly.
        ApplicationPreferences stoppedPrefs = store.load();
        assertThat(stoppedPrefs.audio().musicTrack()).isZero();
        var session3 = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                stoppedPrefs,
                MediaManifestLoader.loadDefault(),
                new FileSaveStorage(savesDir));
        var app3 = DesktopApplication.builder(session3, stoppedPrefs, store)
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> noOpDevice)
                .build();
        try {
            assertThat(app3.audioController().isPlayingMusic()).isFalse();
            assertThat(app3.audioController().activeTrackNumber()).isZero();

            clickSceneForTest(app3, 160, 96);
            assertThat(session3.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_DISK);
            assertThat(app3.audioController().isPlayingMusic()).isFalse();
            assertThat(app3.uiState().diskMusicTrack()).isZero();
            assertThat(app3.uiState().diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.IDLE_OPEN);

            clickSceneForTest(app3, 60, 66);
            clickSceneForTest(app3, 24, 16);
            assertThat(session3.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(app3.audioController().isPlayingMusic()).isFalse();
        } finally {
            app3.dispose();
        }

        // Session 3b (cold restart after Stop music): New Game Setup -> Hero Selection -> Command Room stay silent.
        var session3b = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                store.load(),
                MediaManifestLoader.loadDefault(),
                new FileSaveStorage(savesDir));
        var app3b = DesktopApplication.builder(session3b, store.load(), store)
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> noOpDevice)
                .build();
        try {
            assertThat(app3b.audioController().isPlayingMusic()).isFalse();
            clickSceneForTest(app3b, 160, 62);
            var nextBtn = DesktopUiLayout.newGameSetup(1000, 700).nextButton();
            app3b.processPointerObservation(
                    PointerButtons.LEFT_BUTTON_BIT, false, nextBtn.centreX(), nextBtn.centreY(), 1000, 700);
            app3b.processPointerObservation(0, false, nextBtn.centreX(), nextBtn.centreY(), 1000, 700);
            assertThat(app3b.audioController().isPlayingMusic()).isFalse();
            clickSceneForTest(app3b, 240, 100);
            assertThat(session3b.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(app3b.audioController().isPlayingMusic()).isFalse();
        } finally {
            app3b.dispose();
        }
    }

    @Test
    @DisplayName(
            "Audio device init failure rolls back playback state cleanly, Disk track buttons do not animate or persist when disabled, and corrupt preferences files stay untouched")
    void disabledOrFailedAudioAndUntrustedPreferencesPreserveStateAndDiskFile(@TempDir Path tempDir)
            throws IOException {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();

        // 1. Hardware init failure in production-like DesktopAudioController rolls back music and skips voice queue.
        MediaAdmissionResult surveyAdmit = MediaAdmission.admit(floppyDir, MediaManifestLoader.loadDefault());
        AdmittedMediaSet surveySet = ((MediaAdmissionResult.Admitted) surveyAdmit).mediaSet();
        var failingDeviceController = new DesktopAudioController(new MediaRoleRepository(), (_, _) -> {
            throw new IllegalStateException("Simulated missing OpenAL hardware");
        });
        try {
            assertThat(failingDeviceController.playEntryMenuMusic(surveySet, true))
                    .isFalse();
            assertThat(failingDeviceController.isBackendEnabled()).isFalse();
            assertThat(failingDeviceController.isPlayingMusic()).isFalse();
            assertThat(failingDeviceController.activeTrackNumber()).isZero();
            assertThat(failingDeviceController.activeMusicPath()).isEmpty();
            assertThat(failingDeviceController.selectMusicTrack(surveySet, 2)).isFalse();
            assertThat(failingDeviceController.isPlayingMusic()).isFalse();
            failingDeviceController.playSfx(surveySet, "x");
            assertThat(failingDeviceController.activeVoiceCountForTesting()).isZero();
        } finally {
            failingDeviceController.close();
        }

        // 2. DesktopApplication with failing AudioDevice leaves Disk Music buttons gated (press-only, tray IDLE_OPEN,
        // no persistence).
        Path prefFile = tempDir.resolve("config/preferences.json");
        var store = new PreferencesStore(prefFile);
        ApplicationPreferences prefsWithTrack1 =
                ApplicationPreferences.defaults().withMediaDirectory(floppyDir);
        store.save(prefsWithTrack1);

        var failedSession = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefsWithTrack1,
                MediaManifestLoader.loadDefault(),
                SaveStorage.unavailable());
        var failedApp = DesktopApplication.builder(failedSession, prefsWithTrack1, store)
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> {
                    throw new IllegalStateException("Audio device init error");
                })
                .build();
        try {
            assertThat(failedApp.audioController().isBackendEnabled()).isFalse();
            assertThat(failedApp.audioController().isPlayingMusic()).isFalse();
            assertThat(failedApp.audioController().activeTrackNumber()).isZero();
            clickSceneForTest(failedApp, 160, 96);
            assertThat(failedSession.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_DISK);
            clickSceneForTest(failedApp, 297, 160); // Music 2 while backend failed
            assertThat(failedApp.uiState().diskPressedButton()).isEqualTo(2);
            assertThat(failedApp.uiState().isDiskTrayAnimating()).isFalse();
            assertThat(failedApp.uiState().diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.IDLE_OPEN);
            assertThat(failedApp.audioController().activeTrackNumber()).isZero();
            assertThat(store.load().audio().musicTrack()).isEqualTo(AudioPreferences.TRACK_ONE);
        } finally {
            failedApp.dispose();
        }

        // 3. DesktopLauncher quarantines invalid regular preferences.json and allows subsequent saves to persist.
        String corruptJson = "{ \"schemaVersion\" : 99 }\n";
        Files.writeString(prefFile, corruptJson, StandardCharsets.UTF_8);
        var loadedCorrupt = DesktopLauncher.loadBasePreferences(store);
        assertThat(loadedCorrupt.untrustedExistingFile()).isFalse();
        assertThat(store.load()).isEqualTo(ApplicationPreferences.defaults());
        try (var children = Files.list(prefFile.getParent())) {
            var backups = children.filter(p -> p.getFileName().toString().startsWith("preferences.json.invalid-"))
                    .toList();
            assertThat(backups).hasSize(1);
            assertThat(Files.readString(backups.getFirst(), StandardCharsets.UTF_8))
                    .isEqualTo(corruptJson);
        }
        var corruptSession = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                loadedCorrupt.preferences().withMediaDirectory(floppyDir),
                MediaManifestLoader.loadDefault(),
                19L,
                SaveStorage.unavailable());
        var launcherApp = DesktopApplication.launcherBuilder(corruptSession, loadedCorrupt, store)
                .build();
        try {
            launcherApp.persistPreferredMusicTrack(AudioPreferences.TRACK_TWO);
            assertThat(launcherApp.preferredMusicTrack()).isEqualTo(AudioPreferences.TRACK_TWO);
            launcherApp.persistPreferredMusicFormat(MusicFormat.FM);
            assertThat(launcherApp.preferredMusicFormat()).isEqualTo(MusicFormat.FM);
            assertThat(store.load().audio().musicTrack()).isEqualTo(AudioPreferences.TRACK_TWO);
            assertThat(store.load().audio().musicFormat()).isEqualTo(MusicFormat.FM);
        } finally {
            launcherApp.dispose();
        }

        // 4. Unreadable/non-regular preferences path stays preserved and blocks writes.
        Path dirPrefFile = tempDir.resolve("dir-prefs.json");
        Files.createDirectories(dirPrefFile);
        var dirStore = new PreferencesStore(dirPrefFile);
        var loadedUntrusted = DesktopLauncher.loadBasePreferences(dirStore);
        assertThat(loadedUntrusted.untrustedExistingFile()).isTrue();
        var untrustedSession = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                loadedUntrusted.preferences().withMediaDirectory(floppyDir),
                MediaManifestLoader.loadDefault(),
                19L,
                SaveStorage.unavailable());
        var untrustedApp = DesktopApplication.launcherBuilder(untrustedSession, loadedUntrusted, dirStore)
                .build();
        try {
            untrustedApp.persistPreferredMusicTrack(AudioPreferences.TRACK_TWO);
            assertThat(untrustedApp.preferredMusicTrack()).isEqualTo(AudioPreferences.TRACK_TWO);
            assertThat(Files.isDirectory(dirPrefFile)).isTrue();
        } finally {
            untrustedApp.dispose();
        }
    }

    @Test
    @DisplayName("Colony-only media recipe stays silent on Entry Menu and Entry Disk")
    void colonyOnlyMediaRecipeStaysSilentOnEntryMenuAndEntryDisk(@TempDir Path tempDir) {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var colonySession = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ApplicationPreferences.defaults().withMediaDirectory(tempDir.resolve("missing")),
                withoutAudio(),
                SaveStorage.unavailable());
        var colonyApp = DesktopApplication.builder(
                        colonySession, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral())
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> new NoOpAudioDevice())
                .build();
        try {
            assertThat(colonyApp.audioController().isPlayingMusic()).isFalse();
            colonySession
                    .gateway()
                    .submit(CommandEnvelope.of(
                            colonySession.sessionId(),
                            CommandSource.HEADLESS,
                            new GameCommand.SelectMediaDirectory(floppyDir)));
            colonyApp.renderCpuFrameForTesting();
            assertThat(colonySession.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);
            assertThat(colonyApp.audioController().isPlayingMusic()).isFalse();

            clickSceneForTest(colonyApp, 160, 96);
            assertThat(colonySession.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_DISK);
            assertThat(colonyApp.audioController().isPlayingMusic()).isFalse();
        } finally {
            colonyApp.dispose();
        }
    }

    @Test
    @DisplayName("Opening media bootstrap stops Entry Menu music and cancelling resumes held choice track")
    void openingMediaBootstrapStopsEntryMusicAndCancellingResumesHeldChoiceTrack() {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        var prefs = ApplicationPreferences.defaults().withMediaDirectory(floppyDir);
        var session = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                prefs,
                MediaManifestLoader.loadDefault(),
                SaveStorage.unavailable());
        var app = DesktopApplication.builder(session, prefs, PreferencesPersistence.ephemeral())
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> new NoOpAudioDevice())
                .build();
        try {
            assertThat(app.audioController().isPlayingMusic()).isTrue();
            assertThat(app.audioController().activeMusicPath()).isEqualTo(DesktopAudioController.ENTRY_MENU_MUSIC_PATH);
            assertThat(app.audioController().isHeroVoiceHeld()).isTrue();

            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.OpenMediaSelection()));
            app.renderCpuFrameForTesting();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);
            assertThat(app.audioController().isPlayingMusic()).isFalse();

            session.gateway()
                    .submit(CommandEnvelope.of(
                            session.sessionId(), CommandSource.HEADLESS, new GameCommand.CancelMediaSelection()));
            app.renderCpuFrameForTesting();
            assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);
            assertThat(app.audioController().isPlayingMusic()).isTrue();
            assertThat(app.audioController().activeMusicPath()).isEqualTo(DesktopAudioController.ENTRY_MENU_MUSIC_PATH);
            assertThat(app.audioController().isHeroVoiceHeld()).isTrue();
        } finally {
            app.dispose();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName(
            "AdLib FM and MOD switching covers CHOISE, MAIN1, MAIN2, TALK, and EARTH while preserving track and stopped states")
    void fmAndModSwitchingAcrossCuesAndEditions(String editionName, Path mediaDir) {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        MediaAdmissionResult surveyAdmit = MediaAdmission.admit(mediaDir, MediaManifestLoader.loadDefault());
        assertThat(surveyAdmit).isInstanceOf(MediaAdmissionResult.Admitted.class);
        AdmittedMediaSet surveySet = ((MediaAdmissionResult.Admitted) surveyAdmit).mediaSet();

        MediaAdmissionResult colonyAdmit = MediaAdmission.admit(mediaDir, withoutAudio());
        assertThat(colonyAdmit).isInstanceOf(MediaAdmissionResult.Admitted.class);
        AdmittedMediaSet colonySet = ((MediaAdmissionResult.Admitted) colonyAdmit).mediaSet();

        var controller = DesktopAudioController.forSynchronousMixingTest(new MediaRoleRepository());
        try {
            assertThat(controller.activeMusicFormat()).isEqualTo(MusicFormat.MOD);
            assertThat(controller.preferences().musicFormat()).isEqualTo(MusicFormat.MOD);

            // Colony-only media lacks both ANIM/*.SPD and GRWAR/*.PIC campaign tracks -> cannot switch to FM.
            assertThat(controller.switchMusicFormat(colonySet, MusicFormat.FM)).isFalse();
            assertThat(controller.activeMusicFormat()).isEqualTo(MusicFormat.MOD);

            // Entry Menu (CHOISE): MOD -> FM preserves active key and hero voice hold flag.
            assertThat(controller.playEntryMenuMusic(surveySet, true)).isTrue();
            assertThat(controller.activeMusicPath()).isEqualTo("ANIM/CHOISE.SPD");
            assertThat(controller.activeTrackKey()).isEqualTo("choise");
            assertThat(controller.isHeroVoiceHeld()).isTrue();
            assertThat(controller.diskSyncTrackState()).isEqualTo(AudioPreferences.TRACK_STOPPED);
            assertThat(mixPeakAcrossChunks(controller, 8)).isPositive();

            assertThat(controller.switchMusicFormat(surveySet, MusicFormat.FM)).isTrue();
            assertThat(controller.activeMusicFormat()).isEqualTo(MusicFormat.FM);
            assertThat(controller.activeMusicPath()).isEqualTo("GRWAR/CHOISE.PIC");
            assertThat(controller.activeTrackKey()).isEqualTo("choise");
            assertThat(controller.isHeroVoiceHeld()).isTrue();
            assertThat(controller.diskSyncTrackState()).isEqualTo(AudioPreferences.TRACK_STOPPED);
            assertThat(mixPeakAcrossChunks(controller, 12)).isPositive();

            // Disk Track 1: FM -> MOD swaps immediately preserving track 1.
            assertThat(controller.selectMusicTrack(surveySet, AudioPreferences.TRACK_ONE))
                    .isTrue();
            assertThat(controller.activeMusicPath()).isEqualTo("GRWAR/MAIN1.PIC");
            assertThat(controller.activeTrackNumber()).isEqualTo(AudioPreferences.TRACK_ONE);
            assertThat(controller.diskSyncTrackState()).isEqualTo(AudioPreferences.TRACK_ONE);
            assertThat(mixPeakAcrossChunks(controller, 12)).isPositive();

            assertThat(controller.switchMusicFormat(surveySet, MusicFormat.MOD)).isTrue();
            assertThat(controller.activeMusicFormat()).isEqualTo(MusicFormat.MOD);
            assertThat(controller.activeMusicPath()).isEqualTo("ANIM/MAIN1.SPD");
            assertThat(controller.activeTrackNumber()).isEqualTo(AudioPreferences.TRACK_ONE);
            assertThat(controller.diskSyncTrackState()).isEqualTo(AudioPreferences.TRACK_ONE);
            assertThat(mixPeakAcrossChunks(controller, 8)).isPositive();

            // Disk Track 2: MOD -> FM swaps immediately preserving track 2.
            assertThat(controller.selectMusicTrack(surveySet, AudioPreferences.TRACK_TWO))
                    .isTrue();
            assertThat(controller.activeMusicPath()).isEqualTo("ANIM/MAIN2.SPD");
            assertThat(controller.switchMusicFormat(surveySet, MusicFormat.FM)).isTrue();
            assertThat(controller.activeMusicFormat()).isEqualTo(MusicFormat.FM);
            assertThat(controller.activeMusicPath()).isEqualTo("GRWAR/MAIN2.PIC");
            assertThat(controller.activeTrackNumber()).isEqualTo(AudioPreferences.TRACK_TWO);
            assertThat(controller.diskSyncTrackState()).isEqualTo(AudioPreferences.TRACK_TWO);
            assertThat(mixPeakAcrossChunks(controller, 12)).isPositive();

            // Interaction cues (TALK & EARTH): switch seamlessly and report interaction state (3).
            assertThat(controller.playInteractionMusic(surveySet, "talk")).isTrue();
            assertThat(controller.activeMusicPath()).isEqualTo("GRWAR/TALK.PIC");
            assertThat(controller.isInteractionMusicActive()).isTrue();
            assertThat(controller.diskSyncTrackState()).isEqualTo(3);
            assertThat(mixPeakAcrossChunks(controller, 12)).isPositive();

            assertThat(controller.switchMusicFormat(surveySet, MusicFormat.MOD)).isTrue();
            assertThat(controller.activeMusicPath()).isEqualTo("ANIM/TALK.SPD");
            assertThat(controller.diskSyncTrackState()).isEqualTo(3);

            assertThat(controller.playInteractionMusic(surveySet, "earth")).isTrue();
            assertThat(controller.activeMusicPath()).isEqualTo("ANIM/EARTH.SPD");
            assertThat(controller.isInteractionMusicActive()).isTrue();
            assertThat(controller.diskSyncTrackState()).isEqualTo(3);

            assertThat(controller.switchMusicFormat(surveySet, MusicFormat.FM)).isTrue();
            assertThat(controller.activeMusicPath()).isEqualTo("GRWAR/EARTH.PIC");
            assertThat(controller.diskSyncTrackState()).isEqualTo(3);
            assertThat(mixPeakAcrossChunks(controller, 12)).isPositive();

            // Switching while stopped preserves silence until Track 1/2 is selected.
            controller.stopMusic();
            assertThat(controller.isPlayingMusic()).isFalse();
            assertThat(controller.activeTrackKey()).isEmpty();

            assertThat(controller.switchMusicFormat(surveySet, MusicFormat.MOD)).isTrue();
            assertThat(controller.activeMusicFormat()).isEqualTo(MusicFormat.MOD);
            assertThat(controller.preferences().musicFormat()).isEqualTo(MusicFormat.MOD);
            assertThat(controller.isPlayingMusic()).isFalse();

            assertThat(controller.switchMusicFormat(surveySet, MusicFormat.FM)).isTrue();
            assertThat(controller.activeMusicFormat()).isEqualTo(MusicFormat.FM);
            assertThat(controller.preferences().musicFormat()).isEqualTo(MusicFormat.FM);
            assertThat(controller.isPlayingMusic()).isFalse();

            assertThat(controller.selectMusicTrack(surveySet, AudioPreferences.TRACK_ONE))
                    .isTrue();
            assertThat(controller.activeMusicPath()).isEqualTo("GRWAR/MAIN1.PIC");
        } finally {
            controller.close();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("localMediaEditions")
    @DisplayName(
            "Disk FM and MOD buttons switch immediately without CD tray animation and persist schemaVersion 1 across cold restarts")
    void fmModPreferencePersistsAcrossRestartsAndSwitchesImmediatelyOnDisk(
            String editionName, Path mediaDir, @TempDir Path tempDir) throws IOException {
        OriginalMediaAssumptions.assumeMediaDir(editionName, mediaDir);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        Path prefFile = tempDir.resolve("config/preferences.json");
        var store = new PreferencesStore(prefFile);
        Path savesDir = tempDir.resolve("saves");
        ApplicationPreferences initialPrefs = ApplicationPreferences.defaults().withMediaDirectory(mediaDir);
        assertThat(initialPrefs.audio().musicFormat()).isEqualTo(MusicFormat.MOD);
        store.save(initialPrefs);
        AudioDevice noOpDevice = new NoOpAudioDevice();

        // Session 1: Start in default MOD, switch immediately to FM on Campaign Disk, verify schema v4 persistence.
        var session1 = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                store.load(),
                MediaManifestLoader.loadDefault(),
                new FileSaveStorage(savesDir));
        var app1 = DesktopApplication.builder(session1, store.load(), store)
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> noOpDevice)
                .build();
        try {
            clickSceneForTest(app1, 160, 62);
            var nextBtn = DesktopUiLayout.newGameSetup(1000, 700).nextButton();
            app1.processPointerObservation(
                    PointerButtons.LEFT_BUTTON_BIT, false, nextBtn.centreX(), nextBtn.centreY(), 1000, 700);
            app1.processPointerObservation(0, false, nextBtn.centreX(), nextBtn.centreY(), 1000, 700);
            clickSceneForTest(app1, 240, 100);
            clickSceneForTest(app1, 160, 100);
            clickSceneForTest(app1, 304, 16);
            clickSceneForTest(app1, 168, 16);
            assertThat(session1.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            assertThat(app1.audioController().activeMusicPath()).isEqualTo("ANIM/MAIN1.SPD");
            assertThat(app1.uiState().diskMusicFormat()).isEqualTo(MusicFormat.MOD);
            assertThat(app1.uiState().diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.IDLE_CLOSED);

            app1.audioController().clearSfxHistoryForTesting();
            clickSceneForTest(app1, 228, 189); // FM button
            assertThat(app1.audioController().sfxHistoryForTesting()).containsExactly("x");
            assertThat(app1.audioController().activeMusicFormat()).isEqualTo(MusicFormat.FM);
            assertThat(app1.audioController().activeTrackNumber()).isEqualTo(AudioPreferences.TRACK_ONE);
            assertThat(app1.audioController().activeMusicPath()).isEqualTo("GRWAR/MAIN1.PIC");
            assertThat(app1.audioController().diskSyncTrackState()).isEqualTo(AudioPreferences.TRACK_ONE);
            assertThat(app1.uiState().diskMusicFormat()).isEqualTo(MusicFormat.FM);
            assertThat(app1.uiState().isDiskTrayAnimating()).isFalse();
            assertThat(app1.uiState().diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.IDLE_CLOSED);
            assertThat(app1.uiState().diskTrayFrameIndex()).isZero();
            assertThat(app1.uiState().diskPressedButton()).isZero();
            for (int i = 0; i < 6; i++) {
                app1.stepAnimationFrameForTesting();
            }
            assertThat(app1.uiState().diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.IDLE_CLOSED);
            assertThat(app1.uiState().diskTrayFrameIndex()).isZero();
            assertThat(mixPeakAcrossChunks(app1.audioController(), 12)).isPositive();

            assertThat(store.load().audio().musicFormat()).isEqualTo(MusicFormat.FM);
            String savedJson = Files.readString(prefFile, StandardCharsets.UTF_8);
            assertThat(savedJson).contains("\"schemaVersion\" : 1").contains("\"musicFormat\" : \"fm\"");

            assertThat(app1.dispatchFromUi(new GameCommand.RequestSave(1, "fm-save"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
        } finally {
            app1.dispose();
        }

        // Session 2 (cold restart): Entry Menu, Entry Disk, and Load play FM; MOD swaps immediately back to SPD.
        ApplicationPreferences restartedPrefs = store.load();
        assertThat(restartedPrefs.audio().musicFormat()).isEqualTo(MusicFormat.FM);
        var session2 = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                restartedPrefs,
                MediaManifestLoader.loadDefault(),
                new FileSaveStorage(savesDir));
        var app2 = DesktopApplication.builder(session2, restartedPrefs, store)
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(true)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> noOpDevice)
                .build();
        try {
            assertThat(app2.audioController().activeMusicFormat()).isEqualTo(MusicFormat.FM);
            assertThat(app2.audioController().activeMusicPath()).isEqualTo("GRWAR/CHOISE.PIC");
            assertThat(app2.audioController().isHeroVoiceHeld()).isTrue();
            assertThat(app2.uiState().diskMusicFormat()).isEqualTo(MusicFormat.FM);

            clickSceneForTest(app2, 160, 96);
            assertThat(session2.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_DISK);
            assertThat(app2.audioController().activeMusicPath()).isEqualTo("GRWAR/MAIN1.PIC");
            assertThat(app2.uiState().diskMusicFormat()).isEqualTo(MusicFormat.FM);
            assertThat(app2.uiState().diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.IDLE_CLOSED);

            // Loading FM save enters Command Room continuing GRWAR/MAIN1.PIC cleanly.
            clickSceneForTest(app2, 60, 66);
            clickSceneForTest(app2, 24, 16);
            assertThat(session2.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(app2.audioController().activeMusicPath()).isEqualTo("GRWAR/MAIN1.PIC");

            // Switching FM -> MOD on Campaign Disk swaps immediately to ANIM/MAIN1.SPD without tray animation.
            clickSceneForTest(app2, 160, 100);
            clickSceneForTest(app2, 304, 16);
            clickSceneForTest(app2, 168, 16);
            assertThat(session2.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            clickSceneForTest(app2, 253, 189); // MOD button
            assertThat(app2.audioController().activeMusicFormat()).isEqualTo(MusicFormat.MOD);
            assertThat(app2.audioController().activeMusicPath()).isEqualTo("ANIM/MAIN1.SPD");
            assertThat(app2.uiState().diskMusicFormat()).isEqualTo(MusicFormat.MOD);
            assertThat(app2.uiState().isDiskTrayAnimating()).isFalse();
            assertThat(app2.uiState().diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.IDLE_CLOSED);
            assertThat(store.load().audio().musicFormat()).isEqualTo(MusicFormat.MOD);

            clickSceneForTest(app2, 290, 175); // Stop music
            for (int f = 0; f < 200 && app2.uiState().isDiskTrayAnimating(); f++) {
                app2.stepAnimationFrameForTesting();
            }
            assertThat(app2.uiState().diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.IDLE_OPEN);

            // Toggling FM while stopped persists FM without waking the track or moving the open tray.
            clickSceneForTest(app2, 228, 189);
            assertThat(app2.uiState().diskMusicFormat()).isEqualTo(MusicFormat.FM);
            assertThat(app2.audioController().isPlayingMusic()).isFalse();
            assertThat(app2.uiState().isDiskTrayAnimating()).isFalse();
            assertThat(app2.uiState().diskTrayPhase()).isEqualTo(DesktopUiState.DiskTrayPhase.IDLE_OPEN);
            assertThat(store.load().audio().musicFormat()).isEqualTo(MusicFormat.FM);

            // Selecting Music 1 after toggling FM while stopped starts GRWAR/MAIN1.PIC.
            clickSceneForTest(app2, 280, 160);
            assertThat(app2.audioController().activeMusicPath()).isEqualTo("GRWAR/MAIN1.PIC");
            assertThat(app2.audioController().activeTrackNumber()).isEqualTo(AudioPreferences.TRACK_ONE);
        } finally {
            app2.dispose();
        }
    }

    @Test
    @DisplayName(
            "Unconditional dual-format routing covers all 12 cues, HeroSelection FM continuity, AlienTalk Disk swap, no-media sync, and disabled/failed rollback")
    void unconditionalDualFormatRoutingHeroContinuityRollbackAndGuards(@TempDir Path tempDir) throws IOException {
        Path syntheticMediaDir = tempDir.resolve("synthetic-all-cues");
        MediaRecipe dualAllCuesRecipe = buildSyntheticAllCuesRecipe(syntheticMediaDir);
        Path prefFile = tempDir.resolve("config/preferences.json");
        var store = new PreferencesStore(prefFile);
        Path savesDir = tempDir.resolve("saves");
        ApplicationPreferences fmPrefs = ApplicationPreferences.defaults()
                .withMediaDirectory(syntheticMediaDir)
                .withAudio(AudioPreferences.DEFAULTS.withMusicFormat(MusicFormat.FM));
        store.save(fmPrefs);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();
        AudioDevice noOpDevice = new NoOpAudioDevice();

        // 1. FM HeroSelection keeps CHOISE.PIC streaming continuously without resetting; Earth, Space, Failure,
        // AlienScene, and AlienTalk + CampaignDisk all follow the active format.
        var storage = new FileSaveStorage(savesDir);
        var session1 = PlaySession.forMediaTesting(
                catalogue, NewGameSeedLoader.loadStandard(catalogue), store.load(), dualAllCuesRecipe, 701L, storage);
        var app1 = DesktopApplication.builder(session1, store.load(), store)
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(false)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> noOpDevice)
                .build();
        try {
            assertThat(app1.audioController().activeMusicPath()).isEqualTo("GRWAR/CHOISE.PIC");
            assertThat(app1.audioController().isHeroVoiceHeld()).isTrue();
            short[] advancedChoise = new short[2048 * 2];
            app1.audioController().mixNextChunkForTesting(advancedChoise, 2048);

            clickSceneForTest(app1, 160, 62);
            var nextBtn = DesktopUiLayout.newGameSetup(1000, 700).nextButton();
            app1.processPointerObservation(
                    PointerButtons.LEFT_BUTTON_BIT, false, nextBtn.centreX(), nextBtn.centreY(), 1000, 700);
            app1.processPointerObservation(0, false, nextBtn.centreX(), nextBtn.centreY(), 1000, 700);
            assertThat(session1.projection().activeScreen()).isEqualTo(NavigationScreen.HERO_SELECTION);
            assertThat(app1.audioController().activeMusicPath()).isEqualTo("GRWAR/CHOISE.PIC");
            assertThat(app1.audioController().isHeroVoiceHeld()).isFalse();

            var freshChoise = DesktopAudioController.forSynchronousMixingTest(new MediaRoleRepository());
            freshChoise.applyPreferences(fmPrefs.audio());
            freshChoise.playEntryMenuMusic(session1.admittedMediaSet().orElseThrow(), false);
            short[] freshSample = new short[512 * 2];
            short[] continuedSample = new short[512 * 2];
            freshChoise.mixNextChunkForTesting(freshSample, 512);
            app1.audioController().mixNextChunkForTesting(continuedSample, 512);
            freshChoise.close();
            assertThat(continuedSample).isNotEqualTo(freshSample);

            clickSceneForTest(app1, 240, 100);
            assertThat(session1.projection().activeScreen()).isEqualTo(NavigationScreen.COMMAND_ROOM);
            assertThat(app1.audioController().activeMusicPath()).isEqualTo("GRWAR/MAIN1.PIC");

            // All interaction/screen cues in FM mode (including GROUND_ASSIGNMENT -> GRWAR/EARTH.PIC and keeping it
            // across GROUND_COMBAT / GROUND_COMBAT_RESULT).
            app1.syncScreenMusicForTesting(NavigationScreen.GROUND_ASSIGNMENT);
            assertThat(app1.audioController().activeMusicPath()).isEqualTo("GRWAR/EARTH.PIC");
            app1.syncScreenMusicForTesting(NavigationScreen.GROUND_COMBAT);
            assertThat(app1.audioController().activeMusicPath()).isEqualTo("GRWAR/EARTH.PIC");
            app1.syncScreenMusicForTesting(NavigationScreen.GROUND_COMBAT_RESULT);
            assertThat(app1.audioController().activeMusicPath()).isEqualTo("GRWAR/EARTH.PIC");
            app1.syncScreenMusicForTesting(NavigationScreen.SPACE_COMBAT);
            assertThat(app1.audioController().activeMusicPath()).isEqualTo("GRWAR/SPACE.PIC");
            app1.syncScreenMusicForTesting(NavigationScreen.DEFEAT_ENDING);
            assertThat(app1.audioController().activeMusicPath()).isEqualTo("GRWAR/FAILURE.PIC");
            app1.syncScreenMusicForTesting(NavigationScreen.ALIEN_SCENE);
            assertThat(app1.audioController().activeMusicPath()).isEqualTo("GRWAR/ATV1.PIC");
            for (int atv = 2; atv <= 5; atv++) {
                String cue = "atv" + atv;
                assertThat(app1.audioController()
                                .playInteractionMusic(
                                        session1.admittedMediaSet().orElseThrow(), cue))
                        .isTrue();
                assertThat(app1.audioController().activeMusicPath()).isEqualTo("GRWAR/ATV" + atv + ".PIC");
            }

            // Real ALIEN_TALK -> CAMPAIGN_DISK preserves TALK cue and swaps GRWAR/TALK.PIC -> ANIM/TALK.SPD cleanly.
            app1.syncScreenMusicForTesting(NavigationScreen.COMMAND_ROOM);
            assertThat(app1.dispatchFromUi(new GameCommand.OpenCampaignDisk()).status())
                    .isEqualTo(CommandStatus.APPLIED);
            assertThat(app1.dispatchFromUi(new GameCommand.RequestSave(1, "base"))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            CampaignSnapshot base =
                    ((SaveStorage.LoadResult.Loaded) storage.read(new SaveSlot.ManualSlot(1), catalogue)).snapshot();
            loadAlienTalkSlot(app1, session1, storage, 2, base);
            assertThat(app1.audioController().activeMusicPath()).isEqualTo("GRWAR/TALK.PIC");

            clickSceneForTest(app1, 20, 16); // Slot 1: DISK_OPERATIONS -> CAMPAIGN_DISK preserving TALK
            assertThat(session1.projection().activeScreen()).isEqualTo(NavigationScreen.CAMPAIGN_DISK);
            assertThat(app1.audioController().activeMusicPath()).isEqualTo("GRWAR/TALK.PIC");
            assertThat(app1.audioController().diskSyncTrackState()).isEqualTo(3);

            clickSceneForTest(app1, 253, 189); // MOD -> swaps TALK immediately with zero tray animation
            assertThat(app1.audioController().activeMusicPath()).isEqualTo("ANIM/TALK.SPD");
            assertThat(app1.audioController().diskSyncTrackState()).isEqualTo(3);
            assertThat(app1.uiState().diskMusicFormat()).isEqualTo(MusicFormat.MOD);
            assertThat(app1.uiState().isDiskTrayAnimating()).isFalse();
            assertThat(store.load().audio().musicFormat()).isEqualTo(MusicFormat.MOD);

            app1.syncScreenMusicForTesting(NavigationScreen.GROUND_ASSIGNMENT);
            assertThat(app1.audioController().activeMusicPath()).isEqualTo("ANIM/EARTH.SPD");
            app1.syncScreenMusicForTesting(NavigationScreen.GROUND_COMBAT);
            assertThat(app1.audioController().activeMusicPath()).isEqualTo("ANIM/EARTH.SPD");
        } finally {
            app1.dispose();
        }

        // 2. Disabled/faulted hardware backend prevents hotspots 6/7 from persisting format changes (consistent with
        // hotspots 1..4).
        store.save(ApplicationPreferences.defaults().withMediaDirectory(syntheticMediaDir));
        var disabledSession = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                store.load(),
                dualAllCuesRecipe,
                702L,
                SaveStorage.unavailable());
        var disabledApp = DesktopApplication.builder(disabledSession, store.load(), store)
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(false)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> {
                    throw new IllegalStateException("Audio disabled in test");
                })
                .build();
        try {
            clickSceneForTest(disabledApp, 160, 90);
            assertThat(disabledSession.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_DISK);
            clickSceneForTest(disabledApp, 228, 189); // FM click with backend disabled
            assertThat(disabledApp.uiState().diskMusicFormat()).isEqualTo(MusicFormat.MOD);
            assertThat(disabledApp.preferredMusicFormat()).isEqualTo(MusicFormat.MOD);
            assertThat(store.load().audio().musicFormat()).isEqualTo(MusicFormat.MOD);
        } finally {
            disabledApp.dispose();
        }

        // 3. No-media session keeps rememberedPreferences, controller preferences, and UI latched format aligned.
        var noMediaSession = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                703L,
                SaveStorage.unavailable());
        var noMediaApp = DesktopApplication.builder(
                        noMediaSession, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral())
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(false)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> noOpDevice)
                .build();
        try {
            clickSceneForTest(noMediaApp, 160, 90);
            assertThat(noMediaSession.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_DISK);
            clickSceneForTest(noMediaApp, 228, 189);
            assertThat(noMediaApp.uiState().diskMusicFormat()).isEqualTo(MusicFormat.FM);
            assertThat(noMediaApp.preferredMusicFormat()).isEqualTo(MusicFormat.FM);
            assertThat(noMediaApp.audioController().preferences().musicFormat()).isEqualTo(MusicFormat.FM);
        } finally {
            noMediaApp.dispose();
        }

        // 4. Mid-playback device write fault rolls back switchMusicFormat cleanly preserving previous format.
        AdmittedMediaSet admittedSet =
                ((MediaAdmissionResult.Admitted) MediaAdmission.admit(syntheticMediaDir, dualAllCuesRecipe)).mediaSet();
        var writes = new AtomicInteger();
        var faultDone = new CountDownLatch(1);
        var failingDevice = new AudioDevice() {
            @Override
            public boolean isMono() {
                return false;
            }

            @Override
            public void writeSamples(short[] samples, int offset, int numSamples) {
                if (writes.incrementAndGet() >= 2) {
                    faultDone.countDown();
                    throw new IllegalStateException("Device write error");
                }
            }

            @Override
            public void writeSamples(float[] samples, int offset, int numSamples) {}

            @Override
            public int getLatency() {
                return 1024;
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
        var rollingController = new DesktopAudioController(new MediaRoleRepository(), (_, _) -> failingDevice);
        try {
            assertThat(rollingController.selectMusicTrack(admittedSet, AudioPreferences.TRACK_ONE))
                    .isTrue();
            assertThat(faultDone.await(3, TimeUnit.SECONDS)).isTrue();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (rollingController.isBackendEnabled() && System.nanoTime() < deadline) {
                Thread.yield();
            }
            assertThat(rollingController.switchMusicFormat(admittedSet, MusicFormat.FM))
                    .isFalse();
            assertThat(rollingController.preferences().musicFormat()).isEqualTo(MusicFormat.MOD);
            assertThat(rollingController.activeMusicFormat()).isEqualTo(MusicFormat.MOD);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AssertionError(ex);
        } finally {
            rollingController.close();
        }
    }

    @Test
    @DisplayName(
            "Music DSP toggles cleanly across MOD and FM without altering dry SFX, persists in v4 preferences, and works without tray animation")
    void musicDspTogglesAcrossFormatsKeepsSfxDryAndPersistsAcrossRestarts(@TempDir Path tempDir) throws IOException {
        Path syntheticMediaDir = tempDir.resolve("synthetic-dsp-cues");
        MediaRecipe dualAllCuesRecipe = buildSyntheticAllCuesRecipe(syntheticMediaDir);
        MediaAdmissionResult admission = MediaAdmission.admit(syntheticMediaDir, dualAllCuesRecipe);
        assertThat(admission).isInstanceOf(MediaAdmissionResult.Admitted.class);
        AdmittedMediaSet admittedSet = ((MediaAdmissionResult.Admitted) admission).mediaSet();
        var mediaRoles = new MediaRoleRepository();

        // 1. Synchronous bit-exact bypass when OFF, measurable DSP processing on MOD and FM when ON, and completely dry
        // SFX voices.
        var rawController = DesktopAudioController.forSynchronousMixingTest(mediaRoles);
        var dspController = DesktopAudioController.forSynchronousMixingTest(mediaRoles);
        try {
            rawController.applyPreferences(AudioPreferences.builder()
                    .musicVolume(100)
                    .effectsVolume(100)
                    .muted(false)
                    .musicDspEnabled(false)
                    .build());
            dspController.applyPreferences(AudioPreferences.builder()
                    .musicVolume(100)
                    .effectsVolume(100)
                    .muted(false)
                    .musicDspEnabled(false)
                    .build());
            assertThat(rawController.isMusicDspEnabled()).isFalse();
            assertThat(dspController.isMusicDspEnabled()).isFalse();

            // SFX-only mixing is bit-identical whether DSP is enabled or disabled.
            rawController.playSfx(admittedSet, "x");
            dspController.setMusicDspEnabled(true);
            dspController.playSfx(admittedSet, "x");
            short[] sfxRaw = new short[512 * 2];
            short[] sfxWithDsp = new short[512 * 2];
            rawController.mixNextChunkForTesting(sfxRaw, 512);
            dspController.mixNextChunkForTesting(sfxWithDsp, 512);
            assertThat(nonZeroSampleCount(sfxRaw)).isPositive();
            assertThat(sfxWithDsp).isEqualTo(sfxRaw);

            // Reset to OFF and compare raw MOD playback chunk bit-identically, then switch live to DSP ON.
            dspController.setMusicDspEnabled(false);
            assertThat(rawController.selectMusicTrack(admittedSet, AudioPreferences.TRACK_ONE))
                    .isTrue();
            assertThat(dspController.selectMusicTrack(admittedSet, AudioPreferences.TRACK_ONE))
                    .isTrue();

            short[] modRawA = new short[1024 * 2];
            short[] modRawB = new short[1024 * 2];
            rawController.mixNextChunkForTesting(modRawA, 1024);
            dspController.mixNextChunkForTesting(modRawB, 1024);
            assertThat(nonZeroSampleCount(modRawA)).isPositive();
            assertThat(modRawB).isEqualTo(modRawA);

            dspController.setMusicDspEnabled(true);
            assertThat(dspController.isMusicDspEnabled()).isTrue();
            short[] modDsp = new short[1024 * 2];
            rawController.mixNextChunkForTesting(modRawA, 1024);
            dspController.mixNextChunkForTesting(modDsp, 1024);
            assertThat(modDsp).isNotEqualTo(modRawA);

            // Format switch MOD -> FM preserves active DSP setting and produces distinct FM DSP output.
            assertThat(rawController.switchMusicFormat(admittedSet, MusicFormat.FM))
                    .isTrue();
            assertThat(dspController.switchMusicFormat(admittedSet, MusicFormat.FM))
                    .isTrue();
            assertThat(dspController.isMusicDspEnabled()).isTrue();
            short[] fmRaw = new short[4096 * 2];
            short[] fmDsp = new short[4096 * 2];
            rawController.mixNextChunkForTesting(fmRaw, 4096);
            dspController.mixNextChunkForTesting(fmDsp, 4096);
            assertThat(nonZeroSampleCount(fmRaw)).isPositive();
            assertThat(fmDsp).isNotEqualTo(fmRaw);

            // Simultaneous Music + SFX mixing with DSP ON keeps SFX completely dry (mix(music+sfx) - mix(music) ==
            // dry sfx).
            var musicOnlyCtrl = DesktopAudioController.forSynchronousMixingTest(mediaRoles);
            var musicPlusSfxCtrl = DesktopAudioController.forSynchronousMixingTest(mediaRoles);
            var drySfxCtrl = DesktopAudioController.forSynchronousMixingTest(mediaRoles);
            try {
                var mixPrefs = new AudioPreferences(30, 50, false, AudioPreferences.TRACK_ONE, MusicFormat.MOD, true);
                musicOnlyCtrl.applyPreferences(mixPrefs);
                musicPlusSfxCtrl.applyPreferences(mixPrefs);
                drySfxCtrl.applyPreferences(mixPrefs.withMusicDspEnabled(false));
                assertThat(musicOnlyCtrl.selectMusicTrack(admittedSet, AudioPreferences.TRACK_ONE))
                        .isTrue();
                assertThat(musicPlusSfxCtrl.selectMusicTrack(admittedSet, AudioPreferences.TRACK_ONE))
                        .isTrue();
                musicPlusSfxCtrl.playSfx(admittedSet, "x");
                drySfxCtrl.playSfx(admittedSet, "x");
                short[] musicOnly = new short[512 * 2];
                short[] musicPlusSfx = new short[512 * 2];
                short[] drySfx = new short[512 * 2];
                musicOnlyCtrl.mixNextChunkForTesting(musicOnly, 512);
                musicPlusSfxCtrl.mixNextChunkForTesting(musicPlusSfx, 512);
                drySfxCtrl.mixNextChunkForTesting(drySfx, 512);
                for (int i = 0; i < drySfx.length; i++) {
                    assertThat(Math.abs((musicPlusSfx[i] - musicOnly[i]) - drySfx[i]))
                            .as("Simultaneous SFX isolation sample %d", i)
                            .isLessThanOrEqualTo(1);
                }

                // Muting, disabling DSP while muted, and unmuting resets stale reverb/ramp cleanly so output matches
                // raw baseline immediately.
                musicOnlyCtrl.applyPreferences(
                        new AudioPreferences(30, 50, true, AudioPreferences.TRACK_ONE, MusicFormat.MOD, true));
                musicOnlyCtrl.setMusicDspEnabled(false);
                musicOnlyCtrl.applyPreferences(
                        new AudioPreferences(30, 50, false, AudioPreferences.TRACK_ONE, MusicFormat.MOD, false));
                drySfxCtrl.applyPreferences(
                        new AudioPreferences(30, 50, false, AudioPreferences.TRACK_ONE, MusicFormat.MOD, false));
                assertThat(drySfxCtrl.selectMusicTrack(admittedSet, AudioPreferences.TRACK_ONE))
                        .isTrue();
                // Advance drySfxCtrl by 512 frames to align position after musicOnlyCtrl already advanced 512 frames.
                drySfxCtrl.mixNextChunkForTesting(new short[512 * 2], 512);
                short[] afterMuteDisable = new short[512 * 2];
                short[] rawAligned = new short[512 * 2];
                musicOnlyCtrl.mixNextChunkForTesting(afterMuteDisable, 512);
                drySfxCtrl.mixNextChunkForTesting(rawAligned, 512);
                assertThat(afterMuteDisable).isEqualTo(rawAligned);

                // Zero music volume with DSP ON emits pure silence (no reverb tail leak) and keeps SFX bit-identical.
                var zeroVolDsp = new AudioPreferences(0, 100, false, AudioPreferences.TRACK_ONE, MusicFormat.MOD, true);
                musicOnlyCtrl.applyPreferences(zeroVolDsp);
                musicPlusSfxCtrl.applyPreferences(zeroVolDsp);
                drySfxCtrl.stopMusic();
                drySfxCtrl.applyPreferences(zeroVolDsp.withMusicDspEnabled(false));
                musicPlusSfxCtrl.playSfx(admittedSet, "x");
                drySfxCtrl.playSfx(admittedSet, "x");
                short[] zeroVolMusicOnly = new short[512 * 2];
                short[] zeroVolPlusSfx = new short[512 * 2];
                short[] zeroVolDrySfx = new short[512 * 2];
                musicOnlyCtrl.mixNextChunkForTesting(zeroVolMusicOnly, 512);
                musicPlusSfxCtrl.mixNextChunkForTesting(zeroVolPlusSfx, 512);
                drySfxCtrl.mixNextChunkForTesting(zeroVolDrySfx, 512);
                assertThat(zeroVolMusicOnly).containsOnly((short) 0);
                assertThat(nonZeroSampleCount(zeroVolDrySfx)).isPositive();
                assertThat(zeroVolPlusSfx).isEqualTo(zeroVolDrySfx);
            } finally {
                musicOnlyCtrl.close();
                musicPlusSfxCtrl.close();
                drySfxCtrl.close();
            }
        } finally {
            rawController.close();
            dspController.close();
        }

        // 2. DesktopApplication + PreferencesStore persistence across cold restart, live Disk click without tray
        // animation,
        // and no-media guard.
        Path prefFile = tempDir.resolve("dsp-prefs.json");
        var store = new PreferencesStore(prefFile);
        Path savesDir = tempDir.resolve("dsp-saves");
        ApplicationPreferences initialPrefs = ApplicationPreferences.defaults().withMediaDirectory(syntheticMediaDir);
        store.save(initialPrefs);
        DefinitionCatalogue catalogue = DefinitionCatalogueLoader.loadDefault();

        var session1 = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                store.load(),
                dualAllCuesRecipe,
                702L,
                new FileSaveStorage(savesDir));
        var app1 = DesktopApplication.builder(session1, store.load(), store)
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(false)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> new NoOpAudioDevice())
                .build();
        try {
            clickSceneForTest(app1, 160, 90);
            assertThat(session1.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_DISK);
            assertThat(app1.uiState().isDiskMusicDspEnabled()).isTrue();
            assertThat(app1.audioController().isMusicDspEnabled()).isTrue();

            clickSceneForTest(app1, 178, 189); // Click Disk DSP hotspot 8 -> toggle off
            assertThat(app1.uiState().isDiskMusicDspEnabled()).isFalse();
            assertThat(app1.audioController().isMusicDspEnabled()).isFalse();
            assertThat(app1.uiState().isDiskTrayAnimating()).isFalse();
            assertThat(app1.audioController().activeMusicPath()).isEqualTo("ANIM/MAIN1.SPD");

            String savedJson = Files.readString(prefFile, StandardCharsets.UTF_8);
            assertThat(savedJson).contains("\"schemaVersion\" : 1").contains("\"musicDspEnabled\" : false");
        } finally {
            app1.dispose();
        }

        ApplicationPreferences reloadedPrefs = store.load();
        assertThat(reloadedPrefs.audio().musicDspEnabled()).isFalse();
        var session2 = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                reloadedPrefs,
                dualAllCuesRecipe,
                703L,
                new FileSaveStorage(savesDir));
        var app2 = DesktopApplication.builder(session2, reloadedPrefs, store)
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(false)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> new NoOpAudioDevice())
                .build();
        try {
            assertThat(app2.audioController().isMusicDspEnabled()).isFalse();
            assertThat(app2.uiState().isDiskMusicDspEnabled()).isFalse();
            clickSceneForTest(app2, 160, 90);
            clickSceneForTest(app2, 228, 189); // Switch to FM; DSP remains disabled across format swap
            assertThat(app2.audioController().activeMusicFormat()).isEqualTo(MusicFormat.FM);
            assertThat(app2.audioController().isMusicDspEnabled()).isFalse();
            assertThat(app2.uiState().isDiskMusicDspEnabled()).isFalse();
            clickSceneForTest(app2, 178, 189); // Toggle back on
            assertThat(app2.audioController().isMusicDspEnabled()).isTrue();
            assertThat(app2.uiState().isDiskMusicDspEnabled()).isTrue();
        } finally {
            app2.dispose();
        }

        // 3. No-media Entry Disk toggles in-memory DSP cleanly without mutating or crashing.
        var noMediaSession = PlaySession.forSyntheticTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                ImprovementSelections.allOff(),
                704L,
                SaveStorage.unavailable());
        var noMediaApp = DesktopApplication.builder(
                        noMediaSession, ApplicationPreferences.defaults(), PreferencesPersistence.ephemeral())
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(false)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> new NoOpAudioDevice())
                .build();
        try {
            clickSceneForTest(noMediaApp, 160, 90);
            assertThat(noMediaSession.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_DISK);
            assertThat(noMediaApp.uiState().isDiskMusicDspEnabled()).isTrue();
            clickSceneForTest(noMediaApp, 178, 189);
            assertThat(noMediaApp.preferredMusicDspEnabled()).isFalse();
            assertThat(noMediaApp.uiState().isDiskMusicDspEnabled()).isFalse();
            assertThat(noMediaApp.audioController().isMusicDspEnabled()).isFalse();
            clickSceneForTest(noMediaApp, 178, 189);
            assertThat(noMediaApp.preferredMusicDspEnabled()).isTrue();
            assertThat(noMediaApp.uiState().isDiskMusicDspEnabled()).isTrue();
            assertThat(noMediaApp.audioController().isMusicDspEnabled()).isTrue();
        } finally {
            noMediaApp.dispose();
        }

        // 4. Disabled audio backend refuses Disk DSP toggle with admitted media cleanly (no UI/prefs drift), and
        // mid-playback device fault rollback preserves active musicDspEnabled == true.
        store.save(ApplicationPreferences.defaults().withMediaDirectory(syntheticMediaDir));
        var disabledSession = PlaySession.forMediaTesting(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                store.load(),
                dualAllCuesRecipe,
                705L,
                SaveStorage.unavailable());
        var disabledApp = DesktopApplication.builder(disabledSession, store.load(), store)
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(false)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> {
                    throw new IllegalStateException("Audio disabled in test");
                })
                .build();
        try {
            clickSceneForTest(disabledApp, 160, 90);
            assertThat(disabledSession.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_DISK);
            clickSceneForTest(disabledApp, 178, 189);
            assertThat(disabledApp.uiState().isDiskMusicDspEnabled()).isTrue();
            assertThat(disabledApp.preferredMusicDspEnabled()).isTrue();
            assertThat(store.load().audio().musicDspEnabled()).isTrue();
        } finally {
            disabledApp.dispose();
        }

        var writes = new AtomicInteger();
        var faultDone = new CountDownLatch(1);
        var failingDevice = new AudioDevice() {
            @Override
            public boolean isMono() {
                return false;
            }

            @Override
            public void writeSamples(short[] samples, int offset, int numSamples) {
                if (writes.incrementAndGet() >= 2) {
                    faultDone.countDown();
                    throw new IllegalStateException("Simulated device failure");
                }
            }

            @Override
            public void writeSamples(float[] samples, int offset, int numSamples) {}

            @Override
            public int getLatency() {
                return 1024;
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
        var rollingController = new DesktopAudioController(new MediaRoleRepository(), (_, _) -> failingDevice);
        try {
            rollingController.applyPreferences(AudioPreferences.DEFAULTS.withMusicDspEnabled(true));
            assertThat(rollingController.selectMusicTrack(admittedSet, AudioPreferences.TRACK_ONE))
                    .isTrue();
            assertThat(faultDone.await(3, TimeUnit.SECONDS)).isTrue();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (rollingController.isBackendEnabled() && System.nanoTime() < deadline) {
                Thread.yield();
            }
            assertThat(rollingController.switchMusicFormat(admittedSet, MusicFormat.FM))
                    .isFalse();
            assertThat(rollingController.preferences().musicFormat()).isEqualTo(MusicFormat.MOD);
            assertThat(rollingController.activeMusicFormat()).isEqualTo(MusicFormat.MOD);
            assertThat(rollingController.isMusicDspEnabled()).isTrue();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AssertionError(ex);
        } finally {
            rollingController.close();
        }

        // 5. SelectMediaDirectory admission transition preserves active DSP preference into Entry Menu and Entry Disk.
        ApplicationPreferences bootstrapPrefs =
                ApplicationPreferences.defaults().withAudio(AudioPreferences.DEFAULTS.withMusicDspEnabled(true));
        var bootstrapSession = PlaySession.create(
                catalogue,
                NewGameSeedLoader.loadStandard(catalogue),
                bootstrapPrefs,
                dualAllCuesRecipe,
                SaveStorage.unavailable());
        var bootstrapApp = DesktopApplication.builder(
                        bootstrapSession, bootstrapPrefs, PreferencesPersistence.ephemeral())
                .directoryChooser(new NativeDirectoryChooser())
                .pollSystemPointer(false)
                .initialStatusBanner("")
                .frameObserver((_, _, _, _, _) -> {})
                .audioDeviceFactory((_, _) -> new NoOpAudioDevice())
                .build();
        try {
            assertThat(bootstrapSession.projection().activeScreen()).isEqualTo(NavigationScreen.MEDIA_BOOTSTRAP);
            assertThat(bootstrapSession
                            .gateway()
                            .submit(CommandEnvelope.of(
                                    bootstrapSession.sessionId(),
                                    CommandSource.HEADLESS,
                                    new GameCommand.SelectMediaDirectory(syntheticMediaDir)))
                            .status())
                    .isEqualTo(CommandStatus.APPLIED);
            bootstrapApp.renderCpuFrameForTesting();
            assertThat(bootstrapSession.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_MENU);
            assertThat(bootstrapApp.audioController().isPlayingMusic()).isTrue();
            assertThat(bootstrapApp.audioController().activeMusicPath()).isEqualTo("ANIM/CHOISE.SPD");
            assertThat(bootstrapApp.preferredMusicDspEnabled()).isTrue();
            assertThat(bootstrapApp.audioController().isMusicDspEnabled()).isTrue();
            assertThat(bootstrapApp.uiState().isDiskMusicDspEnabled()).isTrue();

            clickSceneForTest(bootstrapApp, 160, 90);
            assertThat(bootstrapSession.projection().activeScreen()).isEqualTo(NavigationScreen.ENTRY_DISK);
            assertThat(bootstrapApp.uiState().isDiskMusicDspEnabled()).isTrue();
            assertThat(bootstrapApp.audioController().isMusicDspEnabled()).isTrue();
        } finally {
            bootstrapApp.dispose();
        }
    }

    private static void loadAlienTalkSlot(
            DesktopApplication app, PlaySession session, FileSaveStorage storage, int slot, CampaignSnapshot base) {
        var econ = base.strategic().economy();
        var basePers = econ.personnel();
        var appointments = new LinkedHashMap<>(basePers.appointments());
        appointments.put(StaffRole.DEVELOPER, "thomas-dempsey");
        var talkPers = new PersonnelSnapshot(
                appointments,
                basePers.currentExperience(),
                basePers.currentSkills(),
                basePers.courses(),
                basePers.activeQuote(),
                basePers.scientistLoanTimer());
        var talkEcon = new RetainedEconomyState(
                econ.treasuryCarry(),
                econ.remoteOres(),
                econ.storageAlertState(),
                econ.colonyDetails(),
                talkPers,
                econ.spaceLocal(),
                econ.lastDiscoveryDate(),
                econ.selectedBody(),
                econ.activeResearchId(),
                econ.satelliteTheftDone(),
                econ.satelliteTheftTimer(),
                econ.reconDetails(),
                econ.messages(),
                econ.activeFleetListMode(),
                econ.selectedMobileFleetId(),
                econ.selectedPlanetForceId(),
                econ.storyClocks(),
                new SettledInteraction.AlienTalk(2, 1, false, 0, 0, 0),
                econ.selectedStarMapSystemId(),
                econ.starterTasks());
        var jaanosianId = base.strategic().politics().factions().stream()
                .filter(f -> "jaanosian".equals(f.id().value()))
                .findFirst()
                .orElseThrow()
                .id();
        var talkStrategic = new StrategicState(
                base.strategic().politics().withRelation(jaanosianId, FactionRelation.NEUTRAL),
                base.strategic().forces(),
                base.strategic().records(),
                talkEcon);
        var talkInventions = base.inventions().stream()
                .map(inv -> "communicator".equals(inv.id().value())
                        ? new InventionEntry(inv.id(), ResearchKnowledge.DONE, 0)
                        : inv)
                .toList();
        var withTalk = new CampaignSnapshot(
                base.campaignId(),
                base.capturedRevision(),
                base.heroId(),
                base.improvements(),
                base.ruleSetId(),
                base.ruleSetRevision(),
                base.catalogueSetId(),
                base.catalogueFingerprint(),
                base.date(),
                base.opportunityCounter(),
                base.continuation(),
                base.admittedPhase(),
                OpportunityGate.Context.DISK,
                NavigationScreen.ALIEN_TALK.name(),
                base.credits(),
                base.homeOres(),
                base.productionRate(),
                base.storyGrade(),
                base.sampledDeadline(),
                base.elapsedHours(),
                base.universe(),
                base.facilities(),
                base.facilityAllocatorLastSequence(),
                talkInventions,
                base.noticeAllocatorLastSequence(),
                talkStrategic);
        assertThat(storage.write(new SaveSlot.ManualSlot(slot), SaveKind.MANUAL, withTalk))
                .isInstanceOf(SaveStorage.WriteResult.Written.class);
        if (session.projection().activeScreen() != NavigationScreen.CAMPAIGN_DISK) {
            assertThat(app.dispatchFromUi(new GameCommand.OpenCampaignDisk()).status())
                    .isEqualTo(CommandStatus.APPLIED);
        }
        assertThat(app.dispatchFromUi(new GameCommand.LoadSave(new SaveSlot.ManualSlot(slot)))
                        .status())
                .isEqualTo(CommandStatus.APPLIED);
        assertThat(session.projection().activeScreen()).isEqualTo(NavigationScreen.ALIEN_TALK);
    }

    private static final int INITIAL_FACILITIES_BYTES = 14_002;

    private static MediaRecipe withoutAudio() {
        return MediaManifestLoader.loadDefault()
                .without(member -> MediaAssetPaths.findByCanonicalPath(member.canonicalRelativePath())
                        .map(asset -> asset instanceof MusicAsset || asset instanceof SfxAsset)
                        .orElse(false));
    }

    private static MediaRecipe buildSyntheticAllCuesRecipe(Path root) throws IOException {
        List<MediaRecipe.RequiredMember> members = new ArrayList<>();
        members.add(writeSyntheticMember(
                root,
                InitialFacilities.ROLE,
                BinaryDataAsset.INITIAL_FACILITIES.canonicalRelativePath(),
                new byte[INITIAL_FACILITIES_BYTES]));
        members.add(writeSyntheticMember(root, "scene.entry-menu", "GRAFIKA/OPTIONS.PIC", blankPicBytes(320, 200)));
        members.add(writeSyntheticMember(root, "scene.disk-control", "GRAFIKA/DISK.PIC", blankPicBytes(320, 151)));
        members.add(
                writeSyntheticMember(root, "sprite.disk-deck-controls", "GRAFIKA/DISKBR.PIC", blankPicBytes(320, 65)));
        members.add(writeSyntheticMember(root, "anim.disk-tray", "ANIM/MAIN17.ANI", blankAniBytes()));
        members.add(writeSyntheticMember(root, "scene.toolbar-frame", "ICON/ICONMAIN.PIC", blankPicBytes(320, 200)));
        members.add(writeSyntheticMember(root, "sprite.toolbar-icons", "ICON/ICON.ALL", blankToolbarBytes()));
        members.add(writeSyntheticMember(root, "scene.status-bar", "GRAFIKA/TEXT.PIC", blankPicBytes(320, 17)));
        members.add(writeSyntheticMember(root, "font.charset-one", "GRAFIKA/CHARSET1.PIC", blankPicBytes(320, 32)));
        members.add(writeSyntheticMember(root, "audio.sfx.x", "SOUND/X.SMP", minimalSmpBytes()));
        List<String> cues = List.of(
                "CHOISE", "MAIN1", "MAIN2", "TALK", "SPACE", "FAILURE", "EARTH", "ATV1", "ATV2", "ATV3", "ATV4",
                "ATV5");
        for (int i = 0; i < cues.size(); i++) {
            String cue = cues.get(i);
            byte sampleByte = (byte) (16 + i);
            int note = 25 + (i * 3);
            members.add(writeSyntheticMember(
                    root,
                    "audio.music." + cue.toLowerCase(Locale.ROOT),
                    "ANIM/" + cue + ".SPD",
                    syntheticModBytes(sampleByte)));
            members.add(writeSyntheticMember(
                    root,
                    "audio.adlib." + cue.toLowerCase(Locale.ROOT),
                    "GRWAR/" + cue + ".PIC",
                    syntheticAdlibBytes(note)));
        }
        return new MediaRecipe("synthetic-all-cues", 1, "test", 64, members);
    }

    private static MediaRecipe.RequiredMember writeSyntheticMember(
            Path root, String role, String relativePath, byte[] bytes) throws IOException {
        Path file = root.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.write(file, bytes);
        return new MediaRecipe.RequiredMember(role, relativePath, bytes.length, MediaAdmission.sha256Hex(bytes));
    }

    private static byte[] blankPicBytes(int width, int height) {
        return ByteBuffer.allocate(12 + (width * height) + 1 + IndexedPicture.PALETTE_BYTES)
                .order(ByteOrder.LITTLE_ENDIAN)
                .put("SpidyGfx".getBytes(StandardCharsets.US_ASCII))
                .putShort((short) width)
                .putShort((short) height)
                .put(new byte[width * height])
                .put((byte) 0x0C)
                .array();
    }

    private static byte[] blankAniBytes() {
        int pixelCount = 100 * 49;
        return ByteBuffer.allocate(15 + pixelCount)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putShort((short) pixelCount)
                .put("SpidyAnim".getBytes(StandardCharsets.US_ASCII))
                .putShort((short) 100)
                .putShort((short) 49)
                .array();
    }

    private static byte[] blankToolbarBytes() {
        var icons = ByteBuffer.allocate(51).order(ByteOrder.LITTLE_ENDIAN).putShort((short) 49);
        for (int row = 0; row < 24; row++) {
            icons.put((byte) (0xC0 | 40)).put((byte) 0);
        }
        return icons.put((byte) 0x0C).array();
    }

    private static byte[] minimalSmpBytes() {
        return new byte[] {0x01, 0x06, 0x00, 0x00, (byte) 0xA6, 0x00, (byte) 0x80, (byte) 0x90, 0x70, (byte) 0x80, 0x00
        };
    }

    private static byte[] syntheticModBytes(byte sampleValue) {
        int headerBytes = 1084;
        int sampleOffset = headerBytes + 1024;
        int sampleBytes = 8;
        var module = ByteBuffer.allocate(sampleOffset + sampleBytes);
        module.putShort(42, (short) (sampleBytes / 2));
        module.put(45, (byte) 64);
        module.putShort(48, (short) (sampleBytes / 2));
        module.put(950, (byte) 1);
        module.put(1080, "M.K.".getBytes(StandardCharsets.US_ASCII));
        module.putInt(headerBytes, 0x01AC1000);
        Arrays.fill(module.array(), sampleOffset, module.capacity(), sampleValue);
        return module.array();
    }

    private static byte[] syntheticAdlibBytes(int note) {
        int headerBytes = 0x633;
        int patternBytes = 64 * 9 * 2;
        byte[] decoded = new byte[headerBytes + patternBytes];
        decoded[0] = 0;
        decoded[1] = (byte) 0xFF;
        decoded[0x033] = 0x21;
        decoded[0x034] = 0x21;
        decoded[0x035] = 0x04;
        decoded[0x036] = 0x18;
        decoded[0x037] = (byte) 0xF4;
        decoded[0x038] = (byte) 0xF4;
        decoded[0x039] = 0x27;
        decoded[0x03A] = 0x27;
        decoded[0x03B] = 0x04;
        decoded[headerBytes] = (byte) note;
        decoded[headerBytes + 1] = (byte) 0xF0;
        decoded[headerBytes + (9 * 2) + 1] = 0x01;
        int n = decoded.length;
        byte[] obfuscated = new byte[n];
        for (int i = 0; i < n; i++) {
            obfuscated[n - 1 - i] = (byte) ((decoded[i] - 0x2F) & 0xFF);
        }
        return obfuscated;
    }

    private static int mixPeakAcrossChunks(DesktopAudioController controller, int chunks) {
        int peak = 0;
        var buf = new short[512 * 2];
        for (int c = 0; c < chunks; c++) {
            controller.mixNextChunkForTesting(buf, 512);
            for (short s : buf) {
                int abs = s == Short.MIN_VALUE ? Short.MAX_VALUE : Math.abs(s);
                if (abs > peak) {
                    peak = abs;
                }
            }
        }
        return peak;
    }

    private static final class NoOpAudioDevice implements AudioDevice {
        @Override
        public boolean isMono() {
            return false;
        }

        @Override
        public void writeSamples(short[] samples, int offset, int numSamples) {
            try {
                Thread.sleep(10L);
            } catch (InterruptedException _) {
                Thread.currentThread().interrupt();
            }
        }

        @Override
        public void writeSamples(float[] samples, int offset, int numSamples) {}

        @Override
        public int getLatency() {
            return 1024;
        }

        @Override
        public void dispose() {}

        @Override
        public void setVolume(float volume) {}

        @Override
        public void pause() {}

        @Override
        public void resume() {}
    }

    private static void clickSceneForTest(DesktopApplication app, int sx, int sy) {
        var pt = OriginalCanvasPresenter.logicalViewport(1000, 700).sceneToViewport(sx + 0.5, sy + 0.5);
        app.processPointerObservation(0, false, pt.x(), pt.y(), 1000, 700);
        app.processPointerObservation(PointerButtons.LEFT_BUTTON_BIT, false, pt.x(), pt.y(), 1000, 700);
        app.processPointerObservation(0, false, pt.x(), pt.y(), 1000, 700);
    }

    @Test
    @DisplayName(
            "DesktopAudioController plays non-looping cutscene MODs even under FM/muted/no-audio, tracks 1-based cues, scales fade gain, and fails loudly on missing MODs")
    void cutsceneMusicPlaybackCuesSilentClockFadeGainAndVerification(@TempDir Path tempDir) throws IOException {
        Path mediaDir = tempDir.resolve("media-cutscene");
        List<MediaRecipe.RequiredMember> members =
                MediaManifestLoader.loadDefault().requiredMembers();
        byte[] dummy = new byte[] {1, 2, 3};
        var customMembers = new ArrayList<MediaRecipe.RequiredMember>();
        byte[] cutsceneMod = syntheticModWithRowsAndStop();
        String cutsceneModSha = MediaAdmission.sha256Hex(cutsceneMod);
        for (MediaRecipe.RequiredMember member : members) {
            Path target = mediaDir.resolve(member.canonicalRelativePath());
            Files.createDirectories(target.getParent());
            if ("CREDITS/STEAL2.MOD".equals(member.canonicalRelativePath())) {
                Files.write(target, cutsceneMod);
                customMembers.add(new MediaRecipe.RequiredMember(
                        member.role(), "CREDITS/STEAL2.MOD", cutsceneMod.length, cutsceneModSha));
            } else {
                Files.write(target, dummy);
                customMembers.add(new MediaRecipe.RequiredMember(
                        member.role(), member.canonicalRelativePath(), dummy.length, MediaAdmission.sha256Hex(dummy)));
            }
        }
        var customRecipe = new MediaRecipe("test-cutscene-audio", 1, "test", 1024, customMembers);
        var admitted = ((MediaAdmissionResult.Admitted) MediaAdmission.admit(mediaDir, customRecipe)).mediaSet();

        // 1. Synchronous mixing mode: verify 1-based (order, row, ended), fade gain, muted advancement, and non-looping
        // end.
        try (var syncController = DesktopAudioController.forSynchronousMixingTest(new MediaRoleRepository())) {
            syncController.applyPreferences(AudioPreferences.DEFAULTS
                    .withMusicFormat(MusicFormat.FM)
                    .withMusicTrack(AudioPreferences.TRACK_STOPPED));
            assertThat(syncController.playCutsceneMusic(admitted, CutsceneMusicAsset.CREDITS_STEAL2))
                    .isTrue();
            assertThat(syncController.cutsceneMusicPosition())
                    .isEqualTo(new DesktopAudioController.CutsceneMusicPosition(1, 1, false));
            assertThat(syncController.cutsceneFadeGainForTesting()).isEqualTo(1.0f);

            int fullPeak = mixPeakAcrossChunks(syncController, 4);
            assertThat(fullPeak).isPositive();

            syncController.setCutsceneFadeGain(0.25f);
            assertThat(syncController.cutsceneFadeGainForTesting()).isEqualTo(0.25f);
            int attenuatedPeak = mixPeakAcrossChunks(syncController, 4);
            assertThat(attenuatedPeak).isPositive().isLessThan(fullPeak);

            AudioPreferences currentSync = syncController.preferences();
            syncController.applyPreferences(new AudioPreferences(
                    currentSync.musicVolume(),
                    currentSync.effectsVolume(),
                    true,
                    currentSync.musicTrack(),
                    currentSync.musicFormat(),
                    currentSync.musicDspEnabled()));
            DesktopAudioController.CutsceneMusicPosition beforeMuted = syncController.cutsceneMusicPosition();
            short[] mutedChunk = new short[4096 * 2];
            syncController.mixNextChunkForTesting(mutedChunk, 4096);
            assertThat(nonZeroSampleCount(mutedChunk)).isZero();
            DesktopAudioController.CutsceneMusicPosition afterMuted = syncController.cutsceneMusicPosition();
            assertThat(afterMuted.row()).isGreaterThan(beforeMuted.row());

            for (int i = 0; i < 64 && !syncController.cutsceneMusicPosition().ended(); i++) {
                syncController.mixNextChunkForTesting(mutedChunk, 4096);
            }
            assertThat(syncController.cutsceneMusicPosition().ended()).isTrue();

            syncController.stopCutsceneMusic();
            assertThat(syncController.cutsceneFadeGainForTesting()).isEqualTo(1.0f);
            assertThatThrownBy(() -> syncController.playCutsceneMusic(admitted, CutsceneMusicAsset.VICTORY_ENDSEQ))
                    .isInstanceOf(MediaVerificationException.class);
        }

        // 2. Silent no-audio fallback controller advances cues accurately via advanceCutsceneClock even when FM+muted.
        String prevDisable = System.getProperty("openreunion.disableAudio");
        System.setProperty("openreunion.disableAudio", "true");
        try (var silentController = new DesktopAudioController(new MediaRoleRepository())) {
            silentController.applyPreferences(
                    new AudioPreferences(80, 80, true, AudioPreferences.TRACK_STOPPED, MusicFormat.FM, false));
            assertThat(silentController.playCutsceneMusic(admitted, CutsceneMusicAsset.CREDITS_STEAL2))
                    .isTrue();
            DesktopAudioController.CutsceneMusicPosition initial = silentController.cutsceneMusicPosition();
            assertThat(initial).isEqualTo(new DesktopAudioController.CutsceneMusicPosition(1, 1, false));
            for (int tick = 0; tick < 30; tick++) {
                silentController.advanceCutsceneClock(1.0 / 60.0);
            }
            DesktopAudioController.CutsceneMusicPosition advanced = silentController.cutsceneMusicPosition();
            assertThat(advanced.row() > initial.row() || advanced.order() > initial.order() || advanced.ended())
                    .isTrue();
            // User MusicFormat preference must never be overwritten by forced MOD cutscene playback.
            assertThat(silentController.preferences().musicFormat()).isEqualTo(MusicFormat.FM);
        } finally {
            if (prevDisable == null) {
                System.clearProperty("openreunion.disableAudio");
            } else {
                System.setProperty("openreunion.disableAudio", prevDisable);
            }
        }
    }

    @Test
    @DisplayName(
            "Mid-session audio write failure clears running flag and hands cutscene progression cleanly to advanceCutsceneClock")
    void midSessionAudioWriteFailureFallsBackToSilentCutsceneClock() throws Exception {
        Path floppyDir = OriginalMediaAssumptions.assumeFloppyDir();
        MediaAdmissionResult admission = MediaAdmission.admit(floppyDir, MediaManifestLoader.loadDefault());
        AdmittedMediaSet mediaSet = ((MediaAdmissionResult.Admitted) admission).mediaSet();

        var writesObserved = new AtomicInteger();
        var firstWriteDone = new CountDownLatch(1);
        var failingDevice = new AudioDevice() {
            @Override
            public boolean isMono() {
                return false;
            }

            @Override
            public void writeSamples(short[] samples, int offset, int numSamples) {
                int count = writesObserved.incrementAndGet();
                firstWriteDone.countDown();
                if (count >= 2) {
                    throw new IllegalStateException("Simulated mid-cutscene device disconnect");
                }
            }

            @Override
            public void writeSamples(float[] samples, int offset, int numSamples) {}

            @Override
            public int getLatency() {
                return 1024;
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

        var controller = new DesktopAudioController(new MediaRoleRepository(), (_, _) -> failingDevice);
        try {
            assertThat(controller.playCutsceneMusic(mediaSet, CutsceneMusicAsset.CREDITS_STEAL2))
                    .isTrue();
            assertThat(firstWriteDone.await(3, TimeUnit.SECONDS)).isTrue();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while ((controller.isBackendEnabled() || controller.isAudioLoopRunningForTesting())
                    && System.nanoTime() < deadline) {
                Thread.sleep(10L);
            }
            assertThat(controller.isBackendEnabled()).isFalse();
            assertThat(controller.isAudioLoopRunningForTesting()).isFalse();

            DesktopAudioController.CutsceneMusicPosition posAfterFault = controller.cutsceneMusicPosition();
            for (int tick = 0; tick < 180; tick++) {
                controller.advanceCutsceneClock(1.0 / 60.0);
            }
            DesktopAudioController.CutsceneMusicPosition advanced = controller.cutsceneMusicPosition();
            boolean progressed = advanced.order() > posAfterFault.order()
                    || (advanced.order() == posAfterFault.order() && advanced.row() >= posAfterFault.row() + 10);
            assertThat(progressed).isTrue();
        } finally {
            controller.close();
        }
    }

    private static byte[] syntheticModWithRowsAndStop() {
        int headerBytes = 1084;
        int sampleOffset = headerBytes + 1024;
        int sampleBytes = 64;
        var module = ByteBuffer.allocate(sampleOffset + sampleBytes);
        module.putShort(42, (short) (sampleBytes / 2));
        module.put(45, (byte) 64);
        module.putShort(46, (short) 0);
        module.putShort(48, (short) (sampleBytes / 2));
        module.put(950, (byte) 1);
        module.put(1080, "M.K.".getBytes(StandardCharsets.US_ASCII));
        // Row 0 ch 0: C-2 sample 1 + F02 (fast speed 2)
        module.putInt(headerBytes, 0x01AC1F02);
        // Row 20 ch 0: F00 (explicit end of song)
        module.putInt(headerBytes + (20 * 16), 0x00000F00);
        for (int i = 0; i < sampleBytes; i++) {
            module.put(sampleOffset + i, (byte) ((i % 8) < 4 ? 70 : -70));
        }
        return module.array();
    }

    private static int nonZeroSampleCount(short[] pcm) {
        int count = 0;
        for (short s : pcm) {
            if (s != 0) {
                count++;
            }
        }
        return count;
    }
}
